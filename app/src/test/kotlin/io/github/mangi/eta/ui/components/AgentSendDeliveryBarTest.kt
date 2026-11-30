package io.github.mangi.eta.ui.components

import android.app.Application
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalResources
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import io.github.mangi.eta.R
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.model.AgentSendDeliveryStatus
import io.github.mangi.eta.ui.model.AgentSendDeliveryUi
import io.github.mangi.eta.ui.model.AgentSendIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgentSendDeliveryBarTest {
    @Test
    fun noReceiptsLeavesTheBarAndItsActionsAbsent() {
        SettingsComposeTestHost {
            AgentSendDeliveryBar(emptyList(), {}, {}, {}, {})
        }.use { host ->
            assertFalse(host.nodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == "agent_send_receipts" })
            assertTrue(actionTags(host).isEmpty())
        }
    }

    @Test
    fun unconfirmedOffersOnlyQueryAndWithdrawalForTheOriginalMessageIds() {
        val first = delivery(AgentSendDeliveryStatus.UNCONFIRMED, "unconfirmed-original-17")
        val second = delivery(AgentSendDeliveryStatus.UNCONFIRMED, "unconfirmed-original-23")
        val calls = mutableListOf<Pair<String, String>>()
        SettingsComposeTestHost {
            AgentSendDeliveryBar(
                deliveries = listOf(first, second),
                onQuery = { calls += "query" to it },
                onWithdraw = { calls += "withdraw" to it },
                onRestore = { calls += "restore" to it },
                onDismiss = { calls += "dismiss" to it },
            )
        }.use { host ->
            assertEquals(
                setOf("receipt_query_${first.messageId}", "receipt_withdraw_${first.messageId}", "receipt_query_${second.messageId}", "receipt_withdraw_${second.messageId}"),
                actionTags(host),
            )
            assertFalse(hasText(host, string(R.string.eta_t17_receipt_restore)))
            host.performSemanticsClick(nodeWithTag(host, "receipt_query_${second.messageId}"))
            host.performSemanticsClick(nodeWithTag(host, "receipt_withdraw_${first.messageId}"))
            assertEquals(listOf("query" to second.messageId, "withdraw" to first.messageId), calls)
        }
    }

    @Test
    fun receivedAcknowledgementStillOffersOriginalReceiptQueryAndWithdrawal() {
        val acknowledged = delivery(AgentSendDeliveryStatus.RECEIVED, "received-original-17")
        val calls = mutableListOf<Pair<String, String>>()
        SettingsComposeTestHost {
            AgentSendDeliveryBar(
                listOf(acknowledged),
                onQuery = { calls += "query" to it },
                onWithdraw = { calls += "withdraw" to it },
                onRestore = { calls += "restore" to it },
                onDismiss = { calls += "dismiss" to it },
            )
        }.use { host ->
            assertEquals(setOf("receipt_query_${acknowledged.messageId}", "receipt_withdraw_${acknowledged.messageId}"), actionTags(host))
            assertTrue(hasText(host, string(R.string.eta_t17_receipt_received)))
            host.performSemanticsClick(nodeWithTag(host, "receipt_query_${acknowledged.messageId}"))
            host.performSemanticsClick(nodeWithTag(host, "receipt_withdraw_${acknowledged.messageId}"))
            assertEquals(listOf("query" to acknowledged.messageId, "withdraw" to acknowledged.messageId), calls)
        }
    }

    @Test
    fun explicitFailureOffersDraftRestorationAndDismissalWithTheFailedMessageId() {
        val failed = delivery(AgentSendDeliveryStatus.FAILED, "failed-original-17")
        val other = delivery(AgentSendDeliveryStatus.UNCONFIRMED, "still-pending-23")
        val calls = mutableListOf<Pair<String, String>>()
        SettingsComposeTestHost {
            AgentSendDeliveryBar(
                listOf(failed, other),
                onQuery = { calls += "query" to it },
                onWithdraw = { calls += "withdraw" to it },
                onRestore = { calls += "restore" to it },
                onDismiss = { calls += "dismiss" to it },
            )
        }.use { host ->
            assertEquals(
                setOf("receipt_restore_${failed.messageId}", "receipt_dismiss_${failed.messageId}", "receipt_query_${other.messageId}", "receipt_withdraw_${other.messageId}"),
                actionTags(host),
            )
            assertTrue(hasText(host, string(R.string.eta_t17_receipt_failed)))
            host.performSemanticsClick(nodeWithTag(host, "receipt_restore_${failed.messageId}"))
            host.performSemanticsClick(nodeWithTag(host, "receipt_dismiss_${failed.messageId}"))
            assertEquals(listOf("restore" to failed.messageId, "dismiss" to failed.messageId), calls)
        }
    }

    @Test
    fun appliedLabelsContextAdmissionAndDismissesOnlyTheSelectedReceipt() {
        val applied = delivery(AgentSendDeliveryStatus.APPLIED, "applied-original-17")
        val pending = delivery(AgentSendDeliveryStatus.UNCONFIRMED, "pending-original-23")
        val visible = mutableStateOf(listOf(applied, pending))
        val dismissed = mutableListOf<String>()
        SettingsComposeTestHost {
            AgentSendDeliveryBar(
                deliveries = visible.value,
                onQuery = {},
                onWithdraw = {},
                onRestore = {},
                onDismiss = { messageId ->
                    dismissed += messageId
                    visible.value = visible.value.filterNot { it.messageId == messageId }
                },
            )
        }.use { host ->
            assertTrue(hasText(host, string(R.string.eta_t17_receipt_applied)))
            assertEquals(
                setOf("receipt_dismiss_${applied.messageId}", "receipt_query_${pending.messageId}", "receipt_withdraw_${pending.messageId}"),
                actionTags(host),
            )
            host.performSemanticsClick(nodeWithTag(host, "receipt_dismiss_${applied.messageId}"))
            assertEquals(listOf(applied.messageId), dismissed)
            assertFalse(host.nodes().any { it.config.getOrNull(SemanticsProperties.TestTag) == "agent_send_receipt_${applied.messageId}" })
            nodeWithTag(host, "agent_send_receipt_${pending.messageId}")
        }
    }

    @Test
    fun sourceLocalizedStatesWrapAtTwoHundredPercentAndTheirVisibleActionsAreTappableAt320dp() {
        val locales = listOf(
            "en" to "Added to this run’s context (task not yet completed)",
            "zh-rCN" to "已加入本轮上下文（不代表任务完成）",
            "zh-rTW" to "已加入本輪上下文（不代表任務完成）",
        )
        for ((locale, appliedLabel) in locales) {
            RuntimeEnvironment.setQualifiers("$locale-w320dp-h900dp-mdpi")
            val resources = sourceLocaleResources(locale)
            assertEquals("APPLIED must describe context admission without claiming task completion in $locale", appliedLabel, resources.getString(R.string.eta_t17_receipt_applied))
            val current = mutableStateOf(delivery(AgentSendDeliveryStatus.UNCONFIRMED, "localized-original-17"))
            val calls = mutableListOf<Pair<String, String>>()
            SettingsComposeTestHost(fontScale = 2f) {
                CompositionLocalProvider(LocalResources provides resources) {
                    AgentSendDeliveryBar(
                        deliveries = listOf(current.value),
                        onQuery = { calls += "query" to it },
                        onWithdraw = { calls += "withdraw" to it },
                        onRestore = { calls += "restore" to it },
                        onDismiss = { calls += "dismiss" to it },
                    )
                }
            }.use { host ->
                for (scenario in Scenarios) {
                    current.value = current.value.copy(status = scenario.status)
                    host.advance(20)
                    scrollBy(host, -100_000f)
                    val viewport = nodeWithTag(host, "agent_send_receipts").boundsInRoot
                    assertTrue("Receipt bar must fit the 320dp viewport in $locale", viewport.left >= -1f && viewport.right <= host.dp(320f) + 1f)
                    val statusText = nodeWithText(host, resources.getString(scenario.label))
                    assertTextFitsWidth(host, statusText, "$locale / ${scenario.status}")
                    assertEquals(scenario.actions.map { "receipt_${it}_${current.value.messageId}" }.toSet(), actionTags(host))
                    calls.clear()
                    for (action in scenario.actions) {
                        val tag = "receipt_${action}_${current.value.messageId}"
                        assertTextFitsWidth(host, nodeWithTag(host, tag), "$locale / ${scenario.status} / $action")
                        revealAction(host, tag)
                        host.tap(nodeWithTag(host, tag).boundsInRoot)
                        assertEquals("A visible $action action must use the same message ID in $locale", action to current.value.messageId, calls.lastOrNull())
                    }
                    assertEquals(scenario.actions.map { it to current.value.messageId }, calls)
                }
                host.captureIfRequested("eta17_receipts_font_200_${locale.lowercase().replace('-', '_').replace('+', '_')}")
            }
        }
    }

    private fun actionTags(host: SettingsComposeTestHost): Set<String> = host.nodes().filter {
        it.config.contains(SemanticsActions.OnClick)
    }.map {
        it.config.getOrNull(SemanticsProperties.TestTag) ?: "<untagged-action>"
    }.toSet()

    private fun nodeWithTag(host: SettingsComposeTestHost, tag: String): SemanticsNode = host.nodes().single {
        it.config.getOrNull(SemanticsProperties.TestTag) == tag
    }

    private fun nodeWithText(host: SettingsComposeTestHost, text: String): SemanticsNode = host.nodes().single {
        it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true
    }

    private fun hasText(host: SettingsComposeTestHost, text: String): Boolean = host.nodes().any {
        it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true
    }

    private fun assertTextFitsWidth(host: SettingsComposeTestHost, node: SemanticsNode, context: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue("Text must expose its real layout: $context", node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        assertTrue("Text must be measured: $context", layouts.isNotEmpty())
        val layout = layouts.last()
        assertFalse(
            "Receipt status/action must wrap without truncation: $context; " +
                "size=${layout.size}, paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                "widthOverflow=${layout.didOverflowWidth}, heightOverflow=${layout.didOverflowHeight}, " +
                "lines=${layout.lineCount}, constraints=${layout.layoutInput.constraints}",
            layout.hasVisualOverflow,
        )
        val left = node.positionInRoot.x
        assertTrue("Receipt text must stay inside the viewport: $context", left >= -1f && left + node.size.width <= host.dp(320f) + 1f)
    }

    private fun scrollBy(host: SettingsComposeTestHost, delta: Float) {
        val scroll = nodeWithTag(host, "agent_send_receipts").config[SemanticsActions.ScrollBy]
        assertTrue("The receipt bar must expose its scroll action", scroll.action?.invoke(0f, delta) == true)
        host.advance(40)
    }

    private fun revealAction(host: SettingsComposeTestHost, tag: String) {
        repeat(3) {
            val viewport = nodeWithTag(host, "agent_send_receipts").boundsInRoot
            val action = nodeWithTag(host, tag)
            val top = action.positionInRoot.y
            val bottom = top + action.size.height
            val delta = when {
                top < viewport.top - 1f -> top - viewport.top
                bottom > viewport.bottom + 1f -> bottom - viewport.bottom
                else -> 0f
            }
            if (delta == 0f) {
                assertTrue("Receipt action must be fully visible before an ordinary tap: $tag", action.boundsInRoot.height >= action.size.height - 1f)
                return
            }
            scrollBy(host, delta)
        }
        val action = nodeWithTag(host, tag)
        assertTrue("Receipt scrolling must reveal the full action: $tag", action.boundsInRoot.height >= action.size.height - 1f)
    }

    // This fork deliberately packages complete Simplified Chinese only. Exercise the
    // actual translation sources without changing that production packaging policy.
    @Suppress("DEPRECATION")
    private fun sourceLocaleResources(locale: String): Resources {
        val directory = when (locale) {
            "en" -> "values-en"
            "zh-rTW" -> "values-zh-rTW"
            else -> "values"
        }
        val path = sequenceOf(File("src/main/res"), File("app/src/main/res"))
            .map { File(it, "$directory/strings_eta_receipts.xml") }.single { it.isFile }
        val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(path).documentElement.getElementsByTagName("string")
        val base = RuntimeEnvironment.getApplication().resources
        val overrides = (0 until strings.length).associate { index ->
            val element = strings.item(index) as org.w3c.dom.Element
            val id = base.getIdentifier(element.getAttribute("name"), "string", "io.github.mangi.eta")
            require(id != 0) { "Every translation must map to a packaged string identifier" }
            id to element.textContent
        }
        return object : Resources(base.assets, base.displayMetrics, Configuration(base.configuration)) {
            override fun getText(id: Int): CharSequence = overrides[id] ?: super.getText(id)
        }
    }

    private fun string(resourceId: Int): String = RuntimeEnvironment.getApplication().getString(resourceId)

    private fun delivery(status: AgentSendDeliveryStatus, messageId: String) = AgentSendDeliveryUi(
        messageId = messageId,
        conversationId = "conversation-17",
        runId = "run-17",
        intent = AgentSendIntent.APPEND_TO_NEXT_TURN,
        status = status,
        content = "Original supplement for $messageId; receipt actions must keep its identity",
        detail = "FIXTURE_RECEIPT",
        index = 17,
    )

    private data class StatusScenario(val status: AgentSendDeliveryStatus, val label: Int, val actions: List<String>)

    private companion object {
        val Scenarios = listOf(
            StatusScenario(AgentSendDeliveryStatus.UNCONFIRMED, R.string.eta_t17_receipt_unconfirmed, listOf("query", "withdraw")),
            StatusScenario(AgentSendDeliveryStatus.RECEIVED, R.string.eta_t17_receipt_received, listOf("query", "withdraw")),
            StatusScenario(AgentSendDeliveryStatus.FAILED, R.string.eta_t17_receipt_failed, listOf("restore", "dismiss")),
            StatusScenario(AgentSendDeliveryStatus.APPLIED, R.string.eta_t17_receipt_applied, listOf("dismiss")),
            StatusScenario(AgentSendDeliveryStatus.PROMOTED_TO_NEW_RUN, R.string.eta_t17_receipt_transferred, listOf("dismiss")),
            StatusScenario(AgentSendDeliveryStatus.WITHDRAWN, R.string.eta_t17_receipt_withdrawn, listOf("dismiss")),
        )
    }
}
