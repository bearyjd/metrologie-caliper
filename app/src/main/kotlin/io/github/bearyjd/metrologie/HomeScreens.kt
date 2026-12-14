package io.github.bearyjd.metrologie

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.HeroCard
import io.github.bearyjd.metrologie.ui.design.LargeTitle
import io.github.bearyjd.metrologie.ui.design.ListCard
import io.github.bearyjd.metrologie.ui.design.SectionLabel
import io.github.bearyjd.metrologie.ui.design.SettingsRow
import io.github.bearyjd.metrologie.ui.design.Space

/** Home: one obvious thing to do, then the most recent projects. */
@Composable
internal fun HomeScreen(state: SessionViewState, onStart: () -> Unit, onOpenLibrary: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        LargeTitle(stringResource(R.string.home_title), subtitle = stringResource(R.string.home_subtitle))
        HeroCard(
            title = stringResource(R.string.home_hero_title), body = stringResource(R.string.home_hero_body),
            actionLabel = stringResource(R.string.home_hero_action), onClick = onStart, modifier = Modifier.padding(horizontal = Space.m),
        )
        if (state.projects.isNotEmpty()) {
            Spacer(Modifier.height(Space.m))
            SectionLabel(stringResource(R.string.home_recent))
            state.projects.take(3).forEach { p ->
                ListCard(p.title, p.createdWall, onClick = onOpenLibrary, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs))
            }
        }
    }
}

/** Settings: the tools that used to be tabs, as plain rows. */
@Composable
internal fun SettingsScreen(onOpen: (Dest) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        LargeTitle(stringResource(R.string.settings_title))
        SectionLabel(stringResource(R.string.settings_tools))
        listOf(Dest.GUIDED, Dest.INSTRUMENTS, Dest.CAMERA, Dest.EXPORT).forEach { d ->
            SettingsRow(stringResource(d.label), onClick = { onOpen(d) })
            HorizontalDivider()
        }
    }
}
