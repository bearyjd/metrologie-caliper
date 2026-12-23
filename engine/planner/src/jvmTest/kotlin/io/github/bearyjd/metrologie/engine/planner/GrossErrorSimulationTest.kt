package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.Svd
import io.github.bearyjd.metrologie.core.numerics.analyseRows
import io.github.bearyjd.metrologie.core.numerics.chiSquareCriticalValue
import io.github.bearyjd.metrologie.core.numerics.equilibrateColumns
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.EstimatorOptions
import io.github.bearyjd.metrologie.engine.constraints.GrossErrorCheck
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.SigmaProfile
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.constraints.analyse
import io.github.bearyjd.metrologie.engine.constraints.p
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * AC-09 for the readings the planner itself asks for, and what extra readings add (ADR-0022, MEASUREMENT_PLANNER
 * section 13; the table there is the output of [table]). Seeds are fixed. Everything is synthetic: Gaussian noise with
 * the PLACEHOLDER sigmas, so the rates are properties of the method under its own noise model and not of a caliper.
 */
class GrossErrorSimulationTest {
    private class Subject(val m: ConstraintModel) {
        val name = m.template.id.removePrefix("plate_rect_holes_") + m.activeAssumptions.joinToString(", ", " [", "]") { it.id }
        /** The template's default sizes, with a larger plate where a larger grid needs one, following the active assumptions. */
        val truth: Map<String, Double> = run {
            val far = { axis: String -> m.template.params.filter { it.name.startsWith(axis) }.maxOfOrNull { it.prior + 10.0 } ?: 0.0 }
            val theta = DoubleArray(m.n) { i ->
                val q = m.parameters[i]
                when (q.name) { "L" -> maxOf(q.prior.mean, far("x_")); "W" -> maxOf(q.prior.mean, far("y_")); else -> q.prior.mean }
            }
            (m.parameters.map { it.name } + m.eliminatedBy.keys).associateWith { m.linearise(p(it), theta).value }
        }

        fun reading(tid: String, id: String = tid, errorMm: Double = 0.0): Reading {
            val t = m.template.technique(tid)!!
            return Reading(MeasurementId(id), tid, t.expr.eval { truth.getValue(it) } + errorMm, SIGMAS.uncertaintyFor(t))
        }

        fun plan(taken: List<String>, maxExtra: Int, pin: PlanItemId? = null): PlanResult = MeasurementPlanner.plan(
            PlanInput(m, taken.map { reading(it) }, STAMP, listOfNotNull(pin?.let { PlanDecision(it, PlanDecisionKind.PIN_NEXT, null, ActorInfo(Actor.USER, "test", "foss"), STAMP) }), options = PlannerOptions(computeAlternatives = false, maxExtraChecks = maxExtra)),
        )

        /** Takes every proposed reading in turn, replanning after each, as the app does. */
        fun walk(maxExtra: Int, from: List<String> = emptyList()): List<String> {
            val taken = from.toMutableList()
            while (true) taken += (plan(taken, maxExtra).next ?: return taken).technique.id
        }
    }

    private fun variants(t: io.github.bearyjd.metrologie.engine.constraints.TemplateDef): List<Subject> {
        val base = ConstraintModel.of(t)
        return (0 until (1 shl t.assumptions.size)).map { bits ->
            Subject(t.assumptions.foldIndexed(base) { k, m, a -> m.withAssumption(a.id, a.defaultOn != ((bits shr k) and 1 == 1)) })
        }
    }

    /** Every template and assumption combination, plates up to 4 x 3 holes, stepped shafts of 2 to 8 steps. */
    private val subjects: List<Subject> =
        (Templates.all() + listOf(1 to 1, 2 to 1, 3 to 1, 3 to 2, 2 to 3, 3 to 3, 4 to 3).map { (nx, ny) -> Templates.plateWithHoles(nx, ny) } +
            (2..8).filter { it != 3 }.map { Templates.steppedShaft(it) }).flatMap { variants(it) }

    /**
     * The engine's decision for one set of techniques, without its bookkeeping. The templates are linear, so residuals
     * depend on the noise only; that makes 20 000 trials per set affordable. [agreesWithTheEngine] holds it to [analyse].
     */
    private class Detector(s: Subject, techniques: List<String>) {
        private val o = EstimatorOptions()
        val size = techniques.size
        val sigma = DoubleArray(size) { SIGMAS.uncertaintyFor(s.m.template.technique(techniques[it])!!).standard }
        private val a = run {
            val s0 = s.m.priorSigmas()
            val rows = techniques.mapIndexed { i, tid -> s.m.linearise(tid, s.m.priorMeans()).gradient.let { g -> DoubleArray(s.m.n) { g[it] * s0[it] / sigma[i] } } }
            Matrix(size, s.m.n, DoubleArray(size * s.m.n) { rows[it / s.m.n][it % s.m.n] })
        }
        private val rows = analyseRows(a)
        private val residual: Array<DoubleArray> = run {
            val u = Svd.decompose(equilibrateColumns(a).scaled).u
            Array(size) { i -> DoubleArray(size) { k -> (if (i == k) 1.0 else 0.0) - (0 until rows.rank).sumOf { u[i, it] * u[k, it] } } }
        }
        private val single = rows.distinctTests <= 1
        private val criticalZ = sqrt(chiSquareCriticalValue(1.0 - if (single) o.falseAlarmRate else o.falseAlarmRate / 2.0 / rows.distinctTests, 1))
        private val criticalChi = chiSquareCriticalValue(1.0 - if (single) o.falseAlarmRate else o.falseAlarmRate / 2.0, size - rows.rank)
        val checked = (0 until size).filter { rows.redundancy[it] > GrossErrorCheck.CHECKED }

        private val scale = DoubleArray(size) { if (it in checked) 1.0 / sqrt(rows.redundancy[it]) else 0.0 }

        /** Whitened residuals for whitened errors [e]. */
        fun residuals(e: DoubleArray) = DoubleArray(size) { i -> val h = residual[i]; var x = 0.0; for (k in 0 until size) x += h[k] * e[k]; x }

        /** Flagged readings for whitened residuals [r]. */
        fun flagged(r: DoubleArray): List<Int> {
            val z = DoubleArray(size) { abs(r[it]) * scale[it] }
            val by = checked.filter { z[it] > criticalZ }
            if (by.isNotEmpty() || r.sumOf { it * it } <= criticalChi) return by
            return checked.filter { z[it] >= z.max() * (1.0 - 1e-9) }
        }

        fun rates(rng: Random): Rates {
            var flags = 0
            var alarms = 0
            repeat(TRIALS) {
                val r = residuals(DoubleArray(size) { rng.nextGaussian() })
                if (flagged(r).isNotEmpty()) alarms++
                val bad = checked[rng.nextInt(checked.size)]
                val shift = (if (rng.nextBoolean()) 0.5 else -0.5) / sigma[bad]
                for (i in 0 until size) r[i] += residual[i][bad] * shift
                if (bad in flagged(r)) flags++
            }
            return Rates(flags.toDouble() / TRIALS, alarms.toDouble() / TRIALS)
        }
    }

    private class Rates(val flagged: Double, val falseAlarms: Double) {
        val text: String get() = "%.1f ± %.2f".format(java.util.Locale.ROOT, 100.0 * flagged, 100.0 * standardError)
        val standardError: Double get() = sqrt(flagged * (1.0 - flagged) / TRIALS)
    }

    @Test fun agreesWithTheEngine() {
        val some = subjects.filter { it.name.startsWith("2x2") || it.name.startsWith("3x2") || it.name.startsWith("stepped_shaft_8") }
        some.parallelStream().forEach { s ->
            val taken = s.walk(3)
            val d = Detector(s, taken)
            val rng = Random(41)
            repeat(100) { trial ->
                val e = DoubleArray(d.size) { rng.nextGaussian() }
                if (trial % 2 == 1) d.checked[rng.nextInt(d.checked.size)].let { e[it] += 0.5 / d.sigma[it] }
                val a = s.m.analyse(taken.mapIndexed { i, tid -> s.reading(tid, "r$i", e[i] * d.sigma[i]) })
                assertEquals(d.flagged(d.residuals(e)), a.readings.indices.filter { a.readings[it].flagged }, "${s.name}, trial $trial")
            }
        }
    }

    private class Row(val s: Subject, val base: List<String>, val before: Rates, val full: List<String>, val after: Rates, val plan: PlanResult, val chosen: List<Rates>, val repeats: List<Rates>, val needed: Int?)

    /** Repeats of the reading with the least redundancy, one after the other. */
    private fun repeats(s: Subject, base: List<String>, k: Int): List<List<String>> = (1..k).runningFold(base) { set, _ ->
        val a = s.m.analyse(set.mapIndexed { i, tid -> s.reading(tid, "r$i") })
        set + a.readings.minBy { it.redundancyNumber }.techniqueId
    }.drop(1)

    private val table: List<Row> by lazy {
        subjects.indices.toList().parallelStream().map { i ->
            val s = subjects[i]
            fun rates(set: List<String>, k: Int) = Detector(s, set).rates(Random(9_000L + 100L * i + k))
            val base = s.walk(0)
            val full = s.walk(PlannerOptions().maxExtraChecks)
            val before = rates(base, 0)
            val weak = s.m.analyse(base.map { s.reading(it) }).flagProbability!! < 0.95
            // The planner's choice continued far beyond what the planner would ask, to see how many readings it takes.
            val long = if (weak) s.walk(20, base).drop(base.size) else emptyList()
            Row(
                s, base, before, full, if (full == base) before else rates(full, 50), s.plan(full, PlannerOptions().maxExtraChecks),
                chosen = if (weak) (1..minOf(3, long.size)).map { rates(base + long.take(it), it) } else emptyList(),
                repeats = if (weak) repeats(s, base, 3).mapIndexed { k, set -> rates(set, 10 + k) } else emptyList(),
                needed = if (weak && s.plan(base + long, 20).weakerCheck == null) long.size else null,
            )
        }.toList()
    }

    @Test fun extraChecksReachAc09OrTheWarningIsShown() {
        println("AC-09, readings chosen by the planner, $TRIALS trials per cell, largest standard error ${"%.2f".format(java.util.Locale.ROOT, 100.0 * table.maxOf { r -> (r.chosen + r.repeats + r.before + r.after).maxOf { it.standardError } })} points")
        for (r in table) println(
            "| ${r.s.name} | ${r.base.size} | ${r.before.text} | " + (0..2).joinToString("") { "${r.chosen.getOrNull(it)?.text ?: "-"} | " } + (0..2).joinToString("") { "${r.repeats.getOrNull(it)?.text ?: "-"} | " } + "${r.needed ?: "-"} " +
                "| ${r.full.size - r.base.size} | ${r.after.text} | ${"%.2f".format(java.util.Locale.ROOT, 100.0 * r.after.falseAlarms)} | ${r.plan.weakerCheck ?: "-"} |",
        )
        for (r in table) {
            for (x in r.chosen + r.repeats + r.before + r.after) assertTrue(x.falseAlarms <= 0.01, "${r.s.name}: false alarms ${x.falseAlarms}")
            assertNull(r.plan.next, r.s.name)
            when (r.plan.weakerCheck) {
                null -> assertTrue(r.after.flagged >= 0.95, "${r.s.name}: ${r.after.text} and no warning")
                WeakerCheck.NOT_PRACTICAL -> assertEquals(r.base, r.full, "${r.s.name}: extra checks that do not help enough are not asked for")
                WeakerCheck.EXTRA_CHECKS_OPEN -> error("${r.s.name}: nothing is asked for, but extra checks are open")
            }
            val weakBlocker = r.plan.analysis.verifiedBlockers.any { it.startsWith("weaker check") }
            assertEquals(r.plan.weakerCheck != null, weakBlocker, "${r.s.name}: the engine must agree with the planner")
            assertTrue(r.plan.analysis.status == ModelStatus.DETERMINED_UNVERIFIED, r.s.name)
        }
    }

    /** Templates that met AC-09 before are asked for the same readings in the same order, and no warning appears on the way. */
    @Test fun partsThatAlreadyMetAc09BehaveAsBefore() {
        val names = setOf(
            "2x2 [equal_diameter, regular_grid]", "2x2 [regular_grid]", "2x2 []", "block []", "cylinder []", "cylinder_hollow []", "cylinder_hollow_blind []",
            "stepped_shaft_3 []", "l_bracket []", "slot_plate [centred_slot]", "3x2 [equal_diameter, regular_grid]",
        )
        val unchanged = subjects.filter { it.name in names }.distinctBy { it.name }
        assertEquals(names.size, unchanged.size)
        for (s in unchanged) {
            val taken = s.walk(0)
            for (k in 0..taken.size) {
                val r = s.plan(taken.take(k), PlannerOptions().maxExtraChecks)
                assertEquals(taken.drop(k).firstOrNull(), r.next?.technique?.id, "${s.name} after $k readings")
                assertNull(r.weakerCheck, "${s.name} after $k readings")
                for (item in r.queue) assertNull(s.plan(taken.take(k), PlannerOptions().maxExtraChecks, item.id).weakerCheck, "${s.name} after $k readings, ${item.technique.id} pinned")
            }
        }
    }

    /** The warning appears once the part is determined and goes away when the extra checks are taken. */
    @Test fun warningFollowsTheExtraChecks() {
        val s = subjects.first { it.name == "3x2 [regular_grid]" }
        val base = s.walk(0)
        val full = s.walk(3)
        assertEquals(base, full.take(base.size), "the extra checks come last")
        assertTrue(full.size - base.size in 1..3)
        assertNull(s.plan(emptyList(), 3).weakerCheck, "nothing is wrong with the plan itself")
        for (k in base.size until full.size) {
            val r = s.plan(full.take(k), 3)
            assertEquals(WeakerCheck.EXTRA_CHECKS_OPEN, r.weakerCheck)
            assertTrue(r.explanations.getValue(assertNotNull(r.next).id).startsWith("Stage 6 (extra check)"))
        }
        assertNull(s.plan(full, 3).weakerCheck)
        // The same plate when nothing practical is enough: no extra reading is asked for, and the warning stands from the start.
        assertEquals(WeakerCheck.NOT_PRACTICAL, s.plan(emptyList(), 0).weakerCheck)
        assertEquals(WeakerCheck.NOT_PRACTICAL, s.plan(base, 0).weakerCheck)
    }

    /**
     * On every part that is asked for extra checks: pin one and take everything else first. The warning may only
     * go when the readings are enough without the pinned check, which the engine confirms once nothing else is open.
     */
    @Test fun aPinnedExtraCheckKeepsTheWarningUntilItIsTaken() {
        val weak = subjects.map { it to it.walk(0) }.filter { (s, base) -> s.plan(base, 3).weakerCheck == WeakerCheck.EXTRA_CHECKS_OPEN }
        assertTrue(weak.size > 10)
        val lost = weak.parallelStream().map { (s, base) ->
            val out = ArrayList<String>()
            // The first state with a warning: ordinary checks can still be open there.
            val start = base.indices.map { base.take(it) }.firstOrNull { s.plan(it, 3).weakerCheck != null } ?: base
            for (pin in s.plan(start, 3).let { r -> r.queue.filter { r.explanations.getValue(it.id).startsWith("Stage 6") } }) {
                val taken = start.toMutableList()
                val silent = ArrayList<String>()
                while (true) {
                    val r = s.plan(taken, 3, pin.id)
                    if (r.weakerCheck == null) silent += "${s.name}: ${pin.technique.id} pinned, ${taken.size - start.size} others taken, ${r.queue.size} open"
                    val other = r.queue.firstOrNull { it.id != pin.id }
                    if (other == null) {
                        if (r.analysis.verifiedBlockers.any { it.startsWith("weaker check") }) out += silent
                        break
                    }
                    taken += other.technique.id
                }
            }
            out
        }.toList().flatten()
        assertEquals(emptyList<String>(), lost)
    }

    /** Unconfirmed readings change what is asked next, never the warning: it is the one the confirmed readings alone give. */
    @Test fun unconfirmedReadingsDoNotChangeTheWarning() {
        for (name in listOf("3x2 [regular_grid]", "3x2 [equal_diameter, regular_grid]", "stepped_shaft_8 []", "4x3 [regular_grid, centred_pattern]")) {
            val s = subjects.first { it.name == name }
            val full = s.walk(3)
            for (k in full.indices) {
                val confirmed = full.take(k)
                val pending = s.reading(full[k]).copy(confirmation = Confirmation.PROPOSED)
                val r = MeasurementPlanner.plan(PlanInput(s.m, confirmed.map { s.reading(it) } + pending, STAMP, options = PlannerOptions(computeAlternatives = false)))
                assertEquals(s.plan(confirmed, 3).weakerCheck, r.weakerCheck, "$name with reading ${k + 1} unconfirmed")
                assertEquals(k == full.lastIndex, r.next == null, "$name with reading ${k + 1} unconfirmed: it is not asked for again")
            }
        }
    }

    private companion object {
        const val TRIALS = 20_000
        val SIGMAS = SigmaProfile()
        val STAMP = ClockStamp("boot", 1, kotlin.time.Instant.parse("2026-12-07T10:00:00Z"))
    }
}
