package io.github.mangi.eta.ui.markdown

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.ui.components.EtaRadioButtonPreference
import io.github.mangi.eta.ui.components.EtaTextButton
import io.github.mangi.eta.ui.components.EtaWindowDialog
import io.github.mangi.eta.ui.components.MiuixDialogActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal object SettingsExternalAppLinkMemory : ExternalAppLinkMemoryStore {
    override suspend fun update(transform: (ExternalAppLinkMemory) -> ExternalAppLinkMemory) {
        SettingsDataStore.updateExternalAppLinkMemory { raw ->
            ExternalAppLinkMemory.encode(transform(ExternalAppLinkMemory.decode(raw)))
        }
    }
}

/**
 * Keeps only exported handlers of other packages, one row per package, with a bounded label.
 * Extracted so the filtering rules stay testable without a live PackageManager.
 */
internal fun resolveExternalAppTargets(
    infos: List<ResolveInfo>,
    ownPackage: String,
    preferredPackage: String?,
    labelOf: (ActivityInfo) -> CharSequence?,
): ExternalAppLinkTargets {
    val apps = infos.asSequence()
        .mapNotNull { info -> info.activityInfo?.takeIf { it.exported } }
        .filter { it.packageName != ownPackage && it.packageName.isNotBlank() }
        .distinctBy { it.packageName }
        .map { activity ->
            val label = runCatching { labelOf(activity)?.toString() }.getOrNull().orEmpty()
                .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
                .take(80)
            ExternalAppLinkTarget(activity.packageName, label)
        }
        .sortedBy { it.packageName }
        .toList()
    return ExternalAppLinkTargets(
        apps,
        preferredPackage?.takeIf { candidate -> apps.any { it.packageName == candidate } },
    )
}

/** No parseUri, caller-supplied Intent fields, grant flags, component, selector or extras. */
internal class AndroidExternalAppLinkGateway(
    private val context: Context,
    private val queryTargets: (Intent) -> List<ResolveInfo> = { intent ->
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    },
    private val preferredPackage: (Intent) -> String? = { intent ->
        @Suppress("DEPRECATION")
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    },
) : ExternalAppLinkGateway {
    override fun resolve(link: ExternalAppLink): ExternalAppLinkTargets = try {
        val intent = externalAppViewIntent(link)
        resolveExternalAppTargets(
            infos = queryTargets(intent),
            ownPackage = context.packageName,
            preferredPackage = preferredPackage(intent),
            labelOf = { activity ->
                runCatching {
                    context.packageManager.getApplicationInfo(activity.packageName, 0)
                        .loadLabel(context.packageManager)
                }.getOrNull()
            },
        )
    } catch (_: RuntimeException) {
        ExternalAppLinkTargets(emptyList(), null)
    }

    override fun open(link: ExternalAppLink, target: ExternalAppLinkTarget): Boolean {
        val activity = context.linkActivity() ?: return false
        if (activity.isFinishing || activity.isDestroyed || resolve(link).apps.none { it.packageName == target.packageName }) return false
        return try {
            activity.startActivity(externalAppViewIntent(link).setPackage(target.packageName))
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}

internal fun externalAppViewIntent(link: ExternalAppLink): Intent =
    Intent(Intent.ACTION_VIEW, link.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)

private fun Context.linkActivity(): Activity? {
    var candidate: Context? = this
    repeat(16) {
        val current = candidate ?: return null
        if (current is Activity) return current
        candidate = (current as? ContextWrapper)?.baseContext ?: return null
    }
    return null
}

/** All URL annotations in this subtree use this handler; parsing alone never launches an app. */
@Composable
internal fun ExternalAppLinkHandler(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val delegate = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val controller = remember(context) {
        ExternalAppLinkController(AndroidExternalAppLinkGateway(context), SettingsExternalAppLinkMemory)
    }
    var busy by remember(controller) { mutableStateOf(false) }
    var pending by remember(controller) { mutableStateOf<ExternalAppLinkResult.Confirm?>(null) }

    fun showResult(result: ExternalAppLinkResult) {
        when (result) {
            is ExternalAppLinkResult.Confirm -> pending = result
            is ExternalAppLinkResult.Opened -> if (!result.memorySaved) context.linkToast(R.string.external_app_link_memory_failed)
            ExternalAppLinkResult.NoHandler -> context.linkToast(R.string.external_app_link_no_handler)
            ExternalAppLinkResult.Failed -> context.linkToast(R.string.external_app_link_failed)
            ExternalAppLinkResult.Invalid -> Unit
        }
    }

    val handler = remember(controller, delegate, context, scope) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val standard = safeLinkUrl(uri)
                if (standard != null) {
                    try {
                        delegate.openUri(standard)
                    } catch (_: RuntimeException) {
                        context.linkToast(R.string.external_app_link_no_handler)
                    }
                    return
                }
                if (ExternalAppLink.parse(uri) == null || busy || pending != null) return
                busy = true
                scope.launch {
                    try {
                        showResult(controller.clicked(uri))
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides handler, content = content)
    pending?.let { request ->
        key(request) {
            ExternalAppLinkConfirmation(
                request = request,
                busy = busy,
                onDismiss = { if (!busy) pending = null },
                onClear = {
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                controller.clear()
                                context.linkToast(R.string.external_app_link_cleared)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                context.linkToast(R.string.external_app_link_memory_failed)
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
                onConfirm = { target, choice ->
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                val result = controller.confirmed(request.link, target, choice)
                                pending = null
                                showResult(result)
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun ExternalAppLinkConfirmation(
    request: ExternalAppLinkResult.Confirm,
    busy: Boolean,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
    onConfirm: (ExternalAppLinkTarget, ExternalAppLinkChoice) -> Unit,
) {
    var selected by remember(request) { mutableStateOf(request.targets.first()) }
    var choice by remember(request) { mutableStateOf(ExternalAppLinkChoice.ASK) }
    EtaWindowDialog(
        show = true,
        title = stringResource(R.string.external_app_link_title),
        summary = stringResource(R.string.external_app_link_summary),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(request.link.scheme + "://", style = MiuixTheme.textStyles.body1)
                Text(request.link.preview, style = MiuixTheme.textStyles.body2)
                Text(stringResource(R.string.external_app_link_target), style = MiuixTheme.textStyles.body1)
                request.targets.forEach { target ->
                    EtaRadioButtonPreference(
                        title = target.label.ifBlank { target.packageName },
                        summary = target.packageName,
                        selected = target == selected,
                        enabled = !busy,
                        onClick = { selected = target },
                    )
                }
                listOf(
                    ExternalAppLinkChoice.ASK to R.string.external_app_link_ask,
                    ExternalAppLinkChoice.ONE_DAY to R.string.external_app_link_day,
                    ExternalAppLinkChoice.ALWAYS to R.string.external_app_link_always,
                ).forEach { (value, label) ->
                    EtaRadioButtonPreference(
                        title = stringResource(label), selected = choice == value, enabled = !busy,
                        onClick = { choice = value },
                    )
                }
                EtaTextButton(
                    text = stringResource(R.string.external_app_link_clear), onClick = onClear,
                    enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
            }
            MiuixDialogActions(
                confirmText = stringResource(R.string.external_app_link_open), onCancel = onDismiss,
                onConfirm = { onConfirm(selected, choice) }, cancelEnabled = !busy, confirmEnabled = !busy,
            )
        }
    }
}

/** Settings entry remains available even when every previously used target is remembered. */
@Composable
internal fun ExternalAppLinkMemoryResetButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    EtaTextButton(
        text = stringResource(R.string.external_app_link_clear), modifier = modifier, enabled = !busy,
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        SettingsExternalAppLinkMemory.update { ExternalAppLinkMemory() }
                        context.linkToast(R.string.external_app_link_cleared)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        context.linkToast(R.string.external_app_link_memory_failed)
                    } finally {
                        busy = false
                    }
                }
            }
        },
    )
}

private fun Context.linkToast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
