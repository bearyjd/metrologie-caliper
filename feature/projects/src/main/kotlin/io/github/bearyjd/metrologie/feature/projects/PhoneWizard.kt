package io.github.bearyjd.metrologie.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.export.CaseSketch
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.ui.design.LargeTitle
import io.github.bearyjd.metrologie.ui.design.PrimaryButton
import io.github.bearyjd.metrologie.ui.design.SecondaryButton
import io.github.bearyjd.metrologie.ui.design.Space
import io.github.bearyjd.metrologie.ui.design.StepDots

/**
 * Phone case wizard (UI plan, PR 4): one question per screen, one primary button. Typed sizes are only a starting guess
 * (USER_ASSUMPTION priors, ADR-0014); the caliper readings come next in the guided screen and replace them.
 */
@Composable
internal fun PhoneWizard(
    assist: PhoneAssist?,
    instruments: List<InstrumentView>,
    onScan: () -> Unit,
    onConnect: (InstrumentId) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (NewProjectRequest, CaseSketch?, typeOnly: Boolean) -> Unit,
    bluetoothPrompt: @Composable () -> Unit = {},
    /** Entries the wizard starts from (a draft being resumed, or empty). Read once. */
    draft: WizardDraft = WizardDraft.EMPTY,
    /** Every change of step or entry is reported so the draft outlives this dialog (Back, rotation, process death). */
    onDraftChange: (WizardDraft) -> Unit = {},
    /** Cancel button: the caller clears the draft and closes. System Back / outside tap is [onDismiss] and keeps the draft. */
    onCancel: () -> Unit = onDismiss,
    connectError: ConnectRefusal? = null,
) {
    // Everything entered, the sketch's geometry too, is one value saved by its own encode/decode, so a rotation loses none of it.
    var entry by rememberSaveable(stateSaver = listSaver<WizardDraft, String>(save = { it.encode() }, restore = { WizardDraft.decode(it) })) { mutableStateOf(draft.copy(step = resumeStep(draft.step))) }
    val step = entry.step; val name = entry.name; val l = entry.length; val w = entry.width; val t = entry.thickness
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(entry) { onDraftChange(entry.copy(step = resumeStep(entry.step))) }
    val connected = caliperConnected(instruments)
    fun goTo(to: Int) { entry = entry.goTo(to) }
    val problem = phoneCaseProblem(name, l, w, t)
    val request = phoneCaseRequest(name, l, w, t)
    val sl = sizeMm(l); val sw = sizeMm(w)
    val sketchNow = remember(entry) { entry.sketchNow() }
    val sketch = remember(sketchNow) { sketchNow?.toCaseSketch() }
    val sketchReady = remember(sketch, sl, sw) { sketchComplete(sketch, sl, sw) }
    val fill = { spec: PhoneSpec -> entry = entry.copy(name = spec.name, length = fmtMm(spec.lengthMm), width = fmtMm(spec.widthMm), thickness = fmtMm(spec.thicknessMm)) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = Space.m)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.projects_cancel)) }
                    StepDots(WIZARD_STEPS, step, Modifier.weight(1f))
                    Spacer(Modifier.padding(Space.xl))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    when (step) {
                        0 -> {
                            LargeTitle(stringResource(R.string.wiz_name_title), subtitle = stringResource(R.string.wiz_name_body))
                            OutlinedTextField(name, { entry = entry.copy(name = it.take(MAX_NAME_LENGTH)) }, label = { Text(stringResource(R.string.phone_case_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            AskMyApp(fill)
                            if (assist != null) PhoneLookup(assist, fill)
                        }
                        1 -> {
                            LargeTitle(stringResource(R.string.wiz_size_title), subtitle = stringResource(R.string.wiz_size_body))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                                OutlinedTextField(l, { entry = entry.copy(length = it.take(7)) }, label = { Text(stringResource(R.string.phone_case_length)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(w, { entry = entry.copy(width = it.take(7)) }, label = { Text(stringResource(R.string.phone_case_width)) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(t, { entry = entry.copy(thickness = it.take(7)) }, label = { Text(stringResource(R.string.phone_case_thickness)) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Text(stringResource(R.string.phone_lookup_check), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                        STEP_CALIPER -> CaliperStep(instruments, selected, { selected = it }, onScan, bluetoothPrompt) { entry = entry.copy(typeOnly = true).goTo(nextStep(step, true)) }
                        STEP_PHOTO -> {
                            LargeTitle(stringResource(R.string.wiz_photo_title), subtitle = stringResource(R.string.wiz_photo_body))
                            if (sl != null && sw != null) SketchOnPhoto(sl, sw, sketchNow) { entry = entry.copy(sketch = it) }
                            else {
                                Text(stringResource(R.string.wiz_photo_needs_size), style = MaterialTheme.typography.bodyMedium)
                                if (entry.sketch != null) Text(stringResource(R.string.wiz_photo_sketch_waits), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        else -> {
                            LargeTitle(stringResource(R.string.wiz_go_title), subtitle = stringResource(R.string.wiz_go_body))
                            Text(name.ifBlank { stringResource(R.string.wiz_unnamed) }, style = MaterialTheme.typography.titleLarge)
                            if (sl != null && sw != null) Text("$l × $w × $t mm (" + stringResource(R.string.wiz_guess) + ")", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Column(Modifier.padding(vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    if (step == STEP_CALIPER) {
                        ConnectError(connectError, selected, pairingAction(instruments, selected))
                        when (pairingAction(instruments, selected)) {
                            PairingAction.NEXT -> PrimaryButton(stringResource(R.string.wiz_next), onClick = { goTo(nextStep(step, connected)) })
                            PairingAction.WAIT -> PrimaryButton(stringResource(R.string.wiz_connecting), onClick = {}, enabled = false)
                            PairingAction.CONNECT -> PrimaryButton(stringResource(R.string.wiz_connect), onClick = { selected?.let { onConnect(InstrumentId(it)) } })
                            PairingAction.NONE -> PrimaryButton(stringResource(R.string.wiz_connect), onClick = {}, enabled = false)
                        }
                    } else if (step == STEP_PHOTO) {
                        PrimaryButton(stringResource(if (photoButton(sketch != null) == PhotoButton.DONE) R.string.wiz_done else R.string.wiz_skip), onClick = { goTo(nextStep(step, connected)) }, enabled = sketchReady)
                    } else if (step < WIZARD_STEPS - 1) {
                        PrimaryButton(stringResource(if (step == STEP_SIZE && l.isBlank() && w.isBlank() && t.isBlank()) R.string.wiz_skip else R.string.wiz_next), onClick = { goTo(nextStep(step, connected)) }, enabled = problem == null)
                    } else {
                        PrimaryButton(stringResource(R.string.wiz_start_measuring), onClick = { request?.let { onCreate(it, sketch, entry.typeOnly && !connected) } }, enabled = request != null && sketchReady)
                    }
                    if (step > 0) SecondaryButton(stringResource(R.string.wiz_back), onClick = { goTo(previousStep(step, connected)) })
                    Spacer(Modifier.height(Space.xs))
                }
            }
        }
    }
}

/**
 * Header of the measuring screen when it continues the phone-case wizard: the same step dots (the measuring step is the one after
 * the wizard's last) and a Back button. Without [fromWizard] (an existing project opened from the Library) only Back is shown.
 */
@Composable
fun MeasureHeader(fromWizard: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.m), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.wiz_back)) }
        if (fromWizard) StepDots(WIZARD_STEPS + 1, WIZARD_STEPS, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        Spacer(Modifier.padding(Space.xl))
    }
}

/** Why connecting [id] was refused. */
data class ConnectRefusal(val id: String, val text: String)

/** Shown next to the button, for the entry it is about. Not a toast: Android cuts those off after two lines. */
@Composable
private fun ConnectError(refusal: ConnectRefusal?, selected: String?, action: PairingAction) {
    if (refusal != null && refusal.id == selected && action != PairingAction.WAIT && action != PairingAction.NEXT) Text(refusal.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

/**
 * Pairing bottom sheet opened from the Home caliper pill. Reuses the wizard's caliper step list and the same connect rules
 * (`pairingAction`); the Connect / Done button is pinned under the list, which scrolls. Closes itself once a caliper is connected and the user taps Done.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CaliperPairingSheet(
    instruments: List<InstrumentView>,
    onScan: () -> Unit,
    onConnect: (InstrumentId) -> Unit,
    bluetoothPrompt: @Composable () -> Unit,
    onDismiss: () -> Unit,
    connectError: ConnectRefusal? = null,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Fully open from the start: half open, a longer list leaves the button below the edge of the screen.
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(horizontal = Space.m).padding(bottom = Space.l), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                CaliperStep(instruments, selected, { selected = it }, onScan, bluetoothPrompt, onTypeInstead = onDismiss)
            }
            ConnectError(connectError, selected, pairingAction(instruments, selected))
            when (pairingAction(instruments, selected)) {
                PairingAction.NEXT -> PrimaryButton(stringResource(R.string.sheet_done), onClick = onDismiss)
                PairingAction.WAIT -> PrimaryButton(stringResource(R.string.wiz_connecting), onClick = {}, enabled = false)
                PairingAction.CONNECT -> PrimaryButton(stringResource(R.string.wiz_connect), onClick = { selected?.let { onConnect(InstrumentId(it)) } })
                PairingAction.NONE -> PrimaryButton(stringResource(R.string.wiz_connect), onClick = {}, enabled = false)
            }
        }
    }
}

/** Step 2: nearby calipers, one row each. The pinned Connect button is in the wizard; "I'll type the numbers" skips on. */
@Composable
private fun CaliperStep(
    instruments: List<InstrumentView>,
    selected: String?,
    onSelect: (String) -> Unit,
    onScan: () -> Unit,
    bluetoothPrompt: @Composable () -> Unit,
    onTypeInstead: () -> Unit,
) {
    // Re-read the offers every 2 s while this step is showing and the app is STARTED (as the Instruments screen does): the
    // first refresh only starts the BLE scan, and a permission granted from the banner takes effect on the next pass.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val latestScan by androidx.compose.runtime.rememberUpdatedState(onScan)
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { latestScan(); kotlinx.coroutines.delay(2_000) }
        }
    }
    val list = nearbyCalipers(instruments)
    LargeTitle(stringResource(R.string.wiz_caliper_title), subtitle = stringResource(R.string.wiz_caliper_body))
    bluetoothPrompt()
    if (list.isEmpty()) Text(stringResource(R.string.wiz_caliper_none), style = MaterialTheme.typography.bodyMedium)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        list.forEach { i ->
            val on = i.id.v == selected
            val state = when {
                usable(i) -> stringResource(R.string.wiz_caliper_connected)
                connecting(i) -> stringResource(R.string.wiz_connecting)
                i.link == LinkView.IDLE -> stringResource(R.string.wiz_caliper_ready)
                else -> i.linkText.ifBlank { stringResource(R.string.wiz_caliper_ready) }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(on, role = Role.RadioButton, onClick = { onSelect(i.id.v) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = on, onClick = null)
                Column(Modifier.padding(start = Space.s)) {
                    Text(i.label, style = MaterialTheme.typography.titleMedium)
                    // State is text, never colour alone.
                    Text(if (i.simulated) state + " · " + stringResource(R.string.wiz_caliper_simulated) else state, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    SecondaryButton(stringResource(R.string.wiz_caliper_rescan), onClick = onScan)
    TextButton(onClick = onTypeInstead) { Text(stringResource(R.string.wiz_caliper_type)) }
}
