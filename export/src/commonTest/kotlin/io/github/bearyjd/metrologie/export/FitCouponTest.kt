package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val couponContext: ExportContext = ExportContext("foss", null, "test", createdWall = "2026-12-14T00:00:00Z")

/** Written by hand: one end of the case, clipped at s_k from the end and w_k wide, plus k holes. */
private fun piece(k: Int, fit: String, holes: List<Pair<String, String>>): String = buildString {
    val s = "s_$k"
    val w = "w_$k"
    val x = "x_$k"
    fun outline(shape: String) = "        with Locations(($x + $s, $w / 2)):\n            RectangleRounded($shape)\n"
    fun clip(length: String) =
        "        with Locations(($x, 0)):\n            Rectangle($length, $w, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)\n"
    append("    # piece $k: $k hole(s), fit $fit mm\n")
    append("    with BuildSketch():\n")
    append(outline("2 * $s, $w, corner + fit_$k + wall"))
    append(clip(s))
    append("    extrude(amount=wall + H + 2 * fit_$k + lip_t)\n")
    append("    with BuildSketch(Plane.XY.offset(wall)):\n")
    append(outline("2 * $s - 2 * wall, $w - 2 * wall, max(0.01, corner + fit_$k)"))
    append(clip("$s + 1"))
    append("    extrude(amount=H + 2 * fit_$k, mode=Mode.SUBTRACT)\n")
    append("    with BuildSketch(Plane.XY.offset(wall - 0.01)):\n")
    append(outline("2 * $s - 2 * wall - 2 * lip, $w - 2 * wall - 2 * lip, max(0.01, corner + fit_$k - lip)"))
    append(clip("$s + 1"))
    append("    extrude(amount=wall + H + 2 * fit_$k + lip_t + 1, mode=Mode.SUBTRACT)\n")
    for ((dx, dy) in holes) {
        append("    with Locations(($x + $s - $dx, $w / 2 + $dy, -1)):\n")
        append("        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
    }
}

/** Ray along +z from the point; odd number of crossings means inside. */
internal fun inside(mesh: io.github.bearyjd.metrologie.geometry.Mesh, x: Double, y: Double, z: Double): Boolean {
    val px = x + 1.234567e-6
    val py = y + 2.345678e-6
    var hits = 0
    for (t in 0 until mesh.triangleCount) {
        val (i, j, k) = mesh.triangle(t)
        val a = mesh.vertex(i)
        val b = mesh.vertex(j)
        val c = mesh.vertex(k)
        val ux = b.x - a.x; val uy = b.y - a.y; val vx = c.x - a.x; val vy = c.y - a.y
        val area = ux * vy - uy * vx
        if (abs(area) < 1e-12) continue
        val s = ((px - a.x) * vy - (py - a.y) * vx) / area
        val r = (ux * (py - a.y) - uy * (px - a.x)) / area
        if (s >= 0 && r >= 0 && s + r <= 1 && a.z + s * (b.z - a.z) + r * (c.z - a.z) > z) hits++
    }
    return hits % 2 == 1
}

class FitCouponTest {
    private val golden = GoldenProjects.block()
    private val block: ExportModel = hardwareModel(golden)
    private val stem = block.stem

    private fun bundle(clearances: List<Double>?, model: ExportModel = block, options: ExportOptions = ExportOptions()) =
        ExportSuite.generate(model, couponContext, fromHardware(golden), options = options.copy(fitCouponMm = clearances))

    private fun ExportBundle.text(path: String) = file(path).bytes.decodeToString()
    private fun ExportBundle.coupon() = files.filter { "_fit_coupon" in it.path }.map { it.path }.sorted()

    private fun sized(l: Double, w: Double, h: Double): ExportModel {
        val ir = golden.state.modelIRs.single()
        val sizes = mapOf("L" to l, "W" to w, "H" to h)
        return ExportModel.from(
            ir.copy(parameters = ir.parameters.map { p -> p.copy(posterior = p.posterior.copy(mean = sizes.getValue(p.name))) }),
            golden.state.templateInstances.firstOrNull(), golden.state.measurements,
        )
    }

    @Test fun aCouponIsWrittenOnlyWhenAskedFor() {
        assertEquals(emptyList(), bundle(null).coupon())
        assertFalse("fitCoupon" in bundle(null).text("export.json"))
        assertEquals(listOf("${stem}_fit_coupon.stl", "${stem}_fit_coupon_build123d.py"), bundle(listOf(0.1, 0.3)).coupon())
    }

    @Test fun theBundleNamesTheCouponFileToPrint() {
        val b = bundle(listOf(0.1, 0.3))
        assertEquals("${stem}_fit_coupon.stl", b.coupon?.printFile)
        assertTrue("\"printFile\": \"${stem}_fit_coupon.stl\"" in b.text("export.json"), b.text("export.json"))
        val scriptOnly = bundle(listOf(0.1, 0.3), options = ExportOptions(meshes = false))
        assertNull(scriptOnly.coupon?.printFile)
        assertFalse("printFile" in scriptOnly.text("export.json"))
        assertNull(bundle(null).coupon)
    }

    @Test fun goldenCouponScript() {
        val s = bundle(listOf(0.1, 0.3)).text("${stem}_fit_coupon_build123d.py")
        for (line in listOf("W = 50.02", "H = 25.4", "wall = 1.6", "lip = 0.8", "lip_t = 1.2", "corner = 8", "straight = 12", "gap = 5", "hole = 2", "fit_1 = 0.1", "fit_2 = 0.3"))
            assertTrue(Regex("(?m)^${Regex.escape(line)}  # ").containsMatchIn(s), "$line missing in:\n$s")
        val expected = "s_1 = corner + fit_1 + wall + straight\nw_1 = W + 2 * fit_1 + 2 * wall\nx_1 = 0\n" +
            "s_2 = corner + fit_2 + wall + straight\nw_2 = W + 2 * fit_2 + 2 * wall\nx_2 = x_1 + s_1 + gap\n\nwith BuildPart() as part:\n" +
            piece(1, "0.1", listOf("2" to "0")) + piece(2, "0.3", listOf("2" to "0", "5.5" to "0")) + "result = part.part\n"
        assertEquals(expected, s.substring(s.indexOf("s_1 = ")))
        assertFalse(Regex("(?m)^L = ").containsMatchIn(s), "an end section does not need the length")
    }

    @Test fun sixPiecesFillTwoRowsOfHoles() {
        val s = bundle(listOf(0.0, 0.1, 0.2, 0.3, 0.4, 0.5)).text("${stem}_fit_coupon_build123d.py")
        val six = s.substring(s.indexOf("# piece 6"))
        for ((dx, dy) in listOf("2" to "0", "5.5" to "0", "9" to "0", "2" to "3.5", "5.5" to "3.5", "9" to "3.5"))
            assertTrue("x_6 + s_6 - $dx, w_6 / 2 + $dy, -1" in six, "$dx $dy")
    }

    @Test fun theMeshHasOnePiecePerClearanceEachWithItsSizeAndHoleCount() {
        val fits = listOf(0.1, 0.3, 0.5)
        val mesh = FitCoupon.mesh(50.02, 25.4, fits, cornerRadiusMm = 8.0, profile = null)
        assertTrue(mesh.validate().valid, mesh.validate().problems.toString())
        var x = 0.0
        fits.forEachIndexed { index, fit ->
            val k = index + 1
            val s = 8.0 + fit + 1.6 + 12.0
            val w = 50.02 + 2 * fit + 2 * 1.6
            val lipUnder = 1.6 + 25.4 + 2 * fit
            assertTrue(inside(mesh, x + s - 0.1, w / 4, 0.8), "piece $k floor")
            assertFalse(inside(mesh, x + s + 0.1, w / 4, 0.8), "piece $k ends at its own size")
            // The two side walls face each other the phone's width plus twice the clearance apart; the end wall closes them.
            for ((face, outward) in listOf(1.6 to -1.0, w - 1.6 to 1.0)) {
                assertTrue(inside(mesh, x + s - 3.0, face + outward * 0.05, 10.0), "piece $k side wall at $face")
                assertFalse(inside(mesh, x + s - 3.0, face - outward * 0.05, 10.0), "piece $k pocket at $face")
            }
            assertTrue(inside(mesh, x + 1.55, w / 4, 10.0), "piece $k end wall")
            assertFalse(inside(mesh, x + 1.65, w / 4, 10.0), "piece $k pocket at the end wall")
            assertFalse(inside(mesh, x + s - 3.0, 2.0, lipUnder - 0.1), "piece $k under the lip")
            assertTrue(inside(mesh, x + s - 3.0, 2.0, lipUnder + 0.1), "piece $k lip")
            for (hole in 0 until 6) {
                val hx = x + s - 2.0 - 3.5 * (hole % 3)
                val hy = w / 2 + 3.5 * (hole / 3)
                assertEquals(hole >= k, inside(mesh, hx, hy, 0.8), "piece $k hole ${hole + 1}")
            }
            x += s + 5.0
        }
    }

    @Test fun theCouponTakesWallAndLipFromTheProfileAndItsCornerFromTheSketch() {
        val profile = FitProfile("p", "m", fitMm = 0.9, wallMm = 2.0, lipMm = 0.6)
        val s = bundle(listOf(0.1, 0.3), options = ExportOptions(fitProfile = profile, caseSketch = CaseSketch(9.5, emptyList())))
            .text("${stem}_fit_coupon_build123d.py")
        for (line in listOf("wall = 2 ", "lip = 0.6 ", "corner = 9.5 ")) assertTrue("\n$line" in s, "$line in $s")
        assertTrue("ESTIMATED from a photo" in s)
        assertTrue("fit_1 = 0.1 " in s && "0.9" !in s.substring(s.indexOf("fit_1")), "the coupon varies fit itself")
    }

    @Test fun exportJsonSaysWhichPieceIsWhichAndThatNothingIsRecommended() {
        val header = bundle(listOf(0.1, 0.3)).text("export.json")
        assertTrue(
            Regex("\"fitCoupon\": \\{\\s*\"straightMm\": 12,\\s*\"gapMm\": 5,\\s*\"holeDiameterMm\": 2,\\s*\"pieces\": \\[\\s*" +
                "\\{\\s*\"holes\": 1,\\s*\"fitMm\": 0.1\\s*},\\s*\\{\\s*\"holes\": 2,\\s*\"fitMm\": 0.3").containsMatchIn(header),
            header,
        )
        assertTrue("choices, not recommendations" in header)
        for (path in listOf("${stem}_fit_coupon.stl", "${stem}_fit_coupon_build123d.py")) assertTrue("\"path\": \"$path\"" in header)
    }

    @Test fun theCouponStlHeaderCarriesTheLabels() {
        for (model in listOf(modelOf(golden), block)) {
            val head = bundle(listOf(0.1, 0.3), model).file("${stem}_fit_coupon.stl").bytes.copyOf(80).decodeToString()
            assertTrue("PLACEHOLDER" in head && "ASSUMED" in head && "coupon" in head, head)
            assertEquals(model.synthetic, "SYNTHETIC" in head, head)
        }
    }

    @Test fun unusableClearanceListsAreRefused() {
        val bad = listOf(
            emptyList(), listOf(0.2), List(7) { 0.1 * it }, listOf(0.3, 0.1), listOf(0.2, 0.2), listOf(0.2, 0.205),
            listOf(-0.6, 0.1), listOf(0.1, 2.5), listOf(0.1, Double.NaN),
        )
        for (list in bad) assertFailsWith<ExportRefused>(list.toString()) { bundle(list) }
    }

    @Test fun aPhoneTooSmallForAnEndSectionGetsNoCouponAndSaysWhy() {
        // The section is corner 8 + straight 12 long, at most half the phone; its width holds two corners and 1 mm between them.
        assertEquals(2, bundle(listOf(0.1, 0.3), sized(40.0, 17.0, 8.0)).coupon().size)
        for (model in listOf(sized(39.9, 30.0, 8.0), sized(80.0, 16.9, 8.0))) {
            val b = bundle(listOf(0.1, 0.3), model)
            assertEquals(emptyList(), b.coupon())
            val reason = b.omissions.single()
            assertTrue("no fit coupon" in reason, reason)
            assertTrue("\"omitted\": \"$reason\"" in b.text("export.json"))
        }
    }

    @Test fun theCouponSaysThatItTriesTheWidthOnly() {
        val b = bundle(listOf(0.1, 0.3))
        for (path in listOf("export.json", "${stem}_fit_coupon_build123d.py")) assertTrue("not the length" in b.text(path), path)
    }

    @Test fun aProfileThatOnlyTheCouponUsedIsStillRecorded() {
        // The case mesh pinches and is left out, and no script is written: the coupon mesh alone applies the profile.
        val pinch = CaseSketch(8.0, listOf(CaseCutout(CutoutRole.CAMERA, -15.0, -10.0, -5.0, 0.0), CaseCutout(CutoutRole.CAMERA, -3.0, 2.0, 8.0, 10.0)))
        val options = ExportOptions(scripts = false, caseSketch = pinch, fitProfile = FitProfile("p", "m", fitMm = 0.3))
        val b = bundle(listOf(0.1, 0.3), sized(60.0, 40.0, 8.0), options)
        assertEquals(1, b.coupon().size)
        assertTrue(b.files.none { "_phone_case" in it.path }, b.files.map { it.path }.toString())
        assertTrue("\"fitProfile\"" in b.text("export.json"))
        assertTrue(b.omissions.none { "not applied" in it }, b.omissions.toString())
    }

    @Test fun noPhoneCaseMeansNoCoupon() {
        val cylinder = GoldenProjects.cylinder()
        val b = ExportSuite.generate(hardwareModel(cylinder), couponContext, options = ExportOptions(fitCouponMm = listOf(0.1, 0.3)))
        assertEquals(emptyList(), b.coupon())
        assertTrue("no fit coupon" in b.omissions.single())
    }

    @Test fun aMeshThatAtelierCouldNotReadIsSaidToBeTooLarge() {
        val mesh = FitCoupon.mesh(50.02, 8.0, listOf(0.1, 0.3))
        assertEquals(null, ExportSuite.meshBudgetProblem(mesh, "fit coupon"))
        val reason = ExportSuite.meshBudgetProblem(mesh, "fit coupon", maxTriangles = mesh.triangleCount - 1)!!
        assertTrue("fit coupon mesh has ${mesh.triangleCount} triangles" in reason && "left out" in reason, reason)
        assertEquals(null, ExportSuite.meshBudgetProblem(mesh, "fit coupon", maxTriangles = mesh.triangleCount))
        assertEquals(2_000_000, ExportSuite.MAX_MESH_TRIANGLES)
    }

    @Test fun aPocketTooShallowToMeshGetsNeitherCaseNorCoupon() {
        for (fit in listOf(0.0, 0.3)) {
            val b = bundle(listOf(fit, fit + 0.01), sized(80.12, 50.02, 0.03), ExportOptions(fitProfile = FitProfile("p", "m", fit)))
            assertTrue(b.files.none { "_phone_case" in it.path || "_fit_coupon" in it.path }, b.files.map { it.path }.toString())
            assertTrue(b.omissions.any { "no usable pocket" in it }, b.omissions.toString())
        }
    }

    @Test fun aCouponWithNoFileIsSaidToBeOmitted() {
        val b = bundle(listOf(0.1, 0.3), options = ExportOptions(scripts = false, meshes = false))
        assertEquals(emptyList(), b.coupon())
        val reason = b.omissions.single()
        assertTrue("no fit coupon" in reason, reason)
        val header = b.text("export.json")
        assertTrue("\"omitted\": \"$reason\"" in header && "\"pieces\"" !in header, header)
    }

    @Test fun scriptsAndMeshesSelectTheCouponFilesToo() {
        assertEquals(listOf("${stem}_fit_coupon.stl"), bundle(listOf(0.1, 0.3), options = ExportOptions(scripts = false)).coupon())
        assertEquals(listOf("${stem}_fit_coupon_build123d.py"), bundle(listOf(0.1, 0.3), options = ExportOptions(meshes = false)).coupon())
    }
}
