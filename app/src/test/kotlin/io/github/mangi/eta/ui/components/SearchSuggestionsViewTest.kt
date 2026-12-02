package io.github.mangi.eta.ui.components

import android.app.Application
import android.net.Uri
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SearchSuggestionsViewTest {
    @Test
    fun extractsLinkTitleAndUrlFromOfficialMarkup() {
        val html = """
            <div class="suggestion"><a href="https://www.google.com/search?q=eta">Eta 官方文档</a></div>
            <div class="suggestion"><a href="https://example.invalid/news">Example 新闻</a></div>
        """.trimIndent()
        val links = extractCitationLinks(html)
        assertEquals(2, links.size)
        assertEquals("Eta 官方文档", links[0].title)
        assertEquals("https://www.google.com/search?q=eta", links[0].url)
        assertEquals("www.google.com", links[0].host)
        assertEquals("Example 新闻", links[1].title)
    }

    @Test
    fun dropsNonHttpTargetsRelativeLinksAndDuplicates() {
        val html = """
            <a href="javascript:alert(1)">脚本</a>
            <a href="file:///tmp/local">本地文件</a>
            <a href="content://authority/item">内容</a>
            <a href="intent://example">意图</a>
            <a href="/relative">相对路径</a>
            <a href="https://example.invalid/same">一</a>
            <a href="https://example.invalid/same">二</a>
            <a href="https://example.invalid/other">三</a>
        """.trimIndent()
        val links = extractCitationLinks(html)
        assertEquals(listOf("https://example.invalid/same", "https://example.invalid/other"), links.map { it.url })
    }

    @Test
    fun blankOrUnparsableMarkupYieldsNoCitations() {
        assertTrue(extractCitationLinks("").isEmpty())
        assertTrue(extractCitationLinks("   ").isEmpty())
        assertTrue(extractCitationLinks("<style>.a{padding:8px}</style>").isEmpty())
        assertTrue(extractCitationLinks("<a href=\"https://example.invalid/x\">x</a>", limit = 0).isEmpty())
    }

    @Test
    fun limitCapsHowManyCitationsAreKept() {
        val html = (1..20).joinToString("") { "<a href=\"https://example.invalid/$it\">第 $it 条</a>" }
        assertEquals(MAX_CITATION_LINKS, extractCitationLinks(html).size)
        assertEquals(3, extractCitationLinks(html, limit = 3).size)
    }

    @Test
    fun onlyAbsoluteHttpLinksCountAsCitations() {
        assertTrue(isSearchSuggestionLink(Uri.parse("https://www.google.com/search?q=test")))
        assertTrue(isSearchSuggestionLink(Uri.parse("http://example.invalid/")))
        listOf("javascript:alert(1)", "file:///tmp/local", "content://authority/item", "intent://example", "/relative")
            .forEach { assertFalse(isSearchSuggestionLink(Uri.parse(it))) }
    }
}
