package top.wkbin.zaomeng.data.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SillyTavernRegexTest {
    @Test
    fun `parses and serializes native regex scripts while preserving properties`() {
        val raw = Json.parseToJsonElement(
            """{
                "regex_scripts":[
                    {
                        "id":"s1",
                        "scriptName":"清除思考标签",
                        "findRegex":"/<think>[\\s\\S]*?<\\/think>/gi",
                        "replaceString":"",
                        "trimStrings":["<think>","</think>"],
                        "placement":[2,6],
                        "disabled":false,
                        "markdownOnly":true,
                        "promptOnly":false,
                        "runOnEdit":true,
                        "substituteRegex":0,
                        "minDepth":0,
                        "maxDepth":5
                    }
                ]
            }""",
        ).jsonObject
        val parsed = parseSillyTavernRegexScripts(raw)
        assertEquals(1, parsed.size)
        val script = parsed.single()
        assertEquals("s1", script.id)
        assertEquals("清除思考标签", script.scriptName)
        assertEquals(listOf(2, 6), script.placement)
        assertTrue(script.markdownOnly)
        assertFalse(script.promptOnly)
        assertTrue(script.runOnEdit)
        assertEquals(0, script.minDepth)
        assertEquals(5, script.maxDepth)

        val roundTripped = parseSillyTavernRegexScripts(
            kotlinx.serialization.json.JsonObject(mapOf("regex_scripts" to serializeSillyTavernRegexScripts(parsed))),
        )
        assertEquals(parsed, roundTripped)
    }

    @Test
    fun `applies mode depth edit substituteRegex capture groups trimStrings and macros`() {
        val context = SillyTavernMacroContext(
            character = "林晚.Jr",
            user = "旅人(夜)",
        )
        val scripts = listOf(
            SillyTavernRegexScriptDto(
                id = "perm",
                scriptName = "去状态",
                findRegex = """/\[state:(?<tag>[^\]]+)\]/g""",
                replaceString = "(${'$'}<tag>)",
                trimStrings = listOf(" ", "TEMP_"),
                placement = listOf(SillyTavernRegexPlacement.AI_OUTPUT),
            ),
            SillyTavernRegexScriptDto(
                id = "escaped",
                scriptName = "转义替换角色名",
                findRegex = """/{{char}}/g""",
                replaceString = "{{user}}",
                placement = listOf(SillyTavernRegexPlacement.USER_INPUT),
                promptOnly = true,
                substituteRegex = SillyTavernRegexSubstitute.ESCAPED,
                minDepth = 0,
                maxDepth = 1,
            ),
            SillyTavernRegexScriptDto(
                id = "md",
                scriptName = "仅界面高亮",
                findRegex = """/\*(.+?)\*/""",
                replaceString = "「${'$'}1」",
                placement = listOf(SillyTavernRegexPlacement.AI_OUTPUT),
                markdownOnly = true,
                runOnEdit = false,
            ),
        )

        // Permanent script runs only when neither isMarkdown nor isPrompt
        assertEquals(
            "抬头(ALERT)后 *微笑* 与 *点头*",
            applySillyTavernRegexScripts(
                "抬头[state:TEMP_ ALERT]后 *微笑* 与 *点头*",
                scripts,
                SillyTavernRegexPlacement.AI_OUTPUT,
                context,
            ),
        )
        // Markdown-only non-global regex replaces only first match on display
        assertEquals(
            "「微笑」 与 *点头*",
            applySillyTavernRegexScripts(
                "*微笑* 与 *点头*",
                scripts,
                SillyTavernRegexPlacement.AI_OUTPUT,
                context,
                isMarkdown = true,
            ),
        )
        // runOnEdit=false skips when isEdit=true
        assertEquals(
            "*微笑*",
            applySillyTavernRegexScripts(
                "*微笑*",
                scripts,
                SillyTavernRegexPlacement.AI_OUTPUT,
                context,
                isMarkdown = true,
                isEdit = true,
            ),
        )
        // ESCAPED substituteRegex matches literal '.' in 林晚.Jr instead of wildcard
        assertEquals(
            "对旅人(夜)与林晚xJr说话",
            applySillyTavernRegexScripts(
                "对林晚.Jr与林晚xJr说话",
                scripts,
                SillyTavernRegexPlacement.USER_INPUT,
                context,
                isPrompt = true,
                depth = 1,
            ),
        )
        // Outside maxDepth -> skipped
        assertEquals(
            "对林晚.Jr说话",
            applySillyTavernRegexScripts(
                "对林晚.Jr说话",
                scripts,
                SillyTavernRegexPlacement.USER_INPUT,
                context,
                isPrompt = true,
                depth = 2,
            ),
        )
    }

    @Test
    fun `handles unescaped slashes in character classes and dollar replacement tokens`() {
        val context = SillyTavernMacroContext(character = "林晚", user = "旅人")
        val scripts = listOf(
            SillyTavernRegexScriptDto(
                id = "slash-class",
                findRegex = "/a[+-/*]b/gi",
                replaceString = "[${'$'}&|${'$'}${'$'}1]",
                placement = listOf(SillyTavernRegexPlacement.AI_OUTPUT),
            ),
        )
        assertTrue(isValidSillyTavernRegexPattern("/a[+-/*]b/gi"))
        assertEquals(
            "算式 [a/b|\$1] 与 [A+B|\$1]",
            applySillyTavernRegexScripts(
                "算式 a/b 与 A+B",
                scripts,
                SillyTavernRegexPlacement.AI_OUTPUT,
                context,
            ),
        )
    }
}
