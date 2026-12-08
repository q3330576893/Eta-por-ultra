package io.github.mangi.eta.ui.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caller regression: optional Home defaults must never silently detach the real app state. */
class AgentHomeCallerContractTest {
    @Test
    fun actualRootHomeCallSuppliesAllFourLivePlanAndPagingArguments() {
        val root = source("ui/app/AgentAppRoot.kt")
        val call = root.substringAfter("AgentHomeScreen(").substringBefore("ConversationNavigatorSheet(")
        val bindings = listOf(
            "taskPlanSnapshot = agentState.taskPlanSnapshot",
            "taskPlanRunId = agentState.taskPlanRunId",
            "canLoadEarlierMessages = agentState.canLoadEarlierMessages",
            "onLoadEarlierMessages = agentState::loadEarlierMessages",
        )
        bindings.forEach { binding ->
            assertEquals(binding, 1, Regex(Regex.escape(binding)).findAll(call).count())
        }
        val home = source("ui/screens/home/AgentHomeScreen.kt").substringAfter("AgentChatBody(")
        for (name in listOf("taskPlanSnapshot", "taskPlanRunId", "canLoadEarlierMessages",
            "onLoadEarlierMessages")) {
            assertTrue("Home forwards $name to the real body", home.contains("$name = $name"))
        }
        // 常驻「继续修复会话索引」按钮已下线：Root 不再绑定，Home 也不再转发。
        assertFalse(
            "Root must not bind the removed index-repair button",
            call.contains("onResumeConversationIndexRepair"),
        )
        assertFalse(
            "Home must not forward the removed index-repair button",
            home.contains("onResumeConversationIndexRepair"),
        )
        // 「取消加载」按钮已下线：Root/Home 均不再绑定或转发。
        assertFalse(
            "Root must not bind the removed cancel-loading button",
            call.contains("onCancelConversationLoading"),
        )
        assertFalse(
            "Home must not forward the removed cancel-loading button",
            home.contains("onCancelConversationLoading"),
        )
    }

    @Test
    fun chatBodySourceNoLongerReferencesRemovedLoadingButtons() {
        val body = source("ui/components/AgentChatBody.kt")
        assertFalse(
            "Chat body must not render the removed index-repair button",
            body.contains("eta_chat_resume_index_repair"),
        )
        assertFalse(
            "Chat body must not take the removed index-repair callback",
            body.contains("onResumeConversationIndexRepair"),
        )
        assertFalse(
            "Chat body must not render the removed cancel-loading button",
            body.contains("eta_chat_cancel_loading"),
        )
        assertFalse(
            "Chat body must not take the removed cancel-loading callback",
            body.contains("onCancelConversationLoading"),
        )
        // 保留的「加载更早」按钮必须照旧存在。
        assertTrue(body.contains("eta_chat_load_earlier"))

        // 翻看历史时的新消息悬浮胶囊必须存在。
        assertTrue(body.contains("chat_new_messages_count"))
        assertTrue(body.contains("unreadNewCount"))

        // 归档入口必须存在（侧栏菜单 + 根节点接线）。
        val panel = source("ui/components/ConversationPanePanel.kt")
        assertTrue(panel.contains("onConversationArchive"))
        assertTrue(panel.contains("action_archive"))
        val root = source("ui/app/AgentAppRoot.kt")
        assertTrue(root.contains("onConversationArchive = {"))
        assertTrue(root.contains("setConversationArchived"))

        // 消息点赞/点踩按钮与接线必须存在。
        assertTrue(body.contains("messageRatings"))
        assertTrue(body.contains("onRateMessage"))
        val item = source("ui/components/ChatMessageItem.kt")
        assertTrue(item.contains("chat_rate_up"))
        assertTrue(item.contains("chat_rate_down"))
        assertTrue(root.contains("onRateMessage = {"))
        assertTrue(root.contains("setMessageRating"))
    }

    @Test
    fun messageTimeUsesTheSharedAppearanceSettingForEveryMessageKind() {
        val item = source("ui/components/ChatMessageItem.kt")
        assertTrue(item.contains("showMessageTime: Boolean = LocalAppearanceSettings.current.showMessageTime"))
        assertEquals(4, Regex("showMessageTime = showMessageTime").findAll(item).count())
        assertTrue(item.contains("if (showMessageTime) {\n            MessageTimestampLabel(createdAt)"))
        assertTrue(item.contains("if (showMessageTime) formatMessageTimestamp(message.createdAt) else null"))

        val appearance = source("ui/AppearanceSettingsScreen.kt")
        assertTrue(appearance.contains("checked = appearance.showMessageTime"))
        assertTrue(appearance.contains("current.copy(showMessageTime = enabled)"))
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

    @Test
    fun regenerateWithAnotherModelOnlyOverridesTheRunAndKeepsTheConversationBinding() {
        val state = source("ui/app/AgentAppState.kt")
        // 重答入口接受一次性模型覆盖。
        assertTrue(state.contains("fun regenerateMessage(messageId: String, modelId: String? = null)"))
        assertTrue(state.contains("modelIdOverride: String? = null"))
        // 解析顺序：图片冻结条目 > 本轮覆盖 > 会话当前模型。
        assertTrue(
            state.contains(
                "val runModelId = imageConfig?.modelEntryId?.takeIf(String::isNotBlank)\n" +
                    "            ?: modelIdOverride?.takeIf(String::isNotBlank)\n" +
                    "            ?: state.effectiveModelId",
            ),
        )
        // 覆盖只作用于本次运行：会话绑定保持原值，避免「换一次」变成「换整段对话」。
        assertTrue(
            state.contains(
                "modelId = if (modelIdOverride.isNullOrBlank()) runModelId else state.modelId,",
            ),
        )
        assertEquals(
            2,
            Regex(Regex.escape("modelIdOverride = modelId")).findAll(state).count(),
        )

        // 动作、Root 分发、模型面板与确认弹窗共用同一条链路。
        val root = source("ui/app/AgentAppRoot.kt")
        assertTrue(root.contains("is AgentHomeAction.RegenerateMessageWithModel -> {"))
        assertTrue(root.contains("regenerateModelMessageId = action.id"))
        assertTrue(root.contains("regenerateModelShow = true"))
        assertTrue(root.contains("RegenerateWithModelSheet("))
        assertTrue(root.contains("show = regenerateModelShow"))
        assertTrue(root.contains("agentState.regenerateMessage(messageId, modelId)"))
        assertTrue(root.contains("agentState.regenerateMessage(target.messageId, target.modelId)"))
        assertTrue(root.contains("val modelId: String? = null,"))

        // Home 只负责把点击变成动作，Body/Item 只负责把点击传上来。
        val home = source("ui/screens/home/AgentHomeScreen.kt")
        assertTrue(home.contains("AgentHomeAction.RegenerateMessageWithModel(id)"))
        assertTrue(home.contains("onRegenerateWithModel = onRegenerateWithModel"))
        val body = source("ui/components/AgentChatBody.kt")
        assertTrue(body.contains("onRegenerateWithModel: ((String) -> Unit)? = null"))
        // 两处直传（会话正文与消息列表）+ 一处按消息 id 记住的 item 级回调。
        assertEquals(
            3,
            Regex(Regex.escape("onRegenerateWithModel = onRegenerateWithModel")).findAll(body).count(),
        )
        assertTrue(body.contains("onRegenerateWithModel = onRegenerateWithModel?.let { callback ->"))
        val item = source("ui/components/ChatMessageItem.kt")
        assertTrue(item.contains("onRegenerateWithModel: ((String) -> Unit)? = null"))
        assertTrue(item.contains("R.string.chat_regenerate_with_model"))
        assertTrue(item.contains("Icons.Rounded.SwapHoriz"))
    }

    private fun source(path: String): String {
        val relative = "app/src/main/kotlin/io/github/mangi/eta/$path"
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        val file = generateSequence(start) { it.parentFile }
            .map { File(it, relative) }.firstOrNull(File::isFile)
        requireNotNull(file) { "Repository source missing: $relative" }
        // 源码在 Windows 检出下是 CRLF；契约断言按 LF 书写，这里统一换行符。
        return file.readText().replace("\r\n", "\n").replace('\r', '\n')
    }
}
