package top.wkbin.zaomeng.ktor.services

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import okio.ByteString.Companion.toByteString
import okio.Path
import top.wkbin.zaomeng.data.api.DeleteStatusDto
import top.wkbin.zaomeng.data.api.GlobalWorldBookSummaryDto
import top.wkbin.zaomeng.data.api.ImportGlobalWorldBookRequest
import top.wkbin.zaomeng.data.api.SessionWorldBookBindingsDto
import top.wkbin.zaomeng.data.api.UpdateGlobalWorldBookRequest
import top.wkbin.zaomeng.platform.SimpleLock
import top.wkbin.zaomeng.platform.base64Decode
import top.wkbin.zaomeng.platform.nowIsoString
import top.wkbin.zaomeng.platform.randomUuid

internal class WorldBookLibraryService(private val storage: StorageService) {
    private val json = Json {
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class BookMeta(
        val bookId: String,
        val name: String = "",
        val globalEnabled: Boolean = false,
        val createdAt: String = "",
        val updatedAt: String = "",
    )

    @Serializable
    private data class BookIndex(
        val items: List<BookMeta> = emptyList(),
    )

    private fun rootDir(): Path = (storage.getStorageRoot() / LIBRARY_DIR).also { storage.mkdirs(it) }

    private fun indexFile(): Path = rootDir() / INDEX_FILE

    private fun bookFile(bookId: String): Path {
        val safeId = PathSafety.validateStorageId(bookId.trim(), "book_id")
        return rootDir() / "$safeId.json"
    }

    private fun readIndexLocked(): List<BookMeta> {
        val raw = storage.readTextOrNull(indexFile()) ?: return emptyList()
        return runCatching { json.decodeFromString<BookIndex>(raw).items }.getOrDefault(emptyList())
    }

    private fun writeIndexLocked(items: List<BookMeta>) {
        storage.writeTextAtomically(indexFile(), json.encodeToString(BookIndex(items)))
    }

    private fun summarize(meta: BookMeta, bytes: ByteArray, book: JsonObject): GlobalWorldBookSummaryDto {
        val entries = SillyTavernImport.loreEntries(book)
        val enabledCount = entries.count { entry ->
            (entry["disable"] as? JsonPrimitive)?.booleanOrNull != true &&
                (entry["enabled"] as? JsonPrimitive)?.booleanOrNull != false
        }
        val recursion = (
            (book["recursive_scanning"] as? JsonPrimitive)?.booleanOrNull
                ?: (book["recursiveScanning"] as? JsonPrimitive)?.booleanOrNull
            ) == true
        val resolvedName = meta.name.ifBlank { book.text("name") }.ifBlank { meta.bookId }.take(120)
        return GlobalWorldBookSummaryDto(
            bookId = meta.bookId,
            name = resolvedName,
            revision = bytes.toByteString().sha256().hex(),
            entryCount = entries.size,
            enabledEntryCount = enabledCount,
            globalEnabled = meta.globalEnabled,
            recursionEnabled = recursion,
            createdAt = meta.createdAt,
            updatedAt = meta.updatedAt,
        )
    }

    private fun readBookLocked(meta: BookMeta): Pair<GlobalWorldBookSummaryDto, JsonObject>? {
        val file = runCatching { bookFile(meta.bookId) }.getOrNull() ?: return null
        val raw = storage.readTextOrNull(file) ?: return null
        val bytes = raw.encodeToByteArray()
        val parsed = runCatching {
            val book = SillyTavernImport.parseObject(bytes, stored = true)
            summarize(meta, bytes, book) to book
        }.getOrNull()
        return parsed
    }

    fun listBooks(): List<GlobalWorldBookSummaryDto> = LIBRARY_LOCK.withLock {
        readIndexLocked().mapNotNull { meta -> readBookLocked(meta)?.first }
            .sortedWith(compareByDescending<GlobalWorldBookSummaryDto> { it.updatedAt }.thenBy { it.name })
    }

    fun exists(bookId: String): Boolean = getBook(bookId) != null

    fun getBook(bookId: String): Pair<GlobalWorldBookSummaryDto, JsonObject>? {
        val safeId = runCatching { PathSafety.validateStorageId(bookId.trim(), "book_id") }.getOrNull() ?: return null
        return LIBRARY_LOCK.withLock {
            val meta = readIndexLocked().firstOrNull { it.bookId == safeId } ?: return@withLock null
            readBookLocked(meta)
        }
    }

    fun findBookIdByName(name: String): String? {
        val target = name.trim()
        if (target.isEmpty()) return null
        val books = listBooks()
        return books.firstOrNull { it.name == target }?.bookId
            ?: books.singleOrNull { it.name.equals(target, ignoreCase = true) }?.bookId
    }

    fun importBook(request: ImportGlobalWorldBookRequest): GlobalWorldBookSummaryDto {
        val fileName = request.filename.substringAfterLast('/').substringAfterLast('\\').trim()
        require(fileName.endsWith(".json", ignoreCase = true)) { "请选择 SillyTavern 世界书 JSON 文件。" }
        val maxBase64 = (SillyTavernImport.MAX_JSON_BYTES + 2) / 3 * 4
        require(request.contentBase64.length <= maxBase64) { "世界书 JSON 文件不能超过 1 MB。" }
        val bytes = try {
            base64Decode(request.contentBase64)
        } catch (_: Exception) {
            throw IllegalArgumentException("世界书文件的 Base64 内容无效。")
        }
        val book = SillyTavernImport.parseObject(bytes)
        SillyTavernImport.loreEntries(book)
        val rawName = request.name.trim().ifBlank { book.text("name") }
            .ifBlank { fileName.dropLast(5).trim() }
        val normalizedName = validatedBookName(rawName.ifBlank { "未命名世界书" })
        val normalizedBook = if (book.text("name") == normalizedName) book else {
            JsonObject(book + ("name" to JsonPrimitive(normalizedName)))
        }
        return saveBookJson(normalizedBook, normalizedName, globalEnabled = request.globalEnabled)
    }

    fun saveBookJson(
        book: JsonObject,
        fallbackName: String,
        globalEnabled: Boolean = false,
    ): GlobalWorldBookSummaryDto {
        SillyTavernImport.loreEntries(book)
        val resolvedName = validatedBookName(book.text("name").ifBlank { fallbackName }.ifBlank { "未命名世界书" })
        val payloadBook = if (book.text("name") == resolvedName) book else {
            JsonObject(book + ("name" to JsonPrimitive(resolvedName)))
        }
        val encoded = payloadBook.toString().encodeToByteArray()
        require(encoded.size in 1..SillyTavernImport.MAX_JSON_BYTES) { "世界书数据为空或超过 1 MB。" }
        val bookId = "wb-" + randomUuid().replace("-", "").take(12)
        val now = nowIsoString()
        val meta = BookMeta(
            bookId = bookId,
            name = resolvedName,
            globalEnabled = globalEnabled,
            createdAt = now,
            updatedAt = now,
        )
        return LIBRARY_LOCK.withLock {
            val current = readIndexLocked()
            require(current.size < MAX_LIBRARY_WORLD_BOOKS) { "全局世界书库最多保存 $MAX_LIBRARY_WORLD_BOOKS 本世界书。" }
            storage.writeBytesAtomically(bookFile(bookId), encoded)
            writeIndexLocked(current + meta)
            summarize(meta, encoded, payloadBook)
        }
    }

    fun updateBook(bookId: String, request: UpdateGlobalWorldBookRequest): GlobalWorldBookSummaryDto {
        val safeId = PathSafety.validateStorageId(bookId.trim(), "book_id")
        require(request.name != null || request.globalEnabled != null) { "请至少修改一项设置。" }
        val requestedName = request.name?.let { validatedBookName(it) }
        return LIBRARY_LOCK.withLock {
            val index = readIndexLocked()
            val pos = index.indexOfFirst { it.bookId == safeId }
            if (pos < 0) throw NoSuchElementException("全局世界书不存在。")
            val existing = index[pos]
            val loaded = readBookLocked(existing) ?: throw NoSuchElementException("全局世界书不存在。")
            val nextName = requestedName ?: existing.name.ifBlank { loaded.first.name }
            val nextBook = if (requestedName != null && loaded.second.text("name") != nextName) {
                JsonObject(loaded.second + ("name" to JsonPrimitive(nextName)))
            } else {
                loaded.second
            }
            val bytes = if (nextBook !== loaded.second) {
                nextBook.toString().encodeToByteArray().also { encoded ->
                    require(encoded.size <= SillyTavernImport.MAX_JSON_BYTES) { "世界书数据超过 1 MB。" }
                    storage.writeBytesAtomically(bookFile(safeId), encoded)
                }
            } else {
                storage.readBytes(bookFile(safeId))
            }
            val updatedMeta = existing.copy(
                name = nextName,
                globalEnabled = request.globalEnabled ?: existing.globalEnabled,
                updatedAt = nowIsoString(),
            )
            writeIndexLocked(index.toMutableList().apply { set(pos, updatedMeta) })
            summarize(updatedMeta, bytes, nextBook)
        }
    }

    fun deleteBook(bookId: String): DeleteStatusDto {
        val safeId = PathSafety.validateStorageId(bookId.trim(), "book_id")
        LIBRARY_LOCK.withLock {
            val index = readIndexLocked()
            val next = index.filterNot { it.bookId == safeId }
            if (next.size == index.size) throw NoSuchElementException("全局世界书不存在。")
            storage.deleteFile(bookFile(safeId))
            writeIndexLocked(next)
        }
        return DeleteStatusDto(status = "deleted")
    }

    fun exportBook(bookId: String): JsonObject {
        val (_, book) = getBook(bookId) ?: throw NoSuchElementException("全局世界书不存在。")
        return SillyTavernExport.worldBook(book, embedded = false)
    }

    fun resolveActiveBooks(
        runManifest: JsonObject?,
        session: JsonObject? = null,
        includeGlobal: Boolean = true,
        chatBookIdOverride: String? = null,
        personaBookIdOverride: String? = null,
    ): List<SillyTavernImport.WorldBookSourceInput> {
        val sessionBindings = session?.sessionWorldBookBindings() ?: SessionWorldBookBindingsDto()
        val seenIds = mutableSetOf<String>()
        val result = mutableListOf<SillyTavernImport.WorldBookSourceInput>()

        fun addById(bookId: String?, source: String, scopePriority: Int) {
            val normalized = bookId?.trim()?.takeIf(String::isNotEmpty) ?: return
            if (!seenIds.add(normalized)) return
            val (summary, book) = getBook(normalized) ?: return
            result += SillyTavernImport.WorldBookSourceInput(
                source = source,
                book = book,
                embedded = false,
                bookId = summary.bookId,
                bookName = summary.name,
                scopePriority = scopePriority,
            )
        }

        // Scope order mirrors SillyTavern getSortedEntries(): Chat > Persona > Run/Char > Global
        val chatBookId = chatBookIdOverride?.trim()?.takeIf(String::isNotEmpty)
            ?: sessionBindings.chatWorldBookId
        addById(chatBookId, SillyTavernImport.CHAT_SOURCE, scopePriority = 0)

        val personaBookId = personaBookIdOverride?.trim()?.takeIf(String::isNotEmpty)
            ?: sessionBindings.personaWorldBookId
            ?: (session?.get("self_profile") as? JsonObject)?.text("world_book_id")?.takeIf(String::isNotEmpty)
            ?: loadSelfCardWorldBookId(session?.text("self_card_id").orEmpty())
        addById(personaBookId, SillyTavernImport.PERSONA_SOURCE, scopePriority = 1)

        for (runBookId in runManifest.runBoundWorldBookIds()) {
            addById(runBookId, SillyTavernImport.RUN_BOUND_SOURCE, scopePriority = 2)
        }

        if (includeGlobal) {
            val disabled = sessionBindings.disabledGlobalBookIds.map(String::trim).filter(String::isNotEmpty).toSet()
            for (summary in listBooks()) {
                if (!summary.globalEnabled || summary.bookId in disabled) continue
                addById(summary.bookId, SillyTavernImport.GLOBAL_SOURCE, scopePriority = 3)
            }
        }
        return result
    }

    private fun loadSelfCardWorldBookId(selfCardId: String): String? {
        val trimmed = selfCardId.trim()
        if (trimmed.isEmpty()) return null
        val safeId = runCatching { PathSafety.validateStorageId(trimmed, "card_id") }.getOrNull() ?: return null
        val file = storage.getStorageRoot() / "self-cards" / safeId / "self-card.json"
        val raw = storage.readTextOrNull(file) ?: return null
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        return obj.text("world_book_id").takeIf(String::isNotEmpty)
    }

    private fun validatedBookName(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.length in 1..120 && trimmed.none(Char::isISOControl)) {
            "世界书名称须为 1 至 120 个单行字符。"
        }
        return trimmed
    }

    companion object {
        const val MAX_LIBRARY_WORLD_BOOKS = 64
        private const val LIBRARY_DIR = "world-books"
        private const val INDEX_FILE = "library.json"
        private val LIBRARY_LOCK = SimpleLock()
    }
}

private val bindingsJson = Json { ignoreUnknownKeys = true; isLenient = true }

internal fun JsonObject.sessionWorldBookBindings(): SessionWorldBookBindingsDto {
    val element = get("world_book_bindings") ?: return SessionWorldBookBindingsDto()
    return runCatching { bindingsJson.decodeFromJsonElement<SessionWorldBookBindingsDto>(element) }
        .getOrDefault(SessionWorldBookBindingsDto())
}

internal fun JsonObject?.runBoundWorldBookIds(): List<String> =
    (this?.get("bound_world_book_ids") as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.trim() }
        .filter(String::isNotEmpty)
        .distinct()

private fun JsonObject.text(key: String): String =
    (get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
