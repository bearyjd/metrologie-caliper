package io.github.bearyjd.metrologie

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.bearyjd.metrologie.feature.export.ExportScreen
import io.github.bearyjd.metrologie.feature.guided.GuidedScreen
import io.github.bearyjd.metrologie.feature.instruments.InstrumentsScreen
import io.github.bearyjd.metrologie.feature.projects.ProjectsScreen
import io.github.bearyjd.metrologie.ui.design.Glyph
import io.github.bearyjd.metrologie.ui.design.GlyphIcon
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme

/** Top-level destinations. Simple saved state is enough: four screens, no deep links yet. */
private enum class Dest(val label: Int, val glyph: Glyph) {
    PROJECTS(R.string.nav_projects, Glyph.EMPTY_CIRCLE),
    GUIDED(R.string.nav_guided, Glyph.PLAY),
    INSTRUMENTS(R.string.nav_instruments, Glyph.FX),
    EXPORT(R.string.nav_export, Glyph.SHIELD_CHECK),
}

/** Width at which navigation moves from a bottom bar to a rail (unfolded foldable, tablet). */
private val RailWidth = 600.dp

@Composable
fun AppRoot(highContrast: Boolean, vm: SessionViewModel = viewModel()) {
    MetrologieTheme(highContrast = highContrast, dynamicColor = false) {
        val state by vm.state.collectAsStateWithLifecycle()
        var dest by rememberSaveable { mutableStateOf(Dest.PROJECTS) }
        BackHandler(enabled = dest != Dest.PROJECTS) { dest = Dest.PROJECTS }
        val send: suspend (io.github.bearyjd.metrologie.session.UserEvent) -> io.github.bearyjd.metrologie.session.CommandResult = vm::send

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val rail = maxWidth >= RailWidth
            Scaffold(
                bottomBar = {
                    if (!rail) NavigationBar {
                        Dest.entries.forEach { d ->
                            NavigationBarItem(
                                selected = dest == d, onClick = { dest = d },
                                icon = { GlyphIcon(d.glyph, androidx.compose.material3.LocalContentColor.current) },
                                label = { Text(stringResource(d.label)) },
                            )
                        }
                    }
                },
            ) { inner ->
                Row(Modifier.fillMaxSize().padding(inner)) {
                    if (rail) NavigationRail {
                        Dest.entries.forEach { d ->
                            NavigationRailItem(
                                selected = dest == d, onClick = { dest = d },
                                icon = { GlyphIcon(d.glyph, androidx.compose.material3.LocalContentColor.current) },
                                label = { Text(stringResource(d.label)) },
                            )
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxSize()) {
                        BluetoothPermissionBanner()
                        vm.demo?.let { DemoBar(it, state, send, onStarted = { dest = Dest.GUIDED }) }
                        val body = Modifier.weight(1f).fillMaxSize()
                        when (dest) {
                            Dest.PROJECTS -> ProjectsScreen(state, send, onOpenGuided = { dest = Dest.GUIDED }, modifier = body)
                            Dest.GUIDED -> GuidedScreen(state, send, modifier = body)
                            Dest.INSTRUMENTS -> InstrumentsScreen(state, send, modifier = body)
                            Dest.EXPORT -> ExportScreen(state, send, modifier = body)
                        }
                    }
                }
            }
        }
    }
}
