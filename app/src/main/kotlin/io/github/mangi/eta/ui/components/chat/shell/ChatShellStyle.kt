package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.mangi.eta.data.model.ChatChromeStyle
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天主界面外壳渲染模式：
 * - [FlatMinimal]：极简扁平 ChatGPT 风格壳层（无毛玻璃采样，轻阴影 + 极细描边）
 * - [MiuixGlass]：保留上游 Miuix 玻璃与渐进模糊壳层，便于比对与随时回切
 *
 * 与 [ChatChromeStyle]（持久化枚举）一一对应，避免渲染层直接依赖 data 层枚举名。
 */
internal enum class ChatShellMode {
    FlatMinimal,
    MiuixGlass,
    ;

    companion object {
        fun from(style: ChatChromeStyle): ChatShellMode = when (style) {
            ChatChromeStyle.FLAT_MINIMAL -> FlatMinimal
            ChatChromeStyle.LIQUID_GLASS -> MiuixGlass
        }
    }
}

internal val LocalChatShellMode = staticCompositionLocalOf { ChatShellMode.FlatMinimal }

/** 当前生效的壳层模式：由持久化的外观设置派生，供壳层内部按需分支。 */
@Composable
internal fun rememberChatShellMode(): ChatShellMode {
    val style = LocalAppearanceSettings.current.chatChromeStyle
    return remember(style) { ChatShellMode.from(style) }
}

@Immutable
internal data class FlatChatPalette(
    val isDark: Boolean,
    val pageBackground: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val borderSubtle: Color,
    val shadowColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentBackground: Color,
    val accentForeground: Color,
    val disabledBackground: Color,
    val disabledForeground: Color,
)

@Composable
internal fun rememberFlatChatPalette(): FlatChatPalette {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val pureBlack = isDark && colors.surface == Color.Black
    return remember(isDark, pureBlack, colors.surface) {
        if (isDark) {
            FlatChatPalette(
                isDark = true,
                pageBackground = if (pureBlack) Color.Black else Color(0xFF121212),
                surfaceElevated = if (pureBlack) Color(0xFF18191C) else Color(0xFF1E1F22),
                surfaceMuted = if (pureBlack) Color(0xFF222328) else Color(0xFF26272B),
                borderSubtle = Color.White.copy(alpha = 0.10f),
                shadowColor = Color.Black.copy(alpha = 0.42f),
                textPrimary = Color(0xFFF2F2F2),
                textSecondary = Color(0xFF9A9AA6),
                accentBackground = Color(0xFFFFFFFF),
                accentForeground = Color(0xFF0D0D0D),
                disabledBackground = Color.White.copy(alpha = 0.08f),
                disabledForeground = Color.White.copy(alpha = 0.30f),
            )
        } else {
            FlatChatPalette(
                isDark = false,
                pageBackground = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceMuted = Color(0xFFF7F7F8),
                borderSubtle = Color.Black.copy(alpha = 0.08f),
                shadowColor = Color.Black.copy(alpha = 0.08f),
                textPrimary = Color(0xFF0D0D0D),
                textSecondary = Color(0xFF6E6E80),
                accentBackground = Color(0xFF0D0D0D),
                accentForeground = Color(0xFFFFFFFF),
                disabledBackground = Color.Black.copy(alpha = 0.06f),
                disabledForeground = Color.Black.copy(alpha = 0.28f),
            )
        }
    }
}
