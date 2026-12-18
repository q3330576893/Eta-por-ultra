package io.github.mangi.eta.agent.model

import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import org.json.JSONArray
import org.json.JSONObject

/**
 * Eta 会话消息 → Gemini Developer API 的 `generateContent` 请求体。
 *
 * 与 [VertexGenerateContentRequest] 的差别只有三处，全部集中在 `generationConfig`：
 * 1. Gemini 按模型族在离散档位（`thinkingLevel`）与预算（`thinkingBudget`）之间二选一，
 *    Vertex 只认 `thinkingLevel`；
 * 2. Gemini 在没有任何 generation 内容时省略 `generationConfig` 整个键，Vertex 恒写；
 * 3. Gemini 的 `temperature` 受端点能力约束（本地 `ModelConfig` 没有对应能力位，故不写入）。
 *
 * `contents`、`systemInstruction`、工具声明与工具模式全部复用同一份实现
 * （[VertexContentHistory] / [geminiSystemInstruction] / [geminiFunctionDeclarations]），
 * 保证两个方言在共享字段上的字节级一致。
 */
internal object GeminiGenerateContentRequest {
    private val protectedFields = setOf(
        "contents", "systemInstruction", "system_instruction", "tools", "toolConfig", "tool_config",
        "continuationToken", "continuation_token",
    )

    /** 压缩请求不接受会话形状的键：它们只会覆盖本次压缩真正要发的内容。 */
    private val COMPACTION_EXTRA_BLOCKED_FIELDS = setOf("messages", "instructions", "system", "tool_choice")

    /** 这些模型族用离散思考档位而不是 token 预算。 */
    private val levelModelRegex = Regex("""gemini-3(?:\.\d+)?-(?:pro|flash)|gemini(?:-live)?-([4-9]|\d{2,})|gemma-?4""")

    fun build(
        config: AgentModelClient.ModelConfig,
        messages: JSONArray,
        tools: JSONArray = JSONArray(),
        purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
    ): JSONObject {
        val body = JSONObject()
        if (config.extraBodyJson.isNotBlank()) {
            val extra = JSONObject(config.extraBodyJson)
            for (key in extra.keys()) {
                if (key !in protectedFields &&
                    (purpose != ProviderRequestPurpose.COMPACTION || key !in COMPACTION_EXTRA_BLOCKED_FIELDS)
                ) {
                    body.put(key, extra.get(key))
                }
            }
        }
        RequestBodyMerge.mergeCustomBody(
            body,
            config.customBody.filterNot {
                it.key in protectedFields ||
                    (purpose == ProviderRequestPurpose.COMPACTION && it.key in COMPACTION_EXTRA_BLOCKED_FIELDS)
            },
        )

        body.put("contents", VertexContentHistory.contentsFromWireMessages(messages))

        val system = geminiSystemInstruction(messages)
        if (system.isNotBlank()) {
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))),
            )
        }

        val declarations = geminiFunctionDeclarations(tools)
        if (declarations.length() > 0) {
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", declarations)))
        }
        // 压缩不许模型自行挑工具：声明保留（保证 schema 合法），但强制 NONE。
        if (purpose == ProviderRequestPurpose.COMPACTION && declarations.length() > 0) {
            body.put(
                "toolConfig",
                JSONObject().put(
                    "functionCallingConfig",
                    JSONObject().put("mode", "NONE"),
                ),
            )
        }

        val generation = body.optJSONObject("generationConfig")
            ?: body.optJSONObject("generation_config")?.also { body.remove("generation_config") }
            ?: JSONObject()
        // 思考配置由运行参数统一控制，避免自定义 JSON 绕过模型能力与档位约束。
        generation.remove("thinkingConfig")
        generation.remove("thinking_config")
        thinkingConfig(config)?.let { thinking -> generation.put("thinkingConfig", thinking) }
        if (generation.length() > 0) {
            body.put("generationConfig", generation)
        }
        return body
    }

    /**
     * 思考档位 → `thinkingConfig`；模型完全没有思考能力时返回 null（不写空对象）。
     *
     * 走哪条分支只由模型族决定，档位校验只认运行配置里的能力声明，两者都不回退猜测。
     */
    private fun thinkingConfig(config: AgentModelClient.ModelConfig): JSONObject? {
        val capabilities = config.reasoningCapabilities
        val hasReasoning = capabilities != null ||
            config.thinkingEnabled ||
            GeminiModelCapabilities.reasoningCapabilities(config.model) != null
        if (!hasReasoning) return null

        val effort = config.effectiveReasoningEffort
        if (capabilities != null) {
            require(effort in capabilities.selectableEfforts) {
                "当前 Gemini 模型不支持 ${effort.displayName} thinking effort"
            }
            require(!capabilities.mandatory || effort != ReasoningEffort.OFF) {
                "当前 Gemini 模型强制启用思考，不能选择 Off"
            }
        }
        if (effort == ReasoningEffort.OFF) {
            return JSONObject().put("thinkingBudget", 0)
        }
        if (effort == ReasoningEffort.DEFAULT) {
            return JSONObject().put("includeThoughts", true)
        }
        if (usesDiscreteThinkingLevel(config.model)) {
            val wireLevel = when (effort) {
                ReasoningEffort.MINIMAL -> "MINIMAL"
                ReasoningEffort.LOW -> "LOW"
                ReasoningEffort.MEDIUM -> "MEDIUM"
                ReasoningEffort.HIGH -> "HIGH"
                ReasoningEffort.XHIGH -> "XHIGH"
                ReasoningEffort.MAX -> if (capabilities == null || ReasoningEffort.XHIGH in capabilities.supportedEfforts) {
                    "XHIGH"
                } else {
                    "HIGH"
                }
                ReasoningEffort.OFF,
                ReasoningEffort.DEFAULT -> return JSONObject().put("includeThoughts", true)
            }
            return JSONObject()
                .put("includeThoughts", true)
                .put("thinkingLevel", wireLevel)
        }
        return JSONObject()
            .put("includeThoughts", true)
            .put("thinkingBudget", resolveThinkingBudget(config.model, effort, capabilities?.maxBudgetTokens))
    }

    /**
     * 离散档位模型（Gemini 3 及更新）不接受 `thinkingBudget`，其余模型按族给预算表。
     *
     * 与上游同一张表：2.5-pro / 2.5-flash-lite / 2.5-flash 各有固定档位预算，
     * 其他模型只认能力声明里的 `maxBudgetTokens` 上限。
     */
    private fun resolveThinkingBudget(
        rawModel: String,
        effort: ReasoningEffort,
        maxBudgetTokens: Int?,
    ): Int {
        val model = GeminiModelCapabilities.normalize(rawModel)
        val rawBudget = when {
            "2.5-pro" in model -> when (effort) {
                ReasoningEffort.MINIMAL -> 128
                ReasoningEffort.LOW -> 2_048
                ReasoningEffort.MEDIUM -> 8_192
                ReasoningEffort.HIGH,
                ReasoningEffort.XHIGH,
                ReasoningEffort.MAX -> 32_768
                else -> -1
            }
            "2.5-flash-lite" in model -> when (effort) {
                ReasoningEffort.MINIMAL -> 512
                ReasoningEffort.LOW -> 2_048
                ReasoningEffort.MEDIUM -> 8_192
                ReasoningEffort.HIGH,
                ReasoningEffort.XHIGH,
                ReasoningEffort.MAX -> 24_576
                else -> -1
            }
            "2.5-flash" in model -> when (effort) {
                ReasoningEffort.MINIMAL -> 128
                ReasoningEffort.LOW -> 2_048
                ReasoningEffort.MEDIUM -> 8_192
                ReasoningEffort.HIGH,
                ReasoningEffort.XHIGH,
                ReasoningEffort.MAX -> 24_576
                else -> -1
            }
            maxBudgetTokens != null && maxBudgetTokens > 0 -> when (effort) {
                ReasoningEffort.MINIMAL -> 512
                ReasoningEffort.LOW -> 2_048
                ReasoningEffort.MEDIUM -> 8_192
                ReasoningEffort.HIGH -> 16_384
                ReasoningEffort.XHIGH,
                ReasoningEffort.MAX -> maxBudgetTokens
                else -> -1
            }
            else -> -1
        }
        return if (rawBudget > 0 && maxBudgetTokens != null && maxBudgetTokens > 0) {
            rawBudget.coerceAtMost(maxBudgetTokens)
        } else {
            rawBudget
        }
    }

    private fun usesDiscreteThinkingLevel(model: String): Boolean {
        val normalized = GeminiModelCapabilities.normalize(model)
        return normalized == "gemini-flash-latest" ||
            normalized == "gemini-flash-lite-latest" ||
            levelModelRegex.containsMatchIn(normalized)
    }
}
