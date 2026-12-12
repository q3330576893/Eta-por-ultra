package io.github.mangi.eta.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatMessageSurfaceStyle
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * 真实聊天气泡（不是设置页预览小窗）上的材质生效回归：
 * - 主动选过纯色卡片：助手消息容器要铺上卡片底；
 * - 老数据（没主动选过材质）：默认纯色背景下保持通透，不出现卡片灰。
 *
 * 这里只做静态背景采样，不做 backdrop 实时模糊，避免滚动离屏重绘。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatMessageCardSurfaceUiTest {

    private val lightCardColor = Color(0xFFF0F1F5)

    @Test
    fun pickedSolidCardPaintsRealAgentMessageContainer() {
        val background = ChatBackgroundSettings(
            type = ChatBackgroundType.NONE,
            surfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD,
            userPickedSurface = true,
        )
        SettingsComposeTestHost(
            appearance = AppearanceSettings(
                themeMode = AppearanceThemeMode.LIGHT,
                chatBackground = background,
            ),
            content = {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    ChatMessageItem(
                        message = UserMessageUi(id = "u1", content = "用户消息内容"),
                        onSuggestionClick = {},
                        onOpenBrowser = {},
                        showBrowserShortcut = false,
                    )
                    ChatMessageItem(
                        message = AgentMessageUi(
                            id = "a1",
                            content = "助手消息内容",
                            renderMarkdown = false,
                        ),
                        onSuggestionClick = {},
                        onOpenBrowser = {},
                        showBrowserShortcut = false,
                    )
                }
            },
        ).use { host ->
            val bitmap = host.captureBitmap()
            try {
                val agentNode = host.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "助手消息内容" } == true
                }
                val row = agentNode.boundsInRoot
                var matched = 0
                for (y in (row.top.toInt() + 2) until row.bottom.toInt()) {
                    for (x in 16 until bitmap.width - 16) {
                        val pixel = Color(bitmap.getPixel(x, y))
                        if (pixel.closeTo(lightCardColor)) matched++
                    }
                }
                assertTrue("助手消息容器应铺上纯色卡片底，匹配像素=$matched", matched > 0)

                assertTrue(
                    "用户消息文本仍应正常渲染",
                    host.nodes().any { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "用户消息内容" } == true
                    },
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test
    fun legacyUnpickedDataKeepsTransparentLookOnDefaultBackground() {
        // 老版本落库：默认纯色 + 纯色卡片，但没有“主动选过”标记。
        val background = ChatBackgroundSettings(
            type = ChatBackgroundType.NONE,
            surfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD,
            userPickedSurface = false,
        )
        SettingsComposeTestHost(
            appearance = AppearanceSettings(
                themeMode = AppearanceThemeMode.LIGHT,
                chatBackground = background,
            ),
            content = {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    ChatMessageItem(
                        message = UserMessageUi(id = "u1", content = "用户消息内容"),
                        onSuggestionClick = {},
                        onOpenBrowser = {},
                        showBrowserShortcut = false,
                    )
                    ChatMessageItem(
                        message = AgentMessageUi(
                            id = "a1",
                            content = "助手消息内容",
                            renderMarkdown = false,
                        ),
                        onSuggestionClick = {},
                        onOpenBrowser = {},
                        showBrowserShortcut = false,
                    )
                }
            },
        ).use { host ->
            val bitmap = host.captureBitmap()
            try {
                val agentNode = host.nodes().first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "助手消息内容" } == true
                }
                val row = agentNode.boundsInRoot
                var matched = 0
                for (y in (row.top.toInt() - 6).coerceAtLeast(0) until row.bottom.toInt() + 6) {
                    for (x in 16 until bitmap.width - 16) {
                        val pixel = Color(bitmap.getPixel(x, y))
                        if (pixel.closeTo(lightCardColor)) matched++
                    }
                }
                assertTrue("老数据默认背景下不应出现卡片灰，匹配像素=$matched", matched == 0)

                assertTrue(
                    "助手消息文本仍应正常渲染",
                    host.nodes().any { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "助手消息内容" } == true
                    },
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun Color.closeTo(other: Color, tolerance: Int = 5): Boolean =
        abs(red * 255f - other.red * 255f) <= tolerance &&
            abs(green * 255f - other.green * 255f) <= tolerance &&
            abs(blue * 255f - other.blue * 255f) <= tolerance
}
