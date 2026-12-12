package io.github.bearyjd.metrologie.feature.projects

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.session.CommandResult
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
    ExportProfile.SHARE -> listOf("photo.exif", "instrument.serial", "ble.mac", "inspector.logs")
    ExportProfile.DATA_ONLY -> listOf("photo.exif", "raw.frames", "instrument.serial", "ble.mac", "inspector.logs")
    ExportProfile.COMPANION_JOB -> listOf("instrument.serial", "ble.mac", "inspector.logs")
}
