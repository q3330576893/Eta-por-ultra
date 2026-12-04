package io.github.mangi.eta.agent.automation

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.mangi.eta.agent.voice.SpeechOssUpload
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.DiagnosticsAutoExport
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.repository.AutoBackupRunner
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 后台维护：自动备份、诊断包导出、语音上传重试。
 *
 * 这三件事以前只在进程活着的时候才有机会跑。国产 ROM 一清后台，[io.github.mangi.eta.agent.automation.AutoBackupAlarm]
 * 的闹钟会被省电策略推迟甚至清掉，备份就再也补不上；交给 WorkManager 之后，进程被杀、进 Doze
 * 也能在条件满足时补跑，且同一份活只会有一份排队（唯一任务名 + KEEP）。
 */
internal class EtaMaintenanceWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        var failed = false
        if (!runStep("auto_backup") { AutoBackupRunner.maybeRun(applicationContext) }) failed = true
        if (!runStep("diagnostics_export") { exportDiagnostics(applicationContext) }) failed = true
        if (!runStep("speech_upload_retry") { SpeechOssUpload(applicationContext).retryPending(applicationContext) }) {
            failed = true
        }
        if (!runStep("token_usage_prune") { pruneTokenUsage(applicationContext) }) failed = true
        return if (failed && runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
    }

    /** 单步失败不拖垮整轮：其他维护照跑，整体再交给 WorkManager 退避重试。 */
    private inline fun runStep(name: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        AndroidAgentLogger.warn("Maintenance step failed: $name type=${error.javaClass.simpleName}")
        false
    }

    companion object {
        private const val UNIQUE_NAME = "eta-maintenance"
        private const val MAX_ATTEMPTS = 3
        private const val PERIOD_HOURS = 6L
        private const val TOKEN_USAGE_RETENTION_MS = 90L * 24 * 60 * 60 * 1000

        /**
         * 排一轮周期维护。
         *
         * 只在主进程调用；重复调用不会重置已有排期（KEEP），进程每次启动都调一次即可。
         */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<EtaMaintenanceWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** 诊断包导出是同步文件 IO，挪到 IO 线程；其他两步本身是挂起函数。 */
        private suspend fun exportDiagnostics(context: Context) = withContext(Dispatchers.IO) {
            DiagnosticsAutoExport.refresh(context)
        }

        /** 用量台账只保留 90 天，避免表无限增长。 */
        private suspend fun pruneTokenUsage(context: Context) {
            EtaDatabase.get(context.applicationContext).tokenUsageDao()
                .pruneBefore(System.currentTimeMillis() - TOKEN_USAGE_RETENTION_MS)
        }
    }
}
