package io.github.mangi.eta.agent.project

import io.github.mangi.eta.agent.terminal.SharedFolderMount
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.data.model.ProjectWorkingDirKind
import io.github.mangi.eta.data.repository.ProjectRepository
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectRunContextTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun normalizeWorkspaceRelativePathAcceptsCleanPathsAndRejectsTraversal() {
        val normalize = ProjectRepository::normalizeWorkspaceRelativePath
        assertEquals("eta-demo", normalize("eta-demo"))
        assertEquals("apps/eta", normalize("/workspace/apps/eta/"))
        assertEquals(".", normalize("/workspace"))
        assertEquals(".", normalize("/workspace/"))
        assertEquals(".", normalize("."))
        assertEquals(".", normalize("./"))
        assertNull(normalize("../etc"))
        assertNull(normalize("apps/../../etc"))
        assertNull(normalize("/storage/emulated/0"))
        assertNull(normalize("/etc/passwd"))
        assertNull(normalize("bad\u0000name"))
        assertNull(normalize(""))
        assertNull(normalize("   "))
    }

    @Test
    fun projectWithoutWorkingDirectoryResolvesToNull() {
        val baseContext = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = null,
            userWorkspacePath = tempFolder.newFolder("ws-none").absolutePath,
        )
        val noneProject = Project(id = "p-none", name = "Topic Only")
        assertNull(ProjectWorkingDirResolver.resolve(noneProject, baseContext))

        // 声明了 NONE 但残留了路径时也必须忽略。
        val noneWithPath = Project(
            id = "p-none-2",
            name = "Topic Only With Path",
            workingDirKind = ProjectWorkingDirKind.NONE,
            workingDirPath = "leftover",
        )
        assertNull(ProjectWorkingDirResolver.resolve(noneWithPath, baseContext))

        // 工作区路径非法（穿越 / 绝对路径）时解析失败，运行回落到默认工作区。
        val escaping = Project(
            id = "p-escape",
            name = "Escape",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "../etc",
        )
        assertNull(ProjectWorkingDirResolver.resolve(escaping, baseContext))
        val absolute = Project(
            id = "p-abs",
            name = "Absolute",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "/etc/passwd",
        )
        assertNull(ProjectWorkingDirResolver.resolve(absolute, baseContext))
    }

    @Test
    fun workingDirResolverMapsWorkspaceAndAndroidMountsAccurately() {
        val workspaceRoot = tempFolder.newFolder("workspace")
        val subProjectDir = File(workspaceRoot, "my-app").apply { mkdirs() }
        val androidDir = tempFolder.newFolder("android-projects")
        // 共享文件夹换算要求宿主为 POSIX 路径（Linux/Android）；Windows 宿主无法规范化 C:\ 路径，跳过。
        assumeTrue(androidDir.absolutePath.startsWith("/"))
        val nestedAndroid = File(androidDir, "mobile/eta").apply { mkdirs() }
        val isPosixHost = androidDir.absolutePath.startsWith("/")
        val mountSourcePath = if (isPosixHost) androidDir.absolutePath else "/mnt/eta-test/android-projects"
        val mountedNestedPath = if (isPosixHost) nestedAndroid.absolutePath else "$mountSourcePath/mobile/eta"

        val baseContext = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = null,
            userWorkspacePath = workspaceRoot.absolutePath,
            sharedMounts = listOf(SharedFolderMount(name = "code", sourcePath = mountSourcePath)),
        )

        val workspaceProject = Project(
            id = "p-ws",
            name = "My App",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "my-app",
        )
        val resolvedWorkspace = checkNotNull(ProjectWorkingDirResolver.resolve(workspaceProject, baseContext))
        assertEquals("/workspace/my-app", resolvedWorkspace.linuxCwd)
        assertEquals("${workspaceRoot.absolutePath}/my-app", resolvedWorkspace.androidCwd)
        assertEquals(subProjectDir.canonicalFile, resolvedWorkspace.readableHostDir)

        // "/workspace" 归一为 "."，两侧 cwd 落到工作区根目录。
        val rootWorkspaceProject = Project(
            id = "p-ws-root",
            name = "Workspace Root",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "/workspace",
        )
        val resolvedRoot = ProjectWorkingDirResolver.resolve(rootWorkspaceProject, baseContext)
        assertNotNull(resolvedRoot)
        assertEquals("/workspace", resolvedRoot!!.linuxCwd)
        assertEquals(workspaceRoot.absolutePath, resolvedRoot.androidCwd)
        assertEquals(workspaceRoot.canonicalFile, resolvedRoot.readableHostDir)

        val mountedAndroidProject = Project(
            id = "p-mount",
            name = "Mounted Android",
            workingDirKind = ProjectWorkingDirKind.ANDROID,
            workingDirPath = mountedNestedPath,
        )
        val resolvedMount = ProjectWorkingDirResolver.resolve(mountedAndroidProject, baseContext)
        assertNotNull(resolvedMount)
        assertEquals(mountedNestedPath, resolvedMount!!.androidCwd)
        assertEquals("/workspace/mounts/code/mobile/eta", resolvedMount.linuxCwd)
        if (isPosixHost) {
            assertEquals(nestedAndroid.canonicalFile, resolvedMount.readableHostDir)
        }

        val unmountedAndroidProject = Project(
            id = "p-unmounted",
            name = "Unmounted Android",
            workingDirKind = ProjectWorkingDirKind.ANDROID,
            workingDirPath = "/data/local/custom/app",
        )
        val resolvedUnmounted = ProjectWorkingDirResolver.resolve(unmountedAndroidProject, baseContext)
        assertNotNull(resolvedUnmounted)
        assertEquals("/data/local/custom/app", resolvedUnmounted!!.androidCwd)
        assertNull(resolvedUnmounted.linuxCwd)

        // Root + Chroot 模式下：/data/local/tmp/eta/<dir> 映射到 /workspace/<dir>，其他 /data/local/tmp 同路径映射。
        val chrootRootfs = tempFolder.newFolder("chroot-rootfs")
        val chrootContext = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = chrootRootfs.absolutePath,
            userWorkspacePath = workspaceRoot.absolutePath,
        )
        val chrootWorkspaceProject = Project(
            id = "p-chroot-ws",
            name = "Daily Chat",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "daily-chat",
        )
        val resolvedChrootWs = ProjectWorkingDirResolver.resolve(chrootWorkspaceProject, chrootContext)
        assertNotNull(resolvedChrootWs)
        assertEquals("/workspace/daily-chat", resolvedChrootWs!!.linuxCwd)
        assertEquals("/data/local/tmp/eta/daily-chat", resolvedChrootWs.androidCwd)

        val chrootLocalProject = Project(
            id = "p-chroot-local",
            name = "Daily Chat Local",
            workingDirKind = ProjectWorkingDirKind.ANDROID,
            workingDirPath = "/data/local/tmp/eta/daily-chat/",
        )
        val resolvedChrootLocal = ProjectWorkingDirResolver.resolve(chrootLocalProject, chrootContext)
        assertNotNull(resolvedChrootLocal)
        assertEquals("/data/local/tmp/eta/daily-chat", resolvedChrootLocal!!.androidCwd)
        assertEquals("/workspace/daily-chat", resolvedChrootLocal.linuxCwd)

        val chrootTmpProject = Project(
            id = "p-chroot-tmp",
            name = "Tmp Repo",
            workingDirKind = ProjectWorkingDirKind.ANDROID,
            workingDirPath = "/data/local/tmp/other-repo",
        )
        val resolvedChrootTmp = ProjectWorkingDirResolver.resolve(chrootTmpProject, chrootContext)
        assertNotNull(resolvedChrootTmp)
        assertEquals("/data/local/tmp/other-repo", resolvedChrootTmp!!.linuxCwd)

        val storageProject = Project(
            id = "p-storage",
            name = "Shared Storage",
            workingDirKind = ProjectWorkingDirKind.ANDROID,
            workingDirPath = "/storage/emulated/0/Projects/eta",
        )
        val resolvedStorage = ProjectWorkingDirResolver.resolve(storageProject, baseContext)
        assertNotNull(resolvedStorage)
        assertEquals("/storage/emulated/0/Projects/eta", resolvedStorage!!.androidCwd)
        assertEquals("/storage/emulated/0/Projects/eta", resolvedStorage.linuxCwd)
    }

    @Test
    fun previewLinuxPathMatchesResolvedAndroidMapping() {
        val androidDir = tempFolder.newFolder("preview-android")
        val baseContext = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = null,
            userWorkspacePath = tempFolder.newFolder("preview-ws").absolutePath,
            sharedMounts = listOf(SharedFolderMount(name = "repo", sourcePath = "/sdcard/repo")),
        )
        assertEquals("/workspace/mounts/repo/src", ProjectWorkingDirResolver.previewLinuxPathForAndroid("/sdcard/repo/src", baseContext))
        assertNull(ProjectWorkingDirResolver.previewLinuxPathForAndroid("relative/path", baseContext))
        assertNull(ProjectWorkingDirResolver.previewLinuxPathForAndroid(androidDir.absolutePath, baseContext))
    }

    @Test
    fun instructionLoaderPrefersAgentsMdFallsBackToClaudeMdAndBlocksSymlinkEscape() {
        val dir = tempFolder.newFolder("repo")
        File(dir, "CLAUDE.md").writeText("Secondary guide")
        val fallback = ProjectInstructionLoader.load(dir)
        assertNotNull(fallback)
        assertEquals("CLAUDE.md", fallback!!.fileName)
        assertEquals("Secondary guide", fallback.content)
        assertFalse(fallback.truncated)
        assertEquals("CLAUDE.md", ProjectInstructionLoader.detectGuideFileName(dir))

        File(dir, "AGENTS.md").writeText("Primary agents guide")
        val primary = ProjectInstructionLoader.load(dir)
        assertNotNull(primary)
        assertEquals("AGENTS.md", primary!!.fileName)
        assertEquals("Primary agents guide", primary.content)
        assertFalse(primary.truncated)

        // 验证超长文件按字符预算截断
        val truncatedDir = tempFolder.newFolder("repo-long")
        File(truncatedDir, "AGENTS.md").writeText("A".repeat(200))
        val truncated = ProjectInstructionLoader.load(truncatedDir, maxChars = 64)
        assertNotNull(truncated)
        assertEquals("AGENTS.md", truncated!!.fileName)
        assertEquals(64, truncated.content.length)
        assertTrue(truncated.truncated)

        // 空文件视为没有指南
        val emptyDir = tempFolder.newFolder("repo-empty")
        File(emptyDir, "AGENTS.md").writeText("   \n\t ")
        assertNull(ProjectInstructionLoader.load(emptyDir))

        // 验证指向目录外的符号链接会被拒绝（Windows 非提权环境无符号链接权限时跳过此项）。
        val escapeDir = tempFolder.newFolder("repo-escape")
        val secretOutside = tempFolder.newFile("secret.md").apply { writeText("TOP_SECRET") }
        val symlinkCreated = runCatching {
            Files.createSymbolicLink(File(escapeDir, "AGENTS.md").toPath(), secretOutside.toPath())
        }
        if (symlinkCreated.isSuccess) {
            assertNull(ProjectInstructionLoader.load(escapeDir))
        }
    }

    @Test
    fun projectRunContextAppliesCwdAndBuildsStructuredGuidance() {
        val workspaceRoot = tempFolder.newFolder("ws-run")
        // 依赖 POSIX 宿主路径换算；Windows 宿主跳过。
        assumeTrue(workspaceRoot.absolutePath.startsWith("/"))
        val repoDir = File(workspaceRoot, "demo").apply { mkdirs() }
        File(repoDir, "AGENTS.md").writeText("Use Kotlin idioms.")

        val base = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = null,
            userWorkspacePath = workspaceRoot.absolutePath,
        )
        val project = Project(
            id = "p-1",
            name = "Demo App",
            instructions = "Keep answers concise.",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "demo",
        )
        val resolvedDir = ProjectWorkingDirResolver.resolve(project, base)
        val guide = ProjectInstructionLoader.load(resolvedDir?.readableHostDir)
        val runContext = ProjectRunContext(project = project, workingDir = resolvedDir, guide = guide)

        val applied = runContext.applyTo(base)
        assertEquals("/workspace/demo", applied.effectiveLinuxCwd)
        assertEquals("${workspaceRoot.absolutePath}/demo", applied.projectAndroidCwd)
        assertTrue(applied.description(rootAvailable = false).contains("/workspace/demo"))
        assertTrue(applied.description(rootAvailable = false).contains("项目目录"))

        val guidance = runContext.buildSystemGuidance()
        assertTrue(guidance.contains("Demo App"))
        assertTrue(guidance.contains("<project_instructions>"))
        assertTrue(guidance.contains("Keep answers concise."))
        assertTrue(guidance.contains("/workspace/demo"))
        assertTrue(guidance.contains("<project_guide file=\"AGENTS.md\">"))
        assertTrue(guidance.contains("Use Kotlin idioms."))
        assertFalse(guidance.contains("已达到自动注入长度上限"))
    }

    @Test
    fun projectRunContextWithoutWorkingDirKeepsBaseContextAndStillEmitsInstructions() {
        val base = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.DEBIAN,
            linuxRootfsPath = null,
            userWorkspacePath = tempFolder.newFolder("ws-bare").absolutePath,
        )
        val project = Project(
            id = "p-bare",
            name = "Bare Project",
            instructions = "Reply in Chinese.",
        )
        val runContext = ProjectRunContext(project = project, workingDir = null, guide = null)

        // 未绑定目录时不改动执行上下文。
        assertEquals(base, runContext.applyTo(base))

        val guidance = runContext.buildSystemGuidance()
        assertTrue(guidance.contains("Bare Project"))
        assertTrue(guidance.contains("<project_instructions>"))
        assertTrue(guidance.contains("Reply in Chinese."))
        assertFalse(guidance.contains("项目默认 Linux 工作目录"))
        assertFalse(guidance.contains("<project_guide"))
    }

    @Test
    fun truncatedGuideIsAnnouncedInSystemGuidance() {
        val workspaceRoot = tempFolder.newFolder("ws-truncated")
        // 依赖 POSIX 宿主路径换算；Windows 宿主跳过。
        assumeTrue(workspaceRoot.absolutePath.startsWith("/"))
        val repoDir = File(workspaceRoot, "big").apply { mkdirs() }
        File(repoDir, "AGENTS.md").writeText("B".repeat(ProjectInstructionLoader.MAX_GUIDE_CHARS + 32))

        val project = Project(
            id = "p-big",
            name = "Big Guide",
            workingDirKind = ProjectWorkingDirKind.WORKSPACE,
            workingDirPath = "big",
        )
        val base = TerminalExecutionContext(
            linuxEnvironment = TerminalEnvironment.ALPINE,
            linuxRootfsPath = null,
            userWorkspacePath = workspaceRoot.absolutePath,
        )
        val resolvedDir = ProjectWorkingDirResolver.resolve(project, base)
        val guide = ProjectInstructionLoader.load(resolvedDir?.readableHostDir)
        assertNotNull(guide)
        assertTrue(guide!!.truncated)
        assertEquals(ProjectInstructionLoader.MAX_GUIDE_CHARS, guide.content.length)

        val guidance = ProjectRunContext(project = project, workingDir = resolvedDir, guide = guide)
            .buildSystemGuidance()
        assertTrue(guidance.contains("<project_guide file=\"AGENTS.md\">"))
        assertTrue(guidance.contains("[已达到自动注入长度上限，如需其余内容请使用 read_file 读取]"))
    }
}
