package io.github.bearyjd.metrologie.feature.guided

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.CompletenessView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.session.InstrumentView
import io.github.bearyjd.metrologie.session.LinkView
import io.github.bearyjd.metrologie.session.LiveReading
import io.github.bearyjd.metrologie.session.ModeGroupView
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.VerdictView
import io.github.bearyjd.metrologie.ui.design.MetrologieTheme

private fun item(id: String, tech: String, label: String, status: PlanStatus, jaw: ContactMode = ContactMode.OUTSIDE) = GuidanceItem(
    PlanItemId(id), PlanRole.REQUIRED, status, label, "stock", tech, jaw,
    "Put the fixed jaw on datum edge B and the other jaw tip inside hole 1 on the wall nearest B.", null, listOf("datum edge B", "hole 1 wall"),
    "Needed to place hole 1 along x.", null, null, null, emptyList(), emptyList(), emptyList(), null, false,
)

/** Sample state for previews only (not real session output). */
internal fun previewState(): SessionViewState {
    val completeness = CompletenessView("determined 3/8 · verified 0/2", 8, 3, 5, 0, 2, 0, 0, 0, 1, 0, 2, 0, 0, emptyList())
    val g = GuidanceState(
        7, ModelStatus.UNDER_CONSTRAINED, "UNDER: 3 of 8 determined", completeness,
        active = item("pi-1", "edge_near_x_0", "datum edge B to hole 1", PlanStatus.ACTIVE, ContactMode.OUTSIDE),
        settling = false,
        queue = listOf(item("pi-2", "dia_0_0", "hole 1 diameter", PlanStatus.PENDING, ContactMode.INSIDE), item("pi-3", "len_W", "width", PlanStatus.PENDING)),
        completed = listOf(item("pi-0", "len_L", "length", PlanStatus.CONFIRMED)),
        modeStrip = listOf(ModeGroupView(ContactMode.OUTSIDE, 2), ModeGroupView(ContactMode.INSIDE, 1)),
        conflicts = emptyList(), assumptions = emptyList(), parameters = emptyList(), outputs = emptyList(),
        banner = "Uncertainties are placeholders until the caliper is characterised. No accuracy is claimed.",
        verifiedBlockers = listOf("No redundant checks yet"),
    )
    val sim = InstrumentView(
        InstrumentId("sim"), "Simulated caliper", "sim", TransportKind.SIMULATED, true, LinkView.READY, "Ready", 87,
        setOf(InstrumentCapability.LIVE_STREAM), LiveReading("8.02", "mm", 0L, "LIVE"), ContactMode.INSIDE, true,
    )
    val cap = CaptureView(
        CaptureId("c1"), MeasurementId("m1"), 1, CaptureStatus.AWAITING_CONFIRMATION, Attention.MODE_MISMATCH, VerdictView.PLAUSIBLE, "8.02", 8.02,
        CaptureMethod.BUTTON_ON_INSTRUMENT, InstrumentId("sim"), PlanItemId("pi-1"), "datum edge B to hole 1", emptyList(), null,
        Confirmation.PROPOSED, TimingQuality.FINE, true, 0.5, null, null, 0L, ValueSource.SIMULATED,
    )
    return SessionViewState.EMPTY.copy(
        revision = 7, project = ProjectListItem("p1", "Demo plate", "plate_rect_holes_2x2", "", true), instruments = listOf(sim),
        guidance = g, captures = listOf(cap), undo = "confirm length",
    )
}

@Preview(name = "Guided, phone", showBackground = true, widthDp = 400, heightDp = 1400)
@Composable
private fun GuidedPhonePreview() = MetrologieTheme { GuidedScreen(previewState(), { CommandResult.Done() }, feedback = NoFeedback) }

@Preview(name = "Guided, unfolded two-pane, dark", showBackground = true, widthDp = 900, heightDp = 700, backgroundColor = 0xFF121316)
@Composable
private fun GuidedUnfoldedPreview() = MetrologieTheme(darkTheme = true) { GuidedScreen(previewState(), { CommandResult.Done() }, feedback = NoFeedback) }
