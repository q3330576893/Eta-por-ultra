package io.github.mangi.eta.data.repository

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.runOneShotShell
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.ProjectEntity
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.data.model.ProjectWorkingDirKind
import io.github.mangi.eta.data.model.toDomain
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 项目持久化仓库（移植自 eta-flat v4.4.0 的项目分组）。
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
        now: Long = System.currentTimeMillis(),
    ): Project = withContext(Dispatchers.IO) {
        val cleanName = name.trim().take(MAX_NAME_LENGTH)
        require(cleanName.isNotEmpty()) { "project_name_empty" }
        val normalized = normalizeWorkingDir(workingDirKind, workingDirPath)
        val project = Project(
            id = "proj-" + UUID.randomUUID().toString(),
            name = cleanName,
            instructions = instructions.trim().take(MAX_INSTRUCTIONS_LENGTH),
            workingDirKind = normalized.first,
            workingDirPath = normalized.second,
            createdAt = now,
            updatedAt = now,
        )
        EtaDatabase.get(context.applicationContext).projectDao().upsert(project.toEntity())
        project
    }

    suspend fun update(
        context: Context,
        project: Project,
        now: Long = System.currentTimeMillis(),
    ): Project = withContext(Dispatchers.IO) {
        val cleanName = project.name.trim().take(MAX_NAME_LENGTH)
        require(cleanName.isNotEmpty()) { "project_name_empty" }
        val normalized = normalizeWorkingDir(project.workingDirKind, project.workingDirPath)
        val updated = project.copy(
            name = cleanName,
            instructions = project.instructions.trim().take(MAX_INSTRUCTIONS_LENGTH),
            workingDirKind = normalized.first,
            workingDirPath = normalized.second,
            updatedAt = now,
        )
        EtaDatabase.get(context.applicationContext).projectDao().upsert(updated.toEntity())
        updated
    }

    suspend fun rename(context: Context, projectId: String, name: String, now: Long = System.currentTimeMillis()) {
        val current = project(context, projectId) ?: return
        update(context, current.copy(name = name), now)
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
            ProjectWorkingDirKind.ANDROID -> {
                val normalized = io.github.mangi.eta.agent.terminal.SharedFolderMounts
                    .normalizeSourcePath(trimmed)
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

    /** 列出工作区根目录下的一级子目录，供「已有工作区」快捷选择。 */
    suspend fun listWorkspaceSubdirectories(context: Context): List<String> = withContext(Dispatchers.IO) {
        val root = workspaceHostRoot(context.applicationContext)
        if (root.isDirectory && root.canRead()) {
            val canonicalRoot = runCatching { root.canonicalFile }.getOrElse { root }
            val direct = root.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
                .mapNotNull { child ->
                    val canonicalChild = runCatching { child.canonicalFile }.getOrNull() ?: return@mapNotNull null
                    child.name.takeIf { canonicalChild.toPath().startsWith(canonicalRoot.toPath()) }
                }
            if (direct.isNotEmpty() || !RootAccess.isGranted) return@withContext direct
        }
        if (!RootAccess.isGranted) return@withContext emptyList()
        val supervisor = ShellProcessSupervisor()
        try {
            val result = runOneShotShell(
                processSupervisor = supervisor,
                identity = "root",
                command = "if [ -d ${shellQuote(root.absolutePath)} ]; then cd ${shellQuote(root.absolutePath)} && find . -mindepth 1 -maxdepth 1 -type d; fi",
                timeoutSeconds = 10,
                environment = TerminalEnvironment.ANDROID,
                maxOutputBytes = 64 * 1024,
            )
            if (result.exitCode != 0) return@withContext emptyList()
            result.output.decodeToString()
                .lineSequence()
                .map { it.removePrefix("./").trim() }
                .filter { it.isNotEmpty() && !it.startsWith(".") && '/' !in it }
                .distinct()
                .sortedBy { it.lowercase(Locale.ROOT) }
                .toList()
        } finally {
            supervisor.beginClosing()
        }
    }

    /** 当前运行上下文下工作区在宿主机上的真实根目录。 */
    fun workspaceHostRoot(context: Context): File {
        val ctx = TerminalExecutionContext.capture(context.applicationContext)
        val path = if (
            ctx.linuxBackend == LinuxExecutionBackend.CHROOT &&
            !ctx.linuxRootfsPath.isNullOrBlank() &&
            RootAccess.isGranted
        ) {
            ctx.linuxHostWorkspacePath
        } else {
            ctx.androidWorkspacePath
        }
        return File(path)
    }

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
}

internal fun ProjectEntity.toModel(): Project = toDomain()

internal fun Project.toEntity(): ProjectEntity = ProjectEntity(
    id = id,
    name = name,
    instructions = instructions,
    workingDirKind = workingDirKind.wireValue,
    workingDirPath = workingDirPath,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
