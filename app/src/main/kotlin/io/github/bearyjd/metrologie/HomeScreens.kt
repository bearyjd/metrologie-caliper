package io.github.bearyjd.metrologie

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.feature.projects.CaliperPill
import io.github.bearyjd.metrologie.feature.projects.ResumeCard
import io.github.bearyjd.metrologie.feature.projects.WallTimeFormat
import io.github.bearyjd.metrologie.feature.projects.WizardDraft
import io.github.bearyjd.metrologie.feature.projects.resumeCards
import io.github.bearyjd.metrologie.feature.projects.caliperPill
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
internal fun HomeScreen(state: SessionViewState, draft: WizardDraft, photoDraft: io.github.bearyjd.metrologie.feature.projects.PhotoDraft = io.github.bearyjd.metrologie.feature.projects.PhotoDraft.EMPTY, onPhoto: () -> Unit = {}, onStart: () -> Unit, onResumeDraft: () -> Unit, onResumeProject: () -> Unit, onOpenLibrary: () -> Unit, onPairCaliper: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        LargeTitle(stringResource(R.string.home_title), subtitle = stringResource(R.string.home_subtitle))
        CaliperPillView(caliperPill(state.instruments), onClick = onPairCaliper, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.s))
        val resume = resumeCards(draft, state.project, photoDraft)
        if (resume.isNotEmpty()) {
            SectionLabel(stringResource(R.string.home_resume))
            resume.forEach { card ->
                when (card) {
                    is ResumeCard.Draft -> ListCard(
                        stringResource(R.string.home_resume_draft),
                        card.name.ifBlank { stringResource(R.string.home_resume_unnamed) },
                        onClick = onResumeDraft, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs),
                    )
                    is ResumeCard.Photo -> ListCard(
                        stringResource(R.string.home_resume_photo), stringResource(R.string.home_resume_photo_points, card.points),
                        onClick = onPhoto, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs),
                    )
                    is ResumeCard.OpenProject -> ListCard(
                        card.title, stringResource(R.string.home_resume_project),
                        onClick = onResumeProject, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs),
                    )
                }
            }
            Spacer(Modifier.height(Space.s))
        }
        HeroCard(
            title = stringResource(R.string.home_hero_title), body = stringResource(R.string.home_hero_body),
            actionLabel = stringResource(R.string.home_hero_action), onClick = onStart, modifier = Modifier.padding(horizontal = Space.m),
        )
        // A second start beside the phone case (ADR-0018): any object, from a photo. An unfinished one is continued, not replaced.
        ListCard(
            stringResource(R.string.home_photo_title), stringResource(R.string.home_photo_body),
            onClick = onPhoto, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.s),
        )
        if (state.projects.isNotEmpty()) {
            Spacer(Modifier.height(Space.m))
            SectionLabel(stringResource(R.string.home_recent))
            state.projects.take(3).forEach { p ->
                ListCard(p.title, WallTimeFormat.format(p.createdWall), onClick = onOpenLibrary, modifier = Modifier.padding(horizontal = Space.m, vertical = Space.xs))
            }
        }
    }
}

/** Caliper status pill: always text (never colour alone); tapping opens the pairing sheet. */
@Composable
internal fun CaliperPillView(pill: CaliperPill, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val text = when (pill) {
        is CaliperPill.Connected -> stringResource(if (pill.simulated) R.string.pill_connected_simulated else R.string.pill_connected, pill.label)
        CaliperPill.Connecting -> stringResource(R.string.pill_connecting)
        CaliperPill.NotConnected -> stringResource(R.string.pill_none)
    }
    val connected = pill is CaliperPill.Connected
    Surface(
        onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = CircleShape,
        color = if (connected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (connected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(Modifier.padding(horizontal = Space.m, vertical = Space.s), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Settings: the tools that used to be tabs, as plain rows. */
@Composable
internal fun SettingsScreen(onOpen: (Dest) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        LargeTitle(stringResource(R.string.settings_title))
        SectionLabel(stringResource(R.string.settings_tools))
        listOf(Dest.GUIDED, Dest.INSTRUMENTS, Dest.CAMERA, Dest.EXPORT, Dest.COMPARE).forEach { d ->
            SettingsRow(stringResource(d.label), onClick = { onOpen(d) })
            HorizontalDivider()
        }
        SectionLabel(stringResource(R.string.settings_about))
        SettingsRow(stringResource(Dest.LICENCES.label), onClick = { onOpen(Dest.LICENCES) })
        HorizontalDivider()
    }
}
