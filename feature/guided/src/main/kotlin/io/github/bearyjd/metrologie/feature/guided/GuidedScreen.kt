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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import io.github.bearyjd.metrologie.session.ExportStage
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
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
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.feature.guided.GuidedMapping.allItems
import io.github.bearyjd.metrologie.session.AssumptionView
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ExportRequest
import io.github.bearyjd.metrologie.session.ConflictKindView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.NoticeLevel
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.ui.design.BigButtonHeight
import io.github.bearyjd.metrologie.ui.design.CaptureConfirmSheet
import io.github.bearyjd.metrologie.ui.design.ConflictCard
import io.github.bearyjd.metrologie.ui.design.DiagramShape
import io.github.bearyjd.metrologie.ui.design.DimensionDiagram
import io.github.bearyjd.metrologie.ui.design.Glyph
import io.github.bearyjd.metrologie.ui.design.GlyphIcon
import io.github.bearyjd.metrologie.ui.design.LiveReadingCard
import io.github.bearyjd.metrologie.ui.design.ReadoutDisplay
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme
import io.github.bearyjd.metrologie.ui.design.PlaceholderBanner
import io.github.bearyjd.metrologie.ui.design.StatusChip
import io.github.bearyjd.metrologie.ui.design.StatusKind
import io.github.bearyjd.metrologie.ui.design.StatusLine
import kotlinx.coroutines.launch

/** Width at which the screen switches to two panes (unfolded foldable, tablet): diagram left, current step right. */
private val TwoPaneWidth = 720.dp

/** True when an export bundle holds a phone-case STL or SCAD (`<stem>_phone_case.stl|scad`). */
internal fun hasCaseFiles(paths: List<String>): Boolean =
    paths.any { val n = it.substringAfterLast('/'); ("_phone_case." in n || "_outline_case." in n) && (n.endsWith(".stl") || n.endsWith(".scad")) }

/** The only template whose export holds phone-case files (ExportSuite builds them from a Block geometry). */
internal const val PHONE_CASE_TEMPLATE = "block"

/**
 * Whether the screen uses the phone-case vocabulary (Length / Width / Thickness). Projects store no phone-case marker, so this is
 * decided by the template alone: EVERY "block" project, wizard-made or from the Library, shows "thickness" for the block's height.
 * Display only; the stored label and template hash keep "height".
 */
internal fun usesPhoneCaseWords(templateId: String?): Boolean = templateId == PHONE_CASE_TEMPLATE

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
    /** Opens the result screen after the case files were made (the app routes to it). */
    onSeeCase: () -> Unit = {},
    /** False when the user chose to type the numbers: the ask card then does not offer to connect a caliper. */
    offerConnect: Boolean = true,
    /** Opens the table of all readings. */
    onReview: (() -> Unit)? = null,
) {
    val held = remember { Holder(state) }
    if (state.revision >= held.v.revision) held.v = state
    val s = held.v
    val g = s.guidance
    // The capture last seen waiting for confirmation. Held above the layout branches so fold/resize does not lose it.
    // Not saved: leaving the tab or recreating the screen drops the green readout (the confirmed value stays in the list).
    var watched by remember { mutableStateOf<CaptureId?>(null) }
    // Readings already confirmed when the project was shown never turn green; a reading confirmed since then does (typed ones included).
    val baseline = remember(s.project?.id) { GuidedMapping.confirmedBaseline(s.captures) }
    GuidedMapping.watchTarget(s.captures, baseline, watched)?.let { if (watched != it) watched = it }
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

    // Opens the result only if the export produced phone-case files (other templates export no case). Checked after the
    // new state has been rendered, as the Export screen does.
    var openAfterExport by remember { mutableStateOf(false) }
    LaunchedEffect(openAfterExport) {
        if (openAfterExport) {
            openAfterExport = false
            if (hasCaseFiles(held.v.export.last?.files?.map { it.path }.orEmpty())) onSeeCase()
        }
    }
    val ctx = ScreenCtx(s, g, fire, audible, { audible = it }, offerConnect = offerConnect, review = onReview, seeCase = {
        scope.launch {
            when (val r = send(UserEvent.Export(ExportRequest()))) {
                is CommandResult.Rejected -> rejection = r.reasons.filter { it.isNotBlank() }.ifEmpty { listOf("The case could not be made.") }
                is CommandResult.Done -> openAfterExport = true
            }
        }
    })
    val pending = GuidedMapping.pendingCapture(s.captures)
    val focusScroll = rememberScrollState()
    // A new reading or a new ask is brought into view; the user never has to scroll to find what is wanted now.
    LaunchedEffect(pending?.id, g.active?.id) { focusScroll.animateScrollTo(0) }
    // imePadding: the app is edge-to-edge (adjustResize is ignored there), so the keyboard would cover the typed-reading field.
    BoxWithConstraints(modifier.fillMaxSize().imePadding()) {
        val focus: @Composable () -> Unit = { FocusPane(ctx, pending, watched, rejection) { rejection = null } }
        if (maxWidth >= TwoPaneWidth) {
            Row(Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Diagram(ctx)
                    MoreSection(ctx)
                }
                Column(Modifier.weight(1f).verticalScroll(focusScroll), verticalArrangement = Arrangement.spacedBy(12.dp)) { focus() }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(focusScroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                focus()
                if (pending == null) Diagram(ctx)
                MoreSection(ctx)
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
    val seeCase: () -> Unit,
    /** False when the user chose to type the numbers: no "Connect" button on the ask card. */
    val offerConnect: Boolean = true,
    val review: (() -> Unit)? = null,
) {
    /** Phone-case wording: the block template's "height" is the case's thickness (Length / Width / Thickness everywhere). */
    val phoneCase: Boolean get() = usesPhoneCaseWords(s.project?.templateId)
    val plate: Boolean get() = GuidedMapping.shapeFor(s.project?.templateId, g) is DiagramShape.Plate
    fun plain(label: String) = GuidedMapping.plainLabel(label, phoneCase, plate)
}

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

// ------------------------------------------------------------------ focus pane: the one thing wanted now

/** Either the reading waiting for the user's OK, or the next reading asked for. Everything else lives in [MoreSection]. */
@Composable
private fun FocusPane(c: ScreenCtx, pending: CaptureView?, watched: CaptureId?, rejection: List<String>?, dismissRejection: () -> Unit) {
    val s = c.s
    val g = c.g
    ProgressHeader(c)
    g.banner?.let { PlaceholderLine(it) } // ADR-0001: above the fold, before anything is asked or confirmed
    g.weakerCheck?.let { Text(it, Modifier.testTag("weaker_check"), style = MaterialTheme.typography.bodyMedium) } // ADR-0022
    rejection?.let { RejectionCard(it, dismissRejection) }
    NoticeCard(c)
    if ((g.status == ModelStatus.INCONSISTENT && g.conflicts.isEmpty()) || g.active == null) StatusLine(g.status, g.statusText, g.completeness.summary)
    ConflictsSection(c)

    if (pending != null) {
        key(pending.id.v) {
            CaptureConfirmSheet(
                confirmModelFor(pending, c.phoneCase, c.plate),
                onConfirm = { c.fire(UserEvent.ConfirmCapture(pending.id)) },
                onCorrect = { c.fire(UserEvent.CorrectCapture(pending.id, it)) },
                onRetake = { c.fire(UserEvent.RetakeCapture(pending.id)) },
                onAssign = { c.fire(UserEvent.AssignCapture(pending.id, PlanItemId(it))) },
            )
        }
    }
    if (pending == null) {
        GuidedMapping.justConfirmed(c.s.captures, watched)?.let { done ->
            // The number turns confirmed-green with a check; the haptic CONFIRM comes from FeedbackDiff (G1: green only for confirmed).
            val label = done.itemLabel?.let { c.plain(it).replaceFirstChar { ch -> ch.uppercase() } } ?: stringResource(R.string.readout_confirmed)
            val spoken = stringResource(R.string.readout_confirmed_spoken, label, done.valueText)
            ReadoutDisplay(done.valueText, "mm", label, confirmed = true, description = spoken, modifier = Modifier.testTag("confirmed_readout"))
        }
    }
    val step = NextStep.of(g, s.export.readiness, makesCase = usesPhoneCaseWords(s.project?.templateId), plate = GuidedMapping.shapeFor(s.project?.templateId, g) is DiagramShape.Plate)
    if (pending == null) NextStepCard(c, step)
    if (pending == null || (g.active != null && g.active?.id != pending.planItemId)) AskCard(c, step)

    s.undo?.let { label ->
        TextButton({ c.fire(UserEvent.Undo) }, Modifier.heightIn(min = 48.dp).testTag("undo")) { Text(stringResource(R.string.undo_labelled, label)) }
    }
}

/** All dimensions determined (not verified): the primary button to the result. Otherwise what is missing and how to go on (never a dead end). */
@Composable
private fun NextStepCard(c: ScreenCtx, step: NextStep) {
    when (step) {
        NextStep.Measure -> Unit
        NextStep.DeterminedNoCase -> Card(Modifier.fillMaxWidth().testTag("determined_card")) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.next_all_done_no_case), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.next_unverified), style = MaterialTheme.typography.bodyMedium)
            }
        }
        NextStep.SeeCase -> Card(Modifier.fillMaxWidth().testTag("see_case_card"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.next_all_done), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.next_unverified), style = MaterialTheme.typography.bodyMedium)
                if (c.s.export.running) {
                    // The case is made off the main thread; this stays responsive and can be cancelled or left (rotation, back).
                    // The bar never says 100% while work goes on: sampling, then Simplifying (its own readout), then Saving (no percentage).
                    val p = c.s.export.progress
                    val stage = c.s.export.stage
                    val label = when (stage) {
                        ExportStage.MAKING -> stringResource(R.string.next_making_case, (p * 100).toInt())
                        ExportStage.SIMPLIFYING -> stringResource(R.string.next_simplifying_case, (p * 100).toInt())
                        ExportStage.SAVING -> stringResource(R.string.next_saving_case)
                    }
                    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("making_case"))
                    if (p > 0f && stage != ExportStage.SAVING) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    OutlinedButton({ c.fire(UserEvent.CancelExport) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel_case")) { Text(stringResource(R.string.next_cancel_case)) }
                } else {
                    Button({ c.seeCase() }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("see_case")) { Text(stringResource(R.string.next_see_case)) }
                }
            }
        }
        is NextStep.Missing -> Card(Modifier.fillMaxWidth().testTag("missing_card")) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.next_missing, step.labels.joinToString(", ")), style = MaterialTheme.typography.titleMedium)
                val offer = step.offer
                if (offer != null) {
                    Button({ c.fire(UserEvent.PinItem(offer.id)) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("measure_next")) {
                        Text(stringResource(R.string.next_measure, c.plain(offer.label)))
                    }
                } else {
                    Text(stringResource(R.string.next_none_left), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        is NextStep.Blocked -> Card(Modifier.fillMaxWidth().testTag("blocked_card")) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.next_blocked), style = MaterialTheme.typography.titleMedium)
                step.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun ProgressHeader(c: ScreenCtx) {
    val (n, total) = GuidedMapping.progress(c.g)
    if (c.g.active == null || total == 0) return
    val extra = GuidedMapping.isExtra(c.g)
    val allDone = GuidedMapping.requiredDone(c.g)
    // "All done" only when no required measurement is left; a pinned extra while some remain is just labelled as not counted.
    val text = when {
        extra && allDone -> stringResource(R.string.progress_extra, total)
        extra -> stringResource(R.string.progress_extra_pinned, n - 1, total)
        else -> stringResource(R.string.progress_reading, n, total)
    }
    val fraction = (if (extra && allDone) total else n - 1).toFloat() / total
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("progress").semantics(mergeDescendants = true) { contentDescription = text }) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
}

/** Timestamp of the notice the user dismissed. Process-wide so that it stays dismissed across tab switches. */
private val dismissedNotice = mutableStateOf<Long?>(null)

/** The newest session notice (for example a refused inch-mode reading), prominent until dismissed. */
@Composable
private fun NoticeCard(c: ScreenCtx) {
    // Warnings and errors only; routine messages (recovery after a restart, duplicates) are listed under "Plan and status".
    val notice = c.s.notices.lastOrNull { it.level != NoticeLevel.INFO } ?: return
    var dismissed by dismissedNotice
    if (dismissed == notice.atNanos) return
    Card(Modifier.fillMaxWidth().testTag("notice"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp)) {
            Text(notice.text, style = MaterialTheme.typography.bodyMedium)
            TextButton({ dismissed = notice.atNanos }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.rejected_dismiss)) }
        }
    }
}

/** ADR-0001: the placeholder-uncertainty warning stays on screen; the full text is one tap away. */
@Composable
private fun PlaceholderLine(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (open) {
        PlaceholderBanner(text, Modifier.clickable { open = false })
    } else {
        Text(
            stringResource(R.string.placeholder_short),
            style = MaterialTheme.typography.bodySmall,
            color = MetrologieTheme.colors.nextText,
            modifier = Modifier.fillMaxWidth().clickable { open = true }.heightIn(min = 48.dp).padding(top = 14.dp).testTag("placeholder_line"),
        )
    }
}

@Composable
private fun Diagram(c: ScreenCtx) {
    DimensionDiagram(
        shape = GuidedMapping.shapeFor(c.s.project?.templateId, c.g),
        dims = GuidedMapping.dims(c.s),
        activeLabel = c.g.active?.label?.let(c::plain),
    )
}

/** Status, plan, typed entry and settings: available, but not competing with the current step. */
@Composable
private fun MoreSection(c: ScreenCtx) {
    if (c.s.captures.isNotEmpty()) c.review?.let { TextButton(it, Modifier.heightIn(min = 48.dp).testTag("review_open")) { Text(stringResource(R.string.review_open)) } }
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = !open }, Modifier.heightIn(min = 48.dp).testTag("more_toggle")) {
        Text(stringResource(if (open) R.string.more_hide else R.string.more_show))
    }
    if (!open) return
    val g = c.g
    StatusLine(g.status, g.statusText, g.completeness.summary)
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
    c.s.notices.filter { it.level == NoticeLevel.INFO }.takeLast(3).forEach { Text(it.text, style = MaterialTheme.typography.bodySmall) }
    AssumptionsSection(c)
    QueueSection(c)
    // With nothing left to ask and nothing pending, the ask card already lists them.
    if (g.active != null || GuidedMapping.pendingCapture(c.s.captures) != null) CompletedSection(c)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.audible_title), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.audible_description), style = MaterialTheme.typography.bodySmall)
        }
        Switch(c.audible, c.setAudible, Modifier.testTag("audible_switch"))
    }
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

// ------------------------------------------------------------------ cards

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

/** Asks for exactly one reading: what, where the jaws go, and how it gets into the app. */
@Composable
private fun AskCard(c: ScreenCtx, step: NextStep) {
    val g = c.g
    val item = g.active
    if (item == null) {
        // The next-step card already says what is missing or offers the case; "nothing is waiting" alone is a dead end.
        if (step is NextStep.Measure) Card(Modifier.fillMaxWidth().testTag("active_card")) {
            Text(stringResource(R.string.active_none), Modifier.padding(20.dp), style = MaterialTheme.typography.titleMedium)
        }
        CompletedSection(c)
        return
    }
    val colors = MetrologieTheme.colors
    val inst = GuidedMapping.primaryInstrument(c.s)
    val connected = inst != null && inst.connected
    val ready = connected && inst?.link == LinkView.READY
    // Asked while a reading for another item is unconfirmed: a press would only land in the tray (association rule).
    val declaredJaw = inst?.declaredJaw
    val jawMismatch = declaredJaw != null && declaredJaw != item.jaw && item.jaw != ContactMode.UNSPECIFIED && item.jaw != ContactMode.NOT_APPLICABLE
    val blocked = GuidedMapping.pendingCapture(c.s.captures)?.status == CaptureStatus.AWAITING_CONFIRMATION
    Card(
        Modifier.fillMaxWidth().testTag("active_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(2.dp * colors.strokeScale, colors.next),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.ask_title), style = MaterialTheme.typography.labelLarge, color = colors.nextText)
            val tags = listOfNotNull(
                if (item.role != PlanRole.REQUIRED) stringResource(GuidedMapping.roleRes(item.role)) else null,
                if (item.pinned) stringResource(R.string.active_pinned) else null,
            )
            if (tags.isNotEmpty()) Text(tags.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
            val optionalSpot = item.role == PlanRole.CHECK && GuidedMapping.isSecondPosition(item.label)
            if (optionalSpot) {
                Text(stringResource(R.string.ask_optional_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.ask_optional_body, c.plain(item.label.replace(Regex(",\\s*second position$"), ""))), style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(c.plain(item.label).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.headlineMedium)
            }
            val plate = GuidedMapping.shapeFor(c.s.project?.templateId, c.g) is DiagramShape.Plate
            Text(GuidedMapping.plainInstruction(GuidedMapping.shortInstruction(item), plate), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.ask_coaching), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("coaching"))
            if (jawMismatch) JawMode(c, item)
            if (inst != null && !connected && c.offerConnect) {
                Button(
                    { c.fire(UserEvent.ConnectInstrument(inst.id)) },
                    Modifier.fillMaxWidth().heightIn(min = BigButtonHeight).testTag("connect_instrument"),
                ) { Text(stringResource(R.string.ask_connect, inst.label)) }
            }
            Text(
                when {
                    inst == null || (!connected && !c.offerConnect) -> stringResource(R.string.ask_no_instrument)
                    !connected -> stringResource(R.string.ask_not_connected, inst.label)
                    !ready -> stringResource(R.string.ask_not_ready, inst.label, inst.linkText)
                    blocked -> stringResource(R.string.ask_confirm_first)
                    g.settling -> stringResource(R.string.active_settling)
                    else -> stringResource(R.string.ask_press_send)
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(if (ready && g.settling) "settling" else "ask_how"),
            )
        }
    }
    if (inst != null && GuidedMapping.showsLive(inst)) {
        LiveReadingCard(
            GuidedMapping.liveModel(inst, null),
            settling = g.settling,
            captureEnabled = GuidedMapping.canCaptureLive(inst) && !blocked,
            onCapture = { c.fire(UserEvent.CaptureLive(inst.id)) },
        )
    }
    if (item.role == PlanRole.CHECK && GuidedMapping.isSecondPosition(item.label)) {
        val reason = stringResource(R.string.ask_optional_skip_reason)
        OutlinedButton({ c.fire(UserEvent.WaiveItem(item.id, reason)) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("skip_optional")) {
            Text(stringResource(R.string.ask_optional_skip))
        }
    }
    ManualEntry(true, item.id.v, blocked) { c.fire(UserEvent.EnterManualReading(it)) }
    var more by rememberSaveable(item.id.v) { mutableStateOf(false) }
    TextButton({ more = !more }, Modifier.heightIn(min = 48.dp).testTag("details_toggle")) { Text(stringResource(if (more) R.string.details_hide else R.string.details_show)) }
    if (more) {
        if (!jawMismatch) JawMode(c, item)
        if (item.why.isNotBlank()) {
            if (item.contacts.isNotEmpty()) Text(stringResource(R.string.active_contacts, item.contacts.joinToString(" → ") { GuidedMapping.plainInstruction(it, plate = GuidedMapping.shapeFor(c.s.project?.templateId, c.g) is DiagramShape.Plate) }), style = MaterialTheme.typography.bodySmall)
            Text(GuidedMapping.plainInstruction(item.why, plate = GuidedMapping.shapeFor(c.s.project?.templateId, c.g) is DiagramShape.Plate), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** One line naming the jaws to use; the declaration chips appear on a mismatch or on request. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JawMode(c: ScreenCtx, item: GuidanceItem) {
    val inst: InstrumentView? = GuidedMapping.primaryInstrument(c.s)
    val declared = inst?.declaredJaw
    val mismatch = declared != null && declared != item.jaw && item.jaw != ContactMode.UNSPECIFIED && item.jaw != ContactMode.NOT_APPLICABLE
    var choosing by rememberSaveable(item.id.v) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("jaw_mode")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.jaw_needed, stringResource(GuidedMapping.jawRes(item.jaw))), style = MaterialTheme.typography.titleSmall)
                Text(
                    declared?.let { stringResource(R.string.jaw_declared, stringResource(GuidedMapping.jawRes(it))) } ?: stringResource(R.string.jaw_not_declared),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (inst != null && !mismatch) {
                TextButton({ choosing = !choosing }, Modifier.heightIn(min = 48.dp).testTag("jaw_change")) { Text(stringResource(R.string.jaw_change)) }
            }
        }
        var help by rememberSaveable { mutableStateOf(false) }
        TextButton({ help = !help }, Modifier.heightIn(min = 48.dp).testTag("jaw_help_toggle")) {
            Text(stringResource(if (help) R.string.jaw_help_hide else R.string.jaw_help_button))
        }
        if (help) Text(stringResource(R.string.jaw_help_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("jaw_help_text"))
        if (mismatch) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.WARNING, MetrologieTheme.colors.conflict, size = 18.dp)
                Spacer(Modifier.size(6.dp))
                Text(
                    stringResource(R.string.jaw_mismatch, stringResource(GuidedMapping.jawRes(declared!!)), stringResource(GuidedMapping.jawRes(item.jaw))),
                    style = MaterialTheme.typography.bodyMedium, color = MetrologieTheme.colors.conflictText,
                )
            }
        }
        if (mismatch || choosing) {
            Text(stringResource(R.string.jaw_declare_hint), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuidedMapping.declarableJaws.forEach { m ->
                    FilterChip(
                        selected = declared == m,
                        onClick = { inst?.let { c.fire(UserEvent.DeclareJawMode(it.id, m)) }; choosing = false },
                        enabled = inst != null,
                        label = { Text(stringResource(GuidedMapping.jawRes(m))) },
                        modifier = Modifier.heightIn(min = BigButtonHeight).testTag("jaw_${m.name.lowercase()}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualEntry(enabled: Boolean, itemKey: String, confirmShowing: Boolean, onEnter: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    // LF-4: a newly asked item opens the keyboard without a tap, but never while a confirm card is showing (focus is
    // taken only when it is not); when the confirm card goes away the field takes focus for the next item.
    LaunchedEffect(itemKey, confirmShowing, enabled) { if (enabled && !confirmShowing) runCatching { focus.requestFocus() } }
    // The Enter button and the IME Done action are the same submit; the raw text goes through as typed.
    val submit = { ManualEntryInput.submission(text)?.let { onEnter(it); text = "" } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.manual_title), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.bringIntoViewRequester(bring), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = ManualEntryInput.accept(text, it) },
                // Keep field and Enter button visible when the keyboard opens (field and button share the row) and while typing.
                Modifier.weight(1f).testTag("manual_field").focusRequester(focus)
                    .onFocusChanged { if (it.isFocused) scope.launch { delay(300); bring.bringIntoView() } },
                singleLine = true, enabled = enabled,
                label = { Text(stringResource(R.string.manual_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Button(
                onClick = { submit() },
                enabled = enabled && ManualEntryInput.submission(text) != null,
                modifier = Modifier.heightIn(min = BigButtonHeight).testTag("manual_enter"),
            ) { Text(stringResource(R.string.manual_enter)) }
        }
    }
}

@Composable
private fun ConflictsSection(c: ScreenCtx) {
    val g = c.g
    if (g.conflicts.isEmpty()) return
    g.conflicts.forEach { k ->
        val cap = k.captureIds.firstOrNull()
        val relax: AssumptionView? = k.assumptionId?.let { id -> g.assumptions.firstOrNull { it.id == id } }
        // Suspect readings: say which readings disagree and by how much, and offer to retake either. The planner's own
        // message (technique ids, z-scores) stays for assumption misfits and as a fallback.
        val suspects = if (k.kind == ConflictKindView.SUSPECT_READING) GuidedMapping.suspectReadings(k, c.s.captures, c.phoneCase, c.plate) else emptyList()
        val named = suspects.size in 2..3
        val first = suspects.firstOrNull()
        val second = suspects.getOrNull(1)
        val spread = GuidedMapping.spreadText(suspects)
        val described = suspects.map { stringResource(R.string.conflict_reading, it.label, it.valueText) }.joinToString("; ")
        ConflictCard(
            message = when {
                named && spread != null -> stringResource(R.string.conflict_plain_two, described, spread)
                named -> stringResource(R.string.conflict_plain_many, described)
                else -> k.message
            },
            primaryLabel = when {
                named && first != null -> stringResource(R.string.conflict_retake_value, first.valueText)
                cap != null -> stringResource(R.string.conflict_retake)
                else -> null
            },
            onPrimary = { (if (named) first?.captureId else cap)?.let { c.fire(UserEvent.RetakeCapture(it)) } },
            secondaryLabel = when {
                named && second != null -> stringResource(R.string.conflict_retake_value, second.valueText)
                k.kind == ConflictKindView.ASSUMPTION_MISFIT && relax != null && relax.active && relax.relaxingResolvesConflict == true -> stringResource(R.string.conflict_relax)
                else -> null
            },
            onSecondary = { if (named) second?.let { c.fire(UserEvent.RetakeCapture(it.captureId)) } else relax?.let { c.fire(UserEvent.ToggleAssumption(it.id, false)) } },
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
        val desc = stringResource(R.string.queue_item_description, c.plain(item.label), jaw)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { c.fire(UserEvent.SelectItem(item.id)) }
                .semantics(mergeDescendants = true) { contentDescription = desc }.testTag("queue_${item.id.v}"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusChip(StatusKind.of(item.status))
            Column(Modifier.weight(1f)) {
                Text(c.plain(item.label), style = MaterialTheme.typography.bodyMedium)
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
                Text(c.plain(item.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                cap?.let { Text(io.github.bearyjd.metrologie.ui.design.ValueFormat.withStatus(it.valueText + " mm", status), fontFamily = FontFamily.Monospace) }
            }
            if (cap != null && expanded == item.id.v) {
                key(cap.id.v) {
                    CaptureConfirmSheet(
                        confirmModelFor(cap, c.phoneCase, c.plate),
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
private fun confirmModelFor(c: CaptureView, phoneCase: Boolean, plate: Boolean) =
    GuidedMapping.confirmModel(c, GuidedMapping.attentionRes(c.attention)?.let { stringResource(it) }, phoneCase, plate)
