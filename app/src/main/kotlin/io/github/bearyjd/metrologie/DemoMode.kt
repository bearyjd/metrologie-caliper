package io.github.bearyjd.metrologie

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.SimulatedInstrumentFactory
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Debug-only demo: a simulated caliper plus a known "true" 4-hole plate, so the app is explorable without
 * hardware. Everything it produces is simulated and the session labels the project synthetic (I-14). The
 * ground truth below is a made-up plate for demonstration, not a measurement of anything.
 */
class DemoRig(clock: StampClock, @Suppress("unused") private val scope: CoroutineScope) {
    val instrumentId = InstrumentId("sim-caliper")
    // Frames are told apart by session and number, so two phones or two runs must not use the same session name.
    val caliper = FakeInstrument(instrumentId, clock = clock, config = FakeConfig(session = "demo-${clock.now().wall.toEpochMilliseconds()}", periodMs = 250))
    val factory = SimulatedInstrumentFactory().also { it.add(caliper) }

    private val template = Templates.byId("plate_rect_holes_2x2")!!
    private val truth: Map<String, Double> = buildMap {
        put("L", 60.12); put("W", 40.05); put("T", 4.02); put("d", 5.03); put("ex", 10.10); put("ey", 9.90); put("sx", 40.02); put("sy", 20.05)
        for (i in 0..1) for (j in 0..1) {
            put("x_${i}_$j", 10.10 + i * 40.02); put("y_${i}_$j", 9.90 + j * 20.05); put("d_${i}_$j", 5.03)
        }
    }

    /** Creates the demo project and connects the simulator. */
    suspend fun start(send: suspend (UserEvent) -> CommandResult, projectName: String): CommandResult {
        val r = send(UserEvent.CreateProject(NewProjectRequest(projectName, "plate_rect_holes", mapOf("nx" to 2, "ny" to 2))))
        if (!r.ok) return r
        // No free-running stream: a stable 0.00 would be auto-captured for the first item. Live samples are
        // emitted one at a time by simulateNext().
        return send(UserEvent.ConnectInstrument(instrumentId))
    }

    /** Declares the item's jaw mode (as a user would), sets the jaws to the true value and presses the data button. */
    suspend fun simulateNext(state: SessionViewState, send: suspend (UserEvent) -> CommandResult) {
        val item = state.guidance?.active ?: return
        val tech = template.technique(item.techniqueId) ?: return
        val inst = state.instruments.firstOrNull { it.id == instrumentId }
        if (inst?.declaredJaw != item.jaw) send(UserEvent.DeclareJawMode(instrumentId, item.jaw))
        caliper.setTrueValueMm(tech.expr.eval { truth.getValue(it) })
        caliper.sample()
        caliper.pressButton()
    }
}

/** Thin bar shown only in debuggable builds. */
@Composable
fun DemoBar(demo: DemoRig, state: SessionViewState, send: suspend (UserEvent) -> CommandResult, onStarted: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val name = stringResource(R.string.demo_project_name)
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.demo_title) + " · " + stringResource(R.string.demo_note), style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ scope.launch { if (demo.start(send, name).ok) onStarted() } }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.demo_start)) }
                OutlinedButton(
                    { scope.launch { demo.simulateNext(state, send) } }, Modifier.heightIn(min = 48.dp),
                    enabled = state.guidance?.active != null && state.instruments.any { it.id == demo.instrumentId && it.connected },
                ) { Text(stringResource(R.string.demo_read)) }
            }
        }
    }
}
