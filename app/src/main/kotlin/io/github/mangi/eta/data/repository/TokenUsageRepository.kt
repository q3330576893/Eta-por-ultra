package io.github.mangi.eta.data.repository

import android.content.Context
import androidx.compose.runtime.Immutable
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageRecordEntity
import io.github.mangi.eta.data.db.toDomain
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** 面板的时间范围。 */
internal enum class TokenUsageTimeRange {
    TODAY,
    LAST_7_DAYS,
    LAST_30_DAYS,
    ALL,
}

/** 单日用量（堆叠柱状图的一个槽位）。 */
@Immutable
internal data class DailyTokenUsagePoint(
    val dayKey: String,
    val label: String,
    val uncachedInputTokens: Long,
    val cachedTokens: Long,
    val outputTokens: Long,
    val reasoningTokens: Long,
    val totalTokens: Long,
    val requestCount: Int,
)

/** 按模型 / 按供应商的分布行。 */
@Immutable
internal data class ModelTokenBreakdown(
    val key: String,
    val displayName: String,
    val secondaryLabel: String,
    val uncachedInputTokens: Long,
    val cachedTokens: Long,
    val outputTokens: Long,
    val totalTokens: Long,
    val requestCount: Int,
    val estimatedCostUsd: Double,
)

/** 会话维度的 Top 列表行。 */
@Immutable
internal data class ConversationTokenBreakdown(
    val conversationId: String,
    val title: String,
    val totalTokens: Long,
    val cachedTokens: Long,
    val requestCount: Int,
    val lastTimestampMs: Long,
)

/** 面板一次性读取的全部数据。 */
@Immutable
internal data class TokenUsageDashboardSnapshot(
    val range: TokenUsageTimeRange,
    val entryCount: Int,
    val todayTotalTokens: Long,
    val totalTokens: Long,
    val totalPromptTokens: Long,
    val uncachedInputTokens: Long,
    val cachedTokens: Long,
    val outputTokens: Long,
    val reasoningTokens: Long,
    val cacheHitRatePercent: Float,
    val totalRequests: Long,
    val totalDurationMs: Long,
    val avgTokensPerSecond: Double?,
    val estimatedCostUsd: Double,
    val dailyPoints: List<DailyTokenUsagePoint>,
    val modelBreakdowns: List<ModelTokenBreakdown>,
    val providerBreakdowns: List<ModelTokenBreakdown>,
    val topConversations: List<ConversationTokenBreakdown>,
)

/**
 * 成本估算：本地没有模型定价表（ProviderModelEntity / Model 都没有价格列，设置里也没有），
 * 因此这里按「模型名族 + 已知公开价」做一张只读的启发式价目表。
 * 命中不到时按 0 计，面板上会标注为「估算」。
 *
 * 单位：美元 / 每百万 token。
 */
internal object TokenPricing {

    private data class Price(
        val inputPerMillion: Double,
        val cachedInputPerMillion: Double,
        val outputPerMillion: Double,
    )

    private val DEFAULT = Price(inputPerMillion = 0.0, cachedInputPerMillion = 0.0, outputPerMillion = 0.0)

    /** 按「模型 id 里包含的关键字」匹配，顺序敏感：先匹配更具体的。 */
    private val TABLE: List<Pair<String, Price>> = listOf(
        "opus" to Price(15.0, 1.5, 75.0),
        "sonnet" to Price(3.0, 0.3, 15.0),
        "haiku" to Price(0.8, 0.08, 4.0),
        "gpt-4o-mini" to Price(0.15, 0.075, 0.6),
        "gpt-4o" to Price(2.5, 1.25, 10.0),
        "gpt-4.1-mini" to Price(0.4, 0.1, 1.6),
        "gpt-4.1" to Price(2.0, 0.5, 8.0),
        "gpt-5" to Price(1.25, 0.125, 10.0),
        "o3-mini" to Price(1.1, 0.55, 4.4),
        "o3" to Price(2.0, 0.5, 8.0),
        "o4-mini" to Price(1.1, 0.275, 4.4),
        "gemini-2.5-pro" to Price(1.25, 0.31, 10.0),
        "gemini-2.5-flash" to Price(0.3, 0.075, 2.5),
        "gemini" to Price(0.5, 0.125, 1.5),
        "deepseek-reasoner" to Price(0.55, 0.14, 2.19),
        "deepseek" to Price(0.27, 0.07, 1.1),
        "qwen" to Price(0.4, 0.1, 1.2),
        "glm" to Price(0.6, 0.15, 2.2),
        "kimi" to Price(0.6, 0.15, 2.5),
        "grok" to Price(2.0, 0.5, 10.0),
    )

    private fun priceFor(modelId: String): Price {
        val key = modelId.lowercase(Locale.US)
        return TABLE.firstOrNull { key.contains(it.first) }?.second ?: DEFAULT
    }

    fun estimateUsd(modelId: String, uncachedInputTokens: Long, cachedTokens: Long, outputTokens: Long): Double {
        val price = priceFor(modelId)
        val perMillion = 1_000_000.0
        return (
            uncachedInputTokens.coerceAtLeast(0) * price.inputPerMillion +
                cachedTokens.coerceAtLeast(0) * price.cachedInputPerMillion +
                outputTokens.coerceAtLeast(0) * price.outputPerMillion
            ) / perMillion
    }

    /** 价格表是否覆盖该模型（面板据此提示「估算」是否可信）。 */
    fun isKnown(modelId: String): Boolean = priceFor(modelId) !== DEFAULT
}

/**
 * Token 用量台账仓库：写入、历史回填、面板快照、CSV / JSON 导出、清空。
 *
 * 与上游（eta-flat v4.4.0）的适配点：
 * - 上游实体 `TokenUsageEntity`（token_usage_ledger，含 entryKey / dayKey / providerName /
 *   cacheWriteTokens / stepCount / ttftMs / decodeMs …）在本地不存在；本地实体是
 *   [TokenUsageRecordEntity]（token_usage_records，只有 conversation_id / model_id /
 *   created_at / kind / context / input / output / reasoning / cached / duration）。
 *   因此：日键、供应商、缓存写入量、步数、TTFT、解码速度都在读取时按需推导，
 *   不再落库。
 * - 上游用 entryKey 做幂等；本地没有该列，改为「自然键去重」：写入前读出现有台账，
 *   用 [naturalKeyOf] 建集合，只插入未出现过的记录。
 */
internal object TokenUsageRepository {

    private val DAY_KEY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val SHORT_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd", Locale.US)

    private const val KIND_CHAT = "chat"
    private const val KIND_BACKFILL = "backfill"
    private const val UNKNOWN = "unknown"

    // ---------------------------------------------------------------- 写入

    /**
     * 把一次运行产生的消息里的用量写进台账。
     *
     * @return 实际新增的条数（幂等：重复调用返回 0）。
     */
    suspend fun recordMessages(
        context: Context,
        conversationId: String,
        conversationTitle: String,
        providerId: String,
        providerName: String,
        modelId: String,
        modelName: String,
        messages: List<AgentChatMessageUi>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Int {
        if (conversationId.isBlank()) return 0
        val records = buildRecordsFromMessages(
            conversationId = conversationId,
            modelId = modelId.ifBlank { UNKNOWN },
            messages = messages,
            fallbackTimestampMs = nowMs,
        )
        if (records.isEmpty()) return 0
        return insertDeduplicated(context, records)
    }

    /**
     * 单次运行用量落台账：本地采集点。
     *
     * 上游在 run 结束后用 `recordMessages(conversationId, messages, …)` 传整条消息列表；
     * 本地 `AgentEvent.UsageReceived` 只带「整轮累计用量」这一个 `TokenUsageUi`，
     * 因此这里提供单条入口，由 `AgentAppState` 在 `AgentEvent.UsageReceived` 处理里调用
     * （替换原先直接写 `tokenUsageDao()` 的那一段）。
     *
     * 幂等：同一自然键（会话 + 时间戳 + 模型 + 四项用量）重复调用只入库一条。
     */
    suspend fun recordUsage(
        context: Context,
        conversationId: String,
        modelId: String,
        usage: TokenUsageUi,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        if (usage.isEmpty || conversationId.isBlank()) return 0
        val record = toRecord(
            conversationId = conversationId,
            modelId = modelId,
            usage = usage,
            timestampMs = nowMs.coerceAtLeast(0L),
        )
        return insertDeduplicated(context, listOf(record))
    }

    /**
     * 历史回填：扫描本地聊天记录里已经落库的用量列，补齐台账。
     * 幂等（自然键去重），可以反复点。
     */
    suspend fun backfillFromExistingConversations(
        context: Context,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        val database = EtaDatabase.get(context)
        val ledgerDao = database.tokenUsageLedgerDao()
        val rows = ledgerDao.historicalUsageMessageRows()
        if (rows.isEmpty()) return 0
        // 防双计：AgentAppState 在每轮用量事件时已经按「当前时间戳」写过 kind=chat 的台账行；
        // 凡是已经有台账行的会话，跳过其历史消息，避免同一份用量被实时行 + 回填行各记一遍。
        // 对「升级前没有任何实时行」的旧会话，回填仍是唯一的来源，因此不影响升级用户。
        val alreadyLedgered = ledgerDao.allEntries()
            .mapNotNull { it.conversationId }
            .toHashSet()
        val records = rows
            .filter { it.conversationId !in alreadyLedgered }
            .map { row ->
            val timestampMs = row.createdAt.takeIf { it > 0L }
                ?: row.conversationUpdatedAt.takeIf { it > 0L }
                ?: nowMs
            TokenUsageRecordEntity(
                conversationId = row.conversationId,
                modelId = row.conversationModelId?.takeIf { it.isNotBlank() } ?: UNKNOWN,
                createdAt = timestampMs,
                kind = KIND_BACKFILL,
                contextTokens = (row.contextTokens ?: 0).coerceAtLeast(0),
                inputTokens = (row.inputTokens ?: 0).coerceAtLeast(0),
                outputTokens = (row.outputTokens ?: 0).coerceAtLeast(0),
                reasoningTokens = (row.reasoningTokens ?: 0).coerceAtLeast(0),
                cachedTokens = (row.cachedTokens ?: 0).coerceAtLeast(0),
                durationMs = (row.requestDurationMs ?: 0L).coerceAtLeast(0L),
            )
        }.filter { it.inputTokens > 0 || it.outputTokens > 0 || it.reasoningTokens > 0 || it.cachedTokens > 0 }
        if (records.isEmpty()) return 0
        return insertDeduplicated(context, records)
    }

    /** 清空台账（不动聊天记录）。 */
    suspend fun clearAll(context: Context): Int = EtaDatabase.get(context).tokenUsageLedgerDao().clearAll()

    // ---------------------------------------------------------------- 读取

    suspend fun loadDashboardSnapshot(
        context: Context,
        range: TokenUsageTimeRange,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): TokenUsageDashboardSnapshot {
        val database = EtaDatabase.get(context)
        val entries = database.tokenUsageLedgerDao().allEntries()
        val providerIndex = runCatching {
            database.providerDao().providers().map { it.toDomain() }
        }.getOrDefault(emptyList())
        val conversationTitles = runCatching {
            database.conversationDao().conversationEntityRows().associate { it.id to it.title }
        }.getOrDefault(emptyMap())
        return buildDashboardSnapshot(
            entries = entries,
            range = range,
            nowMs = nowMs,
            zoneId = zoneId,
            providerIndex = providerIndex,
            conversationTitles = conversationTitles,
        )
    }

    /** 导出当前时间范围的台账为 CSV 文本。 */
    suspend fun exportCsv(
        context: Context,
        range: TokenUsageTimeRange,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val entries = filteredEntries(context, range, nowMs, zoneId)
        return formatCsv(entries)
    }

    /** 导出当前时间范围的台账为 JSON 文本。 */
    suspend fun exportJson(
        context: Context,
        range: TokenUsageTimeRange,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val entries = filteredEntries(context, range, nowMs, zoneId)
        return formatJson(entries)
    }

    private suspend fun filteredEntries(
        context: Context,
        range: TokenUsageTimeRange,
        nowMs: Long,
        zoneId: ZoneId,
    ): List<TokenUsageRecordEntity> {
        val all = EtaDatabase.get(context).tokenUsageLedgerDao().allEntries()
        return filterEntriesForRange(all, range, nowMs, zoneId)
    }

    // ---------------------------------------------------------------- 内部：消息 → 记录

    internal fun buildRecordsFromMessages(
        conversationId: String,
        modelId: String,
        messages: List<AgentChatMessageUi>,
        fallbackTimestampMs: Long,
    ): List<TokenUsageRecordEntity> = messages.mapNotNull { message ->
        when (message) {
            is AgentMessageUi -> {
                if (message.isStreaming) return@mapNotNull null
                val usage = message.usage ?: return@mapNotNull null
                if (usage.isEmpty) return@mapNotNull null
                toRecord(
                    conversationId = conversationId,
                    modelId = modelId,
                    usage = usage,
                    timestampMs = message.createdAt.takeIf { it > 0L } ?: fallbackTimestampMs,
                )
            }
            // 本地 SystemNoticeMessageUi 没有 usage 字段，用户消息也不带用量。
            else -> null
        }
    }

    internal fun toRecord(
        conversationId: String,
        modelId: String,
        usage: TokenUsageUi,
        timestampMs: Long,
    ): TokenUsageRecordEntity = TokenUsageRecordEntity(
        conversationId = conversationId,
        modelId = modelId.ifBlank { UNKNOWN },
        createdAt = timestampMs.coerceAtLeast(0L),
        kind = KIND_CHAT,
        contextTokens = (usage.contextTokens ?: 0).coerceAtLeast(0),
        inputTokens = (usage.inputTokens ?: 0).coerceAtLeast(0),
        outputTokens = (usage.outputTokens ?: 0).coerceAtLeast(0),
        reasoningTokens = (usage.reasoningTokens ?: 0).coerceAtLeast(0),
        cachedTokens = (usage.cachedTokens ?: 0).coerceAtLeast(0),
        durationMs = (usage.requestDurationMs ?: 0L).coerceAtLeast(0L),
    )

    /**
     * 自然键：本地没有 entryKey 列，用「会话 + 时间戳 + 模型 + 四个用量值」拼一个稳定键。
     * 同一回合重复上报、以及历史回填重复执行都会命中同一个键。
     */
    internal fun naturalKeyOf(record: TokenUsageRecordEntity): String = buildString {
        append(record.conversationId ?: "")
        append('|').append(record.createdAt)
        append('|').append(record.modelId)
        append('|').append(record.inputTokens)
        append('|').append(record.outputTokens)
        append('|').append(record.reasoningTokens)
        append('|').append(record.cachedTokens)
    }

    private suspend fun insertDeduplicated(
        context: Context,
        records: List<TokenUsageRecordEntity>,
    ): Int {
        val dao = EtaDatabase.get(context).tokenUsageLedgerDao()
        val existing = dao.allEntries().mapTo(HashSet()) { naturalKeyOf(it) }
        val fresh = records.filter { existing.add(naturalKeyOf(it)) }
        if (fresh.isEmpty()) return 0
        val inserted = dao.insertAllIgnore(fresh)
        return inserted.count { it != -1L }
    }

    // ---------------------------------------------------------------- 内部：聚合

    internal fun buildDashboardSnapshot(
        entries: List<TokenUsageRecordEntity>,
        range: TokenUsageTimeRange,
        nowMs: Long,
        zoneId: ZoneId,
        providerIndex: List<ProviderSetting> = emptyList(),
        conversationTitles: Map<String, String> = emptyMap(),
    ): TokenUsageDashboardSnapshot {
        val todayKey = dayKeyForTimestamp(nowMs, zoneId)
        val filtered = filterEntriesForRange(entries, range, nowMs, zoneId)
        val providerByModel = modelProviderIndex(providerIndex)

        var totalPrompt = 0L
        var totalCached = 0L
        var totalOutput = 0L
        var totalReasoning = 0L
        var totalDuration = 0L
        var todayTotal = 0L

        filtered.forEach { entry ->
            val prompt = entry.inputTokens.toLong()
            val cached = entry.cachedTokens.toLong()
            val output = entry.outputTokens.toLong()
            totalPrompt += prompt
            totalCached += cached
            totalOutput += output
            totalReasoning += entry.reasoningTokens.toLong()
            totalDuration += entry.durationMs
            if (dayKeyForTimestamp(entry.createdAt, zoneId) == todayKey) {
                todayTotal += prompt + output
            }
        }

        val uncachedInput = (totalPrompt - totalCached).coerceAtLeast(0L)
        val totalTokens = totalPrompt + totalOutput
        val cacheHitRate = if (totalPrompt > 0L) {
            (totalCached.toDouble() / totalPrompt.toDouble() * 100.0).toFloat().coerceIn(0f, 100f)
        } else {
            0f
        }
        val avgTps = if (totalDuration > 0L && totalOutput > 0L) {
            totalOutput * 1000.0 / totalDuration.toDouble()
        } else {
            null
        }

        val modelBreakdowns = aggregateBreakdowns(
            entries = filtered,
            keyOf = { it.modelId.ifBlank { UNKNOWN } },
            labelOf = { key -> providerByModel[key]?.modelName ?: key },
            secondaryOf = { key -> providerByModel[key]?.providerName ?: UNKNOWN },
        )
        val providerBreakdowns = aggregateBreakdowns(
            entries = filtered,
            keyOf = { providerByModel[it.modelId.ifBlank { UNKNOWN }]?.providerName ?: UNKNOWN },
            labelOf = { it },
            // 供应商维度的次标签：该供应商下命中的不同模型数（纯数字，避免把英文文案塞进本地化 UI）。
            secondaryOf = { key ->
                filtered
                    .filter { e -> (providerByModel[e.modelId.ifBlank { UNKNOWN }]?.providerName ?: UNKNOWN) == key }
                    .map { e -> e.modelId.ifBlank { UNKNOWN } }
                    .distinct()
                    .size
                    .toString()
            },
        )

        val topConversations = filtered
            .filter { !it.conversationId.isNullOrBlank() }
            .groupBy { it.conversationId!! }
            .map { (conversationId, items) ->
                ConversationTokenBreakdown(
                    conversationId = conversationId,
                    title = conversationTitles[conversationId]?.takeIf { it.isNotBlank() }
                        ?: conversationId.take(8),
                    totalTokens = items.sumOf { it.inputTokens.toLong() + it.outputTokens.toLong() },
                    cachedTokens = items.sumOf { it.cachedTokens.toLong() },
                    requestCount = items.size,
                    lastTimestampMs = items.maxOf { it.createdAt },
                )
            }
            .sortedByDescending { it.totalTokens }
            .take(10)

        return TokenUsageDashboardSnapshot(
            range = range,
            entryCount = filtered.size,
            todayTotalTokens = todayTotal,
            totalTokens = totalTokens,
            totalPromptTokens = totalPrompt,
            uncachedInputTokens = uncachedInput,
            cachedTokens = totalCached,
            outputTokens = totalOutput,
            reasoningTokens = totalReasoning,
            cacheHitRatePercent = cacheHitRate,
            totalRequests = filtered.size.toLong(),
            totalDurationMs = totalDuration,
            avgTokensPerSecond = avgTps,
            estimatedCostUsd = modelBreakdowns.sumOf { it.estimatedCostUsd },
            dailyPoints = buildDailyPoints(filtered, range, nowMs, zoneId),
            modelBreakdowns = modelBreakdowns,
            providerBreakdowns = providerBreakdowns,
            topConversations = topConversations,
        )
    }

    internal fun filterEntriesForRange(
        entries: List<TokenUsageRecordEntity>,
        range: TokenUsageTimeRange,
        nowMs: Long,
        zoneId: ZoneId,
    ): List<TokenUsageRecordEntity> {
        if (range == TokenUsageTimeRange.ALL) return entries
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val startDate = when (range) {
            TokenUsageTimeRange.TODAY -> today
            TokenUsageTimeRange.LAST_7_DAYS -> today.minusDays(6)
            TokenUsageTimeRange.LAST_30_DAYS -> today.minusDays(29)
            TokenUsageTimeRange.ALL -> today
        }
        val startKey = startDate.format(DAY_KEY_FORMATTER)
        return entries.filter { dayKeyForTimestamp(it.createdAt, zoneId) >= startKey }
    }

    internal fun formatCsv(entries: List<TokenUsageRecordEntity>): String = buildString {
        appendLine(
            "created_at,day_key,conversation_id,model_id,kind,context_tokens," +
                "input_tokens,cached_tokens,output_tokens,reasoning_tokens,total_tokens,duration_ms",
        )
        entries.forEach { entry ->
            append(csvCell(entry.createdAt.toString())).append(',')
            append(csvCell(dayKeyForTimestamp(entry.createdAt, ZoneId.systemDefault()))).append(',')
            append(csvCell(entry.conversationId.orEmpty())).append(',')
            append(csvCell(entry.modelId)).append(',')
            append(csvCell(entry.kind)).append(',')
            append(csvCell(entry.contextTokens.toString())).append(',')
            append(csvCell(entry.inputTokens.toString())).append(',')
            append(csvCell(entry.cachedTokens.toString())).append(',')
            append(csvCell(entry.outputTokens.toString())).append(',')
            append(csvCell(entry.reasoningTokens.toString())).append(',')
            append(csvCell((entry.inputTokens + entry.outputTokens).toString())).append(',')
            append(csvCell(entry.durationMs.toString()))
            appendLine()
        }
    }

    internal fun formatJson(entries: List<TokenUsageRecordEntity>): String {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("createdAt", entry.createdAt)
                    .put("conversationId", entry.conversationId.orEmpty())
                    .put("modelId", entry.modelId)
                    .put("kind", entry.kind)
                    .put("contextTokens", entry.contextTokens)
                    .put("inputTokens", entry.inputTokens)
                    .put("cachedTokens", entry.cachedTokens)
                    .put("outputTokens", entry.outputTokens)
                    .put("reasoningTokens", entry.reasoningTokens)
                    .put("totalTokens", entry.inputTokens + entry.outputTokens)
                    .put("durationMs", entry.durationMs),
            )
        }
        return JSONObject().put("count", entries.size).put("entries", array).toString(2)
    }

    // ---------------------------------------------------------------- 内部：小工具

    private data class ModelProviderInfo(val providerName: String, val modelName: String)

    private fun modelProviderIndex(providers: List<ProviderSetting>): Map<String, ModelProviderInfo> {
        val index = HashMap<String, ModelProviderInfo>()
        providers.forEach { provider ->
            provider.models.forEach { model ->
                val info = ModelProviderInfo(
                    providerName = provider.name.ifBlank { provider.id },
                    modelName = model.displayName.ifBlank { model.modelId },
                )
                index[model.modelId] = info
                index[model.id] = info
            }
        }
        return index
    }

    private fun aggregateBreakdowns(
        entries: List<TokenUsageRecordEntity>,
        keyOf: (TokenUsageRecordEntity) -> String,
        labelOf: (String) -> String,
        secondaryOf: (String) -> String,
    ): List<ModelTokenBreakdown> = entries
        .groupBy(keyOf)
        .map { (key, items) ->
            val prompt = items.sumOf { it.inputTokens.toLong() }
            val cached = items.sumOf { it.cachedTokens.toLong() }
            val output = items.sumOf { it.outputTokens.toLong() }
            ModelTokenBreakdown(
                key = key,
                displayName = labelOf(key),
                secondaryLabel = secondaryOf(key),
                uncachedInputTokens = (prompt - cached).coerceAtLeast(0L),
                cachedTokens = cached,
                outputTokens = output,
                totalTokens = prompt + output,
                requestCount = items.size,
                estimatedCostUsd = TokenPricing.estimateUsd(key, (prompt - cached).coerceAtLeast(0L), cached, output),
            )
        }
        .sortedByDescending { it.totalTokens }

    private fun buildDailyPoints(
        entries: List<TokenUsageRecordEntity>,
        range: TokenUsageTimeRange,
        nowMs: Long,
        zoneId: ZoneId,
    ): List<DailyTokenUsagePoint> {
        val grouped = entries.groupBy { dayKeyForTimestamp(it.createdAt, zoneId) }
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val keys: List<String> = when (range) {
            TokenUsageTimeRange.TODAY -> listOf(today.format(DAY_KEY_FORMATTER))
            TokenUsageTimeRange.LAST_7_DAYS -> (6 downTo 0).map {
                today.minusDays(it.toLong()).format(DAY_KEY_FORMATTER)
            }
            TokenUsageTimeRange.LAST_30_DAYS -> (29 downTo 0).map {
                today.minusDays(it.toLong()).format(DAY_KEY_FORMATTER)
            }
            TokenUsageTimeRange.ALL -> grouped.keys.sorted().takeLast(30)
        }
        return keys.map { key ->
            val items = grouped[key].orEmpty()
            val prompt = items.sumOf { it.inputTokens.toLong() }
            val cached = items.sumOf { it.cachedTokens.toLong() }
            val output = items.sumOf { it.outputTokens.toLong() }
            DailyTokenUsagePoint(
                dayKey = key,
                label = runCatching { LocalDate.parse(key).format(SHORT_DAY_FORMATTER) }.getOrDefault(key),
                uncachedInputTokens = (prompt - cached).coerceAtLeast(0L),
                cachedTokens = cached,
                outputTokens = output,
                reasoningTokens = items.sumOf { it.reasoningTokens.toLong() },
                totalTokens = prompt + output,
                requestCount = items.size,
            )
        }
    }

    private fun dayKeyForTimestamp(ms: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(ms).atZone(zoneId).toLocalDate().format(DAY_KEY_FORMATTER)

    private fun csvCell(raw: String): String = "\"" + raw.replace("\"", "\"\"") + "\""
}

/** 面板里用到的整数格式化（与 DataUsageScreen 的展示口径一致）。 */
internal fun formatExactTokenCount(tokens: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(tokens)
