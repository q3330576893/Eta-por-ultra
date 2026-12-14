package io.github.mangi.eta.ui.app

import android.content.Context
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import io.github.mangi.eta.data.db.ConversationEntity
import io.github.mangi.eta.data.db.ConversationMessageEntity
import io.github.mangi.eta.data.db.ConversationStateEntity
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS", application = android.app.Application::class)
class AgentConversationPagingStoreTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
    }

    @After
    fun tearDown() {
        EtaDatabase.closeForTests()
    }

    @Test
    fun oldestStableIdResolvesTheCursorAfterSparseIndexesAreRepairedBetweenPages() = runBlocking {
        seed(450, sparse = true)
        val tail = AgentConversationStore.loadMessageWindow(context, "paged")
        assertEquals((250 until 450).map { "message-$it" }, tail.messages.map { it.id })
        assertEquals(757, tail.before)
        assertTrue(tail.hasMore)

        AgentConversationStore.repairMisalignedIndexes(context)
        val older = AgentConversationStore.loadMessageWindow(
            context, "paged", tail.before, tail.messages.first().id,
        )
        assertEquals((50 until 250).map { "message-$it" }, older.messages.map { it.id })
        assertEquals(50, older.before)
        assertTrue(older.hasMore)
        val first = AgentConversationStore.loadMessageWindow(
            context, "paged", older.before, older.messages.first().id,
        )
        assertEquals((0 until 50).map { "message-$it" }, first.messages.map { it.id })
        assertEquals(0, first.before)
        assertFalse(first.hasMore)
        val all = AgentConversationPageReducer.prepend(first.messages,
            AgentConversationPageReducer.prepend(older.messages, tail.messages))
        assertEquals((0 until 450).map { "message-$it" }, all.map { it.id })
        tail.messages.forEachIndexed { index, message -> assertSame(message, all[250 + index]) }
    }

    @Test
    fun pagesWithNoRenderableRowsStillAdvanceUsingRawRowIndexes() = runBlocking {
        seed(401, hiddenBefore = 201)
        val tail = AgentConversationStore.loadMessageWindow(context, "paged")
        assertEquals(200, tail.messages.size)
        assertEquals(201, tail.before)
        val hidden = AgentConversationStore.loadMessageWindow(
            context, "paged", tail.before, tail.messages.first().id,
        )
        assertTrue(hidden.messages.isEmpty())
        assertEquals(1, hidden.before)
        assertTrue(hidden.hasMore)
        val first = AgentConversationStore.loadMessageWindow(context, "paged", hidden.before)
        assertTrue(first.messages.isEmpty())
        assertEquals(0, first.before)
        assertFalse(first.hasMore)
    }

    @Test
    fun pageAvailabilityNotifiesObserversEvenWhenAnEmptyPageKeepsDisplayedStateEqual() = runBlocking {
        seed(3, hiddenBefore = 2)
        withApp { app, dispatcher, _ ->
            val displayed = app.homeState
            var notified = false
            val observer = SnapshotStateObserver { it() }
            observer.start()
            try {
                Snapshot.sendApplyNotifications()
                observer.observeReads(app, { _: AgentAppState -> notified = true }) {
                    assertTrue(app.canLoadEarlierMessages)
                }
                app.loadEarlierMessages()
                dispatcher.runUntil(pageJobs(app).getValue("paged"))
                Snapshot.sendApplyNotifications()

                assertSame(displayed, app.homeState)
                assertFalse(app.canLoadEarlierMessages)
                assertTrue("empty pages must still invalidate the paging availability reader", notified)
            } finally {
                observer.stop()
                observer.clear()
            }
        }
    }

    @Test
    fun cancelledOlderJobCannotRemoveTheReplacementJobRegistration() = runBlocking {
        seed(3)
        withApp { app, dispatcher, scope ->
            val storeLock = AgentConversationStore::class.java.getDeclaredField("saveMutex")
                .apply { isAccessible = true }.get(AgentConversationStore) as Mutex
            // Keep the real page operation pending until cancellation, regardless of IO speed.
            storeLock.lock()
            try {
                app.loadEarlierMessages()
                val old = pageJobs(app).getValue("paged")
                dispatcher.runNext()
                assertFalse(old.isCompleted)
                app.cancelConversationLoading()
                val replacement = Job(scope.coroutineContext[Job])
                pageJobs(app)["paged"] = replacement
                dispatcher.runUntil(old)

                assertSame(replacement, pageJobs(app)["paged"])
                assertTrue(replacement.isActive)
                assertEquals(listOf("message-2"), app.homeState.messages.map { it.id })
            } finally {
                storeLock.unlock()
            }
        }
    }

    @Test
    fun cancelPreservesDisplayedWindowAndRetryContinuesWithoutReplacingItsTail() = runBlocking {
        seed(3)
        withApp { app, dispatcher, _ ->
            val displayed = app.homeState.messages.single()
            val window = windows(app).getValue("paged")
            app.loadEarlierMessages()
            val cancelled = pageJobs(app).getValue("paged")
            app.cancelConversationLoading()
            assertSame(window, windows(app)["paged"])
            assertSame(displayed, app.homeState.messages.single())
            assertTrue(app.canLoadEarlierMessages)

            app.loadEarlierMessages()
            val resumed = pageJobs(app).getValue("paged")
            assertNotSame(cancelled, resumed)
            dispatcher.runUntil(resumed)
            assertEquals(listOf("message-0", "message-1", "message-2"), app.homeState.messages.map { it.id })
            assertSame(displayed, app.homeState.messages.last())
            assertFalse(app.canLoadEarlierMessages)
            assertFalse(pageJobs(app).containsKey("paged"))
        }
    }

    @Test
    fun resumeRetriesTheFirstTailWhenItsInitialLoadWasCancelled() = runBlocking {
        seed(3)
        withApp(hasWindow = false) { app, dispatcher, _ ->
            app.resumeConversationIndexRepair()
            val cancelled = pageJobs(app).getValue("paged")
            app.cancelConversationLoading()
            assertTrue(windows(app).isEmpty())
            app.resumeConversationIndexRepair()
            val resumed = pageJobs(app).getValue("paged")
            assertNotSame(cancelled, resumed)
            dispatcher.runUntil(resumed)

            assertEquals(listOf("message-0", "message-1", "message-2"), app.homeState.messages.map { it.id })
            assertFalse(pageJobs(app).containsKey("paged"))
            assertFalse(app.canLoadEarlierMessages)
        }
    }

    @Test
    fun failedPageKeepsWindowAndLeavesTheScopeAndCursorReadyForRetry() = runBlocking {
        seed(3)
        withApp { app, dispatcher, scope ->
            val displayed = app.homeState.messages.single()
            val window = windows(app).getValue("paged")
            val sql = EtaDatabase.get(context).openHelper.writableDatabase
            sql.execSQL("ALTER TABLE conversation_messages RENAME TO paging_test_unavailable")
            try {
                app.loadEarlierMessages()
                val failed = pageJobs(app).getValue("paged")
                dispatcher.runUntil(failed)
                assertFalse(failed.isCancelled)
                assertTrue(scope.coroutineContext[Job]!!.isActive)
                assertFalse(pageJobs(app).containsKey("paged"))
                assertSame(window, windows(app)["paged"])
                assertSame(displayed, app.homeState.messages.single())
            } finally {
                sql.execSQL("ALTER TABLE paging_test_unavailable RENAME TO conversation_messages")
            }
            app.loadEarlierMessages()
            dispatcher.runUntil(pageJobs(app).getValue("paged"))
            assertEquals(listOf("message-0", "message-1", "message-2"), app.homeState.messages.map { it.id })
            assertSame(displayed, app.homeState.messages.last())
        }
    }

    private suspend fun seed(count: Int, sparse: Boolean = false, hiddenBefore: Int = 0) {
        EtaDatabase.get(context).conversationDao().replaceAll(
            conversations = listOf(ConversationEntity("paged", "Paging", false, createdAt = 1L, updatedAt = 1L)),
            messages = List(count) { index ->
                ConversationMessageEntity(
                    id = "message-$index", conversationId = "paged",
                    sortIndex = if (sparse) index * 3 + 7 else index,
                    type = if (index < hiddenBefore) "future_message_type" else "user", content = "body-$index",
                )
            },
            state = ConversationStateEntity(selectedConversationId = "paged"),
        )
    }

    private suspend fun withApp(
        hasWindow: Boolean = true,
        block: suspend (AgentAppState, PagingDispatcher, CoroutineScope) -> Unit,
    ) {
        val dispatcher = PagingDispatcher()
        val parent = Job()
        val scope = CoroutineScope(parent + dispatcher)
        val displayed: List<AgentChatMessageUi> = if (hasWindow) {
            listOf(UserMessageUi("message-2", "already displayed content"))
        } else emptyList()
        val snapshot = AgentConversationStore.Snapshot(
            selectedConversationId = "paged",
            conversationsById = mapOf("paged" to AgentChatHomeUiState(
                messages = displayed, input = "", isStreaming = false, thinkingEnabled = false,
            )),
            titles = mapOf("paged" to "Paging"), updatedAt = mapOf("paged" to 1L),
            partiallyLoadedConversationIds = setOf("paged"),
            messageWindows = if (hasWindow) mapOf("paged" to AgentConversationStore.MessageWindow(displayed, 2, true))
                else emptyMap(),
        )
        try {
            block(AgentAppState(context, scope, initialConversations = snapshot, observeRuntimeOnStart = false),
                dispatcher, scope)
        } finally {
            scope.cancel()
            dispatcher.runUntil(parent)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun pageJobs(app: AgentAppState): MutableMap<String, Job> =
        AgentAppState::class.java.getDeclaredField("pageLoadJobs").apply { isAccessible = true }
            .get(app) as MutableMap<String, Job>

    @Suppress("UNCHECKED_CAST")
    private fun windows(app: AgentAppState): Map<String, AgentConversationStore.MessageWindow> =
        AgentAppState::class.java.getDeclaredField("messageWindows").apply { isAccessible = true }
            .get(app) as Map<String, AgentConversationStore.MessageWindow>

    /** Drives the real page coroutine while leaving IO work on its production dispatcher. */
    private class PagingDispatcher : CoroutineDispatcher() {
        private val queue = Channel<Runnable>(Channel.UNLIMITED)

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            check(queue.trySend(block).isSuccess)
        }

        /**
         * AgentAppState 初始化会按生产路径把部分工作投到 [kotlinx.coroutines.Dispatchers.Main]
         * （Robolectric 里即主 Looper）。这个测试只驱动自己的队列，若不同时排空主 Looper，
         * 那些 Main 任务永远不执行、父 Job 永不完成，runUntil 就会假超时。
         */
        private fun drainMainLooper() {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        }

        suspend fun runNext() = withTimeout(5_000) {
            while (true) {
                drainMainLooper()
                val next = kotlinx.coroutines.withTimeoutOrNull(50) { queue.receive() }
                if (next != null) {
                    next.run()
                    return@withTimeout
                }
            }
        }

        suspend fun runUntil(job: Job) = withTimeout(5_000) {
            while (!job.isCompleted) {
                drainMainLooper()
                val next = kotlinx.coroutines.withTimeoutOrNull(50) { queue.receive() }
                next?.run()
            }
        }
    }
}
