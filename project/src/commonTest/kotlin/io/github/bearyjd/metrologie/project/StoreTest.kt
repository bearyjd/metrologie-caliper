package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.CalibrationRecord
import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.LedgerChain
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.ProjectValidator
import io.github.bearyjd.metrologie.core.model.ReadingGroup
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.testing.fixtures.Fx
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.Path.Companion.toPath

class GoldenRoundTripTest {
    private val root = "/p".toPath()

    @Test fun goldenProjectsOpenVerifyAndFoldToTheirModelState() {
        for (g in GoldenProjects.all()) {
            val fs = fakeFs()
            fs.writeGolden(root, g)
            val store = ProjectStore.open(fs, root, testConfig())
            assertEquals(emptyList(), store.openNotes, g.name)
            val problems = store.verify()
            // the golden builder does not persist ReadingGroups, so I-16 findings are expected and must match the validator on that state
            val expected = ProjectValidator.validate(g.state.comparable()).map { Problem.InvariantViolated(it) }
            assertEquals(expected, problems, g.name)
            val fold = store.fold()
            assertEquals(emptyList(), fold.quarantined, g.name)
            assertEquals(g.state.comparable(), fold.state.comparable(), g.name)
            // opening a healthy project writes nothing
            assertEquals(g.manifestJson, fs.text(root / "manifest.json"), g.name)
        }
    }

    @Test fun writingThroughTheStoreReproducesTheGoldenState() = runTest {
        for (g in GoldenProjects.all()) {
            val fs = fakeFs()
            val store = ProjectStore.create(fs, root, g.state.projectId, g.manifest.title, testConfig(), synthetic = true)
            g.state.templateInstances.forEach { store.put(Ledgers.TEMPLATE_INSTANCES, TemplateInstance.serializer(), it.id, it, revision = it.revision) }
            g.state.features.forEach { store.put(Ledgers.FEATURES, Feature.serializer(), it.id.v, it, revision = it.revision) }
            g.state.assumptions.forEach { store.put(Ledgers.ASSUMPTIONS, Assumption.serializer(), it.id.v.toString(), it, revision = it.revision) }
            g.state.calibrations.forEach { store.put(Ledgers.CALIBRATIONS, CalibrationRecord.serializer(), it.id.v, it, revision = it.version) }
            g.state.planDecisions.forEach { store.put(Ledgers.PLAN_DECISIONS, PlanDecision.serializer(), it.planItemId.v, it) }
            g.files.filterKeys { it.startsWith("templates/") }.values.forEach { store.putTemplate(it) }
            g.state.planSnapshots.forEach { store.putPlanSnapshot(it) }
            g.state.modelIRs.forEach { store.putModelIr(it) }
            // raw first (I-2), then readings and associations
            g.state.rawFrames.forEach { store.appendRawFrame(it.deviceId!!.v, it) }
            g.state.measurements.forEach { store.put(Ledgers.MEASUREMENTS, Measurement.serializer(), it.id.v, it, revision = it.revision) }
            g.state.associations.forEach { store.put(Ledgers.ASSOCIATIONS, Association.serializer(), it.id, it, revision = it.revision) }
            g.state.readingGroups.forEach { store.put(Ledgers.READING_GROUPS, ReadingGroup.serializer(), it.id, it) }
            store.close()

            val reopened = ProjectStore.open(fs, root, testConfig())
            assertEquals(emptyList(), reopened.verify().filter { it.severity == Severity.ERROR }, g.name)
            assertEquals(g.state.copy(manifest = null), reopened.fold().state.copy(manifest = null), g.name)
            assertEquals(emptyList(), reopened.verify().filter { it.severity != Severity.INFO }, g.name)
            assertTrue(reopened.sizeReport().totalBytes > 0)
        }
    }

    @Test fun sizeAccountingSeparatesLedgersRawAndBlobs() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-size", "size", testConfig())
        store.putBlob("photos/ph-0001.jpg", ByteArray(5000) { 1 })
        store.putBlob("photos/ph-0001.capture.json", "{}".encodeToByteArray())
        val r = store.sizeReport()
        assertEquals(5000L, r.bytesByRole["photo"])
        assertEquals(2L, r.bytesByRole["photo-meta"])
        assertContains(r.ledgerBytes.keys, "project-events")
        assertEquals("photos/ph-0001.jpg", r.largest.first().first)
        assertEquals(0L, r.unlistedBytes)
    }

    @Test fun blobsAreImmutableAndHashChecked() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-blob", "blob", testConfig())
        val a = store.putBlob("photos/a.jpg", byteArrayOf(1, 2, 3))
        assertEquals(a.sha256, store.putBlob("photos/a.jpg", byteArrayOf(1, 2, 3)).sha256)       // idempotent
        assertFailsWith<ProjectException> { store.putBlob("photos/a.jpg", byteArrayOf(9)) }        // immutable
        assertFailsWith<ProjectException> { store.putBlob("photos/A.jpg", byteArrayOf(9)) }        // case collision
        assertFailsWith<ProjectException> { store.putBlob("../evil", byteArrayOf(1)) }
        assertFailsWith<ProjectException> { store.putBlob("/abs", byteArrayOf(1)) }
        assertContentEquals(byteArrayOf(1, 2, 3), store.readBlob("photos/a.jpg"))
        fs.write(root / "photos/a.jpg") { write(byteArrayOf(7, 7, 7)) }
        assertFailsWith<ProjectException> { store.readBlob("photos/a.jpg") }
    }

    @Test fun aBlobACrashLeftUnlistedIsAdoptedByTheSameBytesAndNeverOverwritten() = runTest {
        val fs = fakeFs()
        ProjectStore.create(fs, root, "p-crash", "crash", testConfig())
        // The app died after the blob was renamed into place and before the manifest was written.
        fs.createDirectories(root / "photos")
        fs.write(root / "photos/a.jpg") { write(byteArrayOf(1, 2, 3)) }
        val store = ProjectStore.open(fs, root, testConfig())
        fs.write(root / "photos/b.jpg.tmp") { write(byteArrayOf(1)) }   // a write that failed while the project was open
        assertEquals(listOf("photos/a.jpg"), store.unlistedPaths("photos"))
        fs.delete(root / "photos/b.jpg.tmp")
        assertFailsWith<ProjectException> { store.putBlob("photos/a.jpg", byteArrayOf(9)) }
        assertFailsWith<ProjectException> { store.putBlob("photos/a.jpg", byteArrayOf(1, 2, 4)) }
        assertContentEquals(byteArrayOf(1, 2, 3), fs.read(root / "photos/a.jpg") { readByteArray() }, "refused bytes change nothing")
        assertEquals(emptyList(), store.blobs("photo"))

        assertEquals(3L, store.putBlob("photos/a.jpg", byteArrayOf(1, 2, 3)).size)
        assertEquals(emptyList(), store.unlistedPaths("photos"))
        assertEquals(emptyList(), store.verify(includeInvariants = false))
        assertContentEquals(byteArrayOf(1, 2, 3), ProjectStore.open(fs, root, testConfig()).readBlob("photos/a.jpg"))
    }

    @Test fun revisionHistoryUndoAndNamedCheckpoints() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-hist", "hist", testConfig())
        val g = GoldenProjects.fourHolePlate()
        val f = g.state.features.first()
        store.put(Ledgers.FEATURES, Feature.serializer(), f.id.v, f)
        store.put(Ledgers.FEATURES, Feature.serializer(), f.id.v, f.copy(basis = "edited"))
        val cp = store.createCheckpoint("before retract")
        store.retract(Ledgers.FEATURES, f.id.v, "user undo")
        val h = store.history(Ledgers.FEATURES, f.id.v)
        assertEquals(listOf(1, 2, 3), h.map { it.revision })
        assertEquals(listOf("PUT", "PUT", "RETRACT"), h.map { it.op })
        assertEquals("RETRACT", store.latest(Ledgers.FEATURES, f.id.v)!!.op)
        assertEquals(1, store.checkpoints().size)
        val heads = cp.payload!!["heads"] as JsonObject
        assertEquals(h[1].hash, ((heads["features"] as JsonObject)["headHash"] as JsonPrimitive).content)
        val fold = store.fold()
        assertEquals(2, fold.state.features.size)         // history is kept; the tombstone is reported separately
        assertContains(fold.retracted, "features/${f.id.v}")
    }
}

class RecoveryAndTamperTest {
    private val root = "/p".toPath()
    private val g = GoldenProjects.fourHolePlate()

    private fun opened() = fakeFs().also { it.writeGolden(root, g) }

    @Test fun truncatedLastLineIsKeptAsEvidenceRecordedAndAppendsContinue() = runTest {
        val fs = opened()
        val path = root / "ledgers/measurements.jsonl"
        val original = fs.text(path)
        val lines = original.trimEnd('\n').split('\n')
        val cut = original.dropLast(lines.last().length / 2 + 1)           // tear the last line, no LF
        fs.put(path, cut)
        val before = lines.size

        val store = ProjectStore.open(fs, root, testConfig())
        assertTrue(store.openNotes.any { it.contains("torn tail") })
        assertTrue(fs.text(path).startsWith(cut), "torn bytes remain in place")
        val ev = store.entries(Ledgers.PROJECT_EVENTS).map { it.payload!! }.single { (it["kind"] as JsonPrimitive).content == "tornTail" }
        assertEquals("ledgers/measurements.jsonl", (ev["file"] as JsonPrimitive).content)
        assertEquals(before - 1, (ev["line"] as JsonPrimitive).content.toInt())

        // chain is intact over the surviving entries, the manifest checkpoint was recomputed, nothing else is wrong
        assertEquals(before - 1, store.entries(Ledgers.MEASUREMENTS).size)
        assertEquals(emptyList(), store.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })

        // the next append starts on its own line and extends the chain
        val m = g.state.measurements.last()
        val e = store.put(Ledgers.MEASUREMENTS, Measurement.serializer(), m.id.v, m, revision = 2)
        assertEquals((before - 1).toLong(), e.seq)
        assertEquals(emptyList(), store.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
    }

    @Test fun tornRawFrameTailIsExcusedNotFatal() = runTest {
        val fs = fakeFs()
        val s0 = ProjectStore.create(fs, root, "p-rawtorn", "t", testConfig())
        g.state.rawFrames.take(2).forEach { s0.appendRawFrame("instr-x", it) }
        val raw = fs.listRecursively(root / "raw").first { it.name.endsWith(".jsonl") }
        fs.put(raw, fs.text(raw) + """{"session":"s-fix","seq":99,"chan""")      // crash mid-append of the next frame
        val store = ProjectStore.open(fs, root, testConfig())
        assertTrue(store.openNotes.any { it.contains("torn tail") })
        assertEquals(emptyList(), store.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
    }

    @Test fun middleLineEditBreaksTheChain() {
        val fs = opened()
        val path = root / "ledgers/measurements.jsonl"
        val lines = fs.text(path).trimEnd('\n').split('\n').toMutableList()
        lines[1] = lines[1].replace("\"revision\":1", "\"revision\":7")
        fs.put(path, lines.joinToString("\n") + "\n")
        val p = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p.any { it is Problem.ChainBroken && it.line == 2 }, p.toString())
    }

    @Test fun editingTheLastLineIsCaughtByTheManifestCheckpoint() {
        val fs = opened()
        val path = root / "ledgers/measurements.jsonl"
        val lines = fs.text(path).trimEnd('\n').split('\n').toMutableList()
        lines[lines.lastIndex] = lines.last().replace("\"revision\":1", "\"revision\":8")
        fs.put(path, lines.joinToString("\n") + "\n")
        val p = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p.any { it is Problem.CheckpointMismatch }, p.toString())
    }

    @Test fun deletedAndReorderedLinesAreCaught() {
        val fs = opened()
        val path = root / "ledgers/measurements.jsonl"
        val lines = fs.text(path).trimEnd('\n').split('\n')
        fs.put(path, (lines.take(1) + lines.drop(2)).joinToString("\n") + "\n")
        val p = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p.any { it is Problem.LedgerSeqGap }, p.toString())
        assertTrue(p.any { it is Problem.ChainBroken })
        assertTrue(p.any { it is Problem.CheckpointMismatch })
    }

    @Test fun blobManifestAndSidecarTamperAreCaught() {
        val fs = opened()
        val tpl = fs.listRecursively(root / "templates").first()
        fs.put(tpl, fs.text(tpl) + " ")
        fs.delete(fs.listRecursively(root / "snapshots/plan").first())
        fs.put(root / "extra.bin", "x")
        val p = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p.any { it is Problem.SizeMismatch }, p.toString())
        assertTrue(p.any { it is Problem.HashMismatch })
        assertTrue(p.any { it is Problem.MissingFile })
        assertTrue(p.any { it is Problem.UnlistedFile && it.path == "extra.bin" })

        fs.put(root / "manifest.json", fs.text(root / "manifest.json").replace("\"synthetic\":true", "\"synthetic\":false"))
        val p2 = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p2.any { it is Problem.ManifestHashMismatch }, p2.toString())
    }

    @Test fun rawSequenceGapIsAnIntegrityError() {
        val fs = opened()
        val raw = fs.listRecursively(root / "raw").first { it.name.endsWith(".jsonl") }
        val lines = fs.text(raw).trimEnd('\n').split('\n')
        fs.put(raw, (lines.take(1) + lines.drop(2)).joinToString("\n") + "\n")
        val p = ProjectStore.open(fs, root, testConfig(), readOnly = true).verify(includeInvariants = false)
        assertTrue(p.any { it is Problem.RawSequenceGap }, p.toString())
    }

    @Test fun openingAMajorFromTheFutureIsRefused() {
        val fs = opened()
        fs.put(root / "manifest.json", fs.text(root / "manifest.json").replace("\"minReaderVersion\":\"1.0\"", "\"minReaderVersion\":\"2.0\""))
        val e = assertFailsWith<ProjectException> { ProjectStore.open(fs, root, testConfig()) }
        assertTrue(e.problems.single() is Problem.UnsupportedFormat)
    }

    @Test fun requireReaderRaisesTheGuardOnceAndAnOlderReaderRefusesToOpen() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-guard", "guard", testConfig())
        assertEquals("1.0", store.manifestSnapshot.minReaderVersion)
        assertEquals("1.3", store.manifestSnapshot.formatVersion)
        store.requireReader("1.1")
        store.requireReader("1.0")   // never lowers
        assertEquals("1.1", store.manifestSnapshot.minReaderVersion)
        val m = ProjectStore.open(fs, root, testConfig()).manifestSnapshot
        assertEquals("1.1", m.minReaderVersion)
        assertEquals(null, Disk.versionProblem(m))                       // this reader (1.2) opens it
        assertTrue(Disk.versionProblem(m, readerVersion = "1.0")!!.contains("requires reader 1.1"))   // a 1.0 reader refuses (PROJECT_FORMAT 5.2 rule 3)
        assertEquals(null, Disk.versionProblem(m.copy(minReaderVersion = "1.0"), readerVersion = "1.0"))
    }

    /** Format 1.2 (tapped outline, ADR-0018): a 1.1 or 1.0 app must refuse the project instead of exporting a plain box from its readings. */
    @Test fun aReaderOlderThanTheTappedOutlineFormatRefusesTheProject() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-outline", "outline", testConfig())
        store.requireReader("1.2")
        val m = ProjectStore.open(fs, root, testConfig()).manifestSnapshot
        assertEquals("1.2", m.minReaderVersion)
        assertEquals(null, Disk.versionProblem(m))
        assertTrue(Disk.versionProblem(m, readerVersion = "1.1")!!.contains("requires reader 1.2"))
        assertTrue(Disk.versionProblem(m, readerVersion = "1.0")!!.contains("requires reader 1.2"))
        // a project without an outline still opens in the older readers
        assertEquals(null, Disk.versionProblem(m.copy(minReaderVersion = "1.1"), readerVersion = "1.1"))
        assertEquals(null, Disk.versionProblem(m.copy(minReaderVersion = "1.0"), readerVersion = "1.0"))
    }

    @Test fun interruptedRawSegmentIsSealedOnOpenAndOpenIsReportedNotSilent() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-raw", "raw", testConfig())
        val frames = g.state.rawFrames.take(3)
        frames.forEach { store.appendRawFrame("instr-x", it) }      // no close(): "crash"
        val reopened = ProjectStore.open(fs, root, testConfig())
        assertTrue(reopened.openNotes.any { it.contains("sealed raw segment") })
        assertEquals(1, reopened.blobs("raw-log").size)
        assertEquals(emptyList(), reopened.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
    }

    @Test fun rawSegmentsRotateAndStayContinuous() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-rot", "rot", testConfig(maxRaw = 400))
        val base = g.state.rawFrames.first()
        (0 until 12).forEach { store.appendRawFrame("instr-x", base.copy(seq = it.toLong())) }
        store.close()
        val segs = store.blobs("raw-log")
        assertTrue(segs.size > 2, "rotated into ${segs.size}")
        assertTrue(segs.all { it.sealed })
        assertEquals(emptyList(), store.verify(includeInvariants = false))
        assertEquals(12, store.fold().state.rawFrames.size)
    }
}

class ConcurrencyTest {
    @Test fun concurrentAppendsGetConsecutiveSeqsAndAValidChain() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, "/p".toPath(), "p-conc", "conc", testConfig())
        val n = 200
        val results = withContext(Dispatchers.Default) {
            (0 until n).map { i -> async { store.putRaw(Ledgers.ANNOTATIONS, "a-$i", JsonObject(mapOf("n" to JsonPrimitive(i)))) } }.awaitAll()
        }
        assertEquals((0 until n).map { it.toLong() }, results.map { it.seq }.sorted())
        val entries = store.entries(Ledgers.ANNOTATIONS)
        assertEquals((0 until n).map { it.toLong() }, entries.map { it.seq })
        assertEquals(entries.map { it.entityId }.toSet().size, n)
        assertEquals(emptyList(), LedgerChain.verify("annotations", entries.map { it.line }).map { it.message })
        // each caller's entry is the one on disk at its seq
        results.forEach { assertEquals(it.line, entries[it.seq.toInt()].line) }
    }
}

class EvolutionTest {
    private val root = "/p".toPath()
    private val g = GoldenProjects.fourHolePlate()
    private fun decision() = PlanDecision(PlanItemId("pi-test"), PlanDecisionKind.WAIVE, "not needed", Fx.user, Fx.stamp(5))

    @Test fun lazyUpconversionExampleMigration() = runTest {
        // v0 of planDecision called its id field "item"; v1 calls it "planItemId". The stored v0 line is never rewritten.
        val migrations = Migrations(listOf(Upconverter("planDecision", 0) { p ->
            JsonObject(p.filterKeys { it != "item" } + ("planItemId" to p.getValue("item")))
        }))
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-mig", "mig", testConfig(migrations))
        val d = decision()
        val v1 = ModelJson.json.encodeToJsonElement(PlanDecision.serializer(), d) as JsonObject
        val v0 = JsonObject(v1.filterKeys { it != "planItemId" } + ("item" to v1.getValue("planItemId")))
        val line = store.putRaw(Ledgers.PLAN_DECISIONS, d.planItemId.v, v0, v = 0)
        val bytesBefore = fs.text(root / "ledgers/plan-decisions.jsonl")

        assertEquals(listOf(d), store.fold().state.planDecisions)
        assertEquals(bytesBefore, fs.text(root / "ledgers/plan-decisions.jsonl"))
        assertEquals(0, store.entries(Ledgers.PLAN_DECISIONS).single().v)
        assertEquals(line.line, store.entries(Ledgers.PLAN_DECISIONS).single().line)

        // a reader without the migration quarantines the record instead of guessing
        val plain = ProjectStore.open(fs, root, testConfig(), readOnly = true)
        assertTrue(plain.fold().state.planDecisions.isEmpty())
        assertEquals(1, plain.fold().quarantined.size)

        // new writes are at the newest version, and the old line still chains
        store.put(Ledgers.PLAN_DECISIONS, PlanDecision.serializer(), d.planItemId.v, d)
        assertEquals(listOf(0, 1), store.entries(Ledgers.PLAN_DECISIONS).map { it.v })
        assertEquals(emptyList(), store.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
    }

    @Test fun unknownFieldsAreIgnoredByReadersAndCarriedOverByWriters() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-unk", "unk", testConfig())
        val d = decision()
        val enc = ModelJson.json.encodeToJsonElement(PlanDecision.serializer(), d) as JsonObject
        val future = JsonObject(enc + ("x-future" to JsonObject(mapOf("a" to JsonPrimitive(1)))) + ("newField" to JsonPrimitive("v")))
        val first = store.putRaw(Ledgers.PLAN_DECISIONS, d.planItemId.v, future)

        assertEquals(listOf(d), store.fold().state.planDecisions)                // reader ignores the unknown fields
        val rewritten = store.put(Ledgers.PLAN_DECISIONS, PlanDecision.serializer(), d.planItemId.v, d.copy(reason = "second look"))
        val pl = rewritten.payload!!
        assertEquals(future["x-future"], pl["x-future"])                          // writer carried them over
        assertEquals(JsonPrimitive("v"), pl["newField"])
        assertEquals(JsonPrimitive("second look"), pl["reason"])
        assertTrue(first.line in fs.text(root / "ledgers/plan-decisions.jsonl"), "original line unchanged")
    }

    @Test fun unknownEnumValuesAreQuarantinedPreservedAndNeverEvidence() = runTest {
        val fs = fakeFs()
        val store = ProjectStore.create(fs, root, "p-enum", "enum", testConfig())
        val d = decision()
        val enc = ModelJson.json.encodeToJsonElement(PlanDecision.serializer(), d) as JsonObject
        val line = store.putRaw(Ledgers.PLAN_DECISIONS, "pi-future", JsonObject(enc + ("kind" to JsonPrimitive("FROBNICATE"))))
        store.put(Ledgers.PLAN_DECISIONS, PlanDecision.serializer(), d.planItemId.v, d)

        val fold = store.fold()
        assertEquals(listOf(d), fold.state.planDecisions)                         // only the decodable record is evidence
        val q = fold.quarantined.single()
        assertEquals("plan-decisions", q.ledger)
        assertEquals(line.seq, q.seq)
        assertTrue(line.line in fs.text(root / "ledgers/plan-decisions.jsonl"))   // displayed and preserved
        assertTrue(store.verify(includeInvariants = true).any { it is Problem.UndecodableRecord })
        assertTrue(store.verify().none { it.severity == Severity.ERROR && it is Problem.ChainBroken })
    }

    @Test fun unknownManifestFieldsSurviveRewrites() = runTest {
        val fs = fakeFs()
        fs.writeGolden(root, g)
        val withExtra = fs.text(root / "manifest.json").replaceFirst("{", "{\"x-future\":{\"k\":[1,2]},")
            .replaceFirst("\"createdBy\":{", "\"createdBy\":{\"hostKind\":\"phone\",")
        fs.put(root / "manifest.json", withExtra)
        fs.put(root / "manifest.sha256", io.github.bearyjd.metrologie.core.model.Sha256.hex(withExtra))
        val store = ProjectStore.open(fs, root, testConfig())
        store.putBlob("photos/p.jpg", byteArrayOf(1))
        val m = Jsons.parseObject(fs.text(root / "manifest.json"))!!
        assertNotNull(m["x-future"])
        assertEquals(JsonPrimitive("phone"), (m["createdBy"] as JsonObject)["hostKind"])
        assertEquals(emptyList(), store.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
        // canonical form: keys sorted, 2-space indent
        assertTrue(fs.text(root / "manifest.json").startsWith("{\n  \"createdAt\""))
    }

    @Test fun successorProjectMigrationKeepsTheOriginalUntouched() = runTest {
        val fs = fakeFs()
        fs.writeGolden(root, g)
        val src = ProjectStore.open(fs, root, testConfig())
        val before = fs.text(root / "ledgers/measurements.jsonl")
        val mig = object : FormatMigration {
            override val fromFormat = "1.0"; override val toFormat = "1.0-test"; override val tool = "t"; override val toolVersion = "0"
            override fun entry(ledger: String, entry: JsonObject): JsonObject =
                if (ledger == "plan-decisions") JsonObject(entry + ("reason" to JsonPrimitive("migrated"))) else entry
        }
        val pk = ProjectPackager(fs, object : ArchiveCodec {
            override fun write(fs: okio.FileSystem, root: okio.Path, relPaths: List<String>, dest: okio.Path) = error("unused")
            override fun extract(fs: okio.FileSystem, archive: okio.Path, dest: okio.Path, limits: ImportLimits): List<String> = error("unused")
        }, testConfig())
        val succ = pk.migrateToSuccessor(src, "/succ".toPath(), "p-successor", mig)
        assertEquals("p-successor", succ.projectId)
        assertEquals(g.state.projectId, succ.manifestSnapshot.forkedFrom!!.projectId)
        assertEquals(src.manifestSha256(), succ.manifestSnapshot.forkedFrom!!.manifestSha256)
        assertEquals(before, fs.text(root / "ledgers/measurements.jsonl"))        // unchanged lines keep their bytes
        assertEquals(before, fs.text("/succ".toPath() / "ledgers/measurements.jsonl"))
        assertTrue(succ.entries(Ledgers.PROJECT_EVENTS).any { (it.payload!!["kind"] as JsonPrimitive).content == "migration" })
        assertEquals(emptyList(), succ.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
        assertEquals(emptyList(), src.verify(includeInvariants = false).filter { it.severity == Severity.ERROR })
    }
}
