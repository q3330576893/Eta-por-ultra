package io.github.mangi.eta.ui.pages.providers

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.ModelCapabilityProbeKind
import io.github.mangi.eta.agent.model.ModelCapabilityProbeStatus
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.repository.ModelCapabilityProbeRecord
import io.github.mangi.eta.data.repository.ModelCapabilityProbeRepository
import io.github.mangi.eta.ui.components.EtaChoiceChip
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** An explicit saved provider/local-entry target; composing or opening the dialog never sends requests. */
@Composable
internal fun ModelCapabilityProbePanel(
    provider: ProviderSetting,
    entryId: String,
    draftApiModelId: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    repositoryOverride: ModelCapabilityProbeRepository? = null,
) {
    val context = LocalContext.current.applicationContext
    val repository = repositoryOverride ?: remember(context) {
        ModelCapabilityProbeRepository(context.getSharedPreferences("model_capability_probes", Context.MODE_PRIVATE))
    }
    val scope = rememberCoroutineScope()
    val model = provider.models.singleOrNull { it.id == entryId }
    var textSelected by rememberSaveable(provider.id, entryId) { mutableStateOf(false) }
    var imageSelected by rememberSaveable(provider.id, entryId) { mutableStateOf(false) }
    var toolSelected by rememberSaveable(provider.id, entryId) { mutableStateOf(false) }
    val selected = buildSet {
        if (textSelected) add(ModelCapabilityProbeKind.TEXT)
        if (imageSelected) add(ModelCapabilityProbeKind.IMAGE)
        if (toolSelected) add(ModelCapabilityProbeKind.TOOL)
    }
    var fingerprint by remember(provider.id, entryId) { mutableStateOf<String?>(null) }
    var record by remember(provider.id, entryId) { mutableStateOf<ModelCapabilityProbeRecord?>(null) }
    var controller by remember { mutableStateOf<AgentRunController?>(null) }
    var completed by remember { mutableStateOf(0) }
    var localFailure by remember { mutableStateOf(false) }
    LaunchedEffect(provider, entryId, draftApiModelId) {
        controller?.cancel()
        fingerprint = null
        record = repository.load(provider.id, entryId)
        fingerprint = repository.fingerprint(provider.id, entryId, draftApiModelId)
    }
    DisposableEffect(repository) {
        onDispose { controller?.cancel() }
    }
    val running = controller != null
    val exactSavedTarget = provider.isEnabled && model?.isEnabled == true && entryId.isNotBlank() &&
        model.modelId.trim() == draftApiModelId && provider.authMode == ProviderAuthModes.API_KEY
    val canRun = enabled && exactSavedTarget && fingerprint != null && selected.isNotEmpty() && !running
    Column(modifier.fillMaxWidth().testTag("model_capability_probe"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ProviderFieldHeading(stringResource(R.string.capability_probe_title))
        Text(stringResource(R.string.capability_probe_target, provider.name, model?.displayName.orEmpty(), draftApiModelId), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
        Text(stringResource(R.string.capability_probe_hint), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EtaChoiceChip(stringResource(R.string.capability_probe_text), textSelected, { textSelected = !textSelected }, enabled = !running)
            EtaChoiceChip(stringResource(R.string.capability_probe_image), imageSelected, { imageSelected = !imageSelected }, enabled = !running)
            EtaChoiceChip(stringResource(R.string.capability_probe_tool), toolSelected, { toolSelected = !toolSelected }, enabled = !running)
        }
        Text(stringResource(R.string.capability_probe_count, selected.size), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
        if (!exactSavedTarget) Text(stringResource(R.string.capability_probe_saved_target_required), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
        if (running) {
            Text(stringResource(R.string.capability_probe_progress, completed, selected.size), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp))
            EtaTextButton(stringResource(R.string.capability_probe_cancel), modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp), onClick = { controller?.cancel() })
        } else {
            EtaTextButton(stringResource(R.string.capability_probe_start), modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp), enabled = canRun, onClick = {
                val expected = fingerprint ?: return@EtaTextButton
                val active = AgentRunController()
                controller = active
                completed = 0
                localFailure = false
                scope.launch {
                    try {
                        val output = repository.run(provider.id, entryId, expected, selected, active) { done, _ ->
                            scope.launch { if (controller === active) completed = done }
                        }
                        if (controller === active) record = output
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        localFailure = true
                    } finally {
                        active.cancel()
                        if (controller === active) controller = null
                    }
                }
            })
        }
        if (localFailure) Text(stringResource(R.string.capability_probe_failed), style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp), color = StatusError)
        val visibleResults = ModelCapabilityProbeRepository.visibleResults(record, fingerprint)
        if (visibleResults.isNotEmpty()) {
            ProviderFieldHeading(stringResource(R.string.eta_taste_provider_probe_results), Modifier.padding(top = 8.dp))
        }
        visibleResults.forEach { result ->
            val kind = stringResource(when (result.kind) {
                ModelCapabilityProbeKind.TEXT -> R.string.capability_probe_text
                ModelCapabilityProbeKind.IMAGE -> R.string.capability_probe_image
                ModelCapabilityProbeKind.TOOL -> R.string.capability_probe_tool
            })
            val status = stringResource(when (result.status) {
                ModelCapabilityProbeStatus.VERIFIED -> R.string.capability_probe_verified
                ModelCapabilityProbeStatus.RESPONSE_MISMATCH -> R.string.capability_probe_mismatch
                ModelCapabilityProbeStatus.AUTH_FAILED -> R.string.capability_probe_auth
                ModelCapabilityProbeStatus.RATE_LIMITED -> R.string.capability_probe_rate
                ModelCapabilityProbeStatus.TIMED_OUT -> R.string.capability_probe_timeout
                ModelCapabilityProbeStatus.NETWORK_FAILED -> R.string.capability_probe_network
                ModelCapabilityProbeStatus.PROVIDER_FAILED -> R.string.capability_probe_failed
                ModelCapabilityProbeStatus.CANCELLED -> R.string.capability_probe_cancelled
                ModelCapabilityProbeStatus.UNAVAILABLE -> R.string.capability_probe_unavailable
                ModelCapabilityProbeStatus.STALE -> R.string.capability_probe_stale
            })
            Text(stringResource(R.string.capability_probe_result, kind, status, result.protocol,
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(result.testedAtEpochMs)), result.elapsedMs),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                color = if (result.status == ModelCapabilityProbeStatus.VERIFIED) StatusSuccess else MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}
