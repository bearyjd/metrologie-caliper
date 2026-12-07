package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.LedgerChain
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ProjectValidator
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.drivers.decoders.SylvacSdsDecoder
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.errors
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class GuidedSessionTest {

    /** Drives the 4-hole plate from an empty project to DETERMINED, UNVERIFIED and then adds planner checks. */
    @Test fun fullGuidedSessionOnFourHolePlate() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        assertEquals(ModelStatus.UNDER_CONSTRAINED, rig.guidance.status)
        assertEquals(0, rig.state.captures.size)
        assertNotNull(rig.guidance.active, "the planner offers a first item")
        assertNotNull(rig.guidance.banner, "placeholder uncertainty is announced from the start")
        rig.connect()
        assertEquals(LinkView.READY, rig.state.instruments.single().link)

        var guard = 0
        while (rig.guidance.status == ModelStatus.UNDER_CONSTRAINED) {
            assertTrue(guard++ < 30, "did not converge")
            rig.measureAndConfirm()
        }
        val g = rig.guidance
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, g.status)
        assertEquals(g.completeness.parameters, g.completeness.determinedParameters)
        assertEquals(0, g.completeness.dof)
        assertTrue(g.completeness.summary.startsWith("determined ${g.completeness.parameters}/${g.completeness.parameters} · verified "), g.completeness.summary)
        assertTrue(g.statusText.contains("determined"), g.statusText)
        assertNotNull(g.banner)
        // The estimate recovers the true plate within a few hundredths (readings are quantised to 0.01 mm).
        val d = g.parameters.first { it.name == "d" }
        assertTrue(kotlin.math.abs(d.valueMm - 5.03) < 0.05, "d = ${d.valueMm}")
        assertTrue(rig.state.export.readiness.canExport, rig.state.export.readiness.blockers.toString())
        assertTrue(rig.state.export.readiness.labelledPlaceholder)

        // Checks and assumption tests raise redundancy, but a PLACEHOLDER uncertainty never allows VERIFIED.
        repeat(6) { if (rig.guidance.active != null) rig.measureAndConfirm() }
        assertTrue(rig.guidance.completeness.redundancy > 0, "checks were taken")
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, rig.guidance.status)
        assertTrue(rig.guidance.verifiedBlockers.isNotEmpty(), "blockers are listed in words")
        assertNotNull(rig.guidance.banner)

        // The persisted project is clean: hash chains, manifest, invariants I-1..I-21 (raw before measurement, ...).
        rig.session.shutdown()
        assertNoProblems(rig.problems(pid))
        val store = rig.reopen(pid)
        val state = store.fold().state
        assertEquals(emptyList(), ProjectValidator.validate(state).map { "${it.invariant}: ${it.subject}: ${it.message}" })
        for (spec in Ledgers.all) {
            val lines = store.entries(spec).map { it.line }
            assertEquals(emptyList(), LedgerChain.verify(spec.name, lines), "ledger ${spec.name}")
        }
        assertTrue(state.synthetic && state.manifest!!.synthetic, "simulated readings label the project synthetic (I-14)")
        assertTrue(state.rawFrames.size >= state.liveMeasurements.count { it.confirmation == Confirmation.CONFIRMED_BY_USER })
        assertTrue(state.planSnapshots.isNotEmpty() && state.modelIRs.isNotEmpty(), "plan snapshot and ModelIR persisted")
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, state.modelIRs.maxBy { it.id }.status)
    }

    /** Same instrument frames, same clock: byte-identical ledgers. And the raw log decodes to what was stored. */
    @Test fun replayDeterminism() = runTest {
        suspend fun script(): Pair<Rig, String> {
            val rig = Rig(this)
            val pid = rig.createPlate()
            rig.connect()
            repeat(5) { rig.measureAndConfirm() }
            rig.session.shutdown()
            return rig to pid
        }
        val (a, pa) = script()
        val (b, pb) = script()
        assertEquals(pa == pb, true, "ids derive from the clock")
        assertEquals(a.heads(pa), b.heads(pb))
        assertEquals(a.reopen(pa).manifestSha256(), b.reopen(pb).manifestSha256())

        // Replaying the recorded frames through the decoder reproduces every stored value (AC-05).
        val state = a.reopen(pa).fold().state
        val frames = state.rawFrames.associateBy { it.ref }
        val stored = state.liveMeasurements.filter { it.raw?.frameRefs?.isNotEmpty() == true && it.captureMethod == CaptureMethod.BUTTON_ON_INSTRUMENT }
        assertTrue(stored.isNotEmpty())
        val dec = SylvacSdsDecoder()
        var s = dec.initialState()
        val decoded = HashMap<io.github.bearyjd.metrologie.core.model.RawFrameRef, DecodedEvent.Reading>()
        for (f in state.rawFrames.sortedBy { it.seq }) {
            val r = dec.decode(s, f); s = r.state
            r.events.filterIsInstance<DecodedEvent.Reading>().forEach { ev -> ev.frames.forEach { decoded[it] = ev } }
        }
        for (m in stored) {
            val ref = m.raw!!.frameRefs.single()
            assertNotNull(frames[ref], "raw frame is in the log")
            assertEquals(m.value, decoded.getValue(ref).value, "stored value equals the replayed decode of ${ref}")
        }
    }

    @Test fun reopenMidSessionRestoresGuidanceAndPendingCapture() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        repeat(4) { rig.measureAndConfirm() }
        // One reading is captured but not confirmed when the app goes away.
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId))
        val pendingBefore = rig.pending.single()
        val before = rig.guidance
        val capsBefore = rig.state.captures.map { it.id to it.valueText to it.status }
        rig.session.shutdown()

        val again = Rig(this, fs = rig.fs, clock = rig.clock)
        assertEquals(listOf(pid), again.state.projects.map { it.id })
        again.ok(UserEvent.OpenProject(pid))
        val after = again.guidance
        assertEquals(before.status, after.status)
        assertEquals(before.completeness.summary, after.completeness.summary)
        assertEquals(before.completeness.lines, after.completeness.lines)
        assertEquals(before.active?.id, after.active?.id, "the active item is restored")
        assertEquals(before.queue.map { it.id }, after.queue.map { it.id })
        assertEquals(capsBefore, again.state.captures.map { it.id to it.valueText to it.status })
        assertEquals(pendingBefore.id, again.pending.single().id)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, again.pending.single().status)

        // Work continues: the restored pending capture can be confirmed and the plan advances.
        again.ok(UserEvent.ConfirmCapture(pendingBefore.id))
        assertEquals(0, again.pending.size)
        again.session.shutdown()
        assertNoProblems(again.problems(pid))
    }

    @Test fun exportIsRefusedUntilDeterminedThenLabelled() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        // UNDER_CONSTRAINED: the refusal reasons are in the view state before and after the attempt.
        assertFalse(rig.state.export.readiness.canExport)
        assertTrue(rig.state.export.readiness.blockers.any { it.contains("UNDER_CONSTRAINED") }, rig.state.export.readiness.blockers.toString())
        val refused = rig.send(UserEvent.Export())
        assertTrue(refused is CommandResult.Rejected)
        assertTrue(rig.state.export.refusal.isNotEmpty())
        assertNull(rig.state.export.last)

        while (rig.guidance.status == ModelStatus.UNDER_CONSTRAINED) rig.measureAndConfirm()
        val done = rig.ok(UserEvent.Export())
        val ex = assertNotNull(rig.state.export.last)
        assertEquals((done as CommandResult.Done).message, ex.exportId)
        assertTrue(rig.state.export.refusal.isEmpty())
        assertTrue(ex.placeholderLabelled, "placeholder uncertainty is labelled, not hidden")
        assertTrue(ex.statement.contains("unverified"), ex.statement)
        assertTrue(ex.files.any { it.path.endsWith(".scad") } && ex.files.any { it.path == "export.json" } && ex.files.any { it.path == "readings.csv" })
        // The refusal policy turns the label into a refusal.
        val strict = rig.send(UserEvent.Export(ExportRequest(refusePlaceholder = true)))
        assertTrue(strict is CommandResult.Rejected && strict.reasons.any { it.contains("PLACEHOLDER") }, strict.toString())

        rig.session.shutdown()
        val store = rig.reopen(pid)
        val paths = store.blobs("export").map { it.path }
        assertTrue(paths.any { it == "exports/${ex.exportId}/export.json" }, paths.toString())
        val header = store.readBlob("exports/${ex.exportId}/export.json").decodeToString()
        assertTrue(header.contains("\"placeholderUncertainty\":true") || header.contains("\"placeholderUncertainty\": true"), header.take(400))
        assertNoProblems(store.verify().errors)
    }

    /** One wrong inside-jaw reading among redundant ones: INCONSISTENT with suspects, export refused, retake repairs. */
    @Test fun conflictInjectionAndRecovery() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        while (rig.guidance.status == ModelStatus.UNDER_CONSTRAINED) rig.measureAndConfirm()
        // Take checks until the estimator has redundancy, injecting a 0.6 mm gross error into one of them.
        var injected: CaptureId? = null
        var n = 0
        while (rig.guidance.status != ModelStatus.INCONSISTENT && n++ < 10) {
            val item = assertNotNull(rig.guidance.active)
            if (rig.state.instruments.single().declaredJaw != item.jaw) rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
            val bad = n >= 2
            rig.press(rig.truthFor(item.techniqueId) + if (bad) 0.6 else 0.0)
            val c = rig.pending.single()
            if (bad) {
                // Far from the fit: held for an explicit decision, never auto-accepted.
                assertTrue(c.verdict == VerdictView.IMPLAUSIBLE || c.verdict == VerdictView.SUSPICIOUS, "verdict ${c.verdict}")
                assertNotNull(c.expectedMm, "expected value is shown for a suspicious or implausible reading")
                injected = c.id
            }
            rig.ok(UserEvent.ConfirmCapture(c.id))
        }
        assertEquals(ModelStatus.INCONSISTENT, rig.guidance.status)
        assertTrue(rig.guidance.conflicts.isNotEmpty())
        assertTrue(rig.guidance.conflicts.any { it.captureIds.isNotEmpty() || it.assumptionId != null })
        assertFalse(rig.state.export.readiness.canExport)
        val refused = rig.send(UserEvent.Export())
        assertTrue(refused is CommandResult.Rejected && refused.reasons.any { it.contains("INCONSISTENT") }, refused.toString())

        // Retake the injected reading with the true value: consistent again.
        val suspect = rig.guidance.conflicts.flatMap { it.captureIds }.firstOrNull() ?: injected!!
        rig.ok(UserEvent.RetakeCapture(suspect))
        rig.measureAndConfirm()
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, rig.guidance.status, rig.guidance.statusText)
        assertTrue(rig.guidance.conflicts.isEmpty())
        rig.ok(UserEvent.Export())

        rig.session.shutdown()
        // Nothing was edited: the bad reading is still in the ledger, superseded by a rejection.
        val ms = rig.reopen(pid).fold().state.measurements
        assertTrue(ms.any { it.confirmation == Confirmation.REJECTED && it.supersedes != null })
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    @Test fun undoCorrectAndRetakeKeepHistory() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        rig.connect()
        val item = rig.guidance.active!!
        rig.ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        rig.press(rig.truthFor(item.techniqueId))
        val cap = rig.pending.single()
        val ledgerBefore = rig.reopen(pid).entries(Ledgers.MEASUREMENTS).map { it.line }

        // Correct by typing: a MANUAL_ENTRY revision, confirmed on Enter; the instrument reading stays in the ledger.
        val typed = ((rig.truthFor(item.techniqueId) * 100).roundToInt() + 3).let { "${it / 100}.${(it % 100).toString().padStart(2, '0')}" }
        rig.ok(UserEvent.CorrectCapture(cap.id, typed))
        val corrected = rig.capture(cap.id)
        assertEquals(typed, corrected.valueText)
        assertEquals(CaptureMethod.MANUAL_ENTRY, corrected.method)
        assertEquals(CaptureStatus.CONFIRMED, corrected.status)
        assertEquals(2, rig.reopen(pid).fold().state.measurements.size)

        // Undo restores the instrument reading as the newest revision (pending again).
        rig.ok(UserEvent.Undo)
        val restored = rig.capture(cap.id)
        assertEquals(CaptureStatus.AWAITING_CONFIRMATION, restored.status)
        assertEquals(cap.valueText, restored.valueText)
        assertEquals(CaptureMethod.BUTTON_ON_INSTRUMENT, restored.method)

        // Confirm, then retake the confirmed reading: the item is waiting again; undo confirms it back.
        rig.ok(UserEvent.ConfirmCapture(cap.id))
        assertEquals(CaptureStatus.CONFIRMED, rig.capture(cap.id).status)
        rig.ok(UserEvent.RetakeCapture(cap.id))
        assertTrue(rig.state.captures.none { it.id == cap.id }, "a retaken capture leaves the list")
        assertEquals(item.id, rig.guidance.active?.id, "the retaken item is active again")
        rig.ok(UserEvent.Undo)
        assertEquals(CaptureStatus.CONFIRMED, rig.capture(cap.id).status)

        // Typed nonsense is refused with a reason and writes nothing.
        val n = rig.reopen(pid).entries(Ledgers.MEASUREMENTS).size
        assertTrue(rig.send(UserEvent.CorrectCapture(cap.id, "abc")) is CommandResult.Rejected)
        assertEquals(n, rig.reopen(pid).entries(Ledgers.MEASUREMENTS).size)

        // Append-only: every line that existed before is still there, unchanged.
        val ledgerAfter = rig.reopen(pid).entries(Ledgers.MEASUREMENTS).map { it.line }
        assertEquals(ledgerBefore, ledgerAfter.take(ledgerBefore.size))
        rig.session.shutdown()
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    @Test fun waiveNeedsReasonAndUndoes() = runTest {
        val rig = Rig(this)
        val pid = rig.createPlate()
        val next = rig.guidance.queue.first()
        assertTrue(rig.send(UserEvent.WaiveItem(next.id, " ")) is CommandResult.Rejected)
        rig.ok(UserEvent.WaiveItem(next.id, "cannot reach with the inside jaws"))
        assertEquals(1, rig.guidance.completeness.waived)
        assertTrue(rig.guidance.completed.any { it.id == next.id })
        rig.ok(UserEvent.Undo)
        assertEquals(0, rig.guidance.completeness.waived)
        rig.ok(UserEvent.PinItem(next.id))
        assertEquals(next.id, rig.guidance.active?.id)
        rig.session.shutdown()
        assertNoProblemsExceptHistoricSnapshots(rig.problems(pid))
    }

    @Test fun assumptionToggleReplansAndIsUndoable() = runTest {
        val rig = Rig(this)
        rig.createPlate()
        val n0 = rig.guidance.completeness.parameters
        val a = rig.guidance.assumptions.first { it.id == "regular_grid" }
        assertTrue(a.active)
        rig.ok(UserEvent.ToggleAssumption("regular_grid", false))
        assertTrue(rig.guidance.completeness.parameters > n0, "relaxing the grid adds the per-hole coordinates")
        assertEquals(Confirmation.CONFIRMED_BY_USER, rig.guidance.assumptions.first { it.id == "regular_grid" }.decision)
        rig.ok(UserEvent.Undo)
        assertEquals(n0, rig.guidance.completeness.parameters)
        assertTrue(rig.send(UserEvent.ToggleAssumption("nope", true)) is CommandResult.Rejected)
    }

    @Test fun commandsNeedAnOpenProject() = runTest {
        val rig = Rig(this)
        assertTrue(rig.send(UserEvent.ConfirmCapture(CaptureId("m-0001"))) is CommandResult.Rejected)
        assertTrue(rig.send(UserEvent.ConnectInstrument(SIM)) is CommandResult.Rejected)
        assertNull(rig.state.guidance)
        assertTrue(rig.state.templates.any { it.id == "plate_rect_holes" })
        assertEquals(listOf(SIM), rig.state.instruments.map { it.id })
        assertEquals(TimingQuality.FINE, TimingQuality.FINE)
    }
}
