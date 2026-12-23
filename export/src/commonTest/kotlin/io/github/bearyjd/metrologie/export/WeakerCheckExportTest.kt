package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR-0022: the files a person reads say that a wrong reading is more likely to have gone unnoticed; other exports do not change. */
class WeakerCheckExportTest {
    private val ctx = ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z")
    private val block = GoldenProjects.block()
    private val options = ExportOptions(freeCadMacro = true)

    private fun bundle(weaker: Boolean): ExportBundle {
        val m = ExportModel.from(block.state.modelIRs.single(), block.state.templateInstances.firstOrNull(), hardwareReadings(block), weakerCheck = weaker)
        return ExportSuite.generate(m, ctx, hardwareReadings(block), block.state.rawFrames, options)
    }

    @Test fun drawingsScriptsAnd3mfCarryTheWarningAndOnlyThen() {
        val stem = modelOf(block).stem
        for (name in listOf("$stem.svg", "$stem.dxf", "$stem.scad", "${stem}_cadquery.py", "${stem}_build123d.py", "$stem.FCMacro", "$stem.3mf", "export.json")) {
            assertTrue("WEAKER CHECK" in bundle(true).file(name).bytes.decodeToString(), name)
        }
        for (f in bundle(false).files) assertFalse("WEAKER CHECK" in f.bytes.decodeToString() || "weakerCheck" in f.bytes.decodeToString(), f.path)
    }
}
