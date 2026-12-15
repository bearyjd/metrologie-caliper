package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.ExportRequest
import io.github.bearyjd.metrologie.session.SessionViewState

/** Plain logic of the export screen (unit tested). */

/** Groups of outputs the session can be asked for; each maps to one flag of [ExportRequest]. */
internal enum class ExportGroup { SCRIPTS, DRAWINGS, MESHES, READINGS }

internal data class ExportSelection(
    val groups: Set<ExportGroup> = ExportGroup.entries.toSet(),
    /** Refuse (instead of label) an export that would contain PLACEHOLDER uncertainty. */
    val refusePlaceholder: Boolean = false,
    /** What was typed for the phone case's fit; used only when the part gets a phone case. */
    val fit: FitForm = FitForm(),
    /** Corner radius and cut-outs the person confirmed on the photo sketch (ESTIMATED); null when none were. */
    val caseSketch: CaseSketch? = null,
) {
    fun toggled(g: ExportGroup): ExportSelection = copy(groups = if (g in groups) groups - g else groups + g)
}

internal fun toRequest(s: ExportSelection, phoneCase: Boolean): ExportRequest {
    val fit = if (phoneCase) readFit(s.fit, s.groups) else null
    return ExportRequest(
        scripts = ExportGroup.SCRIPTS in s.groups,
        drawings = ExportGroup.DRAWINGS in s.groups,
        meshes = ExportGroup.MESHES in s.groups,
        readings = ExportGroup.READINGS in s.groups,
        refusePlaceholder = s.refusePlaceholder,
        fitProfile = fit?.profile,
        fitCouponMm = fit?.couponMm,
        caseSketch = s.caseSketch.takeIf { phoneCase },
        caseSketchConfirmed = phoneCase && s.caseSketch != null,
    )
}

/** What the phone case card can offer for cut-outs. */
internal enum class SketchOffer { MEASURE_FIRST, AVAILABLE, CONFIRMED }

/** The photo sketch scales only by a measured length and width; without both it is not offered. */
internal fun sketchOffer(readiness: ExportReadiness, s: ExportSelection): SketchOffer = when {
    s.caseSketch != null -> SketchOffer.CONFIRMED
    readiness.caseSize == null -> SketchOffer.MEASURE_FIRST
    else -> SketchOffer.AVAILABLE
}

/**
 * The export button needs readiness from the session, at least one group chosen and, for a phone case, fit fields that can be
 * used. The session decides; we only gate.
 */
internal fun canTrigger(state: SessionViewState, s: ExportSelection): Boolean =
    state.export.readiness.canExport && s.groups.isNotEmpty() &&
        (!state.export.readiness.phoneCase || readFit(s.fit, s.groups).problems.isEmpty())

/**
 * The PLACEHOLDER warning is mandatory whenever an export would be, or was, labelled placeholder, or any uncertainty in
 * play is a placeholder (guidance banner, ADR-0001).
 */
internal fun placeholderWarningRequired(state: SessionViewState): Boolean =
    state.export.readiness.labelledPlaceholder || state.export.last?.placeholderLabelled == true || state.guidance?.banner != null

/** Reasons the user is shown for a blocked or refused export, without duplicates, in order. */
internal fun refusalReasons(state: SessionViewState): List<String> =
    (state.export.refusal + (if (state.export.readiness.canExport) emptyList() else state.export.readiness.blockers))
        .filter { it.isNotBlank() }.distinct()

internal const val SHA_PREFIX_LENGTH = 12

internal fun shaPrefix(sha256: String): String = sha256.lowercase().take(SHA_PREFIX_LENGTH)

internal fun fileName(path: String): String = path.substringAfterLast('/')

/** Human size, binary units, one decimal for KiB and above. */
internal fun sizeText(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${tenths(bytes * 10L / 1024)} KiB"
    else -> "${tenths(bytes * 10L / (1024 * 1024))} MiB"
}

private fun tenths(x10: Long): String = "${x10 / 10}.${x10 % 10}"

/** The bundle's files in a stable order: by path. Level text comes from the session verbatim. */
internal fun sortedFiles(files: List<ExportFileView>): List<ExportFileView> = files.sortedBy { it.path }

/** Formats named in the screen, grouped by the request flag that produces them. */
internal enum class ExportFormat(val group: ExportGroup) {
    SCRIPTS(ExportGroup.SCRIPTS),
    FREECAD_MACRO(ExportGroup.SCRIPTS),
    SVG_DXF(ExportGroup.DRAWINGS),
    STL_3MF(ExportGroup.MESHES),
    JSON_CSV(ExportGroup.READINGS),
}

/** Known levels (the `ExportLevel` names the session passes as text); unknown text is shown verbatim by the screen. */
internal enum class LevelKind { PARAMETRIC_SCRIPT, DIMENSIONED_SKETCH, MESH, DATA, PROVENANCE }

internal fun levelKind(level: String): LevelKind? = LevelKind.entries.firstOrNull { it.name == level }
