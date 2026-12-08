package io.github.mangi.eta.agent.prompt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** 提示词变量替换：只替换已知变量，未知占位符与普通文本原样保留。 */
class PromptVariablesTest {
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    /** 2026-12-08 21:07 于 Asia/Shanghai。 */
    private val now: Long = Instant.parse("2026-12-08T13:07:00Z").toEpochMilli()

    @Test
    fun expandsEveryKnownVariable() {
        val template = "模型 {{model}}，日期 {{date}}，时间 {{time}}，完整 {{datetime}}"
        assertEquals(
            "模型 eta-pro，日期 2026-12-08，时间 21:07，完整 2026-12-08 21:07",
            PromptVariables.expand(template, "eta-pro", now, zone),
        )
    }

    @Test
    fun datetimeIsNotEatenByDateToken() {
        assertEquals("2026-12-08 21:07", PromptVariables.expand("{{datetime}}", "m", now, zone))
    }

    @Test
    fun unknownPlaceholdersAndPlainTextStayUntouched() {
        val template = "保留 {{unknown}} 与 {{ 和普通文本"
        assertEquals(template, PromptVariables.expand(template, "m", now, zone))
        assertEquals("没有变量", PromptVariables.expand("没有变量", "m", now, zone))
        assertEquals("", PromptVariables.expand("", "m", now, zone))
    }

    @Test
    fun repeatedVariablesAllExpand() {
        assertEquals(
            "m/m/m",
            PromptVariables.expand("{{model}}/{{model}}/{{model}}", "m", now, zone),
        )
    }

    @Test
    fun applyExpandsUserFieldsAndKeepsVersionState() {
        val original = PromptCustomization(
            enabled = true,
            mode = PromptCustomizationMode.REPLACE,
            baseSystemPrompt = "现在是 {{date}} {{time}}",
            personaName = "{{model}}",
            personaStyle = "语气跟随 {{model}}",
            appendInstructions = "提醒用户今天是 {{date}}",
            version = 7,
            updatedAt = 1234L,
        )
        val revision = original.revision

        val expanded = PromptVariables.apply(original, "eta-pro", now, zone)

        assertEquals("现在是 2026-12-08 21:07", expanded.baseSystemPrompt)
        assertEquals("eta-pro", expanded.personaName)
        assertEquals("语气跟随 eta-pro", expanded.personaStyle)
        assertEquals("提醒用户今天是 2026-12-08", expanded.appendInstructions)
        assertEquals(7, expanded.version)
        assertEquals(1234L, expanded.updatedAt)
        assertNotEquals(revision, expanded.revision)
        assertEquals("现在是 {{date}} {{time}}", original.baseSystemPrompt)
        assertEquals(revision, original.revision)
    }

    @Test
    fun applyWithoutContentReturnsSameInstance() {
        val empty = PromptCustomization(enabled = true)
        assertSame(empty, PromptVariables.apply(empty, "m", now, zone))
    }

    @Test
    fun variablesChangeTheAssembledTextOnlyWhenUsed() {
        val stable = PromptCustomization(enabled = true, baseSystemPrompt = "固定身份")
        val volatile = PromptCustomization(enabled = true, baseSystemPrompt = "当前时间 {{time}}")
        assertEquals(
            PromptVariables.apply(stable, "m", now, zone).baseSystemPrompt,
            PromptVariables.apply(stable, "m", now + 60_000L, zone).baseSystemPrompt,
        )
        assertNotEquals(
            PromptVariables.apply(volatile, "m", now, zone).baseSystemPrompt,
            PromptVariables.apply(volatile, "m", now + 60_000L, zone).baseSystemPrompt,
        )
    }
}
