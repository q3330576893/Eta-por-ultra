package io.github.mangi.eta.agent.device.introspection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 视图树解析与脱敏的纯 JVM 用例。
 *
 * 夹具用的是 `dumpsys activity top` 的真实形状（含缩进、flags、bounds、资源 id、
 * 紧随其后的 `text=` 行），只把包名/类名换成测试值。
 */
class ViewHierarchyParserTest {

    private val standardDump = """
        TASK com.example.shop uid=10234
          ACTIVITY com.example.shop/.ui.ProductListActivity 1a2b3c4 pid=10234
            View Hierarchy:
              com.android.internal.policy.DecorView{1f2e3d4 V.E...... ........ 0,0-1080,2400}
                android.widget.LinearLayout{ab12cd3 V.E...... ........ 0,0-1080,2400}
                  android.widget.TextView{ff00aa1 V.ED..... ........ 48,120-1032,180 #7f0b00a1 app:id/title}
                    text='商品列表'
                  androidx.recyclerview.widget.RecyclerView{77aa001 V.E...... ........ 0,240-1080,2200}
                    android.widget.TextView{77001 V.E...... ........ 48,260-900,300 app:id/name}
                      text='机械键盘'
                    android.widget.TextView{77002 V.E...... ........ 48,320-900,360 app:id/name}
                      text='人体工学椅'
    """.trimIndent()

    @Test
    fun parsesPackageActivityAndNodeTree() {
        val tree = ViewHierarchyParser.parse(standardDump)
        assertEquals("com.example.shop", tree.packageName)
        assertEquals("com.example.shop/.ui.ProductListActivity", tree.activity)
        assertFalse(tree.truncated)
        assertEquals(6, tree.totalNodes)
        assertEquals("DecorView", tree.nodes.single().shortClassName)
    }

    @Test
    fun keepsDepthFromIndentation() {
        val tree = ViewHierarchyParser.parse(standardDump)
        val flat = tree.flatten()
        val decor = flat.first { it.shortClassName == "DecorView" }
        val linear = flat.first { it.shortClassName == "LinearLayout" }
        val title = flat.first { it.resourceId == "app:id/title" }
        assertEquals(0, decor.depth)
        assertEquals(1, linear.depth)
        assertTrue(title.depth > linear.depth)
    }

    @Test
    fun extractsResourceIdHashVisibilityAndBounds() {
        val tree = ViewHierarchyParser.parse(standardDump)
        val title = tree.flatten().first { it.resourceId == "app:id/title" }
        assertEquals("ff00aa1", title.hash)
        assertEquals("V.ED.....", title.visibility)
        assertEquals(RuntimeViewBounds(48, 120, 1032, 180), title.bounds)
        assertEquals(984, title.bounds!!.width)
    }

    @Test
    fun attachesTextLineToPreviousNode() {
        val tree = ViewHierarchyParser.parse(standardDump)
        val texts = tree.flatten().mapNotNull { it.text }
        assertTrue(texts.contains("商品列表"))
        assertTrue(texts.contains("机械键盘"))
    }

    @Test
    fun toleratesTwoAndFourSpaceIndentationMixed() {
        val dump = """
            ACTIVITY com.demo/.Main 1 pid=1
            View Hierarchy:
              com.demo.Root{a V.E...... ........ 0,0-100,100}
                com.demo.Child{b V.E...... ........ 0,0-50,50}
                    com.demo.GrandChild{c V.E...... ........ 0,0-20,20}
        """.trimIndent()
        val flat = ViewHierarchyParser.parse(dump).flatten()
        val child = flat.first { it.shortClassName == "Child" }
        val grand = flat.first { it.shortClassName == "GrandChild" }
        assertTrue(grand.depth > child.depth)
    }

    @Test
    fun supportsViewDebugBracketBounds() {
        val dump = """
            ACTIVITY com.demo/.Main 1 pid=1
            View Hierarchy:
              com.demo.Root{a V.E...... bounds=[10,20][110,220] id=0x7f0a0001}
        """.trimIndent()
        val node = ViewHierarchyParser.parse(dump).nodes.single()
        assertEquals(RuntimeViewBounds(10, 20, 110, 220), node.bounds)
    }

    @Test
    fun returnsEmptyTreeWhenHierarchyMissing() {
        val tree = ViewHierarchyParser.parse("TASK com.demo uid=1\n  ACTIVITY com.demo/.Main 1 pid=1\n")
        assertTrue(tree.nodes.isEmpty())
        assertEquals(0, tree.totalNodes)
        assertEquals("com.demo", tree.packageName)
    }

    @Test
    fun blankDumpYieldsEmptyTree() {
        val tree = ViewHierarchyParser.parse("   ")
        assertTrue(tree.nodes.isEmpty())
        assertNull(tree.packageName)
    }

    @Test
    fun truncatesWhenNodeBudgetExceeded() {
        val header = "ACTIVITY com.demo/.Main 1 pid=1\nView Hierarchy:\n"
        val body = (1..40).joinToString("\n") { index ->
            "  com.demo.Item$index{a$index V.E...... ........ 0,${index * 10}-100,${index * 10 + 10}}"
        }
        val tree = ViewHierarchyParser.parse(header + body, maxNodes = 12)
        assertTrue(tree.truncated)
        assertEquals(12, tree.totalNodes)
    }

    @Test
    fun clampsLongText() {
        val dump = """
            ACTIVITY com.demo/.Main 1 pid=1
            View Hierarchy:
              com.demo.Main{a V.E...... ........ 0,0-10,10}
                android.widget.TextView{b V.E...... ........ 0,0-10,10}
                  text='${"x".repeat(600)}'
        """.trimIndent()
        val text = ViewHierarchyParser.parse(dump, maxTextChars = 100).flatten().mapNotNull { it.text }.single()
        assertEquals(101, text.length)
        assertTrue(text.endsWith("…"))
    }

    @Test
    fun skipsMalformedLinesWithoutThrowing() {
        val dump = """
            ACTIVITY com.demo/.Main 1 pid=1
            View Hierarchy:
              not a node line at all {{{
              com.demo.Main{a V.E...... ........ 0,0-10,10}
              ???broken{{{
        """.trimIndent()
        val tree = ViewHierarchyParser.parse(dump)
        assertEquals(1, tree.totalNodes)
        assertEquals("Main", tree.nodes.single().shortClassName)
    }

    @Test
    fun detectsPasswordFieldFromInputType() {
        val node = node(className = "android.widget.EditText", text = "hunter2", inputType = 0x81)
        assertTrue(RuntimeInspectionMask.isPasswordField(node))
        assertEquals("••••", RuntimeInspectionMask.maskNodeText(node))
    }

    @Test
    fun masksAuthorizationHeaderAndTokenQuery() {
        assertEquals("Authorization=***", RuntimeInspectionMask.maskText("Authorization: Bearer abcdefghijkl"))
        assertEquals("access_token=***", RuntimeInspectionMask.maskText("access_token=xyz1234567"))
        assertEquals("cookie=***", RuntimeInspectionMask.maskText("cookie: sessionid=abc; Path=/"))
    }

    @Test
    fun masksStandaloneTokenPatterns() {
        assertEquals("***", RuntimeInspectionMask.maskText("sk-abcdefghijklmnop")?.trim())
        assertEquals("***", RuntimeInspectionMask.maskText("ghp_abcdefghijklmnopqrstuvwx")?.trim())
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"
        assertEquals("***", RuntimeInspectionMask.maskText(jwt))
    }

    @Test
    fun leavesOrdinaryTextUntouched() {
        assertEquals("商品列表", RuntimeInspectionMask.maskText("商品列表"))
        assertFalse(RuntimeInspectionMask.isSensitiveText("机械键盘 799 元"))
    }

    @Test
    fun listRowsMergesSameLineAndSortsByTop() {
        val tree = ViewHierarchyParser.parse(standardDump)
        val rows = tree.listRows()
        assertTrue(rows.isNotEmpty())
        assertEquals(rows.map { it.top }, rows.map { it.top }.sorted())
        assertTrue(rows.any { it.text == "机械键盘" })
        assertTrue(rows.any { it.text == "人体工学椅" })
    }

    @Test
    fun findMatchesTextAndResourceIdCaseInsensitively() {
        val tree = ViewHierarchyParser.parse(standardDump)
        assertTrue(tree.find("机械").isNotEmpty())
        assertTrue(tree.find("APP:ID/TITLE").isNotEmpty())
        assertTrue(tree.find("   ").isEmpty())
    }

    private fun node(
        className: String,
        text: String? = null,
        inputType: Int? = null,
    ): RuntimeViewNode = RuntimeViewNode(
        index = 0,
        depth = 0,
        className = className,
        shortClassName = className.substringAfterLast('.'),
        text = text,
        inputType = inputType,
    )
}
