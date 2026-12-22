package io.github.bearyjd.metrologie.session.exportcheck

import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.export.ExportRefused
import io.github.bearyjd.metrologie.export.PartGeometry
import io.github.bearyjd.metrologie.export.PlaceholderPolicy
import io.github.bearyjd.metrologie.session.ExportBridge
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The parts of the export check (E6-6) that need no CAD program, so that `check` already notices them. */
class ExportCheckCoverageTest {
    /** A template that becomes exportable must get a case in [ExportCheckFiles]; one without a case must really be refused. */
    @Test fun everyEngineTemplateIsCheckedOrRefusedByTheExporter() {
        val p = GoldenProjects.block().state
        val ir = p.modelIRs.single(); val instance = p.templateInstances.single()
        val checked = ExportCheckFiles.templateCases.map { it.templateId }.toSet()
        for (t in Templates.all()) {
            val reasons = (ExportBridge.model(ir.copy(templateId = t.id), instance, p.measurements, PlaceholderPolicy.LABEL).exceptionOrNull() as? ExportRefused)?.reasons.orEmpty()
            assertEquals(t.id !in checked, reasons.any { "unsupported template" in it }, "${t.id}: $reasons")
        }
        // One shaft stands for the template with any number of steps, as in Templates.all(). Plates other than 2x2 are a shape of their own to the exporter.
        fun families(ids: Collection<String>) = ids.map { it.replace(Regex("^stepped_shaft_\\d+$"), "stepped_shaft").replace(Regex("^plate_rect_holes_(?!2x2$).*"), "plate_grid") }.toSet()
        assertEquals(families(PartGeometry.supportedTemplates).size, families(checked).size)
        assertEquals(Templates.all().size + 1, families(checked).size + ExportCheckFiles.notExported.size)
    }

    /** Found by the export check: the readings gave ey and the y pitch, and every export drew the rows at ey = ex and W - ey instead. */
    @Test fun thePlatesHoleRowsAreWhereTheReadingsPutThem() {
        val files = ExportCheckFiles.measureAndExport(ExportCheckFiles.templateCases.first { it.name == "plate" }).toMap()
        fun text(suffix: String) = files.entries.single { it.key.endsWith(suffix) }.value.decodeToString()
        for (s in listOf(".scad", "_cadquery.py", "_build123d.py")) {
            val t = text(s)
            assertEquals(1, Regex("(?m)^ey = ").findAll(t).count(), "$s: ey is set once")
            assertEquals(1, Regex("(?m)^py = 19\\.3\\b").findAll(t).count(), s)
            assertTrue("ey + py" in t && "W - ey" !in t && "layout convention" !in t, s)
        }
        val circles = Regex("""CIRCLE\n(?:.*\n){2} 10\n(\S+)\n 20\n(\S+)\n""").findAll(text(".dxf")).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
        assertEquals(4, circles.size)
        // the simulated caliper reads to 0.01 mm
        for ((c, y) in circles.map { it.second }.sorted().zip(listOf(8.4, 8.4, 27.7, 27.7))) assertEquals(y, c, 0.02)
        val drawing = text(".svg")
        assertTrue(Regex("ey 8\\.40?\\d* mm SIMULATED").containsMatchIn(drawing) && "py 19.3 mm SIMULATED" in drawing, "the readings are the simulator's, and the drawing says so")
    }
}
