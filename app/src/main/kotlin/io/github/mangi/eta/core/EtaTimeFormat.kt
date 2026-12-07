package io.github.mangi.eta.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 统一的本地时间展示格式（诊断包、崩溃报告、行为审计共用，避免各处各写一份）。 */
internal fun formatLocalTimestamp(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(millis))
