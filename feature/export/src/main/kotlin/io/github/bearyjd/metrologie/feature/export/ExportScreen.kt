package io.github.bearyjd.metrologie.feature.export

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.geometry.Mesh
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.ExportSummary
import io.github.bearyjd.metrologie.session.ExportView
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.ui.design.MeshPreview
import kotlinx.coroutines.launch

/**
 * Export readiness, formats, mandatory placeholder wording, accuracy-claims policy, trigger and result bundle.
 * [onShare] is called with a produced file; the platform share sheet is wired by the app (default: no-op).
 * [caseMesh] is the phone-case STL of the latest bundle read back from disk (null when there is none); it is previewed in 3D.
 */
@Composable
public fun ExportScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    modifier: Modifier = Modifier,
    onShare: (ExportFileView) -> Unit = {},
    caseMesh: Mesh? = null,
    onShowResult: () -> Unit = {},
    onComparePrint: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var selection by remember { mutableStateOf(ExportSelection()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val fallback = stringResource(R.string.export_failed_generic)
    val readiness = state.export.readiness
    // Opens the result screen after an export this screen triggered produced the phone-case files. Keyed on the
    // trigger, not the export id: the id is deterministic, so a repeat export with the same inputs has the same id.
    var openAfterExport by remember { mutableStateOf(false) }
    LaunchedEffect(openAfterExport) {
        if (openAfterExport) {
            openAfterExport = false
            if (caseShare(state.export.last) != null) onShowResult()
        }
    }
    val reasons = refusalReasons(state)

    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineSmall) }
        if (state.project == null) {
            item { Text(stringResource(R.string.export_no_project)) }
        }
        if (caseShare(state.export.last) != null) {
            item { Button(onClick = onShowResult) { Text(stringResource(R.string.export_open_result)) } }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.export_readiness_title), style = MaterialTheme.typography.titleSmall)
                    // Status as words, never colour alone.
                    Text(stringResource(if (readiness.canExport) R.string.export_readiness_ready else R.string.export_readiness_blocked), style = MaterialTheme.typography.bodyMedium)
                    if (readiness.statement.isNotBlank()) Text(readiness.statement, style = MaterialTheme.typography.bodySmall)
                    if (reasons.isNotEmpty()) {
                        Text(stringResource(if (state.export.refusal.isNotEmpty()) R.string.export_refused_title else R.string.export_reasons_title), style = MaterialTheme.typography.labelMedium)
                        reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
        state.guidance?.weakerCheck?.let { warning ->
            item {
                Card(Modifier.fillMaxWidth().testTag("weaker_check")) { Text(warning, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (placeholderWarningRequired(state)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.export_placeholder_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.export_placeholder_body), style = MaterialTheme.typography.bodyMedium)
                        state.guidance?.banner?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.export_formats_title), style = MaterialTheme.typography.titleSmall)
                    GroupRow(ExportGroup.SCRIPTS, R.string.export_format_scripts, R.string.export_format_scripts_body, selection) { selection = selection.toggled(it) }
                    Text(stringResource(R.string.export_format_freecad) + ": " + stringResource(R.string.export_format_freecad_body), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp))
                    GroupRow(ExportGroup.DRAWINGS, R.string.export_format_drawings, R.string.export_format_drawings_body, selection) { selection = selection.toggled(it) }
                    GroupRow(ExportGroup.MESHES, R.string.export_format_meshes, R.string.export_format_meshes_body, selection) { selection = selection.toggled(it) }
                    GroupRow(ExportGroup.READINGS, R.string.export_format_readings, R.string.export_format_readings_body, selection) { selection = selection.toggled(it) }
                    if (selection.groups.isEmpty()) Text(stringResource(R.string.export_none_selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = selection.refusePlaceholder, onCheckedChange = { selection = selection.copy(refusePlaceholder = it) })
                        Text(stringResource(R.string.export_refuse_switch), Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.export_claims_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.export_claims_body), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        val r = send(UserEvent.Export(toRequest(selection)))
                        busy = false
                        message = when (r) {
                            is CommandResult.Rejected -> r.reasons.filter { it.isNotBlank() }.joinToString("; ").ifEmpty { fallback }
                            is CommandResult.Done -> { openAfterExport = true; null }
                        }
                    }
                },
                enabled = canTrigger(state, selection) && !busy && !state.export.running,
            ) { Text(stringResource(if (busy || state.export.running) R.string.export_running else R.string.export_run)) }
            if (state.export.running) {
                if (state.export.stage == io.github.bearyjd.metrologie.session.ExportStage.SAVING) androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                else androidx.compose.material3.LinearProgressIndicator(progress = { state.export.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                androidx.compose.material3.OutlinedButton(onClick = { scope.launch { send(UserEvent.CancelExport) } }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.export_cancel)) }
            }
        }
        message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error) } }
        state.export.last?.let { last -> item { BundleCard(last, onShare) } }
        if (state.project != null) item {
            OutlinedButton(onClick = onComparePrint) { Text(stringResource(R.string.compare_open)) }
        }
    }
}

/**
 * The result screen: case preview in a scrolling area, with the primary Share STL button and the one-line caveat pinned
 * below it so they are visible without scrolling. Share OpenSCAD and the full provenance bundle sit in a secondary menu.
 * Shows a note instead when the latest export has no phone-case files. [onBack] returns to the export screen.
 */
@Composable
public fun CaseResultScreen(
    state: SessionViewState,
    caseMesh: Mesh?,
    onShare: (ExportFileView) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = caseShare(state.export.last)
    var why by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // A part made by "Photograph something" is not a phone: its title and its caveat say what it rests on (ADR-0018).
            Text(stringResource(if (state.outline != null) R.string.export_case_result_title_outline else R.string.export_case_result_title), style = MaterialTheme.typography.headlineSmall)
            if (c == null) {
                Text(stringResource(R.string.export_case_result_none))
            } else {
                if (caseMesh != null) MeshPreview(caseMesh)
                Text(stringResource(R.string.export_share_files_note), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (c != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.export_case_caveat_short), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { why = !why }) { Text(stringResource(if (why) R.string.export_case_why_hide else R.string.export_case_why)) }
                }
                if (why) Text(stringResource(if (state.outline != null) R.string.export_case_caveat_outline else R.string.export_case_caveat), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    c.stl?.let { f -> Button(onClick = { onShare(f) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.export_share_stl)) } }
                    Box {
                        OutlinedButton(onClick = { menu = true }) { Text(stringResource(R.string.export_share_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            c.scad?.let { f -> DropdownMenuItem(text = { Text(stringResource(R.string.export_share_scad)) }, onClick = { menu = false; onShare(f) }) }
                            // The 3MF holds the same mesh as the STL. No slicer has been tried on it, and the item says so (OQ-9).
                            c.threeMf?.let { f ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(stringResource(R.string.export_share_3mf))
                                            Text(stringResource(R.string.export_share_3mf_note), style = MaterialTheme.typography.bodySmall)
                                        }
                                    },
                                    onClick = { menu = false; onShare(f) },
                                )
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.export_share_bundle)) }, onClick = { menu = false; onBack() })
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.export_result_back)) }
    }
}

@Composable
private fun GroupRow(group: ExportGroup, @StringRes title: Int, @StringRes body: Int, selection: ExportSelection, onToggle: (ExportGroup) -> Unit) {
    val name = stringResource(title)
    val on = group in selection.groups
    val desc = stringResource(if (on) R.string.export_format_selected else R.string.export_format_not_selected, name)
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = { onToggle(group) }).semantics { contentDescription = desc },
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = on, onCheckedChange = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@StringRes
internal fun levelRes(k: LevelKind): Int = when (k) {
    LevelKind.PARAMETRIC_SCRIPT -> R.string.export_level_parametric_script
    LevelKind.DIMENSIONED_SKETCH -> R.string.export_level_dimensioned_sketch
    LevelKind.MESH -> R.string.export_level_mesh
    LevelKind.DATA -> R.string.export_level_data
    LevelKind.PROVENANCE -> R.string.export_level_provenance
}

@Composable
private fun BundleCard(last: ExportSummary, onShare: (ExportFileView) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.export_result_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.export_result_dir, last.directory), style = MaterialTheme.typography.bodySmall)
            if (last.placeholderLabelled) Text(stringResource(R.string.export_result_placeholder), style = MaterialTheme.typography.labelMedium)
            if (last.statement.isNotBlank()) Text(last.statement, style = MaterialTheme.typography.bodySmall)
            sortedFiles(last.files).forEach { f ->
                val name = fileName(f.path)
                val level = levelKind(f.level)?.let { stringResource(levelRes(it)) } ?: f.level
                val row = stringResource(R.string.export_file_row, name, sizeText(f.sizeBytes), level, shaPrefix(f.sha256))
                val shareDesc = stringResource(R.string.export_file_share_description, name)
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = row },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.export_file_meta, sizeText(f.sizeBytes), level), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.export_file_sha, shaPrefix(f.sha256)), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { onShare(f) }, modifier = Modifier.semantics { contentDescription = shareDesc }) { Text(stringResource(R.string.export_file_share)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ previews

private val previewProject = ProjectListItem("p", "Mounting plate", "plate", "2026-12-06", false)
private val previewFiles = listOf(
    ExportFileView("plate.scad", "PARAMETRIC_SCRIPT", 1830, "a3f1c2d4e5b60718293a4b5c6d7e8f90"),
    ExportFileView("plate.svg", "DIMENSIONED_SKETCH", 4210, "0123456789abcdef0123456789abcdef"),
    ExportFileView("readings.csv", "DATA", 640, "fedcba9876543210fedcba9876543210"),
)

@Preview(showBackground = true, name = "Export ready, placeholder")
@Composable
private fun PreviewReadyPlaceholder() {
    MaterialTheme {
        ExportScreen(
            SessionViewState.EMPTY.copy(
                project = previewProject,
                export = ExportView(ExportReadiness(true, emptyList(), true, "Determined, unverified; labelled PLACEHOLDER")),
            ),
            { CommandResult.Done() },
        )
    }
}

@Preview(showBackground = true, name = "Export blocked")
@Composable
private fun PreviewBlocked() {
    MaterialTheme {
        ExportScreen(
            SessionViewState.EMPTY.copy(
                project = previewProject,
                export = ExportView(
                    ExportReadiness(false, listOf("2 parameters are not determined yet"), false, ""),
                    refusal = listOf("Export contains PLACEHOLDER uncertainty"),
                ),
            ),
            { CommandResult.Done() },
        )
    }
}

@Preview(showBackground = true, name = "Export with bundle")
@Composable
private fun PreviewBundle() {
    MaterialTheme {
        ExportScreen(
            SessionViewState.EMPTY.copy(
                project = previewProject,
                export = ExportView(
                    ExportReadiness(true, emptyList(), true, ""),
                    last = ExportSummary("e1", "exports/e1/", previewFiles, true, "Labelled PLACEHOLDER"),
                ),
            ),
            { CommandResult.Done() },
        )
    }
}
