package io.github.mangi.eta.ui.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caller regression: optional Home defaults must never silently detach the real app state. */
class AgentHomeCallerContractTest {
    @Test
    fun actualRootHomeCallSuppliesAllSixLivePlanAndPagingArguments() {
        val root = source("ui/app/AgentAppRoot.kt")
        val call = root.substringAfter("AgentHomeScreen(").substringBefore("ConversationNavigatorSheet(")
        val bindings = listOf(
            "taskPlanSnapshot = agentState.taskPlanSnapshot",
            "taskPlanRunId = agentState.taskPlanRunId",
            "canLoadEarlierMessages = agentState.canLoadEarlierMessages",
            "onLoadEarlierMessages = agentState::loadEarlierMessages",
            "onCancelConversationLoading = agentState::cancelConversationLoading",
            "onResumeConversationIndexRepair = agentState::resumeConversationIndexRepair",
        )
        bindings.forEach { binding ->
            assertEquals(binding, 1, Regex(Regex.escape(binding)).findAll(call).count())
        }
        val home = source("ui/screens/home/AgentHomeScreen.kt").substringAfter("AgentChatBody(")
        for (name in listOf("taskPlanSnapshot", "taskPlanRunId", "canLoadEarlierMessages",
            "onLoadEarlierMessages", "onCancelConversationLoading", "onResumeConversationIndexRepair")) {
            assertTrue("Home forwards $name to the real body", home.contains("$name = $name"))
        }
    }

    @Test
    fun actualSettingsAndTargetCallersCarryTransientPayloadToRealConsumers() {
        val root = source("ui/app/AgentAppRoot.kt")
        val settings = root.substringAfter("SettingsScreen(").substringBefore("entry<AppRoute.ConversationCategories>")
        assertTrue(settings.contains("onNavigateDestination = ::openSettingsDestination"))
        assertTrue(settings.contains("destination = settingsNavigation.destinationFor(AppRoute.Settings)"))
        assertTrue(settings.contains("onDestinationConsumed = settingsNavigation::consume"))
        val virtual = root.substringAfter("tasks.VirtualScreenSettingsScreen(").substringBefore("entry<AppRoute.SpeechSettings>")
        assertTrue(virtual.contains("destination = settingsNavigation.destinationFor(AppRoute.VirtualScreen)"))
        assertTrue(virtual.contains("onDestinationConsumed = settingsNavigation::consume"))
        val model = source("ui/settings/SettingsModelDestinationScreen.kt").substringAfter("ProviderModelsTab(")
        assertTrue(model.contains("settingsDestination = destination"))
        assertTrue(model.contains("onSettingsDestinationConsumed = onDestinationConsumed"))
    }

    private fun source(path: String): String {
        val relative = "app/src/main/kotlin/io/github/mangi/eta/$path"
        val file = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .map { File(it, relative) }.firstOrNull(File::isFile)
        requireNotNull(file) { "Repository source missing: $relative" }
        return file.readText()
    }
}
