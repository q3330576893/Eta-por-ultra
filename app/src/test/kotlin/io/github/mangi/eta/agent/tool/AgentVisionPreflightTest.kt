package io.github.mangi.eta.agent.tool

import android.app.Application
import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootShellDeviceController
import io.github.mangi.eta.agent.model.AgentModelClient
import io.github.mangi.eta.agent.model.AgentScreenObservationContract
import io.github.mangi.eta.core.AgentLogger
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.Settings
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AgentVisionPreflightTest {
    @Test fun supportedSnapshotIsAllowedWithoutChangingItsRoute() {
        val selected = config(true)
        assertNull(AgentVisionPreflight.failure(selected))
        assertEquals("selected-provider", selected.providerId)
        assertEquals("selected-model", selected.model)
    }

    @Test fun unsupportedSnapshotReportsTheActualProviderModelAndProvenance() {
        val failure = checkNotNull(AgentVisionPreflight.failure(config(false)))
        assertEquals("MODEL_VISION_UNSUPPORTED", failure.code)
        val json = failure.toJson()
        assertFalse(json.getBoolean("ok"))
        assertEquals("selected-provider", json.getString("provider_id"))
        assertEquals("selected-model", json.getString("model"))
        assertEquals("MANUAL", json.getString("capability_source"))
        assertFalse(json.getBoolean("automatic_model_routing"))
    }

    @Test fun unknownMetadataIsNotInferredFromARecognizableModelName() {
        val unknown = config(null).copy(model = "gpt-4o", visionCapabilitySource = null)
        val failure = checkNotNull(AgentVisionPreflight.failure(unknown))
        assertEquals("MODEL_VISION_UNKNOWN", failure.code)
        assertEquals("gpt-4o", failure.model)
        assertEquals("UNKNOWN", failure.toJson().getString("capability_source"))
    }

    @Test fun missingLegacySnapshotIsUnknownAndDoesNotSelectAnotherModel() {
        val failure = checkNotNull(AgentVisionPreflight.failure(null))
        assertEquals("MODEL_VISION_UNKNOWN", failure.code)
        assertEquals("", failure.providerId)
        assertEquals("", failure.model)
        assertFalse(failure.toJson().getBoolean("automatic_model_routing"))
    }

    @Test fun changingALaterSnapshotDoesNotAlterAnAcceptedRun() {
        val accepted = config(true)
        val later = accepted.copy(visionSupport = false)
        assertNull(AgentVisionPreflight.failure(accepted))
        assertEquals("MODEL_VISION_UNSUPPORTED", AgentVisionPreflight.failure(later)?.code)
        assertTrue(accepted.visionSupport == true)
    }

    @Test fun textOnlyResultsAreReturnedUnchangedEvenWithUnknownCapabilities() {
        val result = AgentModelClient.ToolResult("plain text without JSON", command = "already executed")
        assertSame(result, AgentVisionPreflight.filterResult(config(null), result))
        assertSame(result, AgentVisionPreflight.filterResult(config(false), result))
    }

    @Test fun supportedImageResultsAreReturnedUnchanged() {
        val result = AgentModelClient.ToolResult("""{"ok":true}""", listOf(image()))
        assertSame(result, AgentVisionPreflight.filterResult(config(true), result))
    }

    @Test fun unsolicitedImagesCannotTurnASuccessfulSideEffectIntoAFailure() {
        for (support in listOf(false, null)) {
            val original = AgentModelClient.ToolResult(
                content = """{"ok":true,"code":"ACTION_DONE","receipt":"one-operation"}""",
                images = listOf(image(), image()), sensitive = true, command = "one-operation",
            )
            val filtered = AgentVisionPreflight.filterResult(config(support), original)
            val json = JSONObject(filtered.content)
            assertTrue(json.getBoolean("ok"))
            assertEquals("ACTION_DONE", json.getString("code"))
            assertEquals("one-operation", json.getString("receipt"))
            assertEquals(2, json.getJSONObject("_eta_image_omission").getInt("omitted_image_count"))
            assertEquals("one-operation", filtered.command)
            assertTrue(filtered.sensitive)
            assertTrue(filtered.images.isEmpty())
            assertEquals(2, original.images.size)
            assertFalse(JSONObject(original.content).has("_eta_image_omission"))
        }
    }

    @Test fun failedActionStatusAndPrivacyMetadataAlsoSurviveImageFiltering() {
        val original = AgentModelClient.ToolResult(
            """{"ok":false,"code":"ACTION_OUTCOME_UNKNOWN"}""", listOf(image()),
            sensitive = false, command = "original-command",
        )
        val filtered = AgentVisionPreflight.filterResult(config(false), original)
        assertFalse(JSONObject(filtered.content).getBoolean("ok"))
        assertEquals("ACTION_OUTCOME_UNKNOWN", JSONObject(filtered.content).getString("code"))
        assertFalse(filtered.sensitive)
        assertEquals(original.command, filtered.command)
    }

    @Test fun nonJsonToolTextIsPreservedWhenAnUnsolicitedImageIsOmitted() {
        val filtered = AgentVisionPreflight.filterResult(config(null),
            AgentModelClient.ToolResult("operation completed once", listOf(image())))
        assertTrue(filtered.content.startsWith("operation completed once\n"))
        assertTrue(filtered.content.contains("MODEL_VISION_UNKNOWN"))
        assertTrue(filtered.images.isEmpty())
    }

    @Test fun explicitScreenshotsAreRejectedBeforeTheObservationProviderRuns() {
        for (support in listOf(false, null)) {
            var observations = 0
            localTools(config(support)) { _ ->
                observations++
                observation(image())
            }.use { tools ->
                val result = tools.execute(call("observe_screen", """{"include_screenshot":true}"""))
                val expected = if (support == false) "MODEL_VISION_UNSUPPORTED" else "MODEL_VISION_UNKNOWN"
                assertEquals(result.content, expected, JSONObject(result.content).getString("code"))
                assertEquals(0, observations)
                assertTrue(result.images.isEmpty())
            }
        }
    }

    @Test fun unknownModelsCanStillObserveTextWithoutRequestingScreenshotFallback() {
        var received: AgentScreenObservationContract.Options? = null
        localTools(config(null)) { options ->
            received = options
            observation()
        }.use { tools ->
            val result = tools.execute(call("observe_screen", "{}"))
            assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
            assertFalse(checkNotNull(received).includeScreenshot)
            assertTrue(checkNotNull(received).includeUiTree)
            assertTrue(result.images.isEmpty())
        }
    }

    @Test fun supportedScreenshotUsesTheSameFrozenConfigAndKeepsTheImage() {
        var observations = 0
        localTools(config(true)) { options ->
            assertTrue(options.includeScreenshot)
            observations++
            observation(image())
        }.use { tools ->
            val result = tools.execute(call("observe_screen", """{"include_screenshot":true}"""))
            assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
            assertEquals(1, observations)
            assertEquals(listOf(image()), result.images)
        }
    }

    @Test fun readImageRejectsUnknownCapabilityBeforePathParsingOrRootAccess() {
        val context = RuntimeEnvironment.getApplication() as Context
        val root = BoundedRootCommandExecutor(QuietLogger, rootAvailable = { error("root must not be queried") })
        val tools = AgentImageTools(context, root, rootAvailable = { error("root must not be queried") })
        // Missing path would throw if parsing, copying or decoding were reached.
        val result = tools.readImage(JSONObject(), config(null))
        assertEquals("MODEL_VISION_UNKNOWN", JSONObject(result.content).getString("code"))
        assertTrue(result.sensitive)
        assertTrue(result.images.isEmpty())
    }

    private fun config(support: Boolean?) = AgentModelClient.ModelConfig(
        providerId = "selected-provider", baseUrl = "https://example.invalid", apiKey = "",
        model = "selected-model", systemPrompt = "", visionSupport = support,
        visionCapabilitySource = if (support == null) null else ModelSource.MANUAL,
    )

    private fun image() = AgentModelClient.ModelImage("never-read://fixture", "image/png", 1)
    private fun call(name: String, arguments: String) = AgentModelClient.ToolCall("vision-fixture", name, arguments)
    private fun observation(image: AgentModelClient.ModelImage? = null) = RootShellDeviceController.Observation(
        JSONObject().put("ok", true).put("observation_id", "vision-fixture").toString(), image, null, null,
    )

    private fun localTools(
        selected: AgentModelClient.ModelConfig,
        provider: (AgentScreenObservationContract.Options) -> RootShellDeviceController.Observation,
    ) = AgentLocalTools(
        context = RuntimeEnvironment.getApplication() as Context, logger = QuietLogger,
        browserRunId = "vision-fixture", modelConfig = selected,
        browserToolsEnabled = { false }, terminalToolsEnabled = { false }, memoryToolsEnabled = { false },
        rootAvailable = { true }, deviceDirectToolsEnabled = { true },
        deviceSensitiveReadToolsEnabled = { true },
        virtualScreenSettings = { Settings(virtualScreenEnabled = false) },
        initialVirtualRouting = false, screenObservationProvider = provider,
    )

    private object QuietLogger : AgentLogger {
        override fun debug(message: () -> String) = Unit
        override fun info(message: String) = Unit
        override fun warn(message: String) = Unit
        override fun error(message: String, throwable: Throwable?) = Unit
    }
}
