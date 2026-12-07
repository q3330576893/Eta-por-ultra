package io.github.mangi.eta.ui.markdown

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAppLinkControllerTest {
    private val link = ExternalAppLink.parse("pinduoduo://goods/123")!!
    private val shop = ExternalAppLinkTarget("com.example.shop", "Shop")
    private val other = ExternalAppLinkTarget("com.example.other", "Other")

    @Test
    fun clickNeverLaunchesWithoutConfirmation() = runBlocking {
        val gateway = FakeGateway(listOf(shop, other), preferred = null)
        val store = FakeStore()
        val result = ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        assertEquals(ExternalAppLinkResult.Confirm(link, listOf(shop, other)), result)
        assertEquals(0, gateway.opened.size)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun dismissedDialogWritesNothing() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val store = FakeStore()
        ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        // The user closes the dialog: no confirmed() call, therefore no grant and no launch.
        assertEquals(0, gateway.opened.size)
        assertEquals(1, store.calls)
        assertNull(store.raw)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun missingHandlerIsReportedAndNeverRemembered() = runBlocking {
        val gateway = FakeGateway(emptyList(), preferred = null)
        val store = FakeStore()
        val controller = ExternalAppLinkController(gateway, store, clock = { NOW })
        assertEquals(ExternalAppLinkResult.NoHandler, controller.clicked(link.url))
        assertEquals(ExternalAppLinkResult.NoHandler, controller.confirmed(link, shop, ExternalAppLinkChoice.ALWAYS))
        assertEquals(0, gateway.opened.size)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun invalidUrlIsRejectedBeforeAnyLookup() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        listOf("javascript:alert(1)", "intent://x#Intent;end", "https://example.org", "file:///etc/passwd")
            .forEach { assertEquals(it, ExternalAppLinkResult.Invalid, ExternalAppLinkController(gateway, FakeStore()).clicked(it)) }
        assertEquals(0, gateway.resolved)
    }

    @Test
    fun failedLaunchForgetsTheOldGrantAndNeverCreatesANewOne() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName).apply { openResult = false }
        val store = FakeStore(
            ExternalAppLinkMemory().remember(link.scope(shop.packageName), ExternalAppLinkChoice.ALWAYS, NOW),
        )
        val result = ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        assertEquals(ExternalAppLinkResult.Failed, result)
        assertTrue(store.memory.grants.isEmpty())
        assertFalse(store.memory.remembers(link.scope(shop.packageName), NOW))
    }

    @Test
    fun rememberOnlyHappensAfterASuccessfulLaunch() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val store = FakeStore()
        val controller = ExternalAppLinkController(gateway, store, clock = { NOW })
        assertEquals(
            ExternalAppLinkResult.Opened(),
            controller.confirmed(link, shop, ExternalAppLinkChoice.ALWAYS),
        )
        assertEquals(listOf(shop.packageName), gateway.opened)
        assertTrue(store.memory.remembers(link.scope(shop.packageName), NOW + 1))
        // The next click of the same scope skips the dialog, a different scheme still asks.
        assertEquals(ExternalAppLinkResult.Opened(), controller.clicked(link.url))
        assertTrue(controller.clicked("otherapp://goods/123") is ExternalAppLinkResult.Confirm)
    }

    @Test
    fun rememberedGrantIsIgnoredWhenThePreferredPackageChanged() = runBlocking {
        val gateway = FakeGateway(listOf(shop, other), preferred = other.packageName)
        val store = FakeStore(
            ExternalAppLinkMemory().remember(link.scope(shop.packageName), ExternalAppLinkChoice.ALWAYS, NOW),
        )
        val result = ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        assertTrue(result is ExternalAppLinkResult.Confirm)
        assertEquals(0, gateway.opened.size)
    }

    @Test
    fun rememberedGrantStillWinsWhenThereIsNoSystemDefault() = runBlocking {
        val gateway = FakeGateway(listOf(shop, other), preferred = null)
        val store = FakeStore(
            ExternalAppLinkMemory().remember(link.scope(shop.packageName), ExternalAppLinkChoice.ONE_DAY, NOW),
        )
        assertEquals(
            ExternalAppLinkResult.Opened(),
            ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url),
        )
        assertEquals(listOf(shop.packageName), gateway.opened)
    }

    @Test
    fun ambiguousRememberedGrantsWithoutSystemDefaultStillAsk() = runBlocking {
        val gateway = FakeGateway(listOf(shop, other), preferred = null)
        val store = FakeStore(
            ExternalAppLinkMemory()
                .remember(link.scope(shop.packageName), ExternalAppLinkChoice.ALWAYS, NOW)
                .remember(link.scope(other.packageName), ExternalAppLinkChoice.ALWAYS, NOW),
        )
        val result = ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        assertTrue(result is ExternalAppLinkResult.Confirm)
        assertEquals(0, gateway.opened.size)
    }

    @Test
    fun confirmationListsTheSystemDefaultFirst() = runBlocking {
        val gateway = FakeGateway(listOf(other, shop), preferred = shop.packageName)
        val result = ExternalAppLinkController(gateway, FakeStore(), clock = { NOW }).clicked(link.url)
        val confirm = result as ExternalAppLinkResult.Confirm
        assertEquals(listOf(shop, other), confirm.targets)
    }

    @Test
    fun staleDialogTargetIsReResolvedInsteadOfTrusted() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val controller = ExternalAppLinkController(gateway, FakeStore(), clock = { NOW })
        gateway.apps = emptyList()
        assertEquals(ExternalAppLinkResult.NoHandler, controller.confirmed(link, shop, ExternalAppLinkChoice.ALWAYS))
        assertEquals(0, gateway.opened.size)
    }

    @Test
    fun storeFailureStillOpensOnceButReportsUnsavedMemory() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        // Call 1 reads the memory (succeeds), call 2 persists the choice (fails).
        val store = FakeStore().apply { throwAt = 2 }
        val controller = ExternalAppLinkController(gateway, store, clock = { NOW })
        assertTrue(controller.clicked(link.url) is ExternalAppLinkResult.Confirm)
        assertEquals(
            ExternalAppLinkResult.Opened(memorySaved = false),
            controller.confirmed(link, shop, ExternalAppLinkChoice.ONE_DAY),
        )
        assertEquals(listOf(shop.packageName), gateway.opened)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun unreadableStoreFallsBackToConfirmationInsteadOfTrustingMemory() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val store = FakeStore(
            ExternalAppLinkMemory().remember(link.scope(shop.packageName), ExternalAppLinkChoice.ALWAYS, NOW),
        ).apply { throwAt = 1 }
        val result = ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        assertTrue(result is ExternalAppLinkResult.Confirm)
        assertEquals(0, gateway.opened.size)
    }

    @Test
    fun cancellationBeforeLookupPropagatesAndWritesNothing() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val store = FakeStore().apply {
            throwAt = 1
            failure = CancellationException("scope cancelled")
        }
        val cancelled = runCatching {
            ExternalAppLinkController(gateway, store, clock = { NOW }).clicked(link.url)
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(0, gateway.opened.size)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun cancellationWhilePersistingLeavesNoGrant() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        // 确认路径只写一次记忆：这次写入就是「持久化时被取消」的现场。
        val store = FakeStore().apply {
            throwAt = 1
            failure = CancellationException("scope cancelled")
        }
        val cancelled = runCatching {
            ExternalAppLinkController(gateway, store, clock = { NOW })
                .confirmed(link, shop, ExternalAppLinkChoice.ALWAYS)
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(listOf(shop.packageName), gateway.opened)
        assertTrue(store.memory.grants.isEmpty())
    }

    @Test
    fun clockRollbackInvalidatesRememberedChoice() = runBlocking {
        val gateway = FakeGateway(listOf(shop), preferred = shop.packageName)
        val store = FakeStore(
            ExternalAppLinkMemory().remember(link.scope(shop.packageName), ExternalAppLinkChoice.ALWAYS, NOW),
        )
        val result = ExternalAppLinkController(gateway, store, clock = { NOW - 1 }).clicked(link.url)
        assertTrue(result is ExternalAppLinkResult.Confirm)
        assertEquals(0, gateway.opened.size)
    }

    private class FakeGateway(
        var apps: List<ExternalAppLinkTarget>,
        private val preferred: String?,
    ) : ExternalAppLinkGateway {
        var openResult = true
        var resolved = 0
        val opened = mutableListOf<String>()

        override fun resolve(link: ExternalAppLink): ExternalAppLinkTargets {
            resolved++
            return ExternalAppLinkTargets(apps, preferred?.takeIf { name -> apps.any { it.packageName == name } })
        }

        override fun open(link: ExternalAppLink, target: ExternalAppLinkTarget): Boolean {
            if (!openResult) return false
            opened += target.packageName
            return true
        }
    }

    private class FakeStore(initial: ExternalAppLinkMemory = ExternalAppLinkMemory()) : ExternalAppLinkMemoryStore {
        var memory = initial
        var raw: String? = ExternalAppLinkMemory.encode(initial)

        /** 1-based index of the update() call that should fail; null means never fail. */
        var throwAt: Int? = null
        var failure: Exception = IllegalStateException("store unavailable")
        var calls = 0
            private set

        override suspend fun update(transform: (ExternalAppLinkMemory) -> ExternalAppLinkMemory) {
            calls++
            if (calls == throwAt) throw failure
            memory = transform(memory)
            raw = ExternalAppLinkMemory.encode(memory)
        }
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
