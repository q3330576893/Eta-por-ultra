package io.github.mangi.eta.core

import android.content.Context
import java.io.File

/**
 * 崩溃记录的只读视图。
 *
 * 早期这里自带一套 `UncaughtExceptionHandler` 与 `files/crash/` 目录，与 [CrashReportStore]
 * 形成两套目录、两套保留上限、同一次异常写两份文件的重复。现在落盘、通知、自救页与保留策略
 * 统一由 [CrashReportStore] 负责，本对象只保留诊断页需要的读取/清理入口，避免历史调用点改动。
 */
internal object CrashRecorder {

    /** 保留份数上限：与单一写入口 [CrashReportStore] 保持一致，避免两处上限各说各话。 */
    val MAX_KEPT: Int get() = CrashReportStore.MAX_REPORT_FILES

    /** 报告目录（内部存储），由 [CrashReportStore] 统一提供。 */
    fun directory(context: Context): File = CrashReportStore.reportDirectory(context)

    /** 崩溃记录，最新在前。 */
    fun records(context: Context): List<File> = CrashReportStore.listReports(context)

    fun latest(context: Context): File? = records(context).firstOrNull()

    fun clear(context: Context) = CrashReportStore.clearReports(context)
}
