package io.github.mangi.eta.ui.components

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.agent.model.AgentSkillCommandPromptCodec
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.ui.components.chat.CompactionSummarySheet
import io.github.mangi.eta.ui.components.chat.MessageSourcesPill
import io.github.mangi.eta.ui.components.chat.extractCitationSources
import io.github.mangi.eta.ui.components.chat.shell.resolveChatMessageCardBorder
import io.github.mangi.eta.ui.components.chat.shell.resolveChatMessageCardSurface
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.voice.LocalSpeechPlaybackProgress
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.markdown.THINKING_LINE_HEIGHT_SP
import io.github.mangi.eta.ui.markdown.rich.LocalMarkdownMessageId
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.RunTraceMessageUi
import io.github.mangi.eta.ui.model.SuggestionChipsMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.model.usageDetailRows
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.voice.SpeechReadAloudButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.RichTooltip
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TooltipAnchorPosition
import top.yukonga.miuix.kmp.basic.TooltipBox
import top.yukonga.miuix.kmp.basic.TooltipDefaults
import top.yukonga.miuix.kmp.basic.rememberTooltipState
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** dataUrl 解码缺省上限：与 file://、content:// 分支一致的降采样规格。 */
internal const val DEFAULT_DATA_URL_MAX_PX = 2048

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String, maxPx: Int? = null): ImageBitmap? =
    rememberCachedBitmap(DecodedBitmapCache.key(dataUrl, maxPx ?: 0)) {
        decodeDataUrlBitmap(dataUrl, maxPx)
    }

internal fun decodeDataUrlBitmap(dataUrl: String, maxPx: Int? = null): ImageBitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    // 不传上限时按 2048 采样：与 file://、content:// 分支同规格，避免内嵌大图
    // （常见 4000×3000）全分辨率解码瞬时占用几十 MB。
    val effectiveMaxPx = maxPx?.takeIf { it > 0 } ?: DEFAULT_DATA_URL_MAX_PX
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest > 0 && longest / (sample * 2) >= effectiveMaxPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    }.getOrNull()
}

/**
 * 等待首个文本片段时的轻量反馈。
 */
@Composable
fun AITypingIndicator(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "dots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val delay = index * 150
            val alpha by infiniteTransition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(600, delayMillis = delay, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "alpha"
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer(alpha = alpha)
                    .background(MiuixTheme.colorScheme.onSurfaceVariantSummary, CircleShape)
            )
        }
    }
}

/**
 * 只有正在执行的状态才持有无限动画。历史思考和工具条目保持静态，避免长会话里
 * 每个已完成节点都持续产生帧时钟与状态更新。
 */
@Composable
internal fun rememberActivePulse(
    active: Boolean,
    label: String,
): Float {
    if (!active) return 1f
    val transition = rememberInfiniteTransition(label = label)
    val alpha by transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "${label}_alpha",
    )
    return alpha
}

@Composable
internal fun ChatMessageItem(
    message: AgentChatMessageUi,
    onSuggestionClick: (String) -> Unit,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState? = null,
    showCopyAction: Boolean = true,
    showMessageActions: Boolean = false,
    messageActionsEnabled: Boolean = true,
    isEditing: Boolean = false,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    /** 非空时在重答按钮旁多给一个「换模型重答」入口；工作过程里的中间条目传 null。 */
    onRegenerateWithModel: ((String) -> Unit)? = null,
    onTranslateMessage: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    /** 上次翻译使用的目标语言标签（BCP-47），打开对话框时默认选中对应芯片。 */
    initialTranslationLanguage: String? = null,
    /** 助手消息反馈：true=赞 false=踩 null=未评价。 */
    messageRating: Boolean? = null,
    onRateMessage: (Boolean) -> Unit = {},
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    /** 非空时才在卡片末尾出现「新建分支」；工作过程里的中间条目传 null。 */
    onForkMessage: ((String) -> Unit)? = null,
    /** 统一读取外观设置，工作过程和悬浮会话同样遵循时间开关。 */
    showMessageTime: Boolean = LocalAppearanceSettings.current.showMessageTime,
) {
    when (message) {
        is UserMessageUi -> {
            val actionAvailability = userMessageActionAvailability(
                isStreaming = !messageActionsEnabled,
                isEditing = isEditing,
            )
            UserMessageBubble(
                message = message,
                assistantOverlay = assistantOverlay,
                // 复制只读；编辑/删除/分支是变更动作，按运行态冻结。
                actionsEnabled = actionAvailability.canCopy,
                mutationActionsEnabled = actionAvailability.canMutate,
                isEditing = isEditing,
                showMessageTime = showMessageTime,
                onEdit = { onEditMessage(message.id) },
                onDelete = { onDeleteMessage(message.id) },
                onFork = onForkMessage?.let { callback -> { callback(message.id) } },
                modifier = modifier,
            )
        }
        is AgentMessageUi -> AgentMessageBlock(
            message = message,
            allowSpeech = true,
            assistantOverlay = assistantOverlay,
            retainedStreamingState = retainedStreamingState,
            showCopyAction = showCopyAction,
            showMessageActions = showMessageActions,
            messageActionsEnabled = messageActionsEnabled,
            onDelete = { onDeleteMessage(message.id) },
            onRegenerate = { onRegenerateMessage(message.id) },
            onRegenerateWithModel = onRegenerateWithModel?.let { callback -> { callback(message.id) } },
            onTranslate = onTranslateMessage,
            initialTranslationLanguage = initialTranslationLanguage,
            messageRating = messageRating,
            onRate = { onRateMessage(it) },
            onEdit = { onEditMessage(message.id) },
            onSelectCandidate = { onSelectReplyCandidate(message.id, it) },
            onFork = onForkMessage?.let { callback -> { callback(message.id) } },
            showMessageTime = showMessageTime,
            modifier = modifier,
        )
        is SystemNoticeMessageUi -> if (
            message.code == SystemNoticeCode.ContextCompaction ||
            message.code == SystemNoticeCode.CommandNote
        ) {
            ContextCompactionMarker(message = message, modifier = modifier)
        } else {
            val noticeText = stringResource(
                when (message.code) {
                    SystemNoticeCode.Stopped -> R.string.system_notice_stopped
                    SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
                    SystemNoticeCode.ContextCompaction -> R.string.context_compaction
                    SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
                    SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
                    SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
                    SystemNoticeCode.CommandNote -> R.string.system_notice_command_note
                },
            )
            // 合成消息对象 remember 住：静态内容每帧重建没有意义。
            val syntheticAgentMessage = remember(message.id, noticeText, message.detail) {
                AgentMessageUi(
                    id = message.id,
                    content = buildString {
                        append(noticeText)
                        message.detail?.takeIf(String::isNotBlank)?.let { detail ->
                            append("\n\n")
                            append(detail)
                        }
                    },
                    renderMarkdown = false,
                )
            }
            AgentMessageBlock(
                message = syntheticAgentMessage,
                assistantOverlay = false,
                retainedStreamingState = null,
                showCopyAction = showCopyAction,
                showMessageActions = showMessageActions,
                messageActionsEnabled = messageActionsEnabled,
                onDelete = { onDeleteMessage(message.id) },
                onRegenerate = { onRegenerateMessage(message.id) },
                onRegenerateWithModel = onRegenerateWithModel?.let { callback -> { callback(message.id) } },
                // 系统提示上的刷新是「再跑一次」，用重试文案而不是重新生成。
                regenerateTooltip = stringResource(R.string.action_retry),
                regenerateContentDescription = stringResource(R.string.action_retry),
                showMessageTime = showMessageTime,
                modifier = modifier,
            )
        }
        is ThinkingMessageUi -> ThinkingRow(
            message = message,
            retainedStreamingState = retainedStreamingState,
            modifier = modifier,
            compact = compact,
        )
        is RunTraceMessageUi -> Unit
        is ToolActivityMessageUi -> ToolActivityInline(
            message = message,
            onOpenBrowser = onOpenBrowser,
            showBrowserShortcut = showBrowserShortcut,
            modifier = modifier,
            compact = compact,
        )
        is ToolSummaryMessageUi -> ToolSummaryInline(message = message, modifier = modifier, compact = compact)
        is SuggestionChipsMessageUi -> SuggestionChipsRow(message = message, onSuggestionClick = onSuggestionClick, modifier = modifier)
    }
}

// ── 用户消息：轻盈美观气泡 ──────────────────────────────────────────────

/** 复制只读，不随聊天运行禁用；编辑与删除属于变更动作，运行期间需冻结。 */
internal data class UserMessageActionAvailability(
    val canCopy: Boolean,
    val canMutate: Boolean,
)

internal fun userMessageActionAvailability(isStreaming: Boolean, isEditing: Boolean) =
    UserMessageActionAvailability(canCopy = true, canMutate = !isStreaming && !isEditing)

@Composable
private fun UserMessageBubble(
    message: UserMessageUi,
    assistantOverlay: Boolean,
    actionsEnabled: Boolean,
    isEditing: Boolean,
    modifier: Modifier = Modifier,
    mutationActionsEnabled: Boolean = actionsEnabled,
    showMessageTime: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onFork: (() -> Unit)? = null,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val tooltipState = rememberTooltipState(isPersistent = true)
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(tooltipState) {
        snapshotFlow { tooltipState.isVisible }.collect { visible ->
            if (visible) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    // 自己发的消息也常驻一行操作：复制后给一句轻提示，避免"点了没反应"。
    var copied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    val visiblePrompt = remember(message.content) {
        AgentFileReferencePromptCodec.parse(message.content)
    }
    val copyMessage: () -> Unit = {
        if (copyUserMessageText(message.content) { text ->
            @Suppress("DEPRECATION")
            clipboardManager.setText(AnnotatedString(text))
        }) {
            copied = true
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        }
    }
    // 技能调用要跟普通消息区别开：正文被剥掉了，只剩这句话，这里补回「用了哪个技能」。
    val skillCommand = remember(message.content) {
        AgentSkillCommandPromptCodec.parseHeader(message.content)
    }
    val overlayBubbleColor = if (MiuixTheme.colorScheme.background.luminance() < 0.5f) {
        Color(0xFF37393D)
    } else {
        Color(0xFFE5E7EA)
    }
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val chatBg = LocalAppearanceSettings.current.chatBackground
    val cardSurface = resolveChatMessageCardSurface(chatBg, isDark)
    val cardBorder = resolveChatMessageCardBorder(chatBg, isDark)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (assistantOverlay) 16.dp else 20.dp,
                vertical = if (assistantOverlay) 4.dp else 8.dp,
            ),
        horizontalAlignment = Alignment.End,
    ) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                positioning = TooltipAnchorPosition.Below,
            ),
            tooltip = {
                RichTooltip(insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        MessageTooltipAction(
                            icon = Icons.Rounded.ContentCopy,
                            label = stringResource(R.string.ui_copy_4edd1d),
                            onClick = {
                                copyMessage()
                                tooltipState.dismiss()
                            },
                            enabled = actionsEnabled && visiblePrompt.request.isNotBlank(),
                        )
                        MessageTooltipAction(
                            icon = Icons.Rounded.Edit,
                            enabled = mutationActionsEnabled,
                            label = stringResource(R.string.ui_edit_a7f814),
                            onClick = {
                                tooltipState.dismiss()
                                onEdit()
                            },
                        )
                        MessageTooltipAction(
                            icon = Icons.Rounded.Delete,
                            enabled = mutationActionsEnabled,
                            label = stringResource(R.string.ui_delete_3755f5),
                            onClick = {
                                tooltipState.dismiss()
                                onDelete()
                            },
                        )
                    }
                }
            },
            state = tooltipState,
            focusable = true,
            enableUserInput = actionsEnabled,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .then(
                        when {
                            assistantOverlay -> Modifier.background(
                                overlayBubbleColor,
                                RoundedCornerShape(10.dp),
                            )
                            cardSurface != null -> Modifier.squircleSurface(
                                color = cardSurface,
                                topStart = 20.dp,
                                topEnd = 20.dp,
                                bottomEnd = if (isEditing) 20.dp else 6.dp,
                                bottomStart = 20.dp,
                            )
                            else -> Modifier.squircleSurface(
                                color = MiuixTheme.colorScheme.surfaceContainerHigh,
                                topStart = 20.dp,
                                topEnd = 20.dp,
                                // 描边只支持统一圆角，编辑态收起气泡尾角，让描边与填充贴合。
                                bottomEnd = if (isEditing) 20.dp else 6.dp,
                                bottomStart = 20.dp,
                            )
                        }
                    )
                    .then(
                        // 3.5.2：非 assistantOverlay 的用户气泡叠一层极淡品牌色渐变水洗，
                        // 替代原来的纯灰底；overlay 场景保持原样避免破坏悬浮层观感。
                        // 卡片材质生效时底板本身就是主体，不再叠品牌水洗。
                        if (!assistantOverlay && cardSurface == null) Modifier.userBubbleTint() else Modifier,
                    )
                    .then(
                        when {
                            isEditing -> Modifier.squircleBorder(
                                width = 1.dp,
                                color = EtaDesign.Brand.Indigo,
                                cornerRadius = 20.dp,
                            )
                            cardSurface != null -> Modifier.squircleBorder(
                                width = 0.5.dp,
                                color = cardBorder,
                                cornerRadius = 20.dp,
                            )
                            else -> Modifier
                        }
                    )
                    .padding(
                        horizontal = if (assistantOverlay) 12.dp else 16.dp,
                        vertical = if (assistantOverlay) 8.dp else 12.dp,
                    ),
            ) {
                skillCommand?.let { skill ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .background(
                                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(9.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "/" + skill.skillId,
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.primary,
                        )
                        Text(
                            text = " · " + stringResource(R.string.agent_command_skill_tag),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.primary.copy(alpha = 0.72f),
                        )
                    }
                }
                if (message.images.isNotEmpty()) {
                    var previewIndex by remember(message.images) { mutableStateOf<Int?>(null) }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        message.images.forEachIndexed { index, dataUrl ->
                            val bitmap = rememberDataUrlBitmap(dataUrl, 256)
                            // 解码在后台进行：先占住缩略图位置，避免图片到达时整行跳动。
                            Box(
                                modifier = Modifier
                                    .size(100.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MiuixTheme.colorScheme.surfaceContainer)
                                    .clickable { previewIndex = index },
                            ) {
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap,
                                        contentDescription = stringResource(R.string.chat_image_attachment),
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                        }
                    }
                    previewIndex?.let { start ->
                        ImagePreviewOverlay(
                            images = message.images,
                            initialIndex = start,
                            onDismiss = { previewIndex = null },
                        )
                    }
                }
                if (visiblePrompt.references.isNotEmpty()) {
                    SentFileReferenceFlow(
                        references = visiblePrompt.references,
                        modifier = Modifier.padding(
                            bottom = if (visiblePrompt.request.isNotBlank()) 8.dp else 0.dp
                        ),
                    )
                }
                if (visiblePrompt.request.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = visiblePrompt.request,
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (message.isEdited) {
                    Text(
                        text = stringResource(R.string.ui_edited_c36776),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        // 复制 / 编辑 / 删除：跟自己这行常驻按钮一致，长按菜单也保留不动。
        UserMessageActionRow(
            actionsEnabled = actionsEnabled && visiblePrompt.request.isNotBlank(),
            mutationActionsEnabled = mutationActionsEnabled,
            copied = copied,
            onCopy = copyMessage,
            onEdit = onEdit,
            onDelete = onDelete,
            createdAt = message.createdAt,
            showMessageTime = showMessageTime,
            onFork = onFork,
        )
    }
}


@Composable
private fun UserMessageActionRow(
    actionsEnabled: Boolean,
    mutationActionsEnabled: Boolean,
    copied: Boolean,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    createdAt: Long = 0L,
    showMessageTime: Boolean,
    onFork: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.padding(top = 4.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (copied) {
            Text(
                text = stringResource(R.string.copy_copied),
                style = MiuixTheme.textStyles.body2,
                color = EtaDesign.Brand.Indigo,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        IconButton(onClick = onCopy, enabled = actionsEnabled, minWidth = 30.dp, minHeight = 30.dp) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.ui_copy_4edd1d),
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = onEdit, enabled = mutationActionsEnabled, minWidth = 30.dp, minHeight = 30.dp) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = stringResource(R.string.ui_edit_a7f814),
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = onDelete, enabled = mutationActionsEnabled, minWidth = 30.dp, minHeight = 30.dp) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = stringResource(R.string.ui_delete_3755f5),
                modifier = Modifier.size(18.dp),
            )
        }
        onFork?.let { fork ->
            IconButton(onClick = fork, enabled = mutationActionsEnabled, minWidth = 30.dp, minHeight = 30.dp) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = stringResource(R.string.action_new_branch),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (showMessageTime) {
            MessageTimestampLabel(createdAt)
        }
    }
}

@Composable
private fun MessageTimestampLabel(
    createdAt: Long,
    modifier: Modifier = Modifier,
) {
    // createdAt = 0 是老消息：不显示时间，也不占位。
    // 时间戳格式化要开 Calendar + SimpleDateFormat，按 createdAt 记住结果，
    // 避免流式回答期间每帧重排都重新格式化一遍（列表滚动时同样受益）。
    val label = remember(createdAt) { formatMessageTimestamp(createdAt) } ?: return
    Text(
        text = label,
        style = MiuixTheme.textStyles.body2,
        color = EtaDesign.Brand.Indigo.copy(alpha = 0.72f),
        modifier = modifier,
    )
}

@Composable
private fun MessageTooltipAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Column(
        modifier = Modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            // 下方文字已经命名该操作，图标不再重复朗读。
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

// ── 上下文压缩：时间线中的轻量胶囊标记 ─────────────────────────────────

/**
 * 压缩不是一轮对话结果，而是上下文维护事件；用居中胶囊标记与助手正文区分，
 * 进行中通过图标脉冲反馈，结束后保留压缩前后的 token 信息。
 */
@Composable
private fun ContextCompactionMarker(
    message: SystemNoticeMessageUi,
    modifier: Modifier = Modifier,
) {
    val pulseAlpha = rememberActivePulse(active = message.running, label = "compaction_pulse")
    val summary = message.summaryText?.takeIf(String::isNotBlank)
    var showSummary by rememberSaveable(message.id) { mutableStateOf(false) }
    if (summary != null) {
        CompactionSummarySheet(
            show = showSummary,
            summaryText = summary,
            tokensBefore = message.tokensBefore,
            coveredUserTurns = message.coveredUserTurns,
            onDismiss = { showSummary = false },
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(MiuixTheme.colorScheme.surface)
                .border(
                    0.5.dp,
                    MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                    RoundedCornerShape(percent = 50),
                )
                .then(
                    if (summary != null) {
                        Modifier.clickable { showSummary = true }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (message.code == SystemNoticeCode.CommandNote) {
                    Icons.Rounded.Terminal
                } else {
                    Icons.Rounded.Compress
                },
                contentDescription = null,
                modifier = Modifier
                    .size(12.dp)
                    .graphicsLayer(alpha = if (message.running) pulseAlpha else 1f),
                tint = if (message.running) {
                    MiuixTheme.colorScheme.primary
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = message.detail?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.context_compaction),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── Agent 结果 ───────────────────────────────────────────────────────

@Composable
private fun AgentMessageBlock(
    message: AgentMessageUi,
    modifier: Modifier = Modifier,
    allowSpeech: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState?,
    showCopyAction: Boolean,
    showMessageActions: Boolean,
    messageActionsEnabled: Boolean,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onRegenerateWithModel: (() -> Unit)? = null,
    /** 覆盖刷新按钮的提示与无障碍文案：系统提示（中断/失败）是「重试」，不是「重新生成」。 */
    regenerateTooltip: String? = null,
    regenerateContentDescription: String? = null,
    onTranslate: suspend (text: String, targetLanguage: String) -> String = { _, _ -> "" },
    initialTranslationLanguage: String? = null,
    messageRating: Boolean? = null,
    onRate: (Boolean) -> Unit = {},
    onEdit: () -> Unit = {},
    onSelectCandidate: (Int) -> Unit = {},
    onFork: (() -> Unit)? = null,
    showMessageTime: Boolean,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    // 只有正在朗读的这条消息才进入高亮分支，其余消息不产生额外重组。
    // 播放进度每 200–300ms 更新一次；直接用 `.value` 读会让屏幕上每条消息都跟着重组，
    // 这里收敛成「本条是否处于朗读高亮」的派生值，只有跨过边界的那一次才让本条失效。
    val speechProgressState = LocalSpeechPlaybackProgress.current
    val speechHighlight by remember(message.id, speechProgressState) {
        derivedStateOf {
            val progress = speechProgressState.value
            progress.highlight.takeIf { progress.messageId == message.id }
        }
    }
    var copied by remember(message.id) { mutableStateOf(false) }
    var showSelectionCopy by remember(message.id) { mutableStateOf(false) }
    var showTranslation by remember(message.id) { mutableStateOf(false) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    var streamingRevealComplete by remember(message.id) {
        mutableStateOf(!keepStreamingMarkdown)
    }
    // 渲染会话由列表层按 message.id 持有，item 滚出视口被销毁后滑回时复用同一
    // 会话；没有外部持有者时（如嵌套条目）退回组合内 remember，行为与之前一致。
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    // 正文不插引用角标：`[[n]](url)` 在这里摘掉，改由底部「参考来源」胶囊承接。
    val citationParse = remember(message.content) { extractCitationSources(message.content) }
    val displayContent = citationParse.text
    val messageSources = citationParse.sources
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(displayContent)
    val revealComplete = streamingRevealComplete && !message.isStreaming &&
        (streamingState == null || completedDocument != null)
    LaunchedEffect(retainedStreamingState, revealComplete, message.content) {
        retainedStreamingState?.revealedContent = message.content.takeIf { revealComplete }
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    val character = LocalRoleplayChat.current.takeUnless { assistantOverlay }
    val isGreeting = character != null && message.id.startsWith(GreetingMessagePrefix)
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val chatBg = LocalAppearanceSettings.current.chatBackground
    val cardSurface = resolveChatMessageCardSurface(chatBg, isDark)
    val cardBorder = resolveChatMessageCardBorder(chatBg, isDark)
    val cardShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (assistantOverlay) 16.dp else 20.dp,
                vertical = 8.dp,
            ),
    ) {
        if (character != null) {
            CharacterReplyHeader(character = character, isGreeting = isGreeting)
        }
        Column(
            modifier = if (cardSurface != null && !assistantOverlay) {
                Modifier
                    .clip(cardShape)
                    .background(cardSurface)
                    .border(0.5.dp, cardBorder, cardShape)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            } else {
                Modifier
            },
        ) {
        when {
            message.content.isBlank() && message.isStreaming -> {
                AITypingIndicator(
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            streamingState != null && !revealComplete -> {
                CompositionLocalProvider(LocalMarkdownMessageId provides message.id) {
                    StreamingMarkdown(
                        state = streamingState,
                        content = displayContent,
                        isStreaming = message.isStreaming,
                        tone = MarkdownTone.Answer,
                        onRevealCompleteChange = { streamingRevealComplete = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            message.renderMarkdown -> {
                SelectionContainer {
                    CompositionLocalProvider(LocalMarkdownMessageId provides message.id) {
                        StaticMarkdown(
                            content = displayContent,
                            tone = MarkdownTone.Answer,
                            parsed = completedDocument,
                            highlight = speechHighlight,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            message.content.isNotBlank() -> {
                SelectionContainer {
                    // 高亮色与纯文本注记串 remember 住：两者都是静态派生值，
                    // 每个重组重建没有意义（重组频率远高于内容变化）。
                    val colorScheme = MiuixTheme.colorScheme
                    val highlightColor = remember {
                        colorScheme.primary.copy(alpha = 0.18f)
                    }
                    val plainTextAnnotated = remember(displayContent, speechHighlight) {
                        androidx.compose.ui.text.buildAnnotatedString {
                            append(displayContent)
                            speechHighlight?.let { range ->
                                val start = range.first.coerceIn(0, length)
                                val end = (range.last + 1).coerceIn(start, length)
                                if (end > start) addStyle(androidx.compose.ui.text.SpanStyle(
                                    background = highlightColor), start, end)
                            }
                        }
                    }
                    Text(
                        text = plainTextAnnotated,
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (messageSources.isNotEmpty() && !message.isStreaming) {
            MessageSourcesPill(
                messageId = message.id,
                sources = messageSources,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (showSelectionCopy) {
            SelectionCopyDialog(
                text = displayContent,
                onDismiss = { showSelectionCopy = false },
            )
        }
        if (showTranslation) {
            TranslationResultDialog(
                text = message.content,
                onTranslate = onTranslate,
                initialLanguage = initialTranslationLanguage,
                onDismiss = { showTranslation = false },
            )
        }
        message.searchSuggestionsHtml.forEach { html ->
            SearchSuggestionsView(html = html, modifier = Modifier.padding(top = 8.dp))
        }

        // 回答显现完成后才出现操作行；淡入展开避免贴底滚动时整页突然跳动一行高度。
        AnimatedVisibility(
            visible = showCopyAction &&
                !message.isStreaming &&
                message.content.isNotBlank() &&
                revealComplete,
            enter = fadeIn(tween(160)) + expandVertically(tween(160)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(120)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 抵消按钮的居中留白，与工作过程标题图标共用左侧中心线。
                    .offset(x = -AnswerActionCenterOffset)
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnswerActionButton(
                    icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_answer,
                    ),
                    onClick = {
                        @Suppress("DEPRECATION")
                        clipboardManager.setText(AnnotatedString(displayContent))
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        copied = true
                    },
                    tint = if (copied) MiuixTheme.colorScheme.primary else null,
                )
                IconButton(
                    onClick = { showSelectionCopy = true },
                    minWidth = 30.dp,
                    minHeight = 30.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TextFields,
                        contentDescription = stringResource(R.string.selection_copy_entry),
                        modifier = Modifier.size(15.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f),
                    )
                }
                IconButton(
                    onClick = { showTranslation = true },
                    minWidth = 30.dp,
                    minHeight = 30.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = stringResource(R.string.chat_translate),
                        modifier = Modifier.size(15.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f),
                    )
                }
                IconButton(
                    onClick = { onRate(true) },
                    minWidth = 30.dp,
                    minHeight = 30.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbUp,
                        contentDescription = stringResource(R.string.chat_rate_up),
                        modifier = Modifier.size(15.dp),
                        tint = if (messageRating == true) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f),
                    )
                }
                IconButton(
                    onClick = { onRate(false) },
                    minWidth = 30.dp,
                    minHeight = 30.dp,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ThumbDown,
                        contentDescription = stringResource(R.string.chat_rate_down),
                        modifier = Modifier.size(15.dp),
                        tint = if (messageRating == false) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f),
                    )
                }
                if (allowSpeech) SpeechReadAloudButton(message.id, message.content)
                if (showMessageActions) {
                    if (message.characterEditable) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.chat_edit_character_reply),
                            onClick = onEdit,
                            enabled = messageActionsEnabled,
                        )
                    }
                    TooltipBox(
                        text = regenerateTooltip ?: stringResource(R.string.ui_regenerate_2e1905),
                        enabled = messageActionsEnabled,
                    ) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = regenerateContentDescription
                                ?: stringResource(R.string.ui_regenerate_reply_84a7d9),
                            onClick = onRegenerate,
                            enabled = messageActionsEnabled,
                        )
                    }
                    if (onRegenerateWithModel != null) {
                        TooltipBox(
                            text = stringResource(R.string.chat_regenerate_with_model),
                            enabled = messageActionsEnabled,
                        ) {
                            AnswerActionButton(
                                icon = Icons.Rounded.SwapHoriz,
                                contentDescription = stringResource(R.string.chat_regenerate_with_model),
                                onClick = onRegenerateWithModel,
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    if (message.content.isNotBlank()) {
                        TooltipBox(
                            text = stringResource(R.string.chat_action_quote_follow_up),
                            enabled = messageActionsEnabled,
                        ) {
                            AnswerActionButton(
                                icon = Icons.Rounded.FormatQuote,
                                contentDescription = stringResource(R.string.chat_action_quote_follow_up),
                                onClick = { AgentInputDrafts.inject(buildQuoteFollowUpDraft(message.content)) },
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    TooltipBox(text = stringResource(R.string.ui_delete_3755f5), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = Icons.Rounded.Delete,
                            contentDescription = stringResource(R.string.ui_delete_this_conversation_3f351b),
                            onClick = onDelete,
                            enabled = messageActionsEnabled,
                        )
                    }
                    val showCandidateSwitcher = message.characterEditable && message.candidateCount > 1
                    val timestampLabel = remember(message.createdAt, showMessageTime) {
                        if (showMessageTime) formatMessageTimestamp(message.createdAt) else null
                    }
                    if (onFork != null || timestampLabel != null) {
                        // 候选切换器也要抢同一段右侧留白，两者同时出现时不重复占位。
                        if (!showCandidateSwitcher) Spacer(Modifier.weight(1f))
                        onFork?.let { fork ->
                            TooltipBox(text = stringResource(R.string.action_new_branch), enabled = messageActionsEnabled) {
                                AnswerActionButton(
                                    icon = Icons.Rounded.AccountTree,
                                    contentDescription = stringResource(R.string.action_new_branch),
                                    onClick = fork,
                                    enabled = messageActionsEnabled,
                                )
                            }
                        }
                        if (timestampLabel != null) {
                            MessageTimestampLabel(message.createdAt, Modifier.padding(start = 6.dp, end = 2.dp))
                        }
                    }
                    if (message.characterEditable && message.candidateCount > 1) {
                        Spacer(Modifier.weight(1f))
                        CandidateSwitcher(
                            selected = message.selectedCandidate,
                            count = message.candidateCount,
                            enabled = messageActionsEnabled,
                            onSelect = onSelectCandidate,
                        )
                    }
                }
            }
        }

        AgentUsageBadge(
            usage = message.usage,
            visible = message.content.isNotBlank(),
            streamingContent = message.content.takeIf { message.isStreaming },
        )
        }
    }
}

/**
 * 回答下方的用量小字：生成速度 · 总耗时 · 输出 token。
 * 数据来自 [TokenUsageUi]，缺哪项就不显示哪项，全缺时整行不占位。
 *
 * 流式期间还没有服务商用量时按已流出字符估算（`≈N tok`），让计数逐步往上走；
 * 回合结束拿到真实 usage 后直接换成精确值，估算行随之消失。
 */
@Composable
private fun AgentUsageBadge(
    usage: TokenUsageUi?,
    visible: Boolean,
    streamingContent: String? = null,
) {
    if (!visible) return
    val estimate = streamingContent?.takeIf { it.isNotEmpty() && usage?.outputTokens == null }
        ?.let(::estimatedStreamingTokens)
    if (usage == null && estimate == null) return
    val tps = usage?.generationTokensPerSecond ?: usage?.averageTokensPerSecond
    val seconds = usage?.requestDurationMs?.takeIf { it > 0 }?.div(1000.0)
    val label = buildString {
        tps?.let { append(String.format(java.util.Locale.US, "%.1f tok/s", it)) }
        seconds?.let {
            if (isNotEmpty()) append(" · ")
            append(String.format(java.util.Locale.US, "%.1fs", it))
        }
        usage?.outputTokens?.takeIf { it > 0 }?.let {
            if (isNotEmpty()) append(" · ")
            append(it).append(" tok")
        }
        estimate?.let {
            if (isNotEmpty()) append(" · ")
            append('≈').append(it).append(" tok")
        }
    }
    if (label.isEmpty()) return
    // 小字只放得下「速度 · 耗时 · 输出」；点一下展开缓存命中、首 token、工具耗时等完整数字。
    var showDetail by remember(usage) { mutableStateOf(false) }
    Text(
        text = label,
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
        modifier = Modifier
            .padding(top = 2.dp, start = 2.dp)
            .clickable { showDetail = true },
    )
    // 行只随用量变化重算：每条回答的徽标在流式期间会频繁重组，没必要每次都重建一份明细。
    val detailRows = remember(usage, estimate) { usageDetailRows(usage, estimate) }
    MessageUsageDialog(
        show = showDetail,
        rows = detailRows,
        onDismiss = { showDetail = false },
    )
}

/** 开场白消息由开始对话时写入，标识前缀与写入方保持一致。 */
private const val GreetingMessagePrefix = "greeting-"

/**
 * 流式估算用的字符/Token 比，与 [io.github.mangi.eta.agent.model.LiveTokenUsageTracker] 的
 * `CHARS_PER_TOKEN` 保持同一口径，避免两处估算给出互相矛盾的数。
 */
private const val LiveCharsPerToken = 4

/** 流式回答还没有服务商用量时，按已流出字符向上取整估算输出 token（纯 ASCII 口径）。 */
internal fun estimatedStreamingTokens(charCount: Int): Int =
    if (charCount <= 0) 0 else (charCount + LiveCharsPerToken - 1) / LiveCharsPerToken

/**
 * 同上，但按内容估算：中日韩、全角符号与 emoji 一个字符约占一个 token，
 * 其余字符维持 4 字符/token。
 *
 * 只按字符数除以 4 会把中文答案低估到四分之一——中文用户看到的 `≈N tok`
 * 会长时间停在个位数，而实际输出已经几百 token。
 */
internal fun estimatedStreamingTokens(text: CharSequence?): Int {
    if (text.isNullOrEmpty()) return 0
    var wide = 0
    var narrow = 0
    var index = 0
    while (index < text.length) {
        val code = text[index].code
        when {
            Character.isHighSurrogate(text[index]) && index + 1 < text.length -> {
                // 代理对（emoji 等）整体按一个宽字符计，避免劈成两半后算成半 token。
                wide++
                index += 2
                continue
            }
            code in 0x1100..0x11FF || // 谚文字母
                code in 0x2E80..0x303F || // 中日韩部首与标点
                code in 0x3040..0x30FF || // 平假名 / 片假名
                code in 0x3400..0x4DBF || // 扩展 A
                code in 0x4E00..0x9FFF || // 基本汉字
                code in 0xA000..0xA4CF || // 彝文
                code in 0xAC00..0xD7AF || // 谚文音节
                code in 0xF900..0xFAFF || // 兼容汉字
                code in 0xFE30..0xFE4F || // 兼容标点
                code in 0xFF00..0xFF60 || // 全角
                code in 0xFFE0..0xFFE6 -> wide++
            else -> narrow++
        }
        index++
    }
    return wide + (narrow + LiveCharsPerToken - 1) / LiveCharsPerToken
}

/**
 * 角色回复的署名行：小头像加角色名，开场白额外标注“故事开始”。
 * 正文保持与普通回答同宽，避免为头像缩进后长段落在窄屏上过于拥挤。
 */
@Composable
private fun CharacterReplyHeader(character: RoleplayChatUi, isGreeting: Boolean) {
    Row(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EtaGradientRing(modifier = Modifier.size(32.dp)) {
            CharacterAvatar(
                name = character.characterName,
                avatarPath = character.avatarPath,
                size = 28.dp,
                shape = CircleShape,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = character.characterName,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isGreeting) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.chat_character_story_start),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.1f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** 思考卡片与运行记录等全宽描边卡片共用的圆角与描边强度，相邻时轮廓一致。 */
private val ChatCardCorner = 12.dp
private const val ChatCardOutlineAlpha = 0.5f

/** 回答操作按钮的触控尺寸；行整体左移半个尺寸减去图标半宽，使图标落在工作过程图标的中心线上。 */
internal val AnswerActionSize = 36.dp
private val AnswerActionCenterOffset = 11.dp

/** 回答下方的轻量操作：图标显式着色，因此禁用态需要自己换成禁用色，否则看起来仍可点。 */
@Composable
internal fun AnswerActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        minWidth = AnswerActionSize,
        minHeight = AnswerActionSize,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(16.dp),
            tint = when {
                !enabled -> MiuixTheme.colorScheme.disabledOnSurface
                tint != null -> tint
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.75f)
            },
        )
    }
}

@Composable
private fun CandidateSwitcher(
    selected: Int,
    count: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 2.dp),
    ) {
        AnswerActionButton(
            icon = Icons.Rounded.ChevronLeft,
            contentDescription = stringResource(R.string.chat_previous_candidate),
            onClick = { onSelect(selected - 1) },
            enabled = enabled && selected > 0,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = "${selected + 1}/$count",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 28.dp),
        )
        AnswerActionButton(
            icon = Icons.Rounded.ChevronRight,
            contentDescription = stringResource(R.string.chat_next_candidate),
            onClick = { onSelect(selected + 1) },
            enabled = enabled && selected < count - 1,
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

// ── 思考过程 ─────────────────────────────────────────────────────────

@Composable
internal fun ThinkingRow(
    message: ThinkingMessageUi,
    retainedStreamingState: StreamingMarkdownState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    // null 表示跟随思考生命周期；用户点过之后只认手动选择。
    var manualExpanded by rememberSaveable(message.id) { mutableStateOf<Boolean?>(null) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: remember(message.id) { StreamingMarkdownState() }
    } else {
        null
    }
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(message.content)
    // 展开态必须在组合期同步推导：若经 LaunchedEffect 晚一帧收起，思考结束的那一帧尾部窗口
    // 已解除而正文仍展开，会以全文高度闪现一帧，再从该高度执行收起动画。
    val expanded = manualExpanded ?: message.isStreaming
    // 自动模式下高度上限覆盖到收起动画结束，退出过程不会先撑开再收拢。
    val tailWindow = manualExpanded == null

    val pulseAlpha = rememberActivePulse(
        active = message.isStreaming,
        label = "thinking_pulse",
    )

    // compact 模式渲染在工作过程时间线内，节点徽章已承担图标，这里只保留文字与展开控制。
    val containerModifier = if (compact) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .squircleSurface(
                color = MiuixTheme.colorScheme.surface,
                cornerRadius = ChatCardCorner,
            )
            .squircleBorder(
                width = 0.5.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = ChatCardOutlineAlpha),
                cornerRadius = ChatCardCorner,
            )
    }

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    // 尾部窗口下点击视为要看全文，保持展开并放开高度限制。
                    manualExpanded = (tailWindow && expanded) || !expanded
                }
                .then(
                    if (compact) {
                        Modifier.heightIn(min = WorkRowHeight)
                    } else {
                        Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) {
                Icon(
                    imageVector = Icons.Rounded.Lightbulb,
                    contentDescription = null,
                    modifier = Modifier
                        .size(15.dp)
                        .graphicsLayer(alpha = if (message.isStreaming) pulseAlpha else 1f),
                    tint = if (message.isStreaming) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            ShimmerText(
                active = message.isStreaming,
                text = if (message.isStreaming) {
                    stringResource(R.string.reasoning_in_progress)
                } else {
                    message.elapsedSeconds?.takeIf { it > 0 }?.let { seconds ->
                        pluralStringResource(
                            R.plurals.reasoning_completed_seconds,
                            seconds,
                            seconds,
                        )
                    } ?: stringResource(R.string.reasoning_completed)
                },
                style = MiuixTheme.textStyles.body2,
                color = if (message.isStreaming) {
                    MiuixTheme.colorScheme.onSurface
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                modifier = Modifier.weight(1f, fill = !compact),
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.reasoning_collapse else R.string.reasoning_expand,
                ),
                modifier = Modifier.padding(start = 4.dp, end = if (compact) 8.dp else 0.dp),
            )
        }

        AnimatedVisibility(visible = expanded && message.content.isNotBlank()) {
            CompositionLocalProvider(LocalMarkdownMessageId provides message.id) {
            Column {
                if (!compact) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .height(0.5.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    )
                }
                val contentModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) 0.dp else 12.dp,
                        end = if (compact) 8.dp else 12.dp,
                        top = if (compact) 0.dp else 8.dp,
                        bottom = if (compact) 8.dp else 12.dp,
                    )
                if (streamingState != null &&
                    (message.isStreaming || completedDocument == null || tailWindow)
                ) {
                    ThinkingTailWindow(
                        enabled = tailWindow,
                        modifier = contentModifier,
                    ) {
                        StreamingMarkdown(
                            state = streamingState,
                            content = message.content,
                            isStreaming = message.isStreaming,
                            tone = MarkdownTone.Thinking,
                        )
                    }
                } else {
                    StaticMarkdown(
                        content = message.content,
                        tone = MarkdownTone.Thinking,
                        parsed = completedDocument,
                        modifier = contentModifier,
                    )
                }
            }
            }
        }
    }
}

/**
 * 进行中的思考只露出最近几行：内容按底部对齐超出部分向上裁掉，顶部渐隐提示还有更早内容。
 * 高度封顶后增量不再推高工作过程卡片，列表也不必随每次思考快照重新跟底。
 */
@Composable
private fun ThinkingTailWindow(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val maxHeight = with(LocalDensity.current) {
        (THINKING_TAIL_WINDOW_LINES * THINKING_LINE_HEIGHT_SP).sp.toDp()
    }
    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .clipToBounds()
            // 离屏合成只覆盖这块有界区域，用于让渐隐遮罩作用在文字 alpha 上。
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (size.height >= maxHeight.toPx() - 1f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.35f to Color.Black,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(align = Alignment.Bottom, unbounded = true),
        ) {
            content()
        }
    }
}

private const val THINKING_TAIL_WINDOW_LINES = 4

// ── 工具摘要 ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolSummaryInline(
    message: ToolSummaryMessageUi,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 10.dp else 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        message.tools.forEach { tool ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = iconForTool(tool),
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = toolDisplayName(tool),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
            }
        }
    }
}

// ── 建议语 ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChipsRow(
    message: SuggestionChipsMessageUi,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        message.prompts.forEach { prompt ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .border(
                        0.5.dp,
                        MiuixTheme.colorScheme.outline.copy(alpha = 0.55f),
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onSuggestionClick(prompt) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = MiuixTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = prompt,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** 翻译状态：loading / done / error；language 为目标语言标签（"auto" 表示跟随系统）。 */
private data class TranslationState(
    val status: String,
    val text: String,
    val language: String,
)

/**
 * AI 翻译面板：选目标语言 → 用当前模型直连翻译（无工具）→ 结果可整段复制。
 * 翻译走 [io.github.mangi.eta.agent.model.AgentTextCompleter] 的 REPLY_REWRITE 通道，
 * 不经过 AgentLoop，因此不会触发工具调用或改写会话。
 */
@Composable
private fun TranslationResultDialog(
    text: String,
    onTranslate: suspend (text: String, targetLanguage: String) -> String,
    initialLanguage: String? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    var state by remember { mutableStateOf<TranslationState?>(null) }
    val languageTags = listOf("auto", "zh", "en", "ja")
    var selectedLanguage by remember {
        mutableStateOf(initialLanguage?.takeIf { it in languageTags } ?: "auto")
    }
    var copied by remember { mutableStateOf(false) }
    val languages = listOf(
        "auto" to R.string.chat_translate_lang_auto,
        "zh" to R.string.chat_translate_lang_zh,
        "en" to R.string.chat_translate_lang_en,
        "ja" to R.string.chat_translate_lang_ja,
    )
    // 协程体内不能调用 @Composable 函数，失败兜底文案在这里先取好。
    val translateFailedMessage = stringResource(R.string.chat_translate_failed)
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    EtaWindowDialog(
        show = true,
        title = stringResource(R.string.chat_translate_title),
        summary = stringResource(R.string.chat_translate_hint),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                languages.forEach { (tag, resId) ->
                    val selected = selectedLanguage == tag
                    EtaTextButton(
                        text = stringResource(resId),
                        onClick = {
                            if (state?.status == "loading") return@EtaTextButton
                            selectedLanguage = tag
                            state = null
                            copied = false
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            EtaTextButton(
                text = stringResource(R.string.chat_translate),
                onClick = {
                    scope.launch {
                        state = TranslationState("loading", "", selectedLanguage)
                        copied = false
                        runCatching { onTranslate(text, selectedLanguage) }
                            .onSuccess { result ->
                                state = TranslationState("done", result, selectedLanguage)
                            }
                            .onFailure { error ->
                                state = TranslationState(
                                    "error",
                                    error.message?.takeIf { it.isNotBlank() } ?: translateFailedMessage,
                                    selectedLanguage,
                                )
                            }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            state?.let { current ->
                when (current.status) {
                    "loading" -> Text(
                        text = stringResource(R.string.chat_translate_loading),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    "error" -> Text(
                        text = current.text,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                    )
                    else -> {
                        SelectionContainer {
                            Text(
                                text = current.text,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            EtaTextButton(
                                text = stringResource(
                                    if (copied) R.string.chat_translate_copied
                                    else R.string.chat_translate_copy,
                                ),
                                onClick = {
                                    @Suppress("DEPRECATION")
                                    clipboardManager.setText(AnnotatedString(current.text))
                                    copied = true
                                },
                            )
                        }
                    }
                }
            }
            EtaTextButton(
                text = stringResource(R.string.action_close),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 划选引用追问：把一条消息正文裁成短块引用，灌进输入框草稿，
 * 供用户在其后直接接着提问。每行前缀 `> ` 做 Markdown 块引用，
 * 整体超出 [maxChars] 时截断并附省略号。
 */
internal fun buildQuoteFollowUpDraft(content: String, maxChars: Int = 600): String {
    val text = content.trim()
    if (text.isEmpty()) return ""
    val quoted = text.lines().joinToString("\n") { "> " + it }
    val clipped = if (quoted.length <= maxChars) quoted else quoted.substring(0, maxChars).trimEnd() + "…"
    return "$clipped\n"
}
