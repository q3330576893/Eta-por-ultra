package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRuntimeInspectToolCatalogTest {
    private fun catalogTargets(deepEnabled: Boolean): List<String> {
        val tools = JSONArray()
        AppRuntimeInspectToolCatalog.appendTo(tools, deepEnabled)
        assertEquals(1, tools.length())
        val schema = tools.getJSONObject(0).getJSONObject("function")
        assertEquals(AppRuntimeInspectToolCatalog.TOOL_NAME, schema.getString("name"))
        val targets = schema.getJSONObject("parameters")
            .getJSONObject("properties")
            .getJSONObject("target")
            .getJSONArray("enum")
        return List(targets.length()) { targets.getString(it) }
    }

    @Test
    fun standardTierExposesOnlyReadOnlyTargets() {
        val targets = catalogTargets(deepEnabled = false)

        assertEquals(listOf("view_tree", "windows", "list", "find", "self_check"), targets)
        assertFalse(targets.contains("heap_instances"))
    }

    @Test
    fun deepTierAddsHeapInstancesLast() {
        val targets = catalogTargets(deepEnabled = true)

        assertEquals("heap_instances", targets.last())
        assertEquals(6, targets.size)
    }

    @Test
    fun deepDescriptionMentionsConfirmationOnlyWhenEnabled() {
        val standard = JSONArray().also { AppRuntimeInspectToolCatalog.appendTo(it, false) }
            .getJSONObject(0).getJSONObject("function").getString("description")
        val deep = JSONArray().also { AppRuntimeInspectToolCatalog.appendTo(it, true) }
            .getJSONObject(0).getJSONObject("function").getString("description")

        assertFalse(standard.contains("heap_instances"))
        assertTrue(deep.contains("heap_instances"))
        assertTrue(deep.contains("confirmed=true"))
    }

    @Test
    fun schemaIsStrictAndRequiresTarget() {
        val tools = JSONArray()
        AppRuntimeInspectToolCatalog.appendTo(tools, deepEnabled = false)
        val parameters = tools.getJSONObject(0).getJSONObject("function")
            .getJSONObject("parameters")

        assertFalse(parameters.getBoolean("additionalProperties"))
        val required = parameters.getJSONArray("required")
        assertEquals(1, required.length())
        assertEquals("target", required.getString(0))
        val properties = parameters.getJSONObject("properties")
        val keys = properties.keys()
        val allowed = buildSet { while (keys.hasNext()) add(keys.next()) }
        assertEquals(
            setOf("target", "package_name", "class_name", "query", "confirmed"),
            allowed,
        )
    }

    @Test
    fun deviceCatalogHidesDeepTargetWhenSwitchIsOff() {
        val off = JSONArray().also { AppRuntimeInspectToolCatalog.appendTo(it, false) }
            .getJSONObject(0).getJSONObject("function")
            .getJSONObject("parameters").getJSONObject("properties")
            .getJSONObject("target").getJSONArray("enum")
        val on = JSONArray().also { AppRuntimeInspectToolCatalog.appendTo(it, true) }
            .getJSONObject(0).getJSONObject("function")
            .getJSONObject("parameters").getJSONObject("properties")
            .getJSONObject("target").getJSONArray("enum")

        assertFalse(List(off.length()) { off.getString(it) }.contains("heap_instances"))
        assertTrue(List(on.length()) { on.getString(it) }.contains("heap_instances"))
    }

    @Test
    fun toolSchemaUsesFunctionEnvelope() {
        val tools = JSONArray()
        AppRuntimeInspectToolCatalog.appendTo(tools, deepEnabled = false)
        val raw: JSONObject = tools.getJSONObject(0)

        assertEquals("function", raw.getString("type"))
        assertTrue(raw.has("function"))
    }
}
