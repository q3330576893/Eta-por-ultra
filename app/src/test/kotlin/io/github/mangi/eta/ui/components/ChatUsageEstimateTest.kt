package io.github.mangi.eta.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** 流式回答的 token 估算：向上取整、非正值归零，口径与 LiveTokenUsageTracker 一致。 */
class ChatUsageEstimateTest {

    @Test
    fun emptyOrNegativeContentEstimatesNothing() {
        assertEquals(0, estimatedStreamingTokens(0))
        assertEquals(0, estimatedStreamingTokens(-12))
    }

    @Test
    fun partialCharactersRoundUpSoTheCounterMovesEarly() {
        assertEquals(1, estimatedStreamingTokens(1))
        assertEquals(1, estimatedStreamingTokens(4))
        assertEquals(2, estimatedStreamingTokens(5))
        assertEquals(3, estimatedStreamingTokens(9))
    }

    @Test
    fun longStreamingReplyScalesLinearlyWithFourCharsPerToken() {
        assertEquals(1_000, estimatedStreamingTokens(4_000))
        assertEquals(1_001, estimatedStreamingTokens(4_001))
    }
}
