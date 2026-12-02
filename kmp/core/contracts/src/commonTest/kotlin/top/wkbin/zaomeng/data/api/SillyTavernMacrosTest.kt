package top.wkbin.zaomeng.data.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class SillyTavernMacrosTest {
    @OptIn(ExperimentalTime::class)
    @Test
    fun `expands legacy tags comments formatting env history date dice and choice macros`() {
        val context = SillyTavernMacroContext(
            character = "林晚",
            user = "旅人",
            persona = "背着雨伞的过客",
            description = "{{char}}经营着客栈。",
            personality = "外冷内热",
            scenario = "雨夜客栈",
            charVersion = "2.1",
            creatorNotes = "作者附注",
            charDepthPrompt = "注意语气",
            group = "林晚, 沈照",
            groupNotMuted = "林晚",
            notChar = "沈照, 旅人",
            lastMessage = "雨下大了。",
            lastUserMessage = "有空房吗？",
            lastCharMessage = "雨下大了。",
            randomSeed = "turn-42",
            pickSeed = "run-1\u0000session-1",
            now = Instant.parse("2026-12-01T15:05:00Z"),
            timeZone = TimeZone.UTC,
        )

        val template = """
            {{// author note hidden }}<BOT>对<USER>点头（<GROUP>）。
            第一行
            {{trim}}
            第二行{{newline}}第三行{{noop}}
            {{description}}｜{{personality}}｜{{scenario}}｜{{persona}}｜{{char_version}}｜{{creatorNotes}}｜{{charDepthPrompt}}
            {{group}}｜{{groupNotMuted}}｜{{notChar}}
            {{lastMessage}}｜{{lastUserMessage}}｜{{lastCharMessage}}
            {{isodate}} {{isotime}} {{date}} {{time}} {{weekday}}
            {{reverse:灯青}}｜{{random:甲, 乙\,丙}}｜{{pick::A::B::C}}｜{{roll 2d6+3}}｜{{roll:0d6}}
            {{original}}｜{{outlet::秘闻}}
        """.trimIndent()

        val expanded = expandSillyTavernMacros(template, context)
        val again = expandSillyTavernMacros(template, context)
        assertEquals(expanded, again)

        assertTrue("author note hidden" !in expanded)
        assertTrue("林晚对旅人点头（林晚, 沈照）。" in expanded)
        assertTrue("第一行第二行\n第三行" in expanded)
        assertTrue("林晚经营着客栈。｜外冷内热｜雨夜客栈｜背着雨伞的过客｜2.1｜作者附注｜注意语气" in expanded)
        assertTrue("林晚, 沈照｜林晚｜沈照, 旅人" in expanded)
        assertTrue("雨下大了。｜有空房吗？｜雨下大了。" in expanded)
        assertTrue("2026-12-01 15:05 December 1, 2026 3:05 PM Tuesday" in expanded)
        assertTrue("青灯｜" in expanded)
        assertTrue(expanded.contains("｜甲｜") || expanded.contains("｜乙,丙｜"))
        assertTrue("{{original}}｜{{outlet::秘闻}}" in expanded)

        val diceLine = expanded.lineSequence().first { it.startsWith("青灯｜") }
        val diceValue = diceLine.split("｜")[3].toInt()
        assertTrue(diceValue in 5..15)
    }

    @Test
    fun `pick macro stays stable per seed and position`() {
        val template = "{{pick::红::蓝::绿}} / {{pick::红::蓝::绿}}"
        val a1 = expandSillyTavernMacros(template, SillyTavernMacroContext(pickSeed = "seed-a"))
        val a2 = expandSillyTavernMacros(template, SillyTavernMacroContext(pickSeed = "seed-a"))
        assertEquals(a1, a2)
    }
}
