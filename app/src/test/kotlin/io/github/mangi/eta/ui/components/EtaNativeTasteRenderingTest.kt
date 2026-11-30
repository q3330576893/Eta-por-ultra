package io.github.mangi.eta.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EtaNativeTasteRenderingTest {
    @Test
    fun settingsKeepReadableContentAndFortyEightDpActionsAtTwoHundredPercent() {
        for (dark in listOf(false, true)) {
            var clicks = 0
            SettingsComposeTestHost(
                appearance = AppearanceSettings(
                    themeMode = if (dark) AppearanceThemeMode.DARK else AppearanceThemeMode.LIGHT,
                    blurEnabled = false,
                ),
                fontScale = 2f,
                content = {
                    EtaSettingsTheme {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            EtaBrandHeroCard()
                            EtaPreferenceGroupTitle("Connections")
                            EtaPreferenceGroup {
                                EtaPreference(
                                    title = "Connection settings",
                                    summary = "Choose the tools available to this conversation.",
                                )
                                EtaTextButton(
                                    text = "Manage tools",
                                    onClick = { clicks++ },
                                    modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("taste_settings_action"),
                                )
                            }
                        }
                    }
                },
            ).use { host ->
                val action = host.nodes().single { it.config.getOrNull(SemanticsProperties.TestTag) == "taste_settings_action" }
                assertTrue(action.boundsInRoot.height >= host.dp(48f))
                assertTrue(action.boundsInRoot.left >= 0f && action.boundsInRoot.right <= host.dp(320f))
                host.tap(action.boundsInRoot)
                assertEquals("The real button must retain its callback", 1, clicks)
                for (text in listOf("Connection settings", "Choose the tools available to this conversation.", "Manage tools")) {
                    val node = host.nodes().single { it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true }
                    val layouts = mutableListOf<TextLayoutResult>()
                    assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
                    assertFalse("Text must wrap without clipping: dark=$dark text=$text", layouts.last().hasVisualOverflow)
                }
                val bitmap = host.captureBitmap()
                try {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    assertTrue("A screenshot must contain actual opaque native content", pixels.any { (it ushr 24) == 255 })
                    assertTrue("A screenshot must contain visible content, not a uniform frame", pixels.any { it != pixels.first() })
                } finally {
                    bitmap.recycle()
                }
                host.captureIfRequested(if (dark) "taste_settings_dark_200" else "taste_settings_light_200")
            }
        }
    }

    @Test
    fun settingsSurfacesPreservePureBlackAndTheChosenAccent() {
        val accent = Color(0xFF286454)
        var actualBackground: Color? = null
        var actualPrimary: Color? = null
        var actualSurface: Color? = null
        SettingsComposeTestHost(
            appearance = AppearanceSettings(themeMode = AppearanceThemeMode.DARK, monetEnabled = true, pureBlackEnabled = true),
            content = {
                val original = MiuixTheme.colorScheme
                MiuixTheme(colors = original.copy(primary = accent)) {
                    EtaSettingsTheme {
                        val colors = MiuixTheme.colorScheme
                        val palette = etaSettingsGlassPalette()
                        SideEffect {
                            actualBackground = palette.background
                            actualPrimary = colors.primary
                            actualSurface = palette.fallbackSurface
                        }
                    }
                }
            },
        ).use {
            assertEquals(Color.Black.toArgb(), requireNotNull(actualBackground).toArgb())
            assertEquals(Color.Black.toArgb(), requireNotNull(actualSurface).toArgb())
            assertEquals(accent, actualPrimary)
        }
    }
}
