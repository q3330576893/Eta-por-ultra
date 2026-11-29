package io.github.mangi.eta.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.MiuixScaffold
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.pages.providers.ProviderModelsTab
import top.yukonga.miuix.kmp.basic.Text

/** Opens the real model tab directly; editor state and saves remain owned by ProviderModelsTab. */
@Composable
internal fun SettingsModelDestinationScreen(
    providerId: String,
    destination: SettingsDestination?,
    onDestinationConsumed: (SettingsDestination) -> Unit,
    onBack: () -> Unit,
) {
    val providers by ProviderRepository.providersFlow().collectAsState(initial = null)
    val provider = providers?.firstOrNull { it.id == providerId }
    val scope = rememberCoroutineScope()
    if (provider == null) {
        MiuixScaffoldPage(title = stringResource(R.string.route_provider_details), onBack = onBack) {
            item {
                Text(stringResource(if (providers == null) R.string.eta_settings_loading_model
                    else R.string.ui_provider_does_not_exist_83cee6))
            }
        }
        return
    }
    MiuixScaffold(title = provider.name, onBack = onBack) { padding, scrollBehavior, sidePadding ->
        androidx.compose.foundation.layout.Box(Modifier.padding(top = padding.calculateTopPadding())) {
            ProviderModelsTab(
                provider = provider,
                scope = scope,
                scrollBehavior = scrollBehavior,
                contentSidePadding = sidePadding,
                settingsDestination = destination,
                onSettingsDestinationConsumed = onDestinationConsumed,
            )
        }
    }
}
