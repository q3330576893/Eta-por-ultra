package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Compose 聊天区的轻量视觉基元。主题色和中性表面跟随动态色、黑色模式及用户强调色；
 * 这里不承载交互状态，所有动态行为由具体组件管理。
 */
internal object EtaChatVisuals {

    /** 单一主题主色，用于保留现有调用点并响应动态色与用户强调色。 */
    @Composable
    fun gradient(alpha: Float = 1f): Brush = Brush.linearGradient(
        colors = listOf(
            MiuixTheme.colorScheme.primary.copy(alpha = alpha),
            MiuixTheme.colorScheme.primary.copy(alpha = alpha),
        ),
    )

    /** 次级强调沿用同一主题主色，不再叠加第二组色盘。 */
    @Composable
    fun coolGradient(alpha: Float = 1f): Brush = gradient(alpha)
}

/** 轻量中性描边：保留原调用 API 和形状，只表达边界。 */
@Composable
internal fun Modifier.gradientBorder(
    width: Dp,
    shape: Shape,
    alpha: Float = 1f,
): Modifier = border(width, MiuixTheme.colorScheme.outline.copy(alpha = 0.5f * alpha), shape)

/** 用户气泡以一层低对比主题色区分，避免多色渐变水洗。 */
@Composable
internal fun Modifier.userBubbleTint(): Modifier {
    val tint = MiuixTheme.colorScheme.primary.copy(alpha = 0.04f)
    return drawBehind { drawRect(color = tint) }
}

/** 聚焦时显示清楚、克制的主题色边界，不绘制光晕。 */
@Composable
internal fun Modifier.focusGlow(
    progress: Float,
    radius: Dp = EtaDesign.Radius.MD,
): Modifier {
    val focusColor = MiuixTheme.colorScheme.primary.copy(alpha = 0.18f * progress)
    return drawWithContent {
        drawContent()
        if (progress > 0f) {
            drawRoundRect(
                color = focusColor,
                topLeft = androidx.compose.ui.geometry.Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(radius.toPx()),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}

/** 顶栏下方的细中性分隔线，用边界组织内容，不额外制造强调色。 */
@Composable
internal fun EtaBrandDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.38f)),
    )
}

/** 聊天空状态的静态主题标记：用清楚的圆环和实心中心替代旋转光效。 */
@Composable
internal fun EtaBrandHero(modifier: Modifier = Modifier) {
    val accent = MiuixTheme.colorScheme.primary
    val outline = MiuixTheme.colorScheme.outline.copy(alpha = 0.58f)
    Box(
        modifier = modifier.drawBehind {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = min(cx, cy) * 0.62f
            drawCircle(
                color = outline,
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = accent.copy(alpha = 0.10f),
                radius = radius * 0.68f,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = accent,
                radius = radius * 0.22f,
                center = Offset(cx, cy),
            )
        },
    )
}

/** 轻量主题色环标识，不添加渐变、柔光或额外运动。 */
@Composable
internal fun EtaGradientRing(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val accent = MiuixTheme.colorScheme.primary.copy(alpha = 0.72f)
    Box(
        modifier = modifier.drawBehind {
            drawCircle(
                color = accent,
                radius = min(size.width, size.height) / 2f,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        },
        contentAlignment = Alignment.Center,
    ) { content() }
}
