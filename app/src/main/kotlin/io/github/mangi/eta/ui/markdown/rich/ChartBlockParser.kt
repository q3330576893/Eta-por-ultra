package io.github.mangi.eta.ui.markdown.rich

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 图表围栏块解析器（`eta-chart` / `chart` fence 的 body → [ChartBlockSpec]）。
 *
 * 设计要点：
 * - 全程手写 [JsonElement] 遍历，避免强类型 DTO 因字段形状不符（`data` 既可能是数值数组、
 *   也可能是对象数组）而整体解析失败；单个坏数据点只丢弃自身，不影响其余条目。
 * - 任何非法输入（空串、非 JSON、缺 series/slices、数值全为负/非有限）统一返回 `null`，
 *   由中央接线侧回退为代码块渲染，绝不抛异常。
 * - 数值清洗：非有限值（NaN / ±Infinity / 溢出 Float 的超大数）与负值一律丢弃。
 *
 * 提供两种等价入口：顶层函数 [parseChart]（移植契约签名）与 [ChartBlockParser.parseChart]。
 */
internal object ChartBlockParser {
    fun parseChart(rawBody: String): ChartBlockSpec? = parseChartBody(rawBody)
}

/** 移植契约签名：`fun parseChart(rawBody: String): ChartBlockSpec?`。 */
internal fun parseChart(rawBody: String): ChartBlockSpec? = parseChartBody(rawBody)

private val chartJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

private fun parseChartBody(rawBody: String): ChartBlockSpec? {
    val element = runCatching { chartJson.parseToJsonElement(rawBody.trim()) }.getOrNull() ?: return null
    val root = element as? JsonObject
    val rootArray = element as? JsonArray
    if (root == null && rootArray == null) return null

    val rawSeries = root?.get("series") as? JsonArray ?: JsonArray(emptyList())
    val cleanSeries = rawSeries.mapNotNull(::readSeries)
    val seriesScalarSlices = rawSeries.mapNotNull(::readScalarSeriesSlice)

    val rawSlices = when {
        root == null -> rootArray
        root["slices"] is JsonArray -> root["slices"] as JsonArray
        root["data"] is JsonArray -> root["data"] as JsonArray
        else -> null
    }
    val cleanSlices = rawSlices?.mapNotNull(::readSlice).orEmpty()
        .ifEmpty { seriesScalarSlices }

    val declaredType = (root?.get("type") as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase()
    val kind = when (declaredType) {
        "bar" -> ChartKind.Bar
        "line" -> ChartKind.Line
        "donut", "pie", "ring" -> ChartKind.Donut
        else -> when {
            cleanSlices.isNotEmpty() -> ChartKind.Donut
            cleanSeries.isNotEmpty() -> ChartKind.Bar
            else -> return null
        }
    }

    val valid = when (kind) {
        ChartKind.Donut -> cleanSlices.isNotEmpty()
        ChartKind.Bar, ChartKind.Line -> cleanSeries.isNotEmpty()
    }
    if (!valid) return null

    val seriesLength = cleanSeries.maxOfOrNull { it.values.size } ?: 0
    val declaredLabels = (root?.get("labels") as? JsonArray)?.asStringList()
        ?: (root?.get("categories") as? JsonArray)?.asStringList()
        ?: (root?.get("xAxis"))?.asAxisLabels()
    val resolvedLabels = when {
        !declaredLabels.isNullOrEmpty() -> declaredLabels
        seriesLength > 0 -> List(seriesLength) { index -> (index + 1).toString() }
        else -> emptyList()
    }

    return ChartBlockSpec(
        kind = kind,
        title = (root?.get("title") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty),
        subtitle = (root?.get("subtitle") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty),
        unit = (root?.get("unit") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty),
        labels = resolvedLabels,
        series = cleanSeries,
        slices = cleanSlices,
    )
}

/** 读取一条折线/柱状系列：`values` 或 `data` 数值数组；空数组或含非有限值整体丢弃。 */
private fun readSeries(element: JsonElement): ChartSeries? {
    val obj = element as? JsonObject ?: return null
    val values = obj["values"].asFloatList().ifEmpty { obj["data"].asFloatList() }
    if (values.isEmpty()) return null
    return ChartSeries(
        name = obj.stringValue("name").orEmpty().ifBlank { "Series" },
        values = values,
        colorHex = obj.colorValue(),
    )
}

/** 兼容 `series: [{ name: "A", data: 12 }]` 这种把环形图切片写成单值系列的形式。 */
private fun readScalarSeriesSlice(element: JsonElement): ChartDataPoint? {
    val obj = element as? JsonObject ?: return null
    val label = obj.stringValue("name").orEmpty().trim()
    val value = obj["data"].asFiniteNonNegative() ?: obj["value"].asFiniteNonNegative() ?: return null
    if (label.isEmpty()) return null
    return ChartDataPoint(label = label, value = value, colorHex = obj.colorValue())
}

/** 读取一个环形图切片：`{label|name, value|data, colorHex|color}`。 */
private fun readSlice(element: JsonElement): ChartDataPoint? {
    if (element is JsonPrimitive) {
        val value = element.asFiniteNonNegative() ?: return null
        return ChartDataPoint(label = value.asCompactLabel(), value = value)
    }
    val obj = element as? JsonObject ?: return null
    val label = obj.stringValue("label")?.trim()?.takeIf(String::isNotEmpty)
        ?: obj.stringValue("name")?.trim()?.takeIf(String::isNotEmpty)
        ?: return null
    val value = obj["value"].asFiniteNonNegative() ?: obj["data"].asFiniteNonNegative() ?: return null
    return ChartDataPoint(label = label, value = value, colorHex = obj.colorValue())
}

private fun Float.asCompactLabel(): String =
    if (this == toLong().toFloat()) toLong().toString() else toString()

private fun JsonObject.stringValue(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.colorValue(): String? =
    (stringValue("colorHex") ?: stringValue("color"))?.trim()?.takeIf(String::isNotEmpty)

/** 单个标量 → 有限且非负的 Float；否则 null。 */
private fun JsonElement?.asFiniteNonNegative(): Float? {
    val raw = (this as? JsonPrimitive)?.contentOrNull?.trim() ?: return null
    val value = raw.toFloatOrNull() ?: return null
    if (!value.isFinite() || value < 0f) return null
    return value
}

/** 数值数组 → 过滤后的 Float 列表；任一项非法即整体判为不可用（返回空）。 */
private fun JsonElement?.asFloatList(): List<Float> {
    val array = this as? JsonArray ?: return emptyList()
    if (array.isEmpty()) return emptyList()
    val values = array.map { (it as? JsonPrimitive)?.contentOrNull?.trim()?.toFloatOrNull() }
    if (values.any { it == null || !it.isFinite() }) return emptyList()
    return values.filterNotNull()
}

private fun JsonElement?.asStringList(): List<String> {
    val array = this as? JsonArray ?: return emptyList()
    return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
}

/** `xAxis` 既可能是 `["A","B"]`，也可能是 `{ "data": [...] }` / `{ "categories": [...] }`。 */
private fun JsonElement.asAxisLabels(): List<String> = when (this) {
    is JsonArray -> asStringList()
    is JsonObject -> (this["data"] ?: this["categories"] ?: this["labels"]).asStringList()
    else -> emptyList()
}
