package io.github.mangi.eta.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Eta 原生设计基础：安静的表面、清楚的层级与一致的触控尺寸。
 *
 * 共用组件与页面使用同一组数值。界面颜色优先读取 Miuix 语义色，保留用户动态配色、
 * 明暗主题和缩放；此处品牌色仅供无法读取组合环境的静态绘制使用。
 */
internal object EtaDesign {

    /** 卡片与控件使用相邻的圆角层级；胶囊只用于状态和紧凑选择。 */
    object Radius {
        val XS: Dp = 8.dp
        val SM: Dp = 12.dp
        val MD: Dp = 16.dp
        val LG: Dp = 20.dp
        val XL: Dp = 24.dp
        val Capsule: Dp = 50.dp
    }

    /** 8dp 基准的间距节奏。 */
    object Space {
        val XS: Dp = 4.dp
        val SM: Dp = 8.dp
        val MD: Dp = 12.dp
        val LG: Dp = 16.dp
        val XL: Dp = 24.dp
        val XXL: Dp = 32.dp
        val EmptyStateVertical: Dp = 40.dp
    }

    /** 有意图的动效：快进快出，强调层用慢速缓动。 */
    object Motion {
        const val FAST_MS = 120
        const val MEDIUM_MS = 220
        const val SLOW_MS = 350
        val Standard: Easing = FastOutSlowInEasing

        fun <T> fast(): AnimationSpec<T> = tween(FAST_MS, easing = Standard)
        fun <T> medium(): AnimationSpec<T> = tween(MEDIUM_MS, easing = Standard)
        fun <T> slow(): AnimationSpec<T> = tween(SLOW_MS, easing = Standard)
    }

    /** 通用组件尺寸。 */
    object Size {
        val IconSm: Dp = 20.dp
        val Icon: Dp = 24.dp
        val IconLg: Dp = 32.dp
        val RowMinHeight: Dp = 56.dp
        val ButtonMinHeight: Dp = 48.dp
        val CardMinHeight: Dp = 136.dp
        val DividerThickness: Dp = 0.33.dp
    }

    /** 卡片内边距，统一节奏。 */
    object Insets {
        val Card = PaddingValues(Space.LG)
        val ScreenHorizontal = Space.LG
        val GroupBottom = Space.LG
    }

    /** 静态品牌色保持同一蓝色家族；旧属性兼容现有绘制调用。 */
    object Brand {
        val Indigo = Color(0xFF3482FF)
        val Violet = Indigo
        val Magenta = Indigo
        val Cyan = Color(0xFF78AAFF)
        val Gradient = listOf(Indigo, Indigo)
        val CoolGradient = listOf(Cyan, Indigo)
        const val GlowAlpha = 0.08f
        const val GlassAlpha = 0.94f
    }
}
