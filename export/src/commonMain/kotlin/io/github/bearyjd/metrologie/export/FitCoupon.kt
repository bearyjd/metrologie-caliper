package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The fit coupon: one end of the phone case at several clearances, as separate pieces in a row along x. A piece holds the end
 * wall and the two side walls, the phone's width plus twice its clearance apart, so that the clearance can be felt; it is open
 * where it was cut. It tries the width, not the length, and takes no cut-outs. Piece k (from 1) has k holes through its floor,
 * so the pieces can be told apart. The person picks the piece that fits and writes its clearance into a [FitProfile]. The
 * clearances are the caller's choice; none is built in or recommended. Nothing has been printed: whether the pieces print well
 * or predict the fit of the whole case is not known.
 */
public object FitCoupon {
    /** Length of straight side wall past the corner arcs. */
    public const val STRAIGHT: Double = 12.0
    /** Space between two pieces. */
    public const val GAP: Double = 5.0
    public const val HOLE_DIAMETER: Double = 2.0
    private const val HOLE_INSET = 2.0
    private const val HOLE_PITCH = 3.5
    private const val HOLES_PER_ROW = 3
    /** A narrower phone would put the numbering holes into the walls. */
    private const val MIN_WIDTH = 12.0
    /** Width left between the two corner arcs. */
    private const val MIN_BETWEEN_CORNERS = 1.0
    public const val MIN_PIECES: Int = 2
    public const val MAX_PIECES: Int = 6
    /** Smallest difference between two clearances. */
    public const val MIN_STEP: Double = 0.01

    /** The coupon's own design constants, as the script names them. */
    internal val constants: List<DesignConstant> = listOf(
        DesignConstant("straight", STRAIGHT, "mm", "straight side wall kept past the corners"),
        DesignConstant("gap", GAP, "mm", "space between two pieces"),
        DesignConstant("hole", HOLE_DIAMETER, "mm", "diameter of the holes that number the pieces"),
    )

    /** Why [clearancesMm] cannot make a coupon; empty when they can. */
    public fun problems(clearancesMm: List<Double>): List<String> = buildList {
        if (clearancesMm.size !in MIN_PIECES..MAX_PIECES) add("a fit coupon takes $MIN_PIECES to $MAX_PIECES clearances")
        if (clearancesMm.any { it !in CaseDesign.MIN_FIT..CaseDesign.MAX_FIT })
            add("a fit coupon's clearances must be between ${CaseDesign.MIN_FIT} and ${CaseDesign.MAX_FIT} mm per side")
        else if (clearancesMm.zipWithNext().any { (a, b) -> b - a < MIN_STEP - 1e-9 })
            add("a fit coupon's clearances must increase, by at least $MIN_STEP mm each")
    }

    internal fun requireUsable(clearancesMm: List<Double>) {
        problems(clearancesMm).takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
    }

    /** Why this phone gets no coupon; null when it does. */
    internal fun unbuildable(
        lengthMm: Double, widthMm: Double, thicknessMm: Double, sizes: CaseDesign.Sizes, cornerRadiusMm: Double, clearancesMm: List<Double>,
    ): String? {
        val reach = cornerRadiusMm + STRAIGHT
        if (2 * reach > lengthMm + 1e-9)
            return "no fit coupon: an end section reaches ${Fmt.num(reach)} mm from the phone's end, more than half of its " +
                "${Fmt.num(lengthMm)} mm"
        val narrowest = max(MIN_WIDTH, 2 * cornerRadiusMm + MIN_BETWEEN_CORNERS)
        if (widthMm < narrowest - 1e-9)
            return "no fit coupon: an end section needs a phone at least ${Fmt.num(narrowest)} mm wide, not ${Fmt.num(widthMm)} mm"
        // The clearances increase, so the first leaves the least room.
        return CaseDesign.unbuildable(lengthMm, widthMm, thicknessMm, sizes.copy(fit = clearancesMm.first()))
            ?.let { "no fit coupon: its tightest piece cannot be made ($it)" }
    }

    /** Where hole [index] (from 0) sits: its distance from the cut face, and from the middle of the width. */
    internal fun holeInset(index: Int): Pair<Double, Double> =
        HOLE_INSET + HOLE_PITCH * (index % HOLES_PER_ROW) to HOLE_PITCH * (index / HOLES_PER_ROW)

    private class Piece(val x: Double, val side: Double, val width: Double, val fit: Double, val holes: List<Pair<Double, Double>>)

    /**
     * The coupon as a triangle mesh built on the device, from the same distance functions as [CaseMesh]: each piece is the end
     * of a case with its back on z = 0, clipped where the side walls are [STRAIGHT] past the corners.
     */
    public fun mesh(
        widthMm: Double, thicknessMm: Double, clearancesMm: List<Double>, cornerRadiusMm: Double = CaseDesign.DEFAULT_CORNER,
        profile: FitProfile? = null, stepMm: Double = 0.3,
    ): Mesh {
        requireUsable(clearancesMm)
        require(widthMm > 0 && thicknessMm > 0 && cornerRadiusMm >= 0 && stepMm >= 0.1) { "sizes must be positive, step at least 0.1 mm" }
        val sizes = CaseDesign.sizes(profile)
        val wall = sizes.wall
        val lip = sizes.lip
        var x = 0.0
        val pieces = clearancesMm.mapIndexed { i, fit ->
            val side = cornerRadiusMm + fit + wall + STRAIGHT
            val width = widthMm + 2 * fit + 2 * wall
            val holes = (0..i).map { holeInset(it).let { (dx, dy) -> x + side - dx to width / 2 + dy } }
            Piece(x, side, width, fit, holes).also { x += side + GAP }
        }
        fun height(p: Piece) = wall + thicknessMm + 2 * p.fit + CaseDesign.LIP_T
        fun distance(p: Piece, px: Double, py: Double, z: Double): Double {
            // The outline is twice as long as the piece; the clip below takes its far end away.
            val cx = p.x + p.side
            val cy = p.width / 2
            val length = 2 * p.side - 2 * wall
            val cavity = p.width - 2 * wall
            val inner = cornerRadiusMm + p.fit
            var d = CaseMesh.slab(CaseMesh.rrect(px, py, cx, cy, 2 * p.side, p.width, inner + wall), z, 0.0, height(p))
            d = max(d, -CaseMesh.slab(CaseMesh.rrect(px, py, cx, cy, length, cavity, inner), z, wall, wall + thicknessMm + 2 * p.fit))
            val open = CaseMesh.rrect(px, py, cx, cy, length - 2 * lip, cavity - 2 * lip, max(0.01, inner - lip))
            d = max(d, -CaseMesh.slab(open, z, wall - 0.01, height(p) + 1))
            for ((hx, hy) in p.holes) {
                val circle = sqrt((px - hx) * (px - hx) + (py - hy) * (py - hy)) - HOLE_DIAMETER / 2
                d = max(d, -CaseMesh.slab(circle, z, -1.0, wall + 1))
            }
            return max(d, px - p.x - p.side)
        }
        val last = pieces.last()
        return CaseMesh.surfaceNets(
            { px, py, z -> pieces.minOf { distance(it, px, py, z) } },
            -2 * stepMm, -2 * stepMm, -2 * stepMm,
            last.x + last.side + 2 * stepMm, pieces.maxOf { it.width } + 2 * stepMm, pieces.maxOf { height(it) } + 2 * stepMm, stepMm,
        )
    }
}
