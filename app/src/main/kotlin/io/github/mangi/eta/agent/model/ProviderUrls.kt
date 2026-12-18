package io.github.mangi.eta.agent.model

internal object ProviderUrls {
    fun normalizeBaseUrl(baseUrl: String): String =
        baseUrl.trim().trimEnd('/')

    fun openAiChatCompletionsUrl(baseUrl: String): String =
        appendPath(baseUrl, "chat/completions")

    fun openAiResponsesUrl(baseUrl: String): String =
        appendPath(baseUrl, "responses")

    fun openAiModelsUrl(baseUrl: String): String =
        appendPath(baseUrl, "models")

    fun anthropicMessagesUrl(baseUrl: String): String =
        appendPath(baseUrl, "v1/messages")

    fun anthropicModelsUrl(baseUrl: String): String =
        appendPath(baseUrl, "v1/models")

    fun geminiInteractionsUrl(baseUrl: String): String =
        appendPath(baseUrl, "interactions")

    fun geminiModelsUrl(baseUrl: String): String =
        appendPath(baseUrl, "models")

    /**
     * Gemini Developer API 原生 `generateContent` / `streamGenerateContent` 端点。
     *
     * 拼接规则（顺序固定，便于外部缓存与断言）：
     * 1. baseUrl 去掉首尾空白与尾部 `/`；
     * 2. 末段已经是 `models` 时直接当作模型根路径（版本段由调用方给出）；
     * 3. 末段是版本段（`v1`、`v1beta`、`v1alpha1` 等）时补 `models`，否则先补 `v1beta` 再补 `models`；
     * 4. 版本段与 `models` 段都只出现一次，自定义网关前缀（如 `/google`）原样保留；
     * 5. model 去掉空白与前导 `models/` 后按路径段做百分号编码；
     * 6. 流式（默认）拼 `:streamGenerateContent?alt=sse`，否则拼 `:generateContent`。
     *
     * 例：`geminiGenerateContentUrl("https://generativelanguage.googleapis.com/v1beta", "gemini-2.5-pro")`
     * → `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:streamGenerateContent?alt=sse`
     */
    fun geminiGenerateContentUrl(baseUrl: String, model: String, stream: Boolean = true): String {
        val base = normalizeBaseUrl(baseUrl)
        val modelRoot = when {
            base.substringAfterLast('/') == "models" -> base
            hasApiVersionSegment(base) -> appendPath(base, "models")
            else -> appendPath(appendPath(base, GEMINI_DEFAULT_API_VERSION), "models")
        }
        val method = if (stream) "streamGenerateContent?alt=sse" else "generateContent"
        return "$modelRoot/${encodePathSegment(stripModelPrefix(model))}:$method"
    }

    private fun appendPath(baseUrl: String, path: String): String =
        "${normalizeBaseUrl(baseUrl)}/${path.trimStart('/')}"

    private fun hasApiVersionSegment(baseUrl: String): Boolean =
        API_VERSION_SEGMENT.matches(baseUrl.substringAfterLast('/'))

    private fun stripModelPrefix(model: String): String =
        model.trim().removePrefix("models/").trim().ifBlank {
            throw IllegalArgumentException("模型名不能为空：无法拼接 Gemini generateContent 端点。")
        }

    /** 按 RFC 3986 unreserved 集合编码；保留 `-._~`，其余（含 `/`、空格）一律转义。 */
    private fun encodePathSegment(value: String): String {
        val builder = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xFF
            val unreserved = code in 'a'.code..'z'.code || code in 'A'.code..'Z'.code ||
                code in '0'.code..'9'.code || code == '-'.code || code == '.'.code ||
                code == '_'.code || code == '~'.code
            if (unreserved) {
                builder.append(code.toChar())
            } else {
                builder.append('%').append(HEX_DIGITS[code shr 4]).append(HEX_DIGITS[code and 0x0F])
            }
        }
        return builder.toString()
    }

    private const val GEMINI_DEFAULT_API_VERSION = "v1beta"
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private val API_VERSION_SEGMENT = Regex("^v\\d+(?:(?:alpha|beta)\\d*)?$")
}
