package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MermaidBlockParser] 的纯函数单元测试。
 *
 * 只覆盖解析、字段抽取与容错语义，不触碰 Compose / Android / WebView 运行时，
 * 因此普通 JUnit4 即可（app 模块已声明 junit 4.13.2），无需 Robolectric。
 *
 * 三条必须守住的契约：
 * 1. 图类型 / 方向 / 主题 / 标题能被正确抽取；
 * 2. `code` 逐字符保留原文（只做首尾 trim），绝不因元信息解析而改写用户代码；
 * 3. 任何畸形输入都不得抛异常，最差回落 `raw = true`。
 */
class MermaidBlockParserTest {

    // ── 测试辅助 ─────────────────────────────────────────────────────────────

    private fun parse(rawBody: String): MermaidBlockSpec = MermaidBlockParser.parseMermaid(rawBody)

    // ── 图类型识别 ───────────────────────────────────────────────────────────

    @Test
    fun flowchartIsDetected() {
        val spec = parse("flowchart LR\n  A --> B")
        assertEquals("flowchart 应识别为流程图", MermaidDiagramKind.Flowchart, spec.kind)
        assertFalse("正常解析不应标记 raw", spec.raw)
    }

    @Test
    fun legacyGraphKeywordIsDetected() {
        val spec = parse("graph TD\n  A --> B")
        assertEquals("graph 关键字应识别为流程图", MermaidDiagramKind.Flowchart, spec.kind)
        assertEquals("graph TD 应抽取方向 TD", "TD", spec.direction)
    }

    @Test
    fun sequenceDiagramIsDetected() {
        val spec = parse("sequenceDiagram\n  Alice->>Bob: Hi")
        assertEquals("sequenceDiagram 应识别为时序图", MermaidDiagramKind.Sequence, spec.kind)
    }

    @Test
    fun classDiagramIsDetected() {
        val spec = parse("classDiagram\n  class Animal")
        assertEquals("classDiagram 应识别为类图", MermaidDiagramKind.ClassDiagram, spec.kind)
    }

    @Test
    fun stateDiagramV2IsDetected() {
        val spec = parse("stateDiagram-v2\n  [*] --> Idle")
        assertEquals("stateDiagram-v2 应识别为状态图", MermaidDiagramKind.StateDiagram, spec.kind)
    }

    @Test
    fun erDiagramIsDetected() {
        val spec = parse("erDiagram\n  CUSTOMER ||--o{ ORDER : places")
        assertEquals("erDiagram 应识别为实体关系图", MermaidDiagramKind.ErDiagram, spec.kind)
    }

    @Test
    fun ganttIsDetected() {
        val spec = parse("gantt\n  title Plan\n  section A\n  Task1 :a1, 2024-01-01, 3d")
        assertEquals("gantt 应识别为甘特图", MermaidDiagramKind.Gantt, spec.kind)
    }

    @Test
    fun pieIsDetected() {
        val spec = parse("pie title Pets\n  \"Dogs\" : 386")
        assertEquals("pie 应识别为饼图", MermaidDiagramKind.Pie, spec.kind)
    }

    @Test
    fun mindmapIsDetected() {
        val spec = parse("mindmap\n  root((mindmap))\n    Origins")
        assertEquals("mindmap 应识别为思维导图", MermaidDiagramKind.Mindmap, spec.kind)
    }

    @Test
    fun unknownDirectiveFallsBackToUnknownKind() {
        val spec = parse("kanban\n  todo[Todo]\n  done[Done]")
        assertEquals("未支持的图类型应回落 Unknown", MermaidDiagramKind.Unknown, spec.kind)
        assertFalse("未知图类型仍应保留原文，不算 raw 透传", spec.raw)
        assertTrue("code 必须保留原始指令", spec.code.startsWith("kanban"))
    }

    // ── 方向抽取 ─────────────────────────────────────────────────────────────

    @Test
    fun directionIsExtractedFromFlowchartHeader() {
        assertEquals("flowchart RL 应抽取 RL", "RL", parse("flowchart RL\n  A --> B").direction)
        assertEquals("flowchart TB 应抽取 TB", "TB", parse("flowchart TB\n  A --> B").direction)
        assertEquals("flowchart BT 应抽取 BT", "BT", parse("flowchart BT\n  A --> B").direction)
    }

    @Test
    fun directionIsExtractedFromDirectionStatement() {
        val spec = parse("flowchart\n  direction LR\n  A --> B")
        assertEquals("direction 语句应抽取 LR", "LR", spec.direction)
        assertEquals("含 direction 语句仍是流程图", MermaidDiagramKind.Flowchart, spec.kind)
    }

    @Test
    fun directionIsUppercased() {
        assertEquals("小写方向应归一化为大写", "LR", parse("graph lr\n  A --> B").direction)
    }

    @Test
    fun invalidDirectionIsDropped() {
        assertNull("非法方向 XX 应被丢弃", parse("flowchart XX\n  A --> B").direction)
    }

    @Test
    fun directionIsNullWhenAbsent() {
        assertNull("无方向指令时 direction 应为 null", parse("flowchart\n  A --> B").direction)
    }

    // ── 主题与标题 ───────────────────────────────────────────────────────────

    @Test
    fun themeIsExtractedFromInitDirective() {
        val spec = parse("%%{init: {'theme':'forest'}}%%\nflowchart LR\n  A --> B")
        assertEquals("init 指令中的 theme 应被抽取", "forest", spec.theme)
        assertTrue(
            "init 指令必须保留在 code 中（离线引擎依赖它）",
            spec.code.contains("%%{init: {'theme':'forest'}}%%"),
        )
    }

    @Test
    fun themeIsExtractedFromDoubleQuotedInitDirective() {
        val spec = parse("%%{ init: { \"theme\": \"dark\" } }%%\nflowchart LR\n  A --> B")
        assertEquals("双引号写法的 theme 也应被抽取", "dark", spec.theme)
    }

    @Test
    fun titleIsExtractedFromYamlFrontMatter() {
        val spec = parse("---\ntitle: 登录流程\n---\nflowchart LR\n  A --> B")
        assertEquals("YAML front matter 的 title 应被抽取", "登录流程", spec.title)
        assertEquals("front matter 不影响图类型识别", MermaidDiagramKind.Flowchart, spec.kind)
    }

    @Test
    fun titleIsExtractedFromTitleStatement() {
        val spec = parse("flowchart LR\n  title 支付时序\n  A --> B")
        assertEquals("title 语句应被抽取为标题", "支付时序", spec.title)
    }

    @Test
    fun altTextLineIsIgnored() {
        val spec = parse("flowchart LR\nalt text: 说明文字\n  A --> B")
        assertEquals("alt text 行不应干扰图类型", MermaidDiagramKind.Flowchart, spec.kind)
        assertEquals("alt text 行不计入语句数，仅 A-->B 一条", 1, spec.nodeCountHint)
    }

    @Test
    fun titleAndThemeAreNullWhenAbsent() {
        val spec = parse("flowchart LR\n  A --> B")
        assertNull("无标题时 title 应为 null", spec.title)
        assertNull("无主题时 theme 应为 null", spec.theme)
    }

    // ── 围栏剥离 ─────────────────────────────────────────────────────────────

    @Test
    fun mermaidFenceIsStripped() {
        val spec = parse("```mermaid\nflowchart TD\n  A --> B\n```")
        assertEquals("围栏应被剥离，只剩图代码", "flowchart TD\n  A --> B", spec.code)
        assertEquals("剥离围栏后仍能识别图类型", MermaidDiagramKind.Flowchart, spec.kind)
        assertEquals("剥离围栏后仍能抽取方向", "TD", spec.direction)
    }

    @Test
    fun mmdFenceIsStripped() {
        val spec = parse("```mmd\nsequenceDiagram\n  A->>B: hi\n```")
        assertEquals("mmd 围栏同样应被剥离", "sequenceDiagram\n  A->>B: hi", spec.code)
    }

    @Test
    fun bareFenceWithoutLanguageIsStripped() {
        val spec = parse("```\nflowchart LR\n  A --> B\n```")
        assertEquals("无语言标记的围栏应被剥离", "flowchart LR\n  A --> B", spec.code)
        assertEquals("无语言标记围栏仍识别图类型", MermaidDiagramKind.Flowchart, spec.kind)
    }

    @Test
    fun nonMermaidFenceIsPreservedVerbatim() {
        val raw = "```kotlin\nval a = 1\n```"
        val spec = parse(raw)
        assertEquals("非 mermaid 围栏应原样保留（绝不吞掉代码）", raw, spec.code)
        assertEquals("非 mermaid 围栏不识别图类型", MermaidDiagramKind.Unknown, spec.kind)
    }

    @Test
    fun unterminatedFenceKeepsBodyWithoutCrash() {
        val spec = parse("```mermaid\nflowchart LR\n  A --> B")
        assertTrue("未闭合围栏不得抛异常，code 保留内容", spec.code.contains("A --> B"))
    }

    // ── JSON 包装形态 ────────────────────────────────────────────────────────

    @Test
    fun jsonWrapperExtractsAllFields() {
        val raw = """
            {"code":"flowchart LR\n  A --> B","direction":"RL","theme":"dark","title":"登录"}
        """.trimIndent()
        val spec = parse(raw)
        assertEquals("JSON 包装应抽出 code", "flowchart LR\n  A --> B", spec.code)
        assertEquals("JSON 包装应识别图类型", MermaidDiagramKind.Flowchart, spec.kind)
        assertEquals("JSON 的 direction 应生效", "RL", spec.direction)
        assertEquals("JSON 的 theme 应生效", "dark", spec.theme)
        assertEquals("JSON 的 title 应生效", "登录", spec.title)
        assertFalse("JSON 包装属正常解析", spec.raw)
    }

    @Test
    fun jsonWrapperAcceptsAlternateCodeKeys() {
        assertEquals(
            "chart 键应被当作图代码",
            MermaidDiagramKind.Sequence,
            parse("""{"chart":"sequenceDiagram\n  A->>B: hi"}""").kind,
        )
        assertEquals(
            "diagram 键应被当作图代码",
            MermaidDiagramKind.Pie,
            parse("""{"diagram":"pie title X\n  \"a\" : 1"}""").kind,
        )
    }

    @Test
    fun jsonWrapperWithoutCodeKeyFallsBackToRawText() {
        val raw = """{"foo":1}"""
        val spec = parse(raw)
        assertEquals("无可用代码键时应原样保留", raw, spec.code)
        assertEquals("无可用代码键时图类型为 Unknown", MermaidDiagramKind.Unknown, spec.kind)
    }

    @Test
    fun jsonWrapperWithNonStringCodeFallsBackToRawText() {
        val raw = """{"code":[1,2,3]}"""
        val spec = parse(raw)
        assertEquals("code 非字符串时应原样保留", raw, spec.code)
        assertEquals("code 非字符串时图类型为 Unknown", MermaidDiagramKind.Unknown, spec.kind)
    }

    // ── 异常与边界输入（不得抛异常） ─────────────────────────────────────────

    @Test
    fun emptyInputIsRawFallback() {
        val spec = parse("")
        assertEquals("空输入 code 为空串", "", spec.code)
        assertEquals("空输入图类型为 Unknown", MermaidDiagramKind.Unknown, spec.kind)
        assertTrue("空输入标记 raw 透传", spec.raw)
    }

    @Test
    fun blankInputIsRawFallback() {
        val spec = parse("   \n\t\n  ")
        assertEquals("纯空白输入 code 为空串", "", spec.code)
        assertTrue("纯空白输入标记 raw 透传", spec.raw)
    }

    @Test
    fun malformedJsonObjectDoesNotThrow() {
        val raw = "{not json at all}"
        val spec = parse(raw)
        assertEquals("畸形 JSON 应原样保留", raw, spec.code)
        assertEquals("畸形 JSON 图类型为 Unknown", MermaidDiagramKind.Unknown, spec.kind)
    }

    @Test
    fun truncatedJsonObjectDoesNotThrow() {
        val spec = parse("""{"code":"flowchart LR","direction":""")
        assertTrue("截断 JSON 不得抛异常，内容仍可读", spec.code.contains("flowchart"))
    }

    @Test
    fun controlCharactersDoNotThrow() {
        val raw = "flowchart LR\n  A[\u0000\u0001] --> B"
        val spec = parse(raw)
        assertEquals("控制字符应被原样保留", raw, spec.code)
        assertEquals("控制字符不影响图类型识别", MermaidDiagramKind.Flowchart, spec.kind)
    }

    @Test
    fun deeplyNestedBracesDoNotThrow() {
        val raw = "flowchart LR\n  A{\"k\":{\"n\":1}} --> B"
        val spec = parse(raw)
        assertEquals("带花括号的节点语法不应被误判为 JSON 包装", MermaidDiagramKind.Flowchart, spec.kind)
        assertTrue("节点花括号语法应原样保留", spec.code.contains("A{\"k\":{\"n\":1}}"))
    }

    @Test
    fun onlyFenceMarkersIsRawFallback() {
        val spec = parse("```mermaid\n```")
        assertEquals("只有围栏标记时 code 为空串", "", spec.code)
        assertTrue("只有围栏标记时标记 raw 透传", spec.raw)
    }

    // ── code 保真与语句计数 ──────────────────────────────────────────────────

    @Test
    fun codePreservesInnerWhitespace() {
        val raw = "flowchart LR\n    A --> B   \n\n    B --> C"
        val spec = parse(raw)
        assertEquals("code 只做首尾 trim，内部缩进与空行必须保留", raw, spec.code)
    }

    @Test
    fun nodeCountHintCountsStatementsExcludingDirective() {
        val spec = parse("flowchart LR\n  A --> B\n  B --> C\n  C --> D")
        assertEquals("三条语句应得到 nodeCountHint = 3", 3, spec.nodeCountHint)
    }

    @Test
    fun nodeCountHintIsOneForSingleDirective() {
        val spec = parse("flowchart LR")
        assertEquals("只有指令行时 nodeCountHint = 1", 1, spec.nodeCountHint)
    }

    @Test
    fun nodeCountHintIsZeroForEmptyInput() {
        assertEquals("空输入 nodeCountHint = 0", 0, parse("").nodeCountHint)
    }

    // ── 语言判定 ─────────────────────────────────────────────────────────────

    @Test
    fun isMermaidFenceAcceptsMermaidAliases() {
        assertTrue("mermaid 应判定为 Mermaid 围栏", MermaidBlockParser.isMermaidFence("mermaid"))
        assertTrue("大小写不敏感", MermaidBlockParser.isMermaidFence("Mermaid"))
        assertTrue("前后空白应被忽略", MermaidBlockParser.isMermaidFence("  mermaid  "))
        assertTrue("mmd 别名应被接受", MermaidBlockParser.isMermaidFence("mmd"))
        assertTrue("逗号分隔的语言串应取首段", MermaidBlockParser.isMermaidFence("mermaid,title"))
        assertTrue("空格分隔的语言串应取首段", MermaidBlockParser.isMermaidFence("mermaid extra"))
    }

    @Test
    fun isMermaidFenceRejectsOtherLanguages() {
        assertFalse("null 不是 Mermaid 围栏", MermaidBlockParser.isMermaidFence(null))
        assertFalse("空串不是 Mermaid 围栏", MermaidBlockParser.isMermaidFence(""))
        assertFalse("kotlin 不是 Mermaid 围栏", MermaidBlockParser.isMermaidFence("kotlin"))
        assertFalse("前缀相同的 mermaidx 不是 Mermaid 围栏", MermaidBlockParser.isMermaidFence("mermaidx"))
        assertFalse("富媒体围栏不应被当成 Mermaid", MermaidBlockParser.isMermaidFence("eta-chart"))
    }
}
