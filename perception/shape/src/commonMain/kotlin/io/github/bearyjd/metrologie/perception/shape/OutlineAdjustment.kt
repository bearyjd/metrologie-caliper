package io.github.bearyjd.metrologie.perception.shape

/** How the two confirmed readings were used on a tapped outline (ADR-0018 decision 4, owner decision of 2026-12-19). */
public enum class AdjustmentKind {
    /**
     * Two readings on two roughly perpendicular edges of an outline that is not a box: one scale along the first edge and another
     * across it, so that both edges come out at exactly their readings. Every other point moves with the same two scales.
     */
    PER_AXIS,

    /**
     * The two edges are not close enough to a right angle: one scale from the first reading for the whole outline, and the second
     * reading only checks it, as before the owner decision. Nothing was stretched.
     */
    UNIFORM_CHECKED,

    /** A box: the four corners were mapped onto a rectangle of both readings (a homography), as since F2. */
    BOX_BOTH_READINGS,
}

/** Whether the user has to be told about the adjustment. */
public enum class AdjustmentLevel {
    /** At most [OutlineAdjustment.SILENT_PERCENT]: no notice on screen; the number is still in the basis text and the record. */
    SILENT,

    /** Above it and at most [OutlineAdjustment.MAX_PERCENT]: the outline was adjusted and the user must be shown a notice with the number. */
    NOTICE,
}

/**
 * The record of how far a tapped outline was moved to meet the confirmed caliper readings. A derived value: it is recomputed from
 * the raw taps and the readings every time, and the taps themselves are never changed.
 *
 * What it does **not** say: that the adjusted outline is right. A reading is MEASURED and a tap is ESTIMATED, so the readings win
 * (owner decision, 2026-12-19); but only the two edge lengths are the readings. Every other position on the adjusted outline is
 * still ESTIMATED with PLACEHOLDER uncertainty, and the adjustment is right only if the disagreement really was one stretch of the
 * whole picture along one direction. A single misplaced tap is not that, and adjusting then moves every other point by a wrong amount.
 */
public data class OutlineAdjustment(
    val kind: AdjustmentKind,
    /**
     * How far the taps and the readings disagreed before anything was adjusted, percent. [AdjustmentKind.PER_AXIS] and
     * [AdjustmentKind.UNIFORM_CHECKED]: the second edge as tapped, at the first reading's scale, against the second reading, as a
     * share of that reading (the number the check of F2 refused on). [AdjustmentKind.BOX_BOTH_READINGS]: [TiltCheck.twoScalesPercent].
     */
    val disagreementPercent: Double,
    /**
     * [AdjustmentKind.PER_AXIS]: how much larger (above zero, "stretched") or smaller (below zero, "squeezed") the scale across the
     * first edge is than the scale along it, percent. Zero for [AdjustmentKind.UNIFORM_CHECKED]. Null for a box, where the mapping
     * is a homography and has no single number of this kind.
     */
    val stretchPercent: Double?,
    /** Millimetres per picture pixel along the first edge; null for a box. Arithmetic from a reading and two taps, not a calibration. */
    val mmPerPxAlong: Double?,
    /** Millimetres per picture pixel across the first edge; equal to [mmPerPxAlong] for [AdjustmentKind.UNIFORM_CHECKED]; null for a box. */
    val mmPerPxAcross: Double?,
    /** The angle between the two edges in the picture, 0 to 90 degrees; null for a box. */
    val edgeAngleDeg: Double?,
) {
    public val level: AdjustmentLevel get() = if (disagreementPercent > SILENT_PERCENT) AdjustmentLevel.NOTICE else AdjustmentLevel.SILENT

    public companion object {
        /**
         * ASSUMED, 3 percent: up to here the outline is adjusted without a notice (the number is still reported in the basis text).
         * It is the gate F2 refused at ([TiltCheck.MAX_TWO_SCALES_PERCENT], [OutlineScale.MAX_CHECK_DISAGREEMENT_PERCENT]), kept so
         * that what used to pass without comment still does. No data behind it: an ASSUMED tap error of
         * [PLACEHOLDER_TAP_SIGMA_PX] pixels at each end of an edge a few hundred pixels long is of this order, which is a
         * plausibility argument and not a measurement of a finger.
         */
        public const val SILENT_PERCENT: Double = 3.0

        /**
         * ASSUMED, 15 percent: above this nothing is adjusted and the case is refused, because the readings and the taps then
         * probably describe different edges. Reasons, none of them measured:
         * - A reading taken on the wrong edge or two readings swapped differ from the right one by the ratio of the two edges,
         *   which for most objects is far more than 15 percent (the real run of 2026-12-19: 155.47 mm against 75.5 mm). The limit
         *   does not catch a swap on a nearly square object; nothing here can.
         * - A photo tilted by an angle t about one edge shortens the other direction by 1 - cos t: 15 percent is about 32 degrees.
         *   A photo that far from straight above also has perspective, which one stretch does not correct.
         * - The real run that led to the owner decision disagreed by 6.6 percent, so the limit has to sit clearly above that.
         * Whether 15 is the right number is UNVERIFIED; no experiment has run.
         */
        public const val MAX_PERCENT: Double = 15.0

        /**
         * ASSUMED, 15 degrees: the two edges count as "roughly perpendicular" when the angle between them in the picture is within
         * this of a right angle. Then the scale across the first edge is set almost only by the second reading. Further from a
         * right angle the second edge runs partly along the first, the two scales can no longer be told apart well from two
         * readings, and the outline is not stretched ([AdjustmentKind.UNIFORM_CHECKED]). No data behind the number.
         */
        public const val PERPENDICULAR_TOLERANCE_DEG: Double = 15.0
    }
}

/**
 * The map from picture pixels to millimetres that made a [ScaledOutline] on the straight-above path, so that marks on the photo are
 * placed with the same two scales as the outline's own points: `mm = M * (p - centre)`, M symmetric (a stretch, no turn, no mirror).
 * Results are ESTIMATED with the outline's PLACEHOLDER uncertainty; never measurements.
 */
public data class PictureToMm(val centreX: Double, val centreY: Double, val xx: Double, val xy: Double, val yx: Double, val yy: Double) {
    public fun toMm(p: TapPoint): PointMm {
        val dx = p.x - centreX; val dy = p.y - centreY
        return PointMm(xx * dx + xy * dy, yx * dx + yy * dy)
    }
}
