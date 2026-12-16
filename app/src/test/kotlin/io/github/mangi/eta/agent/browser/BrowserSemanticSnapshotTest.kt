package io.github.mangi.eta.agent.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯 JVM (JUnit4) 测试：不依赖 Robolectric / Android。
 */
class BrowserSemanticSnapshotTest {

    @Test
    fun `parse reads the upstream envelope shape and element fields`() {
        val snapshot = BrowserSemanticSnapshot.parse(UPSTREAM_SAMPLE)

        assertEquals("snap-42", snapshot.snapshotId)
        assertEquals("viewport", snapshot.scope)
        assertEquals(390, snapshot.viewportWidth)
        assertEquals(844, snapshot.viewportHeight)
        assertEquals(0, snapshot.scrollX)
        assertEquals(120, snapshot.scrollY)
        assertEquals(3200, snapshot.scrollHeight)
        assertEquals(3, snapshot.total)
        assertEquals(0, snapshot.offset)
        assertNull(snapshot.nextOffset)
        assertFalse(snapshot.truncated)
        assertEquals(3, snapshot.elements.size)
        assertEquals(listOf("e1", "e2", "e3"), snapshot.elements.map { it.ref })

        val button = snapshot.elements[0]
        assertEquals("button", button.role)
        assertEquals("提交订单", button.name)
        assertEquals("", button.text)
        assertEquals(BrowserSemanticBounds(x = 24, y = 680, width = 342, height = 48), button.bounds)
        assertTrue(button.inViewport)
        assertTrue(button.visible)
        assertFalse(button.disabled)
        assertNull(button.checked)

        val textbox = snapshot.elements[1]
        assertEquals("textbox", textbox.role)
        assertEquals("邮箱地址", textbox.name)
        assertEquals("demo@example.com", textbox.value)
        assertTrue(textbox.sensitive)
        assertTrue(textbox.disabled)
        assertFalse(textbox.inViewport)
        assertEquals(BrowserSemanticBounds(x = 10, y = 20, width = 200, height = 36), textbox.bounds)
        assertNull(textbox.checked)
        assertEquals(false, textbox.selected)
        assertEquals(true, textbox.expanded)

        val checkbox = snapshot.elements[2]
        assertEquals("checkbox", checkbox.role)
        assertEquals("记住我", checkbox.name)
        assertEquals(true, checkbox.checked)

        assertEquals(1, snapshot.frames.size)
        val frame = snapshot.frames[0]
        assertEquals("f1", frame.id)
        assertEquals("https://frame.example", frame.origin)
        assertEquals("https://frame.example/x", frame.src)
        assertEquals(BrowserSemanticBounds(x = 1, y = 2, width = 300, height = 200), frame.bounds)
        assertTrue(frame.crossOrigin)
        assertEquals(1, snapshot.crossOriginFrames)
    }

    @Test
    fun `parse accepts a bare value object and a JSON-encoded string`() {
        val valueOnly = JSONObject(UPSTREAM_SAMPLE).getJSONObject("value").toString()
        assertEquals("snap-42", BrowserSemanticSnapshot.parse(valueOnly).snapshotId)
        assertEquals(3, BrowserSemanticSnapshot.parse(valueOnly).elements.size)

        val encoded = JSONObject.quote(UPSTREAM_SAMPLE)
        val decoded = BrowserSemanticSnapshot.parse(encoded)
        assertEquals("snap-42", decoded.snapshotId)
        assertEquals(3, decoded.elements.size)
    }

    @Test
    fun `parse returns the empty result for null blank and malformed input without throwing`() {
        val malformed = listOf(
            null,
            "",
            "   ",
            "{",
            "not-json",
            "[1,2,3]",
            "\"just a string\"",
            "{\"ok\":false,\"value\":{\"snapshot_id\":\"x\",\"elements\":[{\"ref\":\"e1\"}]}}",
            "{\"elements\":\"not-an-array\"}",
            "{\"elements\":[null,42,{}]}",
            "{\"value\":[1,2]}",
        )
        for (raw in malformed) {
            val result = BrowserSemanticSnapshot.parse(raw)
            assertEquals("unexpected elements for raw=${raw ?: "<null>"}", 0, result.elements.size)
            assertEquals(BrowserSemanticSnapshotResult(), result)
        }

        // An individual malformed element is skipped, not fatal.
        val mixed = BrowserSemanticSnapshot.parse(
            "{\"elements\":[{\"ref\":\"e1\",\"role\":\"button\",\"x\":1,\"y\":2,\"width\":3,\"height\":4},{\"role\":\"no-ref\"},null]}",
        )
        assertEquals(listOf("e1"), mixed.elements.map { it.ref })
    }

    @Test
    fun `filterVisible drops invisible nodes but keeps offscreen nodes`() {
        val elements = listOf(
            sampleElement("e1"),
            sampleElement("e2", visible = false),
            sampleElement("e3", width = 0, height = 0),
            sampleElement("e4", inViewport = false),
            sampleElement("e5", width = 10, height = 10),
        )

        val visible = BrowserSemanticSnapshot.filterVisible(elements)
        assertEquals(listOf("e1", "e4", "e5"), visible.map { it.ref })
        assertTrue(visible[1].inViewport.not())
        assertFalse(elements[1].visible)
        assertTrue(elements[2].visible)
        assertEquals(0, elements[2].bounds.width * elements[2].bounds.height)
        assertEquals(listOf("e1", "e4", "e5"), BrowserSemanticSnapshot.trim(elements, 20, 100_000).map { it.ref })
    }

    @Test
    fun `node cap keeps at most maxNodes elements in order`() {
        val many = (1..40).map { sampleElement("e$it", name = "按钮$it") }
        val limited = BrowserSemanticSnapshot.trim(many, maxNodes = 5, maxChars = 100_000)

        assertEquals(5, limited.size)
        assertEquals(listOf("e1", "e2", "e3", "e4", "e5"), limited.map { it.ref })
        assertEquals(0, BrowserSemanticSnapshot.trim(many, maxNodes = 0, maxChars = 100_000).size)
    }

    @Test
    fun `char budget stops before the next element line would overflow`() {
        val many = (1..30).map { sampleElement("e$it", name = "确认按钮第${it}项") }
        val budget = 180
        val trimmed = BrowserSemanticSnapshot.trim(many, maxNodes = 30, maxChars = budget)

        assertTrue(trimmed.isNotEmpty())
        assertTrue(trimmed.size < many.size)
        val used = trimmed.sumOf { BrowserSemanticSnapshot.formatElementLine(it).length + 1 }
        assertTrue("used=$used budget=$budget", used <= budget)
        val next = many[trimmed.size]
        assertTrue(used + BrowserSemanticSnapshot.formatElementLine(next).length + 1 > budget)
    }

    @Test
    fun `formatCompact emits the upstream page header and element line shape within budget`() {
        val snapshot = BrowserSemanticSnapshotResult(
            snapshotId = "snap-fmt",
            viewportWidth = 390,
            viewportHeight = 844,
            scrollY = 120,
            scrollHeight = 3200,
            url = "https://example.com/login",
            title = "登录",
            elements = listOf(
                sampleElement("e1", role = "button", name = "提交", x = 10, y = 20, width = 80, height = 30),
                sampleElement("e2", role = "textbox", name = "邮箱", inViewport = false, sensitive = true, value = "a@b.com"),
                sampleElement("e3", role = "checkbox", name = "记住我", checked = true, disabled = true),
            ),
        )

        val text = BrowserSemanticSnapshot.formatCompact(snapshot)
        assertTrue(text.startsWith("[page] url=\"https://example.com/login\" title=\"登录\" mode=mobile viewport=390x844 scroll=120/3200\n"))
        assertTrue(text.contains("[e1] button \"提交\" @(0.13,0.04)"))
        assertTrue(text.contains("[e2] textbox \"邮箱\" [sensitive] [offscreen]"))
        assertFalse(text.contains("a@b.com"))
        assertTrue(text.contains("[e3] checkbox \"记住我\" [disabled] [checked]"))

        val capped = BrowserSemanticSnapshot.formatCompact(snapshot, maxChars = 120)
        assertTrue(capped.length <= 120)
        assertTrue(capped.startsWith("[page] "))
    }

    @Test
    fun `formatCompact indents same-origin frame elements under a frame header`() {
        val snapshot = BrowserSemanticSnapshotResult(
            viewportWidth = 390,
            viewportHeight = 844,
            elements = listOf(
                sampleElement("e1", name = "主页按钮"),
                sampleElement("e2", name = "帧内按钮", frameId = "f1"),
            ),
            frames = listOf(
                BrowserSemanticFrame(
                    id = "f1",
                    origin = "https://frame.example",
                    bounds = BrowserSemanticBounds(0, 100, 300, 200),
                    crossOrigin = false,
                ),
            ),
        )
        val text = BrowserSemanticSnapshot.formatCompact(snapshot)
        val frameAt = text.indexOf("[frame f1 origin=\"https://frame.example\"]")
        val elementAt = text.indexOf("  [e2] button \"帧内按钮\"")
        assertTrue(frameAt >= 0)
        assertTrue(elementAt > frameAt)
        assertTrue(text.indexOf("[e1]") < frameAt)
    }

    @Test
    fun `annotate renumbers refs consecutively and reduce can renumber after filtering`() {
        val messy = listOf(sampleElement("e1"), sampleElement("e7"), sampleElement("e99"))
        assertEquals(listOf("e1", "e2", "e3"), BrowserSemanticSnapshot.annotate(messy).map { it.ref })
        assertEquals(listOf("e5", "e6", "e7"), BrowserSemanticSnapshot.annotate(messy, startIndex = 5).map { it.ref })

        val withHidden = BrowserSemanticSnapshotResult(
            elements = listOf(sampleElement("e1"), sampleElement("e4", visible = false), sampleElement("e9")),
        )
        val renumbered = BrowserSemanticSnapshot.reduce(withHidden, renumberRefs = true)
        assertEquals(listOf("e1", "e2"), renumbered.elements.map { it.ref })

        // The default path keeps page refs (they are live element handles).
        val untouched = BrowserSemanticSnapshot.reduce(withHidden)
        assertEquals(listOf("e1", "e9"), untouched.elements.map { it.ref })
    }

    @Test
    fun `reduce sets truncated when invisible nodes or a next page are present`() {
        val snapshot = BrowserSemanticSnapshotResult(
            total = 10,
            nextOffset = 10,
            elements = listOf(sampleElement("e1"), sampleElement("e2", visible = false)),
        )
        val reduced = BrowserSemanticSnapshot.reduce(snapshot, renumberRefs = true)
        assertEquals(1, reduced.elements.size)
        assertTrue(reduced.truncated)
        assertTrue(reduced.hasMore)
        assertEquals(10, reduced.total)
    }

    @Test
    fun `semantic scripts are pure JS with the annotation attribute and snapshot state hooks`() {
        val script = BrowserSemanticScripts.captureSnapshot(
            snapshotId = "snap-1",
            filterRole = "BUTTON",
            filterText = "登录",
            offset = 2,
            limit = 30,
        )
        assertTrue(script.startsWith("(function(){"))
        assertTrue(script.endsWith("})();"))
        assertTrue(script.contains("var SNAPSHOT_ID = \"snap-1\";"))
        assertTrue(script.contains("var FILTER_ROLE = \"button\";"))
        assertTrue(script.contains("var OFFSET = 2;"))
        assertTrue(script.contains("var LIMIT = 30;"))
        assertTrue(script.contains("data-eta-ref"))
        assertTrue(script.contains("__etaBrowserSnapshot"))
        assertTrue(script.contains("JSON.stringify"))
        assertTrue(script.contains("data-eta-ref"))

        val body = BrowserSemanticScripts.captureSnapshotBody("snap-2", scope = "document")
        assertTrue(body.startsWith("var SNAPSHOT_ID = \"snap-2\";"))
        assertFalse(body.startsWith("(function(){"))
        assertTrue(body.contains("var SCOPE = \"document\";"))

        assertTrue(BrowserSemanticScripts.CLEAR_REFS_SCRIPT.contains("data-eta-ref"))
        assertTrue(BrowserSemanticScripts.clearRefs() == BrowserSemanticScripts.CLEAR_REFS_SCRIPT)
        assertTrue(BrowserSemanticScripts.resolveRef("e1").contains("\"e1\""))
    }

    private fun sampleElement(
        ref: String,
        role: String = "button",
        name: String = "按钮",
        visible: Boolean = true,
        inViewport: Boolean = true,
        x: Int = 0,
        y: Int = 0,
        width: Int = 80,
        height: Int = 32,
        value: String? = null,
        sensitive: Boolean = false,
        disabled: Boolean = false,
        checked: Boolean? = null,
        frameId: String? = null,
    ): BrowserSemanticElement = BrowserSemanticElement(
        ref = ref,
        role = role,
        name = name,
        visible = visible,
        inViewport = inViewport,
        bounds = BrowserSemanticBounds(x = x, y = y, width = width, height = height),
        value = value,
        sensitive = sensitive,
        disabled = disabled,
        checked = checked,
        frameId = frameId,
    )
}

private val UPSTREAM_SAMPLE = """
    {
      "ok": true,
      "value": {
        "snapshot_id": "snap-42",
        "viewport_width": 390,
        "viewport_height": 844,
        "scroll_x": 0,
        "scroll_y": 120,
        "scroll_height": 3200,
        "total": 3,
        "offset": 0,
        "next_offset": null,
        "truncated": false,
        "elements": [
          {
            "ref": "e1",
            "role": "button",
            "name": "提交订单",
            "text": "",
            "sensitive": false,
            "in_viewport": true,
            "disabled": false,
            "x": 24,
            "y": 680,
            "width": 342,
            "height": 48
          },
          {
            "ref": "e2",
            "role": "textbox",
            "name": "邮箱地址",
            "text": "邮箱地址",
            "value": "demo@example.com",
            "sensitive": true,
            "in_viewport": false,
            "disabled": true,
            "selected": false,
            "expanded": true,
            "x": 10,
            "y": 20,
            "width": 200,
            "height": 36
          },
          {
            "ref": "e3",
            "role": "checkbox",
            "name": "记住我",
            "text": "记住我",
            "checked": true,
            "x": 10,
            "y": 60,
            "width": 16,
            "height": 16
          }
        ],
        "iframes": [
          {"src": "https://frame.example/x", "origin": "https://frame.example", "x": 1, "y": 2, "width": 300, "height": 200}
        ]
      }
    }
""".trimIndent()
