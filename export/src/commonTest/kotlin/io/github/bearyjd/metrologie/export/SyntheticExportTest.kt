package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Simulated readings are called so in every output, readings that no longer count can be told from those that do, and a default radius is ASSUMED. */
class SyntheticExportTest {
    private val ctx = ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z")
    private val block = GoldenProjects.block()
    private val simulated = ExportModel.from(block.state.modelIRs.single(), block.state.templateInstances.firstOrNull(), block.state.measurements)
    private val stem = simulated.stem

    @Test fun everyFileOfASimulatedExportSaysSyntheticAndNoSizeIsCalledMeasured() {
        assertTrue(simulated.synthetic && !modelOf(block).synthetic)
        val sketch = CaseSketch(9.0, listOf(CaseCutout(CutoutRole.CAMERA, -10.0, -8.0, -4.0, -2.0)))
        val b = ExportSuite.generate(simulated, ctx, block.state.measurements, block.state.rawFrames, ExportOptions(freeCadMacro = true, caseSketch = sketch))
        for (f in b.files) {
            val text = f.bytes.decodeToString()
            assertTrue("SYNTHETIC" in (if (f.path.endsWith(".stl")) text.take(80) else text), f.path)   // the 3MF is a stored zip, so its text is readable
        }
        for (name in listOf("$stem.scad", "${stem}_phone_case.scad", "${stem}_cadquery.py", "${stem}_build123d.py", "$stem.FCMacro")) {
            val line = b.file(name).bytes.decodeToString().lines().first { Regex("^L = ").containsMatchIn(it) }
            assertTrue("SIMULATED, not measured" in line, "$name: $line")
        }
        val svg = b.file("$stem.svg").bytes.decodeToString()
        assertTrue(Regex(">L \\S+ mm SIMULATED s=").containsMatchIn(svg)); assertFalse(Regex(" mm MEASURED s=").containsMatchIn(svg))
        val header = b.file("export.json").bytes.decodeToString()
        assertTrue("\n  \"synthetic\": true" in header && "\"syntheticStatement\"" in header, header)
    }

    @Test fun aProjectMarkedSyntheticIsLabelledEvenWhenItsReadingsAreNotSimulated() {
        val m = ExportModel.from(block.state.modelIRs.single(), null, hardwareReadings(block), synthetic = true)
        assertTrue(m.bannerLines().any { it == ExportModel.SYNTHETIC_STATEMENT })
        assertTrue(m.params.none { it.synthetic }, "the readings themselves are real, so the parameters are not called simulated")
        assertTrue("SYNTHETIC" in ExportSuite.stl(m).copyOfRange(0, 80).decodeToString())
    }

    @Test fun nothingOfAnExportOfRealReadingsMentionsIt() {
        val b = ExportSuite.generate(modelOf(block), ctx, hardwareReadings(block), block.state.rawFrames)
        for (f in b.files.filter { it.path != "readings.json" }) assertFalse("SYNTHETIC" in f.bytes.decodeToString(), f.path)
        assertFalse("SYNTHETIC" in b.file("readings.json").bytes.decodeToString())
        assertTrue("\"synthetic\": false" in b.file("readings.json").bytes.decodeToString())
        assertFalse("synthetic" in b.file("export.json").bytes.decodeToString())
    }

    @Test fun everyMarkerOfASimulatorCounts() {
        val real = hardwareReadings(block).first()
        assertFalse(real.isSimulated)
        assertTrue(real.copy(source = ValueSource.SIMULATED).isSimulated)
        assertTrue(real.copy(captureMethod = CaptureMethod.SIMULATED).isSimulated)
        assertTrue(real.copy(confirmedBy = real.confirmedBy!!.copy(kind = Actor.SIMULATOR)).isSimulated)
        assertTrue(real.copy(instrument = real.instrument!!.copy(driver = real.instrument!!.driver.copy(driverId = "sim"))).isSimulated)
        assertTrue(real.copy(instrument = block.state.measurements.first().instrument).isSimulated)
    }

    @Test fun theStlHeadersKeepSyntheticFirstWithinTheEightyBytes() {
        for (hit in listOf(true, false)) for (bump in listOf(true, false)) for (outline in listOf(true, false)) for (sketched in listOf(true, false)) {
            if (bump && !sketched && !outline) continue   // a bump-out is always part of a sketch
            val t = caseStlHeaderText(hit, bump, outline, sketched, synthetic = true)
            assertTrue(t.length <= 76 && t.startsWith("SYNTHETIC; "), "${t.length}: $t")
            assertTrue((if (sketched && !outline) "ESTIMATED (PLACEHOLDER)" else "fit ASSUMED") in t, t)
            assertEquals(hit, "PARTLY SIMPLIFIED" in t); assertEquals(outline, "OUTLINE" in t); assertEquals(bump, "BUMP-OUT" in t)
        }
        for (id in PartGeometry.supportedTemplates) assertTrue("SYNTHETIC $id mm PLACEHOLDER-UNCERTAINTY UNVERIFIED".length <= 76, id)
        assertTrue("SYNTHETIC rect_block mm PLACEHOLDER-UNCERTAINTY UNVERIFIED" in ExportSuite.stl(simulated).copyOfRange(0, 80).decodeToString())
    }

    // ---- which rows count

    private val a = hardwareReadings(block).first()
    private val replaced = a.copy(id = MeasurementId("m-1"), revision = 1, supersedes = null)
    private val rejected = a.copy(id = MeasurementId("m-2"), revision = 2, supersedes = replaced.id, confirmation = Confirmation.REJECTED)
    private val now = a.copy(id = MeasurementId("m-3"), revision = 1, supersedes = null, assumptions = listOf("unit assumed mm", "typed, twice"))

    @Test fun rowsSayWhetherTheyAreCurrentAndWhatReplacedThem() {
        val lines = MeasurementExport.csv(listOf(replaced, rejected, now)).trimEnd().lines().filterNot { it.startsWith("#") }
        val tails = listOf(",false,m-2,false,", ",false,,false,", ",true,,false,\"unit assumed mm; typed, twice\"")
        for ((line, tail) in lines.drop(1).zip(tails)) assertTrue(line.endsWith(tail), line)
        assertEquals(3, lines.size - 1)
        val json = MeasurementExport.json(listOf(replaced, rejected, now))
        assertEquals(listOf("false", "false", "true"), Regex("\"current\": (\\w+)").findAll(json).map { it.groupValues[1] }.toList())
        assertTrue("\"supersededBy\": \"m-2\"" in json && "\"count\": 3" in json && "\"currentCount\": 1" in json, json)
    }

    @Test fun refusePolicyJudgesOnlyTheReadingsThatCanBeEvidence() {
        val checked = GoldenProjects.cylinder().state.measurements.first { !it.uncertainty.isPlaceholder }.copy(id = MeasurementId("m-4"), supersedes = null, confirmation = Confirmation.CONFIRMED_BY_USER)
        assertTrue(rejected.uncertainty.isPlaceholder)
        MeasurementExport.csv(listOf(replaced, rejected, checked), policy = PlaceholderPolicy.REFUSE)
        assertFailsWith<ExportRefused> { MeasurementExport.csv(listOf(checked, now), policy = PlaceholderPolicy.REFUSE) }
    }

    @Test fun theReadingsFilesListEveryRevisionWhileTheModelRestsOnTheEvidence() {
        val b = ExportSuite.generate(modelOf(block), ctx, listOf(now), allReadings = listOf(replaced, rejected, now))
        assertTrue(listOf("m-1,", "m-2,", "m-3,").all { id -> b.file("readings.csv").bytes.decodeToString().lines().any { it.startsWith(id) } })
        assertEquals(ExportSuite.exportId(modelOf(block)), b.exportId, "the rows are covered by the ledger heads")
    }

    // ---- a corner radius that was not found

    @Test fun aDefaultCornerRadiusIsAssumedInTheScriptTheMeshFileAndTheHeader() {
        val sketch = CaseSketch(8.0, listOf(CaseCutout(CutoutRole.CAMERA, -10.0, -8.0, -4.0, -2.0)), cornerAssumed = true)
        val model = modelOf(block)
        val scad = Scripts.phoneCaseOpenScad(model, sketch)!!
        val corner = scad.lines().single { it.startsWith("corner = ") }
        assertTrue(corner.startsWith("corner = 8;") && "ASSUMED" in corner && "ESTIMATED" !in corner, corner)
        assertFalse("Corner radius and cut-outs below were sketched" in scad)
        val b = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = sketch))
        assertTrue("The corner radius was not found on the photo" in b.file("${stem}_phone_case.3mf").bytes.decodeToString())
        assertTrue(Regex("\"caseCornerRadius\": \\{\\s*\"valueMm\": 8,\\s*\"valueClass\": \"ASSUMED\"").containsMatchIn(b.file("export.json").bytes.decodeToString()))
        // the shape is the one an estimate of the same size gives; the id differs because the statement does
        val estimated = ExportSuite.generate(model, ctx, options = ExportOptions(caseSketch = sketch.copy(cornerAssumed = false)))
        assertContentEquals(estimated.file("${stem}_phone_case.stl").bytes, b.file("${stem}_phone_case.stl").bytes)
        assertTrue(estimated.exportId != b.exportId)
        assertEquals("CaseSketch(cornerRadiusMm=8.0, cutouts=[], bumpouts=[])", CaseSketch(8.0, emptyList()).toString(), "part of the export id: must not change")
    }
}
