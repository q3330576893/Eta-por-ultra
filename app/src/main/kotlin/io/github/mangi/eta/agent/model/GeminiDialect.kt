package io.github.mangi.eta.agent.model

/**
 * Gemini 两种请求方言的选择。
 *
 * - [INTERACTIONS]：`…/v1beta/interactions`，事件名驱动的 SSE，支持托管搜索与会话建议；
 * - [GENERATE_CONTENT]：`…/v1beta/models/{model}:streamGenerateContent?alt=sse`，Gemini Developer API
 *   的正式形状，第三方网关普遍只认这一个。
 *
 * 没有新增设置项：按 [ModelConfig.baseUrl] 判定——Google 官方端点与非交互式网关（末段是版本号、
 * `models` 或自定义网关前缀）走 `generateContent`；显式带 `interactions` 段的地址保持交互式。
 * 这样旧配置的地址不变，行为也不变。
 */
internal object GeminiDialect {
    const val INTERACTIONS = "interactions"
    const val GENERATE_CONTENT = "generate_content"

    /** 显式指定时（[ModelConfig.geminiDialect] 非空）以它为准，否则按地址推断。 */
    fun resolve(config: AgentModelClient.ModelConfig): String {
        val explicit = config.geminiDialect.trim()
        if (explicit == INTERACTIONS || explicit == GENERATE_CONTENT) return explicit
        return resolve(config.baseUrl)
    }

    fun resolve(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        val last = trimmed.substringAfterLast('/').lowercase()
        if (last == "interactions") return INTERACTIONS
        // 官方端点：Developer API 与 Vertex 都提供 generateContent，交互式接口只是 beta 附加。
        if (trimmed.contains("generativelanguage.googleapis.com", ignoreCase = true)) return GENERATE_CONTENT
        if (trimmed.contains("aiplatform.googleapis.com", ignoreCase = true)) return INTERACTIONS
        if (last == "models" || API_VERSION_SEGMENT.matches(last)) return GENERATE_CONTENT
        // 自定义网关根路径（例如 `https://proxy.invalid/google`）：generateContent 兼容面更广。
        if (trimmed.isNotEmpty()) return GENERATE_CONTENT
        return INTERACTIONS
    }

    private val API_VERSION_SEGMENT = Regex("""v\d+(?:alpha|beta)?\d*""")
}
