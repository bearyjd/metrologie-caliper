package io.github.bearyjd.metrologie.engine.constraints.oracle

import io.github.bearyjd.metrologie.core.model.ParameterState
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.PivotedQr
import io.github.bearyjd.metrologie.core.numerics.Svd
import io.github.bearyjd.metrologie.core.numerics.analyseRows
import io.github.bearyjd.metrologie.core.numerics.equilibrateColumns
import io.github.bearyjd.metrologie.core.numerics.weightedLeastSquares
import io.github.bearyjd.metrologie.engine.constraints.AcceptanceSampling
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.Expr
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.SigmaProfile
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.constraints.analyse
import java.io.File
import java.util.Random
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Writes what `oracles/check.py` compares with NumPy, libslvs and ezpz (BACKLOG E4-1 and E4-13, MVP AC-07):
 * `./gradlew :engine:constraints:oracleFiles`.
 *
 *  * `matrices.json`: matrices and what `:core:numerics` says about them;
 *  * `templates.json`: every template as text (parameters, ties, technique expressions) and what [analyse] says about sets of
 *    readings. The checker builds its own Jacobian from the text, so the engine's one is not the source of the expected value.
 *
 * Seeds are fixed. All readings are synthetic and every sigma is a PLACEHOLDER; nothing here is an accuracy claim.
 */
internal object OracleFiles {
    @JvmStatic
    fun main(args: Array<String>) {
        val out = File(args.single())
        out.deleteRecursively()
        check(out.mkdirs()) { "cannot create $out" }
        File(out, "matrices.json").writeText(JsonArray(matrices().map { it.report() }).toString())
        File(out, "templates.json").writeText(JsonArray(templates()).toString())
    }

    // ---- matrices

    /** [knownRank] is the rank by construction where the construction decides it at the default tolerance, else null. */
    private class Case(val kind: String, val a: Matrix, val sigma: DoubleArray, val y: DoubleArray, val knownRank: Int?)

    private fun Case.report(): JsonElement {
        val scaled = equilibrateColumns(a).scaled
        val svd = Svd.decompose(scaled)
        val qr = PivotedQr.decompose(scaled)
        val wls = weightedLeastSquares(a, y, sigma)
        val rows = analyseRows(a)
        return obj(
            "kind" to json(kind), "rows" to json(a.rows), "cols" to json(a.cols), "data" to json(a.data), "sigma" to json(sigma), "y" to json(y),
            "knownRank" to json(knownRank), "svdRank" to json(svd.rank()), "qrRank" to json(qr.rank), "singularValues" to json(svd.singularValues),
            "nullSpace" to json(qr.nullSpace().data), "wlsRank" to json(wls.rank), "wlsDof" to json(wls.dof), "estimate" to json(wls.estimate),
            "standardErrors" to json(wls.standardErrors()), "chiSquare" to json(wls.chiSquare),
            "rowRank" to json(rows.rank), "leverage" to json(rows.leverage), "rankDrop" to JsonArray(rows.rankDrop.map { json(it) }),
        )
    }

    private fun Random.gaussian(rows: Int, cols: Int) = Matrix(rows, cols, DoubleArray(rows * cols) { nextGaussian() })
    private fun Random.between(lo: Int, hi: Int) = lo + nextInt(hi - lo + 1)

    /** A Gaussian matrix, or the product of two through [rank] dimensions. */
    private fun Random.ofRank(rows: Int, cols: Int, rank: Int) =
        if (rank == minOf(rows, cols)) gaussian(rows, cols) else gaussian(rows, rank) * gaussian(rank, cols)

    private fun Random.case(kind: String, a: Matrix, knownRank: Int?, sigma: DoubleArray = DoubleArray(a.rows) { 0.03 }) =
        Case(kind, a, sigma, DoubleArray(a.rows) { 40.0 * nextGaussian() }, knownRank)

    private fun Matrix.edited(f: (Int, Int, Double) -> Double) = Matrix(rows, cols, DoubleArray(data.size) { f(it / cols, it % cols, data[it]) })

    private fun matrices(): List<Case> {
        val rng = Random(41_01)
        val all = mutableListOf<Case>()
        // Half of them rank deficient.
        repeat(1000) { k ->
            val m = rng.between(1, 25)
            val n = rng.between(1, 25)
            val r = if (k % 2 == 0) minOf(m, n) else rng.between(0, minOf(m, n))
            all += rng.case("random", rng.ofRank(m, n, r), r)
        }
        repeat(20) {
            val m = rng.between(6, 24)
            val n = rng.between(3, 12)

            // mm next to rad, ratios and metres: columns up to 12 decades apart, with and without a lost direction.
            val r = rng.between(1, minOf(m, n))
            val unit = DoubleArray(n) { 10.0.pow(rng.between(-6, 6)) }
            all += rng.case("mixed units", rng.ofRank(m, n, r).edited { _, j, v -> v * unit[j] }, r)

            // Readings with sigmas four decades apart. The rows of A stay as they are, whitening is left to the solver.
            all += rng.case("mixed sigmas", rng.ofRank(m, n, r), r, DoubleArray(m) { 10.0.pow(4.0 * rng.nextDouble() - 3.0) })

            // One column is almost another one: 1e-1 .. 1e-8 apart keeps the rank, 1e-12 .. 1e-15 loses one.
            val a = rng.gaussian(m, n)
            val apart = if (it % 2 == 0) 10.0.pow(-(1 + it % 8)) else 10.0.pow(-(12 + it % 4))
            val near = rng.gaussian(m, 1)
            val twin = a.edited { i, j, v -> if (j == n - 1) a[i, 0] + apart * near[i, 0] else v }
            all += rng.case("near-singular", twin, if (m < n) null else if (apart > 1e-10) n else n - 1)

            // The same reading taken more than once, plus a parameter no reading touches.
            val few = rng.between(1, 3)
            val base = rng.gaussian(few, n)
            all += rng.case("repeated rows", Matrix.zeros(m, n).edited { i, j, _ -> if (j == n - 1) 0.0 else base[i % few, j] }, minOf(few, m, n - 1))

            // Entries like those of the templates: -1, -1/2, 0, 1/2, 1. The checker takes the exact rank from fractions.
            // In every other one the last column is a combination of two others.
            val halves = Matrix.zeros(m, n).edited { _, _, _ -> (rng.nextInt(5) - 2) / 2.0 }
            all += rng.case("half integers", if (it % 2 == 0) halves else halves.edited { i, j, v -> if (j == n - 1) halves[i, 0] - 0.5 * halves[i, 1] else v }, null)

            // Singular values fall evenly through the tolerance, so its exact value decides the rank.
            val q1 = Svd.decompose(rng.gaussian(n + 4, n)).u
            val q2 = Svd.decompose(rng.gaussian(n, n)).u
            all += rng.case("through the tolerance", q1 * Matrix.diagonal(DoubleArray(n) { k -> 10.0.pow(-14.0 * k / (n - 1)) }) * q2, null)
        }
        for (n in 2..13) all += rng.case("Hilbert", Matrix.zeros(n, n).edited { i, j, _ -> 1.0 / (i + j + 1) }, null)
        // Kahan's matrices, on which column pivoting may overestimate the rank.
        for (n in listOf(5, 10, 20, 30, 40)) for (angle in listOf(1.1, 1.3)) {
            all += rng.case("Kahan", Matrix.zeros(n, n).edited { i, j, _ -> sin(angle).pow(i) * (if (i == j) 1.0 else if (j > i) -cos(angle) else 0.0) }, null)
        }
        all += rng.case("all zero", Matrix.zeros(4, 3), 0)
        all += rng.case("one entry", Matrix.of(doubleArrayOf(1e-9)), 1)
        return all
    }

    // ---- templates

    private fun templates(): List<JsonElement> {
        val shipped = Templates.all().map { it.id }
        // Everything Templates.byId resolves, which is what the template picker can ask for.
        val offered = (1..6).flatMap { x -> (1..6).map { y -> "plate_rect_holes_${x}x$y" } } + (2..8).map { "stepped_shaft_$it" }
        return (shipped + offered).distinct().parallelStream().map { template(Templates.byId(it)!!, full = it in shipped) }.toList()
    }

    private fun template(t: TemplateDef, full: Boolean): JsonElement {
        val rng = Random(t.id.hashCode().toLong())
        return obj(
            "id" to json(t.id), "shipped" to json(full),
            "params" to JsonArray(t.params.map { obj("name" to json(it.name), "prior" to json(it.prior), "sigma" to json(it.priorSigma), "activeWith" to json(it.activeWith)) }),
            "assumptions" to JsonArray(t.assumptions.map { a -> obj("id" to json(a.id), "ties" to JsonObject(a.substitutions.mapValues { json(text(it.value)) })) }),
            "techniques" to JsonObject(t.techniques.associate { it.id to json(text(it.expr)) }),
            "outputs" to JsonObject(t.outputs.associate { it.name to json(text(it.expr)) }),
            "variants" to JsonArray(AcceptanceSampling.variants(t).map { variant(it, full, rng) }),
        )
    }

    /** Written out here: [Expr.toString] of the shipped classes is the data class form, `Param(name=ex)`. */
    private fun text(e: Expr): String = when (e) {
        is Expr.Const -> e.value.toString()
        is Expr.Param -> e.name
        is Expr.Neg -> "(-${text(e.a)})"
        is Expr.Sqrt -> "sqrt(${text(e.a)})"
        is Expr.Bin -> "(${text(e.a)} ${e.op} ${text(e.b)})"
    }

    private fun variant(m: ConstraintModel, full: Boolean, rng: Random): JsonElement {
        val ids = m.template.techniques.map { it.id }
        // The default sizes of the large hole plates do not fit on the plate, so a random part that can exist is not found for
        // them. The models are linear (the checker verifies it), so the sizes do not matter for the rank.
        val truth = if (full) AcceptanceSampling.randomTruth(m, rng)
        else AcceptanceSampling.fullParameters(m, DoubleArray(m.n) { m.parameters[it].prior.mean * (0.4 + 2.1 * rng.nextDouble()) })
        val sets = buildList {
            add(emptyList())
            add(ids)
            if (full) ids.forEach { add(ids - it) }
            repeat(if (full) 60 else 3) {
                val some = ids.shuffled(rng).take(1 + rng.nextInt(ids.size))
                add(if (it % 3 == 0) some + some.first() else some) // one reading taken twice
            }
        }
        return obj(
            "active" to JsonArray(m.activeAssumptions.map { json(it.id) }), "effective" to JsonArray(m.parameters.map { json(it.name) }),
            "truth" to JsonObject(truth.mapValues { json(it.value) }), "sets" to JsonArray(sets.map { readings(m, it, truth, rng) }),
        )
    }

    private fun readings(m: ConstraintModel, techniques: List<String>, truth: Map<String, Double>, rng: Random): JsonElement {
        val taken = techniques.mapIndexed { i, tid ->
            val u: Uncertainty = SigmaProfile().uncertaintyFor(m.template.technique(tid)!!)
            AcceptanceSampling.reading(m, tid, truth, "r$i", u, u.standard * rng.nextGaussian())
        }
        val a = m.analyse(taken)
        check(a.ignored.isEmpty()) { "${m.template.id}: ${a.ignored}" }
        fun names(l: List<String>) = JsonArray(l.map { json(it) })
        return obj(
            "techniques" to names(techniques), "values" to json(DoubleArray(taken.size) { taken[it].valueMm }),
            "sigmas" to json(DoubleArray(taken.size) { taken[it].uncertainty.standard }),
            "rank" to json(a.rank), "dof" to json(a.dof), "redundancy" to json(a.redundancy), "nonGeneric" to json(a.nonGeneric),
            "determined" to names(a.parameters.filter(ParameterState::isDetermined).map { it.name }),
            "determinedOutputs" to names(a.outputs.filter { it.determined }.map { it.name }),
            "critical" to JsonArray(a.readings.map { json(it.critical) }),
            "redundancyNumbers" to json(DoubleArray(a.m) { a.readings[it].redundancyNumber }),
            "theta" to json(a.thetaHat.toDoubleArray()), "chiSquare" to json(a.chiSquare?.value ?: 0.0),
            "posteriorSigmas" to json(DoubleArray(a.n) { kotlin.math.sqrt(a.posteriorCovariance[it][it]) }),
        )
    }

    private fun obj(vararg e: Pair<String, JsonElement>) = JsonObject(mapOf(*e))
    private fun json(x: String?) = JsonPrimitive(x)
    private fun json(x: Number?) = JsonPrimitive(x)
    private fun json(x: Boolean) = JsonPrimitive(x)
    private fun json(x: DoubleArray) = JsonArray(x.map { check(it.isFinite()) { "not finite" }; JsonPrimitive(it) })
}
