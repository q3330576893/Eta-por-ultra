package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.CustomBody
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject

@Serializable
internal enum class ModelCapabilityProbeKind { TEXT, IMAGE, TOOL }

/** Bounded local classifications only; provider text, errors and payloads never enter a record. */
@Serializable
internal enum class ModelCapabilityProbeStatus {
    VERIFIED, RESPONSE_MISMATCH, AUTH_FAILED, RATE_LIMITED, TIMED_OUT,
    NETWORK_FAILED, PROVIDER_FAILED, CANCELLED, UNAVAILABLE, STALE,
}

@Serializable
internal data class ModelCapabilityProbeResult(
    val kind: ModelCapabilityProbeKind,
    val protocol: String,
    val testedAtEpochMs: Long,
    val elapsedMs: Long,
    val status: ModelCapabilityProbeStatus,
)

/** One explicit capability, one provider.complete invocation, no agent loop and no tool executor. */
internal class ModelCapabilityProbe(
    private val providerFactory: (AgentModelClient.ModelConfig) -> AgentProviderClient = ProviderClientFactory::getClient,
    private val timeoutMs: Long = 15_000L,
    private val now: () -> Long = System::currentTimeMillis,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    fun probe(
        config: AgentModelClient.ModelConfig,
        kind: ModelCapabilityProbeKind,
        controller: AgentRunController,
    ): ModelCapabilityProbeResult {
        val at = now()
        val start = nanoTime()
        var protocol = "unresolved"
        fun result(status: ModelCapabilityProbeStatus) = ModelCapabilityProbeResult(
            kind, protocol, at, ((nanoTime() - start) / 1_000_000L).coerceAtLeast(0), status,
        )
        if (controller.isCancelled) return result(ModelCapabilityProbeStatus.CANCELLED)
        if (ProviderAuthModes.isBorrowedVendor(config.authMode)) return result(ModelCapabilityProbeStatus.UNAVAILABLE)
        // Subscription sessions may perform implicit refresh/replay. Probes intentionally use one API-key HTTP call.
        if (config.authMode != ProviderAuthModes.API_KEY) return result(ModelCapabilityProbeStatus.UNAVAILABLE)
        val deadline = AgentModelCallDeadline(controller, timeoutMs)
        var httpCode: Int? = null
        return try {
            deadline.controller.throwIfCancelled()
            val clean = probeConfig(config)
            val provider = providerFactory(clean)
            protocol = provider.capabilities.endpoint.name
            val request = ProviderRequest(
                config = clean,
                messages = JSONArray().put(message(kind)),
                tools = if (kind == ModelCapabilityProbeKind.TOOL) echoTool() else JSONArray(),
                purpose = ProviderRequestPurpose.CHAT,
                callTimeoutMs = timeoutMs.coerceAtLeast(1L),
            )
            val response = provider.complete(request, deadline.controller) { event ->
                deadline.controller.throwIfCancelled()
                when (event) {
                    is ProviderEvent.ResponseHeaders -> httpCode = event.httpCode
                    is ProviderEvent.HostedToolStarted, is ProviderEvent.SearchSuggestions -> throw UnexpectedHostedTool()
                    else -> Unit
                }
            }
            deadline.controller.throwIfCancelled()
            result(if (matches(kind, response)) ModelCapabilityProbeStatus.VERIFIED else ModelCapabilityProbeStatus.RESPONSE_MISMATCH)
        } catch (failure: Exception) {
            result(when {
                controller.isCancelled -> ModelCapabilityProbeStatus.CANCELLED
                deadline.isExpired || failure is InterruptedIOException ||
                    (failure as? AgentModelFailure)?.code in setOf("MODEL_TIMEOUT", "HTTP_408", "HTTP_504", "HTTP_524") -> ModelCapabilityProbeStatus.TIMED_OUT
                httpCode == 401 || httpCode == 403 || (failure as? AgentModelFailure)?.code in setOf("HTTP_401", "HTTP_403", "OAUTH_UNAUTHORIZED") -> ModelCapabilityProbeStatus.AUTH_FAILED
                httpCode == 429 || (failure as? AgentModelFailure)?.code == "HTTP_429" -> ModelCapabilityProbeStatus.RATE_LIMITED
                failure is UnexpectedHostedTool -> ModelCapabilityProbeStatus.RESPONSE_MISMATCH
                failure is IOException -> ModelCapabilityProbeStatus.NETWORK_FAILED
                else -> ModelCapabilityProbeStatus.PROVIDER_FAILED
            })
        } finally {
            deadline.close()
        }
    }

    private fun probeConfig(config: AgentModelClient.ModelConfig): AgentModelClient.ModelConfig {
        val cap = when {
            config.providerType == ProviderTypes.GEMINI -> CustomBody("generation_config", kotlinx.serialization.json.buildJsonObject { put("max_output_tokens", JsonPrimitive(256)) })
            config.providerType == ProviderTypes.ANTHROPIC -> CustomBody("max_tokens", JsonPrimitive(256))
            config.openAiEndpointMode == io.github.mangi.eta.data.model.OpenAiEndpointMode.RESPONSES -> CustomBody("max_output_tokens", JsonPrimitive(256))
            else -> CustomBody("max_tokens", JsonPrimitive(256))
        }
        return config.copy(
            systemPrompt = "", extraBodyJson = "", customBody = listOf(cap),
            hostedWebSearchEnabled = false, supportsSearchSuggestions = false,
            terminalTools = false, browserTools = false, deviceDirectTools = false,
            deviceSensitiveReadTools = false, deviceSensitiveActionTools = false, subagentTools = false,
            autoCompactionEnabled = false, thinkingEnabled = false, reasoningCapabilities = null,
            reasoningEffort = if (config.providerType == ProviderTypes.GEMINI) ReasoningEffort.DEFAULT else ReasoningEffort.OFF,
            sessionSamplingOverride = null, retryMaxAttempts = 1,
        )
    }

    private fun message(kind: ModelCapabilityProbeKind): JSONObject = JSONObject().put("role", "user").put(
        "content", when (kind) {
            ModelCapabilityProbeKind.TEXT -> "Reply with exactly $TOKEN."
            ModelCapabilityProbeKind.IMAGE -> JSONArray()
                .put(JSONObject().put("type", "text").put("text", "Name the solid color of this image. Reply with one uppercase English color word only."))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/png;base64,$PNG")))
            ModelCapabilityProbeKind.TOOL -> "Call eta_capability_echo once with value $TOKEN. Do not call anything else."
        },
    )

    private fun echoTool() = JSONArray().put(JSONObject().put("type", "function").put("function", JSONObject()
        .put("name", "eta_capability_echo")
        .put("description", "Return the supplied fixed test value. This definition is never executed.")
        .put("parameters", JSONObject().put("type", "object")
            .put("properties", JSONObject().put("value", JSONObject().put("type", "string").put("enum", JSONArray().put(TOKEN))))
            .put("required", JSONArray().put("value")).put("additionalProperties", false))))

    private fun matches(kind: ModelCapabilityProbeKind, response: ProviderResponse): Boolean {
        val message = response.assistantMessage
        if (message.optString("role") != "assistant") return false
        val calls = message.optJSONArray("tool_calls")
        return if (kind == ModelCapabilityProbeKind.TOOL) {
            if (response.stopReason != AssistantStopReason.TOOL_USE || calls?.length() != 1) return false
            val call = calls.optJSONObject(0) ?: return false
            val function = call.optJSONObject("function") ?: return false
            val arguments = runCatching { JSONObject(function.optString("arguments")) }.getOrNull() ?: return false
            call.optString("id").isNotBlank() && function.optString("name") == "eta_capability_echo" &&
                arguments.length() == 1 && arguments.opt("value") == TOKEN
        } else {
            response.stopReason == AssistantStopReason.END_TURN && (calls == null || calls.length() == 0) &&
                message.opt("content") is String && message.getString("content").trim() ==
                if (kind == ModelCapabilityProbeKind.IMAGE) "RED" else TOKEN
        }
    }

    private class UnexpectedHostedTool : IllegalStateException()

    private companion object {
        const val TOKEN = "ETA_PROBE_OK"
        // One red pixel; generated fixture, no user image or external URL.
        const val PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC"
    }
}
