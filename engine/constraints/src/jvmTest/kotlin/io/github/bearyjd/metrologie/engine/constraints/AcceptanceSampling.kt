package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.Uncertainty
import java.math.BigInteger
import java.util.Random

/**
 * Sampling and an independent rank oracle for the AC-06/AC-08/AC-09 acceptance tests. Everything here is synthetic:
 * readings are the template's exact dimension plus Gaussian noise with the stated (PLACEHOLDER) sigma, so the tests
 * say how the engine behaves if the noise model is right, not how accurate a caliper is.
 */
internal object AcceptanceSampling {
    /** Every shipped template with every combination of its assumptions, default combination first. */
    fun variants(t: TemplateDef): List<ConstraintModel> {
        val base = ConstraintModel.of(t)
        val all = (0 until (1 shl t.assumptions.size)).map { bits ->
            t.assumptions.foldIndexed(base) { k, m, a -> m.withAssumption(a.id, a.defaultOn != ((bits shr k) and 1 == 1)) }
        }
        return all
    }

    /**
     * Full parameter values from effective ones, by following the active assumptions' tie expressions directly. Does not
     * use [ConstraintModel.resolve], so a substitution defect in the engine shows up as a disagreement.
     */
    fun fullParameters(m: ConstraintModel, effective: DoubleArray): Map<String, Double> {
        val known = m.parameters.mapIndexed { i, ps -> ps.name to effective[i] }.toMap().toMutableMap()
        val ties = m.activeAssumptions.flatMap { it.substitutions.entries }
        var progress = true
        while (progress) {
            progress = false
            for ((name, e) in ties) if (name !in known && e.params().all { it in known }) {
                known[name] = e.eval { known.getValue(it) }
                progress = true
            }
        }
        return known
    }

    /**
     * A random parameter set: every effective parameter is its template default times a factor uniform in 0.4..2.5,
     * redrawn until every dimension a technique reads is at least 0.5 mm (a part that can exist).
     */
    fun randomTruth(m: ConstraintModel, rng: Random): Map<String, Double> {
        repeat(1_000_000) {
            val full = fullParameters(m, DoubleArray(m.n) { m.parameters[it].prior.mean * (0.4 + 2.1 * rng.nextDouble()) })
            if (m.template.techniques.all { t -> t.expr.eval { full.getValue(it) } >= 0.5 }) return full
        }
        error("no physical parameter set found for ${m.template.id}")
    }

    fun reading(m: ConstraintModel, tid: String, truth: Map<String, Double>, id: String, unc: Uncertainty, errorMm: Double = 0.0, confirmation: Confirmation = Confirmation.CONFIRMED_BY_USER) =
        Reading(MeasurementId(id), tid, m.template.technique(tid)!!.expr.eval { truth.getValue(it) } + errorMm, unc, confirmation)
}

/** Exact row-space oracle: technique models are linear with half-integer coefficients, so rank is an integer computation. */
internal class RankOracle(val m: ConstraintModel) {
    private fun row(e: Expr): List<BigInteger> {
        fun at(x: DoubleArray): Double { val f = AcceptanceSampling.fullParameters(m, x); return e.eval { f.getValue(it) } }
        val origin = at(DoubleArray(m.n))
        val twice = DoubleArray(m.n) { k -> 8.0 * at(DoubleArray(m.n) { if (it == k) 2.0 else 0.0 }) }
        return List(m.n) { k ->
            val c = 8.0 * (at(DoubleArray(m.n) { if (it == k) 1.0 else 0.0 }) - origin)
            check(c == Math.rint(c) && twice[k] - 8.0 * origin == 2.0 * c) { "oracle needs a linear model with dyadic coefficients: $e" }
            c.toLong().toBigInteger()
        }
    }

    private val techniqueRows = m.template.techniques.associate { it.id to row(it.expr) }
    private val paramRows = m.template.params.filter { it.name in AcceptanceSampling.fullParameters(m, DoubleArray(m.n)) }.associate { it.name to row(p(it.name)) }
    private val outputRows = m.template.outputs.associate { it.name to row(it.expr) }

    fun rank(techniques: Collection<String>): Int = rankOf(techniques.distinct().map { techniqueRows.getValue(it) })

    /** Full parameters whose value the readings fix (their row lies in the row space). */
    fun determinedParameters(techniques: Collection<String>): Set<String> = inSpan(techniques, paramRows)
    fun determinedOutputs(techniques: Collection<String>): Set<String> = inSpan(techniques, outputRows)

    private fun inSpan(techniques: Collection<String>, rows: Map<String, List<BigInteger>>): Set<String> {
        val base = techniques.distinct().map { techniqueRows.getValue(it) }
        val r = rankOf(base)
        return rows.filterValues { rankOf(base + listOf(it)) == r }.keys
    }

    /** Fraction-free Gaussian elimination. */
    private fun rankOf(rows: List<List<BigInteger>>): Int {
        val a = rows.map { it.toTypedArray() }.toMutableList()
        var r = 0
        for (c in 0 until m.n) {
            val pivot = (r until a.size).firstOrNull { a[it][c].signum() != 0 } ?: continue
            val t = a[r]; a[r] = a[pivot]; a[pivot] = t
            for (i in r + 1 until a.size) if (a[i][c].signum() != 0) {
                val f = a[i][c]
                for (k in 0 until m.n) a[i][k] = a[i][k] * a[r][c] - f * a[r][k]
            }
            r++
        }
        return r
    }
}
