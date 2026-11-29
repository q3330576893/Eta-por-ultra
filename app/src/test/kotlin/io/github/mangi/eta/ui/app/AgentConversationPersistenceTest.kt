package io.github.mangi.eta.ui.app

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import io.github.mangi.eta.agent.model.AgentConversationCodec
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS", application = android.app.Application::class)
class AgentConversationPersistenceTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        EtaDatabase.closeForTests()
        context.deleteDatabase("eta.db")
    }

    @Test
    fun appendingOnlyWritesTheChangedConversationAndNewMessages() = runBlocking {
        val persistence = AgentConversationPersistence()
        val initial = snapshot(mapOf("active" to state("active"), "dormant" to state("dormant")))
        persistence.save(context, initial)
        installAudit()
        val active = initial.conversationsById.getValue("active")
        val addition = AgentModelClient.ConversationMessage(role = "user", content = "继续")
        val next = initial.copy(
            conversationsById = initial.conversationsById + ("active" to active.copy(
                messages = active.messages + UserMessageUi("new-user", "继续"),
                history = active.history + addition, journal = active.journal + addition,
                appliedRuntimeRunIds = listOf("applied-run"),
            )), updatedAt = initial.updatedAt + ("active" to 9L),
        )

        persistence.save(context, next)

        assertEquals(0, events("conversations", "dormant"))
        assertEquals(0, events("conversation_context_checkpoints", "dormant"))
        assertEquals(0, events("conversation_messages", "active-user"))
        assertEquals(0, events("conversation_messages", "active-thinking"))
        assertEquals(0, events("conversation_messages", "dormant-thinking"))
        assertEquals(1, events("conversation_messages", "new-user"))
        val rows = EtaDatabase.get(context).conversationDao().conversationEntities().associateBy { it.id }
        assertEquals(1L, rows.getValue("active").createdAt)
        assertEquals(9L, rows.getValue("active").updatedAt)
        assertEquals(next.conversationsById.getValue("active").journal, AgentConversationCodec.decodeTranscript(
            EtaDatabase.get(context).conversationDao().contextCheckpoint("active")!!.journalJson))
    }

    @Test
    fun selectionAndDraftChangesDoNotRewriteStoredContent() = runBlocking {
        val persistence = AgentConversationPersistence()
        val initial = snapshot(mapOf("active" to state("active"), "other" to state("other")))
        persistence.save(context, initial)
        installAudit()
        val next = initial.copy(selectedConversationId = "other", conversationsById = initial.conversationsById +
            ("active" to initial.conversationsById.getValue("active").copy(input = "尚未发送的草稿")))

        persistence.save(context, next)

        assertEquals(0, allEvents())
        assertEquals("other", EtaDatabase.get(context).conversationDao().state()?.selectedConversationId)
    }

    @Test
    fun contextCompressionDoesNotRewriteTheUnchangedJournalOrMessages() = runBlocking {
        val persistence = AgentConversationPersistence()
        val initial = snapshot(mapOf("active" to state("active")))
        persistence.save(context, initial)
        installAudit()
        val next = initial.copy(conversationsById = mapOf("active" to initial.conversationsById.getValue("active").copy(
            history = listOf(AgentModelClient.ConversationMessage(role = "assistant", content = "摘要", contextSummary = true)),
        )))

        persistence.save(context, next)

        assertEquals(0, chunkEvents("active", "journal"))
        assertEquals(0, events("conversation_messages", "active-thinking"))
        val restored = EtaDatabase.get(context).conversationDao().contextCheckpoint("active")!!
        assertEquals(initial.conversationsById.getValue("active").journal, AgentConversationCodec.decodeTranscript(restored.journalJson))
        assertEquals("摘要", AgentConversationCodec.decodeTranscript(restored.historyJson).single().content)
    }

    @Test
    fun aFailedTransactionRollsBackAndTheSameWriterCanRetry() = runBlocking {
        val persistence = AgentConversationPersistence()
        val initial = snapshot(mapOf("active" to state("active")))
        persistence.save(context, initial)
        val sql = EtaDatabase.get(context).openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_test_message BEFORE INSERT ON conversation_messages " +
            "WHEN NEW.id = 'rejected-user' BEGIN SELECT RAISE(ABORT, 'test failure'); END")
        val next = initial.copy(conversationsById = mapOf("active" to initial.conversationsById.getValue("active").copy(
            messages = initial.conversationsById.getValue("active").messages + UserMessageUi("rejected-user", "新消息"),
            history = listOf(AgentModelClient.ConversationMessage(role = "user", content = "新历史")),
            appliedRuntimeRunIds = listOf("new-run"),
        )), titles = mapOf("active" to "新标题"), updatedAt = mapOf("active" to 10L))
        var failed = false
        try { persistence.save(context, next) } catch (_: Exception) { failed = true }
        assertTrue(failed)
        val dao = EtaDatabase.get(context).conversationDao()
        assertEquals("active", dao.conversations().single().title)
        assertEquals(initial.conversationsById.getValue("active").history,
            AgentConversationCodec.decodeTranscript(dao.contextCheckpoint("active")!!.historyJson))
        assertEquals("[]", dao.conversations().single().appliedRuntimeRunIdsJson)
        sql.execSQL("DROP TRIGGER reject_test_message")

        persistence.save(context, next)

        assertEquals("新标题", dao.conversations().single().title)
        assertEquals(3, dao.messageCount("active"))
        assertEquals(next.conversationsById.getValue("active").history,
            AgentConversationCodec.decodeTranscript(dao.contextCheckpoint("active")!!.historyJson))
        assertEquals("[\"new-run\"]", dao.conversations().single().appliedRuntimeRunIdsJson)
    }

    @Test
    fun deletingAConversationCleansItsChunksAndPreservesOthers() = runBlocking {
        val persistence = AgentConversationPersistence()
        val initial = snapshot(mapOf("active" to state("active"), "deleted" to state("deleted")))
        persistence.save(context, initial)
        installAudit()

        persistence.save(context, initial.copy(conversationsById = initial.conversationsById - "deleted"))

        val dao = EtaDatabase.get(context).conversationDao()
        assertEquals(listOf("active"), dao.conversations().map { it.id })
        assertEquals(0, events("conversation_messages", "active-thinking"))
        val count = EtaDatabase.get(context).openHelper.readableDatabase.query(
            "SELECT COUNT(*) FROM agent_text_chunks WHERE owner_id IN ('deleted', 'deleted-thinking')",
        ).use { it.moveToFirst(); it.getInt(0) }
        assertEquals(0, count)
    }

    @Test
    fun restartAfterSavingAroundAStreamingPlaceholderKeepsEveryMessage() = runBlocking {
        // 空白流式占位不入库，运行中途保存会在 sort_index 中留下空洞；重启后列表被压紧。
        val running = state("active").copy(messages = listOf(
            UserMessageUi("user", "请求"),
            AgentMessageUi(id = "assistant-run", content = "", isStreaming = true, renderMarkdown = false),
            ThinkingMessageUi("thinking", "思考", false),
            ThinkingMessageUi("later", "继续思考", false),
        ))
        AgentConversationPersistence().save(context, snapshot(mapOf("active" to running)))

        val loaded = AgentConversationStore.load(context)
        assertEquals(setOf("active"), loaded.unalignedConversationIds)
        assertTrue("active" in loaded.partiallyLoadedConversationIds)
        val persistence = AgentConversationPersistence(loaded)
        val hydrated = hydrate(loaded, persistence)
        val restored = hydrated.conversationsById.getValue("active")
        persistence.save(context, hydrated.copy(conversationsById = mapOf("active" to
            restored.copy(messages = restored.messages + AgentMessageUi(id = "answer", content = "最终回答")))))

        val reloaded = AgentConversationStore.load(context)
        assertEquals(listOf("user", "thinking", "later", "answer"),
            reloaded.conversationsById.getValue("active").messages.map { it.id })
        assertTrue(reloaded.unalignedConversationIds.isEmpty())
    }

    @Test
    fun queuedPlaceholderCannotClearARepairAndTheNextAppendRemainsIncremental() = runBlocking {
        val startup = sparseStartup()
        val writer = AgentConversationPersistence(startup)
        val queued = writer.prepare(startup)
        val hydrated = hydrate(startup, writer)
        val full = hydrated.conversationsById.getValue("active")

        writer.save(context, queued)
        assertEquals(listOf(0, 2, 3), messageIndexes())
        // Repeated clean hydration must not discard a repair that has not committed.
        writer.markLoaded("active", full, "active", 1L, requiresRewrite = false)
        val next = hydrated.copy(conversationsById = mapOf("active" to full.copy(
            messages = full.messages + AgentMessageUi("answer", "最终回答"),
        )))
        writer.save(context, next)
        assertEquals(listOf("user", "thinking", "later", "answer"), messageIds())
        assertEquals(listOf(0, 1, 2, 3), messageIndexes())
        installAudit()
        val appended = next.conversationsById.getValue("active").let { chat ->
            next.copy(conversationsById = mapOf("active" to chat.copy(
                messages = chat.messages + UserMessageUi("follow-up", "继续"),
            )))
        }
        writer.save(context, appended)
        assertEquals(0, events("conversation_messages", "later"))
        assertEquals(0, events("conversation_messages", "answer"))
        assertEquals(1, events("conversation_messages", "follow-up"))
    }

    @Test
    fun queuedFullSnapshotDoesNotAcknowledgeANewerHydration() = runBlocking {
        val startup = sparseStartup()
        val writer = AgentConversationPersistence(startup)
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        assertTrue(loaded.requiresRewrite)
        val full = startup.copy(
            conversationsById = mapOf("active" to loaded.state),
            partiallyLoadedConversationIds = emptySet(), messageWindows = emptyMap(),
        )
        val queued = writer.prepare(full)
        writer.markLoaded("active", loaded.state, "active", 1L, requiresRewrite = true)
        writer.save(context, queued)
        // The queue predates this repair, so it must not rewrite or acknowledge it.
        assertEquals(listOf(0, 2, 3), messageIndexes())
        writer.save(context, full)
        assertEquals(listOf(0, 1, 2), messageIndexes())
        assertEquals(listOf("user", "thinking", "later"), messageIds())
    }

    @Test
    fun failedHydrationRepairRetainsItsRewriteForTheSameWriterRetry() = runBlocking {
        val startup = sparseStartup()
        val writer = AgentConversationPersistence(startup)
        val hydrated = hydrate(startup, writer)
        val full = hydrated.conversationsById.getValue("active")
        val next = hydrated.copy(conversationsById = mapOf("active" to full.copy(
            messages = full.messages + AgentMessageUi("answer", "最终回答"),
        )))
        val sql = EtaDatabase.get(context).openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER reject_repair BEFORE INSERT ON conversation_messages " +
            "WHEN NEW.id = 'answer' BEGIN SELECT RAISE(ABORT, 'repair failure'); END")
        var failed = false
        try { writer.save(context, next) } catch (_: Exception) { failed = true }
        assertTrue(failed)
        assertEquals(listOf(0, 2, 3), messageIndexes())
        writer.markLoaded("active", full, "active", 1L, requiresRewrite = false)
        sql.execSQL("DROP TRIGGER reject_repair")
        writer.save(context, next)
        EtaDatabase.closeForTests()
        assertEquals(listOf("user", "thinking", "later", "answer"), messageIds())
        assertEquals(listOf(0, 1, 2, 3), messageIndexes())
        assertEquals(full.history, AgentConversationCodec.decodeTranscript(
            EtaDatabase.get(context).conversationDao().contextCheckpoint("active")!!.historyJson))
    }

    @Test
    fun hydrationDuringAnOlderTransactionRemainsDirtyUntilItsOwnCommit() = runBlocking {
        val startup = sparseStartup()
        val writer = AgentConversationPersistence(startup)
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        val full = startup.copy(conversationsById = mapOf("active" to loaded.state),
            partiallyLoadedConversationIds = emptySet(), messageWindows = emptyMap())
        val prepared = writer.prepare(full)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch(Dispatchers.IO) {
            EtaDatabase.get(context).withTransaction {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        // UNDISPATCHED captures the old baseline before the real IO transaction suspends.
        val saving = launch(start = CoroutineStart.UNDISPATCHED) { writer.save(context, prepared) }
        try {
            writer.markLoaded("active", loaded.state, "active", 1L, requiresRewrite = true)
        } finally {
            release.complete(Unit)
        }
        holder.join()
        saving.join()
        installAudit()
        writer.save(context, full)
        assertTrue("new hydration must still rewrite after the older commit",
            events("conversation_messages", "later") > 0)
        assertEquals(listOf(0, 1, 2), messageIndexes())
    }

    @Test
    fun lateDuplicateHydrationCannotReplaceTheFirstHydrationAppend() = runBlocking {
        val startup = sparseStartup()
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        val scope = CoroutineScope(SupervisorJob().apply { cancel() } + Dispatchers.Main)
        try {
            val app = AgentAppState(context, scope, initialConversations = startup)
            val writerField = AgentAppState::class.java.getDeclaredField("conversationPersistence").apply { isAccessible = true }
            val writer = writerField.get(app) as AgentConversationPersistence
            val apply = AgentAppState::class.java.getDeclaredMethod("applyLoadedConversation",
                String::class.java, AgentChatHomeUiState::class.java, String::class.java,
                java.lang.Boolean.TYPE, AgentConversationPersistence::class.java).apply { isAccessible = true }
            apply.invoke(app, "active", loaded.state, "", loaded.requiresRewrite, writer)
            val conversations = AgentAppState::class.java.getDeclaredField("conversationsById").apply { isAccessible = true }
            val next = loaded.state.copy(messages = loaded.state.messages + AgentMessageUi("answer", "最终回答"))
            conversations.set(app, mapOf("active" to next))
            apply.invoke(app, "active", loaded.state, "", loaded.requiresRewrite, writer)
            @Suppress("UNCHECKED_CAST")
            val actual = conversations.get(app) as Map<String, AgentChatHomeUiState>
            assertEquals(listOf("user", "thinking", "later", "answer"), actual.getValue("active").messages.map { it.id })
        } finally { scope.cancel() }
    }

    @Test
    fun cleanHydrationDoesNotAcknowledgeQueuedRenameOrEffortBeforeCommit() = runBlocking {
        val startup = cleanStartup()
        val writer = AgentConversationPersistence(startup)
        val pending = startup.copy(
            titles = mapOf("active" to "New"), updatedAt = mapOf("active" to 7L),
            conversationsById = mapOf("active" to startup.conversationsById.getValue("active").copy(
                reasoningEffort = ReasoningEffort.HIGH, modelId = "new-model")),
        )
        val queued = writer.prepare(pending)
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        assertTrue(!loaded.requiresRewrite)
        val merged = loaded.state.copy(reasoningEffort = ReasoningEffort.HIGH, modelId = "new-model")
        writer.markLoaded("active", merged, "New", 7L, requiresRewrite = false)
        val full = pending.copy(conversationsById = mapOf("active" to merged),
            partiallyLoadedConversationIds = emptySet(), messageWindows = emptyMap())
        installAudit()

        writer.save(context, queued)
        writer.save(context, full)
        EtaDatabase.closeForTests()
        assertMetadata("New", ReasoningEffort.HIGH, "new-model", 7L)
        assertEquals(0, events("conversation_messages", "active-user"))
        assertEquals(0, events("conversation_messages", "active-thinking"))
        assertEquals(0, events("conversation_context_checkpoints", "active"))
        assertEquals(0, chunkEvents("active", "history"))
        writer.save(context, full.copy(conversationsById = mapOf("active" to merged.copy(
            messages = merged.messages + UserMessageUi("after-clean", "继续")))))
        assertEquals(1, events("conversation_messages", "after-clean"))
        assertEquals(0, events("conversation_messages", "active-thinking"))
    }

    @Test
    fun supersededMetadataCommitCannotMaskTheLatestRevertedValues() = runBlocking {
        val startup = cleanStartup()
        val writer = AgentConversationPersistence(startup)
        val intermediate = startup.copy(
            titles = mapOf("active" to "Intermediate"), updatedAt = mapOf("active" to 2L),
            conversationsById = mapOf("active" to startup.conversationsById.getValue("active").copy(
                reasoningEffort = ReasoningEffort.HIGH, modelId = "intermediate-model")),
        )
        val queued = writer.prepare(intermediate)
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        assertTrue(!loaded.requiresRewrite)
        writer.markLoaded("active", loaded.state, "active", 1L, requiresRewrite = false)
        val reverted = startup.copy(conversationsById = mapOf("active" to loaded.state),
            partiallyLoadedConversationIds = emptySet(), messageWindows = emptyMap())
        installAudit()

        writer.save(context, queued)
        assertMetadata("Intermediate", ReasoningEffort.HIGH, "intermediate-model", 2L)
        writer.save(context, reverted)
        EtaDatabase.closeForTests()
        assertMetadata("active", ReasoningEffort.LOW, "old-model", 1L)
        assertEquals(0, events("conversation_messages", "active-thinking"))
        assertEquals(0, events("conversation_context_checkpoints", "active"))
    }

    @Test
    fun cleanHydrationDuringAnOlderTransactionRetainsActualMetadataBaseline() = runBlocking {
        val startup = cleanStartup()
        val writer = AgentConversationPersistence(startup)
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        assertTrue(!loaded.requiresRewrite)
        val queued = writer.prepare(startup.copy(
            titles = mapOf("active" to "Intermediate"), updatedAt = mapOf("active" to 2L),
            conversationsById = mapOf("active" to startup.conversationsById.getValue("active").copy(
                reasoningEffort = ReasoningEffort.HIGH, modelId = "intermediate-model")),
        ))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val holder = launch(Dispatchers.IO) {
            EtaDatabase.get(context).withTransaction {
                entered.complete(Unit)
                release.await()
            }
        }
        entered.await()
        val saving = launch(start = CoroutineStart.UNDISPATCHED) { writer.save(context, queued) }
        try {
            writer.markLoaded("active", loaded.state, "active", 1L, requiresRewrite = false)
        } finally {
            release.complete(Unit)
        }
        holder.join()
        saving.join()
        assertMetadata("Intermediate", ReasoningEffort.HIGH, "intermediate-model", 2L)
        installAudit()
        writer.save(context, startup.copy(conversationsById = mapOf("active" to loaded.state),
            partiallyLoadedConversationIds = emptySet(), messageWindows = emptyMap()))
        assertMetadata("active", ReasoningEffort.LOW, "old-model", 1L)
        assertEquals(0, events("conversation_messages", "active-thinking"))
        assertEquals(0, events("conversation_context_checkpoints", "active"))
    }

    private suspend fun cleanStartup(): AgentConversationStore.Snapshot {
        val initial = state("active").copy(reasoningEffort = ReasoningEffort.LOW,
            thinkingEnabled = true, modelId = "old-model")
        AgentConversationPersistence().save(context, snapshot(mapOf("active" to initial)))
        return AgentConversationStore.load(context).also {
            assertTrue(it.unalignedConversationIds.isEmpty())
            assertEquals(setOf("active"), it.partiallyLoadedConversationIds)
        }
    }

    private suspend fun assertMetadata(title: String, effort: ReasoningEffort, modelId: String, updatedAt: Long) {
        val row = EtaDatabase.get(context).conversationDao().conversationEntities().single()
        assertEquals(title, row.title)
        assertEquals(effort.wireValue, row.reasoningEffort)
        assertEquals(modelId, row.modelId)
        assertEquals(updatedAt, row.updatedAt)
    }

    private suspend fun sparseStartup(): AgentConversationStore.Snapshot {
        val running = state("active").copy(messages = listOf(
            UserMessageUi("user", "请求"),
            AgentMessageUi("streaming", "", isStreaming = true),
            ThinkingMessageUi("thinking", "思考", false),
            ThinkingMessageUi("later", "继续思考", false),
        ))
        AgentConversationPersistence().save(context, snapshot(mapOf("active" to running)))
        return AgentConversationStore.load(context).also {
            assertEquals(setOf("active"), it.unalignedConversationIds)
            assertEquals(setOf("active"), it.partiallyLoadedConversationIds)
        }
    }

    private suspend fun hydrate(
        startup: AgentConversationStore.Snapshot,
        writer: AgentConversationPersistence,
    ): AgentConversationStore.Snapshot {
        val loaded = AgentConversationStore.loadConversationWithStatus(context, "active")!!
        assertTrue(loaded.requiresRewrite)
        writer.markLoaded("active", loaded.state, startup.titles.getValue("active"),
            startup.updatedAt.getValue("active"), requiresRewrite = loaded.requiresRewrite)
        return startup.copy(
            conversationsById = startup.conversationsById + ("active" to loaded.state),
            partiallyLoadedConversationIds = startup.partiallyLoadedConversationIds - "active",
            messageWindows = startup.messageWindows - "active",
        )
    }

    private fun messageIndexes(): List<Int> = EtaDatabase.get(context).openHelper.readableDatabase.query(
        "SELECT sort_index FROM conversation_messages WHERE conversation_id = 'active' ORDER BY sort_index",
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getInt(0)) } }

    private fun messageIds(): List<String> = EtaDatabase.get(context).openHelper.readableDatabase.query(
        "SELECT id FROM conversation_messages WHERE conversation_id = 'active' ORDER BY sort_index",
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun state(id: String): AgentChatHomeUiState {
        val history = listOf(AgentModelClient.ConversationMessage(role = "assistant", content = "历史".repeat(12_000)))
        return AgentChatHomeUiState(
            messages = listOf(UserMessageUi("$id-user", "请求"),
                ThinkingMessageUi("$id-thinking", "思考".repeat(12_000), false)),
            history = history, journal = history, input = "", isStreaming = false, thinkingEnabled = false,
        )
    }

    private fun snapshot(states: Map<String, AgentChatHomeUiState>) = AgentConversationStore.Snapshot(
        "active", states, states.keys.associateWith { it }, states.keys.associateWith { 1L },
    )

    private fun installAudit() {
        val sql = EtaDatabase.get(context).openHelper.writableDatabase
        sql.execSQL("CREATE TABLE mutation_log (table_name TEXT, owner_id TEXT, field TEXT)")
        for ((table, key) in mapOf("conversations" to "id", "conversation_messages" to "id", "conversation_context_checkpoints" to "conversation_id")) {
            for (operation in listOf("INSERT", "UPDATE", "DELETE")) {
                val row = if (operation == "DELETE") "OLD" else "NEW"
                sql.execSQL("CREATE TRIGGER audit_${table}_$operation AFTER $operation ON $table BEGIN " +
                    "INSERT INTO mutation_log VALUES ('$table', $row.$key, ''); END")
            }
        }
        for (operation in listOf("INSERT", "DELETE")) {
            val row = if (operation == "DELETE") "OLD" else "NEW"
            sql.execSQL("CREATE TRIGGER audit_chunks_$operation AFTER $operation ON agent_text_chunks BEGIN " +
                "INSERT INTO mutation_log VALUES ('agent_text_chunks', $row.owner_id, $row.field); END")
        }
    }

    private fun events(table: String, owner: String): Int =
        count("SELECT COUNT(*) FROM mutation_log WHERE table_name = ? AND owner_id = ?", arrayOf(table, owner))

    private fun chunkEvents(owner: String, field: String): Int =
        count("SELECT COUNT(*) FROM mutation_log WHERE table_name = 'agent_text_chunks' AND owner_id = ? AND field = ?", arrayOf(owner, field))

    private fun allEvents(): Int = count("SELECT COUNT(*) FROM mutation_log", emptyArray())

    private fun count(sql: String, args: Array<Any?>): Int = EtaDatabase.get(context).openHelper.readableDatabase
        .query(sql, args).use { it.moveToFirst(); it.getInt(0) }
}
