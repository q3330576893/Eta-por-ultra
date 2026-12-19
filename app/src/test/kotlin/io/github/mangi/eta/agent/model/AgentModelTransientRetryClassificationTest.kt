package io.github.mangi.eta.agent.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 瞬时错误重试与上下文超限判定的回归。
 *
 * 三个真实误判：
 * 1. 上游对过载有 `overloaded_error` / `overloaded` / `Overloaded` / `__overloaded_error` 多种写法，
 *    原样字符串比较会漏判，用户看到「明明 503 却不重试」；
 * 2. 网关把过载/断流写成 SSE error 事件、只给自然语言正文，没有可比错误码；
 * 3. `rate limit exceeded` 这类限流正文里也含 `token limit`，被宽松短语判成上下文超限后，
 *    循环会去压缩历史，而真正原因只是限流。
 */
class AgentModelTransientRetryClassificationTest {

    private fun streamFailure(body: String): AgentModelFailure {
        val error = JSONObject(body).optJSONObject("error") ?: JSONObject(body)
        return AgentModelFailure.stream(error, error.optString("message"))
    }

    @Test
    fun overloadedErrorCodeIsRetryable() {
        val failure = streamFailure("""{"error":{"type":"overloaded_error"}}""")
        assertEquals("PROVIDER_STREAM_ERROR", failure.code)
        assertTrue("过载必须可重试", failure.retryable)
    }

    @Test
    fun overloadedCodeIsMatchedCaseInsensitively() {
        val failure = streamFailure("""{"error":{"code":"OVERLOADED","message":"model overloaded"}}""")
        assertTrue("大写错误码也必须识别", failure.retryable)
    }

    @Test
    fun namespacedOverloadedCodeIsRetryable() {
        val failure = streamFailure("""{"error":{"code":"__overloaded_error"}}""")
        assertTrue("带前缀的过载码必须可重试", failure.retryable)
    }

    @Test
    fun upstreamStreamFailureMessageWithoutCodeIsRetryable() {
        // 网关只给正文：这类断流一次网络抖动就会判死整轮任务。
        val failure = streamFailure("""{"error":{"message":"upstream stream failed"}}""")
        assertTrue("断流正文必须可重试", failure.retryable)
    }

    @Test
    fun capacityMessageWithoutCodeIsRetryable() {
        val failure = streamFailure(
            """{"error":{"message":"The model is at capacity, please retry your request"}}""",
        )
        assertTrue("容量不足必须可重试", failure.retryable)
    }

    @Test
    fun contextLengthCodeMapsToContextOverflow() {
        val body = """{"error":{"code":"context_length_exceeded","message":"too long"}}"""
        val failure = AgentModelFailure.http(400, body)
        assertEquals(AgentModelFailure.CONTEXT_OVERFLOW, failure.code)
        assertFalse("上下文超限不能重试", failure.retryable)
    }

    @Test
    fun modelContextWindowCodeMapsToContextOverflow() {
        val body = """{"error":{"code":"model_context_window_exceeded"}}"""
        assertEquals(AgentModelFailure.CONTEXT_OVERFLOW, AgentModelFailure.http(400, body).code)
    }

    @Test
    fun rateLimitWordingIsNotMistakenForContextOverflow() {
        // 正文同时含 rate limit 与 token limit：必须是限流，不能去压缩历史。
        val body = """{"error":{"message":"Rate limit exceeded: too many tokens per minute"}}"""
        val failure = AgentModelFailure.http(429, body)
        assertEquals("HTTP_429", failure.code)
        assertTrue("限流必须可重试", failure.retryable)
    }

    @Test
    fun throttlingWordingIsNotMistakenForContextOverflow() {
        val body = """{"error":{"message":"Throttling: token limit exceeded temporarily"}}"""
        assertEquals("HTTP_429", AgentModelFailure.http(429, body).code)
    }

    @Test
    fun goUsageLimitErrorIsPermanentDespiteCasing() {
        val body = """{"error":{"type":"GoUsageLimitError","message":"daily limit reached"}}"""
        val failure = AgentModelFailure.http(400, body)
        assertFalse("额度用尽不能反复重试", failure.retryable)
        assertTrue("必须提示账户侧限制：${failure.message}", failure.message.orEmpty().contains("额度或计费受限"))
    }

    @Test
    fun availableBalancePhraseIsPermanent() {
        val body = """{"error":{"message":"Your available balance is not enough to run this request"}}"""
        assertFalse(AgentModelFailure.http(400, body).retryable)
    }

    @Test
    fun requestTooLargeCodeMapsToContextOverflow() {
        val body = """{"error":{"code":"request_too_large"}}"""
        assertEquals(AgentModelFailure.CONTEXT_OVERFLOW, AgentModelFailure.http(400, body).code)
    }
}
