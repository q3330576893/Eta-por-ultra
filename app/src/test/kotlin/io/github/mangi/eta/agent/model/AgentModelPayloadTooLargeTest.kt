package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 请求体超限（HTTP 413）的自救回归。
 *
 * 旧行为：413 按普通 4xx 处理，直接失败，提示还是「请检查接口地址与账户状态」——
 * 用户照着提示查半天也查不出问题，其实只是截图太大。
 * 新行为：请求里带图就丢图立刻重发一次，并且之后按更小的预算裁剪观察图片。
 */
class AgentModelPayloadTooLargeTest {

    @Test
    fun http413IsClassifiedAsPayloadTooLargeWithActionableMessage() {
        val failure = AgentModelFailure.http(413, "")
        assertTrue(failure.isPayloadTooLarge)
        assertEquals(AgentModelFailure.PAYLOAD_TOO_LARGE, failure.code)
        assertFalse("原样重发不会变小，不能按可重试处理", failure.retryable)
        assertTrue(failure.userMessage.contains("请求体过大"))
        assertFalse(failure.userMessage.contains("接口地址"))
    }

    @Test
    fun payloadTooLargeRetriesOnceWithoutImagesAndKeepsCanonicalHistory() {
        val history = historyWithImages(2)
        val requests = mutableListOf<ProviderRequest>()
        val events = mutableListOf<AgentEvent>()
        val result = complete(
            request = request(history),
            policy = ModelRetryPolicy(maxAttempts = 4, baseDelayMs = 0, maxDelayMs = 0, totalBudgetMs = 60_000),
            provider = provider { request, _ ->
                requests += request
                if (requests.size == 1) throw AgentModelFailure.http(413, "")
                response()
            },
            onEvent = { events += it },
        )

        assertEquals("丢图后只补发一次", 2, requests.size)
        assertEquals(2, result.round)
        assertTrue(result.imagesStrippedForSize)
        assertEquals(2, AgentImagePayloadStripper.imageCount(requests[0].messages))
        assertEquals(0, AgentImagePayloadStripper.imageCount(requests[1].messages))
        // 会话历史不能被改：下一轮还要用原始观察。
        assertEquals("原始历史里的图片必须原样保留", 2, AgentImagePayloadStripper.imageCount(history))

        val scheduled = events.filterIsInstance<AgentEvent.ModelRetryScheduled>().single()
        assertEquals(AgentModelFailure.PAYLOAD_TOO_LARGE, scheduled.reasonCode)
        assertEquals("丢图重发不等待", 0, scheduled.delayMs)
        assertTrue(scheduled.reasonText.contains("2 张图片"))
        assertTrue("用户要能看懂为什么重试：${scheduled.displayMessage}", scheduled.displayMessage.contains("图片"))
    }

    @Test
    fun secondPayloadTooLargeFailureStopsInsteadOfLooping() {
        var calls = 0
        val failure = assertThrows(AgentModelFailure::class.java) {
            complete(
                request = request(historyWithImages(1)),
                provider = provider { _, _ ->
                    calls++
                    throw AgentModelFailure.http(413, "")
                },
            )
        }
        assertEquals("最多丢图重发一次", 2, calls)
        assertEquals(AgentModelFailure.PAYLOAD_TOO_LARGE, failure.code)
        assertEquals(2, failure.attempts)
    }

    @Test
    fun payloadTooLargeWithoutImagesFailsImmediatelyWithoutReplay() {
        var calls = 0
        val messages = JSONArray().put(
            JSONObject().put("role", "user").put("content", "一段很长的文字"),
        )
        val failure = assertThrows(AgentModelFailure::class.java) {
            complete(
                request = request(messages),
                provider = provider { _, _ ->
                    calls++
                    throw AgentModelFailure.http(413, "")
                },
            )
        }
        // 没有图可丢：重发一次同样的请求没有意义。
        assertEquals(1, calls)
        assertTrue(failure.userMessage.contains("请求体过大"))
    }

    @Test
    fun payloadTooLargeIsNotReplayedWhenUserDisabledRetries() {
        var calls = 0
        assertThrows(AgentModelFailure::class.java) {
            complete(
                request = request(historyWithImages(1)),
                policy = ModelRetryPolicy(maxAttempts = 4, enabled = false),
                provider = provider { _, _ ->
                    calls++
                    throw AgentModelFailure.http(413, "")
                },
            )
        }
        assertEquals("关闭自动重试后每次 run 只请求 1 次", 1, calls)
    }

    @Test
    fun payloadTooLargeIsNotReplayedAfterHostedToolStarted() {
        var calls = 0
        assertThrows(AgentModelFailure::class.java) {
            complete(
                request = request(historyWithImages(1)),
                provider = provider { _, emit ->
                    calls++
                    emit(ProviderEvent.HostedToolStarted("search-1", "web_search"))
                    throw AgentModelFailure.http(413, "")
                },
            )
        }
        assertEquals("托管工具已执行，重放会重复副作用", 1, calls)
    }

    @Test
    fun stripperKeepsTextAndOtherFieldsButRemovesEveryImageKind() {
        val toolResult = JSONObject().put("role", "tool").put("tool_call_id", "call-1")
            .put("content", JSONArray()
                .put(JSONObject().put("type", "text").put("text", "截图结果"))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/png;base64,AAA")))
                .put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64")))
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/png"))))
        val plain = JSONObject().put("role", "assistant").put("content", "好的")
        val stringContent = JSONObject().put("role", "user").put("content", "看看这张图")
        val messages = JSONArray().put(toolResult).put(plain).put(stringContent)

        val stripped = AgentImagePayloadStripper.withoutImages(messages)

        assertEquals(3, stripped.length())
        val first = stripped.getJSONObject(0)
        assertEquals("tool", first.getString("role"))
        assertEquals("call-1", first.getString("tool_call_id"))
        val parts = first.getJSONArray("content")
        assertEquals("文字保留、图片全部去掉、末尾补一条说明", 2, parts.length())
        assertEquals("截图结果", parts.getJSONObject(0).getString("text"))
        assertEquals(AgentImagePayloadStripper.OMITTED_NOTE, parts.getJSONObject(1).getString("text"))
        assertEquals(0, AgentImagePayloadStripper.imageCount(stripped))
        // 没有图片的消息不拷贝，也不被改动。
        assertSame(plain, stripped.get(1))
        assertSame(stringContent, stripped.get(2))
        // 原消息对象没有被就地修改。
        assertEquals(4, toolResult.getJSONArray("content").length())
        assertEquals(3, AgentImagePayloadStripper.imageCount(messages))
    }

    @Test
    fun observationBudgetTightensAfterProviderRejectedThePayload() {
        val budget = AgentObservationImageBudget()
        val start = budget.bytes
        budget.tighten()
        assertEquals(start / 2, budget.bytes)
        budget.tighten()
        budget.tighten()
        budget.tighten()
        budget.tighten()
        assertEquals("收紧有下限，不能把看图能力裁没", AgentObservationImageBudget.MIN_BYTES, budget.bytes)
        assertEquals(AgentObservationImageBudget.MIN_BYTES, AgentObservationImageBudget(1).bytes)
    }

    private fun historyWithImages(imageCount: Int): JSONArray = JSONArray().put(
        JSONObject().put("role", "user").put(
            "content",
            JSONArray().put(JSONObject().put("type", "text").put("text", "Latest observation image(s).")).also { parts ->
                repeat(imageCount) {
                    parts.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/png;base64,AAA")))
                }
            },
        ),
    )

    private fun request(messages: JSONArray) = ProviderRequest(
        AgentModelClient.ModelConfig(
            baseUrl = "https://example.invalid",
            apiKey = "test-key",
            model = "test-model",
            systemPrompt = "",
        ),
        messages,
        JSONArray(),
    )

    private fun complete(
        request: ProviderRequest,
        provider: AgentProviderClient,
        policy: ModelRetryPolicy = ModelRetryPolicy(),
        onEvent: (AgentEvent) -> Unit = {},
    ) = AgentModelRetry(policy = policy, waitBeforeRetry = { _, _ -> }).complete(
        initialRound = 1,
        initialRequest = request,
        provider = provider,
        controller = AgentRunController(),
        onEvent = onEvent,
        onProviderEvent = { _, _ -> },
        discardAttemptReasoning = {},
    )

    private fun response() = ProviderResponse(JSONObject().put("content", "完成").put("finish_reason", "stop"))

    private fun provider(action: (ProviderRequest, (ProviderEvent) -> Unit) -> ProviderResponse) =
        object : AgentProviderClient {
            override val id = "test"
            override val capabilities =
                ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS, true, true, true, false, false, false)

            override fun complete(
                request: ProviderRequest,
                runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit,
            ): ProviderResponse = action(request, onEvent)
        }
}
