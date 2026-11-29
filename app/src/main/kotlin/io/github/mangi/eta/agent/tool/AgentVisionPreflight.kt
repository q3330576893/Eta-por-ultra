package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.data.model.ModelSource
import org.json.JSONObject

/** Pure checks against the selected run snapshot; never queries a provider or selects another model. */
internal object AgentVisionPreflight {
    data class Failure(
        val code: String,
        val providerId: String,
        val model: String,
        val source: ModelSource?,
    ) {
        val message: String
            get() = if (code == "VISION_TARGET_UNAVAILABLE") {
                "明确选择的视觉目标已停用、移除或图片能力尚未确认。原输入保留；请在模型设置重新选择或清除视觉路由后恢复输入。"
            } else if (code == "MODEL_VISION_UNSUPPORTED") {
                "当前所选模型不支持图片，请明确选择支持图片的模型后重试；本次未自动切换模型。"
            } else {
                "当前所选模型的图片能力尚未确认，请核对模型能力或明确选择支持图片的模型后重试；本次未自动切换模型。"
            }

        fun toJson(): JSONObject = JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .put("provider_id", providerId)
            .put("model", model)
            .put("capability_source", source?.name ?: "UNKNOWN")
            .put("automatic_model_routing", false)

        fun toToolResult(): AgentModelClient.ToolResult = AgentModelClient.ToolResult(toJson().toString())
    }

    fun failure(config: AgentModelClient.ModelConfig?): Failure? {
        if (config?.visionRouteSelected == true) {
            return if (io.github.mangi.eta.agent.model.AgentVisionRouter.hasValidatedTarget(config.visionRouteSnapshot)) null
            else Failure("VISION_TARGET_UNAVAILABLE", config.providerId, config.model, config.visionCapabilitySource)
        }
        return when (config?.visionSupport) {
        true -> null
        false -> Failure("MODEL_VISION_UNSUPPORTED", config?.providerId.orEmpty(), config?.model.orEmpty(), config?.visionCapabilitySource)
        null -> Failure("MODEL_VISION_UNKNOWN", config?.providerId.orEmpty(), config?.model.orEmpty(), config?.visionCapabilitySource)
        }
    }

    /**
     * A tool may have already performed an action before returning an unsolicited image. Keep its
     * original status, command and privacy marker, so omitting that image cannot trigger a replay.
     */
    fun filterResult(
        config: AgentModelClient.ModelConfig?,
        result: AgentModelClient.ToolResult,
    ): AgentModelClient.ToolResult {
        if (result.images.isEmpty()) return result
        val failure = failure(config) ?: return result
        val notice = failure.toJson().apply {
            remove("ok")
            put("omitted_image_count", result.images.size)
        }
        val content = runCatching { JSONObject(result.content) }.getOrNull()?.apply {
            put("_eta_image_omission", notice)
        }?.toString() ?: "${result.content}\n${notice}"
        return result.copy(content = content, images = emptyList())
    }
}
