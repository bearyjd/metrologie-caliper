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
 * distance of the first hole column) and px (hole pitch along x), and optionally ey (edge distance of the first
 * row) and py (row pitch). When the model has no ey, rows sit at y = ex and W - ex; when it has ey but no py, the
 * second row sits at W - ey. Both are ASSUMED layouts and every exporter says so.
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
            val r = d / 2
            require(listOf(ex - r, l - ex - px - r, ey - r, w - secondRowY - r).all { it >= MIN_WEB }) { "holes must lie inside the plate" }
            require(px - d >= MIN_WEB && secondRowY - ey - d >= MIN_WEB) { "holes overlap" }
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

    public companion object {
        /** Design limit, mm: a thinner web could close up when a writer rounds coordinates. Not a print tolerance. */
        internal const val MIN_WEB: Double = 0.001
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
                    fun optional(n: String) = m.params.firstOrNull { it.name == n }?.valueMm
                    try { Plate(v("L"), v("W"), v("T"), v("d"), v("ex"), v("px"), optional("ey"), optional("py")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid plate")) }
                }
                BLOCK -> try { Block(v("L"), v("W"), v("H")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid block")) }
                CYLINDER -> try { Cylinder(v("D"), v("L")) } catch (e: IllegalArgumentException) { throw ExportRefused(listOf(e.message ?: "invalid cylinder")) }
                else -> throw ExportRefused(listOf("unsupported template '${m.templateId}'"))
            }
        }

        /** Segments used for circles in scripts so they match the on-device mesh tolerance. */
        internal fun scriptSegments(radius: Double, chordTol: Double = Parts.DEFAULT_CHORD_TOL): Int = Profiles.circleSegments(radius, chordTol)
    }
}
