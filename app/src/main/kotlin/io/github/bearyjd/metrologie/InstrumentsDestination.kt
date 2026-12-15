package io.github.bearyjd.metrologie

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.android.BleOffers
import io.github.bearyjd.metrologie.drivers.android.HidKeyboards
import io.github.bearyjd.metrologie.drivers.android.KeyboardDevice
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.decoders.TracePreview
import io.github.bearyjd.metrologie.feature.instruments.InstrumentsScreen
import io.github.bearyjd.metrologie.feature.instruments.TraceSource
import io.github.bearyjd.metrologie.feature.instruments.TraceUi
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.delay

/** The Instruments screen with its live device list and the trace recorder. */
@Composable
internal fun InstrumentsDestination(vm: SessionViewModel, state: SessionViewState, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var keyboards by remember { mutableStateOf(emptyList<KeyboardDevice>()) }

    // Re-read offers and keyboards every 2 s while visible (the offers also start the BLE scan once the Nearby devices
    // permission is held). Only while STARTED: the loop and the scan it drives pause when the app is stopped.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                keyboards = HidKeyboards.connected()
                vm.send(UserEvent.RefreshInstruments)
                delay(2_000)
            }
        }
    }
    DisposableEffect(vm) { onDispose { vm.clearTraceChoice() } }

    val recorded by vm.trace.state.collectAsStateWithLifecycle()
    val selected by vm.traceSource.collectAsStateWithLifecycle()
    val suppressed by vm.suppressedKeys.collectAsStateWithLifecycle()
    val export = remember(recorded) { if (recorded.recording) null else vm.trace.export() }
    val preview = remember(export) { export?.let { TracePreview.lines(it.frames) }.orEmpty() }
    val chooser = stringResource(R.string.share_chooser_file)
    // Inspector connections are not offered: a trace would hold nothing of an unrecognised device.
    val instruments = state.instruments.filter { it.transport == TransportKind.BLE_GATT && it.connected && it.driverId != BleOffers.INSPECTOR_DRIVER }
    val sources = keyboards.map { TraceSource(it.source.v, it.name) } + instruments.map { TraceSource(it.id.v, it.label) }

    InstrumentsScreen(
        state, vm::send, modifier, rawLog = vm.rawLog.lines, onClearRawLog = vm.rawLog::clear,
        trace = TraceUi(
            sources, selected, recorded.recording, recorded.frameCount, recorded.full, preview, export?.leftOut ?: 0,
            onSelect = vm::selectTraceSource, onRecord = vm::startTrace, onStop = vm.trace::stop,
            onShare = {
                export?.let {
                    val file = ShareFiles.writeTrace(vm.cacheDir, RawFrameJsonl.encodeAll(it.frames), System.currentTimeMillis())
                    context.startActivity(ShareFiles.sendIntent(context, file, ShareFiles.mimeFor(file.name), chooser))
                }
            },
            suppressedKeys = suppressed,
        ),
    )
}
