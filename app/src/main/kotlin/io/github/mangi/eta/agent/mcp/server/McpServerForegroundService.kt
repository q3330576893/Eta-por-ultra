package io.github.mangi.eta.agent.mcp.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.ui.MainActivity
import java.util.UUID

/**
 * 本地 MCP 服务的独立前台宿主：常驻展示监听地址与「停止服务」入口，
 * 与一次性 Agent 对话和终端任务（[io.github.mangi.eta.agent.runtime.AgentExecutionService]）解耦，
 * 避免显示为“1 项任务正在运行”或在用户停止对话任务时误关 MCP 服务。
 *
 * 「停止后立刻重新启动」时，系统的销毁回调可能晚于新服务启动才到达。所以：
 * - 只有当前登记的实例（[instance]）才向宿主汇报销毁与拒绝；
 * - 汇报时带上启动自己的「代次」，宿主发现代次已过期就忽略。
 */
internal class McpServerForegroundService : Service() {
    private var foregroundActive = false
    private var lastStartId = 0
    /** 启动这次前台服务的服务代次；0 表示还没收到带令牌的启动意图。 */
    private var activeGeneration = 0
    /** onCreate 阶段还不知道代次：进入前台失败先记下，等 onStartCommand 拿到代次再汇报。 */
    private var rejectPendingReport = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.mcp_host_title),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        ensureForeground()
    }

    override fun onStartCommand(received: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // 启动令牌校验：与本仓前台服务启动约定一致，非本进程发出的启动意图直接停止
        if (received == null || received.getStringExtra(EXTRA_START_TOKEN) != START_TOKEN) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        activeGeneration = received.getIntExtra(EXTRA_GENERATION, 0)
        ensureForeground()
        if (rejectPendingReport && activeGeneration != 0) {
            rejectPendingReport = false
            if (instance === this) EtaMcpServerHost.onForegroundRejected(applicationContext, activeGeneration)
        }
        refreshOrStop()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // 过期实例的销毁回调不代表新服务被销毁，不能拿它去停掉刚启动的新服务
        if (instance === this) {
            instance = null
            EtaMcpServerHost.onForegroundDestroyed(applicationContext, activeGeneration)
        }
        foregroundActive = false
        super.onDestroy()
    }

    private fun ensureForeground() {
        if (foregroundActive) return
        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(this, EtaMcpServerHost.status.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            foregroundActive = true
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn("MCP foreground service start failed: type=${failure.safeLogType()}")
            if (activeGeneration != 0 && instance === this) {
                EtaMcpServerHost.onForegroundRejected(applicationContext, activeGeneration)
            } else {
                rejectPendingReport = true
            }
            if (lastStartId > 0) stopSelf(lastStartId) else stopSelf()
        }
    }

    private fun refreshOrStop() {
        // 读的是宿主的当前状态，不是某个历史时刻的快照：迟到的刷新不会按旧状态停掉新服务
        if (!EtaMcpServerHost.foregroundWanted()) {
            if (foregroundActive) {
                foregroundActive = false
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            // 启动在 IO 线程：退出前台后若已有新的 startForegroundService，无条件 stopSelf 会让系统判定未及时 startForeground 而崩溃；
            // 按 startId 停止时有新启动就保留服务，由随后的 onStartCommand 重新进入前台
            stopSelf(lastStartId)
        } else if (foregroundActive) {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(this, EtaMcpServerHost.status.value))
        }
    }

    companion object {
        internal const val CHANNEL_ID = "eta_mcp_server_foreground"
        internal const val NOTIFICATION_ID = 21_989
        private const val BRAND_COLOR = 0xFF4285F4.toInt()
        private const val EXTRA_START_TOKEN = "start_token"
        private const val EXTRA_GENERATION = "generation"
        private val START_TOKEN = UUID.randomUUID().toString()
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var instance: McpServerForegroundService? = null

        fun start(context: Context, generation: Int): Boolean = try {
            context.applicationContext.startForegroundService(startIntent(context, generation))
            true
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn("MCP foreground service rejected: type=${failure.safeLogType()}")
            false
        }

        /** 带启动令牌与代次的启动意图；对外可见仅供单测构造。 */
        internal fun startIntent(context: Context, generation: Int): Intent =
            Intent(context, McpServerForegroundService::class.java)
                .putExtra(EXTRA_START_TOKEN, START_TOKEN)
                .putExtra(EXTRA_GENERATION, generation)

        /** 当前登记的实例是否处于前台；供页面自检显示。 */
        internal fun isForegroundActive(): Boolean = instance?.foregroundActive == true

        fun refresh() {
            mainHandler.post { instance?.refreshOrStop() }
        }

        internal fun buildNotification(context: Context, status: EtaMcpServerHost.Status): Notification {
            val port = status.port ?: McpServerHostSettingsRepository.settings.value.port
            val endpointUrl = status.lanAddresses.firstOrNull()
                ?.let { "http://$it:$port/mcp" }
                ?: "http://127.0.0.1:$port/mcp"
            val openIntent = Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_MCP_SERVER_HOST)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            val openPending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val stopPending = PendingIntent.getBroadcast(
                context,
                NOTIFICATION_ID,
                Intent(context, McpServerActionReceiver::class.java).setAction(EtaMcpServerHost.ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(BRAND_COLOR)
                .setContentTitle(context.getString(R.string.mcp_host_fg_title))
                .setContentText(endpointUrl)
                .setContentIntent(openPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        context.getString(R.string.mcp_host_action_stop),
                        stopPending,
                    ).build(),
                )
                .build()
        }
    }
}
