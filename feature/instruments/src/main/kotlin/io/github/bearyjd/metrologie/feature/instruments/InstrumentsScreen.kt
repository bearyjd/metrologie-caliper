package io.github.bearyjd.metrologie.feature.instruments

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.Flow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ConfirmationPolicy
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.LiveReading
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.SettingsView
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.launch

/** Instrument list, live readings, jaw declaration, confirmation policy and setup help. Renders [state] only. */
@Composable
public fun InstrumentsScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    modifier: Modifier = Modifier,
    /** Diagnostic text lines (key events, adverts, GATT, notify bytes) supplied by the app; null hides the section. */
    rawLog: Flow<List<String>>? = null,
    /** Clears the log, if the app supports it; null hides the button. */
    onClearRawLog: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var showSimulated by remember { mutableStateOf(true) }
    fun run(e: UserEvent) {
        scope.launch {
            val r = send(e)
            message = if (r is CommandResult.Rejected) r.reasons.filter { it.isNotBlank() }.joinToString("; ").ifEmpty { null } else null
        }
    }
    // Held by the screen, not by the card: a caliper that stops advertising must not take a half-typed table with it.
    var checking by rememberSaveable { mutableStateOf<String?>(null) }
    var draftFor by rememberSaveable { mutableStateOf<String?>(null) }
    var checkingProject by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(stateSaver = CheckDraftSaver) { mutableStateOf(CheckDraft.EMPTY) }
    checking?.let { id ->
        // The table belongs to the project it was opened in; without that project there is nothing to record it into.
        if (state.project?.id == checkingProject) {
            GaugeCheckScreen(
                label = state.instruments.firstOrNull { it.id.v == id }?.label ?: id, draft = draft, onDraft = { draft = it },
                onRecord = { send(UserEvent.RecordInstrumentCheck(InstrumentId(id), draft.toRequest())) },
                onClose = { done -> checking = null; if (done) draft = CheckDraft.EMPTY }, modifier = modifier,
            )
            return
        }
    }
    val list = visibleInstruments(state.instruments, showSimulated)
    val refreshDesc = stringResource(R.string.instruments_refresh_description)

    LazyColumn(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.instruments_title), style = MaterialTheme.typography.headlineSmall) }
        item {
            OutlinedButton(onClick = { run(UserEvent.RefreshInstruments) }, modifier = Modifier.semantics { contentDescription = refreshDesc }) {
                Text(stringResource(R.string.instruments_refresh))
            }
        }
        if (state.project == null) item { Text(stringResource(R.string.instruments_open_project_note), style = MaterialTheme.typography.bodySmall) }
        message?.let { m -> item { Text(m, color = MaterialTheme.colorScheme.error) } }
        if (list.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.instruments_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.instruments_empty_body), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        items(list, key = { it.id.v }) { i ->
            InstrumentCard(
                i,
                onConnect = { run(UserEvent.ConnectInstrument(i.id)) },
                onDisconnect = { run(UserEvent.DisconnectInstrument(i.id)) },
                onJaw = { run(UserEvent.DeclareJawMode(i.id, it)) },
                // A half-typed table is kept for the same caliper and project only.
                onCheck = {
                    if (draftFor != i.id.v || checkingProject != state.project?.id) draft = CheckDraft.EMPTY
                    draftFor = i.id.v; checkingProject = state.project?.id; checking = i.id.v
                },
            )
        }
        item { PolicyCard(state.settings, onSelect = { run(UserEvent.SetConfirmationPolicy(it)) }) }
        item { HidHelpCard(showUnverifiedNote = true) }
        item { InfoCard(R.string.instruments_manual_title, R.string.instruments_manual_body) }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.instruments_sim_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.instruments_sim_body), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(checked = showSimulated, onCheckedChange = { showSimulated = it })
                        Text(stringResource(R.string.instruments_sim_show))
                    }
                }
            }
        }
        item { InfoCard(R.string.instruments_inspector_title, R.string.instruments_inspector_body) }
        // Keyed: devices above come and go while scanning, and an index key would drop the card's open state.
        if (rawLog != null) item(key = "raw-input-log") { RawLogCard(rawLog, onClearRawLog) }
    }
}

/** Collapsible, copyable diagnostic log. Collects only while expanded. */
@Composable
private fun RawLogCard(log: Flow<List<String>>, onClear: (() -> Unit)?) {
    // Saveable: a lazy item forgets plain remember state once it scrolls off screen (it did so in landscape on the Pixel).
    var open by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val copiedMsg = stringResource(R.string.rawlog_copied)
    var copied by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.rawlog_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.rawlog_body), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { open = !open }) {
                Text(stringResource(if (open) R.string.rawlog_hide else R.string.rawlog_show))
            }
            if (open) {
                val lines by log.collectAsState(initial = emptyList())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { clipboard.setText(AnnotatedString(lines.joinToString("\n"))); copied = true }) {
                        Text(stringResource(R.string.rawlog_copy))
                    }
                    if (onClear != null) OutlinedButton(onClick = onClear) { Text(stringResource(R.string.rawlog_clear)) }
                    if (copied) Text(copiedMsg, Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                }
                SelectionContainer {
                    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        if (lines.isEmpty()) Text(stringResource(R.string.rawlog_empty), style = MaterialTheme.typography.bodySmall)
                        lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoCard(@StringRes title: Int, @StringRes body: Int) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(body), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@StringRes
internal fun linkRes(l: LinkView): Int = when (l) {
    LinkView.IDLE -> R.string.instruments_link_idle
    LinkView.CONNECTING -> R.string.instruments_link_connecting
    LinkView.BONDING -> R.string.instruments_link_bonding
    LinkView.SETTING_UP -> R.string.instruments_link_setting_up
    LinkView.READY -> R.string.instruments_link_ready
    LinkView.RECONNECTING -> R.string.instruments_link_reconnecting
    LinkView.LOST -> R.string.instruments_link_lost
    LinkView.CLOSED -> R.string.instruments_link_closed
}

@StringRes
internal fun transportRes(t: TransportKind): Int = when (t) {
    TransportKind.BLE_GATT -> R.string.instruments_transport_ble_gatt
    TransportKind.BLE_HID_KEYS -> R.string.instruments_transport_hid
    TransportKind.BT_CLASSIC_RFCOMM -> R.string.instruments_transport_classic
    TransportKind.USB_SERIAL -> R.string.instruments_transport_usb
    TransportKind.REPLAY -> R.string.instruments_transport_replay
    TransportKind.SIMULATED -> R.string.instruments_transport_simulated
}

@StringRes
internal fun jawRes(m: ContactMode): Int = when (m) {
    ContactMode.OUTSIDE -> R.string.instruments_jaw_outside
    ContactMode.INSIDE -> R.string.instruments_jaw_inside
    ContactMode.DEPTH -> R.string.instruments_jaw_depth
    ContactMode.STEP -> R.string.instruments_jaw_step
    else -> R.string.instruments_jaw_outside
}

@Composable
private fun InstrumentCard(i: InstrumentView, onConnect: () -> Unit, onDisconnect: () -> Unit, onJaw: (ContactMode) -> Unit, onCheck: () -> Unit) {
    val link = stringResource(linkRes(i.link))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(i.label, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(transportRes(i.transport)), style = MaterialTheme.typography.bodySmall)
            if (i.simulated) Text(stringResource(R.string.instruments_simulated_badge), style = MaterialTheme.typography.labelMedium)
            // Link state is always text, never colour alone.
            Text(stringResource(R.string.instruments_link_line, link), style = MaterialTheme.typography.bodyMedium)
            if (i.linkText.isNotBlank() && i.linkText != link) Text(i.linkText, style = MaterialTheme.typography.bodySmall)
            val pct = batteryPercent(i)
            Text(
                when {
                    pct == null -> stringResource(R.string.instruments_battery_unknown)
                    isLowBattery(i) -> stringResource(R.string.instruments_battery_low, pct)
                    else -> stringResource(R.string.instruments_battery, pct)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            LiveArea(i)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canConnect(i)) {
                    val d = stringResource(R.string.instruments_connect_description, i.label)
                    Button(onClick = onConnect, modifier = Modifier.semantics { contentDescription = d }) { Text(stringResource(R.string.instruments_connect)) }
                }
                if (canDisconnect(i)) {
                    val d = stringResource(R.string.instruments_disconnect_description, i.label)
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.semantics { contentDescription = d }) { Text(stringResource(R.string.instruments_disconnect)) }
                }
            }
            if (i.connected) JawPicker(i, onJaw)
            if (canOfferCheck(i)) CheckSection(i, onCheck)
            else if (isHid(i)) Text(stringResource(R.string.check_no_identity), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun LiveArea(i: InstrumentView) {
    when (liveKind(i)) {
        LiveKind.OFFLINE -> Unit
        LiveKind.BUTTON_ONLY -> Text(stringResource(R.string.instruments_live_button_only), style = MaterialTheme.typography.bodySmall)
        LiveKind.WAITING -> Text(stringResource(R.string.instruments_live_waiting), style = MaterialTheme.typography.bodySmall)
        LiveKind.STREAMING -> {
            val live = i.live ?: return
            val desc = stringResource(R.string.instruments_live_description, live.text, live.unit)
            Card(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }) {
                Column(Modifier.padding(12.dp)) {
                    Text(stringResource(R.string.instruments_live_label), style = MaterialTheme.typography.labelMedium)
                    Text("${live.text} ${live.unit}", style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.instruments_live_note), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun JawPicker(i: InstrumentView, onJaw: (ContactMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.instruments_jaw_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.instruments_jaw_body), style = MaterialTheme.typography.bodySmall)
        if (needsDeclaration(i)) Text(stringResource(R.string.instruments_jaw_required), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            declarableJaws.forEach { m ->
                val label = stringResource(jawRes(m))
                val selected = i.declaredJaw == m
                val d = stringResource(if (selected) R.string.instruments_jaw_selected else R.string.instruments_jaw_not_selected, label)
                FilterChip(
                    selected = selected,
                    onClick = { if (!selected) onJaw(m) },
                    label = { Text(label) },
                    modifier = Modifier.semantics { contentDescription = d },
                )
            }
        }
    }
}

@Composable
private fun PolicyCard(settings: SettingsView, onSelect: (ConfirmationPolicy) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.instruments_policy_title), style = MaterialTheme.typography.titleSmall)
            ConfirmationPolicy.entries.forEach { p ->
                val title = stringResource(if (p == ConfirmationPolicy.STRICT) R.string.instruments_policy_strict else R.string.instruments_policy_timed)
                val body = stringResource(if (p == ConfirmationPolicy.STRICT) R.string.instruments_policy_strict_body else R.string.instruments_policy_timed_body)
                val selected = settings.confirmation == p
                val d = stringResource(if (selected) R.string.instruments_policy_selected else R.string.instruments_policy_not_selected, title)
                Row(
                    Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onSelect(p) }).semantics { contentDescription = d },
                    verticalAlignment = Alignment.Top,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        Text(body, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun HidHelpCard(showUnverifiedNote: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.instruments_hid_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.instruments_hid_body), style = MaterialTheme.typography.bodySmall)
            listOf(
                R.string.instruments_hid_step_pair, R.string.instruments_hid_step_press,
                R.string.instruments_hid_step_foreground, R.string.instruments_hid_step_confirm,
            ).forEachIndexed { n, r -> Text("${n + 1}. " + stringResource(r), style = MaterialTheme.typography.bodySmall) }
            if (showUnverifiedNote) Text(stringResource(R.string.instruments_hid_unverified), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ------------------------------------------------------------------ previews

private fun previewInstrument(
    id: String, label: String, transport: TransportKind, link: LinkView, connected: Boolean,
    live: LiveReading? = null, jaw: ContactMode? = null, sim: Boolean = false, battery: Int? = 80,
    caps: Set<InstrumentCapability> = setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.LIVE_STREAM),
) = InstrumentView(InstrumentId(id), label, "preview", transport, connected, link, link.name.lowercase(), battery, caps, live, jaw, sim)

private val previewState = SessionViewState.EMPTY.copy(
    instruments = listOf(
        previewInstrument("a", "Sylvac S_Cal", TransportKind.BLE_GATT, LinkView.READY, true, LiveReading("12.34", "mm", 0, "stream"), ContactMode.OUTSIDE, battery = 15),
        previewInstrument("b", "Keyboard caliper", TransportKind.BLE_HID_KEYS, LinkView.READY, true, caps = setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.BUTTON_CAPTURE)),
        previewInstrument("c", "Simulated caliper", TransportKind.SIMULATED, LinkView.IDLE, false, sim = true),
    ),
)

@Preview(showBackground = true, name = "Instruments list")
@Composable
private fun PreviewInstruments() {
    MaterialTheme { InstrumentsScreen(previewState, { CommandResult.Done() }) }
}

@Preview(showBackground = true, name = "Instruments empty")
@Composable
private fun PreviewInstrumentsEmpty() {
    MaterialTheme { InstrumentsScreen(SessionViewState.EMPTY, { CommandResult.Done() }) }
}
