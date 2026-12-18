package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.prompt.AgentToolPolicyStore
import io.github.mangi.eta.agent.prompt.PromptCustomizationStore
import io.github.mangi.eta.agent.prompt.SessionSamplingOverride
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.CustomBody
import io.github.mangi.eta.data.model.CustomHeader
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderTypes
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import io.github.mangi.eta.data.provider.ProviderSourceRegistry
import io.github.mangi.eta.data.provider.isLocalEndpoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import org.json.JSONArray
import org.json.JSONObject

internal object AgentModelClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val traceFormatter = AgentTraceFormatter()

    fun loadConfig(): ModelConfig = loadConfig(
        runtimeJson = Prefs.getString(Prefs.Keys.AGENT_RUNTIME_CONFIG_JSON),
        // Hook processes have no local store; keep the policy already frozen into remote JSON.
        localRetryPolicy = Prefs.localAgentPreferences()?.let { ModelRetryPolicyStore.load() },
    )

    internal fun loadConfig(runtimeJson: String, localRetryPolicy: ModelRetryPolicy?): ModelConfig {
        if (runtimeJson.isNotBlank()) {
            runCatching {
                json.decodeFromString<ModelConfig>(runtimeJson)
            }.getOrNull()?.let { runtime ->
                val retryPolicy = (localRetryPolicy ?: ModelRetryPolicy.from(runtime)).normalized()
                val thinkingAllowed = Prefs.isEnabled(Prefs.Keys.AGENT_THINKING_ENABLED)
                val effort = if (thinkingAllowed) {
                    runtime.effectiveReasoningEffort
                } else {
                    ReasoningEffort.OFF
                }
                return runtime.copy(
                    retryMaxAttempts = retryPolicy.maxAttempts,
                    retryBaseDelayMs = retryPolicy.baseDelayMs,
                    retryMaxDelayMs = retryPolicy.maxDelayMs,
                    retryTotalBudgetMs = retryPolicy.totalBudgetMs,
                    retryEnabled = retryPolicy.enabled,
                    terminalTools = Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS),
                    browserTools = Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS),
                    deviceDirectTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
                    deviceSensitiveReadTools =
                        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
                    deviceSensitiveActionTools =
                        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
                    appRuntimeInspectDeep =
                        Prefs.isEnabled(Prefs.Keys.AGENT_APP_RUNTIME_INSPECT_DEEP_TOOLS),
                    thinkingEnabled = effort.enablesReasoning,
                    reasoningEffort = effort,
                    autoCompactionEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
                    subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
                )
            }
        }
        val retryPolicy = (localRetryPolicy ?: ModelRetryPolicy()).normalized()
        return ModelConfig(
            retryMaxAttempts = retryPolicy.maxAttempts,
            retryBaseDelayMs = retryPolicy.baseDelayMs,
            retryMaxDelayMs = retryPolicy.maxDelayMs,
            retryTotalBudgetMs = retryPolicy.totalBudgetMs,
            retryEnabled = retryPolicy.enabled,
            providerId = "builtin-openai",
            providerName = "OpenAI",
            providerType = ProviderTypes.OPENAI_COMPATIBLE,
            providerSourceType = ProviderSourceRegistry.resolve(
                providerId = "builtin-openai",
                baseUrl = "https://api.openai.com/v1",
                providerType = ProviderTypes.OPENAI_COMPATIBLE,
            ),
            baseUrl = "https://api.openai.com/v1",
            apiKey = "",
            model = "gpt-5.5",
            modelDisplayName = "GPT-5.5",
            systemPrompt = BuiltinProviders.DEFAULT_SYSTEM_PROMPT,
            autoCompactionEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
            subagentTools = Prefs.isEnabled(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
            terminalTools = Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            browserTools = Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS),
            deviceDirectTools = Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
            deviceSensitiveReadTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
            deviceSensitiveActionTools =
                Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
            appRuntimeInspectDeep =
                Prefs.isEnabled(Prefs.Keys.AGENT_APP_RUNTIME_INSPECT_DEEP_TOOLS),
            thinkingEnabled = Prefs.isEnabled(Prefs.Keys.AGENT_THINKING_ENABLED),
            reasoningEffort = ReasoningEffort.fromLegacy(
                Prefs.isEnabled(Prefs.Keys.AGENT_THINKING_ENABLED)
            ),
        )
    }

    fun complete(
        config: ModelConfig,
        prompt: String,
        toolExecutor: ToolExecutor,
        images: List<ModelImage> = emptyList(),
        history: List<ConversationMessage> = emptyList(),
        provider: AgentProviderClient = ProviderClientFactory.getClient(config),
        runController: AgentRunController = AgentRunController(),
        skillContext: SkillContext = SkillContext.EMPTY,
        memoryContext: AgentMemoryContext = AgentMemoryContext.DISABLED,
        additionalTools: JSONArray = JSONArray(),
        executionContext: TerminalExecutionContext? = null,
        capabilitiesProvider: () -> AgentToolCapabilities = { AgentToolCapabilities(rootAvailable = false) },
        sessionId: String = java.util.UUID.randomUUID().toString(),
        compactOnly: Boolean = false,
        operationId: String = sessionId,
        initialUserMessageId: String = "user-$operationId",
        initialSupplementIndex: Int = 0,
        roleplayContext: RoleplayRunContext? = null,
        rewriteReply: Boolean = false,
        assistantScreenContext: String = "",
        extraSystemContext: String = "",
        toolFilter: ((JSONArray) -> JSONArray)? = null,
        onContextSnapshot: (AgentContextSnapshot) -> Unit = {},
        onTranscript: (List<ConversationMessage>) -> Unit = {},
        restrictedToolNames: Set<String>? = null,
        /** 本次运行显式指定工具档位；null 时跟随 [LocalToolProfileStore] 的持久化档位。 */
        localProfileOverride: LocalToolProfile? = null,
        onEvent: (AgentEvent) -> Unit = {}
    ): ModelResponse.Text {
        config.validate()
        // 自定义提示词与工具白名单是正式配置：每次 run 开始读一次，避免轮内改动让前缀反复失效。
        val customization = PromptCustomizationStore.load()
        val toolPolicy = AgentToolPolicyStore.load()
        val runProfile = localProfileOverride ?: LocalToolProfileStore.current(config.providerId, config.model)
        // 延迟目录快照按运行归属键分组：并行子代理 / 后台复盘与主运行并发时互不串台。
        val runKey = operationId.ifBlank { sessionId }
        val initialCapabilities = capabilitiesProvider()
        var messages = AgentPromptBuilder.buildInitialMessages(
            config,
            prompt,
            images,
            history,
            skillContext,
            memoryContext,
            rootAvailable = initialCapabilities.rootAvailable,
            roleplayContext = roleplayContext,
            executionContext = executionContext,
            virtualScreenEnabled = initialCapabilities.virtualScreenEnabled,
            virtualScreenFallbackEnabled = initialCapabilities.virtualScreenFallbackEnabled,
            customization = customization,
            localProfile = runProfile,
            extraSystemContext = extraSystemContext,
        )
        // 跨模型切换：history 里可能残留上一模型的 reasoning/thinking 回放标记，或 Mistral 不接受的
        // 工具调用 id 格式。按目标来源清洗一次；Gemini 原生协议自己维护 thoughtSignature，不参与清洗。
        if (config.providerType != ProviderTypes.GEMINI) {
            messages = runCatching {
                JSONArray(
                    ProviderProtocolCompat.sanitizeForModelSwitch(
                        messages.toString(),
                        config.providerSourceType,
                    ),
                )
            }.getOrDefault(messages)
        }
        // 会话级 Instruct 模板：作为一条额外 system 消息插在 system 区块末尾（history 之前）。
        // 不修改 AgentPromptBuilder；四个 provider 的 Request 构造都会收集 system 消息，因此自动生效。
        val instruct = if (compactOnly) "" else config.sessionSamplingOverride?.instructTemplate?.trim().orEmpty()
        if (instruct.isNotEmpty()) {
            val insertAt = (0 until messages.length()).indexOfFirst {
                messages.optJSONObject(it)?.optString("role") != "system"
            }.let { if (it < 0) messages.length() else it }
            // JSONArray.put(index, value) replaces; move later messages before inserting.
            for (index in messages.length() downTo (insertAt + 1)) messages.put(index, messages.get(index - 1))
            messages.put(insertAt, JSONObject()
                .put("role", "system")
                .put("content", "<session_instruct>\n$instruct\n</session_instruct>"))
        }
        if (rewriteReply) {
            messages.put(messages.length() - 1, AgentConversationCodec.userTextMessage(
                "请只改写下面这条角色回复，保持已有事实与实际工具结果，以当前角色设定改善表达。" +
                    "这不是重新执行任务；不得调用任何工具、重读设备、更新记忆或编造缺失证据。只输出替代正文。\n" +
                    "<reply_to_rewrite>\n$prompt\n</reply_to_rewrite>",
            ))
        } else if (!compactOnly) {
            messages.getJSONObject(messages.length() - 1).put("_eta_message_id", initialUserMessageId)
            AssistantScreenContextProjection.attach(messages.getJSONObject(messages.length() - 1), assistantScreenContext)
        }
        if (!compactOnly && config.providerType == ProviderTypes.GEMINI) {
            GeminiEphemeralState.markRunStart(messages.getJSONObject(messages.length() - 1))
        }
        if (compactOnly) messages.remove(messages.length() - 1)
        val transcript = JSONArray()
        // 旧 history 中的无效消息可能在组装时被跳过，系统边界不能由 history 条数倒推。
        val systemCount = AgentPromptBuilder.buildSystemMessages(
            config, skillContext, memoryContext, initialCapabilities.rootAvailable, roleplayContext, executionContext, initialCapabilities.virtualScreenEnabled, initialCapabilities.virtualScreenFallbackEnabled, customization,
            localProfile = runProfile,
            extraSystemContext = extraSystemContext,
        ).length() + (if (instruct.isNotEmpty()) 1 else 0)
        // MCP 工具只在 run 开始时压一次：每轮重复解析这 190KB JSON 纯属浪费。
        val remoteToolNames = (0 until additionalTools.length()).mapNotNull { index ->
            additionalTools.optJSONObject(index)?.optJSONObject("function")?.optString("name")
                ?.takeIf { it.isNotBlank() }
        }.toSet()
        val compactedAdditionalTools = if (additionalTools.length() == 0) {
            additionalTools
        } else {
            JSONArray(additionalTools.toString()).also { AgentToolSchemaCompactor.compactMcp(it) }

        }
        fun toolsFor(capabilities: AgentToolCapabilities): JSONArray {
            val built = AgentToolDirectory.build(
                terminalTools = config.terminalTools,
                browserTools = config.browserTools,
                deviceDirectTools = config.deviceDirectTools,
                deviceSensitiveReadTools = config.deviceSensitiveReadTools,
                deviceSensitiveActionTools = config.deviceSensitiveActionTools,
                appRuntimeInspectDeep = config.appRuntimeInspectDeep,
                skillGitHubDiscovery = true,
                skillGitHubInstall = true,
                memoryTools = memoryContext.enabled,
                memoryWritable = roleplayContext == null,
                capabilities = capabilities,
                localWebSearch = !config.usesHostedWebSearch,
                localProfile = runProfile,
                policy = toolPolicy,
                additionalTools = compactedAdditionalTools,
                restrictedToolNames = restrictedToolNames,
                rewriteReply = rewriteReply,
                prompt = prompt,
                runKey = runKey,
            )
            // 子代理用 toolFilter 在父工具目录上裁剪；主运行不传，走原样。
            return toolFilter?.invoke(built) ?: built
        }
        val tools = toolsFor(initialCapabilities)
        // 只在请求侧丢最老轮次：数据库与界面一条不删；系统提示、记忆与当前输入永不裁。
        val trimOutcome = if (rewriteReply || compactOnly) AgentHistoryTrimmer.Outcome() else
            AgentHistoryTrimmer.trimInPlace(
                messages = messages,
                systemCount = systemCount,
                contextWindow = config.knownContextWindow,
                reservedTokens = AgentHistoryTrimmer.estimateTokens(tools.toString()),
            )
        if (trimOutcome.omittedMessages > 0) {
            onEvent(AgentEvent.HistoryTrimmed(trimOutcome.omittedMessages, trimOutcome.omittedUserRounds))
        }
        onEvent(
            AgentEvent.RunStarted(
                initialImages = images.size,
                initialImageBytes = images.sumOf { it.bytes },
                toolCount = tools.length(),
                terminalTools = config.terminalTools
            )
        )
        // 工具目录与系统提示都是请求前缀，按轮重算会让一次瞬时状态抖动废掉整段缓存。
        // Root 授权真正变化时整体重建；其余能力只增不减：短暂不可用的工具仍保留，执行时自行报告错误码。
        var promptRootAvailable = initialCapabilities.rootAvailable
        var publishedTools = tools
        var promptVirtualScreenEnabled = initialCapabilities.virtualScreenEnabled
        var promptVirtualScreenFallbackEnabled = initialCapabilities.virtualScreenFallbackEnabled
        fun toolsForRound(): JSONArray {
            val capabilities = capabilitiesProvider()
            if (capabilities.rootAvailable != promptRootAvailable ||
                capabilities.virtualScreenEnabled != promptVirtualScreenEnabled ||
                capabilities.virtualScreenFallbackEnabled != promptVirtualScreenFallbackEnabled) {
                val systemMessages = AgentPromptBuilder.buildSystemMessages(
                    config, skillContext, memoryContext, capabilities.rootAvailable, roleplayContext, executionContext, capabilities.virtualScreenEnabled, capabilities.virtualScreenFallbackEnabled, customization,
                    localProfile = runProfile,
                    extraSystemContext = extraSystemContext,
                )
                for (index in 0 until systemMessages.length()) {
                    messages.put(index, systemMessages.getJSONObject(index))
                }
                promptRootAvailable = capabilities.rootAvailable
                promptVirtualScreenEnabled = capabilities.virtualScreenEnabled
                promptVirtualScreenFallbackEnabled = capabilities.virtualScreenFallbackEnabled
                publishedTools = toolsFor(capabilities)
                return publishedTools
            }
            val published = toolNames(publishedTools)
            val added = toolsFor(capabilities).let { fresh ->
                (0 until fresh.length()).map(fresh::getJSONObject).filter { toolName(it) !in published }
            }
            if (added.isNotEmpty()) {
                publishedTools = JSONArray(publishedTools.toString()).also { merged -> added.forEach(merged::put) }
            }
            return publishedTools
        }
        val loop = AgentLoop(
            transcript = transcript,
            systemCount = systemCount,
            operationId = operationId,
            onContextSnapshot = if (rewriteReply) ({ _ -> }) else onContextSnapshot,
            onTranscript = onTranscript,
            sessionId = sessionId,
            config = config,
            messages = messages,
            tools = tools,
            provider = provider,
            toolExecutor = ToolExecutor { call ->
                // tool_search 按本次运行的归属键取延迟快照，避免并发运行串台；注入失败则原样下发。
                val searchCall = if (call.name == AgentToolSearch.TOOL_NAME) {
                    runCatching {
                        JSONObject(call.argumentsJson).put(AgentToolDeferredIndex.RUN_KEY_ARG, runKey)
                    }.getOrNull()?.let { call.copy(argumentsJson = it.toString()) } ?: call
                } else call
                if (!toolPolicy.allows(call.name)) {
                    ToolResult(JSONObject().put("ok", false).put("code", "TOOL_NOT_ALLOWED_BY_POLICY")
                        .put("message", "该工具不在本次工具白名单中，未执行").toString())
                } else if (restrictedToolNames != null && call.name !in restrictedToolNames) {
                    ToolResult(JSONObject().put("ok", false).put("code", "REVIEW_TOOL_DENIED")
                        .put("message", "此工具不属于自动复盘能力").toString())
                } else {
                    val unavailable = AgentToolRequirements.find(call.name)
                        ?.let { capabilitiesProvider().unavailableCode(call.name) }
                    if (unavailable == null) {
                        toolExecutor.execute(searchCall)
                    } else {
                        ToolResult(
                            JSONObject().put("ok", false).put("code", unavailable)
                                .put("message", "该工具当前不可用（$unavailable），本次未执行").toString(),
                        )
                    }
                }
            },
            runController = runController,
            traceFormatter = traceFormatter,
            onEvent = onEvent,
            purpose = if (rewriteReply) ProviderRequestPurpose.REPLY_REWRITE else ProviderRequestPurpose.CHAT,
            roleplayContext = roleplayContext,
            initialSupplementIndex = initialSupplementIndex,
            remoteToolNames = remoteToolNames,
            toolsForRound = ::toolsForRound,
        )
        val result = try {
            if (compactOnly) loop.compactOnly() else loop.run()
        } catch (throwable: Throwable) {
            throw AgentModelExecutionException(
                cause = throwable,
                contextSnapshot = if (rewriteReply) null else loop.contextSnapshot(),
                reasoningContent = loop.reasoningSnapshot(),
                transcript = AgentToolBatchRecovery.completeInterrupted(AgentConversationCodec.transcript(
                    transcript,
                    0,
                    loop.sensitiveToolCallIdsSnapshot(),
                )),
            )
        }
        return ModelResponse.Text(
            content = result.content,
            contextSnapshot = if (rewriteReply) null else loop.contextSnapshot(),
            reasoningContent = result.reasoningContent,
            transcript = AgentConversationCodec.transcript(
                transcript,
                0,
                result.sensitiveToolCallIds,
            ),
        )
    }

    private fun toolName(tool: JSONObject): String? = tool.optJSONObject("function")?.optString("name")

    private fun toolNames(tools: JSONArray): Set<String> =
        (0 until tools.length()).mapNotNullTo(mutableSetOf()) { toolName(tools.getJSONObject(it)) }

    private fun ModelConfig.validate() {
        require(baseUrl.isNotBlank()) { "请先配置 API 地址" }
        when {
            ProviderAuthModes.isBorrowedVendor(authMode) -> Unit
            authMode == ProviderAuthModes.API_KEY -> require(
                apiKey.isNotBlank() || baseUrl.isLocalEndpoint(),
            ) { "请先配置 API Key（本地地址可留空）" }
            ProviderAuthModes.isOAuth(authMode) -> {
                require(providerId.isNotBlank()) { "账号登录缺少服务商标识，请重新选择服务商" }
                require(apiKey.isEmpty()) { "账号登录配置不能包含 API Key" }
            }
            else -> error("不支持的服务商认证方式")
        }
        require(model.isNotBlank()) { "请先配置模型名" }
        require(
            reasoningCapabilities?.mandatory != true ||
                effectiveReasoningEffort != ReasoningEffort.OFF
        ) { "当前模型强制启用思考，不能选择 Off 或禁用思考权限" }
        if (extraBodyJson.isNotBlank()) {
            runCatching { JSONObject(extraBodyJson) }
                .getOrElse { throwable ->
                    error("额外请求体 JSON 无效：${throwable.message ?: throwable.javaClass.simpleName}")
                }
        }
    }

    fun buildUserHistoryMessage(
        text: String,
        images: List<ModelImage>,
    ): ConversationMessage =
        AgentConversationCodec.durableMessage(AgentConversationCodec.userMessage(text, images))

    internal fun summarizeOpenUriArguments(argumentsJson: String): String =
        traceFormatter.summarizeOpenUriArguments(argumentsJson)

    internal fun summarizeBrowserToolArguments(argumentsJson: String): String =
        traceFormatter.summarizeBrowserArguments(argumentsJson)

    internal fun summarizeToolResult(toolName: String, result: ToolResult): String =
        traceFormatter.summarizeResult(toolName, result)

    @Serializable
    data class ModelConfig(
        val providerId: String = "",
        val providerName: String = "",
        val providerType: String = ProviderTypes.OPENAI_COMPATIBLE,
        val providerSourceType: String = "",
        val baseUrl: String,
        val apiKey: String,
        val model: String,
        val modelDisplayName: String = "",
        val contextWindow: Int? = null,
        val systemPrompt: String,
        val anthropicVersion: String = AnthropicProviderSetting.DEFAULT_ANTHROPIC_VERSION,
        val openAiEndpointMode: String = OpenAiEndpointMode.CHAT_COMPLETIONS,
        /** Gemini 请求方言；空串表示按 baseUrl 推断（见 GeminiDialect）。 */
        val geminiDialect: String = "",
        val hostedWebSearchEnabled: Boolean = false,
        val supportsSearchSuggestions: Boolean = false,
        val terminalTools: Boolean = false,
        val browserTools: Boolean = true,
        val deviceDirectTools: Boolean = true,
        val deviceSensitiveReadTools: Boolean = false,
        val deviceSensitiveActionTools: Boolean = false,
        /** 应用运行时透视深度档；关闭时 `app_runtime_inspect` 只暴露只读动作。 */
        val appRuntimeInspectDeep: Boolean = false,
        val thinkingEnabled: Boolean = false,
        val reasoningEffort: ReasoningEffort? = null,
        val reasoningCapabilities: ModelReasoningCapabilities? = null,
        val extraBodyJson: String = "",
        val customHeaders: List<CustomHeader> = emptyList(),
        val customBody: List<CustomBody> = emptyList(),
        val autoCompactionEnabled: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_AUTO_COMPACTION_ENABLED),
        val subagentTools: Boolean = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
        val authMode: String = ProviderAuthModes.API_KEY,
        /**
         * 会话级采样/Instruct 覆盖。null 表示跟随全局；由调用方（会话发送链）按 conversationKey 载入。
         * 不通过 AgentPromptBuilder 传递：采样在 Request 构造注入，Instruct 作为额外 system 消息在此文件注入。
         */
        val sessionSamplingOverride: SessionSamplingOverride? = null,
        /** 按模型保存的请求侧补充指令，不写入持久会话。 */
        /** 本地模型条目身份；旧运行配置缺省为空。 */
        val modelEntryId: String = "",
        /** 本次运行冻结的条目级图像能力；旧配置或缺少元数据时为未知。 */
        val visionSupport: Boolean? = null,
        val visionCapabilitySource: ModelSource? = null,
        /** 总尝试次数含首次请求；0/1 均不做自动重试。运行期间不重新读取设置。 */
        val retryMaxAttempts: Int = 9,
        val retryBaseDelayMs: Long = 2_000L,
        val retryMaxDelayMs: Long = 8_000L,
        /** 旧策略的名义上限：4 × 300 秒请求 + 2/4/8 秒退避。 */
        val retryTotalBudgetMs: Long = 1_214_000L,
        /** 关闭开关：false 时本次 run 只请求一次（与 retryMaxAttempts=0 等价）。 */
        val retryEnabled: Boolean = true,
        /** Explicit user opt-in, frozen once. Invalid selected targets must not silently fall back. */
        val visionRouteSelected: Boolean = false,
        val visionRouteSnapshot: io.github.mangi.eta.data.repository.VisionRouteSnapshot? = null,
    ) {
        val usesHostedWebSearch: Boolean
            get() = hostedWebSearchEnabled && when (providerType) {
                ProviderTypes.OPENAI_COMPATIBLE -> openAiEndpointMode == OpenAiEndpointMode.RESPONSES
                ProviderTypes.GEMINI -> supportsSearchSuggestions && GeminiModelCapabilities.supportsHostedSearch(model)
                else -> false
            }

        val hostedWebSearchToolName: String
            get() = if (providerType == ProviderTypes.GEMINI) "google_search" else "web_search"

        val effectiveReasoningEffort: ReasoningEffort
            get() = reasoningEffort ?: ReasoningEffort.fromLegacy(thinkingEnabled)

        /** 未知窗口不阻断对话：只关闭依赖窗口的自动压缩，手动压缩与服务商溢出错误照常可用。 */
        val knownContextWindow: Int?
            get() = contextWindow?.takeIf { it > 0 }
    }

    @Serializable
    data class ConversationMessage(
        val role: String,
        val content: String = "",
        val contentJson: String = "",
        val toolCallId: String = "",
        val reasoningContent: String = "",
        val toolCallsJson: String = "",
        val contextSummary: Boolean = false,
        val compactedUserTurns: Int = 0,
        val summaryThroughUserTurn: Int = 0,
        val messageId: String = "",
    )

    fun interface ToolExecutor {
        fun execute(toolCall: ToolCall): ToolResult
    }

    data class ToolCall(
        val id: String,
        val name: String,
        val argumentsJson: String,
        val round: Int = 1,
    )

    data class ToolResult(
        val content: String,
        val images: List<ModelImage> = emptyList(),
        /**
         * 敏感结果仍会供当前 Agent loop 使用，但工具参数与原始结果不会进入持久会话。
         * 最终 assistant 自己组织的答复不受此标记影响。
         */
        val sensitive: Boolean = false,
        val command: String? = null,
    )

    /** 图片引用：入口侧可为本地 URI/路径，进入模型协议前必须解析为远程 URL 或 data URL。 */
    data class ModelImage(
        val reference: String,
        val mimeType: String,
        val bytes: Int,
        val width: Int? = null,
        val height: Int? = null,
        val source: String = "unknown",
        /** 截图已具有可上传编码，跨进程物化时保留字节，不走附件转码。 */
        val preserveOriginal: Boolean = false,
    )

    sealed interface ModelResponse {
        data class Text(
            val content: String,
            val reasoningContent: String = "",
            val transcript: List<ConversationMessage> = emptyList(),
            val contextSnapshot: AgentContextSnapshot? = null,
        ) : ModelResponse
    }

}

internal class AgentModelExecutionException(
    cause: Throwable,
    val reasoningContent: String,
    val transcript: List<AgentModelClient.ConversationMessage>,
    val contextSnapshot: AgentContextSnapshot? = null,
) : RuntimeException(cause.message ?: cause.javaClass.simpleName, cause)
