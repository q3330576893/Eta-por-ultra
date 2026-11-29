package io.github.mangi.eta.ui.screens.terminal

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.LinuxCapabilityDiagnostic
import io.github.mangi.eta.agent.terminal.LinuxCapabilityEvidence
import io.github.mangi.eta.agent.terminal.LinuxCapabilityItem
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w320dp-h1200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinuxCapabilitySectionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun text(id: Int, vararg args: Any): String = context.getString(id, *args)
    private fun item(
        diagnostic: LinuxCapabilityDiagnostic,
        evidence: LinuxCapabilityEvidence = LinuxCapabilityEvidence.BACKEND_COMMAND_CHECK,
        ready: Boolean = false,
        installed: Boolean = false,
        commands: List<String> = emptyList(),
        dependencies: List<String> = emptyList(),
    ) = LinuxCapabilityItem("apk", "APK tools", "Inspect packages", ready, evidence, diagnostic, installed, commands, dependencies)

    private fun shown(value: LinuxCapabilityItem, assertions: (String) -> Unit) {
        SettingsComposeTestHost(fontScale = 2f) { LinuxCapabilitySection(listOf(value), checking = false) }.use { host ->
            val content = host.nodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }.joinToString("\n")
            assertTrue(content.contains(value.title))
            assertTrue(content.contains(value.purpose))
            assertFalse(content.contains("未安装"))
            assertions(content)
        }
    }

    @Test
    fun failedProbeShowsUnverifiedAndStaticEvidenceAtLargeFont() {
        val cases = listOf(
            LinuxCapabilityDiagnostic.PROBE_TIMEOUT to R.string.eta_linux_capability_timeout,
            LinuxCapabilityDiagnostic.PROBE_START_FAILED to R.string.eta_linux_capability_start_failed,
            LinuxCapabilityDiagnostic.PROBE_FAILED to R.string.eta_linux_capability_probe_failed,
            LinuxCapabilityDiagnostic.PROBE_INVALID_RESPONSE to R.string.eta_linux_capability_invalid_response,
            LinuxCapabilityDiagnostic.ENVIRONMENT_NOT_READY to R.string.eta_linux_capability_environment_not_ready,
        )
        for ((diagnostic, resource) in cases) {
            shown(item(diagnostic, LinuxCapabilityEvidence.STATIC_FILES_ONLY, installed = true)) { content ->
                assertTrue(content.contains(text(R.string.eta_linux_capability_unverified)))
                assertTrue(content.contains(text(resource)))
                assertTrue(content.contains(text(R.string.eta_linux_capability_static_found)))
                assertFalse(content.contains(text(R.string.eta_linux_capability_ready_detail)))
            }
        }
    }

    @Test
    fun missingCommandsAndDependenciesAreVisibleInRealSection() {
        shown(item(LinuxCapabilityDiagnostic.MISSING_COMMAND, commands = listOf("jadx", "apktool"))) { content ->
            assertTrue(content.contains(text(R.string.eta_linux_capability_missing)))
            assertTrue(content.contains(text(R.string.eta_linux_capability_missing_detail, "jadx, apktool")))
        }
        shown(
            item(
                LinuxCapabilityDiagnostic.MISSING_COMMAND,
                commands = listOf("jadx", "apktool"),
                dependencies = listOf("java"),
            ),
        ) { content ->
            assertTrue(content.contains(text(R.string.eta_linux_capability_missing_detail, "jadx, apktool")))
            assertTrue(content.contains(text(R.string.eta_linux_capability_dependency_detail, "java")))
        }
        shown(item(LinuxCapabilityDiagnostic.MISSING_DEPENDENCY, installed = true, dependencies = listOf("java"))) { content ->
            assertTrue(content.contains(text(R.string.eta_linux_capability_dependency)))
            assertTrue(content.contains(text(R.string.eta_linux_capability_dependency_detail, "java")))
            assertFalse(content.contains(text(R.string.eta_linux_capability_ready_detail)))
        }
    }

    @Test
    fun onlyBackendEvidenceCanClaimReadyAndStaticAbsenceRemainsUnverified() {
        shown(item(LinuxCapabilityDiagnostic.READY, ready = true)) { content ->
            assertTrue(content.contains(text(R.string.eta_linux_capability_available)))
            assertTrue(content.contains(text(R.string.eta_linux_capability_ready_detail)))
        }
        shown(item(LinuxCapabilityDiagnostic.READY, LinuxCapabilityEvidence.STATIC_FILES_ONLY, ready = true)) { content ->
            assertTrue(content.contains(text(R.string.eta_linux_capability_unverified)))
            assertTrue(content.contains(text(R.string.eta_linux_capability_static_not_found)))
            assertFalse(content.contains(text(R.string.eta_linux_capability_ready_detail)))
        }
    }
}
