package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.PrintReading
import io.github.bearyjd.metrologie.core.model.ReadingSubject
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The deviation report of a block, and readings of an object printed from its export. */
class RetoucheSessionTest {
    private val truth = mapOf("len_L" to 61.25, "len_W" to 37.80, "len_T" to 14.60, "len_L_2" to 61.25)

    private suspend fun measuredBlock(test: TestScope, secondL: Double = 61.25): Pair<Rig, String> {
        val rig = Rig(test)
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Block", "block"))) as CommandResult.Done).message!!
        rig.connect()
        for ((technique, value) in truth) {
            val item = (listOfNotNull(rig.guidance.active) + rig.guidance.queue).first { it.techniqueId == technique }
            rig.ok(UserEvent.SelectItem(item.id))
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(if (technique == "len_L_2") secondL else value)
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        return rig to pid
    }

    private suspend fun export(rig: Rig): String = (rig.ok(UserEvent.Export()) as CommandResult.Done).message!!

    private suspend fun report(rig: Rig, exportId: String): JsonObject {
        rig.ok(UserEvent.Report(exportId))
        val view = assertNotNull(rig.state.export.report)
        assertEquals(exportId, view.exportId)
        assertTrue(view.markdown.startsWith("# Deviation report"))
        return ModelJson.json.parseToJsonElement(view.json) as JsonObject
    }

    private fun JsonElement.number() = jsonPrimitive.double
    private fun JsonElement.string() = jsonPrimitive.content
    private fun JsonObject.list(key: String) = getValue(key).jsonArray.map { it.jsonObject }
    private fun JsonObject.row(name: String) = list("parameters").single { it.getValue("name").string() == name }
    private fun JsonObject.printed() = getValue("printedPart").jsonObject.list("readings")

    private suspend fun print(rig: Rig, exportId: String, item: String, text: String) =
        rig.send(UserEvent.RecordPrintReading(exportId, item, text, ContactMode.OUTSIDE))

    @Test fun readingsThatAgreeWithTheModelHaveZeroResiduals() = runTest {
        val (rig, _) = measuredBlock(this)
        val r = report(rig, export(rig))
        val rows = r.list("parameters")
        assertEquals(listOf("H", "L", "W"), rows.map { it.getValue("name").string() }.sorted())
        assertEquals(2, r.row("L").list("readings").size)
        assertEquals("len_T", r.row("H").list("readings").single().getValue("item").string())
        for (reading in rows.flatMap { it.list("readings") }) {
            assertTrue(abs(reading.getValue("residualMm").number()) < 1e-3, "$reading")
            assertEquals("false", reading.getValue("differsOnDisplay").string())
        }
        assertEquals("true", r.getValue("synthetic").string())
        assertTrue(r.printed().isEmpty())
    }

    @Test fun aModelBetweenTwoDifferentReadingsFlagsBoth() = runTest {
        val (rig, _) = measuredBlock(this, secondL = 61.35)
        val readings = report(rig, export(rig)).row("L").list("readings")
        assertEquals(listOf(-0.05, 0.05), readings.map { (it.getValue("residualMm").number() * 1000).toInt() / 1000.0 }.sorted())
        assertTrue(readings.all { it.getValue("differsOnDisplay").string() == "true" })
    }

    @Test fun printReadingsAreStoredApartAndTheEstimatorIgnoresThem() = runTest {
        val (rig, pid) = measuredBlock(this)
        val exportId = export(rig)
        val parameters = rig.guidance.parameters
        val status = rig.guidance.status
        val before = rig.heads(pid)

        assertTrue(print(rig, exportId, "len_L", "99.00").ok)
        assertTrue(print(rig, exportId, "len_T", "14.40").ok)

        val after = rig.heads(pid)
        for (ledger in listOf(Ledgers.MEASUREMENTS, Ledgers.ASSOCIATIONS)) assertEquals(before[ledger.name], after[ledger.name])
        val stored = rig.entries(pid, Ledgers.PRINT_READINGS).map { ModelJson.json.decodeFromJsonElement(PrintReading.serializer(), it.payload!!) }
        assertEquals(listOf("pr-1", "pr-2"), stored.map { it.id })
        assertTrue(stored.all { it.subject == ReadingSubject.PRINT && it.exportId == exportId && it.source == ValueSource.MANUAL_ENTRY })
        assertNoProblems(rig.problems(pid))

        // Re-estimated from the stored project: the same model, and the same export.
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.OpenProject(pid))
        assertEquals(parameters, rig.guidance.parameters)
        assertEquals(status, rig.guidance.status)
        assertEquals(exportId, export(rig))

        val r = report(rig, exportId)
        val (l, t) = r.printed()
        assertEquals(61.25, l.getValue("designMm").number(), 1e-3)
        assertEquals(37.75, l.getValue("differenceMm").number(), 1e-3)
        assertEquals(-0.2, t.getValue("differenceMm").number(), 1e-3)
        assertEquals(2, r.row("L").list("readings").size, "a print reading must not drive the model")
        assertTrue(r.list("suggestions").isEmpty())
    }

    @Test fun readingsOfAPrintedCaseSuggestAClearanceWithoutApplyingIt() = runTest {
        val (rig, _) = measuredBlock(this)
        val exportId = export(rig)
        // Designed pocket with the default 0.3 mm clearance: 61.85 by 38.40.
        assertTrue(print(rig, exportId, "case_inner_L", "61.65").ok)
        assertTrue(print(rig, exportId, "case_inner_W", "38.20").ok)
        val suggestion = report(rig, exportId).list("suggestions").single()
        assertEquals("fitMm", suggestion.getValue("constant").string())
        assertEquals(0.4, suggestion.getValue("suggestedMm").number(), 1e-3)
        assertEquals(exportId, export(rig), "nothing is applied to a later export")
    }

    @Test fun whatCannotBeComparedIsRefusedAndNothingIsWritten() = runTest {
        val (rig, pid) = measuredBlock(this)
        val exportId = export(rig)
        assertTrue(!print(rig, "ex-000000000000", "len_L", "61.0").ok)
        assertTrue(!print(rig, "../../escape", "len_L", "61.0").ok)
        assertTrue(!print(rig, exportId, "dia_nothing", "61.0").ok)
        assertTrue(!print(rig, exportId, "len_L", "sixty").ok)
        assertTrue(!print(rig, exportId, "len_L", "-1.0").ok)
        assertTrue(!rig.send(UserEvent.Report("ex-000000000000")).ok)
        assertTrue(rig.entries(pid, Ledgers.PRINT_READINGS).isEmpty())
    }
}
