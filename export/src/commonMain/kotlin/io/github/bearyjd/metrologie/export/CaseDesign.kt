package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.FitProfile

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

    // What a fit profile may ask for. These bound what the writers accept; they are not advice about any printer.
    public const val MIN_FIT: Double = -0.5
    public const val MAX_FIT: Double = 2.0
    /** Three steps of the mesh grid. */
    public const val MIN_WALL: Double = 0.9
    public const val MAX_WALL: Double = 10.0
    /**
     * Two steps of the mesh grid. A narrower lip, or none, gave on-device meshes that tools/atelier does not accept at some
     * wall thicknesses.
     */
    public const val MIN_LIP: Double = 0.6
    public const val MAX_LIP: Double = 5.0
    public const val MAX_PROFILE_TEXT: Int = 80

    /** The three constants a fit profile can set, as one case uses them. */
    internal data class Sizes(val fit: Double, val wall: Double, val lip: Double)

    /** Why [profile] cannot be applied; empty when it can. */
    public fun problems(profile: FitProfile): List<String> = buildList {
        for ((what, text) in listOf("printer" to profile.printer, "material" to profile.material))
            if (text.isBlank() || text.length > MAX_PROFILE_TEXT || text.any { it.isISOControl() })
                add("the fit profile's $what must be 1 to $MAX_PROFILE_TEXT characters on one line")
        if (profile.fitMm !in MIN_FIT..MAX_FIT) add("the fit profile's clearance must be between $MIN_FIT and $MAX_FIT mm per side")
        profile.wallMm?.let { if (it !in MIN_WALL..MAX_WALL) add("the fit profile's wall must be between $MIN_WALL and $MAX_WALL mm") }
        profile.lipMm?.let { if (it !in MIN_LIP..MAX_LIP) add("the fit profile's lip must be between $MIN_LIP and $MAX_LIP mm") }
    }

    /** The constants of a case made with [profile]; the defaults without one. Throws [ExportRefused] on an unusable profile. */
    internal fun sizes(profile: FitProfile?): Sizes {
        if (profile == null) return Sizes(FIT, WALL, LIP)
        problems(profile).takeIf { it.isNotEmpty() }?.let { throw ExportRefused(it) }
        return Sizes(profile.fitMm, profile.wallMm ?: WALL, profile.lipMm ?: LIP)
    }

    /** Why no case can be made for this phone with these constants; null when one can. */
    internal fun unbuildable(lengthMm: Double, widthMm: Double, thicknessMm: Double, sizes: Sizes): String? = when {
        minOf(lengthMm, widthMm) + 2 * sizes.fit - 2 * sizes.lip <= MIN_OPENING + 1e-9 ->
            "no phone case: the lip leaves no usable screen opening in a block ${Fmt.num(minOf(lengthMm, widthMm))} mm across"
        thicknessMm + 2 * sizes.fit <= MIN_OPENING ->
            "no phone case: a clearance of ${Fmt.num(sizes.fit)} mm leaves no usable pocket in a block ${Fmt.num(thicknessMm)} mm thick"
        else -> null
    }

    /**
     * The constants that are ASSUMED in a case made with [sketch] and [profile], in script order. A sketch whose radius was fitted to the photo replaces the assumed
     * corner radius by an ESTIMATED one (one that was not fitted stays ASSUMED, with the value the person confirmed) and brings the margin around its cut-outs; a profile sets fit, wall and lip.
     */
    public fun assumed(sketch: CaseSketch?, profile: FitProfile? = null): List<DesignConstant> = buildList {
        val sizes = sizes(profile)
        add(DesignConstant("fit", sizes.fit, "mm", "gap on each side between phone and case"))
        add(DesignConstant("wall", sizes.wall, "mm", "wall and back thickness"))
        add(DesignConstant("lip", sizes.lip, "mm", "how far the rim folds over the screen edge (0 = no lip)"))
        add(DesignConstant("lip_t", LIP_T, "mm", "thickness of that rim"))
        if (sketch == null) add(DesignConstant("corner", DEFAULT_CORNER, "mm", "phone corner radius (not measured; check against the phone)"))
        else if (!sketch.cornerRadiusFitted) add(DesignConstant("corner", sketch.cornerRadiusMm, "mm", "phone corner radius (no radius was found in the photo: default, not measured; check against the phone)"))
        if (sketch != null) add(DesignConstant("cut_margin", CUT_MARGIN, "mm", "extra room around every cut-out"))
    }

    /** The constant as the scripts write it. */
    internal fun literal(c: DesignConstant): String =
        Fmt.num(c.value).let { if (c.name == "cut_margin" && '.' !in it) "$it.0" else it }

    internal fun openings(sketch: CaseSketch?): String {
        val count = sketch?.openingCount ?: 0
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
