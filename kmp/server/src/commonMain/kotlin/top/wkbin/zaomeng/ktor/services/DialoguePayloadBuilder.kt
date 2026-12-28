package top.wkbin.zaomeng.ktor.services

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.ByteString.Companion.toByteString
import okio.Path
import top.wkbin.zaomeng.data.api.WorldBookMatchDto
import top.wkbin.zaomeng.data.api.AuthorNoteDto
import top.wkbin.zaomeng.data.api.CARD_CHARACTER_NOTE_LIMIT
import top.wkbin.zaomeng.data.api.GroupActivationStrategy
import top.wkbin.zaomeng.data.api.GroupChatSettingsDto
import top.wkbin.zaomeng.data.api.SillyTavernMacroContext
import top.wkbin.zaomeng.data.api.SillyTavernRegexPlacement
import top.wkbin.zaomeng.data.api.SillyTavernRegexScriptDto
import top.wkbin.zaomeng.data.api.WorldBookGenerationType
import top.wkbin.zaomeng.data.api.WorldBookInjectionPosition
import top.wkbin.zaomeng.data.api.applySillyTavernRegexScripts
import top.wkbin.zaomeng.data.api.expandSillyTavernMacros
import top.wkbin.zaomeng.data.api.referencedSillyTavernOutlets
import okio.Path.Companion.toPath
import top.wkbin.zaomeng.platform.parseYaml
import top.wkbin.zaomeng.platform.randomUuid
import top.wkbin.zaomeng.platform.SimpleLock
import top.wkbin.zaomeng.platform.platformIoDispatcher

/**
 * 对话 LLM payload 构建（迁移自 Python src/web/chat/service.py 的
 * `_build_turn_payload` 管道 + src/web/chat/speaker_balance.py）。
 *
 * 从 run manifest / session manifest / persona 档案 / 关系文件 / world_memory.json /
 * memory_ledger / transcript 组装结构化 payload，供 DialoguePromptBuilder 使用。
 *
 * 仍待补齐的迁移差异（不影响基础对话）：
 * - scene_progress / character_snapshots / event_signals（Ktor 会话无 state 快照）
 * - 长期记忆目前使用本地 lexical 检索，尚未接入 embedding 服务
 */
class DialoguePayloadBuilder(
    private val storage: StorageService,
    private val projections: SessionProjectionService? = null,
) {
    private val originalKnowledge = OriginalKnowledgeService(storage)
    private val longTermMemory = LongTermMemoryService(storage)
    private data class TurnContextSources(
        val personaContexts: List<Map<String, Any?>>,
        val relationExcerpt: String,
        val worldFacts: List<Map<String, Any?>>,
        val worldBookMatches: List<WorldBookMatchDto>,
        val originalSourceContext: Map<String, Any?>,
        val retrievedMemories: List<Map<String, Any?>>,
        val regexScripts: List<SillyTavernRegexScriptDto> = emptyList(),
        val cardTalkativeness: Map<String, Double> = emptyMap(),
    )
    /**
     * 进程级文件缓存按绝对路径索引，mtime 和可选文档版本用于判断是否失效。
     * persona/关系/world_memory 等只在导入/编辑时变化，文件未变则复用解析结果，避免每回复重复读+解析。
     */
    private companion object {
        private data class CachedFile(val mtime: Long, val revision: String, val value: Any?)
        private const val MAX_CACHED_FILES = 64
        private val groupSettingsJson = Json { ignoreUnknownKeys = true }
        private val fileCache = LinkedHashMap<String, CachedFile>()
        private val fileCacheLock = SimpleLock()

        /** 文件未变时复用解析结果，否则重新加载并更新缓存。 */
        fun <T> cachedFileResult(key: String, mtime: Long, revision: String = "", loader: () -> T): T {
            val cached = fileCacheLock.withLock {
                val entry = fileCache.remove(key)
                if (entry != null && entry.mtime == mtime && entry.revision == revision) {
                    fileCache[key] = entry
                    entry.value
                } else {
                    null
                }
            }
            if (cached != null) {
                @Suppress("UNCHECKED_CAST")
                return cached as T
            }
            val loaded = loader()
            fileCacheLock.withLock {
                fileCache.remove(key)
                fileCache[key] = CachedFile(mtime, revision, loaded)
                if (fileCache.size > MAX_CACHED_FILES) {
                    fileCache.remove(fileCache.keys.first())
                }
            }
            return loaded
        }
    }

    // ------------------------------------------------------------------
    // speaker_balance 迁移（Python src/web/chat/speaker_balance.py）
    // ------------------------------------------------------------------

    fun extractMentionTargets(activeParticipants: List<String>, message: String): List<String> {
        val text = message.orEmpty()
        val boundary = "(?=\$|\\s|，|。|！|？|；|：|、|（|）|\\(|\\)|,|\\.|!|\\?|;|:)"
        val longestAtPosition = mutableMapOf<Int, String>()
        for (item in activeParticipants) {
            val name = item.trim()
            if (name.isEmpty()) continue
            val pattern = Regex("@(" + Regex.escape(name) + ")" + boundary)
            for (match in pattern.findAll(text)) {
                val start = match.range.first
                val current = longestAtPosition[start].orEmpty()
                if (name.length > current.length) {
                    longestAtPosition[start] = name
                }
            }
        }
        val matched = longestAtPosition.values.toSet()
        return activeParticipants.map { it.trim() }.filter { it.isNotEmpty() && it in matched }
    }

    fun buildSpeakerActivity(
        participants: List<String>,
        completedTurns: List<Map<String, Any?>>,
    ): List<Map<String, Any?>> {
        val names = participants.map { it.trim() }.filter { it.isNotEmpty() }
        val totalTurns = completedTurns.size
        val activity = mutableListOf<Map<String, Any?>>()
        for (name in names) {
            val spokenTurns = mutableListOf<Int>()
            var replyCount = 0
            completedTurns.forEachIndexed { index, record ->
                val responses = ((record["result"] as? Map<*, *>)?.mapKeys { it.key.toString() }?.get("responses") as? List<*>)
                    ?: (record["responses"] as? List<*>) ?: emptyList<Any?>()
                val matches = responses.filter { item ->
                    (item as? Map<*, *>)?.get("speaker")?.toString()?.trim() == name
                }
                if (matches.isNotEmpty()) {
                    spokenTurns.add(index + 1)
                    replyCount += matches.size
                }
            }
            val lastSpokeTurn = spokenTurns.lastOrNull() ?: 0
            val turnsSinceSpoke = if (lastSpokeTurn > 0) totalTurns - lastSpokeTurn else totalTurns
            val status = when {
                totalTurns == 0 -> "new"
                turnsSinceSpoke >= 3 -> "silent"
                turnsSinceSpoke >= 2 -> "due"
                else -> "active"
            }
            activity.add(
                mapOf(
                    "name" to name,
                    "reply_count" to replyCount,
                    "spoken_turns" to spokenTurns.size,
                    "total_turns" to totalTurns,
                    "last_spoke_turn" to lastSpokeTurn,
                    "turns_since_spoke" to turnsSinceSpoke,
                    "participation_rate" to (if (totalTurns > 0) {
                        (spokenTurns.size.toDouble() / totalTurns).let { kotlin.math.round(it * 1000) / 1000.0 }
                    } else {
                        0.0
                    }),
                    "status" to status,
                )
            )
        }
        return activity
    }

    fun buildSpeakerPlan(
        activity: List<Map<String, Any?>>,
        activeParticipants: List<String>,
        message: String,
        mode: String,
        inputSpeaker: String,
        controlledCharacter: String,
        messageKind: String,
        responseLimit: Int,
        groupSettings: GroupChatSettingsDto = GroupChatSettingsDto(),
        talkativeness: Map<String, Double> = emptyMap(),
        lastAiSpeaker: String? = null,
        spokenSinceLastUser: Set<String> = emptySet(),
        randomSeed: String? = null,
    ): Map<String, Any?> {
        val active = activeParticipants.map { it.trim() }.filter { it.isNotEmpty() }
        val speaker = inputSpeaker.trim()
        val controlled = controlledCharacter.trim()
        val kind = messageKind.trim()
        val isSceneKind = kind in setOf("narration", "plot")
        val eligible = eligibleDialogueResponders(active, mode, speaker, controlled)
        val byName = linkedMapOf<String, Map<String, Any?>>()
        for (item in activity) {
            val map = item
            val name = map["name"]?.toString()?.trim().orEmpty()
            if (name.isNotEmpty()) byName[name] = map
        }
        val text = message.orEmpty()
        val directMentions = extractMentionTargets(eligible, text)
            .filter { controlled.isEmpty() || it != controlled }
        val strategy = groupSettings.activationStrategy
        val allowSelf = groupSettings.allowSelfResponses

        fun deterministicRoll(salt: String, name: String): Double {
            val seed = randomSeed ?: return 0.5
            val digest = "$seed\u0000$salt\u0000$name".encodeToByteArray().toByteString().sha256()
            val bucket = (0..3).fold(0L) { value, offset -> (value shl 8) + (digest[offset].toInt() and 0xff) }
            return bucket / 4_294_967_296.0
        }

        fun effectiveTalkativeness(name: String): Double =
            (talkativeness[name] ?: groupSettings.talkativeness[name] ?: GroupChatSettingsDto.TALKATIVENESS_DEFAULT)
                .coerceIn(0.0, 1.0)

        fun isSelfRepeatBlocked(name: String): Boolean =
            !allowSelf && eligible.size > 1 && name == lastAiSpeaker && name !in directMentions

        val ordered: List<String> = when (strategy) {
            GroupActivationStrategy.List -> (directMentions + eligible).distinct()
            GroupActivationStrategy.Pooled -> eligible.sortedWith(
                compareBy<String>(
                    { name -> if (name in directMentions) 0 else 1 },
                    { name -> if (isSelfRepeatBlocked(name)) 1 else 0 },
                    { name -> if (name !in spokenSinceLastUser) 0 else 1 },
                    { name -> deterministicRoll("pooled", name) },
                    { name -> name },
                ),
            )
            GroupActivationStrategy.Manual -> if (directMentions.isNotEmpty()) {
                (directMentions + eligible).distinct()
            } else {
                eligible.sortedBy { name -> deterministicRoll("manual", name) }
            }
            GroupActivationStrategy.Natural -> {
                fun naturalScore(name: String): Int {
                    val mentioned = when {
                        name in directMentions -> 2
                        text.contains(name) -> 1
                        else -> 0
                    }
                    return -mentioned
                }
                eligible.sortedWith(
                    compareBy<String>(
                        ::naturalScore,
                        { name -> if (isSelfRepeatBlocked(name)) 1 else 0 },
                        { name ->
                            val charTalk = effectiveTalkativeness(name)
                            if (charTalk >= deterministicRoll("natural", name)) 0 else 1
                        },
                        { name -> -effectiveTalkativeness(name) },
                        { name -> -(((byName[name] ?: emptyMap())["turns_since_spoke"] as? Number)?.toInt() ?: 0) },
                        { name -> if (isSceneKind && name == controlled) 1 else 0 },
                        { name -> ((byName[name] ?: emptyMap())["spoken_turns"] as? Number)?.toInt() ?: 0 },
                        { name -> name },
                    ),
                )
            }
        }
        val effectiveResponseLimit = if (strategy == GroupActivationStrategy.Manual) {
            if (directMentions.isNotEmpty()) directMentions.size else 1
        } else responseLimit
        val limit = maxOf(1, minOf(effectiveResponseLimit.takeIf { it > 0 } ?: 1, ordered.size.coerceAtLeast(1)))
        val recommended = when {
            strategy == GroupActivationStrategy.Manual && directMentions.isNotEmpty() -> directMentions
            strategy == GroupActivationStrategy.Manual -> ordered.take(1)
            else -> ordered.take(limit)
        }
        val silenceCandidates = ordered
            .filter { (((byName[it] ?: emptyMap())["turns_since_spoke"] as? Number)?.toInt() ?: 0) >= 2 }
            .take(limit)
        val priorityCandidates = when {
            strategy == GroupActivationStrategy.Manual && directMentions.isNotEmpty() -> directMentions
            strategy == GroupActivationStrategy.Pooled -> {
                val unspoken = ordered.filter { it !in spokenSinceLastUser }
                (directMentions + unspoken).distinct().take(limit)
            }
            else -> (directMentions + silenceCandidates).distinct().take(limit)
        }
        val reasons = linkedMapOf<String, String>()
        for (name in ordered) {
            val row = byName[name] ?: emptyMap()
            val turnsSince = (row["turns_since_spoke"] as? Number)?.toInt() ?: 0
            reasons[name] = when {
                name in directMentions -> "本轮被 @ 直接点名"
                strategy == GroupActivationStrategy.List -> "按群成员列表顺位排班"
                strategy == GroupActivationStrategy.Pooled && name !in spokenSinceLastUser -> "本轮用户发言后尚未参与"
                strategy == GroupActivationStrategy.Manual -> "手动点名模式候补"
                text.contains(name) -> "本轮被提及"
                turnsSince >= 3 -> "已连续 $turnsSince 轮未发言"
                turnsSince >= 2 -> "近期较少参与"
                else -> "当前在场且适合回应"
            }
        }
        val selfRule = if (allowSelf) {
            "允许上一轮刚开口的角色在语境自然时继续连贯接话。"
        } else {
            "同一角色不要连续发言：上一轮或本条回复中刚开口的角色，应让其他在场角色先接话；" +
                "只有剧情明确需要独白或连续动作时才允许同一角色再次开口。"
        }
        val rule = when {
            strategy == GroupActivationStrategy.Manual && directMentions.isNotEmpty() ->
                "当前为手动点名模式：仅由本轮被 @ 点名的 ${directMentions.joinToString("、")} 回复，其余在场角色保持静默。"
            strategy == GroupActivationStrategy.Manual ->
                "当前为手动点名模式：未检测到 @ 点名，请仅由 1 位最贴合当前语境的在场角色简短接话。"
            else -> buildString {
                if (directMentions.isNotEmpty()) {
                    append("用户明确 @ 了 ${directMentions.joinToString(", ")}；这些在场角色必须在本轮直接回应，且优先于未被点名的角色。")
                } else {
                    when (strategy) {
                        GroupActivationStrategy.List ->
                            append("当前为列表顺序调度，优先按成员顺序让在场角色依次回应：${ordered.joinToString("、")}；")
                        GroupActivationStrategy.Pooled ->
                            append("当前为池化轮转调度，优先让自上次用户输入后尚未开口的在场角色回应；")
                        else ->
                            append("优先让被点名、与当前行动直接相关或较久未发言的在场角色自然介入；")
                    }
                }
                append("不要为了平均分配而强迫无关角色说话。")
                append(selfRule)
            }
        }
        return mapOf(
            "order" to ordered,
            "recommended_speakers" to recommended,
            "mention_targets" to directMentions,
            "priority_candidates" to priorityCandidates,
            "reasons" to reasons,
            "response_limit" to limit,
            "activation_strategy" to strategy.name.lowercase(),
            "allow_self_responses" to allowSelf,
            "rule" to rule,
        )
    }

    fun applyPlanToHints(
        hints: List<Map<String, String>>,
        plan: Map<String, Any?>,
    ): List<Map<String, String>> {
        val normalized = hints.filter { it["name"]?.trim().isNullOrEmpty().not() }
            .map { it.toMutableMap() }
        val urgent = ((plan["priority_candidates"] as? List<*>) ?: emptyList<Any?>())
            .mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }.toSet()
        val reasons = (plan["reasons"] as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()
        val merged = mutableListOf<Map<String, String>>()
        for (item in normalized) {
            val name = item["name"]?.trim().orEmpty()
            if (name in urgent) item["priority"] = "urgent"
            item["reason"] = reasons[name]?.toString()?.trim().orEmpty()
            merged.add(item.mapValues { it.value })
        }
        return merged
    }

    // ------------------------------------------------------------------
    // 运行数据读取
    // ------------------------------------------------------------------

    private fun jsonMap(element: JsonObject?): Map<String, Any?> {
        if (element == null) return emptyMap()
        return element.mapValues { jsonValueToAny(it.value) }
    }

    /** 把一个示例对象列表渲染成 NDJSON 文本：每行一个对象，与对话主协议一致。 */
    private fun ndjsonExample(lines: List<Any?>): String = lines.joinToString("\n") { line ->
        val entries = (line as? Map<*, *>)?.entries
        if (entries.isNullOrEmpty()) {
            "{}"
        } else {
            entries.joinToString(prefix = "{", postfix = "}", separator = ",") { (key, value) ->
                val text = value?.toString().orEmpty()
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                "\"$key\":\"$text\""
            }
        }
    }

    private fun jsonValueToAny(value: kotlinx.serialization.json.JsonElement?): Any? = when (value) {
        null, kotlinx.serialization.json.JsonNull -> null
        is JsonObject -> value.mapValues { jsonValueToAny(it.value) }
        is JsonArray -> value.map { jsonValueToAny(it) }
        is kotlinx.serialization.json.JsonPrimitive -> if (value.isString) {
            value.content
        } else {
            value.content.toBooleanStrictOrNull()
                ?: value.content.toIntOrNull()
                ?: value.content.toLongOrNull()
                ?: value.content.toDoubleOrNull()
                ?: value.contentOrNull
        }
    }

    private fun stringList(value: Any?): List<String> =
        (value as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun mapValue(value: Any?): Map<String, Any?> =
        (value as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()

    /** 读取人物档案 PROFILE.md 并解析为 Map（对齐 PersonaService.loadProfile 的解析顺序；按 mtime 缓存）。 */
    private fun parsePersonaFile(file: Path): Map<String, Any?> = cachedFileResult(file.toString(), storage.lastModifiedMillis(file)) {
        parsePersonaFileUncached(file)
    }

    private fun parsePersonaFileUncached(file: Path): Map<String, Any?> {
        if (!storage.exists(file) || !storage.isFile(file)) return emptyMap()
        val text = runCatching { storage.readText(file) }.getOrNull() ?: return emptyMap()
        fun loadYaml(source: String): Map<String, Any?>? = runCatching {
            @Suppress("UNCHECKED_CAST")
            (parseYaml(source) as? Map<String, Any>)?.mapValues { normalizeYamlValue(it.value) }
        }.getOrNull()

        val front = text.splitPersonaFrontmatter()?.first
        if (front != null) {
            loadYaml(front)?.let { return it }
        }
        loadYaml(text)?.let { return it }
        // Markdown 列表回退：- key: value
        val parsed = linkedMapOf<String, Any?>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("- ")) continue
            val body = trimmed.removePrefix("- ").trim()
            val colon = body.indexOf(':')
            if (colon <= 0) continue
            val key = body.substring(0, colon).trim()
            val value = PersonaProfileNormalizer.normalizeFieldValue(body.substring(colon + 1))
            val previous = parsed[key]
            parsed[key] = if (previous == null) value else "$previous；$value"
        }
        return parsed
    }

    private fun normalizeYamlValue(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.mapKeys { it.key.toString() }.mapValues { normalizeYamlValue(it.value) }
        is List<*> -> value.map { normalizeYamlValue(it) }
        is String -> PersonaProfileNormalizer.normalizeFieldValue(value)
        else -> value
    }

    /** 组装 persona_contexts（对齐 Python _build_persona_contexts + persona_context.build_persona_contexts）。 */
    private fun buildPersonaContexts(
        runManifest: JsonObject,
        participants: List<String>,
        activeParticipants: List<String>,
        mode: String,
        controlledCharacter: String,
        snapshots: Map<String, Any?>,
        card: SillyTavernImport.Card?,
        cardUser: String,
        cardUserPersona: String,
    ): List<Map<String, Any?>> {
        val artifactIndex = runManifest["artifact_index"]?.jsonObject
        val characters = artifactIndex?.get("characters")?.jsonArray ?: JsonArray(emptyList())
        val personaMap = linkedMapOf<String, Map<String, Any?>>()
        for (item in characters) {
            val obj = item.jsonObject
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) continue
            val profileFile = obj["profile_file"]?.jsonPrimitive?.contentOrNull?.let { it.toPath() }
            val personaDir = obj["persona_dir"]?.jsonPrimitive?.contentOrNull?.let { it.toPath() }
            val candidates = mutableListOf<Path>()
            if (profileFile != null) {
                profileFile.parent?.let { candidates.add(it / "PROFILE.md") }
                candidates.add(profileFile)
            }
            if (personaDir != null) {
                candidates.add(personaDir / "PROFILE.md")
                candidates.add(personaDir / "PROFILE.generated.md")
            }
            val runDir = storage.getRunDirectory(runManifest["run_id"]?.jsonPrimitive?.contentOrNull.orEmpty())
            candidates.add(runDir / "artifacts/characters/$name/PROFILE.md")
            candidates.add(runDir / "artifacts/characters/$name/PROFILE.generated.md")
            val existing = candidates.firstOrNull { storage.isFile(it) }
            val profile = existing?.let { parsePersonaFile(it) } ?: emptyMap()
            val preview = mapOf(
                "display_name" to (profile["display_name"]?.toString()?.trim().orEmpty()
                    .ifBlank { profile["core_identity"]?.toString()?.trim().orEmpty().ifBlank { name } }),
                "core_identity" to (profile["core_identity"]?.toString()?.trim().orEmpty()),
                "speech_style" to (profile["speech_style"]?.toString()?.trim().orEmpty()),
                "appearance_feature" to trimText(profile["appearance_feature"], 80),
            ).filterValues { it.isNotEmpty() }
            personaMap[name] = mapOf(
                "name" to name,
                "preview" to preview,
                // 对齐 Python _compact_persona_context：profile 只取 12 个关键字段并截断，避免完整档案撑大 prompt
                "profile" to compactPersonaProfile(profile),
                "session_snapshot" to (mapValue(snapshots[name])),
            ) + if (card != null && (card.data["name"] as? JsonPrimitive)?.contentOrNull?.trim() == name) {
                val fields = SillyTavernExport.importedProfileFields(profile, card)
                fun text(field: String, limit: Int): String {
                    return SillyTavernImport.cardText(fields.getValue(field), name, limit, cardUser).trim()
                }
                val note = SillyTavernImport.characterNote(card.data)
                mapOf("sillytavern_card" to mapOf(
                    "name" to name,
                    "description" to text("description", 4000),
                    "personality" to text("personality", 1200),
                    "scenario" to text("scenario", 1600),
                    "mes_example" to text("mes_example", 1800),
                    "user_persona" to SillyTavernImport.cardText(cardUserPersona, name, 1200, cardUser).trim(),
                    "system_prompt" to text("system_prompt", 1600),
                    "post_history_instructions" to text("post_history_instructions", 1600),
                    "depth_prompt" to SillyTavernImport.cardText(
                        SillyTavernImport.characterNoteText(note), name, CARD_CHARACTER_NOTE_LIMIT, cardUser,
                    ).trim(),
                    "depth_prompt_depth" to SillyTavernImport.characterNoteDepth(note),
                    "depth_prompt_role" to sillyTavernInjectionRole(note?.get("role")),
                    "character_version" to (card.data["character_version"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty(),
                    "creator_notes" to (card.data["creator_notes"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        .orEmpty()
                        .ifBlank { (card.data["creatorcomment"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty() },
                ))
            } else emptyMap()
        }
        val participantsNames = (participants + activeParticipants).distinct()
        val result = mutableListOf<Map<String, Any?>>()
        for (name in participantsNames) {
            val persona = personaMap[name] ?: continue
            result.add(persona)
        }
        return result
    }

    /**
     * 对齐 Python _compact_persona_context：profile 只取 12 个关键字段并截断。
     * 避免完整 PROFILE.md（可达数 KB/人）撑大 prompt → DeepSeek prefill 变慢（TTFT 长）。
     */
    private fun compactPersonaProfile(profile: Map<String, Any?>): Map<String, Any?> {
        val compact = linkedMapOf<String, Any?>()
        fun put(key: String, value: Any?) {
            val s = value?.toString()?.trim().orEmpty()
            if (s.isNotEmpty()) compact[key] = s
        }
        fun putList(key: String, value: Any?) {
            val items = when (value) {
                is List<*> -> value.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
                is String -> value.split(Regex("[,，;；]"))
                    .map { it.trim() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }
            if (items.isNotEmpty()) compact[key] = items
        }
        put("core_identity", profile["core_identity"])
        put("story_role", profile["story_role"])
        put("gender", profile["gender"])
        put("age_stage", profile["age_stage"])
        put("appearance_feature", trimText(profile["appearance_feature"], 100))
        put("habit_action", trimText(profile["habit_action"], 80))
        put("speech_style", profile["speech_style"])
        put("temperament_type", profile["temperament_type"])
        put("stress_response", profile["stress_response"])
        putList("key_bonds", profile["key_bonds"])
        putList("preference_like", profile["preference_like"])
        putList("dislike_hate", profile["dislike_hate"])
        return compact
    }

    /** 截断文本到 max 字符（对齐 Python _trim_text：超长截断并追加省略号）。 */
    private fun trimText(value: Any?, max: Int): String {
        val text = value?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length <= max) return text
        return text.take(max - 1).trimEnd() + "…"
    }

    /** 字符串列表截断（对齐 Python 列表字段的 _trim_text + 数量上限）。 */
    private fun compactStringList(value: List<String>?, maxItems: Int, maxItem: Int): List<String> {
        val items = value.orEmpty().mapNotNull { it.trim() }.filter { it.isNotEmpty() }
        return items.take(maxItems).map { if (it.length <= maxItem) it else it.take(maxItem - 1).trimEnd() + "…" }
    }

    /** 读取关系文件文本（对齐 Python relation_excerpt.build_relation_excerpt 的简化版）。 */
    private fun loadRelationExcerpt(runManifest: JsonObject): String {
        val runId = runManifest["run_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        var file: Path? = null
        val relationsFile = runManifest["artifact_index"]?.jsonObject
            ?.get("relation_graph")?.jsonObject
            ?.get("relations_file")?.jsonPrimitive?.contentOrNull
        if (!relationsFile.isNullOrBlank()) {
            val candidate = relationsFile.toPath()
            if (storage.isFile(candidate)) file = candidate
        }
        if (file == null) {
            val relationsDir = storage.getRunDirectory(runId) / "artifacts/relations"
            if (storage.isDirectory(relationsDir)) {
                file = storage.listFiles(relationsDir).firstOrNull { f ->
                    storage.isFile(f) && f.name.substringAfterLast('.', "") == "md" && f.name.contains("relation") && !f.name.endsWith(".mermaid.md")
                }
            }
        }
        val text = file?.let { cachedFileResult(it.toString(), storage.lastModifiedMillis(it)) {
            runCatching { storage.readText(it) }.getOrNull().orEmpty()
        } }.orEmpty()
        // 去掉 front-matter 与 mermaid 图，保留正文段落
        val cleaned = text
            .replace(Regex("```mermaid[\\s\\S]*?```"), "")
            .trim()
        return cleaned
    }

    /** 读取 world_memory.json 的 facts → world_facts（对齐 Python _compact_memory_context：≤18 条、字段截断）。 */
    private fun loadWorldFacts(runId: String, session: JsonObject? = null): List<Map<String, Any?>> {
        val file = storage.getRunDirectory(runId) / "world_memory.json"
        if (!storage.isFile(file)) return emptyList()
        // 按 mtime 缓存解析+排序结果（world_memory 只在写入时变化）
        val facts = cachedFileResult(file.toString(), storage.lastModifiedMillis(file)) {
            loadWorldFactsUncached(file)
        }
        return filterWorldFactsForSession(runId, facts, session)
            .sortedBy { it["locked"] != true }
            .take(DialoguePromptRules.WORLD_FACT_LIMIT)
    }

    private fun loadWorldFactsUncached(file: Path): List<Map<String, Any?>> {
        val facts = runCatching {
            Json.parseToJsonElement(storage.readText(file)).jsonObject["facts"]?.jsonArray
        }.getOrNull() ?: return emptyList()
        val parsed = facts.mapNotNull { item ->
            val obj = item.jsonObject
            if (obj["active"]?.jsonPrimitive?.contentOrNull == "false") return@mapNotNull null
            val summary = trimText(obj["summary"]?.jsonPrimitive?.contentOrNull, 240)
            if (summary.isEmpty()) return@mapNotNull null
            mapOf<String, Any?>(
                "fact_id" to (obj["fact_id"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "category" to (obj["category"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "summary" to summary,
                "characters" to compactStringList(
                    obj["characters"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull },
                    maxItems = 12, maxItem = 80,
                ),
                "location" to trimText(obj["location"]?.jsonPrimitive?.contentOrNull, 100),
                "time_hint" to trimText(obj["time_hint"]?.jsonPrimitive?.contentOrNull, 80),
                "locked" to (obj["locked"]?.jsonPrimitive?.contentOrNull == "true" || obj["locked"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true),
                "source_session_id" to obj["source_session_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                "source_turn_id" to obj["source_turn_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
        // Python：locked 优先排序；分支过滤后再截断，避免未来事实占满前 18 条。
        return parsed.sortedBy { it["locked"] != true }
    }

    /** Branches must not see run-level facts created after their fork point. */
    private fun filterWorldFactsForSession(
        runId: String,
        facts: List<Map<String, Any?>>,
        session: JsonObject?,
    ): List<Map<String, Any?>> {
        val origin = session?.get("branch_origin")?.jsonObject ?: return facts
        val currentSessionId = session["session_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sourceSessionId = origin["source_session_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sourceTurnId = origin["source_turn_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val fromImportedSwipe = origin["fork_type"]?.jsonPrimitive?.contentOrNull == "imported_swipe"
        if (sourceSessionId.isBlank() || sourceTurnId.isBlank()) return facts
        val file = storage.getRunDirectory(runId) / "world_memory.json"
        val timeline = runCatching {
            Json.parseToJsonElement(storage.readText(file)).jsonObject["timeline"]?.jsonArray.orEmpty()
        }.getOrElse { if (fromImportedSwipe) emptyList() else return facts }
        val cutoffIndex = timeline.indexOfLast { item ->
            val entry = runCatching { item.jsonObject }.getOrNull() ?: return@indexOfLast false
            entry["source_session_id"]?.jsonPrimitive?.contentOrNull == sourceSessionId &&
                entry["source_turn_id"]?.jsonPrimitive?.contentOrNull == sourceTurnId
        }
        if (cutoffIndex < 0 && !fromImportedSwipe) return facts
        val allowedCount = (cutoffIndex + if (fromImportedSwipe) 0 else 1).coerceAtLeast(0)
        val allowedPairs = timeline.take(allowedCount).mapNotNull { item ->
            val entry = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val source = entry["source_session_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val turn = entry["source_turn_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (source.isBlank() || turn.isBlank()) null else source to turn
        }.toSet()
        return facts.filter { fact ->
            val factSessionId = fact["source_session_id"]?.toString().orEmpty()
            val factTurnId = fact["source_turn_id"]?.toString().orEmpty()
            factSessionId.isBlank() ||
                factSessionId == currentSessionId ||
                (factSessionId to factTurnId) in allowedPairs
        }
    }

    private fun loadKnowledgeContext(
        session: JsonObject,
        worldFacts: List<Map<String, Any?>>,
        query: String,
        participants: List<String>,
    ): List<Map<String, Any?>> {
        val ledger = session["consistency_monitor"]?.jsonObject
            ?.get("knowledge_ledger")?.jsonArray.orEmpty()
            .mapNotNull { raw ->
                val item = runCatching { raw.jsonObject }.getOrNull() ?: return@mapNotNull null
                val fact = (item["fact"] ?: item["summary"] ?: item["secret"])
                    ?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (fact.isBlank()) return@mapNotNull null
                mapOf<String, Any?>(
                    "fact" to trimText(fact, 240),
                    "holders" to (item["holders"] ?: item["knowers"] ?: JsonArray(emptyList()))
                        .let { jsonValueToAny(it) },
                    "visibility" to (item["visibility"]?.jsonPrimitive?.contentOrNull ?: "scene"),
                    "source" to "consistency",
                    "locked" to true,
                )
            }
        val facts = worldFacts.mapNotNull { item ->
            val fact = item["summary"]?.toString()?.trim().orEmpty()
            if (fact.isBlank()) return@mapNotNull null
            mapOf<String, Any?>(
                "fact" to trimText(fact, 240),
                "holders" to (item["characters"] ?: emptyList<String>()),
                "visibility" to "public",
                "source" to "world_memory",
                "category" to (item["category"] ?: "event"),
                "locked" to (item["locked"] == true),
            )
        }
        val queryTokens = query.lowercase().split(Regex("\\s+"))
            .flatMap { token -> if (token.length > 1) listOf(token) else emptyList() }
        val candidates = (ledger + facts).distinctBy { it["fact"]?.toString()?.lowercase() }
        return candidates.map { item ->
            val fact = item["fact"]?.toString().orEmpty()
            val holders = (item["holders"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }
                ?: emptyList()
            val score = queryTokens.count { fact.lowercase().contains(it) } * 2 +
                holders.count { it in participants }
            score to item
        }.sortedWith(compareByDescending<Pair<Int, Map<String, Any?>>> { it.first }
            .thenByDescending { it.second["locked"] == true })
            .take(12)
            .map { it.second }
    }

    private fun buildOriginalSourceContext(
        runManifest: JsonObject,
        message: String,
        participants: List<String>,
        activeParticipants: List<String>,
        sceneTerms: List<String> = emptyList(),
        rebuildIfMissing: Boolean = false,
    ): Map<String, Any?> {
        val entries = originalKnowledge.search(
            runManifest = runManifest,
            query = message,
            participants = participants,
            activeParticipants = activeParticipants,
            sceneTerms = sceneTerms,
            rebuildIfMissing = rebuildIfMissing,
            limit = 3,
        )
        return mapOf(
            "entries" to entries,
            "policy" to mapOf(
                "grounding" to "Prefer explicit source evidence over model prior knowledge.",
                "character_boundary" to "A character may assert a passage only when listed in allowed_characters. Uncertain passages are narration-only.",
                "citation" to "Use retrieved source evidence internally; do not expose source paths or indexes in replies.",
            ),
        )
    }

    /** 读取 session manifest 的 memory_ledger → controlled_memories（对齐 Python：≤20 条、text ≤500）。 */
    private fun loadControlledMemories(session: JsonObject): List<Map<String, Any?>> {
        val ledger = session["memory_ledger"]?.jsonArray ?: return emptyList()
        return ledger.mapNotNull { item ->
            val obj = item.jsonObject
            if (obj["enabled"]?.jsonPrimitive?.contentOrNull == "false") return@mapNotNull null
            val rawText = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (rawText.isEmpty()) return@mapNotNull null
            val text = if (rawText.length <= 500) rawText else rawText.take(499).trimEnd() + "…"
            mapOf(
                "memory_id" to (obj["memory_id"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "text" to text,
                "category" to (obj["category"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "story" }),
                "pinned" to (obj["pinned"]?.jsonPrimitive?.contentOrNull == "true" || obj["pinned"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true),
            )
        }.take(20)
    }

    /** 扫描已完成轮次的 responses 用于发言统计（从 session manifest 的 transcript 派生，避免每回复全量扫描 turns 目录）。 */
    private fun loadCompletedTurnRecords(session: JsonObject): List<Map<String, Any?>> {
        val transcript = session["transcript"]?.jsonArray ?: return emptyList()
        // 按 turn_id 分组（每轮含 user + N 条回复；同一 turn_id 归为一轮），取含角色回复的轮
        val byTurn = LinkedHashMap<String, MutableList<JsonElement>>()
        val order = mutableListOf<String>()
        transcript.forEach { entry ->
            val turnId = entry.jsonObject["turn_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (turnId !in byTurn) {
                byTurn[turnId] = mutableListOf()
                order.add(turnId)
            }
            byTurn.getValue(turnId).add(entry)
        }
        return order.mapNotNull { turnId ->
            val responses = byTurn.getValue(turnId).mapNotNull { entry ->
                val obj = entry.jsonObject
                val speaker = obj["speaker"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val role = obj["role"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (role == "character" && speaker.isNotEmpty()) {
                    mapOf(
                        "speaker" to speaker,
                        "message" to (obj["message"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                    )
                } else {
                    null
                }
            }
            if (responses.isEmpty()) null else mapOf("result" to mapOf("responses" to responses))
        }
    }

    /**
     * 规范化的场景进度（对齐 Python helpers.py:_canonical_scene_progress）。
     * 从 session["state"] 的 scene/presence/progression 汇总，并合并 session["scene_progress"] 覆盖。
     */
    private fun loadCanonicalSceneProgress(session: JsonObject): Map<String, Any?> {
        val state = session["state"]?.jsonObject?.let { jsonMap(it) } ?: emptyMap()
        val scene = (state["scene"] as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()
        val presence = (state["presence"] as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()
        val progression = (state["progression"] as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()
        val derived = linkedMapOf<String, Any?>(
            "present_participants" to (presence["present_participants"] ?: emptyList<Any?>()),
            "offstage_participants" to (presence["offstage_participants"] ?: emptyList<Any?>()),
            "time_hint" to (scene["time_hint"]?.toString()?.trim().orEmpty()),
            "location" to (scene["location"]?.toString()?.trim().orEmpty()),
            "atmosphere_summary" to (scene["atmosphere_summary"]?.toString()?.trim().orEmpty()),
            "progression_note" to (scene["progression_note"]?.toString()?.trim().orEmpty()),
            "should_offer_scene_shift" to (progression["should_offer_scene_shift"] ?: false),
            "scene_shift_reason" to (progression["scene_shift_reason"]?.toString()?.trim().orEmpty()),
            "turns_in_current_scene" to ((progression["turns_in_current_scene"] as? Number)?.toInt() ?: 0),
            "beat_maturity" to ((progression["beat_maturity"] as? Number)?.toInt() ?: 0),
            "world_tension_summary" to (progression["world_tension_summary"]?.toString()?.trim().orEmpty()),
            "updated_at" to listOf(
                progression["updated_at"]?.toString()?.trim(),
                presence["updated_at"]?.toString()?.trim(),
                scene["updated_at"]?.toString()?.trim(),
            ).firstOrNull { it.isNullOrEmpty().not() }.orEmpty(),
        )
        val merged = derived.toMutableMap()
        session["scene_progress"]?.jsonObject?.forEach { (key, value) ->
            merged[key] = jsonValueToAny(value)
        }
        return merged.filterValues { value ->
            when (value) {
                is String -> value.isNotEmpty()
                is List<*> -> value.isNotEmpty()
                is Boolean -> value
                is Number -> (value as? Int)?.let { it != 0 } ?: (value as? Double)?.let { it != 0.0 } ?: true
                else -> value != null
            }
        }
    }

    /** 事件信号（对齐 Python _canonical_event_signals：state.signals 或 session.event_signals）。 */
    private fun loadEventSignals(session: JsonObject): Map<String, Any?> {
        val state = session["state"]?.jsonObject?.let { jsonMap(it) } ?: emptyMap()
        val signals = (state["signals"] as? Map<*, *>)?.mapKeys { it.key.toString() }
            ?: session["event_signals"]?.jsonObject?.let { jsonMap(it) }
            ?: SceneProgressState.emptyEventSignalsState()
        return signals
    }

    /** 角色快照（对齐 Python _canonical_character_snapshots）。 */
    private fun loadCharacterSnapshots(session: JsonObject): Map<String, Any?> {
        val state = session["state"]?.jsonObject?.let { jsonMap(it) } ?: emptyMap()
        val characters = (state["characters"] as? Map<*, *>)?.mapKeys { it.key.toString() } ?: emptyMap()
        val snapshots = (characters["snapshots"] as? Map<*, *>)?.mapKeys { it.key.toString() }
            ?: session["character_snapshots"]?.jsonObject?.let { jsonMap(it) }
            ?: emptyMap()
        return snapshots
    }

    // ------------------------------------------------------------------
    // _build_turn_payload 迁移
    // ------------------------------------------------------------------

    suspend fun buildTurnPayload(
        runManifest: JsonObject,
        session: JsonObject,
        turnId: String,
        message: String,
        messageKind: String = "dialogue",
        speakerOverride: String = "",
        includeInnerThoughts: Boolean = false,
        countsCurrentInput: Boolean = true,
        generationType: WorldBookGenerationType? = null,
    ): Map<String, Any?> {
        val participants = stringList(jsonValueToAny(session["participants"]))
        val groupSettings = (session["group_settings"] as? JsonObject)?.let { raw ->
            runCatching { groupSettingsJson.decodeFromJsonElement<GroupChatSettingsDto>(raw) }.getOrNull()
        } ?: GroupChatSettingsDto()
        val mutedCharacters = (stringList(jsonValueToAny(session["muted_characters"])) + groupSettings.mutedCharacters).distinct()
        val unmutedParticipants = participants.filterNot { it in mutedCharacters }
        val mode = session["mode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "observe" }
        val controlledCharacterName = if (mode == "act") {
            session["controlled_character"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        } else {
            ""
        }
        val normalizedMessageKind = DialoguePromptRules.normalizeMessageKind(messageKind)
        val requestedSpeakerOverride = speakerOverride.trim()
        val knownPersonaNames = runManifest["artifact_index"]?.jsonObject
            ?.get("characters")?.jsonArray.orEmpty()
            .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim() }
            .filter(String::isNotBlank)
        val canonicalSpeakerOverride = requestedSpeakerOverride.takeIf(String::isNotBlank)?.let { requested ->
            knownPersonaNames.firstOrNull { it.equals(requested, ignoreCase = true) }
                ?: throw IllegalArgumentException("未知的代发人物：$requested")
        }.orEmpty()
        val speaker = if (normalizedMessageKind == "fourth_wall") {
            "作者"
        } else canonicalSpeakerOverride.ifEmpty {
            if (mode == "act") {
                controlledCharacterName
            } else if (mode == "insert") {
                (session["self_profile"]?.jsonObject?.get("display_name")?.jsonPrimitive?.contentOrNull).orEmpty()
                    .ifBlank { "你" }
            } else {
                "User"
            }
        }
        // switchScene 写的是 scene_card.fields，scene_profile 会保持旧值或空对象；
        // 旧逻辑先取 scene_profile，导致切换场景卡后生成仍是旧场景。这里优先取最新卡片字段。
        val sceneCardFields = session["scene_card"]?.let { element ->
            runCatching { element.jsonObject["fields"]?.jsonObject }.getOrNull()
        }
        val sceneCard = sceneCardFields?.takeIf { it.isNotEmpty() }?.let { jsonMap(it) }
            ?: session["scene_profile"]?.jsonObject?.takeIf { it.isNotEmpty() }?.let { jsonMap(it) }
            ?: session["scene_card"]?.jsonObject?.let { jsonMap(it) }
            ?: emptyMap()
        val selfInsert = session["self_profile"]?.jsonObject?.let { jsonMap(it) } ?: emptyMap()
        val savedNote = session.sessionAuthorNote() ?: AuthorNoteDto()
        val transcript = (session["transcript"]?.jsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it.jsonObject }
        val authorNote = if (savedNote.enabled && savedNote.interval > 1) {
            val newUserMessage = countsCurrentInput && message.isNotBlank() &&
                (requestedSpeakerOverride.isBlank() || normalizedMessageKind == "fourth_wall")
            val archivedCount = storage.archivedUserMessageCount(session)
            val userCount = archivedCount?.let {
                it.toLong() + transcript.count { entry -> entry["role"]?.jsonPrimitive?.contentOrNull == "user" } +
                    if (newUserMessage) 1 else 0
            }
            savedNote.copy(enabled = userCount != null && userCount > 0 && userCount % savedNote.interval == 0L)
        } else savedNote
        val history = transcript.map { entry ->
            mapOf(
                "speaker" to (entry["speaker"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "message" to (entry["message"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "inner_thought" to (entry["inner_thought"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "role" to (entry["role"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "turn_id" to (entry["turn_id"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                "timestamp" to (entry["timestamp"]?.jsonPrimitive?.contentOrNull.orEmpty()),
            )
        }
        val latestHistory = history.takeLast(8)

        // 场景进度（对齐 Python _canonical_scene_progress + _canonical_event_signals）
        val sceneProgress = loadCanonicalSceneProgress(session)
        val eventSignals = loadEventSignals(session)
        val snapshots = loadCharacterSnapshots(session)
        val presentParticipants = (sceneProgress["present_participants"] as? List<*>)
            ?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotEmpty() && it !in mutedCharacters } ?: emptyList()

        // 在场参与人：有 scene_progress 时以在场名单为准（对齐 Python service.py 的 active_participants）
        val activeParticipants = selectDialogueActiveParticipants(
            participants = unmutedParticipants,
            presentParticipants = presentParticipants,
            mode = mode,
            inputSpeaker = speaker,
            controlledCharacter = controlledCharacterName,
        )
        val forbiddenResponders = buildList {
            add(speaker)
            if (mode == "act") add(controlledCharacterName)
        }.map(String::trim).filter(String::isNotEmpty).distinct()
        val allowedResponders = activeParticipants.filterNot { it in forbiddenResponders }
        val mentionable = activeParticipants.filter { it != controlledCharacterName }
        val mentionTargets = extractMentionTargets(mentionable, message)

        val runId = runManifest["run_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sessionId = session["session_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val historyCount = sessionTranscriptCount(session)
        val messageCount = historyCount + if (countsCurrentInput && message.isNotBlank()) 1 else 0
        val worldBookGenerationType = generationType ?: if (!countsCurrentInput && historyCount > 0) {
            WorldBookGenerationType.Continue
        } else WorldBookGenerationType.Normal
        val worldBookTiming = WorldBookTiming(session, messageCount.toLong())
        // These sources are independent and may involve separate document reads. Load them
        // concurrently so a cold cache pays the slowest read rather than the sum of all reads.
        val contextSources = coroutineScope {
            val root = storage.getRunDirectory(runId)
            val cardFile = root / SillyTavernImport.CARD_FILE
            val loreRevision = runManifest[SillyTavernImport.REVISION_FIELD]?.jsonPrimitive?.contentOrNull.orEmpty()
            val storedCard = async(platformIoDispatcher) {
                if (storage.isFile(cardFile)) {
                    cachedFileResult(cardFile.toString(), storage.lastModifiedMillis(cardFile), loreRevision) {
                        runCatching { SillyTavernImport.parseCard(storage.readBytes(cardFile), stored = true) }.getOrNull()
                    }
                } else null
            }
            val persona = async(platformIoDispatcher) {
                buildPersonaContexts(
                    runManifest = runManifest,
                    participants = (participants + canonicalSpeakerOverride).filter(String::isNotBlank).distinct(),
                    activeParticipants = activeParticipants,
                    mode = mode,
                    controlledCharacter = controlledCharacterName,
                    snapshots = snapshots,
                    card = if (mode == "insert" && normalizedMessageKind == "dialogue" &&
                        participants.size == 1 && participants.first() in allowedResponders
                    ) storedCard.await() else null,
                    cardUser = selfInsert["display_name"]?.toString()?.trim().orEmpty().ifBlank { speaker },
                    cardUserPersona = selfInsert["scene_identity"]?.toString().orEmpty()
                        .ifBlank { selfInsert["core_identity"]?.toString().orEmpty() },
                )
            }
            val relation = async(platformIoDispatcher) {
                loadRelationExcerpt(runManifest).let { text ->
                    if (text.length <= 1200) text else text.take(1199).trimEnd() + "…"
                }
            }
            val world = async(platformIoDispatcher) {
                val nativeFacts = loadWorldFacts(runId, session)
                val worldFile = root / SillyTavernImport.WORLD_BOOK
                val card = storedCard.await()
                val standalone = if (storage.isFile(worldFile)) {
                    cachedFileResult(worldFile.toString(), storage.lastModifiedMillis(worldFile), loreRevision) {
                        runCatching {
                            Json.parseToJsonElement(storage.readText(worldFile)).jsonObject.also { SillyTavernImport.loreEntries(it) }
                        }.getOrNull()
                    }
                } else null
                val embedded = card?.let {
                    runCatching {
                        SillyTavernImport.embeddedBook(it, participants)?.also { book -> SillyTavernImport.loreEntries(book) }
                    }.getOrNull()
                }
                val libraryBooks = WorldBookLibraryService(storage).resolveActiveBooks(
                    runManifest = runManifest,
                    session = session,
                    includeGlobal = true,
                )
                val worldBookSources = buildList {
                    addAll(libraryBooks.filter { it.scopePriority < 2 })
                    embedded?.let {
                        add(
                            SillyTavernImport.WorldBookSourceInput(
                                source = SillyTavernImport.CHARACTER_SOURCE,
                                book = it,
                                embedded = true,
                                bookName = (it["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().take(120),
                                scopePriority = 2,
                            ),
                        )
                    }
                    standalone?.let {
                        add(
                            SillyTavernImport.WorldBookSourceInput(
                                source = SillyTavernImport.STANDALONE_SOURCE,
                                book = it,
                                embedded = false,
                                bookName = (it["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty().take(120),
                                scopePriority = 2,
                            ),
                        )
                    }
                    addAll(libraryBooks.filter { it.scopePriority >= 2 })
                }
                val scan = history.takeLast(SillyTavernImport.MAX_SCAN_DEPTH - 1).map { it["message"].orEmpty() } + message
                val locked = nativeFacts.filter { it["locked"] == true }
                val scanContext = if (SillyTavernImport.usesScanSources(worldBookSources.map { it.book })) {
                    val currentCard = card?.takeIf {
                        (it.data["name"] as? JsonPrimitive)?.contentOrNull.orEmpty() in participants
                    }
                    val activeProfiles = persona.await().filter { (it["name"] as? String).orEmpty() in activeParticipants }
                    val cardPrompt = activeProfiles.firstNotNullOfOrNull { it["sillytavern_card"] } as? Map<*, *>
                    fun nativeProfiles(field: String): String? = activeProfiles.asSequence()
                        .mapNotNull { (it["profile"] as? Map<*, *>)?.get(field) as? String }
                        .map { it.take(1200) }.take(8).joinToString("\n").takeIf(String::isNotBlank)
                    val sceneDescription = listOf("title", "location", "atmosphere", "opening_situation", "public_goal", "scene_drive")
                        .mapNotNull { sceneCard[it] as? String }.joinToString("\n")
                    SillyTavernImport.scanContext(
                        card = currentCard,
                        personaDescription = (selfInsert["scene_identity"] as? String).orEmpty()
                            .ifBlank { (selfInsert["core_identity"] as? String).orEmpty() },
                        scenario = sceneDescription,
                        characterDescription = cardPrompt?.get("description") as? String
                            ?: if (currentCard == null) nativeProfiles("core_identity") else null,
                        characterPersonality = cardPrompt?.get("personality") as? String
                            ?: if (currentCard == null) nativeProfiles("temperament_type") else null,
                        cardScenario = cardPrompt?.get("scenario") as? String,
                        user = (selfInsert["display_name"] as? String).orEmpty().ifBlank { speaker },
                    )
                } else emptyMap()
                val activeFilterNames = activeParticipants.ifEmpty { participants }.toSet()
                val characterFilterContext = SillyTavernImport.WorldBookCharacterFilterContext(
                    names = activeFilterNames,
                    tags = card?.takeIf {
                        (it.data["name"] as? JsonPrimitive)?.contentOrNull?.trim() in activeFilterNames
                    }?.let { SillyTavernImport.cardMetadata(it).tags.toSet() }.orEmpty(),
                )
                val matches = SillyTavernImport.evaluateBookSources(
                    sources = worldBookSources,
                    messages = scan,
                    availableSlots = DialoguePromptRules.WORLD_FACT_LIMIT - locked.size,
                    collectDiagnostics = false,
                    probabilitySeed = "$runId\u0000$sessionId\u0000$turnId",
                    messageCount = messageCount,
                    timing = worldBookTiming,
                    generationType = worldBookGenerationType,
                    scanContext = scanContext,
                    characterContext = characterFilterContext,
                ).filter { authorNote.enabled || it.position?.isAuthorNote != true }
                val lore = matches.filterNot {
                    it.position == WorldBookInjectionPosition.Outlet || it.position?.isAuthorNote == true
                }.map {
                    mapOf(
                        "category" to "sillytavern_lore",
                        "summary" to it.excerpt,
                        "world_book_position" to it.position,
                        "world_book_depth" to it.injectionDepth,
                        "ignore_budget" to it.ignoreBudget,
                    )
                }
                (locked + lore + nativeFacts.filter { it["locked"] != true }) to matches
            }
            val original = async(platformIoDispatcher) {
                buildOriginalSourceContext(
                    runManifest = runManifest,
                    message = message,
                    participants = participants,
                    activeParticipants = activeParticipants,
                    sceneTerms = listOf(sceneProgress["location"], sceneProgress["progression_note"])
                        .filterNotNull()
                        .map { it.toString() },
                )
            }
            val memories = async(platformIoDispatcher) {
                longTermMemory.search(
                    runId = runId,
                    sessionId = sessionId,
                    query = listOf(message, sceneProgress["location"], sceneProgress["progression_note"])
                        .filterNotNull().joinToString(" "),
                    limit = 3,
                    currentTurnId = turnId,
                )
            }
            val (worldFacts, worldBookMatches) = world.await()
            val card = storedCard.await()
            val cardName = (card?.data?.get("name") as? JsonPrimitive)?.contentOrNull?.trim()
            val cardRegexScripts = card?.takeIf { cardName in participants }
                ?.let { SillyTavernImport.cardRegexScripts(it.data) }.orEmpty()
            val cardTalkativeness = card?.takeIf { cardName != null && cardName in participants }
                ?.let { SillyTavernImport.cardTalkativeness(it.data) }
                ?.let { value -> mapOf(cardName!! to value) }
                .orEmpty()
            TurnContextSources(
                personaContexts = persona.await(),
                relationExcerpt = relation.await(),
                worldFacts = worldFacts,
                worldBookMatches = worldBookMatches,
                originalSourceContext = original.await(),
                retrievedMemories = memories.await(),
                regexScripts = cardRegexScripts,
                cardTalkativeness = cardTalkativeness,
            )
        }
        val cardPrompt = contextSources.personaContexts.firstNotNullOfOrNull { it["sillytavern_card"] } as? Map<*, *>
        val macroUser = (selfInsert["display_name"] as? String)?.trim().orEmpty().ifBlank { speaker }
        val macroCharacter = cardPrompt?.get("name")?.toString()?.trim().orEmpty()
            .ifBlank { participants.singleOrNull() ?: allowedResponders.singleOrNull() ?: activeParticipants.singleOrNull().orEmpty() }
        val macroContext = SillyTavernMacroContext(
            character = macroCharacter,
            user = macroUser,
            persona = (selfInsert["scene_identity"] as? String).orEmpty()
                .ifBlank { (selfInsert["core_identity"] as? String).orEmpty() },
            description = cardPrompt?.get("description")?.toString().orEmpty(),
            personality = cardPrompt?.get("personality")?.toString().orEmpty(),
            scenario = cardPrompt?.get("scenario")?.toString().orEmpty(),
            charVersion = cardPrompt?.get("character_version")?.toString().orEmpty(),
            creatorNotes = cardPrompt?.get("creator_notes")?.toString().orEmpty(),
            charDepthPrompt = cardPrompt?.get("depth_prompt")?.toString().orEmpty(),
            group = participants.joinToString(", "),
            groupNotMuted = unmutedParticipants.joinToString(", "),
            notChar = if (participants.size <= 1) macroUser else {
                (participants.filterNot { it == macroCharacter } + macroUser).distinct().joinToString(", ")
            },
            lastMessage = history.lastOrNull { !it["message"].isNullOrBlank() }?.get("message").orEmpty(),
            lastUserMessage = history.lastOrNull {
                it["role"] == "user" && !it["message"].isNullOrBlank()
            }?.get("message").orEmpty(),
            lastCharMessage = history.lastOrNull {
                (it["role"] == "character" || it["role"] == "assistant") && !it["message"].isNullOrBlank()
            }?.get("message").orEmpty(),
            randomSeed = "$runId\u0000$sessionId\u0000$turnId",
            pickSeed = "$runId\u0000$sessionId",
        )
        val cardRegexScripts = contextSources.regexScripts
        val effectiveMessage = if (
            countsCurrentInput &&
            canonicalSpeakerOverride.isBlank() &&
            normalizedMessageKind != "fourth_wall" &&
            cardRegexScripts.isNotEmpty()
        ) {
            applySillyTavernRegexScripts(
                rawString = message,
                scripts = cardRegexScripts,
                placement = SillyTavernRegexPlacement.USER_INPUT,
                macroContext = macroContext,
            )
        } else message
        fun formatLoreExcerpt(
            raw: String,
            position: WorldBookInjectionPosition?,
            injectionDepth: Int?,
        ): String {
            val expanded = expandSillyTavernMacros(raw, macroContext)
            if (cardRegexScripts.isEmpty()) return expanded
            val loreDepth = if (position == WorldBookInjectionPosition.AtDepth) (injectionDepth ?: 4) else null
            return applySillyTavernRegexScripts(
                rawString = expanded,
                scripts = cardRegexScripts,
                placement = SillyTavernRegexPlacement.WORLD_INFO,
                macroContext = macroContext,
                isPrompt = true,
                depth = loreDepth,
            )
        }
        val referencedOutlets = referencedSillyTavernOutlets(cardPrompt)
        val rawInjectedLore = contextSources.worldBookMatches.filter { match ->
            match.position != WorldBookInjectionPosition.Outlet || match.outletName?.let { it in referencedOutlets } == true
        }
        val injectedLore = rawInjectedLore.map { match ->
            match.copy(excerpt = formatLoreExcerpt(match.excerpt, match.position, match.injectionDepth))
        }
        val personaContexts = contextSources.personaContexts.map { it - "sillytavern_card" }
        val relationExcerpt = contextSources.relationExcerpt
        val worldFacts = contextSources.worldFacts.map { fact ->
            if (fact["category"] == "sillytavern_lore") {
                val summary = fact["summary"]?.toString().orEmpty()
                val position = fact["world_book_position"] as? WorldBookInjectionPosition
                val depth = (fact["world_book_depth"] as? Number)?.toInt()
                fact + ("summary" to formatLoreExcerpt(summary, position, depth))
            } else fact
        }
        val knowledgeContext = loadKnowledgeContext(
            session = session,
            worldFacts = worldFacts.filter { it["world_book_position"] == null },
            query = message,
            participants = participants,
        )
        val originalSourceContext = contextSources.originalSourceContext
        val retrievedMemories = contextSources.retrievedMemories
        val promptSummaries = projections?.freshPromptSummaries(runId, sessionId)
        val memoryContext = mapOf(
            "session_summary" to (promptSummaries?.first ?: emptyMap<String, Any?>()),
            "archived_summary" to (promptSummaries?.second ?: emptyMap<String, Any?>()),
            "controlled_memories" to loadControlledMemories(session),
            "world_facts" to worldFacts,
            "retrieved_memories" to retrievedMemories,
            "scene_progress" to sceneProgress,
            "relation_delta" to emptyMap<String, Any?>(),
            "character_snapshots" to snapshots,
            "event_signals" to SceneProgressState.buildSessionEventExcerpt(eventSignals),
        )

        val responseLimitHint = run {
            if (groupSettings.activationStrategy == GroupActivationStrategy.Manual && normalizedMessageKind == "dialogue") {
                if (mentionTargets.isNotEmpty()) mentionTargets.size else 1
            } else {
                var limit = if (normalizedMessageKind == "plot" || normalizedMessageKind == "fourth_wall") 3 else 2
                val required = mentionTargets.size + (if (normalizedMessageKind == "plot") 1 else 0)
                if (required > 0) limit = maxOf(limit, required)
                limit
            }
        }
        val responseCountRule = when (normalizedMessageKind) {
            "plot" -> {
                val characterReplyLimit = maxOf(0, responseLimitHint - 1)
                "Return exactly one concrete scene-level beat first as 场景提示 or 旁白" +
                    (if (characterReplyLimit > 0) ", followed by 1-$characterReplyLimit present-character reactions." else ".")
            }
            "fourth_wall" -> {
                "Return 1-$responseLimitHint in-character replies. " +
                    "Each character may accept, question, bargain, resist, or refuse; they may address 作者 directly."
            }
            else -> {
                "Return 1-$responseLimitHint in-world replies. " +
                    "Let only characters who are currently present respond; do not force every participant to speak each turn."
            }
        }
        val instructions = mapOf(
            "mode" to mode,
            "generation_goal" to (
                if (normalizedMessageKind == "fourth_wall") {
                    "Let the cast respond to the author as living characters, not as obedient plot pieces. " +
                        "A response may obey, push back, negotiate, question the author, or refuse."
                } else if (normalizedMessageKind == "plot") {
                    "Materially advance the story while keeping every reply faithful to the persona bundle, relationship context, and scene mode."
                } else {
                    "Keep every reply faithful to the persona bundle, relationship context, and scene mode."
                }
                ),
            "mode_rule" to DialoguePromptRules.modeRule(mode, normalizedMessageKind, controlledCharacterName),
            "speaker_rule" to DialoguePromptRules.speakerRule(mode, session.toPayloadMap(), normalizedMessageKind),
            "forbidden_speaker_rule" to (
                "RESPONDER CONTRACT: eligible responders are ${allowedResponders.joinToString(", ").ifBlank { "none" }}. " +
                    "Never output a response object for ${forbiddenResponders.joinToString(", ").ifBlank { "the user" }}; " +
                    "these identities belong to the user side of the conversation. " +
                    "The full participants/persona context is background context, not permission to speak."
                ),
            "response_style" to DialoguePromptRules.responseStyleRule(mode, normalizedMessageKind, controlledCharacterName),
            "scene_rule" to DialoguePromptRules.sceneRule(sceneCard),
            "progression_rule" to DialoguePromptRules.sceneProgressRule(sceneProgress),
            "plot_progression_contract" to DialoguePromptRules.plotProgressionContract(normalizedMessageKind, sceneProgress),
            "response_count_rule" to responseCountRule,
            "mention_rule" to (
                if (mentionTargets.isNotEmpty()) {
                    "The user directly addressed ${mentionTargets.joinToString(", ")} with @. Every mentioned character is present and must reply in this turn before optional unmentioned cast members."
                } else {
                    ""
                }
                ),
            "temporary_npc_rule" to (
                "When the scene genuinely needs a brief third-party intervention, you may introduce one named temporary NPC and give them a short in-character reply. " +
                    "Use a specific role-bearing name such as '店小二' or '巡夜人'; do not invent a protagonist, secret backstory, or a second NPC. " +
                    "Once introduced, that NPC remains available for later in-scene interaction until they leave."
                ),
        )

        val completedTurns = loadCompletedTurnRecords(session)
        val speakerActivity = buildSpeakerActivity(participants, completedTurns)
        val lastAiSpeaker = history.asReversed().firstOrNull { entry ->
            entry["role"] in setOf("character", "assistant") && entry["speaker"].orEmpty().isNotBlank()
        }?.get("speaker")?.trim()
        val spokenSinceLastUser = buildSet {
            for (entry in history.asReversed()) {
                if (entry["role"] == "user") break
                if (entry["role"] in setOf("character", "assistant")) {
                    entry["speaker"]?.trim()?.takeIf(String::isNotBlank)?.let(::add)
                }
            }
        }
        val talkativeness = buildMap {
            putAll(contextSources.cardTalkativeness)
            putAll(groupSettings.talkativeness)
        }
        val speakerPlan = buildSpeakerPlan(
            activity = speakerActivity,
            activeParticipants = activeParticipants,
            message = effectiveMessage,
            mode = mode,
            inputSpeaker = speaker,
            controlledCharacter = controlledCharacterName,
            messageKind = normalizedMessageKind,
            responseLimit = responseLimitHint,
            groupSettings = groupSettings,
            talkativeness = talkativeness,
            lastAiSpeaker = lastAiSpeaker,
            spokenSinceLastUser = spokenSinceLastUser,
            randomSeed = "$runId\u0000$sessionId\u0000$turnId\u0000group",
        )
        val instructionsWithGroupChat = instructions.toMutableMap()
        instructionsWithGroupChat["group_chat_rule"] = speakerPlan["rule"]?.toString()?.trim().orEmpty()
        val pluginEnhancerRules = (session["plugin_enhancer_directives"]?.jsonObject ?: JsonObject(emptyMap()))
            .mapNotNull { (_, value) -> value.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
        val pluginRuleDirectives = (session["plugin_rule_directives"]?.jsonObject ?: JsonObject(emptyMap()))
            .mapNotNull { (_, value) -> value.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
        val pluginDirectives = pluginEnhancerRules + pluginRuleDirectives
        if (pluginDirectives.isNotEmpty()) {
            instructionsWithGroupChat["plugin_enhancer_rule"] = pluginDirectives.joinToString("\n")
        }
        val responderHints = DialoguePromptRules.responderHints(
            mode, activeParticipants, speaker, normalizedMessageKind, controlledCharacterName,
        )
        val mergedResponderHints = applyPlanToHints(responderHints, speakerPlan)

        val expectedResponses: List<Any?> = when (normalizedMessageKind) {
            "plot" -> listOf(
                mapOf("speaker" to "场景提示", "message" to "A concrete event or state change happening now."),
                mapOf(
                    "speaker" to "CharacterName",
                    "message" to "An in-character reaction with a next hook.",
                    "inner_thought" to (if (includeInnerThoughts) "What the character thinks but does not say." else null),
                ).filterValues { it != null },
            )
            "fourth_wall" -> listOf(
                mapOf(
                    "speaker" to "CharacterName",
                    "message" to "An in-character reply that may obey, question, bargain, resist, or refuse the author.",
                    "inner_thought" to (if (includeInnerThoughts) "What the character thinks but does not say." else null),
                ).filterValues { it != null },
            )
            else -> listOf(
                mapOf(
                    "speaker" to "CharacterName",
                    "message" to "...",
                    "inner_thought" to (if (includeInnerThoughts) "What the character thinks but does not say." else null),
                ).filterValues { it != null },
            )
        }
        // 与 turn_system.json_only_rule 一致：NDJSON 逐行对象，不能再用 responses 包装。
        val expectedOutput = mapOf(
            "format" to "ndjson",
            "example" to ndjsonExample(expectedResponses),
        )
        val outputRule = (
            if (normalizedMessageKind == "fourth_wall") {
                "Return only in-character replies that may address the author directly. " +
                    "Do not force obedience; resistance, questions, bargaining, and refusal are valid. " +
                    "Do not add a standalone scene beat unless a concrete physical action is required. "
            } else if (normalizedMessageKind == "plot") {
                "Return the required scene-level beat first, then in-world character reactions. " +
                    "The scene beat must materially change the situation; do not use it for a minor gesture or a summary of existing dialogue. "
            } else {
                "Return only in-world character replies. " +
                    "Do not split obvious small actions into standalone narration; keep them inside the speaking character's line with brief parenthetical action. "
            }
            ) + "Return NDJSON, one complete reply object per line, with no enclosing array or object. Do not explain the workflow or mention prompts."

        return mapOf(
            "kind" to "zaomeng_dialogue_turn",
            "include_inner_thoughts" to includeInnerThoughts,
            "run_id" to runId,
            "session_id" to sessionId,
            "turn_id" to turnId,
            "mode" to mode,
            "input" to mapOf(
                "speaker" to speaker,
                "message" to effectiveMessage,
                "message_kind" to normalizedMessageKind,
                "participants" to participants,
                "active_participants" to activeParticipants,
                "allowed_responders" to allowedResponders,
                "forbidden_responders" to forbiddenResponders,
                "mention_targets" to mentionTargets,
                "controlled_character" to controlledCharacterName,
                "scene_card" to sceneCard,
                "scene_progress" to sceneProgress,
                "character_snapshots" to snapshots,
                "self_insert" to selfInsert,
            ),
            "history" to latestHistory,
            "scene_card" to sceneCard,
            "memory_context" to memoryContext,
            "world_book_matches" to injectedLore,
            WorldBookTiming.DELTA to worldBookTiming.finish(rawInjectedLore),
            "original_source_context" to originalSourceContext,
            "knowledge_context" to knowledgeContext,
            "scene_progress" to sceneProgress,
            "persona_contexts" to personaContexts,
            "sillytavern_card" to cardPrompt,
            "sillytavern_macro_context" to macroContext,
            "sillytavern_regex_scripts" to cardRegexScripts,
            "author_note" to authorNote,
            "relation_context" to mapOf(
                "graph" to jsonMap(runManifest["artifact_index"]?.jsonObject?.get("relation_graph")?.jsonObject),
                "relations_excerpt" to relationExcerpt,
            ),
            "instructions" to instructionsWithGroupChat,
            "responder_hints" to mergedResponderHints,
            "speaker_activity" to speakerActivity,
            "speaker_plan" to speakerPlan,
            "host_action" to mapOf(
                "expected_output" to expectedOutput,
                "response_limit_hint" to responseLimitHint,
                "output_rule" to outputRule,
            ),
            "host_prompt_brief" to DialoguePromptRules.hostPromptBrief(
                mode, speaker, participants, normalizedMessageKind, controlledCharacterName,
            ),
        )
    }

    // ------------------------------------------------------------------
    // suggestion / association / director payload（service.py:2056-2187）
    // ------------------------------------------------------------------

    suspend fun buildSuggestionPayload(
        runManifest: JsonObject,
        session: JsonObject,
        seedText: String = "",
        direction: String = "",
        speakerOverride: String = "",
        generationType: WorldBookGenerationType = WorldBookGenerationType.Impersonate,
    ): Map<String, Any?> {
        val payload = buildTurnPayload(
            runManifest = runManifest,
            session = session,
            turnId = "suggest-${randomUuid().replace("-", "").take(8)}",
            message = seedText,
            speakerOverride = speakerOverride,
            countsCurrentInput = false,
            generationType = generationType,
        ).toMutableMap()
        val mode = payload["mode"]?.toString()?.trim().orEmpty().ifBlank { "observe" }
        val speaker = (payload["input"] as? Map<*, *>)?.mapKeys { it.key.toString() }?.get("speaker")?.toString()?.trim().orEmpty()
        val participants = stringList((payload["input"] as? Map<*, *>)?.mapKeys { it.key.toString() }?.get("participants"))
        payload["kind"] = "zaomeng_dialogue_suggestion"
        val selectedDirection = direction.trim()
        if (selectedDirection.isNotEmpty()) {
            payload["selected_direction"] = selectedDirection
        }
        val sceneProgress = mapValue(payload["scene_progress"])
        val sessionSummary = mapValue(mapValue(payload["memory_context"])["session_summary"])
        val personaContexts = ((payload["persona_contexts"] as? List<*>) ?: emptyList<Any?>())
            .mapNotNull { (it as? Map<*, *>)?.mapKeys { key -> key.toString() } }
        val sessionMap = jsonMap(session)
        val requestedSpeaker = speakerOverride.trim()
        payload["user_persona"] = if (requestedSpeaker.isNotEmpty()) {
            val matched = personaContexts.firstOrNull {
                it["name"]?.toString()?.equals(requestedSpeaker, ignoreCase = true) == true
            }.orEmpty()
            mapOf(
                "mode" to "proxy_character",
                "speaker" to requestedSpeaker,
                "source" to "plugin_selected_persona",
                "must_follow" to "Write exactly as $requestedSpeaker would respond to the latest other character in the scene.",
                "profile" to (matched["profile"] ?: emptyMap<Any?, Any?>()),
                "preview" to (matched["preview"] ?: emptyMap<Any?, Any?>()),
                "scene_card" to (sessionMap["scene_card"] ?: emptyMap<Any?, Any?>()),
            )
        } else {
            DialoguePromptRules.buildUserSuggestionPersona(
                mode, sessionMap, personaContexts, sceneProgress, sessionSummary,
            )
        }
        payload["instructions"] = mapOf(
            "mode" to mode,
            "generation_goal" to if (requestedSpeaker.isNotEmpty()) {
                "Draft one complete, natural line spoken specifically by $requestedSpeaker. " +
                    "It must directly respond to the latest utterance from another character in history, " +
                    "not reply to the controlled character or imitate the latest speaker."
            } else {
                "Draft one complete, natural, directly sendable next user message that fits the current scene, " +
                    "relationships, and persona voices. Use one to three sentences when the selected direction needs room to land."
            },
            "mode_rule" to if (requestedSpeaker.isNotEmpty()) {
                "This is a proxy-character draft. Ignore the session's controlled character as the draft identity."
            } else {
                DialoguePromptRules.suggestionModeRule(mode)
            },
            "speaker_rule" to if (requestedSpeaker.isNotEmpty()) {
                "The draft speaker is exactly $requestedSpeaker. Preserve that character's identity, voice, knowledge boundary, and relationships."
            } else {
                DialoguePromptRules.speakerRule(mode, sessionMap)
            },
            "response_style" to if (requestedSpeaker.isNotEmpty()) {
                "Prefer one concise in-character reply that naturally answers the latest other character's words."
            } else {
                DialoguePromptRules.suggestionStyleRule(mode)
            },
        )
        if (requestedSpeaker.isNotEmpty()) payload["requested_speaker"] = requestedSpeaker
        payload["host_action"] = mapOf(
            "expected_output" to mapOf("suggestion" to "一段完整、可直接发送的文案"),
            "output_rule" to "Keep it complete, in-scene, directly sendable, and never explanatory.",
        )
        payload["host_prompt_brief"] = DialoguePromptRules.hostSuggestionPromptBrief(mode, speaker, participants, sceneProgress)
        return payload
    }

    suspend fun buildAssociationPayload(
        runManifest: JsonObject,
        session: JsonObject,
        optionCount: Int = 3,
    ): Map<String, Any?> {
        val payload = buildSuggestionPayload(runManifest, session, generationType = WorldBookGenerationType.Quiet).toMutableMap()
        val count = optionCount.coerceIn(2, 4)
        payload["kind"] = "zaomeng_dialogue_associations"
        payload["latest_exchange"] = buildLatestExchange(session)
        payload["instructions"] = mapOf(
            "generation_goal" to "Propose distinct user-facing next directions that continue directly from " +
                "the completed latest exchange. Treat older scene and relationship context " +
                "as background only.",
            "option_count" to count,
        )
        payload["host_action"] = mapOf(
            "expected_output" to mapOf(
                "options" to listOf(
                    mapOf(
                        "label" to "4-10字的推进选项",
                        "direction" to "供下一步代写使用的明确剧情方向",
                        "suggestion" to "一至三句可直接发送的成品文案",
                        "anchor_speaker" to "该方向所依据的最新回复角色",
                        "anchor_quote" to "从该角色最新回复中原样摘录的4-20字",
                    )
                ),
            ),
            "output_rule" to "Return exactly the requested number of options as JSON. " +
                "Every option must cite an exact anchor from the latest replies. " +
                "Never present a completed event as a future direction or invent a new fact.",
        )
        return payload
    }

    suspend fun buildDirectorPayload(
        runManifest: JsonObject,
        session: JsonObject,
        goal: String,
        action: String = "advance",
        optionCount: Int = 3,
    ): Map<String, Any?> {
        val normalizedGoal = DialoguePromptRules.trimSummaryText(goal.trim(), 240)
        if (normalizedGoal.isEmpty()) throw IllegalArgumentException("请先填写导演目标。")
        val normalizedAction = action.trim().lowercase()
        if (normalizedAction !in setOf("advance", "slow_emotion", "conflict", "viewpoint", "fourth_wall")) {
            throw IllegalArgumentException("不支持的导演操作。")
        }
        val payload = buildSuggestionPayload(runManifest, session, generationType = WorldBookGenerationType.Quiet).toMutableMap()
        payload["kind"] = "zaomeng_dialogue_director_options"
        payload["director_goal"] = normalizedGoal
        payload["director_action"] = normalizedAction
        payload["option_count"] = optionCount.coerceIn(2, 4)
        payload["latest_exchange"] = buildLatestExchange(session)
        return payload
    }

    fun buildLatestExchange(session: JsonObject): Map<String, Any?> {
        val transcript = (session["transcript"]?.jsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it.jsonObject }
            .filter { it["message"]?.jsonPrimitive?.contentOrNull?.isNotEmpty() == true }
        val mode = session["mode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "observe" }
        val anchorRoles = if (mode in setOf("act", "insert")) setOf("user") else setOf("director")
        var anchorIndex = -1
        for (index in transcript.indices.reversed()) {
            val role = transcript[index]["role"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (role in anchorRoles) {
                anchorIndex = index
                break
            }
        }
        val userTurn: Map<String, Any?>
        val replies: List<Map<String, Any?>>
        if (anchorIndex >= 0) {
            val exchange = transcript.drop(anchorIndex)
            userTurn = jsonMap(exchange.firstOrNull())
            replies = exchange.drop(1).map { jsonMap(it) }
        } else {
            userTurn = emptyMap()
            replies = transcript.takeLast(4).map { jsonMap(it) }
        }
        val trimmedReplies = if (replies.size > 6) replies.takeLast(6) else replies
        val participants = stringList(jsonValueToAny(session["participants"]))
        val present = participants
        return mapOf(
            "status" to "completed",
            "user_turn" to userTurn,
            "replies" to trimmedReplies,
            "latest_reply" to (trimmedReplies.lastOrNull() ?: emptyMap<String, Any?>()),
            "speakers_who_just_replied" to trimmedReplies
                .mapNotNull { it["speaker"]?.toString()?.trim() }.filter { it.isNotEmpty() },
            "present_participants" to present,
            "offstage_participants" to emptyList<Any?>(),
        )
    }

    // ------------------------------------------------------------------
    // 一致性审校 payload（service.py build_consistency_review_payload）
    // ------------------------------------------------------------------

    fun buildConsistencyReviewPayload(
        runManifest: JsonObject,
        session: JsonObject,
        responses: List<Map<String, Any?>>,
    ): Map<String, Any?> {
        val participants = stringList(jsonValueToAny(session["participants"]))
        val history = (session["transcript"]?.jsonArray ?: JsonArray(emptyList()))
            .mapNotNull { it.jsonObject }.takeLast(8).map { jsonMap(it) }
        val latestUserMessage = history.asReversed()
            .firstOrNull { it["role"]?.toString() == "user" }
            ?.get("message")?.toString().orEmpty()
        val sceneProgress = loadCanonicalSceneProgress(session)
        return mapOf(
            "mode" to (session["mode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()),
            "participants" to participants,
            "scene_progress" to sceneProgress,
            "persona_contexts" to emptyList<Any?>(),
            "relation_context" to emptyMap<String, Any?>(),
            "original_source_context" to buildOriginalSourceContext(
                runManifest = runManifest,
                message = latestUserMessage,
                participants = participants,
                activeParticipants = participants,
                sceneTerms = listOf(sceneProgress["location"], sceneProgress["progression_note"])
                    .filterNotNull()
                    .map { it.toString() },
            ),
            "knowledge_context" to loadKnowledgeContext(
                session = session,
                worldFacts = loadWorldFacts(
                    runManifest["run_id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    session,
                ),
                query = "",
                participants = participants,
            ),
            "history" to history,
            "input" to emptyMap<String, Any?>(),
            "responses" to responses,
            "deterministic_report" to emptyMap<String, Any?>(),
        )
    }

    private fun JsonObject.toPayloadMap(): Map<String, Any?> = jsonMap(this)
}

internal fun selectDialogueActiveParticipants(
    participants: List<String>,
    presentParticipants: List<String>,
    mode: String,
    inputSpeaker: String,
    controlledCharacter: String,
): List<String> {
    val configured = participants.map(String::trim).filter(String::isNotEmpty).distinct()
    val present = presentParticipants.map(String::trim).filter(String::isNotEmpty).distinct()
    val source = present.ifEmpty { configured }
    if (mode != "act") return source

    val forbidden = setOf(inputSpeaker.trim(), controlledCharacter.trim()).filter(String::isNotEmpty).toSet()
    val active = source.filterNot { it in forbidden }
    // A stale presence snapshot must never re-add the user-controlled character.
    // Fall back to other configured participants, or keep the responder list empty.
    return active.ifEmpty { configured.filterNot { it in forbidden } }
}

internal fun eligibleDialogueResponders(
    activeParticipants: List<String>,
    mode: String,
    inputSpeaker: String,
    controlledCharacter: String,
): List<String> {
    val forbidden = if (mode == "act") {
        setOf(inputSpeaker.trim(), controlledCharacter.trim()).filter(String::isNotEmpty).toSet()
    } else {
        emptySet()
    }
    return activeParticipants.map(String::trim)
        .filter(String::isNotEmpty)
        .filterNot { it in forbidden }
        .distinct()
}
