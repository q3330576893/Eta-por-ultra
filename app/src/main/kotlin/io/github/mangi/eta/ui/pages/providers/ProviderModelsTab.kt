@file:android.annotation.SuppressLint("LocalContextGetResourceValueCall")

package io.github.mangi.eta.ui.pages.providers

import io.github.mangi.eta.ui.settings.SettingsAnchor
import io.github.mangi.eta.ui.settings.SettingsDestination
import io.github.mangi.eta.ui.navigation.AppRoute
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.auth.ProviderAuthException
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.agent.prompt.AgentToolPolicy
import io.github.mangi.eta.agent.prompt.AgentToolPolicyStore
import io.github.mangi.eta.agent.prompt.PromptConflictAnalyzer
import io.github.mangi.eta.agent.prompt.PromptConflictLevel
import io.github.mangi.eta.agent.prompt.PromptCustomization
import io.github.mangi.eta.agent.prompt.PromptCustomizationStore
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.repository.ModelRepository
import io.github.mangi.eta.data.repository.RemoteModelFetcher
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.EtaArrowPreference
import io.github.mangi.eta.ui.components.EtaChoiceChip
import io.github.mangi.eta.ui.components.EtaOverlayDialog
import io.github.mangi.eta.ui.components.EtaPreferenceColors
import io.github.mangi.eta.ui.components.EtaPreferenceDefaults
import io.github.mangi.eta.ui.components.EtaPreferenceDivider
import io.github.mangi.eta.ui.components.EtaPreferenceGroupItem
import io.github.mangi.eta.ui.components.EtaPreferenceGroupTitle
import io.github.mangi.eta.ui.components.EtaPreferenceIcon
import io.github.mangi.eta.ui.components.EtaSwitch
import io.github.mangi.eta.ui.components.MiuixDialogActions
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.model.ProviderModelSearchQuery
import io.github.mangi.eta.ui.model.formatCompactTokenCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.DeleteOutline
import top.yukonga.miuix.kmp.squircle.squircleSurface
/** Only editable fields enter saved state; catalog metadata and custom request bodies stay in the repository. */
internal data class ModelEditorDraft(
    val sourceModelId: String,
    val displayName: String,
    val modelId: String,
    val contextWindowOverrideText: String,
    val reasoningOverrideActive: Boolean,
    val reasoningEnabled: Boolean,
    val selectedReasoningEffortNames: Set<String>,
    /** Tri-state: null = follow metadata, true/false = manual override written to [Model.visionOverride]. */
    val visionOverride: Boolean? = null,
) {
    val isNew: Boolean get() = sourceModelId.isEmpty()

    /** Derive both value and provenance after replacing the stored override, including AUTO. */
    fun visionPreview(model: Model): Model = model.copy(visionOverride = visionOverride)

    fun toModel(model: Model, nativeGemini: Boolean, borrowedVendor: Boolean): Model {
        require(model.id == sourceModelId) { "Model editor identity changed" }
        val efforts = ReasoningEffort.entries.filter { it.name in selectedReasoningEffortNames }.toSet()
        val geminiCapabilities = if (nativeGemini) GeminiModelCapabilities.requestReasoningCapabilities(modelId) else null
        return model.copy(
            displayName = displayName.trim(),
            modelId = modelId.trim(),
            contextWindowOverride = contextWindowOverrideText.trim().takeIf(String::isNotEmpty)?.toInt(),
            reasoningOverride = reasoningEnabled.takeIf { reasoningOverrideActive && geminiCapabilities == null },
            reasoningCapabilitiesOverride = if (reasoningOverrideActive && reasoningEnabled && geminiCapabilities == null) {
                (model.effectiveReasoningCapabilities ?: ModelReasoningCapabilities()).copy(
                    supportedEfforts = editableReasoningEfforts.filter { it != ReasoningEffort.OFF && it in efforts },
                    defaultEffort = model.effectiveReasoningCapabilities?.defaultEffort?.takeIf { it in efforts },
                    defaultEnabled = true,
                    mandatory = ReasoningEffort.OFF !in efforts,
                    canDisable = ReasoningEffort.OFF in efforts,
                )
            } else {
                null
            },
            visionOverride = visionOverride,
        )
    }

    companion object {
        fun from(model: Model, borrowedVendor: Boolean): ModelEditorDraft {
            val inferred = if (model.effectiveReasoningCapabilities == null) {
                io.github.mangi.eta.data.model.ModelReasoningInference.infer(model.modelId)
            } else {
                null
            }
            val capabilities = model.effectiveReasoningCapabilities ?: inferred
            return ModelEditorDraft(
                sourceModelId = model.id,
                displayName = model.displayName,
                modelId = model.modelId,
                contextWindowOverrideText = (model.contextWindowOverride ?: model.contextWindow)?.toString().orEmpty(),
                reasoningOverrideActive = model.reasoningOverride != null || model.reasoningCapabilitiesOverride != null || inferred != null,
                reasoningEnabled = model.supportsReasoning || inferred != null,
                selectedReasoningEffortNames = capabilities?.selectableEfforts?.map { it.name }?.toSet().orEmpty() + ReasoningEffort.DEFAULT.name,
                visionOverride = model.visionOverride,
            )
        }
    }
}

internal class ModelEditorState(draft: ModelEditorDraft? = null) {
    var draft by mutableStateOf(draft)
}

internal fun modelEditorStateSaver(providerId: String) = listSaver<ModelEditorState, String>(
    save = { state ->
        val draft = state.draft
        if (draft == null) {
            // A non-null closed sentinel avoids Saver.restore(null) falling back to an open initializer.
            listOf(providerId)
        } else {
            listOf(
                providerId,
                draft.sourceModelId,
                draft.displayName,
                draft.modelId,
                draft.contextWindowOverrideText,
                draft.reasoningOverrideActive.toString(),
                draft.reasoningEnabled.toString(),
                draft.selectedReasoningEffortNames.joinToString(","),
                // "auto" / "on" / "off" so a missing 9th entry (pre-upgrade saved state) restores as AUTO, not crash.
                when (draft.visionOverride) {
                    null -> "auto"
                    true -> "on"
                    false -> "off"
                },
            )
        }
    },
    restore = { values ->
        ModelEditorState(
            if (values.size == 9 && values[0] == providerId) {
                runCatching {
                    ModelEditorDraft(
                        sourceModelId = values[1],
                        displayName = values[2],
                        modelId = values[3],
                        contextWindowOverrideText = values[4],
                        reasoningOverrideActive = values[5].toBooleanStrict(),
                        reasoningEnabled = values[6].toBooleanStrict(),
                        selectedReasoningEffortNames = values[7].split(',').filter(String::isNotEmpty).toSet(),
                        visionOverride = when (values[8]) {
                            "on" -> true
                            "off" -> false
                            else -> null
                        },
                    )
                }.getOrNull()
            } else {
                null
            },
        )
    },
)

@Composable
internal fun rememberModelEditorState(providerId: String): ModelEditorState = key(providerId) {
    val saver = remember(providerId) { modelEditorStateSaver(providerId) }
    rememberSaveable(saver = saver) { ModelEditorState() }
}

private val editableReasoningEfforts = listOf(
    ReasoningEffort.OFF,
    ReasoningEffort.MINIMAL,
    ReasoningEffort.LOW,
    ReasoningEffort.MEDIUM,
    ReasoningEffort.HIGH,
    ReasoningEffort.XHIGH,
    ReasoningEffort.MAX,
)

/**
 * 常见上下文窗口档位。取十进制整数：标称 262,144、1,048,576 的模型按 256K、1M 填写只会略早压缩，
 * 不会越过真实上限。
 */
internal val contextWindowPresets = listOf(128_000, 200_000, 256_000, 1_000_000)

private val modelDialogBodyMaxHeight = 520.dp
private val modelDialogChromeHeight = 112.dp

private fun Modifier.modelDialogScrollableBody(): Modifier = layout { measurable, constraints ->
    // 从弹窗实际约束中为标题、间距和操作栏让出空间，避免横屏时底部按钮被内容挤出边界。
    val fallbackMaxHeight = modelDialogBodyMaxHeight.roundToPx()
    val reservedHeight = modelDialogChromeHeight.roundToPx()
    val maxHeight = if (constraints.hasBoundedHeight) {
        (constraints.maxHeight - reservedHeight)
            .coerceAtLeast(1)
            .coerceAtMost(fallbackMaxHeight)
    } else {
        fallbackMaxHeight
    }
    val placeable = measurable.measure(
        constraints.copy(
            minHeight = constraints.minHeight.coerceAtMost(maxHeight),
            maxHeight = maxHeight,
        ),
    )
    layout(placeable.width, placeable.height) {
        placeable.place(0, 0)
    }
}

internal fun contextWindowInputError(
    value: String,
    errorMessage: String = "Context window must be a positive integer",
): String? {
    val normalized = value.trim()
    return if (normalized.toIntOrNull()?.let { it > 0 } == true) {
        null
    } else {
        errorMessage
    }
}

internal fun filterProviderModels(models: List<Model>, query: String): List<Model> {
    val search = ProviderModelSearchQuery(query)
    return models
        .sortedBy { it.sortOrder }
        .filter { model -> search.matches(model, model.displayName, model.modelId) }
}

@Composable
internal fun ProviderModelsTab(
    provider: ProviderSetting,
    scope: CoroutineScope,
    scrollBehavior: ScrollBehavior,
    contentSidePadding: Dp,
    settingsDestination: SettingsDestination? = null,
    onSettingsDestinationConsumed: (SettingsDestination) -> Unit = {},
) {
    val context = LocalContext.current
    val fetchScope = rememberCoroutineScope()
    val selectedModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsState(initial = null)
    var isFetching by remember { mutableStateOf(false) }
    val editorState = rememberModelEditorState(provider.id)
    var editorAnchor by rememberSaveable(provider.id) { mutableStateOf<SettingsAnchor?>(null) }
    val editorDraft = editorState.draft
    val editingModel = remember(provider.models, editorDraft?.sourceModelId) {
        editorDraft?.let { draft ->
            if (draft.isNew) Model(id = "", modelId = "", displayName = "")
            else provider.models.firstOrNull { it.id == draft.sourceModelId }
        }
    }
    var isMutatingModel by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editorError by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    var modelPendingDeleteId by rememberSaveable(provider.id) { mutableStateOf<String?>(null) }
    val modelPendingDelete = provider.models.firstOrNull { it.id == modelPendingDeleteId }
    var selectionMode by remember(provider.id) { mutableStateOf(false) }
    // 退出多选时不清空已选集合：编辑栏和删除按钮还在退场动画里，清空会让数量闪成 0。
    // 下次进入多选会整体替换为当次长按的模型，旧集合不会带进新一轮选择。
    var selectedModelIds by remember(provider.id) { mutableStateOf(setOf<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var modelSearchQuery by remember(provider.id) { mutableStateOf("") }
    val importState: CatalogImportState = androidx.lifecycle.viewmodel.compose.viewModel(key = "catalog-import:${provider.id}")
    val pendingImport = importState.pending
    val normalizedModelSearchQuery = modelSearchQuery.trim()
    val filteredModels = remember(provider.models, modelSearchQuery) {
        filterProviderModels(provider.models, modelSearchQuery)
    }
    LaunchedEffect(settingsDestination, provider.models, selectedModelId, editorState.draft?.sourceModelId) {
        val destination = settingsDestination?.takeIf {
            it.route == AppRoute.ModelProviderDetail(provider.id)
        } ?: return@LaunchedEffect
        val targetId = destination.modelId ?: selectedModelId
        val model = provider.models.firstOrNull { it.id == targetId }
        val currentDraft = editorState.draft
        // Keep another model's unsaved draft; retry the handoff only after that editor closes.
        if (currentDraft != null && currentDraft.sourceModelId != model?.id) return@LaunchedEffect
        editorAnchor = destination.anchor
        if (model != null) {
            if (currentDraft == null) {
                editorState.draft = ModelEditorDraft.from(
                    model,
                    borrowedVendor = ProviderAuthModes.isBorrowedVendor(provider.authMode),
                )
            }
        } else {
            message = context.getString(if (destination.modelId != null) {
                R.string.eta_settings_model_target_missing
            } else {
                R.string.eta_settings_choose_context_model
            })
        }
        onSettingsDestinationConsumed(destination)
    }

    val selectionBackState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = selectionBackState,
        isBackEnabled = selectionMode,
        onBackCompleted = {
            selectionMode = false
        },
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = contentSidePadding,
                end = contentSidePadding,
            ),
            overscrollEffect = null,
        ) {
            // 多选时“模型管理”收起，换成吸顶的编辑栏：数量与全选放在这里，底部只留删除。
            // 两个条目始终存在，只在内部做尺寸动画：下方列表随高度变化连续上移，
            // 而不是条目增删时先跳位再补位移。
            stickyHeader(key = "selection_header", contentType = "selection_header") {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = expandVertically(selectionMotion(), expandFrom = Alignment.Top) +
                        fadeIn(selectionFade(delayMillis = SelectionMotionMillis / 3)),
                    exit = shrinkVertically(selectionMotion(), shrinkTowards = Alignment.Top) +
                        fadeOut(selectionFade()),
                ) {
                    val visibleIds = filteredModels.mapTo(mutableSetOf()) { it.id }
                    val allVisibleSelected = visibleIds.isNotEmpty() && selectedModelIds.containsAll(visibleIds)
                    ModelSelectionHeader(
                        selectedCount = selectedModelIds.size,
                        allVisibleSelected = allVisibleSelected,
                        enabled = !isFetching && !isMutatingModel && visibleIds.isNotEmpty(),
                        // 全选只作用于当前搜索结果：先搜索再全选，可以一次清掉一类模型。
                        onToggleAll = {
                            selectedModelIds = if (allVisibleSelected) {
                                selectedModelIds - visibleIds
                            } else {
                                selectedModelIds + visibleIds
                            }
                        },
                        onExit = {
                            selectionMode = false
                        },
                    )
                }
            }
            item(key = "actions", contentType = "section") {
                AnimatedVisibility(
                    visible = !selectionMode,
                    // 卡片先淡出再收起高度，避免内容被压扁的观感；回来时先撑开再淡入。
                    enter = expandVertically(selectionMotion(), expandFrom = Alignment.Top) +
                        fadeIn(selectionFade(delayMillis = SelectionMotionMillis / 3)),
                    exit = shrinkVertically(selectionMotion(), shrinkTowards = Alignment.Top) +
                        fadeOut(selectionFade()),
                ) {
                    ProviderSection(title = stringResource(R.string.ui_model_management_183414)) {
                        EtaArrowPreference(
                            title = if (isFetching) context.getString(R.string.page_retrieving_a880c9)
                            else context.getString(R.string.page_automatically_pull_from_remote_f883d0),
                            summary = stringResource(R.string.provider_models_endpoint_summary, provider.baseUrl),
                            enabled = !isFetching && !isMutatingModel,
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.CloudDownload,
                                    enabled = !isFetching && !isMutatingModel,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = {
                                fetchScope.launch {
                                    isFetching = true
                                    message = null
                                    try {
                                        val catalog = RemoteModelFetcher.fetchCatalog(provider).getOrElse { throwable ->
                                            message = context.getString(
                                                R.string.provider_error,
                                                throwable.message ?: throwable.javaClass.simpleName,
                                            )
                                            return@launch
                                        }
                                        val preview = ModelCatalogImportStore.preview(catalog)
                                        if (preview.diff.totalCount == 0) {
                                            message = context.getString(R.string.provider_models_up_to_date)
                                        } else {
                                            importState.pending = preview
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (throwable: Throwable) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            throwable.message ?: context.getString(R.string.provider_sync_failed),
                                        )
                                    } finally {
                                        isFetching = false
                                    }
                                }
                            },
                        )

                        EtaArrowPreference(
                            title = stringResource(R.string.ui_add_custom_model_a5ddc0),
                            summary = stringResource(R.string.ui_manually_fill_in_the_display_name_and_model_id_077a7b),
                            enabled = !isFetching && !isMutatingModel,
                            startAction = {
                                EtaPreferenceIcon(
                                    icon = Icons.Rounded.Add,
                                    enabled = !isFetching && !isMutatingModel,
                                    tint = EtaPreferenceColors.Blue,
                                )
                            },
                            onClick = {
                                editorError = null
                                editorAnchor = null
                                editorState.draft = ModelEditorDraft.from(
                                    model = Model(
                                        id = "",
                                        modelId = "",
                                        displayName = context.getString(R.string.page_custom_model_25be0f),
                                    ),
                                    borrowedVendor = ProviderAuthModes.isBorrowedVendor(provider.authMode),
                                )
                            },
                        )
                        importState.undo?.let { receipt ->
                            EtaPreferenceDivider(hasLeading = false)
                            EtaArrowPreference(
                                title = stringResource(R.string.eta_t20_catalog_undo),
                                summary = stringResource(R.string.eta_t20_catalog_undo_hint),
                                enabled = !isFetching && !isMutatingModel,
                                onClick = {
                                    if (isMutatingModel) return@EtaArrowPreference
                                    scope.launch {
                                        isMutatingModel = true
                                        try {
                                            val restored = ModelCatalogImportStore.undo(receipt)
                                            message = context.getString(if (restored) {
                                                R.string.eta_t20_catalog_undone
                                            } else {
                                                R.string.eta_t20_catalog_undo_changed
                                            })
                                            if (restored) {
                                                importState.undo = null
                                                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                                            }
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (throwable: Throwable) {
                                            message = context.getString(
                                                R.string.provider_error,
                                                throwable.message ?: context.getString(R.string.provider_sync_failed),
                                            )
                                        } finally {
                                            isMutatingModel = false
                                        }
                                    }
                                },
                            )
                        }
                        message?.let {
                            EtaPreferenceDivider(hasLeading = false)
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                                color = if (it.startsWith(context.getString(R.string.page_fail_3e3c80))) StatusError else StatusSuccess,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }

            item(key = "model_search", contentType = "search") {
                InputField(
                    query = modelSearchQuery,
                    onQueryChange = { modelSearchQuery = it },
                    onSearch = {},
                    expanded = false,
                    onExpandedChange = {},
                    label = stringResource(R.string.eta_model_filters_search_hint),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 12.dp, bottom = 8.dp),
                )
                Text(
                    text = stringResource(R.string.eta_model_filters_search_help),
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            val modelListTitle = if (normalizedModelSearchQuery.isBlank()) {
                context.getString(R.string.provider_model_list_count, provider.models.size)
            } else {
                context.getString(
                    R.string.provider_model_list_matches,
                    filteredModels.size,
                    provider.models.size,
                )
            }
            if (provider.models.isEmpty() || filteredModels.isEmpty()) {
                item(key = "models_empty", contentType = "empty") {
                    ProviderSection(
                        title = modelListTitle,
                        // 与非空列表末尾的 24dp 间隔一致：分组自带 16dp，再补 8dp。
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (provider.models.isEmpty()) {
                                    context.getString(R.string.page_there_is_no_model_yet_please_pull_it_from_the_remote_ced865)
                                } else {
                                    context.getString(R.string.page_no_matching_model_found_ae7e96)
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            } else {
                item(key = "models_title", contentType = "section_title") {
                    EtaPreferenceGroupTitle(modelListTitle)
                }
                itemsIndexed(
                    items = filteredModels,
                    key = { _, model -> "model:${model.id}" },
                    contentType = { _, _ -> "model" },
                ) { index, model ->
                    EtaPreferenceGroupItem(
                        isFirst = index == 0,
                        isLast = index == filteredModels.lastIndex,
                    ) {
                        ModelListItem(
                            model = model,
                            enabled = !isFetching && !isMutatingModel,
                            isSelected = model.id == selectedModelId,
                            selectionMode = selectionMode,
                            checked = model.id in selectedModelIds,
                            onToggleChecked = {
                                selectedModelIds = if (model.id in selectedModelIds) {
                                    selectedModelIds - model.id
                                } else {
                                    selectedModelIds + model.id
                                }
                            },
                            onEnterSelection = {
                                selectionMode = true
                                selectedModelIds = setOf(model.id)
                            },
                            onEdit = {
                                editorError = null
                                editorAnchor = null
                                editorState.draft = ModelEditorDraft.from(
                                    model,
                                    borrowedVendor = ProviderAuthModes.isBorrowedVendor(provider.authMode),
                                )
                            },
                            onSetCurrent = {
                                scope.launch {
                                    try {
                                        RuntimeConfigRepository.setSelectedModelId(model.id)
                                        RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: ProviderAuthException) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            failure.message ?: context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                        )
                                    } catch (_: Exception) {
                                        message = context.getString(
                                            R.string.provider_error,
                                            context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
                item(key = "models_section_gap", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") {
                // 多选操作栏悬浮在底部时，预留高度避免遮挡最后一个列表项；其余情况与大圆角屏幕下沿保持间距
                Spacer(
                    modifier = Modifier
                        .height(if (selectionMode) 88.dp else 24.dp)
                        .navigationBarsPadding(),
                )
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(selectionMotion()) { it } + fadeIn(selectionFade()),
            exit = slideOutVertically(selectionMotion()) { it } + fadeOut(selectionFade()),
        ) {
            ModelDeleteBar(
                selectedCount = selectedModelIds.size,
                enabled = !isFetching && !isMutatingModel,
                onDelete = { showBatchDeleteDialog = true },
            )
        }
    }

    editingModel?.let { model ->
        ModelEditDialog(
            nativeGemini = provider is GeminiProviderSetting,
            borrowedVendor = ProviderAuthModes.isBorrowedVendor(provider.authMode),
            providerId = provider.id,
            probeProvider = provider,
            model = model,
            draft = requireNotNull(editorDraft),
            onDraftChange = { editorState.draft = it },
            initialAnchor = editorAnchor,
            isSaving = isMutatingModel,
            error = editorError,
            onDismiss = {
                if (!isMutatingModel) {
                    editorState.draft = null
                    editorAnchor = null
                }
            },
            onSubmit = { updated ->
                if (isMutatingModel) return@ModelEditDialog
                scope.launch {
                    isMutatingModel = true
                    editorError = null
                    try {
                        val saved = ModelRepository.saveModel(provider.id, updated)
                        RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                        editorState.draft = null
                        message = context.getString(R.string.provider_model_saved, saved.displayName)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (throwable: Throwable) {
                        editorError = throwable.message ?: context.getString(R.string.page_save_failed_40525a)
                    } finally {
                        isMutatingModel = false
                    }
                }
            },
            onDelete = if (editorDraft?.isNew == true) null else {
                {
                    modelPendingDeleteId = model.id
                    editorState.draft = null
                }
            },
        )
    }

    modelPendingDelete?.let { model ->
        EtaOverlayDialog(
            show = true,
            title = stringResource(R.string.ui_delete_model_cf24da),
            summary = stringResource(R.string.provider_model_delete_summary, model.displayName),
            onDismissRequest = { if (!isMutatingModel) modelPendingDeleteId = null },
        ) {
            MiuixDialogActions(
                confirmText = if (isMutatingModel) context.getString(R.string.page_deleting_6f941d) else context.getString(R.string.page_delete_3755f5),
                cancelEnabled = !isMutatingModel,
                confirmEnabled = !isMutatingModel,
                destructive = true,
                onCancel = { modelPendingDeleteId = null },
                onConfirm = {
                    scope.launch {
                        isMutatingModel = true
                        try {
                            ModelRepository.deleteModel(provider.id, model.id)
                            RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                            message = context.getString(R.string.provider_model_deleted, model.displayName)
                            modelPendingDeleteId = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (throwable: Throwable) {
                            message = context.getString(
                                R.string.provider_error,
                                throwable.message ?: context.getString(R.string.provider_delete_failed),
                            )
                            modelPendingDeleteId = null
                        } finally {
                            isMutatingModel = false
                        }
                    }
                },
            )
        }
    }

    if (showBatchDeleteDialog) {
        EtaOverlayDialog(
            show = true,
            title = stringResource(R.string.ui_delete_model_cf24da),
            summary = pluralStringResource(
                R.plurals.provider_selected_delete_summary,
                selectedModelIds.size,
                selectedModelIds.size,
            ),
            onDismissRequest = { if (!isMutatingModel) showBatchDeleteDialog = false },
        ) {
            MiuixDialogActions(
                confirmText = if (isMutatingModel) context.getString(R.string.page_deleting_6f941d) else context.getString(R.string.page_delete_3755f5),
                cancelEnabled = !isMutatingModel,
                confirmEnabled = !isMutatingModel,
                destructive = true,
                onCancel = { showBatchDeleteDialog = false },
                onConfirm = {
                    scope.launch {
                        val deletedCount = selectedModelIds.size
                        isMutatingModel = true
                        try {
                            ModelRepository.deleteModels(provider.id, selectedModelIds)
                            RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                            message = context.resources.getQuantityString(
                                R.plurals.provider_models_deleted,
                                deletedCount,
                                deletedCount,
                            )
                            showBatchDeleteDialog = false
                            selectionMode = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (throwable: Throwable) {
                            message = context.getString(
                                R.string.provider_error,
                                throwable.message ?: context.getString(R.string.provider_delete_failed),
                            )
                            showBatchDeleteDialog = false
                        } finally {
                            isMutatingModel = false
                        }
                    }
                },
            )
        }
    }

    RemoteModelImportSheet(
        pending = pendingImport,
        enabled = !isMutatingModel,
        onDismissRequest = { if (!isMutatingModel) importState.pending = null },
        onConfirm = { pending, adopted ->
            if (isMutatingModel || adopted.isEmpty()) return@RemoteModelImportSheet
            scope.launch {
                isMutatingModel = true
                try {
                    val receipt = ModelCatalogImportStore.apply(pending, adopted)
                    importState.undo = receipt
                    importState.pending = null
                    message = context.getString(R.string.eta_t20_catalog_applied, receipt.snapshot.appliedIds.size)
                    RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    message = context.getString(
                        R.string.provider_error,
                        throwable.message ?: context.getString(R.string.provider_sync_failed),
                    )
                } finally {
                    isMutatingModel = false
                }
            }
        },
    )
}

/** 进出多选的统一节奏：强调型减速曲线，起步干脆、收尾柔和，几处动画共用同一时长。 */
private const val SelectionMotionMillis = 360
private val SelectionEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private fun <T> selectionMotion() = tween<T>(SelectionMotionMillis, easing = SelectionEasing)

private fun selectionFade(delayMillis: Int = 0) =
    tween<Float>(SelectionMotionMillis / 2, delayMillis = delayMillis, easing = LinearEasing)

/**
 * 多选模式的吸顶编辑栏：数量单独成行，取消和全选共享下一行。
 * 大字体下数量不与动作争夺宽度；两侧与列表内容对齐，并保留 48dp 触控高度。
 */
@Composable
private fun ModelSelectionHeader(
    selectedCount: Int,
    allVisibleSelected: Boolean,
    enabled: Boolean,
    onToggleAll: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val edge = EtaPreferenceDefaults.SidePadding + 16.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = edge - SelectionHeaderTouchInset, vertical = 8.dp),
    ) {
        Text(
            text = pluralStringResource(R.plurals.provider_models_selected, selectedCount, selectedCount),
            style = MiuixTheme.textStyles.headline1,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth().padding(horizontal = SelectionHeaderTouchInset),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionHeaderAction(
                text = stringResource(R.string.action_cancel),
                color = MiuixTheme.colorScheme.onSurface,
                enabled = true,
                onClick = onExit,
            )
            SelectionHeaderAction(
                text = stringResource(if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2),
                color = MiuixTheme.colorScheme.primary,
                enabled = enabled,
                onClick = onToggleAll,
            )
        }
    }
}

@Composable
private fun SelectionHeaderAction(
    text: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body1,
        color = if (enabled) color else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .sizeIn(minHeight = 48.dp)
            .padding(horizontal = SelectionHeaderTouchInset, vertical = 12.dp),
    )
}

private val SelectionHeaderTouchInset = 8.dp

/** 多选模式底部只放一个删除动作，写明数量，避免误删时看不清范围。 */
@Composable
private fun ModelDeleteBar(
    selectedCount: Int,
    enabled: Boolean,
    onDelete: () -> Unit,
) {
    val active = enabled && selectedCount > 0
    Row(
        modifier = Modifier
            .navigationBarsPadding()
            .padding(horizontal = 32.dp)
            .padding(bottom = 16.dp)
            .fillMaxWidth()
            .squircleSurface(
                color = if (active) {
                    MiuixTheme.colorScheme.error.copy(alpha = 0.12f)
                } else {
                    MiuixTheme.colorScheme.surfaceContainerHigh
                },
                cornerRadius = 26.dp,
            )
            .clickable(enabled = active, onClick = onDelete)
            .padding(vertical = 15.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (active) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.disabledOnSecondaryVariant
        Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = if (selectedCount > 0) {
                pluralStringResource(R.plurals.provider_delete_models_action, selectedCount, selectedCount)
            } else {
                stringResource(R.string.provider_delete_models_pick_hint)
            },
            style = MiuixTheme.textStyles.button,
            color = tint,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ModelListItem(
    model: Model,
    enabled: Boolean,
    isSelected: Boolean,
    selectionMode: Boolean,
    checked: Boolean,
    onToggleChecked: () -> Unit,
    onEnterSelection: () -> Unit,
    onEdit: () -> Unit,
    onSetCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val rowTint by animateColorAsState(
        targetValue = if (selectionMode && checked) {
            MiuixTheme.colorScheme.primary.copy(alpha = 0.06f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 160),
        label = "model_row_tint",
    )
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind { drawRect(rowTint) }
            .combinedClickable(
                enabled = enabled,
                onClick = if (selectionMode) onToggleChecked else onSetCurrent,
                onLongClick = {
                    if (selectionMode) onToggleChecked() else onEnterSelection()
                },
            )
            .padding(16.dp),
    ) {
        val stackActions = maxWidth < 360.dp || LocalDensity.current.fontScale >= 1.5f
        val identity: @Composable (Modifier) -> Unit = { identityModifier ->
            Column(modifier = identityModifier.testTag("provider_model_identity:${model.id}")) {
                Text(
                    text = model.displayName,
                    style = MiuixTheme.textStyles.headline1,
                )
                Text(
                    text = model.modelId,
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    capabilityTags(model).forEach { tag -> TagChip(text = tag) }
                    if (isSelected) {
                        TagChip(text = stringResource(R.string.ui_current_25e74d), tone = TagChipTone.Emphasized)
                    }
                }
            }
        }
        val actions: @Composable () -> Unit = {
            if (selectionMode) {
                Checkbox(
                    state = if (checked) ToggleableState.On else ToggleableState.Off,
                    onClick = onToggleChecked,
                    enabled = enabled,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        enabled = enabled,
                        modifier = Modifier.size(48.dp).testTag("provider_model_edit:${model.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.ui_edit_model_parameters_ba4864),
                            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                    IconButton(
                        onClick = onSetCurrent,
                        enabled = enabled,
                        modifier = Modifier.size(48.dp).testTag("provider_model_select:${model.id}"),
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.Check else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = if (isSelected) context.getString(R.string.page_current_model_a0af8f) else context.getString(R.string.page_set_as_current_model_183d7d),
                            tint = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    }
                }
            }
        }
        if (stackActions) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                identity(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                identity(Modifier.weight(1f))
                actions()
            }
        }
    }
}

@Composable
private fun ModelEditDialog(
    nativeGemini: Boolean,
    borrowedVendor: Boolean,
    providerId: String,
    probeProvider: ProviderSetting,
    model: Model,
    draft: ModelEditorDraft,
    onDraftChange: (ModelEditorDraft) -> Unit,
    initialAnchor: SettingsAnchor? = null,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (Model) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    val displayName = draft.displayName
    val modelId = draft.modelId
    val isNew = draft.isNew
    val contextWindowOverrideText = draft.contextWindowOverrideText
    val reasoningOverrideActive = draft.reasoningOverrideActive
    val reasoningEnabled = draft.reasoningEnabled
    val selectedReasoningEffortNames = draft.selectedReasoningEffortNames
    val contextError = contextWindowInputError(contextWindowOverrideText)
    val contextBudgetRequester = remember { BringIntoViewRequester() }
    var contextBudgetPlaced by remember { mutableStateOf(false) }
    var contextBudgetPositioned by rememberSaveable(providerId, draft.sourceModelId, initialAnchor) {
        mutableStateOf(false)
    }
    LaunchedEffect(initialAnchor, contextBudgetPlaced) {
        if (initialAnchor == SettingsAnchor.MODEL_CONTEXT_BUDGET && contextBudgetPlaced && !contextBudgetPositioned) {
            contextBudgetRequester.bringIntoView()
            contextBudgetPositioned = true
        }
    }
    val inferredCapabilities = remember(model.id) {
        if (model.effectiveReasoningCapabilities == null) {
            io.github.mangi.eta.data.model.ModelReasoningInference.infer(model.modelId)
        } else {
            null
        }
    }
    val geminiCapabilities = if (nativeGemini) GeminiModelCapabilities.requestReasoningCapabilities(modelId) else null

    val selectedReasoningEfforts = remember(selectedReasoningEffortNames) {
        selectedReasoningEffortNames.mapNotNull { name ->
            ReasoningEffort.entries.firstOrNull { it.name == name }
        }.toSet()
    }
    fun updateSelectedReasoningEfforts(efforts: Set<ReasoningEffort>) {
        onDraftChange(draft.copy(
            reasoningOverrideActive = true,
            selectedReasoningEffortNames = efforts.mapTo(mutableSetOf()) { it.name },
        ))
    }

    fun resetAutomaticReasoning() {
        onDraftChange(draft.copy(
            reasoningOverrideActive = false,
            reasoningEnabled = model.reasoning == true,
            selectedReasoningEffortNames = (model.reasoningCapabilities?.selectableEfforts.orEmpty() + ReasoningEffort.DEFAULT)
                .mapTo(mutableSetOf()) { it.name },
        ))
    }

    EtaOverlayDialog(
        show = true,
        title = if (isNew) context.getString(R.string.page_add_model_532a64) else context.getString(R.string.page_edit_model_29e31e),
        onDismissRequest = { if (!isSaving) onDismiss() },
    ) {
        Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .modelDialogScrollableBody()
                    .scrollEndHaptic()
                    .verticalScroll(rememberScrollState()),
            ) {
                ProviderFieldHeading(stringResource(R.string.eta_taste_provider_model_identity), Modifier.padding(bottom = 12.dp))
                TextField(
                    value = displayName,
                    onValueChange = { onDraftChange(draft.copy(displayName = it)) },
                    label = stringResource(R.string.ui_display_name_ed16be),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextField(
                    value = modelId,
                    onValueChange = { onDraftChange(draft.copy(modelId = it)) },
                    label = "Model ID",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(24.dp))
                ProviderFieldHeading(stringResource(R.string.eta_taste_provider_context_title), Modifier.padding(bottom = 12.dp))
                TextField(
                    value = contextWindowOverrideText,
                    onValueChange = { value -> onDraftChange(draft.copy(contextWindowOverrideText = value.filter(Char::isDigit))) },
                    label = stringResource(R.string.ui_context_length_tokens_227860),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(contextBudgetRequester)
                        .onGloballyPositioned { contextBudgetPlaced = true }
                        .testTag("settings_model_context_budget"),
                )
                val contextValue = contextWindowOverrideText.toIntOrNull()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    contextWindowPresets.forEach { preset ->
                        EtaChoiceChip(
                            text = formatCompactTokenCount(preset),
                            selected = contextValue == preset,
                            onClick = { onDraftChange(draft.copy(contextWindowOverrideText = preset.toString())) },
                            enabled = !isSaving,
                        )
                    }
                }
                Text(
                    text = when {
                        contextWindowOverrideText.isBlank() ->
                            stringResource(R.string.provider_context_window_hint)
                        contextError != null ->
                            stringResource(R.string.provider_context_window_invalid)
                        contextValue != null && contextValue !in contextWindowPresets ->
                            stringResource(R.string.provider_context_window_value, formatCompactTokenCount(contextValue))
                        else -> stringResource(R.string.provider_context_window_usage)
                    },
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    color = if (contextError != null && contextWindowOverrideText.isNotBlank()) {
                        StatusError
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                // 弹窗内不再套卡片：卡片与弹窗同色看不出边界，内边距只会让这一段错开左缘。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isSaving && geminiCapabilities == null) {
                            onDraftChange(draft.copy(reasoningOverrideActive = true, reasoningEnabled = !reasoningEnabled))
                        }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (geminiCapabilities != null && !geminiCapabilities.mandatory) "思考档位使用 Default"
                                else stringResource(R.string.ui_support_thinking_5b9e4c),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (geminiCapabilities != null) {
                                if (geminiCapabilities.mandatory) "该模型必须思考，不支持 Off；Default 使用模型默认档位。"
                                else "尚未确认该模型的思考档位；仅使用 Default，不发送自定义思考档位。"
                            } else if (reasoningOverrideActive) {
                                if (inferredCapabilities != null) {
                                    "档位按模型名推断（非官方元数据）；请按网关实际能力核对后再保存。"
                                } else {
                                    stringResource(R.string.page_covered_model_automatic_capabilities_3fa7d4)
                                }
                            } else {
                                stringResource(
                                    if (model.reasoning == true) {
                                        R.string.provider_auto_reasoning_detected
                                    } else {
                                        R.string.provider_auto_reasoning_unknown
                                    },
                                )
                            },
                            style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    EtaSwitch(
                        checked = geminiCapabilities != null || reasoningEnabled,
                        onCheckedChange = { enabled ->
                            onDraftChange(draft.copy(reasoningOverrideActive = true, reasoningEnabled = enabled))
                        },
                        enabled = !isSaving && geminiCapabilities == null,
                    )
                }
                if (geminiCapabilities != null || reasoningEnabled) {
                    // Default 始终可用（交给模型或 Provider 决定），不作为可选项展示。
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        (geminiCapabilities?.supportedEfforts ?: editableReasoningEfforts).forEach { effort ->
                            val checked = geminiCapabilities != null || effort in selectedReasoningEfforts
                            EtaChoiceChip(
                                text = effort.displayName,
                                selected = checked,
                                onClick = {
                                    updateSelectedReasoningEfforts(if (checked) {
                                        selectedReasoningEfforts - effort
                                    } else {
                                        selectedReasoningEfforts + effort
                                    })
                                },
                                enabled = !isSaving && geminiCapabilities == null,
                            )
                        }
                    }
                }
                Text(
                    text = if (nativeGemini) "Gemini 原生连接只发送已确认支持的思考档位。"
                        else stringResource(R.string.ui_only_check_the_ranges_actually_supported_by_the_mode_2c343d),
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
                Spacer(modifier = Modifier.height(16.dp))
                EtaPreferenceDivider(hasLeading = false)
                Spacer(modifier = Modifier.height(12.dp))
                // 图片能力覆盖与来源；真实网络探针在相邻独立面板中显式执行，不改变覆盖值。
                val visionPreview = draft.visionPreview(model)
                ModelVisionCapabilityPanel(
                    visionOverride = draft.visionOverride,
                    effectiveVision = visionPreview.effectiveVision,
                    source = visionPreview.visionCapabilitySource,
                    providerId = providerId,
                    modelId = draft.modelId.trim(),
                    onOverrideChange = { override ->
                        if (!isSaving) onDraftChange(draft.copy(visionOverride = override))
                    },
                )
                Spacer(modifier = Modifier.height(16.dp))
                EtaPreferenceDivider(hasLeading = false)
                Spacer(modifier = Modifier.height(12.dp))
                ModelCapabilityProvenancePanel(visionPreview)
                Spacer(modifier = Modifier.height(24.dp))
                ModelCapabilityProbePanel(
                    provider = probeProvider,
                    entryId = model.id,
                    draftApiModelId = draft.modelId.trim(),
                    enabled = !isSaving && !draft.isNew,
                )
                Spacer(modifier = Modifier.height(16.dp))
                EtaPreferenceDivider(hasLeading = false)
                Spacer(modifier = Modifier.height(12.dp))
                VisionRoutingPanel(providerId, model.id, !isSaving && !draft.isNew && draft.modelId.trim() == model.modelId.trim())
                Spacer(modifier = Modifier.height(16.dp))
                EtaPreferenceDivider(hasLeading = false)
                Spacer(modifier = Modifier.height(12.dp))
                // 重试策略（ETA09）：全局策略，保存即同步到 Hook 远端；独立于模型的「保存」按钮。
                ModelRetryPolicyPanel(
                    state = rememberRetryInputState(),
                    enabled = !isSaving,
                )
                error?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                        color = StatusError,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (reasoningOverrideActive || onDelete != null) {
                    // 次要操作换行承接大字体，并保留独立触控区域。
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp).offset(x = (-4).dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (reasoningOverrideActive) {
                            Text(
                                text = stringResource(R.string.ui_restore_automatic_8d4e1e),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(
                                        enabled = !isSaving,
                                        onClick = ::resetAutomaticReasoning,
                                    )
                                    .sizeIn(minHeight = 48.dp)
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                            )
                        }
                        onDelete?.let { delete ->
                            Text(
                                text = stringResource(R.string.ui_delete_model_cf24da),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isSaving, onClick = delete)
                                    .sizeIn(minHeight = 48.dp)
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
        MiuixDialogActions(
            confirmText = if (isSaving) context.getString(R.string.page_saving_d70d42) else context.getString(R.string.page_save_fadf24),
            confirmEnabled = !isSaving &&
                displayName.isNotBlank() &&
                modelId.isNotBlank() &&
                contextError == null,
            cancelEnabled = !isSaving,
            onCancel = onDismiss,
            onConfirm = { onSubmit(draft.toModel(model, nativeGemini, borrowedVendor)) },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
private fun capabilityTags(model: Model): List<String> {
    val context = LocalContext.current
    return buildList {
    add(
        model.effectiveContextWindow?.let { contextWindow ->
            stringResource(
                R.string.provider_context_tag,
                formatCompactTokenCount(contextWindow),
            )
        } ?: context.getString(R.string.page_context_unknown_b6ae7b)
    )
    if (model.supportsReasoning) add(context.getString(R.string.page_support_thinking_5b9e4c))
    }
}


/** Explicit saved-entry selection; opening this panel never invokes a model. */
@Composable
internal fun VisionRoutingPanel(
    providerId: String,
    entryId: String,
    enabled: Boolean,
    repositoryOverride: io.github.mangi.eta.data.repository.VisionRoutingRepository? = null,
) {
    val repository = remember(repositoryOverride) {
        repositoryOverride ?: io.github.mangi.eta.data.repository.VisionRoutingRepository.default()
    }
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<io.github.mangi.eta.data.repository.VisionRoutingSelection?>(null) }
    var target by remember { mutableStateOf<io.github.mangi.eta.agent.model.AgentModelClient.ModelConfig?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(repository) {
        val binding = repository.observeSelection { scope.launch { version += 1 } }
        onDispose { binding.close() }
    }
    LaunchedEffect(repository, providerId, entryId, version) {
        selected = repository.selection()
        target = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repository.currentTarget() }
    }
    Text(stringResource(R.string.vision_router_title), style = MiuixTheme.textStyles.subtitle)
    Text(stringResource(R.string.vision_router_details), style = MiuixTheme.textStyles.footnote2)
    Text(
        when {
            selected == null -> stringResource(R.string.vision_router_off)
            target?.visionSupport != true -> stringResource(R.string.vision_router_unavailable)
            else -> stringResource(R.string.vision_router_target, target!!.providerName, target!!.model,
                selected!!.providerId, selected!!.entryId)
        },
        style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
    )
    io.github.mangi.eta.ui.components.EtaTextButton(
        text = stringResource(R.string.vision_router_use_current),
        enabled = enabled && !busy,
        onClick = {
            busy = true
            scope.launch {
                try {
                    failed = !kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repository.select(providerId, entryId) }
                    version += 1
                } finally { busy = false }
            }
        },
    )
    io.github.mangi.eta.ui.components.EtaTextButton(
        text = stringResource(R.string.vision_router_clear),
        enabled = !busy && selected != null,
        onClick = { failed = !repository.clear(); version += 1 },
    )
    if (failed) Text(stringResource(R.string.vision_router_save_failed), style = MiuixTheme.textStyles.footnote2)
}
