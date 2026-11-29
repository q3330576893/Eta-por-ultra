package io.github.mangi.eta.ui.screens.memory

import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.memory.AgentMemoryContextBuilder
import io.github.mangi.eta.data.repository.AgentMemorySnapshot

/** Exactly the runtime builder, using the displayed saved revision rather than another disk read. */
internal object MemoryInjectionPreview {
    fun build(savedContent: String, enabled: Boolean, contextWindow: Int?): AgentMemoryContext {
        if (!enabled) return AgentMemoryContext.DISABLED
        return AgentMemoryContextBuilder.build(
            AgentMemorySnapshot(
                content = savedContent,
                revision = "ui-saved-preview",
                byteSize = savedContent.toByteArray(Charsets.UTF_8).size,
                lineCount = savedContent.lines().size,
            ),
            contextWindow,
        )
    }
}
