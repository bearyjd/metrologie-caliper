package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.Parts
import io.github.bearyjd.metrologie.geometry.Profiles
import io.github.bearyjd.metrologie.geometry.Revolve
import io.github.bearyjd.metrologie.geometry.Vec2
import kotlin.math.PI
import kotlin.math.abs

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
 * for k = 1..n, n from 2 to 8) is a [SteppedShaft].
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

        /** Steps the engine's template allows. */
        private val STEPS = 2..8
        public const val CYLINDER_HOLLOW: String = "cylinder_hollow"
        public const val CYLINDER_HOLLOW_BLIND: String = "cylinder_hollow_blind"
        private val steppedShafts: Map<String, Int> = STEPS.associateBy { "stepped_shaft_$it" }
        public const val PLATE: String = "rect_plate_4_holes"
        public const val BLOCK: String = "rect_block"
        public const val CYLINDER: String = "cylinder"
        public val supportedTemplates: List<String> = listOf(PLATE, BLOCK, CYLINDER, CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND) + steppedShafts.keys

        public fun from(m: ExportModel): PartGeometry {
            fun v(n: String) = m.param(n).valueMm
            return when (m.templateId) {
                PLATE -> {
                    val nx = m.discrete["nx"]?.substringBefore(' ')
                    if (nx != null && nx != "2") throw ExportRefused(listOf("plate template with nx=$nx is not supported (only 2x2 holes)"))
                    try { Plate(v("L"), v("W"), v("T"), v("d"), v("ex"), v("px"), m.params.firstOrNull { it.name == "ey" }?.valueMm, m.params.firstOrNull { it.name == "py" }?.valueMm) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid plate")) }
                }
                BLOCK -> try { Block(v("L"), v("W"), v("H")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid block")) }
                CYLINDER -> try { Cylinder(v("D"), v("L")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid cylinder")) }
                CYLINDER_HOLLOW, CYLINDER_HOLLOW_BLIND -> turned(m, listOfNotNull("D", "L", "Di", if (m.templateId == CYLINDER_HOLLOW_BLIND) "Hb" else null)) {
                    BoredCylinder(v("D"), v("L"), v("Di"), if (m.templateId == CYLINDER_HOLLOW_BLIND) v("Hb") else null)
                }
                in steppedShafts -> (1..steppedShafts.getValue(m.templateId)).let { ks ->
                    turned(m, ks.flatMap { listOf("D_$it", "l_$it") }) { SteppedShaft(ks.map { v("D_$it") }, ks.map { v("l_$it") }) }
                }
                else -> throw ExportRefused(listOf("unsupported template '${m.templateId}'"))
            }
        }

        /** Builds the part. A parameter the shape has no place for refuses the export: it would be missing from the geometry without a word. */
        private fun turned(m: ExportModel, known: List<String>, build: () -> Turned): Turned {
            val unknown = m.params.map { it.name } - known.toSet()
            if (unknown.isNotEmpty()) throw ExportRefused(listOf("the shape of template '${m.templateId}' has no place for ${unknown.joinToString()}"))
            return try { build() } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid ${m.templateId}")) }
        }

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
