package io.github.mangi.eta.data.repository

import android.content.SharedPreferences
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.ModelRetryPolicyStore
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.SubagentSettings
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.model.runtimeProviderType
import io.github.mangi.eta.data.model.selectedOrFirstModel
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import io.github.mangi.eta.data.provider.ProviderSourceRegistry
import io.github.mangi.eta.data.provider.ProviderConnectionProfile
import io.github.mangi.eta.data.provider.ReasoningCapabilityResolver
import io.github.libxposed.service.XposedService
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object RuntimeConfigRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun selectedProviderIdFlow() = SettingsDataStore.selectedProviderIdFlow()

    fun selectedModelIdFlow() = SettingsDataStore.selectedModelIdFlow()

    fun subagentSettingsFlow() = SettingsDataStore.subagentSettingsFlow()

    suspend fun setSubagentSettings(settings: SubagentSettings) {
        SettingsDataStore.setSubagentSettings(settings)
    }

    /**
     * 解析 Subagent 实际运行所用的模型配置。
     *
     * 指定独立子模型时优先使用其配置。派发已选模型时要求其在重读后仍可用。
     * 工具开关继承父请求，并强制关闭 `subagentTools` 防止递归派发。
     */
    suspend fun subagentRuntimeConfig(
        primaryConfig: AgentModelClient.ModelConfig,
        overrideModelId: String? = null,
        overrideEffortWire: String? = null,
        requireAvailableOverride: Boolean = false,
    ): AgentModelClient.ModelConfig {
        // 子智能体模型只有一个来源：主 Agent 本次指定的（需已授权）。
        // 未指定就跟随主模型，不再读取历史上的「子智能体模型」单选，避免两套设置打架。
        val secondaryModelId = overrideModelId?.takeIf { it.isNotBlank() }
        val resolvedSecondary = if (secondaryModelId != null) {
            ProviderRepository.ensureBuiltInsMerged()
            ProviderRepository.allProviders().enabledModel(secondaryModelId).also {
                check(!requireAvailableOverride || it != null) {
                    "已选子模型 $secondaryModelId 或其服务商已停用或移除。"
                }
            }
        } else {
            null
        }
        // Hook 与模型配置绑定：指定子模型使用自己的 Hook，跟随主模型时保留父请求快照。
        val base = resolvedSecondary?.let { (provider, model) ->
            buildRuntimeConfig(provider, model)
        } ?: primaryConfig
        val explicitEffort = overrideEffortWire?.let { ReasoningEffort.fromWireValue(it) }
        val effort = when {
            explicitEffort != null -> {
                val capabilities = base.reasoningCapabilities
                when {
                    capabilities != null -> capabilities.normalize(explicitEffort)
                    explicitEffort == ReasoningEffort.OFF -> ReasoningEffort.OFF
                    else -> base.effectiveReasoningEffort
                }
            }
            resolvedSecondary != null -> base.effectiveReasoningEffort
            else -> primaryConfig.effectiveReasoningEffort
        }
        return base.copy(
            terminalTools = primaryConfig.terminalTools,
            browserTools = primaryConfig.browserTools,
            deviceDirectTools = primaryConfig.deviceDirectTools,
            deviceSensitiveReadTools = primaryConfig.deviceSensitiveReadTools,
            deviceSensitiveActionTools = primaryConfig.deviceSensitiveActionTools,
            subagentTools = false,
            thinkingEnabled = effort.enablesReasoning,
            reasoningEffort = effort,
            autoCompactionEnabled = primaryConfig.autoCompactionEnabled,
            supportsSearchSuggestions = false,
        )
    }

    suspend fun selectedProvider(): ProviderSetting? {
        val settings = ProviderRepository.repairSelection()
        return settings.selectedProviderId?.let { ProviderRepository.providerById(it) }
    }

    suspend fun setSelectedProviderId(id: String?) {
        val settings = SettingsDataStore.settings()
        val provider = id?.let { ProviderRepository.providerById(it) }
            ?.takeIf { it.isEnabled }
        val activeModel = provider
            ?.takeIf { it.id == settings.selectedProviderId }
            ?.models
            ?.firstOrNull { it.id == settings.selectedModelId && it.isEnabled }
        val rememberedModelId = provider?.let {
            SettingsDataStore.selectedModelIdForProvider(it.id)
        }
        val model = activeModel ?: provider?.selectedOrFirstModel(rememberedModelId)
        SettingsDataStore.setSelection(
            providerId = provider?.id,
            modelId = model?.id,
        )
        ProviderRepository.repairSelection()
    }

    suspend fun setSelectedModelId(id: String?) {
        val provider = id?.let { ProviderRepository.providerByModelId(it) }
            ?.takeIf { it.isEnabled }
        val model = provider?.models?.firstOrNull { it.id == id && it.isEnabled }
        SettingsDataStore.setSelection(
            providerId = provider?.id,
            modelId = model?.id,
        )
        ProviderRepository.repairSelection()
    }

    suspend fun currentRuntimeConfig(): AgentModelClient.ModelConfig? {
        ProviderRepository.ensureBuiltInsMerged()
        val settings = ProviderRepository.repairSelection()
        val provider = settings.selectedProviderId?.let { ProviderRepository.providerById(it) } ?: return null
        val model = provider.selectedOrFirstModel(settings.selectedModelId) ?: return null
        return VisionRoutingRepository.default().attach(buildRuntimeConfig(provider, model))
    }

    /**
     * 入口侧把用户开关并到运行配置上，供自动任务、语音等非界面入口使用。
     *
     * [buildRuntimeConfig] 只描述模型与凭据，工具开关取的是 [AgentModelClient.ModelConfig]
     * 的默认值（终端与敏感读取默认关闭）。Runtime 侧的 AgentRuntimePolicy 只做「与本机
     * 权限取交集」，无法把默认关闭的开关放大回来，所以入口必须自己带上用户开关。
     */
    fun withEntryToolPermissions(
        config: AgentModelClient.ModelConfig,
    ): AgentModelClient.ModelConfig = config.copy(
        terminalTools = Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS),
        browserTools = Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS),
        deviceDirectTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
        deviceSensitiveReadTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
        deviceSensitiveActionTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
        appRuntimeInspectDeep = Prefs.isEnabled(Prefs.Keys.AGENT_APP_RUNTIME_INSPECT_DEEP_TOOLS),
        subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
    )

    /** 会话绑定的模型仍可用时使用它，否则回落到默认模型。 */
    suspend fun runtimeConfigFor(modelId: String?): AgentModelClient.ModelConfig? {
        ProviderRepository.ensureBuiltInsMerged()
        ProviderRepository.allProviders().enabledModel(modelId)?.let { (provider, model) ->
            return VisionRoutingRepository.default().attach(buildRuntimeConfig(provider, model))
        }
        return currentRuntimeConfig()
    }

    /**
     * 对话标题生成用的运行配置：跟随会话模型，但剥掉一切工具、联网与采样覆盖。
     *
     * 标题请求只发一条系统指令和一段对话摘要，任何工具声明都会让部分网关回工具调用而不是
     * 纯文本，所以这里显式清零；强制思考的模型保留思考，其余一律关掉以省时省费。
     */
    suspend fun titleGeneratorConfig(modelId: String? = null): AgentModelClient.ModelConfig? {
        val base = runtimeConfigFor(modelId) ?: return null
        val mandatoryThinking = base.reasoningCapabilities?.mandatory == true
        return base.copy(
            systemPrompt = "",
            hostedWebSearchEnabled = false,
            supportsSearchSuggestions = false,
            terminalTools = false,
            browserTools = false,
            deviceDirectTools = false,
            deviceSensitiveReadTools = false,
            deviceSensitiveActionTools = false,
            appRuntimeInspectDeep = false,
            subagentTools = false,
            sessionSamplingOverride = null,
            thinkingEnabled = mandatoryThinking,
            reasoningEffort = if (mandatoryThinking) base.effectiveReasoningEffort else ReasoningEffort.OFF,
        )
    }

    suspend fun oauthRuntimeConfigFor(
        providerId: String,
        authMode: String,
        modelName: String,
        modelEntryId: String = "",
    ): AgentModelClient.ModelConfig? {
        if (!ProviderAuthModes.isOAuth(authMode)) return null
        val provider = ProviderRepository.providerById(providerId)
            ?.takeIf { it.isEnabled && it.authMode == authMode } ?: return null
        // 新入口按本地条目绑定；相同 API 模型名的另一个条目不能接管它的 Hook。
        // 旧入口缺少条目身份时维持原先按 API 模型名解析的兼容行为。
        val model = provider.models.firstOrNull {
            it.isEnabled && it.modelId == modelName && (modelEntryId.isEmpty() || it.id == modelEntryId)
        } ?: return null
        return VisionRoutingRepository.default().attach(buildRuntimeConfig(provider, model))
    }

    suspend fun syncToRemotePreferences(service: XposedService?): Boolean {
        val prefs = Prefs.remotePreferencesForUi(service) ?: return false
        val config = currentRuntimeConfig() ?: return clearRuntimeConfig(prefs)
        return writeRuntimeConfig(prefs, config)
    }

    suspend fun ensureDefaults(service: XposedService?) {
        ProviderRepository.ensureBuiltInsMerged()
        ProviderRepository.repairSelection()
        syncToRemotePreferences(service)
    }

    fun runtimeConfigJson(config: AgentModelClient.ModelConfig): String =
        json.encodeToString(if (config.authMode == ProviderAuthModes.API_KEY) config else config.copy(apiKey = ""))

    fun buildRuntimeConfig(provider: ProviderSetting, model: Model): AgentModelClient.ModelConfig {
        // 尊重用户清空提示词的选择：留空就是留空，不再回填默认提示词。
        // 角色卡会话由角色卡提示词接管；运行规则与工具边界在 AgentPromptBuilder 里另行拼接。
        val systemPrompt = provider.systemPrompt.orEmpty().trim()
        val sourceType = ProviderSourceRegistry.resolve(provider)
        val profile = ProviderConnectionProfile.forAuthMode(provider.authMode)
        val endpointMode = profile?.endpointMode ?: provider.endpointMode()
        val reasoningCapabilities = reasoningCapabilities(provider, model)
        val retryPolicy = ModelRetryPolicyStore.load().normalized()
        return AgentModelClient.ModelConfig(
            retryMaxAttempts = retryPolicy.maxAttempts,
            retryBaseDelayMs = retryPolicy.baseDelayMs,
            retryMaxDelayMs = retryPolicy.maxDelayMs,
            retryTotalBudgetMs = retryPolicy.totalBudgetMs,
            retryEnabled = retryPolicy.enabled,
            providerId = provider.id,
            providerName = provider.name,
            providerType = profile?.providerType ?: provider.runtimeProviderType,
            providerSourceType = sourceType,
            baseUrl = profile?.baseUrl ?: provider.baseUrl.trim(),
            apiKey = provider.apiKey.trim().takeIf { provider.authMode == ProviderAuthModes.API_KEY }.orEmpty(),
            authMode = provider.authMode,
            model = model.modelId.trim(),
            modelEntryId = model.id,
            modelDisplayName = model.displayName.trim(),
            contextWindow = model.effectiveContextWindow,
            visionSupport = model.effectiveVision,
            visionCapabilitySource = model.visionCapabilitySource,
            autoCompactionEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
            subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
            systemPrompt = systemPrompt,
            anthropicVersion = (provider as? AnthropicProviderSetting)?.anthropicVersion
                ?: AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION,
            openAiEndpointMode = endpointMode,
            hostedWebSearchEnabled = provider.hostedWebSearchEnabled,
            thinkingEnabled = reasoningCapabilities != null,
            reasoningEffort = reasoningCapabilities?.let { ReasoningEffort.DEFAULT }
                ?: ReasoningEffort.OFF,
            reasoningCapabilities = reasoningCapabilities,
            customHeaders = provider.customHeaders + model.customHeaders,
            customBody = provider.customBody + model.customBody,
        )
    }

    fun reasoningCapabilities(provider: ProviderSetting, model: Model): ModelReasoningCapabilities? {
        if (provider is GeminiProviderSetting) {
            return GeminiModelCapabilities.requestReasoningCapabilities(model.modelId)
        }
        val sourceType = ProviderSourceRegistry.resolve(provider)
        val inferOpenAiCatalog = sourceType == io.github.mangi.eta.data.model.ProviderSourceTypes.CUSTOM &&
            provider.endpointMode() == OpenAiEndpointMode.RESPONSES
        return ReasoningCapabilityResolver.resolve(
            sourceType = if (inferOpenAiCatalog) {
                io.github.mangi.eta.data.model.ProviderSourceTypes.OPENAI
            } else {
                sourceType
            },
            model = model,
            inferExactCatalogModel = inferOpenAiCatalog,
        )
    }

    private fun ProviderSetting.endpointMode(): String = when (this) {
        is OpenAiCompatibleProviderSetting -> endpointMode
        is CustomProviderSetting -> endpointMode
        is AnthropicProviderSetting, is GeminiProviderSetting -> ""
    }

    private fun writeRuntimeConfig(
        prefs: SharedPreferences,
        config: AgentModelClient.ModelConfig,
    ): Boolean =
        runCatching {
            prefs.edit()
                .putString(Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON, runtimeConfigJson(config))
                .commit()
        }.getOrDefault(false)

    private fun clearRuntimeConfig(prefs: SharedPreferences): Boolean =
        runCatching {
            prefs.edit()
                .remove(Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON)
                .commit()
        }.getOrDefault(false)
}
