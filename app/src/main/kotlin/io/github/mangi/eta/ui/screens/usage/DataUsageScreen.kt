package io.github.mangi.eta.ui.screens.usage

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageModelShare
import io.github.mangi.eta.data.db.TokenUsageTotals
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaSwitchPreference
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.text.BasicTextField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 数据占用快照，全部来自本地只读统计。 */
private data class DataUsageInfo(
    val version: String,
    val databaseBytes: Long,
    val conversations: Int,
    val messages: Int,
    val archiveRuns: Int,
    val tokenTotals: TokenUsageTotals? = null,
    val modelShares: List<TokenUsageModelShare> = emptyList(),
    val todayTotals: TokenUsageTotals? = null,
)

private enum class DataUsageAction { ClearArchive, ClearTokenUsage }

/** 设置 → 数据占用：看数据库体积与条数，并做一次性清理。 */
@Composable
internal fun DataUsageScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<DataUsageInfo?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<DataUsageAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refreshKey) {
        info = withContext(Dispatchers.IO) { loadDataUsage(context) }
    }
    val doneTemplate = stringResource(R.string.data_usage_done)
    val confirmText = when (pending) {
        DataUsageAction.ClearArchive -> stringResource(R.string.data_usage_clear_archive)
        DataUsageAction.ClearTokenUsage -> stringResource(R.string.data_usage_clear_tokens)
        null -> ""
    }
    val runAction: (DataUsageAction) -> Unit = { action ->
        if (!busy) {
            busy = true
            scope.launch {
                val removed = withContext(Dispatchers.IO) { clearDataUsage(context, action) }
                busy = false
                pending = null
                notice = String.format(doneTemplate, removed)
                refreshKey += 1
            }
        }
    }

    val current = info
    MiuixScaffoldPage(title = stringResource(R.string.data_usage_title), onBack = onBack) {
        item(key = "data-usage-info") {
            EtaPreferenceGroup {
                EtaPreference(
                    title = stringResource(R.string.data_usage_version),
                    summary = current?.version?.ifBlank { null } ?: "-",
                )
                EtaPreferenceDivider()
                EtaPreference(
                    title = stringResource(R.string.data_usage_database),
                    summary = formatBytes(current?.databaseBytes),
                )
                EtaPreferenceDivider()
                EtaPreference(
                    title = stringResource(R.string.data_usage_conversations),
                    summary = current?.let { stringResource(R.string.data_usage_count_value, it.conversations) } ?: "-",
                )
                EtaPreferenceDivider()
                EtaPreference(
                    title = stringResource(R.string.data_usage_messages),
                    summary = current?.let { stringResource(R.string.data_usage_count_value, it.messages) } ?: "-",
                )
                EtaPreferenceDivider()
                EtaPreference(
                    title = stringResource(R.string.data_usage_archive),
                    summary = current?.let { stringResource(R.string.data_usage_count_value, it.archiveRuns) } ?: "-",
                )
            }
        }
        item(key = "data-usage-tokens") {
            val totals = current?.tokenTotals
            EtaPreferenceGroup {
                EtaPreference(
                    title = stringResource(R.string.data_usage_token_title),
                    summary = if (totals == null || totals.requests == 0) {
                        stringResource(R.string.data_usage_token_empty)
                    } else {
                        stringResource(R.string.data_usage_token_requests_value, totals.requests)
                    },
                )
                if (totals != null && totals.requests > 0) {
                    EtaPreferenceDivider()
                    EtaPreference(
                        title = stringResource(R.string.data_usage_token_input),
                        summary = totals.inputTokens.toString(),
                    )
                    EtaPreferenceDivider()
                    EtaPreference(
                        title = stringResource(R.string.data_usage_token_output),
                        summary = totals.outputTokens.toString(),
                    )
                    EtaPreferenceDivider()
                    EtaPreference(
                        title = stringResource(R.string.data_usage_token_reasoning),
                        summary = totals.reasoningTokens.toString(),
                    )
                    EtaPreferenceDivider()
                    EtaPreference(
                        title = stringResource(R.string.data_usage_token_cached),
                        summary = totals.cachedTokens.toString(),
                    )
                }
                current?.modelShares?.take(6).orEmpty().forEach { share ->
                        EtaPreferenceDivider()
                        EtaPreference(
                            title = share.modelId,
                            summary = stringResource(R.string.data_usage_token_model_value, share.requests, share.inputTokens, share.outputTokens),
                        )
                    }
                }
            }
        item(key = "data-usage-token-actions") {
            EtaPreferenceGroup {
                EtaArrowPreference(
                    title = stringResource(R.string.data_usage_clear_tokens),
                    enabled = !busy && (current?.tokenTotals?.requests ?: 0) > 0,
                    onClick = { pending = DataUsageAction.ClearTokenUsage },
                )
            }
        }
        item(key = "data-usage-actions") {
            EtaPreferenceGroup {
                EtaArrowPreference(
                    title = stringResource(R.string.data_usage_clear_archive),
                    enabled = !busy,
                    onClick = { pending = DataUsageAction.ClearArchive },
                )
            }
        }
        notice?.let { message ->
            item(key = "data-usage-notice") {
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.body2,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(top = 12.dp),
                )
            }
        }
    }

    if (pending != null) {
        EtaWindowDialog(
            show = true,
            title = stringResource(R.string.data_usage_confirm_title),
            summary = stringResource(R.string.data_usage_confirm_message),
            onDismissRequest = { if (!busy) pending = null },
        ) {
            MiuixDialogActions(
                confirmText = confirmText,
                onCancel = { if (!busy) pending = null },
                onConfirm = { pending?.let(runAction) },
            )
        }
    }
}

private suspend fun loadDataUsage(context: Context): DataUsageInfo {
    val database = EtaDatabase.get(context)
    val databaseFile = context.getDatabasePath("eta.db")
    val bytes = listOf(
        databaseFile,
        File(databaseFile.path + "-wal"),
        File(databaseFile.path + "-shm"),
    ).sumOf { if (it.exists()) it.length() else 0L }
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrNull().orEmpty()
    val since7d = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
    val startOfToday = LocalDate.now(ZoneId.systemDefault()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val settings = runCatching { SettingsDataStore.settingsFlow().first() }.getOrNull()
    val (totals, shares, today) = withContext(Dispatchers.IO) {
        Triple(
            database.tokenUsageDao().totalsSince(since7d),
            database.tokenUsageDao().byModelSince(since7d, 8),
            database.tokenUsageDao().totalsSince(startOfToday),
        )
    }
    return DataUsageInfo(
        version = version,
        databaseBytes = bytes,
        conversations = database.conversationDao().conversationCount(),
        messages = database.conversationDao().messageCount(),
        archiveRuns = database.runtimeRunDao().archivedRunRows().size,
        tokenTotals = totals,
        modelShares = shares,
        todayTotals = today,
    )
}

private suspend fun clearDataUsage(context: Context, action: DataUsageAction): Int {
    val database = EtaDatabase.get(context)
    return when (action) {
        DataUsageAction.ClearArchive -> {
            val count = database.runtimeRunDao().archivedRunRows().size
            database.runtimeRunDao().deleteAllArchivedRuns()
            count
        }
        DataUsageAction.ClearTokenUsage -> database.tokenUsageDao().pruneBefore(0)
    }
}


private fun formatBytes(value: Long?): String {    if (value == null) return "-"
    return when {
        value >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", value / 1024.0 / 1024 / 1024)
        value >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", value / 1024.0 / 1024)
        value >= 1024L -> String.format(Locale.US, "%.1f KB", value / 1024.0)
        else -> value.toString() + " B"
    }
}
