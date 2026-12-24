package io.github.bearyjd.metrologie.core.model

import kotlin.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Shared JSON configuration: camelCase fields, `type` class discriminator, unknown keys ignored (PROJECT_FORMAT 5.2). */
public object ModelJson {
    /** Entity schema version written on every ledger line (`v`). */
    public const val ENTITY_SCHEMA_VERSION: Int = 1

    /**
     * Format version written to manifests and the version of this reader. 1.1 (MINOR, additive; PROJECT_FORMAT 5.1): case bump-outs
     * (ADR-0017) are stored as features. A project gets `minReaderVersion` 1.1 only when it holds one, so every other project still opens in a 1.0 reader.
     * 1.2 (MINOR, additive): an outline tapped on a photo (ADR-0018) is stored as features `tap-outline`, `tap-mark-N` and
     * `tap-outline-derived`. A project gets `minReaderVersion` 1.2 only when it holds a tapped outline.
     * 1.3 (MINOR, additive): a photo-sketch cut-out tapped point by point (ADR-0019), role `cutout-polygon:ROLE` on `sketch-cutout-N`. A
     * project gets `minReaderVersion` 1.3 only when it holds one.
     * 1.4 (MINOR, additive): optional `assumptions` on a measurement, and value class ASSUMED on `sketch-corner` for a radius that was not
     * found on the photo. No project needs a 1.4 reader for either: an older one reads the same numbers.
     */
    public const val FORMAT_VERSION: String = "1.4"

    /** The `minReaderVersion` of a project that needs nothing newer than the first format. */
    public const val BASE_MIN_READER: String = "1.0"

    public val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
        prettyPrint = false
    }
}

@Serializable
public enum class LedgerOp { PUT, RETRACT }

/**
 * One line of a hash-chained ledger (PROJECT_FORMAT section 7). [prev] is the SHA-256 (hex) of the previous line's
 * bytes excluding its trailing LF; the genesis entry has `prev = null`. [payload] is null for [LedgerOp.RETRACT].
 */
@Serializable
public data class LedgerEntry<T>(
    val seq: Long,
    val prev: String? = null,
    val entity: String,
    val v: Int = ModelJson.ENTITY_SCHEMA_VERSION,
    val entityId: String,
    val revision: Int,
    val op: LedgerOp,
    val at: ClockStamp,
    val actor: ActorInfo,
    val reason: String? = null,
    val payload: T? = null,
)

/** Pure helpers for ledger lines and their hash chain. */
public object LedgerChain {
    /** `hash_n = SHA-256(bytes of line n, excluding its trailing LF)`. */
    public fun hashLine(line: String): String = Sha256.hex(line.removeSuffix("\n").encodeToByteArray())

    /** Encodes an entry as a single JSON line (no LF) with `prev` set from [previousLine] (null for genesis). */
    public fun <T> encodeNext(
        serializer: KSerializer<LedgerEntry<T>>, previousLine: String?, entry: LedgerEntry<T>,
    ): String {
        val linked = entry.copy(prev = previousLine?.let(::hashLine))
        return ModelJson.json.encodeToString(serializer, linked)
    }

    /**
     * Verifies a ledger given as raw lines: valid JSON object, `seq` increments from 0, `prev` equals the hash of
     * the previous line. Returns violations (empty if intact). Pure; callers read the file.
     */
    public fun verify(ledger: String, lines: List<String>): List<Violation> {
        val out = mutableListOf<Violation>()
        var prevLine: String? = null
        lines.forEachIndexed { i, line ->
            val obj = try {
                ModelJson.json.parseToJsonElement(line) as? JsonObject
            } catch (e: Exception) { null }
            if (obj == null) {
                out += Violation(Invariant.I1_APPEND_ONLY, "$ledger#$i", "line is not a JSON object")
            } else {
                val seq = (obj["seq"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull()
                val prev = (obj["prev"] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
                if (seq != i.toLong()) out += Violation(Invariant.I1_APPEND_ONLY, "$ledger#$i", "seq is $seq, expected $i")
                val expected = prevLine?.let(::hashLine)
                if (prev != expected) out += Violation(Invariant.I1_APPEND_ONLY, "$ledger#$i", "prev hash mismatch: chain broken")
            }
            prevLine = line
        }
        return out
    }

    /** Head hash of a ledger (hash of its last line) or null if empty. */
    public fun head(lines: List<String>): String? = lines.lastOrNull()?.let(::hashLine)
}

// ---- manifest (PROJECT_FORMAT section 4)

@Serializable
public data class ToolInfo(val app: String, val appVersion: String? = null, val flavour: String? = null, val deviceModel: String? = null)

@Serializable
public data class ForkedFrom(val projectId: String, val manifestSha256: String)

@Serializable
public data class Units(val length: String = "mm", val angle: String = "deg")

/** Per-ledger checkpoint recorded in the manifest. An empty ledger has `headSeq = -1` and `headHash = null`. */
@Serializable
public data class LedgerCheckpoint(val entries: Long, val file: String, val headHash: String? = null, val headSeq: Long)

@Serializable
public data class ManifestFile(
    val path: String,
    val size: Long,
    val sha256: String,
    val role: String,
    val mediaType: String,
    val sealed: Boolean,
    @Serializable(with = InstantSerializer::class) val createdAt: Instant,
    val refs: List<String> = emptyList(),
)

@Serializable
public data class DerivedLayerRef(val jobId: String, val path: String, val producedBy: Producer, val inputsManifestSha256: String, val stale: Boolean)

@Serializable
public enum class ExportProfile { FULL, SHARE, DATA_ONLY, COMPANION_JOB }

/** What a Share or Data-only export removed (I-21). */
@Serializable
public data class Redaction(
    val profile: ExportProfile,
    @Serializable(with = InstantSerializer::class) val at: Instant,
    val removed: List<String>,
    val salted: Boolean,
    /**
     * How many entries of the `measurements` ledger this record speaks for, counted from the first. Null in a package as it was
     * redacted: all of them. An import sets it, because what is measured afterwards was never redacted.
     */
    val coversReadings: Int? = null,
    /**
     * The [at] of the record [coversReadings] was set for. An app that does not know these fields copies them into the record of its
     * own redaction, where they mean nothing.
     */
    @Serializable(with = InstantSerializer::class) val coversReadingsOf: Instant? = null,
    /** Records of earlier redactions, newest first: what they removed is still missing. Their own [earlier] is empty. */
    val earlier: List<Redaction> = emptyList(),
) {
    /** [coversReadings] if it was set for this record; null: the record speaks for everything. */
    public val readingLimit: Int? get() = coversReadings?.takeIf { coversReadingsOf == at }

    public fun limitedTo(readings: Int): Redaction = copy(coversReadings = readings, coversReadingsOf = at)
}

/** `manifest.json` (PROJECT_FORMAT 4.1). Unknown extension data lives in [extensions]. */
@Serializable
public data class ProjectManifest(
    val format: String = FORMAT_ID,
    val formatVersion: String = ModelJson.FORMAT_VERSION,
    val kind: String = "project",
    val minReaderVersion: String = ModelJson.BASE_MIN_READER,
    val projectId: String,
    val title: String,
    @Serializable(with = InstantSerializer::class) val createdAt: Instant,
    val createdBy: ToolInfo,
    val lastWrittenBy: ToolInfo,
    val forkedFrom: ForkedFrom? = null,
    val units: Units = Units(),
    val synthetic: Boolean,
    val ledgers: Map<String, LedgerCheckpoint> = emptyMap(),
    val files: List<ManifestFile> = emptyList(),
    val derivedLayers: List<DerivedLayerRef> = emptyList(),
    val redaction: Redaction? = null,
    val encryption: JsonElement? = null,
    val extensions: JsonObject = JsonObject(emptyMap()),
) {
    public companion object { public const val FORMAT_ID: String = "metrologie-project" }
}
