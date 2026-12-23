package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.Invariant
import io.github.bearyjd.metrologie.core.model.LedgerCheckpoint
import io.github.bearyjd.metrologie.core.model.LedgerEntry
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ProjectState
import io.github.bearyjd.metrologie.core.model.ProjectValidator
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path

/**
 * Verifies the project directory [root] without opening it as a [ProjectStore]: nothing is written, recovered or
 * repaired. An unreadable manifest is reported as a problem, not thrown.
 */
public fun verifyProject(fs: FileSystem, root: Path, migrations: Migrations = Migrations.DEFAULT): List<Problem> =
    Verifier.verify(fs, root, migrations, includeInvariants = true)

/** Disk-based verification (PROJECT_FORMAT section 6). Reads files fresh; never writes, never repairs. */
internal object Verifier {
    fun verify(fs: FileSystem, root: Path, migrations: Migrations, includeInvariants: Boolean): List<Problem> {
        val out = mutableListOf<Problem>()
        val read = try { Disk.readManifest(fs, root) } catch (e: ProjectException) { return e.problems.ifEmpty { listOf(Problem.ManifestUnreadable(e.message ?: "unreadable")) } }
        val manifest = read.manifest

        // 1. manifest hash against the sidecar
        val sidecar = root / ProjectPaths.MANIFEST_SHA256
        if (!fs.exists(sidecar)) out += Problem.ManifestSidecarMissing()
        else {
            val expected = fs.readBytes(sidecar).decodeToString().trim()
            if (expected != read.sha256) out += Problem.ManifestHashMismatch(expected, read.sha256)
        }
        Disk.versionProblem(manifest)?.let { out += Problem.UnsupportedFormat(it) }

        // 2. file table
        val listed = manifest.files.map { it.path }.toSet()
        manifest.files.forEach { f ->
            ProjectPaths.problem(f.path)?.let { out += Problem.UnsafePath(f.path, it); return@forEach }
            val p = root / f.path
            if (fs.metadataOrNull(p)?.isRegularFile != true) { out += Problem.MissingFile(f.path); return@forEach }
            val bytes = fs.readBytes(p)
            if (bytes.size.toLong() != f.size) out += Problem.SizeMismatch(f.path, f.size, bytes.size.toLong())
            val h = Sha256.hex(bytes)
            if (h != f.sha256) out += Problem.HashMismatch(f.path, f.sha256, h)
        }
        ProjectPaths.caseCollisions(listed + fs.allFiles(root)).forEach { out += Problem.CaseCollision(it) }
        fs.allFiles(root).forEach { rel ->
            if (rel == ProjectPaths.MANIFEST || rel == ProjectPaths.MANIFEST_SHA256 || rel.startsWith("${ProjectPaths.LEDGER_DIR}/") || rel in listed) return@forEach
            ProjectPaths.problem(rel)?.let { out += Problem.UnsafePath(rel, it) } ?: run { out += Problem.UnlistedFile(rel) }
        }

        // 3. ledgers: chain, then checkpoints
        val excused = Disk.excusedLines(fs, root)
        val scanned = Disk.ledgerFiles(fs, root).associateWith { Disk.scanLedger(fs, root, it) }
        val chains = scanned.mapValues { (rel, sf) -> chainProblems(rel, sf, excused, manifest.ledgers.values.firstOrNull { it.file == rel }) }
        chains.values.forEach { out += it }
        manifest.ledgers.forEach { (name, cp) ->
            val rel = cp.file
            val sf = scanned[rel]
            if (sf == null) { if (cp.entries > 0) out += Problem.MissingFile(rel); return@forEach }
            val numbered = sf.lines.filter { it.entry != null }
            val entries = sf.entries
            when {
                entries.size < cp.entries -> {
                    // with an intact chain the lines were cut from the end, so the first missing entry can be named
                    val missing = entries.size.toLong().takeIf { chains[rel].orEmpty().isEmpty() }
                    val first = if (missing == null) "" else "; the first missing entry is seq $missing"
                    // where it belongs: after the last line left, and after any torn line recorded there
                    var line = sf.lines.size
                    while ("$rel#$line" in excused) line++
                    out += Problem.CheckpointMismatch(rel, "ledger has ${entries.size} entries, manifest checkpoint recorded ${cp.entries}$first", line.takeIf { missing != null })
                }
                cp.headSeq >= 0 && entries.getOrNull(cp.headSeq.toInt())?.hash != cp.headHash ->
                    out += Problem.CheckpointMismatch(rel, "hash of entry seq ${cp.headSeq} does not match manifest headHash", numbered.getOrNull(cp.headSeq.toInt())?.index)
            }
        }

        // 4. raw segment continuity
        out += rawProblems(fs, root, excused)

        // 5. invariants
        if (includeInvariants) {
            val fold = Folder.fold(fs, root, migrations, withMarks = true)
            out += fold.quarantined
            var violations = ProjectValidator.validate(fold.state)
            if (fold.state.exportProfile == ExportProfile.DATA_ONLY)   // raw frames are removed by definition (I-21)
                violations = violations.filterNot { it.invariant == Invariant.I2_RAW_FIRST && it.message.startsWith("raw frame ") }
            // The newest model may be from before the last change of the readings (a crash between the two): said, not refused.
            fold.state.modelIRs.maxByOrNull { it.id }?.let { newest ->
                val today = ProjectValidator.i3(ProjectState(fold.state.projectId, measurements = fold.state.measurements, modelIRs = listOf(newest)))
                if (today.isNotEmpty() && violations.none { v -> today.any { it.subject == v.subject } }) out += Problem.ModelOutOfDate(newest.id)
            }
            val older = olderBracketWidths(fold.state, scanned[Ledgers.FEATURES.path])
            out += violations.map {
                if (it.invariant == Invariant.I13_STRING_REFERENCES && it.subject in older && it.message == "feature stock not found") Problem.OlderRecordMissing(it.subject)
                else Problem.InvariantViolated(it)
            }
            val envelopes = scanned.values.flatMap { sf -> sf.entries.mapNotNull { e ->
                try { ModelJson.json.decodeFromJsonElement(LedgerEntry.serializer(JsonObject.serializer()), e.json) } catch (_: Exception) { null }
            } }
            out += ProjectValidator.checkDerivedNeverOverwrites(envelopes).map { Problem.InvariantViolated(it) }
        }
        return out
    }

    /** The definition hash of the `l_bracket` template, which every L-bracket project stores (session tests build one). */
    private const val L_BRACKET_HASH = "27bcbf58e6264a2bebd2d032f7ed2a361056d10fedb191b58961285d976b2c8d"

    /**
     * The one missing reference that is accepted: before #159 the width reading of an L-bracket was associated with the
     * feature `stock`, which its template does not list, and no record of it was written. Returns the ids of exactly those
     * associations: the project is that template, the association is its width, and the features ledger has no entry at all
     * for `stock` (a damaged or unreadable entry is not this case).
     */
    private fun olderBracketWidths(state: ProjectState, features: ScannedFile?): Set<String> {
        val instance = state.templateInstances.lastOrNull() ?: return emptySet()
        if (instance.templateId != "l_bracket" || instance.templateHash != L_BRACKET_HASH) return emptySet()
        if (features?.entries.orEmpty().any { it.entityId == "stock" }) return emptySet()
        return state.associations.filter { a ->
            a.featureId?.v == "stock" && a.techniqueId == "width" && a.targets.all { it.templateInstance == instance.id }
        }.mapTo(HashSet()) { it.id }
    }

    /** Chain: seq counts up from 0 over entry lines; `prev` is the hash of the previous entry line. Excused torn lines are skipped. */
    fun chainProblems(rel: String, sf: ScannedFile, excused: Set<String>, checkpoint: LedgerCheckpoint?): List<Problem> {
        val out = mutableListOf<Problem>()
        var previous: ScannedLine? = null
        var expectedSeq = 0L
        for ((i, l) in sf.lines.withIndex()) {
            val e = l.entry
            if (e == null) {
                if ("$rel#${l.index}" !in excused) out += Problem.LedgerUnparseable(rel, l.index, torn = !l.terminated)
                continue
            }
            if (e.seq != expectedSeq) out += Problem.LedgerSeqGap(rel, l.index, expectedSeq, e.seq)
            if (e.prev != previous?.entry?.hash) {
                // Which side changed? If something written after this line still records its exact bytes, it is the earlier one.
                val confirmed = sf.lines.drop(i + 1).firstNotNullOfOrNull { it.entry }?.prev == e.hash ||
                    (checkpoint != null && checkpoint.headSeq == e.seq && checkpoint.headHash == e.hash)
                out += Problem.ChainBroken(rel, l.index, previous?.index?.takeIf { confirmed && e.seq == expectedSeq })
            }
            expectedSeq = e.seq + 1
            previous = l
        }
        return out
    }

    private fun rawProblems(fs: FileSystem, root: Path, excused: Set<String>): List<Problem> {
        val out = mutableListOf<Problem>()
        val byInstrument = fs.filesUnder(root, ProjectPaths.RAW_DIR).filter { it.endsWith(".jsonl") }.groupBy { it.substringBeforeLast('/') }
        for ((_, files) in byInstrument) {
            val next = HashMap<String, Long>()
            for (rel in files.sorted()) {
                for (l in ScannedFile.scan(fs.readBytes(root / rel)).lines) {
                    if (l.text.isBlank() || "$rel#${l.index}" in excused) continue
                    val f = try { ModelJson.json.decodeFromString(RawFrame.serializer(), l.text) } catch (_: Exception) { continue }
                    val exp = next[f.session]
                    if (exp != null && f.seq != exp) out += Problem.RawSequenceGap(rel, f.session, exp, f.seq)
                    next[f.session] = f.seq + 1
                }
            }
        }
        return out
    }
}
