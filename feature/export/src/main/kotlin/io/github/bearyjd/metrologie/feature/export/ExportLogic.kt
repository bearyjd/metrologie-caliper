package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportRequest
import io.github.bearyjd.metrologie.session.ExportSummary
import io.github.bearyjd.metrologie.session.SessionViewState

/** Plain logic of the export screen (unit tested). */

/** Groups of outputs the session can be asked for; each maps to one flag of [ExportRequest]. */
internal enum class ExportGroup { SCRIPTS, DRAWINGS, MESHES, READINGS }

internal data class ExportSelection(
    val groups: Set<ExportGroup> = ExportGroup.entries.toSet(),
    /** Refuse (instead of label) an export that would contain PLACEHOLDER uncertainty. */
    val refusePlaceholder: Boolean = false,
) {
    fun toggled(g: ExportGroup): ExportSelection = copy(groups = if (g in groups) groups - g else groups + g)
}

internal fun toRequest(s: ExportSelection): ExportRequest = ExportRequest(
    scripts = ExportGroup.SCRIPTS in s.groups,
    drawings = ExportGroup.DRAWINGS in s.groups,
    meshes = ExportGroup.MESHES in s.groups,
    readings = ExportGroup.READINGS in s.groups,
    refusePlaceholder = s.refusePlaceholder,
)

/** The export button needs readiness from the session and at least one group chosen. The session decides; we only gate. */
internal fun canTrigger(state: SessionViewState, s: ExportSelection): Boolean = state.export.readiness.canExport && s.groups.isNotEmpty()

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

/**
 * The case files of a bundle that the result card offers to share (any may be missing, e.g. meshes not requested, or a bundle
 * written before the case 3MF existed). [threeMf] is the same mesh as [stl] in another container; no slicer has been tried on it.
 */
internal data class CaseShare(val stl: ExportFileView?, val scad: ExportFileView?, val threeMf: ExportFileView? = null) {
    val any: Boolean get() = stl != null || scad != null || threeMf != null
}

internal const val CASE_FILE_MARKER = "_phone_case."
/** The case built around a tapped outline that is not a box (ADR-0018); a bundle holds this or the phone case, never both. */
internal const val OUTLINE_CASE_FILE_MARKER = "_outline_case."

/**
 * Finds `<stem>_phone_case.stl`, `.scad` and `.3mf` (or the `_outline_case` ones) among the files of [last]; null when the bundle
 * has none of them. The 3MF of the plain part (`<stem>.3mf`) has no case marker in its name and is never taken for the case.
 */
internal fun caseShare(last: ExportSummary?): CaseShare? {
    val files = last?.files ?: return null
    fun find(ext: String) = files.firstOrNull { val n = fileName(it.path); (CASE_FILE_MARKER in n || OUTLINE_CASE_FILE_MARKER in n) && n.endsWith(".$ext") }
    return CaseShare(find("stl"), find("scad"), find("3mf")).takeIf { it.any }
}
