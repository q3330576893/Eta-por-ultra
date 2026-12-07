package io.github.mangi.eta.ui.markdown

import kotlinx.coroutines.CancellationException

internal data class ExternalAppLinkTarget(val packageName: String, val label: String)
internal data class ExternalAppLinkTargets(val apps: List<ExternalAppLinkTarget>, val preferredPackage: String?)

internal interface ExternalAppLinkGateway {
    fun resolve(link: ExternalAppLink): ExternalAppLinkTargets
    fun open(link: ExternalAppLink, target: ExternalAppLinkTarget): Boolean
}

internal fun interface ExternalAppLinkMemoryStore {
    suspend fun update(transform: (ExternalAppLinkMemory) -> ExternalAppLinkMemory)
}

internal sealed interface ExternalAppLinkResult {
    data class Confirm(val link: ExternalAppLink, val targets: List<ExternalAppLinkTarget>) : ExternalAppLinkResult
    data class Opened(val memorySaved: Boolean = true) : ExternalAppLinkResult
    data object NoHandler : ExternalAppLinkResult
    data object Failed : ExternalAppLinkResult
    data object Invalid : ExternalAppLinkResult
}

/** Called only by a click or a confirmation callback, never by composition or parsing. */
internal class ExternalAppLinkController(
    private val gateway: ExternalAppLinkGateway,
    private val store: ExternalAppLinkMemoryStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun clicked(raw: String): ExternalAppLinkResult {
        val link = ExternalAppLink.parse(raw) ?: return ExternalAppLinkResult.Invalid
        val targets = gateway.resolve(link)
        if (targets.apps.isEmpty()) return ExternalAppLinkResult.NoHandler
        val preferred = targets.apps.singleOrNull()
            ?: targets.apps.firstOrNull { it.packageName == targets.preferredPackage }
        val now = clock()
        var remembered: ExternalAppLinkTarget? = null
        try {
            store.update { previous ->
                val memory = previous.at(now)
                val granted = targets.apps.filter { memory.remembers(link.scope(it.packageName), now) }
                remembered = when {
                    // A remembered target only wins while it is still the system default.
                    preferred != null && granted.any { it.packageName == preferred.packageName } -> preferred
                    // Without a default handler, honour memory only when it is unambiguous.
                    preferred == null && granted.size == 1 -> granted.single()
                    else -> null
                }
                // Nothing remembered and nothing expired: skip the write entirely.
                if (previous.grants.isEmpty() && memory.grants.isEmpty()) previous else memory
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // An unreadable store always falls back to explicit confirmation.
        }
        remembered?.let { return launch(link, it, null) }
        // Preselect the system default so confirming does not silently switch handlers.
        val ordered = preferred?.let { first ->
            listOf(first) + targets.apps.filterNot { it.packageName == first.packageName }
        } ?: targets.apps
        return ExternalAppLinkResult.Confirm(link, ordered)
    }

    suspend fun confirmed(
        link: ExternalAppLink,
        target: ExternalAppLinkTarget,
        choice: ExternalAppLinkChoice,
    ): ExternalAppLinkResult {
        // Re-resolve rather than trusting the stale contents of an open dialog.
        val current = gateway.resolve(link).apps.firstOrNull { it.packageName == target.packageName }
            ?: return ExternalAppLinkResult.NoHandler
        return launch(link, current, choice)
    }

    suspend fun clear() = store.update { ExternalAppLinkMemory() }

    private suspend fun launch(
        link: ExternalAppLink,
        target: ExternalAppLinkTarget,
        choice: ExternalAppLinkChoice?,
    ): ExternalAppLinkResult {
        val scope = link.scope(target.packageName)
        if (!gateway.open(link, target)) {
            try {
                store.update { it.forget(scope) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { /* Failure does not create a new grant. */ }
            return ExternalAppLinkResult.Failed
        }
        if (choice == null) return ExternalAppLinkResult.Opened()
        return try {
            store.update { it.remember(scope, choice, clock()) }
            ExternalAppLinkResult.Opened()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ExternalAppLinkResult.Opened(memorySaved = false)
        }
    }
}
