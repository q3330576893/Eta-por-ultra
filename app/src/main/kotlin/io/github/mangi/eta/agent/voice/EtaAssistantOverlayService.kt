package io.github.mangi.eta.agent.voice

import io.github.mangi.eta.data.model.TtsProvider
import io.github.mangi.eta.data.model.SpeechSettings
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.voice.openSpeechSettings
import io.github.mangi.eta.ui.voice.SpeechPlaybackErrors
import io.github.mangi.eta.ui.voice.LocalSpeechPlayback
import io.github.mangi.eta.ui.voice.LocalSpeechPlaybackEnabled
import io.github.mangi.eta.ui.voice.LocalSpeechPlaybackProgress
import android.os.PowerManager
import android.Manifest
import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.overlay.AgentOverlayVisibilityPolicy
import io.github.mangi.eta.agent.overlay.EphemeralUiOwner
import io.github.mangi.eta.agent.overlay.UiPresenceArbiter
import io.github.mangi.eta.agent.runtime.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentSupplementStatus
import io.github.mangi.eta.agent.quickactions.DailyCommandResult
import io.github.mangi.eta.agent.quickactions.DailyIntent
import io.github.mangi.eta.agent.quickactions.QuickActionsExecutor
import io.github.mangi.eta.agent.quickactions.DailyIntentRouter
import io.github.mangi.eta.agent.quickactions.WeatherCity
import io.github.mangi.eta.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.eta.agent.runtime.AgentRuntimeClient
import io.github.mangi.eta.agent.runtime.AgentRuntimeWire
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.MainActivity
import io.github.mangi.eta.ui.app.AgentAppTheme
import io.github.mangi.eta.ui.app.AgentRunEventCoalescer
import io.github.mangi.eta.ui.app.AgentRunMessageProjector
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.UserMessageUi
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled

/**
 * Eta 数字助理的用户界面窗口。
 *
 * 系统助理会话采集唤起前的屏幕上下文；底部 TYPE_APPLICATION_OVERLAY 只包裹胶囊和展开结果。
 * 窗口外部的桌面保持可见，输入法沿用相同窗口生命周期。
 */
internal class EtaAssistantOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancellationExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "EtaAssistantRuntimeCancel")
    }
    private val runtimeClient = AgentRuntimeClient(this, AndroidAgentLogger)
    // Transport boundaries are replaceable in service lifecycle tests; ownership stays in this service.
    internal var startRuntimeRun: (AgentRuntimeWire.RunRequest, (AgentEvent) -> Unit) -> AgentRuntimeWire.RunResult =
        { request, onEvent -> runtimeClient.run(request, cancelOnInterrupt = false, onEvent = onEvent) }
    internal var attachRuntimeRun: (String, ((List<AgentEvent>) -> Unit)?, (AgentEvent) -> Unit) -> AgentRuntimeClient.AttachOutcome =
        runtimeClient::attachRun
    internal var cancelRuntimeRun: (String) -> Unit = runtimeClient::cancelRun
    internal var resultConsumer = EtaOverlayResultConsumer(
        resolve = { runId, owner ->
            runInterruptible(Dispatchers.IO) { runtimeClient.resolveCompletedResult(runId, owner) }
        },
        acknowledge = { runId -> runInterruptible(Dispatchers.IO) { runtimeClient.ackResult(runId) } },
    )
    private val runMessageProjector = AgentRunMessageProjector()
    private val eventCoalescer = AgentRunEventCoalescer()
    private var deltaFlushJob: Job? = null
    private var speechLevel by mutableFloatStateOf(0f)
    private var speechState by mutableStateOf(EtaSpeechState())
    private var speechSettings by mutableStateOf<SpeechSettings?>(null)
    private var speechHeld = false
    private val speechForeground by lazy { AssistantSpeechForeground(this) }
    private val playback: SpeechPlaybackController by lazy {
        SpeechPlaybackController(this, scope,
            beforePlayback = { duplex.setAssistantSpeaking(true); speechForeground.playback() },
            afterPlayback = { duplex.setAssistantSpeaking(false); speechForeground.stopPlayback() },
        )
    }
    private val speechInput by lazy {
        SpeechInputController(
            context = this,
            scope = scope,
            automaticEndpoint = true,
            // Controller calls this only when Eta itself captures audio (offline/cloud).
            beforeCapture = speechForeground::recording,
            afterCapture = speechForeground::stopRecording,
            onResult = { text ->
                speechState = EtaSpeechState()
                submitPromptInternal(text, fromSpeech = true)
            },
        )
    }
    private var continuousActive by mutableStateOf(false)
    private var continuousPaused = false
    private var duplexState by mutableStateOf(DuplexVoiceState())
    private val duplex: DuplexVoiceSession by lazy {
        DuplexVoiceSession(this, scope, DuplexVoiceCallbacks(
            beforeCapture = speechForeground::recording,
            afterCapture = speechForeground::stopRecording,
            onPartial = { partial -> if (continuousActive) inputText = partial },
            onBargeIn = {
                if (continuousActive) {
                    playback.stop()
                    interruptRunForVoice()
                }
            },
            onFinal = { text ->
                if (continuousActive && !continuousPaused && windowView != null) {
                    if (activeRunId != null || quickJob?.isActive == true) interruptRunForVoice()
                    submitPromptInternal(text, fromSpeech = true)
                }
            },
            onState = { state ->
                duplexState = state
                if (continuousActive) {
                    speechLevel = state.level
                    speechState = EtaSpeechState(
                        phase = when (state.phase) {
                            DuplexVoicePhase.STARTING -> EtaSpeechPhase.STARTING
                            DuplexVoicePhase.LISTENING -> EtaSpeechPhase.LISTENING
                            else -> EtaSpeechPhase.IDLE
                        },
                        message = state.message,
                        feedbackIsError = state.phase == DuplexVoicePhase.ERROR,
                        engineLabel = "Vosk · 持续离线语音",
                    )
                    if (state.phase == DuplexVoicePhase.ERROR || state.phase == DuplexVoicePhase.STOPPED) continuousActive = false
                }
            },
        ))
    }
    private var conversationKey = "eta_assistant_${UUID.randomUUID()}"
    private var conversationHistory = emptyList<AgentModelClient.ConversationMessage>()
    private val runOwnership = EtaOverlayRunOwnership()
    private val entryPreferences by lazy { getSharedPreferences("eta_assistant_entry", Context.MODE_PRIVATE) }
    // ETA-05：窗口表面与 run 归属分开。「隐藏」只动表面，「停止」才结束 run。
    private var voiceOverlayState = VoiceOverlayState()
    private val backgroundNotice by lazy { VoiceOverlayBackgroundNotice(this) }

    private var windowManager: WindowManager? = null
    private var windowView: ComposeView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var touchRegion: AssistantTouchableRegion? = null
    private var touchBounds = android.graphics.Rect()
    private var detachingWindowView: View? = null
    private val windowDetachCallbacks = mutableListOf<(Boolean) -> Unit>()
    private var backInvokedDispatcher: OnBackInvokedDispatcher? = null
    private var backInvokedCallback: OnBackInvokedCallback? = null
    private var runJob: Job? = null
    private var observerGeneration = 0L
    private var observerCanDetach = false
    private var dismissalJob: Job? = null
    private var activeRunOwnerPayload: String? = null
    private var committedRunResult: AgentRuntimeWire.RunResult? = null
    private var activeRunId: String?
        get() = runOwnership.runId
        set(value) {
            if (value != runOwnership.runId) {
                activeRunOwnerPayload = null
                committedRunResult = null
            }
            runOwnership.bind(value)
        }
    private var entryGeneration = 0L
    private var presentedEntryGeneration = -1L
    /** 顶部视觉位 token：每次 present 换新实例，迟到的 detach 不会清掉新窗口的占用。 */
    private var floatingCapsuleToken: Any? = null
    private var entryInputPending = false
    private var entryEntranceComplete by mutableStateOf(false)
    private var entryContentReady = false
    private var entryScreenContext by mutableStateOf<EtaAssistantScreenContext?>(null)
    private var contextSummary by mutableStateOf<String?>(null)
    private var contextImage by mutableStateOf<AgentModelClient.ModelImage?>(null)
    private var contextRefreshJob: Job? = null
    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) cancelSpeech()
        }
    }
    private var hiddenForForegroundOperation = false
    private var handoffInProgress by mutableStateOf(false)
    private var handoffExitRequested by mutableStateOf(false)
    private var inputText by mutableStateOf("")
    private var inputFocusRequestKey by mutableIntStateOf(-1)
    private var uiState by mutableStateOf(EtaVoiceUiState())
    // 默认不截屏：语音聊天不需要每次把当前屏幕图片送模型，避免隐私外泄与 token 浪费。
    // 需要看屏幕时在胶囊里手动打开（开关仍保留）。
    private var useScreenContext by mutableStateOf(false)
    private var lastSubmittedPrompt: String? = null
    private var quickResult by mutableStateOf<DailyCommandResult?>(null)
    private var quickRequest by mutableStateOf<DailyIntent?>(null)
    private var quickJob: Job? = null
    private var quickGeneration = 0L
    private var quickFromSpeech = false
    private var quickSelectedCity: WeatherCity? = null

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        activeService = this
        restorePresentation()
        registerReceiver(screenOffReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        scope.launch(Dispatchers.Main.immediate) {
            SpeechSettingsRepository.settingsFlow().collect { settings ->
                val wasEnabled = speechSettings?.recognitionEnabled == true
                val wasContinuous = speechSettings?.continuousConversation == true
                speechSettings = settings
                if (wasContinuous && !settings.continuousConversation) stopContinuousVoice()
                if (wasEnabled && !settings.recognitionEnabled) {
                    cancelSpeech()
                    if (windowView != null && activeRunId == null) entryInputPending = true
                }
                presentEntryInput()
            }
        }
        scope.launch(Dispatchers.Main.immediate) {
            speechInput.state.collect { state ->
                if (continuousActive) return@collect
                speechLevel = state.level
                if (state.preview.isNotBlank()) inputText = state.preview
                speechState = EtaSpeechState(
                    phase = state.phase,
                    // 连接、聆听、识别中的阶段播报由语音条目与波形承担，反馈条只保留
                    // 错误和空闲态的模型下载消息，避免与语音界面重复叙事。
                    message = state.error ?: state.progress.takeIf { it.isNotBlank() && state.phase == EtaSpeechPhase.IDLE },
                    downloadAvailable = state.downloadAvailable,
                    configureAvailable = state.error != null && !state.downloadAvailable,
                    feedbackIsError = state.error != null,
                    holdToTalk = speechHeld && state.active,
                    engineLabel = state.engineLabel,
                )
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // PendingIntents are tied to their original target, never to whichever run is current later.
        val noticeTarget = intent?.getStringExtra(EXTRA_NOTICE_TARGET)
        if (noticeTarget != null && noticeTarget != backgroundNoticeTarget()) {
            if (activeRunId == null && quickJob?.isActive != true && windowView == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            AssistantSpeechForeground.ACTION_STOP -> { cancelSpeech(); playback.stop() }
            ACTION_SHOW -> {
                if (intent.getBooleanExtra(EXTRA_REFRESH_CONTEXT, false) && windowView != null && useScreenContext) {
                    windowView?.alpha = 1f
                    entryScreenContext = EtaAssistantScreenContexts.find(intent.getStringExtra(EXTRA_SCREEN_CONTEXT_ID))
                    contextSummary = null
                    scope.launch(Dispatchers.Main.immediate) { updateContextSummary() }
                } else showEntry(intent.getStringExtra(EXTRA_SCREEN_CONTEXT_ID))
            }
            ACTION_HANDOFF_READY -> finishHandoff()
            // ETA-05：通知里的「停止」走与窗口「停止」完全相同的语义，重复投递不会再取消一次。
            ACTION_STOP -> {
                dispatchVoiceOverlayAction(VoiceOverlayAction.STOP)
                if (activeRunId == null && quickJob?.isActive != true && windowView == null &&
                    dismissalJob?.isActive != true) {
                    stopSelf()
                }
            }
            else -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        entryGeneration++
        // Runtime survives this observer. Keep a run-bound route to its progress/result after destroy.
        // Process-local quick actions have no Runtime identity and are cancelled below, without retry.
        if (activeRunId != null) backgroundNotice.show(activeRunId) else backgroundNotice.clear()
        contextRefreshJob?.cancel()
        EtaAssistantScreenContexts.setEnabled(false)
        EtaVoiceInteractionService.blockAutomaticContext()
        runCatching { unregisterReceiver(screenOffReceiver) }
        EtaAssistantScreenContexts.release(entryScreenContext?.id)
        entryScreenContext = null
        rememberPresentation()
        // Runtime owns the run. Cancel only this observer; run(..., cancelOnInterrupt=false)
        // and attachRun both detach without sending a stop request.
        runOwnership.detach(
            detachObserver = ::detachRunObserver,
            releaseSurface = { cancelQuickAction(); removeWindow() },
        )
        scope.cancel()
        cancellationExecutor.shutdown()
        floatingCapsuleToken?.let { token ->
            UiPresenceArbiter.release(EphemeralUiOwner.FLOATING_CAPSULE, token)
        }
        floatingCapsuleToken = null
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun showEntry(screenContextId: String?) {
        if (!Settings.canDrawOverlays(this)) {
            EtaAssistantScreenContexts.release(screenContextId)
            AndroidAgentLogger.warnThrottled("eta_assistant_overlay_permission_missing") {
                "Eta assistant overlay permission is missing"
            }
            stopSelf()
            return
        }
        runOwnership.show()
        backgroundNotice.clear()
        dismissalJob?.cancel()
        dismissalJob = null
        if (activeRunId != null || uiState.messages.isNotEmpty() || quickJob?.isActive == true || quickResult != null) {
            EtaAssistantScreenContexts.release(screenContextId)
            hiddenForForegroundOperation = false
            handoffInProgress = false
            handoffExitRequested = false
            presentedEntryGeneration = -1L
            entryInputPending = activeRunId == null && quickJob?.isActive != true
            entryEntranceComplete = false
            entryContentReady = false
            presentEntry(++entryGeneration)
            // ETA-05：回来时按同一个 runId 接回（REOPEN 会给出 RestoreRun），并收起后台提示。
            val reveal = voiceOverlayState.reduce(VoiceOverlayAction.REOPEN, activeRunId)
            voiceOverlayState = reveal.state
            reveal.effects.forEach(::executeVoiceOverlayEffect)
            if (activeRunId != null && runJob?.isActive != true) reattachRun(checkNotNull(activeRunId))
            return
        }
        val reveal = voiceOverlayState.reduce(VoiceOverlayAction.REOPEN, activeRunId)
        voiceOverlayState = reveal.state
        reveal.effects.forEach(::executeVoiceOverlayEffect)
        useScreenContext = false
        EtaAssistantScreenContexts.setEnabled(false)
        contextRefreshJob?.cancel()
        cancelCurrentRun()
        cancelQuickAction()
        if (entryScreenContext?.id != screenContextId) {
            EtaAssistantScreenContexts.release(entryScreenContext?.id)
            entryScreenContext = EtaAssistantScreenContexts.find(screenContextId)
        }
        removeWindow()
        val generation = ++entryGeneration
        continuousPaused = false
        presentedEntryGeneration = -1L
        entryInputPending = true
        entryEntranceComplete = false
        entryContentReady = false
        inputFocusRequestKey = -1
        inputText = ""
        uiState = EtaVoiceUiState()
        contextImage = null
        contextSummary = null
        quickResult = null
        quickRequest = null
        lastSubmittedPrompt = null
        hiddenForForegroundOperation = false
        handoffInProgress = false
        handoffExitRequested = false
        presentEntry(generation)
        scope.launch(Dispatchers.Main.immediate) { updateContextSummary() }
    }

    private fun presentEntry(generation: Long) {
        if (generation != entryGeneration || presentedEntryGeneration == generation) return
        presentedEntryGeneration = generation
        showWindow()
        if (windowView == null) {
            stopSelf()
            return
        }
        // 悬浮窗真正挂上之后才占用顶部视觉位；每次 present 换新 token，
        // 旧窗口迟到的 detach 回调不会误清新窗口的占用。
        floatingCapsuleToken = Any().also { token ->
            UiPresenceArbiter.acquire(EphemeralUiOwner.FLOATING_CAPSULE, token)
        }
        presentEntryInput()
    }

    private fun presentEntryInput() {
        if (!entryInputPending || windowView == null || activeRunId != null) return
        val settings = speechSettings ?: return
        val canRecord = settings.recognitionEnabled &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        // 文字模式先完成唤醒光效和输入栏显现，最后才交接焦点并请求键盘。
        if (!canRecord && (!entryEntranceComplete || !entryContentReady)) return
        entryInputPending = false
        if (canRecord) {
            startSpeech()
        } else {
            if (settings.recognitionEnabled) {
                speechState = EtaSpeechState(errorRes = R.string.voice_audio_permission)
            }
            showKeyboard()
        }
    }

    private fun startSpeech(holdToTalk: Boolean = false) {
        if (speechSettings?.recognitionEnabled != true) return
        if (activeRunId != null && !continuousActive) return
        entryInputPending = false
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // Invocation stays over the user's current app. Permission help is an explicit action.
            speechState = EtaSpeechState(errorRes = R.string.voice_audio_permission, configureAvailable = true)
            return
        }
        continuousPaused = false
        if (!holdToTalk && speechSettings?.continuousConversation == true) {
            speechInput.cancel()
            inputFocusRequestKey = -1
            updateSoftInput(visible = false)
            windowView?.let { view ->
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
                view.clearFocus()
            }
            if (!continuousActive) {
                continuousActive = true
                duplex.start(checkNotNull(speechSettings))
                duplex.setAssistantBusy(activeRunId != null || quickJob?.isActive == true)
                duplex.setAssistantSpeaking(playback.state.value.messageId != null)
            } else duplex.finishTurn()
            return
        }
        stopContinuousVoice()
        playback.stop()
        inputFocusRequestKey = -1
        inputText = ""
        updateSoftInput(visible = false)
        windowView?.let { view ->
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(view.windowToken, 0)
            view.clearFocus()
        }
        speechLevel = 0f
        speechHeld = holdToTalk
        speechState = EtaSpeechState(phase = EtaSpeechPhase.STARTING, holdToTalk = holdToTalk)
        speechInput.start(holdToTalk = holdToTalk)
    }

    private fun stopContinuousVoice() {
        continuousActive = false
        duplex.stop()
    }

    private fun finishSpeechTurn() {
        if (continuousActive) duplex.finishTurn() else speechInput.finish()
    }

    private fun cancelSpeech() {
        continuousPaused = true
        stopContinuousVoice()
        speechInput.cancel()
        speechHeld = false
        speechState = EtaSpeechState()
    }

    /** Cancels a reply for an incoming voice turn without closing its independent microphone. */
    private fun interruptRunForVoice() {
        cancelQuickAction()
        val runId = activeRunId
        if (runId != null) {
            flushPendingDelta(runId)
            uiState = uiState.copy(messages = finishRunMessages(runId,
                AgentRuntimeWire.RunResult(runId, false, "", LEGACY_STOPPED_ERROR)),
                phase = EtaVoicePhase.READY, status = EtaVoiceStatus.Stopped)
            activeRunId = null
            requestRuntimeCancellation(runId)
            runJob?.cancel()
            runJob = null
        }
        playback.stop()
        duplex.setAssistantBusy(false)
    }

    private fun switchToKeyboard() {
        cancelSpeech()
        showKeyboard()
    }

    private fun setContinuousConversation(enabled: Boolean) {
        scope.launch(Dispatchers.Main.immediate) {
            val settings = SpeechSettingsRepository.settings()
            val updated = settings.copy(continuousConversation = enabled)
            SpeechSettingsRepository.save(updated)
            speechSettings = updated
            if (enabled) { continuousPaused = false; startSpeech() } else cancelSpeech()
        }
    }

    private suspend fun updateContextSummary() {
        val capture = entryScreenContext ?: return
        // 用户关闭屏幕上下文时不截图，也不显示预览：只保留“未启用”的说明。
        if (!useScreenContext) {
            contextImage = null
            contextSummary = getString(R.string.capsule_context_disabled)
            return
        }
        val snapshot = capture.snapshot(includeContext = useScreenContext)
        if (!useScreenContext || entryScreenContext !== capture) return
        contextImage = snapshot.image
        contextSummary = getString(if (snapshot.image != null) R.string.capsule_context_image_available else R.string.capsule_context_image_missing)
    }

    private fun refreshScreenContext() {
        // 未启用屏幕上下文时不截屏：刷新只会消耗系统截图权限与电量。
        if (!useScreenContext) {
            contextImage = null
            contextSummary = getString(R.string.capsule_context_disabled)
            return
        }
        contextRefreshJob?.cancel()
        contextSummary = getString(R.string.capsule_context_refreshing)
        val previousId = entryScreenContext?.id
        // Hide only the composition's pixels for the system snapshot; the owning app/task is untouched.
        windowView?.alpha = 0f
        if (!EtaVoiceInteractionService.refreshContext(this)) {
            windowView?.alpha = 1f
            contextSummary = getString(R.string.capsule_context_refresh_failed)
            return
        }
        contextRefreshJob = scope.launch(Dispatchers.Main.immediate) {
            delay(300)
            windowView?.alpha = 1f
            delay(2200)
            if (entryScreenContext?.id == previousId) contextSummary = getString(R.string.capsule_context_refresh_failed)
        }
    }

    private fun showWindow() {
        if (windowView != null) return
        val generation = entryGeneration
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val view = createComposeView {
            val appearance by AppearanceSettingsRepository.settingsFlow()
                .collectAsState(initial = AppearanceSettings())
            AgentAppTheme(
                appearance = appearance,
                applyInterfaceScale = false,
            ) {
                // ColorOS 在 Overlay 窗口切换期间可能短暂使用软件画布；RuntimeShader
                // 无法在该画布绘制，因此浮窗统一使用 Miuix 的圆角回退路径。
                val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }
                    .collectAsState(initial = null)
                val playbackState = playback.state.collectAsState()
                CompositionLocalProvider(LocalSquircleEnabled provides false,
                    LocalSpeechPlayback provides playback,
                    LocalSpeechPlaybackEnabled provides (speechSettings?.let { it.tts != TtsProvider.NONE } == true),
                    LocalSpeechPlaybackProgress provides playbackState) {
                    SpeechPlaybackErrors(playback)
                    EtaVoicePanel(
                        state = uiState,
                        speech = speechState,
                        recognitionEnabled = speechSettings?.recognitionEnabled,
                        entranceComplete = entryEntranceComplete,
                        onEntranceFinished = {
                            if (generation == entryGeneration) {
                                entryEntranceComplete = true
                                presentEntryInput()
                            }
                        },
                        onContentReady = {
                            if (generation == entryGeneration) {
                                entryContentReady = true
                                presentEntryInput()
                            }
                        },
                        onInputFocus = { entryInputPending = false },
                        speechLevel = { speechLevel },
                        onMicrophone = ::startSpeech,
                        onCancelSpeech = ::cancelSpeech,
                        onFinishSpeech = ::finishSpeechTurn,
                        onDownloadModel = { speechInput.downloadModel() },
                        onOpenSpeechSettings = {
                            openSpeechSettings(this)
                            dismissAndStop()
                        },
                        onKeyboard = ::switchToKeyboard,
                        input = inputText,
                        inputFocusRequestKey = inputFocusRequestKey,
                        onInputChange = { inputText = it },
                        onSuggestionClick = ::submitPrompt,
                        onSubmit = ::submitInput,
                        // 输入栏的停止只结束当前 run，窗口保留以便继续输入。
                        onStop = ::stopCurrentRun,
                        // ETA-05：标题栏「停止」= 结束 run 并收窗；「隐藏」= 只收窗，run 继续。
                        onStopAndDismiss = ::stopVoiceOverlayRun,
                        onClose = ::hideVoiceOverlay,
                        canOpenConversation = activeRunId != null ||
                            uiState.messages.any { message ->
                                message is AgentMessageUi && message.content.isNotBlank()
                            },
                        handoffRunning = handoffInProgress,
                        exitRequested = handoffExitRequested,
                        onOpenConversation = ::openConversation,
                        screenContextAppLabel = entryScreenContext?.foregroundAppLabel,
                        screenContextCapturedAtMillis = entryScreenContext?.capturedAt,
                        screenContextEnabled = useScreenContext,
                        onScreenContextEnabledChange = { enabled ->
                            useScreenContext = enabled
                            EtaAssistantScreenContexts.setEnabled(enabled)
                            contextImage = null
                            contextRefreshJob?.cancel()
                            windowView?.alpha = 1f
                            if (enabled) refreshScreenContext()
                            else {
                                entryScreenContext = null
                                EtaVoiceInteractionService.blockAutomaticContext()
                                contextSummary = getString(R.string.capsule_context_disabled)
                            }
                        },
                        speechPlaybackActive = playbackState.value.let { it.loading || it.messageId != null },
                        onCopyReply = {
                            val reply = uiState.messages.filterIsInstance<AgentMessageUi>().lastOrNull()?.content.orEmpty()
                            if (reply.isNotBlank()) {
                                getSystemService(android.content.ClipboardManager::class.java)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("Eta Ultra", reply))
                            }
                        },
                        onRetry = {
                            val request = quickRequest
                            if (request != null) executeQuick(request, quickSelectedCity, quickFromSpeech, forceRefresh = true)
                            else lastSubmittedPrompt?.let(::submitPrompt)
                        },
                        conversationKey = AgentExternalArchivePayload.conversationId(AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE, conversationKey),
                        onApprovalSubmit = { text ->
                            if (activeRunId != null) {
                                val conversationId = AgentExternalArchivePayload.conversationId(
                                    AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE, conversationKey)
                                // Receipt waits must stay off Main. An unconfirmed receipt never starts another run.
                                scope.launch(Dispatchers.IO) { runtimeClient.steerRun(text, conversationId) }
                            } else submitPrompt(text)
                        },
                        continuousConversation = speechSettings?.continuousConversation == true,
                        continuousListening = continuousActive,
                        onContinuousChange = ::setContinuousConversation,
                        speechCaption = playbackState.value.caption.takeIf { speechSettings?.captionsEnabled == true },
                        voiceDetail = duplexState.message.takeIf { continuousActive },
                        voiceState = duplexState.takeIf { continuousActive || it.timeline.isNotEmpty() },
                        contextSummary = contextSummary,
                        contextImage = contextImage?.reference,
                        suggestions = if (contextImage != null) listOf("帮我总结当前屏幕内容", "这个页面怎么操作", "今天有什么安排")
                            else listOf("现在几点", "今天天气怎么样", "设置5分钟倒计时"),
                        onRefreshContext = ::refreshScreenContext,
                        onContentBounds = { bounds -> touchBounds = bounds; touchRegion?.update(bounds) },
                        onStopPlayback = playback::stop,
                        quickResult = quickResult,
                        onQuickRetry = { quickRequest?.let { executeQuick(it, quickSelectedCity, quickFromSpeech, forceRefresh = true) } },
                        onQuickCityInput = { city ->
                            (quickRequest as? DailyIntent.Weather)?.let { request -> executeQuick(request.copy(cityQuery = city), fromSpeech = quickFromSpeech) }
                        },
                        onQuickTextInput = { text -> submitPrompt(text) },
                        onQuickCitySelected = { city ->
                            (quickRequest as? DailyIntent.Weather)?.let { request -> executeQuick(request, city, quickFromSpeech) }
                        },
                    )
                }
            }
        }
        val params = WindowManager.LayoutParams(
            minOf(wm.currentWindowMetrics.bounds.width(), (600 * resources.displayMetrics.density).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            dimAmount = 0f
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            title = "EtaAssistantOverlay"
        }
        runCatching { wm.addView(view, params) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("eta_assistant_overlay_add_failed") {
                "Eta assistant overlay addView failed: type=${throwable.javaClass.simpleName}"
            }
            return
        }
        windowManager = wm
        windowView = view
        windowParams = params
        touchRegion = AssistantTouchableRegion(view).also { region -> region.update(touchBounds); region.attach() }
        registerSystemBackCallback(view)
        view.requestFocus()
    }

    private fun createComposeView(content: @Composable () -> Unit): ComposeView =
        ComposeView(this).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(this@EtaAssistantOverlayService)
            setViewTreeSavedStateRegistryOwner(this@EtaAssistantOverlayService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent(content)
        }

    private fun registerSystemBackCallback(view: View) {
        unregisterSystemBackCallback()
        val dispatcher = view.findOnBackInvokedDispatcher()
        if (dispatcher == null) {
            AndroidAgentLogger.warn("Eta assistant overlay back dispatcher unavailable")
            return
        }
        // ETA-05：系统返回 = 隐藏（后台继续），不再等于结束 run。
        val callback = OnBackInvokedCallback(::hideVoiceOverlay)
        dispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
            callback,
        )
        backInvokedDispatcher = dispatcher
        backInvokedCallback = callback
    }

    private fun unregisterSystemBackCallback() {
        val dispatcher = backInvokedDispatcher
        val callback = backInvokedCallback
        backInvokedDispatcher = null
        backInvokedCallback = null
        if (dispatcher != null && callback != null) {
            dispatcher.unregisterOnBackInvokedCallback(callback)
        }
    }

    private fun showKeyboard(status: EtaVoiceStatus = EtaVoiceStatus.InputRequest) {
        entryInputPending = false
        uiState = uiState.copy(
            phase = EtaVoicePhase.READY,
            status = status,
        )
        updateSoftInput(visible = true)
        inputFocusRequestKey++
    }

    private fun submitInput() {
        val prompt = inputText.trim()
        if (prompt.isBlank() || activeRunId != null) return
        submitPrompt(prompt)
    }

    private fun submitPrompt(prompt: String) = submitPromptInternal(prompt, fromSpeech = false)

    private fun executeQuick(
        request: DailyIntent,
        city: WeatherCity? = null,
        fromSpeech: Boolean = false,
        forceRefresh: Boolean = false,
    ) {
        cancelQuickAction()
        entryInputPending = false
        inputFocusRequestKey = -1
        speechInput.cancel()
        speechState = EtaSpeechState()
        speechHeld = false
        playback.stop()
        inputText = ""
        updateSoftInput(visible = false)
        windowView?.let { view ->
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
            view.clearFocus()
        }
        val generation = quickGeneration
        quickRequest = request
        quickSelectedCity = city
        quickFromSpeech = fromSpeech
        uiState = EtaVoiceUiState(phase = EtaVoicePhase.PROCESSING, status = EtaVoiceStatus.InputRequest)
        val job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            val result = try {
                QuickActionsExecutor.execute(this@EtaAssistantOverlayService, request, city, forceRefresh = forceRefresh)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DailyCommandResult.Failure(request, "QUICK_ACTION_FAILED", "快捷指令暂时执行失败，请重试。", java.time.Instant.now())
            }
            if (quickGeneration != generation || quickRequest !== request) return@launch
            quickResult = result
            quickJob = null
            backgroundNotice.clear()
            duplex.setAssistantBusy(false)
            uiState = uiState.copy(
                phase = if (result is DailyCommandResult.Failure) EtaVoicePhase.ERROR else EtaVoicePhase.READY,
                status = if (result is DailyCommandResult.Failure) EtaVoiceStatus.Failed(result.summary) else EtaVoiceStatus.Completed,
            )
            if (result is DailyCommandResult.AlarmHandoff || result is DailyCommandResult.TimerHandoff) {
                // 系统时钟已接收显式指令，撤掉入口浮层让用户核对系统页面。
                hideForForegroundOperation()
            } else if (runOwnership.visible && windowView != null && fromSpeech && (continuousActive || speechSettings?.autoSpeak == true)) {
                val settings = SpeechSettingsRepository.settings()
                if (quickGeneration == generation && runOwnership.visible && windowView != null && (settings.autoSpeak || continuousActive) && settings.tts != TtsProvider.NONE) {
                    playback.speak("quick-$generation", result.summary, settings = settings)
                }
            }
        }
        quickJob = job
        duplex.setAssistantBusy(true)
        job.start()
    }

    private fun cancelQuickAction() {
        quickGeneration++
        quickJob?.cancel()
        quickJob = null
        quickRequest = null
        quickResult = null
        quickSelectedCity = null
        quickFromSpeech = false
        duplex.setAssistantBusy(activeRunId != null)
    }

    private fun submitPromptInternal(prompt: String, fromSpeech: Boolean) {
        val normalized = prompt.trim()
        if (normalized.isBlank() || activeRunId != null) return
        lastSubmittedPrompt = normalized
        // 通用 followUp：上一条快捷结果仍在等待补充时（NeedsAlarmTime / NeedsCity），
        // 下一句自然语言优先本地解析并直接执行，不进入模型思考。必须在 cancelQuickAction 前读取 pending。
        val followUpIntent = DailyIntentRouter.followUp(normalized, quickResult)
        (DailyIntentRouter.parse(normalized) ?: followUpIntent)?.let { intent ->
            executeQuick(intent, fromSpeech = fromSpeech)
            return
        }
        cancelQuickAction()
        entryInputPending = false
        inputFocusRequestKey = -1
        speechInput.cancel()
        speechState = EtaSpeechState()
        playback.stop()
        val capture = entryScreenContext
        inputText = ""
        activeRunId = UUID.randomUUID().toString()
        val runId = activeRunId ?: return
        // Keep the exact ownership token, including its original title/prompt, across detach/reopen.
        val handoff = AgentRuntimeWire.EntryHandoff(
            id = "$conversationKey:$runId",
            source = AgentRuntimeWire.ETA_VOICE_HANDOFF_SOURCE,
            payload = AgentExternalArchivePayload(
                userText = normalized,
                conversationKey = conversationKey,
                title = normalized.take(40),
            ).toJson(),
            dismissEntrySurfaceOnForegroundOperation = true,
        )
        activeRunOwnerPayload = handoff.payload
        duplex.setAssistantBusy(true)
        uiState = uiState.copy(
            phase = EtaVoicePhase.PROCESSING,
            status = EtaVoiceStatus.Reasoning,
            messages = uiState.messages + UserMessageUi(
                id = "user-$runId",
                content = normalized,
            ),
        )
        updateSoftInput(visible = false)
        rememberPresentation()
        observerCanDetach = false
        val observer = ++observerGeneration
        runJob = scope.launch(start = CoroutineStart.LAZY) {
          try {
            val speechConfig = if (fromSpeech) SpeechSettingsRepository.settings() else null
            val captured = capture?.snapshot(includeContext = useScreenContext) ?: EtaAssistantScreenContext.Snapshot()
            val screen = if (useScreenContext && capture === entryScreenContext) captured else EtaAssistantScreenContext.Snapshot()
            val runImages = listOfNotNull(screen.image)
            val config = AgentModelClient.loadConfig()
            val result = runInterruptible(Dispatchers.IO) { startRuntimeRun(
                AgentRuntimeWire.RunRequest(
                    runId = runId,
                    prompt = normalized,
                    assistantScreenContext = screen.text,
                    config = config.copy(supportsSearchSuggestions = true),
                    images = runImages,
                    history = conversationHistory,
                    handoff = handoff,
                ),
                { event -> handleRuntimeEvent(runId, event, observer) },
            ) }
            consumeRunResult(runId, result, normalized, runImages, speechConfig)
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (error: Exception) {
            AndroidAgentLogger.warn("Assistant run failed before result: ${error.javaClass.simpleName}")
            withContext(Dispatchers.Main.immediate) {
                if (activeRunId == runId) {
                    flushPendingDelta(runId)
                    val detail = getString(R.string.capsule_run_start_failed)
                    activeRunId = null
                    runJob = null
                    duplex.setAssistantBusy(false)
                    uiState = uiState.copy(phase = EtaVoicePhase.ERROR, status = EtaVoiceStatus.Failed(detail),
                        messages = finishRunMessages(runId, AgentRuntimeWire.RunResult(runId, false, "", detail)))
                }
            }
          }
        }
        runJob?.start()
    }

    internal suspend fun consumeRunResult(
        runId: String,
        result: AgentRuntimeWire.RunResult?,
        prompt: String = "",
        images: List<AgentModelClient.ModelImage> = emptyList(),
        speechConfig: SpeechSettings? = null,
    ) {
        val owner = withContext(Dispatchers.Main.immediate) {
            activeRunOwnerPayload.takeIf { activeRunId == runId }
        }
        val outcome = resultConsumer.consume(
            runId = runId,
            contextOwner = owner,
            result = result,
            isCurrent = {
                withContext(Dispatchers.Main.immediate) { activeRunId == runId && activeService === this@EtaAssistantOverlayService }
            },
            commit = { full ->
                withContext(Dispatchers.Main.immediate) {
                    if (activeRunId != runId || activeService !== this@EtaAssistantOverlayService) return@withContext false
                    if (committedRunResult?.runId != runId) {
                        flushPendingDelta(runId)
                        val originalPrompt = prompt.ifBlank { AgentExternalArchivePayload.from(owner.orEmpty())?.userText.orEmpty() }
                        val history = full.contextSnapshot?.messages ?: if (full.ok && originalPrompt.isNotBlank()) {
                            conversationHistory + AgentModelClient.buildUserHistoryMessage(originalPrompt, images) + full.transcript
                        } else conversationHistory
                        val state = uiState.copy(
                            phase = if (full.ok) EtaVoicePhase.READY else EtaVoicePhase.ERROR,
                            status = if (full.ok) EtaVoiceStatus.Completed else EtaVoiceStatus.Failed(full.error),
                            messages = finishRunMessages(runId, full),
                        )
                        conversationHistory = history
                        uiState = state
                        committedRunResult = full
                    }
                    // Retain both committed state and the pointer before the destructive outbox ACK.
                    rememberPresentation()
                    true
                }
            },
        )
        withContext(Dispatchers.Main.immediate) {
            if (activeRunId != runId || activeService !== this@EtaAssistantOverlayService) return@withContext
            runJob = null
            if (outcome == EtaOverlayResultConsumer.Outcome.ACKNOWLEDGED) {
                val full = checkNotNull(committedRunResult)
                clearRunPointer(runId)
                activeRunId = null
                // ETA-05：run 已经结束，后台「仍在运行」的通知必须同步消失。
                backgroundNotice.clear()
                duplex.setAssistantBusy(false)
                rememberPresentation()
                if (!hiddenForForegroundOperation && windowView?.isShown == true && full.ok &&
                    speechConfig != null && (speechConfig.autoSpeak || continuousActive) && speechConfig.tts != TtsProvider.NONE) {
                    val messageId = uiState.messages.filterIsInstance<AgentMessageUi>().lastOrNull()?.id ?: runId
                    playback.speak(messageId, full.content, settings = speechConfig)
                }
                if (!hiddenForForegroundOperation) updateSoftInput(visible = false)
                else stopSelf()
            } else if (outcome != EtaOverlayResultConsumer.Outcome.STALE) {
                if (committedRunResult?.runId != runId) {
                    uiState = uiState.copy(phase = EtaVoicePhase.ERROR,
                        status = EtaVoiceStatus.Failed(getString(R.string.eta_runtime_reconnect_run)))
                }
                // A failed state commit must not escape into the start-failure cleanup path.
                runCatching { rememberPresentation() }.onFailure { error ->
                    AndroidAgentLogger.warn("Assistant result retention failed: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    private fun handleRuntimeEvent(runId: String, event: AgentEvent, observer: Long) {
        scope.launch(Dispatchers.Main.immediate) {
            if (observer != observerGeneration || activeRunId != runId || committedRunResult?.runId == runId) return@launch
            // The first Runtime event proves submission; detaching earlier could discard a pending start.
            observerCanDetach = true
            if (AgentOverlayVisibilityPolicy.shouldDismissEntrySurfaceFor(event)) {
                hideForForegroundOperation()
            }
            if (!runOwnership.visible) {
                detachRunObserver()
                return@launch
            }
            if (event is AgentEvent.AssistantBlockDelta) {
                if (event.kind == AgentEvent.AssistantBlockKind.TOOL_CALL || event.delta.isEmpty()) return@launch
                eventCoalescer.append(runId, event)?.let { ready ->
                    uiState = projectRuntimeEvent(runId, ready, uiState)
                }
                if (deltaFlushJob?.isActive != true) {
                    deltaFlushJob = scope.launch(Dispatchers.Main.immediate) {
                        delay(50)
                        deltaFlushJob = null
                        if (activeRunId == runId) flushPendingDelta(runId)
                    }
                }
            } else {
                flushPendingDelta(runId)
                uiState = projectRuntimeEvent(runId, event, uiState)
            }
        }
    }

    private fun flushPendingDelta(runId: String) {
        deltaFlushJob?.cancel()
        deltaFlushJob = null
        eventCoalescer.flush(runId)?.let { event ->
            uiState = projectRuntimeEvent(runId, event, uiState)
        }
    }

    private fun projectRuntimeEvent(
        runId: String,
        event: AgentEvent,
        state: EtaVoiceUiState,
    ): EtaVoiceUiState {
        var messages = runMessageProjector.applyEvent(runId, event, state.messages)
        var status = state.status
        var phase = state.phase
        when (event) {
            is AgentEvent.UserSupplementReceived -> {
                if (event.status == AgentSupplementStatus.RECEIVED &&
                    (event.runId.isBlank() || event.runId == runId)) {
                    val messageKey = event.messageId.ifBlank { event.index.toString() }
                    val id = "user-$runId-supplement-$messageKey"
                    if (messages.none { it.id == id }) {
                        messages = messages + UserMessageUi(id = id, content = event.text)
                    }
                }
            }
            is AgentEvent.ToolStarted -> status = EtaVoiceStatus.RunningTool(event.name)
            is AgentEvent.HostedToolStarted -> status = EtaVoiceStatus.RunningTool(event.name)
            is AgentEvent.RunFailed -> {
                phase = EtaVoicePhase.ERROR
                status = EtaVoiceStatus.Failed(event.reason)
            }
            is AgentEvent.ContextCompaction,
            is AgentEvent.ModelRetryScheduled,
            is AgentEvent.ProviderRequestStarted,
            -> status = EtaVoiceStatus.Reasoning
            else -> Unit
        }
        return state.copy(messages = messages, phase = phase, status = status)
    }

    private fun finishRunMessages(
        runId: String,
        result: AgentRuntimeWire.RunResult,
    ): List<AgentChatMessageUi> {
        var messages = runMessageProjector.finalizeText(
            runId,
            runMessageProjector.finalizeThinking(runId, uiState.messages),
        )
        if (!result.ok) {
            messages = runMessageProjector.failRunningTools(
                result.error ?: SYNTHETIC_RUNTIME_FAILED,
                messages,
            )
        }
        val notice = when {
            result.ok && result.content.isBlank() -> SystemNoticeCode.EmptyResult
            !result.ok && result.error == LEGACY_STOPPED_ERROR -> SystemNoticeCode.Stopped
            !result.ok -> SystemNoticeCode.RuntimeFailed
            else -> null
        }
        messages = AgentRunMessageProjector.applyResult(
            runId, messages, result.content, notice,
            detail = result.error.takeIf { notice == SystemNoticeCode.RuntimeFailed },
        )
        runMessageProjector.clearRun(runId)
        return messages
    }

    /**
     * ETA-05「隐藏（后台继续）」：只收起窗口/音频/输入资源，run 保持原 runId 继续。
     * 可见反馈由 [VoiceOverlayBackgroundNotice] 承担；回来时 showEntry 按同一个 runId 接回。
     */
    private fun hideVoiceOverlay() {
        dispatchVoiceOverlayAction(VoiceOverlayAction.HIDE)
    }

    /**
     * ETA-05「停止」：走既有取消路径真正结束 run，并收起窗口；同一个 run 最多取消一次。
     */
    private fun stopVoiceOverlayRun() {
        dispatchVoiceOverlayAction(VoiceOverlayAction.STOP)
    }

    /** 判定逻辑全部在纯函数 [VoiceOverlayState.reduce] 里，Service 只执行它给出的副作用。 */
    private fun dispatchVoiceOverlayAction(action: VoiceOverlayAction) {
        // Quick actions are process-local jobs, not Runtime runs, so the runId reducer cannot stop them.
        if (action == VoiceOverlayAction.STOP && quickJob?.isActive == true) stopCurrentRun()
        val transition = voiceOverlayState.reduce(action, activeRunId)
        voiceOverlayState = transition.state
        transition.effects.forEach(::executeVoiceOverlayEffect)
        if (action == VoiceOverlayAction.STOP) {
            backgroundNotice.clear()
            rememberPresentation()
        }
    }

    private fun backgroundNoticeTarget(): String? = activeRunId ?: quickJob?.takeIf { it.isActive }?.let {
        "quick:$conversationKey:$quickGeneration"
    }

    private fun executeVoiceOverlayEffect(effect: VoiceOverlayEffect) {
        when (effect) {
            VoiceOverlayEffect.DismissSurface -> dismissAndStop()
            // 窗口挂回由 showEntry/presentEntry 完成，这里不重复挂载。
            VoiceOverlayEffect.PresentSurface -> Unit
            VoiceOverlayEffect.NotifyBackground -> backgroundNotice.show(backgroundNoticeTarget())
            VoiceOverlayEffect.ClearBackgroundNotice -> backgroundNotice.clear()
            // 既有 stopCurrentRun 内部仍走 runOwnership.cancelOnce，重复调用不会再发一次取消。
            is VoiceOverlayEffect.CancelRun -> stopCurrentRun()
            is VoiceOverlayEffect.RestoreRun ->
                if (activeRunId == effect.runId && runJob?.isActive != true) reattachRun(effect.runId)
        }
    }

    private fun stopCurrentRun() {
        if (quickJob?.isActive == true) {
            cancelQuickAction()
            uiState = uiState.copy(phase = EtaVoicePhase.READY, status = EtaVoiceStatus.Stopped)
            backgroundNotice.clear()
            rememberPresentation()
            return
        }
        val runId = activeRunId
        if (runId != null) {
            flushPendingDelta(runId)
            activeRunId = null
            requestRuntimeCancellation(runId)
            runJob?.cancel()
            runJob = null
            duplex.setAssistantBusy(false)
            uiState = uiState.copy(
                phase = EtaVoicePhase.READY,
                status = EtaVoiceStatus.Stopped,
                messages = runMessageProjector.failRunningTools(
                    SYNTHETIC_STOPPED,
                    runMessageProjector.finalizeText(
                        runId,
                        runMessageProjector.finalizeThinking(runId, uiState.messages),
                    ),
                ),
            )
            runMessageProjector.clearRun(runId)
            backgroundNotice.clear()
            rememberPresentation()
            updateSoftInput(visible = true)
            inputFocusRequestKey++
        } else {
            dismissAndStop()
        }
    }

    private fun cancelCurrentRun() {
        stopContinuousVoice()
        cancelQuickAction()
        playback.stop()
        speechInput.cancel()
        speechState = EtaSpeechState()
        val runId = activeRunId ?: return
        flushPendingDelta(runId)
        activeRunId = null
        requestRuntimeCancellation(runId)
        runJob?.cancel()
        runJob = null
    }

    private fun requestRuntimeCancellation(runId: String) {
        clearRunPointer(runId)
        runOwnership.cancelOnce(runId) {
            runCatching {
                cancellationExecutor.execute { cancelRuntimeRun(runId) }
            }
        }
    }

    private fun restorePresentation() {
        retainedPresentation?.let { saved ->
            conversationKey = saved.conversationKey
            conversationHistory = saved.history
            uiState = saved.state
            activeRunId = saved.runId
            activeRunOwnerPayload = saved.ownerPayload
            committedRunResult = saved.committedResult
            lastSubmittedPrompt = saved.prompt
        }
        entryPreferences.getString("run_id", null)?.takeIf(String::isNotBlank)?.let { runId ->
            activeRunId = runId
            activeRunOwnerPayload = entryPreferences.getString("run_owner", null)
            conversationKey = entryPreferences.getString("conversation_key", conversationKey) ?: conversationKey
        }
    }

    private fun rememberPresentation() {
        if (activeService !== this) return
        retainedPresentation = RetainedPresentation(conversationKey, activeRunId, conversationHistory, uiState,
            lastSubmittedPrompt, activeRunOwnerPayload, committedRunResult)
        if (activeRunId != null) {
            entryPreferences.edit().putString("run_id", activeRunId)
                .putString("conversation_key", conversationKey)
                .putString("run_owner", activeRunOwnerPayload).apply()
        }
    }

    private fun clearRunPointer(runId: String) {
        if (entryPreferences.getString("run_id", null) == runId) {
            entryPreferences.edit().remove("run_id").remove("conversation_key").remove("run_owner").apply()
        }
    }

    private fun reattachRun(runId: String) {
        if (runJob?.isActive == true) return
        observerCanDetach = true
        val observer = ++observerGeneration
        val committed = committedRunResult?.takeIf { it.runId == runId }
        if (committed == null) uiState = uiState.copy(phase = EtaVoicePhase.PROCESSING, status = EtaVoiceStatus.Reasoning)
        runJob = scope.launch(start = CoroutineStart.LAZY) {
            if (committed != null) {
                consumeRunResult(runId, committed)
                return@launch
            }
            val outcome = runInterruptible(Dispatchers.IO) {
                attachRuntimeRun(runId,
                    { events ->
                        scope.launch(Dispatchers.Main.immediate) {
                            if (observer != observerGeneration || activeRunId != runId || !runOwnership.visible) return@launch
                            eventCoalescer.flush(runId)
                            runMessageProjector.clearRun(runId)
                            uiState = uiState.copy(phase = EtaVoicePhase.PROCESSING, status = EtaVoiceStatus.Reasoning,
                                messages = uiState.messages.filterIsInstance<UserMessageUi>())
                            events.forEach { event -> uiState = projectRuntimeEvent(runId, event, uiState) }
                        }
                    },
                    { event -> handleRuntimeEvent(runId, event, observer) },
                )
            }
            when (outcome) {
                is AgentRuntimeClient.AttachOutcome.Completed -> consumeRunResult(runId, outcome.result)
                // A missing in-memory session can still have a durable, owned outbox result.
                AgentRuntimeClient.AttachOutcome.NotActive,
                AgentRuntimeClient.AttachOutcome.Unavailable -> consumeRunResult(runId, null)
            }
        }
        runJob?.start()
    }

    private fun detachRunObserver() {
        observerGeneration++
        activeRunId?.let(::flushPendingDelta)
        runJob?.cancel()
        runJob = null
    }

    private fun releaseScreenContext() {
        contextRefreshJob?.cancel()
        contextRefreshJob = null
        EtaAssistantScreenContexts.setEnabled(false)
        EtaVoiceInteractionService.blockAutomaticContext()
        EtaAssistantScreenContexts.release(entryScreenContext?.id)
        entryScreenContext = null
        contextImage = null
    }

    private fun updateSoftInput(visible: Boolean) {
        val wm = windowManager ?: return
        val view = windowView ?: return
        val params = windowParams ?: return
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
            if (visible) {
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            } else {
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun hideForForegroundOperation(onComplete: ((Boolean) -> Unit)? = null) {
        runOwnership.hide()
        hiddenForForegroundOperation = true
        voiceOverlayState = voiceOverlayState.copy(surface = VoiceOverlaySurface.HIDDEN)
        releaseScreenContext()
        rememberPresentation()
        if (observerCanDetach) detachRunObserver()
        activeRunId?.let { backgroundNotice.show(it) }
        EtaVoiceInteractionSession.requestHideForForegroundOperation(this)
        removeWindow(onComplete)
    }

    private fun removeWindow(onComplete: ((Boolean) -> Unit)? = null) {
        // 无论走哪条早返回路径，先释放自己持有的视觉位；token 校验保证不会误清新窗口。
        floatingCapsuleToken?.let { token ->
            UiPresenceArbiter.release(EphemeralUiOwner.FLOATING_CAPSULE, token)
        }
        floatingCapsuleToken = null
        touchRegion?.close()
        touchRegion = null
        touchBounds = android.graphics.Rect()
        stopContinuousVoice()
        entryInputPending = false
        playback.stop()
        speechInput.cancel()
        speechState = EtaSpeechState()
        unregisterSystemBackCallback()
        detachingWindowView?.let { detachingView ->
            onComplete?.let(windowDetachCallbacks::add)
            if (!detachingView.isAttachedToWindow) {
                finishWindowDetach(success = true)
            }
            return
        }

        val view = windowView
        val wm = windowManager
        if (view == null || wm == null || !view.isAttachedToWindow) {
            view?.disposeComposition()
            windowView = null
            windowParams = null
            windowManager = null
            onComplete?.invoke(true)
            return
        }

        onComplete?.let(windowDetachCallbacks::add)
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit

            override fun onViewDetachedFromWindow(view: View) {
                view.removeOnAttachStateChangeListener(this)
                finishWindowDetach(success = true)
            }
        }
        detachingWindowView = view
        view.addOnAttachStateChangeListener(attachListener)

        val removed = runCatching {
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(view.windowToken, 0)
            wm.removeView(view)
            view.disposeComposition()
            true
        }.getOrElse { throwable ->
            view.removeOnAttachStateChangeListener(attachListener)
            AndroidAgentLogger.warnThrottled("eta_assistant_overlay_remove_failed") {
                "Eta assistant overlay removeView failed: type=${throwable.javaClass.simpleName}"
            }
            false
        }
        if (!removed) {
            finishWindowDetach(success = false)
            return
        }

        windowView = null
        windowParams = null
        windowManager = null
        if (!view.isAttachedToWindow) {
            view.removeOnAttachStateChangeListener(attachListener)
            finishWindowDetach(success = true)
        }
    }

    private fun finishWindowDetach(success: Boolean) {
        detachingWindowView = null
        val callbacks = windowDetachCallbacks.toList()
        windowDetachCallbacks.clear()
        callbacks.forEach { callback -> callback(success) }
    }

    private fun dismissAndStop() {
        if (dismissalJob?.isActive == true) return
        entryGeneration++
        releaseScreenContext()
        runOwnership.hide()
        hiddenForForegroundOperation = true
        if (observerCanDetach) detachRunObserver()
        rememberPresentation()
        handoffExitRequested = true
        dismissalJob = scope.launch(Dispatchers.Main.immediate) {
            delay(HANDOFF_EXIT_DURATION_MS)
            removeWindow()
            if (activeRunId == null && quickJob?.isActive != true) stopSelf()
        }
    }

    private fun openConversation() {
        if (handoffInProgress || uiState.messages.isEmpty() && activeRunId == null) return
        handoffInProgress = true
        AndroidAgentLogger.info("Eta assistant handoff requested")
        updateSoftInput(visible = false)
        val intent = Intent(this, MainActivity::class.java)
            .setAction(ACTION_OPEN_CONVERSATION)
            .putExtra(EXTRA_CONVERSATION_KEY, conversationKey)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
        val creatorOptions = ActivityOptions.makeBasic().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                pendingIntentCreatorBackgroundActivityStartMode =
                    if (Build.VERSION.SDK_INT >= 36) {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                    } else {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            HANDOFF_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            creatorOptions.toBundle(),
        )
        val senderOptions = ActivityOptions.makeBasic().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                pendingIntentBackgroundActivityStartMode =
                    if (Build.VERSION.SDK_INT >= 36) {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                    } else {
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }
            }
        }
        runCatching { pendingIntent.send(this, 0, null, null, null, null, senderOptions.toBundle()) }
            .onFailure {
                handoffInProgress = false
                AndroidAgentLogger.warn("Eta assistant handoff activity launch failed")
                return
            }
        scope.launch(Dispatchers.Main.immediate) {
            delay(HANDOFF_TIMEOUT_MS)
            if (handoffInProgress) {
                AndroidAgentLogger.warn("Eta assistant handoff timed out waiting for chat")
                handoffInProgress = false
            }
        }
    }

    private fun finishHandoff() {
        if (!handoffInProgress) return
        if (handoffExitRequested) return
        AndroidAgentLogger.info("Eta assistant handoff chat ready")
        handoffExitRequested = true
        scope.launch(Dispatchers.Main.immediate) {
            delay(HANDOFF_EXIT_DURATION_MS)
            handoffInProgress = false
            removeWindow()
            stopSelf()
        }
    }

    internal companion object {
        const val ACTION_SHOW = "io.github.mangi.eta.agent.voice.SHOW"
        /** ETA-05：后台通知里的「停止」，与窗口停止同一语义。 */
        const val ACTION_STOP = "io.github.mangi.eta.agent.voice.STOP"
        const val EXTRA_NOTICE_TARGET = "io.github.mangi.eta.agent.voice.extra.NOTICE_TARGET"
        const val ACTION_OPEN_CONVERSATION = "io.github.mangi.eta.agent.voice.OPEN_CONVERSATION"
        const val EXTRA_CONVERSATION_KEY = "io.github.mangi.eta.agent.voice.extra.CONVERSATION_KEY"
        private const val EXTRA_SCREEN_CONTEXT_ID = "assistant_screen_context_id"
        private const val EXTRA_REFRESH_CONTEXT = "assistant_refresh_context"
        private const val ACTION_HANDOFF_READY = "io.github.mangi.eta.agent.voice.HANDOFF_READY"
        private const val HANDOFF_TIMEOUT_MS = 5_000L
        private const val HANDOFF_EXIT_DURATION_MS = 220L
        private const val HANDOFF_REQUEST_CODE = 0x455441
        private const val LEGACY_STOPPED_ERROR = "已停止"
        private const val SYNTHETIC_STOPPED = "eta_status:stopped"
        private const val SYNTHETIC_RUNTIME_FAILED = "eta_status:runtime_failed"
        private const val FOREGROUND_DISMISS_TIMEOUT_MS = 2_000L
        private val mainHandler = Handler(Looper.getMainLooper())
        private data class RetainedPresentation(
            val conversationKey: String,
            val runId: String?,
            val history: List<AgentModelClient.ConversationMessage>,
            val state: EtaVoiceUiState,
            val prompt: String?,
            val ownerPayload: String?,
            val committedResult: AgentRuntimeWire.RunResult?,
        )
        private var retainedPresentation: RetainedPresentation? = null

        @Volatile
        private var activeService: EtaAssistantOverlayService? = null

        /**
         * Eta 自己拥有入口浮层，直接关闭并等待具体 View detach；不能按包名猜测，
         * 因为入口、Runtime 与结果浮层都属于同一个包。
         */
        fun dismissForForegroundOperation(context: Context): Boolean {
            val service = activeService
            if (service == null) {
                EtaVoiceInteractionSession.requestHideForForegroundOperation(context)
                return true
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                service.hideForForegroundOperation()
                return service.windowView == null && service.detachingWindowView == null
            }

            val completed = CountDownLatch(1)
            val dismissed = AtomicBoolean(false)
            mainHandler.post {
                val current = activeService
                if (current == null) {
                    EtaVoiceInteractionSession.requestHideForForegroundOperation(context)
                    dismissed.set(true)
                    completed.countDown()
                } else if (current !== service) {
                    completed.countDown()
                } else {
                    current.hideForForegroundOperation { success ->
                        dismissed.set(success)
                        completed.countDown()
                    }
                }
            }
            return try {
                completed.await(FOREGROUND_DISMISS_TIMEOUT_MS, TimeUnit.MILLISECONDS) &&
                    dismissed.get()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        }

        fun show(context: Context, screenContextId: String?, refreshContext: Boolean = false) {
            context.applicationContext.startService(
                Intent(context.applicationContext, EtaAssistantOverlayService::class.java)
                    .setAction(ACTION_SHOW)
                    .putExtra(EXTRA_SCREEN_CONTEXT_ID, screenContextId)
                    .putExtra(EXTRA_REFRESH_CONTEXT, refreshContext),
            )
        }

        fun dismiss(context: Context) {
            context.applicationContext.stopService(
                Intent(context.applicationContext, EtaAssistantOverlayService::class.java),
            )
        }

        fun notifyHandoffReady(context: Context) {
            context.applicationContext.startService(
                Intent(context.applicationContext, EtaAssistantOverlayService::class.java)
                    .setAction(ACTION_HANDOFF_READY),
            )
        }
    }
}

/** Presentation/observer ownership is independent from the Runtime run's lifetime. */
internal class EtaOverlayRunOwnership {
    @Volatile var runId: String? = null
        private set
    @Volatile var visible: Boolean = false
        private set
    private var lastBoundRunId: String? = null
    private val cancelled = mutableSetOf<String>()
    private var detached = false

    @Synchronized fun bind(value: String?) {
        runId = value
        if (value != null) lastBoundRunId = value
    }

    @Synchronized fun show() { visible = true }
    @Synchronized fun hide() { visible = false }

    @Synchronized fun cancelOnce(expectedRunId: String, cancel: () -> Unit): Boolean {
        if (expectedRunId != lastBoundRunId || !cancelled.add(expectedRunId)) return false
        cancel()
        return true
    }

    @Synchronized fun detach(detachObserver: () -> Unit, releaseSurface: () -> Unit) {
        if (detached) return
        detached = true
        visible = false
        try { detachObserver() } finally { releaseSurface() }
    }
}