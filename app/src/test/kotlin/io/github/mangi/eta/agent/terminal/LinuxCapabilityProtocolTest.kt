package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protocol tests do not execute tools on the Windows/Android host. */
class LinuxCapabilityProtocolTest {
    private val checks = listOf(
        LinuxCapabilityCheck("node", listOf("node", "npm"), requireAll = true),
        LinuxCapabilityCheck("apk", listOf("jadx", "apktool"), requireAll = true, dependencies = listOf("java")),
        LinuxCapabilityCheck("shell", listOf("sh", "bash")),
    )
    private val commands = listOf("node", "npm", "jadx", "apktool", "java", "sh", "bash")
    private fun output(missing: Set<String> = emptySet()) = commands.joinToString("\n") {
        "eta-cap-v2:$it=${if (it in missing) 0 else 1}"
    }

    @Test fun acceptsCompleteRecordsWithBannersAndCrLf() {
        val result = LinuxCapabilityProtocol.parse("banner\r\n" + output().replace("\n", "\r\n") + "\r\n", checks)!!
        assertEquals(commands.toSet(), result.keys)
        assertTrue(result.values.all { it })
    }

    @Test fun missingRecordsAreNotACompleteProbe() {
        assertNull(LinuxCapabilityProtocol.parse(output().substringBeforeLast('\n'), checks))
    }

    @Test fun duplicateRecordIsRejectedEvenWhenValueMatches() {
        assertNull(LinuxCapabilityProtocol.parse(output() + "\neta-cap-v2:node=1", checks))
    }

    @Test fun unknownKeyCannotReplaceAnExpectedKey() {
        assertNull(LinuxCapabilityProtocol.parse(output().replace("eta-cap-v2:node=1", "eta-cap-v2:unexpected=1"), checks))
    }

    @Test fun malformedValuesAreNotSilentlyConvertedToFalse() {
        listOf("true", "2", "", "1=1").forEach { value ->
            assertNull(LinuxCapabilityProtocol.parse(output().replace("node=1", "node=$value"), checks))
        }
    }

    @Test fun npmIsRequiredAlongsideNode() {
        val verdict = LinuxCapabilityProtocol.evaluate(checks[0], LinuxCapabilityProtocol.parse(output(setOf("npm")), checks)!!)
        assertFalse(verdict.ready)
        assertEquals(listOf("npm"), verdict.missingCommands)
    }

    @Test fun wrapperWithoutJavaReportsMissingDependency() {
        val verdict = LinuxCapabilityProtocol.evaluate(checks[1], LinuxCapabilityProtocol.parse(output(setOf("java")), checks)!!)
        assertFalse(verdict.ready)
        assertTrue(verdict.missingCommands.isEmpty())
        assertEquals(listOf("java"), verdict.missingDependencies)
    }

    @Test fun oneAlternativeShellIsSufficient() {
        val verdict = LinuxCapabilityProtocol.evaluate(checks[2], LinuxCapabilityProtocol.parse(output(setOf("bash")), checks)!!)
        assertTrue(verdict.ready)
        assertTrue(verdict.missingCommands.isEmpty())
    }

    @Test fun scriptChecksExecutionBitAndDoesNotInheritHostPathOrPrintEnvironment() {
        val script = LinuxCapabilityProtocol.script(checks)
        assertTrue(script.contains("[ -x \"\$eta_path\" ]"))
        assertFalse(script.contains(":\$PATH"))
        assertFalse(script.contains("printenv"))
        assertEquals(1, script.lineSequence().count { it.contains("command -v 'java'") })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsShellSyntaxInCatalogCommandNames() {
        LinuxCapabilityProtocol.script(listOf(LinuxCapabilityCheck("bad", listOf("sh; env"))))
    }
}
