package io.github.mangi.eta.agent.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TerminalScrollbackWindow] 的纯 JVM 单测：不依赖 Robolectric / Android。
 *
 * 覆盖：空输入、单行/多行追加、64 KB 整行裁剪、中文与 emoji 字节计数、超长行切续行、
 * 累计裁剪量、truncated 标志、maxBytes 参数、跟底锚定边界、四种跟底决策。
 */
class TerminalScrollbackWindowTest {

    @Test
    fun emptyIncomingReturnsEmptyWindow() {
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "")
        assertTrue(result.lines.isEmpty())
        assertEquals(0, result.droppedLines)
        assertEquals(0, result.droppedBytes)
        assertFalse(result.truncated)
        assertEquals(0, result.totalBytes())
    }

    @Test
    fun singleLineAppendProducesOneLine() {
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "hello")
        assertEquals(1, result.lines.size)
        assertEquals("hello", result.lines[0].text)
        assertEquals(5, result.lines[0].bytes)
        assertFalse(result.lines[0].isContinuation)
        assertEquals(5, result.totalBytes())
        assertEquals(0, result.droppedLines)
        assertEquals(0, result.droppedBytes)
        assertFalse(result.truncated)
    }

    @Test
    fun multiLineAppendKeepsInputOrder() {
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "one\ntwo\nthree",
        )
        assertEquals(listOf("one", "two", "three"), result.lines.map { it.text })
        assertEquals(listOf(3, 3, 5), result.lines.map { it.bytes })
        assertTrue(result.lines.none { it.isContinuation })
    }

    @Test
    fun trailingNewlineDoesNotProduceEmptyTailLine() {
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "one\n")
        assertEquals(listOf("one"), result.lines.map { it.text })
    }

    @Test
    fun blankLineBetweenOutputsIsPreserved() {
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "one\n\ntwo\n")
        assertEquals(listOf("one", "", "two"), result.lines.map { it.text })
        assertEquals(0, result.lines[1].bytes)
        assertEquals(6, result.totalBytes())
    }

    @Test
    fun crlfLineEndingsAreStripped() {
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "a\r\nb\r\n")
        assertEquals(listOf("a", "b"), result.lines.map { it.text })
    }

    @Test
    fun cjkTextCountsThreeUtf8BytesPerCodePoint() {
        val text = "中文终端"
        assertEquals(4, text.length)
        assertEquals(12, TerminalScrollbackWindow.utf8ByteCount(text))

        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, text)
        assertEquals(12, result.lines[0].bytes)
        assertEquals(12, result.totalBytes())
    }

    @Test
    fun emojiCountsFourUtf8BytesAndSurrogatePairLength() {
        val emoji = "\uD83D\uDE00"
        assertEquals(2, emoji.length)
        assertEquals(4, TerminalScrollbackWindow.utf8ByteCount(emoji))

        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, "$emoji$emoji")
        assertEquals(8, result.lines[0].bytes)
        assertEquals(4, result.lines[0].text.length)
    }

    @Test
    fun byteCountDoesNotFollowStringLength() {
        assertEquals(1, "\u00e9".length)
        assertEquals(2, TerminalScrollbackWindow.utf8ByteCount("\u00e9"))
        assertEquals(2, "e\u0301".length)
        assertEquals(3, TerminalScrollbackWindow.utf8ByteCount("e\u0301"))

        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "\u00e9\ne\u0301",
        )
        assertEquals(listOf(2, 3), result.lines.map { it.bytes })
    }

    @Test
    fun exceedingMaxBytesDropsWholeLinesFromHead() {
        // 200 行 * 401 字节（400 字符 + 换行）= 80200 字节 > 65536。
        val payload = (1..200).joinToString("\n") { "x".repeat(400) } + "\n"
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, payload)

        // 65536 / 400 = 163.84 -> 尾部 163 整行（65200 字节）可保留，第 164 行会超限。
        assertEquals(163, result.lines.size)
        assertEquals(37, result.droppedLines)
        assertEquals(14_800, result.droppedBytes)
        assertEquals(65_200, result.totalBytes())
        assertTrue(result.truncated)
        assertTrue(result.lines.all { it.text == "x".repeat(400) && it.bytes == 400 })
    }

    @Test
    fun windowExactlyAtMaxBytesIsNotTrimmed() {
        val payload = (1..10).joinToString("\n") { "y".repeat(100) } + "\n"
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            payload,
            maxBytes = 1_000,
        )
        assertEquals(10, result.lines.size)
        assertEquals(0, result.droppedLines)
        assertEquals(0, result.droppedBytes)
        assertFalse(result.truncated)
        assertEquals(1_000, result.totalBytes())
    }

    @Test
    fun customMaxBytesLimitsRetainedBytes() {
        val payload = (1..11).joinToString("\n") { "y".repeat(100) } + "\n"
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            payload,
            maxBytes = 1_000,
        )
        assertEquals(10, result.lines.size)
        assertEquals(1, result.droppedLines)
        assertEquals(100, result.droppedBytes)
        assertTrue(result.totalBytes() <= 1_000)
        assertTrue(result.truncated)
    }

    @Test
    fun appendingCountsExistingBytesInBudget() {
        val first = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "a".repeat(600) + "\n",
            maxBytes = 1_000,
        )
        assertEquals(1, first.lines.size)

        val second = TerminalScrollbackWindow.apply(
            first,
            "b".repeat(600) + "\n",
            maxBytes = 1_000,
        )
        assertEquals(listOf("b".repeat(600)), second.lines.map { it.text })
        assertEquals(1, second.droppedLines)
        assertEquals(600, second.droppedBytes)
        assertEquals(600, second.totalBytes())
        assertTrue(second.truncated)
    }

    @Test
    fun droppedCountersAccumulateAcrossAppends() {
        var window = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "0123456789\n",
            maxBytes = 10,
        )
        assertEquals(0, window.droppedLines)
        assertEquals(0, window.droppedBytes)
        assertEquals(listOf("0123456789"), window.lines.map { it.text })

        window = TerminalScrollbackWindow.apply(window, "abcdefghij\n", maxBytes = 10)
        assertEquals(1, window.droppedLines)
        assertEquals(10, window.droppedBytes)
        assertEquals(listOf("abcdefghij"), window.lines.map { it.text })

        window = TerminalScrollbackWindow.apply(window, "KLMNOPQRST\n", maxBytes = 10)
        assertEquals(2, window.droppedLines)
        assertEquals(20, window.droppedBytes)
        assertEquals(listOf("KLMNOPQRST"), window.lines.map { it.text })
        assertTrue(window.truncated)
    }

    @Test
    fun truncatedFlagStaysSetAfterUntrimmedAppend() {
        var window = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "x".repeat(50) + "\n",
            maxBytes = 40,
        )
        assertTrue(window.truncated)
        assertTrue(window.lines.isEmpty())
        assertEquals(1, window.droppedLines)
        assertEquals(50, window.droppedBytes)

        window = TerminalScrollbackWindow.apply(window, "ok\n", maxBytes = 40)
        assertTrue(window.truncated)
        assertEquals(listOf("ok"), window.lines.map { it.text })
        assertEquals(1, window.droppedLines)
    }

    @Test
    fun maxBytesSmallerThanOneLineDropsEverything() {
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            "0123456789",
            maxBytes = 5,
        )
        assertTrue(result.lines.isEmpty())
        assertEquals(1, result.droppedLines)
        assertEquals(10, result.droppedBytes)
        assertTrue(result.truncated)
        assertEquals(0, result.totalBytes())
    }

    @Test
    fun oversizedLineIsSplitIntoContinuationFragments() {
        val line = "A".repeat(TerminalScrollbackWindow.MAX_LINE_BYTES + 100)
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, line)

        assertEquals(2, result.lines.size)
        assertFalse(result.lines[0].isContinuation)
        assertEquals(4_096, result.lines[0].bytes)
        assertTrue(result.lines[1].isContinuation)
        assertEquals(100, result.lines[1].bytes)
        assertEquals(line, result.lines.joinToString("") { it.text })
        assertEquals(0, result.droppedLines)
        assertEquals(0, result.droppedBytes)
        assertFalse(result.truncated)
        assertEquals(4_196, result.totalBytes())
    }

    @Test
    fun oversizedCjkLineSplitsOnCodePointBoundaries() {
        val line = "中".repeat(2_000) // 6000 UTF-8 字节
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, line)

        assertEquals(2, result.lines.size)
        assertTrue(result.lines.all { it.bytes <= TerminalScrollbackWindow.MAX_LINE_BYTES })
        assertEquals(4_095, result.lines[0].bytes)
        assertEquals(1_905, result.lines[1].bytes)
        assertEquals(line, result.lines.joinToString("") { it.text })
        assertFalse(result.lines.any { hasUnpairedSurrogate(it.text) })
        assertEquals(
            result.lines.map { TerminalScrollbackWindow.utf8ByteCount(it.text) },
            result.lines.map { it.bytes },
        )
    }

    @Test
    fun oversizedEmojiLineSplitsBetweenSurrogatePairs() {
        val line = "\uD83D\uDE00".repeat(2_000) // 8000 UTF-8 字节
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, line)

        assertEquals(2, result.lines.size)
        assertEquals(4_096, result.lines[0].bytes)
        assertEquals(3_904, result.lines[1].bytes)
        assertEquals(line, result.lines.joinToString("") { it.text })
        assertFalse(result.lines.any { hasUnpairedSurrogate(it.text) })
        assertTrue(result.lines[0].text.length % 2 == 0)
    }

    @Test
    fun continuationFragmentsSurviveHeadTrimming() {
        val line = "B".repeat(TerminalScrollbackWindow.MAX_LINE_BYTES * 2) // 8192 字节 -> 2 段
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            line,
            maxBytes = 4_096,
        )

        assertEquals(1, result.lines.size)
        assertTrue(result.lines[0].isContinuation)
        assertEquals(4_096, result.lines[0].bytes)
        assertEquals(1, result.droppedLines)
        assertEquals(4_096, result.droppedBytes)
        assertTrue(result.truncated)
    }

    @Test
    fun trimmingKeepsOnlyTheNewestLines() {
        val texts = (1..30).map { "line-" + it.toString().padStart(2, '0') + "z".repeat(20) }
        val payload = texts.joinToString("\n") + "\n"
        val bytesPerLine = texts[0].toByteArray(Charsets.UTF_8).size
        val result = TerminalScrollbackWindow.apply(
            TerminalScrollbackWindow.EMPTY,
            payload,
            maxBytes = bytesPerLine * 5,
        )

        assertEquals(texts.takeLast(5), result.lines.map { it.text })
        assertEquals(25, result.droppedLines)
        assertEquals(bytesPerLine * 25, result.droppedBytes)
    }

    @Test
    fun everyLineByteCountMatchesUtf8Encoding() {
        val payload = "ascii\n中文一行\n\uD83D\uDE00\uD83D\uDE00\n" + "中".repeat(1_500) + "\n"
        val result = TerminalScrollbackWindow.apply(TerminalScrollbackWindow.EMPTY, payload)

        assertTrue(result.lines.isNotEmpty())
        assertEquals(0, result.droppedLines)
        for (line in result.lines) {
            assertEquals(line.text.toByteArray(Charsets.UTF_8).size, line.bytes)
            assertEquals(TerminalScrollbackWindow.utf8ByteCount(line.text), line.bytes)
            assertFalse(hasUnpairedSurrogate(line.text))
        }
    }

    @Test
    fun isAnchoredToBottomCoversLastLineAndToleranceEdges() {
        assertTrue(TerminalScrollbackWindow.isAnchoredToBottom(firstVisibleLine = 9, totalLines = 10))
        assertTrue(TerminalScrollbackWindow.isAnchoredToBottom(firstVisibleLine = 7, totalLines = 10))
        assertFalse(TerminalScrollbackWindow.isAnchoredToBottom(firstVisibleLine = 6, totalLines = 10))
        assertTrue(TerminalScrollbackWindow.isAnchoredToBottom(firstVisibleLine = 0, totalLines = 0))
        assertTrue(TerminalScrollbackWindow.isAnchoredToBottom(firstVisibleLine = 42, totalLines = 10))
        assertFalse(
            TerminalScrollbackWindow.isAnchoredToBottom(
                firstVisibleLine = 8,
                totalLines = 10,
                toleranceLines = 0,
            ),
        )
        assertTrue(
            TerminalScrollbackWindow.isAnchoredToBottom(
                firstVisibleLine = 9,
                totalLines = 10,
                toleranceLines = 0,
            ),
        )
    }

    @Test
    fun decideFollowKeepsPinnedWhenUserHasNotScrolledAway() {
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = false,
                newLines = 5,
                distanceFromBottom = 500,
            ),
        )
    }

    @Test
    fun decideFollowStaysWhenDistanceEqualsThreshold() {
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = 3,
                distanceFromBottom = 2,
            ),
        )
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = 1,
                distanceFromBottom = 5,
                threshold = 5,
            ),
        )
    }

    @Test
    fun decideFollowShowsButtonWhenUserIsBeyondThreshold() {
        assertEquals(
            TerminalFollowDecision.SHOW_BUTTON,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = 3,
                distanceFromBottom = 3,
            ),
        )
        assertEquals(
            TerminalFollowDecision.SHOW_BUTTON,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = 1,
                distanceFromBottom = 6,
                threshold = 5,
            ),
        )
    }

    @Test
    fun decideFollowStaysWhenNoNewLinesArrive() {
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = 0,
                distanceFromBottom = 999,
            ),
        )
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = true,
                newLines = -3,
                distanceFromBottom = 999,
            ),
        )
        assertEquals(
            TerminalFollowDecision.STAY,
            TerminalScrollbackWindow.decideFollow(
                userScrolledAway = false,
                newLines = 0,
                distanceFromBottom = 0,
            ),
        )
    }

    @Test
    fun followDecisionEnumExposesReservedJumpToBottom() {
        assertEquals(
            listOf("STAY", "JUMP_TO_BOTTOM", "SHOW_BUTTON"),
            TerminalFollowDecision.entries.map { it.name },
        )
    }

    @Test
    fun companionConstantsMatchDocumentedBudget() {
        assertEquals(65_536, TerminalScrollbackWindow.DEFAULT_MAX_BYTES)
        assertEquals(4_096, TerminalScrollbackWindow.MAX_LINE_BYTES)
        assertEquals(200, TerminalScrollbackWindow.KEEP_TAIL_LINES_MIN)
    }

    /** 检查文本里是否存在落单的代理项（UTF-16 半个 emoji 的特征）。 */
    private fun hasUnpairedSurrogate(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char.isHighSurrogate()) {
                if (index + 1 >= text.length || !text[index + 1].isLowSurrogate()) return true
                index += 2
            } else if (char.isLowSurrogate()) {
                return true
            } else {
                index++
            }
        }
        return false
    }

    @Test
    fun tailReturnsShortTextUnchanged() {
        val text = "构建成功\n"
        assertEquals(text, TerminalScrollbackWindow.tail(text, maxBytes = 4096))
    }

    @Test
    fun tailKeepsTheEndAndMarksOmittedLines() {
        val text = (1..50).joinToString("\n") { "line-$it" } + "\nERROR: boom\n"
        val trimmed = TerminalScrollbackWindow.tail(text, maxBytes = 80)
        assertTrue(trimmed.contains("ERROR: boom"))
        assertFalse(trimmed.contains("line-1\n"))
        assertTrue(trimmed.startsWith("…（前 "))
        assertTrue(trimmed.contains("行已省略）"))
    }

    @Test
    fun tailNeverSplitsMultiByteCharacters() {
        val text = (1..40).joinToString("\n") { "第 $it 行：终端输出测试 🚀" }
        val trimmed = TerminalScrollbackWindow.tail(text, maxBytes = 200)
        assertFalse(hasUnpairedSurrogate(trimmed))
        assertFalse(trimmed.contains('\uFFFD'))
    }

    @Test
    fun tailKeepsTrailingPartialLine() {
        val text = "a".repeat(200) + "\n" + "没有换行的尾巴"
        val trimmed = TerminalScrollbackWindow.tail(text, maxBytes = 60)
        assertTrue(trimmed.endsWith("没有换行的尾巴"))
    }

    @Test
    fun tailOfEmptyTextIsEmpty() {
        assertEquals("", TerminalScrollbackWindow.tail("", maxBytes = 16))
    }
}
