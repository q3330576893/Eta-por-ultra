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

    @Test
    fun textOverloadKeepsAsciiAtFourCharsPerToken() {
        assertEquals(0, estimatedStreamingTokens(""))
        assertEquals(0, estimatedStreamingTokens(null))
        assertEquals(1, estimatedStreamingTokens("abcd"))
        assertEquals(2, estimatedStreamingTokens("abcde"))
    }

    @Test
    fun chineseTextCountsOneTokenPerCharacter() {
        // 只按字符数除以 4 会把中文低估到四分之一，用户看到的 ≈N tok 会长期不动。
        assertEquals(7, estimatedStreamingTokens("上下文压缩很好"))
        assertEquals(12, estimatedStreamingTokens("这是一句比较长的中文回答"))
    }

    @Test
    fun mixedTextCountsWideAndNarrowSeparately() {
        // 2 个汉字 + 4 个 ASCII = 2 + 1
        assertEquals(3, estimatedStreamingTokens("中文abcd"))
        // 全角标点也按宽字符算
        assertEquals(2, estimatedStreamingTokens("好，"))
    }

    @Test
    fun emojiSurrogatePairsCountAsOneWideToken() {
        assertEquals(1, estimatedStreamingTokens("\uD83D\uDE00"))
        assertEquals(3, estimatedStreamingTokens("\uD83D\uDE00\uD83D\uDE00ab"))
    }
}
