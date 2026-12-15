package io.github.bearyjd.metrologie.feature.instruments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A keyboard or connected instrument that a trace can be recorded from. */
public data class TraceSource(val key: String, val name: String)

/** What the trace recorder shows. [preview] and [leftOut] describe exactly what Share would send; empty while recording. */
public data class TraceUi(
    val sources: List<TraceSource>,
    val selected: String?,
    val recording: Boolean,
    val frameCount: Int,
    /** The size cap ended the recording. */
    val full: Boolean,
    val preview: List<String>,
    /** Frames withheld because they held a device identifier. */
    val leftOut: Int,
    val onSelect: (String) -> Unit,
    val onRecord: () -> Unit,
    val onStop: () -> Unit,
    val onShare: () -> Unit,
    /** Presses of the keyboard that is the instrument that were not taken as readings while another keyboard was recorded. */
    val suppressedKeys: Int = 0,
)

/** Shown above the scrolling list so that a running recording is always visible; keeps the screen on meanwhile. */
@Composable
internal fun RecordingBanner(trace: TraceUi) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.trace_recording, trace.frameCount),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall,
            )
            Button(onClick = trace.onStop) { Text(stringResource(R.string.trace_stop)) }
        }
    }
}

@Composable
internal fun TraceCard(trace: TraceUi) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.trace_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.trace_body), style = MaterialTheme.typography.bodySmall)
            if (trace.sources.isEmpty()) Text(stringResource(R.string.trace_no_source), style = MaterialTheme.typography.bodySmall)
            Column(Modifier.selectableGroup()) {
                trace.sources.forEach { source ->
                    val selected = source.key == trace.selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected, enabled = !trace.recording, role = Role.RadioButton) { trace.onSelect(source.key) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null, enabled = !trace.recording)
                        Text(source.name, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (trace.recording) {
                    Button(onClick = trace.onStop) { Text(stringResource(R.string.trace_stop)) }
                } else {
                    Button(onClick = trace.onRecord, enabled = canRecord(trace)) { Text(stringResource(R.string.trace_record)) }
                }
                OutlinedButton(onClick = trace.onShare, enabled = canShare(trace)) { Text(stringResource(R.string.trace_share)) }
            }
            if (trace.full) Text(stringResource(R.string.trace_full), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (trace.suppressedKeys > 0) Text(stringResource(R.string.trace_suppressed, trace.suppressedKeys), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (trace.leftOut > 0) Text(stringResource(R.string.trace_left_out, trace.leftOut), style = MaterialTheme.typography.bodySmall)
            if (trace.preview.isNotEmpty()) TracePreviewText(trace.preview)
        }
    }
}

@Composable
private fun TracePreviewText(lines: List<String>) {
    Text(stringResource(R.string.trace_preview_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.trace_preview_note), style = MaterialTheme.typography.bodySmall)
    SelectionContainer {
        Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp)) }
        }
    }
}
