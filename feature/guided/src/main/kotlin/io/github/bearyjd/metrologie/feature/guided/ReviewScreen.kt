package io.github.bearyjd.metrologie.feature.guided

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.ui.design.CaptureConfirmSheet
import io.github.bearyjd.metrologie.ui.design.PlaceholderBanner
import io.github.bearyjd.metrologie.ui.design.ProvenanceChip
import io.github.bearyjd.metrologie.ui.design.ValueFormat
import kotlinx.coroutines.launch

/**
 * All readings of the open project in one table (E5-7), then the sizes worked out from them and what is assumed. Tapping a reading
 * opens the same card as on Measure: confirm, correct (a new revision, the old one is kept) or take again.
 */
@Composable
fun ReviewScreen(state: SessionViewState, send: suspend (UserEvent) -> CommandResult, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val table = remember(state) { ReviewTable.of(state) }
    val phoneCase = usesPhoneCaseWords(state.project?.templateId)
    val plate = state.guidance?.let { GuidedMapping.shapeFor(state.project?.templateId, it) } is io.github.bearyjd.metrologie.ui.design.DiagramShape.Plate
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var refusal by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val fire: (UserEvent) -> Unit = { e ->
        opened = null
        scope.launch { refusal = (send(e) as? CommandResult.Rejected)?.reasons?.filter { it.isNotBlank() }.orEmpty() }
    }
    LazyColumn(modifier.padding(horizontal = 16.dp).testTag("review"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(onClick = onBack) { Text(stringResource(R.string.review_back)) }
            Text(stringResource(R.string.review_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                when {
                    state.project == null -> stringResource(R.string.guided_no_project)
                    table.readings.isEmpty() -> stringResource(R.string.review_none)
                    table.open == 0 -> stringResource(R.string.review_all_confirmed, table.confirmed)
                    else -> stringResource(R.string.review_some_open, table.confirmed, table.open)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        state.guidance?.banner?.let { item { PlaceholderBanner(it) } }
        state.guidance?.weakerCheck?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        if (refusal.isNotEmpty()) item { refusal.forEach { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) } }
        if (table.readings.isNotEmpty()) item { Heading(R.string.review_readings) }
        items(table.readings, key = { "r-" + it.capture.id.v }) { r ->
            val c = r.capture
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { opened = if (opened == c.id.v) null else c.id.v }.padding(vertical = 4.dp)) {
                    Top(r.label ?: stringResource(R.string.review_no_label), if (r.valueClass == null) "? ${c.valueText} mm" else "${c.valueText} mm")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        r.valueClass?.let { ProvenanceChip(it) }
                        Text(stringResource(r.status), style = MaterialTheme.typography.labelLarge)
                    }
                    Small(r.uncertaintyText + ", " + stringResource(r.basis))
                    Small(stringResource(R.string.review_from, listOfNotNull(stringResource(r.source), r.instrument).joinToString(": ")))
                    c.check?.let { Small(stringResource(R.string.review_check_error, (if (it.errorMm > 0) "+" else "") + ValueFormat.mm(it.errorMm, 3))) }
                    if (c.assumptions.isNotEmpty()) Small(stringResource(R.string.review_assumed, c.assumptions.joinToString("; ")))
                    c.note?.takeIf { it.isNotBlank() }?.let { Small(it) }
                }
                if (opened == c.id.v) key(c.id.v, c.revision) {
                    CaptureConfirmSheet(
                        GuidedMapping.confirmModel(c, GuidedMapping.attentionRes(c.attention)?.let { stringResource(it) }, phoneCase, plate).copy(itemLabel = r.label),
                        onConfirm = { fire(UserEvent.ConfirmCapture(c.id)) },
                        onCorrect = { fire(UserEvent.CorrectCapture(c.id, it)) },
                        onRetake = { fire(UserEvent.RetakeCapture(c.id)) },
                        onAssign = { fire(UserEvent.AssignCapture(c.id, PlanItemId(it))) },
                    )
                }
                HorizontalDivider()
            }
        }
        if (table.sizes.isNotEmpty()) item { Heading(R.string.review_sizes) }
        items(table.sizes, key = { "s-" + it.name }) { z ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Top(z.label, ValueFormat.forClass(z.valueText, "mm", z.valueClass))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProvenanceChip(z.valueClass)
                    if (!z.determined) Text(stringResource(R.string.review_size_open), style = MaterialTheme.typography.labelLarge)
                }
                z.uncertaintyText?.let { Small(if (z.placeholder) it + ", " + stringResource(R.string.review_basis_placeholder) else it) }
                if (state.project?.synthetic == true) Small(stringResource(R.string.review_synthetic))
                HorizontalDivider()
            }
        }
        if (table.sizesAreOutline) item { Text(stringResource(R.string.review_outline), style = MaterialTheme.typography.bodyMedium) }
        val assumed = state.guidance?.assumptions.orEmpty().filter { it.active }
        if (assumed.isNotEmpty() && !table.sizesAreOutline) item {
            Heading(R.string.review_assumptions)
            assumed.forEach { Text("• " + GuidedMapping.plainLabel(it.label, phoneCase, plate), style = MaterialTheme.typography.bodyMedium) }
        }
        if (state.sketch != null) item { Text(stringResource(R.string.review_sketch), Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable private fun Heading(text: Int) = Text(stringResource(text), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)

@Composable private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall)

@Composable
private fun Top(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
    Text(value, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
}
