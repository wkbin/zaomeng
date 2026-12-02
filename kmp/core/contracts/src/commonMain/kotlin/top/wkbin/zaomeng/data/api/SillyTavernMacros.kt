package top.wkbin.zaomeng.data.api

import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import okio.ByteString.Companion.toByteString

data class SillyTavernMacroContext(
    val character: String = "",
    val user: String = "你",
    val persona: String = "",
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    val charVersion: String = "",
    val creatorNotes: String = "",
    val charDepthPrompt: String = "",
    val group: String = "",
    val groupNotMuted: String = "",
    val notChar: String = "",
    val lastMessage: String = "",
    val lastUserMessage: String = "",
    val lastCharMessage: String = "",
    val randomSeed: String? = null,
    val pickSeed: String? = null,
    val now: Instant? = null,
    val timeZone: TimeZone = TimeZone.currentSystemDefault(),
)

private val legacyUserMacro = Regex("<USER>", RegexOption.IGNORE_CASE)
private val legacyCharMacro = Regex("<(?:BOT|CHAR)>", RegexOption.IGNORE_CASE)
private val legacyGroupMacro = Regex("<(?:GROUP|CHARIFNOTGROUP)>", RegexOption.IGNORE_CASE)

private val newlineMacro = Regex("""\{\{newline\}\}""", RegexOption.IGNORE_CASE)
private val trimMacro = Regex("""(?:\r?\n)*\{\{trim\}\}(?:\r?\n)*""", RegexOption.IGNORE_CASE)
private val noopMacro = Regex("""\{\{noop\}\}""", RegexOption.IGNORE_CASE)
private val commentMacro = Regex("""\{\{//[\s\S]*?\}\}""")
private val rollMacro = Regex("""\{\{roll[ : ]([^\{\}]+?)\}\}""", RegexOption.IGNORE_CASE)
private val diceFormulaPattern = Regex("""^(\d*)d(\d+)(?:\s*([+-])\s*(\d+))?$""", RegexOption.IGNORE_CASE)

private val envMacro = Regex(
    """\{\{(persona|description|personality|scenario|charVersion|char_version|creatorNotes|charDepthPrompt|group|charIfNotGroup|groupNotMuted|notChar)\}\}""",
    RegexOption.IGNORE_CASE,
)
private val cardMacro = Regex("""\{\{(char|user)\}\}""", RegexOption.IGNORE_CASE)
private val postEnvMacro = Regex(
    """\{\{(lastMessage|lastUserMessage|lastCharMessage|isodate|isotime|date|time|weekday)\}\}""",
    RegexOption.IGNORE_CASE,
)
private val reverseMacro = Regex("""\{\{reverse:([^\{\}]+?)\}\}""", RegexOption.IGNORE_CASE)
private val randomMacro = Regex("""\{\{random\s*::?([^\{\}]+?)\}\}""", RegexOption.IGNORE_CASE)
private val pickMacro = Regex("""\{\{pick\s*::?([^\{\}]+?)\}\}""", RegexOption.IGNORE_CASE)

/** Expands the two name placeholders used in imported card text and previews. */
fun expandSillyTavernNames(text: String, character: String, user: String): String =
    cardMacro.replace(text) { if (it.groupValues[1].equals("char", ignoreCase = true)) character else user }

/** Expands SillyTavern card, world-info, history, date/time, dice, and choice macros. */
fun expandSillyTavernMacros(text: String, context: SillyTavernMacroContext): String =
    expandSillyTavernMacrosWithTransform(text, context) { it }

/**
 * Expands SillyTavern macros while transforming each substituted macro value before insertion
 * (e.g., escaping regex metacharacters for `substituteRegex = ESCAPED`).
 */
@OptIn(ExperimentalTime::class)
fun expandSillyTavernMacrosWithTransform(
    text: String,
    context: SillyTavernMacroContext,
    transformValue: (String) -> String,
): String {
    if (text.isEmpty()) return ""
    val rawHash = text.encodeToByteArray().toByteString().sha256().hex()
    val groupFallback = context.group.ifBlank { context.character }

    var result = text
    if ('<' in result) {
        result = legacyUserMacro.replace(result, Regex.escapeReplacement(transformValue(context.user)))
        result = legacyCharMacro.replace(result, Regex.escapeReplacement(transformValue(context.character)))
        result = legacyGroupMacro.replace(result, Regex.escapeReplacement(transformValue(groupFallback)))
    }
    if ("{{" !in result) return result

    result = commentMacro.replace(result, "")
    result = newlineMacro.replace(result, transformValue("\n"))
    result = trimMacro.replace(result, "")
    result = noopMacro.replace(result, "")

    var rollIndex = 0
    result = rollMacro.replace(result) { match ->
        val formula = match.groupValues[1]
        val rng = context.randomSeed?.let { seed ->
            Random(seededLong("$seed\u0000roll\u0000${rollIndex++}\u0000$formula"))
        } ?: Random.Default
        transformValue(rollDiceFormula(formula, rng))
    }

    if ("{{" !in result) return result

    result = envMacro.replace(result) { match ->
        when (match.groupValues[1].lowercase()) {
            "persona" -> transformValue(context.persona)
            "description" -> transformValue(context.description)
            "personality" -> transformValue(context.personality)
            "scenario" -> transformValue(context.scenario)
            "charversion", "char_version" -> transformValue(context.charVersion)
            "creatornotes" -> transformValue(context.creatorNotes)
            "chardepthprompt" -> transformValue(context.charDepthPrompt)
            "group", "charifnotgroup" -> transformValue(groupFallback)
            "groupnotmuted" -> transformValue(context.groupNotMuted.ifBlank { context.character })
            "notchar" -> transformValue(context.notChar.ifBlank { context.user })
            else -> match.value
        }
    }

    result = cardMacro.replace(result) { match ->
        val raw = if (match.groupValues[1].equals("char", ignoreCase = true)) context.character else context.user
        transformValue(raw)
    }

    if ("{{" !in result) return result

    val localDateTime by lazy {
        (context.now ?: Clock.System.now()).toLocalDateTime(context.timeZone)
    }
    result = postEnvMacro.replace(result) { match ->
        when (match.groupValues[1].lowercase()) {
            "lastmessage" -> transformValue(context.lastMessage)
            "lastusermessage" -> transformValue(context.lastUserMessage)
            "lastcharmessage" -> transformValue(context.lastCharMessage)
            "isodate" -> transformValue(buildString {
                append(localDateTime.year.toString().padStart(4, '0'))
                append('-')
                append(localDateTime.month.number.toString().padStart(2, '0'))
                append('-')
                append(localDateTime.day.toString().padStart(2, '0'))
            })
            "isotime" -> transformValue(buildString {
                append(localDateTime.hour.toString().padStart(2, '0'))
                append(':')
                append(localDateTime.minute.toString().padStart(2, '0'))
            })
            "date" -> transformValue("${englishMonthName(localDateTime.month.number)} ${localDateTime.day}, ${localDateTime.year}")
            "time" -> transformValue(buildString {
                val hour24 = localDateTime.hour
                val hour12 = when {
                    hour24 == 0 -> 12
                    hour24 > 12 -> hour24 - 12
                    else -> hour24
                }
                val suffix = if (hour24 < 12) "AM" else "PM"
                append("$hour12:${localDateTime.minute.toString().padStart(2, '0')} $suffix")
            })
            "weekday" -> transformValue(englishWeekdayName(localDateTime.dayOfWeek))
            else -> match.value
        }
    }

    result = reverseMacro.replace(result) { match -> transformValue(reverseUnicode(match.groupValues[1])) }

    var randomIndex = 0
    result = randomMacro.replace(result) { match ->
        val options = splitMacroList(match.groupValues[1])
        if (options.isEmpty()) "" else {
            val choice = context.randomSeed?.let { seed ->
                val roll = seededUnit("$seed\u0000random\u0000${randomIndex++}\u0000${match.groupValues[1]}")
                (roll * options.size).toInt().coerceIn(0, options.lastIndex)
            } ?: Random.nextInt(options.size)
            transformValue(options[choice])
        }
    }

    result = pickMacro.replace(result) { match ->
        val options = splitMacroList(match.groupValues[1])
        if (options.isEmpty()) "" else {
            val roll = seededUnit("${context.pickSeed.orEmpty()}\u0000$rawHash\u0000${match.range.first}")
            transformValue(options[(roll * options.size).toInt().coerceIn(0, options.lastIndex)])
        }
    }

    return result
}

private fun splitMacroList(raw: String): List<String> {
    if ("::" in raw) return raw.split("::")
    val placeholder = "\u0000COMMA\u0000"
    return raw.replace("\\,", placeholder).split(',').map { it.trim().replace(placeholder, ",") }
}

private fun rollDiceFormula(formula: String, random: Random): String {
    val trimmed = formula.trim()
    val normalized = if (trimmed.isNotEmpty() && trimmed.all(Char::isDigit)) "1d$trimmed" else trimmed
    val match = diceFormulaPattern.matchEntire(normalized) ?: return ""
    val count = match.groupValues[1].ifEmpty { "1" }.toIntOrNull() ?: return ""
    val sides = match.groupValues[2].toIntOrNull() ?: return ""
    val op = match.groupValues[3]
    val modifier = match.groupValues[4].ifEmpty { "0" }.toIntOrNull() ?: return ""
    if (count !in 1..100 || sides !in 1..10_000 || modifier !in 0..1_000_000) return ""
    var total = 0L
    repeat(count) { total += random.nextInt(1, sides + 1) }
    when (op) {
        "+" -> total += modifier
        "-" -> total -= modifier
    }
    return total.toString()
}

private fun reverseUnicode(value: String): String {
    val tokens = mutableListOf<String>()
    var index = 0
    while (index < value.length) {
        val current = value[index]
        if (current.isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate()) {
            tokens.add(value.substring(index, index + 2))
            index += 2
        } else {
            tokens.add(current.toString())
            index++
        }
    }
    return tokens.asReversed().joinToString("")
}

private fun seededUnit(seed: String): Double {
    val digest = seed.encodeToByteArray().toByteString().sha256()
    val bucket = (0..3).fold(0L) { value, offset -> (value shl 8) + (digest[offset].toInt() and 0xff) }
    return bucket / 4_294_967_296.0
}

private fun seededLong(seed: String): Long {
    val digest = seed.encodeToByteArray().toByteString().sha256()
    return (0..7).fold(0L) { value, offset -> (value shl 8) or (digest[offset].toLong() and 0xff) }
}

private fun englishMonthName(month: Int): String = when (month) {
    1 -> "January"
    2 -> "February"
    3 -> "March"
    4 -> "April"
    5 -> "May"
    6 -> "June"
    7 -> "July"
    8 -> "August"
    9 -> "September"
    10 -> "October"
    11 -> "November"
    12 -> "December"
    else -> month.toString()
}

private fun englishWeekdayName(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Monday"
    DayOfWeek.TUESDAY -> "Tuesday"
    DayOfWeek.WEDNESDAY -> "Wednesday"
    DayOfWeek.THURSDAY -> "Thursday"
    DayOfWeek.FRIDAY -> "Friday"
    DayOfWeek.SATURDAY -> "Saturday"
    DayOfWeek.SUNDAY -> "Sunday"
}

private val outletMacro = Regex("""\{\{outlet::([^{}\r\n]+?)\}\}""", RegexOption.IGNORE_CASE)

val sillyTavernOutletCardFields = setOf(
    "description", "personality", "scenario", "mes_example", "system_prompt", "post_history_instructions", "depth_prompt",
)

fun referencedSillyTavernOutlets(card: Map<*, *>?): Set<String> = sillyTavernOutletCardFields
    .asSequence()
    .mapNotNull { card?.get(it) as? String }
    .flatMap { outletMacro.findAll(it).map { match -> match.groupValues[1].trim() } }
    .toSet()

fun String.isValidSillyTavernOutletName(): Boolean =
    isNotBlank() && length <= 120 && none { it in "{}\r\n" }

/** Substitutes one level of outlet macros. A name without any active content expands to empty. */
fun expandSillyTavernOutlets(text: String, outlets: Map<String, String>): String =
    outletMacro.replace(text) { outlets[it.groupValues[1].trim()].orEmpty() }

private val exampleStart = Regex("<START>", RegexOption.IGNORE_CASE)

fun sillyTavernExampleBlocks(text: String): List<String> =
    exampleStart.split(text).map(String::trim).filter(String::isNotEmpty)
