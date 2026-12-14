package io.github.mangi.eta.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.ConversationTokenBreakdown
import io.github.mangi.eta.data.repository.DailyTokenUsagePoint
import io.github.mangi.eta.data.repository.ModelTokenBreakdown
import io.github.mangi.eta.data.repository.TokenUsageDashboardSnapshot
import io.github.mangi.eta.data.repository.TokenUsageRepository
import io.github.mangi.eta.data.repository.TokenUsageTimeRange
import io.github.mangi.eta.data.repository.formatExactTokenCount
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaDesign
import io.github.mangi.eta.ui.components.EtaPreference
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroup
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusWarning
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Token 用量监控面板（移植自 eta-flat v4.4.0 的 `TokenUsageScreen`）。
 *
 * 与上游的差异（均为本地架构限制，不是功能删减）：
 * - 上游 `ScaffoldPage` / `GlassDialog` / `GlassTextField` → 本地 [MiuixScaffoldPage]、
 *   [EtaWindowDialog]、`BasicTextField`。
 * - 上游日预算存在 `AppearanceSettings.dailyTokenBudget`；本地 AppearanceSettings 没有该字段，
 *   改为复用已有的 [SettingsDataStore.setUsageBudget]（与「数据用量」页同一个预算）。
 * - 上游按 TTFT / 解码速度做 KPI；本地 [io.github.mangi.eta.ui.model.TokenUsageUi] 不含
 *   ttft/decode 字段，因此速度改用「输出 token ÷ 请求总耗时」推导，并明确标注为估算。
 * - 上游无成本字段；本地也没有模型定价表，成本由
 *   [io.github.mangi.eta.data.repository.TokenPricing] 的启发式价目表估算，未命中模型按 0 计。
 */
@Composable
internal fun TokenUsageScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    var selectedRange by remember { mutableStateOf(TokenUsageTimeRange.LAST_7_DAYS) }
    var snapshot by remember { mutableStateOf<TokenUsageDashboardSnapshot?>(null) }
    var breakdownTab by remember { mutableIntStateOf(0) }
    var selectedDayIndex by remember { mutableIntStateOf(-1) }
    var loading by remember { mutableStateOf(true) }
    var backfilling by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var budgetEnabled by remember { mutableStateOf(false) }
    var budgetDailyTokens by remember { mutableIntStateOf(0) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var autoBackfilled by remember { mutableStateOf(false) }

    // ActivityResult 回调里不能取 LocalContext.getResourceValue，先在这里取好。
    val exportSuccessText = stringResource(R.string.token_usage_export_success)
    val exportFailedText = stringResource(R.string.token_usage_export_failed)
    val backfillDoneTemplate = stringResource(R.string.token_usage_backfill_done)
    val clearedText = stringResource(R.string.token_usage_cleared_toast)

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = runCatching {
                withContext(Dispatchers.IO) {
                    TokenUsageRepository.exportCsv(context, selectedRange)
                }
            }.getOrNull()
            val ok = content != null && runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                } != null
            }.getOrDefault(false)
            Toast.makeText(context, if (ok) exportSuccessText else exportFailedText, Toast.LENGTH_SHORT).show()
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val content = runCatching {
                withContext(Dispatchers.IO) {
                    TokenUsageRepository.exportJson(context, selectedRange)
                }
            }.getOrNull()
            val ok = content != null && runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                } != null
            }.getOrDefault(false)
            Toast.makeText(context, if (ok) exportSuccessText else exportFailedText, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(selectedRange, reloadNonce) {
        loading = true
        if (!autoBackfilled) {
            // 首次进入时静默回填一次：老用户升级后立刻能看到历史曲线。
            runCatching { withContext(Dispatchers.IO) { TokenUsageRepository.backfillFromExistingConversations(context) } }
            autoBackfilled = true
        }
        val loaded = runCatching {
            withContext(Dispatchers.IO) { TokenUsageRepository.loadDashboardSnapshot(context, selectedRange) }
        }.getOrNull()
        val settings = runCatching { SettingsDataStore.settingsFlow().first() }.getOrNull()
        snapshot = loaded
        budgetEnabled = settings?.usageBudgetEnabled ?: false
        budgetDailyTokens = settings?.usageBudgetDailyTokens ?: 0
        selectedDayIndex = loaded?.dailyPoints?.indexOfLast { it.totalTokens > 0L }?.takeIf { it >= 0 }
            ?: (loaded?.dailyPoints?.lastIndex ?: -1)
        loading = false
    }

    val current = snapshot
    val todayTokens = current?.todayTotalTokens ?: 0L
    val dailyBudget = if (budgetEnabled) budgetDailyTokens.toLong() else 0L

    MiuixScaffoldPage(title = stringResource(R.string.token_usage_title), onBack = onBack) {
        item(key = "token-usage-range") {
            RangeSelectorRow(
                selected = selectedRange,
                onSelect = { range ->
                    if (range != selectedRange) {
                        selectedRange = range
                        breakdownTab = 0
                    }
                },
            )
        }
        item(key = "token-usage-budget") {
            DailyBudgetCard(
                todayTokens = todayTokens,
                dailyBudget = dailyBudget,
                onEditBudget = { showBudgetDialog = true },
            )
        }
        if (loading) {
            item(key = "token-usage-loading") {
                Text(
                    text = stringResource(R.string.token_usage_loading),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = EtaDesign.Space.XL),
                )
            }
        } else if (current == null || current.entryCount == 0) {
            item(key = "token-usage-empty") {
                Text(
                    text = stringResource(R.string.token_usage_empty_hint),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = EtaDesign.Space.XL),
                )
            }
        } else {
            item(key = "token-usage-kpi") {
                OverviewKpiGrid(current)
            }
            item(key = "token-usage-trend-title") {
                EtaPreferenceGroupTitle(text = stringResource(R.string.token_usage_daily_trend))
            }
            item(key = "token-usage-trend") {
                DailyTrendCard(
                    points = current.dailyPoints,
                    selectedIndex = selectedDayIndex,
                    onSelectIndex = { selectedDayIndex = it },
                )
            }
            item(key = "token-usage-distribution-title") {
                EtaPreferenceGroupTitle(text = stringResource(R.string.token_usage_distribution_title))
            }
            item(key = "token-usage-distribution") {
                DistributionCard(
                    modelRows = current.modelBreakdowns,
                    providerRows = current.providerBreakdowns,
                    tab = breakdownTab,
                    onTabChange = { breakdownTab = it },
                )
            }
            item(key = "token-usage-conversations-title") {
                EtaPreferenceGroupTitle(text = stringResource(R.string.token_usage_top_conversations))
            }
            item(key = "token-usage-conversations") {
                ConversationCard(current.topConversations)
            }
        }
        item(key = "token-usage-manage-title") {
            EtaPreferenceGroupTitle(text = stringResource(R.string.token_usage_manage_section))
        }
        item(key = "token-usage-manage") {
            EtaPreferenceGroup {
                EtaArrowPreference(
                    title = stringResource(
                        if (backfilling) R.string.token_usage_backfilling else R.string.token_usage_backfill_title,
                    ),
                    summary = stringResource(R.string.token_usage_backfill_summary),
                    enabled = !backfilling,
                    onClick = {
                        scope.launch {
                            backfilling = true
                            val added = runCatching {
                                withContext(Dispatchers.IO) {
                                    TokenUsageRepository.backfillFromExistingConversations(context)
                                }
                            }.getOrDefault(0)
                            backfilling = false
                            Toast.makeText(
                                context,
                                String.format(backfillDoneTemplate, added),
                                Toast.LENGTH_SHORT,
                            ).show()
                            reloadNonce++
                        }
                    },
                )
                EtaPreferenceDivider()
                EtaArrowPreference(
                    title = stringResource(R.string.token_usage_export_csv),
                    onClick = { exportCsvLauncher.launch("eta-token-usage.csv") },
                )
                EtaPreferenceDivider()
                EtaArrowPreference(
                    title = stringResource(R.string.token_usage_export_json),
                    onClick = { exportJsonLauncher.launch("eta-token-usage.json") },
                )
                EtaPreferenceDivider()
                EtaArrowPreference(
                    title = stringResource(R.string.token_usage_clear_title),
                    summary = stringResource(R.string.token_usage_clear_summary),
                    enabled = (current?.entryCount ?: 0) > 0,
                    onClick = { showClearDialog = true },
                )
            }
        }
    }

    if (showBudgetDialog) {
        BudgetDialog(
            enabled = budgetEnabled,
            dailyTokens = budgetDailyTokens,
            onDismiss = { showBudgetDialog = false },
            onSave = { enabled, tokens ->
                showBudgetDialog = false
                scope.launch {
                    withContext(Dispatchers.IO) { SettingsDataStore.setUsageBudget(enabled, tokens) }
                    budgetEnabled = enabled
                    budgetDailyTokens = tokens
                }
            },
        )
    }

    if (showClearDialog) {
        EtaWindowDialog(
            show = true,
            title = stringResource(R.string.token_usage_clear_title),
            summary = stringResource(R.string.token_usage_clear_confirm),
            onDismissRequest = { showClearDialog = false },
        ) {
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_delete),
                cancelText = stringResource(R.string.action_cancel),
                destructive = true,
                onCancel = { showClearDialog = false },
                onConfirm = {
                    showClearDialog = false
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { TokenUsageRepository.clearAll(context) } }
                        Toast.makeText(context, clearedText, Toast.LENGTH_SHORT).show()
                        reloadNonce++
                    }
                },
            )
        }
    }
}

// ─────────────────────────────────────────────────────────── 时间范围选择

@Composable
private fun RangeSelectorRow(
    selected: TokenUsageTimeRange,
    onSelect: (TokenUsageTimeRange) -> Unit,
) {
    val labels = listOf(
        TokenUsageTimeRange.TODAY to stringResource(R.string.token_usage_range_today),
        TokenUsageTimeRange.LAST_7_DAYS to stringResource(R.string.token_usage_range_7d),
        TokenUsageTimeRange.LAST_30_DAYS to stringResource(R.string.token_usage_range_30d),
        TokenUsageTimeRange.ALL to stringResource(R.string.token_usage_range_all),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDesign.Space.LG)
            .padding(top = EtaDesign.Space.MD, bottom = EtaDesign.Space.MD),
        horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
    ) {
        labels.forEach { (range, label) ->
            val active = range == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .background(
                        color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(EtaDesign.Radius.SM),
                    )
                    .clickable { onSelect(range) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (active) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────── 今日预算卡

@Composable
private fun DailyBudgetCard(
    todayTokens: Long,
    dailyBudget: Long,
    onEditBudget: () -> Unit,
) {
    val limited = dailyBudget > 0L
    val ratio = if (limited) (todayTokens.toFloat() / dailyBudget.toFloat()).coerceIn(0f, 1.5f) else 0f
    val barColor = when {
        !limited -> MiuixTheme.colorScheme.primary
        ratio >= 1f -> StatusError
        ratio >= 0.85f -> StatusWarning
        else -> MiuixTheme.colorScheme.primary
    }
    EtaPreferenceGroup {
        EtaPreference(
            title = stringResource(R.string.token_usage_budget_title),
            summary = if (limited) {
                stringResource(
                    R.string.token_usage_budget_progress,
                    formatExactTokenCount(todayTokens),
                    formatExactTokenCount(dailyBudget),
                )
            } else {
                stringResource(R.string.token_usage_budget_unlimited, formatExactTokenCount(todayTokens))
            },
            endActions = {
                EtaTextButton(
                    text = stringResource(R.string.token_usage_budget_edit),
                    onClick = onEditBudget,
                    minHeight = 30.dp,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                )
            },
            bottomAction = {
                Column(modifier = Modifier.fillMaxWidth().padding(top = EtaDesign.Space.SM)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .background(
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(3.dp),
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio.coerceAtMost(1f))
                                .height(6.dp)
                                .background(color = barColor, shape = RoundedCornerShape(3.dp)),
                        )
                    }
                }
            },
        )
    }
}

// ─────────────────────────────────────────────────────────── KPI 网格

@Composable
private fun OverviewKpiGrid(snapshot: TokenUsageDashboardSnapshot) {
    val rows = listOf(
        KpiData(
            label = stringResource(R.string.token_usage_kpi_total),
            value = compactTokenCount(snapshot.totalTokens),
            subValue = stringResource(
                R.string.token_usage_kpi_in_out,
                compactTokenCount(snapshot.totalPromptTokens),
                compactTokenCount(snapshot.outputTokens),
            ),
        ),
        KpiData(
            label = stringResource(R.string.token_usage_kpi_cache_hit),
            value = String.format(Locale.US, "%.1f%%", snapshot.cacheHitRatePercent),
            subValue = stringResource(
                R.string.token_usage_kpi_cached_saved,
                compactTokenCount(snapshot.cachedTokens),
            ),
        ),
        KpiData(
            label = stringResource(R.string.token_usage_kpi_speed),
            value = formatTokensPerSecond(snapshot.avgTokensPerSecond),
            subValue = stringResource(
                R.string.token_usage_kpi_requests,
                snapshot.totalRequests,
            ),
        ),
        KpiData(
            label = stringResource(R.string.token_usage_kpi_cost),
            value = formatEstimatedCost(snapshot.estimatedCostUsd),
            subValue = stringResource(R.string.token_usage_kpi_cost_sub),
        ),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDesign.Space.LG),
        verticalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM),
    ) {
        rows.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.SM)) {
                pair.forEach { data ->
                    KpiCard(data = data, modifier = Modifier.weight(1f))
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private data class KpiData(val label: String, val value: String, val subValue: String)

@Composable
private fun KpiCard(data: KpiData, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(
                color = MiuixTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(EtaDesign.Radius.MD),
            )
            .padding(EtaDesign.Space.MD),
    ) {
        Text(
            text = data.label,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = data.value,
            style = MiuixTheme.textStyles.title3,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = data.subValue,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ─────────────────────────────────────────────────────────── 每日趋势

@Composable
private fun DailyTrendCard(
    points: List<DailyTokenUsagePoint>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
) {
    val maxTotal = points.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
    val selected = points.getOrNull(selectedIndex)
    val trackColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val highlightColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val inputColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.55f)
    val cachedColor = MiuixTheme.colorScheme.primary
    val outputColor = MiuixTheme.colorScheme.secondaryContainer

    EtaPreferenceGroup {
        Column(modifier = Modifier.fillMaxWidth().padding(EtaDesign.Space.LG)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .pointerInput(points.size) {
                        detectTapGestures { offset ->
                            if (points.isEmpty()) return@detectTapGestures
                            val slot = size.width.toFloat() / points.size.toFloat()
                            val index = (offset.x / slot).toInt().coerceIn(0, points.lastIndex)
                            onSelectIndex(index)
                        }
                    },
            ) {
                if (points.isEmpty()) return@Canvas
                val slot = size.width / points.size.toFloat()
                val barWidth = (slot * 0.56f).coerceAtLeast(2f)
                val chartHeight = size.height
                points.forEachIndexed { index, point ->
                    val left = index * slot + (slot - barWidth) / 2f
                    if (index == selectedIndex) {
                        drawRect(
                            color = highlightColor,
                            topLeft = Offset(index * slot, 0f),
                            size = Size(slot, chartHeight),
                        )
                    }
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(left, 0f),
                        size = Size(barWidth, chartHeight),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f),
                    )
                    val total = point.totalTokens.toFloat()
                    if (total <= 0f) return@forEachIndexed
                    val fullHeight = chartHeight * (total / maxTotal.toFloat()).coerceIn(0f, 1f)
                    var cursor = chartHeight
                    fun segment(value: Long, color: Color) {
                        if (value <= 0L) return
                        val segmentHeight = fullHeight * (value.toFloat() / total)
                        cursor -= segmentHeight
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(left, cursor),
                            size = Size(barWidth, segmentHeight),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f),
                        )
                    }
                    segment(point.uncachedInputTokens, inputColor)
                    segment(point.cachedTokens, cachedColor)
                    segment(point.outputTokens, outputColor)
                }
            }
            Spacer(modifier = Modifier.height(EtaDesign.Space.SM))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EtaDesign.Space.MD),
            ) {
                LegendDot(color = inputColor, label = stringResource(R.string.token_usage_legend_input))
                LegendDot(color = cachedColor, label = stringResource(R.string.token_usage_legend_cached))
                LegendDot(color = outputColor, label = stringResource(R.string.token_usage_legend_output))
            }
            if (selected != null) {
                Spacer(modifier = Modifier.height(EtaDesign.Space.SM))
                Text(
                    text = stringResource(
                        R.string.token_usage_selected_day_detail,
                        selected.label,
                        compactTokenCount(selected.totalTokens),
                        compactTokenCount(selected.uncachedInputTokens),
                        compactTokenCount(selected.cachedTokens),
                        compactTokenCount(selected.outputTokens),
                        selected.requestCount,
                    ),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color = color, shape = RoundedCornerShape(4.dp)),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

// ─────────────────────────────────────────────────────────── 分布

@Composable
private fun DistributionCard(
    modelRows: List<ModelTokenBreakdown>,
    providerRows: List<ModelTokenBreakdown>,
    tab: Int,
    onTabChange: (Int) -> Unit,
) {
    val rows = if (tab == 0) modelRows else providerRows
    val maxTotal = rows.maxOfOrNull { it.totalTokens }?.coerceAtLeast(1L) ?: 1L
    EtaPreferenceGroup {
        Column(modifier = Modifier.fillMaxWidth().padding(EtaDesign.Space.LG)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(EtaDesign.Radius.SM),
                    )
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(
                    stringResource(R.string.token_usage_tab_models),
                    stringResource(R.string.token_usage_tab_providers),
                ).forEachIndexed { index, label ->
                    val active = index == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .background(
                                color = if (active) MiuixTheme.colorScheme.surface else Color.Transparent,
                                shape = RoundedCornerShape(EtaDesign.Radius.XS),
                            )
                            .clickable { onTabChange(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.footnote1,
                            color = if (active) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(EtaDesign.Space.MD))
            if (rows.isEmpty()) {
                Text(
                    text = stringResource(R.string.token_usage_no_records_range),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                rows.take(12).forEach { row ->
                    val ratio = (row.totalTokens.toFloat() / maxTotal.toFloat()).coerceIn(0f, 1f)
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = row.displayName,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(EtaDesign.Space.SM))
                            Text(
                                text = compactTokenCount(row.totalTokens),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .background(
                                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                    shape = RoundedCornerShape(3.dp),
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .height(5.dp)
                                    .background(
                                        color = MiuixTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(3.dp),
                                    ),
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = stringResource(
                                R.string.token_usage_row_meta,
                                row.secondaryLabel,
                                row.requestCount,
                                formatEstimatedCost(row.estimatedCostUsd),
                            ),
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────── Top 会话

@Composable
private fun ConversationCard(rows: List<ConversationTokenBreakdown>) {
    EtaPreferenceGroup {
        if (rows.isEmpty()) {
            EtaPreference(
                title = stringResource(R.string.token_usage_no_records_range),
                enabled = false,
            )
        } else {
            rows.forEachIndexed { index, row ->
                if (index > 0) EtaPreferenceDivider()
                EtaPreference(
                    title = "${index + 1}. ${row.title}",
                    summary = stringResource(
                        R.string.token_usage_conv_meta,
                        row.requestCount,
                        compactTokenCount(row.cachedTokens),
                    ),
                    endActions = {
                        Text(
                            text = "${compactTokenCount(row.totalTokens)} tok",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    },
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────── 预算弹窗

@Composable
private fun BudgetDialog(
    enabled: Boolean,
    dailyTokens: Int,
    onDismiss: () -> Unit,
    onSave: (Boolean, Int) -> Unit,
) {
    var switchOn by remember { mutableStateOf(enabled) }
    var text by remember { mutableStateOf(if (dailyTokens > 0) dailyTokens.toString() else "") }
    EtaWindowDialog(
        show = true,
        title = stringResource(R.string.token_usage_budget_dialog_title),
        summary = stringResource(R.string.token_usage_budget_dialog_summary),
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = EtaDesign.Space.SM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.token_usage_budget_title),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = switchOn,
                    onCheckedChange = { switchOn = it },
                )
            }
            Spacer(modifier = Modifier.height(EtaDesign.Space.SM))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MiuixTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(EtaDesign.Radius.SM),
                    )
                    .padding(horizontal = EtaDesign.Space.MD, vertical = EtaDesign.Space.MD),
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.token_usage_budget_input_hint),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter { it.isDigit() }.take(12) },
                    singleLine = true,
                    enabled = switchOn,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                    ),
                    cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(EtaDesign.Space.LG))
            MiuixDialogActions(
                confirmText = stringResource(R.string.action_save),
                cancelText = stringResource(R.string.action_cancel),
                onCancel = onDismiss,
                onConfirm = {
                    val parsed = text.toLongOrNull()?.coerceAtLeast(0L)?.coerceAtMost(Int.MAX_VALUE.toLong()) ?: 0L
                    onSave(switchOn && parsed > 0L, parsed.toInt())
                },
            )
        }
    }
}

// ─────────────────────────────────────────────────────────── 格式化

/** 面板用的紧凑数字：1.2K / 3.4M / 1.1B；小于一千按整数。 */
internal fun compactTokenCount(value: Long): String {
    val absolute = kotlin.math.abs(value)
    return when {
        absolute < 1_000L -> value.toString()
        absolute < 1_000_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        absolute < 1_000_000_000L -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        else -> String.format(Locale.US, "%.2fB", value / 1_000_000_000.0)
    }
}

private fun formatTokensPerSecond(value: Double?): String =
    if (value == null || value <= 0.0 || value.isNaN()) "—" else String.format(Locale.US, "%.1f tok/s", value)

private fun formatEstimatedCost(value: Double): String = when {
    value <= 0.0 -> "—"
    value < 0.01 -> String.format(Locale.US, "<$0.01")
    value < 1.0 -> String.format(Locale.US, "$%.3f", value)
    else -> String.format(Locale.US, "$%.2f", value)
}
