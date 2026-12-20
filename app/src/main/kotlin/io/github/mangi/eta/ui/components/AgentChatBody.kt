package io.github.mangi.eta.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.browser.AgentBrowserSession
import io.github.mangi.eta.agent.display.dashboard.AgentConfirmGuard
import io.github.mangi.eta.agent.display.dashboard.ApprovalFollowUpDispatcher
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.agent.planning.TaskPlanStatus
import io.github.mangi.eta.ui.app.LocalBlurEnabled
import io.github.mangi.eta.ui.app.TaskPlanProjection
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.markdown.rich.DocumentRevisionStore
import io.github.mangi.eta.ui.markdown.rich.InteractiveFormStateStore
import io.github.mangi.eta.ui.markdown.rich.LocalRichMarkdownHost
import io.github.mangi.eta.ui.markdown.rich.RichMarkdownInteractionHost
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentCommand
import io.github.mangi.eta.ui.model.CommandConfirmUi
import io.github.mangi.eta.ui.model.CommandPaletteUi
import io.github.mangi.eta.ui.model.CommandResultUi
import io.github.mangi.eta.ui.model.HistoryScrollAction
import io.github.mangi.eta.ui.model.HistoryScrollSnapshot
import io.github.mangi.eta.ui.model.resolveHistoryScrollAction
import io.github.mangi.eta.ui.model.ChatQuickActionUiState
import io.github.mangi.eta.ui.model.AgentPaletteEntry
import io.github.mangi.eta.ui.model.ToolAccessUiState
import io.github.mangi.eta.ui.model.ToolToggleItem
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.MessageEditUiState
import io.github.mangi.eta.ui.model.SearchJumpUiState
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.ResumableRunUiState
import io.github.mangi.eta.ui.model.StepUsageRow
import io.github.mangi.eta.ui.model.StepUsageRowsCache
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.voice.SpeechAutoReadAloud
import io.github.mangi.eta.ui.voice.SpeechPlaybackHost
import kotlin.math.exp
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.IconButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 聊天主体：消息流 + 底部输入框。
 *
 * AI 对话使用正向时间线：第一条消息从对话区顶部开始，后续回复顺序向下追加。
 * 空 assistant 占位不参与布局，避免刚发送时出现一个无内容消息节点。
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AgentChatBody(
    messages: List<AgentChatMessageUi>,
    modifier: Modifier = Modifier,
    /** 关闭后隐藏思考过程（ThinkingMessageUi），只保留工具活动与最终回答。 */
    showReasoning: Boolean = true,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    input: String,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    messageEdit: MessageEditUiState?,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onSubmit: (String) -> Unit,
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
    onRemoveFileReference: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onRegenerateMessage: (String) -> Unit,
    onRegenerateWithModel: ((String) -> Unit)? = null,
    onTranslateMessage: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    messageRatings: Map<String, Boolean> = emptyMap(),
    onRateMessage: (String, Boolean) -> Unit = { _, _ -> },
    onSelectReplyCandidate: (String, Int) -> Unit,
    /** 从这条消息分出新会话；null 表示当前场景不给入口。 */
    onForkMessage: ((String) -> Unit)? = null,
    onSuggestionClick: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    /** 灵屏（虚拟屏）会话当前是否可接管：为 true 时聊天列会在输入框上方挂出接管面板。 */
    liveTakeoverAvailable: Boolean = false,
    /** 点面板进入手动接管；由调用方决定打开灵屏查看器还是别的入口。 */
    onRequestLiveTakeover: () -> Unit = {},
    /** 接管中点「返回对话」：先收起面板，再执行调用方的回落动作。 */
    onReturnToChat: () -> Unit = {},
    /** 跳到别的会话：点「另一个会话在等你回答」用。 */
    onOpenConversation: ((String) -> Unit)? = null,
    /** 空状态卡与输入框提示条上的「去接入」：跳到模型服务页。 */
    onOpenModelProviders: () -> Unit = {},
    characterName: String? = null,
    /** 草稿键（会话 id）：转给输入框，让未发送的文字按会话存下来。 */
    draftKey: String? = null,
    isDrawerOpen: Boolean = false,
    searchJump: SearchJumpUiState? = null,
    onSearchJumpConsumed: () -> Unit = {},
    resumableRun: ResumableRunUiState? = null,
    onResumeInterruptedRun: () -> Unit = {},
    onDismissInterruptedRun: () -> Unit = {},
    onContinueAnsweredQuestions: (String) -> Unit = {},
    /** 会话框上方的下拉小白条：上滑呼出会话导航。 */
    onOpenNavigator: () -> Unit = {},
    /** 斜杠命令与命令确认卡。 */
    commands: List<AgentCommand> = emptyList(),
    commandConfirm: CommandConfirmUi? = null,
    onConfirmCommand: () -> Unit = {},
    onDismissCommandConfirm: () -> Unit = {},
    /** 命令结果卡：/status、/effort、错误提示，停留到用户关掉。 */
    commandResult: CommandResultUi? = null,
    onDismissCommandResult: () -> Unit = {},
    quickAction: ChatQuickActionUiState? = null,
    onDismissQuickAction: (Long) -> Unit = {},
    onQuickActionRetry: (Long) -> Unit = {},
    onQuickActionRefresh: (Long) -> Unit = {},
    onQuickActionCityInput: (Long, String) -> Unit = { _, _ -> },
    onQuickActionCitySelected: (Long, Long) -> Unit = { _, _ -> },
    /** 命令主动展开的面板（/help、/skills、/model）。 */
    commandPalette: CommandPaletteUi? = null,
    onPickPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    onCloseCommandPalette: () -> Unit = {},
    onLongPressPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    inputResetToken: Long = 0,
    toolAccess: ToolAccessUiState,
    referenceCandidates: List<MessageReferenceUi> = emptyList(),
    pendingMessageRefs: List<MessageReferenceUi>,
    onAttachReference: (MessageReferenceUi) -> Unit,
    onRemoveReference: (String) -> Unit,
    onRefreshToolAccess: () -> Unit,
    onToggleTool: (ToolToggleItem, Boolean) -> Unit,
    taskPlanSnapshot: TaskPlanSnapshot? = null,
    taskPlanRunId: String? = null,
    canLoadEarlierMessages: Boolean = false,
    onLoadEarlierMessages: () -> Unit = {},
) {
    val taskPlan = remember(taskPlanSnapshot, taskPlanRunId, messages) {
        TaskPlanProjection.project(taskPlanSnapshot, taskPlanRunId, messages)
    }
    val scrollState = rememberLazyListState()
    // 可 @ 引用的消息：只取有正文的用户／助手消息，序号按消息流位置给。
    // 流式期间 messages 每个增量都是新列表，这里必须只做「尾部 N 条」的活：
    // 从后往前收集到上限就停，再翻回正序，结果与「全量映射后 takeLast」完全一致。
    //
    // 省掉的开销：投影按消息实例复用候选，流式追加时不再对尾部最多 80 条正文
    // 各跑一次 Regex("\\s+") 全段替换（每条可能是几万字）；预览也只扫描产出
    // 60 字所需的前缀。候选全部未变时返回同一个列表实例，输入框据此跳过重组。
    val referenceCandidateProjection = remember { arrayOfNulls<ReferenceCandidatesProjection>(1) }
    val referenceCandidates = remember(messages) {
        projectReferenceCandidates(
            messages = messages,
            limit = REFERENCE_CANDIDATE_LIMIT,
            previous = referenceCandidateProjection[0],
        ).also { referenceCandidateProjection[0] = it }.candidates
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isKeyboardVisible = imeBottomPx > 0
    // 灵屏接管面板：可用性由调用方给出；收起状态按会话记忆，灵屏不可用时自动复位，
    // 这样下一次有灵屏会话时入口会重新出现，不用用户手动找回。
    var takeoverCollapsed by remember { mutableStateOf(false) }
    LaunchedEffect(liveTakeoverAvailable) {
        if (!liveTakeoverAvailable) takeoverCollapsed = false
    }
    val takeoverConfiguration = LocalConfiguration.current
    val takeoverState = LiveScreenTakeoverPolicy.resolve(
        available = liveTakeoverAvailable,
        // 这里的 available 就是「灵屏会话活着」。是否已经在查看器里接管由查看器自己管，
        // 聊天页只作为入口：点开就跳查看器，回来仍是入口卡片，避免误显示「接管中」。
        sessionActive = false,
        userCollapsed = takeoverCollapsed,
        screenWidthDp = takeoverConfiguration.screenWidthDp.toFloat(),
        screenHeightDp = takeoverConfiguration.screenHeightDp.toFloat(),
        streaming = isStreaming,
        title = stringResource(R.string.live_takeover_title),
        streamingHint = stringResource(R.string.live_takeover_streaming_hint),
        idleHint = stringResource(R.string.live_takeover_idle_hint),
    )
    val browserSnapshot by AgentBrowserSession.snapshots.collectAsStateWithLifecycle()
    // 省掉的开销：流式正文增量不会改 usage，因此「提供用量的那条消息」实例不变时
    // 直接复用上一次的 AgentContextUsageUi，不再每个增量做两次反向扫描并新建对象，
    // 输入框上那圈 token 用量 chip 也就不会因为参数变化而重组。
    val contextUsageProjection = remember { arrayOfNulls<ContextUsageProjection>(1) }
    // 设置页「显示思考过程」关闭时整条剔除 ThinkingMessageUi：时间线里纯思考的
    // 工作过程组随之消失，混合组只剩工具活动与总结。remember 住过滤结果，
    // 避免每个重组都做一次 O(n) 全表拷贝并把新实例喂给下游。
    val displayedMessages = remember(messages, showReasoning) {
        if (showReasoning) messages else messages.filterNot { it is ThinkingMessageUi }
    }
    // key 必须是 displayedMessages 而不是 messages：后者在「显示思考过程」切换时不变，
    // 用它会命中旧缓存，把上一份（含/不含思考）的消息表算出的用量继续显示下去。
    val contextUsage = remember(displayedMessages, modelPickerState.selectedModel) {
        projectContextUsage(
            messages = displayedMessages,
            selectedModel = modelPickerState.selectedModel,
            previous = contextUsageProjection[0],
        ).also { contextUsageProjection[0] = it }.usage
    }
    // 逐步骤用量：每条助手消息携带的是「那一轮」的服务商实测值，按出现顺序摊成步骤账本。
    // 缓存按 usage 引用比对：流式增量只改正文不改 usage，因此每个 token 都命中缓存，
    // 不再重建整张步骤表，下游 remember(rows) 也不会跟着失效。
    val stepUsageCache = remember { StepUsageRowsCache() }
    val contextUsageSteps = remember(displayedMessages) {
        stepUsageCache.rows(displayedMessages)
    }

    // 省掉的开销：无编辑目标时不再每个增量都做一次 O(n) 的 filterNot 全表拷贝；
    // 没有空白正文消息时直接返回上游 messages 本身，下游 remember 的 key 因此保持稳定。
    val visibleProjection = remember { arrayOfNulls<VisibleMessagesProjection>(1) }
    val visibleMessages = remember(displayedMessages, messageEdit?.targetMessageId, messageEdit?.preserveFollowingMessages) {
        projectVisibleMessages(
            messages = displayedMessages,
            targetMessageId = messageEdit?.takeUnless { it.preserveFollowingMessages }?.targetMessageId,
            previous = visibleProjection[0],
        ).also { visibleProjection[0] = it }.visible
    }
    val currentBrowserMessageId = remember(
        visibleMessages,
        browserSnapshot.available,
        browserSnapshot.lastAgentRunId,
        browserSnapshot.lastAgentToolCallId,
    ) {
        val runId = browserSnapshot.lastAgentRunId
        val toolCallId = browserSnapshot.lastAgentToolCallId
        if (!browserSnapshot.available || runId == null || toolCallId == null) {
            null
        } else {
            visibleMessages.lastOrNull { message ->
                message is ToolActivityMessageUi &&
                    message.toolName == "browser_use" &&
                    message.id.startsWith("$runId-tool-") &&
                    message.id.endsWith("-$toolCallId")
            }?.id
        }
    }
    var sentFromKeyboard by remember { mutableStateOf(false) }
    var keepBottomAnchored by remember { mutableStateOf(true) }

    // 富 Markdown 卡片（交互表单 / 可编辑文档）通过 CompositionLocal 把「回填输入框」「发消息」
    // 交给聊天舞台。本地草稿只在组合内保存，避免逐字输入把消息流/滚动带入重组。
    var localDraftText by remember { mutableStateOf<String?>(null) }
    var localDraftVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(inputSyncVersion) {
        localDraftText = null
    }
    val documentRevisionStore = remember { DocumentRevisionStore() }
    val interactiveFormStateStore = remember { InteractiveFormStateStore() }
    val richMarkdownHost = remember(documentRevisionStore, interactiveFormStateStore, onSubmit) {
        RichMarkdownInteractionHost(
            onSendPrompt = { prompt ->
                localDraftText = null
                sentFromKeyboard = true
                keepBottomAnchored = true
                onSubmit(prompt)
            },
            onFillInput = { draft ->
                localDraftText = draft
                localDraftVersion += 1
            },
            revisionStore = documentRevisionStore,
            formStateStore = interactiveFormStateStore,
        )
    }

    // 生成期间保持屏幕常亮（可在外观设置里关闭）：只在流式生成或上下文压缩期间置位，
    // 结束或离开页面立即还原，避免与灵屏的唤醒锁叠加。
    val keepScreenOnEnabled by SettingsDataStore.chatKeepScreenOnFlow()
        .collectAsStateWithLifecycle(initialValue = true)
    KeepScreenOnWhile(active = keepScreenOnEnabled && (isStreaming || isCompacting))

    LaunchedEffect(isStreaming, quickAction?.generation) {
        if ((isStreaming || quickAction != null) && sentFromKeyboard) {
            keyboard?.hide()
            sentFromKeyboard = false
        }
    }

    LaunchedEffect(isDrawerOpen) {
        if (isDrawerOpen) {
            keyboard?.hide()
        }
    }


    SpeechPlaybackHost {
        SpeechAutoReadAloud(messages = displayedMessages, isStreaming = isStreaming)
        CompositionLocalProvider(
            LocalRichMarkdownHost provides richMarkdownHost,
            LocalLiveScreenTakeoverState provides takeoverState,
            LocalLiveScreenTakeoverActions provides LiveScreenTakeoverActions(
                request = onRequestLiveTakeover,
                returnToChat = onReturnToChat,
                collapse = { takeoverCollapsed = true },
            ),
        ) {
        AgentChatScaffold(
            visibleMessages = visibleMessages,
            draftKey = draftKey,
            hasMessages = visibleMessages.isNotEmpty(),
            onOpenModelProviders = onOpenModelProviders,
            scrollState = scrollState,
            input = localDraftText ?: input,
            modelPickerState = modelPickerState,
            isCompacting = isCompacting,
            contextUsage = contextUsage,
            contextUsageSteps = contextUsageSteps,
            isStreaming = isStreaming,
            reasoningEffort = reasoningEffort,
            availableReasoningEfforts = availableReasoningEfforts,
            pendingImages = pendingImages,
            pendingFileReferences = pendingFileReferences,
            queuedMessages = queuedMessages,
            inputSyncVersion = inputSyncVersion + localDraftVersion,
            messageEdit = messageEdit,
            showEmptySuggestions = !isKeyboardVisible,
            keepBottomAnchored = keepBottomAnchored,
            onBottomAnchorChanged = { keepBottomAnchored = it },
            // 三个回调包着组合内可变状态；remember 住避免每帧新建 lambda
            // 喂给 Scaffold，导致 scaffold 子树随重组级联。
            onSubmit = { text ->
                localDraftText = null
                sentFromKeyboard = true
                keepBottomAnchored = true
                onSubmit(text)
            },
            allowLocalSubmit = allowLocalSubmit,
            onQueueMessage = onQueueMessage,
            onInterruptAndSubmit = remember(onInterruptAndSubmit) {
                { text -> sentFromKeyboard = true; keepBottomAnchored = true; onInterruptAndSubmit(text) }
            },
            onSteerQueuedMessage = remember(onSteerQueuedMessage) {
                { id -> keepBottomAnchored = true; onSteerQueuedMessage(id) }
            },
            onRecallQueuedMessage = onRecallQueuedMessage,
            onRemoveQueuedMessage = onRemoveQueuedMessage,
            onReasoningEffortChange = onReasoningEffortChange,
            onCompactContext = onCompactContext,
            canCompactContext = canCompactContext,
            onModelSelected = onModelSelected,
            onStop = onStop,
            isPaused = isPaused,
            onPause = onPause,
            onResume = onResume,
            onAttachImage = onAttachImage,
            onRemoveImage = onRemoveImage,
            onAttachFiles = onAttachFiles,
            onAttachFolder = onAttachFolder,
            onAttachFilePath = onAttachFilePath,
            onRemoveFileReference = onRemoveFileReference,
            onEditMessage = onEditMessage,
            onCancelMessageEdit = onCancelMessageEdit,
            onDeleteMessage = onDeleteMessage,
            onRegenerateMessage = onRegenerateMessage,
            onRegenerateWithModel = onRegenerateWithModel,
            onTranslateMessage = onTranslateMessage,
            onSelectReplyCandidate = onSelectReplyCandidate,
            messageRatings = messageRatings,
            onRateMessage = onRateMessage,
            onForkMessage = onForkMessage,
            onSuggestionClick = onSuggestionClick,
            onOpenBrowser = onOpenBrowser,
            onOpenConversation = onOpenConversation,
            currentBrowserMessageId = currentBrowserMessageId,
            searchJump = searchJump,
            onSearchJumpConsumed = onSearchJumpConsumed,
            resumableRun = resumableRun,
            onResumeInterruptedRun = onResumeInterruptedRun,
            onDismissInterruptedRun = onDismissInterruptedRun,
            onContinueAnsweredQuestions = onContinueAnsweredQuestions,
            onOpenNavigator = onOpenNavigator,
            commands = commands,
            commandConfirm = commandConfirm,
            onConfirmCommand = onConfirmCommand,
            onDismissCommandConfirm = onDismissCommandConfirm,
            commandResult = commandResult,
            onDismissCommandResult = onDismissCommandResult,
            quickAction = quickAction,
            onDismissQuickAction = onDismissQuickAction,
            onQuickActionRetry = onQuickActionRetry,
            onQuickActionRefresh = onQuickActionRefresh,
            onQuickActionCityInput = onQuickActionCityInput,
            onQuickActionCitySelected = onQuickActionCitySelected,
            commandPalette = commandPalette,
            onPickPaletteEntry = onPickPaletteEntry,
            onCloseCommandPalette = onCloseCommandPalette,
            onLongPressPaletteEntry = onLongPressPaletteEntry,
            inputResetToken = inputResetToken,
            toolAccess = toolAccess,
            referenceCandidates = referenceCandidates,
            pendingMessageRefs = pendingMessageRefs,
            onAttachReference = onAttachReference,
            onRemoveReference = onRemoveReference,
            onRefreshToolAccess = onRefreshToolAccess,
            onToggleTool = onToggleTool,
            taskPlan = taskPlan,
            canLoadEarlierMessages = canLoadEarlierMessages,
            onLoadEarlierMessages = onLoadEarlierMessages,
            modifier = modifier,
        )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AgentChatScaffold(
    modifier: Modifier = Modifier,
    draftKey: String? = null,
    visibleMessages: List<AgentChatMessageUi>,
    hasMessages: Boolean,
    /** 未接入模型时的「去接入」入口：一路透传到空状态卡与输入框提示条。 */
    onOpenModelProviders: () -> Unit = {},
    scrollState: LazyListState,
    input: String,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    contextUsageSteps: List<StepUsageRow> = emptyList(),
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi>,
    inputSyncVersion: Int,
    messageEdit: MessageEditUiState?,
    showEmptySuggestions: Boolean,
    keepBottomAnchored: Boolean,
    onBottomAnchorChanged: (Boolean) -> Unit,
    onSubmit: (String) -> Unit,
    allowLocalSubmit: (String) -> Boolean = { false },
    onInterruptAndSubmit: (String) -> Unit,
    onQueueMessage: (String) -> Unit,
    onSteerQueuedMessage: (String) -> Unit,
    onRecallQueuedMessage: (String, String) -> Unit,
    onRemoveQueuedMessage: (String) -> Unit,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onStop: () -> Unit,
    isPaused: Boolean = false,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onRegenerateMessage: (String) -> Unit,
    onRegenerateWithModel: ((String) -> Unit)? = null,
    onTranslateMessage: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    messageRatings: Map<String, Boolean> = emptyMap(),
    onRateMessage: (String, Boolean) -> Unit = { _, _ -> },
    onSelectReplyCandidate: (String, Int) -> Unit,
    onForkMessage: ((String) -> Unit)? = null,
    onSuggestionClick: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenConversation: ((String) -> Unit)? = null,
    currentBrowserMessageId: String?,
    searchJump: SearchJumpUiState? = null,
    onSearchJumpConsumed: () -> Unit = {},
    resumableRun: ResumableRunUiState? = null,
    onResumeInterruptedRun: () -> Unit = {},
    onDismissInterruptedRun: () -> Unit = {},
    onContinueAnsweredQuestions: (String) -> Unit = {},
    onOpenNavigator: () -> Unit = {},
    commands: List<AgentCommand> = emptyList(),
    commandConfirm: CommandConfirmUi? = null,
    onConfirmCommand: () -> Unit = {},
    onDismissCommandConfirm: () -> Unit = {},
    /** 命令结果卡：/status、/effort、错误提示，停留到用户关掉。 */
    commandResult: CommandResultUi? = null,
    onDismissCommandResult: () -> Unit = {},
    quickAction: ChatQuickActionUiState? = null,
    onDismissQuickAction: (Long) -> Unit = {},
    onQuickActionRetry: (Long) -> Unit = {},
    onQuickActionRefresh: (Long) -> Unit = {},
    onQuickActionCityInput: (Long, String) -> Unit = { _, _ -> },
    onQuickActionCitySelected: (Long, Long) -> Unit = { _, _ -> },
    /** 命令主动展开的面板（/help、/skills、/model）。 */
    commandPalette: CommandPaletteUi? = null,
    onPickPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    onCloseCommandPalette: () -> Unit = {},
    onLongPressPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    inputResetToken: Long = 0,
    toolAccess: ToolAccessUiState,
    referenceCandidates: List<MessageReferenceUi> = emptyList(),
    pendingMessageRefs: List<MessageReferenceUi>,
    onAttachReference: (MessageReferenceUi) -> Unit,
    onRemoveReference: (String) -> Unit,
    onRefreshToolAccess: () -> Unit,
    onToggleTool: (ToolToggleItem, Boolean) -> Unit,
    taskPlan: TaskPlanProjection.Model? = null,
    canLoadEarlierMessages: Boolean = false,
    onLoadEarlierMessages: () -> Unit = {},
) {
    var planEvidenceJump by remember(draftKey) { mutableStateOf<SearchJumpUiState?>(null) }
    var planJumpToken by remember(draftKey) { mutableStateOf(0L) }
    val surfaceColor = MiuixTheme.colorScheme.surface
    val pendingFollowUps by ApprovalFollowUpDispatcher.pending.collectAsStateWithLifecycle()
    val hasAnsweredQuestions = !draftKey.isNullOrBlank() && pendingFollowUps.any { it.conversationKey == draftKey }
    // 卡内输入态：审批卡展开输入框时收起底部聊天输入框，避免两个输入框同时在场。
    var cardInputActive by remember { mutableStateOf(false) }
    val frostEnabled = hasMessages && LocalBlurEnabled.current && isRuntimeShaderSupported()
    val messageBackdrop = rememberLayerBackdrop {
        // Backdrop 必须包含不透明底色，否则文字边缘模糊到透明区域时会出现黑边。
        drawRect(surfaceColor)
        drawContent()
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .then(if (cardInputActive) Modifier.imePadding() else Modifier),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(
            left = 0.dp,
            top = 0.dp,
            right = 0.dp,
            bottom = 0.dp,
        ),
        bottomBar = {
            if (!cardInputActive) AgentChatBottomBar(
                draftKey = draftKey,
                messageBackdrop = messageBackdrop.takeIf { frostEnabled },
                input = input,
                modelPickerState = modelPickerState,
                onOpenModelProviders = onOpenModelProviders,
            isCompacting = isCompacting,
            contextUsage = contextUsage,
            contextUsageSteps = contextUsageSteps,
            showContextUsage = hasMessages,
                isStreaming = isStreaming,
                reasoningEffort = reasoningEffort,
                availableReasoningEfforts = availableReasoningEfforts,
                pendingImages = pendingImages,
                pendingFileReferences = pendingFileReferences,
                queuedMessages = queuedMessages,
                inputSyncVersion = inputSyncVersion,
                messageEdit = messageEdit,
                onSubmit = onSubmit,
                allowLocalSubmit = allowLocalSubmit,
                onInterruptAndSubmit = onInterruptAndSubmit,
            onQueueMessage = onQueueMessage,
                onSteerQueuedMessage = onSteerQueuedMessage,
                onRecallQueuedMessage = onRecallQueuedMessage,
                onRemoveQueuedMessage = onRemoveQueuedMessage,
                onReasoningEffortChange = onReasoningEffortChange,
                onCompactContext = onCompactContext,
                canCompactContext = canCompactContext,
                onModelSelected = onModelSelected,
                onStop = onStop,
            isPaused = isPaused,
            onPause = onPause,
            onResume = onResume,
                onAttachImage = onAttachImage,
                onRemoveImage = onRemoveImage,
                onAttachFiles = onAttachFiles,
                onAttachFolder = onAttachFolder,
                onAttachFilePath = onAttachFilePath,
                onRemoveFileReference = onRemoveFileReference,
                onCancelMessageEdit = onCancelMessageEdit,
                onOpenNavigator = onOpenNavigator,
                commands = commands,
                commandConfirm = commandConfirm,
                onConfirmCommand = onConfirmCommand,
                onDismissCommandConfirm = onDismissCommandConfirm,
                commandResult = commandResult,
                onDismissCommandResult = onDismissCommandResult,
            quickAction = quickAction,
                onDismissQuickAction = onDismissQuickAction,
            onQuickActionRetry = onQuickActionRetry,
            onQuickActionRefresh = onQuickActionRefresh,
                onQuickActionCityInput = onQuickActionCityInput,
                onQuickActionCitySelected = onQuickActionCitySelected,
                commandPalette = commandPalette,
                onPickPaletteEntry = onPickPaletteEntry,
                onCloseCommandPalette = onCloseCommandPalette,
                onLongPressPaletteEntry = onLongPressPaletteEntry,
                inputResetToken = inputResetToken,
                toolAccess = toolAccess,
                referenceCandidates = referenceCandidates,
                pendingMessageRefs = pendingMessageRefs,
                onAttachReference = onAttachReference,
                onRemoveReference = onRemoveReference,
                onRefreshToolAccess = onRefreshToolAccess,
                onToggleTool = onToggleTool,
            )
        },
    ) { innerPadding ->
        val bottomPadding = innerPadding.calculateBottomPadding()
        Column(modifier = Modifier.fillMaxSize()) {
            // 聊天区顶部极细品牌渐变分隔线：与顶栏在视觉上分层，不占可交互高度。
            EtaBrandDivider()
            if (canLoadEarlierMessages) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EtaTextButton(
                        text = stringResource(R.string.eta_chat_load_earlier),
                        onClick = onLoadEarlierMessages,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("eta_chat_load_earlier"),
                    )
                }
            }
            taskPlan?.let { plan ->
                AgentChatTaskPlanCard(
                    plan = plan,
                    onOpenEvidence = { evidence ->
                        evidence.messageId?.let { id ->
                            planJumpToken += 1
                            planEvidenceJump = SearchJumpUiState(id, planJumpToken)
                        }
                    },
                    onLoadEarlierEvidence = onLoadEarlierMessages.takeIf { canLoadEarlierMessages },
                )
            }
            if (hasAnsweredQuestions) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.chat_completion_answer_pending),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                    EtaTextButton(
                        text = stringResource(R.string.chat_completion_continue_answered),
                        onClick = { onContinueAnsweredQuestions(draftKey) },
                        enabled = !isStreaming && !isCompacting && messageEdit == null && modelPickerState.hasUsableModel,
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            if (resumableRun != null) {
                AgentResumableRunBanner(
                    onResume = onResumeInterruptedRun,
                    onDismiss = onDismissInterruptedRun,
                    summary = resumableRun.summary,
                )
            }
            if (!hasMessages) {
                EmptyChatState(
                    showSuggestions = showEmptySuggestions,
                    onSuggestionClick = onSuggestionClick,
                    modelReady = modelPickerState.hasUsableModel,
                    onOpenModelProviders = onOpenModelProviders,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = bottomPadding),
                )
            } else {
                AgentConversationMessages(
                    visibleMessages = visibleMessages,
                    scrollState = scrollState,
                    isStreaming = isStreaming,
                    bottomInset = bottomPadding,
                    conversationKey = draftKey.orEmpty(),
                    canLoadEarlierMessages = canLoadEarlierMessages,
                    onLoadEarlierMessages = onLoadEarlierMessages,
                    onSubmit = onSubmit,
                    onCardEditingChanged = { cardInputActive = it },
                    cardEditing = cardInputActive,
                    keepBottomAnchored = keepBottomAnchored,
                    onBottomAnchorChanged = onBottomAnchorChanged,
                    onSuggestionClick = onSuggestionClick,
                    onOpenBrowser = onOpenBrowser,
                    onOpenConversation = onOpenConversation,
                    onEditMessage = onEditMessage,
                    onDeleteMessage = onDeleteMessage,
                    onRegenerateMessage = onRegenerateMessage,
                    onRegenerateWithModel = onRegenerateWithModel,
                    onSelectReplyCandidate = onSelectReplyCandidate,
            messageRatings = messageRatings,
            onRateMessage = onRateMessage,
                    onForkMessage = onForkMessage,
                    messageActionsEnabled = !isStreaming && messageEdit == null,
                    editTargetMessageId = messageEdit?.targetMessageId,
                    currentBrowserMessageId = currentBrowserMessageId,
                    searchJump = planEvidenceJump ?: searchJump,
                    onSearchJumpConsumed = {
                        if (planEvidenceJump != null) planEvidenceJump = null else onSearchJumpConsumed()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(if (frostEnabled) Modifier.layerBackdrop(messageBackdrop) else Modifier),
                )
            }
        }
    }
}

/** Read-only rendering of the verified projection; UI events never mark a step complete. */
@Composable
internal fun AgentChatTaskPlanCard(
    plan: TaskPlanProjection.Model,
    onOpenEvidence: (TaskPlanProjection.Evidence) -> Unit = {},
    onLoadEarlierEvidence: (() -> Unit)? = null,
) {
    var expanded by remember(plan.runId) { mutableStateOf(false) }
    var historyExpanded by remember(plan.runId) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp)).background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = 12.dp).testTag("eta_chat_task_plan"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(text = plan.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = stringResource(R.string.eta_chat_plan_progress, plan.completedCount, plan.totalCount, plan.progressPercent),
                    style = MiuixTheme.textStyles.footnote2,
                )
                Text(text = taskPlanStatusText(plan.overall), style = MiuixTheme.textStyles.footnote2)
            }
            EtaTextButton(
                text = stringResource(if (expanded) R.string.eta_chat_plan_collapse else R.string.eta_chat_plan_expand),
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp).testTag("eta_chat_task_plan_toggle"),
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.eta_t18_live_source, plan.runId, plan.revision),
                    style = MiuixTheme.textStyles.footnote2)
                plan.steps.forEach { step ->
                    Column(modifier = Modifier.fillMaxWidth().testTag("eta_chat_task_plan_step_${step.id}")) {
                        Text(text = stringResource(R.string.eta_chat_plan_step, step.title, taskPlanStatusText(step.status)))
                        if (step.note.isNotBlank()) {
                            Text(text = step.note, style = MiuixTheme.textStyles.footnote2)
                        }
                        step.evidenceRefs.forEach { evidence ->
                            val label = stringResource(R.string.eta_chat_plan_evidence, evidence.toolName)
                            if (evidence.messageId != null) {
                                EtaTextButton(text = label, onClick = { onOpenEvidence(evidence) },
                                    modifier = Modifier.testTag("eta_plan_evidence_${evidence.toolCallId}"))
                            } else {
                                Text(label, style = MiuixTheme.textStyles.footnote2)
                                if (onLoadEarlierEvidence != null) {
                                    EtaTextButton(text = stringResource(R.string.eta_t18_live_load_receipt),
                                        onClick = onLoadEarlierEvidence,
                                        modifier = Modifier.testTag("eta_plan_load_${evidence.toolCallId}"))
                                } else {
                                    Text(stringResource(R.string.eta_t18_live_outside_window), style = MiuixTheme.textStyles.footnote2)
                                }
                            }
                        }
                    }
                }
                plan.previousPlan?.let { history ->
                    EtaTextButton(text = stringResource(R.string.eta_t18_live_history),
                        onClick = { historyExpanded = !historyExpanded },
                        modifier = Modifier.testTag("eta_plan_history_toggle"))
                    if (historyExpanded) {
                        Text(stringResource(R.string.eta_t18_live_source, history.originalRunId, history.continuationRevision),
                            style = MiuixTheme.textStyles.footnote2)
                        Text(stringResource(R.string.eta_t18_live_history_readonly), style = MiuixTheme.textStyles.footnote2)
                        history.plan?.steps?.take(12)?.forEach { old ->
                            Text(stringResource(R.string.eta_chat_plan_step, old.title.take(160), taskPlanStatusText(old.status)),
                                style = MiuixTheme.textStyles.footnote2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun taskPlanStatusText(status: TaskPlanStatus): String = stringResource(
    when (status) {
        TaskPlanStatus.PENDING -> R.string.eta_chat_plan_pending
        TaskPlanStatus.IN_PROGRESS -> R.string.eta_chat_plan_in_progress
        TaskPlanStatus.COMPLETED -> R.string.eta_chat_plan_completed
        TaskPlanStatus.BLOCKED -> R.string.eta_chat_plan_blocked
        TaskPlanStatus.FAILED -> R.string.eta_chat_plan_failed
        TaskPlanStatus.CANCELLED -> R.string.eta_chat_plan_cancelled
    },
)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AgentConversationMessages(
    visibleMessages: List<AgentChatMessageUi>,
    scrollState: LazyListState,
    isStreaming: Boolean,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    /** 当前会话 key：审批卡按它做归属过滤，新会话不吃上一会话的卡。 */
    conversationKey: String = "",
    canLoadEarlierMessages: Boolean = false,
    onLoadEarlierMessages: () -> Unit = {},
    /** 问答卡选完后要把结果当成一条新用户消息提交，才能推动下一轮。 */
    onSubmit: ((String) -> Unit)? = null,
    /** 卡内是否正在输入：宿主据此收起底部输入框。 */
    onCardEditingChanged: ((Boolean) -> Unit)? = null,
    /** 卡内输入态：展开时把卡滚进可视区，别让键盘压着。 */
    cardEditing: Boolean = false,
    keepBottomAnchored: Boolean,
    onBottomAnchorChanged: (Boolean) -> Unit,
    assistantOverlay: Boolean = false,
    onSuggestionClick: (String) -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    onOpenConversation: ((String) -> Unit)? = null,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    onRegenerateWithModel: ((String) -> Unit)? = null,
    onTranslateMessage: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    messageRatings: Map<String, Boolean> = emptyMap(),
    onRateMessage: (String, Boolean) -> Unit = { _, _ -> },
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    onForkMessage: ((String) -> Unit)? = null,
    messageActionsEnabled: Boolean = false,
    editTargetMessageId: String? = null,
    currentBrowserMessageId: String? = null,
    searchJump: SearchJumpUiState? = null,
    onSearchJumpConsumed: () -> Unit = {},
) {
    // 上一版条目只作复用比对，不参与组合观察。
    // 省掉的开销：条目实例未变时 projectTimelineEntries 直接返回上一版列表同一引用，
    // 不再为数百条消息每个流式增量各新建一个 AgentTimelineEntry.Message 包装对象，
    // 也不再为每个工作过程分组重建 messages.toList()。
    val previousTimelineEntries = remember { arrayOf(emptyList<AgentTimelineEntry>()) }
    val lastTranslationLanguage by SettingsDataStore.lastTranslationLanguageFlow().collectAsStateWithLifecycle(initialValue = null)
    val timelineEntries = remember(visibleMessages) {
        projectTimelineEntries(
            messages = visibleMessages,
            previous = previousTimelineEntries[0],
        ).also { previousTimelineEntries[0] = it }
    }
    val activeWorkProcessKey = if (isStreaming) {
        (timelineEntries.lastOrNull() as? AgentTimelineEntry.WorkProcess)?.key
    } else {
        null
    }
    // 复制按钮只出现在每轮对话的最终结果上，中间步骤的过渡文本不提供复制入口。
    // 流式进行中当前这一轮尚未收尾，此时的“最后一条正文”只是中间步骤，不标记。
    //
    // 省掉的开销：已封口轮次的 id 集合按实例复用，流式期间不再每个增量都遍历全部
    // 消息重建 LinkedHashSet；集合内容不变时连 ids 实例都复用，`id in ids` 的下游
    // item 不会因集合换实例而全部重组。
    val finalResultProjection = remember { arrayOfNulls<FinalResultIdsProjection>(1) }
    val finalResultMessageIds = remember(visibleMessages, isStreaming) {
        projectFinalResultMessageIds(
            messages = visibleMessages,
            isStreaming = isStreaming,
            previous = finalResultProjection[0],
        ).also { finalResultProjection[0] = it }.ids
    }
    // 流式消息的渲染会话按 id 提升到列表层持有：item 滚出视口被 LazyColumn 销毁后，
    // 滑回时复用同一解析会话与打字机进度，避免整段内容重新解析并重放显现动画。
    val streamingMarkdownStates = remember { mutableStateMapOf<String, StreamingMarkdownState>() }
    // 审批卡：AI 被拦下来的一步。挂在列表末尾跟消息一起滚，不另占浮层。
    val pendingApprovals by AgentConfirmGuard.pendings.collectAsStateWithLifecycle()
    val confirmContext = LocalContext.current
    val reviewSavedNotice = stringResource(R.string.review_saved)
    val reviewDiscardedNotice = stringResource(R.string.review_discarded)
    val reviewExpiredNotice = stringResource(R.string.review_expired)
    val reviewFailedNotice = stringResource(R.string.review_failed)
    val reviewOperations = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(pendingApprovals) {
        if (pendingApprovals.isNotEmpty()) {
            val nextExpiry = pendingApprovals.minOf { it.createdAt + io.github.mangi.eta.agent.display.dashboard.PendingApproval.LIFETIME_MS }
            delay((nextExpiry - System.currentTimeMillis() + 1).coerceAtLeast(1))
            withContext(Dispatchers.IO) { AgentConfirmGuard.prunePending(confirmContext) }
        }
    }
    val bottomItemIndex = timelineEntries.size
    // 进入/切换会话后落到最新一条：从胶囊、通知跳进来时也能直接看到最新回复，
    // 不用再手动点那个"到底部"箭头。只在进入时跳一次，之后用户往上翻历史不会被拽回来。
    var didJumpToLatest by remember { mutableStateOf(false) }
    LaunchedEffect(visibleMessages.isNotEmpty()) {
        if (didJumpToLatest || visibleMessages.isEmpty()) return@LaunchedEffect
        didJumpToLatest = true
        // 等列表把历史条目排好再定位，避免滚到中间位置。
        delay(80)
        onBottomAnchorChanged(true)
        scrollState.scrollToItem(Int.MAX_VALUE)
    }
    // 卡内输入展开：等键盘动画起来再滚，把卡推到可视区。
    LaunchedEffect(cardEditing) {
        if (cardEditing) {
            delay(150)
            onBottomAnchorChanged(true)
            scrollState.animateScrollToItem(Int.MAX_VALUE)
        }
    }
    val isUserDragging by scrollState.interactionSource.collectIsDraggedAsState()
    val canPrepend by rememberUpdatedState(canLoadEarlierMessages)
    val requestEarlier by rememberUpdatedState(onLoadEarlierMessages)
    val currentHeadId by rememberUpdatedState(visibleMessages.firstOrNull()?.id)
    var requestedHeadId by remember(conversationKey) { mutableStateOf<String?>(null) }
    // 滚动策略接线：把「列表位置 + 流式状态 + 是否已上翻离开底部」喂给 HistoryScrollDemand
    // 的纯函数，下面的「加载更早」与「自动跟底」都只按这一次判定执行，策略不再散落各处。
    // 「已上翻离开底部」直接复用既有的 keepBottomAnchored：用户拖动离开底部时它被
    // resolveKeepBottomAnchored 置 false，回到（贴近）底部时恢复，语义与纯函数一致。
    val historyTotalItems by rememberUpdatedState(bottomItemIndex)
    val historyStreaming by rememberUpdatedState(isStreaming)
    val historyHasMoreEarlier by rememberUpdatedState(canLoadEarlierMessages)
    val historyScrolledAway by rememberUpdatedState(!keepBottomAnchored)
    val historyScrollSnapshot by remember(scrollState) {
        derivedStateOf {
            HistoryScrollSnapshot(
                firstVisibleItemIndex = scrollState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = scrollState.firstVisibleItemScrollOffset,
                totalItems = historyTotalItems,
                isStreaming = historyStreaming,
                userScrolledAwayFromBottom = historyScrolledAway,
                // 「正在加载」沿用既有入口的 canLoadEarlierMessages + 头部 id 去重，
                // 这里不另养一份容易和加载链路分叉的状态。
                loadingEarlier = false,
                hasMoreEarlier = historyHasMoreEarlier,
            )
        }
    }
    val historyScrollAction by remember(scrollState) {
        derivedStateOf { resolveHistoryScrollAction(historyScrollSnapshot) }
    }
    // Native LazyListState retains the visible message key/offset when rows are prepended.
    // Initial layout and programmatic jumps never trigger a database page.
    // 加载更早历史：判据换成 LOAD_EARLIER（顶部阈值 + 还有更早 + 列表非空），再叠上原有的
    // 「必须是用户自己拖到顶部」和「同一条头部只请求一次」两道去重，刚进会话不会被误翻页。
    LaunchedEffect(scrollState, conversationKey) {
        snapshotFlow {
            Triple(historyScrollAction, isUserDragging, currentHeadId)
        }.distinctUntilChanged().collect { (action, dragging, headId) ->
            val wantsEarlier = action == HistoryScrollAction.LOAD_EARLIER && dragging
            if (!wantsEarlier) requestedHeadId = null
            if (canPrepend && didJumpToLatest && wantsEarlier && headId != null && requestedHeadId != headId) {
                requestedHeadId = headId
                onBottomAnchorChanged(false)
                requestEarlier()
            }
        }
    }
    val isAtBottom by remember(scrollState) {
        derivedStateOf { !scrollState.canScrollForward }
    }
    // 翻看历史时新消息到达：悬浮「N 条新消息」，点一下跳回最新。
    var lastSeenMessageCount by remember(conversationKey) { mutableStateOf(visibleMessages.size) }
    var unreadNewCount by remember { mutableStateOf(0) }
    LaunchedEffect(visibleMessages.size, isAtBottom) {
        if (isAtBottom) {
            lastSeenMessageCount = visibleMessages.size
            unreadNewCount = 0
        } else if (visibleMessages.size > lastSeenMessageCount) {
            unreadNewCount = visibleMessages.size - lastSeenMessageCount
        }
    }
    val densityScale = LocalDensity.current.density
    val coroutineScope = rememberCoroutineScope()
    val approvalLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(approvalLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                coroutineScope.launch(Dispatchers.IO) { AgentConfirmGuard.prunePending(confirmContext) }
            }
        }
        approvalLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { approvalLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun decideMemoryReview(card: io.github.mangi.eta.agent.display.dashboard.PendingApproval, save: Boolean) {
        if (reviewOperations[card.token] == true) return
        reviewOperations[card.token] = true
        coroutineScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    AgentConfirmGuard.decideMemoryReview(confirmContext.applicationContext, card.token, conversationKey, save)
                }
                val notice = when (outcome) {
                    AgentConfirmGuard.MemoryReviewDecision.SAVED -> reviewSavedNotice
                    AgentConfirmGuard.MemoryReviewDecision.DISCARDED -> reviewDiscardedNotice
                    AgentConfirmGuard.MemoryReviewDecision.NO_LONGER_PENDING -> reviewExpiredNotice
                }
                android.widget.Toast.makeText(confirmContext, notice, android.widget.Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                android.widget.Toast.makeText(confirmContext, reviewFailedNotice, android.widget.Toast.LENGTH_LONG).show()
            } finally {
                reviewOperations.remove(card.token)
            }
        }
    }

    LaunchedEffect(
        isUserDragging,
        isAtBottom,
        keepBottomAnchored,
    ) {
        val next = resolveKeepBottomAnchored(
            current = keepBottomAnchored,
            isUserDragging = isUserDragging,
            isAtBottom = isAtBottom,
        )
        if (next != keepBottomAnchored) {
            onBottomAnchorChanged(next)
        }
    }

    val tailMessage = visibleMessages.lastOrNull() as? AgentMessageUi
    val currentTailMessage by rememberUpdatedState(tailMessage)
    // 显现进度属于尾部条目的高频状态；列表作用域只观察离散化后的布尔值。
    val isTailRendering by remember {
        derivedStateOf {
            currentTailMessage?.let { message ->
                streamingMarkdownStates[message.id]?.let { state ->
                    state.revealedContent != message.content
                }
            } == true
        }
    }
    var isBottomSettling by remember { mutableStateOf(isStreaming) }

    LaunchedEffect(isStreaming, isTailRendering, keepBottomAnchored, isUserDragging) {
        if (!keepBottomAnchored || isUserDragging) {
            isBottomSettling = false
        } else if (isStreaming || isTailRendering) {
            isBottomSettling = true
        } else if (isBottomSettling) {
            // 显现完成后还会切换稳定排版并插入操作行，等其完成测量再收口跟底。
            withFrameNanos { }
            withFrameNanos { }
            snapshotFlow { !scrollState.canScrollForward }.first { it }
            isBottomSettling = false
        }
    }

    // 策略闸门：流式期间只有 FOLLOW_LATEST 才允许「自动跟底」这一族滚动，KEEP_POSITION /
    // NONE 一律不碰滚动 API，正在上翻历史的用户不会再被拽回底部。补一条：用户就贴在底部、
    // 且没上翻过（短列表 firstVisibleItemIndex 恒为 0，判定会先命中 LOAD_EARLIER；
    // 加载更早期间也是），跟进不会把人拽离历史，仍按原行为跟随，免得流式正文长出屏幕后
    // 不再跟。非流式下纯函数不会返回 FOLLOW_LATEST，所以只在流式时收窄；新消息到达、
    // 「回到底部」按钮、搜索跳转、发送后贴底这些显式动作都不经过这里。
    val followLatestAllowed by rememberUpdatedState(
        !isStreaming ||
            historyScrollAction == HistoryScrollAction.FOLLOW_LATEST ||
            (isAtBottom && !historyScrolledAway)
    )
    val shouldFollowBottom by rememberUpdatedState(
        followLatestAllowed &&
            resolveBottomFollowEnabled(
                isStreaming = isStreaming,
                keepBottomAnchored = keepBottomAnchored,
                isUserDragging = isUserDragging,
                isBottomSettling = isBottomSettling,
            )
    )
    val currentBottomItemIndex by rememberUpdatedState(bottomItemIndex)
    val bottomFollowDecisions = remember(scrollState) {
        Channel<BottomFollowDecision>(Channel.CONFLATED)
    }

    LaunchedEffect(
        bottomItemIndex,
        keepBottomAnchored,
        isUserDragging,
        isStreaming,
        // 判定翻转（例如上翻后回到底部）时补一次贴底，被策略挡掉后还能自愈。
        historyScrollAction,
    ) {
        if (followLatestAllowed) {
            if (shouldRequestInitialBottom(
                    isStreaming = isStreaming,
                    keepBottomAnchored = keepBottomAnchored,
                    isUserDragging = isUserDragging,
                )
            ) {
                scrollState.requestScrollToItem(bottomItemIndex)
            }
        }
    }

    // 搜索命中跳转：先解除底部锚定（否则流式运行中的跟底会把视图拉回尾部），
    // 再滚到命中条目并临时高亮；全程走同一次观察到的条目索引。
    var highlightMessageId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(searchJump?.token) {
        val jump = searchJump ?: return@LaunchedEffect
        val index = timelineEntries.indexOfFirst { entry -> entry.containsMessage(jump.messageId) }
        if (index < 0) {
            onSearchJumpConsumed()
            return@LaunchedEffect
        }
        onBottomAnchorChanged(false)
        scrollState.animateScrollToItem(index)
        onBottomAnchorChanged(false)
        highlightMessageId = jump.messageId
        delay(SEARCH_HIGHLIGHT_DURATION_MS)
        highlightMessageId = null
        onSearchJumpConsumed()
    }

    // 流式输出及渲染收尾期间发布最新的跟底距离。历史消息中的步骤/思考展开同样会改变
    // 列表高度，但那是用户主动查看内容，不能被误判成尾部文字增长。
    LaunchedEffect(scrollState) {
        snapshotFlow {
            val layoutInfo = scrollState.layoutInfo
            val sentinel = layoutInfo.visibleItemsInfo.firstOrNull { item ->
                item.key == ChatBottomSentinelKey
            }
            BottomFollowLayout(
                enabled = shouldFollowBottom,
                bottomItemIndex = currentBottomItemIndex,
                sentinelBottom = sentinel?.let { it.offset + it.size },
                // 输入器高度属于滚动内容的 bottom inset，而不是滚动容器高度。
                // 跟底目标应是 afterContentPadding 之前的正文边界。
                viewportEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding,
                lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index,
            )
        }
            .distinctUntilChanged()
            .collect { layout ->
                val decision = resolveBottomFollowDecision(
                    enabled = layout.enabled,
                    bottomItemIndex = layout.bottomItemIndex,
                    sentinelBottom = layout.sentinelBottom,
                    viewportEnd = layout.viewportEnd,
                    lastVisibleIndex = layout.lastVisibleIndex,
                )
                bottomFollowDecisions.trySend(decision)
            }
    }

    // 一个持续存在的帧时钟从当前屏幕位置追向最新目标。新字符继续到达时只更新目标，
    // 不取消并重启动画，因此速度连续；用户开始拖动后，enabled=false 会立即停止跟随。
    LaunchedEffect(scrollState, bottomFollowDecisions) {
        var remainingDistancePx = 0f
        var requestIndex: Int? = null
        var previousFrameNanos = 0L

        fun accept(decision: BottomFollowDecision) {
            remainingDistancePx = decision.scrollByPx.toFloat()
            requestIndex = decision.requestIndex
        }

        while (currentCoroutineContext().isActive) {
            if (remainingDistancePx <= 0f && requestIndex == null) {
                accept(bottomFollowDecisions.receive())
                previousFrameNanos = 0L
            }
            while (true) {
                val latest = bottomFollowDecisions.tryReceive().getOrNull() ?: break
                accept(latest)
            }

            if (!shouldFollowBottom) {
                remainingDistancePx = 0f
                requestIndex = null
                continue
            }

            requestIndex?.let { targetIndex ->
                scrollState.requestScrollToItem(targetIndex)
                requestIndex = null
                remainingDistancePx = 0f
                return@let
            }
            if (remainingDistancePx <= 0f) continue

            val frameNanos = withFrameNanos { it }
            val elapsedSeconds = if (previousFrameNanos == 0L) {
                1f / 60f
            } else {
                ((frameNanos - previousFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            }
            previousFrameNanos = frameNanos

            while (true) {
                val latest = bottomFollowDecisions.tryReceive().getOrNull() ?: break
                accept(latest)
            }
            if (!shouldFollowBottom || requestIndex != null || remainingDistancePx <= 0f) continue

            val step = smoothBottomFollowStep(
                distancePx = remainingDistancePx,
                elapsedSeconds = elapsedSeconds,
                density = densityScale,
            )
            var consumedStep = 0f
            try {
                scrollState.scroll {
                    scrollBy(step)
                    consumedStep = step
                }
                remainingDistancePx = if (consumedStep > 0f) {
                    (remainingDistancePx - consumedStep).coerceAtLeast(0f)
                } else {
                    0f
                }
            } catch (cancelled: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancelled
                remainingDistancePx = 0f
            }
        }
    }

    // 滚动层保持整屏，输入器作为后绘制浮层；输入器高度进入列表的
    // afterContentPadding，确保跟到底部时最后一行停在输入器上方。
    Box(modifier = modifier.clipToBounds()) {
        LazyColumn(
            state = scrollState,
            verticalArrangement = Arrangement.Top,
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .overScrollVertical(),
            contentPadding = PaddingValues(
                top = 16.dp,
                bottom = bottomInset + 16.dp,
            ),
            overscrollEffect = null,
        ) {
            items(
                items = timelineEntries,
                key = { it.key },
                contentType = { it.contentType() },
            ) { entry ->
                val itemModifier = Modifier.animateItem(
                    fadeInSpec = tween(durationMillis = 180),
                    placementSpec = null,
                    // 历史轮次被编辑、删除或重新生成时必须立即退出；退出动画会让已从
                    // 状态中裁掉的旧消息继续绘制，并与同位置的新流式消息短暂重叠。
                    fadeOutSpec = null,
                )
                val highlightedMessageId = highlightMessageId
                val entryModifier = if (highlightedMessageId != null && entry.containsMessage(highlightedMessageId)) {
                    itemModifier.then(Modifier.searchHitHighlight())
                } else {
                    itemModifier
                }
                when (entry) {
                    is AgentTimelineEntry.Message -> {
                        val message = entry.message
                        ChatMessageItem(
                            message = message,
                            assistantOverlay = assistantOverlay,
                            retainedStreamingState = (message as? AgentMessageUi)
                                ?.takeIf { it.isStreaming || streamingMarkdownStates.containsKey(it.id) }
                                ?.let { agentMessage ->
                                    streamingMarkdownStates.getOrPut(agentMessage.id) {
                                        StreamingMarkdownState()
                                    }
                                },
                            onSuggestionClick = onSuggestionClick,
                            onOpenBrowser = onOpenBrowser,
                            showBrowserShortcut = message is ToolActivityMessageUi &&
                                message.toolName == "browser_use" &&
                                message.id == currentBrowserMessageId,
                            showCopyAction = message !is AgentMessageUi ||
                                message.characterEditable || message.id in finalResultMessageIds,
                            showMessageActions = message.id in finalResultMessageIds ||
                                (message is AgentMessageUi && message.characterEditable),
                            messageActionsEnabled = messageActionsEnabled,
                            isEditing = message.id == editTargetMessageId,
                            // item 级回调按 message.id 记住：上游回调实例每帧变化时，
                            // 这里仍然给 ChatMessageItem 稳定参数，避免可见条目整批重组。
                            onEditMessage = remember(message.id, onEditMessage) { { onEditMessage(message.id) } },
                            onDeleteMessage = remember(message.id, onDeleteMessage) { { onDeleteMessage(message.id) } },
                            onRegenerateMessage = remember(message.id, onRegenerateMessage) { { onRegenerateMessage(message.id) } },
                            onRegenerateWithModel = onRegenerateWithModel?.let { callback ->
                                remember(message.id, callback) { { callback(message.id) } }
                            },
                            onTranslateMessage = onTranslateMessage,
                            initialTranslationLanguage = lastTranslationLanguage,
                            messageRating = messageRatings[message.id],
                            onRateMessage = remember(message.id, onRateMessage) {
                                { rating: Boolean -> onRateMessage(message.id, rating) }
                            },
                            onSelectReplyCandidate = onSelectReplyCandidate,
                            onForkMessage = onForkMessage,
                            modifier = entryModifier,
                        )
                    }

                    is AgentTimelineEntry.WorkProcess -> {
                        entry.messages.forEach { message ->
                            if (message is ThinkingMessageUi && message.isStreaming) {
                                streamingMarkdownStates.getOrPut(message.id) {
                                    StreamingMarkdownState()
                                }
                            }
                        }
                        AgentWorkProcess(
                            id = entry.key,
                            active = entry.key == activeWorkProcessKey,
                            messages = entry.messages,
                            assistantOverlay = assistantOverlay,
                            onOpenBrowser = onOpenBrowser,
                            currentBrowserMessageId = currentBrowserMessageId,
                            retainedStreamingStates = streamingMarkdownStates,
                            revealMessageId = highlightedMessageId?.takeIf { entry.containsMessage(it) },
                            modifier = entryModifier,
                        )
                    }
                }
            }
            pendingApprovals.firstOrNull {
                !it.expired() && it.conversationKey.isNotBlank() && it.conversationKey == conversationKey
            }?.let { approval ->
                item(key = "approval-card-${approval.token}") {
                    AgentApprovalCard(
                        approval = AgentApprovalUi(
                            token = approval.token,
                            title = approval.title,
                            // 提问不是危险动作，别把「不可撤销」贴到问卷上。
                            riskLabel = if (approval.source == io.github.mangi.eta.agent.display.dashboard.PendingApproval.SOURCE_ASK || approval.isMemoryReview) "" else approval.riskLabel,
                            fields = approval.fields.map { it.label to it.value },
                            quiet = approval.quiet,
                            repeatCount = approval.repeatCount,
                            body = approval.body,
                            options = approval.options.map {
                                AgentApprovalOptionUi(it.id, it.label, it.description)
                            },
                            allowMultiple = approval.allowMultiple,
                            allowFreeform = !approval.isMemoryReview,
                            enabled = reviewOperations[approval.token] != true,
                        ),
                        onChoose = { id ->
                            // 返回非空 = 模型主动提问那条线：那一轮已经结束，
                            // 必须把选择当成新消息提交，否则要么不继续、要么继续的是上一步。
                            if (approval.isMemoryReview) {
                                decideMemoryReview(approval, id == io.github.mangi.eta.agent.display.dashboard.PromptOptionId.MEMORY_REVIEW_WRITE)
                            } else {
                                val followUp = AgentConfirmGuard.choose(confirmContext, approval.token, id, conversationKey)
                                if (followUp != null) onSubmit?.invoke(followUp)
                            }
                        },
                        onChooseMany = { ids ->
                            val followUp = AgentConfirmGuard.chooseMany(confirmContext, approval.token, ids, conversationKey)
                            if (followUp != null) onSubmit?.invoke(followUp)
                        },
                        onChooseFreeform = { text, extraIds ->
                            val followUp = AgentConfirmGuard.chooseFreeform(
                                confirmContext, approval.token, text, extraIds, conversationKey,
                            )
                            if (followUp != null) onSubmit?.invoke(followUp)
                        },
                        onEditingChanged = { onCardEditingChanged?.invoke(it) },
                        onSkip = {
                            if (approval.isMemoryReview) {
                                decideMemoryReview(approval, save = false)
                            } else {
                                val followUp = AgentConfirmGuard.skip(confirmContext, approval.token, conversationKey)
                                if (followUp != null) onSubmit?.invoke(followUp)
                            }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            pendingApprovals.filter {
                !it.expired() && !it.isMemoryReview && it.conversationKey.isNotBlank() && it.conversationKey != conversationKey
            }.forEach { other ->
                item(key = "approval-elsewhere-${other.token}") {
                    // 一行灰字太容易被划过去，改成带底色的卡片：标题 + 问题 + 去处理。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .background(
                                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable(enabled = onOpenConversation != null) {
                                onOpenConversation?.invoke(other.conversationKey)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "另一个会话在等你",
                                style = MiuixTheme.textStyles.body2,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "去处理",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            text = "「${other.title}」",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            item(key = ChatBottomSentinelKey) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = !keepBottomAnchored && !isAtBottom,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 12.dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.82f),
            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.86f),
        ) {
            IconButton(
                // 与输入框同一套浮起层次：消息背景接近按钮底色时仍能一眼认出。
                modifier = Modifier
                    .dropShadow(
                        shape = CircleShape,
                        shadow = Shadow(radius = 8.dp, color = Color.Black, alpha = 0.08f),
                    )
                    .squircleBorder(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        cornerRadius = IconButtonDefaults.CornerRadius,
                    ),
                onClick = {
                    onBottomAnchorChanged(true)
                    coroutineScope.launch {
                        scrollState.animateScrollToItem(bottomItemIndex)
                    }
                },
                backgroundColor = MiuixTheme.colorScheme.surfaceContainerHigh,
                minWidth = 40.dp,
                minHeight = 40.dp,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = stringResource(R.string.ui_back_to_bottom_32282e),
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }

        AnimatedVisibility(
            visible = unreadNewCount > 0,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 62.dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(180), initialScale = 0.82f),
            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.86f),
        ) {
            Row(
                modifier = Modifier
                    .dropShadow(
                        shape = CircleShape,
                        shadow = Shadow(radius = 8.dp, color = Color.Black, alpha = 0.08f),
                    )
                    .squircleBorder(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        cornerRadius = 8.dp,
                    )
                    .background(MiuixTheme.colorScheme.primaryContainer)
                    .clip(CircleShape)
                    .clickable {
                        coroutineScope.launch {
                            scrollState.animateScrollToItem(bottomItemIndex)
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MiuixTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = stringResource(R.string.chat_new_messages_count, unreadNewCount),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

private data class BottomFollowLayout(
    val enabled: Boolean,
    val bottomItemIndex: Int,
    val sentinelBottom: Int?,
    val viewportEnd: Int,
    val lastVisibleIndex: Int?,
)

internal data class BottomFollowDecision(
    val scrollByPx: Int = 0,
    val requestIndex: Int? = null,
)

internal fun resolveBottomFollowDecision(
    enabled: Boolean,
    bottomItemIndex: Int,
    sentinelBottom: Int?,
    viewportEnd: Int,
    lastVisibleIndex: Int?,
): BottomFollowDecision {
    if (!enabled) return BottomFollowDecision()
    val overflow = sentinelBottom?.minus(viewportEnd)
    return when {
        overflow != null && overflow > 0 -> BottomFollowDecision(scrollByPx = overflow)
        sentinelBottom == null &&
            lastVisibleIndex != null &&
            lastVisibleIndex < bottomItemIndex -> BottomFollowDecision(requestIndex = bottomItemIndex)
        else -> BottomFollowDecision()
    }
}

internal fun smoothBottomFollowStep(
    distancePx: Float,
    elapsedSeconds: Float,
    density: Float,
): Float {
    if (distancePx <= 0f || elapsedSeconds <= 0f) return 0f
    if (distancePx <= BOTTOM_FOLLOW_SNAP_DISTANCE_PX) return distancePx

    val frameSeconds = elapsedSeconds.coerceAtMost(BOTTOM_FOLLOW_MAX_FRAME_SECONDS)
    val easedStep = distancePx * (1f - exp(-frameSeconds / BOTTOM_FOLLOW_RESPONSE_SECONDS))
    val speedLimitedStep = BOTTOM_FOLLOW_MAX_SPEED_DP_PER_SECOND * density * frameSeconds
    return min(distancePx, min(easedStep.coerceAtLeast(BOTTOM_FOLLOW_MIN_STEP_PX), speedLimitedStep))
}

/** 该列表条目是否包含指定消息：用于搜索命中定位与高亮。 */
internal fun AgentTimelineEntry.containsMessage(messageId: String): Boolean = when (this) {
    is AgentTimelineEntry.Message -> message.id == messageId
    is AgentTimelineEntry.WorkProcess -> messages.any { message -> message.id == messageId }
}

/** 搜索命中后的临时高亮底色。 */
@Composable
private fun Modifier.searchHitHighlight(): Modifier = background(
    color = MiuixTheme.colorScheme.primary.copy(alpha = 0.15f),
    shape = RoundedCornerShape(16.dp),
)

internal sealed interface AgentTimelineEntry {
    val key: String

    data class Message(
        val message: AgentChatMessageUi,
    ) : AgentTimelineEntry {
        override val key: String = message.id
    }

    data class WorkProcess(
        override val key: String,
        val messages: List<AgentChatMessageUi>,
    ) : AgentTimelineEntry
}

/**
 * 投影层只替换真正变化的消息实例；工作过程分组若成员实例全部未变，就复用上一版条目，
 * 让已结束的分组在正文流式刷新时保持参数同一性并跳过重组。
 *
 * 注意：Compose 侧走 [projectTimelineEntries]（额外复用未变化的 Message 条目），
 * 这里保留纯函数版本供单测与一次性投影使用，两者语义一致。
 */
internal fun List<AgentChatMessageUi>.toTimelineEntries(
    previous: List<AgentTimelineEntry> = emptyList(),
): List<AgentTimelineEntry> = buildList {
    val previousWork = previous.asSequence()
        .filterIsInstance<AgentTimelineEntry.WorkProcess>()
        .associateBy { it.key }
    val workMessages = mutableListOf<AgentChatMessageUi>()

    fun flushWorkProcess() {
        if (workMessages.isEmpty()) return
        val key = "work-${workMessages.first().id}"
        val reusable = previousWork[key]?.takeIf { entry ->
            entry.messages.size == workMessages.size &&
                entry.messages.indices.all { index -> entry.messages[index] === workMessages[index] }
        }
        add(reusable ?: AgentTimelineEntry.WorkProcess(key = key, messages = workMessages.toList()))
        workMessages.clear()
    }

    this@toTimelineEntries.forEach { message ->
        if (message.isWorkProcessMessage()) {
            workMessages += message
        } else {
            flushWorkProcess()
            add(AgentTimelineEntry.Message(message))
        }
    }
    flushWorkProcess()
}

private fun AgentTimelineEntry.contentType(): Any = when (this) {
    is AgentTimelineEntry.WorkProcess -> AgentTimelineEntry.WorkProcess::class
    is AgentTimelineEntry.Message -> message::class
}

/**
 * 一轮对话（两条用户消息之间）里最后一条 Agent 正文视为最终结果，其余为中间步骤。
 * 流式传输期间当前轮次尚未结束，最后一轮不标记，等传输结束后复制按钮才出现；
 * 之前已结束轮次的最终结果不受影响。
 */
internal fun resolveFinalResultMessageIds(
    messages: List<AgentChatMessageUi>,
    isStreaming: Boolean = false,
): Set<String> {
    val ids = LinkedHashSet<String>()
    var lastAgentMessageId: String? = null
    messages.forEach { message ->
        when (message) {
            is UserMessageUi -> {
                lastAgentMessageId?.let(ids::add)
                lastAgentMessageId = null
            }
            is AgentMessageUi -> lastAgentMessageId = message.id
            else -> Unit
        }
    }
    if (!isStreaming) {
        lastAgentMessageId?.let(ids::add)
    }
    return ids
}

@Composable
private fun AgentChatBottomBar(
    draftKey: String? = null,
    messageBackdrop: LayerBackdrop?,
    input: String,
    modelPickerState: AgentModelPickerUiState,
    /** 未接入模型时输入框上方提示条的「去接入」。 */
    onOpenModelProviders: () -> Unit = {},
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    contextUsageSteps: List<StepUsageRow> = emptyList(),
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi>,
    inputSyncVersion: Int,
    messageEdit: MessageEditUiState?,
    onSubmit: (String) -> Unit,
    allowLocalSubmit: (String) -> Boolean = { false },
    onInterruptAndSubmit: (String) -> Unit,
    onQueueMessage: (String) -> Unit,
    onSteerQueuedMessage: (String) -> Unit,
    onRecallQueuedMessage: (String, String) -> Unit,
    onRemoveQueuedMessage: (String) -> Unit,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onCompactContext: () -> Unit,
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onStop: () -> Unit,
    isPaused: Boolean = false,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onOpenNavigator: () -> Unit = {},
    commands: List<AgentCommand> = emptyList(),
    commandConfirm: CommandConfirmUi? = null,
    onConfirmCommand: () -> Unit = {},
    onDismissCommandConfirm: () -> Unit = {},
    /** 命令结果卡：/status、/effort、错误提示，停留到用户关掉。 */
    commandResult: CommandResultUi? = null,
    onDismissCommandResult: () -> Unit = {},
    quickAction: ChatQuickActionUiState? = null,
    onDismissQuickAction: (Long) -> Unit = {},
    onQuickActionRetry: (Long) -> Unit = {},
    onQuickActionRefresh: (Long) -> Unit = {},
    onQuickActionCityInput: (Long, String) -> Unit = { _, _ -> },
    onQuickActionCitySelected: (Long, Long) -> Unit = { _, _ -> },
    /** 命令主动展开的面板（/help、/skills、/model）。 */
    commandPalette: CommandPaletteUi? = null,
    onPickPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    onCloseCommandPalette: () -> Unit = {},
    onLongPressPaletteEntry: (AgentPaletteEntry) -> Unit = {},
    inputResetToken: Long = 0,
    toolAccess: ToolAccessUiState,
    referenceCandidates: List<MessageReferenceUi> = emptyList(),
    pendingMessageRefs: List<MessageReferenceUi>,
    onAttachReference: (MessageReferenceUi) -> Unit,
    onRemoveReference: (String) -> Unit,
    onRefreshToolAccess: () -> Unit,
    onToggleTool: (ToolToggleItem, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding(),
    ) {
        if (messageBackdrop != null) {
            val blurColors = BlurDefaults.blurColors(
                blendColors = listOf(
                    BlendColorEntry(MiuixTheme.colorScheme.surface.copy(alpha = 0.72f))
                ),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ChatBottomFrostHeight)
                    // DstIn 让真实磨砂在顶部透明、靠近输入框时逐渐变实，消除硬裁切线。
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black),
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                    .textureBlur(
                        backdrop = messageBackdrop,
                        shape = RectangleShape,
                        blurRadius = 20f,
                        colors = blurColors,
                    ),
            )
        } else {
            // 空白主页沿用原来的轻微渐隐，不改变主页视觉。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MiuixTheme.colorScheme.surface,
                            ),
                        )
                    ),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MiuixTheme.colorScheme.surface)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        ) {
            LocalProfileSwitchToast(modifier = Modifier.fillMaxWidth())
            AnimatedVisibility(
                visible = commandResult != null,
                enter = fadeIn(tween(140)) + expandVertically(tween(160)),
                exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
            ) {
                commandResult?.let { result ->
                    AgentCommandResultCard(
                        result = result,
                        onDismiss = onDismissCommandResult,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = commandConfirm != null,
                enter = fadeIn(tween(140)) + expandVertically(tween(160)),
                exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
            ) {
                commandConfirm?.let { confirm ->
                    AgentCommandConfirmCard(
                        confirm = confirm,
                        onAccept = onConfirmCommand,
                        onDismiss = onDismissCommandConfirm,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            quickAction?.let { action ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        EtaTextButton(
                            text = stringResource(if (action.running) R.string.action_cancel else R.string.action_close),
                            onClick = { onDismissQuickAction(action.generation) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    val result = action.result
                    if (result != null) {
                        QuickActionResultCard(
                            result = result,
                            onCityInput = { query -> onQuickActionCityInput(action.generation, query) },
                            onQuickTextInput = { text -> onSubmit(text) },
                            onCitySelected = { city -> onQuickActionCitySelected(action.generation, city.id) },
                            onRetry = if (action.canRetry) ({ onQuickActionRetry(action.generation) }) else null,
                            onRefresh = if (action.canRefresh) ({ onQuickActionRefresh(action.generation) }) else null,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.voice_processing),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            val takeoverActions = LocalLiveScreenTakeoverActions.current
            val takeoverHostState = LocalLiveScreenTakeoverState.current
            LiveScreenTakeoverHost(
                state = takeoverHostState,
                onRequestTakeover = takeoverActions.request,
                onReturnToChat = {
                    takeoverActions.collapse()
                    takeoverActions.returnToChat()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                // 接管中把灵屏真实画面铺在面板里；取不到帧才退回占位卡片。
                // 未接管时留空，底部入口条自己带文案。
                if (takeoverHostState.active) {
                    val liveFrame = rememberLiveScreenFrame(active = true)
                    if (liveFrame != null) {
                        androidx.compose.foundation.Image(
                            bitmap = liveFrame.asImageBitmap(),
                            contentDescription = takeoverHostState.title,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().clipToBounds(),
                        )
                    } else {
                        LiveScreenTakeoverPlaceholder(
                            title = takeoverHostState.title,
                            hint = takeoverHostState.hint,
                            active = true,
                        )
                    }
                }
            }
            ChatNavigatorHandle(onOpen = onOpenNavigator)
            AgentChatInputBar(
                input = input,
                draftKey = draftKey,
                modelPickerState = modelPickerState,
                onOpenModelProviders = onOpenModelProviders,
                isCompacting = isCompacting,
                contextUsage = contextUsage,
                contextUsageSteps = contextUsageSteps,
                showContextUsage = showContextUsage,
                isStreaming = isStreaming,
                reasoningEffort = reasoningEffort,
                availableReasoningEfforts = availableReasoningEfforts,
                pendingImages = pendingImages,
                pendingFileReferences = pendingFileReferences,
                queuedMessages = queuedMessages,
                inputSyncVersion = inputSyncVersion,
                isEditingMessage = messageEdit != null,
                editHasLaterTurns = messageEdit?.hasLaterTurns == true,
                preserveFollowingMessages = messageEdit?.preserveFollowingMessages == true,
                onSubmit = onSubmit,
                allowLocalSubmit = allowLocalSubmit,
                onInterruptAndSubmit = onInterruptAndSubmit,
            onQueueMessage = onQueueMessage,
                onSteerQueuedMessage = onSteerQueuedMessage,
                onRecallQueuedMessage = onRecallQueuedMessage,
                onRemoveQueuedMessage = onRemoveQueuedMessage,
                onReasoningEffortChange = onReasoningEffortChange,
                onCompactContext = onCompactContext,
                canCompactContext = canCompactContext,
                onModelSelected = onModelSelected,
                onStop = onStop,
            isPaused = isPaused,
            onPause = onPause,
            onResume = onResume,
                onAttachImage = onAttachImage,
                onRemoveImage = onRemoveImage,
                onAttachFiles = onAttachFiles,
                onAttachFolder = onAttachFolder,
                onAttachFilePath = onAttachFilePath,
                onRemoveFileReference = onRemoveFileReference,
                onCancelMessageEdit = onCancelMessageEdit,
                commands = commands,
                pinnedPalette = commandPalette,
                onPickPaletteEntry = onPickPaletteEntry,
                onClosePalette = onCloseCommandPalette,
                onLongPressPaletteEntry = onLongPressPaletteEntry,
                suppressPalette = commandResult != null || quickAction != null,
                inputResetToken = inputResetToken,
                toolAccess = toolAccess,
                referenceCandidates = referenceCandidates,
                pendingMessageRefs = pendingMessageRefs,
                onAttachReference = onAttachReference,
                onRemoveReference = onRemoveReference,
                onRefreshToolAccess = onRefreshToolAccess,
                onToggleTool = onToggleTool,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private val ChatBottomFrostHeight = 24.dp

/**
 * @ 引用候选只保留最近这么多条：输入面板本来也只显示尾部若干条，
 * 更早的消息即使算出来也会被丢弃。常量提到这里，避免和投影逻辑里的字面量走散。
 */
private const val REFERENCE_CANDIDATE_LIMIT = 80

private const val ChatBottomSentinelKey = "agent-chat-bottom-sentinel"
private const val BOTTOM_FOLLOW_RESPONSE_SECONDS = 0.085f
private const val BOTTOM_FOLLOW_MAX_FRAME_SECONDS = 0.05f
private const val BOTTOM_FOLLOW_MAX_SPEED_DP_PER_SECOND = 720f
private const val BOTTOM_FOLLOW_MIN_STEP_PX = 0.5f
private const val BOTTOM_FOLLOW_SNAP_DISTANCE_PX = 0.75f
/** 搜索命中高亮保持时长。 */
private const val SEARCH_HIGHLIGHT_DURATION_MS = 2400L

internal fun resolveKeepBottomAnchored(
    current: Boolean,
    isUserDragging: Boolean,
    isAtBottom: Boolean,
): Boolean = when {
    isUserDragging -> isAtBottom
    isAtBottom -> true
    else -> current
}

internal fun resolveBottomFollowEnabled(
    isStreaming: Boolean,
    keepBottomAnchored: Boolean,
    isUserDragging: Boolean,
    isBottomSettling: Boolean = false,
): Boolean = (isStreaming || isBottomSettling) && keepBottomAnchored && !isUserDragging

internal fun shouldRequestInitialBottom(
    isStreaming: Boolean,
    keepBottomAnchored: Boolean,
    isUserDragging: Boolean,
): Boolean = isStreaming && keepBottomAnchored && !isUserDragging

@Composable
private fun EmptyChatState(
    showSuggestions: Boolean,
    onSuggestionClick: (String) -> Unit,
    /** 有可用模型才显示建议词；没模型时先解决「发不出去」的问题。 */
    modelReady: Boolean,
    onOpenModelProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val character = LocalRoleplayChat.current
    val isCharacterConversation = character != null
    val suggestions = listOf(
        SuggestionItem(
            title = stringResource(R.string.ui_analyze_current_screen_ebf08f),
            icon = Icons.Rounded.DocumentScanner,
            prompt = stringResource(R.string.suggestion_analyze_screen_prompt),
        ),
        SuggestionItem(
            title = stringResource(R.string.ui_open_wechat_6b2c28),
            icon = Icons.Rounded.RocketLaunch,
            prompt = stringResource(R.string.suggestion_open_wechat_prompt),
        ),
        SuggestionItem(
            title = stringResource(R.string.ui_browse_the_web_da7afb),
            icon = Icons.Rounded.Language,
            prompt = stringResource(R.string.suggestion_browse_web_prompt),
        ),
        SuggestionItem(
            title = stringResource(R.string.ui_check_memory_pressure_2d9600),
            icon = Icons.Rounded.Terminal,
            prompt = stringResource(R.string.suggestion_memory_pressure_prompt),
        ),
    )

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ── 3.5.2 品牌英雄区：光晕 + 渐变圆环 + 发光星核 ──────────────
            // 角色对话沿用角色头像，但套一圈品牌渐变环；普通会话放大的发光星核。
            if (character != null) {
                EtaGradientRing(
                    modifier = Modifier.size(108.dp),
                ) {
                    CharacterAvatar(
                        name = character.characterName,
                        avatarPath = character.avatarPath,
                        size = 88.dp,
                        shape = CircleShape,
                    )
                }
            } else {
                EtaBrandHero(modifier = Modifier.size(160.dp))
            }

            Spacer(modifier = Modifier.height(EtaDesign.Space.LG))

            Text(
                text = when {
                    character != null -> character.characterName
                    modelReady -> stringResource(R.string.ui_how_can_i_help_you_e75391)
                    else -> "先接入一个模型"
                },
                style = MiuixTheme.textStyles.headline1,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )

            // 主标题下方一行渐变副标题：既点亮首屏，又用同一套品牌色标。
            Text(
                text = when {
                    character != null -> stringResource(R.string.chat_character_story_start)
                    modelReady -> "Eta Ultra · 随时为你而亮"
                    else -> "接入模型，点亮这段对话"
                },
                style = MiuixTheme.textStyles.body2,
                color = EtaDesign.Brand.Violet,
                modifier = Modifier.padding(top = EtaDesign.Space.XS),
            )
            Spacer(
                modifier = Modifier
                    .padding(top = EtaDesign.Space.SM)
                    .fillMaxWidth(0.28f)
                    .height(2.dp)
                    .background(EtaChatVisuals.gradient()),
            )

            Spacer(modifier = Modifier.height(EtaDesign.Space.XL))

            if (!modelReady) {
                ModelSetupCard(
                    onOpenModelProviders = onOpenModelProviders,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }

            AnimatedVisibility(
                visible = showSuggestions && !isCharacterConversation && modelReady,
                enter = fadeIn(
                    animationSpec = tween(durationMillis = io.github.mangi.eta.ui.components.EtaDesign.Motion.MEDIUM_MS)
                ) + slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    initialOffsetY = { it / 3 },
                ),
                exit = fadeOut(
                    animationSpec = tween(durationMillis = io.github.mangi.eta.ui.components.EtaDesign.Motion.FAST_MS)
                ) + slideOutVertically(
                    animationSpec = tween(durationMillis = io.github.mangi.eta.ui.components.EtaDesign.Motion.FAST_MS),
                    targetOffsetY = { it / 4 },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    suggestions.chunked(2).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowItems.forEach { item ->
                                SuggestionCard(
                                    item = item,
                                    onClick = { onSuggestionClick(item.prompt) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 空会话 + 没有可用模型时的引导卡。
 *
 * 为什么不用气泡 tour：配置模型要跨三层页面、还要填 Key，
 * 气泡挡着反而不好操作；这里直接把入口摆在首屏正中间，一步进目录。
 */
@Composable
private fun ModelSetupCard(
    onOpenModelProviders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 不用 EtaCard：它的 insideMargin 在这张「标题 + 两行说明 + 按钮」的卡上会让首行
    // 贴到圆角内沿，实测被白色圆角裁掉半行。这里改成自绘容器 + 显式 padding，
    // 内边距由 padding 保证，内容一定落在 surface 之内。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .squircleSurface(color = MiuixTheme.colorScheme.surface, cornerRadius = 20.dp)
            .squircleBorder(
                width = 0.5.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                cornerRadius = 20.dp,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Text(
            text = "还没有可用的模型",
            style = MiuixTheme.textStyles.body1,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = "接入一个供应商和模型就能开始对话。目录里有一批现成配置，填个 Key 就行。",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
        )
        EtaTextButton(
            text = "从目录添加",
            onClick = onOpenModelProviders,
        )
    }
}

@Composable
private fun SuggestionCard(
    item: SuggestionItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // hover/press 只驱动缩放，点击回调保持原样；缩放动画时长统一走 EtaDesign.Motion。
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else if (hovered) 1.03f else 1f,
        animationSpec = EtaDesign.Motion.medium(),
        label = "suggestion_scale",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .squircleSurface(
                color = MiuixTheme.colorScheme.surface,
                cornerRadius = EtaDesign.Radius.MD,
            )
            .then(
                // 渐变描边：hover/press 时更亮，静止时也能看出品牌轮廓。
                Modifier.gradientBorder(
                    width = if (hovered || pressed) 1.2.dp else 0.6.dp,
                    shape = RoundedCornerShape(EtaDesign.Radius.MD),
                    alpha = if (hovered || pressed) 0.9f else 0.55f,
                ),
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = EtaDesign.Space.LG, vertical = EtaDesign.Space.LG),
    ) {
        // 图标渐变底：一个药丸形渐变衬底托住线性图标。
        Box(
            modifier = Modifier
                .size(EtaDesign.Size.IconLg)
                .clip(RoundedCornerShape(EtaDesign.Radius.SM))
                .background(EtaChatVisuals.gradient(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(EtaDesign.Size.IconSm),
                tint = EtaDesign.Brand.Indigo,
            )
        }
        Spacer(modifier = Modifier.height(EtaDesign.Space.MD))
        Text(
            text = item.title,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class SuggestionItem(
    val title: String,
    val icon: ImageVector,
    val prompt: String,
)

/**
 * 会话框上方的小白条：上滑（或轻点）呼出会话导航。
 *
 * 顶栏已经有历史、新建、模型、⋯ 一排入口，再塞一个只会更挤；
 * 长会话里往回翻的动作天然发生在输入框附近，所以把入口挪到这里。
 */
@Composable
private fun ChatNavigatorHandle(onOpen: () -> Unit) {
    val density = LocalDensity.current
    val triggerPx = with(density) { 16.dp.toPx() }
    var upwardDrag by remember { mutableFloatStateOf(0f) }
    // 外面这层只负责把热区摆到中间，本身不吃手势：只有小白条周围那一小块能滑能点，
    // 否则整行都会变成隐形按钮，误触概率太高。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(14.dp)
                .clickable(onClick = onOpen)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { upwardDrag = 0f },
                        onDragCancel = { upwardDrag = 0f },
                        onDragEnd = {
                            // 只认「往上」的位移，往下拖当作误触直接丢弃。
                            if (upwardDrag <= -triggerPx) onOpen()
                            upwardDrag = 0f
                        },
                    ) { _, dragAmount ->
                        upwardDrag = (upwardDrag + dragAmount).coerceAtMost(0f)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .background(
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.36f),
                        shape = RoundedCornerShape(2.dp),
                    ),
            )
        }
    }
}
