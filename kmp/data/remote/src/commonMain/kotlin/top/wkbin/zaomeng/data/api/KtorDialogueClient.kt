package top.wkbin.zaomeng.data.api

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import top.wkbin.zaomeng.backend.BackendEndpointProvider
import top.wkbin.zaomeng.backend.BackendEndpoint
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import top.wkbin.zaomeng.client.platform.ClientLog
import top.wkbin.zaomeng.platform.PlatformStreamingResponse
import top.wkbin.zaomeng.platform.withStreamingHttpPost

class KtorDialogueClient(
    private val http: KtorHttpClientProvider,
    private val endpointProvider: BackendEndpointProvider,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 流式回复（SSE）：统一走 [withStreamingHttpPost]，Android/桌面用可随协程取消的 OkHttp 流，
     * iOS 在 Darwin `preparePost(...).execute { ... }` 作用域内增量读取，避免 0 参 `execute()` 缓冲到 EOF。
     */
    suspend fun <T> withReplyStream(
        runId: String,
        sessionId: String,
        payload: DialogueReplyRequest,
        consume: suspend (PlatformStreamingResponse) -> T,
    ): T {
        val endpoint = endpointProvider.requireKtorEndpoint()
        val url = "${endpoint.baseUrl.trimEnd('/')}/api/web/runs/${runId.encodeURLPathPart()}/dialogue/sessions/${sessionId.encodeURLPathPart()}/reply/stream"
        val requestBody = http.json.encodeToString(DialogueReplyRequest.serializer(), payload)
        val headers = buildMap {
            val token = http.bearerToken()
            if (token.isNotBlank()) {
                put(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        return withStreamingHttpPost(url = url, headers = headers, body = requestBody) { response ->
            if (response.statusCode !in 200..299) {
                val body = runCatching { response.readRemainingText() }.getOrDefault("")
                throw StreamingHttpException(
                    response.statusCode,
                    "Streaming request failed: ${response.statusCode} ${response.statusDescription}",
                    body,
                )
            }
            consume(response)
        }
    }

    // ------------------------------------------------------------------
    // 对话高级功能（对应 server DialogueAdvancedRoute）
    // ------------------------------------------------------------------

    suspend fun searchSession(runId: String, sessionId: String, query: String, limit: Int): List<ChatSearchResultDto> {
        val body = decodeObject(
            request { endpoint ->
                http.client.get(
                    "${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/search" +
                        "?q=${query.encodeURLParameter()}&limit=$limit",
                )
            },
        )
        val items = body["items"] ?: error("search response missing items")
        return runCatching { json.decodeFromJsonElement<List<ChatSearchResultDto>>(items) }
            .getOrElse { error -> ClientLog.e(TAG, "Failed to decode search items: $body", error); throw error }
    }

    suspend fun recoverSession(runId: String, sessionId: String, force: Boolean): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/recover?force=$force")
        },
    )

    suspend fun suggestReply(runId: String, sessionId: String, seedText: String, direction: String): String {
        val body = decodeObject(
            request { endpoint ->
                http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/suggest") {
                    setBody(DialogueSuggestionRequest(seedText = seedText, direction = direction))
                }
            },
        )
        return body["suggestion"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun correctLatest(runId: String, sessionId: String): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/correct-latest")
        },
    )

    suspend fun deepReview(runId: String, sessionId: String): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/deep-review")
        },
    )

    suspend fun directorOptions(runId: String, sessionId: String, goal: String, action: String): JsonObject = decodeObject(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/director-options") {
                setBody(DialogueDirectorRequest(goal = goal, action = action))
            }
        },
    )

    suspend fun getSceneTension(runId: String, sessionId: String): SceneTensionDto {
        val text = request { endpoint ->
            http.client.get("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/director/tension")
        }.bodyAsText()
        return json.decodeFromString<SceneTensionDto>(text)
    }

    suspend fun getPresetEvents(runId: String, sessionId: String, category: String? = null): List<PlotEventPresetDto> {
        val text = request { endpoint ->
            http.client.get("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/director/events") {
                if (!category.isNullOrBlank()) {
                    url.parameters.append("category", category)
                }
            }
        }.bodyAsText()
        return json.decodeFromString<List<PlotEventPresetDto>>(text)
    }

    suspend fun branchFromTurn(runId: String, sessionId: String, turnId: String): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/branch-turn") {
                setBody(BranchDialogueTurnRequest(turnId))
            }
        },
    )

    suspend fun branchFromImportedSwipe(runId: String, sessionId: String, payload: BranchImportedSwipeRequest): DialogueSessionDto =
        decodeSession(request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/branch-imported-swipe") {
                setBody(payload)
            }
        })

    suspend fun branchFromScene(runId: String, sessionId: String, sceneIndex: Int): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/branch") {
                setBody(BranchDialogueSceneRequest(sceneIndex))
            }
        },
    )

    suspend fun updateBranchMeta(
        runId: String,
        sessionId: String,
        label: String?,
        isMainline: Boolean?,
        lockedEventIds: List<String>?,
    ): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.patch("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/branch-meta") {
                setBody(UpdateDialogueBranchMetaRequest(label = label, isMainline = isMainline, lockedEventIds = lockedEventIds))
            }
        },
    )

    suspend fun setRelationLock(runId: String, sessionId: String, pairKey: String, locked: Boolean): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.put("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/relation-lock") {
                setBody(UpdateDialogueRelationLockRequest(pairKey = pairKey, locked = locked))
            }
        },
    )

    suspend fun saveMemory(
        runId: String,
        sessionId: String,
        memoryId: String,
        text: String,
        category: String,
        pinned: Boolean,
        enabled: Boolean,
    ): DialogueSessionDto {
        val base = "${endpointProvider.requireKtorEndpoint().baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/memories"
        val payload = UpsertDialogueMemoryRequest(text = text, category = category, pinned = pinned, enabled = enabled)
        val response = request { endpoint ->
            if (memoryId.isBlank()) {
                http.client.post(base) { setBody(payload) }
            } else {
                http.client.put("$base/$memoryId") { setBody(payload) }
            }
        }
        return decodeSession(response)
    }

    suspend fun deleteMemory(runId: String, sessionId: String, memoryId: String): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.delete("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/memories/$memoryId")
        },
    )

    suspend fun getMemoryQuality(runId: String, sessionId: String): MemoryQualityReportDto =
        request { endpoint ->
            http.client.get("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/memory-quality")
        }.body()

    suspend fun updateAutomaticMemoryStatus(
        runId: String,
        sessionId: String,
        memoryId: String,
        status: String,
    ): MemoryQualityReportDto = request { endpoint ->
        http.client.put("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/memory-quality/$memoryId/status") {
            setBody(UpdateMemoryQualityStatusRequest(status))
        }
    }.body()

    suspend fun mergeDuplicateMemories(runId: String, sessionId: String): MemoryQualityReportDto =
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/memory-quality/merge-duplicates")
        }.body()

    suspend fun switchScene(
        runId: String,
        sessionId: String,
        sceneCardId: String,
        transitionMessage: String,
        autoContinue: Boolean,
    ): DialogueSessionDto = decodeSession(
        request { endpoint ->
            http.client.put("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/scene-card") {
                setBody(SwitchDialogueSceneRequest(sceneCardId = sceneCardId, transitionMessage = transitionMessage, autoContinue = autoContinue))
            }
        },
    )

    suspend fun recommendScene(runId: String, sessionId: String): JsonObject = decodeObject(
        request { endpoint ->
            http.client.post("${endpoint.baseUrl.trimEnd('/')}/api/web/runs/$runId/dialogue/sessions/$sessionId/scene-card/recommend")
        },
    )

    private suspend fun decodeObject(response: HttpResponse): JsonObject {
        val text = response.bodyAsText()
        return runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { error ->
                ClientLog.e(TAG, "Failed to decode JsonObject (${text.length} chars): ${text.take(240)}", error)
                throw error
            }
    }

    private suspend fun decodeSession(response: HttpResponse): DialogueSessionDto {
        val text = response.bodyAsText()
        return runCatching { json.decodeFromString<DialogueSessionDto>(text) }
            .getOrElse { error ->
                ClientLog.e(TAG, "Failed to decode DialogueSessionDto (${text.length} chars): ${text.take(240)}", error)
                throw error
            }
    }

    private suspend fun request(block: suspend (BackendEndpoint) -> HttpResponse): HttpResponse {
        val response = block(endpointProvider.requireKtorEndpoint())
        if (response.status.value !in 200..299) {
            throw IllegalStateException("Ktor request failed: ${response.status.value} ${response.bodyAsText()}")
        }
        return response
    }

    private companion object {
        const val TAG = "KtorDialogueClient"
    }
}
