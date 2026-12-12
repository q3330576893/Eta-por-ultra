package io.github.mangi.eta.agent.model

/**
 * 「工具档」：控制发给模型的工具 schema 与系统提示体量。
 * 只影响请求内容，不影响工具自身的执行能力。
 */
internal enum class LocalToolProfile(val id: String) {
    /**
     * 自动（默认）：只常驻核心工具，其余工具收进可检索目录，
     * 模型用 `tool_search` 按需查找；纯聊天/翻译/总结这类意图只给极少工具。
     */
    AUTO("auto"),

    /** 正常调试：工具与描述原样发送，不做渐进加载与压缩。 */
    FULL("full"),

    /** 纯聊天：不发送任何工具定义，只做对话（仍可接收图片）。 */
    CHAT("chat");

    companion object {
        /** 旧配置里的中间档已移除，读到未知值一律归到自动档。 */
        fun fromId(id: String?): LocalToolProfile =
            values().firstOrNull { it.id == id } ?: AUTO
    }
}
