package io.github.mangi.eta.core

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.screens.crash.CrashOverlayService
import io.github.mangi.eta.ui.screens.crash.CrashReportActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * 崩溃自救层：本对象是崩溃落盘的**唯一写入口**，负责
 * 「快速落盘 → 通知 → 拉起 :crash 进程的反馈 UI → 链式交还原 handler」的完整自救流程，
 * 以及面包屑/路由轨迹、系统级异常退出（ApplicationExitInfo）检测、未读崩溃摘要与诊断包分享。
 * 历史上 [CrashRecorder] 自带一套 handler 与 `files/crash/` 目录，会与这里写两份文件、
 * 各管一套保留上限，现已收敛为只读视图。
 *
 * 反馈 UI（[CrashReportActivity] / [CrashOverlayService]）跑在独立 :crash 进程，
 * 因此主进程被 kill 后用户仍能看到崩溃页并复制/分享/重启。
 *
 * 加固约定（崩溃路径绝不允许二次崩溃）：
 * 1. 报告最多保留 [MAX_REPORT_FILES] 份，写入前按时间戳清理旧文件，单份截断到 [MAX_REPORT_BYTES]；
 * 2. 所有文件 IO 一律 runCatching 包裹，失败只丢功能不抛异常；
 * 3. 文件名/时间戳统一走 ThreadLocal 的固定格式（SimpleDateFormat 非线程安全），写盘串行化；
 * 4. 通知渠道仅在 API 26+ 创建且幂等，小图标使用已确认存在的资源；
 * 5. 崩溃处理内不做网络请求，也不在崩溃线程上做耗时等待（logcat 尾部有硬超时）；
 * 6. 始终把异常转发给原 UncaughtExceptionHandler，不吞掉系统崩溃语义。
 */
internal object CrashReportStore {
    private const val MAX_BREADCRUMBS = 150

    /** 最多保留的报告份数（internal / external 各自按此上限清理，合并去重后不超过该值）。 */
    const val MAX_REPORT_FILES = 20

    /** 单份报告写入上限：200 KB（按 UTF-8 字节截断，且不切断多字节字符）。 */
    private const val MAX_REPORT_BYTES = 200 * 1024

    /** 崩溃线程抓 logcat 的硬超时（毫秒）：取证不能把崩溃流程拖住。 */
    private const val LOGCAT_TIMEOUT_MS = 1200L

    /** logcat 尾部最多保留的字符数（只取末尾，靠近崩溃点的行更有价值）。 */
    private const val LOGCAT_MAX_CHARS = 8000

    private const val CRASH_GUARD_PREFS = "eta_crash_guard"
    private const val KEY_LAST_CRASH_UI_AT = "last_crash_ui_at"
    private const val KEY_LAST_EXIT_REASON_TS = "last_exit_reason_ts"
    private const val KEY_UNREAD_CRASH_FILE = "unread_crash_file"
    private const val CRASH_GUARD_COOLDOWN_MS = 3000L
    private const val CRASH_DIR = "crash_reports"
    private const val DIAGNOSTIC_DIR = "diagnostics"
    private const val CRASH_CHANNEL_ID = "eta_crash_report"
    private const val REPORT_EXTENSION = ".txt"
    private const val MAX_EXIT_TRACE_BYTES = 16 * 1024

    const val EXTRA_REPORT_FILE_NAME = "extra_report_file_name"
    const val EXTRA_ERROR_HEADLINE = "extra_error_headline"
    const val EXTRA_LOG_PATH = "extra_log_path"

    /** 崩溃通知 id：反馈页/悬浮窗打开后要能精确取消它。 */
    const val CRASH_NOTIFICATION_ID = 0x457401

    @Volatile
    private var installed = false

    private val breadcrumbLock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)

    /** 文件读改写串行化：并发崩溃/系统退出补录时不会互相踩文件名与清理窗口。 */
    private val ioLock = Any()

    /** 展示用时间戳：SimpleDateFormat 非线程安全，固定格式 + ThreadLocal。 */
    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    /** 文件名用时间戳：与展示格式分离，固定为可排序、无空格的 yyyyMMdd-HHmmss-SSS。 */
    private val fileNameFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
    }

    private val bearerRegex = Regex("""Bearer\s+[A-Za-z0-9._\-]+""", RegexOption.IGNORE_CASE)
    private val keyPrefixRegex = Regex("""(sk-[A-Za-z0-9._\-]{6,}|AIza[A-Za-z0-9._\-]{6,}|gh[po]_[A-Za-z0-9]{6,})""")
    private val authHeaderRegex = Regex("""(Cookie|Authorization|x-api-key)\s*[:=]\s*[^\s,;]+""", RegexOption.IGNORE_CASE)
    private val secretKvRegex = Regex("""(pwd|password|token|secret|api_?key)\s*[:=]\s*[^\s,;]+""", RegexOption.IGNORE_CASE)

    fun install(
        application: Application,
        crashActivityClassName: String = CrashReportActivity::class.java.name,
    ) {
        if (installed) return
        val processName = runCatching { Application.getProcessName() }.getOrNull().orEmpty()
        // :crash 进程自身崩溃不再套娃；测试/JVM 环境绝不安装崩溃 handler。
        if (processName.endsWith(":crash")) return
        if (isTestEnvironment(processName)) return
        synchronized(this) {
            if (installed) return
            val appContext = application.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                // 记录阶段整体兜底：崩溃处理自身任何异常都不允许再抛出去。
                runCatching { handleUncaught(appContext, thread, throwable, crashActivityClassName) }
                // 链式交还原 handler，再由系统默认 handler 结束进程。不吞异常、不改变系统崩溃语义。
                if (previousHandler != null) {
                    runCatching { previousHandler.uncaughtException(thread, throwable) }
                } else {
                    runCatching { Process.killProcess(Process.myPid()) }
                    exitProcess(10)
                }
            }
            installed = true
        }
    }

    /**
     * 测试环境判定不能只看进程名：CI 的 Robolectric 可能把 getProcessName() 报告成应用包名，
     * 导致崩溃 handler 被误装；任何未捕获异常都会走到 exitProcess(10) 直接干掉测试 JVM。
     * 这里同时看进程名/JVM 参数/classpath 上的 Robolectric/JUnit 类，任一命中即视为测试环境。
     */
    private fun isTestEnvironment(processName: String): Boolean {
        if (processName.contains("robolectric", ignoreCase = true)) return true
        val jvmFlags = runCatching { System.getProperty("sun.java.command").orEmpty() }.getOrDefault("")
        if (jvmFlags.contains("robolectric", ignoreCase = true)) return true
        return listOf(
            "org.robolectric.RobolectricTestRunner",
            "org.robolectric.Robolectric",
            "org.junit.runner.JUnitCore",
            "org.junit.platform.launcher.core.LauncherFactory",
        ).any { name -> runCatching { Class.forName(name) }.isSuccess }
    }

    /**
     * 崩溃现场记录：只做本地落盘、通知与拉起反馈页，不做任何网络请求，
     * 也不等待后台任务（logcat 尾部有硬超时，诊断快照在守护线程里跑）。
     */
    private fun handleUncaught(
        context: Context,
        thread: Thread,
        throwable: Throwable,
        crashActivityClassName: String,
    ) {
        val reportFile = runCatching { persistJavaCrash(context, thread, throwable) }.getOrNull()
        // 诊断快照（自留日志/磁盘/数据库体检）在守护线程里跑，不阻塞崩溃线程。
        runCatching { DiagnosticsPatrol.captureNow(context, "崩溃即取证") }
        val headline = runCatching {
            "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty().take(160)}"
        }.getOrDefault(throwable.javaClass.simpleName)
        val displayPath = runCatching { resolveDisplayLogPath(context, reportFile?.name) }.getOrDefault("")
        runCatching { postCrashNotification(context, headline, displayPath, reportFile?.name, crashActivityClassName) }
        runCatching { tryLaunchCrashFeedback(context, reportFile?.name, headline, displayPath, crashActivityClassName) }
    }

    // ---- 面包屑 / 路由轨迹 ----

    fun recordBreadcrumb(level: String, message: String) {
        runCatching {
            val sanitized = sanitizeSensitiveText(message).take(260)
            val ts = formatTime(System.currentTimeMillis())
            val line = "$ts [$level] $sanitized"
            synchronized(breadcrumbLock) {
                if (breadcrumbs.size >= MAX_BREADCRUMBS) breadcrumbs.removeFirst()
                breadcrumbs.addLast(line)
            }
        }
    }

    fun recordRoute(routeName: String) = recordBreadcrumb("NAV", "route=$routeName")

    fun snapshotBreadcrumbs(): List<String> = synchronized(breadcrumbLock) { breadcrumbs.toList() }

    fun sanitizeSensitiveText(text: String): String =
        text.replace("\r", " ").replace("\n", " ")
            .replace(bearerRegex, "Bearer [REDACTED]")
            .replace(keyPrefixRegex, "[REDACTED_KEY]")
            .replace(authHeaderRegex) { "${it.groupValues[1]}=[REDACTED]" }
            .replace(secretKvRegex) { "${it.groupValues[1]}=[REDACTED]" }

    // ---- 系统级异常退出检测（ApplicationExitInfo）----

    fun checkSystemExitCrash(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return@runCatching
            val prefs = context.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
            val lastSeenTs = prefs.getLong(KEY_LAST_EXIT_REASON_TS, 0L)
            val reasons = runCatching {
                am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            }.getOrNull() ?: return@runCatching
            val candidate = reasons.firstOrNull {
                it.timestamp > lastSeenTs && isUnexpectedExitReason(it.reason)
            } ?: run {
                // 即便没有新候选，也推进水位，避免重复扫描旧记录。
                reasons.maxOfOrNull { it.timestamp }?.let { prefs.edit().putLong(KEY_LAST_EXIT_REASON_TS, it).apply() }
                return@runCatching
            }
            prefs.edit().putLong(KEY_LAST_EXIT_REASON_TS, candidate.timestamp).apply()
            // Java 崩溃已由 handler 落盘，5 秒内的同因 CRASH 不再重复记一份。
            val latestCrashAt = listReportFiles(context).firstOrNull()?.lastModified() ?: 0L
            if (candidate.reason == ApplicationExitInfo.REASON_CRASH &&
                kotlin.math.abs(candidate.timestamp - latestCrashAt) <= 5000L
            ) {
                return@runCatching
            }
            val trace = runCatching {
                candidate.traceInputStream?.use { stream ->
                    val buf = ByteArray(MAX_EXIT_TRACE_BYTES)
                    val read = stream.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.UTF_8) else ""
                }
            }.getOrNull().orEmpty()
            val reportText = buildString {
                append(runCatching { buildEnvironmentHeader(context) }.getOrDefault(""))
                append("\nExitReason: ").append(exitReasonLabel(candidate.reason)).append('\n')
                append("Status: ").append(candidate.status).append('\n')
                append("Timestamp: ").append(formatTime(candidate.timestamp)).append('\n')
                append("Description: ").append(candidate.description.orEmpty()).append('\n')
                if (trace.isNotBlank()) {
                    append("\n=== System Trace ===\n").append(trace).append('\n')
                }
                append("\n=== Breadcrumbs ===\n")
                snapshotBreadcrumbs().forEach { append(it).append('\n') }
            }
            val file = writeReportFile(context, "exit_${formatFileStamp(candidate.timestamp)}$REPORT_EXTENSION", reportText)
            if (file != null) {
                prefs.edit().putString(KEY_UNREAD_CRASH_FILE, file.name).commit()
            }
        }
    }

    // ---- 未读崩溃摘要 ----

    fun peekUnreadCrash(context: Context): CrashReportSummary? = runCatching {
        val prefs = context.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
        val name = sanitizeFileName(prefs.getString(KEY_UNREAD_CRASH_FILE, null)) ?: return@runCatching null
        val file = File(crashDir(context), name)
        if (!file.isFile) {
            prefs.edit().remove(KEY_UNREAD_CRASH_FILE).apply()
            return@runCatching null
        }
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        val headline = content.lineSequence().firstOrNull {
            it.startsWith("Exception:") || it.startsWith("ExitReason:")
        }?.removePrefix("Exception:")?.removePrefix("ExitReason:")?.trim()
            ?: "Unexpected termination"
        CrashReportSummary(
            fileName = file.name,
            headline = headline,
            reportText = content,
            createdAtMs = file.lastModified(),
            displayPath = resolveDisplayLogPath(context, file.name),
        )
    }.getOrNull()

    fun markUnreadCrashHandled(context: Context) {
        runCatching {
            context.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_UNREAD_CRASH_FILE).apply()
        }
    }

    // ---- 诊断包 / 分享 ----

    fun listReports(context: Context): List<File> = listReportFiles(context)

    /** 报告目录（内部私有目录）；诊断页展示"日志位置"时用，单一写入口保证只有这一处。 */
    fun reportDirectory(context: Context): File = crashDir(context)

    /** 清空全部报告（内部 + 外部私有目录），诊断页的"清除记录"入口。 */
    fun clearReports(context: Context) {
        runCatching { crashDir(context).listFiles()?.forEach { runCatching { it.delete() } } }
        runCatching { externalCrashDir(context)?.listFiles()?.forEach { runCatching { it.delete() } } }
        markUnreadCrashHandled(context)
        dismissCrashNotification(context)
    }

    fun buildEnvironmentSummaryText(context: Context): String = buildEnvironmentHeader(context)

    fun buildDiagnosticBundleText(context: Context): String {
        val latest = listReportFiles(context).firstOrNull()
        val latestCrash = latest?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }.orEmpty()
        return formatDiagnosticBundle(
            buildEnvironmentHeader(context),
            snapshotBreadcrumbs(),
            latestCrash,
            latest?.let { resolveDisplayLogPath(context, it.name) }.orEmpty(),
        )
    }

    fun formatDiagnosticBundle(
        envHeader: String,
        breadcrumbs: List<String>,
        latestCrash: String,
        latestCrashPath: String,
    ): String = buildString {
        append("=== Eta Ultra Diagnostic Bundle ===\n")
        append(envHeader).append('\n')
        append("\n=== Breadcrumbs ===\n")
        breadcrumbs.forEach { append(it).append('\n') }
        append("\n=== Latest Crash ===\n")
        if (latestCrashPath.isNotBlank()) append("Path: ").append(latestCrashPath).append('\n')
        append(latestCrash.take(12000)).append('\n')
    }

    /**
     * 读取反馈页要展示的报告正文：先按文件名读本地报告，失败再退化为实时诊断包。
     * 文件名做叶子化处理，避免 extras 里混入路径分隔符导致越界读取。
     */
    fun buildReportBody(context: Context, fileName: String?, headline: String?): String {
        val fromFile = readReportText(context, fileName)
        if (!fromFile.isNullOrBlank()) return fromFile
        val bundle = runCatching { buildDiagnosticBundleText(context) }.getOrDefault("")
        return when {
            !headline.isNullOrBlank() && bundle.isNotBlank() -> "Headline: $headline\n\n$bundle"
            !headline.isNullOrBlank() -> "Headline: $headline"
            bundle.isNotBlank() -> bundle
            else -> ""
        }
    }

    fun readReportText(context: Context, fileName: String?): String? {
        val safeName = sanitizeFileName(fileName) ?: return null
        val internal = runCatching {
            File(crashDir(context), safeName).takeIf { it.isFile }?.readText(Charsets.UTF_8)
        }.getOrNull()
        if (!internal.isNullOrBlank()) return internal
        val external = externalCrashDir(context)?.let { dir ->
            runCatching { File(dir, safeName).takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull()
        }
        return external?.takeIf { it.isNotBlank() }
    }

    fun createShareDiagnosticIntent(context: Context, customText: String? = null): Intent? = runCatching {
        val dir = File(context.cacheDir, DIAGNOSTIC_DIR)
        if (!dir.isDirectory) dir.mkdirs()
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { f ->
            if (now - f.lastModified() > 24 * 60 * 60 * 1000L) runCatching { f.delete() }
        }
        val ts = formatFileStamp(now)
        val file = File(dir, "eta-ultra-diagnostic-$ts.txt")
        val payload = customText ?: buildDiagnosticBundleText(context)
        file.writeText(payload, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Eta Ultra Diagnostic")
            // 纯文本兜底：部分接收方忽略 EXTRA_STREAM，仍能拿到可读正文。
            putExtra(Intent.EXTRA_TEXT, payload.take(60000))
            // ClipData 同步授权，兼容只按 clipData 授予读权限的接收方。
            clipData = ClipData.newRawUri("eta-diagnostic", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }.getOrNull()

    /** 纯文本分享：FileProvider 不可用或写临时文件失败时的降级路径。 */
    fun createTextShareIntent(text: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "Eta Ultra Crash Report")
        putExtra(Intent.EXTRA_TEXT, text.take(60000))
    }

    fun copyReportToClipboard(context: Context, text: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching
            cm.setPrimaryClip(ClipData.newPlainText("Eta Ultra Crash Report", text))
        }
    }

    /** 反馈页/悬浮窗接管后取消崩溃通知，避免用户从通知再次回到同一现场。 */
    fun dismissCrashNotification(context: Context) {
        runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                ?.cancel(CRASH_NOTIFICATION_ID)
        }
    }

    // ---- 内部：落盘 / 通知 / 拉起 UI ----

    private fun persistJavaCrash(context: Context, thread: Thread, throwable: Throwable): File? {
        val stack = runCatching {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sw.toString()
        }.getOrDefault("")
        val text = buildString {
            append(runCatching { buildEnvironmentHeader(context) }.getOrDefault(""))
            append("\nThread: ").append(thread.name).append(" (id=").append(thread.id).append(")\n")
            append("Time: ").append(formatTime(System.currentTimeMillis())).append('\n')
            append("Exception: ").append(throwable.javaClass.name).append(": ")
            append(sanitizeSensitiveText(throwable.message.orEmpty())).append('\n')
            append("\n=== Stacktrace ===\n").append(stack).append('\n')
            append("\n=== Breadcrumbs ===\n")
            snapshotBreadcrumbs().forEach { append(it).append('\n') }
            val logcat = runCatching { logcatTail() }.getOrDefault("")
            if (logcat.isNotBlank()) {
                append("\n=== Logcat tail ===\n").append(logcat).append('\n')
            }
        }
        val nowMs = System.currentTimeMillis()
        val file = writeReportFile(context, "crash_${formatFileStamp(nowMs)}$REPORT_EXTENSION", text)
        if (file != null) {
            runCatching {
                context.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_UNREAD_CRASH_FILE, file.name).commit()
            }
        }
        return file
    }

    /**
     * 崩溃线程上的 logcat 尾部抓取：只用普通 `logcat -d`（不需要 root，也不会弹授权），
     * 硬超时 [LOGCAT_TIMEOUT_MS]，超时立即强杀子进程；最多保留尾部 [LOGCAT_MAX_CHARS] 字符。
     * 崩溃路径不允许因为取证而卡住，所以这里不接受任何无限期阻塞。
     */
    private fun logcatTail(): String {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "240")
            .redirectErrorStream(true)
            .start()
        val buffer = ByteArrayOutputStream()
        val drain = Thread {
            runCatching { process.inputStream.use { input -> input.copyTo(buffer) } }
        }.apply {
            isDaemon = true
            name = "eta-crash-logcat"
        }
        drain.start()
        if (process.waitFor(LOGCAT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            drain.join(300)
        } else {
            runCatching { process.destroyForcibly() }
            drain.join(200)
        }
        val text = runCatching { buffer.toByteArray().toString(Charsets.UTF_8) }.getOrDefault("")
        return if (text.length > LOGCAT_MAX_CHARS) text.takeLast(LOGCAT_MAX_CHARS) else text
    }

    private fun tryLaunchCrashFeedback(
        context: Context,
        fileName: String?,
        headline: String,
        displayPath: String,
        crashActivityClassName: String,
    ): Boolean {
        val prefs = context.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_CRASH_UI_AT, 0L)
        if (now - last < CRASH_GUARD_COOLDOWN_MS) return false
        prefs.edit().putLong(KEY_LAST_CRASH_UI_AT, now).apply()

        // 悬浮窗优先（主进程即将退出，悬浮窗不受 Activity 启动限制）。
        // 失败（未授权 / 后台限制 / 服务启动被拒）一律降级为普通 Activity 方案。
        val overlay = if (Settings.canDrawOverlays(context)) {
            runCatching {
                val intent = Intent(context, CrashOverlayService::class.java).apply {
                    putExtra(EXTRA_REPORT_FILE_NAME, fileName)
                    putExtra(EXTRA_ERROR_HEADLINE, headline)
                    putExtra(EXTRA_LOG_PATH, displayPath)
                }
                context.startService(intent)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        if (overlay) return true
        return runCatching {
            val intent = Intent().setClassName(context.packageName, crashActivityClassName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(EXTRA_REPORT_FILE_NAME, fileName)
                putExtra(EXTRA_ERROR_HEADLINE, headline)
                putExtra(EXTRA_LOG_PATH, displayPath)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun postCrashNotification(
        context: Context,
        headline: String,
        displayPath: String,
        fileName: String?,
        crashActivityClassName: String,
    ) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return@runCatching
            if (!nm.areNotificationsEnabled()) return@runCatching
            ensureCrashChannel(context, nm)
            val intent = Intent().setClassName(context.packageName, crashActivityClassName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(EXTRA_REPORT_FILE_NAME, fileName)
                putExtra(EXTRA_ERROR_HEADLINE, headline)
                putExtra(EXTRA_LOG_PATH, displayPath)
            }
            val pending = PendingIntent.getActivity(
                context,
                CRASH_NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val pathText = displayPath.ifBlank {
                runCatching { context.getString(R.string.crash_text_path_unavailable) }.getOrDefault("")
            }
            val body = runCatching {
                context.getString(R.string.crash_notification_body, headline, pathText)
            }.getOrDefault(headline)
            // 小图标使用已确认存在的 mipmap 资源；setSmallIcon 缺失会导致通知构建直接抛异常。
            val notification = Notification.Builder(context, CRASH_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.crash_notification_title))
                .setContentText(headline)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ERROR)
                .build()
            nm.notify(CRASH_NOTIFICATION_ID, notification)
        }
    }

    /**
     * 崩溃渠道：仅 API 26+ 创建；已存在则直接复用（createNotificationChannel 本身幂等），
     * 重复创建不会重置用户已调整的重要性。
     */
    private fun ensureCrashChannel(context: Context, nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            if (nm.getNotificationChannel(CRASH_CHANNEL_ID) != null) return@runCatching
            val channel = NotificationChannel(
                CRASH_CHANNEL_ID,
                context.getString(R.string.crash_notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.crash_notification_channel_desc)
                setShowBadge(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun resolveDisplayLogPath(context: Context, fileName: String?): String {
        val safeName = sanitizeFileName(fileName) ?: return ""
        val external = externalCrashDir(context)
        val externalFile = external?.let { File(it, safeName) }
        if (externalFile != null && runCatching { externalFile.isFile }.getOrDefault(false)) {
            return runCatching { externalFile.absolutePath }.getOrDefault("")
        }
        return runCatching { File(crashDir(context), safeName).absolutePath }.getOrDefault("")
    }

    private fun buildEnvironmentHeader(context: Context): String = buildString {
        append("App: Eta Ultra ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("Package: ").append(context.packageName).append('\n')
        append("Process: ").append(runCatching { Application.getProcessName() }.getOrNull().orEmpty()).append('\n')
        append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        append("Build: ").append(Build.DISPLAY).append('\n')
    }

    private fun crashDir(context: Context): File {
        val dir = File(context.filesDir, CRASH_DIR)
        runCatching { if (!dir.isDirectory) dir.mkdirs() }
        return dir
    }

    private fun externalCrashDir(context: Context): File? =
        runCatching { context.getExternalFilesDir(CRASH_DIR)?.apply { if (!isDirectory) mkdirs() } }.getOrNull()

    private fun listReportFiles(context: Context): List<File> = runCatching {
        val internal = crashDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(REPORT_EXTENSION) }.orEmpty()
        val external = externalCrashDir(context)?.listFiles()
            ?.filter { it.isFile && it.name.endsWith(REPORT_EXTENSION) }.orEmpty()
        (internal + external)
            .distinctBy { it.name }
            .sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
    }.getOrDefault(emptyList())

    /**
     * 双写（外部私有目录 + 内部私有目录），单份超过 [MAX_REPORT_BYTES] 先截断。
     * 文件名在写前一次性确定，两份副本同名，便于按名读取与去重。
     */
    private fun writeReportFile(context: Context, baseName: String, text: String): File? = synchronized(ioLock) {
        val payload = truncateForStorage(context, text)
        val name = uniqueReportName(context, baseName)
        var written: File? = null
        runCatching {
            val external = externalCrashDir(context) ?: return@runCatching
            pruneBeforeWrite(external)
            val f = File(external, name)
            f.writeText(payload, Charsets.UTF_8)
            written = f
        }
        runCatching {
            val internal = crashDir(context)
            pruneBeforeWrite(internal)
            val f = File(internal, name)
            f.writeText(payload, Charsets.UTF_8)
            if (written == null) written = f
        }
        written
    }

    /** 按 UTF-8 字节截断，并回退到字符边界，避免把中文/emoji 切成半个字符。 */
    private fun truncateForStorage(context: Context, text: String): String {
        val bytes = runCatching { text.toByteArray(Charsets.UTF_8) }.getOrNull() ?: return ""
        if (bytes.size <= MAX_REPORT_BYTES) return text
        val marker = runCatching { context.getString(R.string.crash_report_truncated_marker) }
            .getOrDefault("\n\n=== [report truncated] ===\n")
        val markerBytes = runCatching { marker.toByteArray(Charsets.UTF_8).size }.getOrDefault(0)
        val limit = (MAX_REPORT_BYTES - markerBytes).coerceAtLeast(0)
        var cut = limit.coerceIn(0, bytes.size - 1)
        // 0x80 是 UTF-8 续字节前缀，回退到字符起始字节，避免切出半个中文/emoji。
        while (cut > 0 && (bytes[cut].toInt() and 0xC0) == 0x80) cut--
        return String(bytes, 0, cut, Charsets.UTF_8) + marker
    }

    /** 同名报告已存在时追加序号，避免同一毫秒内的两份报告互相覆盖。 */
    private fun uniqueReportName(context: Context, baseName: String): String {
        val dirs = listOfNotNull(
            runCatching { crashDir(context) }.getOrNull(),
            externalCrashDir(context),
        )
        val base = baseName.substringBeforeLast('.', baseName)
        val ext = baseName.substringAfterLast('.', REPORT_EXTENSION.removePrefix("."))
        var candidate = baseName
        var index = 1
        while (index < 1000 && dirs.any { dir ->
                runCatching { File(dir, candidate).exists() }.getOrDefault(false)
            }
        ) {
            index++
            candidate = "${base}_$index.$ext"
        }
        return candidate
    }

    /** 写入前清理：给即将落盘的新报告预留 1 个名额，落盘后总数不超过 [MAX_REPORT_FILES]。 */
    private fun pruneBeforeWrite(dir: File) {
        runCatching {
            val files = dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(REPORT_EXTENSION) }
                ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
                .orEmpty()
            files.drop((MAX_REPORT_FILES - 1).coerceAtLeast(0)).forEach { runCatching { it.delete() } }
        }
    }

    /** extras / prefs 里的文件名只允许叶子名，避免 ../ 之类越界读取。 */
    private fun sanitizeFileName(fileName: String?): String? {
        val trimmed = fileName?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val leaf = trimmed.substringAfterLast('/').substringAfterLast('\\')
        if (leaf.isEmpty() || leaf == "." || leaf == "..") return null
        return leaf
    }

    private fun isUnexpectedExitReason(reason: Int): Boolean =
        reason == ApplicationExitInfo.REASON_CRASH ||
            reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            reason == ApplicationExitInfo.REASON_ANR ||
            reason == ApplicationExitInfo.REASON_LOW_MEMORY

    private fun exitReasonLabel(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java Crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native Crash"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low Memory"
        else -> "Exit($reason)"
    }

    private fun formatTime(ms: Long): String =
        runCatching { timestampFormat.get()!!.format(Date(ms)) }.getOrDefault(ms.toString())

    private fun formatFileStamp(ms: Long): String =
        runCatching { fileNameFormat.get()!!.format(Date(ms)) }.getOrDefault(ms.toString())
}

internal data class CrashReportSummary(
    val fileName: String,
    val headline: String,
    val reportText: String,
    val createdAtMs: Long,
    val displayPath: String = "",
)
