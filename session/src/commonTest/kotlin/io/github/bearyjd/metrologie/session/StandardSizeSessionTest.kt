package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** A table size accepted for a bore, from the reading to the exported files. */
class StandardSizeSessionTest {
    /** Invented part: a bore 0.04 mm over a 16 mm bearing seat. */
    private val truth = mapOf("D" to 27.40, "H" to 36.80, "Di" to 16.04)
    private val size = "bearing:M8-16-4:D"

    private class Part(val rig: Rig, val pid: String) {
        val bore: CaptureView get() = rig.state.captures.first { c -> c.planItemId == rig.item("dia_i_a") }
    }

    private suspend fun TestScope.measured(): Part {
        val rig = Rig(this)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Spacer", "cylinder_hollow", emptyMap()))) as CommandResult.Done).message!!
        rig.connect()
        val template = Templates.byId("cylinder_hollow")!!
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        return Part(rig, pid)
    }

    private fun Rig.parameter(name: String) = guidance.parameters.single { it.name == name }

    private suspend fun Rig.exportedText(pid: String, suffix: String): String {
        val id = (ok(UserEvent.Export()) as CommandResult.Done).message!!
        val file = fs.list(root / pid / "exports" / id).single { it.name.endsWith(suffix) }
        return fs.read(file) { readUtf8() }
    }

    @Test fun nothingChangesUntilASizeIsAccepted() = runTest {
        val part = measured()
        val bore = part.rig.parameter("Di")
        assertEquals(ValueClass.MEASURED, bore.valueClass)
        assertTrue(abs(bore.valueMm - 16.04) < 0.005, "$bore")
        assertFalse("standardSizes" in part.rig.exportedText(part.pid, "export.json"))
    }

    @Test fun anAcceptedSizeIsAssumedEverywhereAndTheReadingsStay() = runTest {
        val part = measured()
        val readings = part.rig.heads(part.pid).getValue(Ledgers.MEASUREMENTS.name)
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        assertEquals(readings, part.rig.heads(part.pid).getValue(Ledgers.MEASUREMENTS.name))
        assertEquals(16.0, part.rig.parameter("Di").valueMm)
        assertEquals(ValueClass.ASSUMED, part.rig.parameter("Di").valueClass)
        val output = part.rig.guidance.outputs.single { it.name == "Di" }
        assertEquals(16.0 to ValueClass.ASSUMED, output.valueMm to output.valueClass)
        // The wall is worked out from the bore, so it holds the assumption too.
        val wall = part.rig.guidance.outputs.single { it.name == "wall" }
        assertTrue(abs(wall.valueMm - 0.5 * (part.rig.parameter("D").valueMm - 16.0)) < 1e-9, "$wall")
        assertEquals(ValueClass.ASSUMED, wall.valueClass)
        assertTrue(abs(part.bore.valueMm - 16.04) < 0.005)

        val id = (part.rig.ok(UserEvent.Export()) as CommandResult.Done).message!!
        val dir = part.rig.root / part.pid / "exports" / id
        val header = part.rig.fs.read(dir / "export.json") { readUtf8() }
        for (text in listOf("\"standardSizes\"", "\"nominalMm\": 16,", "\"acceptedBy\": \"CONFIRMED_BY_USER\"", size))
            assertTrue(text in header, "$text\n$header")
        part.rig.ok(UserEvent.Report(id))
        val report = part.rig.state.export.report!!.markdown
        assertTrue("Held at an accepted standard size: Di." in report, report)
        assertNoProblemsExceptHistoricSnapshots(part.rig.problems(part.pid))
    }

    @Test fun aReopenedProjectKeepsTheAcceptedSize() = runTest {
        val part = measured()
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        part.rig.ok(UserEvent.CloseProject)
        part.rig.ok(UserEvent.OpenProject(part.pid))
        assertEquals(16.0, part.rig.parameter("Di").valueMm)
        assertEquals(ValueClass.ASSUMED, part.rig.parameter("Di").valueClass)
    }

    @Test fun removingAndUndoingGiveTheFittedValueBack() = runTest {
        val part = measured()
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        part.rig.ok(UserEvent.RemoveStandardSize("Di"))
        assertEquals(ValueClass.MEASURED, part.rig.parameter("Di").valueClass)
        assertFalse(part.rig.send(UserEvent.RemoveStandardSize("Di")).ok)

        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        part.rig.ok(UserEvent.Undo)
        assertEquals(ValueClass.MEASURED, part.rig.parameter("Di").valueClass)
    }

    @Test fun anAcceptanceThatIsNotOfferedIsRefusedAndWritesNothing() = runTest {
        val part = measured()
        val heads = part.rig.heads(part.pid)
        val length = part.rig.state.captures.first { it.planItemId == part.rig.item("len_H") }
        val refused = listOf(
            UserEvent.AcceptStandardSize(part.bore.id, "bearing:M5-19-6:D"),
            UserEvent.AcceptStandardSize(part.bore.id, "nothing"),
            UserEvent.AcceptStandardSize(length.id, size),
            UserEvent.AcceptStandardSize(CaptureId("m-9999"), size),
            // A simulated reading is not a replayed one: it needs the user.
            UserEvent.AcceptStandardSize(part.bore.id, size, automated = true),
        )
        for (event in refused) assertFalse(part.rig.send(event).ok, "$event")
        assertEquals(heads, part.rig.heads(part.pid))
    }

    /** The four holes share one diameter, so all of them take the size and the plate still exports. */
    @Test fun aSharedHoleDiameterTakesTheSizeForEveryHole() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) rig.measureAndConfirm()
        val hole = rig.state.captures.first { it.planItemId == rig.item("dia_0_0") }
        // The holes read 5.03, within the window of the 5 mm tapping hole.
        rig.ok(UserEvent.AcceptStandardSize(hole.id, "tap:M6-1:soft"))
        for (name in listOf("d", "d_0_0", "d_1_1")) assertEquals(5.0 to ValueClass.ASSUMED, rig.parameter(name).valueMm to rig.parameter(name).valueClass, name)
        val header = rig.exportedText(pid, "export.json")
        assertTrue("\"standardSizes\"" in header && "\"d_1_1\"" in header, header)
    }

    /** The table's 16 mm would close a wall that the readings leave open. */
    @Test fun aSizeThatLeavesNoSolidIsRefusedAndWritesNothing() = runTest {
        val rig = Rig(this)
        val pid = rig.ok(UserEvent.CreateProject(NewProjectRequest("Sleeve", "cylinder_hollow", emptyMap())))
            .let { (it as CommandResult.Done).message!! }
        rig.connect()
        for ((technique, mm) in listOf("dia_a" to 16.00, "len_H" to 36.80, "dia_i_a" to 15.98)) {
            rig.ok(UserEvent.SelectItem(rig.item(technique)))
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(mm)
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        val bore = rig.state.captures.first { it.planItemId == rig.item("dia_i_a") }
        assertTrue(rig.state.export.readiness.canExport, "${rig.state.export.readiness}")
        val heads = rig.heads(pid)
        val result = rig.send(UserEvent.AcceptStandardSize(bore.id, size))
        assertTrue("wall" in (result as CommandResult.Rejected).reasons.joinToString(), "$result")
        assertEquals(heads, rig.heads(pid))
    }

    /** Accepted while the outside is unmeasured, when no one can yet tell that 16 mm closes the wall. */
    @Test fun aSizeThatLaterWouldLeaveNoSolidStopsApplying() = runTest {
        val rig = Rig(this)
        val pid = rig.ok(UserEvent.CreateProject(NewProjectRequest("Sleeve", "cylinder_hollow", emptyMap())))
            .let { (it as CommandResult.Done).message!! }
        rig.connect()
        suspend fun measure(technique: String, mm: Double) {
            rig.ok(UserEvent.SelectItem(rig.item(technique)))
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(mm)
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        measure("dia_i_a", 15.98)
        rig.ok(UserEvent.AcceptStandardSize(rig.state.captures.first { it.planItemId == rig.item("dia_i_a") }.id, size))
        assertEquals(ValueClass.ASSUMED, rig.parameter("Di").valueClass)
        measure("dia_a", 16.00)
        measure("len_H", 36.80)
        assertTrue(abs(rig.parameter("Di").valueMm - 15.98) < 0.005, "${rig.parameter("Di")}")
        assertFalse(rig.parameter("Di").valueClass == ValueClass.ASSUMED)
        assertTrue("wall" in rig.guidance.sizesNotApplied.single(), "${rig.guidance.sizesNotApplied}")
        val header = rig.exportedText(pid, "export.json")
        assertTrue("sizesNotApplied" in header && "\"standardSizes\"" !in header, header)
    }

    @Test fun anUnconfirmedReadingCannotTakeASize() = runTest {
        val rig = Rig(this)
        rig.ok(UserEvent.CreateProject(NewProjectRequest("Spacer", "cylinder_hollow", emptyMap())))
        rig.connect()
        rig.ok(UserEvent.SelectItem(rig.item("dia_i_a")))
        rig.ok(UserEvent.DeclareJawMode(SIM, rig.guidance.active!!.jaw))
        rig.press(16.04)
        assertFalse(rig.send(UserEvent.AcceptStandardSize(rig.pending.single().id, size)).ok)
    }

    @Test fun retakingTheReadingDropsTheSizeAndTheExportSaysSo() = runTest {
        val part = measured()
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        part.rig.ok(UserEvent.RetakeCapture(part.bore.id))
        // The wall reading still gives the bore, so it is inferred from that and no longer the table value.
        assertEquals(ValueClass.INFERRED, part.rig.parameter("Di").valueClass)
        assertTrue(abs(part.rig.parameter("Di").valueMm - 16.04) < 0.005)
        val header = part.rig.exportedText(part.pid, "export.json")
        assertFalse("standardSizes" in header)
        assertTrue("was not applied" in part.rig.state.export.last!!.statement, part.rig.state.export.last!!.statement)
    }

    @Test fun undoingARetakeOrACorrectionBringsTheSizeBack() = runTest {
        val part = measured()
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        val bore = part.bore.id
        for (event in listOf(UserEvent.RetakeCapture(bore), UserEvent.CorrectCapture(bore, "16.20"))) {
            part.rig.ok(event)
            assertFalse(part.rig.parameter("Di").valueClass == ValueClass.ASSUMED, "$event")
            part.rig.ok(UserEvent.Undo)
            assertEquals(16.0 to ValueClass.ASSUMED, part.rig.parameter("Di").valueMm to part.rig.parameter("Di").valueClass, "$event")
            assertEquals(emptyList(), part.rig.guidance.sizesNotApplied, "$event")
        }
        val header = part.rig.exportedText(part.pid, "export.json")
        assertTrue("\"standardSizes\"" in header && "sizesNotApplied" !in header, header)
    }

    @Test fun aSizeThatStopsApplyingIsSaidInTheViewAndInTheFiles() = runTest {
        val part = measured()
        part.rig.ok(UserEvent.AcceptStandardSize(part.bore.id, size))
        assertEquals(emptyList(), part.rig.guidance.sizesNotApplied)
        part.rig.ok(UserEvent.RetakeCapture(part.bore.id))
        val reason = part.rig.guidance.sizesNotApplied.single()
        assertTrue("for Di was not applied" in reason, reason)
        for (suffix in listOf("export.json", "_build123d.py")) {
            val text = part.rig.exportedText(part.pid, suffix)
            assertTrue(reason in text, text)
        }
    }
}

private fun Rig.item(technique: String) =
    (listOfNotNull(guidance.active) + guidance.queue + guidance.completed).first { it.techniqueId == technique }.id
