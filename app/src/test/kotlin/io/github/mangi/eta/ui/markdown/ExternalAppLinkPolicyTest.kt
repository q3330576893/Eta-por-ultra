package io.github.mangi.eta.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAppLinkPolicyTest {
    private val scope = ExternalAppLinkScope("pinduoduo", "com.example.shop", "goods")

    @Test
    fun allowsOnlyExplicitHierarchicalAppUrlsAndNormalizesScheme() {
        val link = ExternalAppLink.parse("PinDuoDuo://goods/123?label=%E5%95%86%E5%93%81#detail")!!
        assertEquals("pinduoduo", link.scheme)
        assertEquals("goods", link.authority)
        assertEquals("pinduoduo://goods/123?label=%E5%95%86%E5%93%81#detail", link.url)
        assertNotNull(ExternalAppLink.parse("app-v2+share://item.example:80/商品"))
        assertEquals("https://example.org", safeLinkUrl("https://example.org"))
        assertEquals("mailto:hello@example.org", safeLinkUrl("mailto:hello@example.org"))
        assertNull(safeLinkUrl("pinduoduo://goods/123"))
        assertEquals("pinduoduo://goods/123", markdownLinkUrl("pinduoduo://goods/123"))
    }

    @Test
    fun rejectsInternalExecutableAndObfuscatedUrls() {
        val schemes = listOf("javascript", "data", "file", "content", "intent", "android-app", "about", "blob", "chrome", "chrome-test", "eta-kb", "eta-virtual-screen", "eta-new", "aichat", "package", "shell")
        schemes.forEach { assertNull(it, ExternalAppLink.parse("$it://goods/123")) }
        listOf(
            " pinduoduo://goods/123", "pinduoduo://goods/123 ", "pinduoduo:goods/123", "pinduoduo:/goods/123",
            "pinduoduo:///goods/123", "pinduoduo://user@goods/123", "pinduoduo://goods\\other/123",
            "pinduoduo%3a://goods/123", "pinduoduo\u200b://goods/123", "pinduoduo://goods/\n123",
            "pinduoduo://goods/%0a123", "pinduoduo://goods/%00123", "pinduoduo://goods/%E2%80%AE123",
            "pinduoduo://%67oods/123", "pinduoduo://goods/%", "pinduoduo://goods/has space",
            "pinduoduo://goods/" + "x".repeat(4096),
        ).forEach { assertNull(it, ExternalAppLink.parse(it)) }
    }

    @Test
    fun previewIsBoundedWhileLaunchUrlRemainsComplete() {
        val raw = "pinduoduo://goods/" + "a".repeat(300)
        val link = ExternalAppLink.parse(raw)!!
        assertEquals(raw, link.url)
        assertEquals(240, link.preview.length)
        assertTrue(link.preview.endsWith("…"))
    }

    @Test
    fun oneDayExpiresAtTheExactBoundaryAndScopeIsNotShared() {
        val memory = ExternalAppLinkMemory().remember(scope, ExternalAppLinkChoice.ONE_DAY, 1_000)
        assertTrue(memory.remembers(scope, 1_000 + ExternalAppLinkMemory.DAY_MILLIS - 1))
        assertFalse(memory.remembers(scope, 1_000 + ExternalAppLinkMemory.DAY_MILLIS))
        assertFalse(memory.remembers(scope.copy(packageName = "com.other.shop"), 1_001))
        assertFalse(memory.remembers(scope.copy(scheme = "otherapp"), 1_001))
        assertFalse(memory.remembers(scope.copy(authority = "pay"), 1_001))
    }

    @Test
    fun permanentChoiceSurvivesExpiryButClockRollbackInvalidatesIt() {
        val memory = ExternalAppLinkMemory().remember(scope, ExternalAppLinkChoice.ALWAYS, 1_000)
        assertTrue(memory.remembers(scope, 1_000 + 10 * ExternalAppLinkMemory.DAY_MILLIS))
        val observed = memory.at(2_000)
        assertTrue(observed.at(1_999).grants.isEmpty())
        assertTrue(memory.remember(scope, ExternalAppLinkChoice.ASK, 1_001).grants.isEmpty())
    }

    @Test
    fun memoryIsBoundedAndRoundTripsWithoutSavingUrlContents() {
        val memory = (0..100).fold(ExternalAppLinkMemory()) { old, index ->
            old.remember(scope.copy(authority = "host$index"), ExternalAppLinkChoice.ALWAYS, index.toLong())
        }
        assertEquals(ExternalAppLinkMemory.MAX_GRANTS, memory.grants.size)
        assertEquals(memory, ExternalAppLinkMemory.decode(ExternalAppLinkMemory.encode(memory)))
        assertFalse(memory.remembers(scope.copy(authority = "host0"), 101))
        assertTrue(memory.remembers(scope.copy(authority = "host100"), 101))
        assertEquals(ExternalAppLinkMemory(), ExternalAppLinkMemory.decode("not json"))
        assertNull(ExternalAppLinkMemory.encode(ExternalAppLinkMemory()))
    }

    @Test
    fun invalidPersistedScopesAndFutureGrantTimesAreDiscarded() {
        val memory = ExternalAppLinkMemory(grants = listOf(
            ExternalAppLinkGrant(scope.copy(scheme = "intent"), 0, true),
            ExternalAppLinkGrant(scope.copy(packageName = "bad/package"), 0, true),
            ExternalAppLinkGrant(scope, 2_000, true),
        ))
        assertTrue(memory.at(1_000).grants.isEmpty())
    }
}
