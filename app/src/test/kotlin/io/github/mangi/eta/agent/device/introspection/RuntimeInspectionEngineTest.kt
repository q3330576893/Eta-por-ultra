package io.github.mangi.eta.agent.device.introspection

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 透视执行层的纯 JVM 用例：注入一个假的 shell，只验证「命令怎么拼、参数怎么校验、
 * 错误码怎么回」，不碰真机。
 */
class RuntimeInspectionEngineTest {

    private val calls = mutableListOf<Pair<String, Long>>()

    private fun engine(
        respond: (String) -> String? = { "ok-output" },
    ) = RuntimeInspectionEngine { command, timeoutMillis ->
        calls += command to timeoutMillis
        respond(command)
    }

    private fun args(vararg pairs: Pair<String, Any>): JSONObject =
        JSONObject().apply { pairs.forEach { (key, value) -> put(key, value) } }

    @Test
    fun viewTreeBuildsGrepForPackage() {
        val result = engine().execute(
            "view_tree",
            args("package" to "com.example.shop"),
            RuntimeInspectionTier.STANDARD,
        )
        assertTrue(result.ok)
        assertEquals("dumpsys activity top | grep -A 4000 -E 'ACTIVITY com.example.shop/'", calls.single().first)
        assertEquals(RuntimeInspectionEngine.DEFAULT_TIMEOUT_MS, calls.single().second)
    }

    @Test
    fun viewTreeWithoutPackageDumpsTopActivity() {
        engine().execute("view_tree", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals("dumpsys activity top", calls.single().first)
    }

    @Test
    fun rejectsPackageThatCouldEscapeTheCommand() {
        val result = engine().execute(
            "view_tree",
            args("package" to "com.example; reboot"),
            RuntimeInspectionTier.STANDARD,
        )
        assertFalse(result.ok)
        assertEquals(RuntimeInspectionError.InvalidArgument("package"), result.error)
        assertEquals("INVALID_ARGUMENT", result.error?.code())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun rejectsClassWithShellMetacharacters() {
        val result = engine().execute(
            "heap_instances",
            args("package" to "com.example.shop", "class" to "a;id", "confirmed" to true),
            RuntimeInspectionTier.DEEP,
        )
        assertFalse(result.ok)
        assertEquals(RuntimeInspectionError.InvalidArgument("class"), result.error)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun unknownActionIsReportedWithoutTouchingShell() {
        val result = engine().execute("rm_rf", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals("UNKNOWN_ACTION", result.error?.code())
        assertEquals("rm_rf", (result.error as RuntimeInspectionError.CommandFailed).output)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun missingRootSurfacesAsRootRequired() {
        val result = engine { null }.execute("view_tree", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals(RuntimeInspectionError.RootRequired, result.error)
        assertEquals("ROOT_REQUIRED", result.error?.code())
    }

    @Test
    fun blankOutputIsReportedAsEmptyOutput() {
        val result = engine { "   \n " }.execute("windows", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals("EMPTY_OUTPUT", result.error?.code())
    }

    @Test
    fun windowsUsesWindowDump() {
        engine().execute("windows", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals(RuntimeInspectionEngine.WINDOWS_COMMAND, calls.single().first)
    }

    @Test
    fun deepTierRefusesHeapWalkUntilConfirmed() {
        val result = engine().execute(
            "heap_instances",
            args("package" to "com.example.shop"),
            RuntimeInspectionTier.DEEP,
        )
        assertEquals(RuntimeInspectionError.DeepTierNotConfirmed, result.error)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun heapWalkAlsoRefusedWhenTierIsStandardEvenIfConfirmed() {
        val result = engine().execute(
            "heap_instances",
            args("package" to "com.example.shop", "confirmed" to true),
            RuntimeInspectionTier.STANDARD,
        )
        assertEquals(RuntimeInspectionError.DeepTierNotConfirmed, result.error)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun heapWalkRequiresPackageName() {
        val result = engine().execute(
            "heap_instances",
            args("confirmed" to true),
            RuntimeInspectionTier.DEEP,
        )
        assertEquals(RuntimeInspectionError.InvalidArgument("package"), result.error)
    }

    @Test
    fun heapWalkResolvesPidThenDumpsWithLongerTimeout() {
        val result = engine { command ->
            when {
                command.startsWith("pidof") -> "4242\n"
                else -> "Heap dump written"
            }
        }.execute(
            "heap_instances",
            args("package" to "com.example.shop", "class" to "com.example.shop.Item", "confirmed" to true),
            RuntimeInspectionTier.DEEP,
        )
        assertTrue(result.ok)
        assertEquals(listOf("pidof com.example.shop", "am dumpheap -n 4242 /data/local/tmp/eta-hprof-4242.hprof"), calls.map { it.first })
        assertEquals(RuntimeInspectionEngine.HEAP_TIMEOUT_MS, calls.last().second)
        val payload = JSONObject(result.output)
        assertEquals(4242, payload.getInt("pid"))
        assertEquals("/data/local/tmp/eta-hprof-4242.hprof", payload.getString("path"))
        assertEquals("com.example.shop.Item", payload.getString("class"))
    }

    @Test
    fun heapWalkReportsPidNotFound() {
        val result = engine { "" }.execute(
            "heap_instances",
            args("package" to "com.example.shop", "confirmed" to true),
            RuntimeInspectionTier.DEEP,
        )
        assertEquals("PID_NOT_FOUND", result.error?.code())
    }

    @Test
    fun selfCheckRunsEveryProbeAndReturnsJson() {
        val result = engine { command -> "probe:$command" }.execute(
            "self_check",
            JSONObject(),
            RuntimeInspectionTier.STANDARD,
        )
        assertTrue(result.ok)
        assertEquals(RuntimeInspectionEngine.SELF_CHECK_COMMANDS.size, calls.size)
        val checks = JSONObject(result.output).getJSONArray("checks")
        assertEquals(RuntimeInspectionEngine.SELF_CHECK_COMMANDS.size, checks.length())
        assertEquals("probe:id", checks.getJSONObject(0).getString("output"))
    }

    @Test
    fun selfCheckStopsWhenRootDisappearsMidway() {
        var attempts = 0
        val result = RuntimeInspectionEngine { _, _ ->
            if (attempts++ == 0) "uid=0" else null
        }.execute("self_check", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals(RuntimeInspectionError.RootRequired, result.error)
        assertEquals(2, attempts)
    }

    @Test
    fun findRequiresQuery() {
        val result = engine().execute("find", JSONObject(), RuntimeInspectionTier.STANDARD)
        assertEquals(RuntimeInspectionError.InvalidArgument("query"), result.error)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun findPassesQueryThroughAsPlainText() {
        val result = engine().execute(
            "find",
            args("package" to "com.example.shop", "query" to "机械键盘"),
            RuntimeInspectionTier.STANDARD,
        )
        assertTrue(result.ok)
        assertEquals("dumpsys activity top | grep -A 4000 -E 'ACTIVITY com.example.shop/'", calls.single().first)
        assertNull(result.error)
    }

    @Test
    fun listUsesSameHierarchyCommand() {
        engine().execute("list", args("package" to "com.example.shop"), RuntimeInspectionTier.STANDARD)
        assertTrue(calls.single().first.contains("ACTIVITY com.example.shop/"))
    }

    @Test
    fun tierGateOnlyAppliesToDeepActions() {
        val standardTierDeepAction = engine().execute(
            "heap_instances",
            args("package" to "com.example.shop", "confirmed" to true),
            RuntimeInspectionTier.STANDARD,
        )
        val deepTierStandardAction = engine().execute(
            "view_tree",
            args("package" to "com.example.shop"),
            RuntimeInspectionTier.DEEP,
        )
        assertEquals(RuntimeInspectionError.DeepTierNotConfirmed, standardTierDeepAction.error)
        assertTrue(deepTierStandardAction.ok)
    }
}
