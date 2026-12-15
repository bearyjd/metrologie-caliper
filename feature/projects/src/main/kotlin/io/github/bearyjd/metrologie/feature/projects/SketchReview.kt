package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.perception.shape.EdgeSnap
import io.github.bearyjd.metrologie.perception.shape.PhoneFrame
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

internal fun reviewSketch(radiusMm: Double, cutouts: List<CaseCutout>, size: CaseSize): SketchReview {
    val sketch = CaseSketch(radiusMm, cutouts)
    return SketchReview(sketch, sketch.problems(size.lengthMm, size.widthMm))
}
