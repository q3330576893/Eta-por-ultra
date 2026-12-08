package io.github.mangi.eta.ui.model

import io.github.mangi.eta.data.model.ReasoningEffort

sealed interface AgentHomeAction {
    data object ResumeInterruptedRun : AgentHomeAction
    data object DismissInterruptedRun : AgentHomeAction
    data object CompactContext : AgentHomeAction
    data class ReasoningEffortChanged(val effort: ReasoningEffort) : AgentHomeAction
    data class ModelSelected(val modelId: String) : AgentHomeAction
    data class SubmitMessage(val text: String) : AgentHomeAction

    /** 跳到指定会话：别的会话有卡在等时，点提示直接过去。 */
    data class OpenConversation(val conversationKey: String) : AgentHomeAction
    data class InterruptAndSubmitMessage(val text: String) : AgentHomeAction
    data class QueueMessage(val text: String) : AgentHomeAction
    data class SteerQueuedMessage(val id: String) : AgentHomeAction
    data class RecallQueuedMessage(val id: String, val currentDraftText: String) : AgentHomeAction
    data class RemoveQueuedMessage(val id: String) : AgentHomeAction
    data object StopRun : AgentHomeAction
    data object PauseRun : AgentHomeAction
    data object ResumeRun : AgentHomeAction
    data class ImageAttached(val uri: String) : AgentHomeAction
    data class RemoveImage(val id: String) : AgentHomeAction
    data class FilesAttached(val uris: List<String>) : AgentHomeAction
    data class FolderAttached(val uri: String) : AgentHomeAction
    data class FilePathAttached(val path: String) : AgentHomeAction
    data class RemoveFileReference(val id: String) : AgentHomeAction
    data class EditMessage(val id: String) : AgentHomeAction
    data object CancelMessageEdit : AgentHomeAction
    data object SearchJumpConsumed : AgentHomeAction
    /** 会话框上方小白条上滑：打开会话导航面板。 */
    data object OpenConversationNavigator : AgentHomeAction
    /** 命令确认卡：确认执行 / 收起。 */
    data object ConfirmAgentCommand : AgentHomeAction
    /** 面板里点了一条（命令 / 技能 / 模型），按条目 key 回查。 */
    data class PickPaletteEntry(val entryKey: String) : AgentHomeAction
    data object CloseCommandPalette : AgentHomeAction
    /** 长按面板条目：摊开完整描述。 */
    data class ShowPaletteEntryDetail(val entryKey: String) : AgentHomeAction
    data object DismissCommandResult : AgentHomeAction
    /** 快捷结果卡回调携带代次，旧卡片的输入与点击不会覆盖新任务。 */
    data class QuickActionCityInput(val generation: Long, val query: String) : AgentHomeAction
    data class QuickActionCitySelected(val generation: Long, val cityId: Long) : AgentHomeAction
    data class QuickActionRetry(val generation: Long) : AgentHomeAction
    data class QuickActionRefresh(val generation: Long) : AgentHomeAction
    data class DismissQuickAction(val generation: Long) : AgentHomeAction
    /** 用户主动提交当前会话已经回答、仍待送达的提问；草稿保持原样。 */
    data class ContinueAnsweredQuestions(val conversationKey: String) : AgentHomeAction
    /** 工具与技能面板：切换某个 MCP 服务器 / 技能的启用状态。 */
    data class ToggleMcpServer(val serverId: String, val enabled: Boolean) : AgentHomeAction
    data class ToggleSkill(val skillId: String, val enabled: Boolean) : AgentHomeAction
    /** @ 引用：挂上 / 去掉一条历史消息。 */
    data class AttachMessageReference(val reference: MessageReferenceUi) : AgentHomeAction
    data class RemoveMessageReference(val messageId: String) : AgentHomeAction
    data object DismissAgentCommandConfirm : AgentHomeAction
    data class DeleteMessage(val id: String) : AgentHomeAction
    data class RegenerateMessage(val id: String) : AgentHomeAction
    /** 换一个模型重答这一条：先选模型，再走与重答相同的确认流程。 */
    data class RegenerateMessageWithModel(val id: String) : AgentHomeAction
    data class SelectReplyCandidate(val id: String, val index: Int) : AgentHomeAction
    /** 以这条消息为分叉点，复制出一条新会话。 */
    data class ForkMessage(val id: String) : AgentHomeAction
    data object OpenTools : AgentHomeAction
    data object OpenSkills : AgentHomeAction
    data object OpenPermissions : AgentHomeAction
    data object OpenSystemEnhance : AgentHomeAction
    data object OpenSettings : AgentHomeAction
    data object OpenBrowser : AgentHomeAction
}

sealed interface PermissionHealthAction {
    data class OpenItemAction(val itemId: String) : PermissionHealthAction
    data object NavigateBack : PermissionHealthAction
}

sealed interface AgentToolsAction {
    data object OpenEnhancements : AgentToolsAction
    data object OpenPermissions : AgentToolsAction
    data object NavigateBack : AgentToolsAction
    data object OpenBrowser : AgentToolsAction
    data object OpenWebToolsSettings : AgentToolsAction
}

sealed interface AgentSkillsAction {
    data object NavigateBack : AgentSkillsAction
    data class ImportZip(val uri: String) : AgentSkillsAction
    data object ConfirmZipReplacement : AgentSkillsAction
    data object CancelZipReplacement : AgentSkillsAction
    data object DismissNotice : AgentSkillsAction
    data class ToggleSkill(val skillId: String, val enabled: Boolean) : AgentSkillsAction
    data class DeleteSkill(val skillId: String) : AgentSkillsAction
    data class ReinstallBuiltin(val skillId: String) : AgentSkillsAction
    /** 打开插件来源的 GitHub 面板，并预填该来源仓库。 */
    data class OpenGithubSource(val repository: String) : AgentSkillsAction
    /** 修改仓库地址（也用于自定义仓库输入）。 */
    data class GithubRepositoryChanged(val repository: String) : AgentSkillsAction
    /** 列出该仓库可安装的 Skill。 */
    data object GithubInspect : AgentSkillsAction
    /** 勾选/取消一个候选 Skill。 */
    data class GithubToggleCandidate(val path: String) : AgentSkillsAction
    /** 安装已勾选的 Skill。 */
    data object GithubInstall : AgentSkillsAction
    /** 关闭 GitHub 面板。 */
    data object CloseGithub : AgentSkillsAction
    /** 检查所有有来源记录的 Skill 是否有更新（限流由 Store 负责）。 */
    data object CheckUpdates : AgentSkillsAction
    /** 检查单个 Skill 是否有更新。 */
    data class CheckUpdate(val skillId: String) : AgentSkillsAction
    /** 走既有安装流程把该 Skill 替换为来源仓库的最新版本。 */
    data class UpdateSkill(val skillId: String) : AgentSkillsAction
}

sealed interface AgentSystemEnhanceAction {
    data object NavigateBack : AgentSystemEnhanceAction
    data object RequestRoot : AgentSystemEnhanceAction
    data object RefreshRoot : AgentSystemEnhanceAction
}

sealed interface AgentMemoryAction {
    data object NavigateBack : AgentMemoryAction
    data class ToggleEnabled(val enabled: Boolean) : AgentMemoryAction
    data class ToggleAutoMemory(val enabled: Boolean) : AgentMemoryAction
    data class ToggleAutoSkills(val enabled: Boolean) : AgentMemoryAction
    data class ToggleAutoCompact(val enabled: Boolean) : AgentMemoryAction
    data class DraftChanged(val content: String) : AgentMemoryAction
    data object Save : AgentMemoryAction
    data object Clear : AgentMemoryAction
    data object DismissNotice : AgentMemoryAction
}
