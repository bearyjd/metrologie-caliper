package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val fitContext: ExportContext = ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z")
private val PROFILE = FitProfile("Printer \"A\"", "material B", fitMm = 0.5, wallMm = 2.0, lipMm = 1.0)

class FitProfileExportTest {
    private val golden = GoldenProjects.block()
    private val block: ExportModel = hardwareModel(golden)
    private val stem = block.stem

    private fun bundle(profile: FitProfile?, sketch: CaseSketch? = null, model: ExportModel = block) = ExportSuite.generate(
        model, fitContext, fromHardware(golden), options = ExportOptions(caseSketch = sketch, fitProfile = profile),
    )

    private fun ExportBundle.text(path: String) = file(path).bytes.decodeToString()

    /** The `"parameters": [...]` block of export.json. */
    private fun parameters(header: String) = header.substring(header.indexOf("\"parameters\""), header.indexOf("\"synthetic\""))

    @Test fun aProfileChangesDesignConstantsAndNothingThatWasMeasured() {
        val plain = bundle(null)
        val fitted = bundle(PROFILE)
        for (path in listOf("readings.json", "readings.csv", "$stem.stl", "$stem.3mf", "$stem.dxf", "$stem.svg"))
            assertContentEquals(plain.file(path).bytes, fitted.file(path).bytes, path)
        for (path in listOf("$stem.scad", "${stem}_build123d.py")) assertEquals(plain.text(path), fitted.text(path), path)
        assertEquals(parameters(plain.text("export.json")), parameters(fitted.text("export.json")))

        fun lines(s: String) = s.lines().filterNot { it.startsWith("#") || it.startsWith("//") }
        val before = lines(plain.text("${stem}_phone_case_build123d.py"))
        val after = lines(fitted.text("${stem}_phone_case_build123d.py"))
        assertEquals(before.size, after.size)
        assertEquals(
            listOf("fit = 0.5", "wall = 2", "lip = 1"),
            before.indices.filter { before[it] != after[it] }.map { after[it].substringBefore("  #") },
        )
        val scad = fitted.text("${stem}_phone_case.scad")
        for (line in listOf("fit = 0.5;", "wall = 2;", "lip = 1;")) assertTrue(line in scad, line)
        assertContentEquals(
            Stl.binary(CaseMesh.build(80.12, 50.02, 25.4, profile = PROFILE), "").drop(80).toByteArray(),
            fitted.file("${stem}_phone_case.stl").bytes.drop(80).toByteArray(),
        )
        val box = CaseMesh.build(80.12, 50.02, 25.4, profile = PROFILE).bounds()
        assertEquals(80.12 + 2 * 0.5 + 2 * 2.0, box.max.x - box.min.x, 0.1)
    }

    @Test fun exportJsonRecordsTheAppliedProfile() {
        val header = bundle(PROFILE).text("export.json")
        assertTrue(
            Regex("\"fitProfile\": \\{\\s*\"printer\": \"Printer \\\\\"A\\\\\"\",\\s*\"material\": \"material B\",\\s*" +
                "\"fitMm\": 0.5,\\s*\"wallMm\": 2,\\s*\"lipMm\": 1,").containsMatchIn(header),
            header,
        )
        assertTrue("not a measurement" in header && "positive = more clearance" in header)
        assertTrue(Regex("\"name\": \"fit\",\\s*\"value\": 0.5,").containsMatchIn(header))
        assertFalse("fitProfile" in bundle(null).text("export.json"))
    }

    @Test fun wallAndLipLeftOutOfAProfileAreTheCaseDefaults() {
        val header = bundle(FitProfile("p", "m", fitMm = 0.1)).text("export.json")
        assertTrue(Regex("\"fitMm\": 0.1,\\s*\"wallMm\": 1.6,\\s*\"lipMm\": 0.8,").containsMatchIn(header), header)
    }

    @Test fun thePrinterAndMaterialTextNeverReachAScriptOrMesh() {
        val b = bundle(FitProfile("zz-printer", "zz-material", fitMm = 0.2))
        for (f in b.files.filter { it.path != "export.json" }) assertFalse("zz-" in f.bytes.decodeToString(), f.path)
    }

    @Test fun aNegativeClearanceIsAnInterferenceAndIsWrittenAsOne() {
        val b = bundle(FitProfile("p", "m", fitMm = -0.2))
        assertTrue("fit = -0.2  # ASSUMED" in b.text("${stem}_phone_case_build123d.py"))
        assertTrue(CaseMesh.build(80.12, 50.02, 25.4, profile = FitProfile("p", "m", -0.2)).validate().valid)
        assertEquals(emptyList(), b.omissions)
    }

    @Test fun unusableProfilesAreRefused() {
        val good = FitProfile("p", "m", 0.2)
        val bad = listOf(
            good.copy(printer = " "), good.copy(material = ""), good.copy(printer = "a\nb"), good.copy(material = "x".repeat(81)),
            good.copy(fitMm = -0.51), good.copy(fitMm = 2.01), good.copy(fitMm = Double.NaN),
            good.copy(wallMm = 0.89), good.copy(wallMm = 10.1), good.copy(lipMm = 0.0), good.copy(lipMm = 0.59), good.copy(lipMm = 5.1), good.copy(lipMm = -1.0),
        )
        for (profile in bad) {
            assertFailsWith<ExportRefused>(profile.toString()) { bundle(profile) }
            assertFailsWith<ExportRefused>(profile.toString()) { Scripts.phoneCaseBuild123d(block, profile = profile) }
            assertFailsWith<ExportRefused>(profile.toString()) { CaseMesh.build(80.0, 50.0, 8.0, profile = profile) }
        }
        assertEquals(emptyList(), bundle(good.copy(lipMm = 0.6)).omissions)
    }

    @Test fun aProfileIsSaidToBeUnappliedWhenThereIsNoPhoneCase() {
        val cylinder = GoldenProjects.cylinder()
        val b = ExportSuite.generate(hardwareModel(cylinder), fitContext, fromHardware(cylinder), options = ExportOptions(fitProfile = PROFILE))
        assertTrue("fit profile was not applied" in b.omissions.single(), b.omissions.toString())
        assertFalse("fitProfile" in b.text("export.json"))
    }

    @Test fun aProfileIsSaidToBeUnappliedWhenNoCaseFileIsWritten() {
        val b = ExportSuite.generate(
            block, fitContext, fromHardware(golden), options = ExportOptions(scripts = false, meshes = false, fitProfile = PROFILE),
        )
        assertTrue(b.files.none { "_phone_case" in it.path }, b.files.map { it.path }.toString())
        assertTrue("fit profile was not applied" in b.omissions.single(), b.omissions.toString())
        val header = b.text("export.json")
        assertFalse("fitProfile" in header, header)
        assertTrue("\"assumed\": []" in header, header)
    }

    @Test fun profilesWhoseTextsRunTogetherGetDifferentExportIds() {
        val one = bundle(FitProfile("A, material=B", "C", fitMm = 0.2))
        val other = bundle(FitProfile("A", "B, material=C", fitMm = 0.2))
        assertTrue(one.exportId != other.exportId, one.exportId)
    }

    @Test fun aSideNotchReachesPastTheLipAtAnyClearanceAndLip() {
        for ((fit, lip) in listOf(-0.5 to 0.8, 0.3 to 3.0, -0.5 to 5.0)) {
            val profile = FitProfile("p", "m", fitMm = fit, lipMm = lip)
            val mesh = CaseMesh.build(80.12, 50.02, 25.4, FIVE_WAYS, profile = profile)
            val outL = 80.12 + 2 * fit + 2 * 1.6
            val cy = (50.02 + 2 * fit + 2 * 1.6) / 2
            val rim = 1.6 + 25.4 + 2 * fit + 0.6
            // The two button notches: at low x around y = cy + 6, at high x around y = cy.
            assertFalse(inside(mesh, 1.6 + lip - 0.05, cy + 6.0, rim), "a bridge at low x, fit $fit lip $lip")
            assertFalse(inside(mesh, outL - 1.6 - lip + 0.05, cy, rim), "a bridge at high x, fit $fit lip $lip")
        }
    }

    @Test fun theExportIdDependsOnTheProfile() {
        assertTrue(bundle(PROFILE).exportId != bundle(PROFILE.copy(fitMm = 0.4)).exportId)
    }
}
