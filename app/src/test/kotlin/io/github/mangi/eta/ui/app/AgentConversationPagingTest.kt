package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.session.ConversationWindow
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentConversationPagingTest {
    @Test
    fun prependDropsRepeatedIdsAndKeepsAlreadyDisplayedInstancesAndContent() {
        val older = UserMessageUi(id = "older", content = "older content")
        val displayed = AgentMessageUi(id = "answer", content = "live answer", isStreaming = true)
        val latest = UserMessageUi(id = "latest", content = "latest content")
        val current = listOf(displayed, latest)
        val merged = AgentConversationPageReducer.prepend(
            listOf(older, older.copy(content = "duplicate"), displayed.copy(content = "stale answer")),
            current,
        )

        assertEquals(listOf("older", "answer", "latest"), merged.map { it.id })
        assertSame(older, merged[0])
        assertSame(displayed, merged[1])
        assertSame(latest, merged[2])
        assertEquals("live answer", (merged[1] as AgentMessageUi).content)
        assertSame(current, AgentConversationPageReducer.prepend(emptyList(), current))
    }

    @Test
    fun repeatedPrependReachesTheBeginningBeyondSixThousandMessagesWithoutReplacingTail() {
        val all = List(6_213) { UserMessageUi(id = "message-$it", content = "body-$it") }
        var before = ConversationWindow.tailStart(all.size)
        var current: List<AgentChatMessageUi> = all.drop(before)
        val originalTail = current
        while (before > 0) {
            val next = maxOf(0, before - ConversationWindow.DEFAULT_PAGE_SIZE)
            current = AgentConversationPageReducer.prepend(all.subList(next, before), current)
            assertTrue(next < before)
            before = next
        }

        assertEquals(all.map { it.id }, current.map { it.id })
        assertEquals(all.size, current.map { it.id }.distinct().size)
        originalTail.forEachIndexed { index, message ->
            assertSame(message, current[current.size - originalTail.size + index])
        }
    }

    @Test
    fun repairStartsAtMostTwoDistinctConversationsBeforeTheBatchFinishes() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val visited = mutableListOf<String>()
        var active = 0
        var peak = 0
        val job = launch {
            AgentConversationRepair.run(listOf("a", "b", "a", "c", "d", "e")) { id ->
                visited += id
                active++
                peak = maxOf(peak, active)
                if (active == 2) entered.complete(Unit)
                try {
                    release.await()
                } finally {
                    active--
                }
            }
        }
        try {
            withTimeout(5_000) { entered.await() }
            assertEquals(listOf("a", "b"), visited)
            assertEquals(2, peak)
            release.complete(Unit)
            withTimeout(5_000) { job.join() }
            assertEquals(listOf("a", "b", "c", "d", "e"), visited)
            assertTrue(peak <= 2)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun cancellingRepairWaitsForChildrenAndNeverStartsTheNextBatch() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val visited = mutableListOf<String>()
        val finished = mutableListOf<String>()
        val job = launch {
            AgentConversationRepair.run(listOf("a", "b", "c", "d")) { id ->
                visited += id
                if (visited.size == 2) entered.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    finished += id
                }
            }
        }
        try {
            withTimeout(5_000) { entered.await() }
            withTimeout(5_000) { job.cancelAndJoin() }
            assertEquals(listOf("a", "b"), visited)
            assertEquals(setOf("a", "b"), finished.toSet())

            val resumed = mutableListOf<String>()
            AgentConversationRepair.run(listOf("c", "d")) { resumed += it }
            assertEquals(listOf("c", "d"), resumed)
        } finally {
            job.cancelAndJoin()
        }
    }
}
