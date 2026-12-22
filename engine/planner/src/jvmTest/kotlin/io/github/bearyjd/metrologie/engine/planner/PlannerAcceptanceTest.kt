package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.SigmaProfile
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.constraints.p
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** AC-06 seen from the planner: the readings it asks for are a minimal set, whatever the part and whatever the order. */
class PlannerAcceptanceTest {
    /**
     * 1000 random parts per shipped template. At every step the plan must still ask for exactly DOF required readings; the
     * user takes any one of them (not the proposed next), and the DOF falls by one, so the part is determined after n.
     * The declared caliper range is 1 m because the random parts go beyond 150 mm; range handling is tested elsewhere.
     */
    @Test fun requiredReadingsAreAMinimalSetInAnyOrderFor1000PartsPerTemplate() {
        val stamp = ClockStamp("boot", 1, kotlin.time.Instant.parse("2026-12-07T10:00:00Z"))
        val options = PlannerOptions(inventory = InstrumentInventory(rangeMm = 1000.0), computeAlternatives = false, maxChecks = 0)
        val sigmas = SigmaProfile()
        val templates = Templates.all()
        // One model and one seed per template, so running them side by side does not change the result.
        templates.indices.toList().parallelStream().forEach { k ->
            val t = templates[k]
            val m = ConstraintModel.of(t)
            val rng = Random(6600L + k)
            repeat(1000) {
                val truth = randomPart(m, rng)
                var readings = emptyList<Reading>()
                for (dof in m.n downTo 0) {
                    val r = MeasurementPlanner.plan(PlanInput(m, readings, stamp, options = options))
                    val taken = readings.map { it.techniqueId }
                    assertEquals(dof, r.completeness.dof, "${t.id} after $taken")
                    val required = r.queue.filter { it.role == PlanRole.REQUIRED }.map { it.technique.id }
                    assertEquals(dof, required.size, "${t.id} after $taken still asks for $required")
                    if (dof == 0) assertEquals(ModelStatus.DETERMINED_UNVERIFIED, r.snapshot.model, t.id) else {
                        val tech = t.technique(required[rng.nextInt(required.size)])!!
                        readings = readings + Reading(MeasurementId(tech.id), tech.id, tech.expr.eval { truth.getValue(it) }, sigmas.uncertaintyFor(tech))
                    }
                }
                assertEquals(m.n, readings.size, t.id)
            }
        }
    }

    /** Effective parameters at 0.4 to 2.5 times the template default, redrawn until every readable dimension is at least 0.5 mm. */
    private fun randomPart(m: ConstraintModel, rng: Random): Map<String, Double> {
        repeat(1_000_000) {
            val theta = DoubleArray(m.n) { m.parameters[it].prior.mean * (0.4 + 2.1 * rng.nextDouble()) }
            val names = m.parameters.map { it.name } + m.eliminatedBy.keys
            val full = names.associateWith { m.linearise(p(it), theta).value }
            if (m.template.techniques.all { t -> t.expr.eval { full.getValue(it) } >= 0.5 }) return full
        }
        error("no physical part found for ${m.template.id}")
    }
}
