package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val context = ExportContext("FULL", null, "0.0.0", createdWall = "2026-12-14T00:00:00Z")

class AuditFixExportTest {
    private val project = GoldenProjects.block()
    private val ir = project.state.modelIRs.single()

    private fun model(ir: ModelIR) = ExportModel.from(ir, project.state.templateInstances.firstOrNull(), project.state.measurements)

    private fun block(l: Double, w: Double, h: Double): ExportModel {
        val size = mapOf("L" to l, "W" to w, "H" to h)
        return model(ir.copy(parameters = ir.parameters.map { p -> p.copy(posterior = p.posterior.copy(mean = size.getValue(p.name))) }))
    }

    @Test fun aLargeBlockLeavesTheCaseMeshOutAndSaysWhy() {
        val bundle = ExportSuite.generate(block(300.0, 200.0, 20.0), context)
        assertTrue(bundle.files.none { it.path.endsWith("_phone_case.stl") })
        assertTrue(bundle.files.any { it.path.endsWith("_phone_case.scad") })
        assertTrue(bundle.files.any { it.path.endsWith(".3mf") })
        assertNotNull(bundle.omissions.firstOrNull { "phone case mesh" in it && "grid samples" in it }, bundle.omissions.toString())
    }

    @Test fun aSizeFarBeyondAnyIntegerGridIsAlsoRefusedBeforeAllocation() {
        val bundle = ExportSuite.generate(block(50_000.0, 50_000.0, 50_000.0), context, options = ExportOptions(scripts = false, drawings = false))
        assertTrue(bundle.omissions.any { "grid samples" in it }, bundle.omissions.toString())
    }

    @Test fun aLargeFitCouponIsLeftOutTheSameWay() {
        val bundle = ExportSuite.generate(
            block(300.0, 250.0, 120.0), context, options = ExportOptions(meshes = true, fitCouponMm = listOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6)),
        )
        assertTrue(bundle.files.none { it.path.endsWith("_fit_coupon.stl") })
        assertTrue(bundle.omissions.any { "fit coupon mesh" in it && "grid samples" in it }, bundle.omissions.toString())
    }

    @Test fun aWideFlatBlockWithFewGridPointsButAHugeSurfaceIsLeftOutToo() {
        val bundle = ExportSuite.generate(block(230.0, 180.0, 4.0), context, options = ExportOptions(drawings = false))
        assertTrue(bundle.files.none { it.path.endsWith("_phone_case.stl") })
        assertTrue(bundle.omissions.any { "phone case mesh" in it && "mesh points" in it }, bundle.omissions.toString())
    }

    @Test fun textThatCouldReachGeneratedSourceIsRefused() {
        val bad = listOf(
            ir.copy(id = "ir-1 coding=raw_unicode_escape"),
            ir.copy(id = "ir-1\nimport os"),
            ir.copy(templateHash = "x\nimport os"),
            ir.copy(estimatorVersion = "x\\u000aimport os"),
            ir.copy(geometryProgramHash = "g coding: raw_unicode_escape"),
            ir.copy(parameters = ir.parameters.map { p -> p.copy(evidence = p.evidence.map { it.copy(id = "m\nimport os") }) }),
        )
        for (b in bad) assertFailsWith<ExportRefused>(b.toString().take(80)) { model(b) }
        model(ir)
    }

    @Test fun controlCharactersInAnInstrumentNameDoNotReachASource() {
        val named = project.state.measurements.map { it.copy(instrument = it.instrument?.copy(model = "A\u0000B\rC D")) }
        val m = ExportModel.from(ir, null, named)
        val source = Scripts.build123d(m)
        assertTrue(source.none { it != '\n' && (it.isISOControl() || it == ' ') })
    }
}
