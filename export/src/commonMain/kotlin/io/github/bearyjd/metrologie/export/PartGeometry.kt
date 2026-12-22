package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.geometry.HoleSpec
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.geometry.Parts
import io.github.bearyjd.metrologie.geometry.Profiles
import kotlin.math.PI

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
 */
public sealed class PartGeometry {
    public abstract val templateId: String

    /** Closed-form volume of the ideal (non-tessellated) part, mm^3. */
    public abstract fun analyticVolume(): Double

    /** Size of the axis-aligned bounding box (x, y, z), mm. */
    public abstract fun boundingSize(): Triple<Double, Double, Double>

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

    public companion object {
        public const val PLATE: String = "rect_plate_4_holes"
        public const val BLOCK: String = "rect_block"
        public const val CYLINDER: String = "cylinder"
        public val supportedTemplates: List<String> = listOf(PLATE, BLOCK, CYLINDER)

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
                else -> throw ExportRefused(listOf("unsupported template '${m.templateId}'"))
            }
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
