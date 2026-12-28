package top.wkbin.zaomeng.ktor.routes

import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.*
import kotlinx.coroutines.withContext
import top.wkbin.zaomeng.data.api.EditWorldBookEntryRequest
import top.wkbin.zaomeng.data.api.CreateWorldBookEntryRequest
import top.wkbin.zaomeng.data.api.GlobalWorldBooksResponse
import top.wkbin.zaomeng.data.api.ImportGlobalWorldBookRequest
import top.wkbin.zaomeng.data.api.RunWorldBookBindingsDto
import top.wkbin.zaomeng.data.api.SetWorldBookEntryRequest
import top.wkbin.zaomeng.data.api.SetWorldBookRecursionRequest
import top.wkbin.zaomeng.data.api.TestWorldBooksRequest
import top.wkbin.zaomeng.data.api.UpdateGlobalWorldBookRequest
import top.wkbin.zaomeng.ktor.http.respondError
import top.wkbin.zaomeng.ktor.services.SillyTavernImport
import top.wkbin.zaomeng.ktor.services.WorldBookChangedException
import top.wkbin.zaomeng.platform.platformIoDispatcher

internal fun Route.worldBookRoutes(service: SillyTavernImport) {
    route("/api/web/world-books") {
        get {
            call.libraryResponse { GlobalWorldBooksResponse(service.library.listBooks()) }
        }
        post {
            val request = call.receive<ImportGlobalWorldBookRequest>()
            call.libraryResponse(HttpStatusCode.Created) { service.library.importBook(request) }
        }
        patch("/{book_id}") {
            val request = call.receive<UpdateGlobalWorldBookRequest>()
            val bookId = requireNotNull(call.parameters["book_id"])
            call.libraryResponse { service.library.updateBook(bookId, request) }
        }
        delete("/{book_id}") {
            val bookId = requireNotNull(call.parameters["book_id"])
            call.libraryResponse { service.library.deleteBook(bookId) }
        }
        get("/{book_id}/export") {
            val bookId = requireNotNull(call.parameters["book_id"])
            call.libraryResponse {
                service.library.exportBook(bookId).also {
                    call.response.headers.append(HttpHeaders.ContentDisposition, "attachment; filename=world-book.json")
                }
            }
        }
    }
    route("/api/web/runs/{run_id}/world-books") {
        get {
            call.worldBookResponse { runId -> service.listWorldBooks(runId) }
        }
        put("/bindings") {
            val request = call.receive<RunWorldBookBindingsDto>()
            call.worldBookResponse { runId -> service.updateRunWorldBookBindings(runId, request) }
        }
        post("/{source}/save-to-library") {
            val source = requireNotNull(call.parameters["source"])
            call.worldBookResponse(HttpStatusCode.Created) { runId ->
                service.saveAttachedBookToLibrary(runId, source)
            }
        }
        get("/{source}/export") {
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                service.exportWorldBook(runId, source).also {
                    call.response.headers.append(HttpHeaders.ContentDisposition, "attachment; filename=world-book.json")
                }
            }
        }
        post("/test") {
            val request = call.receive<TestWorldBooksRequest>()
            call.worldBookResponse { runId ->
                service.testWorldBooks(
                    runId = runId,
                    text = request.text,
                    messageCount = request.messageCount,
                    generationType = request.generationType,
                    history = request.history,
                    context = request.context,
                    activeCharacters = request.activeCharacters,
                    includeGlobal = request.includeGlobal,
                    chatWorldBookId = request.chatWorldBookId,
                    personaWorldBookId = request.personaWorldBookId,
                )
            }
        }
        post("/{source}/entries") {
            val request = call.receive<CreateWorldBookEntryRequest>()
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                service.createBookEntry(runId, source, request)
            }
        }
        patch("/{source}/entries/{index}") {
            val request = call.receive<SetWorldBookEntryRequest>()
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                val index = requireNotNull(call.parameters["index"]?.toIntOrNull()) { "条目序号无效。" }
                service.setEntryEnabled(runId, source, index, request.revision, request.enabled)
            }
        }
        patch("/{source}/recursion") {
            val request = call.receive<SetWorldBookRecursionRequest>()
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                service.setBookRecursion(runId, source, request.revision, request.enabled)
            }
        }
        patch("/{source}/entries/{index}/content") {
            val request = call.receive<EditWorldBookEntryRequest>()
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                val index = requireNotNull(call.parameters["index"]?.toIntOrNull()) { "条目序号无效。" }
                service.editBookEntry(runId, source, index, request)
            }
        }
        delete("/{source}/entries/{index}") {
            call.worldBookResponse { runId ->
                val source = requireNotNull(call.parameters["source"])
                val index = requireNotNull(call.parameters["index"]?.toIntOrNull()) { "条目序号无效。" }
                val revision = requireNotNull(call.request.queryParameters["revision"]?.takeIf { it.isNotBlank() }) {
                    "缺少世界书版本。"
                }
                service.deleteBookEntry(runId, source, index, revision)
            }
        }
        delete("/standalone") {
            call.worldBookResponse { runId ->
                val revision = requireNotNull(call.request.queryParameters["revision"]) { "缺少世界书版本。" }
                service.removeStandaloneBook(runId, revision)
            }
        }
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.worldBookResponse(
    status: HttpStatusCode = HttpStatusCode.OK,
    crossinline block: (String) -> T,
) {
    try {
        val runId = requireNotNull(parameters["run_id"]) { "缺少书卷 ID。" }
        respond(status, withContext(platformIoDispatcher) { block(runId) })
    } catch (error: IllegalArgumentException) {
        respondError(HttpStatusCode.BadRequest, error.message ?: "请求无效。")
    } catch (error: NoSuchElementException) {
        respondError(HttpStatusCode.NotFound, error.message ?: "世界书不存在。")
    } catch (error: WorldBookChangedException) {
        respondError(HttpStatusCode.Conflict, error.message.orEmpty())
    }
}

private suspend inline fun <reified T : Any> ApplicationCall.libraryResponse(
    status: HttpStatusCode = HttpStatusCode.OK,
    crossinline block: () -> T,
) {
    try {
        respond(status, withContext(platformIoDispatcher) { block() })
    } catch (error: IllegalArgumentException) {
        respondError(HttpStatusCode.BadRequest, error.message ?: "请求无效。")
    } catch (error: NoSuchElementException) {
        respondError(HttpStatusCode.NotFound, error.message ?: "全局世界书不存在。")
    }
}
