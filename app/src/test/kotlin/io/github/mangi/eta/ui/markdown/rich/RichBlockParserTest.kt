package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 富媒体 fence 解析器的纯函数单元测试。
 *
 * 只覆盖 [RichBlockParser] 的解析、归一化与白名单判定，不触碰 Compose / Android 运行时，
 * 因此用普通 JUnit4 即可（app 模块 testImplementation 已声明 junit 4.13.2），
 * 不需要 Robolectric，也不依赖 org.json —— 被测代码用的是 kotlinx.serialization。
 *
 * 断言消息统一使用中文，失败时直接说明期望的解析语义。
 */
class RichBlockParserTest {

    // ── 测试辅助 ─────────────────────────────────────────────────────────────

    /** 断言解析成功并返回非空结果，避免在用例里散落 `!!`。 */
    private fun grid(rawBody: String): ImageGridSpec {
        val spec = RichBlockParser.parseImageGrid(rawBody)
        assertNotNull("期望解析出图片网格，实际得到 null：$rawBody", spec)
        return requireNotNull(spec)
    }

    /** 断言解析成功并返回非空结果。 */
    private fun video(rawBody: String): VideoCardSpec {
        val spec = RichBlockParser.parseVideoCard(rawBody)
        assertNotNull("期望解析出视频卡片，实际得到 null：$rawBody", spec)
        return requireNotNull(spec)
    }

    // ── parseImageGrid：根为 JSON 数组 ──────────────────────────────────────

    @Test
    fun imageGridAcceptsRootArrayOfStringUrls() {
        val spec = grid(
            """
            ["https://cdn.example.com/1.jpg", "https://cdn.example.com/2.jpg"]
            """.trimIndent(),
        )

        assertEquals("数组根应保留全部字符串项", 2, spec.items.size)
        assertEquals("第一项 URL 应原样保留", "https://cdn.example.com/1.jpg", spec.items[0].url)
        assertEquals("第二项 URL 应原样保留", "https://cdn.example.com/2.jpg", spec.items[1].url)
        assertEquals("数组根没有 layout 字段，布局应为 Auto", ImageGalleryLayout.Auto, spec.layout)
        assertEquals("数组根没有 title 字段，标题应为空串", "", spec.title)
    }

    @Test
    fun imageGridSkipsEntriesThatAreNeitherObjectNorPrimitive() {
        val spec = grid(
            """
            [["https://cdn.example.com/nested.jpg"], {"url": "https://cdn.example.com/ok.jpg"}]
            """.trimIndent(),
        )

        assertEquals("嵌套数组元素应被丢弃，只保留对象项", 1, spec.items.size)
        assertEquals("保留下来的应是对象项里的 URL", "https://cdn.example.com/ok.jpg", spec.items[0].url)
    }

    // ── parseImageGrid：根为对象 + 数组字段别名 ──────────────────────────────

    @Test
    fun imageGridAcceptsItemsImagesPhotosAndOtherArrayKeys() {
        val keys = listOf("items", "images", "photos", "gallery", "list", "data", "results")

        for (key in keys) {
            val spec = grid("""{"$key": ["https://cdn.example.com/a.jpg"]}""")
            assertEquals("$key 字段应承载图片数组", 1, spec.items.size)
            assertEquals(
                "$key 字段里的 URL 应原样保留",
                "https://cdn.example.com/a.jpg",
                spec.items[0].url,
            )
        }
    }

    @Test
    fun imageGridPrefersItemsOverLaterArrayKeys() {
        val spec = grid(
            """
            {
              "items": ["https://cdn.example.com/from-items.jpg"],
              "images": ["https://cdn.example.com/from-images.jpg"]
            }
            """.trimIndent(),
        )

        assertEquals("items 与 images 同时存在时只取其一", 1, spec.items.size)
        assertEquals("items 的优先级高于 images", "https://cdn.example.com/from-items.jpg", spec.items[0].url)
    }

    @Test
    fun imageGridReturnsNullWhenRootObjectHasNoArrayField() {
        assertNull(
            "根对象既不是数组也不含任何数组字段时应返回 null",
            RichBlockParser.parseImageGrid("""{"title": "只有标题", "layout": "grid"}"""),
        )
    }

    @Test
    fun imageGridReturnsNullWhenArrayFieldIsNotAnArray() {
        assertNull(
            "items 不是数组而只是字符串时应返回 null",
            RichBlockParser.parseImageGrid("""{"items": "https://cdn.example.com/a.jpg"}"""),
        )
    }

    // ── parseImageGrid：item 形态 ────────────────────────────────────────────

    @Test
    fun imageGridItemAsBareStringUrlKeepsOnlyUrl() {
        val item = grid("""["https://cdn.example.com/only.jpg"]""").items.single()

        assertEquals("URL 应原样保留", "https://cdn.example.com/only.jpg", item.url)
        assertEquals("字符串项没有 caption，应为空串", "", item.caption)
        assertNull("字符串项没有 aspectRatio，应为 null", item.aspectRatio)
        assertEquals("字符串项没有 title，应为空串", "", item.title)
        assertEquals("字符串项没有 author，应为空串", "", item.author)
        assertEquals("字符串项没有 meta，应为空串", "", item.meta)
        assertNull("字符串项没有 referer，应为 null", item.referer)
        assertNull("字符串项没有 fallbackUrl，应为 null", item.fallbackUrl)
        assertNull("字符串项没有 sourceUrl，应为 null", item.sourceUrl)
    }

    @Test
    fun imageGridSkipsNullElements() {
        val spec = grid("""[null, "https://cdn.example.com/ok.jpg", null]""")

        assertEquals("JsonNull 元素应被跳过", 1, spec.items.size)
        assertEquals("跳过 null 后其余项仍保留", "https://cdn.example.com/ok.jpg", spec.items.single().url)
    }

    @Test
    fun imageGridItemObjectReadsUrlCaptionAndAspectRatio() {
        val item = grid(
            """
            [{"url": "https://cdn.example.com/cat.jpg", "caption": "橘猫", "aspect_ratio": 1.5}]
            """.trimIndent(),
        ).items.single()

        assertEquals("url 应被读取", "https://cdn.example.com/cat.jpg", item.url)
        assertEquals("caption 应被读取", "橘猫", item.caption)
        assertEquals("aspect_ratio 应解析为 1.5", 1.5, requireNotNull(item.aspectRatio).toDouble(), 1e-6)
    }

    @Test
    fun imageGridItemObjectAcceptsAliasKeys() {
        val item = grid(
            """
            [{
              "src": "https://cdn.example.com/alias.jpg",
              "alt": "别名说明",
              "aspectRatio": 0.75,
              "title": "标题",
              "artist": "画师",
              "likes": "1.2万",
              "referrer": "https://site.example.com/post/1",
              "thumbnail": "https://cdn.example.com/alias-thumb.jpg",
              "pageUrl": "https://site.example.com/post/1"
            }]
            """.trimIndent(),
        ).items.single()

        assertEquals("src 应作为 url 别名", "https://cdn.example.com/alias.jpg", item.url)
        assertEquals("alt 应作为 caption 别名", "别名说明", item.caption)
        assertEquals("aspectRatio 驼峰键应生效", 0.75, requireNotNull(item.aspectRatio).toDouble(), 1e-6)
        assertEquals("title 应被读取", "标题", item.title)
        assertEquals("artist 应作为 author 别名", "画师", item.author)
        assertEquals("likes 应作为 meta 别名", "1.2万", item.meta)
        assertEquals("referrer 应作为 referer 别名", "https://site.example.com/post/1", item.referer)
        assertEquals(
            "thumbnail 应作为 fallbackUrl 别名",
            "https://cdn.example.com/alias-thumb.jpg",
            item.fallbackUrl,
        )
        assertEquals("pageUrl 应作为 sourceUrl 别名", "https://site.example.com/post/1", item.sourceUrl)
    }

    @Test
    fun imageGridItemDropsOutOfRangeAspectRatioButKeepsItem() {
        val spec = grid(
            """
            [
              {"url": "https://cdn.example.com/too-tall.jpg", "aspect_ratio": 0.05},
              {"url": "https://cdn.example.com/too-wide.jpg", "aspect_ratio": 20}
            ]
            """.trimIndent(),
        )

        assertEquals("越界宽高比不应导致条目被丢弃", 2, spec.items.size)
        assertNull("aspect_ratio 低于 0.1 时应置空", spec.items[0].aspectRatio)
        assertNull("aspect_ratio 高于 10 时应置空", spec.items[1].aspectRatio)
    }

    @Test
    fun imageGridItemAcceptsAspectRatioGivenAsNumericString() {
        val item = grid("""[{"url": "https://cdn.example.com/s.jpg", "aspect_ratio": "1.25"}]""").items.single()

        assertEquals("字符串数字应被 toFloatOrNull 解析", 1.25, requireNotNull(item.aspectRatio).toDouble(), 1e-6)
    }

    // ── parseImageGrid：截断与空结果 ────────────────────────────────────────

    @Test
    fun imageGridTruncatesMoreThanEightItems() {
        val body = (1..10).joinToString(prefix = "[", postfix = "]") {
            """{"url": "https://cdn.example.com/$it.jpg"}"""
        }

        val spec = grid(body)

        assertEquals("条目数应截断到 8", 8, spec.items.size)
        assertEquals("截断应保留首项", "https://cdn.example.com/1.jpg", spec.items.first().url)
        assertEquals("截断应保留第 8 项", "https://cdn.example.com/8.jpg", spec.items.last().url)
    }

    @Test
    fun imageGridTruncationHappensAfterFilteringInvalidItems() {
        val valid = (1..8).joinToString(",") { """{"url": "https://cdn.example.com/v$it.jpg"}""" }
        val body = """[$valid, {"caption": "无 url"}, {"caption": "也无 url"}]"""

        val spec = grid(body)

        assertEquals("截断发生在过滤之后，非法项不占用 8 项预算", 8, spec.items.size)
        assertEquals("尾部非法项不应顶掉合法项", "https://cdn.example.com/v8.jpg", spec.items.last().url)
    }

    @Test
    fun imageGridReturnsNullForEmptyArray() {
        assertNull("空数组应返回 null", RichBlockParser.parseImageGrid("[]"))
    }

    @Test
    fun imageGridReturnsNullForEmptyArrayField() {
        assertNull("空 items 字段应返回 null", RichBlockParser.parseImageGrid("""{"items": []}"""))
    }

    @Test
    fun imageGridDoesNotFallBackWhenItemsFieldIsEmpty() {
        // 记录当前行为：items 存在但为空数组时直接短路返回 null，不会回退到 images/photos。
        assertNull(
            "items 为空数组时不会回退到 images，整体返回 null",
            RichBlockParser.parseImageGrid(
                """{"items": [], "images": ["https://cdn.example.com/a.jpg"]}""",
            ),
        )
    }

    @Test
    fun imageGridReturnsNullForInvalidJson() {
        val invalidBodies = listOf(
            """{"items": [}""",
            """[{"url": }]""",
            "不是 JSON",
            "",
        )

        for (body in invalidBodies) {
            assertNull("非法 JSON（$body）应返回 null", RichBlockParser.parseImageGrid(body))
        }
    }

    @Test
    fun imageGridReturnsNullWhenNoItemHasUsableUrl() {
        val body = """
            [
              {"caption": "只有说明"},
              {"title": "只有标题"},
              {"url": ""},
              {"url": "   "},
              null,
              "ftp://cdn.example.com/a.jpg",
              "images/relative.jpg"
            ]
        """.trimIndent()

        assertNull(
            "全部条目都没有可用 URL（缺键/空串/空白/null/非白名单协议/相对路径）时应返回 null",
            RichBlockParser.parseImageGrid(body),
        )
    }

    @Test
    fun imageGridKeepsItemsThatStillHaveOneUsableUrl() {
        val body = """
            [
              {"caption": "没有 url"},
              {"url": "ftp://cdn.example.com/bad.jpg"},
              {"url": "https://cdn.example.com/good.jpg"}
            ]
        """.trimIndent()

        val spec = grid(body)

        assertEquals("非法条目应被逐个丢弃", 1, spec.items.size)
        assertEquals("保留的应是唯一合法 URL", "https://cdn.example.com/good.jpg", spec.items.single().url)
    }

    // ── layout 映射 ─────────────────────────────────────────────────────────

    @Test
    fun layoutMapsStackLikeValuesToStack() {
        for (value in listOf("stack", "carousel", "card", "deck")) {
            val spec = grid("""{"layout": "$value", "items": ["https://cdn.example.com/a.jpg"]}""")
            assertEquals("layout=$value 应映射为 Stack", ImageGalleryLayout.Stack, spec.layout)
        }
    }

    @Test
    fun layoutMapsGridToGrid() {
        val spec = grid("""{"layout": "grid", "items": ["https://cdn.example.com/a.jpg"]}""")

        assertEquals("layout=grid 应映射为 Grid", ImageGalleryLayout.Grid, spec.layout)
    }

    @Test
    fun layoutDefaultsToAutoWhenMissingOrUnknown() {
        val missing = grid("""{"items": ["https://cdn.example.com/a.jpg"]}""")
        assertEquals("缺少 layout 时应回退 Auto", ImageGalleryLayout.Auto, missing.layout)

        val unknown = grid("""{"layout": "masonry", "items": ["https://cdn.example.com/a.jpg"]}""")
        assertEquals("未知 layout 值应回退 Auto", ImageGalleryLayout.Auto, unknown.layout)
    }

    @Test
    fun layoutIgnoresCaseAndAcceptsStyleAndModeAliases() {
        val upper = grid("""{"layout": "  CAROUSEL  ", "items": ["https://cdn.example.com/a.jpg"]}""")
        assertEquals("layout 值应大小写无关并去空白", ImageGalleryLayout.Stack, upper.layout)

        val style = grid("""{"style": "deck", "items": ["https://cdn.example.com/a.jpg"]}""")
        assertEquals("style 应作为 layout 别名", ImageGalleryLayout.Stack, style.layout)

        val mode = grid("""{"mode": "grid", "items": ["https://cdn.example.com/a.jpg"]}""")
        assertEquals("mode 应作为 layout 别名", ImageGalleryLayout.Grid, mode.layout)
    }

    @Test
    fun layoutFallsBackToAutoForRootArray() {
        val spec = grid("""["https://cdn.example.com/a.jpg", "https://cdn.example.com/b.jpg"]""")

        assertEquals("数组根没有 layout 可读，应回退 Auto", ImageGalleryLayout.Auto, spec.layout)
    }

    // ── 头部文案映射 ────────────────────────────────────────────────────────

    @Test
    fun imageGridReadsTitleSubtitleAndBadgeAliases() {
        val spec = grid(
            """
            {
              "heading": "今日精选",
              "query": "橘猫",
              "tagLabel": "AI 生成",
              "items": ["https://cdn.example.com/a.jpg"]
            }
            """.trimIndent(),
        )

        assertEquals("heading 应作为 title 别名", "今日精选", spec.title)
        assertEquals("query 应作为 subtitle 别名", "橘猫", spec.subtitle)
        assertEquals("tagLabel 应作为 badge 别名", "AI 生成", spec.badge)
    }

    @Test
    fun imageGridHeaderFieldsDefaultToEmptyStrings() {
        val spec = grid("""["https://cdn.example.com/a.jpg"]""")

        assertEquals("缺省标题应为空串", "", spec.title)
        assertEquals("缺省副标题应为空串", "", spec.subtitle)
        assertEquals("缺省徽标应为空串", "", spec.badge)
    }

    // ── parseVideoCard ─────────────────────────────────────────────────────

    @Test
    fun videoCardParsesObjectWithUrlAndTitle() {
        val spec = video("""{"url": "https://cdn.example.com/clip.mp4", "title": "预告片"}""")

        assertEquals("url 应被读取", "https://cdn.example.com/clip.mp4", spec.url)
        assertEquals("title 应被读取", "预告片", spec.title)
        assertEquals("未给 subtitle 时应为空串", "", spec.subtitle)
        assertNull("未给 posterUrl 时应为 null", spec.posterUrl)
        assertNull("未给 durationSeconds 时应为 null", spec.durationSeconds)
        assertNull("未给 aspectRatio 时应为 null", spec.aspectRatio)
    }

    @Test
    fun videoCardParsesObjectWithAllOptionalFields() {
        val spec = video(
            """
            {
              "url": "https://cdn.example.com/clip.m3u8",
              "name": "标题别名",
              "description": "副标题别名",
              "poster": "https://cdn.example.com/poster.jpg",
              "duration": 90,
              "aspect_ratio": 1.7778,
              "referer": "https://site.example.com/watch",
              "source_url": "https://site.example.com/watch"
            }
            """.trimIndent(),
        )

        assertEquals("url 应被读取", "https://cdn.example.com/clip.m3u8", spec.url)
        assertEquals("name 应作为 title 别名", "标题别名", spec.title)
        assertEquals("description 应作为 subtitle 别名", "副标题别名", spec.subtitle)
        assertEquals("poster 应作为 posterUrl 别名", "https://cdn.example.com/poster.jpg", spec.posterUrl)
        assertEquals("duration 应解析为秒", 90, spec.durationSeconds)
        assertEquals(
            "aspect_ratio 应解析为浮点",
            1.7778,
            requireNotNull(spec.aspectRatio).toDouble(),
            1e-4,
        )
        assertEquals("referer 应原样保留", "https://site.example.com/watch", spec.referer)
        assertEquals("source_url 应作为 sourceUrl 别名", "https://site.example.com/watch", spec.sourceUrl)
    }

    @Test
    fun videoCardDropsOutOfRangeDurationAndAspectRatio() {
        val spec = video(
            """
            {"url": "https://cdn.example.com/clip.mp4", "duration": 0, "aspect_ratio": 5.0}
            """.trimIndent(),
        )

        assertNull("duration 为 0 时应置空", spec.durationSeconds)
        assertNull("aspect_ratio 超出 0.4..3.0 时应置空", spec.aspectRatio)
    }

    @Test
    fun videoCardRejectsNonWhitelistedPosterAndSourceSchemes() {
        val spec = video(
            """
            {
              "url": "https://cdn.example.com/clip.mp4",
              "poster": "javascript:alert(1)",
              "source_url": "javascript:alert(1)"
            }
            """.trimIndent(),
        )

        assertNull("poster 非 http/https 应被丢弃", spec.posterUrl)
        assertNull("source_url 非白名单协议应被丢弃", spec.sourceUrl)
    }

    @Test
    fun videoCardAcceptsSingleLineUrl() {
        val spec = video("  https://cdn.example.com/standalone.mp4  ")

        assertEquals("单行 URL 应去空白后保留", "https://cdn.example.com/standalone.mp4", spec.url)
        assertEquals("单行 URL 没有标题", "", spec.title)
        assertNull("单行 URL 没有时长", spec.durationSeconds)
    }

    @Test
    fun videoCardAcceptsLocalAbsolutePathAsSingleLineSource() {
        val spec = video("/storage/emulated/0/Movies/local.mp4")

        assertEquals("本地绝对路径应原样保留", "/storage/emulated/0/Movies/local.mp4", spec.url)
    }

    @Test
    fun videoCardAcceptsFileAndContentSchemes() {
        assertEquals(
            "file:// 单行来源应被接受",
            "file:///data/user/0/io.github.mangi.eta/files/a.mp4",
            video("file:///data/user/0/io.github.mangi.eta/files/a.mp4").url,
        )
        assertEquals(
            "content:// 单行来源应被接受",
            "content://media/external/video/media/7",
            video("content://media/external/video/media/7").url,
        )
    }

    @Test
    fun videoCardReturnsNullForUnusableInput() {
        val bodies = listOf(
            """{"url": }""",
            """{"url": ""}""",
            """{"url": "ftp://cdn.example.com/clip.mp4"}""",
            """{"title": "没有 url"}""",
            """["https://cdn.example.com/clip.mp4"]""",
            "纯文本不是 URL",
            "",
        )

        for (body in bodies) {
            assertNull("不可用的输入（$body）应返回 null", RichBlockParser.parseVideoCard(body))
        }
    }

    @Test
    fun videoCardDoesNotUnwrapQuotedStringLiteralUrl() {
        // 记录当前行为：JSON 字符串字面量整体不会被解包成裸 URL，
        // scheme 判定拿到的是 `"https`，因此被拒绝。
        assertNull(
            "带引号的字符串字面量 URL 当前不被接受",
            RichBlockParser.parseVideoCard("\"https://cdn.example.com/clip.mp4\""),
        )
    }

    // ── normalizeLanguage / isRichJsonFence / placeholderLabelFor ───────────

    @Test
    fun normalizeLanguageTrimsAndLowercases() {
        assertEquals("null 语言应归一化为空串", "", RichBlockParser.normalizeLanguage(null))
        assertEquals("空白语言应归一化为空串", "", RichBlockParser.normalizeLanguage("   "))
        assertEquals(
            "大小写与前后空白应被归一化",
            "eta-gallery",
            RichBlockParser.normalizeLanguage("  ETA-Gallery  "),
        )
        assertEquals(
            "下划线语言标记应原样保留（不做下划线/连字符互换）",
            "eta_gallery",
            RichBlockParser.normalizeLanguage("ETA_GALLERY"),
        )
    }

    @Test
    fun isRichJsonFenceAcceptsRichLanguages() {
        val accepted = listOf(
            "eta-gallery",
            "eta-images",
            "eta-video",
            "video",
            "  ETA-GALLERY  ",
            "Video",
            "ETA-VIDEO",
        )

        for (language in accepted) {
            assertTrue(
                "语言标记 $language 应被识别为富媒体 fence",
                RichBlockParser.isRichJsonFence(language),
            )
        }
    }

    @Test
    fun isRichJsonFenceRejectsOtherLanguages() {
        val rejected = listOf(
            null,
            "",
            "   ",
            "json",
            "gallery",
            "images",
            "eta_gallery",
            "eta-image",
            "eta-videos",
            "markdown",
        )

        for (language in rejected) {
            assertFalse(
                "语言标记 $language 不应被识别为富媒体 fence",
                RichBlockParser.isRichJsonFence(language),
            )
        }
    }

    @Test
    fun placeholderLabelMatchesRichLanguageKind() {
        assertEquals("eta-gallery 应显示 Gallery", "Gallery", RichBlockParser.placeholderLabelFor("ETA-GALLERY"))
        assertEquals("eta-images 应显示 Gallery", "Gallery", RichBlockParser.placeholderLabelFor("eta-images"))
        assertEquals("eta-video 应显示 Video", "Video", RichBlockParser.placeholderLabelFor("eta-video"))
        assertEquals("video 应显示 Video", "Video", RichBlockParser.placeholderLabelFor(" Video "))
        assertEquals(
            "非富媒体语言应显示兜底标签",
            "RichBlock",
            RichBlockParser.placeholderLabelFor("json"),
        )
        assertEquals("null 语言应显示兜底标签", "RichBlock", RichBlockParser.placeholderLabelFor(null))
    }

    // ── isDirectPlayableVideoSource ────────────────────────────────────────

    @Test
    fun directPlayableVideoSourceAcceptsVideoExtensions() {
        val accepted = listOf(
            "https://cdn.example.com/a.mp4",
            "https://cdn.example.com/a.m3u8",
            "https://cdn.example.com/a.webm",
            "https://cdn.example.com/a.MP4",
            "https://cdn.example.com/a.m4v",
            "https://cdn.example.com/a.mkv",
            "https://cdn.example.com/a.mov",
            "https://cdn.example.com/a.3gp",
            "https://cdn.example.com/a.mpd",
        )

        for (url in accepted) {
            assertTrue("$url 应判定为可直接播放", RichBlockParser.isDirectPlayableVideoSource(url))
        }
    }

    @Test
    fun directPlayableVideoSourceRejectsNonVideoExtensions() {
        val rejected = listOf(
            "https://cdn.example.com/page.html",
            "https://cdn.example.com/cover.jpg",
            "https://cdn.example.com/clip.mp4.html",
            "https://cdn.example.com/clip.mp4x",
            "https://cdn.example.com/clip",
            "",
        )

        for (url in rejected) {
            assertFalse("$url 不应判定为可直接播放", RichBlockParser.isDirectPlayableVideoSource(url))
        }
    }

    @Test
    fun directPlayableVideoSourceIgnoresQueryAndFragment() {
        assertTrue(
            "带 query 的 mp4 仍应可直接播放",
            RichBlockParser.isDirectPlayableVideoSource("https://cdn.example.com/a.mp4?token=1&t=2"),
        )
        assertTrue(
            "带 fragment 的 m3u8 仍应可直接播放",
            RichBlockParser.isDirectPlayableVideoSource("https://cdn.example.com/a.m3u8#t=10"),
        )
        assertTrue(
            "query 在判定前被剥离，路径结尾的 .mp4 仍应命中",
            RichBlockParser.isDirectPlayableVideoSource("https://cdn.example.com/a.mp4?next=/x.html"),
        )
        assertFalse(
            "路径是 watch、扩展名只出现在 query 里时不应误判",
            RichBlockParser.isDirectPlayableVideoSource("https://cdn.example.com/watch?file=a.mp4"),
        )
    }

    // ── safeImageUrl 判定（经 parseImageGrid 间接验证） ─────────────────────

    @Test
    fun safeImageUrlAcceptsDataUri() {
        val spec = grid("""["data:image/png;base64,iVBORw0KGgo=", "DATA:image/svg+xml;utf8,<svg/>"]""")

        assertEquals("两种大小写的 data: 都应保留", 2, spec.items.size)
        assertEquals("data: URI 应原样保留", "data:image/png;base64,iVBORw0KGgo=", spec.items[0].url)
        assertTrue("data: 前缀应大小写无关", spec.items[1].url.startsWith("DATA:"))
    }

    @Test
    fun safeImageUrlAcceptsLocalPathFileAndContentSchemes() {
        val spec = grid(
            """
            [
              "/storage/emulated/0/Pictures/a.jpg",
              "file:///data/user/0/io.github.mangi.eta/files/b.png",
              "content://media/external/images/media/42"
            ]
            """.trimIndent(),
        )

        assertEquals("三条本地来源都应保留", 3, spec.items.size)
        assertEquals("以 / 开头的路径应原样保留", "/storage/emulated/0/Pictures/a.jpg", spec.items[0].url)
        assertTrue("file:// 应原样保留", spec.items[1].url.startsWith("file://"))
        assertTrue("content:// 应原样保留", spec.items[2].url.startsWith("content://"))
    }

    @Test
    fun safeImageUrlAcceptsHttpAndHttps() {
        val spec = grid("""["http://cdn.example.com/a.jpg", "https://cdn.example.com/b.jpg"]""")

        assertEquals("两条远程 URL 都应保留", 2, spec.items.size)
        assertEquals("http 应原样保留", "http://cdn.example.com/a.jpg", spec.items[0].url)
        assertEquals("https 应原样保留", "https://cdn.example.com/b.jpg", spec.items[1].url)
    }

    @Test
    fun safeImageUrlRejectsRelativePathAndUnknownSchemes() {
        val body = """
            [
              "images/relative.jpg",
              "./relative.jpg",
              "ftp://cdn.example.com/a.jpg",
              "javascript:alert(1)",
              "vbscript:msgbox(1)",
              "C:/Users/Public/a.jpg"
            ]
        """.trimIndent()

        assertNull(
            "相对路径、未知协议与 Windows 盘符路径都不应被接受",
            RichBlockParser.parseImageGrid(body),
        )
    }

    @Test
    fun safeImageUrlAcceptsProtocolRelativeUrlAndTrimsWhitespace() {
        val spec = grid("""["  //cdn.example.com/a.jpg  "]""")

        assertEquals("首尾空白应被去掉", "//cdn.example.com/a.jpg", spec.items.single().url)
    }

    @Test
    fun safeImageUrlCurrentlyAcceptsMailtoBecauseSchemeWhitelistIsShared() {
        // 记录当前行为：safeImageUrl 复用 safeLinkUrl 的白名单（http/https/mailto），
        // 因此 mailto: 会被当作图片 URL 通过校验。
        val spec = grid("""["mailto:someone@example.com"]""")

        assertEquals(
            "mailto: 原样保留（说明图片校验复用了链接白名单）",
            "mailto:someone@example.com",
            spec.items.single().url,
        )
    }

    @Test
    fun imageItemRefererIsNotSchemeChecked() {
        // 记录当前行为：referer 走 stringProp 原样透传，没有做协议白名单校验。
        val item = grid(
            """[{"url": "https://cdn.example.com/a.jpg", "referer": "javascript:alert(1)"}]""",
        ).items.single()

        assertEquals("referer 未经校验即原样保留", "javascript:alert(1)", item.referer)
    }

    @Test
    fun videoCardRefererIsNotSchemeChecked() {
        // 与图片条目一致：视频卡片的 referer 同样原样透传。
        val spec = video(
            """{"url": "https://cdn.example.com/a.mp4", "referer": "javascript:alert(1)"}""",
        )

        assertEquals("视频卡片 referer 未经校验即原样保留", "javascript:alert(1)", spec.referer)
    }
}
