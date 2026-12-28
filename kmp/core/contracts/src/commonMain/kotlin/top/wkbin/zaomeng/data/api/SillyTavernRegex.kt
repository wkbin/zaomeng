package top.wkbin.zaomeng.data.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

object SillyTavernRegexPlacement {
    const val MD_DISPLAY = 0
    const val USER_INPUT = 1
    const val AI_OUTPUT = 2
    const val SLASH_COMMAND = 3
    const val WORLD_INFO = 5
    const val REASONING = 6
}

object SillyTavernRegexSubstitute {
    const val NONE = 0
    const val RAW = 1
    const val ESCAPED = 2
}

@Serializable
data class SillyTavernRegexScriptDto(
    val id: String = "",
    @SerialName("script_name") val scriptName: String = "",
    @SerialName("find_regex") val findRegex: String = "",
    @SerialName("replace_string") val replaceString: String = "",
    @SerialName("trim_strings") val trimStrings: List<String> = emptyList(),
    val placement: List<Int> = emptyList(),
    val disabled: Boolean = false,
    @SerialName("markdown_only") val markdownOnly: Boolean = false,
    @SerialName("prompt_only") val promptOnly: Boolean = false,
    @SerialName("run_on_edit") val runOnEdit: Boolean = false,
    @SerialName("substitute_regex") val substituteRegex: Int = SillyTavernRegexSubstitute.NONE,
    @SerialName("min_depth") val minDepth: Int? = null,
    @SerialName("max_depth") val maxDepth: Int? = null,
)

const val MAX_REGEX_SCRIPTS_PER_CARD = 64
const val MAX_REGEX_SCRIPT_NAME_LENGTH = 120
const val MAX_REGEX_FIND_LENGTH = 4_000
const val MAX_REGEX_REPLACE_LENGTH = 8_000
const val MAX_REGEX_TRIM_STRINGS = 32
const val MAX_REGEX_TRIM_STRING_LENGTH = 500
/** 单次执行外部角色卡正则脚本的文本长度安全上限（防止超长输入触发病态回溯卡死线程）。 */
const val MAX_REGEX_INPUT_LENGTH = 64_000

private val validFlagChars = setOf('g', 'm', 'i', 'x', 'X', 's', 'u', 'U', 'A', 'J')
private val matchPlaceholderRegex = Regex("""\{\{match\}\}""", RegexOption.IGNORE_CASE)
private val groupRefRegex = Regex("""\$\$|\$&|\$(\d+)|\$<([^>]+)>""")

private data class CompiledSillyTavernRegex(
    val regex: Regex,
    val global: Boolean,
)

/** Parses SillyTavern `data.extensions.regex_scripts` (supporting both camelCase and snake_case keys). */
fun parseSillyTavernRegexScripts(extensions: JsonObject?): List<SillyTavernRegexScriptDto> {
    val rawArray = (extensions?.get("regex_scripts") ?: extensions?.get("regexScripts")) as? JsonArray
        ?: return emptyList()
    return rawArray.asSequence()
        .mapNotNull { it as? JsonObject }
        .take(MAX_REGEX_SCRIPTS_PER_CARD)
        .map { item ->
            fun text(camel: String, snake: String): String =
                ((item[camel] ?: item[snake]) as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()

            fun flag(camel: String, snake: String): Boolean =
                ((item[camel] ?: item[snake]) as? JsonPrimitive)?.booleanOrNull == true

            fun depth(camel: String, snake: String): Int? =
                ((item[camel] ?: item[snake])?.takeUnless { it == JsonNull } as? JsonPrimitive)?.intOrNull

            val placements = ((item["placement"] as? JsonArray) ?: JsonArray(emptyList()))
                .mapNotNull { (it as? JsonPrimitive)?.intOrNull }
                .distinct()
            val trims = (((item["trimStrings"] ?: item["trim_strings"]) as? JsonArray) ?: JsonArray(emptyList()))
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                .take(MAX_REGEX_TRIM_STRINGS)
            val substituteRaw = (item["substituteRegex"] ?: item["substitute_regex"]) as? JsonPrimitive
            val substitute = substituteRaw?.intOrNull ?: substituteRaw?.booleanOrNull?.let { if (it) 1 else 0 } ?: 0
            SillyTavernRegexScriptDto(
                id = (item["id"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                scriptName = text("scriptName", "script_name"),
                findRegex = text("findRegex", "find_regex"),
                replaceString = text("replaceString", "replace_string"),
                trimStrings = trims,
                placement = placements,
                disabled = (item["disabled"] as? JsonPrimitive)?.booleanOrNull == true,
                markdownOnly = flag("markdownOnly", "markdown_only"),
                promptOnly = flag("promptOnly", "prompt_only"),
                runOnEdit = flag("runOnEdit", "run_on_edit"),
                substituteRegex = substitute.coerceIn(0, 2),
                minDepth = depth("minDepth", "min_depth"),
                maxDepth = depth("maxDepth", "max_depth"),
            )
        }
        .toList()
}

/** Serializes scripts into SillyTavern's native `data.extensions.regex_scripts` JSON array schema. */
fun serializeSillyTavernRegexScripts(scripts: List<SillyTavernRegexScriptDto>): JsonArray = JsonArray(
    scripts.map { script ->
        JsonObject(buildMap {
            put("id", JsonPrimitive(script.id))
            put("scriptName", JsonPrimitive(script.scriptName))
            put("findRegex", JsonPrimitive(script.findRegex))
            put("replaceString", JsonPrimitive(script.replaceString))
            put("trimStrings", JsonArray(script.trimStrings.map(::JsonPrimitive)))
            put("placement", JsonArray(script.placement.distinct().map(::JsonPrimitive)))
            put("disabled", JsonPrimitive(script.disabled))
            put("markdownOnly", JsonPrimitive(script.markdownOnly))
            put("promptOnly", JsonPrimitive(script.promptOnly))
            put("runOnEdit", JsonPrimitive(script.runOnEdit))
            put("substituteRegex", JsonPrimitive(script.substituteRegex))
            put("minDepth", script.minDepth?.let(::JsonPrimitive) ?: JsonNull)
            put("maxDepth", script.maxDepth?.let(::JsonPrimitive) ?: JsonNull)
        })
    },
)

/** Escapes regex metacharacters in macro values when `substituteRegex == ESCAPED`. */
fun sanitizeRegexMacroValue(value: String): String {
    if (value.isEmpty()) return value
    return buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u000b' -> append("\\v")
                '\u000c' -> append("\\f")
                '\u0000' -> append("\\0")
                '.', '^', '$', '*', '+', '?', '{', '}', '[', ']', '\\', '/', '|', '(', ')' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }
}

/** Checks whether a literal findRegex (not relying on macro substitution) compiles cleanly. */
fun isValidSillyTavernRegexPattern(raw: String): Boolean =
    raw.isBlank() || compileSillyTavernRegex(raw) != null

private fun compileSillyTavernRegex(input: String): CompiledSillyTavernRegex? {
    if (input.isEmpty()) return null
    if (input.startsWith("/")) {
        // Align with SillyTavern regexFromString (/(\/?)(.+)\1([a-z]*)/i):
        // scan unescaped slashes outside `[...]` character classes and take the last valid `/flags` boundary.
        var index = 1
        var escaped = false
        var inCharClass = false
        var closingSlash = -1
        while (index < input.length) {
            val ch = input[index]
            if (escaped) {
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '[' && !inCharClass) {
                inCharClass = true
            } else if (ch == ']' && inCharClass) {
                inCharClass = false
            } else if (ch == '/' && !inCharClass) {
                closingSlash = index
            }
            index++
        }
        if (closingSlash > 1) {
            val pattern = input.substring(1, closingSlash)
            val rawFlags = input.substring(closingSlash + 1)
            val hasValidFlags = rawFlags.isEmpty() || (
                rawFlags.all { it in validFlagChars } && rawFlags.toSet().size == rawFlags.length
                )
            if (hasValidFlags) {
                val options = buildSet {
                    if ('i' in rawFlags) add(RegexOption.IGNORE_CASE)
                    if ('m' in rawFlags) add(RegexOption.MULTILINE)
                    if ('s' in rawFlags) add(RegexOption.DOT_MATCHES_ALL)
                }
                return runCatching {
                    CompiledSillyTavernRegex(Regex(pattern, options), global = 'g' in rawFlags)
                }.getOrNull()
            }
        }
    }
    return runCatching {
        CompiledSillyTavernRegex(Regex(input), global = false)
    }.getOrNull()
}

/**
 * Applies SillyTavern character-card `regex_scripts` in order to [rawString], matching SillyTavern's
 * `getRegexedString` placement, mode (`markdownOnly`/`promptOnly`), edit, depth, capture, trim, and macro rules.
 */
fun applySillyTavernRegexScripts(
    rawString: String,
    scripts: List<SillyTavernRegexScriptDto>,
    placement: Int,
    macroContext: SillyTavernMacroContext,
    isMarkdown: Boolean = false,
    isPrompt: Boolean = false,
    isEdit: Boolean = false,
    depth: Int? = null,
): String {
    if (rawString.isEmpty() || rawString.length > MAX_REGEX_INPUT_LENGTH || scripts.isEmpty()) return rawString
    var current = rawString
    for (script in scripts) {
        if (current.length > MAX_REGEX_INPUT_LENGTH) break
        if (script.disabled || script.findRegex.isBlank() || placement !in script.placement) continue
        val modeMatches = (script.markdownOnly && isMarkdown) ||
            (script.promptOnly && isPrompt) ||
            (!script.markdownOnly && !script.promptOnly && !isMarkdown && !isPrompt)
        if (!modeMatches) continue
        if (isEdit && !script.runOnEdit) continue
        if (depth != null) {
            val min = script.minDepth
            if (min != null && min >= -1 && depth < min) continue
            val max = script.maxDepth
            if (max != null && max >= 0 && depth > max) continue
        }
        current = runSillyTavernRegexScript(script, current, macroContext)
        if (current.isEmpty()) break
    }
    return current
}

private fun runSillyTavernRegexScript(
    script: SillyTavernRegexScriptDto,
    rawString: String,
    macroContext: SillyTavernMacroContext,
): String {
    val substitutedPattern = when (script.substituteRegex) {
        SillyTavernRegexSubstitute.RAW -> expandSillyTavernMacros(script.findRegex, macroContext)
        SillyTavernRegexSubstitute.ESCAPED ->
            expandSillyTavernMacrosWithTransform(script.findRegex, macroContext, ::sanitizeRegexMacroValue)
        else -> script.findRegex
    }
    val compiled = compileSillyTavernRegex(substitutedPattern) ?: return rawString
    val expandedTrims = script.trimStrings.mapNotNull {
        expandSillyTavernMacros(it, macroContext).takeIf(String::isNotEmpty)
    }
    val baseReplacement = matchPlaceholderRegex.replace(script.replaceString, Regex.escapeReplacement("\$0"))

    fun formatMatch(match: MatchResult): String {
        val withGroups = groupRefRegex.replace(baseReplacement) { ref ->
            val token = ref.value
            if (token == "\$\$") return@replace "\$"
            val groupNum = ref.groupValues[1]
            val groupName = ref.groupValues[2]
            val captured = when {
                token == "\$&" -> match.value
                groupNum.isNotEmpty() -> {
                    val idx = groupNum.toIntOrNull()
                    when {
                        idx == null || idx < 0 -> ""
                        idx == 0 -> match.value
                        idx < match.groups.size -> match.groups[idx]?.value.orEmpty()
                        else -> ""
                    }
                }
                groupName.isNotEmpty() -> runCatching { match.groups[groupName]?.value }.getOrNull().orEmpty()
                else -> ""
            }
            if (captured.isEmpty()) ""
            else expandedTrims.fold(captured) { acc, trim -> acc.replace(trim, "") }
        }
        return expandSillyTavernMacros(withGroups, macroContext)
    }

    return if (compiled.global) {
        compiled.regex.replace(rawString, ::formatMatch)
    } else {
        val firstMatch = compiled.regex.find(rawString) ?: return rawString
        buildString {
            append(rawString, 0, firstMatch.range.first)
            append(formatMatch(firstMatch))
            append(rawString, firstMatch.range.last + 1, rawString.length)
        }
    }
}
