package io.github.mangi.eta.agent.terminal

/** Only fixed catalog command names enter the probe; no environment or command output is returned. */
internal data class LinuxCapabilityCheck(
    val key: String,
    val commands: List<String>,
    val requireAll: Boolean = false,
    val dependencies: List<String> = emptyList(),
)

internal data class LinuxCapabilityVerdict(
    val ready: Boolean,
    val missingCommands: List<String>,
    val missingDependencies: List<String>,
)

internal enum class LinuxCapabilityEvidence(val wireName: String) {
    BACKEND_COMMAND_CHECK("backend_command_check"),
    STATIC_FILES_ONLY("static_files_only"),
}

/** Machine-readable reasons deliberately exclude stderr, paths, credentials and inherited env. */
internal enum class LinuxCapabilityDiagnostic(val wireName: String) {
    READY("ready"),
    MISSING_COMMAND("missing_command"),
    MISSING_DEPENDENCY("missing_dependency"),
    ENVIRONMENT_NOT_READY("environment_not_ready"),
    PROBE_TIMEOUT("probe_timeout"),
    PROBE_START_FAILED("probe_start_failed"),
    PROBE_FAILED("probe_failed"),
    PROBE_INVALID_RESPONSE("probe_invalid_response"),
}

internal object LinuxCapabilityProtocol {
    private const val PREFIX = "eta-cap-v2:"
    private val commandName = Regex("[a-zA-Z0-9][a-zA-Z0-9._+-]*")

    private fun commands(checks: List<LinuxCapabilityCheck>): List<String> =
        checks.flatMap { it.commands + it.dependencies }.distinct().also { names ->
            require(names.isNotEmpty() && names.all { commandName.matches(it) })
        }

    fun script(checks: List<LinuxCapabilityCheck>): String = buildString {
        appendLine("export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
        commands(checks).forEach { command ->
            appendLine("eta_path=\$(command -v ${shellQuote(command)} 2>/dev/null) || eta_path=''")
            appendLine("eta_ok=0; [ -n \"\$eta_path\" ] && [ -x \"\$eta_path\" ] && eta_ok=1")
            appendLine("printf '$PREFIX$command=%s\\n' \"\$eta_ok\"")
        }
        appendLine("exit 0")
    }

    /** A partial, duplicated, unknown or malformed protocol record is not evidence of readiness. */
    fun parse(output: String, checks: List<LinuxCapabilityCheck>): Map<String, Boolean>? {
        val expected = commands(checks).toSet()
        val result = linkedMapOf<String, Boolean>()
        output.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (!line.startsWith(PREFIX)) return@forEach
            val body = line.removePrefix(PREFIX)
            val key = body.substringBefore('=', "")
            val value = body.substringAfter('=', "")
            if (key !in expected || key in result || value !in listOf("0", "1")) return null
            result[key] = value == "1"
        }
        return result.takeIf { it.keys == expected }
    }

    fun evaluate(check: LinuxCapabilityCheck, observed: Map<String, Boolean>): LinuxCapabilityVerdict {
        val missing = check.commands.filter { observed[it] != true }
        val commandReady = if (check.requireAll) missing.isEmpty() else missing.size < check.commands.size
        val dependencies = check.dependencies.filter { observed[it] != true }
        return LinuxCapabilityVerdict(
            ready = commandReady && dependencies.isEmpty(),
            missingCommands = if (commandReady) emptyList() else missing,
            missingDependencies = dependencies,
        )
    }
}
