package io.github.mangi.eta.ui.screens.crash

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.mangi.eta.R
import io.github.mangi.eta.core.CrashReportStore

/**
 * 悬浮窗崩溃反馈服务。
 *
 * 在独立 :crash 进程运行，即便主进程已崩溃退出，仍能给用户展示崩溃提示并提供
 * 「复制堆栈 / 查看详情 / 重启应用 / 关闭」操作。需要悬浮窗权限。
 *
 * 前台服务说明：AndroidManifest 里该 Service 未声明 android:foregroundServiceType，
 * 因此这里绝不调用 startForeground（API 34+ 会因缺少类型直接抛异常），
 * 只作为普通 started Service 尽力展示；失败时由 [CrashReportStore] 回落普通 Activity 方案。
 */
class CrashOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var reportText: String = ""
    private var fileName: String? = null
    private var headline: String? = null
    private var logPath: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 服务自身也按崩溃路径对待：任何异常都不允许再抛出去。
        runCatching {
            fileName = intent?.getStringExtra(CrashReportStore.EXTRA_REPORT_FILE_NAME)?.takeIf { it.isNotBlank() }
            headline = intent?.getStringExtra(CrashReportStore.EXTRA_ERROR_HEADLINE)?.takeIf { it.isNotBlank() }
            logPath = intent?.getStringExtra(CrashReportStore.EXTRA_LOG_PATH)?.takeIf { it.isNotBlank() }
                ?: runCatching { CrashReportStore.resolveDisplayLogPath(this, fileName) }.getOrDefault("")
            reportText = CrashReportStore.buildReportBody(this, fileName, headline)
                .ifBlank { getString(R.string.crash_page_default_headline) }
            CrashReportStore.dismissCrashNotification(this)
            showOverlay(headline)
        }.onFailure {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun showOverlay(headlineText: String?) {
        if (overlayView != null) return
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm

        val isDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        val cardColor = if (isDark) Color.parseColor("#1A1B20") else Color.WHITE
        val textColor = if (isDark) Color.parseColor("#F3F4F6") else Color.parseColor("#111827")
        val subColor = if (isDark) Color.parseColor("#9CA3AF") else Color.parseColor("#6B7280")
        val accent = Color.parseColor("#2563EB")
        val danger = Color.parseColor("#DC2626")

        val dp = { v: Int ->
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#14000000"))
            }
            elevation = dp(8).toFloat()
        }

        val title = TextView(this).apply {
            text = getString(R.string.crash_overlay_title)
            setTextColor(danger)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val summary = TextView(this).apply {
            text = headlineText ?: getString(R.string.crash_page_default_headline)
            setTextColor(subColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(10))
        }
        root.addView(summary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun makeButton(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(fg)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(9), dp(10), dp(9))
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(10).toFloat()
                }
                isClickable = true
                setOnClickListener { onClick() }
            }
        }

        val copyBtn = makeButton(getString(R.string.crash_overlay_copy_log), accent, Color.WHITE) {
            CrashReportStore.copyReportToClipboard(this, reportText)
            runCatching { Toast.makeText(this, getString(R.string.crash_copied_toast), Toast.LENGTH_SHORT).show() }
        }
        val detailBtn = makeButton(getString(R.string.crash_overlay_open_detail), if (isDark) Color.parseColor("#2A2D35") else Color.parseColor("#EBEEF3"), textColor) {
            openDetail()
        }
        val closeBtn = makeButton(getString(R.string.crash_overlay_close), if (isDark) Color.parseColor("#2A2D35") else Color.parseColor("#EBEEF3"), textColor) {
            removeOverlay()
            stopSelf()
        }

        buttonRow.addView(copyBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        buttonRow.addView(detailBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        buttonRow.addView(closeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(buttonRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
            horizontalMargin = 0.04f
        }

        runCatching {
            wm.addView(root, params)
            overlayView = root
        }.onFailure {
            stopSelf()
        }
    }

    /** 「详情」优先打开完整崩溃页；打不开（后台启动限制等）时退化为分享面板。 */
    private fun openDetail() {
        val opened = runCatching {
            startActivity(
                Intent(this, CrashReportActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(CrashReportStore.EXTRA_REPORT_FILE_NAME, fileName)
                    putExtra(CrashReportStore.EXTRA_ERROR_HEADLINE, headline)
                    putExtra(CrashReportStore.EXTRA_LOG_PATH, logPath)
                },
            )
            true
        }.getOrDefault(false)
        if (!opened) {
            shareReport()
        }
        removeOverlay()
        stopSelf()
    }

    private fun shareReport() {
        val shareIntent = runCatching { CrashReportStore.createShareDiagnosticIntent(this, reportText) }.getOrNull()
            ?: CrashReportStore.createTextShareIntent(reportText)
        runCatching {
            startActivity(
                Intent.createChooser(shareIntent, getString(R.string.crash_action_share)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
            )
        }.onFailure {
            runCatching { Toast.makeText(this, getString(R.string.crash_share_failed), Toast.LENGTH_SHORT).show() }
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
