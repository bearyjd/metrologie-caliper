package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.Parts
import io.github.bearyjd.metrologie.geometry.Profiles
import io.github.bearyjd.metrologie.geometry.SlotSpec
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ulp

/**
 * The parametric part a template describes, with the coordinate convention shared by every exporter: prismatic
 * parts have their lower-left-bottom corner at the origin; a cylinder has its axis on z, base at z = 0, centred on
 * x = y = 0. Millimetres.
 *
 * The 4-hole plate template (`rect_plate_4_holes`) has parameters L, W, T (plate), d (hole diameter), ex (edge
 * distance of the first hole column) and px (hole pitch along x), and optionally ey (edge distance of the first
 * row) and py (row pitch). When the model has no ey, rows sit at y = ex and W - ex; when it has ey but no py, the
 * second row sits at W - ey. Both are ASSUMED layouts and every exporter says so.
 *
 * Every other plate is a `rect_plate_hole_grid`, see [PlateGrid]. `cylinder_hollow` (D, L, Di) and
 * `cylinder_hollow_blind` (D, L, Di, Hb) are a [BoredCylinder]. `slot_plate` (L, W, T, sw, sl, ex, ey) is a [SlotPlate].
 * `stepped_shaft_<n>` (D_k, l_k for k = 1..n, n from 2 to 8) is a [SteppedShaft]. `l_bracket` (A, B, Wd, t1, t2) is an
 * [LBracket].
 */
public sealed class PartGeometry {
    public abstract val templateId: String

    /** Closed-form volume of the ideal (non-tessellated) part, mm^3. */
    public abstract fun analyticVolume(): Double

    /** Size of the axis-aligned bounding box (x, y, z), mm. */
    public abstract fun boundingSize(): Triple<Double, Double, Double>

    /** Triangle mesh; circles are inscribed polygons within [chordTol] mm. */
    public abstract fun mesh(chordTol: Double = Parts.DEFAULT_CHORD_TOL): Mesh

    public data class Plate(
        val l: Double, val w: Double, val t: Double, val d: Double, val ex: Double, val px: Double,
        val eyMeasured: Double? = null, val py: Double? = null,
    ) : PartGeometry() {
        override val templateId: String get() = PLATE
        /** y of the first row: the model's ey, or ASSUMED equal to ex. */
        val ey: Double get() = eyMeasured ?: ex
        /** y of the second row: ey + py, or ASSUMED symmetric about the plate. */
        val secondRowY: Double get() = if (py != null) ey + py else w - ey
        public fun holeCentres(): List<Pair<Double, Double>> = listOf(ex to ey, ex + px to ey, ex to secondRowY, ex + px to secondRowY)
        override fun analyticVolume(): Double = (l * w - 4 * PI * d * d / 4) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        override fun mesh(chordTol: Double): Mesh = Parts.plate(l, w, t, holeCentres().map { HoleSpec(it.first, it.second, d) }, chordTol = chordTol)
        init {
            require(listOf(l, w, t, d, ex, px, ey, secondRowY).all { it.isFinite() && it > 0 }) { "plate parameters must be positive" }
            require(t >= MIN_WEB - ROUNDING) { "the thickness is below the design limit of $MIN_WEB mm" }
            val r = d / 2
            require(listOf(ex - r, l - ex - px - r, ey - r, w - secondRowY - r).all { it >= MIN_WEB }) { "holes must lie inside the plate" }
            require(px - d >= MIN_WEB && secondRowY - ey - d >= MIN_WEB) { "holes overlap" }
        }
    }

    /**
     * Plate L x W x T with an nx x ny grid of through holes (`rect_plate_hole_grid`). Every hole has its own centre
     * x_i_j, y_i_j and diameter d_i_j (i along x, j along y), and the geometry is built from those. The engine also
     * lists [ex], [sx], [ey], [sy] while it assumes a regular grid and [d] while it assumes equal diameters; each one
     * present must agree with every hole it describes, and the build123d script places the holes by it.
     */
    public data class PlateGrid(
        val l: Double, val w: Double, val t: Double, val nx: Int, val ny: Int,
        /** Row by row: hole (i, j) is at index j * nx + i. */
        val holes: List<HoleSpec>,
        val ex: Double? = null, val sx: Double? = null, val ey: Double? = null, val sy: Double? = null, val d: Double? = null,
    ) : PartGeometry() {
        override val templateId: String get() = PLATE_GRID
        override fun analyticVolume(): Double = (l * w - holes.sumOf { PI * it.diameter * it.diameter / 4 }) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        override fun mesh(chordTol: Double): Mesh = Parts.plate(l, w, t, holes, chordTol = chordTol)
        init {
            require(nx in GRID && ny in GRID && holes.size == nx * ny) { "plate grid size out of range" }
            require(listOf(l, w, t).plus(holes.flatMap { listOf(it.cx, it.cy, it.diameter) }).all { it.isFinite() && it > 0 }) {
                "plate parameters must be positive"
            }
            require(t >= MIN_WEB - ROUNDING) { "the thickness is below the design limit of $MIN_WEB mm" }
            for ((k, h) in holes.withIndex()) {
                val r = h.diameter / 2
                require(listOf(h.cx - r, l - h.cx - r, h.cy - r, w - h.cy - r).all { it >= MIN_WEB }) { "holes must lie inside the plate" }
                require(holes.drop(k + 1).all { hypot(it.cx - h.cx, it.cy - h.cy) - r - it.diameter / 2 >= MIN_WEB }) { "holes overlap" }
            }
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
        override fun mesh(chordTol: Double): Mesh = Parts.cylinder(d, len, chordTol = chordTol)
        init { require(listOf(d, len).all { it.isFinite() && it > 0 }) { "cylinder parameters must be positive" } }
    }

    /**
     * Cylinder with a bore of diameter [bore]. Without [depth] the bore goes through (`cylinder_hollow`); with it the bore
     * is blind (`cylinder_hollow_blind`). No reading says where the bore sits, what its floor looks like or which end it
     * opens on, so it is ASSUMED coaxial and flat-floored, opening at the top face z = [len].
     */
    public data class BoredCylinder(val d: Double, val len: Double, val bore: Double, val depth: Double? = null) : PartGeometry() {
        override val templateId: String get() = if (depth == null) CYLINDER_HOLLOW else CYLINDER_HOLLOW_BLIND
        override fun analyticVolume(): Double = PI / 4 * (d * d * len - bore * bore * (depth ?: len))
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(d, d, len)
        override fun mesh(chordTol: Double): Mesh = Parts.cylinder(d, len, bore, chordTol, depth)
        init {
            require(listOfNotNull(d, len, bore, depth).all { it.isFinite() && it > 0 }) { "cylinder parameters must be positive" }
            // The sizes are decimals: a difference that lands on the limit must not fall under it in binary.
            val least = MIN_WEB - ROUNDING
            require(len >= least) { "the length is below the design limit of $MIN_WEB mm" }
            require((d - bore) / 2 >= least) { "the bore leaves no wall" }
            require(bore >= least) { "the bore is narrower than the design limit of $MIN_WEB mm" }
            require(depth == null || depth >= least) { "the bore depth is below the design limit of $MIN_WEB mm" }
            require(depth == null || len - depth >= least) { "the blind bore leaves no floor" }
        }
    }

    /**
     * Plate L x W x T with one through slot along x (`slot_plate`). [slotLength] is end to end; [ex] runs from the edge
     * x = 0 to the near end and [ey] from the edge y = 0 to the near side. The template is an obround slot (MVP section 3),
     * so its ends are ASSUMED semicircles of diameter [slotWidth]: no reading tells them from any other end.
     */
    public data class SlotPlate(
        val l: Double, val w: Double, val t: Double, val slotWidth: Double, val slotLength: Double, val ex: Double, val ey: Double,
    ) : PartGeometry() {
        override val templateId: String get() = SLOT_PLATE
        override fun analyticVolume(): Double =
            (l * w - (slotLength - slotWidth) * slotWidth - PI * slotWidth * slotWidth / 4) * t
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(l, w, t)
        override fun mesh(chordTol: Double): Mesh {
            val r = slotWidth / 2
            val slot = SlotSpec(ex + r, ey + r, ex + slotLength - r, ey + r, slotWidth)
            return Parts.plate(l, w, t, slots = listOf(slot), chordTol = chordTol)
        }
        init {
            require(listOf(l, w, t, slotWidth, slotLength, ex, ey).all { it.isFinite() && it > 0 }) { "slot plate parameters must be positive" }
            // The sizes are decimals: a difference that lands on the limit must not fall under it in binary.
            val least = MIN_WEB - ROUNDING
            require(t >= least) { "the thickness is below the design limit of $MIN_WEB mm" }
            require(slotWidth >= least) { "the slot is narrower than the design limit of $MIN_WEB mm" }
            require(slotLength - slotWidth >= least) { "the slot is not longer than it is wide" }
            val webs = listOf(ex, l - ex - slotLength, ey, w - ey - slotWidth)
            require(webs.all { it >= least }) { "the slot must lie inside the plate" }
            // Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
            require(2 * maxOf(l, w, t).toFloat().ulp <= minOf(t, slotWidth, webs.min()) / 4) {
                "the plate is too large for a single-precision STL to hold its thinnest feature"
            }
        }
    }

    /**
     * Coaxial steps along z (`stepped_shaft_<n>`). The first starts at the datum end face z = 0 and each next one where
     * the one before ends; [diameters] and [lengths] are in that order. The steps are ASSUMED round and coaxial with flat
     * square shoulders: no reading says anything about a chamfer, a fillet or a groove.
     */
    public data class SteppedShaft(val diameters: List<Double>, val lengths: List<Double>) : PartGeometry() {
        override val templateId: String get() = steppedShaftId(diameters.size)
        override fun analyticVolume(): Double = diameters.indices.sumOf { PI * diameters[it] * diameters[it] / 4 * lengths[it] }
        override fun boundingSize(): Triple<Double, Double, Double> {
            val widest = diameters.maxOf { it }
            return Triple(widest, widest, lengths.sum())
        }
        override fun mesh(chordTol: Double): Mesh = Parts.steppedShaft(diameters, lengths, chordTol)
        init {
            require(diameters.size in STEPS && lengths.size == diameters.size) { "stepped shaft step count out of range" }
            require((diameters + lengths).all { it.isFinite() && it > 0 }) { "stepped shaft parameters must be positive" }
            require((diameters + lengths).all { it <= MAX_SIZE }) { "a step size is above the design maximum of $MAX_SIZE mm" }
            // The sizes are decimals: a difference that lands on the limit must not fall under it in binary.
            val least = MIN_WEB - ROUNDING
            require(lengths.all { it >= least }) { "a step is shorter than the design limit of $MIN_WEB mm" }
            require(diameters.all { it >= least }) { "a step is narrower than the design limit of $MIN_WEB mm" }
            val shoulders = diameters.zipWithNext { a, b -> abs(a - b) / 2 }
            // Without a shoulder only the sum of the two lengths would be in the part.
            require(shoulders.all { it >= least }) { "neighbouring steps have no shoulder of at least $MIN_WEB mm between them" }
            // Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
            val farthest = maxOf(diameters.maxOf { it } / 2, lengths.sum())
            require(2 * farthest.toFloat().ulp <= minOf(lengths.min(), diameters.min(), shoulders.min()) / 4) {
                "the shaft is too large for a single-precision STL to hold its thinnest feature"
            }
        }
    }

    /**
     * L-bracket (`l_bracket`): the outline in the xy plane, extruded along z by [width] (Wd). Leg 1 runs along x, [a] long
     * and [t1] thick, its outer face y = 0; leg 2 runs along y, [b] long and [t2] thick, its outer face x = 0. [a] and [b]
     * are outer lengths, so each includes the other leg's thickness. The legs are ASSUMED flat, square to each other in
     * sharp corners and both [width] wide: no reading says anything about a fillet, a chamfer, a gusset or a hole.
     */
    public data class LBracket(val a: Double, val b: Double, val width: Double, val t1: Double, val t2: Double) : PartGeometry() {
        override val templateId: String get() = L_BRACKET
        override fun analyticVolume(): Double = (a * t1 + (b - t1) * t2) * width
        override fun boundingSize(): Triple<Double, Double, Double> = Triple(a, b, width)
        override fun mesh(chordTol: Double): Mesh = Parts.lBracket(a, b, tx = t2, ty = t1, width = width)
        init {
            val sizes = listOf(a, b, width, t1, t2)
            require(sizes.all { it.isFinite() && it > 0 }) { "L-bracket parameters must be positive" }
            require(sizes.all { it <= MAX_SIZE }) { "an L-bracket size is above the design maximum of $MAX_SIZE mm" }
            // The sizes are decimals: a difference that lands on the limit must not fall under it in binary.
            val least = MIN_WEB - ROUNDING
            require(width >= least && t1 >= least && t2 >= least) { "the width or a leg thickness is below the design limit of $MIN_WEB mm" }
            // Without a leg reaching past the other one the part is a plain block, which does not hold every parameter.
            require(a - t2 >= least) { "leg 1 does not reach past leg 2 by the design limit of $MIN_WEB mm" }
            require(b - t1 >= least) { "leg 2 does not reach past leg 1 by the design limit of $MIN_WEB mm" }
            // Binary STL holds single precision: far from the origin it is too coarse for a very thin feature.
            require(2 * maxOf(a, b, width).toFloat().ulp <= minOf(width, t1, t2, minOf(a - t2, b - t1)) / 4) {
                "the bracket is too large for a single-precision STL to hold its thinnest feature"
            }
        }
    }

    public companion object {
        /** Steps of a [SteppedShaft], as the engine's template allows. */
        private val STEPS = 2..8
        private fun steppedShaftId(steps: Int) = "stepped_shaft_$steps"
        internal val steppedShaftTemplates: List<String> = STEPS.map(::steppedShaftId)

        /** Design limit, mm: a thinner web could close up when a writer rounds coordinates. Not a print tolerance. */
        internal const val MIN_WEB: Double = 0.001
        /** Design limit, mm, of each step and L-bracket size: atelier's script allow-list holds no larger number. */
        private const val MAX_SIZE: Double = 10_000.0
        /** More than binary arithmetic moves a difference of two sizes. */
        private const val ROUNDING: Double = 1e-8
        public const val PLATE: String = "rect_plate_4_holes"
        public const val BLOCK: String = "rect_block"
        public const val CYLINDER: String = "cylinder"
        public const val PLATE_GRID: String = "rect_plate_hole_grid"
        public const val CYLINDER_HOLLOW: String = "cylinder_hollow"
        public const val CYLINDER_HOLLOW_BLIND: String = "cylinder_hollow_blind"
        public const val SLOT_PLATE: String = "slot_plate"
        public const val L_BRACKET: String = "l_bracket"
        public val supportedTemplates: List<String> =
            listOf(PLATE, PLATE_GRID, BLOCK, CYLINDER, CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND, SLOT_PLATE, L_BRACKET) + steppedShaftTemplates

        /** Templates with a build123d script and meshes only: no other script, macro or drawing is written for them. */
        internal val build123dOnly: Set<String> =
            setOf(PLATE_GRID, CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND, SLOT_PLATE, L_BRACKET) + steppedShaftTemplates

        private val CYLINDER_PARAMETERS = mapOf(
            CYLINDER to setOf("D", "L"), CYLINDER_HOLLOW to setOf("D", "L", "Di"), CYLINDER_HOLLOW_BLIND to setOf("D", "L", "Di", "Hb"),
        )

        private val SLOT_PARAMETERS = listOf("L", "W", "T", "sw", "sl", "ex", "ey")

        private val BRACKET_PARAMETERS = listOf("A", "B", "Wd", "t1", "t2")

        /** Holes along one side of a [PlateGrid], as the engine's plate template allows. */
        private val GRID = 1..6

        /** The estimator solves the ties exactly; this only absorbs rounding. */
        private const val TIE_TOLERANCE_MM = 1e-6

        private fun plateGrid(m: ExportModel): PlateGrid {
            fun size(n: String) = m.discrete[n]?.substringBefore(' ')?.toIntOrNull()?.takeIf { it in GRID }
                ?: throw ExportRefused(listOf("plate grid size $n is missing or out of range"))
            val nx = size("nx")
            val ny = size("ny")
            fun v(n: String) = m.param(n).valueMm
            fun optional(n: String) = m.params.firstOrNull { it.name == n }?.valueMm
            val cells = (0 until ny).flatMap { j -> (0 until nx).map { i -> i to j } }
            val holes = cells.map { (i, j) -> HoleSpec(v("x_${i}_$j"), v("y_${i}_$j"), v("d_${i}_$j")) }
            val ex = optional("ex")
            val ey = optional("ey")
            val sx = if (ex != null && nx > 1) v("sx") else null
            val sy = if (ey != null && ny > 1) v("sy") else null
            val d = optional("d")

            // Every parameter must reach the geometry: one that describes no hole, or disagrees with one, refuses it.
            val used = setOfNotNull("L", "W", "T", "d".takeIf { d != null }, "ex".takeIf { ex != null }, "ey".takeIf { ey != null },
                "sx".takeIf { sx != null }, "sy".takeIf { sy != null }) + cells.flatMap { (i, j) -> listOf("x_${i}_$j", "y_${i}_$j", "d_${i}_$j") }
            val unused = m.params.map { it.name }.filterNot { it in used }
            if (unused.isNotEmpty()) throw ExportRefused(listOf("parameters ${unused.joinToString()} would not reach the geometry"))
            val disagreeing = cells.zip(holes).flatMap { (cell, hole) ->
                val (i, j) = cell
                listOfNotNull(
                    "x_${i}_$j".takeIf { ex != null && abs(hole.cx - (ex + i * (sx ?: 0.0))) > TIE_TOLERANCE_MM },
                    "y_${i}_$j".takeIf { ey != null && abs(hole.cy - (ey + j * (sy ?: 0.0))) > TIE_TOLERANCE_MM },
                    "d_${i}_$j".takeIf { d != null && abs(hole.diameter - d) > TIE_TOLERANCE_MM },
                )
            }
            if (disagreeing.isNotEmpty()) throw ExportRefused(listOf("hole values ${disagreeing.joinToString()} disagree with the grid parameters"))
            return PlateGrid(v("L"), v("W"), v("T"), nx, ny, holes, ex, sx, ey, sy, d)
        }

        /** The cylinder family. A parameter the shape has no place for refuses it rather than being dropped. */
        private fun cylinder(m: ExportModel): PartGeometry {
            fun v(n: String) = m.param(n).valueMm
            val used = CYLINDER_PARAMETERS.getValue(m.templateId)
            val unused = m.params.map { it.name }.filterNot { it in used }
            if (unused.isNotEmpty()) throw ExportRefused(listOf("parameters ${unused.joinToString()} would not reach the geometry"))
            return when (m.templateId) {
                CYLINDER -> Cylinder(v("D"), v("L"))
                CYLINDER_HOLLOW -> BoredCylinder(v("D"), v("L"), v("Di"))
                else -> BoredCylinder(v("D"), v("L"), v("Di"), v("Hb"))
            }
        }

        /** Every parameter must reach the geometry, so one the slot plate has no place for refuses it. */
        private fun slotPlate(m: ExportModel): SlotPlate {
            val unused = m.params.map { it.name }.filterNot { it in SLOT_PARAMETERS }
            if (unused.isNotEmpty()) throw ExportRefused(listOf("parameters ${unused.joinToString()} would not reach the geometry"))
            val (l, w, t, sw, sl) = SLOT_PARAMETERS.map { m.param(it).valueMm }
            return SlotPlate(l, w, t, sw, sl, m.param("ex").valueMm, m.param("ey").valueMm)
        }

        /** Every parameter must reach the geometry, so one the L-bracket has no place for refuses it. */
        private fun lBracket(m: ExportModel): LBracket {
            val unused = m.params.map { it.name }.filterNot { it in BRACKET_PARAMETERS }
            if (unused.isNotEmpty()) throw ExportRefused(listOf("parameters ${unused.joinToString()} would not reach the geometry"))
            val (a, b, width, t1, t2) = BRACKET_PARAMETERS.map { m.param(it).valueMm }
            return LBracket(a, b, width, t1, t2)
        }

        /** Every parameter must reach the geometry, so one the shaft has no step for refuses it. */
        private fun steppedShaft(m: ExportModel): SteppedShaft {
            val steps = STEPS.first { steppedShaftId(it) == m.templateId }
            val diameters = (1..steps).map { "D_$it" }
            val lengths = (1..steps).map { "l_$it" }
            val unused = m.params.map { it.name }.filterNot { it in diameters || it in lengths }
            if (unused.isNotEmpty()) throw ExportRefused(listOf("parameters ${unused.joinToString()} would not reach the geometry"))
            return SteppedShaft(diameters.map { m.param(it).valueMm }, lengths.map { m.param(it).valueMm })
        }

        public fun from(m: ExportModel): PartGeometry {
            fun v(n: String) = m.param(n).valueMm
            return when (m.templateId) {
                PLATE -> {
                    val nx = m.discrete["nx"]?.substringBefore(' ')
                    if (nx != null && nx != "2") throw ExportRefused(listOf("plate template with nx=$nx is not supported (only 2x2 holes)"))
                    fun optional(n: String) = m.params.firstOrNull { it.name == n }?.valueMm
                    try { Plate(v("L"), v("W"), v("T"), v("d"), v("ex"), v("px"), optional("ey"), optional("py")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid plate")) }
                }
                PLATE_GRID -> try { plateGrid(m) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid plate")) }
                BLOCK -> try { Block(v("L"), v("W"), v("H")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid block")) }
                CYLINDER, CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND -> try { cylinder(m) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid cylinder")) }
                SLOT_PLATE -> try { slotPlate(m) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid slot plate")) }
                L_BRACKET -> try { lBracket(m) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid L-bracket")) }
                in steppedShaftTemplates -> try { steppedShaft(m) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid stepped shaft")) }
                else -> throw ExportRefused(listOf("unsupported template '${m.templateId}'"))
            }
        }

        /** Segments used for circles in scripts so they match the on-device mesh tolerance. */
        internal fun scriptSegments(radius: Double, chordTol: Double = Parts.DEFAULT_CHORD_TOL): Int = Profiles.circleSegments(radius, chordTol)
    }
}
