package io.github.bearyjd.metrologie.feature.projects

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import io.github.bearyjd.metrologie.ui.design.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import io.github.bearyjd.metrologie.ui.design.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.bearyjd.metrologie.export.CaseDesign
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.SketchSize
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.ui.design.LargeTitle
import io.github.bearyjd.metrologie.ui.design.PrimaryButton
import io.github.bearyjd.metrologie.ui.design.SectionLabel
import io.github.bearyjd.metrologie.ui.design.Space
import kotlinx.coroutines.launch

private val EditField.label: Int get() = when (this) {
    EditField.CENTRE_X -> R.string.sketch_edit_centre_x
    EditField.CENTRE_Y -> R.string.sketch_edit_centre_y
    EditField.SIZE_X -> R.string.sketch_edit_size_x
    EditField.SIZE_Y -> R.string.sketch_edit_size_y
    EditField.PROTRUSION -> R.string.sketch_bumpout_protrusion
}

/**
 * The saved photo sketch of the open project, to look at and to change after the project was made (ADR-0015 item 3). The photo is not
 * kept, so it is a drawing and typed numbers. Saving sends [UserEvent.EditSketch]: new revisions, never a change in place. [onSaved] gets
 * the message to show; [onClose] leaves without saving.
 */
@Composable
internal fun SketchEditScreen(saved: CaseSketch, size: SketchSize?, send: suspend (UserEvent) -> CommandResult, onSaved: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var editor by rememberSaveable(saved, stateSaver = listSaver<SketchEditor, String>(save = { it.encode() }, restore = { SketchEditor.decode(it, saved) })) { mutableStateOf(SketchEditor(saved)) }
    val sketch = remember(editor) { editor.toCaseSketch() }
    val status = remember(editor, size) { sketchEditStatus(editor, sketch, size) }
    var busy by remember { mutableStateOf(false) }
    var refused by remember(editor) { mutableStateOf<String?>(null) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val done = stringResource(R.string.sketch_edit_saved)
    fun leave() { if (busy) return; if (editor.toCaseSketch() != saved) confirmLeave = true else onClose() }

    Dialog(onDismissRequest = { leave() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = Space.m)) {
                TextButton(onClick = { leave() }) { Text(stringResource(R.string.wiz_back)) }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    LargeTitle(stringResource(R.string.sketch_edit_title), subtitle = stringResource(R.string.sketch_edit_body))
                    Text(
                        if (size == null) stringResource(R.string.sketch_edit_size_unknown)
                        else stringResource(if (size.determined) R.string.sketch_edit_size_read else R.string.sketch_edit_size_typed, fmtMm(size.lengthMm), fmtMm(size.widthMm)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (size != null) SketchDrawing(editor, sketch, size)
                    Text(stringResource(R.string.sketch_edit_axes), style = MaterialTheme.typography.bodySmall)
                    NumberField(R.string.sketch_edit_radius, editor.radiusText, !editor.radiusMm.isFinite()) { editor = editor.withRadius(it) }
                    if (editor.radiusAssumed) Text(stringResource(R.string.sketch_radius_default, editor.radiusText), style = MaterialTheme.typography.bodySmall)
                    editor.marks.forEachIndexed { i, m ->
                        val name = stringResource(R.string.sketch_edit_mark, stringResource(m.role.label), editor.number(i))
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    val delete = stringResource(R.string.sketch_edit_delete, name)
                                    TextButton(onClick = { editor = editor.delete(i) }, modifier = Modifier.semantics { contentDescription = delete }) { Text(stringResource(R.string.sketch_delete)) }
                                }
                                val points = editor.points(m)
                                if (points > 0) Text(stringResource(R.string.sketch_edit_shape, points), style = MaterialTheme.typography.bodySmall)
                                editor.fields(m).chunked(2).forEach { pair ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                                        pair.forEach { f -> NumberField(f.label, editor.text(m, f), !editor.value(m, f).isFinite(), Modifier.weight(1f)) { editor = editor.type(i, f, it) } }
                                    }
                                }
                                if (m.role == SketchRole.BUMPOUT) {
                                    val out = editor.text(m, EditField.PROTRUSION).trim()
                                    if (editor.asksUnit(m)) {
                                        Text(stringResource(R.string.photo_cap_out_check, out, limitText(CaseSketch.PROTRUSION_CHECK_ABOVE)), style = MaterialTheme.typography.bodyMedium)
                                        OutlinedButton(onClick = { editor = editor.confirmUnit(i) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.photo_cap_confirm)) }
                                    } else if (editor.value(m, EditField.PROTRUSION).isFinite()) Text(stringResource(R.string.sketch_bumpout_typed, out), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    SectionLabel(stringResource(R.string.sketch_edit_add))
                    AddRow(editor) { editor = editor.add(it) }
                    // The margins are fixed in the case generator and are not stored in the project, so they are shown and cannot be changed here.
                    Text(stringResource(R.string.sketch_edit_margins, fmtMm(CaseDesign.CUT_MARGIN), fmtMm(CaseDesign.BUMP_CLEARANCE)), style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.padding(vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    // Above the button, not at the end of the list, so that the reason a change cannot be saved is always in view.
                    if (!status.filled) ErrorText(stringResource(R.string.sketch_edit_fill))
                    status.errors.take(MAX_SHOWN).forEach { ErrorText(it) }
                    if (status.errors.isEmpty()) {
                        status.warnings.take(MAX_SHOWN).forEach { Text(stringResource(R.string.sketch_edit_warning, it), style = MaterialTheme.typography.bodySmall) }
                        if (status.filled && size != null) sketch.nearMisses(size.lengthMm, size.widthMm).forEach { Text(plugNotice(it), style = MaterialTheme.typography.bodySmall) }
                    }
                    refused?.let { ErrorText(it) }
                    PrimaryButton(stringResource(if (busy) R.string.sketch_edit_saving else R.string.sketch_edit_save), enabled = status.canSave && !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val r = send(UserEvent.EditSketch(saved, sketch))
                                if (r.ok) onSaved(done) else refused = resultText(r)
                            } finally { busy = false }
                        }
                    })
                }
            }
        }
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text(stringResource(R.string.sketch_edit_leave_title)) },
        text = { Text(stringResource(R.string.sketch_edit_leave_body)) },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onClose() }) { Text(stringResource(R.string.sketch_edit_leave_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.sketch_edit_leave_keep)) } },
    )
}

/** Most sentences shown above the button; the rest follow once these are solved. */
private const val MAX_SHOWN = 3

@Composable
private fun ErrorText(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

@Composable
private fun NumberField(label: Int, value: String, error: Boolean, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (String) -> Unit) = OutlinedTextField(
    value = value, onValueChange = onChange, label = { Text(stringResource(label)) }, singleLine = true, isError = error,
    // Text, not Decimal: a place left of or above the middle is negative, and a decimal keyboard may have no minus sign.
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = modifier,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRow(editor: SketchEditor, onAdd: (SketchRole) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
    SketchRole.entries.forEach { r -> OutlinedButton(onClick = { onAdd(r) }, enabled = editor.canAdd(r)) { Text(stringResource(r.label)) } }
}

/** The outline and the markings to scale, with their numbers. A marking without all its numbers is not drawn. */
@Composable
private fun SketchDrawing(editor: SketchEditor, sketch: CaseSketch, size: SketchSize) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onBackground)
    val outline = MaterialTheme.colorScheme.primary; val mark = MaterialTheme.colorScheme.error
    val description = stringResource(R.string.sketch_edit_drawing, editor.marks.size)
    val w = (size.lengthMm + 2 * DRAW_PAD_MM).toFloat(); val h = (size.widthMm + 2 * DRAW_PAD_MM).toFloat()
    val cutNames = sketch.cutouts.indices.map { stringResource(R.string.sketch_edit_short_cut, it + 1) }
    val bumpNames = sketch.bumpouts.indices.map { stringResource(R.string.sketch_edit_short_bump, it + 1) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(w / h).semantics { contentDescription = description }) {
        val k = this.size.width / w
        fun at(x: Double, y: Double) = Offset(((x + w / 2) * k).toFloat(), ((y + h / 2) * k).toFloat())
        val r = sketch.cornerRadiusMm.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        drawRoundRect(outline, at(-size.lengthMm / 2, -size.widthMm / 2), Size((size.lengthMm * k).toFloat(), (size.widthMm * k).toFloat()), CornerRadius((r * k).toFloat()), style = Stroke(3f))
        fun box(x0: Double, y0: Double, x1: Double, y1: Double, points: List<Offset>, name: String) {
            if (listOf(x0, y0, x1, y1).any { !it.isFinite() } || x1 <= x0 || y1 <= y0) return
            if (points.isEmpty()) drawRect(mark, at(x0, y0), Size(((x1 - x0) * k).toFloat(), ((y1 - y0) * k).toFloat()), style = Stroke(3f))
            else points.forEachIndexed { i, p -> drawLine(mark, p, points[(i + 1) % points.size], 3f) }
            // drawText throws for a place outside the canvas; a marking typed far away is then only a box that is not seen.
            val p = at(x0, y0)
            if (p.x >= 0 && p.y >= 0 && p.x < this.size.width && p.y < this.size.height) drawText(measurer, name, p, style, softWrap = false)
        }
        sketch.cutouts.forEachIndexed { i, c -> box(c.x0, c.y0, c.x1, c.y1, c.points.map { at(it.x, it.y) }, cutNames[i]) }
        sketch.bumpouts.forEachIndexed { i, b -> box(b.x0, b.y0, b.x1, b.y1, emptyList(), bumpNames[i]) }
    }
}

/** Room round the phone in the drawing, for a plug box that reaches past the edge. */
private const val DRAW_PAD_MM = 12.0
