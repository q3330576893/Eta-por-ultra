package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentEventJsonCodec
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA2-011 主循环预算：纯逻辑判定 + 循环暂停 / 继续行为。
 * 未运行，等组织者统一编译。
 */
@org.junit.runner.RunWith(io.github.mangi.eta.testsupport.EtaRobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36], application = android.app.Application::class)
class AgentRunBudgetTest {

    private fun limits(
        maxRounds: Int = 400,
        maxToolCalls: Int = 300,
        maxDurationMs: Long = 15 * 60 * 1_000L,
        maxTokens: Int = 300_000,
        reminderRatio: Float = 0.8f,
    ) = AgentBudgetLimits(maxRounds, maxToolCalls, maxDurationMs, maxTokens, reminderRatio)

    @Test
    fun roundLimitStopsAtConfiguredRound() {
        val budget = AgentRunBudget(limits(maxRounds = 2))
        budget.recordRound()
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)

        budget.recordRound()
        val evaluation = budget.evaluate()
        assertTrue(evaluation is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.ROUNDS, (evaluation as BudgetEvaluation.Exhausted).dimension)
    }

    @Test
    fun toolCallLimitStopsWhenBatchCountReachesCap() {
        val budget = AgentRunBudget(limits(maxToolCalls = 3))
        budget.recordToolCalls(2)
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)

        budget.recordToolCalls(1)
        val evaluation = budget.evaluate()
        assertTrue(evaluation is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.TOOL_CALLS, (evaluation as BudgetEvaluation.Exhausted).dimension)
    }

    @Test
    fun durationLimitStopsAtElapsedCap() {
        // 注入假时钟，走真实的 tickDuration 计时路径：第一次 tick 先落定本段起点，
        // 之后按流逝时长判定；差 1ms 不超限，到点超限。
        var now = 0L
        val budget = AgentRunBudget(
            limits(maxDurationMs = 1_000L),
            clock = { now },
        )
        now = 0L
        budget.tickDuration()

        now = 999L
        budget.tickDuration()
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)

        now = 1_000L
        budget.tickDuration()
        val evaluation = budget.evaluate()
        assertTrue(evaluation is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.DURATION_MS, (evaluation as BudgetEvaluation.Exhausted).dimension)
    }

    @Test
    fun tokenLimitStopsAtCumulativeTokenCap() {
        val budget = AgentRunBudget(limits(maxTokens = 100))
        budget.setTokens(99)
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)

        budget.setTokens(100)
        val evaluation = budget.evaluate()
        assertTrue(evaluation is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.TOKENS, (evaluation as BudgetEvaluation.Exhausted).dimension)
    }

    @Test
    fun tokenAfterResetUsesSegmentBasisAndDoesNotReexhaust() {
        val budget = AgentRunBudget(limits(maxTokens = 100))
        budget.setTokens(100)
        val exhausted = budget.evaluate()
        assertTrue(exhausted is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.TOKENS, (exhausted as BudgetEvaluation.Exhausted).dimension)

        // 点继续：基数钉到当前累计 100，下一段只算增量。
        budget.reset()
        assertEquals(0, budget.tokens)

        // 下一轮用量事件又把整包累计值写回（120），本段只增了 20，不能再次顶到上限。
        budget.setTokens(120)
        assertEquals(20, budget.tokens)
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)

        // 本段增量涨到 100（累计 200）才再次超限。
        budget.setTokens(200)
        val again = budget.evaluate()
        assertTrue(again is BudgetEvaluation.Exhausted)
        assertEquals(BudgetDimension.TOKENS, (again as BudgetEvaluation.Exhausted).dimension)
    }

    @Test
    fun roundAfterResetRestartsSegmentCounter() {
        val budget = AgentRunBudget(limits(maxRounds = 2))
        repeat(2) { budget.recordRound() }
        assertTrue(budget.evaluate() is BudgetEvaluation.Exhausted)

        // 点继续后段内轮次从 0 重新计，不再带上一段的旧计数。
        budget.reset()
        assertEquals(0, budget.round)
        budget.recordRound()
        assertFalse(budget.evaluate() is BudgetEvaluation.Exhausted)
    }

    @Test
    fun approachingReminderFiresOnlyOncePerSegment() {
        val budget = AgentRunBudget(limits(maxRounds = 10, reminderRatio = 0.8f))
        repeat(8) { budget.recordRound() }
        assertTrue(budget.evaluate() is BudgetEvaluation.Approaching)

        // 已提醒过：继续逼近不再重复提醒
        budget.recordRound()
        assertTrue(budget.evaluate() is BudgetEvaluation.Within)

        // 点继续后提醒重新生效
        budget.reset()
        repeat(8) { budget.recordRound() }
        assertTrue(budget.evaluate() is BudgetEvaluation.Approaching)
    }

    @Test
    fun resetClearsAllCountersAndRearmsReminder() {
        val budget = AgentRunBudget(limits(maxRounds = 2, maxToolCalls = 5, maxDurationMs = 1_000L, maxTokens = 100))
        repeat(2) { budget.recordRound() }
        budget.recordToolCalls(5)
        budget.recordDuration(1_000L)
        budget.setTokens(100)
        assertTrue(budget.evaluate() is BudgetEvaluation.Exhausted)

        budget.reset()
        assertEquals(0, budget.round)
        assertEquals(0, budget.toolCalls)
        assertEquals(0, budget.durationMs)
        assertEquals(0, budget.tokens)
        assertTrue(budget.evaluate() is BudgetEvaluation.Within)
    }

    @Test
    fun loopPausesAtRoundLimitThenResumesAfterContinue() {
        val events = mutableListOf<AgentEvent>()
        val controller = AgentRunController()
        var executions = 0
        val responses = listOf<(ProviderRequest, AgentRunController) -> JSONObject>(
            { _, _ -> assistant(finishReason = "tool_calls", toolCalls = listOf(toolCall("c1", "get_current_context", "{}"))) },
            { _, _ -> assistant(finishReason = "tool_calls", toolCalls = listOf(toolCall("c2", "get_current_context", "{}"))) },
            { _, _ -> assistant(content = "完成", finishReason = "stop") },
        )
        val provider = ScriptedProvider(responses)
        val messages = JSONArray().put(AgentConversationCodec.userTextMessage("开始"))
        val budget = AgentRunBudget(
            AgentBudgetLimits(
                maxRounds = 3,
                maxToolCalls = 100,
                maxDurationMs = 10 * 60_000L,
                maxTokens = 100_000,
            ),
        )
        var result: AgentLoop.Result? = null
        val loop = AgentLoop(
            config = modelConfig(),
            messages = messages,
            tools = AgentToolCatalog.build(terminalTools = false, browserTools = false),
            provider = provider,
            toolExecutor = AgentModelClient.ToolExecutor {
                executions += 1
                AgentModelClient.ToolResult("""{"ok":true}""")
            },
            runController = controller,
            traceFormatter = AgentTraceFormatter(),
            onEvent = events::add,
            budget = budget,
        )
        val thread = Thread { result = loop.run() }
        thread.start()

        // 等预算超限事件：循环应卡在暂停点，不往下跑
        val deadline = System.currentTimeMillis() + 5_000
        var exhausted: AgentEvent.BudgetExhausted? = null
        while (System.currentTimeMillis() < deadline) {
            exhausted = events.filterIsInstance<AgentEvent.BudgetExhausted>().firstOrNull()
            if (exhausted != null) break
            thread.join(50)
        }
        assertNotNull(exhausted)
        exhausted!!.run {
            assertEquals(3, round)
            assertEquals(BudgetDimension.ROUNDS.name, dimension)
        }
        assertEquals(1, events.filterIsInstance<AgentEvent.BudgetExhausted>().size)
        assertTrue(thread.isAlive)

        // 用户点继续：解除暂停，循环清零计数后接着跑完
        controller.resume()
        thread.join(5_000)
        assertFalse(thread.isAlive)
        assertNotNull(result)
        assertEquals("完成", result!!.content)
        assertEquals(2, executions)
        assertEquals(3, provider.requests.size)
    }

    @Test
    fun controllerPauseHookReportsPauseResumeCancel() {
        val controller = AgentRunController()
        val states = mutableListOf<Boolean>()
        controller.onPauseChanged = { states += it }
        controller.pause()
        controller.resume()
        controller.cancel()
        assertEquals(listOf(true, false, false), states)
    }

    @Test
    fun budgetApproachingCodecRoundtripKeepsRatio() {
        val source = AgentEvent.BudgetApproaching(
            round = 2,
            toolCalls = 3,
            durationMs = 4_000L,
            tokens = 500,
            dimension = "ROUNDS",
            ratio = 0.84f,
        )
        val decoded = AgentEventJsonCodec.decode(AgentEventJsonCodec.encode(source))
                as? AgentEvent.BudgetApproaching
        assertNotNull(decoded)
        decoded!!.run {
            assertEquals(2, round)
            assertEquals(3, toolCalls)
            assertEquals(4_000L, durationMs)
            assertEquals(500, tokens)
            assertEquals("ROUNDS", dimension)
            assertEquals(0.84f, ratio, 1e-6f)
        }
    }

    private class ScriptedProvider(
        private val responses: List<(ProviderRequest, AgentRunController) -> JSONObject>,
    ) : AgentProviderClient {

        override val id: String = "scripted"
        override val capabilities: ProviderCapabilities = ProviderCapabilities(
            endpoint = EndpointKind.CHAT_COMPLETIONS,
            streamingText = true,
            streamingToolCalls = true,
            imageInput = true,
            toolResultImages = false,
            strictTools = false,
            parallelToolCalls = false,
        )

        val requests = mutableListOf<JSONArray>()
        private var index = 0

        override fun complete(
            request: ProviderRequest,
            runController: AgentRunController,
            onEvent: (ProviderEvent) -> Unit,
        ): ProviderResponse {
            requests += JSONArray(request.messages.toString())
            val response = responses.getOrNull(index) ?: error("缺少第 ${index + 1} 个 scripted response")
            index += 1
            return ProviderResponse(response(request, runController))
        }
    }

    private fun modelConfig(): AgentModelClient.ModelConfig =
        AgentModelClient.ModelConfig(
            baseUrl = "https://example.invalid/v1",
            apiKey = "test-key",
            model = "test-model",
            contextWindow = 128_000,
            systemPrompt = "",
            browserTools = false,
        )

    private fun assistant(
        content: String = "",
        finishReason: String = "tool_calls",
        toolCalls: List<JSONObject> = emptyList(),
    ): JSONObject =
        JSONObject()
            .put("role", "assistant")
            .put("content", content)
            .put("finish_reason", finishReason)
            .also { message ->
                if (toolCalls.isNotEmpty()) message.put("tool_calls", JSONArray(toolCalls))
            }

    private fun toolCall(id: String, name: String, arguments: String): JSONObject =
        JSONObject()
            .put("id", id)
            .put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", arguments))
}
