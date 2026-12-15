package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseDesign
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
import io.github.bearyjd.metrologie.perception.shape.PhoneOutlineFit
import io.github.bearyjd.metrologie.session.CaseSize

/** The kinds of cut-out the sketch screen offers, with the export's name for each. */
internal enum class CutRole(val label: Int, val export: CutoutRole) {
    CAMERA(R.string.sketch_camera, CutoutRole.CAMERA),
    BUTTON(R.string.sketch_button, CutoutRole.BUTTON),
    PORT(R.string.sketch_port, CutoutRole.PORT),
    SPEAKER(R.string.sketch_speaker, CutoutRole.SPEAKER),
}

/** A box dragged on the straightened photo, in pixels of [f], as the export's millimetres from the phone's centre (ESTIMATED). */
internal fun cutoutOf(role: CutRole, r: EdgeSnap.Rect, f: PhoneFrame): CaseCutout =
    CaseCutout(role.export, f.xMm(r.x0), f.yMm(r.y0), f.xMm(r.x1), f.yMm(r.y1))

/** What the person is asked to confirm: the sketch as it would be exported, and why it could not be. Empty [problems] means it can be. */
internal class SketchReview(val sketch: CaseSketch, val problems: List<String>)

/** Where a corner radius came from: only a fitted one is ESTIMATED from the photo; the default is ASSUMED. */
internal enum class RadiusBasis { FITTED, FITTED_UNSURE, DEFAULT }

/** The review text and the tick-box wording for a radius of this [basis]: the default radius is assumed, so it must not be confirmed as estimated from the photo. */
internal fun reviewStringsFor(basis: RadiusBasis): Pair<Int, Int> =
    if (basis == RadiusBasis.DEFAULT) R.string.sketch_review_basis_default to R.string.sketch_confirm_default
    else R.string.sketch_review_basis to R.string.sketch_confirm

internal class SketchRadius(val mm: Double, val basis: RadiusBasis)

/** The radius for [fit] at [pxPerMm]; the export's default, marked [RadiusBasis.DEFAULT], when no outline was found or it touches the picture's border. */
internal fun radiusOf(fit: PhoneOutlineFit?, pxPerMm: Double): SketchRadius =
    if (fit != null && !fit.touchesBorder) SketchRadius(fit.cornerRadiusPx / pxPerMm, if (fit.radiusEstimatesAgree) RadiusBasis.FITTED else RadiusBasis.FITTED_UNSURE)
    else SketchRadius(CaseDesign.DEFAULT_CORNER, RadiusBasis.DEFAULT)

internal fun reviewSketch(radiusMm: Double, cutouts: List<CaseCutout>, size: CaseSize, radiusFitted: Boolean = true): SketchReview {
    val sketch = CaseSketch(radiusMm, cutouts, radiusFitted)
    return SketchReview(sketch, sketch.problems(size.lengthMm, size.widthMm))
}
