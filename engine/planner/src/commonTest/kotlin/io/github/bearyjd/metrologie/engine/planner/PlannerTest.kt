package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.DependencyKind
import io.github.bearyjd.metrologie.core.model.Distribution
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanSnapshot
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.TermType
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.UncertaintyTerm
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.SigmaProfile
import io.github.bearyjd.metrologie.engine.constraints.TechniqueDef
import io.github.bearyjd.metrologie.engine.constraints.Templates
import kotlin.math.abs
import kotlin.math.ln
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val stamp = ClockStamp("boot-1", 1_000, Instant.parse("2026-12-07T10:00:00Z"))
private val user = ActorInfo(Actor.USER, "test", "foss")

private fun plateTruth(nx: Int = 2, ny: Int = 2): Map<String, Double> {
    val t = mutableMapOf("L" to 61.0, "W" to 41.0, "T" to 4.2)
    for (j in 0 until ny) for (i in 0 until nx) {
        t["x_${i}_$j"] = 10.4 + 40.3 * i; t["y_${i}_$j"] = 10.7 + 20.1 * j; t["d_${i}_$j"] = 5.2
    }
    return t
}

/** Sigma profile with a non-placeholder basis (datasheet-like) so VERIFIED can be reached. */
private class DatasheetProfile : SigmaProfile() {
    override fun uncertaintyFor(t: TechniqueDef): Uncertainty {
        val s = super.uncertaintyFor(t).standard
        return Uncertainty(s, null, listOf(UncertaintyTerm("datasheet", TermType.TYPE_B, Distribution.RECTANGULAR, s, s, "datasheet")), UncertaintyBasis.DATASHEET_MPE, "budget-0")
    }
}

private fun reading(m: ConstraintModel, tid: String, truth: Map<String, Double>, profile: SigmaProfile, bias: Double = 0.0, id: String = "m-$tid"): Reading {
    val t = m.template.technique(tid)!!
    return Reading(MeasurementId(id), tid, t.expr.eval { truth.getValue(it) } + bias, profile.uncertaintyFor(t))
}

private fun input(m: ConstraintModel, rs: List<Reading>, options: PlannerOptions = PlannerOptions(), decisions: List<PlanDecision> = emptyList(), prev: io.github.bearyjd.metrologie.core.model.PlanItemId? = null) =
    PlanInput(m, rs, stamp, decisions, prev, mapOf("readings" to "h1"), options)

class PlannerTest {
    /** ADR-0022: without the extra checks VERIFIED is withheld, whatever the uncertainties rest on; with them it is given. */
    @Test fun verifiedNeedsTheExtraChecksOnAPlateThatIsWeaklyChecked() {
        val profile = DatasheetProfile()
        val m = ConstraintModel.of(Templates.plateWithHoles(3, 2)).withAssumption("equal_diameter", false)
        val truth = plateTruth(3, 2) + ("L" to 101.0)
        fun plan(taken: List<String>, maxExtra: Int) =
            MeasurementPlanner.plan(input(m, taken.map { reading(m, it, truth, profile) }, PlannerOptions(sigmaProfile = profile, maxExtraChecks = maxExtra)))
        val taken = mutableListOf<String>()
        while (true) taken += (plan(taken, 0).next ?: break).technique.id
        val before = plan(taken, 3)
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, before.snapshot.model)
        assertEquals(1, before.analysis.verifiedBlockers.size, before.analysis.verifiedBlockers.toString())
        assertTrue(before.analysis.verifiedBlockers.single().startsWith("weaker check"))
        assertEquals(PlanRole.CHECK, before.next?.role)
        while (true) taken += (plan(taken, 3).next ?: break).technique.id
        assertEquals(ModelStatus.VERIFIED, plan(taken, 3).snapshot.model)
        assertEquals(null, plan(taken, 3).weakerCheck)
    }

    /** ADR-0022: a pin changes the order and is no reading, so it never ends the warning, whichever item is pinned and whether or not extra checks are practical. */
    @Test fun pinningAnItemNeverEndsTheWeakerCheckWarning() {
        val profile = DatasheetProfile()
        val m = ConstraintModel.of(Templates.plateWithHoles(3, 2)).withAssumption("equal_diameter", false)
        val truth = plateTruth(3, 2) + ("L" to 101.0)
        for (maxExtra in listOf(0, 3)) {
            fun plan(taken: List<String>, pins: List<PlanDecision> = emptyList()) =
                MeasurementPlanner.plan(input(m, taken.map { reading(m, it, truth, profile) }, PlannerOptions(sigmaProfile = profile, maxExtraChecks = maxExtra), pins))
            val taken = mutableListOf<String>()
            var warned = 0
            while (true) {
                val now = plan(taken)
                if (now.weakerCheck != null) for (item in now.queue) {
                    warned++
                    assertNotNull(plan(taken, listOf(PlanDecision(item.id, PlanDecisionKind.PIN_NEXT, null, user, stamp))).weakerCheck, "up to $maxExtra extra, ${taken.size} taken, pinned ${item.technique.id}")
                }
                taken += (now.next ?: break).technique.id
            }
            assertTrue(warned > 0)
        }
    }

    /** Regression (on-device walkthrough): a typed phone length above the 150 mm default range removed length from the plan. */
    @Test fun blockPlanAsksLengthWidthAndThicknessEvenWhenTheTypedLengthExceedsTheCaliperRange() {
        val priors = mapOf(
            "L" to io.github.bearyjd.metrologie.core.model.Estimate(158.0, 3.2, io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION, "typed"),
            "W" to io.github.bearyjd.metrologie.core.model.Estimate(76.0, 1.5, io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION, "typed"),
            "T" to io.github.bearyjd.metrologie.core.model.Estimate(10.0, 1.5, io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION, "typed"),
        )
        val m = ConstraintModel.of(Templates.block()).withPriors(priors)
        val r = MeasurementPlanner.plan(input(m, emptyList()))
        val required = r.queue.filter { it.role == PlanRole.REQUIRED }.map { it.technique.id }.toSet()
        assertEquals(setOf("len_L", "len_W", "len_T"), required)
        // Priors are not measurements: nothing is determined yet.
        assertEquals(0, r.completeness.determinedParameters)
    }

    @Test fun blockPlanDropsALengthPriorFarBeyondTheCaliperRange() {
        val ua = io.github.bearyjd.metrologie.core.model.ValueSource.USER_ASSUMPTION
        val priors = mapOf(
            "L" to io.github.bearyjd.metrologie.core.model.Estimate(400.0, 3.2, ua, "typed"),
            "W" to io.github.bearyjd.metrologie.core.model.Estimate(76.0, 1.5, ua, "typed"),
            "T" to io.github.bearyjd.metrologie.core.model.Estimate(10.0, 1.5, ua, "typed"),
        )
        val r = MeasurementPlanner.plan(input(ConstraintModel.of(Templates.block()).withPriors(priors), emptyList()))
        assertTrue("len_L" !in r.queue.filter { it.role == PlanRole.REQUIRED }.map { it.technique.id })
    }

    private val plate = ConstraintModel.of(Templates.plateWithHoles(2, 2))
    private val truth = plateTruth()
    private val profile = SigmaProfile()
    private val eight = listOf("len_L", "len_W", "len_T", "dia_0_0", "pitch_lig_x_0_0", "pitch_lig_y_0_0", "edge_near_x_0", "edge_near_y_0")

    @Test fun fourHolePlateNeedsEightReadingsForEightParameters() {
        val r = MeasurementPlanner.plan(input(plate, emptyList()))
        assertEquals(8, r.analysis.n)
        assertEquals(8, r.completeness.dof)
        assertEquals(ModelStatus.UNDER_CONSTRAINED, r.snapshot.model)
        assertEquals(8, r.queue.count { it.role == PlanRole.REQUIRED })
        assertTrue(r.unreachable.isEmpty())
        // Staged order: stock dimensions and the diameter (single-parameter readings) come first.
        val firstFour = r.queue.take(4).map { it.technique.id }
        assertEquals(setOf("len_L", "len_W", "len_T", "dia_0_0"), firstFour.toSet())
        assertEquals(listOf("len_L", "len_W", "len_T", "dia_0_0"), firstFour)
        // The remaining four required readings are the pitch/edge readings; checks and tests follow.
        assertTrue(r.queue.drop(4).take(4).all { it.role == PlanRole.REQUIRED })
        assertTrue(r.queue.drop(8).all { it.role != PlanRole.REQUIRED })
        // Rank-based replay: the first item is ACTIVE, the rest PENDING.
        assertEquals(PlanStatus.ACTIVE, r.queue.first().status)
        assertTrue(r.queue.drop(1).all { it.status == PlanStatus.PENDING })
        // First reading information gain: 0.5 ln(1 + 2^2 / 0.03^2) = 4.2 nats (MEASUREMENT_PLANNER 6.3).
        assertEquals(0.5 * ln(1.0 + 4.0 / 0.0009), r.queue.first().score.infoGain, 1e-9)
        assertEquals(4.20, r.queue.first().score.infoGain, 0.01)
        assertTrue(r.snapshot.items.all { it.expectedUncertainty.isPlaceholder })
    }

    @Test fun replanAfterEachReadingDecreasesDofByOneUntilDetermined() {
        var readings = emptyList<Reading>()
        var prevDof = 8
        var steps = 0
        var prevNext: io.github.bearyjd.metrologie.core.model.PlanItemId? = null
        while (true) {
            val r = MeasurementPlanner.plan(input(plate, readings, prev = prevNext))
            assertEquals(prevDof, r.completeness.dof)
            val next = r.next ?: break
            assertTrue(r.explanations.getValue(next.id).isNotBlank())
            prevNext = next.id
            readings = readings + reading(plate, next.technique.id, truth, profile)
            steps++
            val after = MeasurementPlanner.plan(input(plate, readings, prev = prevNext))
            if (next.role == PlanRole.REQUIRED) prevDof -= 1
            assertEquals(prevDof, after.completeness.dof, "after ${next.technique.id}")
            // Item ids are stable across replans: the captured item keeps its id and is now CONFIRMED.
            assertEquals(PlanStatus.CONFIRMED, after.snapshot.items.first { it.id == next.id }.status)
            assertTrue(steps < 40, "plan does not terminate")
        }
        assertEquals(0, prevDof)
        val end = MeasurementPlanner.plan(input(plate, readings))
        // Placeholder uncertainties: determined and cross-checked but never VERIFIED (ADR-0001).
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, end.snapshot.model)
        assertTrue(end.completeness.verifiedBlockers.any { it.contains("placeholder") })
        assertTrue(end.completeness.lines.any { it.startsWith("determined 8/8") })
    }

    @Test fun planWithNonPlaceholderUncertaintiesReachesVerified() {
        val ds = DatasheetProfile()
        val opts = PlannerOptions(sigmaProfile = ds)
        var readings = emptyList<Reading>()
        repeat(60) {
            val r = MeasurementPlanner.plan(input(plate, readings, opts))
            val next = r.next ?: return@repeat
            readings = readings + reading(plate, next.technique.id, truth, ds)
        }
        val end = MeasurementPlanner.plan(input(plate, readings, opts))
        assertEquals(null, end.next, "queue should be empty")
        assertEquals(ModelStatus.VERIFIED, end.snapshot.model, end.completeness.verifiedBlockers.toString())
        assertTrue(end.analysis.assumptions.filter { it.active }.all { it.status == AssumptionTestStatus.PASSED })
        assertTrue(readings.size > 8 && readings.size <= 8 + opts.maxChecks + 2)
    }

    @Test fun anyOrderOfTheRequiredSetReducesDofByOnePerReading() {
        val r = MeasurementPlanner.plan(input(plate, emptyList()))
        val required = r.queue.filter { it.role == PlanRole.REQUIRED }.map { it.technique.id }
        for (seed in 1..6) {
            val order = required.sortedBy { (it.hashCode().toLong() * 31 * seed + seed * 7919) % 1009 }
            val rs = ArrayList<Reading>()
            for ((k, tid) in order.withIndex()) {
                rs += reading(plate, tid, truth, profile)
                assertEquals(8 - (k + 1), MeasurementPlanner.plan(input(plate, rs)).completeness.dof, "seed $seed after $tid")
            }
        }
    }

    @Test fun alternativesShowTheDocPitchStrategies() {
        val r = MeasurementPlanner.plan(input(plate, emptyList()))
        val alts = r.queue.flatMap { it.alternatives }.filter { it.resultingSigma.containsKey("pitch_x") }
        val sigmas = alts.map { it.resultingSigma.getValue("pitch_x") }
        assertTrue(sigmas.any { abs(it - 0.064) < 5e-4 }, "ligament + diameter: $sigmas")
        assertTrue(sigmas.any { abs(it - 0.032) < 5e-4 }, "ligament + span: $sigmas")
        val better = alts.first { abs(it.resultingSigma.getValue("pitch_x") - 0.032) < 5e-4 }
        assertEquals(setOf("pitch_lig_x_0_0", "pitch_span_x_0_0"), better.items.map { it.id }.toSet())
        assertTrue(better.label.contains("placeholder"))
    }

    @Test fun oppositeEdgeCheckDetectionLimitIsAboutFourTenthsOfAMillimetre() {
        val rs = eight.map { reading(plate, it, truth, profile) }
        val pinId = MeasurementPlanner.plan(input(plate, rs)).snapshot.items.let { _ ->
            // id of edge_far_x_0 from a fresh plan of the empty state (ids do not depend on readings)
            MeasurementPlanner.plan(input(plate, emptyList())).snapshot.items.first { it.technique.id == "edge_far_x_0" }.id
        }
        val pin = PlanDecision(pinId, PlanDecisionKind.PIN_NEXT, null, user, stamp)
        val r = MeasurementPlanner.plan(input(plate, rs, decisions = listOf(pin)))
        assertEquals("edge_far_x_0", r.next!!.technique.id)
        assertEquals(0.412, r.detectionLimitMm.getValue(r.next!!.id), 0.01)
        assertEquals(0.125, r.predictedSigmaMm.getValue(r.next!!.id) .let { kotlin.math.sqrt(it * it + 0.04 * 0.04) }, 0.002)
        assertEquals(PlanRole.CHECK, r.next!!.role)
    }

    @Test fun cylinderPlanIsDiameterLengthThenFormChecks() {
        val cyl = ConstraintModel.of(Templates.cylinder())
        val r = MeasurementPlanner.plan(input(cyl, emptyList()))
        assertEquals(listOf("dia_a", "len_H"), r.queue.take(2).map { it.technique.id })
        assertEquals(2, r.queue.count { it.role == PlanRole.REQUIRED })
        // 0.5 ln(1 + 5^2 / 0.03^2) = 5.12 nats (MEASUREMENT_PLANNER 10).
        assertEquals(5.12, r.queue.first().score.infoGain, 0.01)
        // Form checks: the diameter at 90 degrees and a second length (different azimuth), not the same spot again.
        val checks = r.queue.drop(2).map { it.technique.id }
        assertTrue("dia_b" in checks && "len_H_2" in checks, checks.toString())
        assertTrue(r.queue.drop(2).all { it.role == PlanRole.CHECK })
        assertTrue(r.queue.first().instructions.text.startsWith("Outside jaws:"))
    }

    @Test fun blockPlanIsThreeOutsideReadings() {
        val b = ConstraintModel.of(Templates.block())
        val r = MeasurementPlanner.plan(input(b, emptyList()))
        assertEquals(3, r.queue.count { it.role == PlanRole.REQUIRED })
        assertEquals(listOf(ContactMode.OUTSIDE), r.queue.take(3).map { it.technique.jawMode }.distinct())
        assertEquals(listOf(io.github.bearyjd.metrologie.engine.planner.ModeGroup(ContactMode.OUTSIDE, r.queue.size)), r.modeStrip)
    }

    @Test fun otherTemplatesPlanToDofZero() {
        for (t in Templates.all()) {
            val m = ConstraintModel.of(t)
            val r = MeasurementPlanner.plan(input(m, emptyList()))
            assertEquals(m.n, r.queue.count { it.role == PlanRole.REQUIRED }, t.id)
            assertTrue(r.unreachable.isEmpty(), t.id)
        }
    }

    @Test fun deterministicAndSerialisable() {
        val rs = listOf("len_L", "len_W").map { reading(plate, it, truth, profile) }
        val a = MeasurementPlanner.plan(input(plate, rs))
        val b = MeasurementPlanner.plan(input(plate, rs))
        assertEquals(a.snapshot, b.snapshot)
        assertEquals(a.explanations, b.explanations)
        val json = ModelJson.json.encodeToString(PlanSnapshot.serializer(), a.snapshot)
        assertEquals(json, ModelJson.json.encodeToString(PlanSnapshot.serializer(), b.snapshot))
        val back = ModelJson.json.decodeFromString(PlanSnapshot.serializer(), json)
        assertEquals(a.snapshot, back)
        assertTrue(a.snapshot.id.startsWith("ps-"))
        assertEquals(MeasurementPlanner.VERSION, back.plannerVersion)
    }

    @Test fun conflictDetectionWithInjectedHalfMillimetreOutlier() {
        val rs = eight.map { reading(plate, it, truth, profile) } + reading(plate, "len_L_2", truth, profile, bias = 0.5, id = "bad")
        val r = MeasurementPlanner.plan(input(plate, rs))
        assertEquals(ModelStatus.INCONSISTENT, r.snapshot.model)
        val hint = r.conflicts.first { it.kind == ConflictKind.SUSPECT_READING }
        assertTrue(MeasurementId("bad") in hint.readingIds)
        assertNotNullTech(hint.proposedTechniqueId)
        assertTrue(r.snapshot.items.any { it.status == PlanStatus.CONFLICT })
        assertTrue(r.completeness.openConflicts >= 1)
        // Never silently dropped: the readings stay in the snapshot with their ids.
        assertTrue(r.snapshot.items.flatMap { it.measurementIds }.contains(MeasurementId("bad")))
    }

    private fun assertNotNullTech(id: String?) { assertNotNull(id) }

    @Test fun failedAssumptionProposesRelaxingNotRetaking() {
        val skewed = truth.toMutableMap().also { it["x_0_1"] = it.getValue("x_0_1") + 0.6; it["x_1_1"] = it.getValue("x_1_1") + 0.6 }
        val rs = eight.map { reading(plate, it, truth, profile) } + reading(plate, "edge_near_x_1", skewed, profile)
        val r = MeasurementPlanner.plan(input(plate, rs))
        val hint = r.conflicts.first { it.kind == ConflictKind.ASSUMPTION_MISFIT }
        assertEquals("regular_grid", hint.assumptionId)
        assertTrue(hint.message.contains("relax"))
    }

    @Test fun decisionsWaiveAndPin() {
        val base = MeasurementPlanner.plan(input(plate, emptyList()))
        val tItem = base.queue.first { it.technique.id == "len_T" }.id
        val waive = PlanDecision(tItem, PlanDecisionKind.WAIVE, "not needed", user, stamp)
        val w = MeasurementPlanner.plan(input(plate, emptyList(), decisions = listOf(waive)))
        assertTrue(w.queue.none { it.technique.id == "len_T" })
        assertEquals(PlanStatus.WAIVED, w.snapshot.items.first { it.id == tItem }.status)
        // T can still be reached by the repeat reading len_T_2: the plan stays complete.
        assertEquals(8, w.queue.count { it.role == PlanRole.REQUIRED })
        val unwaive = PlanDecision(tItem, PlanDecisionKind.UNWAIVE, null, user, stamp)
        assertTrue(MeasurementPlanner.plan(input(plate, emptyList(), decisions = listOf(waive, unwaive))).queue.any { it.technique.id == "len_T" })
        val dia = base.queue.first { it.technique.id == "edge_near_y_0" }.id
        val pin = PlanDecision(dia, PlanDecisionKind.PIN_NEXT, null, user, stamp)
        assertEquals("edge_near_y_0", MeasurementPlanner.plan(input(plate, emptyList(), decisions = listOf(pin))).next!!.technique.id)
    }

    @Test fun inventoryRestrictsTechniquesAndReportsUnreachable() {
        val opts = PlannerOptions(inventory = InstrumentInventory(hasInsideJaws = false))
        val r = MeasurementPlanner.plan(input(plate, emptyList(), opts))
        assertTrue(r.queue.none { it.technique.jawMode == ContactMode.INSIDE })
        // Outside ligaments alone still determine d (edge near, pitch web and far edge together): all 8 reachable.
        assertTrue(r.unreachable.isEmpty())
        assertEquals(8, r.queue.count { it.role == PlanRole.REQUIRED })
        // Without a depth rod the blind-bore depth cannot be read at all.
        val bore = ConstraintModel.of(Templates.cylinder(hollow = true, blindBore = true))
        val rb = MeasurementPlanner.plan(input(bore, emptyList(), PlannerOptions(inventory = InstrumentInventory(hasDepthRod = false))))
        assertEquals(listOf("Hb"), rb.unreachable)
        assertTrue(rb.completeness.dof > 0)
    }

    @Test fun relaxedAssumptionsAddParametersAndReplan() {
        val relaxed = plate.withAssumption("equal_diameter", false).withAssumption("regular_grid", false)
        val r = MeasurementPlanner.plan(input(relaxed, emptyList()))
        assertEquals(15, r.analysis.n)
        assertEquals(15, r.queue.count { it.role == PlanRole.REQUIRED })
    }

    @Test fun hysteresisKeepsThePreviousNextWhenCompetitorsAreClose() {
        val base = MeasurementPlanner.plan(input(plate, emptyList()))
        val second = base.queue[1]
        // L (4.20/1) vs W (4.20/1) tie; previous = W should be kept.
        val r = MeasurementPlanner.plan(input(plate, emptyList(), prev = second.id))
        assertEquals(second.id, r.next!!.id)
        // But a clearly worse previous item (T: 2.82) is not kept.
        val t = base.queue.first { it.technique.id == "len_T" }
        assertEquals("len_L", MeasurementPlanner.plan(input(plate, emptyList(), prev = t.id)).next!!.technique.id)
    }

    @Test fun instructionsAndExplanationsAreReadable() {
        val r = MeasurementPlanner.plan(input(plate, listOf(reading(plate, "len_L", truth, profile))))
        for (pm in r.snapshot.items) {
            assertTrue(pm.instructions.text.isNotBlank())
            assertTrue(pm.instructions.overlayHints.last().startsWith("why: "))
            assertEquals(r.explanations.getValue(pm.id), pm.instructions.overlayHints.last().removePrefix("why: "))
        }
        val edge = r.queue.first { it.technique.id == "edge_near_x_0" }
        assertTrue(edge.instructions.text.contains("Outside jaws"))
        assertTrue(edge.instructions.text.contains("datum edge B"))
        val dia = r.queue.first { it.technique.id == "dia_0_0" }
        assertTrue(dia.instructions.text.startsWith("Inside jaws: hole 1 diameter"))
        assertTrue(dia.instructions.text.contains("Switch to the inside jaws first"))
        assertEquals(PlanStatus.CONFIRMED, r.snapshot.items.first { it.technique.id == "len_L" }.status)
    }

    @Test fun dependenciesMarkHardWhenParametersAreStillUndetermined() {
        // Pin the edge ligament first: ex needs d, which is still unknown.
        val base = MeasurementPlanner.plan(input(plate, emptyList()))
        val pin = PlanDecision(base.queue.first { it.technique.id == "edge_near_x_0" }.id, PlanDecisionKind.PIN_NEXT, null, user, stamp)
        val r = MeasurementPlanner.plan(input(plate, emptyList(), decisions = listOf(pin)))
        val e = r.next!!
        assertEquals("edge_near_x_0", e.technique.id)
        assertTrue(e.dependencies.any { it.kind == DependencyKind.HARD }, "ex needs d")
    }

    @Test fun unconfirmedReadingsArePendingNotCounted() {
        val rs = listOf(reading(plate, "len_L", truth, profile).copy(confirmation = Confirmation.PROPOSED))
        val r = MeasurementPlanner.plan(input(plate, rs))
        assertEquals(8, r.completeness.dof)
        assertEquals(1, r.completeness.unconfirmed)
        assertEquals(PlanStatus.CAPTURED, r.snapshot.items.first { it.technique.id == "len_L" }.status)
        // The planner does not plan a duplicate of the pending reading.
        assertFalse(r.queue.any { it.technique.id == "len_L" })
    }

    @Test fun steppedShaftChainVersusBaseline() {
        val m = ConstraintModel.of(Templates.steppedShaft(3))
        val r = MeasurementPlanner.plan(input(m, emptyList()))
        val alts = r.queue.flatMap { it.alternatives }.filter { it.resultingSigma.containsKey("l_2") }
        // Chain: read the segment (0.04); baseline: difference of two depth positions (sqrt(2) * 0.05).
        assertTrue(alts.any { a -> a.items.map { it.id } == listOf("seg_2") && abs(a.resultingSigma.getValue("l_2") - 0.04) < 1e-6 })
        assertTrue(alts.any { a -> a.items.map { it.id }.toSet() == setOf("pos_1", "pos_2") && abs(a.resultingSigma.getValue("l_2") - 0.05 * kotlin.math.sqrt(2.0)) < 1e-6 })
    }
}
