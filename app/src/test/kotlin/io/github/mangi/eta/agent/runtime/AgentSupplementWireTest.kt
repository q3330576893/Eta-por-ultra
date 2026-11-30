package io.github.mangi.eta.agent.runtime

import android.app.Application
import android.os.Bundle
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE, application = Application::class)
class AgentSupplementWireTest {
    @Test
    fun receiptsRoundTripIdentityStatusIndexAndReason() {
        AgentSupplementStatus.entries.forEach { status ->
            val receipt = AgentSupplementReceipt("message", "conversation", "run", status, 3, "REASON")
            assertEquals(receipt, AgentRuntimeWire.supplementReceiptFromBundle(AgentRuntimeWire.toBundle(receipt)))
        }
    }

    @Test
    fun legacySupplementEventDefaultsToReceivedWithoutNewFields() {
        val legacy = Bundle().apply {
            putString("type", "user_supplement_received")
            putInt("index", 2)
            putString("text", "follow up")
        }
        assertEquals(AgentEvent.UserSupplementReceived(2, "follow up"), AgentRuntimeWire.eventFromBundle(legacy))
    }

    @Test
    fun supplementEventsRoundTripReceiptFields() {
        val event = AgentEvent.UserSupplementReceived(
            index = 3,
            text = "follow up",
            messageId = "message",
            status = AgentSupplementStatus.APPLIED,
            runId = "run",
            conversationId = "conversation",
            reasonCode = "REASON",
        )
        assertEquals(event, AgentRuntimeWire.eventFromBundle(AgentRuntimeWire.eventToBundle(event)))
    }

    @Test
    fun handoffKeepsSupplementMessageIdsAndAcceptsLegacyPayloads() {
        val supplement = AgentUiHandoffPayload.Supplement(3, "follow up", 1L, "message")
        val payload = AgentUiHandoffPayload("conversation", promptSupplement = supplement, supplements = listOf(supplement))
        assertEquals(payload, AgentUiHandoffPayload.from(payload.toJson()))
        assertEquals("message", payload.promptMessageId("run"))
        val legacy = AgentUiHandoffPayload.from("""{"type":"agent_ui_handoff","conversationId":"conversation","promptSupplement":{"index":3,"text":"follow up","createdAt":1}}""")
        assertEquals("", legacy.promptSupplement!!.messageId)
        assertEquals("user-run-supplement-3", legacy.promptMessageId("run"))
    }

    @Test
    fun missingOrUnknownReceiptStatusRemainsUnconfirmed() {
        val receipt = AgentRuntimeWire.supplementRequestBundle("message", "conversation", "run")
        assertEquals(AgentSupplementStatus.UNCONFIRMED, AgentRuntimeWire.supplementReceiptFromBundle(receipt).status)
        receipt.putString("supplement_status", "FUTURE_STATUS")
        assertEquals(AgentSupplementStatus.UNCONFIRMED, AgentRuntimeWire.supplementReceiptFromBundle(receipt).status)
    }

    @Test
    fun requestPreservesCallerIdentityAndExactText() {
        val request = AgentRuntimeWire.supplementRequestBundle("message", "conversation", "run", "  follow up  ")
        assertEquals("message", request.getString(AgentRuntimeWire.KEY_SUPPLEMENT_MESSAGE_ID))
        assertEquals("conversation", request.getString(AgentRuntimeWire.KEY_CONVERSATION_ID))
        assertEquals("run", AgentRuntimeWire.runIdFromBundle(request))
        assertEquals("  follow up  ", request.getString(AgentRuntimeWire.KEY_PROMPT))
    }
}
