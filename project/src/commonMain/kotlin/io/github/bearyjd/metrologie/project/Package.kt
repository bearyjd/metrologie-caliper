package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ForkedFrom
import io.github.bearyjd.metrologie.core.model.LedgerChain
import io.github.bearyjd.metrologie.core.model.LedgerCheckpoint
import io.github.bearyjd.metrologie.core.model.ManifestFile
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.Sha256
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.FileSystem
import okio.Path

/** Thrown by an [ArchiveCodec] for an archive that violates the import safety rules. */
public class ArchiveException(message: String) : Exception(message)

/** Bounds for untrusted archives (PROJECT_FORMAT 11.1 step 1). Defaults are generous but finite. */
public class ImportLimits(
    public val maxEntries: Int = 100_000,
    public val maxEntryBytes: Long = 4L shl 30,
    public val maxTotalBytes: Long = 16L shl 30,
    /** Maximum uncompressed / compressed ratio for entries over 1 MiB. */
    public val maxRatio: Int = 1000,
)

/** Container codec for `.metrologie` ZIP archives; the JVM implementation is [ZipArchiveCodec] (jvmMain). */
public interface ArchiveCodec {
    /** Writes [relPaths] (project-relative, `/` separated, in this order) from [root] into a new archive at [dest]. */
    public fun write(fs: FileSystem, root: Path, relPaths: List<String>, dest: Path)

    /** Extracts into the empty directory [dest], enforcing [ProjectPaths.problem] and [limits]. Returns the extracted paths. */
    public fun extract(fs: FileSystem, archive: Path, dest: Path, limits: ImportLimits): List<String>
}

public class ExportResult(public val archive: Path, public val sourceManifestSha256: String, public val archiveManifestSha256: String, public val redaction: io.github.bearyjd.metrologie.core.model.Redaction?)

public sealed interface ImportOutcome {
    public data class Imported(val projectId: String, val dir: Path, val warnings: List<Problem>) : ImportOutcome
    /** The local project was a prefix of the incoming one and was replaced; the previous directory is kept in [superseded]. */
    public data class Updated(val projectId: String, val dir: Path, val superseded: Path) : ImportOutcome
    public data class AlreadyCurrent(val projectId: String, val dir: Path) : ImportOutcome
    /** Ledgers diverged: imported as a new project with `forkedFrom` (no merge in v1). */
    public data class Forked(val projectId: String, val forkedFrom: ForkedFrom, val dir: Path) : ImportOutcome
    public data class Rejected(val reason: String, val problems: List<Problem>) : ImportOutcome
}

/** Copies a project into a new tree through a [Rewrite] (redacted export, format migration) and re-chains the ledgers. */
internal object Stager {
    fun stage(fs: FileSystem, src: Path, dst: Path, rw: Rewrite) {
        val read = Disk.readManifest(fs, src)
        val excused = Disk.excusedLines(fs, src)
        fs.createDirectories(dst)
        rw.prepare(sequence {
            for (rel in Disk.ledgerFiles(fs, src)) ScannedFile.scan(fs.readBytes(src / rel)).entries.forEach { yield(it.json) }
            for (f in read.manifest.files) if (f.role == "raw-log")
                yieldAll(fs.readBytes(src / f.path).decodeToString().lineSequence().mapNotNull { if (it.isEmpty()) null else Jsons.parseObject(it) })
        })

        val newHashes = HashMap<String, Map<String, String>>()   // ledger -> hash of a line -> hash of the line it became
        val checkpoints = sortedMapOf<String, LedgerCheckpoint>()
        for (rel in Disk.ledgerFiles(fs, src)) {
            val name = rel.removePrefix("${ProjectPaths.LEDGER_DIR}/").removeSuffix(".jsonl")
            val lines = mutableListOf<String>()
            val hashes = HashMap<String, String>()
            var lastSeq = -1L
            for (l in ScannedFile.scan(fs.readBytes(src / rel)).lines) {
                val e = l.entry ?: continue
                val transformed = rw.entry(name, e.json)
                val prevHash = lines.lastOrNull()?.let(LedgerChain::hashLine)
                val withPrev = JsonObject(transformed + ("prev" to (prevHash?.let { JsonPrimitive(it) } ?: JsonNull)))
                lines += if (withPrev == e.json) e.line else linkLine(transformed, lines.lastOrNull())
                hashes[e.hash] = LedgerChain.hashLine(lines.last())
                lastSeq = e.seq
            }
            newHashes[name] = hashes
            if (lines.isEmpty()) continue
            fs.durableWrite(dst / rel, (lines.joinToString("\n") + "\n").encodeToByteArray())
            checkpoints[name] = LedgerCheckpoint(lines.size.toLong(), rel, LedgerChain.head(lines), lastSeq)
        }

        val out = mutableListOf<ManifestFile>()
        for (f in read.manifest.files) {
            val bytes = rw.file(f, fs.readBytes(src / f.path))?.let { if (f.role == "snapshot-plan" || f.role == "snapshot-model") withNewHeads(it, newHashes) else it } ?: continue
            val path = rw.mapPath(f.path)
            fs.durableWrite(dst / path, bytes)
            out += f.copy(path = path, size = bytes.size.toLong(), sha256 = Sha256.hex(bytes))
        }
        for ((path, role, bytes) in rw.extraFiles()) {
            fs.durableWrite(dst / path, bytes)
            out += ManifestFile(path, bytes.size.toLong(), Sha256.hex(bytes), role, "application/json", true, read.manifest.createdAt)
        }
        // files that were present but unlisted are not carried: the manifest is the file table
        val m = rw.manifest(read.manifest).copy(ledgers = checkpoints, files = out.sortedBy { it.path })
        var obj = ModelJson.json.encodeToJsonElement(ProjectManifest.serializer(), m) as JsonObject
        obj = UnknownFields.merge(obj, UnknownFields.diff(read.raw, ModelJson.json.encodeToJsonElement(ProjectManifest.serializer(), read.manifest) as JsonObject))
        obj = rw.manifestJson(obj)
        val bytes = Jsons.canonical(obj).encodeToByteArray()
        fs.durableWrite(dst / ProjectPaths.MANIFEST, bytes)
        fs.durableWrite(dst / ProjectPaths.MANIFEST_SHA256, (Sha256.hex(bytes) + "\n").encodeToByteArray())
    }

    /** A copied snapshot names the copied ledger lines, or nobody could tell what was recorded when it was made. A head that names no line stays as it is. */
    private fun withNewHeads(snapshot: ByteArray, newHashes: Map<String, Map<String, String>>): ByteArray {
        val o = Jsons.parseObject(snapshot.decodeToString()) ?: return snapshot
        val old = o["ledgerHeads"] as? JsonObject ?: return snapshot
        val new = JsonObject(old.mapValues { (name, h) -> (h as? JsonPrimitive)?.content?.let { newHashes[name]?.get(it) }?.let(::JsonPrimitive) ?: h })
        return if (new == old) snapshot else Jsons.compact(JsonObject(o + ("ledgerHeads" to new))).encodeToByteArray()
    }
}

/**
 * `.metrologie` packaging: export by profile, safe import with verification and identity handling, and successor
 * migration. Archive I/O is delegated to an [ArchiveCodec]; everything else is platform independent.
 */
public class ProjectPackager(private val fs: FileSystem, private val codec: ArchiveCodec, private val config: StoreConfig) {

    /**
     * Exports [store] to [dest]. FULL copies every file verbatim. A redaction record from an earlier import stays, with the
     * readings it covers. Other profiles stage a redacted copy (new blobs, re-chained
     * ledgers, `redaction` recorded in the manifest) and never modify the source project, except for appending an `export`
     * event to its `project-events` ledger.
     */
    public suspend fun export(store: ProjectStore, dest: Path, options: ExportOptions = ExportOptions()): ExportResult {
        store.sealRawSegments()
        val pre = store.verify(includeInvariants = false).errors
        if (pre.isNotEmpty()) throw ProjectException("refusing to export a project with integrity errors: ${pre.first().subject}: ${pre.first().message}", pre)
        store.limitRedaction(measuredOn = true)
        val before = store.manifestSha256()
        store.appendEvent("export", JsonObject(mapOf("profile" to JsonPrimitive(options.profile.name), "sourceManifestSha256" to JsonPrimitive(before))))
        store.checkpoint()
        val sourceHash = store.manifestSha256()
        val root = store.root
        if (options.profile == io.github.bearyjd.metrologie.core.model.ExportProfile.FULL) {
            val paths = fs.allFiles(root).sortedBy { if (it == ProjectPaths.MANIFEST) "" else it }
            codec.write(fs, root, paths, dest)
            return ExportResult(dest, sourceHash, sourceHash, null)
        }
        val stage = (root.parent ?: root) / ".export-${store.projectId}-stage"
        if (fs.exists(stage)) fs.deleteRecursively(stage)
        try {
            Stager.stage(fs, root, stage, RedactionRewrite(options, config.stamps().wall))
            val paths = fs.allFiles(stage).sortedBy { if (it == ProjectPaths.MANIFEST) "" else it }
            codec.write(fs, stage, paths, dest)
            val read = Disk.readManifest(fs, stage)
            return ExportResult(dest, sourceHash, read.sha256, read.manifest.redaction)
        } finally {
            if (fs.exists(stage)) fs.deleteRecursively(stage)
        }
    }

    /**
     * Imports an archive into `<projectsRoot>/<projectId>` (PROJECT_FORMAT 11.1): extract to a temp directory with
     * safety limits, check format and versions, verify hashes and chains and run the invariant validator; any error
     * rejects the archive without touching existing projects. A project id in [openProjectIds] is never replaced: an
     * archive that would update it is rejected with a reason (the caller closes the project and imports again), because
     * an open [ProjectStore] keeps writing to the old directory. Identity: new id imports as is; incoming extends local
     * (ledger prefix) updates; identical or older is a no-op; diverged becomes a fork under a new id from [newProjectId].
     */
    public suspend fun import(
        archive: Path, projectsRoot: Path, newProjectId: () -> String, limits: ImportLimits = ImportLimits(),
        openProjectIds: Set<String> = emptySet(),
    ): ImportOutcome {
        fs.createDirectories(projectsRoot)
        val tmp = projectsRoot / ".import-tmp"
        if (fs.exists(tmp)) fs.deleteRecursively(tmp)
        fun reject(reason: String, problems: List<Problem> = emptyList()): ImportOutcome {
            if (fs.exists(tmp)) fs.deleteRecursively(tmp)
            return ImportOutcome.Rejected(reason, problems)
        }
        try {
            fs.createDirectories(tmp)
            codec.extract(fs, archive, tmp, limits)
        } catch (e: ArchiveException) {
            return reject("unsafe archive: ${e.message}")
        }
        val read = try { Disk.readManifest(fs, tmp) } catch (e: ProjectException) { return reject(e.message ?: "unreadable manifest", e.problems) }
        Disk.versionProblem(read.manifest)?.let { return reject(it, listOf(Problem.UnsupportedFormat(it))) }
        if (read.manifest.kind != "project") return reject("archive kind '${read.manifest.kind}' is not importable as a project")
        val id = read.manifest.projectId
        if (ProjectPaths.problem(id) != null || id.contains('/') || id.startsWith(".")) return reject("unsafe project id '$id'")
        val problems = Verifier.verify(fs, tmp, config.migrations, includeInvariants = true)
        if (problems.errors.isNotEmpty()) return reject("verification failed: ${problems.errors.first().subject}: ${problems.errors.first().message}", problems)
        val warnings = problems.filter { it.severity != Severity.ERROR }

        val target = projectsRoot / id
        var finalId = id
        var forked: ForkedFrom? = null
        var superseded: Path? = null
        if (fs.exists(target / ProjectPaths.MANIFEST)) {
            when (relation(target, tmp)) {
                Relation.SAME_OR_OLDER -> { fs.deleteRecursively(tmp); return ImportOutcome.AlreadyCurrent(id, target) }
                Relation.EXTENDS -> {
                    if (id in openProjectIds) return reject("project '$id' is open and this archive updates it; close the project, then import the archive again")
                    val old = projectsRoot / ".superseded" / "$id-${Disk.readManifest(fs, target).sha256.take(12)}"
                    fs.createDirectories(old.parent!!)
                    if (fs.exists(old)) fs.deleteRecursively(old)
                    fs.atomicMove(target, old)
                    superseded = old
                }
                Relation.DIVERGED -> {
                    finalId = newProjectId()
                    if (ProjectPaths.problem(finalId) != null || fs.exists(projectsRoot / finalId)) return reject("new project id '$finalId' is unusable")
                    forked = ForkedFrom(id, read.sha256)
                }
            }
        }
        val store = ProjectStore.open(fs, tmp, config)
        store.limitRedaction(measuredOn = false)
        if (forked != null) store.rebrand(finalId, forked)
        store.appendEvent("import", JsonObject(mapOf(
            "sourceManifestSha256" to JsonPrimitive(read.sha256), "appVersion" to JsonPrimitive(config.tool.appVersion),
            "verification" to JsonPrimitive(if (warnings.isEmpty()) "ok" else "ok with ${warnings.size} warnings"),
            "forkedFrom" to (forked?.let { JsonPrimitive(it.projectId) } ?: JsonNull),
        )))
        store.close()
        val dest = projectsRoot / finalId
        fs.atomicMove(tmp, dest)
        return when {
            forked != null -> ImportOutcome.Forked(finalId, forked, dest)
            superseded != null -> ImportOutcome.Updated(finalId, dest, superseded)
            else -> ImportOutcome.Imported(finalId, dest, warnings)
        }
    }

    private enum class Relation { SAME_OR_OLDER, EXTENDS, DIVERGED }

    /** Compares ledgers other than project-events (those hold device-local open/export/import events) line by line. */
    private fun relation(local: Path, incoming: Path): Relation {
        fun lines(root: Path) = Disk.ledgerFiles(fs, root).associate { rel ->
            rel to ScannedFile.scan(fs.readBytes(root / rel)).entries.map { it.line }
        }.filterKeys { it != Ledgers.PROJECT_EVENTS.path }
        val a = lines(local)
        val b = lines(incoming)
        fun isPrefix(x: List<String>, y: List<String>) = x.size <= y.size && x.indices.all { x[it] == y[it] }
        val names = a.keys + b.keys
        val localPrefix = names.all { isPrefix(a[it].orEmpty(), b[it].orEmpty()) }
        val incomingPrefix = names.all { isPrefix(b[it].orEmpty(), a[it].orEmpty()) }
        return when {
            incomingPrefix -> Relation.SAME_OR_OLDER
            localPrefix -> Relation.EXTENDS
            else -> Relation.DIVERGED
        }
    }

    /**
     * Creates a successor project in [dest] for a MAJOR format change (PROJECT_FORMAT 5.3): new id, `forkedFrom` naming
     * the source manifest hash, a `migration` event, ledgers re-chained from the migrated entries. The source is untouched.
     */
    public suspend fun migrateToSuccessor(source: ProjectStore, dest: Path, newProjectId: String, migration: FormatMigration): ProjectStore {
        val srcHash = source.manifestSha256()
        val rw = object : Rewrite {
            override fun entry(ledger: String, e: JsonObject): JsonObject = migration.entry(ledger, e)
            override fun manifest(m: ProjectManifest): ProjectManifest = m.copy(projectId = newProjectId, forkedFrom = ForkedFrom(source.projectId, srcHash))
            override fun manifestJson(o: JsonObject): JsonObject = migration.manifest(o)
        }
        Stager.stage(fs, source.root, dest, rw)
        val store = ProjectStore.open(fs, dest, config)
        store.appendEvent("migration", JsonObject(mapOf(
            "fromFormat" to JsonPrimitive(migration.fromFormat), "toFormat" to JsonPrimitive(migration.toFormat),
            "tool" to JsonPrimitive(migration.tool), "toolVersion" to JsonPrimitive(migration.toolVersion),
            "sourceManifestSha256" to JsonPrimitive(srcHash),
        )))
        store.checkpoint()
        return store
    }
}
