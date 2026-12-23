package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.LedgerChain
import io.github.bearyjd.metrologie.core.model.ModelJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A ledger file (`ledgers/<name>.jsonl`) and the entity label written in its entries. */
public class LedgerSpec(public val name: String, public val entity: String) {
    public val path: String get() = ProjectPaths.ledger(name)
    override fun toString(): String = name
}

/** The ledgers of PROJECT_FORMAT section 3 (plus `reading-groups`, needed to fold [io.github.bearyjd.metrologie.core.model.ReadingGroup]). */
public object Ledgers {
    public val PROJECT_EVENTS: LedgerSpec = LedgerSpec("project-events", "projectEvent")
    public val INSTRUMENTS: LedgerSpec = LedgerSpec("instruments", "instrument")
    public val MEASUREMENTS: LedgerSpec = LedgerSpec("measurements", "measurement")
    public val ASSOCIATIONS: LedgerSpec = LedgerSpec("associations", "association")
    public val FEATURES: LedgerSpec = LedgerSpec("features", "feature")
    public val ASSUMPTIONS: LedgerSpec = LedgerSpec("assumptions", "assumption")
    public val TEMPLATE_INSTANCES: LedgerSpec = LedgerSpec("templates-instances", "templateInstance")
    public val FRAMES: LedgerSpec = LedgerSpec("frames", "frame")
    public val PLAN_DECISIONS: LedgerSpec = LedgerSpec("plan-decisions", "planDecision")
    public val CALIBRATIONS: LedgerSpec = LedgerSpec("calibrations", "calibration")
    public val ANNOTATIONS: LedgerSpec = LedgerSpec("annotations", "annotation")
    public val READING_GROUPS: LedgerSpec = LedgerSpec("reading-groups", "readingGroup")

    public val all: List<LedgerSpec> = listOf(
        PROJECT_EVENTS, INSTRUMENTS, MEASUREMENTS, ASSOCIATIONS, FEATURES, ASSUMPTIONS, TEMPLATE_INSTANCES, FRAMES,
        PLAN_DECISIONS, CALIBRATIONS, ANNOTATIONS, READING_GROUPS,
    )

    public fun byName(name: String): LedgerSpec = all.firstOrNull { it.name == name } ?: LedgerSpec(name, name)
}

/**
 * One parsed ledger line. [line] is the exact text (without LF) and is never altered: its bytes are part of the hash
 * chain. Parsing is lenient (unknown envelope fields and unknown [op] strings are tolerated and preserved).
 */
public class RawEntry internal constructor(public val line: String, public val json: JsonObject) {
    public val seq: Long = (json["seq"] as? JsonPrimitive)?.longOrNull ?: -1L
    public val prev: String? = (json["prev"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    public val entity: String = str("entity") ?: ""
    public val v: Int = (json["v"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 1
    public val entityId: String = str("entityId") ?: ""
    public val revision: Int = (json["revision"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 0
    public val op: String = str("op") ?: ""
    public val payload: JsonObject? get() = json["payload"] as? JsonObject
    /** When it was written; null if the stamp cannot be read. */
    internal val at: ClockStamp? get() =
        try { json["at"]?.let { ModelJson.json.decodeFromJsonElement(ClockStamp.serializer(), it) } } catch (_: Exception) { null }
    public val hash: String by lazy { LedgerChain.hashLine(line) }

    private fun str(k: String): String? = (json[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    internal companion object {
        fun parse(line: String): RawEntry? {
            val o = Jsons.parseObject(line) ?: return null
            val seq = (o["seq"] as? JsonPrimitive)?.longOrNull ?: return null
            if (o["entity"] !is JsonPrimitive || seq < 0) return null
            return RawEntry(line, o)
        }
    }
}

/** A line of a JSONL file with its zero-based position; [entry] is null if it is not a ledger entry. */
internal class ScannedLine(val index: Int, val text: String, val entry: RawEntry?, val terminated: Boolean)

/** Result of reading a ledger file: lines in order. An unterminated final line has `terminated = false`. */
internal class ScannedFile(val lines: List<ScannedLine>) {
    val entries: List<RawEntry> get() = lines.mapNotNull { it.entry }
    val tail: ScannedLine? get() = lines.lastOrNull()?.takeIf { !it.terminated }

    companion object {
        fun scan(bytes: ByteArray): ScannedFile {
            if (bytes.isEmpty()) return ScannedFile(emptyList())
            val text = bytes.decodeToString()
            val parts = text.split('\n')
            val out = ArrayList<ScannedLine>(parts.size)
            parts.forEachIndexed { i, p ->
                val last = i == parts.size - 1
                if (last && p.isEmpty()) return@forEachIndexed          // text ended with LF
                out += ScannedLine(i, p, RawEntry.parse(p), terminated = !last)
            }
            return ScannedFile(out)
        }
    }
}

internal fun JsonElement?.isNullish(): Boolean = this == null || this is JsonNull

/** Encodes an envelope object to a single compact line with `prev` set from [previousLine] (null for genesis). */
internal fun linkLine(entry: JsonObject, previousLine: String?): String {
    val m = LinkedHashMap<String, JsonElement>(entry)
    m["prev"] = previousLine?.let { JsonPrimitive(LedgerChain.hashLine(it)) } ?: JsonNull
    return ModelJson.json.encodeToString(JsonObject.serializer(), JsonObject(m))
}
