package io.github.mangi.eta.ui.components

import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Switch
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextAlign
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButtonColors
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

internal object EtaControlDefaults {
    val ButtonCornerRadius = EtaDesign.Radius.MD
    val ButtonMinHeight = EtaDesign.Size.ButtonMinHeight
    val ButtonPadding = PaddingValues(horizontal = EtaDesign.Space.LG, vertical = 10.dp)
    val DialogInsideMargin = DpSize(24.dp, 24.dp)
    val DialogOutsideMargin = DpSize(16.dp, 16.dp)
}

@Composable
internal fun EtaTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = EtaControlDefaults.ButtonCornerRadius,
    minWidth: Dp = ButtonDefaults.MinWidth,
    minHeight: Dp = EtaControlDefaults.ButtonMinHeight,
    colors: TextButtonColors = ButtonDefaults.textButtonColors(),
    insideMargin: PaddingValues = EtaControlDefaults.ButtonPadding,
    textStyle: TextStyle? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = LocalIndication.current,
) {
    val nativeColors = remember(colors) {
        ButtonColors(colors.color, colors.disabledColor, colors.textColor, colors.disabledTextColor)
    }
    Button(
        onClick = onClick, modifier = modifier, enabled = enabled,
        cornerRadius = cornerRadius,
        minWidth = minWidth, minHeight = maxOf(EtaDesign.Size.ButtonMinHeight, minHeight),
        colors = nativeColors, insideMargin = insideMargin,
        interactionSource = interactionSource, indication = indication,
    ) {
        // A constrained intrinsic width keeps the label and its paragraph aligned at large font scales.
        Text(
            text = text,
            modifier = Modifier.width(IntrinsicSize.Max),
            style = textStyle ?: MiuixTheme.textStyles.button,
            color = if (enabled) colors.textColor else colors.disabledTextColor,
            textAlign = TextAlign.Center,
            softWrap = true,
            maxLines = Int.MAX_VALUE,
        )
    }
}

@Composable
internal fun EtaWindowDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    modifier: Modifier = Modifier,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    EtaPreferenceTheme {
        WindowDialog(
            show = show, title = title, summary = summary,
            modifier = if (LocalSettingsGlassActive.current) modifier.border(0.5.dp, etaSettingsGlassPalette().outline, RoundedCornerShape(EtaDesign.Radius.XL)) else modifier,
            backgroundColor = if (LocalSettingsGlassActive.current) etaSettingsGlassPalette().fallbackSurface else MiuixTheme.colorScheme.surfaceContainer,
            onDismissRequest = onDismissRequest, onDismissFinished = onDismissFinished,
            cornerRadius = EtaDesign.Radius.XL,
            insideMargin = EtaControlDefaults.DialogInsideMargin,
            outsideMargin = EtaControlDefaults.DialogOutsideMargin,
            maxWidth = DialogDefaults.MaxWidth,
            content = content,
        )
    }
}

@Composable
internal fun EtaOverlayDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    modifier: Modifier = Modifier,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    EtaPreferenceTheme {
        OverlayDialog(
            show = show, title = title, summary = summary,
            modifier = if (LocalSettingsGlassActive.current) modifier.border(0.5.dp, etaSettingsGlassPalette().outline, RoundedCornerShape(EtaDesign.Radius.XL)) else modifier,
            backgroundColor = if (LocalSettingsGlassActive.current) etaSettingsGlassPalette().fallbackSurface else MiuixTheme.colorScheme.surfaceContainer,
            onDismissRequest = onDismissRequest, onDismissFinished = onDismissFinished,
            cornerRadius = EtaDesign.Radius.XL,
            insideMargin = EtaControlDefaults.DialogInsideMargin,
            outsideMargin = EtaControlDefaults.DialogOutsideMargin,
            maxWidth = DialogDefaults.MaxWidth,
            content = content,
        )
    }
}

@Composable
internal fun EtaSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalSettingsGlassActive.current) {
        val progress by animateFloatAsState(
            targetValue = if (checked) 1f else 0f, animationSpec = EtaDesign.Motion.medium(), label = "settings_switch",
        )
        val colors = MiuixTheme.colorScheme
        val track = if (checked) colors.primary else colors.onSurfaceVariantSummary.copy(alpha = 0.26f)
        Canvas(
            modifier.size(51.dp, 48.dp).then(
                if (onCheckedChange != null) Modifier.toggleable(
                    value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange,
                ) else Modifier,
            ),
        ) {
            val h = 31.dp.toPx()
            val w = 51.dp.toPx()
            val x = (size.width - w) / 2f
            val y = (size.height - h) / 2f
            val a = if (enabled) 1f else 0.38f
            drawRoundRect(track.copy(alpha = track.alpha * a), Offset(x,y), Size(w,h), CornerRadius(h/2f))
            val radius = 13.5.dp.toPx()
            val visualProgress = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 1f - progress else progress
            val center = Offset(x + h/2f + (w-h)*visualProgress, y+h/2f)
            drawCircle(Color.Black.copy(alpha = 0.13f*a), radius, center + Offset(0f,1.dp.toPx()))
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFF0F3F8)), center = center, radius = radius), radius, center, alpha = a)
        }
        return
    }
    Switch(
    checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
    modifier = modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.constrainWidth(48.dp.roundToPx())
        val height = constraints.constrainHeight(48.dp.roundToPx())
        layout(width, height) {
            placeable.placeWithLayer((width - placeable.width) / 2, (height - placeable.height) / 2) {
                scaleX = 44.dp.toPx() / placeable.width.coerceAtLeast(1)
                scaleY = 24.dp.toPx() / placeable.height.coerceAtLeast(1)
            }
        }
    },
)
}
