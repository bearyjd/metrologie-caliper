// TODO(integrator): DELETE THIS FILE once :feature:projects, :feature:instruments and :feature:export are merged.
//
// Local stand-ins for the three screens another agent is building in parallel. They live in the *same packages and
// with the same signatures* as the agreed contract, so AppRoot.kt needs no change when the real ones arrive; the
// only action is deleting this file (otherwise the compiler reports a redeclaration), plus the three `stub_*`
// strings in app/src/main/res/values/strings.xml.
@file:Suppress("PackageDirectoryMismatch")

package io.github.bearyjd.metrologie.feature.projects

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
fun ProjectsScreen(
    state: SessionViewState,
    send: suspend (UserEvent) -> CommandResult,
    onOpenGuided: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(16.dp)) {
        Text(stringResource(R.string.stub_projects))
        Button(onClick = onOpenGuided) { Text(stringResource(R.string.stub_open_guided)) }
    }
}
