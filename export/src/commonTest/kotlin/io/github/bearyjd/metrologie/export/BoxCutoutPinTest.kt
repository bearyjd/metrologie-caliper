package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertEquals

/** Box cut-outs export the shape they had before cut-outs could be tapped point by point (ADR-0019); only the PLACEHOLDER label of a sketched case was added since. */
class BoxCutoutPinTest {
    private fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun aSketchOfBoxCutoutsExportsTheSameBundleAsMainBeforeThePolygons() {
        val sk = CaseSketch(6.0, listOf(
            CaseCutout(CutoutRole.CAMERA, -15.0, -10.0, -5.0, -2.0), CaseCutout(CutoutRole.BUTTON, 18.0, -6.0, 20.0, 2.0),
            CaseCutout(CutoutRole.PORT, -3.0, 10.0, 3.0, 12.0), CaseCutout(CutoutRole.SPEAKER, 6.0, 10.0, 9.0, 12.0),
        ))
        val b = ExportSuite.generate(modelOf(GoldenProjects.block()), ExportContext("p", null, "0", createdWall = "2026-12-22T00:00:00Z"), options = ExportOptions(caseSketch = sk))
        assertEquals(emptyList(), b.warnings)
        // Taken on main at 331eecd, which has no tapped cut-outs (E6-6 had changed the mesh and the id before that). The STL, 3MF,
        // export.json and id were pinned again when E2-7 put the PLACEHOLDER label of a sketched case into them; the .scad is unchanged. export.json holds the export id and the hash of every other file.
        assertEquals(PINNED, listOf("_phone_case.scad", "_phone_case.stl", "_phone_case.3mf", "export.json").map { s -> s + " " + sha(b.files.single { it.path.endsWith(s) }.bytes) } + b.exportId)
        // With the header text main had then, the STL is byte for byte the one pinned then: the label changed, no triangle did.
        val stl = b.files.single { it.path.endsWith("_phone_case.stl") }.bytes.copyOf()
        ("bin " + caseStlHeaderText(budgetHit = false)).padEnd(80).encodeToByteArray().copyInto(stl)
        assertEquals("4ef59bc008c924265541f60ba4972afde40603563df4708e983b76085e4ac15a", sha(stl))
    }

    private companion object {
        val PINNED = listOf(
            "_phone_case.scad fcbf8f44e7a2c147de699ae63bc05623930801f05794db704295cdb1119b13ee",
            "_phone_case.stl 5c8e4c54a47cc72e5df4edc47f693347d7b04d016649ac7340602a659bfaa7b3",
            "_phone_case.3mf 9840ae47ee89ed300ae7731b93d824d3700d7d0ee2078685edd91e205aac47b0",
            "export.json 55ff2b893f185ad355ed78e87345cc9a80971303de92aa1855a7ce8100fefa7c",
            "ex-d59e7c19806f",
        )
    }
}
