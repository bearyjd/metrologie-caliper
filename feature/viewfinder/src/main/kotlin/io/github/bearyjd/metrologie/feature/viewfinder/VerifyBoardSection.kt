package io.github.bearyjd.metrologie.feature.viewfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.perception.fiducial.BoardLayout
import io.github.bearyjd.metrologie.perception.fiducial.BoardSvg
import io.github.bearyjd.metrologie.perception.fiducial.BoardVerificationFlow
import io.github.bearyjd.metrologie.perception.fiducial.EntryProblem
import io.github.bearyjd.metrologie.perception.fiducial.ScaleResult
import io.github.bearyjd.metrologie.perception.fiducial.StartResult
import io.github.bearyjd.metrologie.perception.fiducial.VerificationStep

/**
 * Label of the readings' uncertainty: typed values (ValueSource.MANUAL_ENTRY, the session path cannot carry these lengths yet;
 * see docs/OBJECT_TRACKING.md). Nothing confirms a caliper, so no instrument identity is claimed.
 */
internal const val TYPED_READING_LABEL = "typed reading (instrument not confirmed)"

/** PLACEHOLDER caliper budget (mm, k = 1) until Exp 20 measures one; it propagates and blocks any "verified" claim (ADR-0001). */
internal const val PLACEHOLDER_CALIPER_SIGMA_MM = 0.05

/** Length of the printed scale bar ([BoardSvg.render] default). */
internal const val SCALE_BAR_MM = 100.0

/**
 * Collapsed "Verify printed board size" section: guides the six caliper measurements ([BoardVerificationFlow]) and shows the
 * resulting printed-scale factor. A result describes the print only; it is not a camera accuracy and, with a PLACEHOLDER
 * uncertainty, not a verification. Persisting a `BoardScaleCalibration` needs a session hook (follow-up). UNVERIFIED on device.
 */
@Composable
internal fun VerifyBoardSection(modifier: Modifier = Modifier, layout: BoardLayout = BoardLayout.PLACEHOLDER) {
    val started = BoardVerificationFlow.start(layout, SCALE_BAR_MM, null, Uncertainty.placeholder(PLACEHOLDER_CALIPER_SIGMA_MM, TYPED_READING_LABEL))
    val base = (started as? StartResult.Ready)?.flow
    if (base == null) { Text((started as StartResult.Refused).reason, modifier.testTag("verify_unavailable")); return }
    fun fresh() = base
    // Everything the user typed survives rotation and fold/unfold (rememberSaveable); the computed result is recomputed on restore.
    val flowSaver = listSaver<BoardVerificationFlow, String>(save = { it.toSavedState() }, restore = { BoardVerificationFlow.restore(fresh(), it) })
    var expanded by rememberSaveable { mutableStateOf(false) }
    var flow by rememberSaveable(layout, stateSaver = flowSaver) { mutableStateOf(fresh()) }
    var text by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<EntryProblem?>(null) }
    Column(modifier.fillMaxWidth().testTag("verify_board")) {
        TextButton({ expanded = !expanded }, Modifier.heightIn(min = 48.dp).testTag("verify_board_toggle")) {
            Text(stringResource(if (expanded) R.string.vf_verify_hide else R.string.vf_verify_title))
        }
        if (!expanded) return@Column
        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.vf_verify_intro), style = MaterialTheme.typography.bodySmall)
            when (val s = flow.step) {
                is VerificationStep.Measure -> {
                    Text(stringResource(R.string.vf_verify_step, s.index + 1, s.total), style = MaterialTheme.typography.labelLarge)
                    Text(s.target.instruction + " (" + stringResource(R.string.vf_verify_nominal, BoardSvg.num(s.target.nominalMm)) + ")")
                    OutlinedTextField(
                        text, { text = it; problem = null }, Modifier.fillMaxWidth().testTag("verify_input"),
                        label = { Text(stringResource(R.string.vf_verify_reading)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = problem != null,
                        supportingText = problem?.let { { Text(stringResource(problemText(it))) } },
                    )
                    Button({
                        when (val e = flow.submitText(text)) {
                            is BoardVerificationFlow.Entry.Accepted -> { flow = e.flow; text = ""; problem = null }
                            is BoardVerificationFlow.Entry.Refused -> problem = e.problem
                        }
                    }, Modifier.heightIn(min = 48.dp).testTag("verify_next")) { Text(stringResource(R.string.vf_verify_save)) }
                }
                VerificationStep.ReadyToFinish -> Button({ flow = flow.finish() }, Modifier.heightIn(min = 48.dp).testTag("verify_finish")) { Text(stringResource(R.string.vf_verify_compute)) }
                is VerificationStep.Finished -> when (val r = s.result) {
                    is ScaleResult.Ok -> {
                        Text(r.calibration.statusText, Modifier.testTag("verify_result"))
                        Text(stringResource(R.string.vf_verify_not_stored), style = MaterialTheme.typography.labelSmall)
                    }
                    is ScaleResult.Rejected -> {
                        Text(r.reason.text, Modifier.testTag("verify_rejected"))
                        if (flow.canAcceptOutlier) {
                            Button({ flow = flow.acceptAnyway() }, Modifier.heightIn(min = 48.dp).testTag("verify_accept_anyway")) { Text(stringResource(R.string.vf_verify_accept_anyway)) }
                            TextButton({ flow = flow.stop() }, Modifier.heightIn(min = 48.dp).testTag("verify_stop")) { Text(stringResource(R.string.vf_verify_stop)) }
                        }
                    }
                }
            }
            // A final rejection is rendered once, by the Finished branch above; lastRejection is only the re-ask reason of an outlier.
            if (flow.step is VerificationStep.Measure) flow.lastRejection?.let { Text(it.text, Modifier.testTag("verify_rejected")) }
            // Per-target redo keeps every other reading (also after a rejection); far-from-design readings are flagged, not refused.
            for ((i, t) in flow.targets.withIndex()) flow.readings[t.id]?.let { mm ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val far = if (t.id in flow.farFromNominal) " (" + stringResource(R.string.vf_verify_far) + ")" else ""
                    Text(stringResource(R.string.vf_verify_row, i + 1, BoardSvg.num(mm)) + far, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton({ flow = flow.redo(t.id); text = ""; problem = null }, Modifier.heightIn(min = 48.dp).testTag("verify_redo_" + t.id)) { Text(stringResource(R.string.vf_verify_redo)) }
                }
            }
            if (flow.measuredCount > 0 || flow.finished != null) TextButton({ flow = fresh(); text = ""; problem = null }) { Text(stringResource(R.string.vf_verify_restart)) }
        }
    }
}

private fun problemText(p: EntryProblem): Int = when (p) {
    EntryProblem.NOT_A_NUMBER, EntryProblem.NO_ACTIVE_TARGET, EntryProblem.UNKNOWN_TARGET -> R.string.vf_verify_err_number
    EntryProblem.NOT_POSITIVE -> R.string.vf_verify_err_positive
}
