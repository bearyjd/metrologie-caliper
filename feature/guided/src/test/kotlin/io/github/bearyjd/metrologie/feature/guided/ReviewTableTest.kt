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
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.OutlineReadings
import io.github.bearyjd.metrologie.session.OutlineView
import io.github.bearyjd.metrologie.session.PhotoOutline
import io.github.bearyjd.metrologie.session.ProjectSession
import io.github.bearyjd.metrologie.session.SessionConfig
import io.github.bearyjd.metrologie.session.OutlinePoint
import io.github.bearyjd.metrologie.session.TappedOutline
import io.github.bearyjd.metrologie.session.UserEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.assertTrue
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

    // ---- a real session, readings typed

    private fun session(template: String, params: Map<String, Int> = emptyMap(), body: suspend (ProjectSession, next: suspend (Double) -> Unit) -> Unit) = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val clock = ManualStampClock()
        val fs = FakeFileSystem()
        val s = ProjectSession.create(SessionConfig(fs, "/projects".toPath().also { fs.createDirectories(it) }, ToolInfo("t", "0", "foss", "Test"), clock, scope, emptyList(), null))
        try {
            assertTrue(s.send(UserEvent.CreateProject(NewProjectRequest("x", template, params))).ok)
            body(s) { mm ->
                clock.advanceMs(1500); testScheduler.advanceTimeBy(1500); testScheduler.runCurrent()
                val r = s.send(UserEvent.EnterManualReading("%.2f".format(java.util.Locale.ROOT, mm))); testScheduler.runCurrent()
                assertTrue(r.ok, "$r")
                s.state.value.captures.filter { it.status != CaptureStatus.CONFIRMED }.forEach { assertTrue(s.send(UserEvent.ConfirmCapture(it.id)).ok); testScheduler.runCurrent() }
            }
        } finally { scope.cancel() }
    }

    private suspend fun fill(s: ProjectSession, next: suspend (Double) -> Unit) { repeat(60) { next(s.state.value.guidance!!.active?.expectedMm ?: return) } }

    @Test fun aFullyMeasuredPlateListsEverySizeOnceAndByName() = session("plate_rect_holes", mapOf("nx" to 2, "ny" to 2)) { s, next ->
        assertEquals(emptyList(), ReviewTable.of(s.state.value).sizes, "starting values are not sizes")
        assertTrue(ReviewTable.of(s.state.value).missing.isNotEmpty())
        fill(s, next)
        val t = ReviewTable.of(s.state.value)
        assertEquals(emptyList(), t.missing)
        assertTrue(t.sizes.size >= 8 && t.readings.size >= 8)
        assertEquals(t.sizes.size, t.sizes.map { it.label }.toSet().size, "${t.sizes.map { it.label }}")
        assertTrue(t.sizes.none { '_' in it.label || it.uncertaintyText == null || it.valueClass == null }, "${t.sizes}")
        assertTrue(t.sizes.all { it.basis == R.string.review_basis_placeholder })
        // The model still calls them MEASURED when the readings are simulated.
        val simulated = ReviewTable.of(s.state.value.let { it.copy(project = it.project!!.copy(synthetic = true)) })
        assertTrue(s.state.value.guidance!!.outputs.any { it.valueClass == ValueClass.MEASURED } && simulated.sizes.all { it.valueClass == null })
    }

    @Test fun noParameterOfABuiltInTemplateIsMissingFromTheSizes() {
        for (id in listOf("block", "cylinder", "cylinder_hollow", "cylinder_hollow_blind", "l_bracket", "slot_plate", "plate_rect_holes_2x2", "stepped_shaft_3")) {
            val t = Templates.byId(id)!!
            val shown = t.outputs.flatMap { it.expr.params() }.toSet()
            // The shared ones of a plate (one diameter for all holes, the pitch of the grid) are in the holes' own sizes.
            assertEquals(emptyList(), t.params.filter { it.activeWith == null }.map { it.name }.filter { it !in shown }, id)
        }
    }

    @Test fun readingsThatDisagreeAreNamedAndTheSizeCarriesNoUncertainty() = session("block") { s, next ->
        repeat(60) {
            val a = s.state.value.guidance!!.active ?: return@repeat
            next(if ("second position" in a.label && "length" in a.label) a.expectedMm!! + 1 else a.expectedMm!!)
        }
        val g = s.state.value.guidance!!
        assertEquals(ModelStatus.INCONSISTENT, g.status)
        val t = ReviewTable.of(s.state.value)
        assertEquals(2, t.disagreements.single().size)
        assertEquals(t.disagreements.single().map { it.captureId }.toSet(), t.readings.filter { it.disagrees }.map { it.capture.id }.toSet())
        assertEquals("1.00", GuidedMapping.spreadText(t.disagreements.single()))
        assertTrue(t.sizes.isNotEmpty() && t.sizes.all { it.uncertaintyText == null })
    }

    @Test fun theSidesOfATappedOutlineAreCalledAsInThePhotoFlow() {
        fun view(vararg at: Pair<Double, Double>): SessionViewState {
            val o = TappedOutline(1000, 1000, at.map { OutlinePoint(it.first, it.second) })
            return SessionViewState.EMPTY.copy(captures = listOf(capture("a", CaptureStatus.CONFIRMED, ValueSource.MANUAL_ENTRY, item = "length, second position")), outline = OutlineView(o, PhotoOutline.evaluate(o, OutlineReadings()), null, null, null))
        }
        val five = view(100.0 to 100.0, 800.0 to 100.0, 900.0 to 500.0, 500.0 to 800.0, 100.0 to 700.0)
        assertEquals("Edge A (again, at another spot)", ReviewTable.of(five).readings.single().label)
        assertEquals("Edge B", ReviewTable.words(five)("width"))
    }
}
