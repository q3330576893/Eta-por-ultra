package io.github.mangi.eta.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Root-owned transient handoff; destinations contain identities, never credentials or a retry. */
internal class SettingsNavigationState(pending: SettingsDestination? = null) {
    var pending by mutableStateOf(pending)
        private set

    fun request(destination: SettingsDestination) {
        pending = destination
    }

    fun destinationFor(route: AppRoute): SettingsDestination? = pending?.takeIf { it.route == route }

    fun consume(destination: SettingsDestination) {
        if (pending == destination) pending = null
    }

    fun clear() {
        pending = null
    }

    companion object {
        val Saver = Saver<SettingsNavigationState, String>(
            save = { state -> state.pending?.let { Json.encodeToString(it) }.orEmpty() },
            restore = { saved ->
                SettingsNavigationState(saved.takeIf(String::isNotEmpty)?.let {
                    runCatching { Json.decodeFromString<SettingsDestination>(it) }.getOrNull()
                })
            },
        )
    }
}

/** Route-local consumption seam for screens owned outside the settings batch (notably MCP). */
internal data class SettingsDestinationRequest(
    val destination: SettingsDestination,
    val onConsumed: () -> Unit,
)

internal val LocalSettingsDestinationRequest = staticCompositionLocalOf<SettingsDestinationRequest?> { null }
