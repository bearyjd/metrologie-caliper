// TODO(integrator): DELETE THIS FILE together with Screens.kt (see the note there).
@file:Suppress("PackageDirectoryMismatch")

package io.github.bearyjd.metrologie.feature.instruments

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.R
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.UserEvent

@Composable
fun InstrumentsScreen(state: SessionViewState, send: suspend (UserEvent) -> CommandResult, modifier: Modifier = Modifier) {
    Text(stringResource(R.string.stub_instruments), modifier.padding(16.dp))
}
