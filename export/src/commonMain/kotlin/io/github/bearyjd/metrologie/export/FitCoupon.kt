package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.geometry.Mesh
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The fit coupon: the same corner section of the phone case at several clearances, as separate pieces in a row along x. Piece k
 * (from 1) has k holes through its floor, so the pieces can be told apart. The person picks the piece that fits and writes its
 * clearance into a [FitProfile]. The clearances are the caller's choice; none is built in or recommended. Nothing has been
 * printed: whether the pieces print well or predict the fit of the whole case is not known.
 */
public object FitCoupon {
    /** Length of straight wall on each side of the corner arc. */
    public const val STRAIGHT: Double = 12.0
    /** Space between two pieces. */
    public const val GAP: Double = 5.0
    public const val HOLE_DIAMETER: Double = 2.0
    private const val HOLE_INSET = 2.0
    private const val HOLE_PITCH = 3.5
    private const val HOLES_PER_ROW = 3
    public const val MIN_PIECES: Int = 2
    public const val MAX_PIECES: Int = 6
    /** Smallest difference between two clearances. */
    public const val MIN_STEP: Double = 0.01

    /** The coupon's own design constants, as the script names them. */
    internal val constants: List<DesignConstant> = listOf(
        DesignConstant("straight", STRAIGHT, "mm", "straight wall kept on each side of the corner"),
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
        if (2 * reach > min(lengthMm, widthMm) + 1e-9)
            return "no fit coupon: a corner section reaches ${Fmt.num(reach)} mm from the phone's corner, more than half of its " +
                "${Fmt.num(min(lengthMm, widthMm))} mm"
        // The clearances increase, so the first leaves the least room.
        return CaseDesign.unbuildable(lengthMm, widthMm, thicknessMm, sizes.copy(fit = clearancesMm.first()))
            ?.let { "no fit coupon: its tightest piece cannot be made ($it)" }
    }

    /** Where hole [index] (from 0) sits, as distances from the two cut faces of a piece. */
    internal fun holeInset(index: Int): Pair<Double, Double> =
        HOLE_INSET + HOLE_PITCH * (index % HOLES_PER_ROW) to HOLE_INSET + HOLE_PITCH * (index / HOLES_PER_ROW)

    private class Piece(val x: Double, val side: Double, val fit: Double, val holes: List<Pair<Double, Double>>)

    /**
     * The coupon as a triangle mesh built on the device, from the same distance functions as [CaseMesh]: each piece is the corner
     * of a case with its back on z = 0, clipped to a square.
     */
    public fun mesh(
        thicknessMm: Double, clearancesMm: List<Double>, cornerRadiusMm: Double = CaseDesign.DEFAULT_CORNER,
        profile: FitProfile? = null, stepMm: Double = 0.3,
    ): Mesh {
        requireUsable(clearancesMm)
        require(thicknessMm > 0 && cornerRadiusMm >= 0 && stepMm >= 0.1) { "sizes must be positive, step at least 0.1 mm" }
        val sizes = CaseDesign.sizes(profile)
        val wall = sizes.wall
        val lip = sizes.lip
        var x = 0.0
        val pieces = clearancesMm.mapIndexed { i, fit ->
            val side = cornerRadiusMm + fit + wall + STRAIGHT
            val holes = (0..i).map { holeInset(it).let { (dx, dy) -> x + side - dx to side - dy } }
            Piece(x, side, fit, holes).also { x += side + GAP }
        }
        fun height(p: Piece) = wall + thicknessMm + 2 * p.fit + CaseDesign.LIP_T
        fun distance(p: Piece, px: Double, py: Double, z: Double): Double {
            val cx = p.x + p.side
            val cavity = 2 * p.side - 2 * wall
            val inner = cornerRadiusMm + p.fit
            var d = CaseMesh.slab(CaseMesh.rrect(px, py, cx, p.side, 2 * p.side, 2 * p.side, inner + wall), z, 0.0, height(p))
            d = max(d, -CaseMesh.slab(CaseMesh.rrect(px, py, cx, p.side, cavity, cavity, inner), z, wall, wall + thicknessMm + 2 * p.fit))
            val open = cavity - 2 * lip
            d = max(d, -CaseMesh.slab(CaseMesh.rrect(px, py, cx, p.side, open, open, max(0.01, inner - lip)), z, wall - 0.01, height(p) + 1))
            for ((hx, hy) in p.holes) {
                val circle = sqrt((px - hx) * (px - hx) + (py - hy) * (py - hy)) - HOLE_DIAMETER / 2
                d = max(d, -CaseMesh.slab(circle, z, -1.0, wall + 1))
            }
            // Clip to the square that holds this corner.
            return max(d, max(max(p.x - px, px - p.x - p.side), max(-py, py - p.side)))
        }
        val last = pieces.last()
        return CaseMesh.surfaceNets(
            { px, py, z -> pieces.minOf { distance(it, px, py, z) } },
            -2 * stepMm, -2 * stepMm, -2 * stepMm,
            last.x + last.side + 2 * stepMm, pieces.maxOf { it.side } + 2 * stepMm, pieces.maxOf { height(it) } + 2 * stepMm, stepMm,
        )
    }
}
