package io.github.bearyjd.metrologie.feature.instruments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.InstrumentCheckView
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.ui.design.ValueFormat
import kotlinx.coroutines.launch

internal val CheckDraftSaver: Saver<CheckDraft, Any> = listSaver(save = { it.encode() }, restore = { CheckDraft.decode(it) })

/** What the instrument card says about the check, and the way to a new one. */
@Composable
internal fun CheckSection(i: InstrumentView, onCheck: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.check_title), style = MaterialTheme.typography.titleSmall)
        val c = i.check
        if (c == null) Text(stringResource(R.string.check_none), style = MaterialTheme.typography.bodySmall) else CheckSummary(c)
        OutlinedButton(onClick = onCheck) { Text(stringResource(if (c == null) R.string.check_start else R.string.check_again)) }
    }
}

@Composable
private fun CheckSummary(c: InstrumentCheckView) {
    val small = MaterialTheme.typography.bodySmall
    Text(stringResource(R.string.check_summary, c.id, c.blocks, c.readings, ValueFormat.mm(c.minMm, 1), ValueFormat.mm(c.maxMm, 1), c.recordedWall.take(10)), style = small)
    Text(stringResource(R.string.check_summary_error, signedMm(c.zeroOffsetMm), signedMm(c.scaleErrorPpm * 1e-4), ValueFormat.mm(c.repeatabilityMm, 3)), style = small)
    Text(stringResource(R.string.check_summary_u, ValueFormat.mm(c.expandedMm, 3)), style = small)
    Text(stringResource(R.string.check_summary_scope), style = small)
}

private fun signedMm(v: Double): String = ValueFormat.mm(v, 3).let { if (v > 0) "+$it" else it }

/** Entry of a gauge-block table. [onRecord] sends it; a refusal is shown with its reasons and the table stays as typed. */
@Composable
internal fun GaugeCheckScreen(
    label: String, draft: CheckDraft, onDraft: (CheckDraft) -> Unit, onRecord: suspend () -> CommandResult, onClose: (recorded: Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var problems by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    BackHandler { onClose(false) }
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    Column(modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.check_title), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.check_intro), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.check_how), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.check_disconnect), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            draft.resolution, { onDraft(draft.copy(resolution = it)) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, keyboardOptions = decimal,
            label = { Text(stringResource(R.string.check_step)) },
        )
        OutlinedTextField(
            draft.tolerance, { onDraft(draft.copy(tolerance = it)) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, keyboardOptions = decimal,
            label = { Text(stringResource(R.string.check_tolerance)) }, supportingText = { Text(stringResource(R.string.check_tolerance_help)) },
        )
        draft.rows.forEachIndexed { n, row ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        row.nominal, { onDraft(draft.withRow(n, row.copy(nominal = it))) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, keyboardOptions = decimal,
                        label = { Text(stringResource(R.string.check_nominal, n + 1)) },
                    )
                    // A text keyboard: the number keyboard of some phones has no space key.
                    OutlinedTextField(
                        row.readings, { onDraft(draft.withRow(n, row.copy(readings = it))) }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text(stringResource(R.string.check_readings, n + 1)) }, supportingText = { Text(stringResource(R.string.check_readings_help)) },
                    )
                }
            }
        }
        if (draft.rows.size < CheckDraft.MAX_ROWS) OutlinedButton(onClick = { onDraft(draft.copy(rows = draft.rows + CheckRow())) }, enabled = !busy) { Text(stringResource(R.string.check_add_block)) }
        if (problems.isNotEmpty()) Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(R.string.check_refused), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
            problems.forEach { Text(it.replaceFirstChar { c -> c.uppercase() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            when (val r = onRecord()) {
                                is CommandResult.Rejected -> problems = r.reasons
                                is CommandResult.Done -> onClose(true)
                            }
                        } finally { busy = false }
                    }
                },
            ) { Text(stringResource(R.string.check_record)) }
            OutlinedButton(onClick = { onClose(false) }, enabled = !busy) { Text(stringResource(R.string.check_cancel)) }
        }
    }
}

@Preview(showBackground = true, name = "Gauge-block check")
@Composable
private fun PreviewGaugeCheck() {
    MaterialTheme { GaugeCheckScreen("Sylvac S_Cal", CheckDraft("0.01", "0.001", listOf(CheckRow("5", "5.01 5.02 5.01"), CheckRow())), {}, { CommandResult.Done() }, {}) }
}
