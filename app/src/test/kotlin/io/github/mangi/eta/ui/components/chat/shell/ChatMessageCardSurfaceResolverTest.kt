package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.ui.graphics.Color
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatMessageSurfaceStyle
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消息材质解析规则的组合覆盖：背景类型 × 材质 × 不透明度 × 是否主动选过 × 深浅色。
 */
class ChatMessageCardSurfaceResolverTest {

    private fun settings(
        type: ChatBackgroundType = ChatBackgroundType.NONE,
        style: ChatMessageSurfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD,
        cardAlpha: Float = 0.92f,
        picked: Boolean = false,
    ) = ChatBackgroundSettings(
        type = type,
        surfaceStyle = style,
        cardAlpha = cardAlpha,
        userPickedSurface = picked,
    )

    // ── 老数据兼容：升级前后解析结果必须一致 ──────────────────────────────────

    @Test
    fun legacyUnpickedDefaultBackgroundDoesNotAddCard() {
        // 老版本落库：默认纯色 + 纯色卡片，且没有“主动选过”标记。
        for (isDark in listOf(false, true)) {
            assertNull(resolveChatMessageCardSurface(settings(picked = false), isDark))
            assertEquals(Color.Transparent, resolveChatMessageCardBorder(settings(picked = false), isDark))
        }
    }

    @Test
    fun legacyJsonWithoutPickedFlagDecodesToUnpicked() {
        val decoded = Json.decodeFromString<ChatBackgroundSettings>("{}")

        assertEquals(false, decoded.userPickedSurface)
        assertNull(resolveChatMessageCardSurface(decoded, isDark = false))
        assertNull(resolveChatMessageCardSurface(decoded, isDark = true))
    }

    @Test
    fun legacyUnpickedGradientStaysTransparent() {
        val unpickedGradient = settings(
            type = ChatBackgroundType.PRESET_GRADIENT,
            style = ChatMessageSurfaceStyle.SOLID_CARD,
            picked = false,
        )

        for (isDark in listOf(false, true)) {
            assertNull(resolveChatMessageCardSurface(unpickedGradient, isDark))
            assertEquals(Color.Transparent, resolveChatMessageCardBorder(unpickedGradient, isDark))
        }
    }

    @Test
    fun legacyUnpickedImageFallsBackToTranslucentIgnoringPersistedSolid() {
        // 旧壁纸数据里即便存了纯色卡片，从没主动选过也按壁纸默认走轻透明底板。
        val unpickedImage = settings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            style = ChatMessageSurfaceStyle.SOLID_CARD,
            cardAlpha = 0.82f,
            picked = false,
        )

        for (isDark in listOf(false, true)) {
            val surface = resolveChatMessageCardSurface(unpickedImage, isDark)
            assertTrue("壁纸默认材质必须是轻透明底板", surface != null)
            assertEquals(0.82f, surface?.alpha ?: 0f, 0.004f)
            assertTrue(resolveChatMessageCardBorder(unpickedImage, isDark).alpha > 0f)
        }
    }

    // ── 主动选过：所选材质在默认纯色背景下也要生效 ─────────────────────────────

    @Test
    fun pickedSolidCardAppliesOnDefaultBackgroundInBothThemes() {
        val picked = settings(
            type = ChatBackgroundType.NONE,
            style = ChatMessageSurfaceStyle.SOLID_CARD,
            picked = true,
        )

        assertEquals(Color(0xFFF0F1F5), resolveChatMessageCardSurface(picked, isDark = false))
        assertEquals(Color(0xFF1C1D21), resolveChatMessageCardSurface(picked, isDark = true))

        assertEquals(Color.Black.copy(alpha = 0.055f), resolveChatMessageCardBorder(picked, isDark = false))
        assertEquals(Color.White.copy(alpha = 0.07f), resolveChatMessageCardBorder(picked, isDark = true))
    }

    @Test
    fun pickedTranslucentCardUsesClampedOpacityInBothThemes() {
        for (rawAlpha in listOf(0.2f, 0.92f, 1.3f)) {
            val picked = settings(
                type = ChatBackgroundType.NONE,
                style = ChatMessageSurfaceStyle.TRANSLUCENT_CARD,
                cardAlpha = rawAlpha,
                picked = true,
            )
            val expectedAlpha = rawAlpha.coerceIn(0.55f, 0.96f)

            val lightSurface = resolveChatMessageCardSurface(picked, isDark = false)
            val darkSurface = resolveChatMessageCardSurface(picked, isDark = true)
            assertEquals(expectedAlpha, lightSurface?.alpha ?: 0f, 0.004f)
            assertEquals(expectedAlpha, darkSurface?.alpha ?: 0f, 0.004f)
            // 底板基色：浅色白、深色近黑，只比 RGB 通道，alpha 单独上面断言。
            assertEquals(1f, lightSurface?.red ?: 0f, 0.004f)
            assertEquals(1f, lightSurface?.green ?: 0f, 0.004f)
            assertEquals(1f, lightSurface?.blue ?: 0f, 0.004f)
            assertEquals(0x18 / 255f, darkSurface?.red ?: 0f, 0.004f)
            assertEquals(0x19 / 255f, darkSurface?.green ?: 0f, 0.004f)
            assertEquals(0x1D / 255f, darkSurface?.blue ?: 0f, 0.004f)

            assertEquals(Color.Black.copy(alpha = 0.075f), resolveChatMessageCardBorder(picked, isDark = false))
            assertEquals(Color.White.copy(alpha = 0.12f), resolveChatMessageCardBorder(picked, isDark = true))
        }
    }

    @Test
    fun pickedTransparentHasNoSurfaceOrBorderOnAnyBackground() {
        for (type in ChatBackgroundType.entries) {
            val picked = settings(
                type = type,
                style = ChatMessageSurfaceStyle.TRANSPARENT,
                picked = true,
            )
            for (isDark in listOf(false, true)) {
                assertNull(resolveChatMessageCardSurface(picked, isDark))
                assertEquals(Color.Transparent, resolveChatMessageCardBorder(picked, isDark))
            }
        }
    }

    @Test
    fun pickedSurfaceIsKeptWhenSwitchingBackgroundType() {
        // 主动选过纯色卡片后，切到渐变/壁纸也不被背景重置成通透或轻透明。
        val pickedOnImage = settings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            style = ChatMessageSurfaceStyle.SOLID_CARD,
            picked = true,
        )
        assertEquals(Color(0xFFF0F1F5), resolveChatMessageCardSurface(pickedOnImage, isDark = false))

        val pickedOnGradient = settings(
            type = ChatBackgroundType.PRESET_GRADIENT,
            style = ChatMessageSurfaceStyle.SOLID_CARD,
            picked = true,
        )
        assertEquals(Color(0xFF1C1D21), resolveChatMessageCardSurface(pickedOnGradient, isDark = true))
    }
}
