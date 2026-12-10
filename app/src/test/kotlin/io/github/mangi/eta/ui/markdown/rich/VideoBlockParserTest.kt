package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [parseVideoCard] / [isDirectPlayableVideoSource] / [clampVideoAspectRatio] 的纯函数单元测试。
 *
 * 覆盖点对应 Eta Flat 完整版视频卡的解析语义：
 * - mp4 直链与带查询串的直链；
 * - 本地路径三级权限解析的入口形态（`/` 绝对路径、`file://`、`content://`）；
 * - poster / 封面别名与 `data:` 内联图；
 * - 倍速属于渲染期状态，spec 不含该字段，未知键（`speed` / `playbackRate`）必须被忽略且不污染其他字段；
 * - 宽高比解析窗口 `0.4..3.0` 与卡片显示区间 `0.65..2.35` 的边界收敛；
 * - 非法 JSON 且单行不构成视频源时返回 `null`。
 *
 * 只依赖 kotlinx.serialization 与被测纯函数，不需要 Robolectric。
 */
class VideoBlockParserTest {

    // ── 测试辅助 ─────────────────────────────────────────────────────────────

    private fun video(rawBody: String): VideoCardSpec {
        val spec = parseVideoCard(rawBody)
        assertNotNull("期望解析出视频卡片，实际得到 null：$rawBody", spec)
        return requireNotNull(spec)
    }

    // ── mp4 直链 ────────────────────────────────────────────────────────────

    @Test
    fun mp4DirectLinkKeepsUrlAndMarksDirectPlayable() {
        val spec = video("""{"url": "https://cdn.example.com/clip.mp4"}""")

        assertEquals("mp4 直链应原样保留", "https://cdn.example.com/clip.mp4", spec.url)
        assertEquals("未提供 title 时应为空串", "", spec.title)
        assertEquals("未提供 subtitle 时应为空串", "", spec.subtitle)
        assertTrue("mp4 直链应可原生播放", isDirectPlayableVideoSource(spec.url))
    }

    @Test
    fun mp4DirectLinkWithQueryStringStillDirectPlayable() {
        val url = "https://cdn.example.com/clip.mp4?token=abc&expires=1700000000"
        val spec = video("""{"src": "$url"}""")

        assertEquals("src 别名应被识别为视频源", url, spec.url)
        assertTrue(
            "带查询串的 mp4 仍应可原生播放（扩展名判定需先剥离 query）",
            isDirectPlayableVideoSource(url),
        )
    }

    @Test
    fun webPageUrlIsNotDirectPlayable() {
        val url = "https://www.example.com/watch?v=12345"
        val spec = video("""{"url": "$url"}""")

        assertEquals("网页链接仍应解析成卡片（走外部打开兜底）", url, spec.url)
        assertFalse("网页链接不应被判为可原生播放", isDirectPlayableVideoSource(url))
    }

    // ── 本地路径 ────────────────────────────────────────────────────────────

    @Test
    fun absoluteLocalPathIsAcceptedAndDirectPlayable() {
        val spec = video("""{"path": "/sdcard/Movies/demo.mp4"}""")

        assertEquals("本地绝对路径应原样保留", "/sdcard/Movies/demo.mp4", spec.url)
        assertTrue("本地绝对路径应可原生播放", isDirectPlayableVideoSource(spec.url))
    }

    @Test
    fun fileAndContentSchemesAreAcceptedAndDirectPlayable() {
        val fileSpec = video("""{"video": "file:///sdcard/Movies/a.mkv"}""")
        val contentSpec = video("""{"uri": "content://media/external/video/media/42"}""")

        assertEquals("file:// 应原样保留", "file:///sdcard/Movies/a.mkv", fileSpec.url)
        assertEquals(
            "content:// 应原样保留",
            "content://media/external/video/media/42",
            contentSpec.url,
        )
        assertTrue("file:// 应可原生播放", isDirectPlayableVideoSource(fileSpec.url))
        assertTrue("content:// 应可原生播放", isDirectPlayableVideoSource(contentSpec.url))
    }

    @Test
    fun bareSingleLineLocalPathParsesWithoutJson() {
        val spec = video("/storage/emulated/0/DCIM/Camera/2026.mp4")

        assertEquals("单行裸本地路径应被当作视频源", "/storage/emulated/0/DCIM/Camera/2026.mp4", spec.url)
        assertEquals("单行形态没有 title", "", spec.title)
        assertTrue("单行本地路径应可原生播放", isDirectPlayableVideoSource(spec.url))
    }

    // ── poster / 封面 ───────────────────────────────────────────────────────

    @Test
    fun posterAliasesAreRecognised() {
        val spec = video(
            """
            {
              "url": "https://cdn.example.com/clip.mp4",
              "cover": "https://cdn.example.com/cover.jpg",
              "referer": "https://example.com/page",
              "sourceUrl": "https://example.com/page"
            }
            """.trimIndent(),
        )

        assertEquals("cover 别名应写入 posterUrl", "https://cdn.example.com/cover.jpg", spec.posterUrl)
        assertEquals("referer 应保留", "https://example.com/page", spec.referer)
        assertEquals("sourceUrl 应保留", "https://example.com/page", spec.sourceUrl)
    }

    @Test
    fun posterAcceptsDataUriAndLocalPath() {
        val dataSpec = video(
            """{"url": "https://cdn.example.com/clip.mp4", "poster": "data:image/png;base64,AAAA"}""",
        )
        val localSpec = video(
            """{"url": "/sdcard/Movies/demo.mp4", "thumbnail": "/sdcard/Movies/demo.jpg"}""",
        )

        assertEquals("data: 内联封面应放行", "data:image/png;base64,AAAA", dataSpec.posterUrl)
        assertEquals("本地封面路径应放行", "/sdcard/Movies/demo.jpg", localSpec.posterUrl)
    }

    @Test
    fun posterRejectsNonVideoSchemes() {
        val spec = video("""{"url": "https://cdn.example.com/clip.mp4", "poster": "javascript:alert(1)"}""")

        assertNull("非白名单协议的封面应被丢弃", spec.posterUrl)
    }

    // ── 倍速：渲染期状态，不属于 spec ────────────────────────────────────────

    @Test
    fun speedFieldsAreIgnoredAndDoNotBreakParsing() {
        val spec = video(
            """
            {
              "url": "https://cdn.example.com/clip.mp4",
              "speed": 1.5,
              "playbackRate": 2.0,
              "rate": 1.25,
              "title": "演示"
            }
            """.trimIndent(),
        )

        assertEquals("未知倍速键不应影响 url", "https://cdn.example.com/clip.mp4", spec.url)
        assertEquals("未知倍速键不应影响 title", "演示", spec.title)
        assertEquals(
            "倍速是渲染期状态，解析结果不应回填 durationSeconds",
            null,
            spec.durationSeconds,
        )
    }

    // ── 宽高比 0.65..2.35 ───────────────────────────────────────────────────

    @Test
    fun aspectRatioParsesWithinWindowAndClampsToCardRange() {
        val narrow = video("""{"url": "https://cdn.example.com/a.mp4", "aspectRatio": 0.75}""")
        val wide = video("""{"url": "https://cdn.example.com/a.mp4", "ratio": "2.0"}""")

        assertEquals("解析期宽高比应原样保留", 0.75, (narrow.aspectRatio ?: 0f).toDouble(), 0.0001)
        assertEquals("ratio 别名支持字符串数字", 2.0, (wide.aspectRatio ?: 0f).toDouble(), 0.0001)
        assertEquals("0.75 落在显示区间内应保持不变", 0.75, clampVideoAspectRatio(narrow.aspectRatio).toDouble(), 0.0001)
        assertEquals("2.0 落在显示区间内应保持不变", 2.0, clampVideoAspectRatio(wide.aspectRatio).toDouble(), 0.0001)
    }

    @Test
    fun aspectRatioBelowParseWindowIsDropped() {
        val spec = video("""{"url": "https://cdn.example.com/a.mp4", "aspectRatio": 0.2}""")

        assertNull("0.2 低于解析窗口 0.4，应丢弃", spec.aspectRatio)
    }

    @Test
    fun aspectRatioAboveParseWindowIsDropped() {
        val spec = video("""{"url": "https://cdn.example.com/a.mp4", "aspectRatio": 4.0}""")

        assertNull("4.0 高于解析窗口 3.0，应丢弃", spec.aspectRatio)
    }

    @Test
    fun clampVideoAspectRatioHonoursLowerBound() {
        assertEquals("0.1 应收敛到下限 0.65", 0.65, clampVideoAspectRatio(0.1f).toDouble(), 0.0001)
        assertEquals("恰好 0.65 应保持不变", 0.65, clampVideoAspectRatio(0.65f).toDouble(), 0.0001)
    }

    @Test
    fun clampVideoAspectRatioHonoursUpperBound() {
        assertEquals("5.0 应收敛到上限 2.35", 2.35, clampVideoAspectRatio(5.0f).toDouble(), 0.0001)
        assertEquals("恰好 2.35 应保持不变", 2.35, clampVideoAspectRatio(2.35f).toDouble(), 0.0001)
    }

    @Test
    fun clampVideoAspectRatioFallsBackToSixteenByNine() {
        assertEquals(
            "缺少宽高比时回落到 16:9",
            VIDEO_ASPECT_RATIO_DEFAULT.toDouble(),
            clampVideoAspectRatio(null).toDouble(),
            0.0001,
        )
        assertEquals(
            "NaN 等非法值同样回落到 16:9",
            VIDEO_ASPECT_RATIO_DEFAULT.toDouble(),
            clampVideoAspectRatio(Float.NaN).toDouble(),
            0.0001,
        )
    }

    // ── 时长 ────────────────────────────────────────────────────────────────

    @Test
    fun durationSecondsIsClampedToTwentyFourHours() {
        val ok = video("""{"url": "https://cdn.example.com/a.mp4", "duration": 95}""")
        val tooLong = video("""{"url": "https://cdn.example.com/a.mp4", "duration": 999999}""")

        assertEquals("合法时长应保留", 95, ok.durationSeconds ?: -1)
        assertNull("超过 24 小时的时长应丢弃", tooLong.durationSeconds)
    }

    // ── 非法输入 ────────────────────────────────────────────────────────────

    @Test
    fun invalidJsonReturnsNull() {
        assertNull(
            "残缺 JSON 且单行不成源时应返回 null",
            parseVideoCard("{{{"),
        )
        assertNull(
            "完全无法解析的文本应返回 null",
            parseVideoCard("not a video block {{{"),
        )
    }

    @Test
    fun emptyBodyReturnsNull() {
        assertNull("空 body 应返回 null", parseVideoCard("   "))
    }

    @Test
    fun nonVideoSingleLineReturnsNull() {
        assertNull("非白名单协议的单行应返回 null", parseVideoCard("ftp://example.com/a.mp4"))
    }

    @Test
    fun jsonObjectWithoutUrlReturnsNull() {
        assertNull("缺少视频源字段的对象应返回 null", parseVideoCard("""{"title": "只有标题"}"""))
    }

    @Test
    fun javascriptSchemeIsRejected() {
        assertNull(
            "javascript: 伪协议不应被当作视频源",
            parseVideoCard("""{"url": "javascript:alert(1)"}"""),
        )
    }

    // ── 直链判定补充 ────────────────────────────────────────────────────────

    @Test
    fun directPlayableRejectsUnsupportedNetworkExtension() {
        assertFalse(
            "非白名单扩展名的网络源不应可原生播放",
            isDirectPlayableVideoSource("https://cdn.example.com/clip.avi"),
        )
        assertTrue(
            "m3u8 应可原生播放",
            isDirectPlayableVideoSource("https://cdn.example.com/live.m3u8"),
        )
        assertTrue(
            "mpd 应可原生播放",
            isDirectPlayableVideoSource("https://cdn.example.com/live.mpd"),
        )
    }

    @Test
    fun directPlayableRejectsBlankAndUnknownScheme() {
        assertFalse("空串不应可原生播放", isDirectPlayableVideoSource("   "))
        assertFalse("相对路径不应可原生播放", isDirectPlayableVideoSource("videos/clip.mp4"))
    }
}
