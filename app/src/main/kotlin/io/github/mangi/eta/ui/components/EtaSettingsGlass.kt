package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalBlurEnabled
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Settings descendants share one material context; other cards retain their own surface. */
internal val LocalSettingsGlassActive = staticCompositionLocalOf { false }

@Immutable
internal data class EtaSettingsGlassPalette(
    val background: Color,
    val surfaceTint: Color,
    val emphasizedTint: Color,
    val fallbackSurface: Color,
    val outline: Color,
    val shadow: Color,
    val onSurface: Color,
    val secondaryText: Color,
)

private data class SettingsGlassContext(
    val backdrop: LayerBackdrop?,
    val palette: EtaSettingsGlassPalette,
)

private val LocalSettingsGlassContext = staticCompositionLocalOf<SettingsGlassContext?> { null }

@Composable
internal fun etaSettingsGlassPalette(): EtaSettingsGlassPalette {
    LocalSettingsGlassContext.current?.let { return it.palette }
    val colors = MiuixTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    return EtaSettingsGlassPalette(
        background = colors.background,
        surfaceTint = colors.surface.copy(alpha = 0.94f),
        emphasizedTint = colors.surface.copy(alpha = 0.98f),
        fallbackSurface = colors.surface.copy(alpha = 1f),
        outline = colors.onSurface.copy(alpha = if (dark) 0.10f else 0.06f),
        shadow = Color.Black.copy(alpha = if (dark) 0.12f else 0.04f),
        onSurface = colors.onSurface,
        secondaryText = colors.onSurfaceVariantSummary,
    )
}

/** Only the neutral background is sampled. Text and nested cards never enter the backdrop. */
@Composable
internal fun EtaSettingsGlassPage(content: @Composable () -> Unit) {
    if (LocalSettingsGlassActive.current) {
        content()
        return
    }
    val palette = etaSettingsGlassPalette()
    val blurEnabled = LocalBlurEnabled.current && isRuntimeShaderSupported()
    val backdrop = if (blurEnabled) rememberLayerBackdrop { drawContent() } else null
    CompositionLocalProvider(
        LocalSettingsGlassActive provides true,
        LocalSettingsGlassContext provides SettingsGlassContext(backdrop, palette),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .background(palette.background),
            )
            content()
        }
    }
}

/** Soft separation, not a tinted decorative layer; the blur preference remains effective. */
@Composable
internal fun Modifier.etaSettingsGlass(
    shape: Shape = RoundedCornerShape(EtaDesign.Radius.LG),
    emphasized: Boolean = false,
): Modifier {
    val context = LocalSettingsGlassContext.current ?: return this
    val palette = context.palette
    val material = if (context.backdrop != null) {
        Modifier.textureBlur(
            backdrop = context.backdrop,
            shape = shape,
            blurRadius = if (emphasized) 24f else 16f,
            colors = BlurColors(
                blendColors = listOf(BlendColorEntry(if (emphasized) palette.emphasizedTint else palette.surfaceTint)),
            ),
        )
    } else {
        Modifier.background(palette.fallbackSurface, shape)
    }
    return this
        .shadow(
            elevation = if (emphasized) 2.dp else 1.dp,
            shape = shape,
            clip = false,
            ambientColor = palette.shadow,
            spotColor = palette.shadow,
        )
        .clip(shape)
        .then(material)
        .border(width = 0.5.dp, color = palette.outline, shape = shape)
}

/** Navigation uses the same surface without a second card boundary or shadow. */
@Composable
internal fun EtaSettingsGlassNavigation(content: @Composable () -> Unit) {
    val context = LocalSettingsGlassContext.current
    if (context == null) {
        content()
        return
    }
    val modifier = if (context.backdrop != null) {
        Modifier.textureBlur(
            backdrop = context.backdrop,
            shape = RectangleShape,
            blurRadius = 20f,
            colors = BlurColors(blendColors = listOf(BlendColorEntry(context.palette.surfaceTint))),
        )
    } else {
        Modifier.background(context.palette.fallbackSurface)
    }
    Box(modifier) { content() }
}
