package io.github.mangi.eta.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutVersionPanelTest {

    private val unknown = "未知"

    private fun snapshot(
        versionName: String = "3.5.7.1",
        versionCode: Long = 2026112201,
        buildType: String = "release",
        commit: String = "09c6f33a1b2c3d4e5f60718293a4b5c6d7e8f901",
        tree: String = "clean",
        signer: String? = "a2dad3e5e5a1511b77e206eb3f0b171c",
    ) = AboutIdentitySnapshot(versionName, versionCode, buildType, commit, tree, signer)

    @Test
    fun summaryCarriesVersionBuildCommitAndShortSigner() {
        val summary = aboutIdentitySummary(snapshot(), unknown)
        assertEquals("v3.5.7.1 (2026112201) · release · 09c6f33 · a2dad3e5e5a1511b", summary)
    }

    @Test
    fun dirtySourceTreeIsMarkedAfterCommit() {
        val summary = aboutIdentitySummary(snapshot(tree = "dirty"), unknown)
        assertTrue("提交号后应有 * 标记本地改动: $summary", summary.contains("09c6f33*"))
    }

    @Test
    fun blankFieldsFallBackToUnknownWithoutBreakingLayout() {
        val summary = aboutIdentitySummary(
            snapshot(buildType = " ", commit = "   ", tree = "", signer = null),
            unknown,
        )
        assertEquals("v3.5.7.1 (2026112201) · 未知 · 未知 · 未知", summary)
    }

    @Test
    fun longCommitAndSignerAreShortenedButNeverDropped() {
        val summary = aboutIdentitySummary(
            snapshot(commit = "abcdef0123456789abcdef0123456789abcdef01", signer = "0123456789abcdef0123456789abcdef"),
            unknown,
        )
        assertTrue(summary.contains("abcdef0"))
        assertTrue("提交号必须截断到 7 位", !summary.contains("abcdef0123456"))
        assertTrue(summary.contains("0123456789abcdef"))
        assertTrue("签名指纹必须截断到 16 位", !summary.contains("0123456789abcdef0"))
    }

    @Test
    fun versionHighlightsAreGoneFromTheAboutPanel() {
        val panel = Class.forName("io.github.mangi.eta.ui.settings.AboutVersionPanelKt")
        assertTrue(
            "关于页不应再暴露 VERSION_HIGHLIGHTS",
            panel.declaredMethods.none { it.name.contains("VERSION_HIGHLIGHTS") },
        )
        assertNull(
            "VersionHighlight 应随本版更新一并删除",
            runCatching { Class.forName("io.github.mangi.eta.ui.settings.VersionHighlight") }.getOrNull(),
        )
    }
}
