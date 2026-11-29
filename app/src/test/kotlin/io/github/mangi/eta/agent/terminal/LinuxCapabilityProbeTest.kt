package io.github.mangi.eta.agent.terminal

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinuxCapabilityProbeTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun rootfs(ready: Boolean): File = temporary.newFolder().also {
        if (ready) File(it, LinuxEnvironmentPaths.READY_MARKER).writeText("fixture")
        File(it, "usr/bin").mkdirs()
        File(it, "usr/bin/node").writeText("file evidence only")
    }

    @Test fun environmentNotReadyDoesNotExecuteOrTrustHostNode() = runBlocking {
        val items = LinuxCapabilityProbe.probe(rootfs(false)) { error("must not execute") }
        assertTrue(items.none { it.ready })
        val node = items.first { it.key == "node" }
        assertTrue(node.installedEvidence)
        assertEquals(LinuxCapabilityEvidence.STATIC_FILES_ONLY, node.evidence)
        assertEquals(LinuxCapabilityDiagnostic.ENVIRONMENT_NOT_READY, node.diagnostic)
    }

    @Test fun timeoutPreservesOnlyStableDiagnosticNotChildOutput() = runBlocking {
        val items = LinuxCapabilityProbe.probe(rootfs(true)) { InstallerCommandResult(-2, "TOKEN=fixture-secret") }
        assertTrue(items.none { it.ready })
        assertTrue(items.all { it.diagnostic == LinuxCapabilityDiagnostic.PROBE_TIMEOUT })
        assertFalse(items.toString().contains("fixture-secret"))
    }

    @Test fun truncatedProtocolIsNotAcceptedEvenWhenItContainsAllKeys() = runBlocking {
        val items = LinuxCapabilityProbe.probe(rootfs(true)) { script ->
            InstallerCommandResult(0, response(script), outputTruncated = true)
        }
        assertTrue(items.all { it.diagnostic == LinuxCapabilityDiagnostic.PROBE_INVALID_RESPONSE })
    }

    @Test fun duplicateRecordInvalidatesWholeProbe() = runBlocking {
        val items = LinuxCapabilityProbe.probe(rootfs(true)) { script ->
            InstallerCommandResult(0, response(script) + "\neta-cap-v2:node=1")
        }
        assertTrue(items.none { it.ready })
        assertTrue(items.all { it.evidence == LinuxCapabilityEvidence.STATIC_FILES_ONLY })
    }

    @Test fun completeBackendProbeSeparatesMissingDependencyFromMissingCommand() = runBlocking {
        var calls = 0
        val items = LinuxCapabilityProbe.probe(rootfs(true)) { script ->
            calls++
            InstallerCommandResult(0, response(script, setOf("java", "npm")))
        }
        assertEquals(1, calls)
        assertTrue(items.all { it.evidence == LinuxCapabilityEvidence.BACKEND_COMMAND_CHECK })
        val apk = items.first { it.key == "apk" }
        assertFalse(apk.ready)
        assertEquals(listOf("java"), apk.missingDependencies)
        assertEquals(LinuxCapabilityDiagnostic.MISSING_DEPENDENCY, apk.diagnostic)
        val node = items.first { it.key == "node" }
        assertEquals(listOf("npm"), node.missingCommands)
        assertEquals(LinuxCapabilityDiagnostic.MISSING_COMMAND, node.diagnostic)
        assertTrue(items.first { it.key == "shell" }.ready)
    }

    private fun response(script: String, missing: Set<String> = emptySet()): String =
        Regex("command -v '([^']+)'").findAll(script).map { it.groupValues[1] }.distinct()
            .joinToString("\n") { "eta-cap-v2:$it=${if (it in missing) 0 else 1}" }
}
