package io.github.mangi.eta.ui.app

import io.github.mangi.eta.ui.model.AgentChatMessageUi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Bounded batches, no detached jobs. Cancelled transactions roll back and are rediscovered on resume. */
internal object AgentConversationRepair {
    suspend fun run(ids: List<String>, repair: suspend (String) -> Unit) {
        ids.distinct().chunked(2).forEach { batch ->
            currentCoroutineContext().ensureActive()
            coroutineScope { batch.map { id -> async { repair(id) } }.awaitAll() }
        }
    }
}

internal object AgentConversationPageReducer {
    fun prepend(older: List<AgentChatMessageUi>, current: List<AgentChatMessageUi>): List<AgentChatMessageUi> {
        if (older.isEmpty()) return current
        val ids = current.mapTo(hashSetOf()) { it.id }
        return older.filter { ids.add(it.id) } + current
    }
}
