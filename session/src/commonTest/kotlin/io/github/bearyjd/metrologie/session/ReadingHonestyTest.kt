package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * What a reading says about itself reaches the screen, the ledger and the exported files: simulated data is called simulated, a
 * reading that was taken again stays visible next to the one that counts, a number carries the unit it is in, and what the decoder
 * assumed is kept. The checks read the files as text, so they say what a reader of the files gets.
 */
class ReadingHonestyTest {
    private fun file(rig: Rig, pid: String, suffix: String): String {
        val path = rig.fs.listRecursively(rig.root / pid / "exports").single { it.name.endsWith(suffix) }
        return rig.fs.read(path) { readByteArray() }.decodeToString()
    }

    private fun json(text: String): JsonObject = ModelJson.json.parseToJsonElement(text).jsonObject
    private fun rows(rig: Rig, pid: String): List<JsonObject> = json(file(rig, pid, "readings.json")).getValue("measurements").jsonArray.map { it.jsonObject }
    private fun JsonObject.text(k: String): String? = (this[k] ?: JsonNull).jsonPrimitive.contentOrNull

    /** Rows of the CSV by column name. No field of these exports holds a quoted comma except where [split] says so. */
    private fun csvRows(csv: String): List<Map<String, String>> {
        val lines = csv.lines().filterNot { it.startsWith("#") || it.isBlank() }
        val head = lines[0].split(",")
        return lines.drop(1).map { l -> val f = split(l); assertEquals(head.size, f.size, l); head.zip(f).toMap() }
    }

    private fun split(line: String): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder(); var quoted = false
        for (c in line) when { c == '"' -> quoted = !quoted; c == ',' && !quoted -> { out += cur.toString(); cur.clear() }; else -> cur.append(c) }
        return out + cur.toString()
    }

    private suspend fun Rig.block(): String = (ok(UserEvent.CreateProject(NewProjectRequest("Block", "block", emptyMap()))) as CommandResult.Done).message!!

    private suspend fun Rig.pressActive(offset: Double = 0.0) {
        val item = guidance.active!!
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(truthFor(item.techniqueId, "block") + offset)
    }

    private suspend fun Rig.measureAll() {
        var guard = 0
        while (guidance.active != null && guard++ < 20) { val id = guidance.active!!.id; pressActive(); ok(UserEvent.ConfirmCapture(pending.single { it.planItemId == id }.id)) }
    }

    // ---- defect 5: simulated data is labelled

    @Test fun everyFileOfASimulatedExportSaysTheDataIsSynthetic() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect(); rig.measureAll()
        rig.ok(UserEvent.Export())
        assertTrue(rig.reopen(pid).manifestSnapshot.synthetic)
        for (f in rig.state.export.last!!.files.map { it.path }) {
            val text = file(rig, pid, "/$f".removePrefix("/"))
            if (f.endsWith(".3mf")) continue   // a zip; its description is tested in :export
            assertTrue("SYNTHETIC" in (if (f.endsWith(".stl")) text.take(80) else text), "$f does not say SYNTHETIC")
        }
        val header = json(file(rig, pid, "export.json"))
        assertEquals("true", header.text("synthetic"))
        assertTrue(rows(rig, pid).all { it.text("source") == "SIMULATED" })
        assertTrue(rig.state.export.last!!.statement.contains("SYNTHETIC"), "the result on the screen says so too")
        // the sizes are not presented as plain measurements in the scripts
        val scad = file(rig, pid, "_phone_case.scad")
        assertFalse(scad.lines().any { it.startsWith("L = ") && "// MEASURED" in it }, scad.take(1500))
    }

    @Test fun anExportOfTypedReadingsIsNotCalledSynthetic() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        while (rig.guidance.active != null) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.EnterManualReading(rig.truthFor(item.techniqueId, "block").toString(), item.id))
            rig.pending.singleOrNull()?.let { rig.ok(UserEvent.ConfirmCapture(it.id)) }
            rig.tick(1500)
        }
        rig.ok(UserEvent.Export())
        assertFalse("SYNTHETIC" in file(rig, pid, "_phone_case.scad"))
        assertFalse("SYNTHETIC" in file(rig, pid, "readings.csv"))
        assertTrue(rows(rig, pid).all { it.text("source") == "MANUAL_ENTRY" })
    }

    // ---- defect 6: every revision is in the readings files, and the ones that count can be told from the ones that do not

    @Test fun retakenAndSupersededReadingsAreRowsMarkedAsNotCurrent() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect()
        rig.pressActive(offset = 0.6)
        val bad = rig.pending.single()
        rig.ok(UserEvent.ConfirmCapture(bad.id))
        rig.ok(UserEvent.RetakeCapture(bad.id))
        rig.measureAll()
        rig.ok(UserEvent.Export())
        val files = rows(rig, pid) to csvRows(file(rig, pid, "readings.csv"))
        rig.session.shutdown()
        val all = rig.reopen(pid).fold().state.measurements
        assertEquals(all.map { it.id.v }, files.first.map { it.text("id") }, "every revision, in the order it was stored")
        assertEquals(all.map { it.id.v }, files.second.map { it["id"] })
        val superseded = all.mapNotNull { m -> m.supersedes?.let { it.v to m.id.v } }.toMap()
        for (m in all) {
            val counts = m.id.v !in superseded && m.confirmation.name != "REJECTED"
            val j = files.first.single { it.text("id") == m.id.v }; val c = files.second.single { it["id"] == m.id.v }
            assertEquals(counts.toString(), j.text("current"), "${m.id.v} ${m.confirmation}"); assertEquals(counts.toString(), c["current"])
            assertEquals(superseded[m.id.v], j.text("supersededBy")); assertEquals(superseded[m.id.v].orEmpty(), c["superseded_by"])
        }
        // what a consumer that only wants the readings behind the model filters for
        assertEquals(6, files.second.count { it["current"] == "true" })
        assertTrue(files.second.any { it["confirmation"] == "REJECTED" && it["current"] == "false" })
    }

    /** A tray reading is assigned to an item, the assignment is undone, and the item is measured again. Returns the project and the tray capture. */
    private suspend fun Rig.trayReadingWithAnUndoneAssignment(): Pair<String, CaptureId> {
        val pid = block()
        connect()
        val first = guidance.active!!.id
        pressActive()
        val length = pending.single().id
        ok(UserEvent.ConfirmCapture(length))
        measureAll()
        press(33.0)
        val tray = pending.single()
        assertEquals(CaptureStatus.NEEDS_ASSIGNMENT, tray.status)
        ok(UserEvent.RetakeCapture(length))
        ok(UserEvent.AssignCapture(tray.id, first))
        ok(UserEvent.Undo)
        assertEquals(null to CaptureStatus.NEEDS_ASSIGNMENT, capture(tray.id).let { it.planItemId to it.status })
        measureAll()
        return pid to tray.id
    }

    @Test fun aReadingWhoseAssignmentWasUndoneIsExportedWithoutATarget() = runTest {
        val rig = Rig(this)
        val (pid, _) = rig.trayReadingWithAnUndoneAssignment()
        rig.ok(UserEvent.Export())
        val j = rows(rig, pid); val c = csvRows(file(rig, pid, "readings.csv"))
        val tray = c.single { it["value_mm"]!!.startsWith("33") && it["current"] == "true" }
        assertEquals(listOf("", "", ""), listOf("feature_id", "feature", "plan_item_id").map { tray[it] })
        val inJson = j.single { it.text("id") == tray["id"] }
        assertEquals(listOf(null, null), listOf("featureId", "planItemId").map { inJson.text(it) })
        // the revision that was assigned did have that target, and still says so
        assertTrue(c.any { it["value_mm"]!!.startsWith("33") && it["current"] == "false" && it["plan_item_id"]!!.isNotEmpty() })
        val items = c.filter { it["current"] == "true" }.map { it["plan_item_id"]!! }.filter { it.isNotEmpty() }
        assertEquals(items.distinct(), items, "one current reading per plan item")
        // a rejection keeps the target of the reading it rejects
        assertTrue(c.filter { it["confirmation"] == "REJECTED" }.let { r -> r.isNotEmpty() && r.all { it["plan_item_id"]!!.isNotEmpty() } })
    }

    @Test fun rejectingAReadingWhoseAssignmentWasUndoneDoesNotGiveItTheUndoneTarget() = runTest {
        val rig = Rig(this)
        val (pid, tray) = rig.trayReadingWithAnUndoneAssignment()
        rig.ok(UserEvent.RetakeCapture(tray))
        rig.ok(UserEvent.Export())
        val row = csvRows(file(rig, pid, "readings.csv")).single { it["value_mm"]!!.startsWith("33") && it["confirmation"] == "REJECTED" }
        assertEquals(listOf("", "", ""), listOf("feature_id", "feature", "plan_item_id").map { row[it] })
    }

    // ---- defect 8: the unit is the one of the number shown

    @Test fun theLiveNumberIsLabelledWithTheUnitItIsIn() = runTest {
        val clock = ManualStampClock()
        val id = InstrumentId("inch-1")
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "in-1"))
        val rig = Rig(this, extraFactories = listOf(LookalikeFactory(fake) { r -> r.copy(display = DisplayFormat("in", 4)) }), clock = clock)
        rig.createPlate(); rig.ok(UserEvent.ConnectInstrument(id))
        fake.setTrueValueMm(101.6); fake.sample(); rig.run()
        val live = rig.state.instruments.single { it.id == id }.live!!
        assertEquals("101.60" to "mm", live.text to live.unit)
    }

    @Test fun anAngleLiveValueIsNotLabelledMillimetres() = runTest {
        val clock = ManualStampClock()
        val id = InstrumentId("angle-1")
        val fake = FakeInstrument(id, clock = clock, config = FakeConfig(session = "ang-1"))
        val rig = Rig(this, extraFactories = listOf(LookalikeFactory(fake) { r -> r.copy(value = r.value?.copy(dimension = Dimension.ANGLE)) }), clock = clock)
        rig.createPlate(); rig.ok(UserEvent.ConnectInstrument(id))
        fake.setTrueValueMm(90.0); fake.sample(); rig.run()
        assertEquals("deg", rig.state.instruments.single { it.id == id }.live!!.unit)
    }

    // ---- defect 9: what was assumed is stored with the reading

    /** The assumptions of every stored measurement, read from the ledger lines and not through the Kotlin type. */
    private fun stored(rig: Rig, pid: String): List<Pair<JsonObject, List<String>>> = rig.entries(pid, Ledgers.MEASUREMENTS).map { e ->
        val p = e.payload!!.jsonObject
        p to ((p["assumptions"] as? JsonArray).orEmpty() as List<JsonElement>).map { it.jsonPrimitive.content }
    }

    @Test fun decoderAssumptionsAreStoredAndExported() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect(); rig.measureAll()
        rig.ok(UserEvent.Export())
        rig.session.shutdown()
        assertTrue(stored(rig, pid).isNotEmpty() && stored(rig, pid).all { it.second == listOf("simulated") }, stored(rig, pid).map { it.second }.toString())
        assertTrue(rows(rig, pid).all { r -> r["assumptions"]?.jsonArray?.map { it.jsonPrimitive.content } == listOf("simulated") })
        assertTrue(csvRows(file(rig, pid, "readings.csv")).all { it["assumptions"] == "simulated" })
    }

    @Test fun aTypedReadingKeepsTheAssumedUnitAndACorrectionReplacesTheAssumptionsOfTheReadingItReplaces() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect()
        val item = rig.guidance.active!!
        rig.pressActive()
        rig.ok(UserEvent.CorrectCapture(rig.pending.single().id, rig.truthFor(item.techniqueId, "block").toString()))
        rig.tick(1500)
        val next = rig.guidance.active!!
        rig.ok(UserEvent.EnterManualReading(rig.truthFor(next.techniqueId, "block").toString(), next.id))
        rig.session.shutdown()
        val typed = stored(rig, pid).filter { it.first.text("captureMethod") == "MANUAL_ENTRY" }.map { it.second }
        assertEquals(2, typed.size)
        assertTrue(typed.all { a -> a.any { it.startsWith("unit assumed") } && "simulated" !in a }, typed.toString())
        assertTrue("corrected by typing" in typed[0] && "corrected by typing" !in typed[1], typed.toString())
    }

    @Test fun aTapOnALiveValueKeepsTheDecoderAssumptions() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect()
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.caliper.setTrueValueMm(rig.truthFor(item.techniqueId, "block")); rig.caliper.sample(); rig.run()
        rig.ok(UserEvent.CaptureLive(SIM))
        rig.session.shutdown()
        assertEquals(listOf("simulated", "user tap on a live value"), stored(rig, pid).last().second)
    }

    @Test fun aLedgerLineWrittenBeforeAssumptionsWereKeptStillLoads() = runTest {
        val rig = Rig(this)
        val pid = rig.block()
        rig.connect(); rig.pressActive()
        rig.session.shutdown()
        val line = stored(rig, pid).last().first
        val old = ModelJson.json.decodeFromJsonElement(Measurement.serializer(), JsonObject(line - "assumptions"))
        assertEquals(line.text("id"), old.id.v)
    }
}
