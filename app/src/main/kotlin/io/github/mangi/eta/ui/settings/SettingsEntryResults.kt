package io.github.mangi.eta.ui.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.ui.SettingsSection
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaPreferenceGroup

/** The browser and its inline detail retain independent list states at the call site. */
internal class SettingsBrowserState(
    query: String = "",
    category: String? = null,
    focusedSettingId: String? = null,
) {
    var query by mutableStateOf(query)
    var category by mutableStateOf(category)
    var focusedSettingId by mutableStateOf(focusedSettingId)

    fun openInline(destination: SettingsDestination): Boolean {
        val id = destination.settingId ?: return false
        if (SETTINGS_SEARCH_INDEX.none { it.id == id && it.destination == destination }) return false
        focusedSettingId = id
        return true
    }

    fun backToResults(): Boolean {
        if (focusedSettingId == null) return false
        focusedSettingId = null
        return true
    }

    val focusedSection: SettingsSection?
        get() = SETTINGS_SEARCH_INDEX.firstOrNull { it.id == focusedSettingId }?.section

    companion object {
        val Saver = listSaver<SettingsBrowserState, String>(
            save = { listOf(it.query, it.category.orEmpty(), it.focusedSettingId.orEmpty()) },
            restore = { SettingsBrowserState(it[0], it[1].ifEmpty { null }, it[2].ifEmpty { null }) },
        )
    }
}

@Composable
internal fun rememberSettingsBrowserState(): SettingsBrowserState =
    rememberSaveable(saver = SettingsBrowserState.Saver) { SettingsBrowserState() }

internal fun LazyListScope.settingsSearchResults(
    results: List<SettingsSearchEntry>,
    onNavigate: (SettingsDestination) -> Unit,
) {
    items(results, key = { "settings_result:${it.id}" }) { entry ->
        SettingsSearchResultRow(entry, onNavigate)
    }
}

/** A real preference action with its complete breadcrumb available to the accessibility tree. */
@Composable
internal fun SettingsSearchResultRow(
    entry: SettingsSearchEntry,
    onNavigate: (SettingsDestination) -> Unit,
) {
    val resources = LocalResources.current
    EtaPreferenceGroup {
        EtaArrowPreference(
            title = entry.displayName ?: stringResource(entry.title),
            summary = settingsSearchPath(entry, resources::getString),
            modifier = Modifier.testTag("settings_result:${entry.id}"),
            onClick = { onNavigate(entry.destination) },
        )
    }
}

/** Scrolls a native preference into view without invoking its switch, launcher or dialog action. */
@Composable
internal fun SettingsInlineTarget(
    id: String,
    focusedSettingId: String?,
    content: @Composable () -> Unit,
) {
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    var positioned by rememberSaveable(id, focusedSettingId) { mutableStateOf(false) }
    LaunchedEffect(focusedSettingId, placed) {
        if (focusedSettingId == id && placed && !positioned) {
            requester.bringIntoView()
            positioned = true
        }
    }
    Column(
        Modifier.bringIntoViewRequester(requester)
            .onGloballyPositioned { placed = true }
            .testTag("settings_entry:$id"),
    ) {
        content()
    }
}
