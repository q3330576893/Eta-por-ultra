package io.github.mangi.eta.agent.display

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ETA15/D2 回归：虚拟屏输入信封协议（bind → envelope → dispatch → ack）。
 * 纯 JVM 测试——协议与 Dispatcher 不依赖 Android 运行时。
 */
class VirtualScreenInputProtocolTest {

    private val binding = VirtualScreenInputBinding(
        protocolVersion = VirtualScreenInputProtocol.VERSION,
        sessionId = "session-1",
        generation = 3L,
    )

    private fun tapEnvelope(sequence: Long, requestId: String = "req-$sequence"): VirtualScreenInputEnvelope =
        VirtualScreenInputProtocol.envelope(
            binding, sequence,
            JSONObject().put("action", "tap").put("x", 120).put("y", 80),
            requestId = requestId,
        )

    @Test
    fun envelopeRoundTripThroughDispatcherReturnsDispatchedAck() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val envelope = tapEnvelope(1)
        var applies = 0
        val response = dispatcher.dispatch(envelope.toRequest()) { applies++; JSONObject().put("ok", true) }

        assertEquals(true, response.optBoolean("ok"))
        assertEquals("INPUT_DISPATCHED", response.optString("code"))
        val ack = VirtualScreenInputProtocol.parseAck(envelope, response)
        assertEquals(VirtualScreenInputTerminal.DISPATCHED, ack?.terminal)
        assertEquals(false, ack?.verified)
        assertEquals(1, applies)
    }

    @Test
    fun replayingSameRequestIdIsIdempotentAndDoesNotApplyTwice() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val envelope = tapEnvelope(1)
        dispatcher.dispatch(envelope.toRequest()) { JSONObject().put("ok", true) }
        var applies = 0
        val replay = dispatcher.dispatch(envelope.toRequest()) { applies++; JSONObject().put("ok", true) }

        assertEquals(true, replay.optBoolean("ok"))
        assertEquals("INPUT_DISPATCHED", replay.optString("code"))
        assertEquals("重放必须直接返回缓存响应，不再执行 apply", 0, applies)
    }

    @Test
    fun sequenceGapsAreRejectedAndDoNotConsumeTheCounter() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        dispatcher.dispatch(tapEnvelope(1).toRequest()) { JSONObject().put("ok", true) }

        val skipped = dispatcher.dispatch(tapEnvelope(3).toRequest()) { JSONObject().put("ok", true) }
        assertEquals("INPUT_SEQUENCE_REJECTED", skipped.optString("code"))

        val next = dispatcher.dispatch(tapEnvelope(2).toRequest()) { JSONObject().put("ok", true) }
        assertEquals("被拒的序号不得推进计数器", "INPUT_DISPATCHED", next.optString("code"))
    }

    @Test
    fun staleGenerationIsRejectedAfterRebind() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val oldGeneration = VirtualScreenInputBinding(binding.protocolVersion, binding.sessionId, 2L)
        val stale = VirtualScreenInputProtocol.envelope(oldGeneration, 1, JSONObject().put("action", "back"))
        val response = dispatcher.dispatch(stale.toRequest()) { JSONObject().put("ok", true) }
        assertEquals("INPUT_GENERATION_STALE", response.optString("code"))
    }

    @Test
    fun bareInputActionIsGatedBehindEnvelope() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val bare = JSONObject().put("action", "tap").put("x", 1).put("y", 1)
        val response = dispatcher.dispatch(bare) { JSONObject().put("ok", true) }
        assertEquals("INPUT_ENVELOPE_REQUIRED", response.optString("code"))
    }

    @Test
    fun payloadWithNestedActionKeyIsUnsupported() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val envelope = VirtualScreenInputProtocol.envelope(
            binding, 1, JSONObject().put("action", "text").put("body", "hi"),
        )
        // 在完整 request 结构内把 action 塞回 payload，模拟越权载荷（顶层 action 保持 "input"）。
        val request = envelope.toRequest()
        request.getJSONObject("input").put("payload", JSONObject(envelope.payload).put("action", "switch_task"))
        val response = dispatcher.dispatch(request) { JSONObject().put("ok", true) }
        assertEquals("INPUT_ACTION_UNSUPPORTED", response.optString("code"))
    }

    @Test
    fun capabilityNegotiationRequiresFullSet() {
        val good = VirtualScreenInputProtocol.createCapabilities(JSONObject())
        assertTrue(VirtualScreenInputProtocol.supports(good))

        val shortCapabilities = JSONObject()
            .put("inputProtocolVersion", VirtualScreenInputProtocol.VERSION)
            .put("inputCapabilities", org.json.JSONArray(listOf("input-envelope")))
        assertFalse(VirtualScreenInputProtocol.supports(shortCapabilities))

        val oldVersion = JSONObject().put("inputProtocolVersion", 0)
        assertFalse(VirtualScreenInputProtocol.supports(oldVersion))
    }

    @Test
    fun bindEchoMismatchFailsParseBind() {
        val good = JSONObject().put("ok", true).put("inputBinding", JSONObject()
            .put("protocolVersion", binding.protocolVersion)
            .put("sessionId", binding.sessionId)
            .put("generation", binding.generation))
        assertTrue(VirtualScreenInputProtocol.parseBind(binding, good))

        val mismatch = JSONObject().put("ok", true).put("inputBinding", JSONObject()
            .put("protocolVersion", binding.protocolVersion)
            .put("sessionId", "other-session")
            .put("generation", binding.generation))
        assertFalse(VirtualScreenInputProtocol.parseBind(binding, mismatch))
    }

    @Test
    fun canonicalPayloadIsKeyOrderIndependent() {
        val first = VirtualScreenInputProtocol.envelope(
            binding, 1, JSONObject().put("action", "swipe").put("x1", 1).put("y1", 2).put("x2", 3).put("y2", 4))
        val second = VirtualScreenInputProtocol.envelope(
            binding, 1, JSONObject().put("y2", 4).put("x2", 3).put("y1", 2).put("x1", 1).put("action", "swipe"),
        requestId = first.requestId)
        assertEquals("规范化后的 payload 必须与键序无关", first.payload, second.payload)
    }

    @Test
    fun parseAckRejectsTamperedPayloadHash() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val envelope = tapEnvelope(1)
        val response = dispatcher.dispatch(envelope.toRequest()) { JSONObject().put("ok", true) }
        val ack = response.getJSONObject("inputAck")
        ack.put("payloadHash", "deadbeef")
        assertNull("payloadHash 不匹配的 ack 必须被整体拒绝",
            VirtualScreenInputProtocol.parseAck(envelope, response))
    }

    @Test
    fun oversizedPayloadIsRejectedAtEnvelopeConstruction() {
        val huge = "x".repeat(VirtualScreenInputProtocol.MAX_PAYLOAD_CHARS + 1)
        val error = runCatching {
            VirtualScreenInputProtocol.envelope(
                binding, 1, JSONObject().put("action", "text").put("body", huge))
        }.exceptionOrNull()
        assertEquals("INPUT_PAYLOAD_TOO_LARGE", error?.message)
    }

    @Test
    fun toStringNeverExposesPayloadOrRequestId() {
        val envelope = VirtualScreenInputProtocol.envelope(
            binding, 1, JSONObject().put("action", "text").put("body", "secret-typed-text"),
        )
        val rendered = envelope.toString()
        assertFalse(rendered.contains("secret-typed-text"))
        assertFalse(rendered.contains(envelope.requestId))
        assertTrue(rendered.contains("text"))
    }

    @Test
    fun bindRejectsNonIncreasingGeneration() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val stale = dispatcher.dispatch(
            VirtualScreenInputProtocol.bindRequest(binding.copy(generation = 3L))) { it }
        assertEquals(false, stale.optBoolean("ok"))
        assertEquals("INPUT_GENERATION_STALE", stale.optString("code"))

        val advanced = dispatcher.dispatch(
            VirtualScreenInputProtocol.bindRequest(binding.copy(generation = 4L))) { it }
        assertEquals(true, advanced.optBoolean("ok"))
        assertEquals(4L, advanced.getJSONObject("inputBinding").optLong("generation"))
    }

    @Test
    fun dispatcherRecordsAreBounded() {
        val dispatcher = VirtualScreenInputProtocol.Dispatcher(binding.sessionId, capacity = 2)
        dispatcher.dispatch(VirtualScreenInputProtocol.bindRequest(binding)) { it }
        val first = tapEnvelope(1)
        val second = tapEnvelope(2, requestId = "req-2")
        val third = tapEnvelope(3, requestId = "req-3")
        dispatcher.dispatch(first.toRequest()) { JSONObject().put("ok", true) }
        dispatcher.dispatch(second.toRequest()) { JSONObject().put("ok", true) }
        dispatcher.dispatch(third.toRequest()) { JSONObject().put("ok", true) }
        // 容量 2：req-1 已被逐出；重放旧 requestId 因序列早已推进而被拒，apply 绝不重跑。
        var applies = 0
        val replayOld = dispatcher.dispatch(first.toRequest()) { applies++; JSONObject().put("ok", true) }
        assertEquals("INPUT_SEQUENCE_REJECTED", replayOld.optString("code"))
        assertEquals("已推进的序列不允许重放执行", 0, applies)
        // 未被逐出的 req-3 仍走缓存命中。
        val replayNew = dispatcher.dispatch(third.toRequest()) { applies++; JSONObject().put("ok", true) }
        assertEquals("INPUT_DISPATCHED", replayNew.optString("code"))
        assertEquals(0, applies)
    }
}
