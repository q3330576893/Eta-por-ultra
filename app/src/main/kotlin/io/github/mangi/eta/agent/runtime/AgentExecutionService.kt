package io.github.mangi.eta.agent.runtime

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.AgentOverlayStatus
import io.github.mangi.eta.agent.overlay.UiPresenceArbiter
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.ui.MainActivity
import java.util.concurrent.atomic.AtomicLong

/** 只在用户任务存活期间持有前台执行生命周期；进程被系统停止后不重放任务。 */
internal class AgentExecutionService : Service() {
    private val stopQueue = ExecutionStopQueue { failure ->
        AndroidAgentLogger.warn("Execution task stop failed: type=${failure.safeLogType()}")
    }
    private val owner = ownerSequence.incrementAndGet()
    private var foregroundActive = false
    private var lastStartId = 0
    @Volatile private var startRejected = false

    /**
     * 系统「锁屏显示敏感内容」默认允许，VISIBILITY_PRIVATE 只在用户主动关闭时才生效；
     * 任务原文可能很私密，因此息屏或锁定期间主动改发脱敏内容。
     * 息屏时键盘锁可能延迟上锁，故 SCREEN_OFF 即视为锁定，直到 USER_PRESENT 或亮屏且未上锁。
     */
    private var lockScreenRedacted = false
    private val lockStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> updateLockScreenRedaction(true)
                Intent.ACTION_USER_PRESENT -> updateLockScreenRedaction(false)
                Intent.ACTION_SCREEN_ON -> updateLockScreenRedaction(isKeyguardLocked())
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        leases.attachOwner(owner)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.execution_channel), NotificationManager.IMPORTANCE_LOW),
        )
        lockScreenRedacted = !getSystemService(PowerManager::class.java).isInteractive || isKeyguardLocked()
        UiPresenceArbiter.setLockScreenRedacted(lockScreenRedacted)
        ContextCompat.registerReceiver(
            this,
            lockStateReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ensureForeground()
    }

    private fun isKeyguardLocked(): Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun updateLockScreenRedaction(redacted: Boolean) {
        if (lockScreenRedacted == redacted) return
        lockScreenRedacted = redacted
        // 锁屏时顶部视觉位也不允许任何胶囊/提升通知露出，与通知脱敏保持同一个开关。
        UiPresenceArbiter.setLockScreenRedacted(redacted)
        if (foregroundActive) refreshNotification()
    }

    private fun ensureForeground() {
        if (foregroundActive || startRejected) return
        leases.attachOwner(owner)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
            foregroundActive = true
        } catch (failure: RuntimeException) {
            startRejected = true
            AndroidAgentLogger.warn("Execution service foreground failed: type=${failure.safeLogType()}")
            stopTasks(startFailed = true)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            stopTasks()
        } else {
            ensureForeground()
            refreshNotification()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (instance === this) instance = null
        unregisterReceiver(lockStateReceiver)
        // 销毁时同样收回本服务拥有的任务。回收在独立有界工作线程上完成，不阻塞 Main。
        stopQueue.close(leases.drainOwner(owner))
        super.onDestroy()
    }

    private fun stopTasks(startFailed: Boolean = false) {
        val callbacks = leases.drain(startFailed)
        stopQueue.submit(callbacks) {
            mainHandler.post { if (instance === this) refreshNotification() }
        }
    }

    private fun refreshNotification() {
        if (leases.closeOwnerIfIdle(owner)) {
            foregroundActive = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            // acquire 可能在其他线程发起 startForegroundService：按 startId 停止，
            // 有新启动时保留服务，由随后的 onStartCommand 重新进入前台
            stopSelf(lastStartId)
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
        }
    }

    private fun notification(): Notification {
        val status = runStatus
        val content = ExecutionNotificationContent.of(
            resources, status, leases.count(), currentTaskTitle, backgroundCommandLabels,
        )
        // 正在装 Linux 工具时，点击通知直接落到 Linux 工具环境页，而不是停在首页。
        val openIntent = Intent(this, MainActivity::class.java)
        if (io.github.mangi.eta.agent.terminal.LinuxInstallRunner.busy) {
            openIntent.action = MainActivity.ACTION_OPEN_LINUX_ENVIRONMENT
        }
        val open = PendingIntent.getActivity(
            this, if (openIntent.action == null) 0 else 2, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, AgentExecutionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 仅剩后台命令时直达终端，让强停后幸存的 root 命令也能被发现与停止。
        val tap = if (content.kind == ExecutionNotificationContent.Kind.BACKGROUND_COMMANDS &&
            io.github.mangi.eta.agent.terminal.LinuxInstallRunner.busy.not()
        ) {
            PendingIntent.getActivity(
                this, 3,
                Intent(this, MainActivity::class.java)
                    .setAction(MainActivity.ACTION_OPEN_TERMINAL)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            open
        }
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(if (lockScreenRedacted) content.publicTitle else content.title)
            .setContentText(if (lockScreenRedacted) content.publicText else content.text)
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)

        val publicBuilder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(BRAND_COLOR)
            .setContentTitle(content.publicTitle)
            .setContentText(content.publicText)
            .setOngoing(true)

        when (content.kind) {
            ExecutionNotificationContent.Kind.AGENT_RUN ->
                builder.addAction(Notification.Action.Builder(null, getString(R.string.execution_action_open), open).build())
                    .addAction(Notification.Action.Builder(null, getString(R.string.execution_action_stop), stop).build())
            ExecutionNotificationContent.Kind.BACKGROUND_COMMANDS ->
                builder.addAction(Notification.Action.Builder(null, getString(R.string.execution_action_open), tap).build())
                    .addAction(Notification.Action.Builder(null, getString(R.string.execution_action_stop), stop).build())
            ExecutionNotificationContent.Kind.TASKS ->
                builder.addAction(Notification.Action.Builder(null, getString(R.string.execution_stop), stop).build())
        }

        // 运行总卡片保持普通前台服务通知：不申请提升为 Live Update / 流体云。
        // 逐会话的进度由 RunProgressNotifier 的会话卡片承担，避免同一件事在通知栏里出现两张"正在运行"的流体云。
        // 本地没有上游的胶囊/结果卡片/虚拟屏微缩镜互斥对象；若将来恢复提升，条件必须带上
        // content.chipText != null、!suppressLiveUpdate 与 FluidNotificationPolicy.allowsFluid()：
        // if (content.chipText != null && !suppressLiveUpdate && FluidNotificationPolicy.allowsFluid() &&
        //     Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        //     builder.setShortCriticalText(content.chipText).setRequestPromotedOngoing(true)
        // }
        return builder.setPublicVersion(publicBuilder.build()).build()
    }

    companion object {
        private const val CHANNEL = "eta_execution"
        private const val NOTIFICATION_ID = 1107
        private const val ACTION_STOP = "io.github.mangi.eta.action.STOP_USER_EXECUTION"
        private const val BRAND_COLOR = 0xFF4285F4.toInt()
        private val leases = ExecutionLeaseRegistry()
        private val ownerSequence = AtomicLong()
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var instance: AgentExecutionService? = null
        private var runStatus: AgentOverlayStatus? = null
        private var currentTaskTitle: String = ""
        private var backgroundCommandLabels: List<String> = emptyList()
        private var suppressLiveUpdate: Boolean = false
        private var publishedSignature: String? = null

        /**
         * Agent run 的当前状态，供通知与状态栏胶囊展示；null 表示没有 Agent run 在跑。
         * 只在展示内容变化时刷新通知，避免流式事件把通知更新频率推到系统限流。
         */
        fun updateRunStatus(
            context: Context,
            status: AgentOverlayStatus?,
            taskTitle: String = "",
            suppressLiveUpdate: Boolean = false,
        ) {
            mainHandler.post {
                runStatus = status
                currentTaskTitle = taskTitle
                this.suppressLiveUpdate = suppressLiveUpdate
                val count = if (status == null) leases.count() else maxOf(leases.count(), 1)
                val content = ExecutionNotificationContent.of(context.resources, status, count, taskTitle, backgroundCommandLabels)
                val signature = listOf(content, suppressLiveUpdate).joinToString("|")
                if (signature == publishedSignature) return@post
                publishedSignature = signature
                instance?.takeIf { it.foregroundActive }?.refreshNotification()
            }
        }

        /** 后台命令的说明（无说明时为命令本身），按启动时间倒序；仅在没有 Agent run 时展示。 */
        fun updateBackgroundCommands(labels: List<String>) {
            mainHandler.post {
                if (labels == backgroundCommandLabels) return@post
                backgroundCommandLabels = labels
                instance?.takeIf { it.foregroundActive }?.refreshNotification()
            }
        }

        /** 必须从有效的用户入口取得引用，再创建会话或子进程；失败时调用方不启动任务。 */
        fun acquire(
            context: Context,
            id: String,
            allowBoundFallback: Boolean = false,
            onStop: () -> Unit,
        ): Boolean {
            if (instance?.startRejected == true) return false
            if (!leases.acquire(id, allowBoundFallback, onStop)) return true
            return try {
                context.applicationContext.startForegroundService(Intent(context, AgentExecutionService::class.java))
                true
            } catch (failure: RuntimeException) {
                leases.release(id)
                AndroidAgentLogger.warn("Execution service start rejected: type=${failure.safeLogType()}")
                false
            }
        }

        fun release(id: String) {
            leases.release(id)
            mainHandler.post { instance?.refreshNotification() }
        }
    }
}