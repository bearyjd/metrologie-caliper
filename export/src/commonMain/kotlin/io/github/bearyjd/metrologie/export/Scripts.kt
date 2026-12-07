package io.github.bearyjd.metrologie.export

/**
 * Parametric source generators: OpenSCAD, CadQuery, build123d and a FreeCAD macro. Pure functions of an
 * [ExportModel]; output is deterministic text with LF line endings. Parameter names equal the template's.
 *
 * VERIFICATION STATUS: none of these scripts has been run in the real tool (no OpenSCAD, CadQuery, build123d or
 * FreeCAD available when written). They are checked by golden comparison and review only (Experiment 12).
 */
public object Scripts {
    private fun layoutNote(m: ExportModel): List<String> =
        if (m.templateId == PartGeometry.PLATE) listOf("ey = ex is an ASSUMED layout convention (template has no y-edge parameter): rows at y = ey and y = W - ey.") else emptyList()

    private fun banner(m: ExportModel, c: String): String =
        (m.bannerLines() + layoutNote(m) + "Level: parametric script (editable source). Not verified in the target tool.")
            .joinToString("\n") { "$c ${Fmt.oneLine(it)}" }

    /** `name = value;  // CLASS, sigma s mm, instrument ..., evidence ..., uncertainty ...` for each parameter. */
    private fun paramBlock(m: ExportModel, c: String, stmt: (String, String) -> String): String =
        m.params.joinToString("\n") { p -> stmt(p.name, Fmt.num(p.valueMm)) + "  $c " + Fmt.oneLine(p.provenanceText()) }

    private fun assumedLine(c: String, stmt: (String, String) -> String): String =
        stmt("ey", "ex") + "  $c ASSUMED (layout convention): y edge margin equals ex"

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
                sb.append(assumedLine("//", st)).append("\n\n")
                sb.append("\$fn = ${PartGeometry.scriptSegments(part.d / 2)};  // matches the on-device mesh chord tolerance of 0.005 mm\n\n")
                sb.append("difference() {\n")
                sb.append("    cube([L, W, T]);\n")
                sb.append("    for (p = [[ex, ey], [ex + px, ey], [ex, W - ey], [ex + px, W - ey]])\n")
                sb.append("        translate([p[0], p[1], -1]) cylinder(d = d, h = T + 2);\n")
                sb.append("}\n")
            }
            is PartGeometry.Block -> sb.append("\ncube([L, W, H]);\n")
            is PartGeometry.Cylinder -> {
                sb.append("\n\$fn = ${PartGeometry.scriptSegments(part.d / 2)};  // matches the on-device mesh chord tolerance of 0.005 mm\n")
                sb.append("cylinder(d = D, h = L);\n")
            }
        }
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
                sb.append(assumedLine("#", st)).append("\n\n")
                sb.append("hole_points = [(ex, ey), (ex + px, ey), (ex, W - ey), (ex + px, W - ey)]\n\n")
                sb.append("result = (\n")
                sb.append("    cq.Workplane(\"XY\")\n")
                sb.append("    .box(L, W, T, centered=False)\n")
                sb.append("    .faces(\">Z\")\n")
                sb.append("    .workplane(centerOption=\"ProjectedOrigin\")\n")
                sb.append("    .pushPoints(hole_points)\n")
                sb.append("    .hole(d)\n")
                sb.append(")\n")
            }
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
                sb.append(assumedLine("#", st)).append("\n\n")
                sb.append("hole_points = [(ex, ey, -1), (ex + px, ey, -1), (ex, W - ey, -1), (ex + px, W - ey, -1)]\n\n")
                sb.append("with BuildPart() as part:\n")
                sb.append("    Box(L, W, T, align=(Align.MIN, Align.MIN, Align.MIN))\n")
                sb.append("    with Locations(*hole_points):\n")
                sb.append("        Cylinder(d / 2, T + 2, align=(Align.CENTER, Align.CENTER, Align.MIN), mode=Mode.SUBTRACT)\n")
            }
            is PartGeometry.Block -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Box(L, W, H, align=(Align.MIN, Align.MIN, Align.MIN))\n")
            }
            is PartGeometry.Cylinder -> {
                sb.append("\nwith BuildPart() as part:\n")
                sb.append("    Cylinder(D / 2, L, align=(Align.CENTER, Align.CENTER, Align.MIN))\n")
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
        if (part is PartGeometry.Plate) sb.append(assumedLine("#", st)).append("\n")
        sb.append("\nV = App.Vector\n")
        sb.append("doc = App.newDocument(\"${m.stem}\")\n")
        sb.append("body = doc.addObject(\"PartDesign::Body\", \"Body\")\n")
        sb.append("sk = body.newObject(\"Sketcher::SketchObject\", \"Profile\")\n")
        sb.append("sk.Support = (next(o for o in body.Origin.OriginFeatures if o.Role == \"XY_Plane\"), [\"\"])\n")
        sb.append("sk.MapMode = \"FlatFace\"\n\n")
        sb.append("def named(constraint, name):\n    idx = sk.addConstraint(constraint)\n    sk.renameConstraint(idx, name)\n    return idx\n\n")
        when (part) {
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
                        for cx, cy in [(ex, ey), (ex + px, ey), (ex, W - ey), (ex + px, W - ey)]:
                            sk.addGeometry(Part.Circle(V(cx, cy, 0), V(0, 0, 1), d / 2), False)
                        for g in (4, 5, 6, 7):
                            named(Sketcher.Constraint("Diameter", g, d), "d_%d" % (g - 4))
                        named(Sketcher.Constraint("DistanceX", -1, 1, 4, 3, ex), "ex")
                        named(Sketcher.Constraint("DistanceY", -1, 1, 4, 3, ey), "ey_assumed_equal_ex")
                        sk.addConstraint(Sketcher.Constraint("Horizontal", 4, 3, 5, 3))
                        named(Sketcher.Constraint("DistanceX", 4, 3, 5, 3, px), "px")
                        sk.addConstraint(Sketcher.Constraint("Vertical", 4, 3, 6, 3))
                        named(Sketcher.Constraint("DistanceY", 4, 3, 6, 3, W - 2 * ey), "hole_pitch_y_assumed")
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
