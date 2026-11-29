package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.prompt.SessionSamplingOverride
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [33])
class FanoutReadOnlyTest {
    @Test fun comparisonMakesOneToolFreeProviderCallAndKeepsSnapshot() {
        val controller = AgentRunController()
        var calls = 0
        val sampling = SessionSamplingOverride(temperature = 0.4)
        val model = AgentModelClient.ModelConfig(baseUrl = "https://example.invalid", apiKey = "fixture",
            model = "fixture", systemPrompt = "system", terminalTools = true, subagentTools = true,
            hostedWebSearchEnabled = true, extraBodyJson = "{\"tools\":[]}", sessionSamplingOverride = sampling)
        val target = FanoutModelTarget("p:m", "m", "Model", model)
        val snapshot = JSONArray().put(JSONObject().put("role", "system").put("content", "shared system"))
            .put(JSONObject().put("role", "user").put("content", "shared question")).toString()
        val provider = object : AgentProviderClient {
            override val id = "fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS,
                true, false, true, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls++
                assertEquals(ProviderRequestPurpose.COMPARISON, request.purpose)
                assertEquals(0, request.effectiveTools.length())
                assertFalse(request.effectiveConfig.hostedWebSearchEnabled)
                assertFalse(request.effectiveConfig.terminalTools)
                assertFalse(request.effectiveConfig.subagentTools)
                assertTrue(request.effectiveConfig.extraBodyJson.isEmpty())
                assertEquals(sampling, request.effectiveConfig.sessionSamplingOverride)
                assertEquals(snapshot, request.messages.toString())
                onEvent(ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "answer"))
                return ProviderResponse(JSONObject().put("role", "assistant").put("content", "answer"))
            }
        }
        val streamed = mutableListOf<String>()
        val result = AgentMultiModelFanout().runReadOnly(target,
            FanoutRequest("shared question", listOf(target), messagesJson = snapshot), controller,
            providerClient = provider, onText = { streamed += it })
        assertEquals(1, calls)
        assertTrue(result.succeeded)
        assertEquals("answer", result.content)
        assertEquals(listOf("answer"), streamed)
        assertTrue(controller.isCancelled)
    }

    @Test fun cancelledBranchKeepsPartialTextAndClosesController() {
        val controller = AgentRunController()
        val target = FanoutModelTarget("p:m", "m", "Model", AgentModelClient.ModelConfig(
            baseUrl = "https://example.invalid", apiKey = "fixture", model = "fixture", systemPrompt = ""))
        val provider = object : AgentProviderClient {
            override val id = "fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS,
                true, false, true, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                onEvent(ProviderEvent.BlockDelta(AssistantBlockKind.TEXT, 0, "partial"))
                runController.cancel()
                runController.throwIfCancelled()
                error("cancel checkpoint")
            }
        }
        val result = AgentMultiModelFanout().runReadOnly(target, FanoutRequest("question", listOf(target)),
            controller, providerClient = provider)
        assertEquals(FanoutBranchStatus.Failed, result.status)
        assertEquals("partial", result.content)
        assertEquals("Cancelled", result.error)
        assertTrue(controller.isCancelled)
    }

    @Test fun imageAttachmentsRespectEntryTriStateBeforeProviderRuns() {
        for (support in listOf(false, null, true)) {
            var calls = 0
            val target = visionTarget(support)
            val controller = AgentRunController()
            val image = AgentModelClient.ModelImage("data:image/png;base64,AA==", "image/png", 1)
            val request = FanoutRequest("question", listOf(target), images = listOf(image))
            val provider = visionProvider { sent ->
                calls++
                assertEquals("selected-provider", sent.config.providerId)
                assertEquals("selected-entry", sent.config.modelEntryId)
                assertEquals("selected-model", sent.config.model)
                assertEquals(0, sent.effectiveTools.length())
            }
            val result = AgentMultiModelFanout().runReadOnly(target, request, controller, provider)
            assertEquals(if (support == true) 1 else 0, calls)
            assertEquals(support == true, result.succeeded)
            if (support != true) {
                val code = if (support == false) "MODEL_VISION_UNSUPPORTED" else "MODEL_VISION_UNKNOWN"
                assertTrue(result.error.orEmpty(), result.error.orEmpty().contains(code))
            }
            assertEquals(listOf(image), request.images)
            assertEquals(support, target.config.visionSupport)
            assertTrue(controller.isCancelled)
        }
    }

    @Test fun sharedImageSnapshotCannotBypassEntryTriState() {
        for (type in listOf("image_url", "input_image", "image")) {
            for (support in listOf(false, null)) {
                var calls = 0
                val target = visionTarget(support)
                val snapshot = imageSnapshot(type)
                val request = FanoutRequest("question", listOf(target), messagesJson = snapshot)
                val result = AgentMultiModelFanout().runReadOnly(target, request, AgentRunController(),
                    visionProvider { calls++ })
                assertEquals(0, calls)
                assertEquals(FanoutBranchStatus.Failed, result.status)
                assertTrue(result.error.orEmpty().contains("MODEL_VISION_"))
                assertEquals(snapshot, request.messagesJson)
                assertTrue(request.images.isEmpty())
            }
        }
    }

    @Test fun supportedSharedSnapshotKeepsItsImagesAndSelectedIdentity() {
        var calls = 0
        val target = visionTarget(true)
        val snapshot = imageSnapshot("image_url")
        val request = FanoutRequest("question", listOf(target), messagesJson = snapshot)
        val result = AgentMultiModelFanout().runReadOnly(target, request, AgentRunController(),
            visionProvider { sent ->
                calls++
                assertEquals(snapshot, sent.messages.toString())
                assertEquals("selected-entry", sent.config.modelEntryId)
                assertEquals("selected-provider", sent.config.providerId)
                assertEquals(ProviderRequestPurpose.COMPARISON, sent.purpose)
                assertEquals(0, sent.effectiveTools.length())
            })
        assertTrue(result.error, result.succeeded)
        assertEquals(1, calls)
        assertEquals(snapshot, request.messagesJson)
    }

    @Test fun protocolWithoutImagesStillBlocksAForceEnabledEntry() {
        var calls = 0
        val target = visionTarget(true)
        val result = AgentMultiModelFanout().runReadOnly(target,
            FanoutRequest("question", listOf(target), messagesJson = imageSnapshot("image_url")),
            AgentRunController(), visionProvider(imageInput = false) { calls++ })
        assertEquals(0, calls)
        assertFalse(result.succeeded)
        assertTrue(result.error.orEmpty().contains("unsupported"))
    }

    @Test fun imageWordsInTextDoNotRequireConfirmedVisionSupport() {
        var calls = 0
        val target = visionTarget(null)
        val snapshot = JSONArray().put(JSONObject().put("role", "user")
            .put("content", "Explain the image_url and input_image field names")).toString()
        val result = AgentMultiModelFanout().runReadOnly(target,
            FanoutRequest("question", listOf(target), messagesJson = snapshot),
            AgentRunController(), visionProvider { calls++ })
        assertTrue(result.error, result.succeeded)
        assertEquals(1, calls)
    }

    @Test fun capabilityInitializationFailureStillReleasesTheController() {
        var calls = 0
        var releases = 0
        val controller = AgentRunController()
        controller.register { releases++ }
        val target = visionTarget(true)
        val provider = object : AgentProviderClient {
            override val id = "broken-capabilities"
            override val capabilities: ProviderCapabilities
                get() = error("capability fixture failed")
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                calls++
                error("provider must not run")
            }
        }
        val result = AgentMultiModelFanout().runReadOnly(target,
            FanoutRequest("question", listOf(target)), controller, provider)
        assertEquals(FanoutBranchStatus.Failed, result.status)
        assertEquals("capability fixture failed", result.error)
        assertEquals(0, calls)
        assertTrue(controller.isCancelled)
        assertEquals(1, releases)
    }

    private fun visionTarget(support: Boolean?) = FanoutModelTarget("selected-provider:selected-entry",
        "selected-entry", "Selected model", AgentModelClient.ModelConfig(
            providerId = "selected-provider", modelEntryId = "selected-entry",
            baseUrl = "https://example.invalid", apiKey = "fixture", model = "selected-model",
            systemPrompt = "", visionSupport = support))

    private fun visionProvider(imageInput: Boolean = true, onCall: (ProviderRequest) -> Unit) =
        object : AgentProviderClient {
            override val id = "vision-fixture"
            override val capabilities = ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS,
                true, false, imageInput, false, false, false)
            override fun complete(request: ProviderRequest, runController: AgentRunController,
                onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                onCall(request)
                return ProviderResponse(JSONObject().put("role", "assistant").put("content", "answer"))
            }
        }

    private fun imageSnapshot(type: String): String {
        val content = JSONArray()
            .put(JSONObject().put("type", "text").put("text", "question"))
            .put(JSONObject().put("type", type)
                .put("image_url", JSONObject().put("url", "data:image/png;base64,AA==")))
        val message = JSONObject().put("role", "user").put("content", content)
        return JSONArray().put(message).toString()
    }
}
