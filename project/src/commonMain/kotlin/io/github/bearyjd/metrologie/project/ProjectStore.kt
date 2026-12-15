package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.LedgerChain
import io.github.bearyjd.metrologie.core.model.LedgerEntry
import io.github.bearyjd.metrologie.core.model.LedgerOp
import io.github.bearyjd.metrologie.core.model.ManifestFile
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.PlanSnapshot
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.ToolInfo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.FileSystem
import okio.Path

/**
 * Store configuration. [stamps] supplies the monotonic clock stamp (boot id, boot nanos, wall) for events and
 * checkpoints; the store has no clock of its own (`commonMain` has no platform clock and tests need determinism).
 */
public class StoreConfig(
    public val tool: ToolInfo,
    public val stamps: () -> ClockStamp,
    public val actor: ActorInfo = ActorInfo(Actor.APP, tool.appVersion, tool.flavour, tool.deviceModel, null),
    public val migrations: Migrations = Migrations.DEFAULT,
    /** Raw segment size at which a segment is sealed and a new one started (PROJECT_FORMAT 8.1). */
    public val maxRawSegmentBytes: Long = 1L shl 20,
)

/** Bytes by category; photos dominate real projects (PROJECT_FORMAT section 10). */
public class SizeReport(
    public val totalBytes: Long,
    public val manifestBytes: Long,
    public val ledgerBytes: Map<String, Long>,
    public val rawBytes: Long,
    public val bytesByRole: Map<String, Long>,
    public val unlistedBytes: Long,
    public val largest: List<Pair<String, Long>>,
)

public class BlobRef(public val path: String, public val sha256: String, public val size: Long)

/**
 * A project directory over an Okio [FileSystem] (ADR-0010). Single writer: all mutators are `suspend` and serialised
 * by a mutex, so concurrent appends receive consecutive sequence numbers and a valid hash chain. Every ledger append is
 * one write plus flush (fsync on the JVM) before returning; the manifest is rewritten atomically at checkpoints.
 * Ledger lines are never rewritten.
 */
public class ProjectStore private constructor(
    private val fs: FileSystem,
    public val root: Path,
    private val config: StoreConfig,
    private var manifest: ProjectManifest,
    private val manifestExtras: JsonObject,
    private val fileExtras: MutableMap<String, JsonObject>,
    private val readOnly: Boolean,
) {
    private val mutex = Mutex()
    private val ledgers = HashMap<String, LedgerState>()
    private val files = LinkedHashMap<String, ManifestFile>()
    private val rawWriters = HashMap<String, RawSegment>()

    /** Recovery actions taken and integrity notes found when this store was opened. */
    public var openNotes: List<String> = emptyList()
        private set

    private class LedgerState(val spec: LedgerSpec) {
        var count: Long = 0
        var lastLine: String? = null
        var lastEntry: RawEntry? = null
        val latest = HashMap<String, RawEntry>()
        val latestPut = HashMap<String, RawEntry>()
        val nextSeq: Long get() = (lastEntry?.seq ?: -1L) + 1
    }

    private class RawSegment(val path: String, var size: Long, val index: Int)

    public val manifestSnapshot: ProjectManifest get() = manifest
    public val projectId: String get() = manifest.projectId

    // ------------------------------------------------------------------ create / open

    public companion object {
        /** Creates a new, empty project at [root] (which must not already contain a project). */
        public fun create(
            fs: FileSystem, root: Path, projectId: String, title: String, config: StoreConfig, synthetic: Boolean = false,
            forkedFrom: io.github.bearyjd.metrologie.core.model.ForkedFrom? = null,
        ): ProjectStore {
            if (fs.exists(root / ProjectPaths.MANIFEST)) throw ProjectException("a project already exists at $root")
            fs.createDirectories(root)
            val m = ProjectManifest(
                projectId = projectId, title = title, createdAt = config.stamps().wall, createdBy = config.tool,
                lastWrittenBy = config.tool, forkedFrom = forkedFrom, synthetic = synthetic,
            )
            val store = ProjectStore(fs, root, config, m, JsonObject(emptyMap()), HashMap(), false)
            store.appendEventLocked("created", JsonObject(mapOf("title" to JsonPrimitive(title))))
            store.checkpointLocked()
            return store
        }

        /**
         * Opens an existing project. Refuses (throws [ProjectException]) if `minReaderVersion` exceeds this reader.
         * Unless [readOnly], performs crash recovery: terminates torn final lines (kept in place as evidence and
         * recorded as `tornTail` events), seals raw segments left open, deletes stale temp files and recomputes the
         * manifest checkpoint from the ledgers, which are authoritative (PROJECT_FORMAT 7.3).
         */
        public fun open(fs: FileSystem, root: Path, config: StoreConfig, readOnly: Boolean = false): ProjectStore {
            val read = Disk.readManifest(fs, root)
            Disk.versionProblem(read.manifest)?.let { throw ProjectException(it, listOf(Problem.UnsupportedFormat(it))) }
            val extras = UnknownFields.diff(read.raw, ModelJson.json.encodeToJsonElement(ProjectManifest.serializer(), read.manifest) as JsonObject)
            val fe = HashMap<String, JsonObject>()
            val rawFiles = read.raw["files"] as? JsonArray
            if (rawFiles != null && rawFiles.size == read.manifest.files.size) {
                val knownFiles = (ModelJson.json.encodeToJsonElement(ProjectManifest.serializer(), read.manifest) as JsonObject)["files"] as JsonArray
                rawFiles.forEachIndexed { i, r ->
                    val d = UnknownFields.diff(r as JsonObject, knownFiles[i] as JsonObject)
                    if (d.isNotEmpty()) fe[read.manifest.files[i].path] = d
                }
            }
            val store = ProjectStore(fs, root, config, read.manifest, extras, fe, readOnly)
            store.load(read)
            return store
        }
    }

    private fun load(read: ManifestRead) {
        read.manifest.files.forEach { files[it.path] = it }
        val notes = mutableListOf<String>()
        val tornEvents = mutableListOf<JsonObject>()
        for (rel in Disk.ledgerFiles(fs, root)) {
            val name = rel.removePrefix("${ProjectPaths.LEDGER_DIR}/").removeSuffix(".jsonl")
            val sf = Disk.scanLedger(fs, root, rel)
            val st = LedgerState(Ledgers.byName(name))
            for (e in sf.entries) track(st, e)
            ledgers[name] = st
            val tail = sf.tail
            if (tail != null && !readOnly) {
                fs.durableAppend(root / rel, "\n".encodeToByteArray())
                if (tail.entry == null) {
                    tornEvents += tornEvent(rel, tail)
                    notes += "torn tail in $rel line ${tail.index} (${tail.text.encodeToByteArray().size} bytes) kept as evidence"
                }
            }
        }
        if (!readOnly) {
            fs.listRecursively(root).filter { it.name.endsWith(ProjectPaths.TMP_SUFFIX) }.toList().forEach { fs.delete(it) }
            // raw segments: terminate torn tails, adopt segments left open by a crash
            for (rel in fs.filesUnder(root, ProjectPaths.RAW_DIR).filter { it.endsWith(".jsonl") }) {
                val sf = ScannedFile.scan(fs.readBytes(root / rel))
                sf.tail?.let { t ->
                    fs.durableAppend(root / rel, "\n".encodeToByteArray())
                    val ok = try { ModelJson.json.decodeFromString(RawFrame.serializer(), t.text); true } catch (_: Exception) { false }
                    if (!ok) { tornEvents += tornEvent(rel, t); notes += "torn tail in $rel line ${t.index} kept as evidence" }
                }
                if (rel !in files) { files[rel] = describe(rel, "raw-log", "application/x-ndjson", emptyList()); notes += "sealed raw segment $rel left open" }
            }
            val sidecar = root / ProjectPaths.MANIFEST_SHA256
            val mismatch = !fs.exists(sidecar) || fs.readBytes(sidecar).decodeToString().trim() != read.sha256
            if (mismatch) {
                notes += "manifest.sha256 does not match manifest.json at open"
                tornEvents += JsonObject(mapOf("kind" to JsonPrimitive("manifestHashMismatchAtOpen"), "manifestSha256" to JsonPrimitive(read.sha256)))
            }
            tornEvents.forEach { appendEventLocked(((it["kind"] as JsonPrimitive).content), JsonObject(it.filterKeys { k -> k != "kind" })) }
            if (tornEvents.isNotEmpty() || notes.isNotEmpty() || checkpointsStale()) checkpointLocked()
        }
        openNotes = notes
    }

    private fun tornEvent(rel: String, t: ScannedLine) = JsonObject(mapOf(
        "kind" to JsonPrimitive("tornTail"), "file" to JsonPrimitive(rel), "line" to JsonPrimitive(t.index),
        "bytes" to JsonPrimitive(t.text.encodeToByteArray().size),
    ))

    private fun track(st: LedgerState, e: RawEntry) {
        st.count++
        st.lastLine = e.line
        st.lastEntry = e
        st.latest[e.entityId] = e
        if (e.op == "PUT") st.latestPut[e.entityId] = e
    }

    private fun checkpointsStale(): Boolean = computeCheckpoints() != manifest.ledgers

    // ------------------------------------------------------------------ ledgers

    private fun state(spec: LedgerSpec): LedgerState = ledgers.getOrPut(spec.name) { LedgerState(spec) }

    private fun writable() { if (readOnly) throw ProjectException("project opened read-only") }

    private fun appendEntry(
        spec: LedgerSpec, entityId: String, revision: Int, op: LedgerOp, payload: JsonObject?, actor: ActorInfo, at: ClockStamp,
        reason: String?, v: Int,
    ): RawEntry {
        writable()
        val st = state(spec)
        val entry = LedgerEntry(
            seq = st.nextSeq, prev = null, entity = spec.entity, v = v, entityId = entityId, revision = revision, op = op,
            at = at, actor = actor, reason = reason, payload = payload,
        )
        val line = LedgerChain.encodeNext(LedgerEntry.serializer(JsonObject.serializer()), st.lastLine, entry)
        fs.durableAppend(root / spec.path, (line + "\n").encodeToByteArray())   // acknowledged only after the flush
        val raw = RawEntry.parse(line) ?: throw IllegalStateException("encoder produced an unparseable line")
        track(st, raw)
        return raw
    }

    /**
     * Appends a new PUT revision of [entityId]. Unknown fields present on the previous revision are copied over
     * unchanged (PROJECT_FORMAT 5.2 rule 2). [revision] defaults to the previous entry's revision + 1.
     */
    public suspend fun <T> put(
        spec: LedgerSpec, serializer: KSerializer<T>, entityId: String, payload: T, actor: ActorInfo = config.actor,
        revision: Int? = null, reason: String? = null, at: ClockStamp = config.stamps(),
    ): RawEntry = mutex.withLock {
        val st = state(spec)
        var encoded = ModelJson.json.encodeToJsonElement(serializer, payload) as JsonObject
        st.latestPut[entityId]?.let { prev ->
            val old = prev.payload
            if (old != null) {
                val converted = try { config.migrations.upconvert(prev.entity, prev.v, old) } catch (_: Exception) { old }
                encoded = UnknownFields.merge(encoded, UnknownFields.extract(serializer, converted))
            }
        }
        appendEntry(spec, entityId, revision ?: ((st.latest[entityId]?.revision ?: 0) + 1), LedgerOp.PUT, encoded, actor, at, reason, config.migrations.currentVersion(spec.entity))
    }

    /** Appends a PUT with an already-built payload at schema version [v] (used by importers and migration tests). */
    public suspend fun putRaw(
        spec: LedgerSpec, entityId: String, payload: JsonObject, v: Int = config.migrations.currentVersion(spec.entity),
        revision: Int? = null, actor: ActorInfo = config.actor, reason: String? = null, at: ClockStamp = config.stamps(),
    ): RawEntry = mutex.withLock {
        val st = state(spec)
        appendEntry(spec, entityId, revision ?: ((st.latest[entityId]?.revision ?: 0) + 1), LedgerOp.PUT, payload, actor, at, reason, v)
    }

    /** Appends a tombstone. The entity's history stays in the ledger; its current state is "retracted". */
    public suspend fun retract(
        spec: LedgerSpec, entityId: String, reason: String?, actor: ActorInfo = config.actor, at: ClockStamp = config.stamps(),
    ): RawEntry = mutex.withLock {
        val st = state(spec)
        appendEntry(spec, entityId, (st.latest[entityId]?.revision ?: 0) + 1, LedgerOp.RETRACT, null, actor, at, reason, config.migrations.currentVersion(spec.entity))
    }

    /** Appends a `project-events` entry `{kind, ...data}` (migrations, imports, exports, checkpoints, torn tails). */
    public suspend fun appendEvent(kind: String, data: JsonObject = JsonObject(emptyMap()), reason: String? = null): RawEntry =
        mutex.withLock { appendEventLocked(kind, data, reason) }

    private fun appendEventLocked(kind: String, data: JsonObject, reason: String? = null): RawEntry {
        val st = state(Ledgers.PROJECT_EVENTS)
        val payload = JsonObject(mapOf("kind" to JsonPrimitive(kind)) + data)
        return appendEntry(Ledgers.PROJECT_EVENTS, "event-${st.nextSeq}", 1, LedgerOp.PUT, payload, config.actor, config.stamps(), reason, config.migrations.currentVersion(Ledgers.PROJECT_EVENTS.entity))
    }

    /** Named checkpoint: an event recording every ledger head plus [label] (PROJECT_FORMAT 7.2). */
    public suspend fun createCheckpoint(label: String): RawEntry = mutex.withLock {
        val heads = JsonObject(ledgers.filter { it.value.count > 0 && it.key != Ledgers.PROJECT_EVENTS.name }.toSortedMap().mapValues { (_, st) ->
            JsonObject(mapOf("headSeq" to JsonPrimitive(st.lastEntry!!.seq), "headHash" to JsonPrimitive(st.lastEntry!!.hash)))
        })
        appendEventLocked("checkpoint", JsonObject(mapOf("label" to JsonPrimitive(label), "heads" to heads)))
    }

    /** All valid entries of [spec] in order (read from disk). */
    public fun entries(spec: LedgerSpec): List<RawEntry> =
        if (fs.exists(root / spec.path)) ScannedFile.scan(fs.readBytes(root / spec.path)).entries else emptyList()

    /** Every revision of [entityId], oldest first: the revision history is the ledger itself. */
    public fun history(spec: LedgerSpec, entityId: String): List<RawEntry> = entries(spec).filter { it.entityId == entityId }

    /** The newest entry for [entityId] (a RETRACT means the entity is currently retracted), or null. */
    public fun latest(spec: LedgerSpec, entityId: String): RawEntry? = ledgers[spec.name]?.latest?.get(entityId)

    /** Entries of the `checkpoint` events, oldest first. */
    public fun checkpoints(): List<RawEntry> = entries(Ledgers.PROJECT_EVENTS).filter { (it.payload?.get("kind") as? JsonPrimitive)?.content == "checkpoint" }

    // ------------------------------------------------------------------ raw frames

    /** Appends frames to the current open raw segment for (instrument, session) with one flush (PROJECT_FORMAT 8). */
    public suspend fun appendRawFrames(instrumentId: String, frames: List<RawFrame>): Unit = mutex.withLock {
        writable()
        if (frames.isEmpty()) return@withLock
        for ((session, group) in frames.groupBy { it.session }) {
            val text = group.joinToString("") { ModelJson.json.encodeToString(RawFrame.serializer(), it) + "\n" }.encodeToByteArray()
            var seg = rawWriters["$instrumentId/$session"]
            if (seg != null && seg.size > 0 && seg.size + text.size > config.maxRawSegmentBytes) {
                sealLocked(seg.path); rawWriters.remove("$instrumentId/$session"); checkpointLocked(); seg = null
            }
            if (seg == null) {
                val prefix = "${ProjectPaths.RAW_DIR}/$instrumentId/$session-"
                val next = (fs.filesUnder(root, "${ProjectPaths.RAW_DIR}/$instrumentId").filter { it.startsWith(prefix) }
                    .mapNotNull { it.removePrefix(prefix).removeSuffix(".jsonl").toIntOrNull() }.maxOrNull() ?: 0) + 1
                val path = prefix + next.toString().padStart(4, '0') + ".jsonl"
                ProjectPaths.problem(path)?.let { throw ProjectException("invalid raw segment path $path: $it") }
                seg = RawSegment(path, 0, next)
                rawWriters["$instrumentId/$session"] = seg
            }
            fs.durableAppend(root / seg.path, text)
            seg.size += text.size
        }
    }

    public suspend fun appendRawFrame(instrumentId: String, frame: RawFrame): Unit = appendRawFrames(instrumentId, listOf(frame))

    /** Seals every open raw segment (session end, size, close): hashes it and lists it in the manifest. */
    public suspend fun sealRawSegments(): Unit = mutex.withLock { sealAllLocked(); checkpointLocked() }

    private fun sealAllLocked() { rawWriters.values.toList().forEach { sealLocked(it.path) }; rawWriters.clear() }

    private fun sealLocked(rel: String) { files[rel] = describe(rel, "raw-log", "application/x-ndjson", emptyList()) }

    // ------------------------------------------------------------------ blobs

    private fun describe(rel: String, role: String, mediaType: String, refs: List<String>, bytes: ByteArray = fs.readBytes(root / rel)) =
        ManifestFile(rel, bytes.size.toLong(), Sha256.hex(bytes), role, mediaType, true, config.stamps().wall, refs)

    private fun inferRole(path: String): Pair<String, String> {
        val ext = path.substringAfterLast('.', "")
        val media = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "json" -> "application/json"; "jsonl" -> "application/x-ndjson"
            "ply" -> "application/octet-stream"; "glb" -> "model/gltf-binary"; "zst" -> "application/zstd"; "svg" -> "image/svg+xml"
            "csv" -> "text/csv"; "stl" -> "model/stl"; "dxf" -> "image/vnd.dxf"; "md" -> "text/markdown"; else -> "application/octet-stream"
        }
        val role = when {
            path.startsWith("photos/") -> if (path.endsWith(".capture.json")) "photo-meta" else "photo"
            path.startsWith("depth/") -> if (path.contains(".conf8.")) "depth-confidence" else "depth"
            path.startsWith("scans/") -> if (ext == "ply") "pointcloud" else "mesh"
            path.startsWith("templates/") -> "template"
            path.startsWith("snapshots/plan/") -> "snapshot-plan"
            path.startsWith("snapshots/model/") -> "snapshot-model"
            path.startsWith("snapshots/analysis/") -> "snapshot-analysis"
            path.startsWith("raw/") -> "raw-log"
            path.startsWith("inspector/") -> "inspector-log"
            path.startsWith("calibration/") -> "calibration-observations"
            path.startsWith("exports/") -> "export"
            path.startsWith("derived/") -> "derived"
            else -> "document"
        }
        return role to media
    }

    /**
     * Writes an immutable blob (write-once, content hashed) and lists it in the manifest. Writing the same bytes to
     * the same path again is a no-op; different bytes to an existing path throw. The manifest is checkpointed.
     */
    public suspend fun putBlob(
        path: String, bytes: ByteArray, role: String? = null, mediaType: String? = null, refs: List<String> = emptyList(),
    ): BlobRef = mutex.withLock {
        writable()
        ProjectPaths.problem(path)?.let { throw ProjectException("invalid blob path '$path': $it") }
        if (path == ProjectPaths.MANIFEST || path == ProjectPaths.MANIFEST_SHA256 || path.startsWith("${ProjectPaths.LEDGER_DIR}/"))
            throw ProjectException("'$path' is not a blob path")
        val hash = Sha256.hex(bytes)
        files[path]?.let { existing ->
            if (existing.sha256 == hash) return@withLock BlobRef(path, hash, bytes.size.toLong())
            throw ProjectException("blob '$path' already exists with different content; blobs are immutable")
        }
        val lower = path.lowercase()
        if (files.keys.any { it.lowercase() == lower }) throw ProjectException("blob '$path' collides case-insensitively with an existing path")
        // A crash between the rename of a blob and the manifest checkpoint leaves the file unlisted. The same bytes are adopted;
        // other bytes are somebody else's file and stay refused.
        if (fs.exists(root / path) && !(fs.metadataOrNull(root / path)?.isRegularFile == true && Sha256.hex(fs.readBytes(root / path)) == hash))
            throw ProjectException("'$path' exists on disk but is not listed in the manifest")
        val (r, m) = inferRole(path)
        fs.durableWrite(root / path, bytes)
        files[path] = describe(path, role ?: r, mediaType ?: m, refs, bytes)
        checkpointLocked()
        BlobRef(path, hash, bytes.size.toLong())
    }

    /**
     * Makes the regenerable output under `exports/` hold exactly `exports/<exportId>/` with [outputs] (file name, bytes, media
     * type). Exports are derived and can be made again, so earlier ones (role `export`) are removed, as are files of `exports/` that
     * no manifest lists (leftovers of a crash). A listed file of another role, such as the redaction sidecar
     * `exports/redaction/photo-originals.json` of an imported SHARE package, cannot be regenerated and stays; an output that would
     * overwrite one is refused. Nothing outside `exports/` is touched. This keeps the folder from growing without bound and keeps
     * old meshes out of a shared project.
     */
    public suspend fun replaceExport(exportId: String, outputs: List<Triple<String, ByteArray, String>>): Unit = mutex.withLock {
        writable()
        if (!Regex("[A-Za-z0-9_-]+").matches(exportId)) throw ProjectException("invalid export id '$exportId'")
        val dir = "exports/$exportId/"
        val wanted = outputs.map { dir + it.first }.toSet()
        wanted.forEach { path -> ProjectPaths.problem(path)?.let { throw ProjectException("invalid blob path '$path': $it") } }
        wanted.forEach { path ->
            val clash = files.values.firstOrNull { it.path.equals(path, ignoreCase = true) && it.role != "export" }
            if (clash != null) throw ProjectException("'${clash.path}' is not a regenerable export file (role ${clash.role}); it is not overwritten")
        }
        fun isExportPath(p: String) = p.startsWith("exports/", ignoreCase = true) && p !in wanted
        val listed = files.values.filter { isExportPath(it.path) && it.role == "export" }.map { it.path }
        if (listed.isNotEmpty()) {
            listed.forEach { files.remove(it) }
            checkpointLocked()
        }
        // What is on disk without being listed goes too: a crash can leave such files.
        val unlisted = fs.allFiles(root).filter { isExportPath(it) && it !in files }
        (listed + unlisted).forEach { fs.delete(root / it, mustExist = false) }
        if (fs.exists(root / "exports")) fs.list(root / "exports").filter { it.name != exportId && fs.metadataOrNull(it)?.isDirectory == true && fs.list(it).isEmpty() }
            .forEach { fs.delete(it, mustExist = false) }
        wanted.filter { fs.metadataOrNull(root / it)?.isDirectory == true }.forEach { fs.deleteRecursively(root / it) }
        for ((name, bytes, mediaType) in outputs) {
            val path = dir + name
            val hash = Sha256.hex(bytes)
            if (files[path]?.sha256 == hash && fs.exists(root / path) && Sha256.hex(fs.readBytes(root / path)) == hash) continue
            fs.durableWrite(root / path, bytes)
            files[path] = describe(path, "export", mediaType, emptyList(), bytes)
            checkpointLocked()
        }
    }

    /** Reads a listed blob, verifying size and hash against the manifest. Throws [ProjectException] on mismatch. */
    public fun readBlob(path: String, verify: Boolean = true): ByteArray {
        val bytes = fs.readBytes(root / path)
        val f = files[path]
        if (verify && f != null && (bytes.size.toLong() != f.size || Sha256.hex(bytes) != f.sha256))
            throw ProjectException("blob '$path' does not match its manifest entry", listOf(Problem.HashMismatch(path, f.sha256, Sha256.hex(bytes))))
        return bytes
    }

    public fun blobs(role: String? = null): List<ManifestFile> = files.values.filter { role == null || it.role == role }

    /** Paths under [dir] that are on disk but not listed in the manifest (what a crash between a blob rename and its checkpoint leaves). */
    public fun unlistedPaths(dir: String): List<String> = fs.allFiles(root).filter { it.startsWith("$dir/") && it !in files }

    /** Stores an exact template definition content-addressed (`templates/<sha256>.json`, I-20); returns the hash. */
    public suspend fun putTemplate(json: String): String {
        val hash = Sha256.hex(json)
        putBlob("${ProjectPaths.TEMPLATES_DIR}/$hash.json", json.encodeToByteArray(), "template", "application/json")
        return hash
    }

    public suspend fun putPlanSnapshot(s: PlanSnapshot): BlobRef =
        putBlob("${ProjectPaths.SNAPSHOT_PLAN_DIR}/${s.id}.json", ModelJson.json.encodeToString(PlanSnapshot.serializer(), s).encodeToByteArray())

    public suspend fun putModelIr(m: ModelIR): BlobRef =
        putBlob("${ProjectPaths.SNAPSHOT_MODEL_DIR}/${m.id}.json", ModelJson.json.encodeToString(ModelIR.serializer(), m).encodeToByteArray())

    // ------------------------------------------------------------------ manifest

    private fun computeCheckpoints() = ledgers.values.filter { it.count > 0 }.associate { st ->
        st.spec.name to io.github.bearyjd.metrologie.core.model.LedgerCheckpoint(st.count, st.spec.path, st.lastEntry!!.hash, st.lastEntry!!.seq)
    }.toSortedMap()

    /** Marks the project as containing simulated data (I-14). Takes effect at the next checkpoint. */
    public suspend fun markSynthetic(): Unit = mutex.withLock { manifest = manifest.copy(synthetic = true); checkpointLocked() }

    /** Changes the part title (manifest only; the ledgers are untouched) and records a `renamed` event. */
    public suspend fun rename(title: String): Unit = mutex.withLock {
        writable()
        val old = manifest.title
        appendEventLocked("renamed", JsonObject(mapOf("from" to JsonPrimitive(old), "to" to JsonPrimitive(title))))
        manifest = manifest.copy(title = title)
        checkpointLocked()
    }

    /** Rewrites `manifest.json` and `manifest.sha256` atomically from the ledger heads and the file table. */
    public suspend fun checkpoint(): Unit = mutex.withLock { checkpointLocked() }

    private fun checkpointLocked() {
        writable()
        manifest = manifest.copy(ledgers = computeCheckpoints(), files = files.values.sortedBy { it.path }, lastWrittenBy = config.tool)
        var obj = ModelJson.json.encodeToJsonElement(ProjectManifest.serializer(), manifest) as JsonObject
        obj = UnknownFields.merge(obj, manifestExtras)
        val fl = (obj["files"] as? JsonArray)?.map { el ->
            val o = el as JsonObject
            val extra = fileExtras[(o["path"] as? JsonPrimitive)?.content]
            if (extra == null) o else UnknownFields.merge(o, extra)
        }
        if (fl != null) obj = JsonObject(obj + ("files" to JsonArray(fl)))
        val bytes = Jsons.canonical(obj).encodeToByteArray()
        fs.durableWrite(root / ProjectPaths.MANIFEST, bytes)
        fs.durableWrite(root / ProjectPaths.MANIFEST_SHA256, (Sha256.hex(bytes) + "\n").encodeToByteArray())
    }

    internal suspend fun rebrand(newId: String, forkedFrom: io.github.bearyjd.metrologie.core.model.ForkedFrom): Unit =
        mutex.withLock { manifest = manifest.copy(projectId = newId, forkedFrom = forkedFrom); checkpointLocked() }

    /** SHA-256 of the exact bytes of `manifest.json` (the `manifest_hash` used by companion jobs). */
    public fun manifestSha256(): String = Sha256.hex(fs.readBytes(root / ProjectPaths.MANIFEST))

    /** Seals raw segments and writes the final checkpoint. */
    public suspend fun close(): Unit = mutex.withLock { if (!readOnly) { sealAllLocked(); checkpointLocked() } }

    // ------------------------------------------------------------------ fold / verify / size

    /** Folds the ledgers, raw logs, templates and snapshots on disk into the [io.github.bearyjd.metrologie.core.model.ProjectState] the validators take. */
    public fun fold(): FoldResult = Folder.fold(fs, root, config.migrations)

    /**
     * Full integrity check from disk: manifest hash, file table, ledger chains and checkpoints, raw sequence
     * continuity and (optionally) the DATA_MODEL invariants. Never repairs anything.
     */
    public fun verify(includeInvariants: Boolean = true): List<Problem> = Verifier.verify(fs, root, config.migrations, includeInvariants)

    public fun sizeReport(): SizeReport {
        val all = fs.allFiles(root).associateWith { fs.metadata(root / it).size ?: 0L }
        val byRole = HashMap<String, Long>()
        var unlisted = 0L
        var raw = 0L
        val ledgerBytes = sortedMapOf<String, Long>()
        for ((p, s) in all) {
            when {
                p == ProjectPaths.MANIFEST || p == ProjectPaths.MANIFEST_SHA256 -> Unit
                p.startsWith("${ProjectPaths.LEDGER_DIR}/") -> ledgerBytes[p.removePrefix("${ProjectPaths.LEDGER_DIR}/").removeSuffix(".jsonl")] = s
                else -> {
                    val f = files[p]
                    if (f == null) unlisted += s else byRole[f.role] = (byRole[f.role] ?: 0L) + s
                    if (p.startsWith("${ProjectPaths.RAW_DIR}/")) raw += s
                }
            }
        }
        return SizeReport(
            totalBytes = all.values.sum(), manifestBytes = (all[ProjectPaths.MANIFEST] ?: 0L) + (all[ProjectPaths.MANIFEST_SHA256] ?: 0L),
            ledgerBytes = ledgerBytes, rawBytes = raw, bytesByRole = byRole.toSortedMap(), unlistedBytes = unlisted,
            largest = all.entries.sortedByDescending { it.value }.take(10).map { it.key to it.value },
        )
    }

    internal val fileSystem: FileSystem get() = fs
    internal val configuration: StoreConfig get() = config
}
