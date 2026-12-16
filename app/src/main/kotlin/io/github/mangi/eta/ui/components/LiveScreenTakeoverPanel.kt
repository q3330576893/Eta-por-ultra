package io.github.mangi.eta.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天页「实时查看 / 接管手机屏幕」的 UI 组件层。
 *
 * 这里只负责显示与点击语义，不持有会话状态，也不做 frame / IPC 接线。
 */

/** 实时屏幕预览在聊天页的停靠位置。 */
internal enum class LiveScreenTakeoverPlacement {
    /** 手机竖屏：预览贴在输入框上方，占满聊天列宽。 */
    PHONE_ABOVE_INPUT,

    /** 平板横屏：预览贴右侧分栏，固定侧栏宽。 */
    TABLET_SIDE,
}

/** 平板宽度断点：窗口宽 ≥ 该值走右侧分栏。 */
internal const val LIVE_SCREEN_TABLET_MIN_WIDTH_DP: Int = 600

/**
 * 按聊天窗口宽度选择实时屏幕预览的停靠位置。
 *
 * 宽 ≥ 600dp → [LiveScreenTakeoverPlacement.TABLET_SIDE]，否则
 * [LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT]。当前只按宽度判定，
 * [screenHeightDp] 保留在签名里供调用方传入窗口的完整尺寸。
 */
@Suppress("UNUSED_PARAMETER")
internal fun resolveLiveScreenPlacement(
    screenWidthDp: Int,
    screenHeightDp: Int,
): LiveScreenTakeoverPlacement =
    if (screenWidthDp >= LIVE_SCREEN_TABLET_MIN_WIDTH_DP) {
        LiveScreenTakeoverPlacement.TABLET_SIDE
    } else {
        LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT
    }

/** placement 决定的尺寸：手机是贴输入框的横条，平板是右侧竖栏。 */
private fun Modifier.liveScreenTakeoverSizing(placement: LiveScreenTakeoverPlacement): Modifier =
    when (placement) {
        LiveScreenTakeoverPlacement.PHONE_ABOVE_INPUT ->
            this.fillMaxWidth().heightIn(min = 112.dp, max = 220.dp)

        LiveScreenTakeoverPlacement.TABLET_SIDE ->
            this.widthIn(min = 280.dp, max = 360.dp).heightIn(min = 220.dp, max = 480.dp)
    }

/**
 * 带尺寸策略的实时屏幕预览容器。
 *
 * 把 [content]（调用方提供的画面）放在一个按 [placement] 约束好尺寸的圆角面板里：
 * - [active] == false：整块可点，调用 [onRequestTakeover] 进入手动接管；
 * - [active] == true：画面上方浮出「返回对话」，调用 [onReturnToChat]。
 *
 * 这里不读取会话状态：是否 active、标题与提示文案都由调用方传入。
 */
@Composable
internal fun LiveScreenTakeoverPanel(
    placement: LiveScreenTakeoverPlacement,
    active: Boolean,
    title: String,
    hint: String,
    onRequestTakeover: () -> Unit,
    onReturnToChat: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val cornerRadius = if (placement == LiveScreenTakeoverPlacement.TABLET_SIDE) 24.dp else 18.dp
    val containerModifier = modifier
        .liveScreenTakeoverSizing(placement)
        .squircleBorder(
            width = 1.dp,
            color = MiuixTheme.colorScheme.outline.copy(alpha = 0.32f),
            cornerRadius = cornerRadius,
        )
        .squircleSurface(
            color = MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
            cornerRadius = cornerRadius,
        )
        .then(
            if (active) {
                Modifier
            } else {
                Modifier.clickable(role = Role.Button, onClick = onRequestTakeover)
            },
        )

    Box(modifier = containerModifier) {
        content()
        if (active) {
            LiveScreenTakeoverReturnOverlay(
                onReturnToChat = onReturnToChat,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            )
        } else {
            LiveScreenTakeoverEntryBar(
                title = title,
                hint = hint,
                onRequestTakeover = onRequestTakeover,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(8.dp),
            )
        }
    }
}

/** 没有画面内容时可直接作为 [LiveScreenTakeoverPanel] 的 content 使用的占位卡片。 */
@Composable
internal fun LiveScreenTakeoverPlaceholder(
    title: String,
    hint: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .squircleBorder(
                width = 1.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.35f),
                cornerRadius = 20.dp,
            )
            .squircleSurface(
                color = MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
                cornerRadius = 20.dp,
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = hint,
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontFamily = EtaMonospace,
        )
        Text(
            text = if (active) "正在接管屏幕" else "暂无实时画面 · 点击进入手动接管",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.primary,
            fontFamily = EtaMonospace,
            maxLines = 1,
        )
    }
}

/**
 * 无画面时的整块占位面板：布局与 [LiveScreenTakeoverPanel] 一致，内容换成
 * [LiveScreenTakeoverPlaceholder]。
 */
@Composable
internal fun LiveScreenTakeoverEmptyPanel(
    placement: LiveScreenTakeoverPlacement,
    active: Boolean,
    title: String,
    hint: String,
    onRequestTakeover: () -> Unit,
    onReturnToChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LiveScreenTakeoverPanel(
        placement = placement,
        active = active,
        title = title,
        hint = hint,
        onRequestTakeover = onRequestTakeover,
        onReturnToChat = onReturnToChat,
        modifier = modifier,
    ) {
        LiveScreenTakeoverPlaceholder(
            title = title,
            hint = hint,
            active = active,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun LiveScreenTakeoverEntryBar(
    title: String,
    hint: String,
    onRequestTakeover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .squircleSurface(
                color = MiuixTheme.colorScheme.surface.copy(alpha = 0.78f),
                cornerRadius = 14.dp,
            )
            .clickable(role = Role.Button, onClick = onRequestTakeover)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = hint,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "点击进入手动接管",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.primary,
            fontFamily = EtaMonospace,
            maxLines = 1,
        )
    }
}

@Composable
private fun LiveScreenTakeoverReturnOverlay(
    onReturnToChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .squircleSurface(
                color = MiuixTheme.colorScheme.primary.copy(alpha = 0.94f),
                cornerRadius = 14.dp,
            )
            .clickable(role = Role.Button, onClick = onReturnToChat)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "接管中",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onPrimary.copy(alpha = 0.82f),
            fontFamily = EtaMonospace,
        )
        Text(
            text = "返回对话",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.Medium,
            fontFamily = EtaMonospace,
        )
    }
}
