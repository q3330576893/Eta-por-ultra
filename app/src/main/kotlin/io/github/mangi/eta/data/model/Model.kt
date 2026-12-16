package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Model(
    val id: String,
    val modelId: String,
    val displayName: String,
    val ownedBy: String? = null,
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val sortOrder: Int = 0,
    val contextWindow: Int? = null,
    val contextWindowOverride: Int? = null,
    val inputModalities: List<String> = listOf(TEXT_MODALITY),
    val outputModalities: List<String> = listOf(TEXT_MODALITY),
    val attachment: Boolean? = null,
    val toolCall: Boolean? = null,
    val reasoning: Boolean? = null,
    val reasoningCapabilities: ModelReasoningCapabilities? = null,
    val reasoningOverride: Boolean? = null,
    val reasoningCapabilitiesOverride: ModelReasoningCapabilities? = null,
    val structuredOutput: Boolean? = null,
    val supportsTemperature: Boolean? = null,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBody: List<CustomBody> = emptyList(),
    val source: ModelSource = ModelSource.MANUAL,
    val createdAt: Long = System.currentTimeMillis(),
    /** 用户的明确覆盖；null 保持来源能力或未知，不从模型名称猜测。 */
    val visionOverride: Boolean? = null,
    /** 视觉元数据自身的来源；旧数据为 null，已知能力兼容回退到条目来源。 */
    val visionMetadataSource: ModelSource? = null,
) {
    val effectiveContextWindow: Int?
        // 未显式覆盖时回退到模型自带上下文长度，避免目录/来源声明的窗口被忽略。
        get() = contextWindowOverride ?: contextWindow

    val effectiveReasoning: Boolean?
        get() = reasoningOverride ?: reasoning

    val effectiveReasoningCapabilities: ModelReasoningCapabilities?
        get() = when (reasoningOverride) {
            false -> null
            true -> reasoningCapabilitiesOverride ?: ModelReasoningCapabilities()
            null -> reasoningCapabilities
        }

    /** 默认只有 text 模态并不是已知的“不支持图像”；缺少元数据时保留未知。 */
    val effectiveVision: Boolean?
        get() = visionOverride ?: when {
            attachment == true || inputModalities.any { it.equals(IMAGE_MODALITY, ignoreCase = true) } -> true
            attachment == false -> false
            else -> null
        }

    val visionCapabilitySource: ModelSource?
        get() = when {
            visionOverride != null -> ModelSource.MANUAL
            effectiveVision != null -> visionMetadataSource ?: source
            else -> null
        }

    val supportsVision: Boolean
        get() = effectiveVision == true

    val supportsTools: Boolean
        get() = toolCall == true

    val supportsReasoning: Boolean
        get() = effectiveReasoning == true

    companion object {
        const val TEXT_MODALITY = "text"
        const val IMAGE_MODALITY = "image"
    }
}

@Serializable
enum class ModelSource {
    MANUAL,
    REMOTE,
    CATALOG,
}
