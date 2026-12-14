package io.github.bearyjd.metrologie.export

/** One design constant of the phone case, as the exports name it. */
public data class DesignConstant(val name: String, val value: Double, val unit: String, val meaning: String)

/**
 * Design constants of the phone case. ASSUMED, not measured. Every case writer (OpenSCAD script, build123d script, on-device
 * mesh) reads them from here, so they describe the same case.
 */
public object CaseDesign {
    public const val FIT: Double = 0.3
    public const val WALL: Double = 1.6
    public const val LIP: Double = 0.8
    public const val LIP_T: Double = 1.2
    public const val DEFAULT_CORNER: Double = 8.0
    public const val CUT_MARGIN: Double = 1.0

    /** What every case output says when it has no cut-out. */
    public const val NO_OPENINGS: String = "no camera, button or port openings"

    /**
     * Narrowest screen opening a case is made with: three steps of the 0.3 mm mesh grid. A narrower one can vanish from the
     * on-device mesh, which then differs from the scripts.
     */
    private const val MIN_OPENING: Double = 0.9

    /** Why no case can be made for a phone of [lengthMm] x [widthMm]; null when one can. */
    internal fun unbuildable(lengthMm: Double, widthMm: Double): String? =
        if (minOf(lengthMm, widthMm) + 2 * FIT - 2 * LIP > MIN_OPENING + 1e-9) null
        else "no phone case: the lip leaves no usable screen opening in a block ${Fmt.num(minOf(lengthMm, widthMm))} mm across"

    /**
     * The constants that are ASSUMED in a case made with [sketch], in script order. A sketch replaces the assumed corner radius
     * by an ESTIMATED one and brings the margin around its cut-outs.
     */
    public fun assumed(sketch: CaseSketch?): List<DesignConstant> = buildList {
        add(DesignConstant("fit", FIT, "mm", "gap on each side between phone and case"))
        add(DesignConstant("wall", WALL, "mm", "wall and back thickness"))
        add(DesignConstant("lip", LIP, "mm", "how far the rim folds over the screen edge (0 = no lip)"))
        add(DesignConstant("lip_t", LIP_T, "mm", "thickness of that rim"))
        if (sketch == null) add(DesignConstant("corner", DEFAULT_CORNER, "mm", "phone corner radius (not measured; check against the phone)"))
        else add(DesignConstant("cut_margin", CUT_MARGIN, "mm", "extra room around every cut-out"))
    }

    /** The constant as the scripts write it. */
    internal fun literal(c: DesignConstant): String =
        Fmt.num(c.value).let { if (c.name == "cut_margin" && '.' !in it) "$it.0" else it }

    internal fun openings(sketch: CaseSketch?): String {
        val count = sketch?.cutouts?.size ?: 0
        return if (count == 0) NO_OPENINGS else "$count openings placed from a photo sketch (ESTIMATED, not measured)"
    }
}

/** Where a cut-out goes: through the back, or a notch through one side wall of the case. */
internal enum class CutSide { BACK, HIGH_X, LOW_X, HIGH_Y, LOW_Y }

/**
 * The one placement rule of all case writers. The picture shows the phone's back from outside and the case is looked at from +z
 * with its back on z = 0, so both picture axes are negated: a part near the picture's left edge goes to the high-x wall.
 */
internal fun CaseCutout.side(lengthMm: Double, widthMm: Double): CutSide {
    if (role == CutoutRole.CAMERA) return CutSide.BACK
    val mx = (x0 + x1) / 2
    val my = (y0 + y1) / 2
    val left = mx + lengthMm / 2
    val right = lengthMm / 2 - mx
    val top = my + widthMm / 2
    val bottom = widthMm / 2 - my
    return when (minOf(left, right, top, bottom)) {
        left -> CutSide.HIGH_X
        right -> CutSide.LOW_X
        top -> CutSide.HIGH_Y
        else -> CutSide.LOW_Y
    }
}
