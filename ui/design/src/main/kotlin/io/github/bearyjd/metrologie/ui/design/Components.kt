package io.github.bearyjd.metrologie.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ValueClass

/** Minimum touch target for the primary controls: large for gloved or one-handed use at a bench. */
val BigButtonHeight = 56.dp

// ------------------------------------------------------------------ StatusLine

/**
 * The four-state model status line (VIEWFINDER_UX 6.1). Not a percent bar: [counts] is the planner's two-count
 * summary (`determined n/m · verified k/m`), rendered verbatim. [statusText] is `GuidanceState.statusText`.
 */
@Composable
fun StatusLine(status: ModelStatus, statusText: String, counts: String, modifier: Modifier = Modifier) {
    val style = ModelStatusStyle.of(status)
    val colors = MetrologieTheme.colors
    val label = stringResource(style.label)
    val desc = stringResource(R.string.status_line_description, label, "$statusText. $counts")
    Surface(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }.testTag("status_line"),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(2.dp * colors.strokeScale, colors.of(style.tone)),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(style.glyph, colors.of(style.tone), size = 28.dp)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(label.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.textOf(style.tone, MaterialTheme.colorScheme.onSurface))
                Text(statusText, style = MaterialTheme.typography.bodyMedium)
                Text(counts, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

// ------------------------------------------------------------------ chips

/** Icon + text label for a plan-item status. [tone] replaces the colour of the status when something else about the row forbids it. */
@Composable
fun StatusChip(kind: StatusKind, modifier: Modifier = Modifier, tone: Tone = kind.tone) {
    val colors = MetrologieTheme.colors
    val label = stringResource(kind.label)
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(kind.glyph, colors.of(tone), size = 16.dp)
        Spacer(Modifier.size(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textOf(tone, MaterialTheme.colorScheme.onSurfaceVariant))
    }
}

/**
 * Provenance badge: glyph + class name (+ optional value text in the class's own format). The class is separate from
 * confirmation and source, so it never takes the status colour of an unconfirmed value (green is for MEASURED only
 * because MEASURED means a confirmed instrument or typed reading).
 */
@Composable
fun ProvenanceChip(valueClass: ValueClass, modifier: Modifier = Modifier, valueText: String? = null, unit: String = "") {
    val kind = ProvenanceKind.of(valueClass)
    val colors = MetrologieTheme.colors
    val label = stringResource(kind.label)
    val tint = colors.of(kind.tone)
    val shown = valueText?.let { ValueFormat.forClass(it, unit, valueClass) }
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = listOfNotNull(label, shown).joinToString(": ") },
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp * colors.strokeScale, tint),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(kind.glyph, tint, size = 14.dp)
            Spacer(Modifier.size(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
            if (shown != null) {
                Spacer(Modifier.size(6.dp))
                Text(shown, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

// ------------------------------------------------------------------ banner

/** Persistent banner for `GuidanceState.banner` (ADR-0001): placeholder uncertainty, no accuracy claim. */
@Composable
fun PlaceholderBanner(text: String, modifier: Modifier = Modifier) {
    val colors = MetrologieTheme.colors
    val title = stringResource(R.string.banner_title)
    val desc = stringResource(R.string.banner_description, text)
    Surface(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }.testTag("placeholder_banner"),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(2.dp * colors.strokeScale, colors.unverified),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
            GlyphIcon(Glyph.HALF_CIRCLE, colors.unverified, size = 22.dp)
            Spacer(Modifier.size(8.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.nextText)
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ------------------------------------------------------------------ live reading

/** Everything [LiveReadingCard] shows; all text is already formatted by the caller. */
data class LiveReadingModel(
    val valueText: String?,
    val unit: String,
    val instrumentLabel: String,
    val linkText: String,
    /** Display resolution, e.g. `0.01 mm` (see [ValueFormat.resolutionFromDisplay]); null if unknown. */
    val resolutionText: String?,
    /** Uncertainty actually established for readings from this instrument; null means none (never invent one). */
    val uncertaintyText: String?,
)

/**
 * The live value of an instrument. It is not a capture: it is labelled as such, and it states display resolution and
 * uncertainty separately so a 0.01 mm display never implies 0.01 mm accuracy (GUIDED_METROLOGY 9).
 */
@Composable
fun LiveReadingCard(
    model: LiveReadingModel,
    settling: Boolean,
    captureEnabled: Boolean,
    onCapture: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MetrologieTheme.colors
    val none = stringResource(R.string.live_none)
    val shown = model.valueText?.let { if (model.unit.isEmpty()) it else "$it ${model.unit}" } ?: none
    val desc = stringResource(R.string.live_card_description, shown)
    Card(
        modifier.fillMaxWidth().testTag("live_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, colors.pending),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.live_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                // Dashed-outline chip: live values are drawn with the PENDING line vocabulary, never as a green value.
                Surface(shape = RoundedCornerShape(50), border = BorderStroke(1.dp, colors.pending), color = Color.Transparent) {
                    Text(stringResource(R.string.live_not_a_capture), Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            // Big grey readout: a live value is never confirmed, so never green (rule G1).
            ReadoutDisplay(model.valueText ?: none, if (model.valueText == null) "" else model.unit, stringResource(R.string.live_title), confirmed = false, description = desc, phase = ReadoutPhase.LIVE)
            Text("${model.instrumentLabel} · ${model.linkText}", style = MaterialTheme.typography.bodySmall)
            Text(
                model.resolutionText?.let { stringResource(R.string.live_resolution, it) } ?: stringResource(R.string.live_resolution_unknown),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(model.uncertaintyText ?: stringResource(R.string.live_uncertainty_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (settling) {
                Text(stringResource(R.string.live_settling), style = MaterialTheme.typography.labelMedium, color = colors.nextText, modifier = Modifier.testTag("settling_note"))
            }
            OutlinedButton(
                onClick = onCapture,
                enabled = captureEnabled && model.valueText != null && !settling,
                modifier = Modifier.fillMaxWidth().heightIn(min = BigButtonHeight).testTag("capture_live"),
            ) { Text(stringResource(R.string.live_capture)) }
        }
    }
}

// ------------------------------------------------------------------ capture confirmation

data class AssignChoice(val key: String, val label: String)

/** A pending (or confirmed) capture as the sheet shows it. Texts are final. */
data class CaptureConfirmModel(
    val valueText: String,
    val unit: String,
    /** The item the capture is bound to, or null for a tray capture. */
    val itemLabel: String?,
    /** Why the capture needs a look (contested, suspicious...), already in words; null if nothing. */
    val attentionText: String?,
    /** Only for suspicious/implausible captures (anchoring policy); null otherwise. */
    val expectedText: String?,
    /** Uncertainty used for this capture, e.g. `0.07 mm`; null if none. */
    val sigmaText: String?,
    val placeholderSigma: Boolean,
    val autoConfirmInMs: Long?,
    val choices: List<AssignChoice>,
    /** False for tray captures: they must be assigned first. */
    val canConfirm: Boolean,
    /** True when the capture is already confirmed (offers Correct and Retake only). */
    val confirmed: Boolean,
    /** Error a gauge-block check found at this length, signed, e.g. `+0.012 mm`; shown beside the value, which is not changed. */
    val checkErrorText: String? = null,
)

private enum class SheetMode { NONE, CORRECT, ASSIGN }

/**
 * Confirm / correct / retake / assign for one capture. Inline surface (not a modal) so the rest of the screen,
 * including the diagram, stays visible while confirming. Confirmation is always an explicit tap here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureConfirmSheet(
    model: CaptureConfirmModel,
    onConfirm: () -> Unit,
    onCorrect: (String) -> Unit,
    onRetake: () -> Unit,
    onAssign: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MetrologieTheme.colors
    var mode by rememberSaveable { mutableStateOf(SheetMode.NONE) }
    var typed by rememberSaveable { mutableStateOf("") }
    val status = if (model.confirmed) StatusKind.CONFIRMED else StatusKind.CAPTURED
    Card(
        modifier.fillMaxWidth().testTag("confirm_sheet"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(2.dp * colors.strokeScale, colors.of(status.tone)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.confirm_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                StatusChip(status)
            }
            // Grey until confirmed, green with a check glyph once confirmed (rule G1); the status chip above says it in words.
            ReadoutDisplay(model.valueText, model.unit, model.itemLabel ?: stringResource(R.string.confirm_tray), confirmed = model.confirmed, description = ValueFormat.withStatus("${model.valueText} ${model.unit}".trim(), status))
            model.attentionText?.let {
                Row(verticalAlignment = Alignment.Top) {
                    GlyphIcon(Glyph.WARNING, colors.conflict, size = 18.dp)
                    Spacer(Modifier.size(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.conflictText)
                }
            }
            model.expectedText?.let { Text(stringResource(R.string.confirm_expected, it), style = MaterialTheme.typography.bodySmall) }
            Text(
                if (model.placeholderSigma) stringResource(R.string.confirm_placeholder_sigma) else model.sigmaText?.let { stringResource(R.string.confirm_sigma, it) } ?: "",
                style = MaterialTheme.typography.bodySmall,
            )
            model.checkErrorText?.let { Text(stringResource(R.string.confirm_check_error, it), style = MaterialTheme.typography.bodySmall) }
            model.autoConfirmInMs?.let { Text(stringResource(R.string.confirm_auto_in, it.toInt()), style = MaterialTheme.typography.bodySmall) }

            when (mode) {
                SheetMode.NONE -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!model.confirmed && model.canConfirm) {
                        Button(
                            onClick = onConfirm,
                            modifier = Modifier.heightIn(min = BigButtonHeight).testTag("confirm"),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.confirmed, contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 24.dp),
                        ) {
                            GlyphIcon(Glyph.CHECK_CIRCLE, Color.Black, size = 20.dp)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.confirm_confirm))
                        }
                    }
                    OutlinedButton({ mode = SheetMode.CORRECT }, Modifier.heightIn(min = BigButtonHeight).testTag("correct")) { Text(stringResource(R.string.confirm_correct)) }
                    OutlinedButton(onRetake, Modifier.heightIn(min = BigButtonHeight).testTag("retake")) { Text(stringResource(R.string.confirm_retake)) }
                    if (model.choices.isNotEmpty()) {
                        OutlinedButton({ mode = SheetMode.ASSIGN }, Modifier.heightIn(min = BigButtonHeight).testTag("assign")) { Text(stringResource(R.string.confirm_assign)) }
                    }
                }
                SheetMode.CORRECT -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        typed, { typed = it }, label = { Text(stringResource(R.string.confirm_correct_hint)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth().testTag("correct_field"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ onCorrect(typed.trim()); typed = ""; mode = SheetMode.NONE }, Modifier.heightIn(min = BigButtonHeight), enabled = typed.isNotBlank()) { Text(stringResource(R.string.confirm_correct_apply)) }
                        TextButton({ mode = SheetMode.NONE }, Modifier.heightIn(min = BigButtonHeight)) { Text(stringResource(R.string.confirm_cancel)) }
                    }
                }
                SheetMode.ASSIGN -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    model.choices.forEach { c ->
                        OutlinedButton({ onAssign(c.key); mode = SheetMode.NONE }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(c.label) }
                    }
                    TextButton({ mode = SheetMode.NONE }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.confirm_cancel)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ conflict

/** A suspect reading or an assumption misfit, with the one or two actions that resolve it. */
@Composable
fun ConflictCard(
    message: String,
    modifier: Modifier = Modifier,
    primaryLabel: String? = null,
    onPrimary: () -> Unit = {},
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
) {
    val colors = MetrologieTheme.colors
    Card(
        modifier.fillMaxWidth().testTag("conflict_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(2.dp * colors.strokeScale, colors.conflict),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.WARNING, colors.conflict, size = 20.dp)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.conflict_title).uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = colors.conflictText)
            }
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (primaryLabel != null || secondaryLabel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (primaryLabel != null) OutlinedButton(onPrimary, Modifier.heightIn(min = 48.dp)) { Text(primaryLabel) }
                    if (secondaryLabel != null) OutlinedButton(onSecondary, Modifier.heightIn(min = 48.dp)) { Text(secondaryLabel) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ previews

@Preview(name = "Status line, four states", showBackground = true)
@Composable
private fun StatusLinePreview() = MetrologieTheme {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusLine(ModelStatus.UNDER_CONSTRAINED, "3 of 8 parameters determined", "determined 3/8 · verified 0/5")
        StatusLine(ModelStatus.DETERMINED_UNVERIFIED, "Determined, not verified: add checks", "determined 8/8 · verified 0/5")
        StatusLine(ModelStatus.VERIFIED, "Verified by checks", "determined 8/8 · verified 5/5")
        StatusLine(ModelStatus.INCONSISTENT, "1 suspect reading", "determined 8/8 · verified 2/5")
    }
}

@Preview(name = "Provenance chips, dark", showBackground = true, backgroundColor = 0xFF121316)
@Composable
private fun ProvenancePreview() = MetrologieTheme(darkTheme = true) {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ValueClass.entries.forEach { ProvenanceChip(it, valueText = "40.02", unit = "mm") }
        StatusKind.entries.forEach { StatusChip(it) }
    }
}

@Preview(name = "Live + banner + conflict", showBackground = true)
@Composable
private fun LivePreview() = MetrologieTheme {
    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlaceholderBanner("Uncertainty is a placeholder. No accuracy is claimed.")
        LiveReadingCard(LiveReadingModel("12.34", "mm", "Caliper", "Ready", "0.01 mm", null), settling = false, captureEnabled = true, onCapture = {})
        ConflictCard("Reading 3 disagrees with the fit.", primaryLabel = "Retake", secondaryLabel = "Relax assumption")
    }
}

@Preview(name = "Confirm sheet", showBackground = true)
@Composable
private fun ConfirmPreview() = MetrologieTheme {
    CaptureConfirmSheet(
        CaptureConfirmModel("8.02", "mm", "hole 1 diameter", "Reading is far from the expected value.", "5.00 mm", "0.07 mm", true, null,
            listOf(AssignChoice("a", "hole 2 diameter")), canConfirm = true, confirmed = false),
        {}, {}, {}, {}, Modifier.padding(8.dp),
    )
}
