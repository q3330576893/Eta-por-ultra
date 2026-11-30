package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.model.AgentContextSnapshot
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.eta.ui.model.AgentChatUiState
import io.github.mangi.eta.ui.model.ResumableRunUiState
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi

/**
 * ETA-06：checkpoint / 会话恢复的批量归约。
 *
 * 恢复原本是「在 Main 上按 run 逐条走一遍投影 → 每次 publishReplay 都写会话状态 + 重排摘要」，
 * 一个 N 条消息的 checkpoint 会触发 N 次整表复制。这里把它拆成两段：
 *
 * 1. [project] 是**纯函数**，可以在 `Dispatchers.Default` 上按 run/会话折叠出最终投影，
 *    期间不碰 Compose state、不写草稿、不动持久化；
 * 2. [commit] 只在 Main 跑一次，把所有会话的最终状态一次性换上去（[write] 只调用一次）。
 *
 * 取消/异常安全：投影阶段抛错或取消时还没有任何写入，恢复不会留下半成品；
 * 幂等：投影结果与当前状态相等时不写入，重复恢复的写入次数是 0。
 */
internal object AgentCheckpointRestoreReducer {

    /** 中断回复的兜底文案；由调用方把资源字符串传进来，这条路径不碰 Context。 */
    const val INTERRUPTED_REWRITE_NOTICE: String = "重新生成已中断，原回复已保留。"

    private const val COMPACTION_INTERRUPTED_NOTICE: String = "上下文压缩已中断"

    /**
     * 一条待恢复的轨迹。completed 的轨迹带上它的终态 [result]，
     * 这样「投影 checkpoint → 合并结果」在同一个 reducer 里按 run 顺序完成（与旧实现顺序一致）。
     */
    internal data class Trace(
        val runId: String,
        val conversationId: String,
        val interrupted: Boolean,
        val events: List<AgentEvent> = emptyList(),
        val operation: String = AgentRuntimeWire.OP_CHAT,
        val transcript: List<AgentModelClient.ConversationMessage> = emptyList(),
        val contextSnapshot: AgentContextSnapshot? = null,
        val rewriteTargetMessageId: String? = null,
        val updatedAt: Long = 0L,
        val result: AgentRuntimeWire.RunResult? = null,
        val promptSupplement: AgentUiHandoffPayload.Supplement? = null,
        val supplements: List<AgentUiHandoffPayload.Supplement> = emptyList(),
        val hasCheckpoint: Boolean = true,
    )

    /** 恢复进行到一半被打断时，UI 要补的「可以接着跑」提示。 */
    internal data class ResumableHint(val conversationId: String, val hint: ResumableRunUiState)

    /** 恢复流程里没被任何 run 认领的重写占位，按中断收尾。 */
    internal data class OrphanRewrite(
        val conversationId: String,
        val runId: String,
        val targetMessageId: String? = null,
        val updatedAt: Long = 0L,
    )

    /**
     * 一个会话的最终投影。[basedOn] 是投影开始时的状态实例，[commit] 用它做
     * 「期间有没有人改过这个会话」的身份校验（引用相等，不比较内容）。
     */
    internal data class Projection(
        val conversationId: String,
        val basedOn: AgentChatUiState,
        val state: AgentChatUiState,
        val updatedAt: Long,
        val runIds: List<String> = emptyList(),
    )

    /** 一次恢复批次的结果。 */
    internal data class Batch(
        val projections: List<Projection> = emptyList(),
        /** 结果已经落库、只差 ack 的 run（旧实现里 acknowledgeAfterSave 的那一半）。 */
        val acknowledgedRunIds: List<String> = emptyList(),
        /** 被跳过的 run：本机正在跑、或历史里已经应用过。 */
        val skippedRunIds: List<String> = emptyList(),
    ) {
        val hasChanges: Boolean get() = projections.isNotEmpty()
    }

    /**
     * 后台纯归约：不写任何 state/store，只返回每个会话的最终投影。
     *
     * @param traces 按恢复顺序排好的轨迹（先 completed、后 interrupted，与旧实现一致）
     * @param interruptionNotice 中断提示文案（`R.string.system_notice_interrupted`）
     * @param busyRunIds 本机正在跑的 run；它们的轨迹必须让给实时事件流，不能恢复
     */
    internal fun project(
        existing: Map<String, AgentChatUiState>,
        traces: List<Trace>,
        interruptionNotice: String = "本次运行已中断。",
        busyRunIds: Set<String> = emptySet(),
        hints: List<ResumableHint> = emptyList(),
        orphanRewrites: List<OrphanRewrite> = emptyList(),
        projectorFactory: () -> AgentRunMessageProjector = { AgentRunMessageProjector() },
    ): Batch {
        if (traces.isEmpty() && hints.isEmpty() && orphanRewrites.isEmpty()) return Batch()

        val working = existing.toMutableMap()
        val basedOn = mutableMapOf<String, AgentChatUiState>()
        val stamps = mutableMapOf<String, Long>()
        val runIds = mutableMapOf<String, MutableList<String>>()
        val acknowledged = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        fun note(conversationId: String, runId: String) {
            runIds.getOrPut(conversationId) { mutableListOf() }.add(runId)
        }

        traces.forEach { trace ->
            if (trace.runId.isBlank()) {
                skipped += trace.runId
                return@forEach
            }
            val base = working[trace.conversationId]
            if (base == null || base.isStreaming || trace.runId in busyRunIds) {
                skipped += trace.runId
                return@forEach
            }
            if (AgentRuntimeHistoryReducer.wasApplied(base, trace.runId)) {
                if (trace.result != null) acknowledged += trace.runId
                skipped += trace.runId
                return@forEach
            }
            basedOn.getOrPut(trace.conversationId) { base }
            var next = if (trace.hasCheckpoint) projectTrace(base, trace, interruptionNotice, projectorFactory) else base
            trace.result?.let { result ->
                val outcome = AgentPendingResultRecovery.apply(
                    state = next,
                    runId = trace.runId,
                    result = result,
                    promptSupplement = trace.promptSupplement,
                    supplements = trace.supplements,
                )
                acknowledged += trace.runId
                if (!outcome.alreadyApplied) next = outcome.state
            }
            working[trace.conversationId] = next
            stamps[trace.conversationId] = trace.updatedAt
            note(trace.conversationId, trace.runId)
        }

        hints.forEach { (conversationId, hint) ->
            val state = working[conversationId] ?: return@forEach
            if (state.isStreaming || state.resumableRun == hint) return@forEach
            basedOn.getOrPut(conversationId) { existing[conversationId] ?: state }
            working[conversationId] = state.copy(resumableRun = hint)
        }

        orphanRewrites.forEach { orphan ->
            val conversationId = orphan.conversationId
            val runId = orphan.runId
            val state = working[conversationId] ?: return@forEach
            basedOn.getOrPut(conversationId) { existing[conversationId] ?: state }
            working[conversationId] = RoleplayConversationReducer.applyRewrite(
                state,
                runId,
                AgentRuntimeWire.RunResult(
                    runId,
                    false,
                    "",
                    INTERRUPTED_REWRITE_NOTICE,
                    operation = AgentRuntimeWire.OP_REWRITE_REPLY,
                    rewriteTargetMessageId = orphan.targetMessageId,
                ),
            )
            stamps[conversationId] = orphan.updatedAt
            note(conversationId, runId)
        }

        val projections = working.mapNotNull { (conversationId, state) ->
            val original = existing[conversationId] ?: return@mapNotNull null
            if (state == original) return@mapNotNull null
            Projection(
                conversationId = conversationId,
                basedOn = basedOn[conversationId] ?: original,
                state = state,
                updatedAt = stamps[conversationId] ?: 0L,
                runIds = runIds[conversationId].orEmpty().distinct(),
            )
        }
        return Batch(projections = projections, acknowledgedRunIds = acknowledged.distinct(), skippedRunIds = skipped)
    }

    /**
     * 主线程一次性交换：只调用 [write] 一次，把通过校验的投影整体交出去。
     *
     * 校验：会话还在、仍未进入流状态、期间消息/history/journal 没被改过，且投影 run 现在没在本机跑。
     * 重复恢复时内容相等 → 不写。
     */
    internal fun commit(
        projections: List<Projection>,
        current: (String) -> AgentChatUiState?,
        busyRunIds: () -> Set<String> = { emptySet() },
        write: (List<Projection>) -> Unit,
    ): List<Projection> {
        if (projections.isEmpty()) return emptyList()
        val busy = busyRunIds()
        val accepted = projections.filter { projection ->
            if (projection.runIds.any { it in busy }) return@filter false
            val live = current(projection.conversationId) ?: return@filter false
            if (live.isStreaming) return@filter false
            if (live.messages !== projection.basedOn.messages ||
                live.history !== projection.basedOn.history ||
                live.journal !== projection.basedOn.journal
            ) {
                return@filter false
            }
            live != projection.state
        }
        if (accepted.isNotEmpty()) write(accepted)
        return accepted
    }

    /** 单条轨迹的投影：重写占位走 roleplay 分支，其余走 replay projector。 */
    private fun projectTrace(
        base: AgentChatUiState,
        trace: Trace,
        interruptionNotice: String,
        projectorFactory: () -> AgentRunMessageProjector,
    ): AgentChatUiState {
        if (trace.operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
            val restored = RoleplayConversationReducer.restorePendingRewrite(
                base,
                trace.runId,
                trace.rewriteTargetMessageId,
            )
            if (!trace.interrupted) return restored
            return RoleplayConversationReducer.applyRewrite(
                restored,
                trace.runId,
                AgentRuntimeWire.RunResult(
                    trace.runId,
                    false,
                    "",
                    INTERRUPTED_REWRITE_NOTICE,
                    operation = AgentRuntimeWire.OP_REWRITE_REPLY,
                    rewriteTargetMessageId = trace.rewriteTargetMessageId,
                ),
            )
        }
        val projector = projectorFactory()
        val replay = AgentRunReplayReducer.reduce(base, trace.runId, trace.events, projector)
        var messages = projector.finalizeText(
            trace.runId,
            projector.finalizeThinking(trace.runId, replay.state.messages),
        )
        messages = if (trace.interrupted) {
            val tools = projector.interruptRunningTools(
                interruptionNotice,
                projector.finishContextCompaction(trace.runId, messages, COMPACTION_INTERRUPTED_NOTICE),
            )
            val noticeId = "interrupted-${trace.runId}"
            if (tools.any { it.id == noticeId }) {
                tools
            } else {
                tools + SystemNoticeMessageUi(noticeId, SystemNoticeCode.Interrupted)
            }
        } else {
            projector.finalizeRun(trace.runId, messages)
        }
        var state = replay.state.copy(messages = messages, isStreaming = false, isCompacting = false)
        if (trace.interrupted && (trace.contextSnapshot != null || trace.transcript.isNotEmpty())) {
            state = AgentRuntimeHistoryReducer.apply(
                state,
                trace.runId,
                trace.transcript,
                trace.contextSnapshot,
                true,
            ).state
        }
        return RoleplayConversationReducer.linkRun(state, trace.runId)
    }
}
