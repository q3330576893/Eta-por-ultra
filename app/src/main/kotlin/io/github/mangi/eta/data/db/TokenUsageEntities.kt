package io.github.mangi.eta.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/** 单次模型请求的用量记录；conversationId 允许为空（系统任务）。 */
@Entity(
    tableName = "token_usage_records",
    indices = [Index(value = ["created_at"])],
)
data class TokenUsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "conversation_id") val conversationId: String?,
    @ColumnInfo(name = "model_id") val modelId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** chat / system 等来源标记，便于未来按用途筛选。 */
    @ColumnInfo(name = "kind") val kind: String,
    @ColumnInfo(name = "context_tokens") val contextTokens: Int,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int,
    @ColumnInfo(name = "reasoning_tokens") val reasoningTokens: Int,
    @ColumnInfo(name = "cached_tokens") val cachedTokens: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
)

/** 用量汇总（一段时间窗口内）。 */
data class TokenUsageTotals(
    val requests: Int,
    val inputTokens: Int,
    val outputTokens: Int,
    val reasoningTokens: Int,
    val cachedTokens: Int,
)

/** 单模型用量占比（用于面板里的模型分布）。 */
data class TokenUsageModelShare(
    val modelId: String,
    val requests: Int,
    val inputTokens: Int,
    val outputTokens: Int,
)

@Dao
interface TokenUsageDao {
    @Insert
    suspend fun insert(record: TokenUsageRecordEntity): Long

    @Query("SELECT COUNT(*) AS requests, COALESCE(SUM(input_tokens), 0) AS inputTokens, COALESCE(SUM(output_tokens), 0) AS outputTokens, COALESCE(SUM(reasoning_tokens), 0) AS reasoningTokens, COALESCE(SUM(cached_tokens), 0) AS cachedTokens FROM token_usage_records WHERE created_at >= :sinceMs")
    suspend fun totalsSince(sinceMs: Long): TokenUsageTotals?

    @Query("SELECT model_id AS modelId, COUNT(*) AS requests, COALESCE(SUM(input_tokens), 0) AS inputTokens, COALESCE(SUM(output_tokens), 0) AS outputTokens FROM token_usage_records WHERE created_at >= :sinceMs GROUP BY model_id ORDER BY requests DESC LIMIT :limit")
    suspend fun byModelSince(sinceMs: Long, limit: Int): List<TokenUsageModelShare>

    @Query("DELETE FROM token_usage_records WHERE created_at < :beforeMs")
    suspend fun pruneBefore(beforeMs: Long): Int
}
