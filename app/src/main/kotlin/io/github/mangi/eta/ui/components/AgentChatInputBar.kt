package io.github.mangi.eta.ui.components

import io.github.mangi.eta.ui.voice.SpeechDictationButton
import io.github.mangi.eta.ui.voice.SpeechInputFeedback
import io.github.mangi.eta.ui.voice.rememberSpeechInput
import androidx.compose.ui.text.TextRange
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.subagent.SubagentRunRegistry
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.eta.ui.app.ChatDraftStore
import io.github.mangi.eta.ui.model.AgentCommand
import io.github.mangi.eta.ui.model.AgentPaletteEntry
import io.github.mangi.eta.ui.model.CommandPaletteUi
import io.github.mangi.eta.ui.model.commandPaletteEntries
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.StepUsageRow
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.AgentSendIntent
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.filterAgentCommands
import io.github.mangi.eta.ui.model.ToolToggleItem
import io.github.mangi.eta.ui.model.ToolAccessUiState
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

private val SendButtonVisualSize = ChatInputActionIconSize
private val SendIconSize = 16.dp
private val StopIconSize = 10.dp
private val ThinkingIconSize = 21.dp
private val InputContainerShape = RoundedCornerShape(20.dp)

/** 速度胶囊低于这个宽度就整枚收起，宁可没有，也不去挤右边的发送按钮。 */
private val SpeedCapsuleMinWidth = 72.dp

/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AgentChatInputBar(
    input: String,
    modifier: Modifier = Modifier,
    /** 草稿键（会话 id）：未发送的输入按它单独存，切走再回来文字还在。 */
    draftKey: String? = null,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    /** 逐步骤用量（每条助手消息携带的单轮实测值），空列表时面板不显示该区块。 */
    contextUsageSteps: List<StepUsageRow> = emptyList(),
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onSubmit: (String) -> Unit,
    /** 无模型时仅由上层严格分流器放行单用途本地指令，复杂文本继续保持原禁用规则。 */
    allowLocalSubmit: (String) -> Boolean = { false },
    onInterruptAndSubmit: (String) -> Unit = onSubmit,
    onQueueMessage: (String) -> Unit = {},
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    isPaused: Boolean = false,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    /** 未接入模型时，提示条上的「去接入」：跳到模型服务页。 */
    onOpenModelProviders: () -> Unit = {},
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    /** 可用的斜杠命令；为空时输入框不弹命令面板。 */
    commands: List<AgentCommand> = emptyList(),
    /** 命令主动展开的面板（/help、/skills、/model）；非空时无视输入前缀一直显示。 */
    pinnedPalette: CommandPaletteUi? = null,
    onPickPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    onClosePalette: () -> Unit = {},
    /** 长按条目看完整描述。 */
    onLongPressPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    /** 有结果卡在显示时收起面板，避免两块浮层摞在一起。 */
    suppressPalette: Boolean = false,
    /** 命令执行后由业务状态递增，用来清掉本地输入框里的命令原文。 */
    inputResetToken: Long = 0,
    /** @ 引用：可选的历史消息与已选中的引用。 */
    referenceCandidates: List<MessageReferenceUi> = emptyList(),
    pendingMessageRefs: List<MessageReferenceUi>,
    onAttachReference: (MessageReferenceUi) -> Unit,
    onRemoveReference: (String) -> Unit,
    /** MCP 与技能的开关状态；为空时不显示这两个入口。 */
    toolAccess: ToolAccessUiState,
    onRefreshToolAccess: () -> Unit,
    onToggleTool: (ToolToggleItem, Boolean) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val enterToSendEnabled = LocalAppearanceSettings.current.enterToSendEnabled
    val focusRequester = remember { FocusRequester() }
    // 3.5.2：聚焦时给输入容器点一圈品牌渐变光晕；只读焦点状态，不参与任何提交逻辑。
    var inputFocused by remember { mutableStateOf(false) }
    var sendIntent by remember(draftKey) { mutableStateOf(AgentSendIntent.WAIT_FOR_CURRENT_RUN) }
    val sendModeDescription = if (isStreaming && !isEditingMessage) {
        agentSendIntentLabel(sendIntent)
    } else {
        stringResource(R.string.chat_send)
    }
    val focusGlowProgress by animateFloatAsState(
        targetValue = if (inputFocused) 1f else 0f,
        animationSpec = tween(durationMillis = EtaDesign.Motion.MEDIUM_MS, easing = EtaDesign.Motion.Standard),
        label = "input_focus_glow",
    )
    val trackedDraftKey = draftKey ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY.takeIf { pendingImages.isNotEmpty() }
    val currentInputResetToken by rememberUpdatedState(inputResetToken)
    val textFieldState = rememberTextFieldState(
        initialText = input.ifEmpty { trackedDraftKey?.let(AgentInputDrafts::get).orEmpty() },
    )
    // 命令面板只看本地输入：把每个字符推回业务状态会拖着聊天舞台重组，这里用派生状态解耦。
    LaunchedEffect(inputResetToken) {
        if (inputResetToken > 0) textFieldState.clearText()
    }
    val typedText by remember { derivedStateOf { textFieldState.text.toString() } }
    val editingAtConsumption by rememberUpdatedState(isEditingMessage)
    val acceptedEditExit = remember(textFieldState) { booleanArrayOf(false) }
    val commandMatches = remember(typedText, commands) { filterAgentCommands(typedText, commands) }
    val prefixEntries = remember(commandMatches) { commandPaletteEntries(commandMatches) }
    val paletteEntries = pinnedPalette?.entries ?: prefixEntries
    val paletteVisible = !suppressPalette && (
        (pinnedPalette?.entries?.isNotEmpty() == true) ||
            (typedText.startsWith("/") && prefixEntries.isNotEmpty())
        )
    // 主动展开的面板遇到普通输入（不是新的斜杠命令）就让位，别挡着打字。
    LaunchedEffect(pinnedPalette, typedText) {
        if (pinnedPalette != null && typedText.isNotBlank() && !typedText.startsWith("/")) {
            onClosePalette()
        }
    }
    // 行首或空格后的 @ 才当引用触发，避免邮箱、@用户名 之类误伤。
    val mentionQuery = remember(typedText) {
        MentionQueryRegex.find(typedText)?.groupValues?.get(2)
    }
    fun clearMentionToken() {
        val current = textFieldState.text.toString()
        val at = current.lastIndexOf('@')
        if (at >= 0) {
            textFieldState.edit {
                replace(at, length, "")
                selection = TextRange(at)
            }
        }
    }
    // 省掉的开销：候选匹配只在 @ 面板真正参与组合时才计算。原来这里用
    // remember(mentionQuery, referenceCandidates) 无条件求值，流式期间
    // referenceCandidates 每个增量都变，即使面板关着也要对 80 条候选（每条最多
    // 4000 字正文）跑一遍 contains(ignoreCase = true) 并新建结果列表。
    // 现在投影下沉到面板的 AnimatedVisibility 内容里：面板完全消失后零计算，
    // 退出动画期间仍按旧逻辑重算，视觉与交互完全一致。
    val mentionProjection = remember { arrayOfNulls<MentionMatchesProjection>(1) }
    // 内存百分比从顶栏搬到这里：顶栏太挤，输入框右上角更顺手，点开就是内存面板。
    val memoryContext = LocalContext.current
    var memoryUsage by remember { mutableStateOf(readMemoryUsage(memoryContext)) }
    var showMemorySheet by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showToolSheet by remember { mutableStateOf(false) }
    LaunchedEffect(memoryContext) {
        while (true) {
            memoryUsage = readMemoryUsage(memoryContext)
            kotlinx.coroutines.delay(5_000)
        }
    }
    val draftContext = LocalContext.current
    if (trackedDraftKey != null) {
        DisposableEffect(textFieldState, trackedDraftKey, inputResetToken) {
            val boundResetToken = inputResetToken
            val editor = AgentInputDrafts.registerEditor(
                key = trackedDraftKey,
                persist = { text ->
                    if (draftKey != null) ChatDraftStore.save(draftContext, draftKey, text)
                },
                consumeText = { expectedText ->
                    if (textFieldState.text.toString() != expectedText) {
                        false
                    } else {
                        textFieldState.clearText()
                        if (editingAtConsumption) acceptedEditExit[0] = true
                        true
                    }
                },
                // Acceptance can remove the image/key before its clearing effect runs.
                // The retiring binding must flush an accepted draft as empty.
                readText = {
                    if (currentInputResetToken != boundResetToken) "" else textFieldState.text.toString()
                },
            )
            onDispose { editor.close() }
        }
        // Keep typing local, including a new conversation awaiting image admission.
        LaunchedEffect(textFieldState, trackedDraftKey) {
            snapshotFlow { textFieldState.text.toString() }
                .collect { text ->
                    AgentInputDrafts.set(trackedDraftKey, text)
                    if (draftKey != null) ChatDraftStore.save(draftContext, draftKey, text)
                }
        }
    }
    // 外部塞进来的文字（分享到 Eta 等）：直接灌进当前文本框，不依赖草稿键。
    val inputInjectVersion = AgentInputDrafts.injectVersion
    LaunchedEffect(inputInjectVersion) {
        if (inputInjectVersion == 0) return@LaunchedEffect
        val injected = AgentInputDrafts.takeInjection() ?: return@LaunchedEffect
        if (injected == textFieldState.text.toString()) return@LaunchedEffect
        textFieldState.edit {
            val range = selection
            replace(range.min, range.max, injected)
            selection = TextRange(range.min + injected.length)
        }
    }
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    var previewImageIndex by remember { mutableStateOf<Int?>(null) }
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val dictation = rememberSpeechInput { recognized ->
        textFieldState.edit {
            val range = selection
            replace(range.min, range.max, recognized)
            selection = TextRange(range.min + recognized.length)
        }
    }
    LaunchedEffect(isEditingMessage, recognitionEnabled) { dictation.cancel() }
    var wasEditingMessage by remember { mutableStateOf(isEditingMessage) }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    // 草稿仍只在本地 TextFieldState 中读取；本地命令放行不伪造已接入的模型状态。
    val modelReady = modelPickerState.hasUsableModel
    // 只把「能不能发」这个布尔暴露给 body：正文变化只在它翻转时才让输入栏重组，
    // 逐字输入期间排队条、附件、模型选择器与命令面板都不必重执行。
    val canSend by remember(
        modelReady,
        isStreaming,
        isCompacting,
        isEditingMessage,
        pendingImages,
        pendingFileReferences,
        pendingMessageRefs,
    ) {
        derivedStateOf {
            (modelReady && (
                textFieldState.text.isNotBlank() ||
                    pendingImages.isNotEmpty() ||
                    pendingFileReferences.isNotEmpty()
                )) || (!isStreaming && !isCompacting && !isEditingMessage &&
                pendingImages.isEmpty() && pendingFileReferences.isEmpty() &&
                pendingMessageRefs.isEmpty() && allowLocalSubmit(textFieldState.text.toString()))
        }
    }
    val density = LocalDensity.current
    // 占位文字只在「有字 / 没字」翻转时切换，逐字输入不重排输入框这一组。
    val draftBlank by remember { derivedStateOf { textFieldState.text.isBlank() } }
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    var inputContainerTopPx by remember { mutableIntStateOf(0) }
    val thinkingPopupMaxHeight = with(density) {
        (inputContainerTopPx - statusBarTopPx).coerceAtLeast(0).toDp()
    }.minus(ChatInputPopupMargin * 2)
        .coerceAtLeast(ListPopupDefaults.MinPopupHeight)

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        // 图片编辑已在接受时同步消费；退出编辑的旧 effect 不再覆盖其后输入的新草稿。
        // 取消编辑没有消费标记，仍恢复 previousInput；显式版本更新仍优先。
        val consumedEditExit = wasEditingMessage && !isEditingMessage &&
            acceptedEditExit[0] && !versionChanged
        if ((isEditingMessage || wasEditingMessage || versionChanged) && !consumedEditExit) {
            textFieldState.setTextAndPlaceCursorAtEnd(input)
        }
        if (!isEditingMessage) acceptedEditExit[0] = false
        if (isEditingMessage || (versionChanged && input.isNotEmpty())) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        wasEditingMessage = isEditingMessage
        syncedVersion = inputSyncVersion
    }

    // 点缩略图放大预览（与会话内图片预览同一套浮层）。
    previewImageIndex?.let { index ->
        ImagePreviewOverlay(
            images = pendingImages.map { it.dataUrl },
            initialIndex = index,
            onDismiss = { previewImageIndex = null },
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        if (recognitionEnabled) SpeechInputFeedback(dictation)
        if (!modelReady) {
            // 常驻，不自动消失：等用户真的接入了模型，hasUsableModel 变 true 才从这里移除。
            InlineAlert(
                text = "还没有可用的模型，消息发不出去",
                actionLabel = "去接入",
                onAction = onOpenModelProviders,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            EtaQueuedMessageStrip(
                items = queuedMessages,
                onSendNow = onSteerQueuedMessage,
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(160)),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(160)),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                onPreviewImage = { index -> previewImageIndex = index },
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Text(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                // 与输入框内正文同一起点（容器 10dp + 文本 8dp）。
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
            )
        }

        if (pendingMessageRefs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pendingMessageRefs.forEach { reference ->
                    ReferenceChip(reference = reference, onRemove = { onRemoveReference(reference.messageId) })
                }
            }
        }

        AnimatedVisibility(
            visible = mentionQuery != null && referenceCandidates.isNotEmpty(),
            enter = fadeIn(tween(140)) + expandVertically(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            // 候选匹配只在面板参与组合时求值：面板收起后不再随流式增量重算。
            val mentionMatches = remember(mentionQuery, referenceCandidates) {
                projectMentionMatches(
                    candidates = referenceCandidates,
                    query = mentionQuery?.trim().orEmpty(),
                    limit = MentionPanelLimit,
                    previous = mentionProjection[0],
                ).also { mentionProjection[0] = it }.matches
            }
            AgentMentionPanel(
                query = mentionQuery.orEmpty(),
                onQueryChange = { next ->
                    // 面板里的输入直接回写正文的 @ 片段，保持单一文本来源。
                    val current = textFieldState.text.toString()
                    val at = current.lastIndexOf('@')
                    if (at >= 0) {
                        textFieldState.edit {
                            replace(at + 1, current.length, next)
                            selection = TextRange(at + 1 + next.length)
                        }
                    }
                },
                candidates = mentionMatches,
                selectedIds = pendingMessageRefs.map { it.messageId }.toSet(),
                onClose = { clearMentionToken() },
                onPick = { reference ->
                    val current = textFieldState.text.toString()
                    val at = current.lastIndexOf('@')
                    if (at >= 0) {
                        textFieldState.edit {
                            replace(0, length, current.substring(0, at))
                            selection = TextRange(at)
                        }
                    }
                    onAttachReference(reference)
                },
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = paletteVisible,
            enter = fadeIn(tween(140)) + expandVertically(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            AgentCommandPalette(
                entries = paletteEntries,
                onPick = { entry -> onPickPaletteEntry(entry) },
                title = pinnedPalette?.title,
                onClose = pinnedPalette?.let { onClosePalette },
                // 与 @ 面板同思路：固定上限。用「输入框上沿」测出来的空间当上限会自我正反馈，
                // 面板越高、输入框越往上、量到的空间越大，最后把输入框挤到键盘后面。
                maxHeight = CommandPaletteHeightLimit,
                onLongPressEntry = onLongPressPaletteEntry,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        // 有子智能体在跑时，输入框上方出现「发给」目标；选中后发送只投给它，不进父对话流。
        var liveSubagentIds by remember { mutableStateOf<List<String>>(emptyList()) }
        var selectedSubagent by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            while (true) {
                liveSubagentIds = SubagentRunRegistry.liveIds(draftKey)
                delay(1000)
            }
        }

        fun submitToTarget(text: String) {
            val target = selectedSubagent?.takeIf { it in liveSubagentIds }
            when {
                isEditingMessage -> onSubmit(text)
                target != null -> SubagentRunRegistry.steer(target, text)
                !isStreaming -> onSubmit(text)
                sendIntent == AgentSendIntent.WAIT_FOR_CURRENT_RUN -> onQueueMessage(text)
                sendIntent == AgentSendIntent.STOP_AND_SEND_NOW -> onInterruptAndSubmit(text)
                else -> onSubmit(text)
            }
        }

        fun submitLocalDraft(submit: (String) -> Unit) {
            val submittedText = textFieldState.text.toString()
            if (pendingImages.isNotEmpty()) {
                // Admission may suspend: publish the click snapshot without clearing visible text.
                AgentInputDrafts.set(draftKey ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY, submittedText)
                if (draftKey != null) ChatDraftStore.save(draftContext, draftKey, submittedText)
            } else {
                textFieldState.clearText()
            }
            submit(submittedText)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    inputContainerTopPx = coordinates.positionInWindow().y.roundToInt()
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dropShadow(
                        shape = InputContainerShape,
                        shadow = Shadow(
                            radius = 8.dp,
                            color = Color.Black,
                            alpha = 0.08f,
                        ),
                    )
                    .squircleSurface(
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        cornerRadius = 20.dp,
                    )
                    .squircleBorder(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        cornerRadius = 20.dp,
                    )
                    .focusGlow(progress = { focusGlowProgress }, radius = EtaDesign.Radius.MD)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (liveSubagentIds.isNotEmpty()) {
                    val current = selectedSubagent?.takeIf { it in liveSubagentIds }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val options = buildList {
                            add(null to "父 Agent")
                            liveSubagentIds.take(3).forEach { id -> add(id to id.takeLast(6)) }
                        }
                        options.forEach { (id, label) ->
                            val active = current == id
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (active) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MiuixTheme.colorScheme.surfaceContainerHigh
                                        },
                                    )
                                    .clickable { selectedSubagent = id }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = if (active) {
                                        MiuixTheme.colorScheme.onPrimary
                                    } else {
                                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                                    },
                                )
                            }
                        }
                    }
                }
                // @ 引用面板 / 命令面板打开时收起这行状态，别让它压住输入内容。
                val mentionPanelOpen = mentionQuery != null && referenceCandidates.isNotEmpty()
                if (!mentionPanelOpen && !paletteVisible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    // 入口常驻：数据还没加载完时也要能点开看，否则会像“功能没生效”。
                    run {
                        Text(
                            text = if (toolAccess.mcpItems.isEmpty()) {
                                stringResource(R.string.tool_access_mcp_chip_plain)
                            } else if (toolAccess.mcpEnabled == 0) {
                                stringResource(R.string.tool_access_mcp_chip_off)
                            } else {
                                stringResource(
                                    R.string.tool_access_mcp_chip,
                                    toolAccess.mcpEnabled,
                                    toolAccess.mcpItems.size,
                                )
                            },
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .clickable { showToolSheet = true }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                        Text(
                            text = if (toolAccess.skillItems.isEmpty()) {
                                stringResource(R.string.tool_access_skill_chip_plain)
                            } else {
                                stringResource(R.string.tool_access_skill_chip, toolAccess.skillEnabled)
                            },
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .clickable { showToolSheet = true }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.memory_inline_label, memoryUsage.usedPercent),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .clickable { showMemorySheet = true }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                }
                MemoryUsageSheet(show = showMemorySheet, onDismiss = { showMemorySheet = false })
                ContextUsageSheet(
                    show = showContextSheet,
                    usage = contextUsage,
                    canCompact = canCompactContext && !isStreaming,
                    onCompact = onCompactContext,
                    onDismiss = { showContextSheet = false },
                    steps = contextUsageSteps,
                )
                ToolAccessSheet(
                    show = showToolSheet,
                    state = toolAccess,
                    onRefresh = onRefreshToolAccess,
                    onToggle = onToggleTool,
                    onDismiss = { showToolSheet = false },
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 40.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    // 占位文字与输入正文共用同一行高，首字输入时基线不跳动。
                    val inputTextStyle = MiuixTheme.textStyles.body1.copy(lineHeight = 22.sp)
                    val character = LocalRoleplayChat.current
                    if (draftBlank) {
                        Text(
                            text = when {
                                // 角色对话的占位文字跟随角色，避免“交给 Eta”打断沉浸感。
                                character != null && isStreaming ->
                                    stringResource(R.string.chat_character_typing, character.characterName)
                                character != null -> stringResource(R.string.chat_character_input_hint, character.characterName)
                                isStreaming && isPaused -> stringResource(R.string.chat_eta_paused)
                                isStreaming -> stringResource(R.string.chat_eta_working)
                                else -> stringResource(R.string.chat_input_hint)
                            },
                            style = inputTextStyle,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    BasicTextField(
                        state = textFieldState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_chat_input")
                            .focusRequester(focusRequester)
                            .onFocusChanged { inputFocused = it.isFocused }
                            .onPreviewKeyEvent { keyEvent ->
                                if (enterToSendEnabled &&
                                    keyEvent.type == KeyEventType.KeyDown &&
                                    (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                    !keyEvent.isShiftPressed &&
                                    !keyEvent.isCtrlPressed &&
                                    !keyEvent.isAltPressed
                                ) {
                                    if (canSend) {
                                        dictation.cancel()
                                        submitLocalDraft(::submitToTarget)
                                    }
                                    true
                                } else {
                                    false
                                }
                            },
                        keyboardOptions = KeyboardOptions(
                            imeAction = if (enterToSendEnabled) ImeAction.Send else ImeAction.Default,
                        ),
                        onKeyboardAction = if (enterToSendEnabled) {
                            {
                                if (canSend) {
                                    dictation.cancel()
                                    submitLocalDraft(::submitToTarget)
                                }
                            }
                        } else {
                            null
                        },
                        textStyle = inputTextStyle.copy(color = MiuixTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                        lineLimits = TextFieldLineLimits.MultiLine(
                            minHeightInLines = 1,
                            maxHeightInLines = 6,
                        ),
                    )
                }

                if (!isEditingMessage) {
                    AgentSendModePicker(
                        intent = sendIntent,
                        onIntentChange = { sendIntent = it },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 左侧组：附件、输出速度、思考档位。整组只吃「右侧组排完之后剩下的」宽度，
                    // 于是右侧的上下文环 / 模型 / 暂停 / 停止 / 发送永远守得住自己的位置。
                    Row(
                        modifier = Modifier.weight(1f, fill = true),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isEditingMessage) {
                            IconButton(
                                onClick = onCancelMessageEdit,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                    modifier = Modifier.size(ChatInputActionIconSize),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        } else {
                            AgentAttachmentPickerButton(
                                popupAnchorTopPx = inputContainerTopPx,
                                popupMaxHeight = thinkingPopupMaxHeight,
                                onAttachImage = onAttachImage,
                                onAttachFiles = onAttachFiles,
                                onAttachFolder = onAttachFolder,
                                onAttachFilePath = onAttachFilePath,
                            )


                            if (availableReasoningEfforts.isNotEmpty()) {
                                ThinkingEffortChip(
                                    effort = reasoningEffort,
                                    options = availableReasoningEfforts,
                                    enabled = !isStreaming,
                                    popupAnchorTopPx = inputContainerTopPx,
                                    popupMaxHeight = thinkingPopupMaxHeight,
                                    onEffortChange = onReasoningEffortChange,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                        if (showContextUsage) {
                            AgentContextUsageButton(
                                usage = contextUsage,
                                onOpenPanel = { showContextSheet = true },
                            )

                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        if (recognitionEnabled) {
                            SpeechDictationButton(dictation, enabled = !isCompacting)
                            Spacer(modifier = Modifier.width(2.dp))
                        }

                        AgentModelPickerButton(
                            state = modelPickerState,
                            isStreaming = isStreaming,
                            popupAnchorTopPx = inputContainerTopPx,
                            popupMaxHeight = thinkingPopupMaxHeight,
                            onModelSelected = onModelSelected,
                        )

                        if (isStreaming) {
                            // 运行中保留独立暂停/停止入口；发送方式由上方可点击的三态选择器决定。
                            IconButton(
                                onClick = if (isPaused) onResume else onPause,
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = if (isPaused) {
                                        stringResource(R.string.overlay_resume)
                                    } else {
                                        stringResource(R.string.overlay_pause)
                                    },
                                    modifier = Modifier.size(ChatInputActionIconSize),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                            IconButton(
                                onClick = onStop,
                                modifier = Modifier.testTag("agent_chat_stop"),
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.chat_stop),
                                    modifier = Modifier.size(ChatInputActionIconSize),
                                    tint = MiuixTheme.colorScheme.error,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(ChatInputActionSize)
                                    .testTag("agent_chat_send")
                                    .semantics { stateDescription = sendModeDescription }
                                    .combinedClickable(
                                        enabled = canSend,
                                        role = Role.Button,
                                        onClickLabel = sendModeDescription,
                                        onClick = {
                                            if (canSend) {
                                                dictation.cancel()
                                                submitLocalDraft(::submitToTarget)
                                            }
                                        },
                                        onLongClick = {
                                            if (canSend) {
                                                dictation.cancel()
                                                submitLocalDraft(onQueueMessage)
                                            }
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(SendButtonVisualSize)
                                        .clip(CircleShape)
                                        .background(if (canSend) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = stringResource(R.string.chat_send),
                                        modifier = Modifier.size(SendIconSize),
                                        tint = if (canSend) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (canSend) {
                                        dictation.cancel()
                                        submitLocalDraft(::submitToTarget)
                                    }
                                },
                                enabled = canSend,
                                modifier = Modifier
                                    .testTag("agent_chat_send")
                                    .semantics { stateDescription = sendModeDescription },
                                minWidth = ChatInputActionSize,
                                minHeight = ChatInputActionSize,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(SendButtonVisualSize)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = stringResource(R.string.chat_send),
                                        modifier = Modifier.size(SendIconSize),
                                        tint = MiuixTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                        }
                }
            }
        }
    }

}

/** 思考强度选择保持为单一图标，当前状态仅通过图标颜色表达。 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    enabled: Boolean,
    popupAnchorTopPx: Int,
    popupMaxHeight: Dp,
    onEffortChange: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    val active = effort != ReasoningEffort.OFF
    val menuEnabled = enabled && options.size > 1
    LaunchedEffect(menuEnabled) {
        if (!menuEnabled) showPopup = false
    }
    val popupPositionProvider = remember(popupAnchorTopPx) {
        InputPopupPositionProvider(popupAnchorTopPx)
    }
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            MiuixTheme.colorScheme.primary
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        },
        animationSpec = tween(durationMillis = 160),
        label = "thinking_content",
    )
    Box(modifier = modifier) {
        IconButton(
            onClick = { showPopup = true },
            enabled = menuEnabled,
            minWidth = ChatInputActionSize,
            minHeight = ChatInputActionSize,
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(R.drawable.ic_atom),
                contentDescription = stringResource(R.string.chat_reasoning_effort, effort.displayName),
                modifier = Modifier.size(ThinkingIconSize),
                tint = contentColor,
            )
        }
        WindowListPopup(
            show = showPopup && menuEnabled && popupAnchorTopPx > 0,
            popupPositionProvider = popupPositionProvider,
            alignment = PopupPositionProvider.Align.TopStart,
            onDismissRequest = { showPopup = false },
            maxHeight = popupMaxHeight,
        ) {
            val dismiss = LocalDismissState.current
            ListPopupColumn {
                options.forEachIndexed { index, option ->
                    DropdownImpl(
                        text = option.displayName,
                        optionSize = options.size,
                        isSelected = option == effort,
                        index = index,
                        onSelectedIndexChange = {
                            onEffortChange(option)
                            dismiss?.invoke()
                        },
                    )
                }
            }
        }
    }
}

/**
 * 横向跟随 Chip，竖向则避开整个输入面板；默认下拉定位只会避开 Chip 自身。
 */
@Composable
private fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    onPreviewImage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        images.forEachIndexed { index, image ->
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer)
                    .clickable { onPreviewImage(index) },
            ) {
                rememberDataUrlBitmap(image.dataUrl)?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 可见圆点保持小巧，触控区放大到右上角 32dp，避免误触缩略图。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(interactionSource = null, indication = null) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(11.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/** 引用面板一次最多显示多少条候选。 */
private const val MentionPanelLimit = 20

/**
 * @ 引用触发式：行首或空格后的 @，后面到行尾不能有空格或第二个 @，
 * 避免邮箱、@用户名 之类误伤。常量只编译一次，不再每个字符重建正则。
 */
private val MentionQueryRegex = Regex("(^|\\s)@([^\\s@]*)$")

/** 输入框上的引用 chip：显示序号、角色与删除。 */
@Composable
private fun ReferenceChip(reference: MessageReferenceUi, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .background(MiuixTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
            .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "#" + reference.sequence + (if (reference.fromUser) " 我" else " Eta"),
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = "×",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier
                .clickable(onClick = onRemove)
                .padding(horizontal = 4.dp),
        )
    }
}

/** 命令面板的高度上限：约 4 条（标题 + 两行描述），配合收起状态行后输入框始终可完整显示。 */
private val CommandPaletteHeightLimit = 200.dp
