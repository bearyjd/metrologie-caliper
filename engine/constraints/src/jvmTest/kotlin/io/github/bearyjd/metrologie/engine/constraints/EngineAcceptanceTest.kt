package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.numerics.chiSquareCriticalValue
import io.github.bearyjd.metrologie.core.numerics.chiSquareSurvival
import io.github.bearyjd.metrologie.engine.constraints.AcceptanceSampling.randomTruth
import io.github.bearyjd.metrologie.engine.constraints.AcceptanceSampling.reading
import io.github.bearyjd.metrologie.engine.constraints.AcceptanceSampling.variants
import java.util.Random
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * MVP acceptance criteria AC-06, AC-08 and AC-09 (BACKLOG E4-4, E4-6, E4-10, E4-12) at the scale they are stated, over
 * every shipped template. Seeds are fixed. All readings are synthetic and all sigmas are PLACEHOLDER or invented; the
 * rates are properties of the engine under its own noise model, not of any caliper.
 */
class EngineAcceptanceTest {
    private class Subject(val m: ConstraintModel) {
        val oracle = RankOracle(m)
        val techniques = m.template.techniques.map { it.id }
        val name = m.template.id + m.activeAssumptions.joinToString(",", "[", "]") { it.id }
    }

    /** Every template of [Templates.all] with its default assumptions. */
    private val defaults: List<Subject> = Templates.all().map { Subject(ConstraintModel.of(it)) }

    /** The other assumption combinations, and other sizes the template picker offers. */
    private val others: List<Subject> = Templates.all().flatMap { variants(it).drop(1) }.map { Subject(it) } +
        listOf(Templates.plateWithHoles(1, 1), Templates.plateWithHoles(3, 2), Templates.steppedShaft(2), Templates.steppedShaft(8)).map { Subject(ConstraintModel.of(it)) }

    private val subjects: List<Subject> = defaults + others

    /** Runs [f] for every subject on all cores. Each subject has its own model and its own seed, so the result does not depend on scheduling. */
    private fun <R> List<Subject>.eachInParallel(seed: Long, f: (Subject, Random) -> R): List<R> =
        indices.toList().parallelStream().map { f(this[it], Random(seed + it)) }.toList()

    private fun <T> MutableList<T>.shuffled(rng: Random): MutableList<T> = also { java.util.Collections.shuffle(it, rng) }
    private fun Subject.shuffledTechniques(rng: Random): MutableList<String> = techniques.toMutableList().shuffled(rng)

    // ---- AC-06

    /**
     * Takes noise-free readings in a random technique order. DOF must fall by exactly one for each reading the oracle calls
     * independent and stay put for the others, reach zero after exactly n independent readings, and come back to one when
     * any of those n is removed (so no smaller set does it).
     */
    private fun minimalSetTrial(s: Subject, rng: Random) {
        val truth = randomTruth(s.m, rng)
        val taken = mutableListOf<Reading>()
        val minimal = mutableListOf<Reading>()
        var dof = s.m.n
        for (tid in s.shuffledTechniques(rng)) {
            val r = reading(s.m, tid, truth, tid, SIGMAS.uncertaintyFor(s.m.template.technique(tid)!!))
            val independent = s.oracle.rank(minimal.map { it.techniqueId } + tid) > minimal.size
            taken += r
            if (independent) { minimal += r; dof-- }
            val a = s.m.analyse(taken)
            assertEquals(dof, a.dof, "${s.name}: after ${taken.map { it.techniqueId }}")
            assertEquals(dof > 0, a.status == ModelStatus.UNDER_CONSTRAINED, "${s.name}: ${a.status} at DOF $dof")
            if (dof == 0) break
        }
        assertEquals(s.m.n, minimal.size, "${s.name}: minimal set size")
        val a = s.m.analyse(minimal)
        assertEquals(0, a.dof, s.name)
        for (ps in s.m.parameters) assertEquals(truth.getValue(ps.name), a.valueOf(ps.name)!!, 1e-6, "${s.name}: ${ps.name}")
        assertEquals(1, s.m.analyse(minimal - minimal[rng.nextInt(minimal.size)]).dof, "${s.name}: one reading fewer")
    }

    @Test fun ac06MinimalSetIsNAndDofFallsByOneInAnyOrderFor1000ParameterSetsPerTemplate() {
        defaults.eachInParallel(600) { s, rng -> repeat(1000) { minimalSetTrial(s, rng) } }
    }

    @Test fun ac06HoldsForOtherAssumptionsAndSizes() {
        others.eachInParallel(660) { s, rng -> repeat(100) { minimalSetTrial(s, rng) } }
    }

    // ---- AC-08

    /** Log-uniform reading sigma from 0.005 to 0.5 mm: the rank decision must not depend on how readings are weighted. */
    private fun randomSigma(rng: Random) = exp(ln(0.005) + rng.nextDouble() * ln(100.0))

    /** Options and uncertainty bases that leave the DOF as the only obstacle to VERIFIED in half of the trials. */
    private fun permissive(s: Subject) = EstimatorOptions(redundancyWaived = true, assumptionWaivers = s.m.template.assumptions.associate { it.id to "test" })

    private class Sample(val readings: List<Reading>, val counted: List<String>, val options: EstimatorOptions, val placeholder: Boolean)

    /** Readings by [techniques] (some repeated), plus readings by any technique that must not count (unconfirmed, rejected, excluded). */
    private fun sample(s: Subject, techniques: List<String>, rng: Random): Sample {
        val truth = randomTruth(s.m, rng)
        val placeholder = rng.nextBoolean()
        val out = mutableListOf<Reading>()
        fun add(tid: String, id: String, c: Confirmation) {
            val sigma = randomSigma(rng)
            val unc = if (placeholder) Uncertainty.placeholder(sigma, "test") else datasheet(sigma)
            out += reading(s.m, tid, truth, id, unc, sigma * rng.nextGaussian(), c)
        }
        val counted = techniques + (0 until rng.nextInt(3)).mapNotNull { techniques.getOrNull(rng.nextInt(techniques.size.coerceAtLeast(1))) }
        counted.forEachIndexed { i, tid -> add(tid, "c$i", if (rng.nextBoolean()) Confirmation.CONFIRMED_BY_USER else Confirmation.AUTO_ACCEPTED) }
        val excluded = mutableSetOf<MeasurementId>()
        repeat(rng.nextInt(4)) { i ->
            val c = listOf(Confirmation.PROPOSED, Confirmation.REJECTED, Confirmation.SUPERSEDED, Confirmation.CONFIRMED_BY_USER)[rng.nextInt(4)]
            if (c == Confirmation.CONFIRMED_BY_USER) excluded += MeasurementId("x$i")
            add(s.techniques[rng.nextInt(s.techniques.size)], "x$i", c)
        }
        val o = if (rng.nextBoolean()) permissive(s) else EstimatorOptions()
        return Sample(out.shuffled(rng), counted.distinct(), o.copy(excluded = excluded), placeholder)
    }

    private val setsEach: Int = 10_000 / subjects.size

    /**
     * 10 000 sets that the exact oracle calls under-constrained. Half are as full as they can be (every further technique
     * would complete the model), the rest are random parts of such sets, so both DOF 1 with much redundancy and nearly
     * empty sets occur. Besides the status, every parameter and output called determined must be so by the oracle.
     */
    @Test fun ac08NoFalseDeterminedOrVerifiedIn10000UnderConstrainedSets() {
        val statusAndDof = subjects.eachInParallel(800) { s, rng -> List(setsEach) { trial ->
            var set = mutableListOf<String>()
            for (tid in s.shuffledTechniques(rng)) if (s.oracle.rank(set + tid) < s.m.n) set += tid
            if (trial % 4 >= 2) set = set.take(rng.nextInt(set.size + 1)).toMutableList()
            val x = sample(s, set, rng)
            val a = s.m.analyse(x.readings, x.options)
            val rank = s.oracle.rank(x.counted)
            assertTrue(rank < s.m.n, "sampler: set is not under-constrained")
            val where = "${s.name}: ${x.counted}"
            assertEquals(rank, a.rank, where)
            assertEquals(s.oracle.determinedParameters(x.counted), a.parameters.filter { it.isDetermined() }.map { it.name }.toSet(), where)
            assertEquals(s.oracle.determinedOutputs(x.counted), a.outputs.filter { it.determined }.map { it.name }.toSet(), where)
            assertTrue(a.outputs.none { !it.determined && it.valueClass != ValueClass.ESTIMATED }, where)
            a.status to s.m.n - rank
        } }.flatten()
        assertEquals(10_000, statusAndDof.size)
        val statuses = statusAndDof.groupingBy { it.first }.eachCount()
        val falseSufficient = statusAndDof.count { it.first == ModelStatus.DETERMINED_UNVERIFIED || it.first == ModelStatus.VERIFIED }
        val dofOne = statusAndDof.count { it.second == 1 }
        println("AC-08 under-constrained: $statuses, $dofOne sets at DOF 1, false DETERMINED/VERIFIED $falseSufficient of 10000")
        assertEquals(0, falseSufficient)
        assertTrue(dofOne >= 5000, "sampler: too few sets just short of determined")
    }

    @Test fun ac08AtMostTwoPercentFalseUnderIn10000SufficientSets() {
        val statuses = subjects.eachInParallel(880) { s, rng -> List(setsEach) {
            val order = s.shuffledTechniques(rng)
            val set = mutableListOf<String>()
            while (s.oracle.rank(set) < s.m.n) set += order.removeFirst()
            set += order.take(rng.nextInt(order.size + 1))
            val x = sample(s, set, rng)
            val a = s.m.analyse(x.readings, x.options)
            if (a.status == ModelStatus.VERIFIED) assertFalse(x.placeholder, "${s.name}: VERIFIED on placeholder uncertainty")
            a.status
        } }.flatten()
        assertEquals(10_000, statuses.size)
        val falseUnder = statuses.count { it == ModelStatus.UNDER_CONSTRAINED }
        val verified = statuses.count { it == ModelStatus.VERIFIED }
        println("AC-08 sufficient: false UNDER $falseUnder of 10000, VERIFIED $verified")
        assertTrue(falseUnder <= 200, "false UNDER in $falseUnder of 10000 sufficient sets")
        // Without this the zero above could come from a status that never says VERIFIED at all.
        assertTrue(verified >= 1000, "VERIFIED in only $verified sets")
    }

    // ---- AC-09

    private class Rates { var clean = 0; var falseAlarms = 0; var injected = 0; var flagged = 0 }

    /** The techniques in random order until the model is determined, then [extra] more (null: a random number, at least one). */
    private fun redundantSet(s: Subject, rng: Random, extra: Int?): List<String> {
        val order = s.shuffledTechniques(rng)
        val set = mutableListOf<String>()
        val rest = mutableListOf<String>()
        for (tid in order) if (set.size < s.m.n && s.oracle.rank(set + tid) > set.size) set += tid else rest += tid
        return set + rest.take(extra ?: (1 + rng.nextInt(rest.size)))
    }

    /**
     * One trial: a random part, a random sufficient set with random extra readings, Gaussian noise with the placeholder
     * sigmas. The clean set counts as a false alarm if *anything* in it is flagged or the model is INCONSISTENT. Then
     * +-0.5 mm goes on one reading drawn evenly from all those with any redundancy; only flagging that reading counts.
     * Returns the detection probability with one redundant reading, given which reading was hit.
     */
    private fun grossErrorTrial(s: Subject, rng: Random, r: Rates, extra: Int? = null): Double {
        val truth = randomTruth(s.m, rng)
        val readings = redundantSet(s, rng, extra).map { tid ->
            val u = SIGMAS.uncertaintyFor(s.m.template.technique(tid)!!)
            reading(s.m, tid, truth, tid, u, u.standard * rng.nextGaussian())
        }
        val clean = s.m.analyse(readings)
        r.clean++
        if (clean.status == ModelStatus.INCONSISTENT || clean.suspects.isNotEmpty()) r.falseAlarms++
        val checked = clean.readings.filter { it.redundancyNumber > 1e-6 }
        val bad = checked[rng.nextInt(checked.size)].id
        val error = if (rng.nextBoolean()) 0.5 else -0.5
        val a = s.m.analyse(readings.map { if (it.id == bad) it.copy(valueMm = it.valueMm + error) else it })
        r.injected++
        if (a.status == ModelStatus.INCONSISTENT && a.suspects.any { it.id == bad }) r.flagged++
        for (x in listOf(clean, a)) assertEquals(x.status == ModelStatus.INCONSISTENT, x.suspects.isNotEmpty(), "${s.name}: INCONSISTENT must name a suspect")
        // Detection probability if this were the only test, at the engine's whole false-alarm budget.
        val shift = clean.readings.first { it.id == bad }.let { 0.5 * sqrt(it.redundancyNumber) / it.sigmaMm }
        val x = CRITICAL_Z - shift
        val tail = 0.5 * chiSquareSurvival(x * x, 1)
        return if (x > 0) tail else 1.0 - tail
    }

    private fun check(s: Subject, r: Rates) {
        println("AC-09 ${s.name}: flagged ${r.flagged}/${r.injected}, false alarms ${r.falseAlarms}/${r.clean}")
        assertTrue(r.flagged >= 0.95 * r.injected, "${s.name}: 0.5 mm flagged in only ${r.flagged} of ${r.injected}")
        assertTrue(r.falseAlarms <= 0.01 * r.clean, "${s.name}: ${r.falseAlarms} false alarms in ${r.clean} clean sets")
    }

    @Test fun ac09HalfMillimetreErrorIsFlaggedAndCleanSetsAreNot() {
        defaults.eachInParallel(900) { s, rng -> s to Rates().also { r -> repeat(2000) { grossErrorTrial(s, rng, r) } } }
            .forEach { (s, r) -> check(s, r) }
    }

    @Test fun ac09HoldsForOtherAssumptionsAndSizes() {
        others.eachInParallel(950) { s, rng -> s to Rates().also { r -> repeat(1000) { grossErrorTrial(s, rng, r) } } }
            .forEach { (s, r) -> check(s, r) }
    }

    /**
     * Exactly one reading more than needed, the least redundancy there is. Here 0.5 mm can be too small against the noise
     * of the sum it is checked through (a hole position checked through several holes), and no test at this false-alarm
     * rate can reach 95% for every template variant; the per-variant rates are printed. What is asserted is that the
     * engine reaches the power the noise allows: the sum over trials of P(|N(0.5 sqrt(r) / sigma, 1)| > critical value).
     */
    @Test fun ac09WithOneExtraReadingOnlyTheNoiseLimitsDetection() {
        val runs = subjects.eachInParallel(990) { s, rng -> val r = Rates(); Triple(s, r, (1..1000).sumOf { grossErrorTrial(s, rng, r, extra = 1) }) }
        for ((s, r) in runs) println("AC-09 one extra reading, ${s.name}: flagged ${r.flagged}/${r.injected}, false alarms ${r.falseAlarms}/${r.clean}")
        val expected = runs.sumOf { it.third }
        val total = Rates()
        for ((_, r) in runs) { total.clean += r.clean; total.falseAlarms += r.falseAlarms; total.injected += r.injected; total.flagged += r.flagged }
        println("AC-09 one extra reading, all: flagged ${total.flagged}/${total.injected} (expected $expected), false alarms ${total.falseAlarms}/${total.clean}")
        assertEquals(expected / total.injected, total.flagged.toDouble() / total.injected, 0.005)
        assertTrue(total.falseAlarms <= 0.01 * total.clean, "${total.falseAlarms} false alarms in ${total.clean}")
    }

    private companion object {
        val SIGMAS = SigmaProfile()
        val CRITICAL_Z = sqrt(chiSquareCriticalValue(1.0 - EstimatorOptions().falseAlarmRate, 1))
    }
}
