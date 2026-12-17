package io.github.mangi.eta.agent.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快照编号选择器的纯 JVM 约定：分类、失效文案、拼进脚本前的转义。
 *
 * 这里不碰 WebView：页内那半截逻辑只在真实页面里跑，Kotlin 侧只负责
 * "编号 → 元素定位或可读错误"，所以可以在普通 JUnit 里钉死。
 */
class BrowserRefSelectorTest {
    @Test
    fun `snapshot refs and css selectors are classified apart`() {
        assertRef("@e12", "e12")
        assertRef("e12", "e12")
        assertRef("  @E7  ", "e7")
        assertRef("@e003", "e3")

        listOf(
            "#id",
            ".class",
            "div > button.primary",
            "a[href^=\"/x\"]",
            "[data-eta-ref=\"e12\"]",
            "e12[type=text]",
            "button:has-text(\"登录\")",
        ).forEach { css ->
            val resolution = BrowserRefSelector.resolve(css)
            assertTrue("$css -> $resolution", resolution is BrowserSelectorResolution.Css)
            assertEquals(css, (resolution as BrowserSelectorResolution.Css).selector)
        }

        listOf("@", "@e", "@button", "@e12x", "@e12345", "@e12\"] , *").forEach { broken ->
            val invalid = BrowserRefSelector.resolve(broken) as BrowserSelectorResolution.Invalid
            assertTrue("$broken -> ${invalid.message}", invalid.message.contains("快照编号"))
        }

        assertTrue(BrowserRefSelector.resolve("   ") is BrowserSelectorResolution.Invalid)
        assertTrue(BrowserRefSelector.resolve(null) is BrowserSelectorResolution.Invalid)
    }

    @Test
    fun `stale refs tell the model to snapshot again instead of degrading`() {
        val stale = BrowserRefSelector.staleMessage("e12", "eta-abc")
        assertTrue(stale, stale.contains("e12"))
        assertTrue(stale, stale.contains("已失效"))
        assertTrue(stale, stale.contains("snapshot"))
        assertFalse(stale, stale.contains("整页"))

        val noSnapshotYet = BrowserRefSelector.staleMessage("e3", null)
        assertTrue(noSnapshotYet, noSnapshotYet.contains("e3"))
        assertTrue(noSnapshotYet, noSnapshotYet.contains("snapshot"))
        assertFalse(noSnapshotYet, noSnapshotYet.contains("已失效"))
        assertEquals(noSnapshotYet, BrowserRefSelector.staleMessage("e3", "  "))

        val frame = BrowserRefSelector.frameMessage("e9")
        assertTrue(frame, frame.contains("e9"))
        assertTrue(frame, frame.contains("iframe"))
        assertTrue(frame, frame.contains("selector"))
    }

    @Test
    fun `refs are quoted before they reach injected scripts`() {
        assertEquals("[data-eta-ref=\"e12\"]", BrowserRefSelector.attributeSelector("e12"))

        // 恶意编号既不能拆开属性选择器的引号，也不能被拼成一段可执行脚本。
        val hostile = "e1\"] , body *"
        assertEquals(
            "[data-eta-ref=\"e1\\\"] , body *\"]",
            BrowserRefSelector.attributeSelector(hostile),
        )
        assertThrows(IllegalArgumentException::class.java) {
            BrowserRefSelector.probeScript(hostile)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BrowserRefSelector.probeScript("@e12")
        }

        val probe = BrowserRefSelector.probeScript("e12")
        assertTrue(probe, probe.contains("var REF = \"e12\";"))
        assertTrue(probe, probe.contains(BrowserSemanticScripts.REF_ATTRIBUTE))
        assertTrue(probe, probe.contains(BrowserSemanticScripts.STATE_GLOBAL))
        assertTrue(probe, probe.contains("in_main_document"))
        assertFalse(probe, probe.contains("querySelectorAll"))

        // 解析结果还要能安全穿过既有脚本的引号转义：JSONObject.quote 之后仍是单个选择器字面量。
        val selector = BrowserRefSelector.attributeSelector("e12")
        val script = BrowserDomScripts.text(selector, 0, 64)
        assertTrue(script, script.contains("var selector = \"[data-eta-ref=\\\"e12\\\"]\";"))
        assertTrue(BrowserDomScripts.click(selector, null, null).contains("\"[data-eta-ref=\\\"e12\\\"]\""))
    }

    @Test
    fun `probe results separate missing refs from frame refs`() {
        val main = BrowserRefSelector.parseProbe(
            JSONObject()
                .put("ref", "e12")
                .put("found", true)
                .put("in_main_document", true)
                .put("via", "attribute")
                .put("retagged", false)
                .put("snapshot_id", "eta-1")
                .put("tag", "button"),
        )
        assertTrue(main.found)
        assertTrue(main.inMainDocument)
        assertEquals("e12", main.ref)
        assertEquals("eta-1", main.snapshotId)
        assertEquals("button", main.tag)
        assertEquals("[data-eta-ref=\"e12\"]", BrowserRefSelector.attributeSelector(main.ref))

        val inFrame = BrowserRefSelector.parseProbe(
            JSONObject().put("ref", "e12").put("found", true).put("in_main_document", false).put("via", "state"),
        )
        assertTrue(inFrame.found)
        assertFalse(inFrame.inMainDocument)
        assertNull(inFrame.snapshotId)

        val missing = BrowserRefSelector.parseProbe(
            JSONObject().put("ref", "e12").put("found", false).put("snapshot_id", JSONObject.NULL),
        )
        assertFalse(missing.found)
        assertNull(missing.snapshotId)

        val empty = BrowserRefSelector.parseProbe(null)
        assertFalse(empty.found)
        assertFalse(empty.retagged)
        assertEquals("none", empty.via)
    }

    private fun assertRef(token: String, expected: String) {
        val resolution = BrowserRefSelector.resolve(token)
        assertTrue("$token -> $resolution", resolution is BrowserSelectorResolution.SnapshotRef)
        assertEquals(expected, (resolution as BrowserSelectorResolution.SnapshotRef).ref)
    }
}
