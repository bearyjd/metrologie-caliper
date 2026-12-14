package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A guided L-bracket through to the exported files, against the real engine's parameter names. */
class LBracketExportSessionTest {
    /** Invented part: values the fake caliper reads. */
    private val truth = mapOf("A" to 52.40, "B" to 37.90, "Wd" to 24.60, "t1" to 3.20, "t2" to 4.10)

    /** Measures and confirms every item of an L-bracket; returns the project id. */
    private suspend fun measureAll(rig: Rig): String {
        val template = Templates.byId("l_bracket")!!
        val pid = (rig.ok(UserEvent.CreateProject(NewProjectRequest("Shelf angle", "l_bracket"))) as CommandResult.Done).message!!
        rig.connect()
        var guard = 0
        while (rig.guidance.active != null && guard++ < 30) {
            val item = rig.guidance.active!!
            rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            rig.press(template.technique(item.techniqueId)!!.expr.eval { truth.getValue(it) })
            rig.ok(UserEvent.ConfirmCapture(rig.pending.single { it.planItemId == item.id }.id))
        }
        return pid
    }

    private fun featureIds(rig: Rig, pid: String) = rig.entries(pid, Ledgers.FEATURES).map { it.entityId }

    @Test fun everyFeatureAReadingNamesHasARecord() = runTest {
        val rig = Rig(this)
        val pid = measureAll(rig)
        assertEquals(listOf("leg[1]", "leg[2]", "stock"), featureIds(rig, pid))
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    /** As saved before: the width reading names `stock`, and nothing recorded that feature. */
    @Test fun aProjectWithoutTheStockRecordOpensAndGetsOne() = runTest {
        val rig = Rig(this)
        val pid = measureAll(rig)
        rig.ok(UserEvent.CloseProject)
        val ledger = rig.root / pid / Ledgers.FEATURES.path
        val lines = rig.fs.read(ledger) { readUtf8() }.trimEnd('\n').split('\n')
        rig.fs.write(ledger) { writeUtf8(lines.dropLast(1).joinToString("") { "$it\n" }) }
        assertEquals(listOf("leg[1]", "leg[2]"), featureIds(rig, pid))

        rig.ok(UserEvent.OpenProject(pid))
        assertEquals(listOf("leg[1]", "leg[2]", "stock"), featureIds(rig, pid))
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
        rig.ok(UserEvent.CloseProject)
    }

    @Test fun anLBracketExports() = runTest {
        val template = Templates.byId("l_bracket")!!
        assertEquals(truth.keys, template.params.mapTo(HashSet()) { it.name })
        assertTrue(TemplateCatalogue.default().templates.single { it.id == "l_bracket" }.exportable)
        val rig = Rig(this)
        val pid = measureAll(rig)
        rig.ok(UserEvent.Export())
        assertEquals(emptyList(), rig.state.export.refusal)
        val files = rig.fs.listRecursively(rig.root / pid / "exports").toList().filter { rig.fs.metadata(it).isRegularFile }
            .associate { it.name to rig.fs.read(it) { readByteArray() }.decodeToString() }
        fun ending(suffix: String) = files.entries.single { it.key.endsWith(suffix) }.value

        val header = ending("export.json")
        assertTrue("\"templateId\": \"l_bracket\"" in header, header)
        assertTrue(files.keys.none { it.endsWith(".scad") || it.endsWith("_cadquery.py") || it.endsWith(".svg") || it.endsWith(".dxf") })
        val values = rig.guidance.parameters.associate { it.name to it.valueMm }
        assertEquals(truth.keys, values.keys)
        for ((name, value) in truth) assertTrue(abs(values.getValue(name) - value) < 0.05, "$name $values")
        val script = ending("_build123d.py")
        assertTrue("(A, t1), (t2, t1), (t2, B)" in script, script)
    }
}
