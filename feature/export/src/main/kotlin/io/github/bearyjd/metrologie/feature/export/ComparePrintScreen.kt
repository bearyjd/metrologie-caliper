package io.github.bearyjd.metrologie.feature.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.session.ComparableDimension
import io.github.bearyjd.metrologie.session.PrintComparison
import io.github.bearyjd.metrologie.session.PrintComparisonResult
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme
import io.github.bearyjd.metrologie.ui.design.PlaceholderBanner
import io.github.bearyjd.metrologie.ui.design.ProvenanceChip
import io.github.bearyjd.metrologie.ui.design.StatusLine
import io.github.bearyjd.metrologie.ui.design.ValueFormat

/**
 * "Compare print to model" (BACKLOG E5-9): the user types readings of the printed part and sees each difference from the model.
 * For information, not a validation. The screen gets no way to send commands, so nothing typed here can reach the session; the app
 * also holds back a connected caliper's readings while it is open (`UserEvent.SetPrintComparison`).
 */
@Composable
public fun ComparePrintScreen(state: SessionViewState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.compare_title), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.compare_not_validation_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.compare_not_validation_body), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.compare_not_stored), style = MaterialTheme.typography.bodySmall)
                if (state.comparingPrint) Text(stringResource(R.string.compare_caliper_ignored), style = MaterialTheme.typography.bodySmall)
            }
        }
        val g = state.guidance
        if (g == null) {
            Text(stringResource(R.string.compare_no_project))
        } else {
            if (caseNoteNeeded(state)) Text(stringResource(R.string.compare_case_note), style = MaterialTheme.typography.bodyMedium)
            if (state.project?.synthetic == true) Text(stringResource(R.string.compare_synthetic), style = MaterialTheme.typography.bodyMedium)
            StatusLine(g.status, g.statusText, g.completeness.summary)
            g.banner?.let { PlaceholderBanner(it) }
            g.weakerCheck?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            val dimensions = PrintComparison.dimensions(g)
            if (dimensions.isEmpty()) Text(stringResource(R.string.compare_none))
            dimensions.forEach { d ->
                // Keyed by project and dimension: a reading typed for one part never shows up beside another part's size.
                key(state.project?.id, d.name) { DimensionCard(d) }
            }
            val left = PrintComparison.undetermined(g)
            if (left.isNotEmpty()) Text(stringResource(R.string.compare_undetermined, left.joinToString()), style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.compare_back)) }
    }
}

@Composable
private fun DimensionCard(d: ComparableDimension) {
    var typed by rememberSaveable { mutableStateOf("") }
    val result = PrintComparison.compare(d, typed)
    val small = MaterialTheme.typography.bodySmall
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(d.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.compare_model), style = MaterialTheme.typography.labelMedium)
            ProvenanceChip(d.valueClass, valueText = ValueFormat.mm(d.valueMm, 3), unit = "mm")
            if (!d.readDirectly) Text(stringResource(R.string.compare_worked_out), style = small)
            val field = stringResource(R.string.compare_field)
            OutlinedTextField(
                typed, { typed = it }, Modifier.fillMaxWidth().semantics { contentDescription = "${d.label}. $field" }, singleLine = true,
                isError = result is PrintComparisonResult.NotUsable, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text(field) },
            )
            when (result) {
                PrintComparisonResult.Empty -> {}
                is PrintComparisonResult.NotUsable -> Text(stringResource(R.string.compare_not_usable, result.reason), style = small, color = MaterialTheme.colorScheme.error)
                // Words and a sign; no colour, because no limit says which difference is good or bad.
                is PrintComparisonResult.Difference -> {
                    Text(stringResource(R.string.compare_value_line, stringResource(originText(result.printOrigin)), "${ValueFormat.mm(result.printMm, 3)} mm"), style = small)
                    Text(
                        stringResource(R.string.compare_value_line, stringResource(originText(result.differenceOrigin)), stringResource(differenceText(result), signedMm(result.differenceMm))),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Compare print to model, one dimension")
@Composable
private fun PreviewDimension() {
    MetrologieTheme { DimensionCard(ComparableDimension("L", "length", 60.12, ValueClass.MEASURED, true)) }
}
