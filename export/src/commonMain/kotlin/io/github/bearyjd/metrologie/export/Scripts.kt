package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile

/**
 * Parametric source generators: OpenSCAD, CadQuery, build123d and a FreeCAD macro. Pure functions of an
 * [ExportModel]; output is deterministic text with LF line endings. Parameter names equal the template's.
 * A [PartGeometry.PlateGrid], a [PartGeometry.BoredCylinder], a [PartGeometry.SlotPlate], a [PartGeometry.SteppedShaft]
 * and a [PartGeometry.LBracket] have a build123d script only; the other writers refuse them.
 *
 * VERIFICATION STATUS: CI runs the OpenSCAD and CadQuery scripts of the banc fixture bundles (`atelier.scripts`) and
 * the build123d scripts (`atelier build`), and checks geometry consistency with the parameters. No fixture has a phone
 * case with cut-outs, so CI runs no OpenSCAD text of one. The FreeCAD macro has never been run; it is checked by golden
 * comparison and review only (Experiment 12).
 */
public object Scripts {
    private fun layoutNote(m: ExportModel): List<String> {
        if (m.templateId != PartGeometry.PLATE) return emptyList()
        val names = m.params.map { it.name }.toSet()
        val noEy = "ey = ex is an ASSUMED layout convention (template has no y-edge parameter): rows at y = ey and y = W - ey."
        return when {
            "ey" !in names && "py" !in names -> listOf(noEy)
            "ey" !in names -> listOf("ey = ex is an ASSUMED layout convention (the model has no y-edge parameter).")
            "py" !in names -> listOf("The second hole row at y = W - ey is an ASSUMED symmetric layout (the model has no y pitch).")
            else -> emptyList()
        }
    }

    /** `ey = ex` only for a model without a measured ey. */
    private fun assumedEy(part: PartGeometry.Plate, c: String, stmt: (String, String) -> String): String =
        if (part.eyMeasured == null) "\n" + assumedLine(c, stmt) else ""

    private fun secondRow(part: PartGeometry.Plate): String = if (part.py != null) "ey + py" else "W - ey"

    private fun banner(m: ExportModel, c: String): String =
        (m.bannerLines() + layoutNote(m) + "Level: parametric script (editable source). Not verified in the target tool.")
            .joinToString("\n") { "$c ${Fmt.oneLine(it)}" }

    /** `name = value;  // CLASS, sigma s mm, instrument ..., evidence ..., uncertainty ...` for each parameter. */
    private fun paramBlock(m: ExportModel, c: String, stmt: (String, String) -> String): String =
        m.params.joinToString("\n") { p -> stmt(p.name, Fmt.num(p.valueMm)) + "  $c " + Fmt.oneLine(p.provenanceText()) }

    private fun assumedLine(c: String, stmt: (String, String) -> String): String =
        stmt("ey", "ex") + "  $c ASSUMED (layout convention): y edge margin equals ex"

    private fun noWriter(tool: String, part: PartGeometry): Nothing =
        throw ExportRefused(listOf("there is no $tool writer for ${part.templateId}"))

    /** One cylinder per hole, placed by the grid parameters where the model has them and by the hole's own where not. */
    private fun gridHoles(part: PartGeometry.PlateGrid): String = buildString {
        fun along(edge: String, pitch: String, k: Int) = when (k) {
            0 -> edge
            1 -> "$edge + $pitch"
            else -> "$edge + $k * $pitch"
        }
        for (j in 0 until part.ny) for (i in 0 until part.nx) {
            val x = if (part.ex != null) along("ex", "sx", i) else "x_${i}_$j"
            val y = if (part.ey != null) along("ey", "sy", j) else "y_${i}_$j"
            val d = if (part.d != null) "d" else "d_${i}_$j"
            append("    with Locations(($x, $y, -1)):\n")
            append("        Cylinder($d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
        }
    }

    /** One cylinder per step, each standing on the sum of the lengths before it. */
    private fun shaftSteps(part: PartGeometry.SteppedShaft): String = buildString {
        for (k in 1..part.diameters.size) {
            val cylinder = "Cylinder(D_$k / 2, l_$k, align=(Align.CENTER, Align.CENTER, Align.MIN))\n"
            if (k == 1) {
                append("    ").append(cylinder)
            } else {
                append("    with Locations((0, 0, ${(1 until k).joinToString(" + ") { "l_$it" }})):\n")
                append("        ").append(cylinder)
            }
        }
    }

    // ------------------------------------------------------------------ OpenSCAD

    public fun openScad(m: ExportModel): String {
        val part = PartGeometry.from(m)
        val st = { n: String, v: String -> "$n = $v;" }
        val sb = StringBuilder()
        sb.append(banner(m, "//")).append("\n\n")
        sb.append("// ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "//", st)).append("\n")
        when (part) {
            is PartGeometry.Plate -> {
                sb.append(assumedEy(part, "//", st).removePrefix("\n")).append(if (part.eyMeasured == null) "\n\n" else "\n")
                sb.append("\$fn = ${PartGeometry.scriptSegments(part.d / 2)};  // matches the on-device mesh chord tolerance of 0.005 mm\n\n")
                sb.append("difference() {\n")
                sb.append("    cube([L, W, T]);\n")
                val y1 = secondRow(part)
                sb.append("    for (p = [[ex, ey], [ex + px, ey], [ex, $y1], [ex + px, $y1]])\n")
                sb.append("        translate([p[0], p[1], -1]) cylinder(d = d, h = T + 2);\n")
                sb.append("}\n")
            }
            is PartGeometry.PlateGrid, is PartGeometry.BoredCylinder, is PartGeometry.SlotPlate, is PartGeometry.SteppedShaft, is PartGeometry.LBracket -> noWriter("OpenSCAD", part)
            is PartGeometry.Block -> sb.append("\ncube([L, W, H]);\n")
            is PartGeometry.Cylinder -> {
                sb.append("\n\$fn = ${PartGeometry.scriptSegments(part.d / 2)};  // matches the on-device mesh chord tolerance of 0.005 mm\n")
                sb.append("cylinder(d = D, h = L);\n")
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ Phone case (OpenSCAD)

    /**
     * A printable phone case from a block-shaped model: L = phone length, W = phone width, H = phone thickness
     * (caliper readings). The design constants of [CaseDesign] are ASSUMED; the phone's own corner radius, camera bump,
     * buttons and ports are not measured, so without a [sketch] there are no cut-outs. Null for non-block models and for a
     * block too narrow for a usable screen opening.
     */
    public fun phoneCaseOpenScad(m: ExportModel, sketch: CaseSketch? = null, profile: FitProfile? = null): String? {
        val block = caseBlock(m, sketch, profile) ?: return null
        val sb = StringBuilder()
        sb.append(banner(m, "//")).append("\n\n")
        caseNotes(sketch, profile).forEach { sb.append("// ").append(it).append('\n') }
        sb.append('\n')
        sb.append("// ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "//") { n, v -> "$n = $v;" }).append("\n\n")
        sb.append("// ---- design constants: ASSUMED, not measured; edit freely ----\n")
        for (c in CaseDesign.assumed(sketch, profile)) {
            if (c.name == "cut_margin" && sketch!!.cornerRadiusFitted) sb.append(sketchedCorner(sketch, ";", "    //"))
            val statement = "${c.name} = ${CaseDesign.literal(c)};"
            sb.append(statement.padEnd(maxOf(15, statement.length + 2))).append("// ASSUMED: ").append(c.meaning).append('\n')
        }
        sb.append('\n')
        sb.append("\$fn = 64;\n\n")
        sb.append("module rrect(x, y, h, r) {\n")
        sb.append("    rr = max(0.01, min(r, min(x, y) / 2 - 0.01));\n")
        sb.append("    hull() for (i = [0, 1], j = [0, 1])\n")
        sb.append("        translate([rr + i * (x - 2 * rr), rr + j * (y - 2 * rr), 0]) cylinder(r = rr, h = h);\n")
        sb.append("}\n\n")
        sb.append("cav_l = L + 2 * fit;\n")
        sb.append("cav_w = W + 2 * fit;\n")
        sb.append("total_h = wall + H + 2 * fit + lip_t;\n\n")
        sb.append("difference() {\n")
        sb.append("    rrect(cav_l + 2 * wall, cav_w + 2 * wall, total_h, corner + fit + wall);\n")
        sb.append("    // pocket for the phone\n")
        sb.append("    translate([wall, wall, wall]) rrect(cav_l, cav_w, H + 2 * fit, corner + fit);\n")
        sb.append("    // screen opening, smaller than the pocket by the lip\n")
        sb.append("    translate([wall + lip, wall + lip, wall - 0.01])\n")
        sb.append("        rrect(cav_l - 2 * lip, cav_w - 2 * lip, total_h + 1, max(0.01, corner + fit - lip));\n")
        if (sketch != null && sketch.cutouts.isNotEmpty()) {
            sb.append("    // cut-outs from the photo sketch (ESTIMATED); picture x and y are mirrored through the centre (see above)\n")
            sb.append("    cx = (cav_l + 2 * wall) / 2; cy = (cav_w + 2 * wall) / 2;\n")
            for (c in cutBoxes(sketch, block)) sb.append("    // ${c.role}\n    translate([${c.at}]) cube([${c.size}]);\n")
        }
        sb.append("}\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ Phone case (build123d)

    /**
     * The same case as [phoneCaseOpenScad] for build123d: rounded rectangles extruded and subtracted, then one box per cut-out
     * with the same placement expressions. tools/atelier accepts exactly this text and nothing else.
     */
    public fun phoneCaseBuild123d(m: ExportModel, sketch: CaseSketch? = null, profile: FitProfile? = null): String? {
        val block = caseBlock(m, sketch, profile) ?: return null
        val sb = StringBuilder()
        sb.append(banner(m, "#")).append("\n\n")
        caseNotes(sketch, profile).forEach { sb.append("# ").append(it).append('\n') }
        sb.append("\nfrom build123d import *\n\n")
        sb.append("# ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "#") { n, v -> "$n = $v" }).append("\n\n")
        sb.append("# ---- design constants: ASSUMED, not measured; edit freely ----\n")
        for (c in CaseDesign.assumed(sketch, profile)) {
            if (c.name == "cut_margin" && sketch!!.cornerRadiusFitted) sb.append(sketchedCorner(sketch, "", "  #"))
            sb.append("${c.name} = ${CaseDesign.literal(c)}  # ASSUMED: ${c.meaning}\n")
        }
        sb.append(
            """
            cav_l = L + 2 * fit
            cav_w = W + 2 * fit
            out_l = cav_l + 2 * wall
            out_w = cav_w + 2 * wall
            total_h = wall + H + 2 * fit + lip_t
            cx = out_l / 2
            cy = out_w / 2
            open_l = cav_l - 2 * lip
            open_w = cav_w - 2 * lip
            # corner radii, limited to what each rectangle can take
            outer_r = max(0.01, min(corner + fit + wall, min(out_l, out_w) / 2 - 0.01))
            pocket_r = max(0.01, min(corner + fit, min(cav_l, cav_w) / 2 - 0.01))
            open_r = max(0.01, min(max(0.01, corner + fit - lip), min(open_l, open_w) / 2 - 0.01))

            with BuildPart() as part:
                with BuildSketch():
                    with Locations((cx, cy)):
                        RectangleRounded(out_l, out_w, outer_r)
                extrude(amount=total_h)
                # pocket for the phone
                with BuildSketch(Plane.XY.offset(wall)):
                    with Locations((cx, cy)):
                        RectangleRounded(cav_l, cav_w, pocket_r)
                extrude(amount=H + 2 * fit, mode=Mode.SUBTRACT)
                # screen opening, smaller than the pocket by the lip
                with BuildSketch(Plane.XY.offset(wall - 0.01)):
                    with Locations((cx, cy)):
                        RectangleRounded(open_l, open_w, open_r)
                extrude(amount=total_h + 1, mode=Mode.SUBTRACT)

            """.trimIndent().let { "\n" + it },
        )
        if (sketch != null) for (c in cutBoxes(sketch, block)) {
            sb.append("    # ${c.role}\n")
            sb.append("    with Locations((${c.at})):\n")
            sb.append("        Box(${c.size}, align=(Align.MIN, Align.MIN, Align.MIN), mode=Mode.SUBTRACT)\n")
        }
        sb.append("result = part.part\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ Fit coupon (build123d)

    /**
     * One end of the case once per clearance of [clearancesMm], as one script; piece k has k holes in its floor.
     * The phone's width and thickness come from the model: an end section does not depend on the length. Null when there is no
     * such coupon (see [FitCoupon.unbuildable]). tools/atelier accepts exactly this text and nothing else.
     */
    public fun fitCouponBuild123d(m: ExportModel, clearancesMm: List<Double>, sketch: CaseSketch? = null, profile: FitProfile? = null): String? {
        FitCoupon.requireUsable(clearancesMm)
        val block = caseBlock(m, sketch, profile) ?: return null
        val corner = sketch?.cornerRadiusMm ?: CaseDesign.DEFAULT_CORNER
        if (FitCoupon.unbuildable(block.l, block.w, block.h, CaseDesign.sizes(profile), corner, clearancesMm) != null) return null
        val sb = StringBuilder()
        sb.append(banner(m, "#")).append("\n\n")
        sb.append("# FIT COUPON: one end of the phone case per clearance, to try on an end of the phone. Piece k has k holes.\n")
        sb.append("# It tries the width, not the length, and has no cut-outs.\n")
        sb.append("# The clearances are choices to compare, not recommendations. Nothing here has been printed.\n")
        sb.append("# A poor fit can also come from the corner radius, which was not measured.\n")
        sb.append("\nfrom build123d import *\n\n")
        sb.append("# ---- parameters (millimetres) ----\n")
        val parameters = paramBlock(m, "#") { n, v -> "$n = $v" }.lines()
        sb.append(parameters.filter { it.startsWith("W = ") || it.startsWith("H = ") }.joinToString("\n")).append("\n\n")
        sb.append("# ---- design constants: ASSUMED, not measured; edit freely ----\n")
        for (c in CaseDesign.assumed(sketch, profile)) when (c.name) {
            "fit" -> Unit // the coupon varies it
            "cut_margin" -> if (sketch!!.cornerRadiusFitted) sb.append(sketchedCorner(sketch, "", "  #"))
            else -> sb.append("${c.name} = ${CaseDesign.literal(c)}  # ASSUMED: ${c.meaning}\n")
        }
        for (c in FitCoupon.constants) sb.append("${c.name} = ${Fmt.num(c.value)}  # ASSUMED: ${c.meaning}\n")
        sb.append("\n# ---- clearances to compare: gap per side, positive = more clearance ----\n")
        clearancesMm.forEachIndexed { i, fit -> sb.append("fit_${i + 1} = ${Fmt.num(fit)}  # piece ${i + 1}\n") }
        sb.append('\n')
        for (k in 1..clearancesMm.size) {
            sb.append("s_$k = corner + fit_$k + wall + straight\n")
            sb.append("w_$k = W + 2 * fit_$k + 2 * wall\n")
            sb.append(if (k == 1) "x_1 = 0\n" else "x_$k = x_${k - 1} + s_${k - 1} + gap\n")
        }
        sb.append("\nwith BuildPart() as part:\n")
        clearancesMm.forEachIndexed { i, fit -> sb.append(couponPiece(i + 1, Fmt.num(fit))) }
        sb.append("result = part.part\n")
        return sb.toString()
    }

    /** The statements of piece [k]; the subtracted shapes are clipped to the piece so that they leave its neighbours alone. */
    private fun couponPiece(k: Int, fit: String): String = buildString {
        fun sketch(shape: String, length: String, plane: String = "") {
            append("    with BuildSketch($plane):\n")
            append("        with Locations((x_$k + s_$k, w_$k / 2)):\n")
            append("            RectangleRounded($shape)\n")
            append("        with Locations((x_$k, 0)):\n")
            append("            Rectangle($length, w_$k, align=(Align.MIN, Align.MIN), mode=Mode.INTERSECT)\n")
        }
        val height = "wall + H + 2 * fit_$k + lip_t"
        append("    # piece $k: $k hole(s), fit $fit mm\n")
        sketch("2 * s_$k, w_$k, corner + fit_$k + wall", "s_$k")
        append("    extrude(amount=$height)\n")
        val length = "2 * s_$k - 2 * wall"
        val cavity = "w_$k - 2 * wall"
        sketch("$length, $cavity, max(0.01, corner + fit_$k)", "s_$k + 1", "Plane.XY.offset(wall)")
        append("    extrude(amount=H + 2 * fit_$k, mode=Mode.SUBTRACT)\n")
        sketch("$length - 2 * lip, $cavity - 2 * lip, max(0.01, corner + fit_$k - lip)", "s_$k + 1", "Plane.XY.offset(wall - 0.01)")
        append("    extrude(amount=$height + 1, mode=Mode.SUBTRACT)\n")
        for (hole in 0 until k) {
            val (dx, dy) = FitCoupon.holeInset(hole)
            append("    with Locations((x_$k + s_$k - ${Fmt.num(dx)}, w_$k / 2 + ${Fmt.num(dy)}, -1)):\n")
            append("        Cylinder(hole / 2, wall + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
        }
    }

    private fun caseBlock(m: ExportModel, sketch: CaseSketch?, profile: FitProfile?): PartGeometry.Block? {
        val sizes = CaseDesign.sizes(profile)
        val block = PartGeometry.from(m) as? PartGeometry.Block ?: return null
        if (CaseDesign.unbuildable(block.l, block.w, block.h, sizes) != null) return null
        if (sketch != null) sketch.problems(block.l, block.w).takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        return block
    }

    private fun caseNotes(sketch: CaseSketch?, profile: FitProfile?): List<String> = buildList {
        add("PHONE CASE: L = phone length, W = phone width, H = phone thickness (sources are named at each parameter).")
        if (sketch != null && sketch.cornerRadiusFitted) add("Corner radius and cut-outs below were sketched on a photo and scaled by the caliper L and W: ESTIMATED, not measured.")
        if (sketch != null && !sketch.cornerRadiusFitted) add("Cut-outs below were sketched on a photo and scaled by the caliper L and W: ESTIMATED, not measured. No corner radius was found in the photo: corner is a default, ASSUMED.")
        if (sketch?.cutouts.isNullOrEmpty()) add("This case has ${CaseDesign.NO_OPENINGS}: cut-outs are NOT included (they were not measured).")
        if (profile != null) add("fit, wall and lip are those of a fit profile (export.json): a choice, not a measurement.")
        add("Fit is untested until a print has been tried on the phone; adjust fit and print again.")
    }

    private fun sketchedCorner(sketch: CaseSketch, end: String, comment: String): String =
        "corner = ${Fmt.num(sketch.cornerRadiusMm)}$end$comment ESTIMATED from a photo (not measured)\n"

    /** A box removed from the case: its low corner and its size, as expressions both scripts understand. */
    private class CutBox(val role: CutoutRole, val at: String, val size: String)

    private fun cutBoxes(sk: CaseSketch, b: PartGeometry.Block): List<CutBox> = sk.cutouts.map { c ->
        val xa = "cx - ${Fmt.num(c.x1)} - cut_margin"; val xb = "cx - ${Fmt.num(c.x0)} + cut_margin"
        val ya = "cy - ${Fmt.num(c.y1)} - cut_margin"; val yb = "cy - ${Fmt.num(c.y0)} + cut_margin"
        val sx = "($xb) - ($xa)"; val sy = "($yb) - ($ya)"
        val depth = "wall + max(fit + 1, lip + 0.5)"
        val through = "($depth) + 1"
        val (at, size) = when (c.side(b.l, b.w)) {
            CutSide.BACK -> "$xa, $ya, -1" to "$sx, $sy, wall + 2"
            CutSide.HIGH_X -> "cav_l + 2 * wall - ($depth), $ya, wall" to "$through, $sy, total_h"
            CutSide.LOW_X -> "-1, $ya, wall" to "$through, $sy, total_h"
            CutSide.HIGH_Y -> "$xa, cav_w + 2 * wall - ($depth), wall" to "$sx, $through, total_h"
            CutSide.LOW_Y -> "$xa, -1, wall" to "$sx, $through, total_h"
        }
        CutBox(c.role, at, size)
    }

    // ------------------------------------------------------------------ CadQuery

    public fun cadQuery(m: ExportModel): String {
        val part = PartGeometry.from(m)
        val st = { n: String, v: String -> "$n = $v" }
        val sb = StringBuilder()
        sb.append(banner(m, "#")).append("\n\n")
        sb.append("import cadquery as cq\n\n")
        sb.append("# ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "#", st)).append("\n")
        when (part) {
            is PartGeometry.Plate -> {
                sb.append(assumedEy(part, "#", st).removePrefix("\n")).append(if (part.eyMeasured == null) "\n\n" else "\n")
                val y1 = secondRow(part)
                sb.append("hole_points = [(ex, ey), (ex + px, ey), (ex, $y1), (ex + px, $y1)]\n\n")
                sb.append("result = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                sb.append("    .box(L, W, T, centered=False)\n")
                sb.append("    .faces(\">Z\")\n")
                sb.append("    .workplane(centerOption=\"ProjectedOrigin\")\n")
                sb.append("    .pushPoints(hole_points)\n")
                sb.append("    .hole(d)\n")
                sb.append(")\n")
            }
            is PartGeometry.PlateGrid, is PartGeometry.BoredCylinder, is PartGeometry.SlotPlate, is PartGeometry.SteppedShaft, is PartGeometry.LBracket -> noWriter("CadQuery", part)
            is PartGeometry.Block -> sb.append("\nresult = cq.Workplane(\"XY\").box(L, W, H, centered=False)\n")
            is PartGeometry.Cylinder -> sb.append("\nresult = cq.Workplane(\"XY\").circle(D / 2).extrude(L)\n")
        }
        sb.append("\n# cq.exporters.export(result, \"${m.stem}.step\")  # STEP/STL/3MF via CadQuery on a workstation\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ build123d

    public fun build123d(m: ExportModel): String {
        val part = PartGeometry.from(m)
        val st = { n: String, v: String -> "$n = $v" }
        val sb = StringBuilder()
        sb.append(banner(m, "#")).append("\n\n")
        sb.append("from build123d import *\n\n")
        sb.append("# ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "#", st)).append("\n")
        when (part) {
            is PartGeometry.Plate -> {
                sb.append(assumedEy(part, "#", st).removePrefix("\n")).append(if (part.eyMeasured == null) "\n\n" else "\n")
                val y1 = secondRow(part)
                sb.append("hole_points = [(ex, ey, -1), (ex + px, ey, -1), (ex, $y1, -1), (ex + px, $y1, -1)]\n\n")
                sb.append("with BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    with Locations(*hole_points):\n")
                sb.append("        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.PlateGrid -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append(gridHoles(part))
            }
            is PartGeometry.SlotPlate -> {
                // The sketch starts below the plate and the cut runs past the top, so that no skin is left on either face.
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    with BuildSketch(Plane.XY.offset(-1)):\n")
                sb.append("        with Locations((ex + sl / 2, ey + sw / 2)):\n")
                sb.append("            SlotOverall(sl, sw)\n")
                sb.append("    extrude(amount=T + 2, mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.SteppedShaft -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append(shaftSteps(part))
            }
            is PartGeometry.LBracket -> {
                // Align.NONE keeps the outline where its points are, with the outer corner at the origin.
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    with BuildSketch():\n")
                sb.append("        Polygon((0, 0), (A, 0), (A, t1), (t2, t1), (t2, B), (0, B), align=(Align.NONE, Align.NONE))\n")
                sb.append("    extrude(amount=Wd)\n")
            }
            is PartGeometry.Block -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Box(L, W, H, align=(Align.MIN, Align.MIN, Align.MIN))\n")
            }
            is PartGeometry.Cylinder -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))\n")
            }
            is PartGeometry.BoredCylinder -> {
                // The cut runs past each open end so that no zero-thickness skin is left there.
                val (at, height) = if (part.depth == null) "-1" to "L + 2" else "L - Hb" to "Hb + 1"
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))\n")
                sb.append("    with Locations((0, 0, $at)):\n")
                sb.append("        Cylinder(Di / 2, $height, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
        }
        sb.append("\nresult = part.part\n")
        sb.append("# export_step(result, \"${m.stem}.step\")  # build123d exporters on a workstation\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ FreeCAD macro

    /**
     * FreeCAD macro: a Body with a fully constrained Sketcher sketch (named constraints) and a Pad, with
     * `assert sketch.DoF == 0` and no conflicting or redundant constraints. ILLUSTRATIVE AND UNTESTED: attachment
     * property names vary between FreeCAD versions; check against the pinned version (CAD_INTEGRATION section 4).
     * Parameters are numeric constraint values (no spreadsheet binding yet).
     */
    public fun freeCadMacro(m: ExportModel): String {
        val part = PartGeometry.from(m)
        val st = { n: String, v: String -> "$n = $v" }
        val sb = StringBuilder()
        sb.append(banner(m, "#")).append("\n\n")
        sb.append("import FreeCAD as App\nimport Part\nimport Sketcher\n\n")
        sb.append("# ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "#", st)).append("\n")
        if (part is PartGeometry.Plate && part.eyMeasured == null) sb.append(assumedLine("#", st)).append("\n")
        sb.append("\nV = App.Vector\n")
        sb.append("doc = App.newDocument(\"${m.stem}\")\n")
        sb.append("body = doc.addObject(\"PartDesign::Body\", \"Body\")\n")
        sb.append("sk = body.newObject(\"Sketcher::SketchObject\", \"Profile\")\n")
        sb.append("sk.Support = (next(o for o in body.Origin.OriginFeatures if o.Role == \"XY_Plane\"), [\"\"])\n")
        sb.append("sk.MapMode = \"FlatFace\"\n\n")
        sb.append("def named(constraint, name):\n    idx = sk.addConstraint(constraint)\n    sk.renameConstraint(idx, name)\n    return idx\n\n")
        when (part) {
            is PartGeometry.PlateGrid, is PartGeometry.BoredCylinder, is PartGeometry.SlotPlate, is PartGeometry.SteppedShaft, is PartGeometry.LBracket -> noWriter("FreeCAD", part)
            is PartGeometry.Plate, is PartGeometry.Block -> {
                val (w, len, thick) = if (part is PartGeometry.Plate) Triple("W", "L", "T") else Triple("W", "L", "H")
                sb.append(
                    """
                    # outline: four lines, corner at the origin
                    sk.addGeometry(Part.LineSegment(V(0, 0, 0), V($len, 0, 0)), False)
                    sk.addGeometry(Part.LineSegment(V($len, 0, 0), V($len, $w, 0)), False)
                    sk.addGeometry(Part.LineSegment(V($len, $w, 0), V(0, $w, 0)), False)
                    sk.addGeometry(Part.LineSegment(V(0, $w, 0), V(0, 0, 0)), False)
                    sk.addConstraint(Sketcher.Constraint("Coincident", 0, 2, 1, 1))
                    sk.addConstraint(Sketcher.Constraint("Coincident", 1, 2, 2, 1))
                    sk.addConstraint(Sketcher.Constraint("Coincident", 2, 2, 3, 1))
                    sk.addConstraint(Sketcher.Constraint("Coincident", 3, 2, 0, 1))
                    sk.addConstraint(Sketcher.Constraint("Horizontal", 0))
                    sk.addConstraint(Sketcher.Constraint("Vertical", 1))
                    sk.addConstraint(Sketcher.Constraint("Horizontal", 2))
                    sk.addConstraint(Sketcher.Constraint("Vertical", 3))
                    sk.addConstraint(Sketcher.Constraint("Coincident", 0, 1, -1, 1))
                    named(Sketcher.Constraint("DistanceX", 0, 1, 0, 2, $len), "$len")
                    named(Sketcher.Constraint("DistanceY", 1, 1, 1, 2, $w), "$w")

                    """.trimIndent()
                ).append("\n")
                if (part is PartGeometry.Plate) {
                    sb.append(
                        """
                        # four holes: geometry 4..7, centre = point 3
                        for cx, cy in [(ex, ey), (ex + px, ey), (ex, ${secondRow(part)}), (ex + px, ${secondRow(part)})]:
                            sk.addGeometry(Part.Circle(V(cx, cy, 0), V(0, 0, 1), d / 2), False)
                        for g in (4, 5, 6, 7):
                            named(Sketcher.Constraint("Diameter", g, d), "d_%d" % (g - 4))
                        named(Sketcher.Constraint("DistanceX", -1, 1, 4, 3, ex), "ex")
                        named(Sketcher.Constraint("DistanceY", -1, 1, 4, 3, ey), "${if (part.eyMeasured == null) "ey_assumed_equal_ex" else "ey"}")
                        sk.addConstraint(Sketcher.Constraint("Horizontal", 4, 3, 5, 3))
                        named(Sketcher.Constraint("DistanceX", 4, 3, 5, 3, px), "px")
                        sk.addConstraint(Sketcher.Constraint("Vertical", 4, 3, 6, 3))
                        named(Sketcher.Constraint("DistanceY", 4, 3, 6, 3, ${if (part.py != null) "py" else "W - 2 * ey"}), "${if (part.py != null) "py" else "hole_pitch_y_assumed"}")
                        sk.addConstraint(Sketcher.Constraint("Horizontal", 6, 3, 7, 3))
                        sk.addConstraint(Sketcher.Constraint("Vertical", 5, 3, 7, 3))

                        """.trimIndent()
                    ).append("\n")
                }
                sb.append("PAD_LENGTH = $thick\n")
            }
            is PartGeometry.Cylinder -> {
                sb.append(
                    """
                    # circle centred on the origin
                    sk.addGeometry(Part.Circle(V(0, 0, 0), V(0, 0, 1), D / 2), False)
                    sk.addConstraint(Sketcher.Constraint("Coincident", 0, 3, -1, 1))
                    named(Sketcher.Constraint("Diameter", 0, D), "D")
                    PAD_LENGTH = L

                    """.trimIndent()
                ).append("\n")
            }
        }
        sb.append(
            """
            # Cross-check of the planner's own degree-of-freedom analysis (Experiment 12): the sketch must be fully constrained.
            status = sk.solve()
            assert status == 0, "sketch solver failed: %r" % (status,)
            assert sk.DoF == 0, "sketch is not fully constrained: DoF = %r" % (sk.DoF,)
            assert not sk.ConflictingConstraints, "conflicting constraints: %r" % (sk.ConflictingConstraints,)
            assert not sk.RedundantConstraints, "redundant constraints: %r" % (sk.RedundantConstraints,)

            pad = body.newObject("PartDesign::Pad", "Pad")
            pad.Profile = sk
            pad.Length = PAD_LENGTH
            doc.recompute()
            # doc.saveAs("${m.stem}.FCStd")
            """.trimIndent()
        ).append("\n")
        return sb.toString()
    }
}
