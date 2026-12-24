package io.github.bearyjd.metrologie.feature.guided

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.ProjectListItem
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.VerdictView
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The words and numbers of the table of readings; the screen itself has no automated test. */
class ReviewTableTest {
    private fun capture(id: String, status: CaptureStatus, source: ValueSource, item: String? = "height", placeholder: Boolean = true, basis: UncertaintyBasis = UncertaintyBasis.PLACEHOLDER, sigma: Double = 0.025) = CaptureView(
        CaptureId(id), MeasurementId("m-$id"), 1, status, Attention.NONE, VerdictView.PLAUSIBLE, "8.020", 8.02, CaptureMethod.HID_WEDGE, InstrumentId("hid-7"), item?.let(::PlanItemId), item,
        emptyList(), null, Confirmation.PROPOSED, TimingQuality.FINE, placeholder, sigma, null, null, 0L, source, basis = basis,
    )

    private fun table(vararg c: CaptureView) = ReviewTable.of(SessionViewState.EMPTY.copy(captures = c.toList(), project = ProjectListItem("p", "t", "block", "", false)))

    @Test fun onlyAConfirmedReadingOfACaliperOrTypedIsCalledMeasured() {
        for (status in CaptureStatus.entries) for (source in ValueSource.entries) {
            val r = table(capture("a", status, source)).readings.single()
            val measured = status == CaptureStatus.CONFIRMED && (source == ValueSource.INSTRUMENT || source == ValueSource.MANUAL_ENTRY)
            assertEquals(if (measured) ValueClass.MEASURED else null, r.valueClass, "$status $source")
        }
    }

    @Test fun everyReadingIsListedWithItsUncertaintyAndWhereItCameFrom() {
        val t = table(
            capture("a", CaptureStatus.CONFIRMED, ValueSource.INSTRUMENT),
            capture("b", CaptureStatus.CONFIRMED, ValueSource.MANUAL_ENTRY, placeholder = false, basis = UncertaintyBasis.GAUGE_BLOCK_CHECK, sigma = 0.0104),
            capture("c", CaptureStatus.AWAITING_CONFIRMATION, ValueSource.SIMULATED),
            capture("d", CaptureStatus.NEEDS_ASSIGNMENT, ValueSource.INSTRUMENT, item = null),
        )
        assertEquals(listOf("a", "b", "c", "d"), t.readings.map { it.capture.id.v })
        assertEquals(2, t.confirmed); assertEquals(2, t.open)
        val (a, b, c, d) = t.readings
        assertEquals("Thickness", a.label); assertEquals("±0.050 mm (k = 2)", a.uncertaintyText); assertEquals(R.string.review_basis_placeholder, a.basis); assertEquals(R.string.review_source_caliper, a.source)
        assertEquals("±0.021 mm (k = 2)", b.uncertaintyText); assertEquals(R.string.review_basis_check, b.basis); assertEquals(R.string.review_source_typed, b.source)
        assertEquals(R.string.review_source_simulated, c.source); assertEquals(R.string.review_status_unconfirmed, c.status)
        assertNull(d.label); assertEquals(R.string.review_status_unassigned, d.status)
        assertNull(a.instrument, "a caliper that is not listed now has no name to show")
    }

    @Test fun aPlaceholderPartIsNeverHiddenByABetterBasis() =
        assertEquals(R.string.review_basis_placeholder, table(capture("a", CaptureStatus.CONFIRMED, ValueSource.INSTRUMENT, placeholder = true, basis = UncertaintyBasis.GAUGE_BLOCK_CHECK)).readings.single().basis)

    @Test fun withoutAProjectThereIsNothingToShow() {
        val t = ReviewTable.of(SessionViewState.EMPTY)
        assertEquals(0, t.readings.size + t.sizes.size)
    }
}
