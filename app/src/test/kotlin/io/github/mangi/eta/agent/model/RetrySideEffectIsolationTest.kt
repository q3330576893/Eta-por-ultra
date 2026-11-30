package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import java.io.IOException
import java.net.SocketTimeoutException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA-08：重试边界与工具副作用的隔离回归。
 *
 * 这些断言把三条已有约定钉死，防止 ETA-09 的可配置重试退化成「整轮重放」：
 * 1. 工具成功执行一次后，下一轮模型失败重试不会重跑该工具；
 * 2. 流式 tool_call 只到半条就中断时，本地副作用计数为 0；
 * 3. 托管工具已经开始执行后失败（含回调异常），不再重发 provider 请求。
 */
@org.junit.runner.RunWith(io.github.mangi.eta.testsupport.EtaRobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36], application = android.app.Application::class)
class RetrySideEffectIsolationTest {

    @Test
    fun committedToolRunsOnceEvenWhenTheFollowingRoundIsRetried() {
        var executions = 0
        val delays = mutableListOf<Long>()
        val provider = LoopProvider { call, _, emit ->
            emit(ProviderEvent.RequestStarted)
            when (call) {
                1 -> ProviderResponse(
                    assistant(
                        finishReason = "tool_calls",
                        toolCalls = listOf(toolCall("write-once", "write_file", """{"path":"out.txt","content":"once"}""")),
                    ),
                )
                2 -> throw AgentModelFailure.http(503, "")
                else -> ProviderResponse(assistant(content = "完成", finishReason = "stop"))
            }
        }
        val messages = JSONArray().put(AgentConversationCodec.userTextMessage("写入一次"))
        val events = mutableListOf<AgentEvent>()
        val result = loop(
            provider = provider,
            messages = messages,
            delays = delays,
            onEvent = events::add,
            toolExecutor = AgentModelClient.ToolExecutor {
                assertEquals("write_file", it.name)
                executions++
                AgentModelClient.ToolResult("""{"ok":true}""", sensitive = false)
            },
        ).run()

        assertEquals("完成", result.content)
        assertEquals("工具只允许执行一次", 1, executions)
        assertEquals("失败重试后共 3 次请求", 3, provider.calls)
        // 重试请求带着同一份历史：工具结果只出现一次，不会重复执行也不会重复写入。
        assertEquals(provider.requests[1].toString(), provider.requests[2].toString())
        assertEquals(listOf(0L), delays)
        val roles = (0 until messages.length()).map { messages.getJSONObject(it).optString("role") }
        assertEquals(1, roles.count { it == "tool" })
        assertEquals(1, events.filterIsInstance<AgentEvent.ToolStarted>().size)
        assertEquals(1, events.filterIsInstance<AgentEvent.ModelRetryScheduled>().size)
    }

    @Test
    fun completedToolHistoryStaysSingleForDisabledAndBoundedPolicies() {
        for (limit in listOf(0, 1, 3, ModelRetryPolicy.MAX_ATTEMPTS)) {
            var executions = 0
            val provider = LoopProvider { call, _, _ ->
                when (call) {
                    1 -> ProviderResponse(assistant(
                        finishReason = "tool_calls",
                        toolCalls = listOf(toolCall("write-once", "write_file", """{"path":"out.txt","content":"once"}""")),
                    ))
                    2 -> throw AgentModelFailure.http(503, "")
                    else -> ProviderResponse(assistant(content = "done", finishReason = "stop"))
                }
            }
            val messages = JSONArray().put(AgentConversationCodec.userTextMessage("write once"))
            val runner = loop(
                provider = provider,
                messages = messages,
                maxAttempts = limit,
                toolExecutor = AgentModelClient.ToolExecutor {
                    executions++
                    AgentModelClient.ToolResult("""{"ok":true}""")
                },
            )
            if (limit <= 1) {
                assertThrows(AgentModelFailure::class.java) { runner.run() }
            } else {
                assertEquals("done", runner.run().content)
                assertEquals(provider.requests[1].toString(), provider.requests[2].toString())
            }
            assertEquals("limit=$limit", 1, executions)
            assertEquals("limit=$limit", if (limit <= 1) 2 else 3, provider.calls)
            assertEquals(1, (0 until messages.length()).count {
                messages.getJSONObject(it).optString("role") == "tool"
            })
        }
    }

    @Test
    fun halfStreamedToolCallNeverExecutesAnything() {
        var executions = 0
        var calls = 0
        val provider = object : AgentProviderClient by LoopProvider({ _, _, _ ->
            ProviderResponse(assistant(content = "unused", finishReason = "stop"))
        }) {
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse {
                if (calls++ == 0) {
                    // 只有半条 tool_call 参数，随后连接中断：这一轮必须整轮作废。
                    onEvent(ProviderEvent.BlockDelta(AssistantBlockKind.TOOL_CALL, 0, """{"path":"out.txt""""))
                    throw SocketTimeoutException("partial stream")
                }
                return ProviderResponse(assistant(content = "完成", finishReason = "stop"))
            }
        }
        val messages = JSONArray().put(AgentConversationCodec.userTextMessage("开始"))
        val result = loop(
            provider = provider,
            messages = messages,
            toolExecutor = AgentModelClient.ToolExecutor { executions++; AgentModelClient.ToolResult("{}") },
        ).run()

        assertEquals("完成", result.content)
        assertEquals(2, calls)
        assertEquals("半条 tool_call 不得触发本地副作用", 0, executions)
        val roles = (0 until messages.length()).map { messages.getJSONObject(it).optString("role") }
        assertTrue("半条调用不得写进历史：$roles", roles.none { it == "tool" })
    }

    @Test
    fun hostedToolStartTimeoutIsNeverReplayed() {
        var calls = 0
        val events = mutableListOf<AgentEvent>()
        val provider = object : AgentProviderClient by LoopProvider({ _, _, _ ->
            ProviderResponse(assistant(content = "unused", finishReason = "stop"))
        }) {
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse {
                calls++
                onEvent(ProviderEvent.RequestStarted)
                onEvent(ProviderEvent.HostedToolStarted("hosted-1", "web_search"))
                throw SocketTimeoutException("timeout after hosted start")
            }
        }
        val failure = assertThrows(AgentModelFailure::class.java) {
            loop(
                provider = provider,
                messages = JSONArray().put(AgentConversationCodec.userTextMessage("搜索")),
                onEvent = events::add,
                toolExecutor = AgentModelClient.ToolExecutor { error("托管工具不走本地执行器") },
            ).run()
        }

        assertEquals("托管工具已开始执行后不得重发请求", 1, calls)
        assertEquals(RetryExhaustionKind.SIDE_EFFECT_COMMITTED, failure.retryExhaustion)
        assertTrue(failure.userMessage.contains("副作用"))
        assertEquals(1, events.filterIsInstance<AgentEvent.HostedToolStarted>().size)
        assertTrue(events.filterIsInstance<AgentEvent.ModelRetryScheduled>().isEmpty())
    }

    @Test
    fun callbackFailureIsNotReplayed() {
        val callbackFailure = IOException("checkpoint write failed")
        var calls = 0
        val provider = object : AgentProviderClient by LoopProvider({ _, _, _ ->
            ProviderResponse(assistant(content = "unused", finishReason = "stop"))
        }) {
            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse {
                calls++
                onEvent(ProviderEvent.RequestStarted)
                onEvent(ProviderEvent.HostedToolStarted("hosted-2", "web_search"))
                return ProviderResponse(assistant(content = "完成", finishReason = "stop"))
            }
        }
        val thrown = assertThrows(IOException::class.java) {
            loop(
                provider = provider,
                messages = JSONArray().put(AgentConversationCodec.userTextMessage("搜索")),
                onEvent = { event -> if (event is AgentEvent.HostedToolStarted) throw callbackFailure },
                toolExecutor = AgentModelClient.ToolExecutor { error("不应执行工具") },
            ).run()
        }

        assertSame(callbackFailure, thrown)
        assertEquals(1, calls)
    }

    @Test
    fun automaticRetryKeepsTheRunIdentityWhileAManualRerunGetsANewOne() {
        val provider = LoopProvider { call, _, emit ->
            emit(ProviderEvent.RequestStarted)
            if (call == 1) throw SocketTimeoutException("first round failed")
            ProviderResponse(assistant(content = "完成", finishReason = "stop"))
        }
        val messages = JSONArray().put(AgentConversationCodec.userTextMessage("开始"))
        loop(provider = provider, messages = messages).run()

        assertEquals(2, provider.sessions.size)
        assertTrue(provider.sessions.first().isNotBlank())
        assertEquals("自动重试属于同一次 run", provider.sessions[0], provider.sessions[1])

        val rerun = LoopProvider { _, _, _ -> ProviderResponse(assistant(content = "完成", finishReason = "stop")) }
        loop(provider = rerun, messages = messages).run()
        assertEquals(1, rerun.sessions.size)
        assertNotEquals(
            "用户手动重跑必须换新的 runId",
            provider.sessions.first(),
            rerun.sessions.first(),
        )
    }

    private fun loop(
        provider: AgentProviderClient,
        messages: JSONArray,
        delays: MutableList<Long> = mutableListOf(),
        maxAttempts: Int = 3,
        onEvent: (AgentEvent) -> Unit = {},
        toolExecutor: AgentModelClient.ToolExecutor = AgentModelClient.ToolExecutor { AgentModelClient.ToolResult("{}") },
    ): AgentLoop {
        val config = config().copy(retryMaxAttempts = maxAttempts)
        return AgentLoop(
            config = config,
            messages = messages,
            tools = AgentToolCatalog.build(terminalTools = true, browserTools = false),
            provider = provider,
            toolExecutor = toolExecutor,
            runController = AgentRunController(),
            traceFormatter = AgentTraceFormatter(),
            onEvent = onEvent,
            // 冻结同一份配置推导出的策略；退避记录到列表里，测试不真的等待。
            modelRetry = AgentModelRetry(
                policy = ModelRetryPolicy.from(config),
                waitBeforeRetry = { _, delay -> delays += delay },
            ),
        )
    }

    private fun config(): AgentModelClient.ModelConfig = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "test-model",
        contextWindow = 128_000,
        systemPrompt = "",
        browserTools = false,
    ).copy(
        terminalTools = true,
        retryMaxAttempts = 3,
        retryBaseDelayMs = 0L,
        retryMaxDelayMs = 0L,
        retryTotalBudgetMs = 10_000L,
    )

    private fun assistant(
        content: String = "",
        finishReason: String,
        toolCalls: List<JSONObject> = emptyList(),
    ): JSONObject = JSONObject()
        .put("role", "assistant")
        .put("content", content)
        .put("finish_reason", finishReason)
        .also { message -> if (toolCalls.isNotEmpty()) message.put("tool_calls", JSONArray(toolCalls)) }

    private fun toolCall(id: String, name: String, arguments: String): JSONObject = JSONObject()
        .put("id", id)
        .put("type", "function")
        .put("function", JSONObject().put("name", name).put("arguments", arguments))

    private open class LoopProvider(
        private val respond: (call: Int, request: ProviderRequest, emit: (ProviderEvent) -> Unit) -> ProviderResponse,
    ) : AgentProviderClient {
        override val id: String = "loop-scripted"
        override val capabilities = ProviderCapabilities(
            EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false,
        )

        var calls: Int = 0
            private set
        val requests = mutableListOf<JSONArray>()
        val sessions = mutableListOf<String>()

        override fun complete(
            request: ProviderRequest,
            runController: AgentRunController,
            onEvent: (ProviderEvent) -> Unit,
        ): ProviderResponse {
            calls += 1
            requests += JSONArray(request.messages.toString())
            sessions += request.sessionId
            return respond(calls, request, onEvent)
        }
    }
}
