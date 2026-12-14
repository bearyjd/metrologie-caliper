package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.CompletenessView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.GuidanceState
import io.github.bearyjd.metrologie.session.ItemValueView
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.VerdictView
import io.github.bearyjd.metrologie.ui.design.Tone
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun item(id: String, status: PlanStatus, contacts: List<String> = emptyList(), value: Double? = null, from: String = "m-$id") = GuidanceItem(
    PlanItemId(id), PlanRole.REQUIRED, status, "label $id", "f", "len_L", ContactMode.OUTSIDE, "do it", null, contacts, "why",
    expectedMm = 59.9, predictedSigmaMm = 0.1, detectionLimitMm = null, dependsOn = emptyList(), alternatives = emptyList(),
    measurementIds = emptyList(), value = value?.let { ItemValueView(it, it, 0.0, 0.1, 0.0, 0.5, false, false, true, MeasurementId(from)) }, pinned = false,
)

private fun capture(
    item: String?, text: String, confirmation: Confirmation, status: CaptureStatus = CaptureStatus.CONFIRMED,
    source: ValueSource = ValueSource.INSTRUMENT, measurement: String = "m-$item",
) = CaptureView(
    CaptureId("c-$measurement-$text"), MeasurementId(measurement), 1, status, Attention.NONE, VerdictView.PLAUSIBLE, text, text.toDouble(),
    CaptureMethod.BUTTON_ON_INSTRUMENT, InstrumentId("sim"), item?.let { PlanItemId(it) }, item, emptyList(), null, confirmation, TimingQuality.FINE, true, 0.5, null, null, 0L, source,
)

private val completeness = CompletenessView("determined 0/1", 1, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, emptyList())

private fun guidance(active: GuidanceItem?, queue: List<GuidanceItem> = emptyList(), completed: List<GuidanceItem> = emptyList(), banner: String? = "Uncertainty is a placeholder.") =
    GuidanceState(1, ModelStatus.UNDER_CONSTRAINED, "under", completeness, active, false, queue, completed, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), banner, emptyList())

private fun state(g: GuidanceState?, vararg caps: CaptureView) = SessionViewState.EMPTY.copy(revision = 1, guidance = g, captures = caps.toList())

private val none = Registration.NONE

class OverlayModelTest {
    @Test fun noProjectGivesEmptyOverlay() {
        val o = OverlayModel.of(SessionViewState.EMPTY, none)
        assertFalse(o.projectOpen)
        assertTrue(o.rows.isEmpty())
        assertNull(o.banner)
    }

    @Test fun activeItemIsFirstAndCarriesNoValueAndNoPrior() {
        val o = OverlayModel.of(state(guidance(item("a", PlanStatus.ACTIVE, listOf("A", "B")))), none)
        val r = o.rows.single()
        assertEquals(OverlayRole.ACTIVE, r.role)
        assertEquals(OverlayValue.NONE, r.value)
        assertNull(r.valueText) // the planner's expected value (59.9) is never shown: anchoring policy
        assertEquals(listOf("A", "B"), r.contacts)
    }

    @Test fun confirmedItemShowsExactCaptureTextAsMeasured() {
        val s = state(guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))), capture("a", "59.98", Confirmation.CONFIRMED_BY_USER))
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.MEASURED, r.value)
        assertEquals("59.98", r.valueText)
    }

    @Test fun confirmedItemWithOnlyAProposedCaptureIsNotMeasured() {
        val s = state(guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED))), capture("a", "59.98", Confirmation.PROPOSED))
        assertEquals(OverlayValue.NONE, OverlayModel.of(s, none).rows.single().value)
    }

    @Test fun capturedAndConflictRowsAreNeverMeasured() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CAPTURED), item("b", PlanStatus.CONFLICT, value = 2.0))),
            capture("a", "1.00", Confirmation.PROPOSED, CaptureStatus.AWAITING_CONFIRMATION), capture("b", "2.00", Confirmation.CONFIRMED_BY_USER),
        )
        val rows = OverlayModel.of(s, none).rows
        assertEquals(OverlayValue.UNCONFIRMED, rows[0].value)
        assertEquals(OverlayValue.CONFLICTING, rows[1].value)
    }

    @Test fun pendingItemsCollapseIntoOneSummaryAndWaivedAreDropped() {
        val s = state(guidance(item("a", PlanStatus.ACTIVE), queue = listOf(item("b", PlanStatus.PENDING), item("c", PlanStatus.PENDING)), completed = listOf(item("w", PlanStatus.WAIVED))))
        val rows = OverlayModel.of(s, none).rows
        assertEquals(listOf(OverlayRole.ACTIVE, OverlayRole.PENDING_SUMMARY), rows.map { it.role })
        assertEquals(2, rows.last().pendingCount)
    }

    @Test fun completedRowsAreCappedAndTheRestCollapsed() {
        val done = (1..9).map { item("d$it", PlanStatus.CONFIRMED) }
        val o = OverlayModel.of(state(guidance(null, completed = done)), none)
        assertEquals(OverlayModel.MAX_DONE, o.rows.count { it.role == OverlayRole.DONE })
        assertEquals(3, o.rows.last().pendingCount)
        assertEquals("d9", o.rows[OverlayModel.MAX_DONE - 1].itemId?.v) // newest kept
    }

    @Test fun placeholderBannerAlwaysPassesThrough() {
        assertEquals("Uncertainty is a placeholder.", OverlayModel.of(state(guidance(null)), none).banner)
        assertNull(OverlayModel.of(state(guidance(null, banner = null)), none).banner)
    }

    @Test fun placementNeverClaimsPositionedWithoutRegistration() {
        fun p(s: RegistrationState) = OverlayModel.placement(Registration(s, PoseSource.MARKER_PNP))
        assertEquals(PlacementNote.SCHEMATIC_NOT_REGISTERED, p(RegistrationState.UNREGISTERED))
        assertEquals(PlacementNote.SCHEMATIC_ACQUIRING, p(RegistrationState.ACQUIRING))
        assertEquals(PlacementNote.SCHEMATIC_ACQUIRING, p(RegistrationState.REACQUIRE))
        assertEquals(PlacementNote.SCHEMATIC_ACQUIRING, p(RegistrationState.OBJECT_MOVED))
        assertEquals(PlacementNote.REGISTERED_NOT_YET_PROJECTED, p(RegistrationState.REGISTERED))
    }

    @Test fun confirmedItemShowsDeterminedValueNotTheLastAcceptedCapture() {
        // Retaken: the item's determined value is 59.98; a later accepted capture for the item (59.50) must not replace it.
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))),
            capture("a", "59.98", Confirmation.CONFIRMED_BY_USER), capture("a", "59.50", Confirmation.CONFIRMED_BY_USER, measurement = "m-a-retake"),
        )
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.MEASURED, r.value)
        assertEquals("59.98", r.valueText)
    }

    @Test fun unconfirmedLatestCaptureNeverReplacesTheConfirmedValue() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))),
            capture("a", "59.98", Confirmation.CONFIRMED_BY_USER), capture("a", "58.00", Confirmation.PROPOSED, CaptureStatus.AWAITING_CONFIRMATION),
        )
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.MEASURED, r.value)
        assertEquals("59.98", r.valueText)
    }

    @Test fun capturedItemShowsAwaitingCaptureAsUnconfirmedOnly() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CAPTURED))),
            capture("a", "1.00", Confirmation.PROPOSED, CaptureStatus.AWAITING_CONFIRMATION),
        )
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.UNCONFIRMED, r.value)
        assertEquals("1.00", r.valueText)
    }

    @Test fun capturesForOtherItemsAndUnassignedCapturesAreIgnored() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CAPTURED))),
            capture("zzz", "9.99", Confirmation.PROPOSED, CaptureStatus.AWAITING_CONFIRMATION),
            capture(null, "8.88", Confirmation.PROPOSED, CaptureStatus.NEEDS_ASSIGNMENT),
        )
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.NONE, r.value)
        assertNull(r.valueText)
    }

    @Test fun bridgedPlacementIsNotYetProjectedAndNeverPositioned() {
        assertEquals(PlacementNote.REGISTERED_NOT_YET_PROJECTED, OverlayModel.placement(Registration(RegistrationState.BRIDGED, PoseSource.MARKER_PNP)))
    }

    private fun confirmedRow(source: ValueSource): OverlayRow {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))),
            capture("a", "59.98", Confirmation.CONFIRMED_BY_USER, source = source),
        )
        return OverlayModel.of(s, none).rows.single()
    }

    @Test fun instrumentAndTypedReadingsAreMeasuredWithoutASourceNote() {
        for (source in listOf(ValueSource.INSTRUMENT, ValueSource.MANUAL_ENTRY)) {
            val r = confirmedRow(source)
            assertEquals(OverlayValue.MEASURED, r.value, "$source")
            assertNull(r.note, "$source")
        }
    }

    @Test fun confirmedSimulatedReadingIsNeverMeasured() {
        val r = confirmedRow(ValueSource.SIMULATED)
        assertEquals(OverlayValue.NOT_MEASURED, r.value)
        assertEquals(SourceNote.SIMULATED, r.note)
        assertEquals("59.98", r.valueText)
    }

    @Test fun everyOtherSourceIsNeverMeasured() {
        for (source in ValueSource.entries.filter { !it.canBeMeasured && it != ValueSource.SIMULATED }) {
            val r = confirmedRow(source)
            assertEquals(OverlayValue.NOT_MEASURED, r.value, "$source")
            assertEquals(SourceNote.NOT_INSTRUMENT_OR_TYPED, r.note, "$source")
        }
    }

    @Test fun determinedValueWithNoCaptureBehindItIsNotMeasured() {
        val r = OverlayModel.of(state(guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98)))), none).rows.single()
        assertEquals(OverlayValue.NOT_MEASURED, r.value)
        assertEquals(SourceNote.NOT_INSTRUMENT_OR_TYPED, r.note)
    }

    @Test fun unconfirmedAndConflictingSimulatedReadingsSayTheyAreSimulated() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CAPTURED), item("b", PlanStatus.CONFLICT, value = 2.0))),
            capture("a", "1.00", Confirmation.PROPOSED, CaptureStatus.AWAITING_CONFIRMATION, ValueSource.SIMULATED),
            capture("b", "2.00", Confirmation.CONFIRMED_BY_USER, source = ValueSource.SIMULATED),
        )
        val rows = OverlayModel.of(s, none).rows
        assertEquals(listOf(OverlayValue.UNCONFIRMED, OverlayValue.CONFLICTING), rows.map { it.value })
        assertEquals(listOf(SourceNote.SIMULATED, SourceNote.SIMULATED), rows.map { it.note })
    }

    @Test fun equalReadingsNeverBorrowEachOthersSource() {
        for ((used, other) in listOf(ValueSource.SIMULATED to ValueSource.MANUAL_ENTRY, ValueSource.MANUAL_ENTRY to ValueSource.SIMULATED)) {
            val s = state(
                guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))),
                capture("a", "59.98", Confirmation.CONFIRMED_BY_USER, source = used),
                capture("a", "59.98", Confirmation.CONFIRMED_BY_USER, source = other, measurement = "m-other"),
            )
            val r = OverlayModel.of(s, none).rows.single()
            assertEquals(if (used == ValueSource.SIMULATED) SourceNote.SIMULATED else null, r.note, "$used")
            assertEquals(if (used == ValueSource.SIMULATED) OverlayValue.NOT_MEASURED else OverlayValue.MEASURED, r.value, "$used")
        }
    }

    @Test fun readingAssociatedByTechniqueAloneKeepsItsSource() {
        val s = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CONFIRMED, value = 59.98))),
            capture(null, "59.98", Confirmation.CONFIRMED_BY_USER, measurement = "m-a"),
        )
        val r = OverlayModel.of(s, none).rows.single()
        assertEquals(OverlayValue.MEASURED, r.value)
        assertNull(r.note)
    }

    @Test fun onlyRowsWithoutASourceNoteMayBeGreen() {
        assertEquals(Tone.CONFIRMED, confirmedRow(ValueSource.INSTRUMENT).chipTone)
        for (source in ValueSource.entries.filter { !it.canBeMeasured }) assertEquals(Tone.PENDING, confirmedRow(source).chipTone, "$source")
        val conflict = state(
            guidance(null, completed = listOf(item("a", PlanStatus.CONFLICT, value = 2.0))),
            capture("a", "2.00", Confirmation.CONFIRMED_BY_USER, source = ValueSource.SIMULATED),
        )
        assertEquals(Tone.CONFLICT, OverlayModel.of(conflict, none).rows.single().chipTone)
    }
}
