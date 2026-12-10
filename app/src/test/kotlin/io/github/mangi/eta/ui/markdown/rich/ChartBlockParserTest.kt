package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ChartBlockParser] 的纯函数单元测试。
 *
 * 与 [RichBlockParserTest] 同风格：只覆盖围栏 body → [ChartBlockSpec] 的解析与容错语义，
 * 不触碰 Compose / Android 运行时，因此普通 JUnit4 即可，无需 Robolectric。
 * 断言消息统一中文，失败时直接说明期望的解析语义。
 */
class ChartBlockParserTest {

    private fun chart(rawBody: String): ChartBlockSpec {
        val spec = ChartBlockParser.parseChart(rawBody)
        assertNotNull("期望解析出图表，实际得到 null：$rawBody", spec)
        return requireNotNull(spec)
    }

    // ── 柱状图 ──────────────────────────────────────────────────────────────

    @Test
    fun barChartReadsSeriesLabelsAndUnit() {
        val spec = chart(
            """
            {
              "type": "bar",
              "title": "接口耗时",
              "subtitle": "近三次",
              "unit": "ms",
              "labels": ["v1", "v2", "v3"],
              "series": [
                { "name": "p50", "values": [12, 18, 15] },
                { "name": "p99", "data": [40, 66, 51], "color": "#FF5A5F" }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("type=bar 应解析为柱状图", ChartKind.Bar, spec.kind)
        assertEquals("标题应保留", "接口耗时", spec.title)
        assertEquals("副标题应保留", "近三次", spec.subtitle)
        assertEquals("单位应保留", "ms", spec.unit)
        assertEquals("应有两个系列", 2, spec.series.size)
        assertEquals("系列名应保留", "p50", spec.series[0].name)
        assertEquals("values 应逐项读出", listOf(12f, 18f, 15f), spec.series[0].values)
        assertEquals("data 数组应等价于 values", listOf(40f, 66f, 51f), spec.series[1].values)
        assertEquals("color 应写入 colorHex", "#FF5A5F", spec.series[1].colorHex)
        assertEquals("labels 应逐项保留", listOf("v1", "v2", "v3"), spec.labels)
        assertTrue("柱状图不应产生环形切片", spec.slices.isEmpty())
    }

    @Test
    fun barChartWithoutLabelsGeneratesIndexLabels() {
        val spec = chart(
            """
            { "type": "bar", "series": [{ "name": "A", "values": [1, 2, 3, 4] }] }
            """.trimIndent(),
        )

        assertEquals("缺省 labels 时按最长系列长度生成序号", listOf("1", "2", "3", "4"), spec.labels)
        assertEquals("无名系列不应导致解析失败", 1, spec.series.size)
    }

    @Test
    fun barChartAcceptsCategoriesAndXAxisObject() {
        val byCategories = chart(
            """{ "type": "bar", "categories": ["甲", "乙"], "series": [{ "values": [1, 2] }] }""",
        )
        assertEquals("categories 应作为 labels 兜底", listOf("甲", "乙"), byCategories.labels)

        val byXAxis = chart(
            """{ "type": "bar", "xAxis": { "data": ["一", "二"] }, "series": [{ "values": [1, 2] }] }""",
        )
        assertEquals("xAxis.data 应作为 labels 兜底", listOf("一", "二"), byXAxis.labels)

        val byXAxisArray = chart(
            """{ "type": "bar", "xAxis": ["x", "y"], "series": [{ "values": [1, 2] }] }""",
        )
        assertEquals("xAxis 为数组时应直接取用", listOf("x", "y"), byXAxisArray.labels)
    }

    // ── 折线图 ──────────────────────────────────────────────────────────────

    @Test
    fun lineChartKeepsSeriesOrderAndMissingSeriesNameFallback() {
        val spec = chart(
            """
            {
              "type": "line",
              "labels": ["00:00", "06:00", "12:00"],
              "series": [
                { "name": "内存", "values": [12.5, 30.25, 22] },
                { "values": [1, 2, 3] }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("type=line 应解析为折线图", ChartKind.Line, spec.kind)
        assertEquals("系列顺序应与 JSON 一致", "内存", spec.series[0].name)
        assertEquals("缺 name 的系列应有稳定兜底名", "Series", spec.series[1].name)
        assertEquals("小数不应被截断", listOf(12.5f, 30.25f, 22f), spec.series[0].values)
        assertEquals("labels 应保留", 3, spec.labels.size)
    }

    @Test
    fun typeMatchingIsCaseInsensitive() {
        val spec = chart("""{ "type": "LINE", "series": [{ "name": "A", "values": [1] }] }""")
        assertEquals("type 应大小写不敏感", ChartKind.Line, spec.kind)
    }

    // ── 环形图 ──────────────────────────────────────────────────────────────

    @Test
    fun donutChartReadsSlicesWithLabelAndNameAliases() {
        val spec = chart(
            """
            {
              "type": "donut",
              "unit": "%",
              "slices": [
                { "label": "推理", "value": 62, "colorHex": "#4C8DFF" },
                { "name": "缓存", "data": 38 }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("type=donut 应解析为环形图", ChartKind.Donut, spec.kind)
        assertEquals("单位应保留", "%", spec.unit)
        assertEquals("应有两个切片", 2, spec.slices.size)
        assertEquals("label 别名应保留", "推理", spec.slices[0].label)
        assertEquals("name 别名应作为 label", "缓存", spec.slices[1].label)
        assertEquals("data 别名应作为 value", 38f, spec.slices[1].value, 0f)
        assertEquals("colorHex 应保留", "#4C8DFF", spec.slices[0].colorHex)
        assertTrue("环形图不应产生系列", spec.series.isEmpty())
    }

    @Test
    fun donutChartInfersFromSlicesWhenTypeMissing() {
        val spec = chart("""{ "slices": [{ "label": "A", "value": 1 }] }""")
        assertEquals("有切片且无 type 时应推断为环形图", ChartKind.Donut, spec.kind)
    }

    @Test
    fun donutChartAcceptsPieAliasAndScalarSeries() {
        val spec = chart(
            """
            {
              "type": "pie",
              "series": [
                { "name": "已用", "data": 30 },
                { "name": "剩余", "data": 70 }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("pie 应归入环形图", ChartKind.Donut, spec.kind)
        assertEquals("单值系列应转成切片", 2, spec.slices.size)
        assertEquals("切片名取系列名", "已用", spec.slices[0].label)
        assertEquals("切片值取系列 data", 30f, spec.slices[0].value, 0f)
    }

    @Test
    fun donutChartDropsNegativeSlices() {
        val spec = chart(
            """
            { "type": "donut", "slices": [
                { "label": "负值", "value": -3 },
                { "label": "零值", "value": 0 },
                { "label": "正常", "value": 5 }
            ] }
            """.trimIndent(),
        )

        assertEquals("负值切片应被丢弃，零值保留待渲染侧判空", 2, spec.slices.size)
        assertEquals("零值切片保留", "零值", spec.slices[0].label)
        assertEquals("正常切片保留", "正常", spec.slices[1].label)
    }

    // ── 非法输入 ────────────────────────────────────────────────────────────

    @Test
    fun invalidJsonReturnsNull() {
        assertNull("非 JSON 文本应返回 null", parseChart("<<<这不是 JSON>>>"))
        assertNull("截断的 JSON 应返回 null", parseChart("""{ "type": "bar", "series": ["""))
        assertNull("空白字符串应返回 null", parseChart("   "))
        assertNull("JSON 标量应返回 null", parseChart("42"))
        assertNull("JSON 字符串应返回 null", parseChart("\"chart\""))
    }

    @Test
    fun missingDataReturnsNull() {
        assertNull("空对象无数据应返回 null", parseChart("{}"))
        assertNull("只有 type 无数据应返回 null", parseChart("""{ "type": "bar" }"""))
        assertNull("series 为空数组应返回 null", parseChart("""{ "type": "line", "series": [] }"""))
        assertNull("slices 为空数组应返回 null", parseChart("""{ "type": "donut", "slices": [] }"""))
    }

    @Test
    fun malformedSeriesAreDroppedWithoutFailingWholeChart() {
        val spec = chart(
            """
            {
              "type": "bar",
              "labels": ["a", "b"],
              "series": [
                { "name": "好", "values": [1, 2] },
                { "name": "空", "values": [] },
                { "name": "脏", "values": [1, "x"] }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("空数组与含非数值的系列应被逐条丢弃", 1, spec.series.size)
        assertEquals("保留的应是有效系列", "好", spec.series[0].name)
    }

    // ── 极值边界 ────────────────────────────────────────────────────────────

    @Test
    fun nonFiniteValuesAreRejected() {
        assertNull(
            "超出 Float 范围的数值应判非法",
            parseChart("""{ "type": "line", "series": [{ "name": "A", "values": [1e40] }] }"""),
        )
        assertNull(
            "非数值字符串应判非法",
            parseChart("""{ "type": "line", "series": [{ "name": "A", "values": ["NaN"] }] }"""),
        )
    }

    @Test
    fun extremeButFiniteValuesAreKept() {
        val spec = chart(
            """
            { "type": "bar", "series": [{ "name": "极值", "values": [0, 3.4e38, 0.0001] }] }
            """.trimIndent(),
        )

        assertEquals("零值应保留", 0f, spec.series[0].values[0], 0f)
        assertEquals("接近 Float.MAX_VALUE 的有限值应保留", 3.4e38f, spec.series[0].values[1], 0f)
        assertEquals("极小正数应保留", 0.0001f, spec.series[0].values[2], 0f)
    }

    @Test
    fun overflowingSliceIsDroppedButChartStillParses() {
        val spec = chart(
            """
            { "type": "donut", "slices": [
                { "label": "溢出", "value": 1e40 },
                { "label": "正常", "value": 2 }
            ] }
            """.trimIndent(),
        )

        assertEquals("溢出切片应被丢弃", 1, spec.slices.size)
        assertEquals("剩余切片应保留", "正常", spec.slices[0].label)
    }

    // ── 入口一致性 / 未知字段 ───────────────────────────────────────────────

    @Test
    fun objectEntryPointMatchesTopLevelFunction() {
        val body = """{ "type": "bar", "series": [{ "name": "A", "values": [1] }] }"""
        assertEquals(
            "ChartBlockParser.parseChart 与顶层 parseChart 应完全等价",
            parseChart(body),
            ChartBlockParser.parseChart(body),
        )
    }

    @Test
    fun unknownKeysAndUnknownTypeFallBackToInference() {
        val spec = chart(
            """
            {
              "type": "waterfall",
              "extra": { "anything": true },
              "labels": ["a", "b"],
              "series": [{ "name": "A", "values": [3, 4] }]
            }
            """.trimIndent(),
        )

        assertEquals("未知 type 且有系列时应推断为柱状图", ChartKind.Bar, spec.kind)
        assertEquals("未知字段不应影响解析", 1, spec.series.size)
        assertEquals("labels 应保留", listOf("a", "b"), spec.labels)
    }
}
