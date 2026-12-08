package io.github.mangi.eta.ui.markdown

import android.app.Application
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class StaticMarkdownDocumentCacheTest {
    private val style = MarkdownInlineStyle.Default

    @Test
    fun smallDocumentsRespectTheEntryBudgetAndLeastRecentlyUsedOrder() {
        val cache = cache()
        val first = cache.parse("第一条", style)
        cache.parse("第二条", style)
        cache.parse("第三条", style)
        cache.parse("第四条", style)
        assertSame(first, cache.parse("第一条", style))

        cache.parse("第五条", style)

        assertSame(first, cache.get("第一条", style))
        assertNull(cache.get("第二条", style))
        assertNotNull(cache.get("第三条", style))
        assertNotNull(cache.get("第四条", style))
        assertNotNull(cache.get("第五条", style))
    }

    @Test
    fun repeatedParseForTheSameContentAndStyleReusesTheCachedDocument() {
        val cache = cache()

        val first = cache.parse("**可复用的静态文档**", style)
        val second = cache.parse(String("**可复用的静态文档**".toCharArray()), style.copy())

        assertSame(first, second)
    }

    @Test
    fun differentContentsNeverReuseAnUnrelatedDocument() {
        val cache = cache()
        val first = cache.parse("第一条内容", style)
        val second = cache.parse("第二条内容", style)

        assertNotSame(first, second)
        assertSame(first, cache.parse("第一条内容", style))
        assertEquals("第二条内容", (second.blocks.single() as MarkdownParagraph).text.text)
    }

    @Test
    fun everyInlineStyleColorIsPartOfTheCacheKey() {
        val cache = cache()
        val content = "[link](https://e.test) `c`"
        val original = cache.parse(content, style)
        val linkStyle = style.copy(linkColor = Color.Red)
        val codeStyle = style.copy(codeBackground = Color.Blue)
        val changedLink = cache.parse(content, linkStyle)
        val changedCode = cache.parse(content, codeStyle)

        assertNotSame(original, changedLink)
        assertNotSame(original, changedCode)
        assertNotSame(changedLink, changedCode)
        assertEquals(linkStyle, changedLink.inlineStyle)
        assertEquals(codeStyle, changedCode.inlineStyle)
        assertSame(changedCode, cache.parse(content, codeStyle))
    }

    @Test
    fun staticParseReusesTheCompletedStreamingDocument() {
        val cache = cache()
        val snapshot = StreamingGfmParserSession().parse("**交接到静态渲染**", isComplete = true)
        cache.put(snapshot)

        assertSame(snapshot.document, cache.parse(snapshot.originalSource, style))
    }

    @Test
    fun incompleteStreamingDocumentIsNeverReusedAsCompletedContent() {
        val cache = cache()
        val snapshot = StreamingGfmParserSession().parse("**还在生成", isComplete = false)
        cache.put(snapshot)

        assertNull(cache.get(snapshot.originalSource, style))
        val completed = cache.parse(snapshot.originalSource, style)
        assertNotSame(snapshot.document, completed)
        assertSame(completed, cache.get(snapshot.originalSource, style))
    }

    @Test
    fun totalSourceCharactersEvictBeforeTheEntryLimitIsReached() {
        val cache = cache()
        val first = "甲".repeat(40)
        val second = "乙".repeat(40)
        val third = "丙".repeat(40)
        cache.parse(first, style)
        val retained = cache.parse(second, style)

        val latest = cache.parse(third, style)

        assertNull(cache.get(first, style))
        assertSame(retained, cache.get(second, style))
        assertSame(latest, cache.get(third, style))
    }

    @Test
    fun oversizedStaticDocumentIsParsedWithoutDisplacingSmallerDocuments() {
        val cache = cache()
        val small = cache.parse("保留的短回复", style)
        val oversized = "长".repeat(61)

        val rendered = cache.parse(oversized, style)
        val renderedAgain = cache.parse(oversized, style)

        assertEquals(oversized, (rendered.blocks.single() as MarkdownParagraph).text.text)
        assertEquals(oversized, (renderedAgain.blocks.single() as MarkdownParagraph).text.text)
        assertNotSame(rendered, renderedAgain)
        assertNull(cache.get(oversized, style))
        assertSame(small, cache.get("保留的短回复", style))
    }

    @Test
    fun streamingHandoffUsesTheSameSingleDocumentAdmissionLimit() {
        val cache = cache()
        val small = cache.parse("流式交接前的小文档", style)
        val oversized = StreamingGfmParserSession().parse("大".repeat(61), isComplete = true)

        cache.put(oversized)

        assertNull(cache.get(oversized.originalSource, style))
        assertSame(small, cache.get("流式交接前的小文档", style))

        val accepted = StreamingGfmParserSession().parse("界".repeat(60), isComplete = true)
        cache.put(accepted)
        assertSame(accepted.document, cache.get(accepted.originalSource, style))
    }

    private fun cache() = StaticMarkdownDocumentCache(
        sourceCharBudget = 100,
        maxEntries = 4,
        maxDocumentSourceChars = 60,
    )
}
