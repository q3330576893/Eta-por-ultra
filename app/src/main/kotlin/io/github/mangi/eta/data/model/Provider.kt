package io.github.mangi.eta.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal object ProviderTypes {
    const val OPENAI_COMPATIBLE = "openai_compatible"
    const val ANTHROPIC = "anthropic"
    const val GEMINI = "gemini"
    const val CUSTOM = "custom"
}

internal object OpenAiEndpointMode {
    const val CHAT_COMPLETIONS = "chat_completions"
    const val RESPONSES = "responses"
}

internal object ProviderAuthModes {
    const val API_KEY = "api_key"
    const val OPENAI_CHATGPT = "openai_chatgpt"
    const val XAI_GROK = "xai_grok"

    /**
     * 借用厂商助手（当前实现为小布）自身的模型：不走 HTTP，
     * 经 Eta 模块 hook 把提问投进助手，再把回答旁路回来。
     */
    const val BREENO_TAP = "breeno_tap"

    fun isOAuth(mode: String): Boolean = mode == OPENAI_CHATGPT || mode == XAI_GROK

    fun isBorrowedVendor(mode: String): Boolean = mode == BREENO_TAP
}

internal object ProviderSourceTypes {
    const val CUSTOM = "custom"
    const val OPENAI = "openai"
    const val XAI = "xai"
    const val ANTHROPIC = "anthropic"
    const val GEMINI = "gemini"
    const val BAILIAN = "bailian"
    const val DEEPSEEK = "deepseek"
    const val MOONSHOT = "moonshot"
    const val MIMO = "mimo"
    const val MINIMAX = "minimax"
    const val STEPFUN = "stepfun"
    const val SILICONFLOW = "siliconflow"
    const val OPENROUTER = "openrouter"
    const val MISTRAL = "mistral"
    const val ZHIPU = "zhipu"
    const val VOLCENGINE = "volcengine"
    const val QIANFAN = "qianfan"
    const val HUNYUAN = "hunyuan"
}

@Serializable
sealed interface ProviderSetting {
    val id: String
    val name: String
    val baseUrl: String
    val sourceType: String
    val apiKey: String
    val authMode: String
    val isEnabled: Boolean
    val isBuiltIn: Boolean
    val sortOrder: Int
    val systemPrompt: String?
    val models: List<Model>
    val customHeaders: List<CustomHeader>
    val customBody: List<CustomBody>
    val createdAt: Long
    val hostedWebSearchEnabled: Boolean
        get() = false
}

@Serializable
@SerialName(ProviderTypes.OPENAI_COMPATIBLE)
data class OpenAiCompatibleProviderSetting(
    override val id: String,
    override val name: String,
    override val baseUrl: String,
    override val sourceType: String = ProviderSourceTypes.CUSTOM,
    override val apiKey: String = "",
    override val isEnabled: Boolean = true,
    override val isBuiltIn: Boolean = false,
    override val sortOrder: Int = 0,
    override val systemPrompt: String? = null,
    override val models: List<Model> = emptyList(),
    override val customHeaders: List<CustomHeader> = emptyList(),
    override val customBody: List<CustomBody> = emptyList(),
    override val createdAt: Long = System.currentTimeMillis(),
    val endpointMode: String = OpenAiEndpointMode.CHAT_COMPLETIONS,
    override val hostedWebSearchEnabled: Boolean = false,
    override val authMode: String = ProviderAuthModes.API_KEY,
) : ProviderSetting

@Serializable
@SerialName(ProviderTypes.ANTHROPIC)
data class AnthropicProviderSetting(
    override val id: String,
    override val name: String,
    override val baseUrl: String,
    override val sourceType: String = ProviderSourceTypes.CUSTOM,
    override val apiKey: String = "",
    override val isEnabled: Boolean = true,
    override val isBuiltIn: Boolean = false,
    override val sortOrder: Int = 0,
    override val systemPrompt: String? = null,
    override val models: List<Model> = emptyList(),
    override val customHeaders: List<CustomHeader> = emptyList(),
    override val customBody: List<CustomBody> = emptyList(),
    override val createdAt: Long = System.currentTimeMillis(),
    val anthropicVersion: String = DEFAULT_ANTHROPIC_VERSION,
    override val authMode: String = ProviderAuthModes.API_KEY,
) : ProviderSetting {
    companion object {
        const val DEFAULT_ANTHROPIC_VERSION = "2023-06-01"
    }
}

@Serializable
@SerialName(ProviderTypes.GEMINI)
data class GeminiProviderSetting(
    override val id: String,
    override val name: String,
    override val baseUrl: String = DEFAULT_BASE_URL,
    override val sourceType: String = ProviderSourceTypes.GEMINI,
    override val apiKey: String = "",
    override val isEnabled: Boolean = true,
    override val isBuiltIn: Boolean = false,
    override val sortOrder: Int = 0,
    override val systemPrompt: String? = null,
    override val models: List<Model> = emptyList(),
    override val customHeaders: List<CustomHeader> = emptyList(),
    override val customBody: List<CustomBody> = emptyList(),
    override val createdAt: Long = System.currentTimeMillis(),
    override val hostedWebSearchEnabled: Boolean = false,
) : ProviderSetting {
    override val authMode: String get() = ProviderAuthModes.API_KEY

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    }
}

@Serializable
@SerialName(ProviderTypes.CUSTOM)
data class CustomProviderSetting(
    override val id: String,
    override val name: String,
    override val baseUrl: String,
    override val sourceType: String = ProviderSourceTypes.CUSTOM,
    override val apiKey: String = "",
    override val isEnabled: Boolean = true,
    override val isBuiltIn: Boolean = false,
    override val sortOrder: Int = 0,
    override val systemPrompt: String? = null,
    override val models: List<Model> = emptyList(),
    override val customHeaders: List<CustomHeader> = emptyList(),
    override val customBody: List<CustomBody> = emptyList(),
    override val createdAt: Long = System.currentTimeMillis(),
    val endpointMode: String = OpenAiEndpointMode.CHAT_COMPLETIONS,
    override val hostedWebSearchEnabled: Boolean = false,
    override val authMode: String = ProviderAuthModes.API_KEY,
) : ProviderSetting

internal val ProviderSetting.runtimeProviderType: String
    get() = when (this) {
        is AnthropicProviderSetting -> ProviderTypes.ANTHROPIC
        is GeminiProviderSetting -> ProviderTypes.GEMINI
        is OpenAiCompatibleProviderSetting,
        is CustomProviderSetting -> ProviderTypes.OPENAI_COMPATIBLE
    }

internal val ProviderSetting.typeLabel: String
    get() = when (this) {
        is AnthropicProviderSetting -> "Anthropic Messages"
        is GeminiProviderSetting -> "Gemini Interactions"
        is OpenAiCompatibleProviderSetting -> "OpenAI 兼容"
        is CustomProviderSetting -> "自定义 OpenAI 兼容"
    }

internal val ProviderSetting.displayApiKeySummary: String
    get() = when {
        apiKey.isBlank() -> "未填写"
        apiKey.length <= 8 -> "*".repeat(apiKey.length)
        else -> "${apiKey.take(4)}${"*".repeat(apiKey.length - 8)}${apiKey.takeLast(4)}"
    }

internal fun ProviderSetting.withModels(models: List<Model>): ProviderSetting =
    when (this) {
        is OpenAiCompatibleProviderSetting -> copy(models = models)
        is AnthropicProviderSetting -> copy(models = models)
        is GeminiProviderSetting -> copy(models = models)
        is CustomProviderSetting -> copy(models = models)
    }

internal fun ProviderSetting.withSortOrder(sortOrder: Int): ProviderSetting =
    when (this) {
        is OpenAiCompatibleProviderSetting -> copy(sortOrder = sortOrder)
        is AnthropicProviderSetting -> copy(sortOrder = sortOrder)
        is GeminiProviderSetting -> copy(sortOrder = sortOrder)
        is CustomProviderSetting -> copy(sortOrder = sortOrder)
    }

internal fun ProviderSetting.withId(id: String): ProviderSetting =
    when (this) {
        is OpenAiCompatibleProviderSetting -> copy(id = id)
        is AnthropicProviderSetting -> copy(id = id)
        is GeminiProviderSetting -> copy(id = id)
        is CustomProviderSetting -> copy(id = id)
    }

internal fun ProviderSetting.withApiKey(apiKey: String): ProviderSetting =
    when (this) {
        is OpenAiCompatibleProviderSetting -> copy(apiKey = apiKey)
        is AnthropicProviderSetting -> copy(apiKey = apiKey)
        is GeminiProviderSetting -> copy(apiKey = apiKey)
        is CustomProviderSetting -> copy(apiKey = apiKey)
    }

internal data class ProviderModel(val provider: ProviderSetting, val model: Model)

/** 服务商与模型都启用时才视为可用；会话绑定、选择器与发送共用这一判定。 */
internal fun List<ProviderSetting>.enabledModel(modelId: String?): ProviderModel? {
    modelId ?: return null
    for (provider in this) {
        if (!provider.isEnabled) continue
        provider.models.firstOrNull { it.id == modelId && it.isEnabled }?.let { return ProviderModel(provider, it) }
    }
    return null
}

internal fun List<ProviderSetting>.enabledModelBySelectionId(selectionId: String?): ProviderModel? {
    if (selectionId.isNullOrBlank()) return null
    return asSequence().filter { it.isEnabled }.flatMap { provider ->
        provider.models.asSequence().filter { it.isEnabled }.map { ProviderModel(provider, it) }
    }.singleOrNull { subagentModelSelectionId(it.provider.id, it.model.id) == selectionId }
}

internal fun List<ProviderSetting>.enabledModelsByApiId(apiId: String?): List<ProviderModel> {
    if (apiId.isNullOrBlank()) return emptyList()
    return flatMap { provider ->
        if (!provider.isEnabled) emptyList() else provider.models
            .filter { it.isEnabled && it.modelId == apiId }
            .map { ProviderModel(provider, it) }
    }
}

/** 按【对外 modelId】查找（如 cn:hy3）；旧授权仍按既有 provider 顺序兼容解析。 */
internal fun List<ProviderSetting>.enabledModelByApiId(apiId: String?): ProviderModel? {
    apiId ?: return null
    return enabledModelsByApiId(apiId).firstOrNull()
}

/** 新授权迁移时仅接受唯一 API id，重复名称必须由用户重新选择具体条目。 */
internal fun List<ProviderSetting>.enabledModelByUniqueApiId(apiId: String?): ProviderModel? =
    enabledModelsByApiId(apiId).singleOrNull()

/** 新授权使用 provider/local-model 键；历史配置仅在能唯一解析时升级，不猜测重复 API 名。 */
internal fun List<ProviderSetting>.resolveSubagentModelGrant(modelId: String?): ProviderModel? {
    if (modelId.isNullOrBlank()) return null
    if (SUBAGENT_MODEL_SELECTION_SEPARATOR in modelId) return enabledModelBySelectionId(modelId)
    val local = asSequence().filter { it.isEnabled }.flatMap { provider ->
        provider.models.asSequence().filter { it.isEnabled && it.id == modelId }
            .map { ProviderModel(provider, it) }
    }.toList()
    if (local.isNotEmpty()) return local.singleOrNull()
    return enabledModelByUniqueApiId(modelId)
}

internal fun ProviderSetting.selectedOrFirstModel(modelId: String?): Model? =
    models.firstOrNull { it.id == modelId && it.isEnabled }
        ?: models.filter { it.isEnabled }.minByOrNull { it.sortOrder }
