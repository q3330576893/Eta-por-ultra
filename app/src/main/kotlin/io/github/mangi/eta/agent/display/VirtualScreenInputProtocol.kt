package io.github.mangi.eta.agent.display

import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class VirtualScreenInputBinding(
    val protocolVersion: Int,
    val sessionId: String,
    val generation: Long,
)

internal enum class VirtualScreenInputTerminal { DISPATCHED, REJECTED, CANCELLED, TIMED_OUT, UNKNOWN }

/** Dispatch acknowledgement, never proof that the target editor accepted or displayed input. */
internal data class VirtualScreenInputAck(
    val binding: VirtualScreenInputBinding,
    val sequence: Long,
    val requestId: String,
    val terminal: VirtualScreenInputTerminal,
    val code: String,
    val verified: Boolean = false,
)

internal data class VirtualScreenInputBindResult(
    val binding: VirtualScreenInputBinding?,
    val code: String,
    val legacy: Boolean = false,
)

/** Immutable payload; callers must not retain a mutable JSONObject as the queued command. */
internal data class VirtualScreenInputEnvelope(
    val protocolVersion: Int,
    val sessionId: String,
    val generation: Long,
    val sequence: Long,
    val requestId: String,
    val action: String,
    val payload: String,
) {
    val binding: VirtualScreenInputBinding get() = VirtualScreenInputBinding(protocolVersion, sessionId, generation)
    fun toRequest(): JSONObject = JSONObject().put("action", "input").put("input", JSONObject()
        .put("protocolVersion", protocolVersion).put("sessionId", sessionId).put("generation", generation)
        .put("sequence", sequence).put("requestId", requestId).put("action", action).put("payload", JSONObject(payload)))

    // Do not expose typed text or clipboard-related arguments in diagnostics.
    override fun toString(): String = "InputEnvelope(version=$protocolVersion,generation=$generation,sequence=$sequence,action=$action)"
}

internal object VirtualScreenInputProtocol {
    const val VERSION = 1
    const val MAX_PAYLOAD_CHARS = 32_768
    const val MAX_RECORDS = 128
    val CAPABILITIES = setOf("input-envelope", "bind-generation", "deduplicated-ack")
    val INPUT_ACTIONS = setOf("text", "key", "back", "tap", "swipe", "long_press", "touch", "switch_task")

    fun envelope(
        binding: VirtualScreenInputBinding,
        sequence: Long,
        args: JSONObject,
        requestId: String = UUID.randomUUID().toString(),
    ): VirtualScreenInputEnvelope {
        val action = args.getString("action")
        require(action in INPUT_ACTIONS) { "INPUT_ACTION_UNSUPPORTED" }
        val payload = JSONObject(args.toString()).apply { remove("action") }
        val encoded = canonical(payload)
        require(encoded.length <= MAX_PAYLOAD_CHARS) { "INPUT_PAYLOAD_TOO_LARGE" }
        require(binding.protocolVersion == VERSION && binding.sessionId.isNotBlank() && binding.generation > 0) { "INPUT_BINDING_INVALID" }
        require(sequence > 0 && requestId.length in 1..96) { "INPUT_ID_INVALID" }
        return VirtualScreenInputEnvelope(VERSION, binding.sessionId, binding.generation, sequence, requestId, action, encoded)
    }

    private fun decode(request: JSONObject): VirtualScreenInputEnvelope {
        val value = request.getJSONObject("input")
        return VirtualScreenInputEnvelope(
            value.getInt("protocolVersion"), value.getString("sessionId"), value.getLong("generation"),
            value.getLong("sequence"), value.getString("requestId"), value.getString("action"),
            canonical(value.getJSONObject("payload")),
        )
    }

    fun createCapabilities(response: JSONObject): JSONObject = response
        .put("inputProtocolVersion", VERSION).put("inputCapabilities", JSONArray(CAPABILITIES.toList()))

    fun supports(response: JSONObject): Boolean {
        if (response.optInt("inputProtocolVersion", 0) != VERSION) return false
        val capabilities = response.optJSONArray("inputCapabilities") ?: return false
        val values = (0 until capabilities.length()).map { capabilities.optString(it) }.toSet()
        return values.containsAll(CAPABILITIES)
    }

    fun bindRequest(binding: VirtualScreenInputBinding): JSONObject = JSONObject().put("action", "bind-input")
        .put("protocolVersion", binding.protocolVersion).put("sessionId", binding.sessionId).put("generation", binding.generation)

    fun parseBind(binding: VirtualScreenInputBinding, response: JSONObject): Boolean {
        val echo = response.optJSONObject("inputBinding") ?: return false
        return response.optBoolean("ok") && echo.optInt("protocolVersion", 0) == binding.protocolVersion &&
            echo.optString("sessionId") == binding.sessionId && echo.optLong("generation", -1) == binding.generation
    }

    fun terminal(envelope: VirtualScreenInputEnvelope, terminal: VirtualScreenInputTerminal, code: String) =
        VirtualScreenInputAck(envelope.binding, envelope.sequence, envelope.requestId, terminal, code)

    fun response(envelope: VirtualScreenInputEnvelope, ack: VirtualScreenInputAck): JSONObject = JSONObject()
        .put("ok", ack.terminal == VirtualScreenInputTerminal.DISPATCHED).put("code", ack.code).put("verified", false)
        .put("requires_observation", true).put("inputAck", JSONObject()
            .put("protocolVersion", ack.binding.protocolVersion).put("sessionId", ack.binding.sessionId)
            .put("generation", ack.binding.generation).put("sequence", ack.sequence).put("requestId", ack.requestId)
            .put("action", envelope.action).put("payloadHash", payloadHash(envelope))
            .put("terminal", ack.terminal.name).put("code", ack.code).put("verified", false))

    /** A response from another request is not a success, even when its top-level ok is true. */
    fun parseAck(envelope: VirtualScreenInputEnvelope, response: JSONObject): VirtualScreenInputAck? {
        val echo = response.optJSONObject("inputAck") ?: return null
        if (echo.optInt("protocolVersion", 0) != envelope.protocolVersion || echo.optString("sessionId") != envelope.sessionId ||
            echo.optLong("generation", -1) != envelope.generation || echo.optLong("sequence", -1) != envelope.sequence ||
            echo.optString("requestId") != envelope.requestId || echo.optString("action") != envelope.action ||
            echo.optString("payloadHash") != payloadHash(envelope)) return null
        val state = VirtualScreenInputTerminal.entries.firstOrNull { it.name == echo.optString("terminal") } ?: return null
        val code = echo.optString("code").takeIf { Regex("[A-Z0-9_]{1,80}").matches(it) } ?: return null
        if (response.optBoolean("ok") != (state == VirtualScreenInputTerminal.DISPATCHED)) return null
        return terminal(envelope, state, code) // verified remains false, irrespective of a helper's claim.
    }

    private fun payloadHash(envelope: VirtualScreenInputEnvelope): String = MessageDigest.getInstance("SHA-256")
        .digest((envelope.action + "\n" + envelope.payload).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") {
            JSONObject.quote(it) + ":" + canonical(value.get(it))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
        is String -> JSONObject.quote(value)
        is Number, is Boolean -> value.toString()
        else -> error("INPUT_PAYLOAD_INVALID")
    }

    /** This is the helper's actual pre-dispatch gate, shared with hermetic apply-counter tests. */
    class Dispatcher(private val sessionId: String, capacity: Int = MAX_RECORDS) {
        private val capacity = capacity.coerceIn(1, MAX_RECORDS)
        private var generation = 0L
        private var sequence = 0L
        private data class Record(val envelope: VirtualScreenInputEnvelope, val response: String)
        private val records = LinkedHashMap<String, Record>()

        @Synchronized
        fun dispatch(request: JSONObject, apply: (JSONObject) -> JSONObject): JSONObject {
            val action = request.optString("action")
            if (action == "bind-input") return bind(request)
            // New helper never executes bare input. Existing non-input display operations are unchanged.
            if (action in INPUT_ACTIONS) return JSONObject().put("ok", false).put("code", "INPUT_ENVELOPE_REQUIRED")
            if (action != "input") return apply(request)
            val envelope = runCatching { decode(request) }.getOrNull()
                ?: return JSONObject().put("ok", false).put("code", "INPUT_ENVELOPE_INVALID")
            fun reject(code: String): JSONObject = response(envelope, terminal(envelope, VirtualScreenInputTerminal.REJECTED, code))
            if (envelope.protocolVersion != VERSION) return reject("INPUT_VERSION_UNSUPPORTED")
            if (envelope.sessionId != sessionId) return reject("INPUT_SESSION_MISMATCH")
            if (generation <= 0 || envelope.generation != generation) return reject("INPUT_GENERATION_STALE")
            if (envelope.sequence <= 0 || envelope.requestId.length !in 1..96) return reject("INPUT_ID_INVALID")
            if (envelope.payload.length > MAX_PAYLOAD_CHARS) return reject("INPUT_PAYLOAD_TOO_LARGE")
            val prior = records[envelope.requestId]
            if (prior != null) {
                return if (prior.envelope == envelope.copy(payload = payloadHash(envelope))) JSONObject(prior.response) else reject("INPUT_ID_CONFLICT")
            }
            if (envelope.sequence != sequence + 1 || sequence == Long.MAX_VALUE) return reject("INPUT_SEQUENCE_REJECTED")
            if (envelope.action !in INPUT_ACTIONS || JSONObject(envelope.payload).has("action")) return reject("INPUT_ACTION_UNSUPPORTED")
            // A consumed sequence is never reused, including partial/unknown dispatch failures.
            sequence = envelope.sequence
            val result = try {
                val effect = JSONObject(envelope.payload).put("action", envelope.action)
                val value = apply(effect)
                terminal(envelope, if (value.optBoolean("ok")) VirtualScreenInputTerminal.DISPATCHED else VirtualScreenInputTerminal.UNKNOWN,
                    if (value.optBoolean("ok")) "INPUT_DISPATCHED" else "INPUT_RESULT_UNKNOWN")
            } catch (_: Exception) {
                terminal(envelope, VirtualScreenInputTerminal.UNKNOWN, "INPUT_RESULT_UNKNOWN")
            }
            val encoded = response(envelope, result)
            // Store a digest rather than retaining the typed body in the bounded replay table.
            records[envelope.requestId] = Record(envelope.copy(payload = payloadHash(envelope)), encoded.toString())
            while (records.size > capacity) records.remove(records.keys.first())
            return encoded
        }

        private fun bind(request: JSONObject): JSONObject {
            val next = request.optLong("generation", -1)
            val binding = VirtualScreenInputBinding(request.optInt("protocolVersion", 0), request.optString("sessionId"), next)
            val code = when {
                binding.protocolVersion != VERSION -> "INPUT_VERSION_UNSUPPORTED"
                binding.sessionId != sessionId || sessionId.isBlank() -> "INPUT_SESSION_MISMATCH"
                next <= generation || next <= 0 -> "INPUT_GENERATION_STALE"
                else -> null
            }
            if (code != null) return JSONObject().put("ok", false).put("code", code)
            generation = next
            sequence = 0
            records.clear()
            return JSONObject().put("ok", true).put("verified", false).put("inputBinding", JSONObject()
                .put("protocolVersion", VERSION).put("sessionId", sessionId).put("generation", generation))
        }
    }
}
