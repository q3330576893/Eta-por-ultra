package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.formatContextUsage
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 流式期间「估算输出 token」到输入栏 chip 的单槽中转。
 *
 * 为什么要绕这一圈：chip 的调用点在 `AgentChatInputBar`、展示用的 [AgentContextUsageUi]
 * 定义在 `ui/model`，这两处都不在本次改动的文件范围内；而用量投影
 * （`projectContextUsage`）与本文件同包。投影每次重算时把估算值写进这个快照状态，
 * chip 读它 —— 只有 chip 这一个作用域重组，[AgentContextUsageUi] 实例仍按上游
 * `remember` 复用，输入栏其余部分不跟着重组。
 *
 * 单槽就够：同一时刻只有一个聊天输入栏（`AgentHomeScreen` 只挂一个 `AgentChatBody`），
 * 换会话时新投影会先于 chip 组合执行并重写这里的值。
 * 语义上它只是「估算」，只用于让环在生成期间动起来；真实数值仍来自回合结束的 usage。
 */
internal object StreamingContextUsageEstimate {
    /** 当前流式回答的估算输出 token；没有流式正文、或已有实测输出用量时为 null。 */
    var outputTokens: Int? by mutableStateOf(null)
        private set

    /** 值没变时不写入：避免每帧多余的快照失效与重组。 */
    fun publish(estimatedOutputTokens: Int?) {
        if (outputTokens != estimatedOutputTokens) outputTokens = estimatedOutputTokens
    }
}

/**
 * 输入框里的上下文环。
 *
 * 只负责「显示用量 + 通知外部打开面板」：面板本身挂在输入框那一层（和内存 / Token 面板同层），
 * 这样三个面板的位置、展开方向完全一致，不会各自按自己的锚点算出不同的左缘。
 */
@Composable
internal fun AgentContextUsageButton(
    usage: AgentContextUsageUi,
    onOpenPanel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 流式期间投影每帧把估算输出 token 发布到这里的单槽状态：读它让环在生成中逐步长，
    // 而 usage 仍是上游 remember 出来的同一实例，输入栏其余部分不重组。
    val estimatedOutputTokens = StreamingContextUsageEstimate.outputTokens
    val liveUsage = withStreamingOutputEstimate(usage, estimatedOutputTokens)
    val progress = liveUsage.progress
    val progressColor = when {
        progress == null -> MiuixTheme.colorScheme.onSurfaceVariantActions
        progress >= 0.95f -> StatusError
        progress >= 0.80f -> StatusWarning
        else -> MiuixTheme.colorScheme.primary
    }
    val locale = LocalConfiguration.current.locales[0]
    val summary = formatContextUsage(
        usage = liveUsage,
        noUsageText = stringResource(R.string.context_no_previous_usage),
        noLimitText = stringResource(R.string.context_no_model_limit),
        locale = locale,
    )
    // 估算部分单独标出来（≈ 即估算口径，与回答下方那行小字同一写法）：
    // 上下文水位是「上一轮实测 + 本轮已流出字符换算」，不标会被当成服务商实测值。
    val estimateLabel = estimatedOutputTokens
        ?.takeIf { it > 0 }
        ?.let { " · ≈$it tok" }
        .orEmpty()
    val usageDescription = stringResource(
        R.string.context_usage_description,
        (summary + estimateLabel).replace('\n', ' '),
    )
    IconButton(
        onClick = onOpenPanel,
        minWidth = ChatInputActionSize,
        minHeight = ChatInputActionSize,
        modifier = modifier,
    ) {
        CircularProgressIndicator(
            progress = progress ?: 0f,
            colors = ProgressIndicatorDefaults.progressIndicatorColors(
                foregroundColor = progressColor,
                disabledForegroundColor = progressColor,
                backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
            ),
            strokeWidth = 2.5.dp,
            size = ChatInputActionIconSize,
            modifier = Modifier.semantics {
                contentDescription = usageDescription
            },
        )
    }
}
