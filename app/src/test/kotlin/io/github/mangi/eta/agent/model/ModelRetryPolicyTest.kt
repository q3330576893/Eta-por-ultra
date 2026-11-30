package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * ETA-09：重试次数与总时长预算的边界。
 *
 * 全部断言只走 [ModelRetryPolicy.decide] 与本地假 provider，不依赖网络、不读系统设置，
 * 因此可以在无网环境稳定运行。
 */
class ModelRetryPolicyTest {

    @Test
    fun defaultPolicyPreservesThreeRetriesInsteadOfUsingTheMaximum() {
        val defaults = ModelRetryPolicy()
        assertEquals(4, defaults.effectiveMaxAttempts)
        assertEquals(3, defaults.maxRetries)
        assertTrue(defaults.maxAttempts < ModelRetryPolicy.MAX_ATTEMPTS)
    }

    @Test
    fun disabledPolicyKeepsConfiguredNumbersButSendsExactlyOneRequest() {
        val off = ModelRetryPolicy(maxAttempts = 6, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 60_000, enabled = false)
        assertEquals("关闭后总尝试次数必须是 1", 1, off.effectiveMaxAttempts)
        assertEquals(0, off.maxRetries)
        assertFalse(off.retriesEnabled)
        // 关闭不会清掉用户填过的数字：重新打开就恢复原来的 6 次尝试。
        val reopened = off.copy(enabled = true)
        assertEquals(6, reopened.effectiveMaxAttempts)
        assertEquals(5, reopened.maxRetries)

        val exhausted = off.decide(
            failure = AgentModelFailure.http(503, ""),
            attemptsUsed = 1,
            remainingBudgetMs = 60_000,
        )
        assertTrue(exhausted is RetryOutcome.Exhausted)
        exhausted as RetryOutcome.Exhausted
        assertEquals(RetryExhaustionKind.DISABLED, exhausted.kind)
        assertTrue(exhausted.reason.contains("关闭"))

        // 端到端：关闭后即使上游一直 503，也只发一次请求。
        var calls = 0
        val events = mutableListOf<AgentEvent>()
        val retry = AgentModelRetry(policy = off, waitBeforeRetry = { _, _ -> error("关闭开关后不应退避") })
        val failure = assertThrows(AgentModelFailure::class.java) {
            retry.complete(
                initialRound = 1,
                initialRequest = request(),
                provider = provider { _, _ -> calls++; throw AgentModelFailure.http(503, "") },
                controller = AgentRunController(),
                onEvent = events::add,
                onProviderEvent = { _, _ -> },
                discardAttemptReasoning = {},
            )
        }
        assertEquals(1, calls)
        assertEquals(RetryExhaustionKind.DISABLED, failure.retryExhaustion)
        assertTrue(failure.userMessage.contains("关闭"))
        assertTrue(events.filterIsInstance<AgentEvent.ModelRetryScheduled>().isEmpty())
    }

    @Test
    fun attemptCountIsAlwaysRetriesPlusOneAndStopsExactlyAtTheLimit() {
        // 唯一换算入口：总尝试次数 = 自动重试次数 + 1。
        assertEquals(1, ModelRetryPolicy.attemptsForRetries(0))
        assertEquals(4, ModelRetryPolicy.attemptsForRetries(3))
        assertEquals(ModelRetryPolicy.MAX_ATTEMPTS, ModelRetryPolicy.attemptsForRetries(Int.MAX_VALUE))
        assertEquals(4, ModelRetryPolicy().withRetryLimit(3).maxAttempts)
        assertEquals(3, ModelRetryPolicy().withRetryLimit(3).maxRetries)

        val policy = ModelRetryPolicy().withRetryLimit(3)
        assertEquals(4, policy.effectiveMaxAttempts)
        assertEquals(RetryOutcome.Retry(retry = 1, delayMs = 2_000L, remainingBudgetMs = 60_000L),
            policy.decide(AgentModelFailure.http(429, ""), attemptsUsed = 1, remainingBudgetMs = 60_000))
        assertEquals(RetryOutcome.Retry(retry = 3, delayMs = 8_000L, remainingBudgetMs = 60_000L),
            policy.decide(AgentModelFailure.http(503, ""), attemptsUsed = 3, remainingBudgetMs = 60_000))

        val last = policy.decide(AgentModelFailure.http(503, ""), attemptsUsed = 4, remainingBudgetMs = 60_000)
        assertTrue(last is RetryOutcome.Exhausted)
        last as RetryOutcome.Exhausted
        assertEquals(RetryExhaustionKind.RETRY_COUNT, last.kind)
        assertEquals(4, last.attempts)
        assertTrue(last.reason.contains("已重试 3 次"))

        // 历史值 0/1 都表示「只发一次」：0 不再触发额外请求，只是没有自动重试。
        for (legacy in listOf(0, 1)) {
            val legacyPolicy = ModelRetryPolicy(legacy, 0, 0, 1_000)
            assertEquals(1, legacyPolicy.effectiveMaxAttempts)
            assertEquals(0, legacyPolicy.maxRetries)
            val stop = legacyPolicy.decide(AgentModelFailure.http(503, ""), 1, 1_000)
            assertTrue(stop is RetryOutcome.Exhausted)
            assertEquals(1, (stop as RetryOutcome.Exhausted).attempts)
        }
    }

    @Test
    fun totalBudgetExhaustionStopsImmediatelyWithAReadableReason() {
        val policy = ModelRetryPolicy(maxAttempts = 4, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 1_000)
        for (remaining in listOf(0L, -1L)) {
            val outcome = policy.decide(AgentModelFailure.http(503, ""), attemptsUsed = 2, remainingBudgetMs = remaining)
            assertTrue(outcome is RetryOutcome.Exhausted)
            outcome as RetryOutcome.Exhausted
            assertEquals(RetryExhaustionKind.TOTAL_BUDGET, outcome.kind)
            assertEquals(2, outcome.attempts)
            assertTrue("原因必须能直接展示：${outcome.reason}", outcome.reason.contains("预算"))
            assertTrue(outcome.reason.contains("1000ms"))
        }
        // 预算耗尽优先于继续退避：即使次数还有剩，也立即停下。
        assertEquals(
            RetryExhaustionKind.TOTAL_BUDGET,
            (policy.decide(AgentModelFailure.http(503, ""), 1, 0) as RetryOutcome.Exhausted).kind,
        )
    }

    @Test
    fun transientStatusesRetryAndPermanentStatusesDoNot() {
        for (status in listOf(408, 429, 500, 502, 503, 504, 524, 529)) {
            assertTrue("HTTP $status 应当可重试", status in transientSet)
            val outcome = ModelRetryPolicy().decide(AgentModelFailure.http(status, ""), 1, 60_000)
            assertTrue("HTTP $status 应允许重试，实际 $outcome", outcome is RetryOutcome.Retry)
        }
        for (status in listOf(400, 401, 403, 422)) {
            val outcome = ModelRetryPolicy().decide(AgentModelFailure.http(status, ""), 1, 60_000)
            assertTrue("HTTP $status 不应重试，实际 $outcome", outcome is RetryOutcome.Exhausted)
            val stop = outcome as RetryOutcome.Exhausted
            assertEquals(RetryExhaustionKind.NON_RETRYABLE, stop.kind)
            assertEquals(1, stop.attempts)
            assertFalse(stop.reason.isBlank())
        }
        // 429 但额度真的用尽：属于不可重试，不能按瞬时错误机械重放。
        val quota = AgentModelFailure.http(429, """{"error":{"code":"insufficient_quota"}}""")
        val quotaOutcome = ModelRetryPolicy().decide(quota, 1, 60_000)
        assertTrue(quotaOutcome is RetryOutcome.Exhausted)
        assertEquals(RetryExhaustionKind.NON_RETRYABLE, (quotaOutcome as RetryOutcome.Exhausted).kind)
    }

    @Test
    fun backoffGrowsExponentiallyButNeverExceedsThePerRetryCap() {
        val policy = ModelRetryPolicy(maxAttempts = 6, baseDelayMs = 2_000, maxDelayMs = 8_000)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 8_000L, 8_000L), (1..5).map(policy::retryDelayMs))
        for (retry in 1..10) {
            assertTrue("第 $retry 次退避超过上限", policy.retryDelayMs(retry) <= policy.maxDelayMs)
        }
        // 单次退避也不允许越过剩余预算：否则等待本身就会把预算烧穿。
        val clamped = policy.decide(AgentModelFailure.http(503, ""), attemptsUsed = 3, remainingBudgetMs = 3_000)
        assertEquals(3_000L, (clamped as RetryOutcome.Retry).delayMs)
        // 上限低于基准时，归一化把上限抬到基准，绝不出现「上限 < 基准」的怪值。
        assertEquals(5_000L, ModelRetryPolicy(baseDelayMs = 5_000, maxDelayMs = 1_000).normalized().maxDelayMs)
        assertEquals(0L, ModelRetryPolicy(baseDelayMs = 0, maxDelayMs = 0).retryDelayMs(9))
    }

    @Test
    fun normalizedPolicyClampsIllegalLegacyValues() {
        val negative = ModelRetryPolicy(-3, -1, -1, -9).normalized()
        assertEquals(0, negative.maxAttempts)
        assertEquals(0L, negative.baseDelayMs)
        assertEquals(0L, negative.maxDelayMs)
        assertEquals(ModelRetryPolicy.DEFAULT_TOTAL_BUDGET_MS, negative.totalBudgetMs)
        assertEquals(1, negative.effectiveMaxAttempts)

        val huge = ModelRetryPolicy(Int.MAX_VALUE, 999_999, 999_999, 99_999_999).normalized()
        assertEquals(ModelRetryPolicy.MAX_ATTEMPTS, huge.maxAttempts)
        assertEquals(60_000L, huge.baseDelayMs)
        assertEquals(60_000L, huge.maxDelayMs)
        assertEquals(3_600_000L, huge.totalBudgetMs)

        assertEquals(1_000L, ModelRetryPolicy(totalBudgetMs = 1).normalized().totalBudgetMs)
    }

    @Test
    fun hostedToolStartIsTreatedAsCommittedSideEffectEvenWhenTheErrorIsRetryable() {
        val outcome = ModelRetryPolicy().decide(
            failure = AgentModelFailure.http(503, ""),
            attemptsUsed = 1,
            remainingBudgetMs = 60_000,
            hostedToolStarted = true,
        )
        assertTrue(outcome is RetryOutcome.Exhausted)
        outcome as RetryOutcome.Exhausted
        assertEquals(RetryExhaustionKind.SIDE_EFFECT_COMMITTED, outcome.kind)
        assertTrue(outcome.reason.contains("副作用"))
    }

    @Test
    fun policyIsFrozenForTheWholeRunEvenIfSettingsChangeMidRun() {
        var live = ModelRetryPolicy(maxAttempts = 2, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 5_000)
        val retry = AgentModelRetry(policy = live, waitBeforeRetry = { _, _ -> })
        // 模拟用户在一次 run 进行到一半时把设置改成 9 次 / 更大预算。
        live = ModelRetryPolicy(maxAttempts = 9, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 900_000)
        assertEquals(2, retry.policySnapshot.maxAttempts)
        assertEquals(5_000L, retry.policySnapshot.totalBudgetMs)
        assertTrue(retry.policySnapshot.decide(AgentModelFailure.http(503, ""), 2, 4_000) is RetryOutcome.Exhausted)
        assertTrue(live.decide(AgentModelFailure.http(503, ""), 2, 4_000) is RetryOutcome.Retry)
    }

    @Test
    fun transportFailuresStayRetryableAfterClassification() {
        val timeout = AgentModelFailure.transport(SocketTimeoutException("read timed out"))
        assertTrue(timeout != null && timeout.retryable)
        val outcome = ModelRetryPolicy().decide(requireNotNull(timeout), attemptsUsed = 1, remainingBudgetMs = 60_000)
        assertTrue(outcome is RetryOutcome.Retry)
    }

    private fun request(): ProviderRequest = ProviderRequest(
        AgentModelClient.ModelConfig(
            baseUrl = "https://example.invalid/v1",
            apiKey = "test-key",
            model = "test-model",
            systemPrompt = "",
        ),
        JSONArray(),
        JSONArray(),
    )

    private fun provider(action: (ProviderRequest, (ProviderEvent) -> Unit) -> ProviderResponse): AgentProviderClient =
        object : AgentProviderClient {
            override val id = "policy-test"
            override val capabilities = ProviderCapabilities(
                EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false,
            )

            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse = action(request, onEvent)
        }

    private companion object {
        val transientSet = setOf(408, 429, 500, 502, 503, 504, 524, 529)
    }
}
