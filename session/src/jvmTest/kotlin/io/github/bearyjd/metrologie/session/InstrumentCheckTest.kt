package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CalibrationRecord.InstrumentCheck
import io.github.bearyjd.metrologie.core.model.CalibrationRef
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentRef
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath

/** BACKLOG E2-7: a typed gauge-block table becomes an InstrumentCheck, and only later readings it covers use it. All numbers are made up. */
class InstrumentCheckTest {
    private val table = InstrumentCheckRequest(
        listOf(
            GaugeBlockRow("5", listOf("5.01", "5.02", "5.01")), GaugeBlockRow("50", listOf("50.01", "50.02", "50.02")),
            GaugeBlockRow("100", listOf("100.02", "100.02", "100.03")),
        ),
        "0.01", "0.001",
    )
    private val size = mapOf("L" to 60.12, "W" to 40.05, "T" to 20.02)

    private suspend fun TestScope.block(): Pair<Rig, String> {
        val rig = Rig(this, codec = ZipArchiveCodec)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Block", "block"))) as CommandResult.Done).message!!
        rig.connect()
        return rig to pid
    }

    /** Measures the active item of a block; returns the live capture. */
    private suspend fun Rig.read(confirm: Boolean = true, offset: Double = 0.0): CaptureView {
        val item = guidance.active!!
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(size.getValue(item.techniqueId.removePrefix("len_").take(1)) + offset)
        val c = pending.single { it.planItemId == item.id }
        if (confirm) ok(UserEvent.ConfirmCapture(c.id))
        return capture(c.id)
    }

    private fun Rig.measurements(pid: String) = reopen(pid).fold().state.measurements

    @Test fun withoutACheckEverythingStaysPlaceholder() = runTest {
        val (rig, pid) = block()
        while (rig.guidance.active != null) rig.read()
        assertTrue(rig.measurements(pid).all { it.uncertainty.isPlaceholder && it.calibrationRefs.isEmpty() })
        assertEquals(GuidanceMapper.PLACEHOLDER_BANNER, rig.guidance.banner)
        assertNotEquals(ModelStatus.VERIFIED, rig.guidance.status)
        assertTrue(rig.state.export.readiness.labelledPlaceholder)
        assertNull(rig.state.instruments.first { it.id == SIM }.check)
    }

    @Test fun laterReadingsCiteTheCheckAndEarlierOnesAreNotRewritten() = runTest {
        val (rig, pid) = block()
        val early = rig.read()
        val before = rig.entries(pid, Ledgers.MEASUREMENTS).map { it.line }
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        assertEquals(before, rig.entries(pid, Ledgers.MEASUREMENTS).map { it.line }, "the measurement ledger is untouched")
        assertTrue(rig.capture(early.id).placeholderUncertainty)

        val check = assertIs<InstrumentCheck>(rig.reopen(pid).fold().state.calibrations.single())
        val late = rig.read()
        val m = rig.measurements(pid).last()
        assertEquals(listOf(CalibrationRef(check.id, 1)), m.calibrationRefs)
        assertEquals(UncertaintyBasis.GAUGE_BLOCK_CHECK, m.uncertainty.basis)
        assertEquals(check.derivedUncertainty, m.uncertainty)
        // Neither the value nor the raw text moves: the error found is only shown.
        assertEquals(size.getValue(rig.guidance.completed.first { it.id == late.planItemId }.techniqueId.removePrefix("len_").take(1)), late.valueMm, 1e-9)
        assertEquals(check.id.v, late.check!!.id)
        assertEquals(UncertaintyBasis.GAUGE_BLOCK_CHECK, late.basis, "what the table of readings says")
        assertEquals(check.zeroOffsetMm!! + check.scaleErrorPpm!! * 1e-6 * late.valueMm, late.check!!.errorMm, 1e-12)
        assertTrue(2 * m.uncertainty.standard > late.check!!.errorMm, "U of an uncorrected reading holds the error")
        assertEquals(GuidanceMapper.PARTLY_CHECKED_BANNER, rig.guidance.banner, "one reading is still a placeholder")
        assertNotEquals(ModelStatus.VERIFIED, rig.guidance.status)
        assertNoProblems(rig.problems(pid))
    }

    @Test fun aReadingTakenBeforeTheCheckKeepsItsPlaceholderWhenConfirmedOrAssignedAfterIt() = runTest {
        val (rig, pid) = block()
        val c = rig.read(confirm = false)
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val other = rig.guidance.queue.first { it.techniqueId.startsWith("len_") && it.techniqueId.take(5) != rig.guidance.active!!.techniqueId.take(5) }
        rig.ok(UserEvent.AssignCapture(c.id, other.id))
        assertTrue(rig.capture(c.id).placeholderUncertainty)
        rig.ok(UserEvent.AssignCapture(c.id, c.planItemId!!))
        rig.ok(UserEvent.ConfirmCapture(c.id))
        assertTrue(rig.measurements(pid).all { it.uncertainty.isPlaceholder && it.calibrationRefs.isEmpty() })
    }

    @Test fun aTypedCorrectionDropsTheCheckAndUndoBringsItBack() = runTest {
        val (rig, pid) = block()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val c = rig.read()
        assertFalse(c.placeholderUncertainty)
        rig.ok(UserEvent.CorrectCapture(c.id, "60.10"))
        val typed = rig.measurements(pid).last()
        assertTrue(typed.uncertainty.isPlaceholder); assertTrue(typed.calibrationRefs.isEmpty())
        rig.ok(UserEvent.Undo)
        assertFalse(rig.capture(c.id).placeholderUncertainty)
        assertNoProblems(rig.problems(pid))
    }

    @Test fun typedReadingsAndLengthsOutsideTheBlocksStayPlaceholder() = runTest {
        val (rig, pid) = block()
        val short = table.copy(blocks = listOf(5, 20, 30).map { n -> GaugeBlockRow("$n", List(3) { "$n.01" }) })
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, short))
        assertTrue(rig.read().placeholderUncertainty, "a reading longer than the longest block")
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        rig.tick(2000)
        rig.ok(UserEvent.EnterManualReading("40.05"))
        val typed = rig.measurements(pid).last()
        assertNull(typed.instrument)
        assertTrue(typed.uncertainty.isPlaceholder && typed.calibrationRefs.isEmpty())
    }

    @Test fun insideJawsAndEdgeDistancesAreNotCovered() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val ids = ArrayList<String>()
        while (rig.guidance.active != null && ids.size < 40) ids += rig.measureAndConfirm()
        val s = rig.reopen(pid).fold().state
        val tech = s.associations.associate { it.measurementId to it.techniqueId!! }
        val cited = s.measurements.filter { it.calibrationRefs.isNotEmpty() }.map { tech.getValue(it.id) }.toSet()
        assertTrue(cited.isNotEmpty() && cited.all { it.startsWith("len_") }, cited.toString())
        assertTrue(ids.any { it.startsWith("dia_") } && ids.any { it.startsWith("edge_") }, ids.toString())
        assertTrue(s.measurements.filter { it.calibrationRefs.isEmpty() }.all { it.uncertainty.isPlaceholder })
        assertNotEquals(ModelStatus.VERIFIED, rig.guidance.status)
        assertNotNull(rig.guidance.banner)
    }

    @Test fun aRefusedTableWritesNothing() = runTest {
        val (rig, pid) = block()
        val heads = rig.heads(pid)
        val few = table.copy(blocks = table.blocks.take(2))
        val slip = table.copy(blocks = table.blocks.dropLast(1) + GaugeBlockRow("100", listOf("100.02", "10.02", "100.03")))
        val comma = table.copy(blocks = table.blocks.dropLast(1) + GaugeBlockRow("100", listOf("100,02", "100.02", "100.03")))
        val wrongRow = table.copy(blocks = listOf(5 to "5.00", 50 to "49.60", 100 to "100.00").map { (n, r) -> GaugeBlockRow("$n", List(3) { r }) })
        val notZeroed = table.copy(blocks = listOf(5, 50, 100).map { n -> GaugeBlockRow("$n", List(3) { "$n.40" }) })
        for (t in listOf(few, slip, comma, wrongRow, notZeroed, table.copy(blockTolerance = " "), table.copy(resolution = "x"))) {
            assertTrue(assertIs<CommandResult.Rejected>(rig.send(UserEvent.RecordInstrumentCheck(SIM, t))).reasons.isNotEmpty())
        }
        assertIs<CommandResult.Rejected>(rig.send(UserEvent.RecordInstrumentCheck(InstrumentId("never-connected"), table)))
        assertEquals(heads, rig.heads(pid))
        assertTrue(rig.reopen(pid).blobs("calibration-observations").isEmpty())
        assertTrue(rig.read().placeholderUncertainty)
    }

    @Test fun afterARefusedTableContradictingPartReadingsAreStillFlagged() = runTest {
        val (rig, pid) = block()
        val wrongRow = table.copy(blocks = listOf(5 to "5.00", 50 to "49.60", 100 to "100.00").map { (n, r) -> GaugeBlockRow("$n", List(3) { r }) })
        assertIs<CommandResult.Rejected>(rig.send(UserEvent.RecordInstrumentCheck(SIM, wrongRow)))
        // The loosest check that is accepted keeps the cross-check working too: U is just under the limit.
        for (loosest in listOf(false, true)) {
            if (loosest) {
                rig.ok(UserEvent.CreateProject(NewProjectRequest("Block 2", "block"))); rig.connect()
                rig.ok(UserEvent.RecordInstrumentCheck(SIM, table.copy(blocks = listOf("5", "50", "100").map { n -> GaugeBlockRow(n, List(3) { "$n.18" }) })))
            }
            var n = 0
            while (rig.guidance.active != null && n < 12) rig.read(offset = if (n++ % 2 == 0) 0.0 else 0.8)
            assertNotEquals(ModelStatus.VERIFIED, rig.guidance.status, "loosest=$loosest")
            assertTrue(rig.state.captures.any { it.attention != Attention.NONE } || rig.guidance.status == ModelStatus.INCONSISTENT, "loosest=$loosest")
        }
        assertTrue(rig.measurements(pid).all { it.uncertainty.isPlaceholder })
    }

    @Test fun aSecondCheckSupersedesTheFirstForLaterReadingsOnly() = runTest {
        val (rig, pid) = block()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val first = rig.read()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val second = rig.read()
        val (a, b) = rig.reopen(pid).fold().state.calibrations
        assertEquals(a.id, b.supersedes); assertEquals(2, b.version)
        assertEquals(a.id.v, rig.capture(first.id).check!!.id)
        assertEquals(b.id.v, second.check!!.id)
        assertNoProblems(rig.problems(pid))
    }

    @Test fun aFullyCheckedBlockLosesTheLabelButASketchKeepsIt() = runTest {
        val (rig, pid) = block()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        while (rig.guidance.active != null) rig.read()
        assertNull(rig.guidance.banner)
        assertFalse(rig.state.export.readiness.labelledPlaceholder)
        assertNoProblems(rig.problems(pid))
        rig.ok(UserEvent.SaveSketch(io.github.bearyjd.metrologie.export.CaseSketch(3.0, emptyList())))
        assertNotNull(rig.guidance.banner)
        val refuse = assertIs<CommandResult.Rejected>(rig.send(UserEvent.Export(ExportRequest(meshes = false, refusePlaceholder = true))))
        assertTrue(refuse.reasons.any { "sketched" in it }, refuse.toString())
        rig.ok(UserEvent.Export(ExportRequest(meshes = false)))
        assertTrue(rig.state.export.last!!.placeholderLabelled)
    }

    @Test fun theBiasOfACheckedCaliperDoesNotAverageDownWithRepeats() = runTest {
        for (offset in listOf(0.03, 0.10, 0.15)) {
            val (rig, pid) = block()
            val biased = table.copy(blocks = listOf("5", "50", "100").map { n -> GaugeBlockRow(n, List(3) { "%.2f".format(java.util.Locale.ROOT, n.toDouble() + offset) }) })
            rig.ok(UserEvent.RecordInstrumentCheck(SIM, biased))
            while (rig.guidance.active != null) rig.read(offset = offset)
            val single = rig.measurements(pid).last().uncertainty.standard
            val outputs = rig.guidance.outputs.filter { it.name in size }
            assertEquals(size.keys, outputs.map { it.name }.toSet())
            assertTrue(rig.guidance.completed.size > size.size, "every size was read more than once")
            for (o in outputs) {
                assertEquals(UncertaintyBasis.GAUGE_BLOCK_CHECK, o.basis)
                assertEquals(single, o.sigmaMm, 1e-7, "offset $offset, ${o.name}: repeats do not shrink the budget of the check")
                assertTrue(kotlin.math.abs(o.valueMm - size.getValue(o.name)) <= 2 * o.sigmaMm, "offset $offset, ${o.name}: the true size is inside U")
            }
            rig.ok(UserEvent.Export(ExportRequest(meshes = false)))
            val scad = rig.reopen(pid).let { s -> s.blobs("export").first { it.path.endsWith(".scad") && "_phone_case" !in it.path }.let { s.readBlob(it.path).decodeToString() } }
            val sigma = Regex("""\nL = [^\n]*sigma ([0-9.]+) mm""").find(scad)!!.groupValues[1].toDouble()
            assertEquals(single, sigma, 1e-5)
            assertNoProblems(rig.problems(pid))
        }
    }

    @Test fun aKeyboardTypeCaliperHasNoIdentitySoNoCheckIsAcceptedOrApplied() = runTest {
        val hid = InstrumentId("hid-keyboard")
        val fakes = ArrayList<FakeInstrument>()
        lateinit var rig: Rig
        val factory = object : InstrumentFactory {
            override fun offers() = listOf(InstrumentOffer(hid, "Keyboard-type caliper", "hid-wedge", TransportKind.BLE_HID_KEYS))
            override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument? {
                if (id != hid) return null
                val fake = FakeInstrument(hid, clock = rig.clock, config = FakeConfig(session = "hid-${fakes.size}")).also { fakes += it }
                return object : Instrument by fake { override val transportKind = TransportKind.BLE_HID_KEYS }
            }
        }
        rig = Rig(this, codec = ZipArchiveCodec, extraFactories = listOf(factory))
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Block", "block"))) as CommandResult.Done).message!!
        rig.ok(UserEvent.ConnectInstrument(hid)); rig.run()
        val heads = rig.heads(pid)
        val r = assertIs<CommandResult.Rejected>(rig.send(UserEvent.RecordInstrumentCheck(hid, table)))
        assertTrue("PLACEHOLDER" in r.reasons.single(), r.toString())
        assertEquals(heads, rig.heads(pid))
        val view = rig.state.instruments.first { it.id == hid }
        assertFalse(view.canRecordCheck); assertNull(view.check)
        rig.ok(UserEvent.DeclareJawMode(hid, rig.guidance.active!!.jaw))
        rig.tick(1500); fakes.last().setTrueValueMm(60.12); fakes.last().pressButton(); rig.run()
        val m = rig.measurements(pid).last()
        assertEquals(hid, m.instrument!!.id)
        assertTrue(m.uncertainty.isPlaceholder && m.calibrationRefs.isEmpty())
        // A record that names such an instrument all the same (an imported project) covers nothing.
        rig.connect(); rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        val c = assertIs<InstrumentCheck>(rig.reopen(pid).fold().state.calibrations.single()).copy(instrument = hid)
        assertNull(InstrumentChecks.at(listOf(c), m.instrument!!, Long.MAX_VALUE))
        assertNotNull(InstrumentChecks.at(listOf(c), m.instrument!!.copy(transport = TransportKind.BLE_GATT), Long.MAX_VALUE))
    }

    @Test fun theCaseFilesOfASketchedCaseSayPlaceholderAlthoughEveryReadingIsChecked() = runTest {
        val (rig, pid) = block()
        rig.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        while (rig.guidance.active != null) rig.read()
        rig.ok(UserEvent.SaveSketch(io.github.bearyjd.metrologie.export.CaseSketch(3.0, emptyList())))
        rig.ok(UserEvent.Export())
        val s = rig.reopen(pid)
        val files = s.blobs("export").associate { it.path.substringAfterLast('/') to s.readBlob(it.path) }
        fun text(end: String) = files.entries.single { it.key.endsWith(end) }.value.decodeToString()
        for (end in listOf("_phone_case.scad", "_phone_case.3mf")) {
            val t = text(end)
            assertTrue("WARNING: PLACEHOLDER uncertainty" in t && "determined, unverified" in t, "$end: ${t.take(600)}")
            assertFalse("status VERIFIED" in t || "are non-placeholder" in t, end)
        }
        assertTrue("PLACEHOLDER" in text("_phone_case.stl").take(80))
        assertFalse("status VERIFIED" in text("export.json"))
        assertFalse("status VERIFIED" in rig.state.export.last!!.statement, rig.state.export.last!!.statement)
        assertTrue("PLACEHOLDER" in rig.state.export.last!!.statement)
    }

    @Test fun recordInstrumentAndCitationsRoundTripThroughAPackage() = runTest {
        val (a, pid) = block()
        a.ok(UserEvent.RecordInstrumentCheck(SIM, table))
        a.read()
        val src = a.reopen(pid)
        for (profile in listOf(ExportProfile.FULL, ExportProfile.SHARE)) {
            val archive = "/out/$profile.metrologie".toPath()
            a.fs.createDirectories(archive.parent!!)
            a.ok(UserEvent.SharePackage(profile, archive))
            val b = Rig(this, codec = ZipArchiveCodec)
            b.fs.createDirectories(archive.parent!!)
            b.fs.write(archive) { write(a.fs.read(archive) { readByteArray() }) }
            b.ok(UserEvent.ImportPackage(archive))
            val id = b.state.export.lastImport!!.projectId!!
            assertNoProblems(b.problems(id))
            val got = b.reopen(id)
            assertEquals(src.fold().state.calibrations, got.fold().state.calibrations)
            assertEquals(src.fold().state.measurements.map { it.calibrationRefs to it.uncertainty }, got.fold().state.measurements.map { it.calibrationRefs to it.uncertainty })
            // The instrument profile entry: who was checked, with which driver.
            fun ref(s: io.github.bearyjd.metrologie.project.ProjectStore) = ModelJson.json.decodeFromJsonElement(InstrumentRef.serializer(), s.latest(Ledgers.INSTRUMENTS, SIM.v)!!.payload!!)
            assertEquals(ref(src).copy(serial = null), ref(got).copy(serial = null))
            if (profile == ExportProfile.FULL) assertEquals(ref(src), ref(got))
            // The typed table is there and is the one the record cites.
            val obs = got.fold().state.calibrations.single().rawObservations!!
            assertEquals(obs.sha256, Sha256.hex(got.readBlob(obs.path)))
            assertTrue("\"100.03\"" in got.readBlob(obs.path).decodeToString())

            // Reopened on the other device the check is known, and the next reading uses it.
            b.ok(UserEvent.OpenProject(id)); b.connect()
            assertEquals(a.state.instruments.first { it.id == SIM }.check, b.state.instruments.first { it.id == SIM }.check)
            assertFalse(b.read().placeholderUncertainty)
        }
    }
}
