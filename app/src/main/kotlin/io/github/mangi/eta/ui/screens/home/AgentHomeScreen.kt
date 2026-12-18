package io.github.mangi.eta.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.agent.display.dashboard.AgentConfirmGuard
import io.github.mangi.eta.agent.planning.TaskPlanSnapshot
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.ui.app.AgentCommands
import io.github.mangi.eta.ui.components.AgentChatBody
import io.github.mangi.eta.ui.components.LocalRoleplayChat
import io.github.mangi.eta.ui.components.chatConversationCompositionKey
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentCommand
import io.github.mangi.eta.ui.model.AgentPaletteEntry
import io.github.mangi.eta.ui.model.CommandPaletteUi
import io.github.mangi.eta.ui.model.CommandResultUi
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.ui.model.ToolAccessUiState
import io.github.mangi.eta.ui.model.ToolToggleItem
import io.github.mangi.eta.ui.model.ToolToggleKind
import io.github.mangi.eta.ui.model.AgentHomeAction
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.roleplayChatUi
import io.github.mangi.eta.ui.model.localDailyIntent

/**
 * AgentChatHome：首屏为聊天主舞台。
 *
 * 顶部入口统一由 [io.github.mangi.eta.ui.app.AgentAppShell] 提供，
 * 本 Screen 只负责消息流、Run trace、工具摘要和底部输入框。
 */
@Composable
internal fun AgentHomeScreen(
    state: AgentChatHomeUiState,
    modelPickerState: AgentModelPickerUiState,
    conversationKey: String?,
    modifier: Modifier = Modifier,
    /** 斜杠命令表：内置命令 + 已启用技能，由上层注入。 */
    commands: List<AgentCommand> = AgentCommands.builtIns,
    /** 命令结果卡与主动展开的命令面板。 */
    commandResult: CommandResultUi? = null,
    commandPalette: CommandPaletteUi? = null,
    isPaused: Boolean = false,
    onAction: (AgentHomeAction) -> Unit,
    /** AI 翻译回调：走模型直连通道，结果直接回到翻译面板。 */
    onTranslateMessage: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    /** 消息点赞/点踩：{messageId: true/false}，由根节点从应用状态注入。 */
    messageRatings: Map<String, Boolean> = emptyMap(),
    onRateMessage: (String, Boolean) -> Unit = { _, _ -> },
    /** 输入框上方两个入口用的工具/技能开关状态。 */
    toolAccess: ToolAccessUiState = ToolAccessUiState(),
    onRefreshToolAccess: () -> Unit = {},
    /** 未接入模型时，空状态卡与提示条上的「去接入」。 */
    onOpenModelProviders: () -> Unit = {},
    isDrawerOpen: Boolean = false,
    taskPlanSnapshot: TaskPlanSnapshot? = null,
    taskPlanRunId: String? = null,
    canLoadEarlierMessages: Boolean = false,
    onLoadEarlierMessages: () -> Unit = {},
    /** 灵屏会话活跃时，输入区上方出现接管面板；点击直接在应用内打开查看器。 */
    liveTakeoverAvailable: Boolean = false,
    onRequestLiveTakeover: () -> Unit = {},
    onReturnToChat: () -> Unit = {},
) {
    // 审批卡按会话归属：切会话时告诉 Guard「现在看的是哪个」，别的会话的卡不在这里显示。
    LaunchedEffect(conversationKey) {
        AgentConfirmGuard.bindConversation(conversationKey.orEmpty())
    }
    val showReasoning by SettingsDataStore.showReasoningFlow().collectAsStateWithLifecycle(initialValue = true)
    // 回调提升：这些 wrapper 只捕获稳定的 onAction，remember 住后 AgentChatBody
    // 的参数实例不再每帧重建，聊天子树不会随任意状态变化整体重组。
    val onReasoningEffortChange = remember(onAction) { { effort: ReasoningEffort -> onAction(AgentHomeAction.ReasoningEffortChanged(effort)) } }
    val onCompactContext = remember(onAction) { { onAction(AgentHomeAction.CompactContext) } }
    val onModelSelected = remember(onAction) { { model: String -> onAction(AgentHomeAction.ModelSelected(model)) } }
    val onSubmit = remember(onAction) { { text: String -> onAction(AgentHomeAction.SubmitMessage(text)) } }
    val onInterruptAndSubmit = remember(onAction) { { text: String -> onAction(AgentHomeAction.InterruptAndSubmitMessage(text)) } }
    val onQueueMessage = remember(onAction) { { text: String -> onAction(AgentHomeAction.QueueMessage(text)) } }
    val onSteerQueuedMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.SteerQueuedMessage(id)) } }
    val onRecallQueuedMessage = remember(onAction) { { id: String, draft: String -> onAction(AgentHomeAction.RecallQueuedMessage(id, draft)) } }
    val onRemoveQueuedMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.RemoveQueuedMessage(id)) } }
    val onStop = remember(onAction) { { onAction(AgentHomeAction.StopRun) } }
    val onPause = remember(onAction) { { onAction(AgentHomeAction.PauseRun) } }
    val onResume = remember(onAction) { { onAction(AgentHomeAction.ResumeRun) } }
    val onAttachImage = remember(onAction) { { uri: String -> onAction(AgentHomeAction.ImageAttached(uri)) } }
    val onRemoveImage = remember(onAction) { { id: String -> onAction(AgentHomeAction.RemoveImage(id)) } }
    val onAttachFiles = remember(onAction) { { uris: List<String> -> onAction(AgentHomeAction.FilesAttached(uris)) } }
    val onAttachFolder = remember(onAction) { { uri: String -> onAction(AgentHomeAction.FolderAttached(uri)) } }
    val onAttachFilePath = remember(onAction) { { path: String -> onAction(AgentHomeAction.FilePathAttached(path)) } }
    val onRemoveFileReference = remember(onAction) { { id: String -> onAction(AgentHomeAction.RemoveFileReference(id)) } }
    val onEditMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.EditMessage(id)) } }
    val onCancelMessageEdit = remember(onAction) { { onAction(AgentHomeAction.CancelMessageEdit) } }
    val onSearchJumpConsumed = remember(onAction) { { onAction(AgentHomeAction.SearchJumpConsumed) } }
    val onResumeInterruptedRun = remember(onAction) { { onAction(AgentHomeAction.ResumeInterruptedRun) } }
    val onDismissInterruptedRun = remember(onAction) { { onAction(AgentHomeAction.DismissInterruptedRun) } }
    val onDeleteMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.DeleteMessage(id)) } }
    val onRegenerateMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.RegenerateMessage(id)) } }
    val onRegenerateWithModel = remember(onAction) { { id: String -> onAction(AgentHomeAction.RegenerateMessageWithModel(id)) } }
    val onSelectReplyCandidate = remember(onAction) { { id: String, index: Int -> onAction(AgentHomeAction.SelectReplyCandidate(id, index)) } }
    val onForkMessage = remember(onAction) { { id: String -> onAction(AgentHomeAction.ForkMessage(id)) } }
    val onOpenNavigator = remember(onAction) { { onAction(AgentHomeAction.OpenConversationNavigator) } }
    val onDismissCommandResult = remember(onAction) { { onAction(AgentHomeAction.DismissCommandResult) } }
    val onContinueAnsweredQuestions = remember(onAction) { { key: String -> onAction(AgentHomeAction.ContinueAnsweredQuestions(key)) } }
    val onDismissQuickAction = remember(onAction) { { generation: Long -> onAction(AgentHomeAction.DismissQuickAction(generation)) } }
    val onQuickActionRetry = remember(onAction) { { generation: Long -> onAction(AgentHomeAction.QuickActionRetry(generation)) } }
    val onQuickActionRefresh = remember(onAction) { { generation: Long -> onAction(AgentHomeAction.QuickActionRefresh(generation)) } }
    val onQuickActionCityInput = remember(onAction) { { generation: Long, query: String -> onAction(AgentHomeAction.QuickActionCityInput(generation, query)) } }
    val onQuickActionCitySelected = remember(onAction) { { generation: Long, cityId: Long -> onAction(AgentHomeAction.QuickActionCitySelected(generation, cityId)) } }
    val onPickPaletteEntry = remember(onAction) { { entry: AgentPaletteEntry -> onAction(AgentHomeAction.PickPaletteEntry(entry.key)) } }
    val onCloseCommandPalette = remember(onAction) { { onAction(AgentHomeAction.CloseCommandPalette) } }
    val onLongPressPaletteEntry = remember(onAction) { { entry: AgentPaletteEntry -> onAction(AgentHomeAction.ShowPaletteEntryDetail(entry.key)) } }
    val onConfirmCommand = remember(onAction) { { onAction(AgentHomeAction.ConfirmAgentCommand) } }
    val onDismissCommandConfirm = remember(onAction) { { onAction(AgentHomeAction.DismissAgentCommandConfirm) } }
    val onAttachReference = remember(onAction) { { ref: MessageReferenceUi -> onAction(AgentHomeAction.AttachMessageReference(ref)) } }
    val onRemoveReference = remember(onAction) { { id: String -> onAction(AgentHomeAction.RemoveMessageReference(id)) } }
    val onToggleTool = remember(onAction) { { item: ToolToggleItem, enabled: Boolean ->
        when (item.kind) {
            ToolToggleKind.Mcp -> onAction(AgentHomeAction.ToggleMcpServer(item.id, enabled))
            ToolToggleKind.Skill -> onAction(AgentHomeAction.ToggleSkill(item.id, enabled))
        }
    } }
    val onSuggestionClick = remember(onAction) { { prompt: String -> onAction(AgentHomeAction.SubmitMessage(prompt)) } }
    val onOpenBrowser = remember(onAction) { { onAction(AgentHomeAction.OpenBrowser) } }
    val onOpenConversation = remember(onAction) { { key: String -> onAction(AgentHomeAction.OpenConversation(key)) } }
    key(chatConversationCompositionKey(conversationKey)) {
        CompositionLocalProvider(LocalRoleplayChat provides state.roleplayChatUi()) {
        Column(modifier = modifier) {
        AgentChatBody(
            messages = state.messages,
            showReasoning = showReasoning,
            draftKey = conversationKey,
            modelPickerState = modelPickerState,
            onOpenModelProviders = onOpenModelProviders,
            liveTakeoverAvailable = liveTakeoverAvailable,
            onRequestLiveTakeover = onRequestLiveTakeover,
            onReturnToChat = onReturnToChat,
            isCompacting = state.isCompacting,
            input = state.input,
            isStreaming = state.isStreaming,
            reasoningEffort = state.reasoningEffort,
            availableReasoningEfforts = state.availableReasoningEfforts,
            pendingImages = state.pendingImages,
            pendingFileReferences = state.pendingFileReferences,
            messageEdit = state.messageEdit,
            onReasoningEffortChange = onReasoningEffortChange,
            onCompactContext = onCompactContext,
            canCompactContext = state.canCompactContext,
            onModelSelected = onModelSelected,
            onSubmit = onSubmit,
            allowLocalSubmit = { text -> state.localDailyIntent(text) != null },
            onInterruptAndSubmit = onInterruptAndSubmit,
            onQueueMessage = onQueueMessage,
            queuedMessages = state.queuedMessages,
            onSteerQueuedMessage = onSteerQueuedMessage,
            onRecallQueuedMessage = onRecallQueuedMessage,
            onRemoveQueuedMessage = onRemoveQueuedMessage,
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
            searchJump = state.searchJump,
            onSearchJumpConsumed = onSearchJumpConsumed,
            resumableRun = state.resumableRun,
            onResumeInterruptedRun = onResumeInterruptedRun,
            onDismissInterruptedRun = onDismissInterruptedRun,
            onDeleteMessage = onDeleteMessage,
            onRegenerateMessage = onRegenerateMessage,
            onRegenerateWithModel = onRegenerateWithModel,
            onTranslateMessage = onTranslateMessage,
            messageRatings = messageRatings,
            onRateMessage = onRateMessage,
            onSelectReplyCandidate = onSelectReplyCandidate,
            onForkMessage = onForkMessage,
            onOpenNavigator = onOpenNavigator,
            commands = commands,
            commandResult = commandResult,
            onDismissCommandResult = onDismissCommandResult,
            onContinueAnsweredQuestions = onContinueAnsweredQuestions,
            quickAction = state.quickAction,
            onDismissQuickAction = onDismissQuickAction,
            onQuickActionRetry = onQuickActionRetry,
            onQuickActionRefresh = onQuickActionRefresh,
            onQuickActionCityInput = onQuickActionCityInput,
            onQuickActionCitySelected = onQuickActionCitySelected,
            commandPalette = commandPalette,
            onPickPaletteEntry = onPickPaletteEntry,
            onCloseCommandPalette = onCloseCommandPalette,
            onLongPressPaletteEntry = onLongPressPaletteEntry,
            // 外部要往输入框写字（点了技能把 /名字 填回去）必须带上同步令牌，否则输入框不跟随。
            inputSyncVersion = state.inputSyncVersion,
            commandConfirm = state.commandConfirm,
            inputResetToken = state.inputResetToken,
            onConfirmCommand = onConfirmCommand,
            onDismissCommandConfirm = onDismissCommandConfirm,
            toolAccess = toolAccess,
            pendingMessageRefs = state.pendingMessageRefs,
            onAttachReference = onAttachReference,
            onRemoveReference = onRemoveReference,
            onRefreshToolAccess = onRefreshToolAccess,
            onToggleTool = onToggleTool,
            onSuggestionClick = onSuggestionClick,
            onOpenBrowser = onOpenBrowser,
            isDrawerOpen = isDrawerOpen,
            onOpenConversation = onOpenConversation,
            taskPlanSnapshot = taskPlanSnapshot,
            taskPlanRunId = taskPlanRunId,
            canLoadEarlierMessages = canLoadEarlierMessages,
            onLoadEarlierMessages = onLoadEarlierMessages,
            modifier = Modifier.weight(1f),
        )
        }
        }
    }
}
