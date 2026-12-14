package io.github.mangi.eta.data.repository

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.eta.agent.terminal.SharedFolderMounts
import io.github.mangi.eta.agent.terminal.TerminalDirectoryBrowser
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.data.model.ProjectWorkingDirKind
import io.github.mangi.eta.data.model.toDomain
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 项目持久化仓库（移植自 eta-flat v4.5.0 的项目分组）。
 *
 * 只负责「项目行」与「会话归属」两件事：删除项目永远不碰磁盘上的任何目录或文件，
 * 只把会话的 project_id 置空，历史对话照旧可读。
 */
internal object ProjectRepository {
    const val MAX_NAME_LENGTH = 60
    const val MAX_INSTRUCTIONS_LENGTH = 8_000
    private val INVALID_SEGMENT_CHARS = Regex("[\\u0000\\r\\n]")

    suspend fun projects(context: Context): List<Project> = withContext(Dispatchers.IO) {
        EtaDatabase.get(context.applicationContext).projectDao().projects().map { it.toDomain() }
    }

    suspend fun project(context: Context, projectId: String): Project? = withContext(Dispatchers.IO) {
        EtaDatabase.get(context.applicationContext).projectDao().projectById(projectId)?.toDomain()
    }

    /** 会话 → 项目映射；独立对话不进表，省一次全表扫描。 */
    suspend fun assignment(context: Context): Map<String, String> = withContext(Dispatchers.IO) {
        EtaDatabase.get(context.applicationContext)
            .conversationDao()
            .conversationProjectAssignments()
            .mapNotNull { row -> row.projectId?.takeIf { it.isNotBlank() }?.let { row.id to it } }
            .toMap()
    }

    suspend fun create(
        context: Context,
        name: String,
        instructions: String = "",
        workingDirKind: ProjectWorkingDirKind = ProjectWorkingDirKind.NONE,
        workingDirPath: String? = null,
        createDirIfMissing: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): Project = withContext(Dispatchers.IO) {
        val cleanName = name.trim().take(MAX_NAME_LENGTH)
        require(cleanName.isNotEmpty()) { "project_name_empty" }
        val (resolvedKind, resolvedPath) = normalizeWorkingDir(workingDirKind, workingDirPath)
        if (createDirIfMissing) ensureLinuxDirectory(context.applicationContext, resolvedKind, resolvedPath)
        val project = Project(
            id = "proj-" + UUID.randomUUID().toString(),
            name = cleanName,
            instructions = instructions.trim().take(MAX_INSTRUCTIONS_LENGTH),
            workingDirKind = resolvedKind,
            workingDirPath = resolvedPath,
            createdAt = now,
            updatedAt = now,
        )
        EtaDatabase.get(context.applicationContext).projectDao().upsert(project.toEntity())
        project
    }

    suspend fun update(
        context: Context,
        project: Project,
        createDirIfMissing: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): Project = withContext(Dispatchers.IO) {
        val cleanName = project.name.trim().take(MAX_NAME_LENGTH)
        require(cleanName.isNotEmpty()) { "project_name_empty" }
        val (resolvedKind, resolvedPath) = normalizeWorkingDir(project.workingDirKind, project.workingDirPath)
        if (createDirIfMissing) ensureLinuxDirectory(context.applicationContext, resolvedKind, resolvedPath)
        val updated = project.copy(
            name = cleanName,
            instructions = project.instructions.trim().take(MAX_INSTRUCTIONS_LENGTH),
            workingDirKind = resolvedKind,
            workingDirPath = resolvedPath,
            updatedAt = now,
        )
        EtaDatabase.get(context.applicationContext).projectDao().upsert(updated.toEntity())
        updated
    }

    suspend fun rename(context: Context, projectId: String, name: String, now: Long = System.currentTimeMillis()) {
        val current = project(context, projectId) ?: return
        update(context, current.copy(name = name), now = now)
    }

    /** 删除项目：仅解除归属，会话与磁盘目录都保留。 */
    suspend fun delete(context: Context, projectId: String) = withContext(Dispatchers.IO) {
        EtaDatabase.get(context.applicationContext).projectDao().deleteAndDetach(projectId)
    }

    suspend fun moveConversation(context: Context, conversationId: String, projectId: String?) =
        withContext(Dispatchers.IO) {
            val db = EtaDatabase.get(context.applicationContext)
            val now = System.currentTimeMillis()
            db.withTransaction {
                db.conversationDao().setConversationProject(conversationId, projectId, now)
                projectId?.let { db.projectDao().touch(it, now) }
            }
        }

    suspend fun moveConversations(context: Context, conversationIds: List<String>, projectId: String?) =
        withContext(Dispatchers.IO) {
            if (conversationIds.isEmpty()) return@withContext
            val db = EtaDatabase.get(context.applicationContext)
            val now = System.currentTimeMillis()
            db.withTransaction {
                db.conversationDao().setConversationsProject(
                    conversationIds = conversationIds,
                    projectId = projectId,
                    updatedAt = now,
                )
                projectId?.let { db.projectDao().touch(it, now) }
            }
        }

    /** 项目指令（给提示词注入用）；项目不存在时返回 null。 */
    suspend fun instructionsFor(context: Context, projectId: String): String? =
        project(context, projectId)?.instructions?.takeIf { it.isNotBlank() }

    /** 项目名 → 工作区目录名候选，避免中文名生成空目录。 */
    fun suggestWorkspaceSlug(name: String): String {
        val ascii = buildString {
            var lastDash = false
            for (ch in name.trim().lowercase(Locale.ROOT)) {
                when {
                    ch in 'a'..'z' || ch in '0'..'9' || ch == '_' -> {
                        append(ch)
                        lastDash = false
                    }
                    ch == '-' || ch == ' ' || ch == '.' || ch == '/' -> {
                        if (isNotEmpty() && !lastDash) {
                            append('-')
                            lastDash = true
                        }
                    }
                }
            }
        }.trim('-').take(40)
        return ascii.ifBlank { "project-" + UUID.randomUUID().toString().take(6) }
    }

    /** 规范化 Linux 绝对目录；拒绝相对路径、根目录与控制字符。 */
    fun normalizeLinuxPath(raw: String): String? {
        if ('\u0000' in raw) return null
        return SharedFolderMounts.normalizeSourcePath(raw)
    }

    /** 项目目录在 Linux 中的绝对路径；Android 目录不在此列。 */
    fun linuxPathOf(project: Project): String? = linuxPathOf(project.workingDirKind, project.workingDirPath)

    private fun linuxPathOf(kind: ProjectWorkingDirKind, rawPath: String?): String? {
        val raw = rawPath ?: return null
        return when (kind) {
            ProjectWorkingDirKind.WORKSPACE -> normalizeWorkspaceRelativePath(raw)?.let { relative ->
                if (relative == ".") TerminalRuntime.LINUX_WORKSPACE_PATH else "${TerminalRuntime.LINUX_WORKSPACE_PATH}/$relative"
            }
            ProjectWorkingDirKind.LINUX -> normalizeLinuxPath(raw)
            ProjectWorkingDirKind.NONE, ProjectWorkingDirKind.ANDROID -> null
        }
    }

    /** 把路径整理成「种类 + 规范化路径」，非法路径一律回落到「不绑定目录」。 */
    fun normalizeWorkingDir(
        kind: ProjectWorkingDirKind,
        rawPath: String?,
    ): Pair<ProjectWorkingDirKind, String?> {
        val trimmed = rawPath?.trim().orEmpty()
        if (kind == ProjectWorkingDirKind.NONE || trimmed.isEmpty()) {
            return ProjectWorkingDirKind.NONE to null
        }
        return when (kind) {
            ProjectWorkingDirKind.NONE -> ProjectWorkingDirKind.NONE to null
            ProjectWorkingDirKind.WORKSPACE -> {
                val normalized = normalizeWorkspaceRelativePath(trimmed)
                    ?: return ProjectWorkingDirKind.NONE to null
                ProjectWorkingDirKind.WORKSPACE to normalized
            }
            ProjectWorkingDirKind.LINUX -> {
                val normalized = normalizeLinuxPath(trimmed)
                    ?: return ProjectWorkingDirKind.NONE to null
                ProjectWorkingDirKind.LINUX to normalized
            }
            ProjectWorkingDirKind.ANDROID -> {
                val normalized = SharedFolderMounts.normalizeSourcePath(trimmed)
                    ?: return ProjectWorkingDirKind.NONE to null
                ProjectWorkingDirKind.ANDROID to normalized
            }
        }
    }

    /**
     * 把用户输入的「工作区相对路径」规范化。
     *
     * 返回 null 表示非法输入（含控制字符、绝对路径、`..` 越界）；
     * 返回 `"."` 表示工作区根目录本身。
     */
    fun normalizeWorkspaceRelativePath(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || INVALID_SEGMENT_CHARS.containsMatchIn(trimmed)) return null
        val workspacePath = TerminalRuntime.LINUX_WORKSPACE_PATH
        val stripped = when {
            trimmed == workspacePath || trimmed == "$workspacePath/" -> "."
            trimmed.startsWith("$workspacePath/") -> trimmed.removePrefix("$workspacePath/")
            trimmed.startsWith("/") -> return null
            else -> trimmed
        }
        val segments = mutableListOf<String>()
        for (part in stripped.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> return null
                else -> segments += part
            }
        }
        return if (segments.isEmpty()) "." else segments.joinToString("/")
    }

    /** 新建项目时按需创建 Linux 目录；Android 目录由用户选择已有文件夹，不代为创建。 */
    private fun ensureLinuxDirectory(context: Context, kind: ProjectWorkingDirKind, path: String?) {
        val linuxPath = linuxPathOf(kind, path) ?: return
        val executionContext = TerminalExecutionContext.capture(context)
        TerminalDirectoryBrowser(executionContext).use { browser ->
            browser.ensureDirectory(executionContext.linuxEnvironment, linuxPath)
        }
    }
}
