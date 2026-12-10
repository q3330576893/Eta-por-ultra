package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主页液态玻璃场景的共享 backdrop。
 *
 * 与既有 `TopBarBackdrop`（走顶栏 texture/progressive blur）不同，这里的 backdrop
 * 只用于首页胶囊、标题与底部输入栏的**同一块**实时折射采样，让它们能一起折射
 * 下方滚动的消息卡与自定义壁纸。FlatMinimal 模式下调用方不会创建这些 backdrop，
 * 也就不存在离屏采样开销。
 */
internal val LocalGlassPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalChatWallpaperBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalGlassSceneBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Composable
internal fun rememberGlassBackdrop(
    containerColor: Color = MiuixTheme.colorScheme.surface,
): LayerBackdrop? {
    if (!isRuntimeShaderSupported()) return null
    return rememberLayerBackdrop {
        drawRect(containerColor)
        drawContent()
    }
}

internal fun Modifier.captureGlassBackdrop(backdrop: Backdrop?): Modifier =
    if (backdrop == null) this else {
        when (backdrop) {
            is LayerBackdrop -> layerBackdrop(backdrop)
            else -> this
        }
    }

@Composable
internal fun currentGlassOverlayBackdrop(): Backdrop? =
    LocalGlassSceneBackdrop.current ?: LocalGlassPageBackdrop.current
