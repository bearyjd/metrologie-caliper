package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.export.CaseSketch

/**
 * The length and width a saved photo sketch is held against. [determined] is true when both follow from accepted caliper readings (the
 * sizes the export uses); otherwise at least one is the size typed in the wizard, a guess.
 */
public data class SketchSize(val lengthMm: Double, val widthMm: Double, val determined: Boolean)

/** The checks of a photo sketch that is changed after the project exists. The session and the screen use the same ones. */
public object SketchCheck {
    /** Bound for a phone whose size is not known: only what does not depend on the size is checked. */
    internal const val SANE_PHONE_MM: Double = 1000.0

    /**
     * Why [sketch] cannot be saved as a change; empty when it can. The wizard's checks: what is unusable whatever the phone's size, and
     * with a known [size] cut-outs that would cut a piece of the case loose. With a determined size also everything the export would
     * refuse for that size; with a typed guess that is only a warning ([warnings]), because the readings can still change it.
     */
    public fun problems(sketch: CaseSketch, size: SketchSize?): List<String> {
        if (!sketch.cornerRadiusMm.isFinite()) return listOf("the corner radius is not a number")
        val free = sketch.problems(SANE_PHONE_MM, SANE_PHONE_MM, dimensionFree = true)
        if (free.isNotEmpty() || size == null) return free
        val fit = if (size.determined) sketch.problems(size.lengthMm, size.widthMm) else emptyList()
        return fit + listOfNotNull(sketch.looseProblem(size.lengthMm, size.widthMm))
    }

    /** What would keep the export from using [sketch] if the typed size turned out to be right. Empty with a determined size or none. */
    public fun warnings(sketch: CaseSketch, size: SketchSize?): List<String> =
        if (size == null || size.determined || problems(sketch, size).isNotEmpty()) emptyList() else sketch.problems(size.lengthMm, size.widthMm)
}
