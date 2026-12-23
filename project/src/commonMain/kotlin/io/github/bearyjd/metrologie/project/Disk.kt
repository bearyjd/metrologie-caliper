package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.CalibrationRecord
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.LedgerMark
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanSnapshot
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.ProjectState
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.ReadingGroup
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okio.FileSystem
import okio.Path

/** `manifest.json` as bytes, as raw JSON (for unknown-field preservation) and as the typed model. */
internal class ManifestRead(val bytes: ByteArray, val raw: JsonObject, val manifest: ProjectManifest) {
    val sha256: String get() = Sha256.hex(bytes)
}

internal object Disk {
    /** `MAJOR.MINOR` as comparable ints; null if malformed. */
    fun version(s: String): Pair<Int, Int>? {
        val p = s.split('.')
        if (p.size != 2) return null
        return (p[0].toIntOrNull() ?: return null) to (p[1].toIntOrNull() ?: return null)
    }

    private fun cmp(a: Pair<Int, Int>, b: Pair<Int, Int>): Int = if (a.first != b.first) a.first.compareTo(b.first) else a.second.compareTo(b.second)
    fun compare(a: Pair<Int, Int>, b: Pair<Int, Int>): Int = cmp(a, b)

    /** Null if a reader of [ModelJson.FORMAT_VERSION] may open a manifest with these versions, else the reason. */
    fun versionProblem(m: ProjectManifest, readerVersion: String = ModelJson.FORMAT_VERSION): String? {
        val ours = version(readerVersion)!!
        val min = version(m.minReaderVersion) ?: return "malformed minReaderVersion '${m.minReaderVersion}'"
        version(m.formatVersion) ?: return "malformed formatVersion '${m.formatVersion}'"
        if (m.format != ProjectManifest.FORMAT_ID) return "format is '${m.format}', expected '${ProjectManifest.FORMAT_ID}'"
        if (cmp(min, ours) > 0) return "project requires reader ${m.minReaderVersion}; this reader is $readerVersion"
        return null
    }

    fun readManifest(fs: FileSystem, root: Path): ManifestRead {
        val p = root / ProjectPaths.MANIFEST
        if (!fs.exists(p)) throw ProjectException("no manifest.json in $root", listOf(Problem.ManifestUnreadable("manifest.json is missing")))
        val bytes = fs.readBytes(p)
        val raw = Jsons.parseObject(bytes.decodeToString())
            ?: throw ProjectException("manifest.json is not a JSON object", listOf(Problem.ManifestUnreadable("not a JSON object")))
        val typed = try {
            ModelJson.json.decodeFromJsonElement(ProjectManifest.serializer(), raw)
        } catch (e: Exception) {
            throw ProjectException("manifest.json cannot be decoded: ${e.message}", listOf(Problem.ManifestUnreadable(e.message ?: "decode failed")), e)
        }
        return ManifestRead(bytes, raw, typed)
    }

    fun ledgerFiles(fs: FileSystem, root: Path): List<String> =
        fs.filesUnder(root, ProjectPaths.LEDGER_DIR).filter { it.endsWith(".jsonl") }

    fun scanLedger(fs: FileSystem, root: Path, rel: String): ScannedFile =
        ScannedFile.scan(fs.readBytes(root / rel))

    /** Lines excused by `tornTail` events in project-events, as `file#line`. */
    fun excusedLines(fs: FileSystem, root: Path): Set<String> {
        val p = root / Ledgers.PROJECT_EVENTS.path
        if (!fs.exists(p)) return emptySet()
        return ScannedFile.scan(fs.readBytes(p)).entries.mapNotNull { e ->
            val pl = e.payload ?: return@mapNotNull null
            if ((pl["kind"] as? JsonPrimitive)?.content != "tornTail") return@mapNotNull null
            val f = (pl["file"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val l = (pl["line"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            "$f#$l"
        }.toSet()
    }
}

/**
 * Folded project plus what could not be folded. [quarantined] records are intact on disk but excluded from [state]
 * (unknown enum value, missing up-converter, malformed payload): displayed and preserved, never used as evidence
 * (PROJECT_FORMAT 5.1). [retracted] lists `ledger/entityId` tombstones.
 */
public class FoldResult(
    public val state: ProjectState,
    public val quarantined: List<Problem.UndecodableRecord>,
    public val retracted: Set<String>,
)

internal object Folder {
    /** [withMarks] adds [ProjectState.ledgerMarks], which costs a hash of every ledger line; only verification needs them. */
    fun fold(fs: FileSystem, root: Path, migrations: Migrations, withMarks: Boolean = false): FoldResult {
        val quarantine = mutableListOf<Problem.UndecodableRecord>()
        val retracted = linkedSetOf<String>()
        val excused = Disk.excusedLines(fs, root)
        val marks = LinkedHashMap<String, List<LedgerMark>>()

        fun <T> ledger(spec: LedgerSpec, ser: KSerializer<T>): List<T> {
            val p = root / spec.path
            if (!fs.exists(p)) return emptyList()
            val out = mutableListOf<T>()
            fun read(line: ScannedLine, e: RawEntry) {
                if (e.entity != spec.entity) return
                when (e.op) {
                    "RETRACT" -> { retracted += "${spec.name}/${e.entityId}"; return }
                    "PUT" -> Unit
                    else -> { quarantine += Problem.UndecodableRecord(spec.name, e.seq, e.entityId, "unknown op '${e.op}'", line.index); return }
                }
                val payload = e.payload
                if (payload == null) { quarantine += Problem.UndecodableRecord(spec.name, e.seq, e.entityId, "PUT without payload", line.index); return }
                try {
                    out += ModelJson.json.decodeFromJsonElement(ser, migrations.upconvert(e.entity, e.v, payload))
                } catch (ex: Exception) {
                    quarantine += Problem.UndecodableRecord(spec.name, e.seq, e.entityId, ex.message?.lineSequence()?.first() ?: ex::class.simpleName.orEmpty(), line.index)
                }
            }
            val lines = mutableListOf<LedgerMark>()
            for (line in ScannedFile.scan(fs.readBytes(p)).lines) {
                val e = line.entry ?: continue
                read(line, e)
                if (withMarks) lines += LedgerMark(e.hash, e.at, out.size)
            }
            if (withMarks) marks[spec.name] = lines
            return out
        }

        // Not folded, but its lines show when the project went to another phone.
        val events = root / Ledgers.PROJECT_EVENTS.path
        if (withMarks && fs.exists(events)) marks[Ledgers.PROJECT_EVENTS.name] = ScannedFile.scan(fs.readBytes(events)).entries.mapIndexed { i, e -> LedgerMark(e.hash, e.at, i + 1) }

        fun <T> files(dir: String, ser: KSerializer<T>): List<T> = fs.filesUnder(root, dir).filter { it.endsWith(".json") }.mapNotNull { rel ->
            try { ModelJson.json.decodeFromString(ser, fs.readBytes(root / rel).decodeToString()) }
            catch (ex: Exception) { quarantine += Problem.UndecodableRecord(rel, 0, rel, ex.message?.lineSequence()?.first().orEmpty()); null }
        }

        val frames = mutableListOf<RawFrame>()
        for (rel in fs.filesUnder(root, ProjectPaths.RAW_DIR).filter { it.endsWith(".jsonl") }) {
            val sf = ScannedFile.scan(fs.readBytes(root / rel))
            for (l in sf.lines) {
                if (l.text.isBlank() || "$rel#${l.index}" in excused) continue
                try { frames += ModelJson.json.decodeFromString(RawFrame.serializer(), l.text) }
                catch (ex: Exception) { quarantine += Problem.UndecodableRecord(rel, l.index.toLong(), rel, ex.message?.lineSequence()?.first().orEmpty()) }
            }
        }

        val templateHashes = fs.filesUnder(root, ProjectPaths.TEMPLATES_DIR).filter { it.endsWith(".json") }.filter { rel ->
            rel.removePrefix("${ProjectPaths.TEMPLATES_DIR}/").removeSuffix(".json") == Sha256.hex(fs.readBytes(root / rel))
        }.map { it.removePrefix("${ProjectPaths.TEMPLATES_DIR}/").removeSuffix(".json") }.toSet()

        val manifest = try { Disk.readManifest(fs, root).manifest } catch (_: ProjectException) { null }
        val projectId = manifest?.projectId ?: root.name
        val state = ProjectState(
            projectId = projectId,
            synthetic = manifest?.synthetic ?: false,
            measurements = ledger(Ledgers.MEASUREMENTS, Measurement.serializer()),
            rawFrames = frames,
            associations = ledger(Ledgers.ASSOCIATIONS, Association.serializer()),
            readingGroups = ledger(Ledgers.READING_GROUPS, ReadingGroup.serializer()),
            features = ledger(Ledgers.FEATURES, Feature.serializer()),
            assumptions = ledger(Ledgers.ASSUMPTIONS, Assumption.serializer()),
            templateInstances = ledger(Ledgers.TEMPLATE_INSTANCES, TemplateInstance.serializer()),
            storedTemplateHashes = templateHashes,
            calibrations = ledger(Ledgers.CALIBRATIONS, CalibrationRecord.serializer()),
            planDecisions = ledger(Ledgers.PLAN_DECISIONS, PlanDecision.serializer()),
            planSnapshots = files(ProjectPaths.SNAPSHOT_PLAN_DIR, PlanSnapshot.serializer()),
            modelIRs = files(ProjectPaths.SNAPSHOT_MODEL_DIR, ModelIR.serializer()),
            manifest = manifest,
            exportProfile = manifest?.redaction?.profile ?: ExportProfile.FULL,
            ledgerMarks = marks,
        )
        return FoldResult(state, quarantine, retracted)
    }
}
