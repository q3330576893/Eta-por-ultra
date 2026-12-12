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
                host.captureIfRequested("mcp_polish_saved_bottom_${fontScale.toInt()}x")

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
            host.selectCategory("DOMESTIC", ConnectorCatalog.Category.SEARCH)
            host.setQuery("domestic-no-match-zzzz")
            host.assertQuery("domestic-no-match-zzzz")
            host.assertFilterSelected(domesticFilter)

            host.tapTab("overseas")
            host.assertQuery("")
            host.assertFilterSelected("全部场景")
            host.selectCategory("OVERSEAS", ConnectorCatalog.Category.CODE)
            host.setQuery("overseas-no-match-zzzz")
            host.assertFilterSelected(overseasFilter)
            host.assertQuery("overseas-no-match-zzzz")

            host.tapTab("saved")
            host.tapTab("domestic")
            host.assertQuery("domestic-no-match-zzzz")
            host.assertFilterSelected(domesticFilter)
            assertTrue(host.nodes().any { it.hasText("没有匹配的连接器") })
            host.captureIfRequested("mcp_polish_catalog_no_match_domestic")

            host.tapTab("overseas")
            host.assertQuery("overseas-no-match-zzzz")
            host.assertFilterSelected(overseasFilter)
            // Region guidance can place the empty-result item below the 568dp viewport.
            host.scrollToLast(overseas)
            host.assertTabs("overseas")
            assertTrue(host.nodes().any { it.hasText("没有匹配的连接器") })
            host.captureIfRequested("mcp_polish_catalog_no_match_overseas")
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
                overseasListState = overseas, interceptBack = false, onOpenHost = { callbacks.hostOpens++ },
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

    @Test
    fun pinnedSearchAndCategoryStayOperableAtEveryListBottomAndResetResultsAtBothFontScales() {
        for (fontScale in listOf(1f, 2f)) {
            val servers = savedServers()
            val callbacks = Callbacks()
            val saved = LazyListState()
            val domestic = LazyListState()
            val overseas = LazyListState()
            navigationHost(servers, callbacks, fontScale, saved, domestic, overseas).use { host ->
                host.scrollToLast(saved)
                assertTrue(saved.firstVisibleItemIndex > 0)
                host.assertPinnedControls("saved", saved)
                host.assertCount("mcp-saved-result-count", servers.size, servers.size)
                host.setQuery("SERVER-0.EXAMPLE.TEST")
                assertEquals("Changing saved search must reset its actual list", 0 to 0, saved.position())
                host.assertCount("mcp-saved-result-count", 1, servers.size)
                assertTrue(host.nodes().any { it.hasText(servers.first().name) })
                host.assertPinnedControls("saved", saved)
                host.assertTabs("saved")
                host.captureIfRequested("mcp_saved_pinned_search_${fontScale.toInt()}x")

                for ((region, state) in listOf("DOMESTIC" to domestic, "OVERSEAS" to overseas)) {
                    val tab = region.lowercase()
                    val catalogRegion = McpConnectorRegion.valueOf(region)
                    val templates = filterMcpConnectorTemplates(ConnectorCatalog.templates, catalogRegion)
                    val query = if (region == "DOMESTIC") "高德地图" else "GitHub"
                    val category = if (region == "DOMESTIC") ConnectorCatalog.Category.SEARCH
                        else ConnectorCatalog.Category.PRODUCTIVITY
                    host.tapTab(tab)
                    host.scrollToLast(state)
                    assertTrue("The $region results must actually be at the bottom", state.firstVisibleItemIndex > 0)
                    host.assertPinnedControls(tab, state)
                    host.assertCount("mcp-result-count-$region", templates.size, templates.size)
                    host.setQuery(query)
                    assertEquals("Changing $region search must reset its actual list", 0 to 0, state.position())
                    host.assertCount("mcp-result-count-$region",
                        filterMcpConnectorTemplates(ConnectorCatalog.templates, catalogRegion, query).size, templates.size)
                    host.assertPinnedControls(tab, state)
                    host.setQuery("")
                    host.scrollToLast(state)
                    assertTrue(state.firstVisibleItemIndex > 0)
                    host.assertPinnedControls(tab, state)
                    host.selectCategory(region, category)
                    assertEquals("Selecting a category at the bottom must reset $region results", 0 to 0, state.position())
                    host.assertFilterSelected(category.label)
                    host.assertCount("mcp-result-count-$region",
                        filterMcpConnectorTemplates(ConnectorCatalog.templates, catalogRegion, category = category).size,
                        templates.size)
                    host.assertPinnedControls(tab, state)
                    host.assertTabs(tab)
                    host.captureIfRequested("mcp_${tab}_pinned_controls_${fontScale.toInt()}x")
                }
                callbacks.assertEmpty()
            }
        }
    }

    @Test
    fun savedNameAndUrlSearchCountsEmptyClearAndExactDetailsRemainIndependentFromBothCatalogs() {
        val servers = savedServers()
        val callbacks = Callbacks()
        val saved = LazyListState()
        val domestic = LazyListState()
        val overseas = LazyListState()
        navigationHost(servers, callbacks, saved = saved, domestic = domestic, overseas = overseas).use { host ->
            host.assertCount("mcp-saved-result-count", servers.size, servers.size)
            host.setQuery("已保存服务器 6")
            host.assertCount("mcp-saved-result-count", 5, servers.size)
            assertTrue(host.nodes().any { it.hasText(servers[6].name) })
            assertFalse(host.nodes().any { it.hasText(servers[5].name) })
            host.setQuery("  HTTPS://SERVER-42.EXAMPLE.TEST/MCP  ")
            host.assertCount("mcp-saved-result-count", 1, servers.size)
            assertTrue(host.nodes().any { it.hasText(servers[42].name) })
            callbacks.assertEmpty()
            host.tap(host.clickableText(servers[42].name).boundsInRoot)
            assertEquals(listOf(servers[42].id), callbacks.serverIds)
            val savedQuery = "  HTTPS://SERVER-42.EXAMPLE.TEST/MCP  "

            host.tapTab("domestic")
            host.assertQuery("")
            host.selectCategory("DOMESTIC", ConnectorCatalog.Category.MAPS)
            host.setQuery("高德地图")
            host.tapTab("overseas")
            host.assertQuery("")
            host.assertFilterSelected("全部场景")
            host.selectCategory("OVERSEAS", ConnectorCatalog.Category.CODE)
            host.setQuery("GitHub")

            host.tapTab("saved")
            host.assertQuery(savedQuery)
            host.assertCount("mcp-saved-result-count", 1, servers.size)
            host.setQuery("no-saved-server-zzzz")
            host.assertCount("mcp-saved-result-count", 0, servers.size)
            assertFalse(host.nodes().any { node -> servers.any { node.hasText(it.name) } })
            host.captureIfRequested("mcp_polish_saved_no_match")
            val clear = host.tagged("mcp-clear-saved-search")
            assertTrue("The saved empty state must expose a visible clear action", host.isInViewport(clear))
            host.tap(clear.boundsInRoot)
            host.assertQuery("")
            host.assertCount("mcp-saved-result-count", servers.size, servers.size)
            assertEquals(0 to 0, saved.position())
            assertTrue(host.nodes().any { it.hasText(servers.first().name) })

            host.tapTab("domestic")
            host.assertQuery("高德地图")
            host.assertFilterSelected(ConnectorCatalog.Category.MAPS.label)
            val domesticTotal = filterMcpConnectorTemplates(ConnectorCatalog.templates, McpConnectorRegion.DOMESTIC).size
            host.assertCount("mcp-result-count-DOMESTIC", 1, domesticTotal)
            host.tapTab("overseas")
            host.assertQuery("GitHub")
            host.assertFilterSelected(ConnectorCatalog.Category.CODE.label)
            val overseasTotal = filterMcpConnectorTemplates(ConnectorCatalog.templates, McpConnectorRegion.OVERSEAS).size
            host.assertCount("mcp-result-count-OVERSEAS", 1, overseasTotal)
            assertEquals(listOf(servers[42].id), callbacks.serverIds)
            assertEquals(0, callbacks.customClicks)
            assertTrue(callbacks.configuredIds.isEmpty())
            assertTrue(callbacks.guideIds.isEmpty())
        }
        navigationHost(emptyList(), Callbacks()).use { emptyHost ->
            emptyHost.assertCount("mcp-saved-result-count", 0, 0)
            emptyHost.captureIfRequested("mcp_polish_saved_empty")
        }
    }

    @Test
    fun firstUsefulConnectorCardHasEnoughVisibleViewportAtTwoXOn320DpScreen() {
        val callbacks = Callbacks()
        navigationHost(savedServers(), callbacks, fontScale = 2f).use { host ->
            host.tapTab("domestic")
            host.advance(30)
            val firstCard = host.nodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("mcp-connector-card-") == true &&
                    node.boundsInRoot.width > 0f && node.boundsInRoot.height > 0f
            }.minByOrNull { it.boundsInRoot.top }
                ?: error("No measured connector card on the 320x568 viewport")
            val viewportBottom = host.dp(568f)
            val visibleTop = firstCard.boundsInRoot.top.coerceAtLeast(0f)
            val visibleBottom = firstCard.boundsInRoot.bottom.coerceAtMost(viewportBottom)
            val visibleHeight = visibleBottom - visibleTop
            host.captureIfRequested("mcp_polish_first_card_2x")
            assertTrue(
                "The first useful card must contribute visible content at 2x: visible=$visibleHeight " +
                    "bounds=${firstCard.boundsInRoot}, viewportBottom=$viewportBottom",
                visibleHeight >= host.dp(120f),
            )
            assertTrue("The first connector card must stay horizontally in the viewport: $firstCard",
                firstCard.boundsInRoot.left >= 0f && firstCard.boundsInRoot.right <= host.dp(320f))
            callbacks.assertEmpty()
        }
    }

    @Test
    fun nonEmptySearchKeepsFullInputAndA48DpClearTargetWithoutFloatingLabelOverlap() {
        val callbacks = Callbacks()
        navigationHost(savedServers(), callbacks).use { host ->
            host.tapTab("domestic")
            host.setQuery("高德地图")
            host.advance(20)
            val field = host.searchField()
            assertTrue("The real editable search field must remain measurable",
                field.config.contains(SemanticsActions.SetText))
            assertTrue("The search input must preserve a 48dp touch row: $field",
                field.boundsInRoot.height >= host.dp(48f))
            assertTrue("The search input must remain inside the 320dp root: $field",
                field.boundsInRoot.left >= 0f && field.boundsInRoot.right <= host.dp(320f))
            assertFalse("A legacy floating Search label must not overlap a non-empty input",
                host.nodes().any { node ->
                    (node.hasText("搜索") || node.hasText("Search")) &&
                        node.boundsInRoot.left < field.boundsInRoot.right &&
                        node.boundsInRoot.right > field.boundsInRoot.left &&
                        node.boundsInRoot.top < field.boundsInRoot.bottom &&
                        node.boundsInRoot.bottom > field.boundsInRoot.top
                })
            val clear = host.nodes().firstOrNull { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("mcp-clear-") == true &&
                    node.boundsInRoot.width > 0f && node.boundsInRoot.height > 0f
            } ?: error("No physical clear target was exposed for the non-empty search")
            assertTrue("The trailing clear target must be at least 48dp wide: $clear",
                clear.boundsInRoot.width >= host.dp(48f))
            assertTrue("The trailing clear target must be at least 48dp high: $clear",
                clear.boundsInRoot.height >= host.dp(48f))
            host.tap(clear.boundsInRoot)
            host.assertQuery("")
            host.captureIfRequested("mcp_polish_search_clear")
            callbacks.assertEmpty()
        }
    }

    @Test
    fun catalogGuideExpandsAndCollapsesWithIndependentDomesticAndOverseasState() {
        val callbacks = Callbacks()
        val domestic = LazyListState()
        val overseas = LazyListState()
        navigationHost(savedServers(), callbacks, domestic = domestic, overseas = overseas).use { host ->
            fun revealGuide(state: LazyListState) {
                host.advance(20)
                state.requestScrollToItem(state.layoutInfo.totalItemsCount - 2)
                host.advance(30)
            }
            host.tapTab("domestic")
            revealGuide(domestic)
            val domesticGuide = host.tagged("mcp-catalog-guide-DOMESTIC")
            assertTrue("The collapsed domestic guide must be a fully visible touch target", host.isInViewport(domesticGuide))
            assertFalse(host.nodes().any {
                it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-DOMESTIC"
            })
            host.tap(domesticGuide.boundsInRoot)
            host.advance(20)
            assertTrue("Domestic guide must expose its expanded body after a physical tap",
                host.nodes().any {
                    it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-DOMESTIC"
                })

            host.tapTab("overseas")
            revealGuide(overseas)
            assertFalse("The overseas guide starts collapsed independently",
                host.nodes().any {
                    it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-OVERSEAS"
                })
            val overseasGuide = host.tagged("mcp-catalog-guide-OVERSEAS")
            assertTrue("The collapsed overseas guide must be fully visible", host.isInViewport(overseasGuide))
            host.tap(overseasGuide.boundsInRoot)
            host.advance(20)
            assertTrue(host.nodes().any {
                it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-OVERSEAS"
            })

            host.tapTab("domestic")
            revealGuide(domestic)
            assertTrue("Returning to domestic must preserve its expanded guide state",
                host.nodes().any {
                    it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-DOMESTIC"
                })
            host.tap(host.tagged("mcp-catalog-guide-DOMESTIC").boundsInRoot)
            host.advance(20)
            assertFalse("A second physical title tap must collapse the domestic body",
                host.nodes().any {
                    it.config.getOrNull(SemanticsProperties.TestTag) == "mcp-catalog-guide-body-DOMESTIC"
                })
            callbacks.assertEmpty()
            host.captureIfRequested("mcp_polish_catalog_guide")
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
            onOpenHost = { callbacks.hostOpens++ },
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
        var hostOpens = 0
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

    private fun SettingsComposeTestHost.tagged(tag: String): SemanticsNode = nodes().single {
        it.config.getOrNull(SemanticsProperties.TestTag) == tag
    }

    private fun SettingsComposeTestHost.currentTab(): String =
        listOf("saved", "domestic", "overseas").single {
            tab(it).config.getOrNull(SemanticsProperties.Selected) == true
        }

    private fun searchTag(tab: String): String = if (tab == "saved") "mcp-saved-search"
        else "mcp-catalog-search-${tab.uppercase()}"

    private fun SettingsComposeTestHost.searchField(): SemanticsNode {
        val container = tagged(searchTag(currentTab()))
        fun find(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap(::find)
        return find(container).single { it.config.contains(SemanticsActions.SetText) }
    }

    private fun SettingsComposeTestHost.setQuery(query: String) {
        val field = searchField()
        assertTrue("The current search field must remain fully visible", isInViewport(field))
        tap(field.boundsInRoot)
        assertTrue("A physical tap must focus the visible search field",
            searchField().config.getOrNull(SemanticsProperties.Focused) == true)
        assertTrue("Search must accept the user's text",
            searchField().config[SemanticsActions.SetText].action?.invoke(AnnotatedString(query)) == true)
        advance(20)
    }

    private fun SettingsComposeTestHost.assertQuery(expected: String) {
        assertEquals("Each partition must retain its own query", expected,
            searchField().config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    private fun SettingsComposeTestHost.selectCategory(region: String, category: ConnectorCatalog.Category?) {
        val selector = tagged("mcp-category-selector-$region")
        assertTrue("Category selector must already be completely visible: $region", isInViewport(selector))
        tap(selector.boundsInRoot)
        val label = category?.label ?: "全部场景"
        val itemTag = "mcp-category-${category?.name ?: "ALL"}"
        val taggedItems = nodes().filter { it.config.getOrNull(SemanticsProperties.TestTag) == itemTag }
        val item = if (taggedItems.isNotEmpty()) taggedItems.single() else nodes(merged = true).single {
            it.hasText(label) && it.config.contains(SemanticsActions.OnClick) &&
                it.config.getOrNull(SemanticsProperties.Selected) != null
        }
        assertTrue("The expanded category item must be fully visible", isInViewport(item))
        tap(item.boundsInRoot)
        assertFilterSelected(label)
    }

    private fun SettingsComposeTestHost.assertFilterSelected(label: String) {
        val selector = tagged("mcp-category-selector-${currentTab().uppercase()}")
        fun textsIn(node: SemanticsNode): List<String> = node.texts() + node.children.flatMap(::textsIn)
        assertTrue("Each region must retain its current complete scene label: $label; ${textsIn(selector)}",
            textsIn(selector).any { it == "分类：$label" })
        assertEquals("The selector must expose whether a scene filter is active",
            label != "全部场景", selector.config.getOrNull(SemanticsProperties.Selected))
    }

    private fun SettingsComposeTestHost.assertCount(tag: String, visible: Int, total: Int) {
        val count = tagged(tag)
        assertTrue("The actual result count must stay in the viewport: $tag", isInViewport(count))
        fun textsIn(node: SemanticsNode): List<String> = node.texts() + node.children.flatMap(::textsIn)
        assertTrue("The displayed count must describe the actual visible/total results: $tag; ${textsIn(count)}",
            "显示 $visible / $total 项" in textsIn(count))
    }

    private fun SettingsComposeTestHost.assertPinnedControls(tab: String, state: LazyListState) {
        val search = tagged(searchTag(tab))
        assertTrue("Search must stay fully in the viewport while $tab is scrolled", isInViewport(search))
        assertTrue("Search must keep a 48dp physical touch height", search.boundsInRoot.height >= dp(48f))
        val listTag = if (tab == "saved") "mcp-server-list" else "mcp-catalog-list-${tab.uppercase()}"
        val list = tagged(listTag)
        assertTrue("Results must keep positive height below the controls: $tab", list.boundsInRoot.height > 0f)
        assertTrue("The actual lazy-list viewport must retain positive height: $tab", state.layoutInfo.viewportSize.height > 0)
        assertTrue("Search and results must not overlap", search.boundsInRoot.bottom <= list.boundsInRoot.top + 0.5f)
        if (tab != "saved") {
            val selector = tagged("mcp-category-selector-${tab.uppercase()}")
            assertTrue("Category selector must stay fully in the viewport: $tab", isInViewport(selector))
            assertTrue("The category selector must retain a 48dp touch height", selector.boundsInRoot.height >= dp(48f))
            assertTrue("Category selector must not overlap the results", selector.boundsInRoot.bottom <= list.boundsInRoot.top + 0.5f)
            val labelNodes = nodes().filter { node ->
                node.config.contains(SemanticsActions.GetTextLayoutResult) &&
                    generateSequence(node) { it.parent }.any { it.id == selector.id }
            }
            assertTrue("The current category must expose a measured complete label", labelNodes.isNotEmpty())
            labelNodes.forEach { node -> node.texts().forEach { assertLabelFits(it, node) } }
        }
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
