package io.github.mangi.eta.agent.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.mangi.eta.R

/**
 * ETA-05：语音窗「隐藏（继续后台运行）」后的可见反馈。
 *
 * 通知里必须能区分两个动作：「打开」回到同一个 run，「停止」结束 run。
 * 服务销毁后保留原 run 的入口；通知描述进度或结果，不把已完成任务误报为仍在运行。
 */
internal class VoiceOverlayBackgroundNotice(private val service: Service) {
    private val mainHandler = Handler(Looper.getMainLooper())

    /** target 是 Runtime runId 或当前 process-local quick job 的标识。 */
    fun show(target: String?) {
        if (target == null) {
            clear()
            toast(R.string.eta_t05_voice_hidden_idle_toast)
            return
        }
        val manager = service.getSystemService(NotificationManager::class.java)
        if (manager == null || !manager.areNotificationsEnabled()) {
            toast(R.string.eta_t05_voice_hidden_toast)
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, service.getString(R.string.eta_t05_voice_channel), NotificationManager.IMPORTANCE_LOW),
        )
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            toast(R.string.eta_t05_voice_hidden_toast)
            return
        }
        runCatching { manager.notify(NOTIFICATION_ID, build(target)) }
            .onFailure { toast(R.string.eta_t05_voice_hidden_toast) }
    }

    /** 回到语音窗、停止 run 或 run 自然结束时收起反馈。 */
    fun clear() {
        runCatching { service.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    private fun targetIntent(action: String, target: String): Intent =
        Intent(service, EtaAssistantOverlayService::class.java)
            .setAction(action)
            // Extras do not participate in PendingIntent identity; data prevents old actions being retargeted.
            .setData(Uri.Builder().scheme("eta-voice").authority("task").appendPath(target).build())
            .putExtra(EtaAssistantOverlayService.EXTRA_NOTICE_TARGET, target)

    private fun build(target: String): Notification {
        val open = PendingIntent.getService(
            service,
            OPEN_REQUEST_CODE,
            targetIntent(EtaAssistantOverlayService.ACTION_SHOW, target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            service,
            STOP_REQUEST_CODE,
            targetIntent(EtaAssistantOverlayService.ACTION_STOP, target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(service.getString(R.string.eta_t05_voice_notice_title))
            .setContentText(service.getString(R.string.eta_t05_voice_notice_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            // 两个 action 的文案与语义不同：打开 = 接回原 run；停止 = 结束 run。
            .addAction(
                Notification.Action.Builder(
                    null,
                    service.getString(R.string.eta_t05_voice_notice_open),
                    open,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null,
                    service.getString(R.string.eta_t05_voice_notice_stop),
                    stop,
                ).build(),
            )
            .build()
    }

    private fun toast(textRes: Int) {
        mainHandler.post {
            runCatching { Toast.makeText(service, service.getString(textRes), Toast.LENGTH_SHORT).show() }
        }
    }

    private companion object {
        const val CHANNEL = "eta_voice_background"
        const val NOTIFICATION_ID = 0x4554A5
        const val OPEN_REQUEST_CODE = 0x4554A6
        const val STOP_REQUEST_CODE = 0x4554A7
    }
}
