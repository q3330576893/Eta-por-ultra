package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TerminalLineAccumulatorTest {

    @Test
    fun singleChunkWithMultipleLinesSplitsAll() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("a", "b"), accumulator.feed("a\nb\n"))
        assertEquals(0, accumulator.pendingChars())
    }

    @Test
    fun halfLineIsCompletedAcrossChunks() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(emptyList<String>(), accumulator.feed("hel"))
        assertEquals(3, accumulator.pendingChars())
        assertEquals(listOf("hello"), accumulator.feed("lo\n"))
    }

    @Test
    fun carriageReturnNewlineProducesOneLine() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("done"), accumulator.feed("done\r\nnext"))
        assertEquals(4, accumulator.pendingChars())
    }

    @Test
    fun carriageReturnSplitAcrossChunksStillOneLine() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(emptyList<String>(), accumulator.feed("x\r"))
        assertEquals(listOf("x"), accumulator.feed("\n"))
    }

    @Test
    fun consecutiveNewlinesProduceEmptyLines() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("a", "", ""), accumulator.feed("a\n\n\n"))
    }

    @Test
    fun loneCarriageReturnInsideLineIsKept() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("50%\r100%"), accumulator.feed("50%\r100%\n"))
    }

    @Test
    fun flushReturnsResidualAndClears() {
        val accumulator = TerminalLineAccumulator()
        accumulator.feed("tail")
        assertEquals("tail", accumulator.flush())
        assertNull(accumulator.flush())
        assertEquals(0, accumulator.pendingChars())
    }

    @Test
    fun flushOnEmptyReturnsNull() {
        assertNull(TerminalLineAccumulator().flush())
    }

    @Test
    fun overlongLineSplitsWithoutLosingCharacters() {
        val accumulator = TerminalLineAccumulator(maxLineChars = 4)
        assertEquals(listOf("abcd", "efgh"), accumulator.feed("abcdefghij"))
        assertEquals("ij", accumulator.flush())
    }

    @Test
    fun nonPositiveLimitFallsBackToOne() {
        val accumulator = TerminalLineAccumulator(maxLineChars = 0)
        assertEquals(1, accumulator.maxLineChars)
        assertEquals(listOf("a", "b"), accumulator.feed("ab"))
    }

    @Test
    fun emptyChunkChangesNothing() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(emptyList<String>(), accumulator.feed(""))
        accumulator.feed("part")
        assertEquals(emptyList<String>(), accumulator.feed(""))
        assertEquals(4, accumulator.pendingChars())
    }

    @Test
    fun resetClearsPending() {
        val accumulator = TerminalLineAccumulator()
        accumulator.feed("dangling")
        accumulator.reset()
        assertEquals(0, accumulator.pendingChars())
        assertEquals(listOf("fresh"), accumulator.feed("fresh\n"))
    }

    @Test
    fun chineseAndEmojiSurviveLineSplitting() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("终端正常", "🚀 就绪"), accumulator.feed("终端正常\n🚀 就绪\n"))
    }

    @Test
    fun trailingTextWithoutNewlineIsNotEmitted() {
        val accumulator = TerminalLineAccumulator()
        assertEquals(listOf("line"), accumulator.feed("line\nno-newline"))
        assertEquals(10, accumulator.pendingChars())
    }

    @Test
    fun pendingCharsCountsAcrossChunks() {
        val accumulator = TerminalLineAccumulator()
        accumulator.feed("abc")
        accumulator.feed("de")
        assertEquals(5, accumulator.pendingChars())
    }
}
