package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertEquals

/** Box cut-outs export the bytes they had before cut-outs could be tapped point by point (ADR-0019). */
class BoxCutoutPinTest {
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun aSketchOfBoxCutoutsExportsTheSameBundleAsMainBeforeThePolygons() {
        val sk = CaseSketch(6.0, listOf(
            CaseCutout(CutoutRole.CAMERA, -15.0, -10.0, -5.0, -2.0), CaseCutout(CutoutRole.BUTTON, 18.0, -6.0, 20.0, 2.0),
            CaseCutout(CutoutRole.PORT, -3.0, 10.0, 3.0, 12.0), CaseCutout(CutoutRole.SPEAKER, 6.0, 10.0, 9.0, 12.0),
        ))
        val b = ExportSuite.generate(modelOf(GoldenProjects.block()), ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z"), options = ExportOptions(caseSketch = sk))
        assertEquals(emptyList(), b.warnings)
        // Taken on main at aa68c1b. export.json holds the export id and the hash of every other file.
        assertEquals(PINNED, listOf("_phone_case.scad", "_phone_case.stl", "_phone_case.3mf", "export.json").map { s -> s + " " + sha(b.files.single { it.path.endsWith(s) }.bytes) } + b.exportId)
    }

    private companion object {
        val PINNED = listOf(
            "_phone_case.scad fcbf8f44e7a2c147de699ae63bc05623930801f05794db704295cdb1119b13ee",
            "_phone_case.stl be9979fbed11a506b4ebd31022bd8f52703a87f08b05452d9f37a13eff3160c0",
            "_phone_case.3mf 73916f55a99af42061cbdfdb1e7e41f34f0c5a3c216a771d52277cb7acd48f8a",
            "export.json fbd84b728b417dd527d1f37c3d87634ef5a50df2eaff8f401e6c1baafa0b2f19",
            "ex-1d8c8322544e",
        )
    }
}
