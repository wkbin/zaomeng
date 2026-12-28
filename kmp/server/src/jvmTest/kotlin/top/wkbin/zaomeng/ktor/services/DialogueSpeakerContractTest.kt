package top.wkbin.zaomeng.ktor.services

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import top.wkbin.zaomeng.data.api.GroupActivationStrategy
import top.wkbin.zaomeng.data.api.GroupChatSettingsDto
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DialogueSpeakerContractTest {
    @Test
    fun `proxy character becomes suggestion speaker and keeps own persona`() = runBlocking {
        val directory = createTempDirectory("proxy-speaker")
        try {
            val storage = StorageService(directory.toString().toPath())
            val runManifest = buildJsonObject {
                put("run_id", "run")
                put("artifact_index", buildJsonObject {
                    put("characters", buildJsonArray {
                        add(buildJsonObject { put("name", "武松") })
                        add(buildJsonObject { put("name", "潘金莲") })
                        add(buildJsonObject { put("name", "西门庆") })
                    })
                })
            }
            val session = buildJsonObject {
                put("session_id", "session")
                put("mode", "act")
                put("controlled_character", "武松")
                put("participants", buildJsonArray {
                    add(JsonPrimitive("武松"))
                    add(JsonPrimitive("潘金莲"))
                })
                put("transcript", buildJsonArray {
                    add(buildJsonObject {
                        put("speaker", "潘金莲")
                        put("message", "叔叔请坐，我去温些酒来。")
                        put("role", "character")
                    })
                })
            }

            val turnPayload = DialoguePayloadBuilder(storage).buildTurnPayload(
                runManifest = runManifest,
                session = session,
                turnId = "turn",
                message = "请坐。",
            )
            val action = turnPayload["host_action"] as Map<*, *>
            val expectedOutput = action["expected_output"] as Map<*, *>
            assertEquals("ndjson", expectedOutput["format"])
            assertTrue(action["output_rule"].toString().contains("one complete reply object per line"))
            assertFalse(action["output_rule"].toString().contains("field is responses"))

            val payload = DialoguePayloadBuilder(storage).buildSuggestionPayload(
                runManifest = runManifest,
                session = session,
                speakerOverride = "西门庆",
            )
            val input = payload["input"] as Map<*, *>
            val persona = payload["user_persona"] as Map<*, *>

            assertEquals("西门庆", input["speaker"])
            assertEquals(listOf("潘金莲"), input["allowed_responders"])
            assertEquals("西门庆", persona["speaker"])
            assertEquals("proxy_character", persona["mode"])
            assertTrue((payload["persona_contexts"] as List<*>).any {
                (it as? Map<*, *>)?.get("name") == "西门庆"
            })
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `unknown proxy speaker is rejected`() = runBlocking {
        val directory = createTempDirectory("unknown-proxy-speaker")
        try {
            val storage = StorageService(directory.toString().toPath())
            val runManifest = buildJsonObject {
                put("run_id", "run")
                put("artifact_index", buildJsonObject { put("characters", buildJsonArray { }) })
            }
            val session = buildJsonObject {
                put("session_id", "session")
                put("mode", "act")
                put("controlled_character", "武松")
            }

            kotlin.test.assertFailsWith<IllegalArgumentException> {
                DialoguePayloadBuilder(storage).buildTurnPayload(
                    runManifest = runManifest,
                    session = session,
                    turnId = "turn",
                    message = "test",
                    speakerOverride = "不存在的人物",
                )
            }
            Unit
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `active and eligible responders never restore user controlled character`() {
        val active = selectDialogueActiveParticipants(
            participants = listOf("李斌", "严晓莉"),
            presentParticipants = listOf("李斌"),
            mode = "act",
            inputSpeaker = "李斌",
            controlledCharacter = "李斌",
        )
        val eligible = eligibleDialogueResponders(
            activeParticipants = listOf("李斌") + active,
            mode = "act",
            inputSpeaker = "李斌",
            controlledCharacter = "李斌",
        )

        assertEquals(listOf("严晓莉"), active)
        assertEquals(listOf("严晓莉"), eligible)
    }

    @Test
    fun `responder hints never grant the controlled character permission to speak`() {
        listOf("user_input", "plot", "narration").forEach { kind ->
            val hints = DialoguePromptRules.responderHints(
                mode = "act",
                participants = listOf("李斌", "严晓莉"),
                speaker = "李斌",
                messageKind = kind,
                controlledCharacter = "李斌",
            )

            assertEquals(listOf("严晓莉"), hints.map { it["name"] }, "message kind: $kind")
        }
    }

    @Test
    fun `scene rules contain no permission for controlled character to react`() {
        val modeRule = DialoguePromptRules.modeRule("act", "plot", "李斌")
        val styleRule = DialoguePromptRules.responseStyleRule("act", "plot", "李斌")
        val hostBrief = DialoguePromptRules.hostPromptBrief(
            mode = "act",
            speaker = "李斌",
            participants = listOf("李斌", "严晓莉"),
            messageKind = "plot",
            controlledCharacter = "李斌",
        )

        listOf(modeRule, styleRule, hostBrief).forEach { rule ->
            assertTrue("never" in rule.lowercase())
            assertFalse("may react" in rule.lowercase())
        }
    }

    @Test
    fun `fourth wall rules allow author negotiation while keeping speaker contract`() {
        val modeRule = DialoguePromptRules.modeRule("observe", "fourth_wall")
        val speakerRule = DialoguePromptRules.speakerRule("observe", emptyMap(), "fourth_wall")
        val styleRule = DialoguePromptRules.responseStyleRule("observe", "fourth_wall")

        assertTrue("author" in modeRule.lowercase())
        assertTrue("resist" in modeRule.lowercase() || "refuse" in modeRule.lowercase())
        assertTrue("author" in speakerRule.lowercase())
        assertTrue("refuse" in styleRule.lowercase())
        assertEquals("fourth_wall", DialoguePromptRules.normalizeMessageKind("author"))
    }

    @Test
    fun `atomic session update keeps latest unmute against stale snapshot`() {
        val directory = createTempDirectory("session-control-race")
        try {
            val storage = StorageService(directory.toString().toPath())
            val runId = "run"
            val sessionId = "session"
            val file = storage.getDialogueSessionManifestFile(runId, sessionId)
            storage.writeTextAtomically(
                file,
                buildJsonObject {
                    put("session_id", sessionId)
                    put("muted_characters", JsonArray(listOf(JsonPrimitive("林黛玉"))))
                    put("turn_count", 0)
                }.toString(),
            )
            val stale = storage.loadSessionManifest(runId, sessionId)

            storage.updateSessionManifest(runId, sessionId) { current ->
                buildJsonObject {
                    current.forEach { (key, value) -> if (key != "muted_characters") put(key, value) }
                    put("muted_characters", JsonArray(emptyList()))
                }
            }
            storage.updateSessionManifest(runId, sessionId) { latest ->
                buildJsonObject {
                    stale.forEach { (key, value) -> put(key, value) }
                    latest["muted_characters"]?.let { put("muted_characters", it) }
                    put("turn_count", 1)
                }
            }

            assertEquals(
                emptyList(),
                storage.loadSessionManifest(runId, sessionId)["muted_characters"]
                    ?.let { it as JsonArray }
                    ?.map { it.toString() },
            )
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `group chat scheduling supports list pooled manual natural self response talkativeness and mutes`() = runBlocking {
        val directory = createTempDirectory("group-chat-scheduling")
        try {
            val storage = StorageService(directory.toString().toPath())
            val runId = "run-group"
            storage.writeRunManifest(runId, buildJsonObject {
                put("run_id", runId)
                put("artifact_index", buildJsonObject {
                    put("characters", buildJsonArray {
                        add(buildJsonObject { put("name", "甲") })
                        add(buildJsonObject { put("name", "乙") })
                        add(buildJsonObject { put("name", "丙") })
                    })
                })
            })
            val card = """{"spec":"chara_card_v2","data":{"name":"乙","extensions":{"talkativeness":0.95}}}"""
            storage.writeTextAtomically(storage.getRunDirectory(runId) / SillyTavernImport.CARD_FILE, card)
            val sessions = SessionManagementService(storage, DialogueService(storage))
            val created = sessions.createDialogueSession(
                runId = runId,
                mode = "observe",
                participants = listOf("甲", "乙", "丙"),
            )
            val sessionId = created["session_id"].let { (it as JsonPrimitive).content }
            val builder = DialoguePayloadBuilder(storage)

            // Record turn history: user -> character "甲" spoke last
            storage.updateSessionManifest(runId, sessionId) { current ->
                buildJsonObject {
                    current.forEach { (k, v) -> put(k, v) }
                    put("transcript", buildJsonArray {
                        add(buildJsonObject { put("speaker", "User"); put("message", "大家好"); put("role", "user") })
                        add(buildJsonObject { put("speaker", "甲"); put("message", "先看看情况"); put("role", "character") })
                    })
                }
            }
            val manifest = storage.readRunManifest(runId)!!

            // 1. Natural with allowSelfResponses=false puts 甲 after others and picks up 乙's card talkativeness (0.95)
            val naturalPayload = builder.buildTurnPayload(manifest, storage.loadSessionManifest(runId, sessionId), "t1", "继续")
            val naturalPlan = naturalPayload["speaker_plan"] as Map<*, *>
            val naturalOrder = naturalPlan["order"] as List<*>
            assertEquals("甲", naturalOrder.last())
            assertEquals("乙", naturalOrder.first())

            // 2. List strategy preserves configured participant order and filters muted members
            val listSaved = sessions.updateGroupSettings(
                runId,
                sessionId,
                GroupChatSettingsDto(
                    activationStrategy = GroupActivationStrategy.List,
                    mutedCharacters = listOf("丙", "不存在的人"),
                    talkativeness = mapOf("甲" to 0.8),
                ),
            )
            assertEquals(listOf("丙"), listSaved.mutedCharacters)
            assertEquals(listOf("丙"), storage.loadSessionManifest(runId, sessionId)["muted_characters"]?.let {
                (it as JsonArray).map { el -> (el as JsonPrimitive).content }
            })
            val listPayload = builder.buildTurnPayload(manifest, storage.loadSessionManifest(runId, sessionId), "t2", "说吧")
            val listPlan = listPayload["speaker_plan"] as Map<*, *>
            assertEquals(listOf("甲", "乙"), listPlan["order"])
            assertEquals("list", listPlan["activation_strategy"])

            // 3. Pooled strategy puts characters who have not spoken since the last user input ahead of 甲
            sessions.updateGroupSettings(
                runId,
                sessionId,
                GroupChatSettingsDto(activationStrategy = GroupActivationStrategy.Pooled, allowSelfResponses = false),
            )
            val pooledPayload = builder.buildTurnPayload(manifest, storage.loadSessionManifest(runId, sessionId), "t3", "还有谁")
            val pooledPlan = pooledPayload["speaker_plan"] as Map<*, *>
            val pooledOrder = pooledPlan["order"] as List<*>
            assertEquals("甲", pooledOrder.last())
            assertTrue(setOf("乙", "丙") == pooledOrder.take(2).toSet())

            // 4. Manual strategy restricts recommended speaker to @-mentioned target
            sessions.updateGroupSettings(
                runId,
                sessionId,
                GroupChatSettingsDto(activationStrategy = GroupActivationStrategy.Manual, allowSelfResponses = true),
            )
            val manualMentionPayload = builder.buildTurnPayload(manifest, storage.loadSessionManifest(runId, sessionId), "t4", "@丙 你怎么看")
            val manualPlan = manualMentionPayload["speaker_plan"] as Map<*, *>
            assertEquals(listOf("丙"), manualPlan["recommended_speakers"])
            assertEquals(1, manualPlan["response_limit"])
            assertEquals(true, manualPlan["allow_self_responses"])

            // 5. Rejects out-of-range talkativeness
            assertFailsWith<IllegalArgumentException> {
                sessions.updateGroupSettings(runId, sessionId, GroupChatSettingsDto(talkativeness = mapOf("甲" to 1.5)))
            }
            Unit
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `session state presence and numeric progression deserialize without extra json quotes`() = runBlocking {
        val directory = createTempDirectory("session-state-progress")
        try {
            val storage = StorageService(directory.toString().toPath())
            val runManifest = buildJsonObject {
                put("run_id", "run-state")
                put("artifact_index", buildJsonObject {
                    put("characters", buildJsonArray {
                        add(buildJsonObject { put("name", "林黛玉") })
                        add(buildJsonObject { put("name", "贾宝玉") })
                    })
                })
            }
            val session = buildJsonObject {
                put("session_id", "sess-state")
                put("mode", "observe")
                put("participants", buildJsonArray {
                    add(JsonPrimitive("林黛玉"))
                    add(JsonPrimitive("贾宝玉"))
                })
                put("state", buildJsonObject {
                    put("scene", buildJsonObject {
                        put("location", "潇湘馆")
                        put("time_hint", "")
                    })
                    put("presence", buildJsonObject {
                        put("present_participants", buildJsonArray {
                            add(JsonPrimitive("林黛玉"))
                        })
                    })
                    put("progression", buildJsonObject {
                        put("turns_in_current_scene", 4)
                        put("beat_maturity", 2)
                        put("should_offer_scene_shift", false)
                    })
                })
            }

            val payload = DialoguePayloadBuilder(storage).buildTurnPayload(
                runManifest = runManifest,
                session = session,
                turnId = "turn-1",
                message = "今日风急。",
            )
            val input = payload["input"] as Map<*, *>
            val sceneProgress = payload["scene_progress"] as Map<*, *>

            assertEquals(listOf("林黛玉"), input["allowed_responders"])
            assertEquals("潇湘馆", sceneProgress["location"])
            assertFalse(sceneProgress.containsKey("time_hint"), "blank string in state.scene must not become literal \"\"")
            assertEquals(4, sceneProgress["turns_in_current_scene"])
            assertEquals(2, sceneProgress["beat_maturity"])
            assertFalse(sceneProgress.containsKey("should_offer_scene_shift"))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
