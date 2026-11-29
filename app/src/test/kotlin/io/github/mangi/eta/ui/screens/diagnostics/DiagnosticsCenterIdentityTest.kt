package io.github.mangi.eta.ui.screens.diagnostics

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ETA11：诊断页「安装包身份 / 发布核验」渲染回归。复用 SettingsComposeTestHost（手动帧时钟、无 ui-test 依赖），
 * 用固定投影渲染三态，并在 320×568 / 200% 字体下验证可滚动到「打开 GitHub Release 页」。
 */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagnosticsCenterIdentityTest {

    private val localSha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val otherSha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    private fun projection(input: String) = ReleaseIdentityProjection.of(
        localSha256 = localSha,
        publicInput = input,
        applicationId = "io.github.mangi.eta",
        versionName = "3.5.6",
        versionCode = 2026112100L,
        isDebug = false,
    )

    @Test
    fun identityGroupShowsVersionCodeApplicationIdAndChunkedSha() {
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentitySection(
                    projection = projection(""),
                    publicShaInput = "",
                    onPublicShaChange = {}, onCompare = {}, onClear = {},
                    onCopySha = {}, onCopyIdentity = {}, onOpenReleasePage = {},
                )
            }
        }).use { host ->
            val texts = host.texts()
            assertTrue(texts.any { it.contains("io.github.mangi.eta") })
            assertTrue(texts.any { it.contains("3.5.6") })
            assertTrue(texts.any { it.contains("2026112100") })
            // 分块显示：4 段，去掉空格后还原为 64 位原值
            val shaText = texts.single { it.replace(" ", "").length == 64 }
            assertEquals(localSha, shaText.replace(" ", ""))
            assertTrue(shaText.contains(" "))
            host.captureIfRequested("diagnostics_identity_unverified")
        }
    }

    @Test
    fun shaRowExposesTalkBackContentDescriptionWithRawDigest() {
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentitySection(
                    projection = projection(""), publicShaInput = "",
                    onPublicShaChange = {}, onCompare = {}, onClear = {},
                    onCopySha = {}, onCopyIdentity = {}, onOpenReleasePage = {},
                )
            }
        }).use { host ->
            val described = host.nodes().mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }
                .flatten()
                .single { it.contains(localSha) }
            assertTrue(described.startsWith("SHA-256"))
        }
    }

    @Test
    fun threeVerdictsRenderDistinctTexts() {
        val seen = mutableMapOf<ReleaseIdentityVerdict, List<String>>()
        for ((input, expected) in listOf(
            "" to ReleaseIdentityVerdict.UNVERIFIED,
            localSha to ReleaseIdentityVerdict.MATCH,
            otherSha to ReleaseIdentityVerdict.MISMATCH,
        )) {
            SettingsComposeTestHost(content = {
                Column {
                    ReleaseIdentitySection(
                        projection = projection(input), publicShaInput = input,
                        onPublicShaChange = {}, onCompare = {}, onClear = {},
                        onCopySha = {}, onCopyIdentity = {}, onOpenReleasePage = {},
                    )
                }
            }).use { host ->
                seen[expected] = host.texts()
            }
        }
        assertTrue(seen.getValue(ReleaseIdentityVerdict.MATCH).any { it.contains("一致") })
        assertTrue(seen.getValue(ReleaseIdentityVerdict.MISMATCH).any { it.contains("不一致") })
        assertTrue(seen.getValue(ReleaseIdentityVerdict.UNVERIFIED).any { it.contains("未核验") })
        assertFalse(seen.getValue(ReleaseIdentityVerdict.MATCH).any { it.contains("不一致") })
        assertFalse(seen.getValue(ReleaseIdentityVerdict.UNVERIFIED).any { it.contains("一致：") })
    }

    @Test
    fun unavailableLocalShaRendersWarningInsteadOfCopyButton() {
        val unavailable = ReleaseIdentityProjection.of(
            localSha256 = null, publicInput = localSha,
            applicationId = "io.github.mangi.eta", versionName = "3.5.6", versionCode = 1L, isDebug = true,
        )
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentitySection(
                    projection = unavailable, publicShaInput = localSha,
                    onPublicShaChange = {}, onCompare = {}, onClear = {},
                    onCopySha = {}, onCopyIdentity = {}, onOpenReleasePage = {},
                )
            }
        }).use { host ->
            val texts = host.texts()
            assertTrue(texts.any { it.contains("未读取到") })
            assertTrue(texts.any { it.contains("base.apk") && it.contains("读不到") })
            assertFalse(texts.any { it == "复制 SHA-256" })
            assertTrue(texts.any { it.contains("Debug") })
        }
    }

    @Test
    fun typingThenCompareShowsMismatchAndEditingAloneDoesNotChangeVerdict() {
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentityPanel(
                    localIdentity = projection(""),
                    actions = ReleaseIdentityActions(RuntimeEnvironment.getApplication()),
                    openReleaseFailed = "打不开浏览器：%1\$s",
                )
            }
        }).use { host ->
            // 面板状态壳：输入变化不应改变结论；点「比对」才按当前输入投影
            val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
            assertTrue(field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(otherSha)) == true)
            host.advance(4)
            assertTrue(host.texts().any { it.contains("未核验") })
            assertFalse(host.texts().any { it.contains("不一致：") })

            host.clickText("比对")
            host.advance(4)
            assertTrue(host.texts().any { it.contains("不一致：") })
        }
    }

    @Test
    fun clearButtonResetsInputAndVerdictToUnverified() {
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentityPanel(
                    localIdentity = projection(localSha),
                    actions = ReleaseIdentityActions(RuntimeEnvironment.getApplication()),
                    openReleaseFailed = "打不开浏览器：%1\$s",
                )
            }
        }).use { host ->
            val field = host.nodes().single { it.config.contains(SemanticsActions.SetText) }
            field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(localSha))
            host.advance(4)
            host.clickText("比对")
            host.advance(4)
            assertTrue(host.texts().any { it.contains("一致：") })

            host.clickText("清除")
            host.advance(4)
            assertTrue(host.texts().any { it.contains("未核验") })
            assertFalse(host.texts().any { it.contains("一致：") })
        }
    }

    @Test
    fun copyButtonsWriteRawDigestAndIdentityToClipboard() {
        val context = RuntimeEnvironment.getApplication()
        SettingsComposeTestHost(content = {
            Column {
                ReleaseIdentityPanel(
                    localIdentity = projection(""),
                    actions = ReleaseIdentityActions(context),
                    openReleaseFailed = "打不开浏览器：%1\$s",
                )
            }
        }).use { host ->
            host.clickText("复制 SHA-256")
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip
            assertEquals(localSha, clip?.getItemAt(0)?.text.toString())

            host.clickText("复制完整身份")
            val identity = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip
                ?.getItemAt(0)?.text.toString().orEmpty()
            assertTrue(identity.contains("sha256: $localSha"))
            assertTrue(identity.contains("applicationId: io.github.mangi.eta"))
        }
    }

    @Test
    fun twoHundredPercentFontOnSmallScreenCanScrollToReleasePageEntry() {
        val listState = LazyListState()
        var releaseOpens = 0
        SettingsComposeTestHost(fontScale = 2f, content = {
            LazyColumn(state = listState) {
                item {
                    Column {
                        ReleaseIdentitySection(
                            projection = projection(localSha), publicShaInput = localSha,
                            onPublicShaChange = {}, onCompare = {}, onClear = {},
                            onCopySha = {}, onCopyIdentity = {}, onOpenReleasePage = { releaseOpens++ },
                        )
                    }
                }
            }
        }).use { host ->
            assertTrue("The complete panel must scroll at 200% font", listState.canScrollForward)
            listState.dispatchRawDelta(100_000f)
            host.advance(30)
            val entry = host.nodes(merged = true).single {
                it.hasText("打开 GitHub Release 页") && it.config.contains(SemanticsActions.OnClick)
            }
            val bitmap = host.captureBitmap()
            try {
                val bounds = entry.boundsInRoot
                assertTrue("Release entry must be visible: $bounds", bounds.width > 0f && bounds.height > 0f)
                assertTrue("Release entry must fit the viewport: $bounds", bounds.top >= 0f && bounds.bottom <= bitmap.height)
                host.tap(bounds)
                assertEquals("Native touch must reach the release action exactly once", 1, releaseOpens)
                host.captureIfRequested("diagnostics_identity_font200")
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test
    fun networkSeamRendersPendingPlaceholderWithoutInventingDto() {
        SettingsComposeTestHost(content = { Column { RecentNetworkDiagnosticsSeam() } }).use { host ->
            val texts = host.texts()
            assertTrue(texts.any { it.contains("最近网络诊断") })
            assertTrue(texts.any { it.contains("ETA10") })
        }
    }

    // ---- 最小语义辅助（与 McpConnectorNavigationTest 同套路，文件内私有） ----

    private fun SettingsComposeTestHost.texts(): List<String> = nodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()
    }

    private fun SemanticsNode.hasText(expected: String): Boolean =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == expected } == true

    private fun SettingsComposeTestHost.clickText(expected: String) {
        val node = nodes(merged = true).single { it.hasText(expected) && it.config.contains(SemanticsActions.OnClick) }
        performSemanticsClick(node)
    }
}
