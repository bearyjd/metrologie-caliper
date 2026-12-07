package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.AlternativeStrategy
import io.github.bearyjd.metrologie.core.model.TechniqueRef
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.Svd
import kotlin.math.abs
import kotlin.math.sqrt

/** A minimal set of readings that determines one output, with the resulting standard deviation and effort. */
internal class Strategy(val techs: List<Cand>, val sigma: Double, val cost: Double)

/**
 * Alternative strategies (MEASUREMENT_PLANNER 6.5): for each key output, the minimal technique subsets (up to
 * `maxStrategySize` readings) whose rows span the output's gradient, with the propagated standard deviation
 * `sqrt(g' (A' W A)^+ g)` computed from the SVD of the whitened rows. Identical rows (same jaw, sigma and
 * coefficients, e.g. the same ligament on another row of holes) are listed once. Enumeration is bounded by a pool
 * of at most [POOL] distinct readings.
 */
internal class Alternatives(private val run: Run) {
    private val cache = HashMap<String, List<Strategy>>()

    private fun keyOutputs() = run.tmpl.outputs.filter { it.key }

    private fun strategiesFor(outName: String): List<Strategy> = cache.getOrPut(outName) {
        val od = run.tmpl.outputs.first { it.name == outName }
        val g = run.model.linearise(od.expr, run.theta).gradient
        val support = g.indices.filter { abs(g[it]) > 1e-12 }.toSet()
        val gNorm2 = g.sumOf { it * it }
        if (support.isEmpty()) return@getOrPut emptyList()
        val seen = HashSet<String>()
        val pool = ArrayList<Cand>()
        for (c in run.cands) {
            if (c.t.id in run.waivedTech) continue
            if (c.touched.none { it in support } && c.touched.size != 1) continue
            val sig = c.g.joinToString(",") { ((it * 1e9).toLong()).toString() } + "|" + c.t.jaw + "|" + c.sigma
            if (seen.add(sig)) pool += c
            if (pool.size >= POOL) break
        }
        val found = ArrayList<Strategy>()
        val foundSets = ArrayList<Set<Int>>()
        val k = pool.size
        val maxSize = run.o.maxStrategySize.coerceIn(1, 4)
        fun consider(idx: List<Int>) {
            if (foundSets.any { idx.containsAll(it) }) return // not minimal
            val rows = idx.map { pool[it] }
            val a = Matrix.zeros(rows.size, run.n)
            for ((r, c) in rows.withIndex()) for (j in 0 until run.n) a[r, j] = c.g[j] / c.sigma
            val svd = Svd.decompose(a)
            val rank = svd.rank(1e-10)
            var proj = 0.0
            var variance = 0.0
            for (j in 0 until rank) {
                var d = 0.0
                for (i in 0 until run.n) d += svd.v[i, j] * g[i]
                proj += d * d
                variance += d * d / (svd.singularValues[j] * svd.singularValues[j])
            }
            if (gNorm2 - proj > 1e-9 * gNorm2) return
            foundSets += idx.toSet()
            val jaws = rows.map { it.t.jaw }.toSet().size
            val cost = rows.sumOf { run.o.costs.perReading + it.t.riskWeight * run.o.costs.riskScale + run.o.costs.handling } + (jaws - 1) * run.o.costs.modeSwitch
            found += Strategy(rows, sqrt(variance), cost)
        }
        fun combos(size: Int, start: Int, cur: MutableList<Int>) {
            if (cur.size == size) { consider(cur.toList()); return }
            for (i in start until k) { cur += i; combos(size, i + 1, cur); cur.removeAt(cur.size - 1) }
        }
        for (size in 1..maxSize) combos(size, 0, ArrayList())
        found.sortedWith(compareBy<Strategy> { it.sigma }.thenBy { it.cost }.thenBy { s -> s.techs.joinToString("+") { it.t.id } })
    }

    /** Alternatives attached to a plan item: strategies for the key outputs the item's reading touches. */
    fun forItem(c: Cand): List<AlternativeStrategy> {
        val out = ArrayList<AlternativeStrategy>()
        val seen = HashSet<String>()
        val perOutput = run.o.alternativesPerItem.coerceAtLeast(1)
        for (od in keyOutputs()) {
            val g = run.model.linearise(od.expr, run.theta).gradient
            if (c.touched.none { abs(g[it]) > 1e-12 }) continue
            val list = strategiesFor(od.name).take(perOutput)
            if (list.isEmpty()) continue
            val minCost = list.minOf { it.cost }
            for ((rank, s) in list.withIndex()) {
                val key = od.name + ":" + s.techs.joinToString("+") { it.t.id }
                if (!seen.add(key)) continue
                val prefer = when {
                    rank == 0 -> "you want the lowest uncertainty on ${od.label}"
                    s.cost <= minCost -> "you want the least effort for ${od.label}"
                    else -> "the instruments or access needed for the better strategies are not available"
                }
                out += AlternativeStrategy(
                    id = "alt:$key",
                    label = "${od.label}: " + s.techs.joinToString(" + ") { it.t.label } + " (sigma ${fmt(s.sigma, 3)} mm, placeholder reading uncertainties)",
                    items = s.techs.map { TechniqueRef(it.t.id, it.t.jaw, listOf(it.t.contactA, it.t.contactB)) },
                    resultingSigma = mapOf(od.name to s.sigma), cost = s.cost, preferWhen = prefer,
                )
            }
        }
        return out
    }

    /** Strategies for a named output (exposed for tests and the "Why?" sheet). */
    fun strategies(outputName: String): List<Strategy> = strategiesFor(outputName)

    private companion object { const val POOL = 14 }
}
