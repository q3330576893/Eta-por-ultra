package io.github.mangi.eta.ui.app

import io.github.mangi.eta.agent.model.AgentContextSnapshot

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.AgentFileReferenceGateway
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.media.AgentImageCodec
import io.github.mangi.eta.agent.display.dashboard.ApprovalFollowUpDispatcher
import io.github.mangi.eta.agent.planning.TaskContinuationRuntime
import io.github.mangi.eta.agent.planning.TaskContinuationStatus
import io.github.mangi.eta.agent.model.AgentSkillCommandPromptCodec
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.agent.model.AgentFileReferencePolicy
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentTextCompleter
import io.github.mangi.eta.agent.model.ConversationTitleGenerator
import io.github.mangi.eta.agent.model.MAX_TRANSLATION_CHARS
import io.github.mangi.eta.agent.model.translationSystemPrompt
import io.github.mangi.eta.agent.tool.AgentVisionPreflight
import io.github.mangi.eta.ui.components.AgentInputDrafts
import io.github.mangi.eta.agent.quickactions.DailyCommandResult
import io.github.mangi.eta.agent.quickactions.DailyIntent
import io.github.mangi.eta.ui.model.localDailyIntent
import io.github.mangi.eta.agent.quickactions.DailyIntentRouter
import io.github.mangi.eta.agent.quickactions.QuickActionsExecutor
import io.github.mangi.eta.agent.quickactions.WeatherCity
import io.github.mangi.eta.ui.model.ChatQuickActionUiState
import java.time.Instant
import io.github.mangi.eta.agent.roleplay.RoleplayBinding
import io.github.mangi.eta.agent.roleplay.CharacterMacros
import io.github.mangi.eta.agent.roleplay.CharacterCardCodec
import io.github.mangi.eta.agent.roleplay.RoleplayMessageLink
import io.github.mangi.eta.agent.roleplay.RoleplayMessageState
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.CharacterRepository
import io.github.mangi.eta.data.repository.ConversationSearchRepository
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import io.github.mangi.eta.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.AgentRunArchiveStore
import io.github.mangi.eta.agent.runtime.AgentRunCheckpointStore
import io.github.mangi.eta.agent.runtime.AgentRuntimeClient
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.eta.agent.runtime.RunControl
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.db.ConversationCategoryEntity
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageRecordEntity
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.data.model.ProjectWorkingDirKind
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.EtaBackupRepository
import io.github.mangi.eta.data.repository.EtaBackupSummary
import io.github.mangi.eta.data.repository.ProjectRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.app.AgentCommands
import io.github.mangi.eta.ui.model.AgentChatHomeUiState
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.MessageReferenceUi
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.BranchNodeUi
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.AgentCommand
import io.github.mangi.eta.ui.model.AgentCommandInput
import io.github.mangi.eta.ui.model.AgentCommandKind
import io.github.mangi.eta.ui.model.AgentPaletteEntry
import io.github.mangi.eta.ui.model.AgentPalettePayload
import io.github.mangi.eta.ui.model.CommandPaletteUi
import io.github.mangi.eta.ui.model.CommandResultUi
import io.github.mangi.eta.ui.model.commandPaletteEntries
import io.github.mangi.eta.ui.model.CommandConfirmUi
import io.github.mangi.eta.ui.model.ConversationModeUi
import io.github.mangi.eta.ui.model.ConversationNavEntry
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.model.MessageEditUiState
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import io.github.mangi.eta.ui.model.PendingImageUi
import io.github.mangi.eta.ui.model.QueuedMessageUi
import io.github.mangi.eta.ui.model.AgentSendIntent
import io.github.mangi.eta.ui.model.AgentSendDeliveryUi
import io.github.mangi.eta.ui.model.AgentSendDeliveryStatus
import io.github.mangi.eta.agent.runtime.AgentSupplementReceipt
import io.github.mangi.eta.agent.runtime.AgentSupplementStatus
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.model.contentMatches
import io.github.mangi.eta.ui.model.SearchJumpUiState
import io.github.mangi.eta.ui.model.SkillItemUi
import io.github.mangi.eta.ui.model.ResumableRunUiState
import io.github.mangi.eta.ui.model.firstMatchMessageId
import io.github.mangi.eta.ui.model.navEntries
import io.github.mangi.eta.ui.model.parseAgentCommand
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

internal class AgentAppState(
    context: Context,
    private val scope: CoroutineScope,
    initialConversations: AgentConversationStore.Snapshot? = AgentConversationStore.preloadedSnapshot(),
    private val quickActionExecutor: suspend (Context, DailyIntent, WeatherCity?, Boolean) -> DailyCommandResult =
        { app, request, city, refresh ->
            QuickActionsExecutor.execute(app, request, selectedCity = city, forceRefresh = refresh)
        },
    private val observeRuntimeOnStart: Boolean = true,
    private val monotonicMillis: () -> Long = android.os.SystemClock::elapsedRealtime,
    private val runtimeConfigResolver: suspend (String?) -> AgentModelClient.ModelConfig? = { modelId ->
        withContext(Dispatchers.IO) { RuntimeConfigRepository.runtimeConfigFor(modelId) }
    },
) {
    private val appContext = context.applicationContext

    /**
     * 首帧用的会话快照：预热命中就是内存快照，未命中先用空快照撑起界面，
     * 真正的加载在 [init] 里异步完成，主线程不再 runBlocking 等数据库。
     */
    private val startupSnapshot = initialConversations ?: AgentConversationStore.emptySnapshot()

    /** 会话快照是否已落地；false 时首帧显示占位，避免「空列表 → 真实列表」闪一下。 */
    var conversationsReady by mutableStateOf(initialConversations != null)
        private set

    private val runConversationIds = mutableMapOf<String, String>()
    private val runMessageProjector = AgentRunMessageProjector()
    private val replayGate = AgentReplayGate()
    internal var lastReplayCounts: AgentRunReplayReducer.Counts? = null
        private set
    private val runEventCoalescer = AgentRunEventCoalescer()
    private val runEventFlushJobs = mutableMapOf<String, Job>()
    private var currentRunId: String? = null
    private var currentRunJob: Job? = null
    /** 聊天快捷任务与 Overlay 各自持有代次和 Job，互不复用运行状态。 */
    private var quickActionJob: Job? = null
    private var quickActionGeneration = 0L

    /** 同时运行的会话上限，与 Runtime 侧保持一致。 */
    private val maxConcurrentRuns = 3

    /** 进行中的 run 记在 runConversationIds 里，用它当并发计数。 */
    private fun hasRunCapacity(): Boolean = runConversationIds.size < maxConcurrentRuns
    /** 最近一次请求被裁掉的轮次/条数：只用于顶栏提示，界面与数据库都不删。 */
    var historyTrimNotice by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /**
     * 斜杠命令表：内置命令 + 已启用技能展开出的技能命令。
     *
     * 界面层在技能开关变化时回填，保证「面板里看到的命令」与「能被解析执行的命令」是同一份。
     */
    var agentCommands by mutableStateOf(AgentCommands.builtIns)
        private set

    fun updateSkillCatalog(skills: List<SkillItemUi>) {
        agentCommands = AgentCommands.withSkills(skills)
    }

    /** 命令面板的主动展开（/help、/skills、/model）；null 表示只按输入前缀显示。 */
    var commandPalette by mutableStateOf<CommandPaletteUi?>(null)
        private set
    private val persistenceLock = Any()
    private var persistenceJob: Job? = null
    // 导入期间暂停保存：旧状态的增量保存会删除刚导入的会话；导入成功后整体重载，失败时数据库已回滚。
    private var persistencePaused = false
    private var checkpointRestoreInProgress = false
    private var checkpointRestoreSummariesDirty = false
    private val runtimeRecoveryInProgress = AtomicBoolean(false)
    private val defaultThinkingEnabled = agentBooleanForUi(Prefs.Keys.AGENT_THINKING_ENABLED)
    /** 导入备份期间串行化会话加载，避免与保存/重载交叉。 */
    private val conversationLoadMutex = Mutex()

    @Volatile
    private var conversationPersistence = AgentConversationPersistence(startupSnapshot)
    /** 新建会话待落库的分类（会话在首次发送时才真正生成）。 */
    private var pendingConversationCategory: String? = null
    private var currentReasoningCapabilities: ModelReasoningCapabilities? = null
    private var providers: List<ProviderSetting> = emptyList()
    private var defaultModelId: String? = null
    private var defaultProviderId: String? = null
    private var fileAttachmentOwnerVersion = 0L
    private class ImageSubmission(val key: String, val state: AgentChatHomeUiState) {
        var job: Job? = null
    }
    private val imageSubmissions = mutableMapOf<String?, ImageSubmission>()
    private var imageSubmissionGeneration = 0L

    private fun cancelImageSubmission(conversationId: String?) {
        imageSubmissionGeneration++
        imageSubmissions.remove(conversationId)?.job?.cancel()
    }

    private fun cancelImageSubmissions() {
        imageSubmissionGeneration++
        imageSubmissions.values.toList().forEach { it.job?.cancel() }
        imageSubmissions.clear()
    }

    // Streaming deltas do not edit the draft; explicit edits and request identity changes do.
    private fun sameImageSubmissionState(a: AgentChatHomeUiState, b: AgentChatHomeUiState): Boolean =
        a.input == b.input && a.inputResetToken == b.inputResetToken && a.inputSyncVersion == b.inputSyncVersion &&
            a.pendingImages == b.pendingImages &&
            a.pendingFileReferences == b.pendingFileReferences && a.pendingMessageRefs == b.pendingMessageRefs &&
            a.messageEdit == b.messageEdit && a.modelId == b.modelId && a.reasoningEffort == b.reasoningEffort &&
            a.roleplay == b.roleplay && a.samplingOverride == b.samplingOverride &&
            a.compareModelIds == b.compareModelIds && a.isFanoutRunning == b.isFanoutRunning &&
            a.isStreaming == b.isStreaming && a.isCompacting == b.isCompacting &&
            a.queuedMessages == b.queuedMessages &&
            (a.isStreaming || (a.messages == b.messages && a.history == b.history && a.journal == b.journal))

    private suspend fun resolveRunConfig(modelId: String?, effort: ReasoningEffort): AgentModelClient.ModelConfig? {
        val permittedEffort = if (agentBooleanForUi(Prefs.Keys.AGENT_THINKING_ENABLED)) effort else ReasoningEffort.OFF
        return runtimeConfigResolver(modelId)?.copy(
            terminalTools = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            browserTools = agentBooleanForUi(Prefs.Keys.AGENT_BROWSER_TOOLS),
            deviceDirectTools = agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
            deviceSensitiveReadTools = agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
            deviceSensitiveActionTools = agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
            appRuntimeInspectDeep = agentBooleanForUi(Prefs.Keys.AGENT_APP_RUNTIME_INSPECT_DEEP_TOOLS),
            subagentTools = agentBooleanForUi(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
            thinkingEnabled = permittedEffort.enablesReasoning,
            reasoningEffort = permittedEffort,
        )
    }

    /**
     * 一次性翻译一段文本：复用当前选中模型，走 [AgentTextCompleter] 的无工具直连通道。
     * targetLanguage 为语言标签（如 "zh"/"en"）；缺省或无法识别时跟随系统语言。
     * 失败抛异常，由调用方决定提示。
     */
    suspend fun translateMessage(text: String, modelId: String?, targetLanguage: String? = null): String {
        val config = resolveRunConfig(modelId, ReasoningEffort.OFF)
            ?: runtimeConfigResolver(modelId)
            ?: throw IllegalStateException("尚未选择可用模型")
        val target = targetLanguage?.takeIf { it.isNotBlank() }?.let { tag ->
            runCatching { Locale.forLanguageTag(tag).displayName }.getOrNull()
        }.orEmpty()
        val language = target.ifBlank { Locale.getDefault().displayName.ifBlank { "中文" } }
        return withContext(Dispatchers.IO) {
            AgentTextCompleter(config).completeText(
                systemPrompt = translationSystemPrompt(language),
                userText = text,
                maxChars = MAX_TRANSLATION_CHARS,
            )
        }
    }

    /** Resolve before consuming anything. A late result owns neither a new draft nor another run. */
    private fun admitImageSubmission(
        conversationId: String?,
        state: AgentChatHomeUiState,
        key: String,
        onAdmitted: (AgentModelClient.ModelConfig) -> Unit,
    ) {
        if (persistencePaused || modelPickerState.isChanging || (!state.isStreaming && !hasRunCapacity())) return
        imageSubmissions[conversationId]?.let { existing ->
            if (existing.key == key && sameImageSubmissionState(existing.state, state)) return
            cancelImageSubmission(conversationId)
        }
        val submission = ImageSubmission(key, state)
        val ownerVersion = fileAttachmentOwnerVersion
        val selected = selectedConversationId
        val modelId = state.effectiveModelId
        val providerSnapshot = providers
        val selectedProvider = defaultProviderId
        val selectedModel = defaultModelId
        val draftKey = selected ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY
        val liveDraft = AgentInputDrafts.get(draftKey)
        val storedDraft = selected?.let { ChatDraftStore.load(appContext, it) }
        val injectionVersion = AgentInputDrafts.injectVersion
        fun stillOwned(): Boolean {
            val current = if (conversationId == selectedConversationId) homeState else conversationsById[conversationId]
            return imageSubmissions[conversationId] === submission &&
                ownerVersion == fileAttachmentOwnerVersion && selected == selectedConversationId &&
                !persistencePaused && !modelPickerState.isChanging &&
                providerSnapshot == providers && selectedProvider == defaultProviderId && selectedModel == defaultModelId &&
                current != null && sameImageSubmissionState(state, current) && current.effectiveModelId == modelId &&
                liveDraft == AgentInputDrafts.get(draftKey) &&
                storedDraft == selected?.let { ChatDraftStore.load(appContext, it) } &&
                injectionVersion == AgentInputDrafts.injectVersion &&
                (current.isStreaming || hasRunCapacity())
        }
        val job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            try {
                val config = try {
                    // Repository fallback remains valid for text, but images must keep the captured entry.
                    resolveRunConfig(modelId, state.reasoningEffort).takeIf { resolved ->
                        !modelId.isNullOrBlank() && resolved?.modelEntryId == modelId
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!stillOwned()) return@launch
                imageSubmissions.remove(conversationId)
                val failure = AgentVisionPreflight.failure(config)
                if (failure != null) toastText(failure.message) else onAdmitted(requireNotNull(config))
            } finally {
                if (imageSubmissions[conversationId] === submission) imageSubmissions.remove(conversationId)
            }
        }
        submission.job = job
        imageSubmissions[conversationId] = submission
        job.start()
    }

    private var selectedConversationId: String? = startupSnapshot.selectedConversationId
    private var conversationsById: Map<String, AgentChatHomeUiState> = startupSnapshot.conversationsById

    /**
     * 只加载了元数据的会话（#006 内存修复）：启动不再把全库历史读进堆，
     * 用户切过去时由 [ensureConversationLoaded] 按需补载。
     */
    private var partiallyLoadedConversationIds: MutableSet<String> =
        startupSnapshot.partiallyLoadedConversationIds.toMutableSet()

    /** 会话列表预览：占位会话没有 messages，用它兜住摘要。 */
    private var conversationPreviews: Map<String, String> = startupSnapshot.previews

    /**
     * 摘要投影缓存：流式期间摘要刷新很频繁，预览解析与时间格式化只在输入变化时重算。
     * 见 [ConversationSummaryProjection]。
     */
    private val summaryProjection = ConversationSummaryProjection()

    /** 上次整理投影缓存时的会话键签名；签名没变就不必重建键集合。 */
    private var summaryProjectionKeySignature = 0

    /** 每个会话各自的补载任务；发送前要等目标会话落地，避免用空 history 请求模型。 */
    private val conversationLoadJobs = mutableMapOf<String, Job>()
    private val messageWindows =
        androidx.compose.runtime.mutableStateMapOf<String, AgentConversationStore.MessageWindow>().apply {
            putAll(startupSnapshot.messageWindows)
        }
    private val pageLoadJobs = mutableMapOf<String, Job>()
    private var indexRepairJob: Job? = null
    private var planReadJob: Job? = null
    private var planGeneration = 0L
    var taskPlanSnapshot by mutableStateOf<io.github.mangi.eta.agent.planning.TaskPlanSnapshot?>(null)
        private set
    var taskPlanRunId by mutableStateOf<String?>(null)
        private set
    val canLoadEarlierMessages: Boolean
        get() = selectedConversationId?.let { messageWindows[it]?.hasMore } == true

    /** UI-only IO boundary; tool receipt store remains the sole source of truth. */
    private fun refreshTaskPlan(runId: String) {
        val conversationId = conversationIdForRun(runId) ?: return
        if (selectedConversationId != conversationId) return
        val generation = ++planGeneration
        planReadJob?.cancel()
        planReadJob = scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                io.github.mangi.eta.agent.planning.AgentTaskPlanStore(appContext.filesDir, runId).snapshot()
            }
            if (generation == planGeneration && selectedConversationId == conversationId &&
                (conversationIdForRun(runId) == conversationId || taskPlanRunId == runId)) {
                taskPlanSnapshot = snapshot
                taskPlanRunId = runId
            }
        }
    }

    fun cancelConversationLoading() {
        pageLoadJobs.values.toList().forEach { it.cancel() }
        conversationLoadJobs.values.toList().forEach { it.cancel() }
        indexRepairJob?.cancel()
    }

    /**
     * 静默自愈：会话索引错位时在后台修一次，不再向用户暴露常驻按钮。
     *
     * 只在启动快照落地后由 [init] 触发；[cancelConversationLoading] 是用户点「取消加载」时才走，
     * 因此不会与这里的自动修复互相取消。
     */
    private fun scheduleConversationIndexRepair() {
        if (indexRepairJob?.isActive == true) return
        indexRepairJob = scope.launch(Dispatchers.IO) {
            try { AgentConversationStore.repairMisalignedIndexes(appContext) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AndroidAgentLogger.warn("Conversation index repair deferred: ${failure.safeLogType()}") }
        }
    }

    /**
     * 分页回归用入口：重试当前会话的可见消息页，并顺带发起一次索引自愈。
     * 仅供测试调用，不再接到任何界面控件上。
     */
    internal fun resumeConversationIndexRepair() {
        selectedConversationId?.let { loadVisibleMessagePage(it) }
        scheduleConversationIndexRepair()
    }

    /** Tail first, followed by explicit keyset pages; context is loaded only by full-content operations. */
    fun loadEarlierMessages() {
        selectedConversationId?.let { loadVisibleMessagePage(it, older = true) }
    }

    private fun loadVisibleMessagePage(conversationId: String, older: Boolean = false) {
        if (conversationId !in partiallyLoadedConversationIds || pageLoadJobs[conversationId]?.isActive == true) return
        val previous = messageWindows[conversationId]
        if (older && previous?.hasMore != true || !older && previous != null) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val page = AgentConversationStore.loadMessageWindow(appContext, conversationId,
                    if (older) previous?.before ?: Int.MAX_VALUE else Int.MAX_VALUE,
                    beforeMessageId = if (older) previous?.messages?.firstOrNull()?.id else null)
                coroutineContext.ensureActive()
                if (conversationId !in partiallyLoadedConversationIds || selectedConversationId != conversationId) return@launch
                val current = conversationsById[conversationId] ?: return@launch
                publishReplay(conversationId, current.copy(messages = if (older)
                    AgentConversationPageReducer.prepend(page.messages, current.messages) else page.messages))
                messageWindows[conversationId] = page
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Conversation page load deferred: ${failure.safeLogType()}")
            } finally {
                if (pageLoadJobs[conversationId] === coroutineContext[Job]) {
                    pageLoadJobs.remove(conversationId)
                }
            }
        }
        pageLoadJobs[conversationId] = job
        job.start()
    }

    /** 最近打开过的会话 id（最新在前）：侧栏顶部那一栏用，存进设置，重启后还在。 */
    /** 内部最多记 8 条，侧栏只显示 3 条，多的折叠。 */
    private val recentOpenedLimit = 8

    /** 先从空表起界面，[init] 里异步读设置回填，避免主线程 runBlocking 等 DataStore。 */
    private var recentOpenedIds: List<String> = emptyList()

    private fun persistRecentOpened(ids: List<String>) {
        val value = ids.joinToString(",")
        scope.launch(Dispatchers.IO) {
            runCatching {
                SettingsDataStore.updateSettings {
                    it.copy(recentOpenedConversationIds = value)
                }
            }
        }
    }

    private fun noteRecentOpened(conversationId: String) {
        val updated = (listOf(conversationId) + recentOpenedIds.filterNot { it == conversationId })
            .take(recentOpenedLimit)
        recentOpenedIds = updated
        conversationPaneState = conversationPaneState.copy(recentOpenedIds = updated)
        persistRecentOpened(updated)
    }

    private var conversationTitles: Map<String, String> = startupSnapshot.titles
    private var conversationUpdatedAt: Map<String, Long> = startupSnapshot.updatedAt
    private var conversationPinned: Map<String, Boolean> = startupSnapshot.pinned
    private var conversationArchived: Map<String, Boolean> = emptyMap()
    var messageRatings by mutableStateOf(emptyMap<String, Boolean>())
        private set

    init {
        refreshProjects()
        // 设置仓库未初始化（例如预览/测试环境）时不能让整个 state 作用域一起失败：
        // 子协程抛出会把父 Job 取消，后续分页、加载任务全部变成「已取消」而静默失效。
        scope.launch {
            try {
                SettingsDataStore.archivedConversationIdsFlow().collect { ids ->
                    conversationArchived = ids.associateWith { true }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Archived conversation flow unavailable: ${failure.safeLogType()}")
            }
        }
        scope.launch {
            try {
                SettingsDataStore.messageRatingsFlow().collect { ratings ->
                    messageRatings = ratings
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Message rating flow unavailable: ${failure.safeLogType()}")
            }
        }
    }

    /** 用户自建的会话分类；数据库为唯一真源。 */
    var conversationCategories by mutableStateOf(startupSnapshot.categories)
        private set

    /** 会话归属分类（id → categoryId）。 */
    var conversationCategoryIds by mutableStateOf(startupSnapshot.categoryIds)
        private set

    /** 项目列表：侧栏按项目收纳会话（移植自 eta-flat v4.4.0 的项目分组）。 */
    var conversationProjects by mutableStateOf<List<Project>>(emptyList())
        private set

    /** 会话归属项目（id → projectId）；未归属的会话不在表内。 */
    var conversationProjectIds by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** 侧栏当前的项目筛选；null 表示「全部会话」。 */
    var selectedProjectFilter by mutableStateOf<String?>(null)
        private set

    var homeState by mutableStateOf(
        selectedConversationId?.let(conversationsById::get) ?: emptyChatState(defaultThinkingEnabled)
    )
        private set

    var modelPickerState by mutableStateOf(AgentModelPickerUiState())
        private set

    var conversationPaneState by mutableStateOf(
        ConversationPaneUiState(
            conversations = emptyList(),
            selectedConversationId = selectedConversationId,
            searchQuery = "",
        )
    )
        private set

    /**
     * 执行侧真源的镜像。按「当前会话的 run 是否暂停」派生：
     * 并发时别的会话暂停不会让这个会话的按钮变成播放图标。
     */
    private var runControlState by mutableStateOf(RunControl.state.value)

    val runPaused: Boolean
        get() = runControlState.pausedForConversation(selectedConversationId)

    /** 当前会话对应的 runId；输入框的暂停／恢复／停止都按它定位。 */
    private fun runIdForSelectedConversation(): String? =
        runConversationIds.entries.firstOrNull { it.value == selectedConversationId }?.key

    init {
        refreshConversationSummaries()
        if (initialConversations == null) {
            // 预热没命中：先把首帧交给占位，再在后台读快照，读完整体替换状态。
            scope.launch {
                try {
                    val snapshot = withContext(Dispatchers.IO) {
                        runCatching { AgentConversationStore.loadSuspending(appContext) }.getOrNull()
                    }
                    if (snapshot != null) {
                        applyConversationSnapshot(snapshot)
                        // 索引错位时静默自愈：不弹按钮，直接在后台修一次。
                        if (snapshot.unalignedConversationIds.isNotEmpty()) scheduleConversationIndexRepair()
                    }
                } finally {
                    conversationsReady = true
                }
            }
        } else if (startupSnapshot.unalignedConversationIds.isNotEmpty()) {
            // 预热命中：快照已经在内存里，直接按同一规则静默自愈。
            scheduleConversationIndexRepair()
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { SettingsDataStore.recentOpenedConversationIds() }.getOrDefault(emptyList())
            }
            if (loaded.isNotEmpty()) {
                withContext(Dispatchers.Main.immediate) {
                    if (recentOpenedIds.isEmpty()) {
                        recentOpenedIds = loaded
                        conversationPaneState = conversationPaneState.copy(recentOpenedIds = loaded)
                    }
                }
            }
        }
        if (observeRuntimeOnStart) {
            RunControl.observe { state -> runControlState = state }
            observeRuntimeSelection()
            runtimeRecoveryInProgress.set(true)
            scope.launch(Dispatchers.IO) {
                try {
                    recoverRuntimeRuns()
                    importArchivedExternalRuns()
                } finally {
                    runtimeRecoveryInProgress.set(false)
                }
            }
        }
    }

    private fun observeRuntimeSelection() {
        scope.launch(Dispatchers.IO) {
            combine(
                RuntimeConfigRepository.selectedProviderIdFlow(),
                RuntimeConfigRepository.selectedModelIdFlow(),
                ProviderRepository.providersFlow(),
            ) { providerId, modelId, providers ->
                Triple(providerId, modelId, providers)
            }
                .distinctUntilChanged()
                .collectLatest { (providerId, modelId, providers) ->
                    withContext(Dispatchers.Main) {
                        cancelImageSubmissions()
                        this@AgentAppState.providers = providers
                        defaultProviderId = providerId
                        defaultModelId = modelId
                        refreshConversationModel()
                    }
                }
        }
    }

    /**
     * 选择器、思考强度与上下文窗口统一投影自当前会话的有效模型：
     * 会话绑定的模型仍可用时用它，否则用默认模型。回落只影响显示与发送，不改写会话绑定，
     * 模型重新启用后会话自动回到原模型；真正发送后才把实际模型写入绑定。
     */
    private fun refreshConversationModel() {
        val bound = providers.enabledModel(homeState.modelId)
        val borrowVendorEnabled = Prefs.remotePreferencesForUi(EtaApp.serviceInstance)
            ?.getBoolean(Prefs.Keys.AGENT_BORROW_BREENO, false) ?: false
        val pickerState = if (bound != null) {
            AgentModelPickerProjector.project(
                providers, bound.provider.id, bound.model.id, borrowVendorEnabled,
            )
        } else {
            AgentModelPickerProjector.project(
                providers, defaultProviderId, defaultModelId, borrowVendorEnabled,
            )
        }
        modelPickerState = pickerState.copy(isChanging = modelPickerState.isChanging)
        val effective = bound ?: providers.enabledModel(pickerState.selectedModel?.id)
        currentReasoningCapabilities = effective?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val resolved = homeState.withCurrentReasoningCapabilities()
        val conversationId = selectedConversationId
        if (conversationId == null) homeState = resolved
        else updateConversation(conversationId, resolved, updateTimestamp = false)
    }

    private fun AgentChatHomeUiState.withCurrentReasoningCapabilities(): AgentChatHomeUiState {
        val normalized = currentReasoningCapabilities?.normalize(reasoningEffort) ?: ReasoningEffort.OFF
        return copy(
            thinkingEnabled = normalized.enablesReasoning,
            reasoningEffort = normalized,
            availableReasoningEfforts = currentReasoningCapabilities?.selectableEfforts.orEmpty(),
        )
    }

    private val AgentChatHomeUiState.effectiveModelId: String?
        get() = providers.enabledModel(modelId)?.model?.id ?: modelPickerState.selectedModel?.id

    fun refreshRuntimeResults() {
        if (!runtimeRecoveryInProgress.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                recoverRuntimeRuns()
                importArchivedExternalRuns()
            } finally {
                runtimeRecoveryInProgress.set(false)
            }
        }
    }

    suspend fun exportBackup(output: OutputStream): EtaBackupSummary =
        EtaBackupRepository.export(appContext, output)

    suspend fun importBackup(input: InputStream): EtaBackupSummary {
        val locallyBusy = withContext(Dispatchers.Main.immediate) {
            cancelImageSubmissions()
            currentRunId != null || conversationsById.values.any { it.isStreaming }
        }
        if (locallyBusy) {
            throw IllegalStateException("请先停止正在运行的 Agent 任务")
        }

        val activeRunQuery = withContext(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).queryActiveRun()
        }
        when (val active = activeRunQuery) {
            is AgentRuntimeClient.ActiveRunQuery.Known -> {
                if (active.runId != null) {
                    throw IllegalStateException("请先停止正在运行的 Agent 任务")
                }
            }
            AgentRuntimeClient.ActiveRunQuery.Unavailable -> {
                throw IllegalStateException("无法确认 Agent Runtime 状态，请稍后重试")
            }
        }

        val pendingPersistence = synchronized(persistenceLock) {
            check(!persistencePaused) { "备份正在导入" }
            persistencePaused = true
            persistenceJob
        }
        var imported = false
        var reloaded = false
        try {
            pendingPersistence?.join()
            return conversationLoadMutex.withLock {
                try {
                    val summary = EtaBackupRepository.import(appContext, input, onCommitted = { imported = true })
                    reloadConversationsAfterBackup()
                    reloaded = true
                    summary
                } catch (failure: Throwable) {
                    if (imported && !reloaded) {
                        try {
                            withContext(NonCancellable) { reloadConversationsAfterBackup() }
                            reloaded = true
                        } catch (reloadFailure: Throwable) {
                            failure.addSuppressed(reloadFailure)
                        }
                    }
                    throw failure
                }
            }
        } finally {
            // 导入已提交但重载失败时内存仍是旧状态，继续暂停，避免覆盖导入结果；重启后按库内数据加载。
            if (!imported || reloaded) {
                synchronized(persistenceLock) { persistencePaused = false }
            }
            // 仅提交前失败才回写旧内存；提交后的清理失败或取消仍以导入数据为准。
            if (!imported) withContext(Dispatchers.Main.immediate + NonCancellable) { persistConversations() }
        }
    }

    private suspend fun reloadConversationsAfterBackup() {
        val snapshot = withContext(Dispatchers.IO) {
            AgentConversationStore.loadSuspending(appContext)
        }
        applyConversationSnapshot(snapshot)
    }

    /** 把一份快照整体落到界面状态；启动异步加载与备份重载共用这一条路径。 */
    private suspend fun applyConversationSnapshot(snapshot: AgentConversationStore.Snapshot) {
        withContext(Dispatchers.Main.immediate) {
            cancelImageSubmissions()
            selectedConversationId = snapshot.selectedConversationId
            conversationsById = snapshot.conversationsById
            cancelConversationLoading()
            messageWindows.clear()
            messageWindows.putAll(snapshot.messageWindows)
            partiallyLoadedConversationIds = snapshot.partiallyLoadedConversationIds.toMutableSet()
            conversationPreviews = snapshot.previews
            conversationTitles = snapshot.titles
            conversationUpdatedAt = snapshot.updatedAt
            conversationPinned = snapshot.pinned
            conversationCategories = snapshot.categories
            conversationCategoryIds = snapshot.categoryIds
            conversationPersistence = AgentConversationPersistence(snapshot)
            fileAttachmentOwnerVersion += 1
            homeState = selectedConversationId
                ?.let(conversationsById::get)
                ?: emptyChatState(defaultThinkingEnabled)
            refreshConversationModel()
            conversationPaneState = conversationPaneState.copy(
                recentOpenedIds = recentOpenedIds,
                selectedConversationId = selectedConversationId,
                searchQuery = "",
            )
            refreshConversationSummaries()
        }
    }

    /** 用 checkpoint、终态 outbox 与 active session 一次性对账，避免用进程存活推断 run 状态。 */
    private suspend fun recoverRuntimeRuns() {
        val client = AgentRuntimeClient(appContext, AndroidAgentLogger)
        val checkpoints = withContext(Dispatchers.IO) {
            AgentRunCheckpointStore.list(appContext)
        }
        val initialCompletedQuery = client.queryCompletedRuns()
        if (initialCompletedQuery is AgentRuntimeClient.CompletedRunsQuery.Unavailable) {
            AndroidAgentLogger.warnThrottled("agent_ui_drain_results_failed") {
                "Agent UI pending result recovery failed"
            }
        }
        val initialCompletedRuns =
            (initialCompletedQuery as? AgentRuntimeClient.CompletedRunsQuery.Known)
                ?.runs
                .orEmpty()
        val activeRunQuery = client.queryActiveRun()
        val terminalRaceQuery = if (
            activeRunQuery is AgentRuntimeClient.ActiveRunQuery.Known && checkpoints.isNotEmpty()
        ) {
            client.queryCompletedRuns()
        } else {
            initialCompletedQuery
        }
        val terminalRaceCompletedRuns =
            (terminalRaceQuery as? AgentRuntimeClient.CompletedRunsQuery.Known)
                ?.runs
                .orEmpty()
        val completedRuns = (initialCompletedRuns + terminalRaceCompletedRuns)
            .associateBy { completed ->
                completed.result.runId.ifBlank { completed.handoff.id }
            }
            .values
            .toList()
        val activeStateKnown = activeRunQuery is AgentRuntimeClient.ActiveRunQuery.Known
        val terminalStateKnown = terminalRaceQuery is AgentRuntimeClient.CompletedRunsQuery.Known
        val activeRunId = (activeRunQuery as? AgentRuntimeClient.ActiveRunQuery.Known)?.runId
        val activeRunIds =
            (activeRunQuery as? AgentRuntimeClient.ActiveRunQuery.Known)?.runIds.orEmpty()
        val locallyObservedRunId = withContext(Dispatchers.Main) { currentRunId }
        val plan = AgentRunRecoveryCoordinator.plan(
            checkpoints = checkpoints,
            completedRuns = completedRuns,
            activeStateKnown = activeStateKnown,
            terminalStateKnown = terminalStateKnown,
            activeRunId = activeRunId,
            locallyObservedRunId = locallyObservedRunId,
            activeRunIds = activeRunIds,
        )
        val orphanRewrites = if (activeStateKnown && terminalStateKnown) withContext(Dispatchers.Main) {
            val observed = checkpoints.mapTo(mutableSetOf()) { it.runId }.apply {
                addAll(completedRuns.map { it.result.runId })
                activeRunId?.let(::add)
                addAll(activeRunIds)
                currentRunId?.let(::add)
            }
            conversationsById.flatMap { (id, state) ->
                state.roleplayMessages.pendingRewrites.keys.filterNot { it in observed }.map { id to it }
            }
        } else emptyList()
        // 先持久化再展示；多次重启/刷新只读取同一恢复记录，显示横幅不确认或删除检查点。
        val conversationKeys = withContext(Dispatchers.Main) { conversationsById.keys.toList() }
        val continuationHints = withContext(Dispatchers.IO) {
            plan.interrupted.forEach { checkpoint ->
                val key = AgentUiHandoffPayload.from(checkpoint.handoff.payload).conversationId
                if (key.isNotBlank()) runCatching {
                    TaskContinuationRuntime.recordFromCheckpoint(appContext, checkpoint, key)
                }.onFailure { failure ->
                    AndroidAgentLogger.warn("Continuation record failed: ${failure.safeLogType()}")
                }
            }
            conversationKeys.mapNotNull { key ->
                runCatching { TaskContinuationRuntime.forConversation(appContext, key) }
                    .getOrNull()?.let { key to it }
            }.toMap()
        }
        if (
            plan.completed.isEmpty() &&
            plan.interrupted.isEmpty() && continuationHints.isEmpty() &&
            plan.reattach == null && orphanRewrites.isEmpty()
        ) {
            return
        }

        // 轨迹要落到具体会话上：先把这些会话的历史补齐，别往占位状态里写（#006）。
        buildSet {
            plan.completed.forEach { add(AgentUiHandoffPayload.from(it.result.handoff.payload).conversationId) }
            plan.interrupted.forEach { add(AgentUiHandoffPayload.from(it.handoff.payload).conversationId) }
            orphanRewrites.forEach { add(it.first) }
        }.filter(String::isNotBlank).forEach { awaitConversationLoaded(it) }

        val completedTraces = plan.completed.map { recoveryPlan ->
            val completedRun = recoveryPlan.result
            val runId = completedRun.result.runId.ifBlank { completedRun.handoff.id }
            val payload = AgentUiHandoffPayload.from(completedRun.handoff.payload)
            val checkpoint = recoveryPlan.checkpoint
            AgentCheckpointRestoreReducer.Trace(
                runId = runId,
                conversationId = payload.conversationId,
                interrupted = false,
                events = checkpoint?.events.orEmpty(),
                operation = checkpoint?.operation ?: completedRun.result.operation,
                transcript = checkpoint?.transcript.orEmpty(),
                contextSnapshot = checkpoint?.contextSnapshot,
                rewriteTargetMessageId = checkpoint?.rewriteTargetMessageId,
                updatedAt = System.currentTimeMillis(),
                result = completedRun.result,
                promptSupplement = payload.promptSupplement,
                supplements = payload.supplements,
                hasCheckpoint = checkpoint != null,
            )
        }
        val interruptedTraces = plan.interrupted.map { checkpoint ->
            AgentCheckpointRestoreReducer.Trace(
                runId = checkpoint.runId,
                conversationId = AgentUiHandoffPayload.from(checkpoint.handoff.payload).conversationId,
                interrupted = true,
                events = checkpoint.events,
                operation = checkpoint.operation,
                transcript = checkpoint.transcript,
                contextSnapshot = checkpoint.contextSnapshot,
                rewriteTargetMessageId = checkpoint.rewriteTargetMessageId,
                updatedAt = checkpoint.updatedAt,
            )
        }
        val traces = completedTraces + interruptedTraces
        val resumableHints = continuationHints.mapNotNull { (conversationId, record) ->
            val checkpoint = checkpoints.firstOrNull { it.runId == record.originalRunId }
            if (record.status == TaskContinuationStatus.ACK) return@mapNotNull null
            AgentCheckpointRestoreReducer.ResumableHint(
                conversationId = conversationId,
                hint = ResumableRunUiState(
                    runId = record.originalRunId,
                    interruptedAt = checkpoint?.updatedAt ?: record.createdAt,
                    summary = checkpoint?.let { io.github.mangi.eta.ui.model.resumableRunSummary(it.transcript) },
                ),
            )
        }
        val orphanRewritePlans = orphanRewrites.map { (conversationId, runId) ->
            AgentCheckpointRestoreReducer.OrphanRewrite(
                conversationId = conversationId,
                runId = runId,
                updatedAt = System.currentTimeMillis(),
            )
        }
        val recoveryConversationIds = buildSet {
            traces.forEach { add(it.conversationId) }
            resumableHints.forEach { add(it.conversationId) }
            orphanRewritePlans.forEach { add(it.conversationId) }
        }.filter(String::isNotBlank).toSet()
        val (restoreSnapshot, busyRunIds) = withContext(Dispatchers.Main.immediate) {
            conversationsById.filterKeys { it in recoveryConversationIds } to runConversationIds.keys.toSet()
        }
        val interruptionNotice = appContext.getString(R.string.system_notice_interrupted)
        val restoreBatch = withContext(Dispatchers.Default) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            AgentCheckpointRestoreReducer.project(
                existing = restoreSnapshot,
                traces = traces,
                interruptionNotice = interruptionNotice,
                busyRunIds = busyRunIds,
                hints = resumableHints,
                orphanRewrites = orphanRewritePlans,
            ).also { kotlinx.coroutines.currentCoroutineContext().ensureActive() }
        }
        val completedConversationByRunId = completedTraces.associate { it.runId to it.conversationId }
        val (acceptedProjections, acknowledgeAfterSave) = withContext(Dispatchers.Main.immediate) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            checkpointRestoreInProgress = true
            try {
                val accepted = AgentCheckpointRestoreReducer.commit(
                    projections = restoreBatch.projections,
                    current = conversationsById::get,
                    busyRunIds = { runConversationIds.keys.toSet() },
                ) { projections ->
                    val replacements = projections.associate { projection ->
                        val current = conversationsById.getValue(projection.conversationId)
                        val restored = projection.state
                        projection.conversationId to current.copy(
                            messages = restored.messages,
                            history = restored.history,
                            journal = restored.journal,
                            roleplayMessages = restored.roleplayMessages,
                            appliedRuntimeRunIds = restored.appliedRuntimeRunIds,
                            lastModelUsage = restored.lastModelUsage,
                            isStreaming = restored.isStreaming,
                            isCompacting = restored.isCompacting,
                        )
                    }
                    conversationsById = conversationsById + replacements
                    projections.forEach { projection ->
                        if (projection.updatedAt > 0L) {
                            conversationUpdatedAt = conversationUpdatedAt +
                                (projection.conversationId to projection.updatedAt)
                        }
                    }
                    selectedConversationId?.let { id -> conversationsById[id]?.let { homeState = it } }
                    if (projections.isNotEmpty()) checkpointRestoreSummariesDirty = true
                }
                val acceptedRunIds = accepted.flatMapTo(mutableSetOf()) { it.runIds }
                val acknowledge = restoreBatch.acknowledgedRunIds.filter { runId ->
                    runId in acceptedRunIds || completedConversationByRunId[runId]?.let { conversationId ->
                        conversationsById[conversationId]?.let { AgentRuntimeHistoryReducer.wasApplied(it, runId) }
                    } == true
                }
                accepted to acknowledge
            } finally {
                checkpointRestoreInProgress = false
                if (checkpointRestoreSummariesDirty) {
                    checkpointRestoreSummariesDirty = false
                    refreshConversationSummaries()
                }
            }
        }
        if (acceptedProjections.isNotEmpty() || acknowledgeAfterSave.isNotEmpty()) {
            val saved = withContext(Dispatchers.Main.immediate) { persistConversations() }.await()
            if (saved) acknowledgeAfterSave.forEach(client::ackResult)
        }

        plan.reattach?.let { checkpoint ->
            withContext(Dispatchers.Main) { startReattachedRun(checkpoint) }
        }
    }

    private fun startReattachedRun(checkpoint: AgentRunCheckpointStore.Checkpoint) {
        val runId = checkpoint.runId
        val conversationId = AgentUiHandoffPayload
            .from(checkpoint.handoff.payload)
            .conversationId
        val existing = conversationsById[conversationId] ?: return
        if (!hasRunCapacity() || AgentRuntimeHistoryReducer.wasApplied(existing, runId)) return

        runConversationIds[runId] = conversationId
        currentRunId = runId
        val restored = if (checkpoint.operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
            RoleplayConversationReducer.restorePendingRewrite(existing, runId, checkpoint.rewriteTargetMessageId)
        } else existing
        updateConversation(conversationId, restored.copy(isStreaming = true, isCompacting = checkpoint.operation == AgentRuntimeWire.OP_COMPACT))
        refreshConversationSummaries()
        currentRunJob = scope.launch(Dispatchers.IO) {
            val client = AgentRuntimeClient(appContext, AndroidAgentLogger)
            val outcome = client.attachRun(
                runId = runId,
                onReplay = { events -> restoreRunEvents(runId, events) },
                onEvent = { event -> enqueueRunEvent(runId, event) },
            )
            when (outcome) {
                is AgentRuntimeClient.AttachOutcome.Completed -> withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId = runId,
                        result = outcome.result,
                        acknowledgeRuntimeResult = true,
                    )
                }
                AgentRuntimeClient.AttachOutcome.NotActive -> {
                    withContext(Dispatchers.Main) {
                        if (currentRunId == runId) {
                            currentRunId = null
                            currentRunJob = null
                            setConversationStreaming(runId, false)
                        }
                    }
                    recoverRuntimeRuns()
                }
                AgentRuntimeClient.AttachOutcome.Unavailable -> withContext(Dispatchers.Main) {
                    if (currentRunId == runId) {
                        currentRunId = null
                        currentRunJob = null
                        setConversationStreaming(runId, false)
                        refreshConversationSummaries()
                    }
                }
            }
        }
    }

    private suspend fun importArchivedExternalRuns() {
        backfillExternalSourceCategories()
        val archivedRuns = withContext(Dispatchers.IO) {
            AgentRunArchiveStore.list(appContext)
                .filter { AgentExternalArchivePayload.from(it.handoff.payload) != null }
        }
        if (archivedRuns.isEmpty()) return

        withContext(Dispatchers.Main) {
            val importedRunIds = archivedRuns.mapNotNull { archivedRun ->
                importExternalRun(archivedRun)
            }
            refreshConversationSummaries()
            persistConversations {
                importedRunIds.forEach { runId ->
                    AgentRunArchiveStore.remove(appContext, runId)
                }
            }
        }
    }

    suspend fun openAssistantConversation(
        conversationKey: String,
        source: String = AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE,
    ): Boolean = openArchivedConversation(source, conversationKey)

    /** 打开外部入口按 [source] 与 [conversationKey] 归档的会话；先导入尚未入库的归档结果。 */
    suspend fun openArchivedConversation(source: String, conversationKey: String): Boolean {
        if (source.isBlank() || conversationKey.isBlank()) return false
        if (source != AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE) importArchivedExternalRuns()
        return withContext(Dispatchers.Main.immediate) {
            val conversationId = if (source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE) {
                conversationKey
            } else {
                archiveConversationId(source = source, conversationKey = conversationKey)
            }
            if (conversationsById[conversationId] == null) {
                false
            } else {
                selectConversation(conversationId)
                true
            }
        }
    }

    private fun importExternalRun(archivedRun: AgentRunArchiveStore.ArchivedRun): String? {
        val runId = archivedRun.result.runId.ifBlank { archivedRun.handoff.id }
        if (runId.isBlank()) return null
        val payload = AgentExternalArchivePayload.from(archivedRun.handoff.payload) ?: return null
        val conversationId = archiveConversationId(
            source = archivedRun.handoff.source,
            conversationKey = payload.conversationKey,
        )
        val archivedEffort = payload.reasoningEffort
            ?: payload.thinkingEnabled?.let(ReasoningEffort::fromLegacy)
            ?: ReasoningEffort.fromLegacy(defaultThinkingEnabled)
        val existingState = conversationsById[conversationId] ?: emptyChatState(
            archivedEffort.enablesReasoning
        ).copy(reasoningEffort = archivedEffort)
        val alreadyImported = AgentRuntimeHistoryReducer.wasApplied(existingState, runId) ||
            existingState.messages.any {
                it is AgentMessageUi &&
                    (it.id == "assistant-$runId" || it.id.startsWith("assistant-$runId-")) &&
                    !it.isStreaming
            }
        if (alreadyImported) return runId

        // 小布等外部入口进来的会话自动归到对应分类；用户已经手动归类过的不覆盖。
        if (conversationCategoryIds[conversationId] == null) {
            autoCategoryForSource(archivedRun.handoff.source)?.let { categoryId ->
                conversationCategoryIds = conversationCategoryIds + (conversationId to categoryId)
            }
        }

        if (conversationTitles[conversationId].isNullOrBlank()) {
            conversationTitles = conversationTitles + (conversationId to payload.title)
        }
        runConversationIds[runId] = conversationId
        updateConversation(
            conversationId,
            ExternalConversationHistory.appendUser(existingState, runId, payload.userText).copy(
                input = "",
                isStreaming = true,
                thinkingEnabled = archivedEffort.enablesReasoning,
                reasoningEffort = archivedEffort,
                pendingImages = emptyList(),
                messages = existingState.messages +
                    UserMessageUi(
                        id = "user-$runId",
                        content = payload.userText,
                        images = archivedRun.userImagePreviews,
                        createdAt = System.currentTimeMillis(),
                    ) +
                    AgentMessageUi(
                        id = "assistant-$runId",
                        content = "",
                        isStreaming = true,
                        renderMarkdown = false,
                        createdAt = System.currentTimeMillis(),
                    ),
            )
        )
        archivedRun.events.forEach { event -> applyRunEvent(runId, event) }
        applyRunResult(runId, archivedRun.result)
        conversationUpdatedAt = conversationUpdatedAt + (conversationId to archivedRun.createdAt)
        return runId
    }

    fun updateThinkingEnabled(enabled: Boolean) {
        updateReasoningEffort(ReasoningEffort.fromLegacy(enabled))
    }

    fun updateReasoningEffort(effort: ReasoningEffort) {
        val normalized = currentReasoningCapabilities?.normalize(effort) ?: ReasoningEffort.OFF
        updateCurrentConversation(
            homeState.copy(
                thinkingEnabled = normalized.enablesReasoning,
                reasoningEffort = normalized,
            )
        )
        if (selectedConversationId != null) persistConversations()
    }

    /** 聊天内切换同时改当前会话绑定与默认模型；默认模型供新会话和系统助手入口使用。 */
    fun selectModel(modelId: String) {
        if (
            homeState.isStreaming ||
            modelPickerState.isChanging ||
            modelPickerState.selectedModel?.id == modelId
        ) {
            return
        }
        updateCurrentConversation(homeState.copy(modelId = modelId))
        refreshConversationModel()
        if (selectedConversationId != null) persistConversations()
        modelPickerState = modelPickerState.copy(isChanging = true)
        scope.launch(Dispatchers.IO) {
            try {
                RuntimeConfigRepository.setSelectedModelId(modelId)
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, appContext.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439), Toast.LENGTH_SHORT).show()
                }
            } finally {
                withContext(Dispatchers.Main) {
                    modelPickerState = modelPickerState.copy(isChanging = false)
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,searchQuery = query)
        refreshConversationSummaries()
        // ETA07/P2：只载入选中会话的正文在内存里，未载入会话的命中只能查库——异步补齐后并入过滤。
        val trimmed = query.trim()
        dbSearchJob?.cancel()
        if (trimmed.isBlank()) {
            dbSearchMatchIds = emptySet()
            dbSearchJob = null
            return
        }
        dbSearchJob = scope.launch {
            val codes = SystemNoticeCode.entries.filter { code ->
                noticeText(code).contains(trimmed, ignoreCase = true)
            }.map { it.wireValue }
            val matched = runCatching {
                ConversationSearchRepository.search(appContext, trimmed, codes)
            }.getOrDefault(emptySet())
            if (conversationPaneState.searchQuery.trim() == trimmed) {
                dbSearchMatchIds = matched
                refreshConversationSummaries()
            }
        }
    }

    /** 搜索跳转令牌：让同一条命中消息也能被重复定位。 */
    private var searchJumpToken = 0L

    /** 搜索跳转已被界面消费（已滚到命中消息）：立即清空，避免重组时反复跳回。 */
    fun consumeSearchJump() {
        if (homeState.searchJump != null) homeState = homeState.copy(searchJump = null)
    }

    /**
     * 执行内置命令。
     *
     * 返回 true 表示这条输入已经被命令消费，不再走模型；false 交给上层当普通文本处理。
     * 带副作用的命令第一次调用只弹确认卡，确认后用 confirmed = true 再进来一次。
     */
    fun runAgentCommand(command: AgentCommand, args: String, confirmed: Boolean = false): Boolean {
        if (command.requiresConfirmation && !confirmed) {
            val usage = if (args.isBlank()) "/" + command.name else "/" + command.name + " " + args
            homeState = homeState.copy(
                commandConfirm = CommandConfirmUi(
                    title = appContext.getString(R.string.agent_command_confirm_title, usage),
                    detail = command.summary,
                    commandName = command.name,
                    payload = usage,
                ),
            )
            return true
        }
        return when (command.name) {
            AgentCommands.NEW -> {
                createConversation()
                true
            }

            AgentCommands.COMPACT -> {
                compactCurrentContext()
                true
            }

            AgentCommands.MODEL -> {
                resolveModelCommand(args)
                true
            }

            AgentCommands.EFFORT -> {
                resolveEffortCommand(args)
                true
            }

            AgentCommands.STOP -> {
                stopCurrentRun()
                true
            }

            AgentCommands.PAUSE -> {
                pauseCurrentRun()
                true
            }

            AgentCommands.RESUME -> {
                resumeCurrentRun()
                true
            }

            AgentCommands.RENAME -> {
                val name = args.trim()
                val target = selectedConversationId
                if (name.isBlank()) {
                    showCommandResult(
                        CommandResultUi(
                            title = appContext.getString(R.string.agent_command_rename_usage),
                            isError = true,
                        ),
                    )
                } else if (target != null) {
                    renameConversation(target, name)
                    showCommandResult(
                        CommandResultUi(appContext.getString(R.string.agent_command_rename_done, name)),
                    )
                }
                true
            }

            AgentCommands.STATUS -> {
                showCommandResult(statusResult())
                true
            }

            AgentCommands.SKILLS -> {
                openSkillsPalette()
                true
            }

            AgentCommands.HELP -> {
                // /help 不再弹一句话：直接把面板展开成全量清单，可滚动、可点选。
                openHelpPalette()
                true
            }

            else -> if (command.kind == AgentCommandKind.Skill) runSkillCommand(command, args) else false
        }
    }

    /** 命令结果卡：多行、停留到用户手动关掉，不再用一闪而过的 toast。 */
    fun showCommandResult(result: CommandResultUi) {
        updateCurrentConversation(homeState.copy(commandResult = result), updateTimestamp = false)
    }

    fun dismissCommandResult() {
        if (homeState.commandResult == null) return
        updateCurrentConversation(homeState.copy(commandResult = null), updateTimestamp = false)
    }

    /** 面板主动展开时点选条目：模型直接切，命令按既有规则执行或补全。 */
    fun runPaletteEntry(entryKey: String) {
        // 前缀面板的条目没有进 commandPalette，按 key 现查一次。
        val entry = commandPalette?.entries?.firstOrNull { it.key == entryKey }
            ?: entryFromKey(entryKey)
            ?: return
        when (val payload = entry.payload) {
            is AgentPalettePayload.SwitchModel -> {
                commandPalette = null
                val target = modelPickerState.providerGroups
                    .flatMap { it.models }
                    .firstOrNull { it.id == payload.modelId }
                if (homeState.isStreaming || modelPickerState.isChanging) {
                    showCommandResult(
                        CommandResultUi(
                            appContext.getString(R.string.agent_command_model_busy),
                            isError = true,
                        ),
                    )
                } else {
                    selectModel(payload.modelId)
                    showCommandResult(
                        CommandResultUi(
                            appContext.getString(
                                R.string.agent_command_model_switched,
                                target?.displayName ?: payload.modelId,
                            ),
                        ),
                    )
                }
            }

            is AgentPalettePayload.Run -> {
                commandPalette = null
                val command = payload.command
                if (command.kind == AgentCommandKind.Skill || command.argHint != null) {
                    // 需要补参数：把 `/名字 ` 写回输入框并聚焦，用户接着补一句就能发。
                    updateCurrentConversation(
                        homeState.copy(
                            input = "/" + command.name + " ",
                            inputSyncVersion = homeState.inputSyncVersion + 1,
                        ),
                        updateTimestamp = false,
                    )
                } else {
                    val consumed = runAgentCommand(command, "", confirmed = true)
                    if (consumed) {
                        updateCurrentConversation(
                            homeState.copy(input = "", inputResetToken = homeState.inputResetToken + 1),
                            updateTimestamp = false,
                        )
                    }
                }
            }
        }
    }

    fun closeCommandPalette() {
        commandPalette = null
    }

    /** 长按面板条目：列表里只显示两行描述，完整说明摊到结果卡里看。 */
    fun showPaletteEntryDetail(entryKey: String) {
        val entry = commandPalette?.entries?.firstOrNull { it.key == entryKey }
            ?: entryFromKey(entryKey)
            ?: return
        showCommandResult(
            CommandResultUi(
                title = entry.title,
                lines = entry.subtitle.split("\n").filter { it.isNotBlank() },
            ),
        )
    }

    /** 按条目 key 现查：`cmd:名字` 查命令表，`model:id` 查模型清单。 */
    private fun entryFromKey(key: String): AgentPaletteEntry? = when {
        key.startsWith("cmd:") -> agentCommands
            .firstOrNull { it.name == key.removePrefix("cmd:") }
            ?.let { command -> commandPaletteEntries(listOf(command)).firstOrNull() }
        key.startsWith("model:") -> modelPalette()?.entries?.firstOrNull { it.key == key }
        else -> null
    }

    private fun openHelpPalette() {
        val builtInSection = appContext.getString(R.string.agent_palette_section_builtin)
        val skillSection = appContext.getString(R.string.agent_palette_section_skills)
        val builtIns = agentCommands.filter { it.kind == AgentCommandKind.BuiltIn }
        val skills = agentCommands.filter { it.kind != AgentCommandKind.BuiltIn }
        val entries = commandPaletteEntries(builtIns).map { it.copy(section = builtInSection) } +
            commandPaletteEntries(skills).map { it.copy(section = skillSection) }
        commandPalette = CommandPaletteUi(
            title = appContext.getString(R.string.agent_palette_help_title),
            entries = entries,
        )
    }

    private fun openSkillsPalette() {
        val skills = agentCommands.filter { it.kind == AgentCommandKind.Skill }
        if (skills.isEmpty()) {
            showCommandResult(
                CommandResultUi(appContext.getString(R.string.agent_command_skills_empty), isError = true),
            )
            commandPalette = null
            return
        }
        commandPalette = CommandPaletteUi(
            title = appContext.getString(R.string.agent_palette_skills_title),
            entries = commandPaletteEntries(skills),
        )
    }

    /** 模型清单；没有可用模型时返回 null，由调用方给结果卡。 */
    private fun modelPalette(): CommandPaletteUi? {
        val selectedId = modelPickerState.selectedModel?.id
        val entries = modelPickerState.providerGroups.flatMap { group ->
            group.models.map { model ->
                AgentPaletteEntry(
                    key = "model:" + model.id,
                    title = model.displayName,
                    subtitle = model.modelId,
                    payload = AgentPalettePayload.SwitchModel(model.id),
                    section = group.providerName,
                    current = model.id == selectedId,
                )
            }
        }
        if (entries.isEmpty()) return null
        return CommandPaletteUi(
            title = appContext.getString(R.string.agent_palette_models_title),
            entries = entries,
        )
    }

    /** 技能调用留痕：消息流里的居中胶囊，不参与模型上下文。 */
    private fun appendCommandNote(text: String) {
        val notice = SystemNoticeMessageUi(
            id = "command-note-" + UUID.randomUUID(),
            code = SystemNoticeCode.CommandNote,
            detail = text,
        )
        updateCurrentConversation(
            homeState.copy(messages = homeState.messages + notice),
            updateTimestamp = false,
        )
    }

    /**
     * 技能命令：把 SKILL.md 正文内联成技能块，带着任务描述发出去。
     *
     * 正文在 IO 线程读取，回到主线程发送；返回 true 表示这条输入已被命令消费。
     * 没带任务描述时只提示一句、不发送，草稿由调用方保留。
     */
    private fun runSkillCommand(command: AgentCommand, args: String): Boolean {
        val skillId = command.skillId ?: return false
        val task = args.trim()
        if (task.isEmpty()) {
            showCommandResult(
                CommandResultUi(
                    title = appContext.getString(R.string.agent_command_skill_need_task, command.name),
                    isError = true,
                ),
            )
            return true
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    // 显式调用不看开关：技能关了也能用，只是不会自动出现在提示词索引里。
                    val entry = SkillRuntime.createIndexService(appContext)
                        .listSkillsForManagement()
                        .firstOrNull { it.id == skillId && it.installed }
                        ?: error("未找到技能：$skillId")
                    val resolved = SkillRuntime.createLoader(appContext)
                        .load(entry, "用户通过斜杠命令调用")
                        ?: error("读取 SKILL.md 失败：${entry.skillFilePath}")
                    val body = resolved.bodyMarkdown.trim()
                    val truncated = body.length > AgentSkillCommandPromptCodec.BodyLimit
                    LoadedSkillCommand(
                        prompt = AgentSkillCommandPromptCodec.format(
                            skillId = entry.id,
                            skillName = entry.name,
                            skillPath = entry.skillFilePath,
                            body = if (truncated) body.take(AgentSkillCommandPromptCodec.BodyLimit) else body,
                            truncated = truncated,
                            request = task,
                        ),
                        skillName = entry.name,
                        enabled = entry.enabled,
                        truncated = truncated,
                    )
                }
            }
            loaded.onSuccess { result ->
                withContext(Dispatchers.Main.immediate) {
                    if (!result.enabled) {
                        appendCommandNote(
                            appContext.getString(R.string.agent_command_skill_disabled_note, result.skillName),
                        )
                    }
                    if (result.truncated) {
                        appendCommandNote(
                            appContext.getString(
                                R.string.agent_command_skill_truncated_note,
                                result.skillName,
                                AgentSkillCommandPromptCodec.BodyLimit,
                            ),
                        )
                    }
                    sendCurrentMessage(result.prompt)
                }
            }.onFailure { throwable ->
                withContext(Dispatchers.Main.immediate) {
                    showCommandResult(
                        CommandResultUi(
                            title = appContext.getString(
                                R.string.agent_command_skill_load_failed,
                                throwable.message ?: skillId,
                            ),
                            isError = true,
                        ),
                    )
                }
            }
        }
        return true
    }

    /** 技能正文加载结果：正文块 + 需要留痕的状态（关着的技能、正文被截断）。 */
    private data class LoadedSkillCommand(
        val prompt: String,
        val skillName: String,
        val enabled: Boolean,
        val truncated: Boolean,
    )

    /** 确认卡上的两个按钮：确认则真正执行，取消只收起卡片。 */
    fun resolveCommandConfirm(accept: Boolean) {
        val confirm = homeState.commandConfirm ?: return
        homeState = homeState.copy(commandConfirm = null)
        if (!accept) return
        val command = confirm.commandName?.let { name ->
            agentCommands.firstOrNull { it.name == name }
        }
        if (command != null) {
            val args = (parseAgentCommand(confirm.payload, agentCommands) as? AgentCommandInput.Run)?.args.orEmpty()
            runAgentCommand(command, args, confirmed = true)
        } else {
            // 未知命令按原文发送：// 转义后重新走一遍，避免再次被当成命令。
            sendCurrentMessage("//" + confirm.payload.removePrefix("/"))
        }
    }

    /** 挂上一条 @ 引用：最多 3 条，重复的直接忽略。 */
    fun attachMessageReference(reference: MessageReferenceUi) {
        val current = homeState.pendingMessageRefs
        if (current.any { it.messageId == reference.messageId }) return
        if (current.size >= MessageReferenceLimit) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.chat_mention_limit, MessageReferenceLimit),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        updateCurrentConversation(homeState.copy(pendingMessageRefs = current + reference))
    }

    fun removeMessageReference(messageId: String) {
        val current = homeState.pendingMessageRefs
        if (current.none { it.messageId == messageId }) return
        updateCurrentConversation(
            homeState.copy(pendingMessageRefs = current.filterNot { it.messageId == messageId }),
        )
    }


    private fun resolveModelCommand(args: String) {
        val query = args.trim()
        val models = modelPickerState.providerGroups.flatMap { it.models }
        if (query.isBlank()) {
            // 不带参数：面板列模型，点一条直接切；不再是两秒就消失的名字列表。
            val palette = modelPalette()
            if (palette == null) {
                showCommandResult(
                    CommandResultUi(appContext.getString(R.string.agent_command_model_empty), isError = true),
                )
            } else {
                commandPalette = palette
            }
            return
        }
        val hit = models.firstOrNull { it.id == query }
            ?: models.firstOrNull { it.modelId.equals(query, ignoreCase = true) }
            ?: models.firstOrNull { it.displayName.contains(query, ignoreCase = true) }
        if (hit == null) {
            showCommandResult(
                CommandResultUi(appContext.getString(R.string.agent_command_model_missing, query), isError = true),
            )
        } else {
            commandPalette = null
            selectModel(hit.id)
            showCommandResult(
                CommandResultUi(appContext.getString(R.string.agent_command_model_switched, hit.displayName)),
            )
        }
    }

    private fun resolveEffortCommand(args: String) {
        val value = args.trim().lowercase()
        val current = homeState.reasoningEffort
        if (value.isBlank()) {
            showCommandResult(
                CommandResultUi(
                    title = appContext.getString(R.string.agent_command_effort_title),
                    lines = ReasoningEffort.entries.map { effort ->
                        (if (effort == current) "· " else "  ") + effort.wireValue
                    },
                ),
            )
            return
        }
        val effort = ReasoningEffort.entries.firstOrNull {
            it.wireValue.equals(value, ignoreCase = true) || it.displayName.equals(value, ignoreCase = true)
        }
        if (effort == null) {
            showCommandResult(
                CommandResultUi(appContext.getString(R.string.agent_command_effort_missing, value), isError = true),
            )
        } else {
            updateReasoningEffort(effort)
            showCommandResult(
                CommandResultUi(appContext.getString(R.string.agent_command_effort_set, effort.wireValue)),
            )
        }
    }

    private fun statusResult(): CommandResultUi {
        val model = modelPickerState.selectedModel?.displayName
            ?: appContext.getString(R.string.agent_command_status_no_model)
        val turnCount = homeState.messages.count { it is UserMessageUi }
        return CommandResultUi(
            title = appContext.getString(R.string.agent_command_status_title),
            lines = listOf(
                appContext.getString(R.string.agent_command_status_line_model, model),
                appContext.getString(R.string.agent_command_status_line_effort, homeState.reasoningEffort.wireValue),
                appContext.getString(R.string.agent_command_status_line_messages, turnCount, homeState.messages.size),
            ),
        )
    }

    private fun toastText(text: String) {
        Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show()
    }

    /** 会话导航：跳到当前会话里的指定消息，走的是搜索命中同一条滚动+高亮通道。 */
    fun jumpToMessage(messageId: String) {
        if (homeState.messages.none { message -> message.id == messageId }) return
        searchJumpToken += 1
        homeState = homeState.copy(searchJump = SearchJumpUiState(messageId, searchJumpToken))
    }

    /** 会话导航面板的条目：空查询给目录，有关键词给命中列表；notice 文案在这里注入。 */
    fun conversationNavEntries(query: String): List<ConversationNavEntry> =
        homeState.navEntries(query) { code -> noticeText(code) }

    /** 只有明确点击续跑才导入旧计划；草稿与附件继续留在当前会话。 */
    fun resumeInterruptedRun() {
        val conversationId = selectedConversationId ?: return
        val current = homeState
        if (current.resumableRun == null || current.isStreaming || current.isCompacting ||
            current.messageEdit != null || current.roleplay != null || !hasRunCapacity()
        ) return
        scope.launch(Dispatchers.IO) {
            val draft = ChatDraftStore.load(appContext, conversationId)
            withContext(Dispatchers.Main.immediate) {
                if (selectedConversationId != conversationId || homeState.isStreaming || homeState.isCompacting ||
                    homeState.messageEdit != null || homeState.resumableRun != current.resumableRun || !hasRunCapacity()
                ) return@withContext
                cancelQuickAction()
                dispatchMessageToConversation(
                    conversationId = conversationId,
                    state = homeState.copy(input = draft),
                    prompt = appContext.getString(R.string.agent_run_resume_prompt),
                    pendingImages = emptyList(),
                    pendingFileReferences = emptyList(),
                    editBoundary = null,
                    preserveCurrentDraft = true,
                    resumeContinuation = true,
                )
            }
        }
    }

    /** 只关闭本次展示；恢复记录与旧检查点继续保留，重启仍可续跑。 */
    fun dismissInterruptedRun() {
        if (homeState.resumableRun == null) return
        updateCurrentConversation(homeState.copy(resumableRun = null), updateTimestamp = false)
    }

    /** 通知中回答的提问只由本会话的主动按钮提交，沿用独立请求且保留草稿。 */
    fun continueAnsweredQuestions(conversationKey: String) {
        if (conversationKey.isBlank() || selectedConversationId != conversationKey ||
            homeState.isStreaming || homeState.isCompacting || homeState.messageEdit != null ||
            conversationKey in partiallyLoadedConversationIds || !hasRunCapacity()
        ) return
        scope.launch(Dispatchers.IO) {
            ApprovalFollowUpDispatcher.submitPending(conversationKey) { resolution ->
                val draft = ChatDraftStore.load(appContext, conversationKey)
                // Outbox claim/ACK uses synchronous persistence on IO; only state dispatch enters Main.
                runBlocking {
                    withContext(Dispatchers.Main.immediate) {
                        if (selectedConversationId != conversationKey || resolution.conversationKey != conversationKey ||
                            homeState.isStreaming || homeState.isCompacting || homeState.messageEdit != null ||
                            resolution.followUp.isBlank() || !hasRunCapacity()
                        ) {
                            false
                        } else {
                            cancelQuickAction()
                            dispatchMessageToConversation(
                                conversationId = conversationKey,
                                state = homeState.copy(input = draft),
                                prompt = resolution.followUp,
                                pendingImages = emptyList(),
                                pendingFileReferences = emptyList(),
                                editBoundary = null,
                                preserveCurrentDraft = true,
                            )
                            true
                        }
                    }
                }
            }
        }
    }

    /** 统一入口：进任意会话都走这里，按盘上的草稿贴回输入框。
     *  原来只有 selectConversation() 挂着草稿钩子，从别处切走（角色扮演开局、删除后接手、
     *  回调里直接改 id）既不存盘、切回来也没得贴，所以偶尔会看到"文字不见了"。 */
    fun reloadConversationOptions() {
        val id = selectedConversationId ?: return
        updateConversation(id, homeState.copy(
            samplingOverride = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadSessionSampling(id),
            compareModelIds = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadCompareModels(id),
        ), updateTimestamp = false)
    }

    suspend fun samplingWarnings(): List<String> {
        val config = RuntimeConfigRepository.runtimeConfigFor(homeState.modelId ?: modelPickerState.selectedModel?.id) ?: return emptyList()
        val endpoint = io.github.mangi.eta.agent.model.ProviderClientFactory.getClient(config).capabilities.endpoint
        return io.github.mangi.eta.agent.prompt.SamplingInjection.project(homeState.samplingOverride,
            endpoint, config.providerType, config.authMode).skipped
    }

    private val comparisonControllers = mutableMapOf<String, Map<String, AgentRunController>>()
    private val comparisonPrompts = mutableMapOf<String, String>()
    private val comparisonDrafts = mutableMapOf<String, String>()
    private val comparisonImages = mutableMapOf<String, List<io.github.mangi.eta.ui.model.PendingImageUi>>()
    private val comparisonUserJson = mutableMapOf<String, String>()
    private val comparisonHistory = mutableMapOf<String, List<AgentModelClient.ConversationMessage>>()

    fun setCompareModels(keys: List<String>) {
        if (homeState.isFanoutRunning) return
        setSessionSampling(homeState.samplingOverride)
        val id = selectedConversationId ?: return
        val available = modelPickerState.providerGroups.flatMap { it.models }.map { "${it.providerId}:${it.id}" }.toSet()
        val selected = keys.distinct().filter { it in available }.take(3)
        io.github.mangi.eta.agent.prompt.PromptPresetRepository.saveCompareModels(id, selected)
        updateConversation(id, homeState.copy(compareModelIds = selected), updateTimestamp = false)
    }

    fun cancelComparison(key: String? = null) {
        val id = selectedConversationId ?: return
        comparisonControllers[id]?.filterKeys { key == null || it == key }?.values?.forEach { it.cancel() }
    }

    /** ViewModel destruction must close blocking provider sockets before waiting for child coroutines. */
    fun cancelAllComparisons() {
        comparisonControllers.values.flatMap { it.values }.forEach { it.cancel() }
        comparisonControllers.clear()
    }

    fun canAdoptComparison(owner: String?): Boolean {
        if (owner == null || owner != selectedConversationId) return false
        val current = conversationsById[owner] ?: return false
        return !current.isStreaming && !current.isCompacting && !current.isFanoutRunning &&
            current.history == comparisonHistory[owner] && comparisonPrompts.containsKey(owner)
    }

    fun startComparison() { scope.launch { startComparisonInternal() } }

    private suspend fun startComparisonInternal() {
        if (homeState.isStreaming || homeState.isFanoutRunning || homeState.isCompacting ||
            homeState.pendingFileReferences.isNotEmpty() || homeState.pendingMessageRefs.isNotEmpty() ||
            homeState.messageEdit != null || homeState.roleplay != null) return
        val prompt = homeState.input.trim()
        if (prompt.isEmpty()) return
        setSessionSampling(homeState.samplingOverride)
        val id = selectedConversationId ?: return
        if (id in partiallyLoadedConversationIds) { ensureConversationLoaded(id); return }
        val state = homeState
        val models = modelPickerState.providerGroups.flatMap { it.models }
            .filter { "${it.providerId}:${it.id}" in state.compareModelIds }.distinctBy { "${it.providerId}:${it.id}" }.take(3)
        if (models.isEmpty()) return
        val controllers = models.associate { "${it.providerId}:${it.id}" to AgentRunController() }
        comparisonControllers[id] = controllers
        comparisonPrompts[id] = prompt
        comparisonDrafts[id] = state.input
        comparisonImages[id] = state.pendingImages.toList()
        comparisonHistory[id] = state.history.toList()
        updateConversation(id, state.copy(isFanoutRunning = true, fanoutColumns = models.map {
            io.github.mangi.eta.ui.model.FanoutBranchColumnUi("${it.providerId}:${it.id}", it.id, it.displayName,
                io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Pending)
        }), updateTimestamp = false)
        scope.launch {
            try {
                val targets = models.mapNotNull { model ->
                    val key = "${model.providerId}:${model.id}"
                    val config = runCatching { RuntimeConfigRepository.runtimeConfigFor(model.id) }.getOrNull()
                    if (config == null) {
                        conversationsById[id]?.let { current -> updateConversation(id, current.copy(
                            fanoutColumns = current.fanoutColumns.map { column -> if (column.id == key)
                                column.copy(status = io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Failed,
                                    errorText = appContext.getString(R.string.conversation_models_unavailable)) else column }), updateTimestamp = false) }
                        null
                    } else io.github.mangi.eta.agent.model.FanoutModelTarget(key, model.id,
                        model.displayName, config.copy(sessionSamplingOverride = state.samplingOverride))
                }
                if (targets.isEmpty()) return@launch
                val images = withContext(Dispatchers.IO) { state.pendingImages.map { image ->
                    requireNotNull(io.github.mangi.eta.agent.media.AgentImageCodec.fromReference(
                        context = appContext, value = image.uri, source = "comparison")) { "Image unavailable" }
                } }
                comparisonUserJson[id] = io.github.mangi.eta.agent.model.AgentConversationCodec.userMessage(prompt,
                    state.pendingImages.map { AgentModelClient.ModelImage(reference = it.uri, mimeType = it.mimeType,
                        bytes = 0, source = "user_attach") }).toString()
                val messages = org.json.JSONArray().apply {
                    put(org.json.JSONObject().put("role", "system").put("content", targets.first().config.systemPrompt))
                    state.samplingOverride?.instructTemplate?.takeIf { it.isNotBlank() }?.let {
                        put(org.json.JSONObject().put("role", "system").put("content", it))
                    }
                    state.history.filter { it.role == "user" || it.role == "assistant" }.forEach {
                        put(io.github.mangi.eta.agent.model.AgentConversationCodec.toJsonObject(it).also { json ->
                            json.remove("tool_calls"); json.remove("tool_call_id")
                        })
                    }
                    put(io.github.mangi.eta.agent.model.AgentConversationCodec.userMessage(prompt, images))
                }.toString()
                val request = io.github.mangi.eta.agent.model.FanoutRequest(prompt, targets, state.history, images, messages)
                val fanout = io.github.mangi.eta.agent.model.AgentMultiModelFanout()
                val results = fanout.fanout(request) { target ->
                    fun publish(status: io.github.mangi.eta.ui.model.FanoutBranchStatusUi,
                        text: String? = null, error: String? = null, warnings: List<String> = emptyList()) {
                        scope.launch(Dispatchers.Main.immediate) {
                            if (comparisonControllers[id] !== controllers) return@launch
                            conversationsById[id]?.let { current -> updateConversation(id, current.copy(
                                fanoutColumns = current.fanoutColumns.map { column -> if (column.id == target.key)
                                    column.copy(status = status, answerPreview = text ?: column.answerPreview,
                                        errorText = error, warnings = warnings) else column }), updateTimestamp = false) }
                        }
                    }
                    publish(io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Running)
                    val result = fanout.runReadOnly(target, request, controllers.getValue(target.key)) {
                        publish(io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Running, text = it)
                    }
                    publish(if (result.succeeded) io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Succeeded
                        else io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Failed,
                        text = result.content.takeIf { result.succeeded }, error = result.error, warnings = result.warnings)
                    result
                }
                conversationsById[id]?.let { current -> updateConversation(id, current.copy(
                    fanoutColumns = current.fanoutColumns.map { column ->
                        val result = results.firstOrNull { it.targetKey == column.id }
                        if (result == null) column else column.copy(
                            status = if (result.succeeded) io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Succeeded
                                else io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Failed,
                            answerPreview = result.content.ifBlank { column.answerPreview },
                            errorText = result.error, warnings = result.warnings)
                    }), updateTimestamp = false) }
            } catch (failure: Exception) {
                conversationsById[id]?.let { current -> updateConversation(id, current.copy(fanoutColumns = current.fanoutColumns.map {
                    if (it.status == io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Pending ||
                        it.status == io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Running)
                        it.copy(status = io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Failed, errorText = failure.message) else it
                }), updateTimestamp = false) }
            } finally {
                controllers.values.forEach { it.cancel() }
                if (comparisonControllers[id] === controllers) {
                    comparisonControllers.remove(id)
                    conversationsById[id]?.let { updateConversation(id, it.copy(isFanoutRunning = false), updateTimestamp = false) }
                }
            }
        }
    }

    fun adoptComparison(key: String) {
        val id = selectedConversationId ?: return
        val state = conversationsById[id] ?: return
        if (state.isFanoutRunning || state.isStreaming || state.history != comparisonHistory[id]) return
        val answer = state.fanoutColumns.firstOrNull { it.id == key &&
            it.status == io.github.mangi.eta.ui.model.FanoutBranchStatusUi.Succeeded } ?: return
        val prompt = comparisonPrompts[id] ?: return
        val stamp = java.util.UUID.randomUUID().toString()
        val snapshots = comparisonImages[id].orEmpty()
        val user = AgentModelClient.ConversationMessage(role = "user", content = prompt,
            contentJson = comparisonUserJson[id].orEmpty(), messageId = "compare-user-$stamp")
        val assistant = AgentModelClient.ConversationMessage(role = "assistant", content = answer.answerPreview, messageId = "compare-answer-$stamp")
        val unchangedDraft = state.input == comparisonDrafts[id] && state.pendingImages == snapshots
        updateConversation(id, state.copy(input = if (unchangedDraft) "" else state.input,
            pendingImages = if (unchangedDraft) emptyList() else state.pendingImages,
            inputResetToken = state.inputResetToken + if (unchangedDraft) 1 else 0,
            fanoutColumns = emptyList(),
            history = state.history + user + assistant, journal = state.journal.ifEmpty { state.history } + user + assistant,
            messages = state.messages + UserMessageUi(user.messageId, prompt, images = snapshots.map { it.uri }) +
                AgentMessageUi(assistant.messageId, answer.answerPreview)))
        comparisonPrompts.remove(id); comparisonHistory.remove(id)
        comparisonDrafts.remove(id); comparisonImages.remove(id); comparisonUserJson.remove(id)
        persistConversations()
    }

    fun setSessionSampling(value: io.github.mangi.eta.agent.prompt.SessionSamplingOverride?) {
        val created = selectedConversationId == null
        val id = selectedConversationId ?: allocateConversationId().also {
            conversationsById = conversationsById + (it to homeState)
            selectedConversationId = it
        }
        io.github.mangi.eta.agent.prompt.PromptPresetRepository.saveSessionSampling(id, value)
        updateConversation(id, homeState.copy(samplingOverride = value), updateTimestamp = false)
        if (created) persistConversations()
    }

    private fun enterConversation(conversationId: String?) {
        if (selectedConversationId != conversationId) cancelQuickAction()
        if (conversationId == null) {
            selectedConversationId = null
            return
        }
        conversationsById[conversationId]?.let { cached ->
            val draft = ChatDraftStore.load(appContext, conversationId)
            conversationsById = conversationsById + (conversationId to cached.copy(
                input = draft,
                samplingOverride = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadSessionSampling(conversationId),
                compareModelIds = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadCompareModels(conversationId),
            ))
        }
        selectedConversationId = conversationId
    }

    fun selectConversation(conversationId: String) {
        cancelImageSubmissions()
        if (homeState.messageEdit != null) cancelMessageEdit()
        // 切换前先把当前会话没发出去的输入写回缓存，切回来时文字还在。
        selectedConversationId
            ?.takeIf { it != conversationId }
            ?.let { previous ->
                conversationsById = conversationsById + (previous to homeState)
                // 同时落盘：只靠内存时，会话重载一次草稿就没了。
                ChatDraftStore.save(appContext, previous, homeState.input)
            }
        // 记一笔"最近打开"：侧栏最上面那一栏按这个顺序排。
        noteRecentOpened(conversationId)
        if (conversationsById[conversationId] == null) return
        pageLoadJobs.values.toList().forEach { it.cancel() }
        taskPlanSnapshot = null
        taskPlanRunId = null
        planGeneration++
        fileAttachmentOwnerVersion += 1
        enterConversation(conversationId)
        // enterConversation 已把盘上草稿贴回，取更新后的那份当当前状态。
        val state = conversationsById.getValue(conversationId)
        homeState = state
        // Visible tail and full request context have independent loading paths.
        loadVisibleMessagePage(conversationId)
        // 从搜索结果里点开：定位该会话第一条命中消息；只有标题/预览命中时不做跳转。
        state.firstMatchMessageId(conversationPaneState.searchQuery.trim()) { code -> noticeText(code) }
            ?.let { target ->
                searchJumpToken += 1
                homeState = state.copy(searchJump = SearchJumpUiState(target, searchJumpToken))
            }
        refreshConversationModel()
        if (state.modelId != null && providers.enabledModel(state.modelId) == null) {
            modelPickerState.selectedModel?.let { fallback ->
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.conversation_model_unavailable, fallback.displayName),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = conversationId)
        persistConversations()
    }

    /** 顶栏新建：沿用当前会话所属分类；没有分类就落到未分类。 */
    fun createConversation() {
        createConversationInCategory(selectedConversationId?.let { conversationCategoryIds[it] })
    }

    /**
     * 在指定分类下新建会话。分类归属要等会话真正生成（首次发送）时才写库，
     * 所以这里先记下来，分配新会话 id 时一并落库。
     */
    fun createConversationInCategory(categoryId: String?) {
        cancelImageSubmissions()
        cancelQuickAction()
        // 分类表可能还没加载完（升级后首启、快照重载途中），此时按「分类不存在」丢掉意图，
        // 用户看到的就是「在分类下新建，结果跑到未分类」。这里只做非空校验，存在性在渲染与写库时再判。
        pendingConversationCategory = categoryId?.takeIf { candidate -> candidate.isNotBlank() }
        if (homeState.messageEdit != null) cancelMessageEdit()
        // 新建会话前同样把草稿写回，别把没发出去的字丢了。
        selectedConversationId
            ?.let { previous ->
                conversationsById = conversationsById + (previous to homeState)
                ChatDraftStore.save(appContext, previous, homeState.input)
            }
        fileAttachmentOwnerVersion += 1
        selectedConversationId = null
        homeState = emptyChatState(defaultThinkingEnabled)
        refreshConversationModel()
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,
            selectedConversationId = null,
            searchQuery = "",
        )
        refreshConversationSummaries()
    }

    fun startCharacterConversation(binding: RoleplayBinding, greeting: String) {
        cancelQuickAction()
        createConversation()
        val id = newConversationId()
        val greetingId = "greeting-$id"
        val text = CharacterMacros.expand(
            text = greeting, card = CharacterCardCodec.decodeJson(binding.cardSnapshotJson),
            userName = binding.userName, userDescription = binding.userDescription,
        )
        val transcript = if (text.isBlank()) emptyList() else listOf(
            AgentModelClient.ConversationMessage(role = "assistant", content = text, messageId = greetingId),
        )
        // 角色扮演开局也算一次会话切换：先把当前草稿落盘，再进新会话。
        selectedConversationId?.takeIf { it != id }?.let { previous ->
            conversationsById = conversationsById + (previous to homeState)
            ChatDraftStore.save(appContext, previous, homeState.input)
        }
        ChatDraftStore.save(appContext, id, "")
        selectedConversationId = id
        homeState = emptyChatState(defaultThinkingEnabled).withCurrentReasoningCapabilities().copy(
            roleplay = binding,
            history = transcript,
            journal = transcript,
            messages = if (text.isBlank()) emptyList() else listOf(
                AgentMessageUi(
                    id = greetingId,
                    content = text,
                    characterEditable = true,
                    createdAt = System.currentTimeMillis(),
                ),
            ),
            roleplayMessages = RoleplayMessageState(links = if (text.isBlank()) emptyMap() else mapOf(
                greetingId to RoleplayMessageLink(greetingId),
            )),
        )
        conversationTitles = conversationTitles + (id to binding.characterName)
        updateConversation(id, homeState)
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = id, searchQuery = "")
        refreshConversationSummaries()
        persistConversations()
    }

    /** 当前会话 id；分支图页面靠它判断「从哪棵树打开」。 */
    val homeConversationId: String? get() = selectedConversationId

    /**
     * 从某条消息分出一条新会话（消息级分叉）。
     *
     * - 新会话复制到这条消息（含）为止的消息序列；消息 id 必须全部重写，因为
     *   `conversation_messages` 的主键是全局唯一的 message.id，直接复用会把原会话的整行
     *   按 REPLACE 挪到新会话里。
     * - 上下文按「整轮」截断：保留这条消息所在轮次结束前的全部历史，保证模型上下文以
     *   assistant 结尾，不会出现连续两条 user。
     * - 原会话原地不动；新会话直接选中，可以接着聊。
     */
    fun forkConversationFromMessage(messageId: String) {
        val sourceId = selectedConversationId ?: return
        if (homeState.isStreaming) {
            Toast.makeText(appContext, "正在生成，等这一轮结束再分叉", Toast.LENGTH_SHORT).show()
            return
        }
        if (homeState.messageEdit != null) cancelMessageEdit()
        val targetIndex = homeState.messages.indexOfFirst { it.id == messageId }
        if (targetIndex < 0) return

        conversationsById = conversationsById + (sourceId to homeState)
        ChatDraftStore.save(appContext, sourceId, homeState.input)

        val forkId = newConversationId()
        val now = System.currentTimeMillis()
        val forkedHistory = forkHistory(homeState, targetIndex)
        val forkState = homeState.copy(
            messages = homeState.messages.take(targetIndex + 1).mapIndexed { index, message ->
                message.reidentify(forkId, index)
            },
            history = forkedHistory,
            journal = forkedHistory,
            input = "",
            pendingImages = emptyList(),
            pendingFileReferences = emptyList(),
            pendingMessageRefs = emptyList(),
            queuedMessages = emptyList(),
            messageEdit = null,
            isStreaming = false,
            searchJump = null,
            resumableRun = null,
            commandConfirm = null,
            commandResult = null,
            // 角色卡的修订链按消息 id 记录；分支重写了 id，一律不带过去（角色设定本身保留）。
            roleplayMessages = RoleplayMessageState(),
            lastModelUsage = null,
        )
        val sourceTitle = conversationTitles[sourceId]?.takeIf(String::isNotBlank) ?: "新对话"
        conversationTitles = conversationTitles + (forkId to "$sourceTitle · 分支")
        conversationUpdatedAt = conversationUpdatedAt + (forkId to now)
        conversationCategoryIds[sourceId]?.let { category ->
            conversationCategoryIds = conversationCategoryIds + (forkId to category)
        }
        fileAttachmentOwnerVersion += 1
        conversationsById = conversationsById + (forkId to forkState)
        selectedConversationId = forkId
        homeState = forkState
        ChatDraftStore.save(appContext, forkId, "")
        noteRecentOpened(forkId)
        conversationPaneState = conversationPaneState.copy(selectedConversationId = forkId)
        refreshConversationModel()
        refreshConversationSummaries()
        // 先让会话行落库，再补分叉归属：UPDATE 早于 INSERT 只会打在 0 行上。
        scope.launch {
            persistConversations().await()
            AgentConversationStore.attachBranch(appContext, forkId, sourceId, messageId)
        }
        Toast.makeText(appContext, "已从这条消息分出新分支", Toast.LENGTH_SHORT).show()
    }

    /** 分支画布的数据源：一次取出当前会话所在整棵树，并转成只读的 UI 模型。 */
    suspend fun loadBranchNodes(): List<BranchNodeUi> {
        val conversationId = selectedConversationId ?: return emptyList()
        return AgentConversationStore.branchNodes(appContext, conversationId).map { row ->
            BranchNodeUi(
                id = row.id,
                title = row.title.ifBlank { "新对话" },
                createdAt = row.createdAt,
                parentConversationId = row.parentConversationId,
                parentMessageId = row.parentMessageId,
                messageCount = row.messageCount,
                forkPreview = row.forkPreview.orEmpty().replace(Regex("\\s+"), " ").trim(),
            )
        }
    }

    /**
     * 按「整轮」截断上下文：保留分叉点所在轮次结束前的全部历史。
     * 口径与 [AgentConversationRevisionReducer] 一致，避免留下半轮。
     */
    private fun forkHistory(
        state: AgentChatHomeUiState,
        targetIndex: Int,
    ): List<AgentModelClient.ConversationMessage> {
        val source = state.journal.ifEmpty { state.history }
        if (source.isEmpty()) return emptyList()
        val turns = state.messages.take(targetIndex + 1).count { it is UserMessageUi }
        if (turns <= 0) return emptyList()
        val userIndices = source.indices.filter { source[it].role == "user" }
        val end = userIndices.getOrNull(turns) ?: source.size
        return source.take(end)
    }

    private fun AgentChatMessageUi.reidentify(branchId: String, index: Int): AgentChatMessageUi = when (this) {
        is UserMessageUi -> copy(id = "$branchId-u$index")
        is AgentMessageUi -> copy(
            id = "$branchId-a$index",
            characterEditable = false,
            candidateCount = 1,
            selectedCandidate = 0,
            searchSuggestionsHtml = emptyList(),
        )
        is ThinkingMessageUi -> copy(id = "$branchId-t$index")
        is ToolActivityMessageUi -> copy(id = "$branchId-x$index")
        is ToolSummaryMessageUi -> copy(id = "$branchId-s$index")
        is SystemNoticeMessageUi -> copy(id = "$branchId-n$index")
        else -> this
    }

    fun selectReplyCandidate(messageId: String, index: Int) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val updated = RoleplayConversationReducer.select(homeState, messageId, index) ?: return
        updateCurrentConversation(updated)
        refreshConversationSummaries()
        persistConversations()
    }

    fun deleteConversation(conversationId: String) {
        val wasSelected = selectedConversationId == conversationId
        if (wasSelected) cancelQuickAction()
        forgetLoadedConversation(conversationId)
        conversationsById = conversationsById - conversationId
        conversationTitles = conversationTitles - conversationId
        conversationUpdatedAt = conversationUpdatedAt - conversationId
        conversationPinned = conversationPinned - conversationId
        conversationArchived = conversationArchived - conversationId
        if (wasSelected) {
            fileAttachmentOwnerVersion += 1
            val nextId = conversationsById.keys.firstOrNull()
            if (nextId != null) {
                enterConversation(nextId)
                homeState = conversationsById.getValue(nextId)
            } else {
                selectedConversationId = null
                homeState = emptyChatState(defaultThinkingEnabled)
            }
            refreshConversationModel()
        }
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = selectedConversationId)
        refreshConversationSummaries()
        persistConversations()
    }

    fun renameConversation(conversationId: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        conversationTitles = conversationTitles + (conversationId to trimmed)
        conversationUpdatedAt = conversationUpdatedAt + (conversationId to System.currentTimeMillis())
        refreshConversationSummaries()
        persistConversations()
    }

    /** 收藏置顶：最多同时置顶 MAX_PINNED_CONVERSATIONS 条；置顶会话排到列表最前；直写数据库单列，不触发整段会话保存。
     *  返回 false 表示已达上限、本次未写入。 */
    fun setConversationPinned(conversationId: String, pinned: Boolean): Boolean {
        if (conversationPinned[conversationId] == pinned) return true
        if (pinned && conversationPinned.count { it.key != conversationId && it.value } >= MAX_PINNED_CONVERSATIONS) {
            return false
        }
        conversationPinned = conversationPinned + (conversationId to pinned)
        refreshConversationSummaries()
        scope.launch {
            runCatching {
                AgentConversationStore.setPinned(appContext, conversationId, pinned)
            }.onFailure { error ->
                AndroidAgentLogger.warn("Conversation pin persist failed: type=${error.safeLogType()}")
            }
        }
        return true
    }

    /** 归档会话：从活跃侧栏隐藏，数据保留；恢复即取消归档。持久化走 DataStore。 */
    fun setConversationArchived(conversationId: String, archived: Boolean) {
        if (conversationArchived[conversationId] == archived) return
        conversationArchived = conversationArchived + (conversationId to archived)
        refreshConversationSummaries()
        scope.launch {
            runCatching {
                SettingsDataStore.setArchivedConversationIds(
                    conversationArchived.keys.filter { conversationArchived[it] == true },
                )
            }.onFailure { error ->
                AndroidAgentLogger.warn("Conversation archive persist failed: type=${error.safeLogType()}")
            }
        }
    }

    /** 消息点赞/点踩：会话内反馈标记，持久化走 DataStore。 */
    fun setMessageRating(messageId: String, up: Boolean?) {
        if (up == null) {
            messageRatings = messageRatings - messageId
        } else {
            messageRatings = messageRatings + (messageId to up)
        }
        scope.launch {
            runCatching {
                SettingsDataStore.setMessageRatings(messageRatings)
            }.onFailure { error ->
                AndroidAgentLogger.warn("Message rating persist failed: type=${error.safeLogType()}")
            }
        }
    }

    /** 新建分类；名字为空或重名时返回 null。 */
    fun createConversationCategory(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || conversationCategories.any { it.name == trimmed }) return null
        val category = ConversationCategoryEntity(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            sortOrder = (conversationCategories.maxOfOrNull { it.sortOrder } ?: 0) + 1,
            createdAt = System.currentTimeMillis(),
        )
        conversationCategories = conversationCategories + category
        refreshConversationSummaries()
        scope.launch {
            runCatching { AgentConversationStore.saveCategory(appContext, category) }
                .onFailure { error -> AndroidAgentLogger.warn("Conversation category create failed: type=${error.safeLogType()}") }
        }
        return category.id
    }

    /**
     * 外部入口来源对应的自动归属分类：按名字找，找不到就新建一个。
     * 来源不在白名单里时返回 null，会话保持未分类。
     */
    private fun autoCategoryForSource(source: String): String? {
        val name = externalSourceCategoryNames[source] ?: return null
        conversationCategories.firstOrNull { it.name == name }?.let { return it.id }
        return createConversationCategory(name)
    }

    /**
     * 存量补归属：升级前的归档会话 id 是来源哈希，反推不出来源，只能按标题形态认。
     * 只执行一次，之后用户手动改分类不会在下次启动被打回。
     */
    private suspend fun backfillExternalSourceCategories() {
        val prefs = appContext.getSharedPreferences(CATEGORY_BACKFILL_PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(CATEGORY_BACKFILL_KEY, false)) return
        withContext(Dispatchers.Main) {
            val legacyBreenoIds = conversationTitles
                .filterValues { title -> title.isLegacyBreenoTitle() }
                .keys
                .filter { conversationId -> conversationCategoryIds[conversationId] == null }
            if (legacyBreenoIds.isNotEmpty()) {
                autoCategoryForSource(BREENO_HANDOFF_SOURCE)?.let { categoryId ->
                    conversationCategoryIds = conversationCategoryIds +
                        legacyBreenoIds.associateWith { categoryId }
                    refreshConversationSummaries()
                    persistConversations()
                }
            }
            prefs.edit().putBoolean(CATEGORY_BACKFILL_KEY, true).apply()
        }
    }

    /** 重命名分类；名字为空、未变化或与其它分类重名时忽略。 */
    fun renameConversationCategory(categoryId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val target = conversationCategories.firstOrNull { it.id == categoryId } ?: return
        if (target.name == trimmed || conversationCategories.any { it.id != categoryId && it.name == trimmed }) return
        val updated = target.copy(name = trimmed)
        conversationCategories = conversationCategories.map { if (it.id == categoryId) updated else it }
        refreshConversationSummaries()
        scope.launch {
            runCatching { AgentConversationStore.saveCategory(appContext, updated) }
                .onFailure { error -> AndroidAgentLogger.warn("Conversation category rename failed: type=${error.safeLogType()}") }
        }
    }

    fun conversationCategoryOf(conversationId: String): String? = conversationCategoryIds[conversationId]

    /** 会话归属分类；categoryId 为 null 表示移回未分类。 */
    fun setConversationCategory(conversationId: String, categoryId: String?) {
        val normalized = categoryId?.takeIf { candidate -> conversationCategories.any { it.id == candidate } }
        if (conversationCategoryIds[conversationId] == normalized) return
        conversationCategoryIds = if (normalized == null) {
            conversationCategoryIds - conversationId
        } else {
            conversationCategoryIds + (conversationId to normalized)
        }
        refreshConversationSummaries()
        scope.launch {
            runCatching { AgentConversationStore.setCategory(appContext, conversationId, normalized) }
                .onFailure { error -> AndroidAgentLogger.warn("Conversation category assign failed: type=${error.safeLogType()}") }
        }
    }

    /** 删除分类：其下会话回到未分类，会话本身保留。 */
    fun deleteConversationCategory(categoryId: String) {
        if (conversationCategories.none { it.id == categoryId }) return
        conversationCategories = conversationCategories.filterNot { it.id == categoryId }
        conversationCategoryIds = conversationCategoryIds.filterValues { it != categoryId }
        refreshConversationSummaries()
        scope.launch {
            runCatching { AgentConversationStore.removeCategory(appContext, categoryId) }
                .onFailure { error -> AndroidAgentLogger.warn("Conversation category delete failed: type=${error.safeLogType()}") }
        }
    }

    /** 上移或下移分类；delta 为 -1 或 1，越界不动。 */
    fun moveConversationCategory(categoryId: String, delta: Int) {
        val ordered = conversationCategories.sortedWith(compareBy({ it.sortOrder }, { it.createdAt })).toMutableList()
        val index = ordered.indexOfFirst { it.id == categoryId }
        val target = index + delta
        if (index < 0 || target < 0 || target >= ordered.size) return
        ordered.add(target, ordered.removeAt(index))
        conversationCategories = ordered.mapIndexed { position, category -> category.copy(sortOrder = position) }
        refreshConversationSummaries()
        scope.launch {
            runCatching { conversationCategories.forEach { AgentConversationStore.saveCategory(appContext, it) } }
                .onFailure { error -> AndroidAgentLogger.warn("Conversation category reorder failed: type=${error.safeLogType()}") }
        }
    }


    /** 侧栏项目筛选；传 null 回到全部会话。 */
    fun selectProjectFilter(projectId: String?) {
        val normalized = projectId?.takeIf { candidate -> conversationProjects.any { it.id == candidate } }
        if (selectedProjectFilter == normalized) return
        selectedProjectFilter = normalized
        refreshConversationSummaries()
    }

    fun projectOf(conversationId: String): String? = conversationProjectIds[conversationId]

    /** 当前选中会话；供需要会话上下文的入口（如按项目打开终端）读取。 */
    val selectedConversationIdOrNull: String?
        get() = selectedConversationId

    /** 重读项目表与会话归属：迁移后、编辑后、批量移动后统一走这里。 */
    fun refreshProjects() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val projects = ProjectRepository.projects(appContext)
                val assignments = ProjectRepository.assignment(appContext)
                withContext(Dispatchers.Main) {
                    conversationProjects = projects
                    conversationProjectIds = assignments
                    if (selectedProjectFilter != null && projects.none { it.id == selectedProjectFilter }) {
                        selectedProjectFilter = null
                    }
                    refreshConversationSummaries()
                }
            }.onFailure { error -> AndroidAgentLogger.warn("Project refresh failed: type=${error.safeLogType()}") }
        }
    }

    /** 新建项目并立刻切到该项目筛选，创建完即可把会话拖进去。 */
    fun createProject(
        name: String,
        instructions: String = "",
        workingDirKind: ProjectWorkingDirKind = ProjectWorkingDirKind.NONE,
        workingDirPath: String? = null,
        createDirIfMissing: Boolean = false,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val project = ProjectRepository.create(
                    context = appContext,
                    name = trimmed,
                    instructions = instructions,
                    workingDirKind = workingDirKind,
                    workingDirPath = workingDirPath,
                    createDirIfMissing = createDirIfMissing,
                )
                withContext(Dispatchers.Main) {
                    conversationProjects = conversationProjects + project
                    selectedProjectFilter = project.id
                    refreshConversationSummaries()
                }
            }.onFailure { error -> AndroidAgentLogger.warn("Project create failed: type=${error.safeLogType()}") }
        }
    }

    /** 编辑项目（名称/指令/绑定目录）；改名后侧栏标签同步刷新。 */
    fun updateProject(project: Project, createDirIfMissing: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val updated = ProjectRepository.update(appContext, project, createDirIfMissing = createDirIfMissing)
                withContext(Dispatchers.Main) {
                    conversationProjects = conversationProjects.map { if (it.id == updated.id) updated else it }
                    refreshConversationSummaries()
                }
            }.onFailure { error -> AndroidAgentLogger.warn("Project update failed: type=${error.safeLogType()}") }
        }
    }

    /** 删除项目：只解除会话归属，会话与绑定目录都保留。 */
    fun deleteProject(projectId: String) {
        if (conversationProjects.none { it.id == projectId }) return
        conversationProjects = conversationProjects.filterNot { it.id == projectId }
        conversationProjectIds = conversationProjectIds.filterValues { it != projectId }
        if (selectedProjectFilter == projectId) selectedProjectFilter = null
        refreshConversationSummaries()
        scope.launch {
            runCatching { ProjectRepository.delete(appContext, projectId) }
                .onFailure { error -> AndroidAgentLogger.warn("Project delete failed: type=${error.safeLogType()}") }
        }
    }

    /** 单个会话归入项目；projectId 为 null 表示移回独立对话。 */
    fun moveConversationToProject(conversationId: String, projectId: String?) {
        val normalized = projectId?.takeIf { candidate -> conversationProjects.any { it.id == candidate } }
        if (conversationProjectIds[conversationId] == normalized) return
        conversationProjectIds = if (normalized == null) {
            conversationProjectIds - conversationId
        } else {
            conversationProjectIds + (conversationId to normalized)
        }
        refreshConversationSummaries()
        scope.launch {
            runCatching { ProjectRepository.moveConversation(appContext, conversationId, normalized) }
                .onFailure { error -> AndroidAgentLogger.warn("Project assign failed: type=${error.safeLogType()}") }
        }
    }

    /** 批量归入项目：一次事务写库，侧栏只刷新一次。 */
    fun moveConversationsToProject(conversationIds: Collection<String>, projectId: String?) {
        val normalized = projectId?.takeIf { candidate -> conversationProjects.any { it.id == candidate } }
        val ids = conversationIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        conversationProjectIds = if (normalized == null) {
            conversationProjectIds - ids.toSet()
        } else {
            conversationProjectIds + ids.associateWith { normalized }
        }
        refreshConversationSummaries()
        scope.launch {
            runCatching { ProjectRepository.moveConversations(appContext, ids, normalized) }
                .onFailure { error -> AndroidAgentLogger.warn("Project batch assign failed: type=${error.safeLogType()}") }
        }
    }

    /** 分配新会话 id；若此前指定了分类或项目，就在这里把归属写进内存映射。 */
    /** 新建项目并把指定会话立刻归入，用于「移动到项目 → 新建」。 */
    fun createProjectForConversation(name: String, conversationId: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val project = ProjectRepository.create(appContext, trimmed)
                withContext(Dispatchers.Main) {
                    conversationProjects = conversationProjects + project
                    conversationProjectIds = conversationProjectIds + (conversationId to project.id)
                    refreshConversationSummaries()
                }
                ProjectRepository.moveConversation(appContext, conversationId, project.id)
            }.onFailure { error -> AndroidAgentLogger.warn("Project create+assign failed: type=${error.safeLogType()}") }
        }
    }

    /** 分配新会话 id；若此前指定了分类或项目，就在这里把归属写进内存映射。 */
    private fun allocateConversationId(): String {
        val id = newConversationId()
        // #002：此刻库里还没有这一行，直写 `UPDATE conversations SET category_id` 会打在 0 行上，
        // 随后持久化又把 null 写进去，新会话就掉进未分类。这里只更新内存映射，
        // 归属由 persistConversations 里的保存路径随会话行一起插入。
        pendingConversationCategory?.let { categoryId ->
            conversationCategoryIds = conversationCategoryIds + (id to categoryId)
        }
        pendingConversationCategory = null
        return id
    }

    fun exportConversationMarkdown(conversationId: String): String? {
        val state = conversationsById[conversationId] ?: return null
        val title = conversationTitles[conversationId]?.takeIf { it.isNotBlank() }
            ?: appContext.getString(R.string.conversation_unnamed)
        return ConversationMarkdownExporter.export(
            title = title,
            messages = state.messages,
            labels = ConversationMarkdownExporter.Labels(
                user = appContext.getString(R.string.conversation_export_user),
                assistant = appContext.getString(R.string.conversation_export_assistant),
                thinking = appContext.getString(R.string.conversation_export_thinking),
                toolLineFormat = appContext.getString(R.string.conversation_export_tool_line),
                toolsLineFormat = appContext.getString(R.string.conversation_export_tools_line),
                argumentsFormat = appContext.getString(R.string.conversation_export_tool_arguments),
                resultFormat = appContext.getString(R.string.conversation_export_tool_result),
                imagesFormat = appContext.getString(R.string.conversation_export_images),
                toolStatusRunning = appContext.getString(R.string.tool_status_running),
                toolStatusSuccess = appContext.getString(R.string.tool_status_success),
                toolStatusFailed = appContext.getString(R.string.tool_status_failed),
                toolStatusUnknown = appContext.getString(R.string.tool_status_unknown),
                noticeStopped = noticeText(SystemNoticeCode.Stopped),
                noticeEmptyResult = noticeText(SystemNoticeCode.EmptyResult),
                noticeModelRetry = noticeText(SystemNoticeCode.ModelRetry),
                noticeContextCompaction = noticeText(SystemNoticeCode.ContextCompaction),
                noticeRuntimeFailed = noticeText(SystemNoticeCode.RuntimeFailed),
                noticeInterrupted = noticeText(SystemNoticeCode.Interrupted),
            ),
        )
    }

    private fun noticeText(code: SystemNoticeCode): String = appContext.getString(
        when (code) {
            SystemNoticeCode.Stopped -> R.string.system_notice_stopped
            SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
            SystemNoticeCode.ContextCompaction -> R.string.context_compaction
            SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
            SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
            SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
            SystemNoticeCode.CommandNote -> R.string.system_notice_command_note
        },
    )

    /** 只有完全独立的单用途文本命令进入快捷通道，复杂上下文继续走原有模型链路。 */
    private fun quickActionRequest(text: String): DailyIntent? = homeState.localDailyIntent(text)

    private fun startQuickAction(
        request: DailyIntent,
        selectedCity: WeatherCity? = null,
        forceRefresh: Boolean = false,
    ) {
        cancelQuickAction()
        val generation = quickActionGeneration
        val ownerConversationId = selectedConversationId
        commandPalette = null
        updateCurrentConversation(
            homeState.copy(
                input = "",
                inputResetToken = homeState.inputResetToken + 1,
                commandConfirm = null,
                commandResult = null,
                quickAction = ChatQuickActionUiState(generation, request, selectedCity = selectedCity),
            ),
            updateTimestamp = false,
        )
        val job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            val result = try {
                quickActionExecutor(appContext, request, selectedCity, forceRefresh)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DailyCommandResult.Failure(
                    request = request,
                    code = "QUICK_ACTION_FAILED",
                    summary = "快捷指令暂时执行失败，请重试。",
                    asOf = Instant.now(),
                )
            }
            if (quickActionGeneration != generation || selectedConversationId != ownerConversationId ||
                homeState.quickAction?.generation != generation
            ) return@launch
            updateCurrentConversation(
                homeState.copy(quickAction = ChatQuickActionUiState(generation, request, result, selectedCity)),
                updateTimestamp = false,
            )
            quickActionJob = null
        }
        quickActionJob = job
        job.start()
    }

    /** 无论任务是否支持取消，代次先失效，迟到结果都不能重新弹出卡片。 */
    private fun cancelQuickAction() {
        quickActionGeneration += 1
        quickActionJob?.cancel()
        quickActionJob = null
        if (homeState.quickAction != null) {
            updateCurrentConversation(homeState.copy(quickAction = null), updateTimestamp = false)
        }
    }

    fun dismissQuickAction(generation: Long) {
        if (homeState.quickAction?.generation != generation) return
        cancelQuickAction()
    }

    fun retryQuickAction(generation: Long) {
        val current = homeState.quickAction?.takeIf { it.generation == generation && it.canRetry } ?: return
        if (homeState.isStreaming || homeState.isCompacting || homeState.roleplay != null || homeState.messageEdit != null) return
        startQuickAction(current.request, current.selectedCity)
    }

    fun refreshQuickAction(generation: Long) {
        val current = homeState.quickAction?.takeIf { it.generation == generation && it.canRefresh } ?: return
        val result = current.result as? DailyCommandResult.WeatherAnswer ?: return
        if (homeState.isStreaming || homeState.isCompacting || homeState.roleplay != null || homeState.messageEdit != null) return
        val selected = current.selectedCity ?: result.city.takeUnless { it.locationSource == "当前定位" }
        startQuickAction(current.request, selected, forceRefresh = true)
    }

    fun submitQuickActionCity(generation: Long, query: String) {
        val current = homeState.quickAction?.takeIf { it.generation == generation } ?: return
        val result = current.result as? DailyCommandResult.NeedsCity ?: return
        val cityQuery = query.trim().takeIf { it.length in 2..80 } ?: return
        if (homeState.isStreaming || homeState.isCompacting || homeState.roleplay != null || homeState.messageEdit != null) return
        startQuickAction(result.request.copy(cityQuery = cityQuery))
    }

    fun selectQuickActionCity(generation: Long, cityId: Long) {
        val current = homeState.quickAction?.takeIf { it.generation == generation } ?: return
        val result = current.result as? DailyCommandResult.CityChoices ?: return
        val city = result.cities.firstOrNull { it.id == cityId } ?: return
        if (homeState.isStreaming || homeState.isCompacting || homeState.roleplay != null || homeState.messageEdit != null) return
        startQuickAction(result.request, selectedCity = city)
    }

    fun sendCurrentMessage(submittedText: String? = null) {
        submitOrQueueCurrentMessage(submittedText = submittedText, immediateInterrupt = false)
    }

    fun interruptAndSendCurrentMessage(submittedText: String? = null) {
        submitOrQueueCurrentMessage(submittedText = submittedText, immediateInterrupt = true)
    }

    /** 长按发送：只排队等待，不打断当前运行。 */
    fun queueCurrentMessage(submittedText: String? = null) {
        submitOrQueueCurrentMessage(submittedText = submittedText, immediateInterrupt = false, queueOnly = true)
    }

    /** 队列里点「立即插话」：置队首并打断当前运行，收尾后自动发出。 */
    fun steerQueuedMessage(id: String) {
        if (!homeState.isStreaming) {
            homeState.queuedMessages.firstOrNull { it.id == id }?.let { item ->
                dispatchQueuedMessage(selectedConversationId, item.copy(immediateInterrupt = false))
            }
            return
        }
        val (nextState, promoted) = AgentMessageQueueReducer.promoteToInterrupt(homeState, id)
        if (promoted == null) return
        updateCurrentConversation(nextState, updateTimestamp = false)
        if (!nextState.isCompacting) requestInterruptCurrentRun()
    }

    /** 把排队消息退回输入框继续编辑（与当前草稿合并）。 */
    fun recallQueuedMessage(id: String, currentDraftText: String) {
        val nextState = AgentMessageQueueReducer.recallToDraft(
            state = homeState,
            currentInputText = currentDraftText,
            id = id,
        ) ?: return
        updateCurrentConversation(nextState.copy(sendDeliveries = nextState.sendDeliveries.filterNot {
            it.messageId == id
        }), updateTimestamp = false)
    }

    fun removeQueuedMessage(id: String) {
        val nextState = AgentMessageQueueReducer.remove(homeState, id)
        if (nextState !== homeState) {
            updateCurrentConversation(nextState.copy(sendDeliveries = nextState.sendDeliveries.filterNot {
                it.messageId == id
            }), updateTimestamp = false)
        }
    }

    private fun requestInterruptCurrentRun() {
        runIdForSelectedConversation()?.let { runId -> stopRun(runId) }
    }

    private fun submitOrQueueCurrentMessage(
        submittedText: String?,
        immediateInterrupt: Boolean,
        queueOnly: Boolean = false,
        imageConfig: AgentModelClient.ModelConfig? = null,
    ) {
        if (homeState.pendingImages.isNotEmpty() && submittedText != null && imageConfig == null) {
            // The text field owns live typing. Keep this submitted draft without issuing a reset token.
            if (homeState.input != submittedText) {
                updateCurrentConversation(homeState.copy(input = submittedText), updateTimestamp = false)
            }
            AgentInputDrafts.set(selectedConversationId ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY, submittedText)
        }
        // 新消息先使旧快捷任务失效；本地命令无需等待会话补载，也无需启动 AgentRuntime。
        val rawInput = submittedText ?: homeState.input
        if (rawInput.isNotBlank() || homeState.pendingImages.isNotEmpty() || homeState.pendingFileReferences.isNotEmpty()) {
            // 追问要在取消使 pending 失效之前解析：NeedsAlarmTime/NeedsCity 的下一句自然语言
            // 优先由本地 followUp 处理，命中后走 startQuickAction，绝不进入模型思考。
            if (!queueOnly) {
                val pendingResult = homeState.quickAction?.result
                if (pendingResult != null) {
                    DailyIntentRouter.followUp(rawInput.trim(), pendingResult)?.let { followUpIntent ->
                        startQuickAction(followUpIntent)
                        return
                    }
                }
            }
            cancelQuickAction()
        }
        if (!queueOnly) quickActionRequest(rawInput.trim())?.let { request ->
            startQuickAction(request)
            return
        }
        // 会话历史还在补载：等它落地再发，避免用空 history 请求模型。
        val pendingConversationId = selectedConversationId
        if (pendingConversationId != null && pendingConversationId in partiallyLoadedConversationIds) {
            val deferredState = homeState
            val hasDeferredImages = deferredState.pendingImages.isNotEmpty()
            val deferredGeneration = imageSubmissionGeneration
            val deferredOwner = fileAttachmentOwnerVersion
            val deferredLiveDraft = AgentInputDrafts.get(pendingConversationId)
            val deferredStoredDraft = ChatDraftStore.load(appContext, pendingConversationId)
            val deferredInjection = AgentInputDrafts.injectVersion
            ensureConversationLoaded(pendingConversationId)
            val deferredText = submittedText
            scope.launch {
                conversationLoadJobs[pendingConversationId]?.join()
                withContext(Dispatchers.Main.immediate) {
                    if (selectedConversationId != pendingConversationId || pendingConversationId in partiallyLoadedConversationIds) return@withContext
                    if (hasDeferredImages) {
                        val current = homeState
                        val expected = deferredState.copy(messages = current.messages, history = current.history, journal = current.journal)
                        if (deferredGeneration != imageSubmissionGeneration || deferredOwner != fileAttachmentOwnerVersion ||
                            !sameImageSubmissionState(expected, current) ||
                            deferredLiveDraft != AgentInputDrafts.get(pendingConversationId) ||
                            deferredStoredDraft != ChatDraftStore.load(appContext, pendingConversationId) ||
                            deferredInjection != AgentInputDrafts.injectVersion) return@withContext
                    }
                    submitOrQueueCurrentMessage(deferredText, immediateInterrupt, queueOnly)
                }
            }
            return
        }
        // During compaction the explicit router queues content until the context is committed.
        // 用户开始新的输入：命令结果卡让位。
        if (homeState.commandResult != null) {
            updateCurrentConversation(homeState.copy(commandResult = null), updateTimestamp = false)
        }
        // 斜杠命令：本地解析，命中就直接执行，不产生模型请求。
        val parsedCommand = parseAgentCommand(rawInput.trim(), agentCommands)
        if (parsedCommand is AgentCommandInput.Run && runAgentCommand(parsedCommand.command, parsedCommand.args)) {
            // 技能命令没带任务描述时保留草稿，用户接着补一句就能直接发。
            val keepDraft = parsedCommand.command.kind == AgentCommandKind.Skill &&
                parsedCommand.args.isBlank()
            if (!keepDraft) {
                updateCurrentConversation(
                    homeState.copy(input = "", inputResetToken = homeState.inputResetToken + 1),
                )
            }
            return
        }
        if (parsedCommand is AgentCommandInput.Unknown) {
            homeState = homeState.copy(
                commandConfirm = CommandConfirmUi(
                    title = appContext.getString(R.string.agent_command_unknown_title, "/" + parsedCommand.name),
                    detail = appContext.getString(R.string.agent_command_unknown_detail),
                    commandName = null,
                    payload = parsedCommand.raw,
                ),
            )
            return
        }
        val typedPrompt = when (parsedCommand) {
            is AgentCommandInput.Text -> parsedCommand.text.trim()
            else -> rawInput.trim()
        }
        // @ 引用：把被引用的历史消息以摘录形式放在正文前面，明确标出是谁说的第几条。
        val referenceBlock = buildMessageReferenceBlock(homeState.pendingMessageRefs, homeState.messages)
        val prompt = (referenceBlock + typedPrompt).trim()
        val pendingImages = homeState.pendingImages
        val pendingFileReferences = homeState.pendingFileReferences
        if (prompt.isBlank() && pendingImages.isEmpty() && pendingFileReferences.isEmpty()) {
            return
        }
        homeState.messageEdit?.takeIf { it.preserveFollowingMessages }?.let { edit ->
            val updated = RoleplayConversationReducer.edit(homeState, edit.targetMessageId, prompt) ?: return
            updateCurrentConversation(updated.copy(
                input = edit.previousInput,
                pendingImages = edit.previousImages,
                pendingFileReferences = edit.previousFileReferences,
                messageEdit = null,
            ))
            refreshConversationSummaries()
            persistConversations()
            return
        }
        val fileReferences = pendingFileReferences.map { it.reference }
        if (
            !AgentFileReferencePolicy.canSend(
                references = fileReferences,
                terminalToolsEnabled = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            )
        ) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.state_ui_file_path_reference_requires_opening_the_termina_deca4c),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }

        if (pendingImages.isNotEmpty() && imageConfig == null) {
            admitImageSubmission(selectedConversationId, homeState, "draft:$immediateInterrupt:$queueOnly") { config ->
                submitOrQueueCurrentMessage(rawInput, immediateInterrupt, queueOnly, imageConfig = config)
            }
            return
        }

        val sendPlan = AgentSendIntentRouter.plan(
            intent = AgentSendIntent.fromLegacy(immediateInterrupt, queueOnly),
            isStreaming = homeState.isStreaming,
            isCompacting = homeState.isCompacting,
            hasAttachments = pendingImages.isNotEmpty() || pendingFileReferences.isNotEmpty(),
        )
        if (sendPlan.enqueues) {
            if (pendingImages.isNotEmpty() && !AgentInputDrafts.consume(
                    selectedConversationId ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY, rawInput,
                )) return
            val queued = QueuedMessageUi(
                id = "queue-${UUID.randomUUID()}", content = prompt,
                pendingImages = pendingImages, pendingFileReferences = pendingFileReferences,
                immediateInterrupt = sendPlan.atFront, intent = sendPlan.queuedIntent,
            )
            updateCurrentConversation(
                AgentMessageQueueReducer.enqueue(homeState, queued).copy(
                    pendingMessageRefs = emptyList(),
                    inputResetToken = homeState.inputResetToken + if (pendingImages.isEmpty()) 1 else 0,
                ), updateTimestamp = false,
            )
            // Admission to the priority queue is committed before cancellation is requested.
            if (sendPlan.stopCurrentRun) requestInterruptCurrentRun()
            return
        }
        if (sendPlan.route == AgentSendRoute.STEER_INLINE) {
            submitInlineSupplement(prompt)
            return
        }

        val edit = homeState.messageEdit

        val editBoundary = edit?.let {
            AgentConversationRevisionReducer.boundary(homeState, it.targetMessageId)
        }
        if (edit != null && editBoundary == null) {
            cancelMessageEdit()
            return
        }

        dispatchMessageToConversation(
            conversationId = selectedConversationId,
            state = homeState,
            prompt = prompt,
            pendingImages = pendingImages,
            pendingFileReferences = pendingFileReferences,
            editBoundary = editBoundary,
            imageConfig = imageConfig,
        )
    }

    private fun submitInlineSupplement(prompt: String) {
        val conversationId = selectedConversationId ?: return
        val runId = runIdForSelectedConversation().orEmpty()
        val delivery = AgentSendDeliveryUi(
            messageId = "supplement-${UUID.randomUUID()}", intent = AgentSendIntent.APPEND_TO_NEXT_TURN,
            status = AgentSendDeliveryStatus.UNCONFIRMED, detail = "SENDING",
            conversationId = conversationId, runId = runId, content = prompt,
        )
        updateCurrentConversation(homeState.copy(
            input = "", pendingMessageRefs = emptyList(), inputResetToken = homeState.inputResetToken + 1,
            sendDeliveries = homeState.sendDeliveries + delivery,
        ), updateTimestamp = false)
        scope.launch {
            val receipt = withContext(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).steerRun(
                    prompt, conversationId, messageId = delivery.messageId, expectedRunId = runId,
                )
            }
            applySupplementReceipt(receipt)
        }
    }

    fun querySupplementDelivery(messageId: String) {
        val delivery = homeState.sendDeliveries.firstOrNull { it.messageId == messageId } ?: return
        scope.launch {
            val receipt = withContext(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).querySupplement(
                    messageId, delivery.conversationId, expectedRunId = delivery.runId,
                )
            }
            applySupplementReceipt(receipt)
        }
    }

    fun withdrawSupplementDelivery(messageId: String) {
        val delivery = homeState.sendDeliveries.firstOrNull { it.messageId == messageId } ?: return
        if (delivery.status != AgentSendDeliveryStatus.RECEIVED && delivery.status != AgentSendDeliveryStatus.UNCONFIRMED) return
        scope.launch {
            val receipt = withContext(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).withdrawSupplement(
                    messageId, delivery.conversationId, expectedRunId = delivery.runId,
                )
            }
            applySupplementReceipt(receipt)
        }
    }

    fun dismissSendDelivery(messageId: String) {
        val delivery = homeState.sendDeliveries.firstOrNull { it.messageId == messageId } ?: return
        if (delivery.status == AgentSendDeliveryStatus.RECEIVED || delivery.status == AgentSendDeliveryStatus.UNCONFIRMED) return
        updateCurrentConversation(homeState.copy(sendDeliveries = homeState.sendDeliveries.filterNot {
            it.messageId == messageId
        }), updateTimestamp = false)
    }

    fun restoreFailedSupplementDraft(messageId: String) {
        val delivery = homeState.sendDeliveries.firstOrNull {
            it.messageId == messageId && it.status == AgentSendDeliveryStatus.FAILED
        } ?: return
        restoreSupplementDraft(delivery)
    }

    private fun restoreSupplementDraft(delivery: AgentSendDeliveryUi) {
        val state = conversationsById[delivery.conversationId] ?: return
        val draft = AgentInputDrafts.get(delivery.conversationId).ifBlank { state.input }
        updateConversation(delivery.conversationId, state.copy(
            input = AgentSendDeliveryReducer.mergeDraft(draft, delivery.content),
            inputSyncVersion = state.inputSyncVersion + 1,
            queuedMessages = state.queuedMessages.filterNot { it.id == delivery.messageId },
            sendDeliveries = state.sendDeliveries.filterNot { it.messageId == delivery.messageId },
        ), updateTimestamp = false)
    }

    private fun applySupplementReceipt(receipt: AgentSupplementReceipt) {
        val state = conversationsById[receipt.conversationId] ?: return
        val previous = state.sendDeliveries.firstOrNull { it.messageId == receipt.messageId } ?: return
        val next = AgentSendDeliveryReducer.apply(previous, receipt)
        if (next == previous) return
        updateConversation(receipt.conversationId, state.copy(sendDeliveries = state.sendDeliveries.map {
            if (it.messageId == receipt.messageId) next else it
        }), updateTimestamp = false)
        when (next.status) {
            AgentSendDeliveryStatus.APPLIED -> insertSupplementMessage(
                receipt.runId, receipt.index, previous.content, messageId = receipt.messageId,
                conversationId = receipt.conversationId,
            )
            AgentSendDeliveryStatus.WITHDRAWN -> restoreSupplementDraft(next)
            AgentSendDeliveryStatus.FAILED -> {
                if (AgentSendDeliveryReducer.mayTransferToNewRun(receipt, receipt.runId in userStoppedRunIds)) {
                    val current = conversationsById[receipt.conversationId] ?: return
                    if (current.queuedMessages.none { it.id == receipt.messageId }) {
                        val queued = QueuedMessageUi(receipt.messageId, previous.content, intent = previous.intent)
                        // Preserve the live editor: this is a receipt transition, not another submit.
                        updateConversation(receipt.conversationId, current.copy(
                            queuedMessages = current.queuedMessages + queued,
                        ), updateTimestamp = false)
                        if (!current.isStreaming && !current.isCompacting) dispatchQueuedMessage(receipt.conversationId, queued)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun handleSupplementEvent(runId: String, event: AgentEvent.UserSupplementReceived, persist: Boolean) {
        if (event.runId.isNotBlank() && event.runId != runId) return
        val conversationId = event.conversationId.ifBlank { conversationIdForRun(runId).orEmpty() }
        if (event.messageId.isBlank()) {
            // Old persisted events predate explicit acknowledgements and already represented applied text.
            if (event.status == AgentSupplementStatus.RECEIVED || event.status == AgentSupplementStatus.APPLIED) {
                insertSupplementMessage(runId, event.index, event.text, persist)
            }
            return
        }
        val state = conversationsById[conversationId] ?: return
        if (state.sendDeliveries.none { it.messageId == event.messageId }) {
            updateConversation(conversationId, state.copy(sendDeliveries = state.sendDeliveries + AgentSendDeliveryUi(
                event.messageId, AgentSendIntent.APPEND_TO_NEXT_TURN, AgentSendDeliveryStatus.UNCONFIRMED,
                conversationId = conversationId, runId = runId, content = event.text,
            )), updateTimestamp = false)
        }
        applySupplementReceipt(AgentSupplementReceipt(event.messageId, conversationId, runId,
            event.status, event.index, event.reasonCode))
    }

    private fun dispatchQueuedMessage(
        conversationId: String?,
        item: QueuedMessageUi,
    ) {
        val targetConversationId = conversationId ?: selectedConversationId
        val state = if (targetConversationId == null) homeState else conversationsById[targetConversationId] ?: return
        if (state.isStreaming || state.isCompacting || state.messageEdit != null) return
        val queued = state.queuedMessages.firstOrNull { it.id == item.id } ?: return
        if (queued.copy(immediateInterrupt = false) != item.copy(immediateInterrupt = false)) return
        val fileReferences = item.pendingFileReferences.map { it.reference }
        if (
            !AgentFileReferencePolicy.canSend(
                references = fileReferences,
                terminalToolsEnabled = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            )
        ) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.state_ui_file_path_reference_requires_opening_the_termina_deca4c),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        dispatchMessageToConversation(
            conversationId = targetConversationId,
            state = state,
            prompt = item.content,
            pendingImages = item.pendingImages,
            pendingFileReferences = item.pendingFileReferences,
            editBoundary = null,
            preserveCurrentDraft = true,
            queuedMessageId = item.id,
        )
    }

    private fun dispatchMessageToConversation(
        conversationId: String?,
        state: AgentChatHomeUiState,
        prompt: String,
        pendingImages: List<PendingImageUi>,
        pendingFileReferences: List<PendingFileReferenceUi>,
        editBoundary: AgentConversationRevisionReducer.Boundary?,
        preserveCurrentDraft: Boolean = false,
        resumeContinuation: Boolean = false,
        imageConfig: AgentModelClient.ModelConfig? = null,
        queuedMessageId: String? = null,
    ) {
        if (pendingImages.isNotEmpty() && imageConfig == null) {
            admitImageSubmission(conversationId, state, "queue:$queuedMessageId") { config ->
                dispatchMessageToConversation(conversationId, state, prompt, pendingImages, pendingFileReferences,
                    editBoundary, preserveCurrentDraft, resumeContinuation, imageConfig = config,
                    queuedMessageId = queuedMessageId)
            }
            return
        }
        if (queuedMessageId != null && state.queuedMessages.none { it.id == queuedMessageId }) return
        val consumesImageDraft = pendingImages.isNotEmpty() && !preserveCurrentDraft
        if (consumesImageDraft && !AgentInputDrafts.consume(
                conversationId ?: AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY, state.input,
            )) return
        val readyState = if (queuedMessageId == null) state else state.copy(
            queuedMessages = state.queuedMessages.filterNot { it.id == queuedMessageId },
        )
        val targetConversationId = conversationId ?: allocateConversationId().also {
            if (consumesImageDraft) AgentInputDrafts.handoff(AgentInputDrafts.PENDING_IMAGE_DRAFT_KEY, it)
            selectedConversationId = it
            ChatDraftStore.save(appContext, it, "")
        }
        val fileReferences = pendingFileReferences.map { it.reference }
        val runtimePrompt = AgentFileReferencePromptCodec.format(prompt, fileReferences)
        val runId = "run-${UUID.randomUUID()}"
        val userMessage = UserMessageUi(
            id = editBoundary?.userMessage?.id ?: "user-$runId",
            content = runtimePrompt,
            images = pendingImages.map { it.dataUrl },
            isEdited = editBoundary != null,
            // 编辑保留原消息时间；新消息按发送时刻落库，卡片末尾据此显示时间戳。
            createdAt = editBoundary?.userMessage?.createdAt ?: System.currentTimeMillis(),
        )
        val history = editBoundary?.historyPrefix ?: state.history
        val messages = if (editBoundary == null) {
            state.messages + userMessage
        } else {
            state.messages.take(editBoundary.userMessageIndex) + userMessage
        }
        val userHistoryMessage = AgentModelClient.buildUserHistoryMessage(
            // 正文只在当轮注入：历史里压成一行标记，避免之后每轮都重复几 k 字符。
            text = AgentSkillCommandPromptCodec.compactForHistory(runtimePrompt),
            images = pendingImages.toHistoryImages(),
        ).copy(messageId = userMessage.id)

        val currentTitle = conversationTitles[conversationId]
        val oldAutoTitle = editBoundary
            ?.takeIf { it.userMessageIndex == 0 }
            ?.userMessage
            ?.content
            ?.defaultConversationTitleFromMessage()
        val nextAutoTitle = defaultConversationTitle(prompt, fileReferences)
        val title = if (
            editBoundary?.userMessageIndex == 0 &&
            (currentTitle == oldAutoTitle || currentTitle.isNullOrBlank())
        ) {
            nextAutoTitle
        } else {
            currentTitle?.takeIf(String::isNotBlank) ?: nextAutoTitle
        }

        conversationTitles = conversationTitles + (targetConversationId to title)
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = targetConversationId)
        launchConversationRun(
            conversationId = targetConversationId,
            runId = runId,
            prompt = runtimePrompt,
            images = pendingImages,
            history = history,
            userHistoryMessage = userHistoryMessage,
            messages = messages,
            state = readyState.copy(
                journal = editBoundary?.journalPrefix ?: readyState.journal,
                sendDeliveries = readyState.sendDeliveries.map {
                    if (it.messageId == queuedMessageId) it.copy(
                        status = AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN, runId = runId, detail = "NEW_RUN",
                    ) else it
                },
                input = if (preserveCurrentDraft) readyState.input else "",
                // A new editor key must not replay the previous draft's positive reset on first mount.
                inputResetToken = when {
                    consumesImageDraft && conversationId == null -> 0L
                    preserveCurrentDraft || consumesImageDraft -> readyState.inputResetToken
                    else -> readyState.inputResetToken + 1
                },
                pendingImages = if (preserveCurrentDraft) readyState.pendingImages else emptyList(),
                pendingFileReferences = if (preserveCurrentDraft) readyState.pendingFileReferences else emptyList(),
                pendingMessageRefs = if (preserveCurrentDraft) readyState.pendingMessageRefs else emptyList(),
                messageEdit = null,
            ),
            reasoningEffort = readyState.reasoningEffort,
            resumeContinuation = resumeContinuation,
            imageConfig = imageConfig,
        )
    }

    fun beginMessageEdit(messageId: String) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        cancelQuickAction()
        if (homeState.roleplay != null) {
            if (messageId !in homeState.roleplayMessages.links) return
            val content = when (val message = homeState.messages.firstOrNull { it.id == messageId }) {
                is UserMessageUi -> message.content
                is AgentMessageUi -> message.content
                else -> return
            }
            updateCurrentConversation(homeState.copy(
                input = content, pendingImages = emptyList(), pendingFileReferences = emptyList(),
                messageEdit = MessageEditUiState(messageId, homeState.input, homeState.pendingImages,
                    homeState.pendingFileReferences, hasLaterTurns = false, preserveFollowingMessages = true),
            ))
            return
        }
        val boundary = AgentConversationRevisionReducer.boundary(homeState, messageId) ?: return
        val images = boundary.userMessage.images.mapIndexed { index, dataUrl ->
            PendingImageUi(
                id = "edit-${boundary.userMessage.id}-$index",
                uri = dataUrl,
                dataUrl = dataUrl,
                mimeType = dataUrl.imageMimeType(),
            )
        }
        val parsedPrompt = AgentFileReferencePromptCodec.parse(boundary.userMessage.content)
        val fileReferences = parsedPrompt.references.mapIndexed { index, reference ->
            PendingFileReferenceUi(
                id = "edit-${boundary.userMessage.id}-file-$index",
                reference = reference,
            )
        }
        updateCurrentConversation(
            homeState.copy(
                input = parsedPrompt.request,
                pendingImages = images,
                pendingFileReferences = fileReferences,
                messageEdit = MessageEditUiState(
                    targetMessageId = boundary.userMessage.id,
                    previousInput = homeState.input,
                    previousImages = homeState.pendingImages,
                    previousFileReferences = homeState.pendingFileReferences,
                    hasLaterTurns = boundary.laterTurnCount > 0,
                ),
            )
        )
        if (boundary.contextWasCompacted) showCompactedRevisionNotice()
    }

    fun cancelMessageEdit() {
        val edit = homeState.messageEdit ?: return
        updateCurrentConversation(
            homeState.copy(
                input = edit.previousInput,
                pendingImages = edit.previousImages,
                pendingFileReferences = edit.previousFileReferences,
                messageEdit = null,
            )
        )
    }

    fun messageRevisionImpact(messageId: String): MessageRevisionImpact? =
        if (homeState.roleplay != null && messageId.startsWith("greeting-")) MessageRevisionImpact(0)
        else AgentConversationRevisionReducer.boundary(homeState, messageId)?.let { boundary ->
            MessageRevisionImpact(laterTurnCount = boundary.laterTurnCount)
        }

    fun deleteMessageTurn(messageId: String) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val conversationId = selectedConversationId ?: return
        if (homeState.roleplay != null && messageId.startsWith("greeting-")) {
            val originalId = homeState.roleplayMessages.links[messageId]?.transcriptMessageId ?: return
            val updated = homeState.copy(
                messages = homeState.messages.filterNot { it.id == messageId },
                journal = homeState.journal.filterNot { it.messageId == originalId },
                history = homeState.history.filterNot { it.messageId == originalId || it.contextSummary },
                roleplayMessages = homeState.roleplayMessages.copy(
                    links = homeState.roleplayMessages.links - messageId,
                    revisions = homeState.roleplayMessages.revisions - messageId,
                ),
            )
            updateConversation(conversationId, updated.copy(history = RoleplayConversationReducer.projectJournal(updated)))
            refreshConversationSummaries()
            persistConversations()
            return
        }
        val removed = AgentConversationRevisionReducer.deleteFromTurn(homeState, messageId) ?: return
        val retainedIds = removed.messages.mapTo(mutableSetOf()) { it.id }
        val revised = if (removed.roleplay == null) removed else removed.copy(roleplayMessages = removed.roleplayMessages.copy(
            links = removed.roleplayMessages.links.filterKeys { it in retainedIds },
            revisions = removed.roleplayMessages.revisions.filterKeys { it in retainedIds },
        ))
        if (revised.messages.isEmpty()) {
            forgetLoadedConversation(conversationId)
            conversationsById = conversationsById - conversationId
            conversationTitles = conversationTitles - conversationId
            conversationUpdatedAt = conversationUpdatedAt - conversationId
            conversationPinned = conversationPinned - conversationId
            conversationArchived = conversationArchived - conversationId
            fileAttachmentOwnerVersion += 1
            selectedConversationId = null
            homeState = emptyChatState(defaultThinkingEnabled)
            refreshConversationModel()
            conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = null)
            refreshConversationSummaries()
            persistConversations()
            return
        }
        updateConversation(conversationId, revised)
        refreshConversationSummaries()
        persistConversations()
    }

    /**
     * 重答一条消息。[modelId] 非空时这一轮改用指定模型，会话本身的模型保持不变，
     * 避免「只想换一次」把整个会话悄悄换掉。
     */
    fun regenerateMessage(messageId: String, modelId: String? = null) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val conversationId = selectedConversationId ?: return
        if (homeState.roleplay != null) {
            val target = homeState.messages.filterIsInstance<AgentMessageUi>().firstOrNull { it.id == messageId } ?: return
            val prefix = RoleplayConversationReducer.rewriteHistory(homeState, messageId) ?: return
            val runId = "run-${UUID.randomUUID()}"
            launchConversationRun(
                conversationId, runId, target.content, emptyList(), prefix, null, homeState.messages,
                homeState.copy(roleplayMessages = homeState.roleplayMessages.copy(
                    pendingRewrites = homeState.roleplayMessages.pendingRewrites + (runId to messageId),
                )), homeState.reasoningEffort, operation = AgentRuntimeWire.OP_REWRITE_REPLY,
                rewriteTargetMessageId = messageId,
                modelIdOverride = modelId,
            )
            return
        }
        val boundary = AgentConversationRevisionReducer.boundary(homeState, messageId) ?: return
        val images = boundary.userMessage.images.mapIndexed { index, dataUrl ->
            PendingImageUi(
                id = "regenerate-${boundary.userMessage.id}-$index",
                uri = dataUrl,
                dataUrl = dataUrl,
                mimeType = dataUrl.imageMimeType(),
            )
        }
        val runId = "run-${UUID.randomUUID()}"
        val userHistoryMessage = AgentModelClient.buildUserHistoryMessage(
            text = AgentSkillCommandPromptCodec.compactForHistory(boundary.userMessage.content),
            images = images.toHistoryImages(),
        )
        if (boundary.contextWasCompacted) showCompactedRevisionNotice()
        launchConversationRun(
            conversationId = conversationId,
            runId = runId,
            prompt = boundary.userMessage.content,
            images = images,
            history = boundary.historyPrefix,
            userHistoryMessage = userHistoryMessage,
            messages = homeState.messages.take(boundary.userMessageIndex + 1),
            state = homeState.copy(journal = boundary.journalPrefix),
            reasoningEffort = homeState.reasoningEffort,
            modelIdOverride = modelId,
        )
    }

    fun compactCurrentContext() {
        val conversationId = selectedConversationId ?: return
        if (!hasRunCapacity() || !homeState.canCompactContext || modelPickerState.isChanging) return
        launchConversationRun(
            conversationId = conversationId,
            runId = java.util.UUID.randomUUID().toString(),
            prompt = "", images = emptyList(), history = homeState.history,
            userHistoryMessage = null, messages = homeState.messages, state = homeState,
            reasoningEffort = homeState.reasoningEffort, operation = AgentRuntimeWire.OP_COMPACT,
        )
    }

    private fun launchConversationRun(
        conversationId: String,
        runId: String,
        prompt: String,
        images: List<PendingImageUi>,
        history: List<AgentModelClient.ConversationMessage>,
        userHistoryMessage: AgentModelClient.ConversationMessage?,
        messages: List<AgentChatMessageUi>,
        state: AgentChatHomeUiState,
        reasoningEffort: ReasoningEffort,
        operation: String = AgentRuntimeWire.OP_CHAT,
        rewriteTargetMessageId: String? = null,
        resumeContinuation: Boolean = false,
        imageConfig: AgentModelClient.ModelConfig? = null,
        /** 只对本轮生效的模型覆盖：会话模型保持不变。 */
        modelIdOverride: String? = null,
    ) {
        runConversationIds[runId] = conversationId
        currentRunId = runId
        // 发送即绑定；图片使用已经通过准入的同一冻结条目，不再解析选择器。
        val runModelId = imageConfig?.modelEntryId?.takeIf(String::isNotBlank)
            ?: modelIdOverride?.takeIf(String::isNotBlank)
            ?: state.effectiveModelId

        updateConversation(
            conversationId,
            state.copy(
                // 覆盖模型只在这一次运行里生效，不写回会话，免得「换模型重答」顺手改掉整段对话。
                modelId = if (modelIdOverride.isNullOrBlank()) runModelId else state.modelId,
                isStreaming = true,
                history = if (operation == AgentRuntimeWire.OP_REWRITE_REPLY) state.history else history + listOfNotNull(userHistoryMessage),
                journal = state.journal.ifEmpty { state.history } + listOfNotNull(userHistoryMessage),
                isCompacting = operation == AgentRuntimeWire.OP_COMPACT,
                messages = messages,
                messageEdit = null,
                quickAction = null,
            )
        )
        refreshConversationSummaries()
        val initialPersistence = persistConversations()

        val preparationJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            // write-ahead：用户消息未提交前不把可能产生副作用的 run 交给 Runtime。
            if (!initialPersistence.await()) {
                withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId,
                        AgentRuntimeWire.RunResult(
                            runId = runId,
                            ok = false,
                            content = "",
                            error = appContext.getString(R.string.conversation_persistence_failed),
                        )
                    )
                }
                return@launch
            }
            state.roleplay?.let { binding ->
                try {
                    CharacterRepository.initialize(appContext)
                    CharacterRepository.get(binding.characterId)?.let { profile ->
                        val updatedBinding = binding.copy(
                            cardSnapshotJson = CharacterCardCodec.encodeJson(profile.card),
                            characterName = profile.card.name, avatarPath = profile.avatarPath,
                        )
                        val saved = withContext(Dispatchers.Main) {
                            conversationsById[conversationId]?.let { current ->
                                updateConversation(conversationId, current.copy(roleplay = updatedBinding))
                            }
                            persistConversations()
                        }.await()
                        check(saved) { "无法保存角色会话设定" }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AndroidAgentLogger.warnThrottled("character_run_prepare_failed") {
                        "Character preparation failed: type=${failure.safeLogType()}"
                    }
                    withContext(Dispatchers.Main) {
                        applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "", "无法读取或保存角色设定，请重试。",
                            operation = operation, rewriteTargetMessageId = rewriteTargetMessageId))
                    }
                    return@launch
                }
            }
            val config = imageConfig ?: resolveRunConfig(runModelId, reasoningEffort)
            if (config == null) {
                withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId,
                        AgentRuntimeWire.RunResult(
                            runId = runId,
                            ok = false,
                            content = "",
                            error = appContext.getString(R.string.state_ui_please_configure_the_model_provider_and_model_fi_a36e15),
                        )
                    )
                }
                return@launch
            }
            val modelImages = images.map { p ->
                AgentModelClient.ModelImage(
                    reference = p.uri,
                    mimeType = p.mimeType,
                    bytes = 0,
                    source = "user_attach",
                )
            }
            if (withContext(Dispatchers.Main) { runId in stopRequestedRunIds }) {
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "", "已停止", operation = operation))
                }
                return@launch
            }
            val request = AgentRuntimeWire.RunRequest(
                operation = operation,
                rewriteTargetMessageId = rewriteTargetMessageId,
                runId = runId,
                prompt = prompt,
                config = config.copy(
                    supportsSearchSuggestions = true,
                    sessionSamplingOverride = if (operation == AgentRuntimeWire.OP_CHAT)
                        io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadSessionSampling(conversationId) else null,
                ),
                images = modelImages,
                history = history,
                modelSessionId = conversationId,
                handoff = AgentRuntimeWire.EntryHandoff(
                    id = runId,
                    source = AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE,
                    payload = AgentUiHandoffPayload(
                        conversationId = conversationId,
                        title = conversationTitles[conversationId].orEmpty(),
                    ).toJson(),
                ),
            )
            val continuationStart = AgentChatContinuationStart(appContext, conversationId, runId)
            val started = AtomicBoolean(false)
            var acknowledgeStartJob: Job? = null
            try {
                // 同步文件读写在 IO；仅用户的 ResumeInterruptedRun 走 prepareRequest。
                val prepared = if (resumeContinuation) {
                    continuationStart.prepare(request)
                        ?: error(appContext.getString(R.string.chat_completion_recovery_missing))
                } else request
                // runDetachable：侧滑返回 / 入口 Activity 被系统销毁只会中断这里的等待，
                // 不再连带取消模块进程里的运行——否则用户回到桌面就丢了一轮任务。
                val outcome = runInterruptible {
                    AgentRuntimeClient(appContext, AndroidAgentLogger).runDetachable(
                        request = prepared,
                        onEvent = { event ->
                            if (event is AgentEvent.RunStarted &&
                                started.compareAndSet(false, true) && resumeContinuation
                            ) {
                                acknowledgeStartJob = scope.launch(Dispatchers.IO) {
                                    runCatching { continuationStart.acknowledgeStarted() }
                                        .onSuccess { acknowledged ->
                                            if (acknowledged) withContext(Dispatchers.Main) {
                                                conversationsById[conversationId]?.let { current ->
                                                    if (current.resumableRun?.runId == state.resumableRun?.runId) {
                                                        updateConversation(conversationId, current.copy(resumableRun = null), updateTimestamp = false)
                                                    }
                                                }
                                            }
                                        }
                                        .onFailure { failure ->
                                            AndroidAgentLogger.warn("Continuation start acknowledgement failed: ${failure.safeLogType()}")
                                        }
                                }
                            }
                            enqueueRunEvent(runId, event)
                        },
                    )
                }
                acknowledgeStartJob?.join()
                when (outcome) {
                    is AgentRuntimeClient.RunOutcome.Completed -> withContext(Dispatchers.Main) {
                        applyRunResult(runId, outcome.result, acknowledgeRuntimeResult = true)
                    }
                    // 观察者已脱离：后台仍由模块进程运行，结果走 Runtime 的结果邮箱，
                    // 下次进入时由 attachRun 补齐，这里不写失败、也不改会话状态。
                    AgentRuntimeClient.RunOutcome.Detached -> AndroidAgentLogger.info(
                        "Agent run observer detached; run continues in runtime",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, AgentRuntimeWire.RunResult(
                        runId, false, "", failure.message ?: appContext.getString(R.string.chat_completion_start_failed),
                        operation = operation,
                    ))
                }
            } finally {
                if (resumeContinuation && !started.get()) withContext(Dispatchers.IO + NonCancellable) {
                    runCatching { continuationStart.releaseStartFailure() }
                        .onFailure { failure ->
                            AndroidAgentLogger.warn("Continuation claim release failed: ${failure.safeLogType()}")
                        }
                }
            }
        }
        currentRunJob = preparationJob
        if (!RootAccess.isGranted) {
            val leaseId = "prepare:$runId"
            val acquired = AgentExecutionService.acquire(appContext, leaseId) {
                scope.launch(Dispatchers.Main.immediate) {
                    stopRun(runId)
                }
            }
            if (!acquired) {
                preparationJob.cancel()
                applyRunResult(runId, AgentRuntimeWire.RunResult(
                    runId = runId,
                    ok = false,
                    content = "",
                    error = appContext.getString(R.string.capability_background_failed),
                ))
                return
            }
            preparationJob.invokeOnCompletion { AgentExecutionService.release(leaseId) }
        }
        preparationJob.start()
    }


    private fun showCompactedRevisionNotice() {
        Toast.makeText(
            appContext,
            appContext.getString(R.string.state_ui_the_earlier_context_has_been_compressed_and_will_cf6c86),
            Toast.LENGTH_LONG,
        ).show()
    }

    /**
     * 分享进来的文字：走输入框的注入通道（文本框自己有状态，只改业务 input 显示不出来），
     * 同时同步业务状态，用户改好自己发。
     */
    fun applySharedText(text: String) {
        io.github.mangi.eta.ui.components.AgentInputDrafts.inject(text)
        val current = homeState.input
        val merged = if (current.isBlank()) text else current.trimEnd() + "\n" + text
        updateCurrentConversation(homeState.copy(input = merged))
        io.github.mangi.eta.core.EtaTrace.log("share.apply", "注入输入框 ${text.length} 字")
        Toast.makeText(appContext, "分享的内容已填入输入框，改好就发。", Toast.LENGTH_SHORT).show()
    }

    fun attachImage(uri: String) {
        val ownerVersion = fileAttachmentOwnerVersion
        scope.launch(Dispatchers.IO) {
            try {
                val image = AgentImageCodec.fromReference(
                    context = appContext,
                    value = uri,
                    source = "user_attach",
                )
                if (image == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appContext,
                            appContext.getString(R.string.state_ui_unable_to_read_this_image_please_try_again_or_us_d94978),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return@launch
                }
                val preview = AgentImageCodec.previewFromReference(appContext, image) ?: image
                val pending = PendingImageUi(
                    id = "img-${UUID.randomUUID()}",
                    // 后续发送使用首次读取后的稳定引用，不再依赖 ROM Photo Picker URI 的授权生命周期。
                    uri = image.reference,
                    dataUrl = preview.reference,
                    mimeType = image.mimeType,
                )
                withContext(Dispatchers.Main) {
                    if (ownerVersion != fileAttachmentOwnerVersion) {
                        // ETA23/P1：图片解码期间用户已切到别的会话——附着到旧会话状态等于错投，丢弃并提示。
                        Toast.makeText(
                            appContext,
                            appContext.getString(R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e),
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@withContext
                    }
                    updateCurrentConversation(homeState.copy(pendingImages = homeState.pendingImages + pending))
                }
            } finally {
                val selectedUri = uri.toUri()
                if (selectedUri.scheme == ContentResolver.SCHEME_CONTENT) {
                    runCatching {
                        appContext.contentResolver.releasePersistableUriPermission(
                            selectedUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                }
            }
        }
    }

    fun removePendingImage(id: String) {
        updateCurrentConversation(homeState.copy(pendingImages = homeState.pendingImages.filterNot { it.id == id }))
    }

    fun attachFiles(uris: List<String>) {
        if (uris.isEmpty()) return
        resolveAndAttachFileReferences {
            val gateway = AgentFileReferenceGateway(appContext, AndroidAgentLogger)
            uris.map { uri ->
                gateway.resolveDocumentUri(
                    uri = uri.toUri(),
                    expectedKind = AgentFileReferenceKind.File,
                )
            }
        }
    }

    fun attachFolder(uri: String) {
        resolveAndAttachFileReferences {
            val gateway = AgentFileReferenceGateway(appContext, AndroidAgentLogger)
            listOf(
                gateway.resolveDocumentUri(
                    uri = uri.toUri(),
                    expectedKind = AgentFileReferenceKind.Directory,
                )
            )
        }
    }

    fun attachFilePath(path: String) {
        resolveAndAttachFileReferences {
            listOf(AgentFileReferenceGateway(AndroidAgentLogger).resolveAbsolutePath(path))
        }
    }

    fun removePendingFileReference(id: String) {
        updateCurrentConversation(
            homeState.copy(
                pendingFileReferences = homeState.pendingFileReferences.filterNot { it.id == id }
            )
        )
    }

    private fun resolveAndAttachFileReferences(
        resolver: () -> List<AgentFileReferenceGateway.Resolution>,
    ) {
        val ownerVersion = fileAttachmentOwnerVersion
        scope.launch(Dispatchers.IO) {
            val resolutions = resolver()
            val references = resolutions.mapNotNull { resolution ->
                (resolution as? AgentFileReferenceGateway.Resolution.Success)?.reference
            }
            val failures = resolutions.mapNotNull { resolution ->
                (resolution as? AgentFileReferenceGateway.Resolution.Failure)?.error
            }
            withContext(Dispatchers.Main) {
                if (ownerVersion != fileAttachmentOwnerVersion) {
                    Toast.makeText(appContext, appContext.getString(R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e), Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val existingPaths = homeState.pendingFileReferences
                    .mapTo(mutableSetOf()) { it.reference.absolutePath }
                val additions = references
                    .distinctBy { it.absolutePath }
                    .filter { existingPaths.add(it.absolutePath) }
                    .map { reference ->
                        PendingFileReferenceUi(
                            id = "file-${UUID.randomUUID()}",
                            reference = reference,
                        )
                    }
                if (additions.isNotEmpty()) {
                    updateCurrentConversation(
                        homeState.copy(
                            pendingFileReferences = homeState.pendingFileReferences + additions
                        )
                    )
                }
                val message = when {
                    failures.size == 1 && references.isEmpty() -> failures.single().userMessage
                    failures.isNotEmpty() -> appContext.resources.getQuantityString(
                        R.plurals.file_references_added_with_failures,
                        failures.size,
                        additions.size,
                        failures.size,
                    )
                    additions.isEmpty() -> appContext.getString(R.string.state_ui_the_selected_path_has_been_added_42b432)
                    else -> null
                }
                if (message != null) {
                    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val AgentFileReferenceGateway.Error.userMessage: String
        get() = when (this) {
            AgentFileReferenceGateway.Error.UnsupportedDocumentProvider ->
                appContext.getString(R.string.capability_import_denied)
            AgentFileReferenceGateway.Error.InvalidPath -> appContext.getString(R.string.state_ui_please_enter_a_valid_absolute_path_6afeb4)
            AgentFileReferenceGateway.Error.PathNotFound -> appContext.getString(R.string.state_ui_the_path_does_not_exist_or_is_no_longer_accessib_a9776e)
            AgentFileReferenceGateway.Error.UnsupportedFileType -> appContext.getString(R.string.state_ui_only_supports_normal_files_and_folders_4adea0)
            AgentFileReferenceGateway.Error.TypeMismatch -> appContext.getString(R.string.state_ui_the_selected_project_type_does_not_match_3a5c49)
            AgentFileReferenceGateway.Error.RootUnavailable -> appContext.getString(R.string.state_ui_root_is_not_available_and_the_path_cannot_be_ver_fc4c81)
            AgentFileReferenceGateway.Error.AccessDenied -> appContext.getString(R.string.capability_import_denied)
            AgentFileReferenceGateway.Error.ImportFailed -> appContext.getString(R.string.capability_import_failed)
            AgentFileReferenceGateway.Error.ImportTooLarge -> appContext.getString(R.string.capability_import_too_large)
            AgentFileReferenceGateway.Error.ImportTreeTooLarge -> appContext.getString(R.string.capability_import_tree_too_large)
            AgentFileReferenceGateway.Error.ValidationTimedOut -> appContext.getString(R.string.state_ui_path_verification_timed_out_please_try_again_703687)
        }

    private val stopRequestedRunIds = mutableSetOf<String>()
    private val userStoppedRunIds = mutableSetOf<String>()

    fun stopCurrentRun() {
        cancelImageSubmission(selectedConversationId)
        cancelComparison()
        if (homeState.quickAction != null) {
            cancelQuickAction()
            return
        }
        // 并发时按当前会话定位它自己的 run，找不到再退回最近一次 run。
        val runId = runIdForSelectedConversation() ?: return
        userStoppedRunIds.add(runId)
        if (userStoppedRunIds.size > 64) userStoppedRunIds.remove(userStoppedRunIds.first())
        stopRun(runId)
    }

    /** 停止指定 run；非当前会话的 run 也能停。 */
    private fun stopRun(runId: String) {
        if (!stopRequestedRunIds.add(runId)) return
        scope.launch(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
        }
    }

    /** 暂停当前会话的运行：只发指令，暂停位由执行侧写进真源，再回灌到按钮。 */
    fun pauseCurrentRun() {
        val runId = runIdForSelectedConversation() ?: return
        scope.launch(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).pauseRun(runId)
        }
    }

    /** 恢复当前会话已暂停的运行。 */
    fun resumeCurrentRun() {
        val runId = runIdForSelectedConversation()
        // run 已经结束（审批被拦后模型收尾了）：没有可恢复的，
        // 但暂停标记留着会让按钮永远显示「已暂停 · 点继续恢复」，点了也没反应。
        if (runId == null) {
            io.github.mangi.eta.agent.runtime.RunControl.clearAllPaused("ui.resume")
            return
        }
        scope.launch(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).resumeRun(runId)
            // 服务端可能已经没有这个 run，本地标记照样要清。
            io.github.mangi.eta.agent.runtime.RunControl.setPaused(runId, false, "ui.resume")
        }
    }

    private fun isReplyRewrite(runId: String): Boolean =
        conversationsById[conversationIdForRun(runId)]?.roleplayMessages?.pendingRewrites?.containsKey(runId) == true

    private fun restoreRunEvents(runId: String, events: List<AgentEvent>) {
        if (isReplyRewrite(runId) || !replayGate.begin(runId)) return
        flushPendingRunDelta(runId)
        val id = conversationIdForRun(runId)
        val initial = conversationsById[id]
        if (id == null || initial == null) { replayGate.finish(runId); return }
        scope.launch {
            try {
                val reduced = withContext(Dispatchers.Default) {
                    AgentRunReplayReducer.reduce(initial, runId, events,
                        initialTrimNotice = historyTrimNotice)
                }
                // Runtime events/results are gated; draft/model/queue changes made during IO survive.
                conversationsById[id]?.let { current ->
                    publishReplay(id, current.copy(messages = reduced.state.messages,
                        lastModelUsage = reduced.state.lastModelUsage))
                    historyTrimNotice = reduced.historyTrimNotice
                    lastReplayCounts = reduced.counts
                    refreshConversationSummaries()
                }
            } finally {
                replayGate.finish(runId)
            }
        }
    }

    /** Recovery must never write drafts or persist supplemental events. */
    private fun publishReplay(conversationId: String, state: AgentChatHomeUiState) {
        conversationsById = conversationsById + (conversationId to state)
        if (conversationId == selectedConversationId) homeState = state
    }

    private fun enqueueRunEvent(runId: String, event: AgentEvent) {
        if (replayGate.defer(runId) { enqueueRunEvent(runId, event) }) return
        // 先记录真实回调时间，再合并聊天文字增量，首增量耗时不受 UI 批处理延迟影响。
        if (event is AgentEvent.AssistantBlockDelta) {
            if (event.kind == AgentEvent.AssistantBlockKind.TOOL_CALL || event.delta.isEmpty()) return

            runEventCoalescer.append(runId, event)?.let { ready ->
                applyRunEvent(runId, ready)
            }
            scheduleRunDeltaFlush(runId)
            return
        }

        flushPendingRunDelta(runId)
        applyRunEvent(runId, event)
    }

    private fun scheduleRunDeltaFlush(runId: String) {
        if (runEventFlushJobs[runId]?.isActive == true) return
        runEventFlushJobs[runId] = scope.launch {
            delay(STREAM_UI_UPDATE_INTERVAL_MS)
            runEventFlushJobs.remove(runId)
            flushPendingRunDelta(runId)
        }
    }

    private fun flushPendingRunDelta(runId: String) {
        runEventFlushJobs.remove(runId)?.cancel()
        runEventCoalescer.flush(runId)?.let { event ->
            applyRunEvent(runId, event)
        }
    }

    /** 运行观察只写回归属会话；旧 run 的结果不覆盖同会话的新 run，也不制造重放耗时。 */


    private fun applyRunEvent(
        runId: String,
        event: AgentEvent,
        persistSupplement: Boolean = true,
    ) {
        if (isReplyRewrite(runId)) {
            if (event is AgentEvent.RunStarted && runId in stopRequestedRunIds) scope.launch(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
            }
            return
        }
        if (event is AgentEvent.ToolFinished || event is AgentEvent.RunFinished) refreshTaskPlan(runId)
        // 请求侧裁剪提示：新一轮开始清空，本次确实裁了才显示。
        when (event) {
            is AgentEvent.RunStarted -> {
                historyTrimNotice = null
            }
            is AgentEvent.HistoryTrimmed -> historyTrimNotice = event.omittedUserRounds to event.omittedMessages
            else -> Unit
        }
        when (event) {
            is AgentEvent.UserSupplementReceived ->
                handleSupplementEvent(runId, event, persist = persistSupplement)
            is AgentEvent.RunStarted -> if (runId in stopRequestedRunIds) scope.launch(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
            }
            // 流式增量与 Subagent 过程快照只刷新消息，不推进会话时间戳，也不重算侧栏摘要；其余可见变化两者都更新。
            is AgentEvent.AssistantBlockDelta,
            is AgentEvent.SubagentProgress,
            -> updateMessages(runId, updateTimestamp = false) { messages ->
                runMessageProjector.applyEvent(runId, event, messages)
            }
            is AgentEvent.UsageReceived -> {
                val usage = event.usage.toUi()
                if (!usage.isEmpty) conversationIdForRun(runId)?.let { id -> conversationsById[id]?.let {
                    updateConversation(id, it.copy(lastModelUsage = usage))
                    // 用量台账：按回合落一条记录，供设置页按模型/时间聚合查看。
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            EtaDatabase.get(appContext).tokenUsageDao().insert(
                                TokenUsageRecordEntity(
                                    conversationId = id,
                                    modelId = it.modelId ?: "unknown",
                                    createdAt = System.currentTimeMillis(),
                                    kind = "chat",
                                    contextTokens = (usage.contextTokens ?: 0).coerceAtLeast(0),
                                    inputTokens = (usage.inputTokens ?: 0).coerceAtLeast(0),
                                    outputTokens = (usage.outputTokens ?: 0).coerceAtLeast(0),
                                    reasoningTokens = (usage.reasoningTokens ?: 0).coerceAtLeast(0),
                                    cachedTokens = (usage.cachedTokens ?: 0).coerceAtLeast(0),
                                    durationMs = (usage.requestDurationMs ?: 0L).coerceAtLeast(0L),
                                ),
                            )
                        }.onFailure { AndroidAgentLogger.warn("用量台账写入失败: ${it.message}") }
                    }
                } }
                updateRunTrace(runId) { messages -> runMessageProjector.applyEvent(runId, event, messages) }
            }
            is AgentEvent.ContextCompaction -> {
                if (event.phase == AgentEvent.ContextCompaction.PHASE_COMPLETED) conversationIdForRun(runId)?.let { id ->
                    conversationsById[id]?.let { current -> updateConversation(id, current.copy(
                        lastModelUsage = current.lastModelUsage?.copy(contextTokens = null),
                    )) }
                }
                updateRunTrace(runId) { messages -> runMessageProjector.applyEvent(runId, event, messages) }
            }
            else -> updateRunTrace(runId) { messages -> runMessageProjector.applyEvent(runId, event, messages) }
        }
    }

    private fun applyRunResult(
        runId: String,
        result: AgentRuntimeWire.RunResult,
        acknowledgeRuntimeResult: Boolean = false,
    ) {
        if (replayGate.defer(runId) { applyRunResult(runId, result, acknowledgeRuntimeResult) }) return
        flushPendingRunDelta(runId)
        val completedConversationId = conversationIdForRun(runId)
        val explicitlyStoppedByUser = runId in userStoppedRunIds
        val rewriting = result.operation == AgentRuntimeWire.OP_REWRITE_REPLY || isReplyRewrite(runId)
        stopRequestedRunIds.remove(runId)
        if (runId == currentRunId) {
            currentRunId = null
            currentRunJob = null
        }
        if (rewriting) {
            val conversationId = conversationIdForRun(runId)
            val existing = conversationsById[conversationId]
            if (conversationId != null && existing != null && result.contextSnapshotRef.isBlank()) {
                updateConversation(conversationId, RoleplayConversationReducer.applyRewrite(existing, runId, result))
            } else setConversationStreaming(runId, false)
            runMessageProjector.clearRun(runId)
            runConversationIds.remove(runId)
            refreshConversationSummaries()
            persistConversations(onSaved = if (acknowledgeRuntimeResult && result.contextSnapshotRef.isBlank()) {
                { AgentRuntimeClient(appContext, AndroidAgentLogger).ackResult(runId) }
            } else null)
            return
        }
        updateRunTrace(runId) { messages ->
            runMessageProjector.finishContextCompaction(runId,
                runMessageProjector.finalizeRun(runId, messages),
                if (result.ok) "上下文压缩完成" else result.error ?: "上下文压缩已停止")
        }
        if (result.contextSnapshotRef.isBlank()) {
            applyConversationHistoryResult(runId, result.transcript, result.contextSnapshot, !result.ok || result.contextSnapshot != null)
        }
        when {
            result.operation == AgentRuntimeWire.OP_COMPACT ||
                conversationsById[conversationIdForRun(runId)]?.isCompacting == true -> updateMessages(runId) { messages ->
                    AgentRunMessageProjector.mergeCompactionResultNotice(
                        runId = runId,
                        messages = messages,
                        ok = result.ok,
                        detail = if (result.ok) "上下文压缩完成"
                        else AgentErrorText.toChinese(result.error, "上下文压缩失败"),
                    )
                }
            else -> {
                val notice = when {
                    result.ok && result.content.isNotBlank() -> null
                    result.ok -> SystemNoticeCode.EmptyResult
                    result.error == LEGACY_STOPPED_ERROR || result.error == SYNTHETIC_STATUS_STOPPED ->
                        SystemNoticeCode.Stopped
                    else -> SystemNoticeCode.RuntimeFailed
                }
                updateMessages(runId) { messages ->
                    AgentRunMessageProjector.applyResult(
                        runId, messages, result.content, notice,
                        detail = result.error
                            .takeIf { notice == SystemNoticeCode.RuntimeFailed }
                            ?.let { raw -> AgentErrorText.toChinese(raw) },
                    )
                }
            }
        }
        setConversationStreaming(runId, false)
        conversationIdForRun(runId)?.let { id -> conversationsById[id]?.let {
            updateConversation(id, RoleplayConversationReducer.linkRun(it, runId))
        } }
        refreshTaskPlan(runId)
        runMessageProjector.clearRun(runId)
        runConversationIds.remove(runId)
        refreshConversationSummaries()
        persistConversations(
            onSaved = if (acknowledgeRuntimeResult && result.contextSnapshotRef.isBlank()) {
                {
                    AgentRuntimeClient(appContext, AndroidAgentLogger).ackResult(runId)
                }
            } else {
                null
            }
        )
        if (completedConversationId != null && result.contextSnapshotRef.isBlank()) {
            maybeGenerateConversationTitle(completedConversationId, result)
        }
        if (completedConversationId != null && currentRunId == null) {
            val finishedState = conversationsById[completedConversationId]
            if (finishedState != null && finishedState.queuedMessages.isNotEmpty()) {
                val stoppedByUser = explicitlyStoppedByUser ||
                    (!result.ok && (result.error == LEGACY_STOPPED_ERROR || result.error == SYNTHETIC_STATUS_STOPPED))
                val (afterPopState, nextQueued) = AgentMessageQueueReducer.pollNextToSendAfterRun(
                    state = finishedState,
                    stoppedByUser = stoppedByUser,
                )
                if (nextQueued != null) {
                    // Leave the original payload in place until dispatch admission consumes its ID.
                    dispatchQueuedMessage(completedConversationId, nextQueued)
                } else {
                    updateConversation(completedConversationId, afterPopState, updateTimestamp = false)
                }
            }
        }
    }

    /**
     * 首轮结束后用模型提炼一次会话标题。
     *
     * 只在「仍是最初那条自动标题」时替换：用户改过名、已经不是首轮、运行失败或用户关掉开关时
     * 一律跳过。生成纯属后台增强，失败静默保留原标题，不阻塞排队消息的派发。
     */
    private fun maybeGenerateConversationTitle(
        conversationId: String,
        result: AgentRuntimeWire.RunResult,
    ) {
        if (!result.ok || result.content.isBlank()) return
        if (!runCatching { Prefs.isEnabled(Prefs.Keys.AGENT_AUTO_CONVERSATION_TITLE) }.getOrDefault(false)) {
            return
        }
        val conversation = conversationsById[conversationId] ?: return
        if (conversation.isCompacting || conversation.isStreaming) return
        val userTurns = conversation.history.filter { it.role == "user" }
        if (userTurns.size != 1) return
        val firstUserContent = userTurns.first().content
        val autoTitle = firstUserContent.defaultConversationTitleFromMessage()
        val previousTitle = conversationTitles[conversationId]
        if (!previousTitle.isNullOrBlank() && previousTitle != autoTitle) return
        val modelId = conversation.modelId
        scope.launch {
            val generated = withContext(Dispatchers.IO) {
                ConversationTitleGenerator().generate(firstUserContent, result.content, modelId)
            } ?: return@launch
            // 生成期间用户可能已经手动改名或换了模型：只有状态没变才写回。
            if (conversationTitles[conversationId] != previousTitle) return@launch
            if (conversationsById[conversationId]?.modelId != modelId) return@launch
            renameConversation(conversationId, generated)
            persistConversations()
        }
    }

    private fun updateRunTrace(
        runId: String,
        transform: (List<AgentChatMessageUi>) -> List<AgentChatMessageUi>,
    ) {
        if (updateMessages(runId, transform = transform)) refreshConversationSummaries()
    }

    private fun insertSupplementMessage(
        runId: String,
        index: Int,
        text: String,
        persist: Boolean = true,
        messageId: String = "",
        conversationId: String? = null,
    ) {
        val target = conversationId ?: conversationIdForRun(runId) ?: return
        val state = conversationsById[target] ?: return
        val messages = AgentPendingResultRecovery.mergeSupplements(
            runId = runId,
            supplements = listOf(AgentUiHandoffPayload.Supplement(
                index = index, text = text, createdAt = System.currentTimeMillis(), messageId = messageId,
            )),
            messages = state.messages,
        )
        if (messages === state.messages) return
        updateConversation(target, state.copy(messages = messages))
        refreshConversationSummaries()
        if (persist) persistConversations()
    }

    private fun updateMessages(
        runId: String,
        updateTimestamp: Boolean = true,
        transform: (List<AgentChatMessageUi>) -> List<AgentChatMessageUi>,
    ): Boolean {
        val conversationId = conversationIdForRun(runId) ?: return false
        val state = conversationsById[conversationId] ?: return false
        val messages = transform(state.messages)
        // 投影对无可见变化的事件返回原列表；此时不推进会话时间戳，避免请求开始、轮次开始等事件改变排序。
        if (messages === state.messages) return false
        updateConversation(
            conversationId = conversationId,
            state = state.copy(messages = messages),
            updateTimestamp = updateTimestamp,
        )
        return true
    }

    private fun applyConversationHistoryResult(
        runId: String,
        additions: List<AgentModelClient.ConversationMessage>,
        snapshot: AgentContextSnapshot? = null,
        retainPendingSupplements: Boolean = snapshot != null,
    ) {
        val conversationId = conversationIdForRun(runId) ?: return
        val state = conversationsById[conversationId] ?: return
        val outcome = AgentRuntimeHistoryReducer.apply(state, runId, additions, snapshot, retainPendingSupplements)
        if (!outcome.alreadyApplied) updateConversation(conversationId, outcome.state)
    }

    private fun updateCurrentConversation(
        state: AgentChatHomeUiState,
        updateTimestamp: Boolean = true,
    ) {
        val conversationId = selectedConversationId
        if (conversationId == null) {
            imageSubmissions[null]?.let { submission ->
                if (!sameImageSubmissionState(submission.state, state)) cancelImageSubmission(null)
            }
            homeState = state
        } else {
            updateConversation(conversationId, state, updateTimestamp = updateTimestamp)
        }
    }

    private fun moveCurrentDraftToNewConversation() {
        val draft = homeState
        selectedConversationId = null
        homeState = emptyChatState(defaultThinkingEnabled).copy(
            input = draft.input,
            thinkingEnabled = draft.reasoningEffort.enablesReasoning,
            reasoningEffort = draft.reasoningEffort,
            availableReasoningEfforts = currentReasoningCapabilities?.selectableEfforts.orEmpty(),
            pendingImages = draft.pendingImages,
            pendingFileReferences = draft.pendingFileReferences,
            modelId = draft.modelId,
        )
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,selectedConversationId = null)
    }

    private fun updateConversation(
        conversationId: String,
        state: AgentChatHomeUiState,
        updateTimestamp: Boolean = true,
    ) {
        // 占位会话的消息与上下文不在内存里：真有数据写进来时只接住草稿类瞬时字段，
        // 数据字段沿用占位并从库里补载，避免把空列表当新状态覆盖库内历史（#006）。
        val existing = conversationsById[conversationId]
        imageSubmissions[conversationId]?.let { submission ->
            if (!sameImageSubmissionState(submission.state, state)) cancelImageSubmission(conversationId)
        }
        val safeState = if (existing != null && conversationId in partiallyLoadedConversationIds && state.messages.isNotEmpty()) {
            ensureConversationLoaded(conversationId)
            existing.copy(
                input = state.input,
                inputResetToken = state.inputResetToken,
                isCompacting = state.isCompacting,
                availableReasoningEfforts = state.availableReasoningEfforts,
                pendingImages = state.pendingImages,
                pendingFileReferences = state.pendingFileReferences,
                queuedMessages = state.queuedMessages,
                messageEdit = state.messageEdit,
                commandConfirm = state.commandConfirm,
                quickAction = state.quickAction,
            )
        } else {
            state
        }
        conversationsById = conversationsById + (conversationId to safeState)
        // 草稿落盘：常规输入同步；恢复批次会合并当前草稿并在提交后统一持久化。
        if (!checkpointRestoreInProgress && existing?.input != safeState.input) {
            ChatDraftStore.save(appContext, conversationId, safeState.input)
        }
        if (updateTimestamp) {
            conversationUpdatedAt = conversationUpdatedAt + (conversationId to System.currentTimeMillis())
        }
        if (conversationId == selectedConversationId) {
            homeState = safeState
        }
    }

    private fun setConversationStreaming(runId: String, isStreaming: Boolean) {
        if (!isStreaming) RunControl.clearRun(runId, "ui.finished")
        val conversationId = conversationIdForRun(runId) ?: return
        val state = conversationsById[conversationId] ?: return
        updateConversation(conversationId, state.copy(isStreaming = isStreaming, isCompacting = state.isCompacting && isStreaming))
    }

    private fun conversationIdForRun(runId: String): String? = runConversationIds[runId]

    private fun conversationStateForRun(runId: String): AgentChatHomeUiState {
        val conversationId = conversationIdForRun(runId) ?: return emptyChatState(defaultThinkingEnabled)
        return conversationsById[conversationId] ?: emptyChatState(defaultThinkingEnabled)
    }

    private fun refreshConversationSummaries() {
        if (checkpointRestoreInProgress) {
            checkpointRestoreSummariesDirty = true
            return
        }
        // 展示环境标识：跨过零点时「今天 / 昨天」的措辞要重算；用户切换 12/24 小时制或
        // 系统语言时，已缓存的时间标签也必须失效，否则会一直显示旧格式。
        val dayKey = java.time.LocalDate.now().toString()
        // 24 小时制与语言只在系统设置变化时才会变，整轮刷新只取一次，不按会话重复读配置。
        val use24HourClock = DateFormat.is24HourFormat(appContext)
        val locale = appContext.resources.configuration.locales[0]
        val labelStateKey = "$dayKey|$use24HourClock|$locale"
        val summaries = conversationsById.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, AgentChatHomeUiState>> { conversationPinned[it.key] == true }
                    .thenByDescending { conversationUpdatedAt[it.key] ?: 0L },
            )
            .map { (id, state) ->
                val lastMessage = state.messages.lastOrNull()
                val updatedAt = conversationUpdatedAt[id] ?: 0L
                ConversationSummaryUi(
                    id = id,
                    title = conversationTitles[id].orEmpty().ifBlank {
                        appContext.getString(R.string.conversation_unnamed)
                    },
                    preview = summaryProjection.preview(id, lastMessage) {
                        when (lastMessage) {
                            is UserMessageUi -> AgentFileReferencePromptCodec
                                .parse(lastMessage.content)
                                .let { parsed ->
                                    AgentFileReferencePolicy.titleSource(
                                        request = parsed.request,
                                        references = parsed.references,
                                    )
                                }
                            is AgentMessageUi -> lastMessage.content.ifBlank {
                                appContext.getString(R.string.conversation_preview_reasoning)
                            }
                            is SystemNoticeMessageUi -> noticeText(lastMessage.code)
                            is ThinkingMessageUi -> appContext.getString(R.string.conversation_preview_reasoning)
                            is ToolActivityMessageUi -> appContext.getString(
                                R.string.conversation_preview_tool_call,
                                lastMessage.toolName,
                            )
                            else -> conversationPreviews[id]
                                ?: appContext.getString(R.string.conversation_preview_empty)
                        }.take(MAX_PREVIEW_CHARS)
                    },
                    timeLabel = summaryProjection.timeLabel(
                        conversationId = id,
                        updatedAt = updatedAt,
                        isStreaming = state.isStreaming,
                        stateKey = labelStateKey,
                    ) {
                        if (state.isStreaming) {
                            appContext.getString(R.string.time_now)
                        } else if (updatedAt > 0L) {
                            ConversationTimeLabels.label(
                                timestampMillis = updatedAt,
                                locale = locale,
                                use24HourClock = use24HourClock,
                                yesterdayLabel = appContext.getString(R.string.time_yesterday),
                                recentLabel = appContext.getString(R.string.time_recent),
                            )
                        } else {
                            appContext.getString(R.string.time_recent)
                        }
                    },
                    updatedAtMillis = updatedAt,
                    mode = ConversationModeUi.Chat,
                    messageCount = state.messages.size,
                    characterName = state.roleplay?.characterName,
                    characterAvatarPath = state.roleplay?.avatarPath,
                    isPinned = conversationPinned[id] == true,
                    isArchived = conversationArchived[id] == true,
                    categoryId = conversationCategoryIds[id],
                    categoryName = conversationCategoryIds[id]?.let { cid -> conversationCategories.firstOrNull { it.id == cid }?.name },
                    projectId = conversationProjectIds[id],
                    projectName = conversationProjectIds[id]?.let { pid -> conversationProjects.firstOrNull { it.id == pid }?.name },
                    isActiveRun = state.isStreaming,
                )
            }
        // 已删除的会话不能留在投影缓存里，否则缓存会随使用时间无限增长。
        // 只在会话集合变化时整理：刷新本身在流式期间约每 80ms 一次，
        // 用键集合哈希签名判断，既不额外分配集合，也能捕捉「删一个又建一个」的数量不变情形。
        val keySignature = conversationsById.keys.hashCode()
        if (summaryProjectionKeySignature != keySignature) {
            summaryProjectionKeySignature = keySignature
            summaryProjection.retainOnly(conversationsById.keys)
        }
        val query = conversationPaneState.searchQuery.trim()
        val projectFilter = selectedProjectFilter.takeIf { id -> conversationProjects.any { it.id == id } }
        val visible = if (projectFilter == null) {
            summaries
        } else {
            summaries.filter { conversationProjectIds[it.id] == projectFilter }
        }
        conversationPaneState = conversationPaneState.copy(
            recentOpenedIds = recentOpenedIds,
            selectedConversationId = selectedConversationId,
            categories = conversationCategories.sortedWith(compareBy({ it.sortOrder }, { it.createdAt })).map { it.id to it.name },
            projects = conversationProjects.map { it.id to it.name },
            selectedProjectId = projectFilter,
            conversations = if (query.isBlank()) {
                visible
            } else {
                contentMatchCache.keys.retainAll(conversationsById.keys)
                visible.filter { summary ->
                    summary.title.contains(query, ignoreCase = true) ||
                        summary.preview.contains(query, ignoreCase = true) ||
                        conversationContentMatches(summary.id, query) ||
                        summary.id in dbSearchMatchIds
                }
            },
        )
    }

    // 内容匹配按（查询词, 会话状态引用）缓存：刷新摘要时未变化的会话不重复全文扫描。
    private val contentMatchCache = mutableMapOf<String, ContentMatchCacheEntry>()

    // ETA07/P2：未载入会话的库内全文命中（conversation id 集合），随搜索词异步刷新。
    private var dbSearchMatchIds by mutableStateOf<Set<String>>(emptySet())
    private var dbSearchJob: Job? = null

    private fun conversationContentMatches(conversationId: String, query: String): Boolean {
        val state = conversationsById[conversationId] ?: return false
        val cached = contentMatchCache[conversationId]
        if (cached != null && cached.query == query && cached.state === state) {
            return cached.matches
        }
        val matches = state.contentMatches(query) { code -> noticeText(code) }
        contentMatchCache[conversationId] = ContentMatchCacheEntry(query, state, matches)
        return matches
    }

    /**
     * #006：启动只把选中会话读进内存，其余会话只放元数据。
     * 用户切过来时在这里按需补载；失败保留占位状态，不阻塞其它操作。
     */
    private fun ensureConversationLoaded(conversationId: String) {
        if (conversationId !in partiallyLoadedConversationIds) return
        if (conversationLoadJobs[conversationId]?.isActive == true) return
        val placeholderInput = conversationsById[conversationId]?.input.orEmpty()
        val expectedPersistence = conversationPersistence
        val job = scope.launch {
            try {
                val loaded = runCatching {
                    AgentConversationStore.loadConversationWithStatus(appContext, conversationId)
                }.getOrNull()
                if (loaded != null) {
                    withContext(Dispatchers.Main.immediate) {
                        applyLoadedConversation(conversationId, loaded.state, placeholderInput, loaded.requiresRewrite, expectedPersistence)
                    }
                }
            } finally {
                withContext(Dispatchers.Main.immediate) { conversationLoadJobs.remove(conversationId) }
            }
        }
        conversationLoadJobs[conversationId] = job
    }

    /** suspend 版本：运行时恢复要在写入前确认目标会话已完整加载。 */
    private suspend fun awaitConversationLoaded(conversationId: String) {
        if (conversationId !in partiallyLoadedConversationIds) return
        val placeholderInput = conversationsById[conversationId]?.input.orEmpty()
        val expectedPersistence = conversationPersistence
        val loaded = runCatching {
            AgentConversationStore.loadConversationWithStatus(appContext, conversationId)
        }.getOrNull() ?: return
        withContext(Dispatchers.Main.immediate) {
            applyLoadedConversation(conversationId, loaded.state, placeholderInput, loaded.requiresRewrite, expectedPersistence)
        }
    }

    private fun applyLoadedConversation(
        conversationId: String,
        loaded: AgentChatHomeUiState,
        placeholderInput: String,
        requiresRewrite: Boolean,
        expectedPersistence: AgentConversationPersistence,
    ) {
        if (conversationPersistence !== expectedPersistence ||
            conversationId !in partiallyLoadedConversationIds || conversationId !in conversationsById) return
        pageLoadJobs.remove(conversationId)?.cancel()
        messageWindows.remove(conversationId)
        partiallyLoadedConversationIds -= conversationId
        val placeholder = conversationsById[conversationId]
        // 只有 messages / journal / history 是库里的真值；草稿、待发送图片、排队消息、
        // 编辑态这些都在内存里，补载必须原样留住，否则切会话会丢一次输入。
        val base = if (selectedConversationId == conversationId) homeState else placeholder
        val merged = if (base == null) {
            loaded
        } else {
            loaded.copy(
                input = if (base.quickAction != null) base.input else base.input.ifBlank { placeholderInput },
                isStreaming = base.isStreaming,
                isCompacting = base.isCompacting,
                thinkingEnabled = base.thinkingEnabled,
                reasoningEffort = base.reasoningEffort,
                availableReasoningEfforts = base.availableReasoningEfforts,
                pendingImages = base.pendingImages,
                pendingFileReferences = base.pendingFileReferences,
                queuedMessages = base.queuedMessages,
                inputSyncVersion = base.inputSyncVersion,
                messageEdit = base.messageEdit,
                searchJump = base.searchJump,
                resumableRun = base.resumableRun,
                commandConfirm = base.commandConfirm,
                quickAction = base.quickAction,
                inputResetToken = base.inputResetToken,
                pendingMessageRefs = base.pendingMessageRefs,
                samplingOverride = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadSessionSampling(conversationId),
                compareModelIds = io.github.mangi.eta.agent.prompt.PromptPresetRepository.loadCompareModels(conversationId),
                fanoutColumns = base.fanoutColumns,
                isFanoutRunning = base.isFanoutRunning,
            )
        }
        conversationsById = conversationsById + (conversationId to merged)
        conversationPersistence.markLoaded(
            conversationId,
            merged,
            conversationTitles[conversationId].orEmpty(),
            conversationUpdatedAt[conversationId] ?: 0L,
            requiresRewrite = requiresRewrite,
        )
        if (selectedConversationId == conversationId) {
            homeState = merged.copy(inputResetToken = homeState.inputResetToken)
            refreshConversationModel()
        }
        refreshConversationSummaries()
    }

    /** 会话被删：解除占位保护，保存时才会真正删掉这一行。 */
    private fun forgetLoadedConversation(conversationId: String) {
        partiallyLoadedConversationIds -= conversationId
        conversationLoadJobs.remove(conversationId)?.cancel()
        conversationPersistence.markDropped(conversationId)
    }

    private fun persistConversations(onSaved: (() -> Unit)? = null): Deferred<Boolean> {
        val selected = selectedConversationId
        val conversations = conversationsById
        val titles = conversationTitles
        val timestamps = conversationUpdatedAt
        // Capture ownership with content, before the queued IO save can observe a later hydration.
        val partialIds = partiallyLoadedConversationIds.toSet()
        val categoryIds = conversationCategoryIds.toMap()
        return synchronized(persistenceLock) {
            // 未保存会阻止结果回执和 write-ahead 运行，由导入后的重载或失败后的补写收尾。
            if (persistencePaused) return CompletableDeferred(false)
            val previous = persistenceJob
            val persistence = conversationPersistence
            val prepared = persistence.prepare(AgentConversationStore.Snapshot(
                selectedConversationId = selected,
                conversationsById = conversations,
                titles = titles,
                updatedAt = timestamps,
                partiallyLoadedConversationIds = partialIds,
            ))
            scope.async(Dispatchers.IO) {
                try {
                    previous?.join()
                    // #002：归属跟着会话行落库；内容、占位及补载版本都来自同一次捕获。
                    persistence.save(appContext, prepared, categoryIds)
                    onSaved?.invoke()
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    AndroidAgentLogger.error(
                        "Agent conversation persistence failed: type=${throwable.safeLogType()}"
                    )
                    false
                }
            }.also { persistenceJob = it }
        }
    }

    private companion object {
        const val MAX_PINNED_CONVERSATIONS = 3
        const val MAX_PREVIEW_CHARS = 48
        const val LEGACY_STOPPED_ERROR = "已停止"
        const val SYNTHETIC_STATUS_STOPPED = "eta_status:stopped"
        // 数据状态以较粗粒度发布，文字显现由独立的帧时钟连续推进。
        const val STREAM_UI_UPDATE_INTERVAL_MS = 80L

        fun emptyChatState(thinkingEnabled: Boolean): AgentChatHomeUiState =
            AgentChatHomeUiState(
                messages = emptyList(),
                history = emptyList(),
                journal = emptyList(),
                input = "",
                isStreaming = false,
                thinkingEnabled = thinkingEnabled,
            )

        fun newConversationId(): String = "conv-${UUID.randomUUID()}"
    }
}
