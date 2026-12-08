package io.github.mangi.eta.agent.prompt

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 自定义提示词里的变量替换。
 *
 * 只处理用户自己写的文本（基础提示词、人格设定、追加指令），内置系统提示保持原样。
 * 每轮 run 组装系统提示时重新展开一次，因此写了 `{{time}}` 的提示词会让请求前缀每轮变化，
 * 服务商的提示词缓存命中率会相应下降；只写 `{{model}}`、`{{date}}` 的提示词在同一天内保持稳定。
 */
internal object PromptVariables {
    const val MODEL = "{{model}}"
    const val DATE = "{{date}}"
    const val TIME = "{{time}}"
    const val DATETIME = "{{datetime}}"

    /** 变量说明，供编辑器提示与文档共用。 */
    val ALL: List<String> = listOf(MODEL, DATE, TIME, DATETIME)

    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** 按长度降序匹配，避免 `{{date}}` 抢先吃掉 `{{datetime}}`。 */
    private val tokens: List<String> = ALL.sortedByDescending { it.length }

    /**
     * 展开 [template] 中的已知变量，未知的 `{{...}}` 原样保留，避免误伤用户写的模板语法。
     */
    fun expand(
        template: String,
        model: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (template.isEmpty() || !template.contains("{{")) return template
        val moment = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val date = dateFormatter.format(moment)
        val time = timeFormatter.format(moment)
        val builder = StringBuilder(template.length + 32)
        var index = 0
        while (index < template.length) {
            val start = template.indexOf("{{", index)
            if (start < 0) {
                builder.append(template, index, template.length)
                break
            }
            builder.append(template, index, start)
            val token = tokens.firstOrNull { template.startsWith(it, start) }
            if (token == null) {
                builder.append("{{")
                index = start + 2
                continue
            }
            builder.append(
                when (token) {
                    MODEL -> model
                    DATETIME -> "$date $time"
                    DATE -> date
                    TIME -> time
                    else -> token
                },
            )
            index = start + token.length
        }
        return builder.toString()
    }

    /**
     * 返回展开后的副本：只替换用户文本字段，版本号、更新时间与历史记录原样保留，
     * 落盘内容不会被改写。注意 [PromptCustomization.revision] 是对文本取指纹，
     * 因此展开后算出的 revision 与落盘值不同——含时间变量的提示词每轮都会得到新的请求前缀。
     */
    fun apply(
        customization: PromptCustomization,
        model: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): PromptCustomization {
        if (!customization.hasContent) return customization
        return customization.copy(
            baseSystemPrompt = expand(customization.baseSystemPrompt, model, nowMillis, zoneId),
            personaName = expand(customization.personaName, model, nowMillis, zoneId),
            personaStyle = expand(customization.personaStyle, model, nowMillis, zoneId),
            appendInstructions = expand(customization.appendInstructions, model, nowMillis, zoneId),
        )
    }
}
