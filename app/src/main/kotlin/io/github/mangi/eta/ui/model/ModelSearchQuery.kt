package io.github.mangi.eta.ui.model

import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.ui.pages.providers.CapabilityField
import io.github.mangi.eta.ui.pages.providers.CapabilityTriState
import io.github.mangi.eta.ui.pages.providers.capabilityProvenance

/**
 * 模型搜索的统一匹配规则：按非字母数字切分为多个词，每个词都要在某个字段中按顺序出现。
 *
 * 字段同样去掉分隔符再比较，让 `v4flash` 能命中 `DeepSeek V4.1 Flash`，
 * 也让 `deepseek-v3` 与 `deepseek v3` 得到相同结果。
 */
internal class ModelSearchQuery(query: String) {
    private val tokens = query.lowercase().split(separators).filter(String::isNotBlank)

    val isEmpty: Boolean
        get() = tokens.isEmpty()

    fun matches(vararg fields: String): Boolean {
        if (tokens.isEmpty()) return true
        val normalized = fields.map { field -> field.lowercase().filter(Char::isLetterOrDigit) }
        return tokens.all { token -> normalized.any { field -> field.containsCharactersInOrder(token) } }
    }

    private companion object {
        val separators = Regex("""[^\p{L}\p{N}]+""")
    }
}

/** Provider search accepts capability tokens while keeping ordinary fuzzy queries unchanged. */
internal class ProviderModelSearchQuery(query: String) {
    private val capabilityFilters = mutableListOf<Pair<CapabilityField, CapabilityTriState>>()
    private val nameQuery: ModelSearchQuery

    init {
        val plainTokens = query.split(Regex("""\s+""")).filter { token ->
            val filter = parseCapabilityFilter(token)
            if (filter != null) capabilityFilters += filter
            filter == null
        }
        nameQuery = ModelSearchQuery(plainTokens.joinToString(" "))
    }

    fun matches(model: Model, vararg fields: String): Boolean =
        nameQuery.matches(*fields) && capabilityFilters.all { (field, value) ->
            capabilityProvenance(model, field).value == value
        }
}

private fun parseCapabilityFilter(token: String): Pair<CapabilityField, CapabilityTriState>? {
    val field = when (token.substringBefore(':').lowercase()) {
        "vision" -> CapabilityField.VISION
        "reasoning" -> CapabilityField.REASONING
        "tool", "tools" -> CapabilityField.TOOLS
        "structured", "structured_output", "structured-output" -> CapabilityField.STRUCTURED_OUTPUT
        else -> return null
    }
    val value = when (token.substringAfter(':', "").lowercase()) {
        "yes" -> CapabilityTriState.TRUE
        "no" -> CapabilityTriState.FALSE
        "unknown" -> CapabilityTriState.UNKNOWN
        else -> return null
    }
    return field to value
}

private fun String.containsCharactersInOrder(query: String): Boolean {
    var queryIndex = 0
    for (character in this) {
        if (character == query[queryIndex]) {
            queryIndex++
            if (queryIndex == query.length) return true
        }
    }
    return false
}
