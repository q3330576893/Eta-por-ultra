package io.github.mangi.eta.ui.screens.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * ETA11：「安装包身份 / 发布核验」三态投影的纯函数回归。不依赖 Android、Compose 或网络。
 */
class ReleaseIdentityProjectionTest {

    private val localSha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val otherSha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    private fun project(local: String?, input: String) = ReleaseIdentityProjection.of(
        localSha256 = local,
        publicInput = input,
        applicationId = "io.github.mangi.eta",
        versionName = "3.5.6",
        versionCode = 2026112100L,
        isDebug = false,
    )

    @Test
    fun identicalDigestIsMatch() {
        assertEquals(ReleaseIdentityVerdict.MATCH, project(localSha, localSha).verdict)
    }

    @Test
    fun matchIsCaseAndWhitespaceInsensitive() {
        assertEquals(ReleaseIdentityVerdict.MATCH, project(localSha, "  " + localSha.uppercase() + "\n").verdict)
    }

    @Test
    fun differentDigestIsMismatch() {
        assertEquals(ReleaseIdentityVerdict.MISMATCH, project(localSha, otherSha).verdict)
    }

    @Test
    fun emptyInputIsUnverified() {
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(localSha, "").verdict)
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(localSha, "   ").verdict)
    }

    @Test
    fun malformedInputIsUnverifiedNotMismatch() {
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(localSha, "not-a-sha").verdict)
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(localSha, localSha.dropLast(1)).verdict)
    }

    @Test
    fun missingLocalShaIsUnverifiedEvenWithValidInput() {
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(null, localSha).verdict)
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project("", localSha).verdict)
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, project(ReleaseIdentityProjection.UNKNOWN, localSha).verdict)
    }

    @Test
    fun projectionCarriesIdentityFieldsVerbatim() {
        val projection = project(localSha, otherSha)
        assertEquals("io.github.mangi.eta", projection.applicationId)
        assertEquals("3.5.6", projection.versionName)
        assertEquals(2026112100L, projection.versionCode)
        assertEquals(false, projection.isDebug)
        assertEquals(localSha, projection.localSha256)
        assertEquals(otherSha, projection.publicShaInput)
    }

    @Test
    fun uppercaseLocalShaIsNormalizedBeforeComparing() {
        assertEquals(ReleaseIdentityVerdict.MATCH, project(localSha.uppercase(), localSha).verdict)
    }

    @Test
    fun withPublicInputKeepsLocalIdentityAndRecomputesVerdict() {
        val base = project(localSha, "")
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, base.verdict)
        val compared = base.withPublicInput(localSha)
        assertEquals(ReleaseIdentityVerdict.MATCH, compared.verdict)
        assertEquals(base.applicationId, compared.applicationId)
        assertEquals(base.versionCode, compared.versionCode)
    }

    @Test
    fun unknownIdentityPlaceholderIsUnverifiedAndMarkedUnknown() {
        val placeholder = ReleaseIdentityProjection.UNKNOWN_IDENTITY
        assertEquals(ReleaseIdentityVerdict.UNVERIFIED, placeholder.verdict)
        assertEquals(ReleaseIdentityProjection.UNKNOWN, placeholder.localSha256)
        assertEquals(ReleaseIdentityProjection.UNKNOWN, placeholder.applicationId)
    }

    @Test
    fun formatVersionRendersNameAndCode() {
        assertEquals("3.5.6 (2026112100)", ReleaseIdentityProjection.formatVersion("3.5.6", 2026112100L))
        assertEquals("unknown (0)", ReleaseIdentityProjection.formatVersion("", 0L))
    }

    @Test
    fun displayShaChunksEverySixteenHexCharsWithoutAlteringCopyValue() {
        val display = ReleaseIdentityProjection.displaySha(localSha)
        assertEquals(4, display.split(" ").size)
        assertEquals(localSha, display.replace(" ", ""))
        assertEquals(ReleaseIdentityProjection.UNKNOWN, ReleaseIdentityProjection.displaySha(ReleaseIdentityProjection.UNKNOWN))
    }

    @Test
    fun exportTextContainsOnlyPublicIdentityFields() {
        val text = project(localSha, "").exportText()
        assertContains(text, "applicationId: io.github.mangi.eta")
        assertContains(text, "versionName: 3.5.6")
        assertContains(text, "versionCode: 2026112100")
        assertContains(text, "sha256: $localSha")
        assertContains(text, "build: release")
        assertEquals(false, text.contains("publicShaInput", ignoreCase = true))
        assertEquals(false, text.contains("signing", ignoreCase = true))
    }

    @Test
    fun exportTextMarksDebugBuilds() {
        val debug = ReleaseIdentityProjection.of(localSha, "", "pkg", "1.0", 1L, isDebug = true)
        assertContains(debug.exportText(), "build: debug")
    }

    @Test
    fun comparisonLabelMirrorsVerdict() {
        assertEquals("MATCH", project(localSha, localSha).comparisonLabel)
        assertEquals("MISMATCH", project(localSha, otherSha).comparisonLabel)
        assertEquals("UNVERIFIED", project(localSha, "").comparisonLabel)
    }

    @Test
    fun differentInputsWithSameVerdictStillDifferAsProjections() {
        val a = project(localSha, otherSha)
        val b = project(localSha, "f".repeat(64))
        assertEquals(a.verdict, b.verdict)
        assertNotEquals(a, b)
    }

    private fun assertContains(text: String, needle: String) {
        assert(text.contains(needle)) { "Expected '$text' to contain '$needle'" }
    }
}
