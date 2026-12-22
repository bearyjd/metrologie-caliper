package io.github.bearyjd.metrologie.feature.guided

import androidx.compose.ui.geometry.Size
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.GuidanceItem
import io.github.bearyjd.metrologie.session.ItemChoice
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.session.VerdictView
import io.github.bearyjd.metrologie.ui.design.DiagramAnchor
import io.github.bearyjd.metrologie.ui.design.DiagramGeometry
import io.github.bearyjd.metrologie.ui.design.DiagramShape
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun capture(
    id: String, status: CaptureStatus, item: String? = null, attention: Attention = Attention.NONE,
    expected: Double? = null, placeholder: Boolean = true, choices: List<ItemChoice> = emptyList(),
) = CaptureView(
    CaptureId(id), MeasurementId("m-$id"), 1, status, attention, VerdictView.PLAUSIBLE, "8.02", 8.02, CaptureMethod.BUTTON_ON_INSTRUMENT,
    InstrumentId("sim"), item?.let(::PlanItemId), item, choices, expected, Confirmation.PROPOSED, TimingQuality.FINE, placeholder, 0.5, null, null, 0L, io.github.bearyjd.metrologie.core.model.ValueSource.INSTRUMENT,
)

private fun stateWith(rev: Long, vararg caps: CaptureView) = SessionViewState.EMPTY.copy(revision = rev, captures = caps.toList())

class GuidedMappingTest {
    @Test fun greenOnlyAfterAnObservedPendingToConfirmedTransition() {
        val pending = capture("a", CaptureStatus.AWAITING_CONFIRMATION, "len")
        val confirmed = capture("a", CaptureStatus.CONFIRMED, "len")
        val other = capture("z", CaptureStatus.CONFIRMED, "wid")
        assertEquals(null, GuidedMapping.justConfirmed(emptyList(), null))
        assertEquals(null, GuidedMapping.justConfirmed(listOf(confirmed), null)) // loaded already confirmed: never green
        assertEquals(null, GuidedMapping.justConfirmed(listOf(pending), pending.id)) // unconfirmed is never green
        assertEquals(confirmed, GuidedMapping.justConfirmed(listOf(other, confirmed), pending.id))
        assertEquals(null, GuidedMapping.justConfirmed(listOf(other), pending.id)) // another project: watched id absent
    }

    @Test fun typedReadingsConfirmedThisSessionAreGreenButLoadedOnesAreNot() {
        val loaded = capture("old", CaptureStatus.CONFIRMED, "len")
        val baseline = GuidedMapping.confirmedBaseline(listOf(loaded))
        assertEquals(null, GuidedMapping.watchTarget(listOf(loaded), baseline, null)) // already confirmed at load
        val typed = capture("new", CaptureStatus.CONFIRMED, "wid") // typed: confirmed instantly, never seen pending
        val w = GuidedMapping.watchTarget(listOf(loaded, typed), baseline, null)
        assertEquals(typed.id, w)
        assertEquals(typed, GuidedMapping.justConfirmed(listOf(loaded, typed), w))
        // An unconfirmed reading is watched but never shown green.
        val pending = capture("p", CaptureStatus.AWAITING_CONFIRMATION, "len")
        val wp = GuidedMapping.watchTarget(listOf(loaded, typed, pending), baseline, w)
        assertEquals(pending.id, wp)
        assertEquals(null, GuidedMapping.justConfirmed(listOf(loaded, typed, pending), wp))
        // A new project starts with its own baseline.
        assertEquals(null, GuidedMapping.watchTarget(listOf(typed), GuidedMapping.confirmedBaseline(listOf(typed)), null))
    }

    @Test fun phoneCaseWordsAreDecidedByTheBlockTemplateAlone() {
        assertEquals(true, usesPhoneCaseWords("block"))
        assertEquals(false, usesPhoneCaseWords("plate"))
        assertEquals(false, usesPhoneCaseWords("cylinder"))
        assertEquals(false, usesPhoneCaseWords(null))
    }

    @Test fun phoneCaseCallsTheBlocksHeightThickness() {
        assertEquals("thickness", GuidedMapping.plainLabel("height", phoneCase = true))
        assertEquals("thickness (again, at another spot)", GuidedMapping.plainLabel("height, second position", phoneCase = true))
        assertEquals("length", GuidedMapping.plainLabel("length", phoneCase = true))
        assertEquals("height", GuidedMapping.plainLabel("height")) // a plain block keeps its own word
    }

    @Test fun everyBuiltInTechniqueResolvesToAnAnchorTheShapeCanPlace() {
        // Dimensions the schematic cannot place would silently vanish from the diagram. Check the exportable templates.
        for ((tid, shape) in listOf(
            "plate_rect_holes_2x2" to DiagramShape.Plate(2, 2),
            "plate_rect_holes_3x2" to DiagramShape.Plate(3, 2),
            "plate_rect_holes_1x1" to DiagramShape.Plate(1, 1),
            "block" to DiagramShape.Block,
            "cylinder" to DiagramShape.Cylinder,
        )) {
            val layout = DiagramGeometry.layout(shape, Size(600f, 400f), 16f)
            val t = Templates.byId(tid)!!
            for (tech in t.techniques) {
                val anchor = assertNotNull(GuidedMapping.anchorFor(tech.id), "$tid/${tech.id} has no anchor")
                assertNotNull(DiagramGeometry.segment(layout, anchor), "$tid/${tech.id} -> $anchor not placeable")
            }
        }
    }

    @Test fun shapeFromTemplateId() {
        assertEquals(DiagramShape.Plate(2, 2), GuidedMapping.shapeFor("plate_rect_holes_2x2", null))
        assertEquals(DiagramShape.Block, GuidedMapping.shapeFor("block", null))
        assertEquals(DiagramShape.Cylinder, GuidedMapping.shapeFor("cylinder", null))
        assertEquals(DiagramShape.Generic, GuidedMapping.shapeFor("l_bracket", null))
        assertEquals(DiagramShape.Generic, GuidedMapping.shapeFor(null, null))
    }

    @Test fun anchorMapping() {
        assertEquals(DiagramAnchor.Length, GuidedMapping.anchorFor("len_L_2"))
        assertEquals(DiagramAnchor.HoleDia(1, 0), GuidedMapping.anchorFor("dia_1_0"))
        assertEquals(DiagramAnchor.EdgeX(1, true), GuidedMapping.anchorFor("edge_far_x_1"))
        assertEquals(DiagramAnchor.PitchY(0, 0, true), GuidedMapping.anchorFor("pitch_span_y_0_0"))
        assertNull(GuidedMapping.anchorFor("depth_Hb"))
    }

    @Test fun pendingCapturePrefersAwaitingOverTray() {
        val tray = capture("a", CaptureStatus.NEEDS_ASSIGNMENT)
        val waiting = capture("b", CaptureStatus.AWAITING_CONFIRMATION, "pi-1")
        val done = capture("c", CaptureStatus.CONFIRMED, "pi-2")
        assertEquals(CaptureId("b"), GuidedMapping.pendingCapture(listOf(done, tray, waiting))?.id)
        assertEquals(CaptureId("a"), GuidedMapping.pendingCapture(listOf(done, tray))?.id)
        assertNull(GuidedMapping.pendingCapture(listOf(done)))
    }

    @Test fun confirmModelFollowsSessionContract() {
        val plain = GuidedMapping.confirmModel(capture("a", CaptureStatus.AWAITING_CONFIRMATION, "pi-1"), null)
        assertNull(plain.expectedText, "plausible captures never show the prediction (anchoring policy)")
        assertTrue(plain.canConfirm)
        assertTrue(plain.placeholderSigma)
        assertNull(plain.sigmaText, "no sigma figure is shown while the uncertainty is a placeholder")

        val sus = GuidedMapping.confirmModel(capture("b", CaptureStatus.AWAITING_CONFIRMATION, "pi-1", Attention.SUSPICIOUS, expected = 5.0, placeholder = false), "text")
        assertEquals("5.00 mm", sus.expectedText)
        assertNotNull(sus.attentionText)
        assertEquals("±1.000 mm (k = 2)", sus.sigmaText)
        assertNull(sus.checkErrorText)
        val checked = GuidedMapping.confirmModel(capture("b", CaptureStatus.AWAITING_CONFIRMATION, "pi-1", placeholder = false).copy(check = io.github.bearyjd.metrologie.session.CaptureCheckView("cal-0001", 0.0123)), null)
        assertEquals("+0.012 mm", checked.checkErrorText)

        val tray = GuidedMapping.confirmModel(
            capture("c", CaptureStatus.NEEDS_ASSIGNMENT, null, Attention.UNASSIGNED, choices = listOf(ItemChoice(PlanItemId("pi-9"), "hole 2", 0.4))),
            "text",
        )
        assertFalse(tray.canConfirm, "a tray capture is assigned before it is confirmed")
        assertEquals(listOf("pi-9"), tray.choices.map { it.key })
        assertTrue(GuidedMapping.confirmModel(capture("d", CaptureStatus.CONFIRMED, "pi-1"), null).confirmed)
    }

    @Test fun feedbackDiff() {
        val none = stateWith(1)
        val pending = stateWith(2, capture("a", CaptureStatus.AWAITING_CONFIRMATION, "pi-1"))
        val confirmed = stateWith(3, capture("a", CaptureStatus.CONFIRMED, "pi-1"))
        assertEquals(emptyList(), FeedbackDiff.between(null, none))
        assertEquals(listOf(FeedbackEvent.Captured), FeedbackDiff.between(none, pending))
        assertEquals(listOf(FeedbackEvent.Confirmed), FeedbackDiff.between(pending, confirmed))
        assertEquals(emptyList(), FeedbackDiff.between(confirmed, confirmed), "same revision: nothing")
        assertEquals(emptyList(), FeedbackDiff.between(confirmed, pending), "stale (lower) revision is ignored")
    }

    private fun item(id: String, label: String, instruction: String = "") = GuidanceItem(
        PlanItemId(id), PlanRole.REQUIRED, PlanStatus.ACTIVE, label, "stock", "len_L", ContactMode.OUTSIDE,
        instruction, null, emptyList(), "", null, null, null, emptyList(), emptyList(), emptyList(), null, false,
    )

    @Test fun instructionDropsOnlyItsOwnTitle() {
        val full = "Outside jaws: length, second position. Switch to the outside jaws first. Close them. Caution: square."
        assertEquals("Switch to the outside jaws first. Close them. Caution: square.", GuidedMapping.shortInstruction(item("a", "length, second position", full)))
        // A text without that title, or titled for another item, is shown whole rather than cut.
        assertEquals("Close the jaws: length. Then read.", GuidedMapping.shortInstruction(item("b", "width", "Close the jaws: length. Then read.")))
        assertEquals("Hold it square.", GuidedMapping.shortInstruction(item("c", "length", "Hold it square.")))
    }

    @Test fun progressCountsTheActiveReadingUntilItIsConfirmed() {
        fun g(done: Int, active: Boolean, queued: Int) = previewState().guidance!!.copy(
            completed = List(done) { item("d$it", "x").copy(status = PlanStatus.CONFIRMED) },
            active = if (active) item("a", "x") else null,
            queue = List(queued) { item("q$it", "x") },
        )
        assertEquals(1 to 6, GuidedMapping.progress(g(0, true, 5)))
        assertEquals(4 to 6, GuidedMapping.progress(g(3, true, 2)))
        assertEquals(6 to 6, GuidedMapping.progress(g(6, false, 0)))
        // Another item selected while a reading is unconfirmed: that reading does not count yet.
        val unconfirmed = g(1, true, 4).let { it.copy(completed = it.completed.map { c -> c.copy(status = PlanStatus.CAPTURED) }) }
        assertEquals(1 to 6, GuidedMapping.progress(unconfirmed))
    }

    @Test fun progressIgnoresRepeatsAndChecks() {
        val g = previewState().guidance!!.copy(
            completed = listOf(item("d0", "x").copy(status = PlanStatus.CONFIRMED), item("d1", "x").copy(status = PlanStatus.CONFIRMED, role = PlanRole.CHECK)),
            active = item("a", "x"),
            queue = listOf(item("q0", "x"), item("q1", "x").copy(role = PlanRole.CHECK), item("q2", "x").copy(role = PlanRole.REFINEMENT)),
        )
        assertEquals(2 to 3, GuidedMapping.progress(g)) // three required in all (one done, the active, one queued)
        assertEquals(false, GuidedMapping.isExtra(g))
        assertEquals(true, GuidedMapping.isExtra(g.copy(active = item("a", "x").copy(role = PlanRole.CHECK))))
        // A pinned extra while required ones remain is not "all done".
        assertEquals(false, GuidedMapping.requiredDone(g.copy(active = item("a", "x").copy(role = PlanRole.CHECK))))
        // Every required confirmed, an extra active: done.
        val all = g.copy(completed = List(3) { item("r$it", "x").copy(status = PlanStatus.CONFIRMED) }, queue = emptyList(), active = item("a", "x").copy(role = PlanRole.CHECK))
        assertEquals(true, GuidedMapping.requiredDone(all))
        // No required items at all: nothing to be done.
        assertEquals(false, GuidedMapping.requiredDone(g.copy(completed = emptyList(), queue = emptyList(), active = item("a", "x").copy(role = PlanRole.CHECK))))
    }

    @Test fun templateJargonIsReplacedForDisplayOnly() {
        assertEquals("length (again, at another spot)", GuidedMapping.plainLabel("length, second position"))
        assertEquals("height", GuidedMapping.plainLabel("height"))
    }

    @Test fun datumJargonBecomesPlainEdgeNames() {
        assertEquals("edge B to hole 1", GuidedMapping.plainLabel("datum edge B to hole 1", plate = true))
        assertEquals("one end to the near slot end", GuidedMapping.plainLabel("datum B to the near slot end"))
        assertEquals("hole 1 centre x from edge B", GuidedMapping.plainLabel("hole 1 centre x from datum B", plate = true))
        val plate = GuidedMapping.plainInstruction("Put the fixed jaw on datum edge B and the other jaw tip inside hole 1 on the wall nearest B.", plate = true)
        assertEquals("Put the fixed jaw on edge B (the left edge on the drawing) and the other jaw tip inside hole 1 on the wall nearest B.", plate)
        assertEquals(
            "Put the fixed jaw on the long edge opposite edge C and the other jaw tip inside hole 2 on the wall nearest that edge.",
            GuidedMapping.plainInstruction("Put the fixed jaw on the long edge opposite datum edge C and the other jaw tip inside hole 2 on the wall nearest that edge.", plate = true),
        )
        assertEquals("Close the outside jaws across one end and the opposite face.", GuidedMapping.plainInstruction("Close the outside jaws across datum edge B and the opposite face.", plate = false))
        assertEquals("Close the outside jaws across the top face and the bottom face.", GuidedMapping.plainInstruction("Close the outside jaws across the top face (datum A) and the bottom face.", plate = false))
        val all = listOf("datum edge B", "datum B", "datum edge C", "(datum A)")
        val slotNear = GuidedMapping.plainInstruction("Put the fixed jaw on datum edge B and the other jaw tip in the slot against the end wall nearest B.", plate = false)
        assertEquals("Put the fixed jaw on one end and the other jaw tip in the slot against the end wall nearest that end.", slotNear)
        val slotFar = GuidedMapping.plainInstruction("Put the fixed jaw on the end opposite datum edge B and the other jaw tip in the slot against the nearest end wall.", plate = false)
        assertEquals(false, Regex("\\b[BC]\\b").containsMatchIn(slotFar + slotNear))
        for (plate in listOf(true, false)) for (w in all) assertEquals(false, GuidedMapping.plainInstruction("x $w y", plate).contains("datum"))
    }

    @Test fun onlyTheSecondPositionReadingIsTheOptionalSpotCheck() {
        assertEquals(true, GuidedMapping.isSecondPosition("width, second position"))
        assertEquals(false, GuidedMapping.isSecondPosition("width"))
    }

    @Test fun plateWordingReachesTheConfirmSheetAndTheConflictCard() {
        val c = capture("p", CaptureStatus.NEEDS_ASSIGNMENT, null, Attention.UNASSIGNED, choices = listOf(ItemChoice(PlanItemId("pi-9"), "hole 1 to datum edge B", 0.4)))
            .copy(itemLabel = "hole 1 to datum edge C")
        val plate = GuidedMapping.confirmModel(c, null, plate = true)
        assertEquals("Hole 1 to edge C", plate.itemLabel)
        assertEquals(listOf("hole 1 to edge B"), plate.choices.map { it.label })
        assertEquals("Hole 1 to one side", GuidedMapping.confirmModel(c, null).itemLabel)
        val k = io.github.bearyjd.metrologie.session.ConflictView(
            io.github.bearyjd.metrologie.session.ConflictKindView.SUSPECT_READING, emptyList(), listOf(CaptureId("p")), null, null, "raw",
        )
        assertEquals("hole 1 to edge C", GuidedMapping.suspectReadings(k, listOf(c), plate = true).single().label)
    }

    @Test fun suspectReadingsAreNamedByWhatTheyMeasuredAndTheSpreadIsGiven() {
        fun cap(id: String, label: String, text: String) = capture(id, CaptureStatus.CONFIRMED, "pi-$id").copy(itemLabel = label, valueText = text, valueMm = text.toDouble())
        val caps = listOf(cap("a", "height", "20.02"), cap("b", "height, second position", "19.61"), cap("c", "length", "60.00"))
        val k = io.github.bearyjd.metrologie.session.ConflictView(
            io.github.bearyjd.metrologie.session.ConflictKindView.SUSPECT_READING, emptyList(), listOf(CaptureId("b"), CaptureId("a")), null, null, "raw planner text",
        )
        val rs = GuidedMapping.suspectReadings(k, caps)
        assertEquals(listOf("height (again, at another spot)", "height"), rs.map { it.label })
        assertEquals("0.41", GuidedMapping.spreadText(rs))
        assertNull(GuidedMapping.spreadText(rs.take(1)), "a spread needs exactly two readings")
        assertEquals(emptyList(), GuidedMapping.suspectReadings(k, listOf(cap("c", "length", "60.00"))), "readings no longer in the view are not invented")
    }

    @Test fun jawStringsCoverEveryMode() {
        io.github.bearyjd.metrologie.core.model.ContactMode.entries.forEach { assertTrue(GuidedMapping.jawRes(it) != 0) }
        assertEquals(4, GuidedMapping.declarableJaws.size)
    }
}
