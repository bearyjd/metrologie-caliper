package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.Parts
import io.github.bearyjd.metrologie.geometry.Profiles
import io.github.bearyjd.metrologie.geometry.Revolve
import io.github.bearyjd.metrologie.geometry.SlotSpec
import io.github.bearyjd.metrologie.geometry.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The parametric part a template describes, with the coordinate convention shared by every exporter: prismatic
 * parts have their lower-left-bottom corner at the origin; a cylinder has its axis on z, base at z = 0, centred on
 * x = y = 0. Millimetres.
 *
 * The 4-hole plate template (`rect_plate_4_holes`) has parameters L, W, T (plate), d (hole diameter), ex (edge
 * distance of the first hole column) and px (hole pitch along x), and optionally ey (edge distance of the first hole
 * row) and py (hole pitch along y). The app's own plate template determines ey and py from readings, and then the rows
 * sit at y = ey and y = ey + py. A model without them falls back to a documented convention: ey = ex, and the second row
 * at y = W - ey. That is an ASSUMED layout, not a measured value, and every exporter says so.
 *
 * `cylinder_hollow` (D, L, Di) and `cylinder_hollow_blind` (D, L, Di, Hb) are a [BoredCylinder]; `stepped_shaft_<n>` (D_k and l_k
 * for k = 1..n, n from 2 to 8) is a [SteppedShaft]. Every other plate with round holes is a `rect_plate_hole_grid`, see [PlateGrid].
 * `slot_plate` (L, W, T, sw, sl, ex, ey) is a [SlotPlate] and `l_bracket` (A, B, Wd, t1, t2) an [LBracket].
 */
public sealed class PartGeometry {
    public abstract val templateId: String

    /** Closed-form volume of the ideal (non-tessellated) part, mm^3. */
    public abstract fun analyticVolume(): Double

    /** Size of the axis-aligned bounding box (x, y, z), mm. */
    public abstract fun boundingSize(): Triple<Double, Double, Double>

    /** What the shape takes for granted and no reading says; every file states it. */
    public open val assumedShape: String? get() = null

    /** Triangle mesh; circles are inscribed polygons within [chordTol] mm. */
    public abstract fun mesh(chordTol: Double = Parts.DEFAULT_CHORD_TOL): Mesh

    public data class Plate(val l: Double, val w: Double, val t: Double, val d: Double, val ex: Double, val px: Double, /** Null when the model has no such parameter. */ val eyMm: Double? = null, val pyMm: Double? = null) : PartGeometry() {
        override val templateId: String get() = PLATE
        /** The model's own value; ASSUMED equal to the x edge margin when it has none. */
        val ey: Double get() = eyMm ?: ex
        /** y of the second hole row: from the model's pitch; ASSUMED at the same margin from the far edge when it has none. */
        val row2: Double get() = if (pyMm != null) ey + pyMm else w - ey
        public fun holeCentres(): List<Pair<Double, Double>> = listOf(ex to ey, ex + px to ey, ex to row2, ex + px to row2)
        override fun analyticVolume(): Double = (l * w - 4 * PI * d * d / 4) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        override fun mesh(chordTol: Double): Mesh = Parts.plate(l, w, t, holeCentres().map { HoleSpec(it.first, it.second, d) }, chordTol = chordTol)
        init {
            require((listOf(l, w, t, d, ex, px) + listOfNotNull(eyMm, pyMm)).all { it.isFinite() && it > 0 }) { "plate parameters must be positive" }
            val r = d / 2
            require(ex - r > 0 && ex + px + r < l && ey - r > 0 && row2 + r < w) { "holes must lie inside the plate" }
            require(px > d && row2 - ey > d) { "holes overlap" }
        }
    }

    /**
     * Plate with [nx] x [ny] round through holes, row by row from the corner x = y = 0 (`rect_plate_hole_grid`): any number of holes, and
     * 2 x 2 holes that do not share one diameter or a regular grid. With [regular] the holes are placed by ex, ey and the pitches px, py,
     * otherwise hole (i, j) has its own centre x_i_j, y_i_j. With [equal] they share the diameter d, otherwise each has its own d_i_j.
     */
    public data class PlateGrid(val l: Double, val w: Double, val t: Double, val nx: Int, val ny: Int, val holes: List<HoleSpec>, val regular: Boolean, val equal: Boolean) : PartGeometry() {
        override val templateId: String get() = PLATE_GRID
        override fun analyticVolume(): Double = (l * w - holes.sumOf { PI * it.diameter * it.diameter / 4 }) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        /** Corners of every hole's circle in the scripts: as fine as the mesh for the largest hole, finer than the mesh for a smaller one. */
        internal fun segments(): Int = Profiles.circleSegments(holes.maxOf { it.diameter } / 2, chordTol(Parts.DEFAULT_CHORD_TOL))
        private fun chordTol(limit: Double) = cutoutChordTol(analyticVolume() / t, holes.sumOf { it.diameter / 2 }, limit)
        override fun mesh(chordTol: Double): Mesh = Parts.plate(l, w, t, holes, chordTol = chordTol(chordTol))
        init {
            require(nx in GRID && ny in GRID && holes.size == nx * ny) { "a plate has ${GRID.first} to ${GRID.last} holes along each side" }
            require((listOf(l, w, t) + holes.flatMap { listOf(it.cx, it.cy, it.diameter) }).all { it.isFinite() && it > 0 }) { "plate parameters must be positive" }
            require(thick(t) && holes.all { thick(it.diameter) }) { "the thickness or a hole diameter is below ${mm(MIN_FEATURE)}" }
            for ((k, h) in holes.withIndex()) {
                val r = h.diameter / 2
                require(listOf(h.cx - r, l - h.cx - r, h.cy - r, w - h.cy - r).all(::thick)) { "hole ${k + 1} does not lie inside the plate: at least ${mm(MIN_FEATURE)} must be left to every edge. Check its position and diameter readings" }
                for (o in 0 until k) require(thick(hypot(holes[o].cx - h.cx, holes[o].cy - h.cy) - r - holes[o].diameter / 2)) {
                    "holes ${o + 1} and ${k + 1} overlap: at least ${mm(MIN_FEATURE)} must be left between them. Check their diameter and pitch readings"
                }
            }
        }
    }

    /**
     * Plate with one through slot along x (`slot_plate`). [slotLength] is measured from end to end, [ex] from the edge x = 0 to the near end
     * and [ey] from the edge y = 0 to the near side. ASSUMED: semicircular ends, which no reading tells from any others.
     */
    public data class SlotPlate(val l: Double, val w: Double, val t: Double, val slotWidth: Double, val slotLength: Double, val ex: Double, val ey: Double) : PartGeometry() {
        override val templateId: String get() = SLOT_PLATE
        override val assumedShape: String get() = "the slot is taken to have semicircular ends, to run parallel to the edge L and to go straight through"
        override fun analyticVolume(): Double = (l * w - (slotLength - slotWidth) * slotWidth - PI * slotWidth * slotWidth / 4) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        /** The straight sides between the round ends, from ([x0], [y]) to ([x1], [y]) on the middle line. */
        internal val x0: Double get() = ex + slotWidth / 2
        internal val x1: Double get() = ex + slotLength - slotWidth / 2
        internal val y: Double get() = ey + slotWidth / 2
        private fun chordTol(limit: Double) = cutoutChordTol(analyticVolume() / t, slotWidth / 2, limit)
        internal fun segments(): Int = Profiles.circleSegments(slotWidth / 2, chordTol(Parts.DEFAULT_CHORD_TOL))
        override fun mesh(chordTol: Double): Mesh = Parts.plate(l, w, t, slots = listOf(SlotSpec(x0, y, x1, y, slotWidth)), chordTol = chordTol(chordTol))
        init {
            require(listOf(l, w, t, slotWidth, slotLength, ex, ey).all { it.isFinite() && it > 0 }) { "slot plate parameters must be positive" }
            require(thick(t) && thick(slotWidth)) { "the thickness or the slot width is below ${mm(MIN_FEATURE)}" }
            require(thick(slotLength - slotWidth)) { "the slot (${mm(slotLength)} long) is not longer than it is wide (${mm(slotWidth)}). Check the two readings, or use the plate with one hole if the opening is round" }
            require(listOf(ex, l - ex - slotLength, ey, w - ey - slotWidth).all(::thick)) { "the slot does not lie inside the plate: at least ${mm(MIN_FEATURE)} must be left to every edge. Check the slot's position, length and width readings" }
        }
    }

    /**
     * L-bracket (`l_bracket`): an outline in the xy plane, extruded by [width] along z. Leg 1 lies along x, [a] long and [t1] thick; leg 2
     * along y, [b] long and [t2] thick. [a] and [b] are outer lengths, so each includes the thickness of the other leg.
     */
    public data class LBracket(val a: Double, val b: Double, val width: Double, val t1: Double, val t2: Double) : PartGeometry() {
        override val templateId: String get() = L_BRACKET
        override val assumedShape: String get() = "the legs are taken to be flat, equally wide and square to each other, with sharp corners and without fillet, chamfer or holes"
        override fun analyticVolume(): Double = (a * t1 + (b - t1) * t2) * width
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(a, b, width)
        override fun mesh(chordTol: Double): Mesh = Parts.lBracket(a, b, tx = t2, ty = t1, width = width)
        init {
            require(listOf(a, b, width, t1, t2).all { it.isFinite() && it > 0 }) { "L-bracket parameters must be positive" }
            require(thick(width) && thick(t1) && thick(t2)) { "the width or a leg thickness is below ${mm(MIN_FEATURE)}" }
            // Without a leg that reaches past the other the part is a block, and two of the readings are not in it.
            require(thick(a - t2)) { "leg 1 (${mm(a)} long) does not reach past leg 2 (${mm(t2)} thick) by at least ${mm(MIN_FEATURE)}. Check the two readings" }
            require(thick(b - t1)) { "leg 2 (${mm(b)} long) does not reach past leg 1 (${mm(t1)} thick) by at least ${mm(MIN_FEATURE)}. Check the two readings" }
        }
    }

    public data class Block(val l: Double, val w: Double, val h: Double) : PartGeometry() {
        override val templateId: String get() = BLOCK
        override fun analyticVolume(): Double = l * w * h
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, h)
        override fun mesh(chordTol: Double): Mesh = Parts.block(l, w, h)
        init { require(listOf(l, w, h).all { it.isFinite() && it > 0 }) { "block parameters must be positive" } }
    }

    public data class Cylinder(val d: Double, val len: Double) : PartGeometry() {
        override val templateId: String get() = CYLINDER
        override fun analyticVolume(): Double = PI * d * d / 4 * len
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(d, d, len)
        override fun mesh(chordTol: Double): Mesh = Parts.cylinder(d, len, chordTol = stockChordTol(d / 2, chordTol))
        init { require(listOf(d, len).all { it.isFinite() && it > 0 }) { "cylinder parameters must be positive" } }
    }

    /** A part turned about the z axis. */
    public sealed class Turned : PartGeometry() {
        /** Half section as (radius, z), counter-clockwise from the lowest point. */
        internal abstract fun meridian(): List<Vec2>
        internal abstract val largestDiameter: Double
        /** Corners of every circle, fine enough for the largest one. One number for all, see [Revolve]. */
        internal fun segments(chordTol: Double = Parts.DEFAULT_CHORD_TOL): Int =
            Profiles.circleSegments(largestDiameter / 2, stockChordTol(largestDiameter / 2, chordTol))
        override fun mesh(chordTol: Double): Mesh = Revolve.revolve(meridian(), segments(chordTol))
    }

    /**
     * Cylinder with a bore of diameter [bore], through (`cylinder_hollow`) or, with a [depth], blind (`cylinder_hollow_blind`). No
     * reading says where the bore sits or what its floor looks like: ASSUMED coaxial, with a flat floor, open at the end z = [len].
     */
    public data class BoredCylinder(val d: Double, val len: Double, val bore: Double, val depth: Double? = null) : Turned() {
        override val templateId: String get() = if (depth == null) CYLINDER_HOLLOW else CYLINDER_HOLLOW_BLIND
        override val largestDiameter: Double get() = d
        override val assumedShape: String get() =
            if (depth == null) "the bore is taken to be coaxial with the outside and to go straight through"
            else "the bore is taken to be coaxial with the outside, to have a flat floor and to open at the end z = L"
        override fun analyticVolume(): Double = PI / 4 * (d * d * len - bore * bore * (depth ?: len))
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(d, d, len)
        override fun meridian(): List<Vec2> =
            if (depth == null) listOf(Vec2(bore / 2, 0.0), Vec2(d / 2, 0.0), Vec2(d / 2, len), Vec2(bore / 2, len))
            else listOf(Vec2(0.0, 0.0), Vec2(d / 2, 0.0), Vec2(d / 2, len), Vec2(bore / 2, len), Vec2(bore / 2, len - depth), Vec2(0.0, len - depth))
        init {
            require(listOfNotNull(d, len, bore, depth).all { it.isFinite() && it > 0 }) { "hollow cylinder parameters must be positive" }
            require(thick((d - bore) / 2)) { "the bore (${mm(bore)}) leaves no wall inside the outside diameter (${mm(d)}): a wall must be at least ${mm(MIN_FEATURE)}. Check the two diameter readings" }
            require(thick(bore) && thick(len) && (depth == null || thick(depth))) { "a length, bore or bore depth is below ${mm(MIN_FEATURE)}" }
            require(depth == null || thick(len - depth)) { "the bore depth (${mm(depth!!)}) leaves no floor in the length (${mm(len)}): a floor must be at least ${mm(MIN_FEATURE)}. Check the two readings, or use the hollow cylinder template if the bore goes through" }
        }
    }

    /**
     * Coaxial steps along z (`stepped_shaft_<n>`), the first from the datum end face z = 0. ASSUMED round and coaxial with flat, square
     * shoulders: no reading says anything about a chamfer, a fillet or a groove.
     */
    public data class SteppedShaft(val diameters: List<Double>, val lengths: List<Double>) : Turned() {
        override val templateId: String get() = "stepped_shaft_${diameters.size}"
        override val largestDiameter: Double get() = diameters.max()
        override val assumedShape: String get() = "the steps are taken to be round and coaxial and to meet at flat, square shoulders without chamfer, fillet or groove"
        /** z of the end faces and shoulders: 0, l_1, l_1 + l_2, ... */
        public val positions: List<Double> get() = lengths.runningFold(0.0) { z, l -> z + l }
        override fun analyticVolume(): Double = diameters.indices.sumOf { PI * diameters[it] * diameters[it] / 4 * lengths[it] }
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(largestDiameter, largestDiameter, positions.last())
        override fun meridian(): List<Vec2> {
            val z = positions
            return listOf(Vec2(0.0, 0.0)) + diameters.indices.flatMap { listOf(Vec2(diameters[it] / 2, z[it]), Vec2(diameters[it] / 2, z[it + 1])) } + Vec2(0.0, z.last())
        }
        init {
            require(diameters.size in STEPS && lengths.size == diameters.size) { "a stepped shaft has ${STEPS.first} to ${STEPS.last} steps, each with a diameter and a length" }
            require((diameters + lengths).all { it.isFinite() && it > 0 }) { "stepped shaft parameters must be positive" }
            for (k in diameters.indices) require(thick(diameters[k]) && thick(lengths[k])) { "step ${k + 1} is smaller than ${mm(MIN_FEATURE)}" }
            // Without a shoulder only the sum of the two lengths would be in the part, and the two could not be told apart again.
            for (k in 1 until diameters.size) require(thick(abs(diameters[k] - diameters[k - 1]) / 2)) {
                "steps $k and ${k + 1} have no shoulder between them (${mm(diameters[k - 1])} and ${mm(diameters[k])}): it must be at least ${mm(MIN_FEATURE)} high. Check the two readings, or use a shaft with fewer steps"
            }
        }
    }

    public companion object {
        /**
         * Thinnest wall, floor or shoulder that is exported, mm. ASSUMED: one display step of a 0.01 mm caliper, below which two
         * readings do not show that there is one. Not a print limit: a wall this thin cannot be printed.
         */
        internal const val MIN_FEATURE: Double = 0.01
        /** The sizes are decimals; a difference that lands on the limit must not fall under it in binary. */
        private fun thick(v: Double): Boolean = v >= MIN_FEATURE - 1e-9
        private fun mm(v: Double): String = Fmt.num(v, 4) + " mm"

        /** Holes along one side that the engine's template allows. */
        private val GRID = 1..6
        /** The estimator ties the holes to the grid exactly; this only absorbs rounding. */
        private const val TIE_TOLERANCE = 1e-6
        /** Steps the engine's template allows. */
        private val STEPS = 2..8
        public const val CYLINDER_HOLLOW: String = "cylinder_hollow"
        public const val CYLINDER_HOLLOW_BLIND: String = "cylinder_hollow_blind"
        private val steppedShafts: Map<String, Int> = STEPS.associateBy { "stepped_shaft_$it" }
        public const val PLATE: String = "rect_plate_4_holes"
        public const val PLATE_GRID: String = "rect_plate_hole_grid"
        public const val SLOT_PLATE: String = "slot_plate"
        public const val L_BRACKET: String = "l_bracket"
        public const val BLOCK: String = "rect_block"
        public const val CYLINDER: String = "cylinder"
        public val supportedTemplates: List<String> = listOf(PLATE, BLOCK, CYLINDER, CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND) + steppedShafts.keys + listOf(PLATE_GRID, SLOT_PLATE, L_BRACKET)

        public fun from(m: ExportModel): PartGeometry {
            fun v(n: String) = m.param(n).valueMm
            return when (m.templateId) {
                PLATE -> {
                    val nx = m.discrete["nx"]?.substringBefore(' ')
                    if (nx != null && nx != "2") throw ExportRefused(listOf("plate template with nx=$nx is not supported (only 2x2 holes)"))
                    try { Plate(v("L"), v("W"), v("T"), v("d"), v("ex"), v("px"), m.params.firstOrNull { it.name == "ey" }?.valueMm, m.params.firstOrNull { it.name == "py" }?.valueMm) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid plate")) }
                }
                PLATE_GRID -> plateGrid(m)
                SLOT_PLATE -> strict(m, listOf("L", "W", "T", "sw", "sl", "ex", "ey")) { SlotPlate(v("L"), v("W"), v("T"), v("sw"), v("sl"), v("ex"), v("ey")) }
                L_BRACKET -> strict(m, listOf("A", "B", "Wd", "t1", "t2")) { LBracket(v("A"), v("B"), v("Wd"), v("t1"), v("t2")) }
                BLOCK -> try { Block(v("L"), v("W"), v("H")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid block")) }
                CYLINDER -> try { Cylinder(v("D"), v("L")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid cylinder")) }
                CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND -> strict(m, listOfNotNull("D", "L", "Di", if (m.templateId == CYLINDER_HOLLOW_BLIND) "Hb" else null)) {
                    BoredCylinder(v("D"), v("L"), v("Di"), if (m.templateId == CYLINDER_HOLLOW_BLIND) v("Hb") else null)
                }
                in steppedShafts -> (1..steppedShafts.getValue(m.templateId)).let { ks ->
                    strict(m, ks.flatMap { listOf("D_$it", "l_$it") }) { SteppedShaft(ks.map { v("D_$it") }, ks.map { v("l_$it") }) }
                }
                else -> throw ExportRefused(listOf("unsupported template '${m.templateId}'"))
            }
        }

        /** Builds the part. A parameter the shape has no place for refuses the export: it would be missing from the geometry without a word. */
        private fun <T : PartGeometry> strict(m: ExportModel, known: List<String>, build: () -> T): T {
            val unknown = m.params.map { it.name } - known.toSet()
            if (unknown.isNotEmpty()) throw ExportRefused(listOf("the shape of template '${m.templateId}' has no place for ${unknown.joinToString()}"))
            return try { build() } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid ${m.templateId}")) }
        }

        private fun plateGrid(m: ExportModel): PlateGrid {
            fun count(n: String) = m.discrete[n]?.substringBefore(' ')?.toIntOrNull()?.takeIf { it in GRID }
                ?: throw ExportRefused(listOf("the number of holes $n is missing or not ${GRID.first} to ${GRID.last}"))
            val nx = count("nx"); val ny = count("ny")
            fun has(n: String) = m.params.any { it.name == n }
            fun v(n: String) = m.param(n).valueMm
            val regular = has("ex") || has("ey"); val equal = has("d")
            val cells = (0 until ny).flatMap { j -> (0 until nx).map { i -> i to j } }
            val holes = cells.map { (i, j) ->
                val x = if (!regular) v("x_${i}_$j") else if (i == 0) v("ex") else v("ex") + i * v("px")
                val y = if (!regular) v("y_${i}_$j") else if (j == 0) v("ey") else v("ey") + j * v("py")
                HoleSpec(x, y, if (equal) v("d") else v("d_${i}_$j"))
            }
            // The model also lists the single holes when they follow from the grid or the shared diameter. One that says something else is not ignored.
            val differs = cells.zip(holes).flatMap { (c, h) -> listOf("x" to h.cx, "y" to h.cy, "d" to h.diameter).mapNotNull { (n, value) ->
                val name = "${n}_${c.first}_${c.second}"
                name.takeIf { has(name) && !(abs(v(name) - value) <= TIE_TOLERANCE) }
            } }
            if (differs.isNotEmpty()) throw ExportRefused(listOf("${differs.joinToString()} disagree with the hole pattern of the model"))
            val shared = listOfNotNull("L", "W", "T", "d", "ex", "ey", if (nx > 1) "px" else null, if (ny > 1) "py" else null).filter { regular || it !in listOf("px", "py") }
            return strict(m, shared + cells.flatMap { (i, j) -> listOf("x", "y", "d").map { "${it}_${i}_$j" } }) { PlateGrid(v("L"), v("W"), v("T"), nx, ny, holes, regular, equal) }
        }

        /**
         * Chord tolerance for round cut-outs with radii that add up to [radii] in a plate that keeps [netArea]. The polygons cut out
         * 4/3 * pi * radius * tolerance too little each; where little material is left between large holes a fixed 0.005 mm would add more
         * than the 0.1 % of AC-14, so the sum is kept under 0.05 % of what is left.
         */
        internal fun cutoutChordTol(netArea: Double, radii: Double, chordTol: Double): Double = minOf(chordTol, 5e-4 * netArea / (4 * PI / 3 * radii))

        /**
         * Chord tolerance for a circle that bounds the whole part. An inscribed polygon loses 4/3 * tolerance / radius of the area, so
         * a fixed 0.005 mm costs more than the 0.1 % of AC-14 below about 13 mm diameter (found by the export check, E6-6). The
         * tolerance is therefore at most radius / 2700, which keeps the loss under 0.05 %.
         */
        internal fun stockChordTol(radius: Double, chordTol: Double): Double = minOf(chordTol, radius / 2700)

        /** Segments used for circles in scripts so they match the on-device mesh tolerance. */
        internal fun scriptSegments(radius: Double, chordTol: Double = Parts.DEFAULT_CHORD_TOL): Int = Profiles.circleSegments(radius, chordTol)
    }
}
