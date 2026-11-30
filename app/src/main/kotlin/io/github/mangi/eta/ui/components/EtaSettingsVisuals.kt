package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.BuildConfig
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Kept as brushes for existing drawing APIs; a single accent replaces decorative gradients. */
internal fun etaBrandBrush(color: Color = EtaDesign.Brand.Indigo): Brush = SolidColor(color)
internal fun etaCoolBrush(color: Color = EtaDesign.Brand.Indigo): Brush = SolidColor(color.copy(alpha = 0.85f))

/** A quiet icon surface retains the row's original geometry and alignment. */
internal fun Modifier.etaIconBackdrop(tint: Color, enabled: Boolean): Modifier = drawBehind {
    val grow = 4.dp.toPx()
    drawRoundRect(
        color = tint.copy(alpha = if (enabled) 0.08f else 0.04f),
        topLeft = Offset(-grow, -grow),
        size = Size(size.width + grow * 2, size.height + grow * 2),
        cornerRadius = CornerRadius(8.dp.toPx()),
    )
}

@Composable
internal fun EtaStarCoreDot(modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).clip(CircleShape).background(MiuixTheme.colorScheme.primary))
}

/** Compatibility name for the existing section marker; colour follows the active theme. */
@Composable
internal fun EtaGradientAccentBar(modifier: Modifier = Modifier) {
    Box(
        modifier.size(width = 3.dp, height = 14.dp)
            .clip(RoundedCornerShape(1.5.dp))
            .background(MiuixTheme.colorScheme.primary),
    )
}

/** A compact identity block with readable metadata; its height follows system font scaling. */
@Composable
internal fun EtaBrandHeroCard(modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth()
            .padding(horizontal = EtaPreferenceDefaults.SidePadding, vertical = EtaDesign.Space.SM)
            .etaSettingsGlass(shape = RoundedCornerShape(EtaDesign.Radius.LG))
            .padding(EtaDesign.Space.LG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Canvas(
            Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(colors.primary),
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = colors.onPrimary,
                radius = size.minDimension * 0.25f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()),
            )
            drawCircle(colors.onPrimary, radius = size.minDimension * 0.065f, center = center)
        }
        Spacer(Modifier.width(EtaDesign.Space.LG))
        Column(Modifier.weight(1f)) {
            Text(
                "Eta Ultra",
                modifier = Modifier.fillMaxWidth(),
                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
                color = colors.onSurface,
            )
            Spacer(Modifier.height(EtaDesign.Space.XS))
            Text(
                text = androidx.compose.ui.res.stringResource(io.github.mangi.eta.R.string.settings_glass_tagline),
                modifier = Modifier.fillMaxWidth(),
                fontSize = 14.sp,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(EtaDesign.Space.SM))
            Text("v${BuildConfig.VERSION_NAME}", modifier = Modifier.fillMaxWidth(), fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        }
    }
}
