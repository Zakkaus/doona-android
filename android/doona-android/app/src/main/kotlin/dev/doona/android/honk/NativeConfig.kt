package dev.doona.android.honk

import dev.doona.android.engine.EngineException
import dev.doona.android.engine.ErrorCode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * honk's configuration files through its native API: the accepted sources with their text, and a source replaced, which
 * honk validates and reloads. Blocking: run on `Dispatchers.IO`.
 */
internal class NativeConfig(private val api: NativeApi) {
    fun config(): HonkConfig = api.read("GET", "/api/v1/config", HonkConfig.serializer())

    /** What honk lets the app change in its files (`GET /capabilities`). */
    fun capabilities(): HonkConfigCapabilities {
        val caps = api.capabilities()
        return HonkConfigCapabilities(
            create = caps.flag("config", "writable") && caps.flag("config", "create"),
            rename = caps.flag("x-honk", "config_revision", "can_rename"),
            includeIn = caps.flag("config", "x-honk", "create_include_in"),
        )
    }

    fun importLimits(): HonkImportLimits {
        val caps = api.capabilities()
        if (!caps.flag("config_validate", "available") || !caps.flag("config", "writable")) throw EngineException(ErrorCode.Unsupported)
        return HonkImportLimits(
            validateBytes = checkNotNull(caps.bytes("config_validate", "max_bytes")),
            writeBytes = checkNotNull(caps.bytes("config", "max_bytes")),
            jsonBytes = checkNotNull(caps.maxJsonBodyBytes),
        )
    }

    /**
     * The accepted files inlined into one `.dae` document (`GET /x-honk/config/export`), node credentials and subscription
     * URLs kept; an [archive] keeps the listener secrets too, which honk refuses to a caller that has not signed in:
     * [ErrorCode.SecretInContent].
     */
    fun export(archive: Boolean = false): String {
        val path = "/api/v1/x-honk/config/export" + if (archive) "?kind=archive" else ""
        val response = api.call("GET", path, null)
        if (archive && response.status == 403) throw EngineException(ErrorCode.SecretInContent)
        return response.expectOk("GET", path)
    }

    /**
     * Adds the file at [path], relative to the entry's directory, with [content] and waits for honk's reload. Without
     * [includeIn], honk takes it only where an include of the files already loads that path ([ErrorCode.InvalidArgument]
     * otherwise). With [includeIn], the entry as it was read, honk
     * also adds the include line there; an entry changed since is [ErrorCode.Conflict]. honk
     * writing the file but not the entry's line is [ErrorCode.Unconfirmed]. Never over a file that exists ([ErrorCode.FileExists]).
     */
    suspend fun create(path: String, content: String, includeIn: HonkSource? = null) {
        val body = buildJsonObject {
            put("path", path)
            put("content", content)
            includeIn?.let { entry -> putJsonObject("include_in") { put("source_id", entry.id) } }
        }.toString()
        val headers = includeIn?.let { mapOf("If-Match" to "\"${it.sha256}\"") }.orEmpty()
        val conflict = if (includeIn == null) ErrorCode.Busy else ErrorCode.Conflict
        val accepted = api.expect("POST", "/api/v1/config/sources", body, conflict, headers)
        api.changed(nativeJson.decodeFromString(OperationAccepted.serializer(), accepted).href)
    }

    /**
     * Replaces [source] with [content] and waits for honk's reload. A source changed since it was read fails with
     * [ErrorCode.Busy], so the caller reads again; text honk does not accept fails with [ErrorCode.InvalidArgument]; a
     * change that may have landed anyway with [ErrorCode.Unconfirmed]. [accepted] is told the operation of a write honk
     * took.
     */
    suspend fun replace(source: HonkSource, content: String, accepted: (href: String) -> Unit = {}) = replaceBody(source.id, source.sha256, replacementBody(content), accepted)

    /** [replace] by the source's [id] and the [sha256] of the bytes the edit started from. */
    suspend fun replace(id: String, sha256: String, content: String) = replaceBody(id, sha256, replacementBody(content))

    private suspend fun replaceBody(id: String, sha256: String, body: String, accepted: (href: String) -> Unit = {}) {
        val reply = api.expect("PUT", "/api/v1/config/sources/$id", body, headers = mapOf("If-Match" to "\"$sha256\""))
        val href = nativeJson.decodeFromString(OperationAccepted.serializer(), reply).href
        accepted(href)
        api.changed(href)
    }

    /**
     * honk's full check of a candidate, nothing written: [candidates] are (path, text) pairs, the first the entry file,
     * each laid over the accepted file at its path (`POST /config/validate`, mode `full`). [includeDiff] asks for
     * [HonkValidation.diff] too.
     */
    fun validate(candidates: List<Pair<String, String>>, includeDiff: Boolean = false): HonkValidation =
        validateBody(validationBody(candidates, includeDiff))

    /** Applies the imported text only after honk validates it as the entry source. */
    suspend fun importEntry(content: String, limits: HonkImportLimits): HonkValidation {
        val bytes = content.encodeToByteArray().size
        if (bytes > limits.validateBytes) throw EngineException(ErrorCode.SourceLimit)
        val main = config().main
        val check = validateBody(validationBody(listOf(main.path to content), false).withinJsonLimit(limits.jsonBytes))
        if (check.valid) {
            if (bytes > limits.writeBytes) throw EngineException(ErrorCode.SourceLimit)
            currentCoroutineContext().ensureActive()
            replaceBody(main.id, main.sha256, replacementBody(content).withinJsonLimit(limits.jsonBytes))
        }
        return check
    }

    private fun validateBody(body: String): HonkValidation = api.read("POST", "/api/v1/config/validate", HonkValidation.serializer(), body)

    private fun validationBody(candidates: List<Pair<String, String>>, includeDiff: Boolean): String = buildJsonObject {
        put("mode", "full")
        if (includeDiff) put("include_diff", true)
        putJsonArray("sources") {
            candidates.forEachIndexed { index, (path, content) ->
                addJsonObject {
                    put("id", "candidate-$index")
                    put("path", path)
                    put("content", content)
                }
            }
        }
    }.toString()

    private fun replacementBody(content: String) = buildJsonObject { put("content", content) }.toString()

    private fun String.withinJsonLimit(bytes: Long): String {
        if (encodeToByteArray().size > bytes) throw EngineException(ErrorCode.RequestTooLarge)
        return this
    }
}

/** The accepted configuration; [store] is honk's configuration db, whose revision the history lists. */
@Serializable
internal class HonkConfig(val sources: List<HonkSource>, @SerialName("generation_id") val generationId: String, @SerialName("x-honk") val honk: HonkConfigExtensions? = null, val diagnostics: List<HonkDiagnostic> = emptyList()) {
    /** The entry file. */
    val main: HonkSource get() = sources.first { it.kind == MAIN }

    /** The files honk reads as written, entry first: the ones the configuration pages list and edit. */
    val files: List<HonkSource> get() = sources.filter { it.kind == MAIN || it.kind == INCLUDE }

    val revision: Long? get() = honk?.store?.revision

    /** The source [id] names, when its bytes still hash to [sha256], the ones a span counts in. */
    fun source(id: String, sha256: String?): HonkSource? = sources.firstOrNull { it.id == id && it.sha256 == sha256 }

    /** [source]; none means the file changed since the span was read: [ErrorCode.Busy]. */
    fun spanned(id: String, sha256: String?): HonkSource = source(id, sha256) ?: throw EngineException(ErrorCode.Busy)
}

private const val MAIN = "main"
private const val INCLUDE = "include"

@Serializable
internal class HonkConfigExtensions(val store: HonkStore? = null, val compatibility: HonkCompatibility? = null)

/**
 * How many settings the files declare that honk ignores ([skipped]) or applies only in part ([partiallyApplied]), [total]
 * of both, and those settings ([items], cut short when [truncated]). Other things honk leaves out, such as a DNS rule or a
 * node it cannot read, are only warnings.
 */
@Serializable
internal class HonkCompatibility(
    @SerialName("skipped_count") val skipped: Int,
    @SerialName("partially_applied_count") val partiallyApplied: Int,
    @SerialName("total_count") val total: Int,
    val truncated: Boolean,
    val items: List<HonkCompatItem>,
)

/** One setting: its path, `skipped` or `partially_applied`, honk's code and message and where it is declared. */
@Serializable
internal class HonkCompatItem(val setting: String, val effect: String, val code: String, val message: String, @SerialName("source_id") val sourceId: String, val line: Long)

@Serializable
internal class HonkStore(val kind: String, val revision: Long? = null)

/**
 * [kind] is `main`, `include`, `subscription` or `generated`; only a [writable] source can be replaced. [parentId] is the
 * source that includes it, null for the entry.
 */
@Serializable
internal class HonkSource(
    val id: String,
    val path: String,
    val kind: String,
    @SerialName("content_sha256") val sha256: String,
    val content: String,
    val writable: Boolean,
    @SerialName("line_count") val lineCount: Int,
    @SerialName("loaded_at") val loadedAt: String,
    @SerialName("parent_source_id") val parentId: String? = null,
)

/** [create]: a new include can be added; [rename]: a revision can be named; [includeIn]: the entry can take its include line. */
internal data class HonkConfigCapabilities(val create: Boolean, val rename: Boolean, val includeIn: Boolean = false)

/** The validation source budget, replacement content budget and shared encoded request limit. */
internal data class HonkImportLimits(val validateBytes: Long, val writeBytes: Long, val jsonBytes: Long) {
    val readBytes: Int get() = minOf(validateBytes, writeBytes, jsonBytes, LOCAL_IMPORT_BYTES).toInt()
}

private const val LOCAL_IMPORT_BYTES = 8L * 1024 * 1024

/** `GET /capabilities`: honk's observability [profiles] and, by resource, what it lets the app do. */
@Serializable
internal class HonkCapabilities(
    val profiles: List<String> = emptyList(),
    val resources: JsonObject = JsonObject(emptyMap()),
    private val limits: JsonObject = JsonObject(emptyMap()),
) {
    val maxJsonBodyBytes: Long? get() = (limits["max_json_body_bytes"] as? JsonPrimitive)?.longOrNull

    fun bytes(vararg keys: String): Long? = value(keys)?.longOrNull

    /** Whether the value at [keys] under [resources] is true. */
    fun flag(vararg keys: String): Boolean = value(keys)?.booleanOrNull == true

    /** The whole number at [keys] under [resources], or null when there is none. */
    fun number(vararg keys: String): Int? = value(keys)?.intOrNull

    private fun value(keys: Array<out String>): JsonPrimitive? = keys.fold<String, JsonElement?>(resources) { at, key -> (at as? JsonObject)?.get(key) }?.jsonPrimitive
}

internal fun NativeApi.capabilities(): HonkCapabilities = read("GET", "/api/v1/capabilities", HonkCapabilities.serializer())

/**
 * A full check's verdict: [valid] false with at least one error among the [diagnostics]. [diff] comes only when asked
 * for, and is null for an invalid candidate and while honk runs no configuration.
 */
@Serializable
internal class HonkValidation(
    val valid: Boolean,
    val diagnostics: List<HonkDiagnostic>,
    val diff: HonkConfigDiff? = null,
)

/**
 * What a candidate would change against the running generation [baseGenerationId]: names and counts, never source text.
 * [truncated] means some list holds fewer items than its counts.
 */
@Serializable
internal class HonkConfigDiff(
    @SerialName("base_generation_id") val baseGenerationId: String,
    @SerialName("base_revision") val baseRevision: String?,
    val changed: Boolean,
    val truncated: Boolean,
    val nodes: HonkNamedChanges,
    val groups: HonkNamedChanges,
    val providers: HonkNamedChanges,
    @SerialName("dns_upstreams") val dnsUpstreams: HonkNamedChanges,
    val routing: HonkRuleChanges,
    @SerialName("dns_request") val dnsRequest: HonkRuleChanges,
    @SerialName("dns_response") val dnsResponse: HonkRuleChanges,
    val global: HonkSectionChange,
    val datapath: HonkSectionChange,
    val assets: HonkSectionChange,
)

@Serializable
internal class HonkNamedChanges(
    @SerialName("added_count") val added: Long,
    @SerialName("removed_count") val removed: Long,
    @SerialName("changed_count") val changed: Long,
    val truncated: Boolean,
    val items: List<HonkNamedChange>,
)

/** [kind] is `added`, `removed` or `changed`. */
@Serializable
internal class HonkNamedChange(val kind: String, val name: String)

@Serializable
internal class HonkRuleChanges(
    @SerialName("added_count") val added: Long,
    @SerialName("removed_count") val removed: Long,
    @SerialName("order_changed") val orderChanged: Boolean,
    @SerialName("fallback_changed") val fallbackChanged: Boolean,
    val changed: Boolean,
    val truncated: Boolean,
    val items: List<HonkRuleChange>,
)

/** [kind] is `added`, `removed` or `reordered`; [before] and [after] are zero-based positions, null where it has none. */
@Serializable
internal class HonkRuleChange(val kind: String, val before: Int?, val after: Int?)

@Serializable
internal class HonkSectionChange(val changed: Boolean)

/** Where a diagnostic lies: one-based lines and byte columns, the end column one past the last byte. */
@Serializable
internal class HonkSpan(
    @SerialName("start_line") val startLine: Int,
    @SerialName("start_column") val startColumn: Int,
    @SerialName("end_line") val endLine: Int,
    @SerialName("end_column") val endColumn: Int,
) {
    /** The UTF-8 byte offsets `[start, end)` of this span in [text]. */
    fun bytes(text: String): Pair<Int, Int> {
        val lines = text.encodeToByteArray().let { bytes -> listOf(0) + bytes.indices.filter { bytes[it] == NEWLINE }.map { it + 1 } }
        return lines[startLine - 1] + startColumn - 1 to lines[endLine - 1] + endColumn - 1
    }

    /** The character offsets `[start, end)` of this span in [text]. */
    fun chars(text: String): Pair<Int, Int> {
        val (start, end) = bytes(text)
        val encoded = text.encodeToByteArray()
        return encoded.decodeToString(0, start).length to encoded.decodeToString(0, end).length
    }
}

private const val NEWLINE = '\n'.code.toByte()
