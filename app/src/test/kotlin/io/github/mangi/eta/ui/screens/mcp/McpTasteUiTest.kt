package io.github.mangi.eta.ui.screens.mcp

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import io.github.mangi.eta.agent.mcp.McpFailureKind
import io.github.mangi.eta.agent.mcp.McpHealthAttempt
import io.github.mangi.eta.agent.mcp.McpHealthOperation
import io.github.mangi.eta.agent.mcp.McpHealthRecord
import io.github.mangi.eta.agent.mcp.McpHealthStatus
import io.github.mangi.eta.data.model.ConnectorCatalog
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native layout and callbacks, using the same host as the existing MCP navigation regression. */
@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class McpTasteUiTest {
    @Test
    fun enabledVerifiedServersLeadWithoutReorderingEqualPriorityServers() {
        val new = server("new")
        val verified = server("verified", refreshedAt = 1000L)
        val disabled = server("disabled", enabled = false, refreshedAt = 2000L)
        val otherVerified = server("other-verified", refreshedAt = 3000L)

        assertEquals(
            listOf("verified", "other-verified", "new", "disabled"),
            mcpServersForDisplay(listOf(new, disabled, verified, otherVerified)).map { it.id },
        )
    }

    @Test
    fun summaryWrapsAtBothFontScalesAndOpensTheSameServer() {
        for (fontScale in listOf(1f, 2f)) {
            var opened = 0
            val connection = server("work").copy(name = "工作资料连接 / Documentation")
            SettingsComposeTestHost(fontScale = fontScale, content = {
                McpServerSummaryCard(connection, onClick = { opened++ })
            }).use { host ->
                val card = host.nodeWithTag("mcp-server-summary-work")
                assertTrue(card.boundsInRoot.left >= 0f)
                assertTrue(card.boundsInRoot.right <= host.dp(320f))
                assertTrue(host.nodes().any { it.hasText("尚无成功握手记录 · 打开连接以测试端点") })
                assertFalse(host.nodes().any { it.hasText("已连接") })
                host.assertTextFits(connection.name)
                host.tap(card.boundsInRoot)
                assertEquals(1, opened)
                host.captureIfRequested("mcp_taste_summary_${fontScale.toInt()}x")
            }
        }
    }

    @Test
    fun healthPrimaryUsesActualRecoveryCallbackAndSecondaryActionsRemainReachableAtTwoHundredPercent() {
        val cases = listOf(
            null to "test",
            record(McpHealthStatus.PASSED) to "test",
            record(McpHealthStatus.FAILED, McpFailureKind.AUTHENTICATION) to "credentials",
            record(McpHealthStatus.RUNNING) to "cancel",
        )
        for ((record, expectedPrimary) in cases) {
            val actions = mutableListOf<String>()
            val scroll = ScrollState(0)
            SettingsComposeTestHost(fontScale = 2f, content = {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    McpConnectionHealthPanel(
                        record = record,
                        catalogCount = 0,
                        catalogUpdatedAt = null,
                        onTest = { actions += "test" },
                        onRefresh = { actions += "refresh" },
                        onCancel = { actions += "cancel" },
                        onCredentials = { actions += "credentials" },
                        onCopy = { actions += "copy" },
                    )
                }
            }).use { host ->
                host.reveal(scroll, "mcp-health-primary")
                val primary = host.nodeWithTag("mcp-health-primary")
                assertTrue("Primary action must keep its touch height", primary.boundsInRoot.height >= host.dp(48f))
                assertTrue(primary.boundsInRoot.left >= 0f && primary.boundsInRoot.right <= host.dp(320f))
                assertTrue(primary.boundsInRoot.top >= 0f && primary.boundsInRoot.bottom <= host.dp(568f))
                host.tap(primary.boundsInRoot)
                assertEquals(listOf(expectedPrimary), actions)

                if (record?.latest?.running != true) {
                    host.reveal(scroll, "mcp-health-refresh")
                    host.tap(host.nodeWithTag("mcp-health-refresh").boundsInRoot)
                    assertEquals("refresh", actions.last())
                } else {
                    assertFalse(host.nodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-health-refresh" })
                }
                if (record != null) {
                    host.reveal(scroll, "mcp-health-copy")
                    host.tap(host.nodeWithTag("mcp-health-copy").boundsInRoot)
                    assertEquals("copy", actions.last())
                }
                host.captureIfRequested("mcp_taste_health_${expectedPrimary}_${record?.latest?.status?.name?.lowercase() ?: "new"}_2x")
            }
        }
    }

    @Test
    fun busyHealthDisablesStartingAnotherCheck() {
        SettingsComposeTestHost(content = {
            McpConnectionHealthPanel(
                record = null, catalogCount = 0, catalogUpdatedAt = null, busy = true,
                onTest = { error("Busy connection must not start a test") },
                onRefresh = { error("Busy connection must not start a refresh") },
                onCancel = {}, onCredentials = {}, onCopy = {},
            )
        }).use { host ->
            assertTrue(host.nodeWithTag("mcp-health-primary").config.contains(SemanticsProperties.Disabled))
            assertTrue(host.nodeWithTag("mcp-health-refresh").config.contains(SemanticsProperties.Disabled))
        }
    }

    @Test
    fun formKeepsServiceAuthenticationAndVerificationOrderAndPreservesQueryKeyType() {
        for (fontScale in listOf(1f, 2f)) {
            val template = ConnectorCatalog.templates.first {
                McpAuthorizationType.queryParameterName(it.authorization) != null
            }
            var draft by mutableStateOf(McpConnectorDraft().selectTemplate(template))
            val scroll = ScrollState(0)
            SettingsComposeTestHost(fontScale = fontScale, content = {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    McpConnectorFormFields(
                        draft = draft, connector = template, working = false, error = null,
                        onDraftChange = { draft = it }, onGuide = {},
                    )
                }
            }).use { host ->
                val serviceTop = host.nodeWithTag("mcp-add-service-section", merged = false).positionInRoot.y
                val authTop = host.nodeWithTag("mcp-add-auth-section", merged = false).positionInRoot.y
                val verifyTop = host.nodeWithTag("mcp-add-verify-section", merged = false).positionInRoot.y
                assertTrue(serviceTop < authTop && authTop < verifyTop)
                host.setField("mcp-add-name", "工作连接")
                host.setField("mcp-add-endpoint", "https://example.test/mcp")
                host.setField("mcp-add-credential", "fixture-key")
                assertEquals("工作连接", draft.name)
                assertEquals("https://example.test/mcp", draft.url)
                assertEquals("fixture-key", draft.token)
                assertEquals(template.authorization, draft.authorizationType)
                assertTrue(host.nodeWithTag("mcp-add-credential").config.contains(SemanticsProperties.Password))
                host.reveal(scroll, "mcp-add-verify-section", merged = false)
                host.assertTextFits("3 · 测试并保存")
                host.captureIfRequested("mcp_taste_form_${fontScale.toInt()}x")
            }
        }
    }

    private fun server(id: String, enabled: Boolean = true, refreshedAt: Long? = null) = McpServerSetting(
        id = id, name = id, url = "https://example.test/mcp", enabled = enabled, lastRefreshedAt = refreshedAt,
    )

    private fun record(status: McpHealthStatus, failureKind: McpFailureKind? = null) = McpHealthRecord(
        latest = McpHealthAttempt(
            id = "attempt", connectionKey = "fixture-key", operation = McpHealthOperation.TEST,
            startedAt = 1_000L, endedAt = if (status == McpHealthStatus.RUNNING) null else 2_000L,
            status = status, failureKind = failureKind,
        ),
    )

    private fun SemanticsNode.hasText(value: String): Boolean =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == value } == true

    private fun SettingsComposeTestHost.nodeWithTag(tag: String, merged: Boolean = true): SemanticsNode =
        nodes(merged).single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

    private fun SettingsComposeTestHost.reveal(scroll: ScrollState, tag: String, merged: Boolean = true) {
        val top = nodeWithTag(tag, merged).positionInRoot.y
        scroll.dispatchRawDelta(top - dp(80f))
        advance(20)
    }

    private fun SettingsComposeTestHost.setField(tag: String, value: String) {
        assertTrue(nodeWithTag(tag).config[SemanticsActions.SetText].action?.invoke(AnnotatedString(value)) == true)
        advance(20)
    }

    private fun SettingsComposeTestHost.assertTextFits(text: String) {
        val node = nodes().single { it.hasText(text) && it.config.contains(SemanticsActions.GetTextLayoutResult) }
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        assertTrue(layouts.isNotEmpty())
        layouts.forEach { layout ->
            assertFalse("Text height must fit: $text", layout.didOverflowHeight)
            repeat(layout.lineCount) { line ->
                assertFalse("Text must wrap without ellipsis: $text", layout.isLineEllipsized(line))
                assertTrue(layout.getLineLeft(line) >= -0.5f && layout.getLineRight(line) <= layout.size.width + 0.5f)
            }
        }
    }
}
