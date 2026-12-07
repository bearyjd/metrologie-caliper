package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ModelJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.use

/** Path rules of PROJECT_FORMAT section 3 and the import safety checks of section 11.1. */
public object ProjectPaths {
    public const val MANIFEST: String = "manifest.json"
    public const val MANIFEST_SHA256: String = "manifest.sha256"
    public const val LEDGER_DIR: String = "ledgers"
    public const val RAW_DIR: String = "raw"
    public const val TEMPLATES_DIR: String = "templates"
    public const val SNAPSHOT_PLAN_DIR: String = "snapshots/plan"
    public const val SNAPSHOT_MODEL_DIR: String = "snapshots/model"
    public const val TMP_SUFFIX: String = ".tmp"

    public fun ledger(name: String): String = "$LEDGER_DIR/$name.jsonl"

    /** Returns null if [path] is acceptable inside a project, else the reason it is not. */
    public fun problem(path: String): String? {
        if (path.isEmpty()) return "empty path"
        if (path.startsWith("/")) return "absolute path"
        if (path.contains('\\')) return "backslash separator"
        if (path.any { it.code < 0x20 || it.code == 0x7f }) return "control character"
        if (path.length > 240) return "path longer than 240 characters"
        val segments = path.split('/')
        if (segments.any { it.isEmpty() }) return "empty path segment"
        if (segments.any { it == "." || it == ".." }) return "dot segment"
        if (segments.first().contains(':')) return "drive-like first segment"
        return null
    }

    /** Groups of paths that differ only by case (they would collide on FAT, macOS and Windows). */
    public fun caseCollisions(paths: Collection<String>): List<List<String>> =
        paths.groupBy { it.lowercase() }.values.filter { it.toSet().size > 1 }.map { it.distinct().sorted() }
}

/** Raised for failures that make a project unusable (not for recoverable integrity findings, see [Problem]). */
public class ProjectException(message: String, public val problems: List<Problem> = emptyList(), cause: Throwable? = null) :
    Exception(message, cause)

internal fun String.toRel(root: Path): Path = root / this

/** Writes [bytes] to [path] via temp file, flush (fsync on the JVM) and atomic rename (PROJECT_FORMAT 4.2). */
internal fun FileSystem.durableWrite(path: Path, bytes: ByteArray) {
    path.parent?.let { createDirectories(it) }
    val tmp = (path.parent ?: ".".toPath()) / (path.name + ProjectPaths.TMP_SUFFIX)
    openReadWrite(tmp).use { h ->
        h.resize(0)
        h.write(0, bytes, 0, bytes.size)
        h.flush()
    }
    atomicMove(tmp, path)
}

/**
 * Appends [bytes] with a single write at the current end and flushes. On failure the file is truncated back to its
 * previous size and the exception propagates, so a failed append is never acknowledged and leaves no partial line.
 */
internal fun FileSystem.durableAppend(path: Path, bytes: ByteArray) {
    path.parent?.let { createDirectories(it) }
    openReadWrite(path).use { h ->
        val size = h.size()
        try {
            h.write(size, bytes, 0, bytes.size)
            h.flush()
        } catch (e: Throwable) {
            try { h.resize(size) } catch (_: Throwable) { }
            throw e
        }
    }
}

internal fun FileSystem.readBytes(path: Path): ByteArray = read(path) { readByteArray() }

internal fun FileSystem.filesUnder(root: Path, dir: String): List<String> {
    val base = root / dir
    if (!exists(base)) return emptyList()
    return listRecursively(base).filter { metadata(it).isRegularFile }
        .map { it.relativeTo(root).toString() }.toList().sorted()
}

/** Every regular file of the project as a project-relative `/` path, sorted. Temp files are excluded. */
internal fun FileSystem.allFiles(root: Path): List<String> =
    listRecursively(root).filter { metadata(it).isRegularFile && !it.name.endsWith(ProjectPaths.TMP_SUFFIX) }
        .map { it.relativeTo(root).toString() }.toList().sorted()

/** JSON helpers: canonical (sorted, indented) output and unknown-field preservation (PROJECT_FORMAT 5.2). */
internal object Jsons {
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun sorted(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.entries.sortedBy { it.key }.associate { it.key to sorted(it.value) })
        is JsonArray -> JsonArray(e.map(::sorted))
        else -> e
    }

    /** Canonical form: keys sorted, 2-space indent, `\n` line endings, trailing newline. */
    fun canonical(e: JsonElement): String = pretty.encodeToString(JsonElement.serializer(), sorted(e)) + "\n"

    fun compact(e: JsonElement): String = ModelJson.json.encodeToString(JsonElement.serializer(), e)

    fun parseObject(text: String): JsonObject? = try {
        ModelJson.json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) { null }
}

/**
 * Unknown-field preservation. [extract] finds the fields of [raw] that the typed model does not know by decoding and
 * re-encoding it and diffing the key sets (recursively through nested objects; array elements are not walked).
 * [merge] adds those fields to a freshly encoded revision, so an older app does not strip data written by a newer one.
 */
public object UnknownFields {
    public fun <T> extract(serializer: KSerializer<T>, raw: JsonObject): JsonObject {
        val known = try {
            ModelJson.json.encodeToJsonElement(serializer, ModelJson.json.decodeFromJsonElement(serializer, raw)) as? JsonObject
        } catch (_: Exception) { null } ?: return JsonObject(emptyMap())
        return diff(raw, known)
    }

    public fun diff(raw: JsonObject, known: JsonObject): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        for ((k, v) in raw) {
            val kv = known[k]
            when {
                kv == null -> out[k] = v
                v is JsonObject && kv is JsonObject -> diff(v, kv).takeIf { it.isNotEmpty() }?.let { out[k] = it }
            }
        }
        return JsonObject(out)
    }

    public fun merge(encoded: JsonObject, unknown: JsonObject): JsonObject {
        if (unknown.isEmpty()) return encoded
        val out = LinkedHashMap<String, JsonElement>(encoded)
        for ((k, v) in unknown) {
            val cur = out[k]
            out[k] = if (cur is JsonObject && v is JsonObject) merge(cur, v) else if (cur == null) v else cur
        }
        return JsonObject(out)
    }
}
