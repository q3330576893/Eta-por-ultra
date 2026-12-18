package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 「应用运行时透视」工具 schema（有 Root 时的零注入只读视图树）。
 *
 * 只声明一个工具 `app_runtime_inspect`：子动作用 `target` 区分，而不是拆成 6 个工具，
 * 这样工具表只多一行，模型也只需要记住一个入口。深度档关闭时 `heap_instances`
 * 直接从枚举里消失，模型看不到就调不到，比运行期报错更省一次往返。
 */
internal object AppRuntimeInspectToolCatalog {
    const val TOOL_NAME = "app_runtime_inspect"

    private val standardTargets = listOf("view_tree", "windows", "list", "find", "self_check")
    private const val DEEP_TARGET = "heap_instances"

    fun appendTo(tools: JSONArray, deepEnabled: Boolean) {
        tools.put(schema(deepEnabled))
    }

    private fun schema(deepEnabled: Boolean): JSONObject {
        val targets = if (deepEnabled) standardTargets + DEEP_TARGET else standardTargets
        return AgentToolSchema.function(
            name = TOOL_NAME,
            description = buildString {
                append("读取当前前台应用的视图树，不需要注入进程。")
                append("target=view_tree 取带每行缩进的原始层级；list 把列表项按行提取成文本；")
                append("find 按文字或资源 id 找节点；windows 看窗口栈；self_check 自检 Root 与 ART 环境。")
                if (deepEnabled) {
                    append("heap_instances 会导出堆快照并下钻对象图，属于深度透视，必须带 confirmed=true。")
                }
            },
            parameters = JSONObject()
                .put("type", "object")
                .put(
                    "properties",
                    properties(
                        "target" to enumString("动作；默认 view_tree", *targets.toTypedArray()),
                        "package_name" to string("目标应用包名，省略则取当前前台应用", 120),
                        "class_name" to string("heap_instances 时限定类名，如 com.example.ui.Product", 200),
                        "query" to string("find 时的搜索词：文字片段或 app:id/xxx", 120),
                        "confirmed" to boolean("深度透视（heap_instances）必须显式传 true 表示已确认风险"),
                    ),
                )
                .put("required", JSONArray(listOf("target")))
                .put("additionalProperties", false),
        )
    }

    private fun properties(vararg entries: Pair<String, JSONObject>): JSONObject =
        JSONObject().also { target -> entries.forEach { (name, schema) -> target.put(name, schema) } }

    private fun string(description: String, maxLength: Int): JSONObject =
        JSONObject()
            .put("type", "string")
            .put("description", description)
            .put("maxLength", maxLength)

    private fun boolean(description: String): JSONObject =
        JSONObject().put("type", "boolean").put("description", description)

    private fun enumString(description: String, vararg values: String): JSONObject =
        string(description, 32).put("enum", JSONArray(values.toList()))
}
