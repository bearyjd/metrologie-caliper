package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.Parts

/**
 * Parametric source generators: OpenSCAD, CadQuery, build123d and a FreeCAD macro. Pure functions of an
 * [ExportModel]; output is deterministic text with LF line endings. Parameter names equal the template's.
 *
 * VERIFICATION STATUS: the export check in CI (`scripts/export-check`, BACKLOG E6-6) runs the OpenSCAD, CadQuery and build123d
 * scripts of made-up parts unedited and with one parameter changed, and compares volume and bounding box. The FreeCAD macro has
 * never been run (E6-7). A given exported file has not been run by anyone, so its own header still says "Not verified".
 */
public object Scripts {
    private fun layoutNote(m: ExportModel): List<String> =
        if (m.templateId != PartGeometry.PLATE) emptyList() else listOfNotNull(
            if (!m.has("ey")) "ey = ex is an ASSUMED layout convention (template has no y-edge parameter): rows at y = ey and y = ${row2(m)}." else null,
            if (m.has("ey") && !m.has("py")) "The second hole row at y = W - ey is an ASSUMED layout convention (template has no y-pitch parameter)." else null,
        )

    private fun ExportModel.has(name: String): Boolean = params.any { it.name == name }

    /** y of the second hole row as script text: the model's pitch, or the ASSUMED mirrored margin when it has none. */
    private fun row2(m: ExportModel): String = if (m.has("py")) "ey + py" else "W - ey"

    private fun banner(m: ExportModel, c: String, photoShape: Boolean = false): String =
        (m.bannerLines(photoShape) + layoutNote(m) + "Level: parametric script (editable source). Not verified in the target tool.")
            .joinToString("\n") { "$c ${Fmt.oneLine(it)}" }

    /** `name = value;  // CLASS, sigma s mm, instrument ..., evidence ..., uncertainty ...` for each parameter. */
    private fun paramBlock(m: ExportModel, c: String, stmt: (String, String) -> String): String =
        m.params.joinToString("\n") { p -> stmt(p.name, Fmt.num(p.valueMm)) + "  $c " + Fmt.oneLine(p.provenanceText()) }

    /** `ey = ex`, only for a model that has no ey of its own: a second assignment would replace the measured one. */
    private fun assumedLine(m: ExportModel, c: String, stmt: (String, String) -> String): String =
        if (m.has("ey")) "" else stmt("ey", "ex") + "  $c ASSUMED (layout convention): y edge margin equals ex\n"

    /** `l_1 + ... + l_n`, the z where step n + 1 begins; `0` for n = 0. */
    private fun position(n: Int): String = if (n == 0) "0" else (1..n).joinToString(" + ") { "l_$it" }

    /** Half section of a turned part as (radius, z) in script text; the same points as [PartGeometry.Turned.meridian]. */
    private fun halfSection(part: PartGeometry.Turned): List<Pair<String, String>> = when (part) {
        is PartGeometry.BoredCylinder ->
            if (part.depth == null) listOf("Di / 2" to "0", "D / 2" to "0", "D / 2" to "L", "Di / 2" to "L")
            else listOf("0" to "0", "D / 2" to "0", "D / 2" to "L", "Di / 2" to "L", "Di / 2" to "L - Hb", "0" to "L - Hb")
        is PartGeometry.SteppedShaft -> listOf("0" to "0") +
            part.diameters.indices.flatMap { listOf("D_${it + 1} / 2" to position(it), "D_${it + 1} / 2" to position(it + 1)) } + ("0" to position(part.lengths.size))
    }

    /** x, y and diameter of every hole in script text; the same places as [PartGeometry.PlateGrid.holes]. */
    private fun holeText(p: PartGeometry.PlateGrid): List<Triple<String, String, String>> = p.holes.indices.map { k ->
        val i = k % p.nx; val j = k / p.nx
        fun at(edge: String, n: Int, pitch: String) = if (n == 0) edge else if (n == 1) "$edge + $pitch" else "$edge + $n * $pitch"
        Triple(if (p.regular) at("ex", i, "px") else "x_${i}_$j", if (p.regular) at("ey", j, "py") else "y_${i}_$j", if (p.equal) "d" else "d_${i}_$j")
    }

    /** One line per hole. */
    private fun holeRows(p: PartGeometry.PlateGrid, open: String, close: String): String = holeText(p).joinToString("") { (x, y, d) -> "    $open$x, $y, $d$close,\n" }

    /** The outline of a bracket in script text, counter-clockwise from the outer corner. */
    private val bracketCorners = listOf("0" to "0", "A" to "0", "A" to "t1", "t2" to "t1", "t2" to "B", "0" to "B")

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
                sb.append(assumedLine(m, "//", st)).append("\n")
                sb.append("\$fn = ${PartGeometry.scriptSegments(part.d / 2)};  // matches the on-device mesh chord tolerance of 0.005 mm\n\n")
                sb.append("difference() {\n")
                sb.append("    cube([L, W, T]);\n")
                sb.append("    for (p = [[ex, ey], [ex + px, ey], [ex, ${row2(m)}], [ex + px, ${row2(m)}]])\n")
                sb.append("        translate([p[0], p[1], -1]) cylinder(d = d, h = T + 2);\n")
                sb.append("}\n")
            }
            is PartGeometry.PlateGrid -> {
                sb.append("\n\$fn = ${part.segments()};  // one number for every hole; matches the on-device mesh chord tolerance of 0.005 mm or finer\n\n")
                sb.append("// x, y, diameter\nholes = [\n").append(holeRows(part, "[", "]")).append("];\n\n")
                sb.append("difference() {\n")
                sb.append("    cube([L, W, T]);\n")
                sb.append("    for (p = holes)\n")
                sb.append("        translate([p[0], p[1], -1]) cylinder(d = p[2], h = T + 2);\n")
                sb.append("}\n")
            }
            is PartGeometry.SlotPlate -> {
                sb.append("\n\$fn = ${part.segments()};  // matches the on-device mesh chord tolerance of 0.005 mm or finer\n\n")
                sb.append("difference() {\n")
                sb.append("    cube([L, W, T]);\n")
                sb.append("    hull() for (x = [ex + sw / 2, ex + sl - sw / 2])\n")
                sb.append("        translate([x, ey + sw / 2, -1]) cylinder(d = sw, h = T + 2);\n")
                sb.append("}\n")
            }
            is PartGeometry.LBracket -> sb.append("\nlinear_extrude(height = Wd)\n    polygon([${bracketCorners.joinToString { (x, y) -> "[$x, $y]" }}]);\n")
            is PartGeometry.Block -> sb.append("\ncube([L, W, H]);\n")
            is PartGeometry.Cylinder -> {
                sb.append("\n\$fn = ${PartGeometry.scriptSegments(part.d / 2, PartGeometry.stockChordTol(part.d / 2, Parts.DEFAULT_CHORD_TOL))};  // matches the on-device mesh chord tolerance of 0.005 mm or finer\n")
                sb.append("cylinder(d = D, h = L);\n")
            }
            is PartGeometry.Turned -> {
                sb.append("\n\$fn = ${part.segments()};  // one number for every circle; matches the on-device mesh chord tolerance of 0.005 mm or finer\n")
                when (part) {
                    is PartGeometry.BoredCylinder -> {
                        sb.append("difference() {\n")
                        sb.append("    cylinder(d = D, h = L);\n")
                        sb.append(if (part.depth == null) "    translate([0, 0, -1]) cylinder(d = Di, h = L + 2);\n" else "    translate([0, 0, L - Hb]) cylinder(d = Di, h = Hb + 1);\n")
                        sb.append("}\n")
                    }
                    is PartGeometry.SteppedShaft -> {
                        // One outline and not a stack of cylinders: rounding in the sums could leave a gap between two of those.
                        sb.append("// half section, [radius, z], turned about the z axis\n")
                        sb.append("rotate_extrude() polygon([\n")
                        sb.append(halfSection(part).joinToString(",\n") { (r, z) -> "    [$r, $z]" })
                        sb.append("\n]);\n")
                    }
                }
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ Phone case (OpenSCAD)

    /**
     * A printable phone case from a block-shaped model: L = phone length, W = phone width, H = phone thickness
     * (caliper readings). Only the design constants below are ASSUMED; the phone's own corner radius, camera bump,
     * buttons and ports are not measured, so there are no cut-outs. Null for non-block models.
     */
    public fun phoneCaseOpenScad(m: ExportModel, sketch: CaseSketch? = null, notes: List<String> = emptyList()): String? {
        val block = PartGeometry.from(m) as? PartGeometry.Block ?: return null
        if (sketch != null) sketch.problems(block.l, block.w).takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        val sb = StringBuilder()
        sb.append(banner(m, "//", photoShape = sketch != null)).append("\n\n")
        sb.append("// PHONE CASE: L = phone length, W = phone width, H = phone thickness (from the caliper).\n")
        if (sketch == null) sb.append("// Cut-outs for the camera, buttons and ports are NOT included: they were not measured.\n")
        else if (sketch.cornerAssumed) sb.append("// Cut-outs below were sketched on a photo; their millimetre scale comes from the phone length and width typed in by the user (ASSUMED), not from the caliper: ESTIMATED, not measured. The corner radius was NOT found on the photo: it is an ASSUMED default.\n")
        else sb.append("// Corner radius and cut-outs below were sketched on a photo; their millimetre scale comes from the phone length and width typed in by the user (ASSUMED), not from the caliper: ESTIMATED, not measured.\n")
        notes.forEach { sb.append("// NOTE: ${Fmt.oneLine(it)}\n") }
        sb.append("// Fit is untested until a print has been tried on the phone; adjust fit and print again.\n\n")
        sb.append("// ---- parameters (millimetres) ----\n")
        sb.append(paramBlock(m, "//") { n, v -> "$n = $v;" }).append("\n\n")
        sb.append("// ---- design constants: ASSUMED, not measured; edit freely ----\n")
        sb.append("fit = 0.3;     // ASSUMED: gap on each side between phone and case\n")
        sb.append("wall = 1.6;    // ASSUMED: wall and back thickness\n")
        sb.append("lip = 0.8;     // ASSUMED: how far the rim folds over the screen edge (0 = no lip)\n")
        sb.append("lip_t = 1.2;   // ASSUMED: thickness of that rim\n")
        if (sketch == null) sb.append("corner = 8;    // ASSUMED: phone corner radius (not measured; check against the phone)\n\n")
        else {
            sb.append("corner = ${Fmt.num(sketch.cornerRadiusMm)};    // " + (if (sketch.cornerAssumed) "ASSUMED default: no corner rounding was found on the photo (not measured; check against the phone)" else "ESTIMATED from a photo (not measured)") + "\n")
            sb.append("cut_margin = 1.0;  // ASSUMED: extra room around every cut-out\n")
            if (sketch.cutouts.any { it.isPolygon }) sb.append("cut_round = ${Fmt.num(CaseDesign.OUTLINE_ROUND)};  // ASSUMED, not a fit value: radius for the inward corners of a cut-out tapped point by point\n")
            if (sketch.bumpouts.isNotEmpty()) sb.append("bump_clear = ${Fmt.num(CaseDesign.BUMP_CLEARANCE)};  // ASSUMED, not verified by a print: room around the plug and past its end, on top of the typed protrusion\n")
            sb.append("\n")
        }
        if (sketch != null && sketch.bumpouts.isNotEmpty()) {
            sb.append("// BUMP-OUT (ESTIMATED): the footprint was sketched on a photo; the protrusion is a number the user TYPED from a caliper reading (not a captured reading); the clearance is ASSUMED.\n")
            sb.append("// The pocket is assumed to span the whole phone thickness (the plug is taken to be no taller than the phone). Nothing has been printed: fit, print orientation and supports are untested.\n\n")
        }
        sb.append("\$fn = 64;\n\n")
        sb.append("module rrect(x, y, h, r) {\n")
        sb.append("    rr = max(0.01, min(r, min(x, y) / 2 - 0.01));\n")
        sb.append("    hull() for (i = [0, 1], j = [0, 1])\n")
        sb.append("        translate([rr + i * (x - 2 * rr), rr + j * (y - 2 * rr), 0]) cylinder(r = rr, h = h);\n")
        sb.append("}\n\n")
        sb.append("cav_l = L + 2 * fit;\n")
        sb.append("cav_w = W + 2 * fit;\n")
        sb.append("total_h = wall + H + 2 * fit + lip_t;\n\n")
        val bumps = sketch?.bumpouts.orEmpty()
        if (bumps.isEmpty()) {
            sb.append("difference() {\n")
            sb.append("    rrect(cav_l + 2 * wall, cav_w + 2 * wall, total_h, corner + fit + wall);\n")
            sb.append("    // pocket for the phone\n")
            sb.append("    translate([wall, wall, wall]) rrect(cav_l, cav_w, H + 2 * fit, corner + fit);\n")
        } else sb.append(bumpoutHead(bumps, block))
        sb.append("    // screen opening, smaller than the pocket by the lip\n")
        sb.append("    translate([wall + lip, wall + lip, wall - 0.01])\n")
        sb.append("        rrect(cav_l - 2 * lip, cav_w - 2 * lip, total_h + 1, max(0.01, corner + fit - lip));\n")
        if (sketch != null && sketch.cutouts.isNotEmpty()) sb.append(cutoutScad(sketch, block))
        sb.append("}\n")
        return sb.toString()
    }

    /**
     * The opening of the case `difference()` when there is a bump-out (ADR-0017, EDGE): the outer shape gets a bulge box in the nearest side wall,
     * the phone pocket gets a pocket box. Same placement rule and numbers as [CaseMesh]; picture x and y are mirrored through the centre.
     */
    private fun bumpoutHead(bumps: List<CaseBumpout>, b: PartGeometry.Block): String {
        val sb = StringBuilder()
        sb.append("out_l = cav_l + 2 * wall; out_w = cav_w + 2 * wall;\n\n")
        val bulge = StringBuilder(); val pocket = StringBuilder()
        for (k in bumps) {
            val p = Fmt.num(k.protrusionMm)
            val xa = "out_l / 2 - ${Fmt.num(k.x1)} - bump_clear"; val xb = "out_l / 2 - ${Fmt.num(k.x0)} + bump_clear"
            val ya = "out_w / 2 - ${Fmt.num(k.y1)} - bump_clear"; val yb = "out_w / 2 - ${Fmt.num(k.y0)} + bump_clear"
            val reach = "$p + bump_clear"
            bulge.append("        // bump-out, edge, protrusion typed: $p mm (ESTIMATED)\n")
            pocket.append("        // bump-out pocket, edge, protrusion typed: $p mm (ESTIMATED)\n")
            when (nearestSide((k.x0 + k.x1) / 2, (k.y0 + k.y1) / 2, b.l, b.w)) {
                Side.LEFT -> {
                    bulge.append("        translate([out_l - 1, $ya - wall, 0]) cube([1 + $reach, ($yb) - ($ya) + 2 * wall, total_h]);\n")
                    pocket.append("        translate([out_l - wall - 1, $ya, wall]) cube([1 + $reach, ($yb) - ($ya), H + 2 * fit]);\n")
                }
                Side.RIGHT -> {
                    bulge.append("        translate([-($reach), $ya - wall, 0]) cube([1 + $reach, ($yb) - ($ya) + 2 * wall, total_h]);\n")
                    pocket.append("        translate([wall - ($reach), $ya, wall]) cube([1 + $reach, ($yb) - ($ya), H + 2 * fit]);\n")
                }
                Side.TOP -> {
                    bulge.append("        translate([$xa - wall, out_w - 1, 0]) cube([($xb) - ($xa) + 2 * wall, 1 + $reach, total_h]);\n")
                    pocket.append("        translate([$xa, out_w - wall - 1, wall]) cube([($xb) - ($xa), 1 + $reach, H + 2 * fit]);\n")
                }
                Side.BOTTOM -> {
                    bulge.append("        translate([$xa - wall, -($reach), 0]) cube([($xb) - ($xa) + 2 * wall, 1 + $reach, total_h]);\n")
                    pocket.append("        translate([$xa, wall - ($reach), wall]) cube([($xb) - ($xa), 1 + $reach, H + 2 * fit]);\n")
                }
            }
        }
        sb.append("difference() {\n")
        sb.append("    union() {\n        rrect(out_l, out_w, total_h, corner + fit + wall);\n").append(bulge).append("    }\n")
        sb.append("    union() {\n        // pocket for the phone\n        translate([wall, wall, wall]) rrect(cav_l, cav_w, H + 2 * fit, corner + fit);\n").append(pocket).append("    }\n")
        return sb.toString()
    }

    /**
     * The picture shows the phone's back from outside; the case is modelled with its back on z = 0 and looked at from +z, so both
     * picture axes are negated about the case centre (one place, here). Camera: a hole through the back. Others: a notch through the
     * nearest side wall over the sketched span, open to the rim.
     */
    private fun cutoutScad(sk: CaseSketch, b: PartGeometry.Block): String {
        val sb = StringBuilder()
        sb.append("    // cut-outs from the photo sketch (ESTIMATED); picture x and y are mirrored through the centre (see above)\n")
        sb.append("    cx = (cav_l + 2 * wall) / 2; cy = (cav_w + 2 * wall) / 2;\n")
        for (c in sk.cutouts) {
            val xa = "cx - ${Fmt.num(c.x1)} - cut_margin"; val xb = "cx - ${Fmt.num(c.x0)} + cut_margin"
            val ya = "cy - ${Fmt.num(c.y1)} - cut_margin"; val yb = "cy - ${Fmt.num(c.y0)} + cut_margin"
            if (c.isPolygon) {
                sb.append("    // ${c.role}, tapped point by point (${c.points.size} points, ESTIMATED): grown by cut_margin, inward corners rounded with cut_round\n")
                sb.append("    translate([0, 0, -1]) linear_extrude(wall + 2) offset(r = -cut_round) offset(r = cut_margin + cut_round) polygon([\n")
                sb.append(c.points.joinToString(",\n") { "        [cx - (${Fmt.num(it.x)}), cy - (${Fmt.num(it.y)})]" }).append("\n    ]);\n")
                continue
            }
            if (c.role == CutoutRole.CAMERA) {
                sb.append("    // ${c.role}\n    translate([$xa, $ya, -1]) cube([($xb) - ($xa), ($yb) - ($ya), wall + 2]);\n")
                continue
            }
            val mx = (c.x0 + c.x1) / 2; val my = (c.y0 + c.y1) / 2
            val dLeft = mx + b.l / 2; val dRight = b.l / 2 - mx; val dTop = my + b.w / 2; val dBottom = b.w / 2 - my
            val nearest = minOf(dLeft, dRight, dTop, dBottom)
            val depth = "wall + fit + 1"
            sb.append("    // ${c.role}\n")
            when (nearest) {
                dLeft -> sb.append("    translate([cav_l + 2 * wall - ($depth), $ya, wall]) cube([($depth) + 1, ($yb) - ($ya), total_h]);\n")
                dRight -> sb.append("    translate([-1, $ya, wall]) cube([($depth) + 1, ($yb) - ($ya), total_h]);\n")
                dTop -> sb.append("    translate([$xa, cav_w + 2 * wall - ($depth), wall]) cube([($xb) - ($xa), ($depth) + 1, total_h]);\n")
                else -> sb.append("    translate([$xa, -1, wall]) cube([($xb) - ($xa), ($depth) + 1, total_h]);\n")
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ Case from a tapped outline (OpenSCAD)

    /**
     * A case around a polygon outline (ADR-0018 step F3), the script twin of [CaseMesh.buildOutline]: the outline as a `polygon()`
     * and the same three offsets, each with its sharp corners rounded by [CaseDesign.OUTLINE_ROUND], through pairs of `offset(r = ...)`. Outline coordinates are written with three decimals (arithmetic, not
     * accuracy), so the script and the mesh can differ by up to 0.0005 mm per coordinate. Refuses like the mesh. Run in OpenSCAD by the export check (E6-6) for made-up outlines.
     */
    public fun outlineCaseOpenScad(m: ExportModel, outline: CaseOutline, cutouts: List<CaseCutout> = emptyList(), bumpouts: List<CaseBumpout> = emptyList(), notes: List<String> = emptyList()): String {
        val plan = OutlinePlan.of(outline, cutouts, bumpouts)
        val height = outline.height ?: throw ExportRefused(listOf("the object's height is missing"))
        fun n3(v: Double) = Fmt.num(v, 3)
        val sb = StringBuilder()
        sb.append(banner(m, "//", photoShape = true)).append("\n\n")
        sb.append("// CASE FROM A TAPPED OUTLINE: a shell around the outline, built like the phone case.\n")
        sb.append("// The outline was tapped on a photo: ESTIMATED with PLACEHOLDER uncertainty, never measured. No tap accuracy has been measured.\n")
        sb.append("// Its millimetre scale comes from confirmed caliper reading(s): ${Fmt.oneLine(outline.scaleReadings.joinToString(", ") { it.id })}.\n")
        if (outline.basis.isNotBlank()) sb.append("// Basis: ${Fmt.oneLine(outline.basis)}\n")
        notes.forEach { sb.append("// NOTE: ${Fmt.oneLine(it)}\n") }
        sb.append("// The digits of the outline are arithmetic, not accuracy. Nothing has been printed: fit is untested; adjust fit and print again.\n\n")
        sb.append("// ---- outline (millimetres, case coordinates: back on z = 0, looked at from +z; both picture axes are negated): ESTIMATED from taps on a photo ----\n")
        sb.append("outline = [\n")
        for (i in 0 until plan.n) sb.append("    [${n3(plan.xs[i])}, ${n3(plan.ys[i])}]").append(if (i < plan.n - 1) ",\n" else "\n")
        sb.append("];\n")
        sb.append("H = ${Fmt.num(height.valueMm)};  // object height: confirmed caliper reading ${Fmt.oneLine(height.id)}\n\n")
        sb.append("// ---- design constants: ASSUMED, not measured; edit freely ----\n")
        sb.append("fit = ${Fmt.num(CaseDesign.FIT)};     // ASSUMED: gap on each side between object and case\n")
        sb.append("wall = ${Fmt.num(CaseDesign.WALL)};    // ASSUMED: wall and back thickness\n")
        sb.append("lip = ${Fmt.num(CaseDesign.LIP)};     // ASSUMED: how far the rim folds over the object's top edge\n")
        sb.append("lip_t = ${Fmt.num(CaseDesign.LIP_T)};   // ASSUMED: thickness of that rim\n")
        if (cutouts.isNotEmpty()) sb.append("cut_margin = ${Fmt.num(CaseDesign.CUT_MARGIN)};  // ASSUMED: extra room around every cut-out\n")
        if (bumpouts.isNotEmpty()) sb.append("bump_clear = ${Fmt.num(CaseDesign.BUMP_CLEARANCE)};  // ASSUMED, not verified by a print: room around the plug and past its end, on top of the typed protrusion\n")
        sb.append("round = ${Fmt.num(CaseDesign.OUTLINE_ROUND)};  // ASSUMED, not a fit value: radius for the corners an offset would leave sharp; 1.5 times the 0.3 mm step of the app's mesh\n")
        sb.append("// Corner rounding comes from the offsets (ASSUMED, it follows from the constants): a convex corner of the outline gets radius fit in the\n")
        sb.append("// pocket and fit + wall outside, and radius round in the top opening; a reflex corner gets radius round in the pocket and outside.\n")
        sb.append("// The outline's own corners are not rounded: the pocket always holds the outline grown by fit.\n\n")
        sb.append("\$fn = 64;\n\n")
        sb.append("total_h = wall + H + 2 * fit + lip_t;\n\n")
        sb.append("// the outline grown by d, reflex corners rounded with round (grown by round more, then shrunk back)\n")
        sb.append("module grown(d) { offset(r = -round) offset(r = d + round) polygon(outline); }\n")
        sb.append("// the outline shrunk by d, convex corners rounded with round (shrunk by round more, then grown back)\n")
        sb.append("module shrunk(d) { offset(r = round) offset(r = -d - round) polygon(outline); }\n")
        if (plan.notches.isNotEmpty() || plan.bumps.isNotEmpty()) {
            sb.append("// a box on one straight edge of the outline: (ax, ay) is the edge's start, t runs along the edge, n points out of the object\n")
            sb.append("module on_edge(ax, ay, deg, t0, t1, n0, n1, z0, zh) {\n")
            sb.append("    translate([ax, ay, z0]) rotate([0, 0, deg]) translate([t0, -n1, 0]) cube([t1 - t0, n1 - n0, zh]);\n")
            sb.append("}\n")
        }
        sb.append("\ndifference() {\n")
        sb.append("    union() {\n        linear_extrude(total_h) grown(fit + wall);\n")
        for (f in plan.bumps) {
            val p = Fmt.num(f.protrusionMm)
            sb.append("        // bump-out on edge ${f.edge + 1}, protrusion typed: $p mm (ESTIMATED); footprint ESTIMATED, clearance ASSUMED\n")
            sb.append("        on_edge(${n3(f.ax)}, ${n3(f.ay)}, ${n3(f.angleDeg)}, ${n3(f.s0)} - bump_clear - wall, ${n3(f.s1)} + bump_clear + wall, fit + wall - 1, fit + wall + $p + bump_clear, 0, total_h);\n")
        }
        sb.append("    }\n")
        sb.append("    union() {\n        // pocket for the object\n        translate([0, 0, wall]) linear_extrude(H + 2 * fit) grown(fit);\n")
        for (f in plan.bumps) {
            val p = Fmt.num(f.protrusionMm)
            sb.append("        // bump-out pocket on edge ${f.edge + 1}, protrusion typed: $p mm (ESTIMATED)\n")
            sb.append("        on_edge(${n3(f.ax)}, ${n3(f.ay)}, ${n3(f.angleDeg)}, ${n3(f.s0)} - bump_clear, ${n3(f.s1)} + bump_clear, fit - 1, fit + $p + bump_clear, wall, H + 2 * fit);\n")
        }
        sb.append("    }\n")
        sb.append("    // top opening, smaller than the pocket by the lip\n")
        sb.append("    translate([0, 0, wall - 0.01]) linear_extrude(total_h + 1) shrunk(lip - fit);\n")
        if (plan.holes.isNotEmpty() || plan.notches.isNotEmpty()) sb.append("    // cut-outs sketched on the photo (ESTIMATED); every margin is ASSUMED\n")
        for (c in plan.holes) {
            sb.append("    // ${c.label} (ESTIMATED): a hole through the floor\n")
            sb.append("    translate([${n3(c.x0)} - cut_margin, ${n3(c.y0)} - cut_margin, -1]) cube([${n3(c.x1 - c.x0)} + 2 * cut_margin, ${n3(c.y1 - c.y0)} + 2 * cut_margin, wall + 2]);\n")
        }
        for (f in plan.notches) {
            sb.append("    // ${f.label} (ESTIMATED): a notch through the nearest straight edge (edge ${f.edge + 1}), cut square to that edge, open to the rim\n")
            sb.append("    on_edge(${n3(f.ax)}, ${n3(f.ay)}, ${n3(f.angleDeg)}, ${n3(f.s0)} - cut_margin, ${n3(f.s1)} + cut_margin, -1, fit + wall + 1, wall, total_h);\n")
        }
        sb.append("}\n")
        return sb.toString()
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
                sb.append(assumedLine(m, "#", st)).append("\n")
                sb.append("hole_points = [(ex, ey), (ex + px, ey), (ex, ${row2(m)}), (ex + px, ${row2(m)})]\n\n")
                sb.append("result = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                sb.append("    .box(L, W, T, centered=False)\n")
                sb.append("    .faces(\">Z\")\n")
                sb.append("    .workplane(centerOption=\"ProjectedOrigin\")\n")
                sb.append("    .pushPoints(hole_points)\n")
                sb.append("    .hole(d)\n")
                sb.append(")\n")
            }
            is PartGeometry.PlateGrid -> {
                sb.append("\n# x, y, diameter\nholes = [\n").append(holeRows(part, "(", ")")).append("]\n\n")
                sb.append("result = cq.Workplane(\"XY\").box(L, W, T, centered=False)\n")
                sb.append("for x, y, diameter in holes:\n")
                sb.append("    result = result.faces(\">Z\").workplane(centerOption=\"ProjectedOrigin\").pushPoints([(x, y)]).hole(diameter)\n")
            }
            is PartGeometry.SlotPlate -> {
                sb.append("\nresult = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                sb.append("    .box(L, W, T, centered=False)\n")
                sb.append("    .faces(\">Z\")\n")
                sb.append("    .workplane(centerOption=\"ProjectedOrigin\")\n")
                sb.append("    .pushPoints([(ex + sl / 2, ey + sw / 2)])\n")
                sb.append("    .slot2D(sl, sw)\n")
                sb.append("    .cutThruAll()\n")
                sb.append(")\n")
            }
            is PartGeometry.LBracket -> sb.append("\noutline = [${bracketCorners.joinToString { (x, y) -> "($x, $y)" }}]\nresult = cq.Workplane(\"XY\").polyline(outline).close().extrude(Wd)\n")
            is PartGeometry.Block -> sb.append("\nresult = cq.Workplane(\"XY\").box(L, W, H, centered=False)\n")
            is PartGeometry.Cylinder -> sb.append("\nresult = cq.Workplane(\"XY\").circle(D / 2).extrude(L)\n")
            is PartGeometry.BoredCylinder -> {
                sb.append("\nresult = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                sb.append("    .circle(D / 2).extrude(L)\n")
                sb.append("    .faces(\">Z\").workplane(centerOption=\"ProjectedOrigin\")\n")
                sb.append(if (part.depth == null) "    .hole(Di)\n" else "    .circle(Di / 2).cutBlind(-Hb)\n")
                sb.append(")\n")
            }
            is PartGeometry.SteppedShaft -> {
                sb.append("\nresult = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                for (k in 1..part.diameters.size) {
                    if (k > 1) sb.append("    .faces(\">Z\").workplane(centerOption=\"ProjectedOrigin\")\n")
                    sb.append("    .circle(D_$k / 2).extrude(l_$k)\n")
                }
                sb.append(")\n")
            }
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
                sb.append(assumedLine(m, "#", st)).append("\n")
                sb.append("hole_points = [(ex, ey, -1), (ex + px, ey, -1), (ex, ${row2(m)}, -1), (ex + px, ${row2(m)}, -1)]\n\n")
                sb.append("with BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    with Locations(*hole_points):\n")
                sb.append("        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.PlateGrid -> {
                sb.append("\n# x, y, diameter\nholes = [\n").append(holeRows(part, "(", ")")).append("]\n\n")
                sb.append("with BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    for x, y, diameter in holes:\n")
                sb.append("        with Locations((x, y, -1)):\n")
                sb.append("            Cylinder(diameter / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.SlotPlate -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    with BuildSketch(Plane.XY.offset(-1)):\n")
                sb.append("        with Locations((ex + sl / 2, ey + sw / 2)):\n")
                sb.append("            SlotOverall(sl, sw)\n")
                sb.append("    extrude(amount=T + 2, mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.LBracket -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    with BuildSketch():\n")
                sb.append("        Polygon(${bracketCorners.joinToString { (x, y) -> "($x, $y)" }}, align=(Align.NONE, Align.NONE))\n")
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
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))\n")
                sb.append(if (part.depth == null) "    with Locations((0, 0, -1)):\n" else "    with Locations((0, 0, L - Hb)):\n")
                sb.append("        Cylinder(Di / 2, ${if (part.depth == null) "L + 2" else "Hb + 1"}, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.SteppedShaft -> {
                sb.append("\nwith BuildPart() as part:\n")
                for (k in 1..part.diameters.size) {
                    sb.append("    with Locations((0, 0, ${position(k - 1)})):\n")
                    sb.append("        Cylinder(D_$k / 2, l_$k, align=(Align.CENTER, Align.CENTER, Align.MIN))\n")
                }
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
        if (part is PartGeometry.Plate) sb.append(assumedLine(m, "#", st))
        sb.append("\nV = App.Vector\n")
        sb.append("doc = App.newDocument(\"${m.stem}\")\n")
        sb.append("body = doc.addObject(\"PartDesign::Body\", \"Body\")\n")
        sb.append("sk = body.newObject(\"Sketcher::SketchObject\", \"Profile\")\n")
        sb.append("sk.Support = (next(o for o in body.Origin.OriginFeatures if o.Role == \"${if (part is PartGeometry.Turned) "XZ_Plane" else "XY_Plane"}\"), [\"\"])\n")
        sb.append("sk.MapMode = \"FlatFace\"\n\n")
        sb.append("def named(constraint, name):\n    idx = sk.addConstraint(constraint)\n    sk.renameConstraint(idx, name)\n    return idx\n\n")
        when (part) {
            is PartGeometry.Plate, is PartGeometry.PlateGrid, is PartGeometry.SlotPlate, is PartGeometry.Block -> {
                val (w, len, thick) = if (part is PartGeometry.Block) Triple("W", "L", "H") else Triple("W", "L", "T")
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
                        for cx, cy in [(ex, ey), (ex + px, ey), (ex, ${row2(m)}), (ex + px, ${row2(m)})]:
                            sk.addGeometry(Part.Circle(V(cx, cy, 0), V(0, 0, 1), d / 2), False)
                        for g in (4, 5, 6, 7):
                            named(Sketcher.Constraint("Diameter", g, d), "d_%d" % (g - 4))
                        named(Sketcher.Constraint("DistanceX", -1, 1, 4, 3, ex), "ex")
                        named(Sketcher.Constraint("DistanceY", -1, 1, 4, 3, ey), "${if (m.has("ey")) "ey" else "ey_assumed_equal_ex"}")
                        sk.addConstraint(Sketcher.Constraint("Horizontal", 4, 3, 5, 3))
                        named(Sketcher.Constraint("DistanceX", 4, 3, 5, 3, px), "px")
                        sk.addConstraint(Sketcher.Constraint("Vertical", 4, 3, 6, 3))
                        named(Sketcher.Constraint("DistanceY", 4, 3, 6, 3, ${if (m.has("py")) "py), \"py\"" else "W - 2 * ey), \"hole_pitch_y_assumed\""})
                        sk.addConstraint(Sketcher.Constraint("Horizontal", 6, 3, 7, 3))
                        sk.addConstraint(Sketcher.Constraint("Vertical", 5, 3, 7, 3))

                        """.trimIndent()
                    ).append("\n")
                }
                if (part is PartGeometry.PlateGrid) sb.append(holeSketch(part)).append("\n")
                if (part is PartGeometry.SlotPlate) sb.append(slotSketch()).append("\n")
                sb.append("PAD_LENGTH = $thick\n")
            }
            is PartGeometry.LBracket -> sb.append(bracketSketch()).append("\nPAD_LENGTH = Wd\n")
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
            is PartGeometry.Turned -> sb.append(halfSectionSketch(part)).append("\n")
        }
        sb.append(
            """
            # Cross-check of the planner's own degree-of-freedom analysis (Experiment 12): the sketch must be fully constrained.
            status = sk.solve()
            assert status == 0, "sketch solver failed: %r" % (status,)
            assert sk.DoF == 0, "sketch is not fully constrained: DoF = %r" % (sk.DoF,)
            assert not sk.ConflictingConstraints, "conflicting constraints: %r" % (sk.ConflictingConstraints,)
            assert not sk.RedundantConstraints, "redundant constraints: %r" % (sk.RedundantConstraints,)

            """.trimIndent()
        ).append("\n")
        sb.append(
            if (part is PartGeometry.Turned) "rev = body.newObject(\"PartDesign::Revolution\", \"Revolution\")\nrev.Profile = sk\nrev.ReferenceAxis = (sk, [\"V_Axis\"])\nrev.Angle = 360.0\n"
            else "pad = body.newObject(\"PartDesign::Pad\", \"Pad\")\npad.Profile = sk\npad.Length = PAD_LENGTH\n"
        )
        sb.append("doc.recompute()\n# doc.saveAs(\"${m.stem}.FCStd\")\n")
        return sb.toString()
    }

    /** Three free numbers per hole, one constraint for each: the centre from the origin and the diameter. Geometry 4 on, centre = point 3. */
    private fun holeSketch(p: PartGeometry.PlateGrid): String {
        val sb = StringBuilder("# holes: geometry 4 on, centre = point 3\n")
        sb.append("holes = [\n")
        holeText(p).forEachIndexed { k, (x, y, d) -> sb.append("    (\"${k % p.nx}_${k / p.nx}\", $x, $y, $d),\n") }
        sb.append("]\nfor g, (name, x, y, diameter) in enumerate(holes, 4):\n")
        sb.append("    sk.addGeometry(Part.Circle(V(x, y, 0), V(0, 0, 1), diameter / 2), False)\n")
        sb.append("    named(Sketcher.Constraint(\"DistanceX\", -1, 1, g, 3, x), \"x_\" + name)\n")
        sb.append("    named(Sketcher.Constraint(\"DistanceY\", -1, 1, g, 3, y), \"y_\" + name)\n")
        sb.append("    named(Sketcher.Constraint(\"Diameter\", g, diameter), \"d_\" + name)\n")
        return sb.toString()
    }

    /**
     * Two lines and two arcs have 18 free numbers. Four tangent joints take 3 each, one horizontal side and equal arcs take 2, and the
     * four dimensions the rest.
     */
    private fun slotSketch(): String =
        """
        # slot: side 4, right end 5, side 6, left end 7; an arc's centre is point 3
        r = sw / 2
        x0, x1, yc = ex + r, ex + sl - r, ey + r
        quarter = 1.5707963267948966
        sk.addGeometry(Part.LineSegment(V(x0, ey, 0), V(x1, ey, 0)), False)
        sk.addGeometry(Part.ArcOfCircle(Part.Circle(V(x1, yc, 0), V(0, 0, 1), r), -quarter, quarter), False)
        sk.addGeometry(Part.LineSegment(V(x1, ey + sw, 0), V(x0, ey + sw, 0)), False)
        sk.addGeometry(Part.ArcOfCircle(Part.Circle(V(x0, yc, 0), V(0, 0, 1), r), quarter, 3 * quarter), False)
        for a, b in ((4, 5), (5, 6), (6, 7), (7, 4)):
            sk.addConstraint(Sketcher.Constraint("Tangent", a, 2, b, 1))
        sk.addConstraint(Sketcher.Constraint("Horizontal", 4))
        sk.addConstraint(Sketcher.Constraint("Equal", 5, 7))
        named(Sketcher.Constraint("DistanceY", 4, 1, 6, 2, sw), "sw")
        named(Sketcher.Constraint("DistanceX", 7, 3, 5, 3, sl - sw), "sl_minus_sw")
        named(Sketcher.Constraint("DistanceX", -1, 1, 7, 3, ex + sw / 2), "ex_plus_half_sw")
        named(Sketcher.Constraint("DistanceY", -1, 1, 4, 1, ey), "ey")

        """.trimIndent()

    /** Six axis-parallel lines have six free coordinates: the outer corner on the origin, and four dimensions. */
    private fun bracketSketch(): String {
        val sb = StringBuilder("# outline: line i runs from corner i to corner i + 1\n")
        sb.append("corners = [${bracketCorners.joinToString { (x, y) -> "($x, $y)" }}]\n")
        sb.append("for i in range(6):\n")
        sb.append("    a, b = corners[i], corners[(i + 1) % 6]\n")
        sb.append("    sk.addGeometry(Part.LineSegment(V(a[0], a[1], 0), V(b[0], b[1], 0)), False)\n")
        sb.append("for i in range(6):\n")
        sb.append("    sk.addConstraint(Sketcher.Constraint(\"Coincident\", i, 2, (i + 1) % 6, 1))\n")
        sb.append("    sk.addConstraint(Sketcher.Constraint(\"Vertical\" if i % 2 else \"Horizontal\", i))\n")
        sb.append("sk.addConstraint(Sketcher.Constraint(\"Coincident\", 0, 1, -1, 1))\n")
        sb.append("named(Sketcher.Constraint(\"DistanceX\", 0, 1, 0, 2, A), \"A\")\n")
        sb.append("named(Sketcher.Constraint(\"DistanceY\", 1, 1, 1, 2, t1), \"t1\")\n")
        sb.append("named(Sketcher.Constraint(\"DistanceX\", 4, 2, 4, 1, t2), \"t2\")\n")
        sb.append("named(Sketcher.Constraint(\"DistanceY\", 5, 2, 5, 1, B), \"B\")\n")
        return sb.toString()
    }

    /**
     * The half section as a sketch: horizontal and vertical lines only. Such an outline of N corners has N free coordinates, and there is
     * one constraint for each: the lowest corner on the origin (a through bore: on the horizontal axis), then one named dimension per parameter.
     */
    private fun halfSectionSketch(part: PartGeometry.Turned): String {
        val points = halfSection(part)
        val n = points.size
        val sb = StringBuilder()
        sb.append("# half section: x is the radius, y is the height along the axis; line i runs from corner i to corner i + 1\n")
        sb.append("corners = [\n").append(points.joinToString("") { (r, z) -> "    ($r, $z),\n" }).append("]\n")
        sb.append("for i in range($n):\n")
        sb.append("    a, b = corners[i], corners[(i + 1) % $n]\n")
        sb.append("    sk.addGeometry(Part.LineSegment(V(a[0], a[1], 0), V(b[0], b[1], 0)), False)\n")
        sb.append("for i in range($n):\n")
        sb.append("    sk.addConstraint(Sketcher.Constraint(\"Coincident\", i, 2, (i + 1) % $n, 1))\n")
        sb.append("    sk.addConstraint(Sketcher.Constraint(\"Vertical\" if i % 2 else \"Horizontal\", i))\n")
        fun radius(line: Int, d: String) = sb.append("named(Sketcher.Constraint(\"DistanceX\", -1, 1, $line, 1, $d / 2), \"${d}_half\")\n")
        // Upwards for a line that is drawn upwards: from its start to its end.
        fun height(line: Int, l: String, down: Boolean = false) =
            sb.append("named(Sketcher.Constraint(\"DistanceY\", $line, ${if (down) "2, $line, 1" else "1, $line, 2"}, $l), \"$l\")\n")
        if (part is PartGeometry.BoredCylinder && part.depth == null) sb.append("sk.addConstraint(Sketcher.Constraint(\"PointOnObject\", 0, 1, -1))\n")
        else sb.append("sk.addConstraint(Sketcher.Constraint(\"Coincident\", 0, 1, -1, 1))\n")
        when (part) {
            is PartGeometry.BoredCylinder -> {
                radius(1, "D"); height(1, "L"); radius(3, "Di")
                if (part.depth != null) height(3, "Hb", down = true)
            }
            is PartGeometry.SteppedShaft -> for (k in 1..part.diameters.size) { radius(2 * k - 1, "D_$k"); height(2 * k - 1, "l_$k") }
        }
        return sb.toString()
    }
}
