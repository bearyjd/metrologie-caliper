package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.export.CaseBumpout
import io.github.bearyjd.metrologie.export.CaseCutout
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.export.CutoutPolygon
import io.github.bearyjd.metrologie.export.CutoutRole
import io.github.bearyjd.metrologie.export.OutlinePointMm
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.TemplateOption

/** Plain, UI-framework-free logic of the projects screen (unit tested). */

internal const val MAX_NAME_LENGTH = 80

/** The two profiles offered for sharing. DATA_ONLY / COMPANION_JOB are not user choices in the MVP. */
internal val shareProfiles: List<ExportProfile> = listOf(ExportProfile.FULL, ExportProfile.SHARE)

/** Trimmed, whitespace-collapsed name; control characters are dropped. */
internal fun normaliseName(raw: String): String =
    raw.filter { !it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)

internal fun isValidName(raw: String): Boolean = normaliseName(raw).isNotEmpty()

/** Discrete parameter values the user has chosen, clamped to the template's declared range. */
internal fun initialDiscrete(template: TemplateOption): Map<String, Int> =
    template.discrete.associate { it.key to it.default }

internal fun adjustDiscrete(template: TemplateOption, current: Map<String, Int>, key: String, delta: Int): Map<String, Int> {
    val option = template.discrete.firstOrNull { it.key == key } ?: return current
    val next = ((current[key] ?: option.default) + delta).coerceIn(option.min, option.max)
    return current + (key to next)
}

/** Builds the command payload; null when it must not be sent (blank name, unknown template). */
internal fun buildRequest(name: String, template: TemplateOption?, discrete: Map<String, Int>, priors: Map<String, io.github.bearyjd.metrologie.session.VisualPrior> = emptyMap()): NewProjectRequest? {
    if (template == null || !isValidName(name)) return null
    val clamped = template.discrete.associate { o -> o.key to (discrete[o.key] ?: o.default).coerceIn(o.min, o.max) }
    return NewProjectRequest(partName = normaliseName(name), templateId = template.id, discrete = clamped, priors = priors)
}

/** Which template the form should preselect: keep the current one if still offered, else the first. */
internal fun selectedTemplate(templates: List<TemplateOption>, currentId: String?): TemplateOption? =
    templates.firstOrNull { it.id == currentId } ?: templates.firstOrNull()

internal data class ProjectRow(
    val project: ProjectListItem,
    val isOpen: Boolean,
    /** Label of the template, or null when the template id is unknown (imported, unreadable). */
    val templateLabel: String?,
)

/** Rows in the session's order (newest first); the open project is marked by id. */
internal fun projectRows(projects: List<ProjectListItem>, open: ProjectListItem?, templates: List<TemplateOption>): List<ProjectRow> =
    projects.map { p ->
        ProjectRow(p, isOpen = open?.id == p.id, templateLabel = templateLabelFor(p.templateId, templates))
    }

private val variantSuffix = Regex("^(.+)_(\\d+(?:x\\d+)?)$")

/**
 * Projects store the concrete template id the session resolved (`plate_rect_holes_2x2`, `stepped_shaft_3`), while the
 * catalogue offers the family id (`plate_rect_holes`) with discrete choices. Exact id first, then the family id.
 */
internal fun templateLabelFor(templateId: String?, templates: List<TemplateOption>): String? {
    if (templateId == null) return null
    templates.firstOrNull { it.id == templateId }?.let { return it.label }
    val family = variantSuffix.matchEntire(templateId)?.groupValues?.get(1) ?: return null
    return templates.firstOrNull { it.id == family }?.label
}

/** Text of a command outcome for display: rejection reasons verbatim, joined; or the done message. */
internal fun resultText(r: CommandResult): String? = when (r) {
    is CommandResult.Done -> r.message?.takeIf { it.isNotBlank() }
    is CommandResult.Rejected -> r.reasons.filter { it.isNotBlank() }.joinToString("; ").ifEmpty { null }
}

/** Keys of what each profile strips, as the `Redaction` record names them (project module). */
internal fun strippedBy(profile: ExportProfile): List<String> = when (profile) {
    ExportProfile.FULL -> emptyList()
    ExportProfile.SHARE -> listOf("photo.exif", "instrument.serial", "ble.mac", "inspector.logs", "exports")
    ExportProfile.DATA_ONLY -> listOf("photo.exif", "raw.frames", "instrument.serial", "ble.mac", "inspector.logs", "exports")
    ExportProfile.COMPANION_JOB -> listOf("instrument.serial", "ble.mac", "inspector.logs", "exports")
}

private fun mm(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

/** The three typed sizes: all blank means no guess, all filled must pass [PhoneSpec.problem]. Anything between is not a valid start. */
internal fun phoneCaseProblem(name: String, l: String, w: String, t: String): String? {
    val blank = listOf(l, w, t).all { it.isBlank() }
    if (blank) return null
    val a = mm(l); val b = mm(w); val c = mm(t)
    if (a == null || b == null || c == null) return "Fill in all three sizes in millimetres, or leave all three empty."
    return PhoneSpec(name.ifBlank { "phone" }, a, b, c).problem()?.let { "That does not look like a phone: $it." }
}

/** A block project named after the phone; typed sizes become USER_ASSUMPTION priors (never measurements). Null while the form is invalid. */
internal fun phoneCaseRequest(name: String, l: String, w: String, t: String): NewProjectRequest? {
    if (phoneCaseProblem(name, l, w, t) != null) return null
    val title = name.trim().ifEmpty { "Phone" }.let { "$it case" }
    if (!isValidName(title)) return null
    val priors = if (listOf(l, w, t).all { it.isBlank() }) emptyMap() else PhoneSpec(name.ifBlank { "phone" }, mm(l)!!, mm(w)!!, mm(t)!!).blockPriors()
    return NewProjectRequest(partName = normaliseName(title), templateId = "block", discrete = emptyMap(), priors = priors)
}

/**
 * The saved sketch for the wizard: cut-out corners are put in order (a drag can run either way) and the radius is passed as read.
 * ESTIMATED from pixels, except a default radius ([cornerAssumed]); whether it fits the measured phone is checked at export, not here.
 */
internal fun caseSketchOf(radiusMm: Double, cutouts: List<CaseCutout>, bumpouts: List<CaseBumpout> = emptyList(), cornerAssumed: Boolean = false): CaseSketch = CaseSketch(
    radiusMm,
    cutouts.map { if (it.isPolygon) it else CaseCutout(it.role, minOf(it.x0, it.x1), minOf(it.y0, it.y1), maxOf(it.x0, it.x1), maxOf(it.y0, it.y1)) },
    bumpouts.map { CaseBumpout(it.kind, minOf(it.x0, it.x1), minOf(it.y0, it.y1), maxOf(it.x0, it.x1), maxOf(it.y0, it.y1), it.protrusionMm, it.unitChecked) },
    cornerAssumed,
)

/** Adds a tap to a cut-out shape being drawn (ADR-0019), in phone millimetres. A second tap on the spot of the last one (a double tap) is left out. */
internal fun addShapePoint(points: List<OutlinePointMm>, p: OutlinePointMm): List<OutlinePointMm> {
    val last = points.lastOrNull()
    return if (last != null && kotlin.math.hypot(p.x - last.x, p.y - last.y) < CutoutPolygon.MIN_EDGE_MM) points else points + p
}

/** What came of finishing a tapped shape: the cut-out, or the reason it cannot be used as a sentence for the user. */
internal class ShapeResult(val cutout: CaseCutout?, val message: String?)

/**
 * Finishes a camera cut-out tapped point by point (ADR-0019), with the checks of the save and the export, against the phone size typed so far. The points are ESTIMATED from
 * taps and are never changed here: a shape that cannot be used is refused, not repaired. [others]: the cut-outs already marked, which it must not
 * run into; what is wrong among those themselves is not this shape's fault and is left to [cutoutMessages].
 */
internal fun finishShape(points: List<OutlinePointMm>, lengthMm: Double, widthMm: Double, others: List<CaseCutout> = emptyList()): ShapeResult {
    if (points.size < CutoutPolygon.MIN_POINTS) return ShapeResult(null, "The shape needs at least ${CutoutPolygon.MIN_POINTS} points (it has ${points.size}).")
    val c = CaseCutout.polygon(CutoutRole.CAMERA, points)
    CaseSketch(0.0, listOf(c)).problems(lengthMm, widthMm).firstOrNull()?.let {
        return ShapeResult(null, it.replace("cut-out 1 (${CutoutRole.CAMERA})", "The shape").replaceFirstChar { ch -> ch.uppercase() } + ".")
    }
    val before = cutoutMessages(CaseSketch(0.0, others), lengthMm, widthMm)
    val clash = cutoutMessages(CaseSketch(0.0, others + c), lengthMm, widthMm).firstOrNull { it !in before }
    return if (clash != null) ShapeResult(null, clash) else ShapeResult(c, null)
}

/** Sentences for the user about cut-outs that cannot be made next to each other because one of them is a tapped shape (ADR-0019). The numbers count the cut-outs in the order of the list on the screen, a "sticks out" box not counted. */
internal fun cutoutMessages(sketch: CaseSketch, lengthMm: Double, widthMm: Double): List<String> =
    (sketch.problems(lengthMm, widthMm).filter { it.startsWith("cut-outs ") } + listOfNotNull(sketch.looseProblem(lengthMm, widthMm))).map { it.replaceFirstChar { c -> c.uppercase() } + "." }

/**
 * The protrusion the user typed for a bump-out (ADR-0017), in millimetres; comma or point. Null when blank or not a plain finite number.
 * It stays what was typed: the app never turns it into a measurement. A bump-out whose text gives null is saved as NaN so the save is
 * refused and reported, never silently left out of the case.
 */
internal fun typedProtrusionMm(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * False while the session would refuse to save the sketch (a bump-out with no number, a protrusion outside range, an overlap, ...). The wizard keeps Done disabled then,
 * because creating the project would otherwise clear the draft and lose the sketch when the save is refused. With the phone size typed so far it is also
 * false for a sketch that would cut a piece of the case loose: the save accepts it, but its case STL and 3MF could never be written (ADR-0019).
 */
internal fun sketchComplete(sketch: CaseSketch?, lengthMm: Double? = null, widthMm: Double? = null): Boolean = sketch == null ||
    (sketch.problems(SANE_PHONE_MM, SANE_PHONE_MM, dimensionFree = true).isEmpty() && (lengthMm == null || widthMm == null || sketch.looseProblem(lengthMm, widthMm) == null))

/** Same bound the session uses when saving a sketch (dimension-free), so the wizard gates on exactly what the save would refuse. */
private const val SANE_PHONE_MM = 1000.0
