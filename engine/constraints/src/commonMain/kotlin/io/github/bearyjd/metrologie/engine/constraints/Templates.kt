package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.FeatureKind

/**
 * The built-in template set (MEASUREMENT_PLANNER section 3.2). All prior means and sigmas are visual/template
 * guesses (PLAUSIBLE defaults taken from the worked examples in the design doc), not measurements.
 *
 * Not built: flanged part (hub, flange, bolt circle) and discrete-count recovery from the recogniser; the geometry
 * program (export) is not part of the template yet.
 */
public object Templates {
    private const val OUT = "Outside jaws"

    /** Resolves a template by id (`plate_rect_holes_2x2`, `block`, `cylinder`, ...), or null. */
    public fun byId(id: String): TemplateDef? {
        Regex("^plate_rect_holes_(\\d+)x(\\d+)$").matchEntire(id)?.let {
            val nx = it.groupValues[1].toInt()
            val ny = it.groupValues[2].toInt()
            return if (nx in 1..6 && ny in 1..6) plateWithHoles(nx, ny) else null
        }
        Regex("^stepped_shaft_(\\d+)$").matchEntire(id)?.let {
            val k = it.groupValues[1].toInt()
            return if (k in 2..8) steppedShaft(k) else null
        }
        return when (id) {
            "block" -> block()
            "cylinder" -> cylinder()
            "cylinder_hollow" -> cylinder(hollow = true)
            "cylinder_hollow_blind" -> cylinder(hollow = true, blindBore = true)
            "l_bracket" -> lBracket()
            "slot_plate" -> slotPlate()
            else -> null
        }
    }

    /** One of each built-in template (plate 2x2, stepped shaft with 3 steps). */
    public fun all(): List<TemplateDef> =
        listOf(plateWithHoles(2, 2), block(), cylinder(), cylinder(hollow = true), cylinder(hollow = true, blindBore = true), steppedShaft(3), lBracket(), slotPlate())

    private fun outside(
        id: String, label: String, kind: TechniqueKind, feature: String, expr: Expr, a: String, b: String, action: String,
        cue: String? = null, caution: String? = null, range: Expr? = null,
    ) = TechniqueDef(id, label, kind, ContactMode.OUTSIDE, feature, expr, a, b, action, cue, caution, 0.0, range, null)

    private fun inside(
        id: String, label: String, kind: TechniqueKind, feature: String, expr: Expr, a: String, b: String, action: String,
        cue: String? = null, caution: String? = null, risk: Double = 0.5, opening: Expr? = null,
    ) = TechniqueDef(id, label, kind, ContactMode.INSIDE, feature, expr, a, b, action, cue, caution, risk, null, opening)

    private fun depth(
        id: String, label: String, feature: String, expr: Expr, a: String, b: String, action: String, cue: String? = null,
        caution: String? = "Which end of the beam is the reference differs between models: check the first depth reading against a known height.",
    ) = TechniqueDef(id, label, TechniqueKind.DEPTH, ContactMode.DEPTH, feature, expr, a, b, action, cue, caution, 0.25)

    private const val SQUARE = "Keep the jaws square to both faces. A tilted caliper reads long."
    private const val SMALL_HOLE = "Small hole: inside-jaw readings are less certain."

    /** Two stock-dimension readings (the second at a different position, a form/jaw-alignment check). */
    private fun TemplateBuilder.stock(name: String, label: String, a: String, b: String, prior: Double, sigma: Double) {
        technique(outside("len_$name", "$label", TechniqueKind.OVERALL, "stock", p(name), a, b,
            "Close the outside jaws across $a and $b.", SQUARE, null, p(name)))
        technique(outside("len_${name}_2", "$label, second position", TechniqueKind.OVERALL, "stock", p(name), a, b,
            "Measure $label again at a different position along the part, closing the outside jaws across $a and $b.", SQUARE, null, p(name)))
        output(name, label, p(name))
    }

    /** Rectangular plate with an [nx] x [ny] grid of through holes (axis-aligned, datum edges B along x and C along y). */
    public fun plateWithHoles(nx: Int = 2, ny: Int = 2): TemplateDef {
        require(nx in 1..6 && ny in 1..6) { "grid size out of range" }
        fun hn(i: Int, j: Int) = j * nx + i + 1
        fun hole(i: Int, j: Int) = "hole[$i,$j]"
        val holes = nx * ny
        return template("plate_rect_holes_${nx}x$ny", 1, "Rectangular plate with $nx x $ny holes") {
            datum("A: the largest flat face (the plate's top)")
            datum("B: the long edge perpendicular to A (x = 0)")
            datum("C: the edge perpendicular to A and B (y = 0)")
            param("L", 60.0, 2.0, "stock", "length along x")
            param("W", 40.0, 2.0, "stock", "width along y")
            param("T", 4.0, 0.5, "stock", "thickness")
            feature("stock", FeatureKind.PLATE, "plate")
            for (j in 0 until ny) for (i in 0 until nx) {
                param("x_${i}_$j", 10.0 + 40.0 * i, 2.0, "holes", "hole ${hn(i, j)} centre x")
                param("y_${i}_$j", 10.0 + 20.0 * j, 2.0, "holes", "hole ${hn(i, j)} centre y")
                param("d_${i}_$j", 5.0, 0.5, "holes", "hole ${hn(i, j)} diameter")
                feature(hole(i, j), FeatureKind.HOLE_THROUGH, "hole ${hn(i, j)}")
            }
            if (holes > 1) param("d", 5.0, 0.5, "holes", "hole diameter (all equal)", activeWith = "equal_diameter")
            param("ex", 10.0, 2.0, "pattern", "datum edge B to first hole column centre", activeWith = "regular_grid")
            param("ey", 10.0, 2.0, "pattern", "datum edge C to first hole row centre", activeWith = "regular_grid")
            if (nx > 1) param("sx", 40.0, 2.0, "pattern", "hole pitch along x", activeWith = "regular_grid")
            if (ny > 1) param("sy", 20.0, 2.0, "pattern", "hole pitch along y", activeWith = "regular_grid")

            stock("L", "length", "datum edge B", "the opposite end", 60.0, 2.0)
            stock("W", "width", "datum edge C", "the opposite long edge", 40.0, 2.0)
            stock("T", "thickness", "the top face (datum A)", "the bottom face", 4.0, 0.5)

            for (j in 0 until ny) for (i in 0 until nx) {
                val n = hn(i, j)
                technique(inside("dia_${i}_$j", "hole $n diameter", TechniqueKind.DIAMETER, hole(i, j), p("d_${i}_$j"),
                    "hole $n", "the opposite wall of hole $n",
                    "Put the upper (inside) jaws into hole $n and open them until both edges touch opposite walls.",
                    "Rock gently and take the largest stable value.", SMALL_HOLE, 0.5, p("d_${i}_$j")))
            }
            // Along x, per row j.
            for (j in 0 until ny) {
                val near = "hole ${hn(0, j)}"
                val far = "hole ${hn(nx - 1, j)}"
                technique(outside("edge_near_x_$j", "datum edge B to $near", TechniqueKind.LIGAMENT, hole(0, j),
                    p("x_0_$j") - 0.5 * p("d_0_$j"), "datum edge B", "the wall of $near nearest B",
                    "Put the fixed jaw on datum edge B and the other jaw tip inside $near on the wall nearest B. The jaws clamp the material between them.",
                    "The jaw tip must fit inside the hole. If it does not, use the other method."))
                technique(outside("edge_far_x_$j", "the far end to $far", TechniqueKind.LIGAMENT, hole(nx - 1, j),
                    p("L") - p("x_${nx - 1}_$j") - 0.5 * p("d_${nx - 1}_$j"), "the end opposite datum B", "the wall of $far nearest that end",
                    "Put the fixed jaw on the end opposite datum edge B and the other jaw tip inside $far on the wall nearest that end.",
                    "The jaw tip must fit inside the hole. If it does not, use the other method."))
                for (i in 0 until nx - 1) {
                    val a = hn(i, j)
                    val b = hn(i + 1, j)
                    val pitch = p("x_${i + 1}_$j") - p("x_${i}_$j")
                    val dsum = 0.5 * (p("d_${i}_$j") + p("d_${i + 1}_$j"))
                    technique(outside("pitch_lig_x_${i}_$j", "hole $a to hole $b (web)", TechniqueKind.LIGAMENT, hole(i, j), pitch - dsum,
                        "the wall of hole $a facing hole $b", "the wall of hole $b facing hole $a",
                        "Put one jaw tip in each hole, on the walls facing each other. The jaws clamp the web of material between them."))
                    technique(inside("pitch_span_x_${i}_$j", "hole $a to hole $b (far walls)", TechniqueKind.SPAN, hole(i, j), pitch + dsum,
                        "the far wall of hole $a", "the far wall of hole $b",
                        "Put one inside jaw edge on the far wall of hole $a and the other on the far wall of hole $b.",
                        null, "This reading is the pitch plus one diameter.", 0.25))
                }
            }
            // Along y, per column i.
            for (i in 0 until nx) {
                val near = "hole ${hn(i, 0)}"
                val far = "hole ${hn(i, ny - 1)}"
                technique(outside("edge_near_y_$i", "datum edge C to $near", TechniqueKind.LIGAMENT, hole(i, 0),
                    p("y_${i}_0") - 0.5 * p("d_${i}_0"), "datum edge C", "the wall of $near nearest C",
                    "Put the fixed jaw on datum edge C and the other jaw tip inside $near on the wall nearest C. The jaws clamp the material between them.",
                    "The jaw tip must fit inside the hole. If it does not, use the other method."))
                technique(outside("edge_far_y_$i", "the far long edge to $far", TechniqueKind.LIGAMENT, hole(i, ny - 1),
                    p("W") - p("y_${i}_${ny - 1}") - 0.5 * p("d_${i}_${ny - 1}"), "the long edge opposite datum C", "the wall of $far nearest that edge",
                    "Put the fixed jaw on the long edge opposite datum edge C and the other jaw tip inside $far on the wall nearest that edge.",
                    "The jaw tip must fit inside the hole. If it does not, use the other method."))
                for (j in 0 until ny - 1) {
                    val a = hn(i, j)
                    val b = hn(i, j + 1)
                    val pitch = p("y_${i}_${j + 1}") - p("y_${i}_$j")
                    val dsum = 0.5 * (p("d_${i}_$j") + p("d_${i}_${j + 1}"))
                    technique(outside("pitch_lig_y_${i}_$j", "hole $a to hole $b (web)", TechniqueKind.LIGAMENT, hole(i, j), pitch - dsum,
                        "the wall of hole $a facing hole $b", "the wall of hole $b facing hole $a",
                        "Put one jaw tip in each hole, on the walls facing each other. The jaws clamp the web of material between them."))
                    technique(inside("pitch_span_y_${i}_$j", "hole $a to hole $b (far walls)", TechniqueKind.SPAN, hole(i, j), pitch + dsum,
                        "the far wall of hole $a", "the far wall of hole $b",
                        "Put one inside jaw edge on the far wall of hole $a and the other on the far wall of hole $b.",
                        null, "This reading is the pitch plus one diameter.", 0.25))
                }
            }

            if (holes > 1) {
                assumption("equal_diameter", AssumptionKind.EQUAL_DIAMETER, "All holes have the same diameter",
                    "Each hole gets its own diameter parameter, so every hole needs its own diameter reading.",
                    tests = (0 until ny).flatMap { j -> (0 until nx).map { i -> i to j } }.drop(1).map { (i, j) -> "dia_${i}_$j" },
                    ties = (0 until ny).flatMap { j -> (0 until nx).map { i -> "d_${i}_$j" to p("d") } }.toMap())
            }
            val gridTies = linkedMapOf<String, Expr>()
            for (j in 0 until ny) for (i in 0 until nx) {
                gridTies["x_${i}_$j"] = if (nx > 1 && i > 0) p("ex") + i.toDouble() * p("sx") else p("ex")
                gridTies["y_${i}_$j"] = if (ny > 1 && j > 0) p("ey") + j.toDouble() * p("sy") else p("ey")
            }
            val gridTests = buildList {
                for (j in 1 until ny) add("edge_near_x_$j")
                for (i in 1 until nx) add("edge_near_y_$i")
                for (j in 1 until ny) if (nx > 1) add("pitch_lig_x_0_$j")
                for (i in 1 until nx) if (ny > 1) add("pitch_lig_y_${i}_0")
            }
            assumption("regular_grid", AssumptionKind.REGULAR_GRID, "Holes lie on a regular, axis-aligned grid",
                "Each hole gets its own centre coordinates, so every hole needs its own position readings.",
                tests = gridTests, ties = gridTies)
            val centred = linkedMapOf<String, Expr>()
            centred["ex"] = if (nx > 1) (p("L") - (nx - 1).toDouble() * p("sx")) / 2.0 else p("L") / 2.0
            centred["ey"] = if (ny > 1) (p("W") - (ny - 1).toDouble() * p("sy")) / 2.0 else p("W") / 2.0
            assumption("centred_pattern", AssumptionKind.CENTRED_PATTERN, "The hole pattern is centred on the plate",
                "The two edge offsets become free parameters again.", defaultOn = false,
                tests = listOf("edge_far_x_0", "edge_far_y_0"), ties = centred)

            for (j in 0 until ny) for (i in 0 until nx) {
                output("hole_dia_${i}_$j", "hole ${hn(i, j)} diameter", p("d_${i}_$j"), key = i == 0 && j == 0)
                output("hole_x_${i}_$j", "hole ${hn(i, j)} centre x from datum B", p("x_${i}_$j"), key = i == 0 && j == 0)
                output("hole_y_${i}_$j", "hole ${hn(i, j)} centre y from datum C", p("y_${i}_$j"), key = i == 0 && j == 0)
            }
            if (nx > 1) output("pitch_x", "hole pitch along x", p("x_1_0") - p("x_0_0"), key = true)
            if (ny > 1) output("pitch_y", "hole pitch along y", p("y_0_1") - p("y_0_0"), key = true)
        }
    }

    /** Rectangular block: length, width, height. */
    public fun block(): TemplateDef = template("block", 1, "Rectangular block") {
        datum("A: the largest flat face"); datum("B: the longest edge perpendicular to A"); datum("C: perpendicular to A and B")
        param("L", 60.0, 2.0, "stock", "length"); param("W", 40.0, 2.0, "stock", "width"); param("T", 20.0, 2.0, "stock", "height")
        feature("stock", FeatureKind.BLOCK, "block")
        stock("L", "length", "datum edge B", "the opposite face", 60.0, 2.0)
        stock("W", "width", "datum edge C", "the opposite face", 40.0, 2.0)
        stock("T", "height", "the top face (datum A)", "the bottom face", 20.0, 2.0)
    }

    /** Cylinder: diameter and length; optionally hollow (bore) and optionally with a blind bore depth. */
    public fun cylinder(hollow: Boolean = false, blindBore: Boolean = false): TemplateDef {
        require(hollow || !blindBore) { "a blind bore needs a hollow cylinder" }
        val id = if (!hollow) "cylinder" else if (blindBore) "cylinder_hollow_blind" else "cylinder_hollow"
        return template(id, 1, if (hollow) "Hollow cylinder" else "Cylinder") {
            datum("Axis: the cylinder axis"); datum("A: the end face")
            param("D", 30.0, 5.0, "stock", "outside diameter")
            param("H", 40.0, 5.0, "stock", "length")
            feature("stock", FeatureKind.CYLINDER, "cylinder")
            val cue = "Rock the caliper slightly across the part and take the smallest stable value."
            technique(outside("dia_a", "outside diameter", TechniqueKind.DIAMETER, "stock", p("D"), "one side of the part", "the opposite side",
                "Close the jaws across the round part at mid-length. Rock the caliper slightly across the part.", cue, null, p("D")))
            technique(outside("dia_b", "outside diameter at 90 degrees", TechniqueKind.DIAMETER, "stock", p("D"), "one side of the part", "the opposite side",
                "Measure the diameter again at mid-length, turned 90 degrees around the axis from the first reading.", cue, null, p("D")))
            technique(outside("dia_c", "outside diameter at the other end", TechniqueKind.DIAMETER, "stock", p("D"), "one side of the part", "the opposite side",
                "Measure the diameter near the other end of the part.", cue, null, p("D")))
            technique(outside("len_H", "length", TechniqueKind.OVERALL, "stock", p("H"), "one end face", "the other end face",
                "Close the outside jaws across the two end faces, parallel to the axis.", SQUARE, null, p("H")))
            technique(outside("len_H_2", "length, second position", TechniqueKind.OVERALL, "stock", p("H"), "one end face", "the other end face",
                "Measure the length again at a different angle around the axis.", SQUARE, null, p("H")))
            output("D", "outside diameter", p("D"), key = true)
            output("H", "length", p("H"), key = true)
            if (hollow) {
                param("Di", 20.0, 5.0, "bore", "bore diameter")
                feature("bore", FeatureKind.BORE, "bore")
                technique(inside("dia_i_a", "bore diameter", TechniqueKind.DIAMETER, "bore", p("Di"), "one side of the bore", "the opposite side",
                    "Put the upper (inside) jaws into the bore and open them until both edges touch opposite walls.",
                    "Rock gently and take the largest stable value.", SMALL_HOLE, 0.5, p("Di")))
                technique(inside("dia_i_b", "bore diameter at 90 degrees", TechniqueKind.DIAMETER, "bore", p("Di"), "one side of the bore", "the opposite side",
                    "Measure the bore diameter again, turned 90 degrees around the axis.", "Rock gently and take the largest stable value.", SMALL_HOLE, 0.5, p("Di")))
                technique(outside("wall", "wall thickness", TechniqueKind.LIGAMENT, "bore", 0.5 * (p("D") - p("Di")), "the outside surface", "the bore wall",
                    "Put one jaw tip in the bore and the other on the outside surface across the rim, so the jaws clamp the wall.",
                    "Check that the jaws cross the rim square to the axis.", "A check on the bore diameter, which is usually the weakest reading."))
                output("Di", "bore diameter", p("Di"), key = true)
                output("wall", "wall thickness", 0.5 * (p("D") - p("Di")))
                if (blindBore) {
                    param("Hb", 30.0, 5.0, "bore", "bore depth")
                    technique(depth("depth_Hb", "bore depth", "bore", p("Hb"), "the end face around the bore", "the bottom of the bore",
                        "Rest the end of the beam flat on the end face. Slide the depth rod down until it touches the bottom of the bore.",
                        "Hold the beam square to the end face."))
                    output("Hb", "bore depth", p("Hb"), key = true)
                }
            }
        }
    }

    /**
     * Stepped shaft with [steps] steps: diameters `D_i` and step lengths `l_i` counted from the datum end face. Lengths
     * can be read as segments (chain) or as cumulative positions (baseline, depth rod); the planner compares both.
     */
    public fun steppedShaft(steps: Int = 3): TemplateDef {
        require(steps in 2..8)
        return template("stepped_shaft_$steps", 1, "Stepped shaft with $steps steps") {
            datum("A: the datum end face (step 1 side)"); datum("Axis: the shaft axis")
            for (k in 1..steps) {
                param("D_$k", 20.0, 3.0, "diameters", "step $k diameter")
                param("l_$k", 20.0, 3.0, "lengths", "step $k length")
                feature("step[$k]", FeatureKind.STEP, "step $k")
            }
            for (k in 1..steps) {
                technique(outside("dia_$k", "step $k diameter", TechniqueKind.DIAMETER, "step[$k]", p("D_$k"), "one side of step $k", "the opposite side",
                    "Close the jaws across step $k. Rock the caliper slightly across the part.", "Take the smallest stable value while rocking.", null, p("D_$k")))
                technique(outside("seg_$k", "step $k length", TechniqueKind.LIGAMENT, "step[$k]", p("l_$k"), "the shoulder at the start of step $k", "the shoulder at its end",
                    "Close the outside jaws across the two shoulder faces that bound step $k.", "The jaws must sit square on the shoulder faces.", null, p("l_$k")))
                var pos: Expr = p("l_1")
                for (q in 2..k) pos = pos + p("l_$q")
                technique(depth("pos_$k", "position of the end of step $k from the datum end face", "step[$k]", pos,
                    "the datum end face", "the shoulder at the end of step $k",
                    "Rest the end of the beam flat on the datum end face. Slide the depth rod along the shaft until it touches the shoulder at the end of step $k.",
                    "Hold the beam parallel to the axis."))
                output("D_$k", "step $k diameter", p("D_$k"), key = true)
                output("l_$k", "step $k length", p("l_$k"), key = true)
            }
            output("total", "overall length", (1..steps).map { p("l_$it") }.reduce { a, b -> a + b })
        }
    }

    /** L-bracket: two legs, width and two thicknesses (right angle is assumed by the model, not estimated). */
    public fun lBracket(): TemplateDef = template("l_bracket", 1, "L-bracket") {
        datum("A: the outside face of leg 1"); datum("B: the end of leg 1"); datum("C: the side face")
        param("A", 50.0, 3.0, "legs", "leg 1 outer length")
        param("B", 40.0, 3.0, "legs", "leg 2 outer length")
        param("Wd", 30.0, 3.0, "legs", "width along the bend")
        param("t1", 3.0, 0.5, "legs", "leg 1 thickness")
        param("t2", 3.0, 0.5, "legs", "leg 2 thickness")
        feature("leg[1]", FeatureKind.PLATE, "leg 1"); feature("leg[2]", FeatureKind.PLATE, "leg 2")
        feature("stock", FeatureKind.OTHER, "bracket") // the width belongs to both legs
        technique(outside("outer_A", "leg 1 outer length", TechniqueKind.OVERALL, "leg[1]", p("A"), "the end of leg 1", "the outside face of leg 2",
            "Close the outside jaws from the end of leg 1 to the outside face of leg 2.", SQUARE, null, p("A")))
        technique(outside("outer_B", "leg 2 outer length", TechniqueKind.OVERALL, "leg[2]", p("B"), "the end of leg 2", "the outside face of leg 1",
            "Close the outside jaws from the end of leg 2 to the outside face of leg 1.", SQUARE, null, p("B")))
        technique(outside("width", "width", TechniqueKind.OVERALL, "stock", p("Wd"), "one side face", "the other side face",
            "Close the outside jaws across the two side faces.", SQUARE, null, p("Wd")))
        technique(outside("thick_1", "leg 1 thickness", TechniqueKind.OVERALL, "leg[1]", p("t1"), "the inside face of leg 1", "the outside face of leg 1",
            "Close the outside jaws across leg 1 near its end.", SQUARE))
        technique(outside("thick_2", "leg 2 thickness", TechniqueKind.OVERALL, "leg[2]", p("t2"), "the inside face of leg 2", "the outside face of leg 2",
            "Close the outside jaws across leg 2 near its end.", SQUARE))
        technique(outside("inner_A", "leg 1 inner length", TechniqueKind.LIGAMENT, "leg[1]", p("A") - p("t2"), "the end of leg 1", "the inside face of leg 2",
            "Put the fixed jaw on the end of leg 1 and the other jaw tip on the inside face of leg 2.", SQUARE))
        technique(outside("inner_B", "leg 2 inner length", TechniqueKind.LIGAMENT, "leg[2]", p("B") - p("t1"), "the end of leg 2", "the inside face of leg 1",
            "Put the fixed jaw on the end of leg 2 and the other jaw tip on the inside face of leg 1.", SQUARE))
        technique(depth("depth_B", "leg 2 inner height", "leg[2]", p("B") - p("t1"), "the end of leg 2", "the inside face of leg 1",
            "Rest the end of the beam flat on the end of leg 2. Slide the depth rod down until it touches the inside face of leg 1.",
            "Hold the beam square to the end of leg 2."))
        technique(TechniqueDef("step_A", "leg 1 inner length (step mode)", TechniqueKind.STEP, ContactMode.STEP, "leg[1]", p("A") - p("t2"),
            "the end of leg 1", "the inside face of leg 2", "Use your caliper's step faces as shown in the diagram for your model. Seat them on the end of leg 1 and the inside face of leg 2.",
            null, "Step offsets for this caliper are unverified.", 0.5))
        output("A", "leg 1 outer length", p("A"), key = true); output("B", "leg 2 outer length", p("B"), key = true)
        output("Wd", "width", p("Wd")); output("t1", "leg 1 thickness", p("t1")); output("t2", "leg 2 thickness", p("t2"))
        output("inner_A", "leg 1 inner length", p("A") - p("t2")); output("inner_B", "leg 2 inner length", p("B") - p("t1"))
    }

    /** Rectangular plate with one through slot along x. The slot may be assumed centred across the width. */
    public fun slotPlate(): TemplateDef = template("slot_plate", 1, "Plate with a through slot") {
        datum("A: the largest flat face"); datum("B: the end edge (x = 0)"); datum("C: the long edge (y = 0)")
        param("L", 60.0, 2.0, "stock", "length"); param("W", 40.0, 2.0, "stock", "width"); param("T", 4.0, 0.5, "stock", "thickness")
        param("sw", 8.0, 1.0, "slot", "slot width"); param("sl", 30.0, 2.0, "slot", "slot length")
        param("ex", 15.0, 2.0, "slot", "datum B to the near slot end"); param("ey", 16.0, 2.0, "slot", "datum C to the near slot side")
        feature("stock", FeatureKind.PLATE, "plate"); feature("slot", FeatureKind.SLOT, "slot")
        stock("L", "length", "datum edge B", "the opposite end", 60.0, 2.0)
        stock("W", "width", "datum edge C", "the opposite long edge", 40.0, 2.0)
        stock("T", "thickness", "the top face (datum A)", "the bottom face", 4.0, 0.5)
        technique(depth("T_depth", "thickness (depth rod, through the slot)", "slot", p("T"), "the top face", "the bottom face",
            "Rest the end of the beam on the top face next to the slot. Lower the depth rod through the slot until it touches the bottom face.",
            "A reading equal to the thickness confirms the slot is through."))
        technique(inside("slot_w", "slot width", TechniqueKind.WIDTH, "slot", p("sw"), "one slot wall", "the opposite slot wall",
            "Put the inside jaws in the slot at mid-length, square to the walls, and open them until they touch.",
            "Keep the jaws parallel to the slot walls.", null, 0.5, p("sw")))
        technique(inside("slot_l", "slot length", TechniqueKind.WIDTH, "slot", p("sl"), "one slot end", "the other slot end",
            "Put the inside jaws in the slot along its length and open them until they touch both ends.", "Keep the jaws parallel to the slot walls.", null, 0.25))
        technique(outside("lig_end_near", "datum B to the near slot end", TechniqueKind.LIGAMENT, "slot", p("ex"), "datum edge B", "the slot end nearest B",
            "Put the fixed jaw on datum edge B and the other jaw tip in the slot against the end wall nearest B."))
        technique(outside("lig_end_far", "the far end to the slot", TechniqueKind.LIGAMENT, "slot", p("L") - p("ex") - p("sl"), "the end opposite datum B", "the slot end nearest that end",
            "Put the fixed jaw on the end opposite datum edge B and the other jaw tip in the slot against the nearest end wall."))
        technique(outside("lig_side_near", "datum C to the slot", TechniqueKind.LIGAMENT, "slot", p("ey"), "datum edge C", "the slot wall nearest C",
            "Put the fixed jaw on datum edge C and the other jaw tip in the slot against the wall nearest C."))
        technique(outside("lig_side_far", "the far long edge to the slot", TechniqueKind.LIGAMENT, "slot", p("W") - p("ey") - p("sw"), "the long edge opposite datum C", "the slot wall nearest that edge",
            "Put the fixed jaw on the long edge opposite datum edge C and the other jaw tip in the slot against the nearest wall."))
        assumption("centred_slot", AssumptionKind.CENTRED_PATTERN, "The slot is centred across the width",
            "The side offset becomes a free parameter again.", tests = listOf("lig_side_far"), ties = mapOf("ey" to (p("W") - p("sw")) / 2.0))
        for (n in listOf("sw", "sl", "ex", "ey")) output(n, params0(n), p(n), key = n == "sw" || n == "sl")
    }

    private fun params0(n: String) = when (n) {
        "sw" -> "slot width"; "sl" -> "slot length"; "ex" -> "datum B to the near slot end"; else -> "datum C to the near slot side"
    }
}
