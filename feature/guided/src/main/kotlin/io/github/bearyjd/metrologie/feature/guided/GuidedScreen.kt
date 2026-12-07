package io.github.bearyjd.metrologie.feature.guided

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.feature.guided.GuidedMapping.allItems
import io.github.bearyjd.metrologie.session.AssumptionView
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ConflictKindView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.ui.design.BigButtonHeight
import io.github.bearyjd.metrologie.ui.design.CaptureConfirmSheet
import io.github.bearyjd.metrologie.ui.design.ConflictCard
import io.github.bearyjd.metrologie.ui.design.DimensionDiagram
import io.github.bearyjd.metrologie.ui.design.Glyph
import io.github.bearyjd.metrologie.ui.design.GlyphIcon
import io.github.bearyjd.metrologie.ui.design.LiveReadingCard
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme
import io.github.bearyjd.metrologie.ui.design.PlaceholderBanner
import io.github.bearyjd.metrologie.ui.design.StatusChip
import io.github.bearyjd.metrologie.ui.design.StatusKind
import io.github.bearyjd.metrologie.ui.design.StatusLine
import kotlinx.coroutines.launch

/** Width at which the screen switches to two panes (unfolded foldable, tablet): diagram left, controls right. */
private val TwoPaneWidth = 720.dp

private class Holder<T>(var v: T)

/**
 * The primary screen. Renders [state] only (never computes status), sends [UserEvent]s through [send]. Stale states
 * (lower `revision` than one already rendered) are dropped. [feedback] overrides haptic/audio output (previews, tests).
 */
@Composable
fun GuidedScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    modifier: Modifier = Modifier,
    feedback: FeedbackSink? = null,
) {
    val held = remember { Holder(state) }
    if (state.revision >= held.v.revision) held.v = state
    val s = held.v
    val g = s.guidance
    if (g == null) {
        Column(modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text(stringResource(R.string.guided_no_project), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("no_project"))
        }
        return
    }

    var audible by rememberSaveable { mutableStateOf(false) }
    var rejection by remember { mutableStateOf<List<String>?>(null) }
    val scope = rememberCoroutineScope()
    val fire: (UserEvent) -> Unit = { e -> scope.launch { (send(e) as? CommandResult.Rejected)?.let { rejection = it.reasons } } }

    val sink = feedback ?: rememberGuidedFeedback(audible)
    val prev = remember { Holder<SessionViewState?>(null) }
    LaunchedEffect(s.revision) {
        FeedbackDiff.between(prev.v, s).forEach(sink::emit)
        prev.v = s
    }

    val ctx = ScreenCtx(s, g, fire, audible) { audible = it }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val diagramPane: @Composable () -> Unit = { DiagramPane(ctx) }
        val controlsPane: @Composable () -> Unit = { ControlsPane(ctx, rejection) { rejection = null } }
        if (maxWidth >= TwoPaneWidth) {
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { diagramPane() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { controlsPane() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                diagramPane()
                controlsPane()
            }
        }
    }
}

private class ScreenCtx(
    val s: SessionViewState,
    val g: GuidanceState,
    val fire: (UserEvent) -> Unit,
    val audible: Boolean,
    val setAudible: (Boolean) -> Unit,
)

/** Haptics always; tone and speech only while [audible]. The audio objects live only while audible is on. */
@Composable
fun rememberGuidedFeedback(audible: Boolean): FeedbackSink {
    val view = LocalView.current
    val context = LocalContext.current
    val audibleNow = rememberUpdatedState(audible)
    val cue = remember(audible) { if (audible) ToneAndSpeechCue(context) else null }
    val captured = stringResource(R.string.spoken_captured)
    val confirmed = stringResource(R.string.spoken_confirmed)
    val conflict = stringResource(R.string.spoken_conflict)
    val sink = remember(cue, view, captured, confirmed, conflict) {
        AndroidFeedback(view, cue, { audibleNow.value }) { e ->
            when (e) {
                FeedbackEvent.Captured -> captured
                FeedbackEvent.Confirmed -> confirmed
                FeedbackEvent.Conflict -> conflict
                is FeedbackEvent.NextItem -> e.spoken
            }
        }
    }
    DisposableEffect(cue) { onDispose { cue?.release() } }
    return sink
}

// ------------------------------------------------------------------ diagram pane

@Composable
private fun DiagramPane(c: ScreenCtx) {
    val g = c.g
    StatusLine(g.status, g.statusText, g.completeness.summary)
    g.banner?.let { PlaceholderBanner(it) }
    ModeStrip(g)
    val cp = g.completeness
    Text(
        stringResource(R.string.completeness_detail, cp.unconfirmed, cp.openConflicts, cp.waived, cp.activeAssumptions),
        style = MaterialTheme.typography.bodySmall,
    )
    if (g.verifiedBlockers.isNotEmpty()) {
        Text(stringResource(R.string.verified_blockers_title), style = MaterialTheme.typography.labelMedium)
        g.verifiedBlockers.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
    }
    DimensionDiagram(
        shape = GuidedMapping.shapeFor(c.s.project?.templateId, g),
        dims = GuidedMapping.dims(c.s),
        activeLabel = g.active?.label,
    )
}

@Composable
private fun ModeStrip(g: GuidanceState) {
    if (g.modeStrip.isEmpty()) return
    val sep = stringResource(R.string.mode_strip_separator)
    val groups = g.modeStrip.map { stringResource(R.string.mode_strip_group, stringResource(GuidedMapping.jawRes(it.jaw)), it.count) }
    val text = groups.joinToString(sep)
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = text }.testTag("mode_strip"),
    )
}

// ------------------------------------------------------------------ controls pane

@Composable
private fun ControlsPane(c: ScreenCtx, rejection: List<String>?, dismissRejection: () -> Unit) {
    val s = c.s
    val g = c.g
    rejection?.let { RejectionCard(it, dismissRejection) }
    s.notices.lastOrNull()?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("notice")) }

    val pending = GuidedMapping.pendingCapture(s.captures)
    if (pending != null) {
        val model = confirmModelFor(pending)
        key(pending.id.v) {
            CaptureConfirmSheet(
                model,
                onConfirm = { c.fire(UserEvent.ConfirmCapture(pending.id)) },
                onCorrect = { c.fire(UserEvent.CorrectCapture(pending.id, it)) },
                onRetake = { c.fire(UserEvent.RetakeCapture(pending.id)) },
                onAssign = { c.fire(UserEvent.AssignCapture(pending.id, PlanItemId(it))) },
            )
        }
    }

    ActiveItemCard(c)
    val inst = GuidedMapping.primaryInstrument(s)
    LiveReadingCard(
        GuidedMapping.liveModel(inst, null),
        settling = g.settling,
        captureEnabled = inst != null && inst.connected,
        onCapture = { inst?.let { c.fire(UserEvent.CaptureLive(it.id)) } },
    )
    ManualEntry(g.active != null) { c.fire(UserEvent.EnterManualReading(it)) }

    UndoRow(c)
    ConflictsSection(c)
    AssumptionsSection(c)
    QueueSection(c)
    CompletedSection(c)
}

@Composable
private fun RejectionCard(reasons: List<String>, dismiss: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().testTag("rejection"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.rejected_title), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            reasons.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            TextButton(dismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.rejected_dismiss)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveItemCard(c: ScreenCtx) {
    val g = c.g
    val item = g.active
    val colors = io.github.bearyjd.metrologie.ui.design.MetrologieTheme.colors
    Card(
        Modifier.fillMaxWidth().testTag("active_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(if (item != null) 3.dp * colors.strokeScale else 1.dp, if (item != null) colors.next else colors.pending),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.active_title), style = MaterialTheme.typography.labelLarge)
            if (item == null) {
                Text(stringResource(R.string.active_none), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusChip(StatusKind.of(item.status))
                Text(stringResource(GuidedMapping.roleRes(item.role)), style = MaterialTheme.typography.labelMedium)
                if (item.pinned) Text(stringResource(R.string.active_pinned), style = MaterialTheme.typography.labelMedium)
            }
            Text(item.label, style = MaterialTheme.typography.titleLarge)
            Text(item.instruction, style = MaterialTheme.typography.bodyLarge)
            if (item.contacts.isNotEmpty()) Text(stringResource(R.string.active_contacts, item.contacts.joinToString(" → ")), style = MaterialTheme.typography.bodySmall)
            if (g.settling) Text(stringResource(R.string.active_settling), style = MaterialTheme.typography.labelLarge, color = colors.nextText, modifier = Modifier.testTag("settling"))
            JawMode(c, item)
            if (item.why.isNotBlank()) {
                var open by rememberSaveable(item.id.v) { mutableStateOf(false) }
                Text(
                    stringResource(R.string.active_why),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clickable { open = !open }.heightIn(min = 48.dp).padding(top = 12.dp),
                )
                if (open) Text(item.why, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JawMode(c: ScreenCtx, item: GuidanceItem) {
    val inst: InstrumentView? = GuidedMapping.primaryInstrument(c.s)
    val declared = inst?.declaredJaw
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("jaw_mode")) {
        Text(stringResource(R.string.jaw_needed, stringResource(GuidedMapping.jawRes(item.jaw))), style = MaterialTheme.typography.titleSmall)
        Text(
            declared?.let { stringResource(R.string.jaw_declared, stringResource(GuidedMapping.jawRes(it))) } ?: stringResource(R.string.jaw_not_declared),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (declared != null && declared != item.jaw && item.jaw != ContactMode.UNSPECIFIED && item.jaw != ContactMode.NOT_APPLICABLE) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.WARNING, MetrologieTheme.colors.conflict, size = 18.dp)
                Spacer(Modifier.size(6.dp))
                Text(
                    stringResource(R.string.jaw_mismatch, stringResource(GuidedMapping.jawRes(declared)), stringResource(GuidedMapping.jawRes(item.jaw))),
                    style = MaterialTheme.typography.bodyMedium, color = MetrologieTheme.colors.conflictText,
                )
            }
        }
        Text(stringResource(R.string.jaw_declare), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.jaw_declare_hint), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GuidedMapping.declarableJaws.forEach { m ->
                FilterChip(
                    selected = declared == m,
                    onClick = { inst?.let { c.fire(UserEvent.DeclareJawMode(it.id, m)) } },
                    enabled = inst != null,
                    label = { Text(stringResource(GuidedMapping.jawRes(m))) },
                    modifier = Modifier.heightIn(min = BigButtonHeight).testTag("jaw_${m.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun ManualEntry(enabled: Boolean, onEnter: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.manual_title), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, Modifier.weight(1f).testTag("manual_field"), singleLine = true, enabled = enabled,
                label = { Text(stringResource(R.string.manual_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Button(
                onClick = { onEnter(text.trim()); text = "" },
                enabled = enabled && text.isNotBlank(),
                modifier = Modifier.heightIn(min = BigButtonHeight).testTag("manual_enter"),
            ) { Text(stringResource(R.string.manual_enter)) }
        }
    }
}

@Composable
private fun UndoRow(c: ScreenCtx) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { c.fire(UserEvent.Undo) }, enabled = c.s.undo != null,
            modifier = Modifier.heightIn(min = BigButtonHeight).weight(1f).testTag("undo"),
        ) { Text(c.s.undo?.let { stringResource(R.string.undo_labelled, it) } ?: stringResource(R.string.undo_none)) }
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.audible_title), style = MaterialTheme.typography.labelMedium)
            Switch(c.audible, c.setAudible, Modifier.testTag("audible_switch"))
        }
    }
    Text(stringResource(R.string.audible_description), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ConflictsSection(c: ScreenCtx) {
    val g = c.g
    if (g.conflicts.isEmpty()) return
    Text(stringResource(R.string.conflicts_title), style = MaterialTheme.typography.titleSmall)
    g.conflicts.forEach { k ->
        val cap = k.captureIds.firstOrNull()
        val relax: AssumptionView? = k.assumptionId?.let { id -> g.assumptions.firstOrNull { it.id == id } }
        ConflictCard(
            message = k.message,
            primaryLabel = if (cap != null) stringResource(R.string.conflict_retake) else null,
            onPrimary = { cap?.let { c.fire(UserEvent.RetakeCapture(it)) } },
            secondaryLabel = if (k.kind == ConflictKindView.ASSUMPTION_MISFIT && relax != null && relax.active && relax.relaxingResolvesConflict == true) stringResource(R.string.conflict_relax) else null,
            onSecondary = { relax?.let { c.fire(UserEvent.ToggleAssumption(it.id, false)) } },
        )
    }
}

@Composable
private fun assumptionStatusText(a: AssumptionView): String = stringResource(
    when (a.testStatus) {
        AssumptionTestStatus.UNTESTED -> R.string.assumption_test_untested
        AssumptionTestStatus.PASSED -> R.string.assumption_test_passed
        AssumptionTestStatus.FAILED -> R.string.assumption_test_failed
        AssumptionTestStatus.WAIVED -> R.string.assumption_test_waived
    },
)

@Composable
private fun AssumptionsSection(c: ScreenCtx) {
    if (c.g.assumptions.isEmpty()) return
    Text(stringResource(R.string.assumptions_title), style = MaterialTheme.typography.titleSmall)
    c.g.assumptions.forEach { a ->
        val status = assumptionStatusText(a)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("assumption_${a.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(a.label, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.assumption_state, status, a.relaxHint), style = MaterialTheme.typography.bodySmall)
            }
            Switch(a.active, { c.fire(UserEvent.ToggleAssumption(a.id, it)) })
        }
    }
}

@Composable
private fun QueueSection(c: ScreenCtx) {
    Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleSmall)
    if (c.g.queue.isEmpty()) Text(stringResource(R.string.queue_empty), style = MaterialTheme.typography.bodySmall)
    c.g.queue.forEach { item ->
        val jaw = stringResource(GuidedMapping.jawRes(item.jaw))
        val desc = stringResource(R.string.queue_item_description, item.label, jaw)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { c.fire(UserEvent.SelectItem(item.id)) }
                .semantics(mergeDescendants = true) { contentDescription = desc }.testTag("queue_${item.id.v}"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusChip(StatusKind.of(item.status))
            Column(Modifier.weight(1f)) {
                Text(item.label, style = MaterialTheme.typography.bodyMedium)
                Text(jaw, style = MaterialTheme.typography.labelSmall)
            }
            TextButton({ c.fire(UserEvent.PinItem(item.id)) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.queue_pin)) }
        }
    }
}

@Composable
private fun CompletedSection(c: ScreenCtx) {
    if (c.g.completed.isEmpty()) return
    Text(stringResource(R.string.completed_title), style = MaterialTheme.typography.titleSmall)
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    c.g.completed.forEach { item ->
        val cap = GuidedMapping.confirmedCaptureFor(item.id, c.s.captures)
        val status = StatusKind.of(item.status)
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = cap != null) { expanded = if (expanded == item.id.v) null else item.id.v },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(status)
                Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                cap?.let { Text(io.github.bearyjd.metrologie.ui.design.ValueFormat.withStatus(it.valueText + " mm", status), fontFamily = FontFamily.Monospace) }
            }
            if (cap != null && expanded == item.id.v) {
                key(cap.id.v) {
                    CaptureConfirmSheet(
                        confirmModelFor(cap),
                        onConfirm = {},
                        onCorrect = { c.fire(UserEvent.CorrectCapture(cap.id, it)); expanded = null },
                        onRetake = { c.fire(UserEvent.RetakeCapture(cap.id)); expanded = null },
                        onAssign = { c.fire(UserEvent.AssignCapture(cap.id, PlanItemId(it))); expanded = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun confirmModelFor(c: CaptureView) =
    GuidedMapping.confirmModel(c, GuidedMapping.attentionRes(c.attention)?.let { stringResource(it) })
