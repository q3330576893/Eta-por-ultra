package io.github.mangi.eta.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滚动决策的纯逻辑测试：不发消息、不加载历史，只验证判定优先级。
 */
class HistoryScrollDemandTest {

    private fun snapshot(
        firstVisibleItemIndex: Int = 20,
        firstVisibleItemScrollOffset: Int = 0,
        totalItems: Int = 40,
        isStreaming: Boolean = false,
        userScrolledAwayFromBottom: Boolean = false,
        loadingEarlier: Boolean = false,
        hasMoreEarlier: Boolean = true,
    ) = HistoryScrollSnapshot(
        firstVisibleItemIndex = firstVisibleItemIndex,
        firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
        totalItems = totalItems,
        isStreaming = isStreaming,
        userScrolledAwayFromBottom = userScrolledAwayFromBottom,
        loadingEarlier = loadingEarlier,
        hasMoreEarlier = hasMoreEarlier,
    )

    @Test
    fun emptyHistoryNeverLoadsOrFollows() {
        val empty = snapshot(firstVisibleItemIndex = 0, totalItems = 0, isStreaming = true)

        assertFalse(shouldLoadEarlier(empty))
        assertEquals(HistoryScrollAction.NONE, resolveHistoryScrollAction(empty))
    }

    @Test
    fun topOfListRequestsEarlierHistory() {
        val top = snapshot(firstVisibleItemIndex = 2)

        assertTrue(shouldLoadEarlier(top))
        assertEquals(HistoryScrollAction.LOAD_EARLIER, resolveHistoryScrollAction(top))
    }

    @Test
    fun alreadyLoadingDoesNotRequestAgain() {
        val loading = snapshot(firstVisibleItemIndex = 0, loadingEarlier = true)

        assertFalse(shouldLoadEarlier(loading))
        assertFalse(shouldFollowLatest(loading))
        assertEquals(HistoryScrollAction.NONE, resolveHistoryScrollAction(loading))
    }

    @Test
    fun noEarlierPagesStopsRequesting() {
        val complete = snapshot(firstVisibleItemIndex = 0, hasMoreEarlier = false)

        assertFalse(shouldLoadEarlier(complete))
        assertEquals(HistoryScrollAction.NONE, resolveHistoryScrollAction(complete))
    }

    @Test
    fun streamingAtBottomFollowsLatest() {
        val bottom = snapshot(firstVisibleItemIndex = 39, isStreaming = true)

        assertTrue(shouldFollowLatest(bottom))
        assertEquals(HistoryScrollAction.FOLLOW_LATEST, resolveHistoryScrollAction(bottom))
    }

    @Test
    fun streamingWhileReadingHistoryKeepsPosition() {
        val reading = snapshot(
            firstVisibleItemIndex = 12,
            isStreaming = true,
            userScrolledAwayFromBottom = true,
        )

        assertFalse(shouldFollowLatest(reading))
        assertTrue(shouldHoldAnchorWhileReading(reading))
        assertEquals(HistoryScrollAction.KEEP_POSITION, resolveHistoryScrollAction(reading))
    }

    @Test
    fun loadingEarlierWinsOverFollowing() {
        val both = snapshot(firstVisibleItemIndex = 1, isStreaming = true)

        assertTrue(shouldLoadEarlier(both))
        assertEquals(HistoryScrollAction.LOAD_EARLIER, resolveHistoryScrollAction(both))
    }

    @Test
    fun thresholdBoundaryIsInclusive() {
        assertTrue(shouldLoadEarlier(snapshot(firstVisibleItemIndex = 3), threshold = 3))
        assertFalse(shouldLoadEarlier(snapshot(firstVisibleItemIndex = 4), threshold = 3))
    }

    @Test
    fun nonStreamingScrollAwayKeepsPosition() {
        val reading = snapshot(userScrolledAwayFromBottom = true, isStreaming = false)

        assertFalse(shouldHoldAnchorWhileReading(reading))
        assertEquals(HistoryScrollAction.KEEP_POSITION, resolveHistoryScrollAction(reading))
    }
}
