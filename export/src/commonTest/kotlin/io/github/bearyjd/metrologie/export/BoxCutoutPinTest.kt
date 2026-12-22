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
        // Taken on main at 331eecd, which has no tapped cut-outs (E6-6 had changed the mesh and the id before that). export.json holds the export id and the hash of every other file.
        assertEquals(PINNED, listOf("_phone_case.scad", "_phone_case.stl", "_phone_case.3mf", "export.json").map { s -> s + " " + sha(b.files.single { it.path.endsWith(s) }.bytes) } + b.exportId)
    }

    private companion object {
        val PINNED = listOf(
            "_phone_case.scad fcbf8f44e7a2c147de699ae63bc05623930801f05794db704295cdb1119b13ee",
            "_phone_case.stl 4ef59bc008c924265541f60ba4972afde40603563df4708e983b76085e4ac15a",
            "_phone_case.3mf 398443ebe2ded704e73284544723a2b322988596d1a49399936880530923dc3e",
            "export.json 9c6d929cdc38521c00551a156a171c49b2d9566e7aaf09c2eb83b33a9a5aa332",
            "ex-15226cc03878",
        )
    }
}
