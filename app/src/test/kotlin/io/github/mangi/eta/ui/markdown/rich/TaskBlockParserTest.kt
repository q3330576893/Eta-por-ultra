package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TaskBlockParser] 的 JVM 单元测试：三种富块各覆盖「合法解析 / 非法 JSON 返回 null /
 * 枚举与数值状态映射边界」三类路径，外加统一围栏分流。
 */
class TaskBlockParserTest {

    // ── eta-task / eta-status ────────────────────────────────────────────

    @Test
    fun parseTaskStatus_parsesValidJsonWithStepsAndNormalizesPercentProgress() {
        val raw = """
            {
              "title": "发布 3.5.6",
              "summary": "校验签名与产物",
              "status": "in_progress",
              "progress": 45,
              "steps": [
                {"title": "编译", "state": "done", "detail": "R8 开启"},
                {"title": "签名", "status": "working"},
                {"title": "上传", "state": "whatever"}
              ]
            }
        """.trimIndent()

        val spec = TaskBlockParser.parseTaskStatus(raw)

        assertNotNull(spec)
        assertEquals("发布 3.5.6", spec!!.title)
        assertEquals("校验签名与产物", spec.summary)
        assertEquals(TaskStepState.Running, spec.status)
        assertEquals(0.45f, spec.progress ?: -1f, 0.0001f)
        assertEquals(3, spec.steps.size)
        assertEquals(TaskStepState.Completed, spec.steps[0].state)
        assertEquals("R8 开启", spec.steps[0].detail)
        assertEquals(TaskStepState.Running, spec.steps[1].state)
        assertEquals(TaskStepState.Pending, spec.steps[2].state)
    }

    @Test
    fun parseTaskStatus_returnsNullForMalformedOrTitlelessJson() {
        assertNull(TaskBlockParser.parseTaskStatus("{ not json"))
        assertNull(TaskBlockParser.parseTaskStatus(""))
        assertNull(TaskBlockParser.parseTaskStatus("""{"summary":"只有摘要"}"""))
        assertNull(TaskBlockParser.parseTaskStatus("""{"title":"   ","steps":[]}"""))
    }

    @Test
    fun parseTaskState_mapsAllSynonymsAndFallsBackForUnknown() {
        val pending = listOf("pending", "queued", "todo", "WAITING")
        val running = listOf("running", "in_progress", "active", "Working")
        val completed = listOf("completed", "done", "success", "succeeded", "finished")
        val failed = listOf("failed", "error", "cancelled", "canceled")

        pending.forEach { assertEquals(TaskStepState.Pending, TaskBlockParser.parseTaskState(it, TaskStepState.Running)) }
        running.forEach { assertEquals(TaskStepState.Running, TaskBlockParser.parseTaskState(it, TaskStepState.Pending)) }
        completed.forEach { assertEquals(TaskStepState.Completed, TaskBlockParser.parseTaskState(it, TaskStepState.Pending)) }
        failed.forEach { assertEquals(TaskStepState.Failed, TaskBlockParser.parseTaskState(it, TaskStepState.Pending)) }
        assertEquals(TaskStepState.Completed, TaskBlockParser.parseTaskState(null, TaskStepState.Completed))
        assertEquals(TaskStepState.Completed, TaskBlockParser.parseTaskState("mystery", TaskStepState.Completed))
        assertEquals(TaskStepState.Failed, TaskBlockParser.parseTaskState("100", TaskStepState.Failed))
    }

    @Test
    fun parseTaskStatus_clampsFractionAndPercentProgressIntoUnitRange() {
        fun progressOf(value: String): Float? =
            TaskBlockParser.parseTaskStatus("""{"title":"t","progress":$value}""")!!.progress

        assertEquals(0f, progressOf("0") ?: -1f, 0.0001f)
        assertEquals(0.5f, progressOf("50") ?: -1f, 0.0001f)
        assertEquals(1f, progressOf("100") ?: -1f, 0.0001f)
        assertEquals(0.75f, progressOf("0.75") ?: -1f, 0.0001f)
        // 0 < v <= 1 视为小数；v > 1 视为百分数除以 100；>100 截断到 1；负数截断到 0。
        assertEquals(0.015f, progressOf("1.5") ?: -1f, 0.0001f)
        assertEquals(1f, progressOf("250") ?: -1f, 0.0001f)
        assertEquals(0f, progressOf("-10") ?: -1f, 0.0001f)
        assertNull(TaskBlockParser.parseTaskStatus("""{"title":"t"}""")!!.progress)
    }

    // ── eta-ui / eta-form ────────────────────────────────────────────────

    @Test
    fun parseInteractiveUi_parsesAllControlKindsAndOptionShapes() {
        val raw = """
            {
              "id": "setup",
              "title": "发布配置",
              "description": "确认后提交",
              "submit_label": "开始",
              "controls": [
                {"kind": "single", "label": "渠道", "options": ["beta", "stable"], "defaultValue": "stable"},
                {"type": "multi_select", "label": "平台", "options": [
                   {"label": "安卓", "value": "android", "description": "arm64"},
                   {"label": "桌面", "value": "desktop"}
                ], "defaultValues": ["android"]},
                {"kind": "segment", "label": "通道", "options": ["A", "B"]},
                {"kind": "range", "label": "并发", "min": 1, "max": 10, "step": 2, "unit": "路", "defaultValue": "6"},
                {"kind": "textarea", "label": "备注", "placeholder": "写点什么", "multiline": true},
                {"kind": "action_link", "label": "文档", "url": "https://example.com/docs", "buttonText": "查看"}
              ]
            }
        """.trimIndent()

        val spec = TaskBlockParser.parseInteractiveUi(raw)

        assertNotNull(spec)
        assertEquals("setup", spec!!.id)
        assertEquals("发布配置", spec.title)
        assertEquals(6, spec.controls.size)
        assertEquals(UiControlKind.Radio, spec.controls[0].kind)
        assertEquals(listOf("beta", "stable"), spec.controls[0].options.map { it.value })
        assertEquals("stable", spec.controls[0].defaultValue)
        assertEquals(UiControlKind.Checkbox, spec.controls[1].kind)
        assertEquals("安卓", spec.controls[1].options[0].label)
        assertEquals("arm64", spec.controls[1].options[0].description)
        assertEquals(listOf("android"), spec.controls[1].defaultValues)
        assertEquals(UiControlKind.Segmented, spec.controls[2].kind)
        assertEquals(UiControlKind.Slider, spec.controls[3].kind)
        assertEquals(1f, spec.controls[3].min)
        assertEquals(10f, spec.controls[3].max)
        assertEquals(2f, spec.controls[3].step)
        assertEquals("路", spec.controls[3].unit)
        assertEquals(UiControlKind.TextInput, spec.controls[4].kind)
        assertTrue(spec.controls[4].multiline)
        assertEquals(UiControlKind.Link, spec.controls[5].kind)
        assertEquals("https://example.com/docs", spec.controls[5].url)
        assertEquals("查看", spec.controls[5].buttonText)
    }

    @Test
    fun parseInteractiveUi_returnsNullForMalformedOrControlLessJson() {
        assertNull(TaskBlockParser.parseInteractiveUi("{ broken"))
        assertNull(TaskBlockParser.parseInteractiveUi(""))
        assertNull(TaskBlockParser.parseInteractiveUi("""{"title":"没有控件"}"""))
        assertNull(TaskBlockParser.parseInteractiveUi("""{"controls":[{"kind":"unknown","label":"x"}]}"""))
        assertNull(TaskBlockParser.parseInteractiveUi("""{"controls":[{"kind":"radio","label":"x"}]}"""))
        assertNull(
            TaskBlockParser.parseInteractiveUi(
                """{"controls":[{"kind":"link","label":"x","url":"javascript:alert(1)"}]}""",
            ),
        )
        assertNull(TaskBlockParser.parseInteractiveUi("""{"controls":[{"kind":"radio","options":["A"]}]}"""))
    }

    @Test
    fun parseUiControlKind_and_parseUiOptions_coverBoundaryInputs() {
        val expected = mapOf(
            "radio" to UiControlKind.Radio,
            "single_select" to UiControlKind.Radio,
            "multi" to UiControlKind.Checkbox,
            "multiselect" to UiControlKind.Checkbox,
            "toggle" to UiControlKind.Segmented,
            "tabs" to UiControlKind.Segmented,
            "number" to UiControlKind.Slider,
            "text_input" to UiControlKind.TextInput,
            "textarea" to UiControlKind.TextInput,
            "url" to UiControlKind.Link,
            "deeplink" to UiControlKind.Link,
        )
        expected.forEach { (raw, kind) -> assertEquals(kind, TaskBlockParser.parseUiControlKind(raw)) }
        assertNull(TaskBlockParser.parseUiControlKind("dropdown"))
        assertNull(TaskBlockParser.parseUiControlKind(null))

        val options = TaskBlockParser.parseUiOptions(
            kotlinx.serialization.json.JsonArray(
                listOf(
                    kotlinx.serialization.json.JsonPrimitive("only-label"),
                    kotlinx.serialization.json.JsonPrimitive(""),
                    kotlinx.serialization.json.JsonObject(
                        mapOf(
                            "label" to kotlinx.serialization.json.JsonPrimitive("显示名"),
                            "value" to kotlinx.serialization.json.JsonPrimitive("v1"),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(2, options.size)
        assertEquals("only-label", options[0].value)
        assertEquals("only-label", options[0].label)
        assertEquals("v1", options[1].value)
        assertEquals("显示名", options[1].label)
        assertTrue(TaskBlockParser.parseUiOptions(null).isEmpty())
    }

    // ── eta-doc / eta-writing / eta-document ─────────────────────────────

    @Test
    fun parseDocumentBlock_parsesJsonWithKindAndFallsBackTitleFromHeading() {
        val raw = """
            {
              "kind": "mail",
              "content": "# 周报\n\n本周完成发布。",
              "summary": "发布摘要",
              "editable": false
            }
        """.trimIndent()

        val spec = TaskBlockParser.parseDocumentBlock(raw)

        assertNotNull(spec)
        assertEquals("周报", spec!!.title)
        assertEquals(DocumentBlockKind.Email, spec.kind)
        assertEquals("# 周报\n\n本周完成发布。", spec.content)
        assertEquals("发布摘要", spec.summary)
        assertFalse(spec.editable)
    }

    @Test
    fun parseDocumentBlock_parsesFrontMatterAndReturnsNullForUnrecognizedBody() {
        val frontMatter = """
            title: "重构方案"
            kind: rfc
            editable: false
            ---
            ## 背景
            正文内容。
        """.trimIndent()

        val spec = TaskBlockParser.parseDocumentBlock(frontMatter)

        assertNotNull(spec)
        assertEquals("重构方案", spec!!.title)
        assertEquals(DocumentBlockKind.CodeDoc, spec.kind)
        assertEquals("## 背景\n正文内容。", spec.content)
        assertFalse(spec.editable)

        assertNull(TaskBlockParser.parseDocumentBlock("not json and no separator"))
        assertNull(TaskBlockParser.parseDocumentBlock(""))
        assertNull(TaskBlockParser.parseDocumentBlock("""{"title":"只有标题"}"""))
        assertNull(TaskBlockParser.parseDocumentBlock("title: x\n---\n   "))
    }

    @Test
    fun parseDocumentKind_mapsAliasesAndUsesGenericFallback() {
        val expected = mapOf(
            "post" to DocumentBlockKind.Article,
            "blog" to DocumentBlockKind.Article,
            "mail" to DocumentBlockKind.Email,
            "letter" to DocumentBlockKind.Email,
            "plan" to DocumentBlockKind.Outline,
            "note" to DocumentBlockKind.Notes,
            "code_doc" to DocumentBlockKind.CodeDoc,
            "spec" to DocumentBlockKind.CodeDoc,
            "unknown" to DocumentBlockKind.Generic,
        )
        expected.forEach { (raw, kind) -> assertEquals(kind, TaskBlockParser.parseDocumentKind(raw)) }
        assertEquals(DocumentBlockKind.Generic, TaskBlockParser.parseDocumentKind(null))
        assertEquals(DocumentBlockKind.Article, TaskBlockParser.parseDocumentKind(" ARTICLE "))
    }

    // ── 统一围栏分流 ─────────────────────────────────────────────────────

    @Test
    fun parseFence_dispatchesByNormalizedLanguageAndRejectsUnknownFences() {
        val taskRaw = """{"title":"t","status":"done"}"""
        val formRaw = """{"controls":[{"kind":"input","label":"x"}]}"""
        val docRaw = """{"title":"d","content":"正文"}"""

        assertTrue(TaskBlockParser.parseFence(" ETA-STATUS ", taskRaw) is TaskRichBlock.Task)
        assertTrue(TaskBlockParser.parseFence("eta-form", formRaw) is TaskRichBlock.Form)
        assertTrue(TaskBlockParser.parseFence("eta-writing", docRaw) is TaskRichBlock.Document)
        assertNull(TaskBlockParser.parseFence("json", taskRaw))
        assertNull(TaskBlockParser.parseFence(null, taskRaw))
        assertNull(TaskBlockParser.parseFence("eta-task", "not json"))
        assertEquals("eta-task", TaskBlockParser.normalizeLanguage(" ETA-TASK "))
    }
}
