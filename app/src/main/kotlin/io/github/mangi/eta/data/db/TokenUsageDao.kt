package io.github.mangi.eta.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * 历史回填用的扁平投影行：一次查询把「消息里的用量列」和「会话的标题 / 模型」取出来，
 * 避免在仓库层做 N+1 查询。
 *
 * 与上游（eta-flat v4.4.0）的差异：本地 [ConversationMessageEntity] 没有
 * cache_write_tokens / step_count / llm_ms / tool_ms / ttft_ms / ttft_steps /
 * decode_ms / decode_tokens 这些列，因此这里改用本地真实存在的列：
 * request_duration_ms（≈ llm_ms）、first_token_ms（≈ ttft_ms）、
 * tool_duration_ms（≈ tool_ms）、request_count（≈ step_count）。
 */
data class BackfillTokenMessageRow(
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "conversation_title") val conversationTitle: String?,
    @ColumnInfo(name = "conversation_model_id") val conversationModelId: String?,
    @ColumnInfo(name = "conversation_updated_at") val conversationUpdatedAt: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "context_tokens") val contextTokens: Int?,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int?,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int?,
    @ColumnInfo(name = "reasoning_tokens") val reasoningTokens: Int?,
    @ColumnInfo(name = "cached_tokens") val cachedTokens: Int?,
    @ColumnInfo(name = "request_duration_ms") val requestDurationMs: Long?,
    @ColumnInfo(name = "first_token_ms") val firstTokenMs: Long?,
    @ColumnInfo(name = "tool_duration_ms") val toolDurationMs: Long?,
    @ColumnInfo(name = "request_count") val requestCount: Int?,
    @ColumnInfo(name = "type") val type: String,
)

/**
 * Token 用量台账的聚合查询入口。
 *
 * 命名说明：本地 [TokenUsageEntities] 里已存在 `TokenUsageDao`（负责写入 / 7 天汇总 /
 * 按模型占比 / 过期清理，被 [DataUsageScreen] 与维护任务使用）。本文件承载的是
 * 「Token 用量监控面板」需要的能力（全量读取、按时间窗读取、清空、历史回填），
 * 为避免与既有接口重名，这里使用 `TokenUsageLedgerDao`。
 *
 * 需要主控在 `EtaDatabase` 里注册：
 * ```
 * abstract fun tokenUsageLedgerDao(): TokenUsageLedgerDao
 * ```
 */
@Dao
interface TokenUsageLedgerDao {

    /** 追加一条台账；主键自增，不做去重（去重由仓库层按自然键完成）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(record: TokenUsageRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(records: List<TokenUsageRecordEntity>): List<Long>

    @Query("SELECT * FROM token_usage_records ORDER BY created_at ASC, id ASC")
    suspend fun allEntries(): List<TokenUsageRecordEntity>

    @Query("SELECT * FROM token_usage_records WHERE created_at >= :sinceMs ORDER BY created_at ASC, id ASC")
    suspend fun entriesSince(sinceMs: Long): List<TokenUsageRecordEntity>

    @Query("DELETE FROM token_usage_records")
    suspend fun clearAll(): Int

    @Query("SELECT COUNT(*) FROM token_usage_records")
    suspend fun count(): Int

    /**
     * 历史回填：把历史消息里已经落库的用量列投影出来。
     * 只取「至少有一项用量非空」的消息，避免把纯文本 / 工具消息带进来。
     */
    @Query(
        """
        SELECT
            m.id AS message_id,
            m.conversation_id AS conversation_id,
            c.title AS conversation_title,
            c.model_id AS conversation_model_id,
            c.updated_at AS conversation_updated_at,
            m.created_at AS created_at,
            m.context_tokens AS context_tokens,
            m.input_tokens AS input_tokens,
            m.output_tokens AS output_tokens,
            m.reasoning_tokens AS reasoning_tokens,
            m.cached_tokens AS cached_tokens,
            m.request_duration_ms AS request_duration_ms,
            m.first_token_ms AS first_token_ms,
            m.tool_duration_ms AS tool_duration_ms,
            m.request_count AS request_count,
            m.type AS type

        FROM conversation_messages m
        INNER JOIN conversations c ON c.id = m.conversation_id
        WHERE m.input_tokens IS NOT NULL
            OR m.output_tokens IS NOT NULL
            OR m.reasoning_tokens IS NOT NULL
            OR m.cached_tokens IS NOT NULL
            OR m.context_tokens IS NOT NULL
        ORDER BY m.created_at ASC, m.id ASC
        """,
    )
    suspend fun historicalUsageMessageRows(): List<BackfillTokenMessageRow>
}
