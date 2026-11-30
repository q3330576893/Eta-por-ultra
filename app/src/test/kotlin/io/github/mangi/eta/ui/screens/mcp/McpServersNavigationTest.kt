package io.github.mangi.eta.ui.screens.mcp

import android.app.Application
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import io.github.mangi.eta.data.model.ConnectorCatalog
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.testsupport.EtaRobolectricTestRunner
import io.github.mangi.eta.ui.components.SettingsComposeTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(EtaRobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class McpServersNavigationTest {
    @Test
    fun savedPageStartsSelectedAndPhysicalRegionTapsOpenTheCorrectCatalogWithoutCallbacks() {
        val servers = savedServers()
        val callbacks = Callbacks()
        val domestic = LazyListState()
        val overseas = LazyListState()
        navigationHost(servers, callbacks, domestic = domestic, overseas = overseas).use { host ->
            host.assertTabs("saved")
            assertTrue("The saved page must initially show a real supplied server",
                host.nodes().any { it.hasText(servers.first().name) })
            callbacks.assertEmpty()
            host.captureIfRequested("mcp_navigation_saved_1x")

            host.tapTab("overseas")
            host.assertTabs("overseas")
            host.setQuery("GitHub")
            host.scrollToLast(overseas)
            assertTrue("An overseas tap must render GitHub from the overseas catalog",
                host.nodes().any { it.hasText("GitHub") })
            assertFalse(host.nodes().any { it.hasText("高德地图") })
            callbacks.assertEmpty()

            host.tapTab("domestic")
            host.assertTabs("domestic")
            host.setQuery("高德地图")
            host.scrollToLast(domestic)
            assertTrue("A domestic tap must render the domestic catalog",
                host.nodes().any { it.hasText("高德地图") })
            assertFalse(host.nodes().any { it.hasText("GitHub") })
            callbacks.assertEmpty()

            host.tapTab("saved")
            host.assertTabs("saved")
            callbacks.assertEmpty()
        }
    }

    @Test
    fun fixedTabsRemainMeasuredAndOneTapReachableFromEveryListBottomAtBothFontScales() {
        for (fontScale in listOf(1f, 2f)) {
            val servers = savedServers()
            val callbacks = Callbacks()
            val saved = LazyListState()
            val domestic = LazyListState()
            val overseas = LazyListState()
            navigationHost(servers, callbacks, fontScale, saved, domestic, overseas).use { host ->
                val bitmap = host.captureBitmap()
                try {
                    assertEquals("Native viewport width", 320, bitmap.width)
                    assertEquals("Native viewport height", 568, bitmap.height)
                } finally {
                    bitmap.recycle()
                }
                host.assertTabs("saved")
                host.scrollToLast(saved)
                assertTrue("The supplied saved list must really be scrolled", saved.firstVisibleItemIndex > 0)
                assertTrue(host.nodes().any { it.hasText(servers.last().name) })
                val savedPosition = saved.position()
                host.assertTabs("saved")
                host.captureIfRequested("mcp_navigation_saved_bottom_${fontScale.toInt()}x")

                for ((tab, listState) in listOf("overseas" to overseas, "domestic" to domestic)) {
                    // No semantic click, bring-into-view, or preliminary scroll-to-top is used.
                    host.tapTab(tab)
                    host.assertTabs(tab)
                    assertEquals("Switching must leave the saved list at its bottom", savedPosition, saved.position())
                    host.scrollToLast(listState)
                    assertTrue("The $tab catalog must really be scrolled", listState.firstVisibleItemIndex > 0)
                    val catalogPosition = listState.position()
                    host.assertTabs(tab)
                    host.captureIfRequested("mcp_navigation_${tab}_${fontScale.toInt()}x")

                    host.tapTab("saved")
                    host.assertTabs("saved")
                    assertEquals("One saved-tab tap must restore the saved bottom", savedPosition, saved.position())
                    assertEquals("Leaving $tab must preserve its bottom", catalogPosition, listState.position())
                    assertTrue(host.nodes().any { it.hasText(servers.last().name) })
                }
                callbacks.assertEmpty()
            }
        }
    }

    @Test
    fun domesticAndOverseasQueriesAndSceneSelectionsStayIndependentAcrossTabRoundTrips() {
        val callbacks = Callbacks()
        val domesticFilter = "搜索与阅读"
        val overseasFilter = "代码与研发"
        val domestic = LazyListState()
        val overseas = LazyListState()
        navigationHost(savedServers(), callbacks, domestic = domestic, overseas = overseas).use { host ->
            host.tapTab("domestic")
            host.tap(host.clickableText(domesticFilter).boundsInRoot)
            host.setQuery("domestic-no-match-zzzz")
            host.assertQuery("domestic-no-match-zzzz")
            host.assertFilterSelected(domesticFilter)

            host.tapTab("overseas")
            host.assertQuery("")
            host.assertFilterSelected("全部场景")
            host.tap(host.clickableText(overseasFilter).boundsInRoot)
            host.setQuery("overseas-no-match-zzzz")
            host.assertFilterSelected(overseasFilter)
            host.assertQuery("overseas-no-match-zzzz")

            host.tapTab("saved")
            host.tapTab("domestic")
            host.assertQuery("domestic-no-match-zzzz")
            host.assertFilterSelected(domesticFilter)
            assertTrue(host.nodes().any { it.hasText("没有匹配的连接器") })

            host.tapTab("overseas")
            host.assertQuery("overseas-no-match-zzzz")
            host.assertFilterSelected(overseasFilter)
            // Region guidance can place the empty-result item below the 568dp viewport.
            host.scrollToLast(overseas)
            host.assertTabs("overseas")
            assertTrue(host.nodes().any { it.hasText("没有匹配的连接器") })
            callbacks.assertEmpty()
        }
    }

    @Test
    fun savedDomesticAndOverseasListsKeepTheirOwnScrollOffsetsWhenReturning() {
        val callbacks = Callbacks()
        val saved = LazyListState()
        val domestic = LazyListState()
        val overseas = LazyListState()
        navigationHost(savedServers(), callbacks, saved = saved, domestic = domestic, overseas = overseas).use { host ->
            host.scrollToMiddle(saved, 13)
            val savedPosition = saved.position()
            host.tapTab("domestic")
            host.scrollToMiddle(domestic, 19)
            val domesticPosition = domestic.position()
            host.tapTab("overseas")
            host.scrollToMiddle(overseas, 29)
            val overseasPosition = overseas.position()

            host.tapTab("saved")
            assertEquals(savedPosition, saved.position())
            host.assertTabs("saved")
            host.tapTab("domestic")
            assertEquals(domesticPosition, domestic.position())
            host.assertTabs("domestic")
            host.tapTab("overseas")
            assertEquals(overseasPosition, overseas.position())
            host.assertTabs("overseas")
            callbacks.assertEmpty()
        }
    }

    @Test
    fun topPlusCatalogConfigureAndSavedDetailsDispatchOnlyThePhysicallyTappedIdentity() {
        val servers = savedServers()
        val callbacks = Callbacks()
        val saved = LazyListState()
        val domestic = LazyListState()
        val overseas = LazyListState()
        val expectedTemplate = ConnectorCatalog.Category.entries.flatMap { category ->
            filterMcpConnectorTemplates(ConnectorCatalog.templates, McpConnectorRegion.OVERSEAS, category = category)
        }.last()
        val expectedGuide = requireNotNull(ConnectorCatalog.byId("amap"))
        navigationHost(servers, callbacks, saved = saved, domestic = domestic, overseas = overseas).use { host ->
            callbacks.assertEmpty()
            host.tap(host.customAction().boundsInRoot)
            assertEquals(1, callbacks.customClicks)
            assertTrue(callbacks.serverIds.isEmpty())
            assertTrue(callbacks.configuredIds.isEmpty())
            assertTrue(callbacks.guideIds.isEmpty())

            host.tapTab("overseas")
            host.scrollToLast(overseas)
            assertEquals(1, callbacks.customClicks)
            assertTrue(callbacks.configuredIds.isEmpty())
            host.tap(host.clickableText("配置", last = true).boundsInRoot)
            assertEquals(listOf(expectedTemplate.id), callbacks.configuredIds)
            assertTrue(callbacks.serverIds.isEmpty())
            assertTrue(callbacks.guideIds.isEmpty())

            host.tapTab("domestic")
            host.setQuery(expectedGuide.name)
            host.scrollToLast(domestic)
            assertTrue(callbacks.guideIds.isEmpty())
            host.tap(host.clickableText("接入指南", last = true).boundsInRoot)
            assertEquals(listOf(expectedGuide.id), callbacks.guideIds)
            assertEquals(listOf(expectedTemplate.id), callbacks.configuredIds)
            assertTrue(callbacks.serverIds.isEmpty())

            host.tapTab("saved")
            host.scrollToLast(saved)
            assertTrue(callbacks.serverIds.isEmpty())
            host.tap(host.clickableText(servers.last().name).boundsInRoot)
            assertEquals(listOf(servers.last().id), callbacks.serverIds)
            assertEquals(listOf(expectedTemplate.id), callbacks.configuredIds)
            assertEquals(1, callbacks.customClicks)
            assertEquals(listOf(expectedGuide.id), callbacks.guideIds)
        }
    }

    @Test
    fun disabledContentBlocksPhysicalCustomAndConfigureTouchesAndReenablesThePlusOnce() {
        val enabled = mutableStateOf(false)
        val callbacks = Callbacks()
        val servers = savedServers()
        val overseas = LazyListState()
        SettingsComposeTestHost(content = {
            McpServersContent(
                servers = servers, enabled = enabled.value, onBack = {},
                onCustom = { callbacks.customClicks++ }, onServer = { callbacks.serverIds += it.id },
                onConfigure = { callbacks.configuredIds += it.id }, onGuide = { callbacks.guideIds += it.id },
                overseasListState = overseas, interceptBack = false,
            )
        }).use { host ->
            val custom = host.customAction()
            assertTrue("The disabled plus must expose Disabled semantics",
                custom.config.contains(SemanticsProperties.Disabled))
            host.tap(custom.boundsInRoot)
            callbacks.assertEmpty()
            host.tapTab("overseas")
            host.assertTabs("overseas")
            host.scrollToLast(overseas)
            val configure = host.nodes(merged = true).last { it.hasText("配置") && host.isInViewport(it) }
            assertTrue("The disabled configure button must expose Disabled semantics",
                configure.config.contains(SemanticsProperties.Disabled))
            host.tap(configure.boundsInRoot)
            host.tap(host.customAction().boundsInRoot)
            callbacks.assertEmpty()

            enabled.value = true
            host.advance(20)
            host.tap(host.customAction().boundsInRoot)
            assertEquals(1, callbacks.customClicks)
            assertTrue(callbacks.serverIds.isEmpty())
            assertTrue(callbacks.configuredIds.isEmpty())
            assertTrue(callbacks.guideIds.isEmpty())
        }
    }

    private fun navigationHost(
        servers: List<McpServerSetting>,
        callbacks: Callbacks,
        fontScale: Float = 1f,
        saved: LazyListState = LazyListState(),
        domestic: LazyListState = LazyListState(),
        overseas: LazyListState = LazyListState(),
    ): SettingsComposeTestHost = SettingsComposeTestHost(fontScale = fontScale, content = {
        McpServersContent(
            servers = servers, enabled = true, onBack = {}, onCustom = { callbacks.customClicks++ },
            onServer = { callbacks.serverIds += it.id }, onConfigure = { callbacks.configuredIds += it.id },
            onGuide = { callbacks.guideIds += it.id }, configuredListState = saved,
            domesticListState = domestic, overseasListState = overseas, interceptBack = false,
        )
    })

    private fun savedServers(): List<McpServerSetting> = List(64) { index ->
        McpServerSetting(
            id = "saved-server-$index", name = "已保存服务器 $index",
            url = "https://server-$index.example.test/mcp", createdAt = 0L, sortOrder = index,
        )
    }

    private class Callbacks {
        var customClicks = 0
        val serverIds = mutableListOf<String>()
        val configuredIds = mutableListOf<String>()
        val guideIds = mutableListOf<String>()

        fun assertEmpty() {
            assertEquals("Navigation must not invoke custom", 0, customClicks)
            assertTrue("Navigation must not open saved details", serverIds.isEmpty())
            assertTrue("Navigation must not configure a connector", configuredIds.isEmpty())
            assertTrue("Navigation must not open a guide", guideIds.isEmpty())
        }
    }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun SemanticsNode.hasText(text: String): Boolean = text in texts()

    private fun SettingsComposeTestHost.isInViewport(node: SemanticsNode): Boolean =
        node.boundsInRoot.let { bounds ->
            bounds.width > 0f && bounds.height > 0f && bounds.left >= 0f && bounds.top >= 0f &&
                bounds.right <= dp(320f) && bounds.bottom <= dp(568f)
        }

    private fun SettingsComposeTestHost.tab(name: String): SemanticsNode = nodes(merged = true).single {
        it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-tab-$name"
    }

    private fun SettingsComposeTestHost.tapTab(name: String) {
        val target = tab(name)
        assertTrue("The $name tab must already be fully in the viewport", isInViewport(target))
        tap(target.boundsInRoot)
    }

    private fun SettingsComposeTestHost.assertTabs(selected: String) {
        for ((name, label) in listOf("saved" to "已添加", "domestic" to "国内", "overseas" to "国外")) {
            val target = tab(name)
            assertEquals("The $name entry must be a real accessibility tab", Role.Tab,
                target.config.getOrNull(SemanticsProperties.Role))
            assertEquals("Only $selected must be selected", name == selected,
                target.config.getOrNull(SemanticsProperties.Selected))
            assertTrue("The $name tab must be fully visible without horizontal swiping", isInViewport(target))
            assertTrue("The $name tab must keep a minimum 48dp touch height",
                target.boundsInRoot.height >= dp(48f))
            assertTrue("The tab must keep its complete label: $label", target.hasText(label))
            val labelNode = nodes().single { node ->
                node.hasText(label) && node.config.contains(SemanticsActions.GetTextLayoutResult) &&
                    node.boundsInRoot.left >= target.boundsInRoot.left &&
                    node.boundsInRoot.right <= target.boundsInRoot.right &&
                    node.boundsInRoot.top >= target.boundsInRoot.top &&
                    node.boundsInRoot.bottom <= target.boundsInRoot.bottom
            }
            assertLabelFits(label, labelNode)
        }
    }

    private fun SettingsComposeTestHost.assertLabelFits(label: String, node: SemanticsNode) {
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue("The tab label must expose its measured text layout: $label",
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        assertTrue("The tab label must be measured: $label", layouts.isNotEmpty())
        assertTrue("The measured label must fit the viewport: $label", isInViewport(node))
        for (layout in layouts) {
            val context = "$label; size=${layout.size}; bounds=${node.boundsInRoot}"
            assertEquals(label, layout.layoutInput.text.text)
            assertTrue("The complete tab label must have measured lines: $context", layout.lineCount > 0)
            assertFalse("Tab label height must fit: $context", layout.didOverflowHeight)
            for (line in 0 until layout.lineCount) {
                assertFalse("Every tab-label line must be free of ellipsis: $context; line=$line",
                    layout.isLineEllipsized(line))
                assertTrue("Every drawn line must fit: $context; line=$line",
                    layout.getLineLeft(line) >= 0f && layout.getLineRight(line) <= layout.size.width + 0.5f)
            }
            assertEquals("The last line must include the final tab-label character: $context", label.length,
                layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
            val characters = label.indices.map(layout::getBoundingBox)
            for (bounds in characters) {
                assertTrue("Every tab-label glyph must fit: $context; glyph=$bounds",
                    bounds.left >= 0f && bounds.right <= layout.size.width + 0.5f &&
                        bounds.top >= 0f && bounds.bottom <= layout.size.height + 0.5f)
                assertTrue("Every drawn glyph must fit the physical viewport: $context; glyph=$bounds",
                    node.boundsInRoot.left + bounds.left >= 0f &&
                        node.boundsInRoot.left + bounds.right <= dp(320f) + 0.5f &&
                        node.boundsInRoot.top + bounds.top >= 0f &&
                        node.boundsInRoot.top + bounds.bottom <= dp(568f) + 0.5f)
            }
            println("MCP_NAVIGATION_TAB_LAYOUT $context; lines=${layout.lineCount}; " +
                "visibleEnds=${(0 until layout.lineCount).map { layout.getLineEnd(it, visibleEnd = true) }}; " +
                "ellipsized=${(0 until layout.lineCount).map(layout::isLineEllipsized)}; characters=$characters")
        }
    }

    private fun SettingsComposeTestHost.clickableText(text: String, last: Boolean = false): SemanticsNode {
        val matches = nodes(merged = true).filter {
            it.hasText(text) && it.config.contains(SemanticsActions.OnClick) && isInViewport(it)
        }
        assertTrue("No fully visible physical click target: $text", matches.isNotEmpty())
        return if (last) matches.last() else matches.first()
    }

    private fun SettingsComposeTestHost.customAction(): SemanticsNode {
        val icon = nodes(merged = true).single {
            it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("自定义 MCP") == true &&
                isInViewport(it)
        }
        // The icon carries its description; enabled/disabled belongs to its clickable parent.
        val ancestors = generateSequence(icon) { it.parent }.toList()
        return ancestors.firstOrNull {
            (it.config.getOrNull(SemanticsProperties.Role) == Role.Button ||
                it.config.contains(SemanticsActions.OnClick)) && isInViewport(it)
        } ?: error("Custom setup has no physical button ancestor: ${ancestors.map { it.config.toString() }}")
    }

    private fun SettingsComposeTestHost.setQuery(query: String) {
        val field = nodes().single { it.config.contains(SemanticsActions.SetText) }
        assertTrue("Search must accept the user's text",
            field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(query)) == true)
        advance(20)
    }

    private fun SettingsComposeTestHost.assertQuery(expected: String) {
        val field = nodes().single { it.config.contains(SemanticsActions.SetText) }
        assertEquals("Each region must retain its own query", expected,
            field.config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    private fun SettingsComposeTestHost.assertFilterSelected(label: String) {
        assertEquals("Each region must retain its own scene filter: $label", true,
            clickableText(label).config.getOrNull(SemanticsProperties.Selected))
    }

    private fun SettingsComposeTestHost.scrollToLast(state: LazyListState) {
        advance(20)
        assertTrue("The actual production list must contain items", state.layoutInfo.totalItemsCount > 0)
        state.requestScrollToItem(state.layoutInfo.totalItemsCount - 1)
        advance(30)
    }

    private fun SettingsComposeTestHost.scrollToMiddle(state: LazyListState, offset: Int) {
        advance(20)
        assertTrue("The actual production list must contain enough items", state.layoutInfo.totalItemsCount > 3)
        state.requestScrollToItem(state.layoutInfo.totalItemsCount / 2, offset)
        advance(30)
        assertTrue("The production list must really leave the top", state.firstVisibleItemIndex > 0)
    }

    private fun LazyListState.position(): Pair<Int, Int> = firstVisibleItemIndex to firstVisibleItemScrollOffset
}
