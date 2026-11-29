package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import org.json.JSONArray

/** 重试只包围模型请求；完整响应返回前不提交历史或执行本地工具。 */
internal class AgentModelRetry(
    private val policy: ModelRetryPolicy = ModelRetryPolicy(),
    private val nanoTime: () -> Long = System::nanoTime,
    private val waitBeforeRetry: (AgentRunController, Long) -> Unit = { controller, delay ->
        controller.awaitRetryDelay(delay)
    },
) {
    data class Result(val round: Int, val response: ProviderResponse)

    fun complete(
        initialRound: Int,
        initialRequest: ProviderRequest,
        provider: AgentProviderClient,
        controller: AgentRunController,
        onEvent: (AgentEvent) -> Unit,
        onProviderEvent: (Int, ProviderEvent) -> Unit,
        discardAttemptReasoning: () -> Unit,
    ): Result {
        val frozenPolicy = policy.normalized()
        val budgetStartedAt = nanoTime()
        val budgetNanos = frozenPolicy.totalBudgetMs.coerceAtMost(Long.MAX_VALUE / NANOS_PER_MILLISECOND) * NANOS_PER_MILLISECOND
        var attempts = 0
        fun remainingNanos(): Long =
            (budgetNanos - (nanoTime() - budgetStartedAt)).coerceAtLeast(0L)
        fun remainingMillis(): Long {
            val nanos = remainingNanos()
            return if (nanos == 0L) 0L else (nanos + NANOS_PER_MILLISECOND - 1L) / NANOS_PER_MILLISECOND
        }
        fun annotatedFailure(
            failure: AgentModelFailure,
            retryable: Boolean = false,
            message: String = failure.userMessage,
        ) = AgentModelFailure(
            code = failure.code,
            retryable = retryable,
            message = "$message（阶段=provider.complete，实际尝试=$attempts，最后错误=${failure.code}）",
            cause = failure,
            phase = "provider.complete",
            attempts = attempts,
        )
        fun budgetFailure(lastFailure: AgentModelFailure?): AgentModelFailure {
            val reason = lastFailure?.userMessage ?: "模型请求总时长预算已耗尽。"
            val code = lastFailure?.code ?: "MODEL_RETRY_BUDGET_EXHAUSTED"
            return AgentModelFailure(
                code = "MODEL_RETRY_BUDGET_EXHAUSTED",
                retryable = false,
                message = "$reason（阶段=provider.complete，最后错误=$code，实际尝试=$attempts，预算=${frozenPolicy.totalBudgetMs}ms）",
                cause = lastFailure,
                phase = "provider.complete",
                attempts = attempts,
            )
        }

        val deadline = AgentModelCallDeadline(controller, frozenPolicy.totalBudgetMs)
        var lastFailure: AgentModelFailure? = null
        fun checkpoint() {
            try {
                deadline.controller.throwIfCancelled()
            } catch (cancelled: AgentRunCancelledException) {
                if (controller.isCancelled) throw cancelled
                if (deadline.isExpired) throw budgetFailure(lastFailure)
                throw cancelled
            }
            if (deadline.isExpired || remainingNanos() <= 0L) throw budgetFailure(lastFailure)
        }
        try {
            var round = initialRound
            var retries = 0
            val request = initialRequest
            // 一次 complete 只抓一份快照：重试复用同一次调用的进程内证据。
            var snapshotTaken = false
            while (true) {
                checkpoint()
                val remainingMs = remainingMillis()
                if (remainingMs <= 0L) throw budgetFailure(lastFailure)
                val attemptRequest = request.copy(callTimeoutMs = remainingMs)
                onEvent(AgentEvent.RoundStarted(round, attemptRequest.effectiveMessages.length()))
                if (!snapshotTaken) {
                    snapshotTaken = true
                    AgentRequestSnapshot.capture(attemptRequest)
                }
                var hostedToolStarted = false
                var callbackFailed = false
                var startedAt = nanoTime()
                var firstDeltaAt = 0L
                var usage: AgentTokenUsage? = null
                attempts += 1
                try {
                    val response = provider.complete(attemptRequest, deadline.controller) { event ->
                        if (event == ProviderEvent.RequestStarted) {
                            startedAt = nanoTime()
                            firstDeltaAt = 0L
                        }
                        if (event is ProviderEvent.BlockDelta && firstDeltaAt == 0L) firstDeltaAt = nanoTime()
                        if (event is ProviderEvent.Usage) usage = (usage ?: AgentTokenUsage()).merge(event.usage)
                        if (event is ProviderEvent.HostedToolStarted) hostedToolStarted = true
                        try {
                            checkpoint()
                            onProviderEvent(round, event)
                        } catch (failure: Exception) {
                            callbackFailed = true
                            throw failure
                        }
                    }
                    checkpoint()
                    usage?.let {
                        try {
                            onEvent(AgentEvent.UsageReceived(round, it.enrich(
                                attemptRequest.effectiveMessages,
                                attemptRequest.effectiveTools,
                                startedAt,
                                firstDeltaAt,
                                nanoTime(),
                            )))
                        } catch (failure: Exception) {
                            callbackFailed = true
                            throw failure
                        }
                    }
                    return Result(round, response)
                } catch (failure: Exception) {
                    checkpoint()
                    if (callbackFailed || Thread.currentThread().isInterrupted) throw failure
                    val classified = AgentModelFailure.transport(failure) ?: throw failure
                    lastFailure = classified
                    // hosted 工具已经开始执行：重放会把同一批副作用再跑一次，所以不重试。
                    if (hostedToolStarted) throw annotatedFailure(classified)
                    if (!classified.retryable) throw annotatedFailure(classified)
                    if (attempts >= frozenPolicy.maxAttempts) {
                        val retriesUsed = (attempts - 1).coerceAtLeast(0)
                        throw annotatedFailure(
                            classified,
                            message = "${classified.userMessage} 已重试 $retriesUsed 次仍未恢复，已保留此前完成的工具结果。",
                        )
                    }
                    val remainingBeforeDelayMs = remainingMillis()
                    if (remainingBeforeDelayMs <= 0L) throw budgetFailure(classified)
                    retries += 1
                    val delayMs = frozenPolicy.retryDelayMs(retries).coerceAtMost(remainingBeforeDelayMs)
                    onEvent(
                        AgentEvent.ModelRetryScheduled(
                            round = round,
                            attempt = retries,
                            maxAttempts = frozenPolicy.maxRetries,
                            delayMs = delayMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            reasonCode = classified.code,
                            reasonText = "${classified.userMessage}（剩余预算约 ${remainingBeforeDelayMs}ms）",
                        ),
                    )
                    try {
                        waitBeforeRetry(deadline.controller, delayMs)
                    } catch (cancelled: AgentRunCancelledException) {
                        checkpoint()
                        throw cancelled
                    }
                    checkpoint()
                    // 展示保留失败尝试，模型上下文与最终思考摘要只接纳成功尝试。
                    discardAttemptReasoning()
                    round += 1
                }
            }
        } finally {
            deadline.close()
        }
    }

    /**
     * 给本次响应定稿用量：请求耗时、首 token 延迟，以及上下文构成估算。
     *
     * 这一段是**唯一**带耗时的事件（流式期间的 usage 没有时长），所以构成也必须在这里补齐，
     * 否则后到的这份会把先到的估算覆盖成空 —— 面板就会只剩头部和进度条。
     */
    private fun AgentTokenUsage.enrich(
        messages: JSONArray,
        tools: JSONArray,
        startedAt: Long,
        firstDeltaAt: Long,
        finishedAt: Long,
    ): AgentTokenUsage {
        val composition = AgentContextComposition.estimate(messages, tools)
        val enriched = copy(
            requestDurationMs = ((finishedAt - startedAt) / 1_000_000).coerceAtLeast(1),
            firstTokenMs = firstDeltaAt.takeIf { it > 0 }
                ?.let { at -> ((at - startedAt) / 1_000_000).coerceAtLeast(1) },
        )
        if (composition.isEmpty) return enriched
        return enriched.copy(
            systemPromptTokens = composition.systemPromptTokens,
            toolDefinitionTokens = composition.toolDefinitionTokens,
            conversationTokens = composition.conversationTokens,
        )
    }

    companion object {
        private const val NANOS_PER_MILLISECOND = 1_000_000L
    }
}
