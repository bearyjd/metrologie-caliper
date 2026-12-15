package io.github.bearyjd.metrologie.feature.export

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.export.CaseDesign
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.session.CaseSize
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.CouponSummary
import io.github.bearyjd.metrologie.session.ExportFileView
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.ExportSummary
import io.github.bearyjd.metrologie.session.ExportView
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.launch

/**
 * Export readiness, formats, mandatory placeholder wording, accuracy-claims policy, trigger and result bundle.
 * [onShare] is called with a produced file; the platform share sheet is wired by the app (default: no-op).
 * [caseSketchEditor] is the photo sketch screen of the app: it is given the measured size and calls its second argument only after
 * the person confirmed every cut-out. Without it the screen offers no cut-outs.
 */
@Composable
public fun ExportScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    modifier: Modifier = Modifier,
    onShare: (ExportFileView) -> Unit = {},
    caseSketchEditor: (@Composable (CaseSize, (CaseSketch) -> Unit, () -> Unit) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(ExportSelection()) }
    // Keyed on the project: what was typed for one part is not carried over to another.
    var fit by rememberSaveable(state.project?.id, stateSaver = FitFormSaver) { mutableStateOf(FitForm()) }
    // A sketch is scaled by one length and width: a new reading of either, or another project, discards it.
    var caseSketch by remember(state.project?.id, state.export.readiness.caseSize) { mutableStateOf<CaseSketch?>(null) }
    var sketching by remember { mutableStateOf(false) }
    val selection = chosen.copy(fit = fit, caseSketch = caseSketch)
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val fallback = stringResource(R.string.export_failed_generic)
    val readiness = state.export.readiness
    val reasons = refusalReasons(state)

    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.export_title), style = MaterialTheme.typography.headlineSmall) }
        if (state.project == null) {
            item { Text(stringResource(R.string.export_no_project)) }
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
                    GroupRow(ExportGroup.SCRIPTS, R.string.export_format_scripts, R.string.export_format_scripts_body, selection) { chosen = chosen.toggled(it) }
                    Text(stringResource(R.string.export_format_freecad) + ": " + stringResource(R.string.export_format_freecad_body), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp))
                    GroupRow(ExportGroup.DRAWINGS, R.string.export_format_drawings, R.string.export_format_drawings_body, selection) { chosen = chosen.toggled(it) }
                    GroupRow(ExportGroup.MESHES, R.string.export_format_meshes, R.string.export_format_meshes_body, selection) { chosen = chosen.toggled(it) }
                    GroupRow(ExportGroup.READINGS, R.string.export_format_readings, R.string.export_format_readings_body, selection) { chosen = chosen.toggled(it) }
                    if (selection.groups.isEmpty()) Text(stringResource(R.string.export_none_selected), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = selection.refusePlaceholder, onCheckedChange = { chosen = chosen.copy(refusePlaceholder = it) })
                        Text(stringResource(R.string.export_refuse_switch), Modifier.weight(1f))
                    }
                }
            }
        }
        if (readiness.phoneCase) {
            item { FitCard(fit, readFit(fit, selection.groups).problems) { fit = it } }
            item { CutoutsCard(sketchOffer(readiness, selection), caseSketch, caseSketchEditor != null, onAdd = { sketching = true }, onRemove = { caseSketch = null }) }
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
                        val r = send(UserEvent.Export(toRequest(selection, readiness.phoneCase)))
                        busy = false
                        message = when (r) {
                            is CommandResult.Rejected -> r.reasons.filter { it.isNotBlank() }.joinToString("; ").ifEmpty { fallback }
                            is CommandResult.Done -> null
                        }
                    }
                },
                enabled = canTrigger(state, selection) && !busy,
            ) { Text(stringResource(if (busy) R.string.export_running else R.string.export_run)) }
        }
        message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error) } }
        state.export.last?.let { last -> item { BundleCard(last, onShare) } }
    }
    val size = readiness.caseSize
    if (sketching && size != null && caseSketchEditor != null) caseSketchEditor(size, { caseSketch = it; sketching = false }, { sketching = false })
}

@Composable
private fun CutoutsCard(offer: SketchOffer, sketch: CaseSketch?, editorAvailable: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.export_cutouts_title), style = MaterialTheme.typography.titleSmall)
            when (offer) {
                SketchOffer.MEASURE_FIRST -> Text(stringResource(R.string.export_cutouts_measure_first), style = MaterialTheme.typography.bodySmall)
                SketchOffer.AVAILABLE -> {
                    Text(stringResource(R.string.export_cutouts_none, CaseDesign.DEFAULT_CORNER.toString()), style = MaterialTheme.typography.bodySmall)
                    if (editorAvailable) OutlinedButton(onClick = onAdd) { Text(stringResource(R.string.export_cutouts_add)) }
                }
                SketchOffer.CONFIRMED -> if (sketch != null) {
                    Text(stringResource(if (sketch.cornerRadiusFitted) R.string.export_cutouts_confirmed else R.string.export_cutouts_confirmed_assumed_radius, sketch.cutouts.size, fmtMm(sketch.cornerRadiusMm)), style = MaterialTheme.typography.bodySmall)
                    sketch.cutouts.forEach { c ->
                        Text("• " + stringResource(R.string.export_cutouts_row, c.role.name, fmtMm(c.x1 - c.x0), fmtMm(c.y1 - c.y0), fmtMm((c.x0 + c.x1) / 2), fmtMm((c.y0 + c.y1) / 2)), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onRemove) { Text(stringResource(R.string.export_cutouts_remove)) }
                }
            }
        }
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

private val FitFormSaver = listSaver<FitForm, String>(
    save = { listOf(it.printer, it.material, it.fit, it.wall, it.lip, it.coupon) },
    restore = { FitForm(it[0], it[1], it[2], it[3], it[4], it[5]) },
)

@Composable
private fun FitCard(form: FitForm, problems: List<String>, onChange: (FitForm) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.export_fit_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.export_fit_body), style = MaterialTheme.typography.bodySmall)
            // What goes into the files when nothing is typed, so that it does not go in unseen. Not filled into any field.
            Text(
                stringResource(R.string.export_fit_assumed, CaseDesign.FIT.toString(), CaseDesign.WALL.toString(), CaseDesign.LIP.toString()),
                style = MaterialTheme.typography.bodySmall,
            )
            FitField(form.coupon, R.string.export_fit_coupon, KeyboardType.Text) { onChange(form.copy(coupon = it)) }
            Text(stringResource(R.string.export_fit_profile_body), style = MaterialTheme.typography.bodySmall)
            FitField(form.printer, R.string.export_fit_printer, KeyboardType.Text) { onChange(form.copy(printer = it)) }
            FitField(form.material, R.string.export_fit_material, KeyboardType.Text) { onChange(form.copy(material = it)) }
            // A text keyboard: a clearance can be negative, and a number pad may have no minus sign.
            FitField(form.fit, R.string.export_fit_clearance, KeyboardType.Text) { onChange(form.copy(fit = it)) }
            FitField(form.wall, R.string.export_fit_wall, KeyboardType.Decimal) { onChange(form.copy(wall = it)) }
            FitField(form.lip, R.string.export_fit_lip, KeyboardType.Decimal) { onChange(form.copy(lip = it)) }
            problems.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun FitField(value: String, @StringRes label: Int, keyboard: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(stringResource(label)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard), modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CouponResult(coupon: CouponSummary) {
    val file = coupon.printFile
    if (file == null) {
        Text(stringResource(R.string.export_coupon_no_stl), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(stringResource(R.string.export_coupon_print, fileName(file)), style = MaterialTheme.typography.labelMedium)
    couponPieces(coupon.piecesMm).forEach { (holes, mm) ->
        Text(stringResource(R.string.export_coupon_piece, holes, mm), style = MaterialTheme.typography.bodySmall)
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
            last.coupon?.let { CouponResult(it) }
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

@Preview(showBackground = true, name = "Export of a phone case, fit fields")
@Composable
private fun PreviewPhoneCase() {
    MaterialTheme {
        ExportScreen(
            SessionViewState.EMPTY.copy(
                project = previewProject,
                export = ExportView(ExportReadiness(true, emptyList(), false, "", phoneCase = true)),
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

private fun fmtMm(v: Double): String = java.lang.String.format(java.util.Locale.US, "%.1f", v)
