package io.github.bearyjd.metrologie.engine.planner

import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.CaptureHint
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactGeometry
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Dependency
import io.github.bearyjd.metrologie.core.model.DependencyKind
import io.github.bearyjd.metrologie.core.model.FeatureId
import io.github.bearyjd.metrologie.core.model.FrameRef
import io.github.bearyjd.metrologie.core.model.FunctionalRef
import io.github.bearyjd.metrologie.core.model.InstrumentRec
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.Instructions
import io.github.bearyjd.metrologie.core.model.MeasuredQuantity
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ParamRef
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanRole
import io.github.bearyjd.metrologie.core.model.PlanSnapshot
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.PlannedMeasurement
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.ScoreBreakdown
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.TechniqueRef
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.PivotedQr
import io.github.bearyjd.metrologie.engine.constraints.Analysis
import io.github.bearyjd.metrologie.engine.constraints.GrossErrorCheck
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.TechniqueDef
import io.github.bearyjd.metrologie.engine.constraints.analyse
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The measurement planner (MEASUREMENT_PLANNER sections 4-6, GUIDED_METROLOGY sections 2-4 and 9).
 *
 * Pure and deterministic: [plan] depends only on its [PlanInput]; ties are broken by template declaration order.
 * Call it again after every reading, confirmation, assumption toggle or decision; the stable [PlanItemId]s let the
 * viewfinder keep its place.
 *
 * Ranking is staged (MEASUREMENT_PLANNER 6.3), all stages computed by simulating the plan one reading at a time:
 * 1. rank-increasing single-parameter readings (stock dimensions, a hole diameter);
 * 2. other rank-increasing readings, scored by interpretability-adjusted information gain per effort, with a
 *    jaw-mode switch penalty in the effort;
 * 3. one test per active, untested assumption;
 * 4. redundancy checks that lift readings above the redundancy threshold;
 * 5. refinements toward declared accuracy targets (only if targets are given);
 * 6. extra checks, only where the readings of the earlier stages leave a wrong reading too likely to go unnoticed
 *    (AC-09) and at most [PlannerOptions.maxExtraChecks] more are enough. Otherwise [PlanResult.weakerCheck] is set.
 *
 * Rank and "determined" come from readings plus assumptions only. Priors enter the information-gain numbers only.
 */
public object MeasurementPlanner {
    /** Recorded in every snapshot (I-19). */
    public const val VERSION: String = "planner-0.2"

    /** Produces the plan for [input]. */
    public fun plan(input: PlanInput): PlanResult = Run(input).execute()
}

private const val DET_TOL = 1e-9
private const val RANK_GAIN_EPS = 1e-6

/** Swapping extra checks gained less than half a point in the simulation, so it is only tried this close to the target. ASSUMED; it saves time on large plates. */
private const val SWAP_REACH = 0.01

/** A prior up to this multiple of the caliper range is still asked (it may be a loose guess); beyond it the part cannot be measured. */
private const val UNDETERMINED_RANGE_SLACK = 1.25

internal class Cand(
    val t: TechniqueDef, val order: Int, val id: PlanItemId, val value: Double, val g: DoubleArray, val az: DoubleArray,
    val sigma: Double, val unc: Uncertainty, val touched: List<Int>,
)

internal class Sim(val rank: Int, val nullBasis: Matrix, val nullFrac: DoubleArray, val sigmaZ: Matrix, val gramInv: Matrix?)

internal class Step(
    val c: Cand, val stage: Int, val role: PlanRole, val rankGain: Double, val infoGain: Double, val goalGain: Double,
    val interp: Double, val cost: Double, val score: Double, val switched: Boolean, val dofBefore: Int, val undetermined: Set<Int>,
    val newRedundancy: Double?, val detection: Double?, val predictedSigma: Double, val coverage: Double, val raisedTechniques: List<String>,
    val pinned: Boolean,
)

internal class Run(val input: PlanInput) {
    val model = input.model
    val o = input.options
    val n = model.n
    val s0 = model.priorSigmas()
    val tmpl = model.template
    val instId = model.instance.id

    fun id(t: TechniqueDef): PlanItemId = PlanItemId.stable(
        tmpl.hash, FeatureId(t.feature), t.id, t.expr.params().sorted().map { ParamRef(instId, it) },
    )

    val ids: Map<String, PlanItemId> = tmpl.techniques.associate { it.id to id(it) }
    val byItemId: Map<PlanItemId, TechniqueDef> = tmpl.techniques.associateBy { ids.getValue(it.id) }

    // ---- decisions
    val waivedTech: Set<String>
    val pinnedTech: String?

    init {
        val last = LinkedHashMap<PlanItemId, PlanDecisionKind>()
        var pin: PlanItemId? = null
        for (d in input.decisions) {
            if (d.kind == PlanDecisionKind.PIN_NEXT) pin = d.planItemId else last[d.planItemId] = d.kind
        }
        waivedTech = last.filter { it.value == PlanDecisionKind.WAIVE }.keys.mapNotNull { byItemId[it]?.id }.toSet()
        pinnedTech = pin?.let { byItemId[it]?.id }
    }

    val excluded: Set<MeasurementId> = o.estimator.excluded +
        input.readings.filter { it.techniqueId in waivedTech }.map { it.id }

    val analysis: Analysis = model.analyse(input.readings, o.estimator.copy(excluded = excluded))
    val theta: DoubleArray = analysis.thetaHat.toDoubleArray()
    val diag = analysis.readings.associateBy { it.id }

    // ---- readings by technique
    val live = input.readings.filter { it.confirmation != Confirmation.REJECTED && it.confirmation != Confirmation.SUPERSEDED && tmpl.technique(it.techniqueId) != null }
    val accepted = live.filter { it.confirmation.isAccepted && it.id !in excluded }
    val proposed = live.filter { it.confirmation == Confirmation.PROPOSED && it.id !in excluded }
    val capturedTech: List<String> = (accepted + proposed).map { it.techniqueId }.distinct().filter { it !in waivedTech }
    val waivedWithReadings = live.filter { it.techniqueId in waivedTech }.map { it.techniqueId }.distinct()

    fun whitenedRow(t: TechniqueDef, sigma: Double): DoubleArray {
        val g = model.linearise(t.id, theta).gradient
        return DoubleArray(n) { g[it] * s0[it] / sigma }
    }

    fun sim(rows: List<DoubleArray>): Sim {
        if (rows.isEmpty()) return Sim(0, Matrix.identity(n), DoubleArray(n) { 1.0 }, Matrix.identity(n), null)
        val jw = Matrix(rows.size, n, DoubleArray(rows.size * n) { rows[it / n][it % n] })
        val qr = PivotedQr.decompose(jw, o.estimator.rankTolerance)
        val nb = qr.nullSpace()
        val frac = DoubleArray(n) { i -> var s = 0.0; for (k in 0 until nb.cols) s += nb[i, k] * nb[i, k]; s.coerceIn(0.0, 1.0) }
        val gram = Matrix.zeros(n, n)
        for (r in rows) for (a in 0 until n) if (r[a] != 0.0) for (b in 0 until n) gram[a, b] += r[a] * r[b]
        val f = gram.copy()
        for (i in 0 until n) f[i, i] += 1.0
        val sigmaZ = f.inverse()
        val gi = if (qr.rank == n) runCatching { gram.inverse() }.getOrNull() else null
        return Sim(qr.rank, nb, frac, sigmaZ, gi)
    }

    fun quad(m: Matrix, a: DoubleArray): Double {
        var s = 0.0
        for (i in 0 until n) { if (a[i] == 0.0) continue; var t = 0.0; for (j in 0 until n) t += m[i, j] * a[j]; s += a[i] * t }
        return s
    }

    fun mulVec(m: Matrix, a: DoubleArray) = DoubleArray(n) { i -> var t = 0.0; for (j in 0 until n) t += m[i, j] * a[j]; t }
    fun dot(a: DoubleArray, b: DoubleArray): Double { var s = 0.0; for (i in a.indices) s += a[i] * b[i]; return s }

    fun feasible(t: TechniqueDef, value: Double): Boolean {
        val inv = o.inventory
        when (t.jaw) {
            ContactMode.INSIDE -> if (!inv.hasInsideJaws) return false
            ContactMode.DEPTH -> if (!inv.hasDepthRod) return false
            ContactMode.STEP -> if (!inv.hasStepMode) return false
            else -> {}
        }
        // A size that is only a prior (a typed phone length, a template default) is a guess, not a measurement: a guess just
        // over the range must not silently remove the reading that would settle it. Range excludes a technique once the size
        // is determined, or when even the guess is far beyond the range (UNDETERMINED_RANGE_SLACK): that part cannot be taken.
        val range = t.range?.let { model.linearise(it, theta).value }
        val determinedSize = t.range?.params()?.all { analysis.isDetermined(it) } ?: true
        if (range != null && range > inv.rangeMm * (if (determinedSize) 1.0 else UNDETERMINED_RANGE_SLACK)) return false
        val open = t.minOpening?.let { model.linearise(it, theta).value }
        if (open != null && open < inv.minInsideOpeningMm) return false
        return value.isFinite()
    }

    val cands: List<Cand> = tmpl.techniques.mapIndexedNotNull { order, t ->
        val lin = model.linearise(t.id, theta)
        if (!lin.gradient.all { it.isFinite() } || !feasible(t, lin.value)) return@mapIndexedNotNull null
        val unc = o.sigmaProfile.uncertaintyFor(t)
        Cand(
            t, order, ids.getValue(t.id), lin.value, lin.gradient, DoubleArray(n) { lin.gradient[it] * s0[it] }, unc.standard, unc,
            lin.gradient.indices.filter { abs(lin.gradient[it]) > 1e-12 },
        )
    }
    val candById = cands.associateBy { it.t.id }

    // ---- targets: unmet outputs and their z-space gradients
    val targetOutputs = analysis.outputs.filter { it.meetsTarget == false }.mapNotNull { out ->
        val od = tmpl.outputs.first { it.name == out.name }
        val lin = model.linearise(od.expr, theta)
        Triple(out.name, DoubleArray(n) { lin.gradient[it] * s0[it] }, o.estimator.outputTargetsMm.getValue(out.name))
    }

    fun infoGain(c: Cand, s: Sim): Double = 0.5 * ln(1.0 + quad(s.sigmaZ, c.az) / (c.sigma * c.sigma))

    fun goalGain(c: Cand, s: Sim): Double {
        if (targetOutputs.isEmpty()) return 0.0
        val sa = mulVec(s.sigmaZ, c.az)
        val den = c.sigma * c.sigma + dot(c.az, sa)
        var gain = 0.0
        for ((_, gz, _) in targetOutputs) {
            val v = quad(s.sigmaZ, gz)
            val red = dot(gz, sa).let { it * it } / den
            if (v > red && v > 0.0) gain += 0.5 * ln(v / (v - red))
        }
        return gain
    }

    val testTechs: Map<String, String> = analysis.assumptions.filter { it.active && it.status == AssumptionTestStatus.UNTESTED }
        .flatMap { r -> tmpl.assumptions.first { it.id == r.id }.testTechniques.map { it to r.id } }.toMap()
    val allTestTechs: Set<String> = model.activeAssumptions.flatMap { it.testTechniques }.toSet()

    fun execute(): PlanResult {
        val sel = select()
        return assemble(sel.steps, sel.unreachable, sel.finalDof, sel.weakerCheck ?: if (weakerWithoutOpenReadings(sel)) WeakerCheck.EXTRA_CHECKS_OPEN else null)
    }

    /**
     * [sel] counts an unconfirmed reading and a pinned item as taken, because it plans what to ask next. The warning must not rest on
     * them: neither the analysis nor an export uses such a reading yet. So a plan that looks good enough is judged again without them.
     */
    private fun weakerWithoutOpenReadings(sel: Selection): Boolean {
        val pinOpen = pinnedTech?.takeIf { t -> accepted.none { it.techniqueId == t } && (sel.steps.any { it.pinned } || proposed.any { it.techniqueId == t }) }
        val open = (proposed.map { it.techniqueId } + listOfNotNull(pinOpen)).distinct()
        if (open.isEmpty()) return false
        val unpinned = input.decisions.filter { it.kind != PlanDecisionKind.PIN_NEXT }
        val fresh = Run(input.copy(readings = input.readings.filter { it.confirmation != Confirmation.PROPOSED }, decisions = unpinned)).select()
        if (fresh.weakerCheck != null) return true
        if (analysis.dof > 0) return false
        // The fresh plan can be good enough thanks to an ordinary check that is not in the user's queue. So the queue must be good enough
        // without the open readings too, unless they are ordinary checks themselves: those do not warn while they are open. After other
        // readings the planner may count a pinned extra check as an ordinary one; on a part that needs extra checks it is still judged.
        val rest = (sel.steps + sel.later).filter { !it.pinned }.map { it.c }
        val rows = accepted.map { whitenedRow(tmpl.technique(it.techniqueId)!!, it.uncertainty.standard) } + rest.map { whitened(it) }
        val p = sim(rows).gramInv
        if (p != null && CheckSet(p, rows, accepted.map { it.uncertainty.standard } + rest.map { it.sigma }).enough()) return false
        if (!(fresh.steps + fresh.later).map { it.c.t.id }.containsAll(open)) return true
        return pinOpen != null && Run(input.copy(readings = emptyList(), decisions = unpinned)).select().steps.any { it.stage == 6 }
    }

    private class Selection(val steps: List<Step>, val later: List<Step>, val unreachable: List<String>, val finalDof: Int, val weakerCheck: WeakerCheck?)

    /** Chooses the readings to ask for, one stage after the other. */
    private fun select(): Selection {
        val rows = ArrayList<DoubleArray>()
        val rowTech = ArrayList<String>()
        val rowSigma = ArrayList<Double>()
        var mode: ContactMode? = null
        for (r in accepted + proposed) {
            val t = tmpl.technique(r.techniqueId)!!
            rows += whitenedRow(t, r.uncertainty.standard)
            rowTech += r.techniqueId
            rowSigma += r.uncertainty.standard
        }
        (accepted + proposed).lastOrNull()?.let { mode = tmpl.technique(it.techniqueId)!!.jaw }

        val remaining = cands.filter { it.t.id !in capturedTech && it.t.id !in waivedTech && it.t.id !in waivedWithReadings }.toMutableList()
        val steps = ArrayList<Step>()
        // Checks beyond maxChecks: today's plan leaves them out and a later plan asks for them, but the judgement below needs them.
        val later = ArrayList<Step>()
        var beyondCap = false
        val plannedTests = HashSet<String>()
        var checks = 0
        var refinements = 0
        var s = sim(rows)

        while (remaining.isNotEmpty()) {
            val dof = n - s.rank
            val evals = ArrayList<Step>()
            // Redundancy precomputation for dof == 0.
            val p = s.gramInv
            val pw = if (dof == 0 && p != null) rows.map { mulVec(p, it) } else emptyList()
            val h = if (pw.isNotEmpty()) rows.indices.map { dot(rows[it], pw[it]) } else emptyList()
            val undetermined = (0 until n).filter { s.nullFrac[it] > DET_TOL }.toSet()
            for (c in remaining) {
                val nrm = sqrt(dot(c.az, c.az))
                val rankGain = if (dof > 0 && nrm > 0.0) {
                    var f = 0.0
                    for (k in 0 until s.nullBasis.cols) { var d = 0.0; for (i in 0 until n) d += s.nullBasis[i, k] * c.az[i] / nrm; f += d * d }
                    sqrt(f)
                } else 0.0
                val increasing = rankGain > RANK_GAIN_EPS
                val q = c.touched.count { it in undetermined }
                val interp = if (q <= 1) 1.0 else 1.0 / q
                val ig = infoGain(c, s)
                val gg = goalGain(c, s)
                val switched = mode != null && c.t.jaw != mode
                val cost = o.costs.perReading + (if (switched) o.costs.modeSwitch else 0.0) + c.t.riskWeight * o.costs.riskScale + o.costs.handling
                val pinned = c.t.id == pinnedTech
                val a = DoubleArray(n) { c.az[it] / c.sigma }
                var coverage = 0.0
                var newRed: Double? = null
                var detection: Double? = null
                var predicted = sqrt(quad(s.sigmaZ, c.az).coerceAtLeast(0.0))
                var raised = emptyList<String>()
                if (dof == 0 && p != null && !increasing) {
                    val pa = mulVec(p, a)
                    val den = 1.0 + dot(a, pa)
                    val thr = o.estimator.redundancyThreshold
                    val rs = ArrayList<String>()
                    for (i in rows.indices) {
                        val r0 = 1.0 - h[i]
                        val r1 = 1.0 - (h[i] - dot(pw[i], a).let { it * it } / den)
                        val d = minOf(thr, r1) - minOf(thr, r0)
                        if (d > 1e-12) { coverage += d; rs += rowTech[i] }
                    }
                    raised = rs.distinct()
                    newRed = 1.0 / den
                    detection = o.estimator.detectionLambda * c.sigma * sqrt(den)
                    predicted = c.sigma * sqrt(dot(a, pa))
                }
                val stage: Int
                val role: PlanRole
                when {
                    increasing && dof > 0 && c.touched.size == 1 -> { stage = 1; role = PlanRole.REQUIRED }
                    increasing -> { stage = 2; role = PlanRole.REQUIRED }
                    c.t.id in testTechs && c.t.id !in plannedTests && testTechs[c.t.id] !in plannedTests -> { stage = 3; role = PlanRole.ASSUMPTION_TEST }
                    gg > 1e-9 && dof == 0 && targetOutputs.isNotEmpty() -> { stage = 5; role = PlanRole.REFINEMENT }
                    else -> { stage = 4; role = if (c.t.id in allTestTechs) PlanRole.ASSUMPTION_TEST else PlanRole.CHECK }
                }
                val score = when (stage) {
                    4 -> (coverage + 0.01 * ig) / cost
                    else -> ((if (increasing) o.rankWeight else 0.0) + ig + gg) * interp / cost
                }
                evals += Step(c, stage, role, rankGain, ig, gg, interp, cost, score, switched, dof, undetermined, newRed, detection, predicted, coverage, raised, pinned)
            }
            // Admissible candidates by stage rules.
            val admissible = evals.filter { e ->
                when {
                    e.pinned -> true
                    dof > 0 -> e.stage <= 2
                    e.stage == 3 -> true
                    e.stage == 4 -> (beyondCap || checks < o.maxChecks) && e.coverage > 1e-9
                    e.stage == 5 -> refinements < o.maxRefinements
                    else -> false
                }
            }
            if (admissible.isEmpty()) {
                if (beyondCap || o.maxChecks == 0 || o.maxExtraChecks == 0 || evals.none { it.stage == 4 && it.coverage > 1e-9 }) break
                beyondCap = true
                continue
            }
            val minStage = admissible.minOf { if (it.pinned) 0 else it.stage }
            val pool = admissible.filter { (if (it.pinned) 0 else it.stage) == minStage }
            var best = pool.maxWithOrNull(compareBy<Step> { it.score }.thenBy { -it.c.order })!!
            if (steps.isEmpty() && !beyondCap && !best.pinned) {
                val prev = input.previousNext?.let { pid -> pool.firstOrNull { it.c.id == pid } }
                if (prev != null && prev.stage == best.stage && prev.score * (1.0 + o.hysteresis) >= best.score) best = prev
            }
            if (beyondCap) later += best else steps += best
            when (best.stage) {
                3 -> { plannedTests += best.c.t.id; testTechs[best.c.t.id]?.let { plannedTests += it } }
                4 -> checks++
                5 -> refinements++
            }
            rows += DoubleArray(n) { best.c.az[it] / best.c.sigma }
            rowTech += best.c.t.id
            rowSigma += best.c.sigma
            mode = best.c.t.jaw
            remaining.remove(best.c)
            s = sim(rows)
        }
        val finalDof = n - s.rank
        val unreachable = if (finalDof > 0) (0 until n).filter { s.nullFrac[it] > DET_TOL }.map { model.parameters[it].name } else emptyList()
        var weaker: WeakerCheck? = null
        val start = s.gramInv
        if (finalDof == 0) {
            val planned = start?.let { CheckSet(it, rows, rowSigma) }
            if (planned == null || !planned.enough()) {
                val extra = if (planned == null || o.maxChecks == 0) null else extraChecks(planned, remaining, mode)
                if (extra == null) weaker = WeakerCheck.NOT_PRACTICAL
                else {
                    if (later.isEmpty()) steps += extra
                    if (analysis.dof == 0) weaker = WeakerCheck.EXTRA_CHECKS_OPEN
                }
            }
        }
        return Selection(steps, later, unreachable, finalDof, weaker)
    }

    // ------------------------------------------------------------------ extra checks (stage 6)

    /** Readings that determine the model, as the consistency test sees them. [p] is the inverse of the Gram matrix of [rows]. */
    inner class CheckSet(val p: Matrix, val rows: List<DoubleArray>, val sigma: List<Double>) {
        private val pRows = rows.map { mulVec(p, it) }
        private val redundancy = DoubleArray(rows.size) { 1.0 - dot(rows[it], pRows[it]) }

        /** Number of different residual tests, as in `RowAnalysis.distinctTests`. */
        private val distinctTests: Int = run {
            val kept = ArrayList<Int>()
            for (i in rows.indices) if (redundancy[i] > GrossErrorCheck.CHECKED &&
                kept.none { k -> abs(dot(rows[k], pRows[i])) >= (1.0 - 1e-7) * sqrt(redundancy[i] * redundancy[k]) }) kept += i
            kept.size
        }

        val flagProbability: Double = GrossErrorCheck.flagProbability(redundancy, sigma.toDoubleArray(), distinctTests, o.estimator) ?: 0.0
        fun enough(): Boolean = flagProbability >= o.estimator.grossErrorTarget

        /** Variance of what the readings say [a] should be, in units of the candidate's own variance. */
        fun variance(a: DoubleArray): Double = dot(a, mulVec(p, a))

        /** The flag probability after adding [c], with one more distinct test (exact count only once the reading is in the set). */
        fun flagProbabilityWith(c: Cand): Double {
            val a = whitened(c)
            val den = 1.0 + variance(a)
            val r = DoubleArray(rows.size + 1) { i -> if (i < rows.size) redundancy[i] + dot(pRows[i], a).let { it * it } / den else 1.0 / den }
            val s = DoubleArray(rows.size + 1) { i -> if (i < rows.size) sigma[i] else c.sigma }
            return GrossErrorCheck.flagProbability(r, s, distinctTests + 1, o.estimator) ?: 0.0
        }

        fun plus(c: Cand): CheckSet {
            val a = whitened(c)
            val pa = mulVec(p, a)
            val den = 1.0 + dot(a, pa)
            val next = Matrix.zeros(n, n)
            for (i in 0 until n) for (j in 0 until n) next[i, j] = p[i, j] - pa[i] * pa[j] / den
            return CheckSet(next, rows + a, sigma + c.sigma)
        }
    }

    private fun whitened(c: Cand) = DoubleArray(n) { c.az[it] / c.sigma }

    /**
     * The extra checks that make [from] strong enough, or null if [PlannerOptions.maxExtraChecks] are not enough. One check
     * at a time: add the technique that raises the flag probability most, then, if that ends just short, swap single choices
     * while that helps. Techniques already read are not repeated: in the simulation repeats mostly helped less
     * (MEASUREMENT_PLANNER section 13), and one plan item holds one reading.
     */
    private fun extraChecks(from: CheckSet, candidates: List<Cand>, lastMode: ContactMode?): List<Step>? {
        var chosen = emptyList<Cand>()
        var set = from
        while (!set.enough()) {
            if (chosen.size >= o.maxExtraChecks || chosen.size == candidates.size) return null
            val more = bestAddition(set, candidates, chosen)
            chosen = chosen + more
            set = set.plus(more)
            var improved = chosen.size > 1 && set.flagProbability > o.estimator.grossErrorTarget - SWAP_REACH
            while (improved && !set.enough()) {
                improved = false
                for (i in chosen.indices) {
                    val rest = chosen.filterIndexed { k, _ -> k != i }
                    val without = rest.fold(from) { cs, c -> cs.plus(c) }
                    val c = bestAddition(without, candidates, rest)
                    val swapped = without.plus(c)
                    if (swapped.flagProbability > set.flagProbability + 1e-9) { chosen = rest + c; set = swapped; improved = true }
                }
            }
        }
        return describe(from, chosen, lastMode)
    }

    private fun bestAddition(set: CheckSet, candidates: List<Cand>, taken: List<Cand>): Cand =
        candidates.filter { it !in taken }.maxWithOrNull(compareBy<Cand> { set.flagProbabilityWith(it) }.thenBy { -it.order })!!

    private fun describe(from: CheckSet, chosen: List<Cand>, lastMode: ContactMode?): List<Step> {
        var set = from
        var mode = lastMode
        return chosen.map { c ->
            val v = set.variance(whitened(c))
            val switched = mode != null && c.t.jaw != mode
            set = set.plus(c)
            mode = c.t.jaw
            Step(
                c, stage = 6, role = PlanRole.CHECK, rankGain = 0.0, infoGain = 0.5 * ln(1.0 + v), goalGain = 0.0, interp = 1.0,
                cost = o.costs.perReading + (if (switched) o.costs.modeSwitch else 0.0) + c.t.riskWeight * o.costs.riskScale + o.costs.handling, score = 0.0,
                switched = switched, dofBefore = 0, undetermined = emptySet(), newRedundancy = 1.0 / (1.0 + v),
                detection = o.estimator.detectionLambda * c.sigma * sqrt(1.0 + v), predictedSigma = c.sigma * sqrt(v), coverage = 0.0, raisedTechniques = emptyList(), pinned = false,
            )
        }
    }

    // ------------------------------------------------------------------ assembly

    fun roleOfCaptured(): Map<String, PlanRole> {
        val roles = LinkedHashMap<String, PlanRole>()
        val rows = ArrayList<DoubleArray>()
        var rank = 0
        for (r in accepted) {
            val t = tmpl.technique(r.techniqueId)!!
            rows += whitenedRow(t, r.uncertainty.standard)
            val jw = Matrix(rows.size, n, DoubleArray(rows.size * n) { rows[it / n][it % n] })
            val nr = PivotedQr.decompose(jw, o.estimator.rankTolerance).rank
            if (t.id !in roles) roles[t.id] = if (nr > rank) PlanRole.REQUIRED else if (t.id in allTestTechs) PlanRole.ASSUMPTION_TEST else PlanRole.CHECK
            rank = nr
        }
        val full = if (rows.isEmpty()) 0 else PivotedQr.decompose(Matrix(rows.size, n, DoubleArray(rows.size * n) { rows[it / n][it % n] }), o.estimator.rankTolerance).rank
        for (r in proposed) {
            val t = tmpl.technique(r.techniqueId)!!
            if (t.id in roles) continue
            val all = rows + whitenedRow(t, r.uncertainty.standard)
            val nr = PivotedQr.decompose(Matrix(all.size, n, DoubleArray(all.size * n) { all[it / n][it % n] }), o.estimator.rankTolerance).rank
            roles[t.id] = if (nr > full) PlanRole.REQUIRED else if (t.id in allTestTechs) PlanRole.ASSUMPTION_TEST else PlanRole.CHECK
        }
        return roles
    }

    val strategies by lazy { Alternatives(this) }

    fun assemble(steps: List<Step>, unreachable: List<String>, finalDof: Int, weakerCheck: WeakerCheck?): PlanResult {
        val roles = roleOfCaptured()
        val flaggedIds = analysis.readings.filter { it.flagged }.map { it.id }.toSet()
        val items = ArrayList<PlannedMeasurement>()
        val explanations = LinkedHashMap<PlanItemId, String>()
        val predicted = LinkedHashMap<PlanItemId, Double>()
        val detection = LinkedHashMap<PlanItemId, Double>()
        val undeterminedAt = HashMap<PlanItemId, Set<Int>>()

        fun measurementIds(tid: String) = live.filter { it.techniqueId == tid }.map { it.id }

        fun build(
            t: TechniqueDef, role: PlanRole, status: PlanStatus, score: ScoreBreakdown, priority: Double, explain: String,
            expectedSigma: Uncertainty, value: Double, grad: DoubleArray, next: Boolean, switchFrom: ContactMode?,
        ): PlannedMeasurement {
            val inst = instructionsFor(t, explain, switchFrom)
            val rowMap = LinkedHashMap<String, Double>()
            for (k in grad.indices) if (abs(grad[k]) > 1e-12) rowMap[model.parameters[k].name] = grad[k]
            return PlannedMeasurement(
                id = ids.getValue(t.id), featureId = FeatureId(t.feature), role = role, quantity = MeasuredQuantity.LENGTH,
                technique = TechniqueRef(t.id, t.jaw, listOf(t.contactA, t.contactB)),
                targets = t.expr.params().sorted().map { ParamRef(instId, it) },
                geometry = ContactGeometry(FrameRef.Part(model.instance.partFrame ?: instId)),
                modelExpr = FunctionalRef(Sha256.hex(t.expr.toString().encodeToByteArray()).substring(0, 16), rowMap),
                instrument = InstrumentRec(
                    InstrumentType.CALIPER, t.jaw, t.range?.let { model.linearise(it, theta).value }, t.minOpening?.let { model.linearise(it, theta).value },
                    whyInstrument(t),
                ),
                expected = Quantity.mmApprox(value), expectedUncertainty = expectedSigma, measurementIds = measurementIds(t.id),
                priority = priority, score = score, status = status, instructions = inst, capture = CaptureHint.BUTTON,
            )
        }

        // Captured items first, in capture order, then waived-without-readings, then the queue.
        for (tid in capturedTech + waivedWithReadings) {
            val t = tmpl.technique(tid)!!
            val lin = model.linearise(tid, theta)
            val mine = measurementIds(tid)
            val status = when {
                tid in waivedTech -> PlanStatus.WAIVED
                mine.any { it in flaggedIds } -> PlanStatus.CONFLICT
                accepted.any { it.techniqueId == tid } -> PlanStatus.CONFIRMED
                else -> PlanStatus.CAPTURED
            }
            val role = roles[tid] ?: if (tid in allTestTechs) PlanRole.ASSUMPTION_TEST else PlanRole.CHECK
            val red = mine.mapNotNull { diag[it]?.redundancyNumber }.minOrNull()
            val explain = explainCaptured(t, status, role, mine, red)
            val unc = live.first { it.techniqueId == tid }.uncertainty
            items += build(t, role, status, ScoreBreakdown(if (role == PlanRole.REQUIRED) 1.0 else 0.0, 0.0, 0.0, 1.0, 0.0, red), 0.0, explain, unc, lin.value, lin.gradient, false, null)
            explanations[ids.getValue(tid)] = explain
            analysis.readings.firstOrNull { it.id in mine }?.let { predicted[ids.getValue(tid)] = it.sigmaMm }
        }
        for (tid in waivedTech.filter { it !in waivedWithReadings }) {
            val c = candById[tid] ?: continue
            val explain = "Waived by decision: not planned, not counted in rank or completeness."
            items += build(c.t, if (c.t.id in allTestTechs) PlanRole.ASSUMPTION_TEST else PlanRole.CHECK, PlanStatus.WAIVED,
                ScoreBreakdown(0.0, 0.0, 0.0, 1.0, 0.0), 0.0, explain, c.unc, c.value, c.g, false, null)
            explanations[c.id] = explain
        }
        val queue = ArrayList<PlannedMeasurement>()
        var prevMode: ContactMode? = (accepted + proposed).lastOrNull()?.let { tmpl.technique(it.techniqueId)!!.jaw }
        for ((idx, st) in steps.withIndex()) {
            val c = st.c
            val explain = explainStep(st, steps, idx)
            val item = build(
                c.t, st.role, if (idx == 0) PlanStatus.ACTIVE else PlanStatus.PENDING,
                ScoreBreakdown(st.rankGain, st.infoGain, st.goalGain, st.interp, st.cost, st.newRedundancy), (steps.size - idx).toDouble(), explain,
                c.unc, c.value, c.g, idx == 0, prevMode,
            )
            prevMode = c.t.jaw
            queue += item
            explanations[c.id] = explain
            predicted[c.id] = st.predictedSigma
            st.detection?.let { detection[c.id] = it }
            undeterminedAt[c.id] = st.undetermined
        }
        // Dependencies and alternatives on queue items.
        val singleParam = (items + queue).filter { pm -> candById[pm.technique.id]?.touched?.size == 1 }
        val finalQueue = queue.map { pm ->
            val c = candById.getValue(pm.technique.id)
            val und = undeterminedAt[pm.id] ?: emptySet()
            val deps = ArrayList<Dependency>()
            for (pidx in c.touched) {
                val owner = singleParam.firstOrNull { other ->
                    other.id != pm.id && candById[other.technique.id]!!.touched == listOf(pidx)
                } ?: continue
                if (pidx in und && und.intersect(c.touched.toSet()).size == 1) continue
                deps += Dependency(owner.id, if (pidx in und) DependencyKind.HARD else DependencyKind.SOFT)
            }
            val alts = if (o.computeAlternatives) strategies.forItem(c) else emptyList()
            pm.copy(dependencies = deps, alternatives = alts)
        }
        val allItems = items + finalQueue
        val next = finalQueue.firstOrNull()

        val conflicts = buildConflicts()
        val completeness = buildCompleteness(allItems, conflicts)
        val inferred = analysis.outputs
        val modeStrip = ArrayList<ModeGroup>()
        for (pm in finalQueue) {
            val j = pm.technique.jawMode
            if (modeStrip.isNotEmpty() && modeStrip.last().jaw == j) modeStrip[modeStrip.size - 1] = ModeGroup(j, modeStrip.last().count + 1) else modeStrip += ModeGroup(j, 1)
        }
        val snapText = buildString {
            append(tmpl.hash).append('|').append(MeasurementPlanner.VERSION)
            input.readings.forEach { append('|').append(it.id.v).append(':').append(it.techniqueId).append(':').append(it.valueMm).append(':').append(it.confirmation) }
            model.assumptions.forEach { append("|a:").append(it.id.v).append(':').append(it.active).append(':').append(it.decision) }
            input.decisions.forEach { append("|d:").append(it.planItemId.v).append(':').append(it.kind) }
            append("|p:").append(input.previousNext?.v)
        }
        val snapshot = PlanSnapshot(
            id = input.snapshotId ?: ("ps-" + Sha256.hex(snapText.encodeToByteArray()).substring(0, 12)),
            templateHash = tmpl.hash, ledgerHeads = input.ledgerHeads, plannerVersion = MeasurementPlanner.VERSION,
            items = allItems, model = analysis.status, createdAt = input.createdAt,
        )
        return PlanResult(snapshot, analysis, next, finalQueue, explanations, predicted, detection, inferred, completeness, conflicts, modeStrip, unreachable, weakerCheck)
    }

    // ------------------------------------------------------------------ conflicts

    fun buildConflicts(): List<ConflictHint> {
        val out = ArrayList<ConflictHint>()
        for (a in analysis.assumptions.filter { it.status == AssumptionTestStatus.FAILED }) {
            val msg = if (a.relaxingResolvesConflict == true)
                "The test for assumption '${a.label}' failed and relaxing it makes the readings consistent: relax the assumption rather than retake. ${a.relaxHint}"
            else "The test for assumption '${a.label}' failed and relaxing it does not explain the disagreement: retake the suspect readings."
            out += ConflictHint(ConflictKind.ASSUMPTION_MISFIT, a.testReadings, a.id, null, msg)
        }
        if (analysis.suspects.isNotEmpty()) {
            val top = analysis.suspects.first()
            val topTech = tmpl.technique(top.techniqueId)!!
            val topRow = whitenedRow(topTech, top.let { analysis.readings.first { r -> r.id == it.id }.sigmaMm })
            val used = analysis.readings.map { it.techniqueId }.toSet()
            var best: Cand? = null
            var bestScore = 0.0
            val tn = sqrt(dot(topRow, topRow))
            for (c in cands) {
                if (c.t.id in used || c.t.id in waivedTech) continue
                val cn = sqrt(dot(c.az, c.az))
                if (cn == 0.0 || tn == 0.0) continue
                val sc = abs(dot(c.az, topRow)) / (cn * tn)
                if (sc > bestScore + 1e-12) { best = c; bestScore = sc }
            }
            val names = analysis.suspects.joinToString { "${it.techniqueId} (z=${fmt(it.standardisedResidual, 1)})" }
            out += ConflictHint(
                ConflictKind.SUSPECT_READING, analysis.suspects.map { it.id }, null, best?.t?.id,
                "Readings disagree by more than their uncertainty. Suspects, most suspect first: $names. " +
                    (best?.let { "A reading by '${it.t.label}' would help tell which one is wrong." } ?: "Retake the first suspect."),
            )
        }
        return out
    }

    // ------------------------------------------------------------------ completeness

    fun buildCompleteness(items: List<PlannedMeasurement>, conflicts: List<ConflictHint>): Completeness {
        val determined = analysis.parameters.filter { it.name in analysis.parameterNames }.count { it.isDetermined() }
        val tests = items.filter { it.role == PlanRole.CHECK || it.role == PlanRole.ASSUMPTION_TEST }
        val captured = tests.filter { it.status == PlanStatus.CONFIRMED || it.status == PlanStatus.CONFLICT }
        val passed = captured.count { it.status == PlanStatus.CONFIRMED } .let { if (analysis.consistent) it else 0 }
        val active = analysis.assumptions.filter { it.active }
        val withTarget = analysis.outputs.filter { it.meetsTarget != null }
        val n = analysis.n
        val lines = ArrayList<String>()
        lines += "determined $determined/$n (DOF ${analysis.dof})"
        lines += "verified ${passed}/${tests.size} checks passed (redundancy ${analysis.redundancy})"
        if (withTarget.isNotEmpty()) lines += "targets ${withTarget.count { it.meetsTarget == true }} of ${withTarget.size} outputs within target"
        if (analysis.anyPlaceholder) lines += "uncertainties are placeholders: uncalibrated instrument, no accuracy claim"
        return Completeness(
            parameters = n, rank = analysis.rank, dof = analysis.dof, determinedParameters = determined,
            determinedFraction = if (n == 0) 1.0 else determined.toDouble() / n, redundancy = analysis.redundancy,
            checksPlanned = tests.size, checksCaptured = captured.size, checksPassed = passed,
            openConflicts = items.count { it.status == PlanStatus.CONFLICT }, unconfirmed = items.count { it.status == PlanStatus.CAPTURED },
            waived = items.count { it.status == PlanStatus.WAIVED }, activeAssumptions = active.size,
            assumptionsPassed = active.count { it.status == AssumptionTestStatus.PASSED || it.status == AssumptionTestStatus.WAIVED },
            assumptionsFailed = active.count { it.status == AssumptionTestStatus.FAILED },
            outputsWithTarget = withTarget.size, outputsInTarget = withTarget.count { it.meetsTarget == true },
            status = analysis.status, verifiedBlockers = analysis.verifiedBlockers, lines = lines,
        )
    }

    // ------------------------------------------------------------------ text

    fun whyInstrument(t: TechniqueDef): String = when (t.jaw) {
        ContactMode.OUTSIDE -> "Outside jaws reach ${t.contactA} and ${t.contactB} from outside the material."
        ContactMode.INSIDE -> "Only the inside jaws can reach ${t.contactA} and ${t.contactB}, which face away from each other."
        ContactMode.DEPTH -> "The depth rod reaches ${t.contactB} from ${t.contactA}."
        ContactMode.STEP -> "Step mode spans ${t.contactA} and ${t.contactB} at different heights."
        else -> "Caliper reading."
    }

    fun jawName(j: ContactMode) = when (j) {
        ContactMode.OUTSIDE -> "Outside jaws"; ContactMode.INSIDE -> "Inside jaws"; ContactMode.DEPTH -> "Depth rod"
        ContactMode.STEP -> "Step mode"; else -> "Caliper"
    }

    fun instructionsFor(t: TechniqueDef, why: String, switchFrom: ContactMode?): Instructions {
        val title = "${jawName(t.jaw)}: ${t.label}"
        val sw = if (switchFrom != null && switchFrom != t.jaw) "Switch to the ${jawName(t.jaw).lowercase()} first. " else ""
        val body = sw + t.action
        val text = buildString {
            append(title).append(". ").append(body)
            t.cue?.let { append(' ').append(it) }
            t.caution?.let { append(" Caution: ").append(it) }
        }
        val hints = listOfNotNull(t.contactA, t.contactB, "why: $why")
        return Instructions(text, "$title. $body", hints)
    }

    fun explainCaptured(t: TechniqueDef, status: PlanStatus, role: PlanRole, ids: List<MeasurementId>, red: Double?): String {
        val d = ids.mapNotNull { diag[it] }.firstOrNull()
        val sb = StringBuilder("Captured ($status), role $role. ")
        if (d != null) {
            sb.append("Read ${fmt(d.valueMm, 3)} mm; the fit expects ${fmt(d.predictedMm, 3)} mm (residual ${fmt(d.residualMm, 3)} mm). ")
            sb.append(if (d.critical) "Redundancy number ${fmt(d.redundancyNumber, 2)}: critical, nothing checks it yet." else "Redundancy number ${fmt(d.redundancyNumber, 2)}.")
            if (d.flagged) sb.append(" Flagged: it disagrees with the other readings (z=${fmt(d.standardisedResidual ?: 0.0, 1)}).")
        } else sb.append("Not counted yet (unconfirmed, waived or excluded).")
        return sb.toString()
    }

    fun explainStep(st: Step, steps: List<Step>, idx: Int): String {
        val c = st.c
        val sb = StringBuilder()
        val dofAfter = if (st.role == PlanRole.REQUIRED) st.dofBefore - 1 else st.dofBefore
        when (st.stage) {
            1 -> sb.append("Stage 1 (rank-increasing, single parameter): reads ${c.touched.joinToString { model.parameters[it].name }} directly; DOF ${st.dofBefore} -> $dofAfter. ")
            2 -> sb.append("Stage 2 (rank-increasing, coupled): determines ${c.touched.filter { it in st.undetermined }.joinToString { model.parameters[it].name }.ifEmpty { "a combination" }} given the parameters already determined; DOF ${st.dofBefore} -> $dofAfter. ")
            3 -> sb.append("Stage 3 (assumption test): adds no rank; tests '${testTechs[c.t.id] ?: "an assumption"}'. If it fails the planner proposes relaxing the assumption rather than retaking. ")
            4 -> sb.append("Stage 4 (redundancy check): adds no rank; raises the redundancy number of ${st.raisedTechniques.joinToString().ifEmpty { "the existing readings" }} toward ${o.estimator.redundancyThreshold}. ")
            6 -> sb.append("Stage 6 (extra check): adds no rank; on this part a wrong reading is more likely to go unnoticed without it. ")
            else -> sb.append("Stage 5 (refinement): reduces the uncertainty of outputs that miss their target. ")
        }
        sb.append("Information gain ${fmt(st.infoGain, 2)} nats at placeholder sigma ${fmt(c.sigma, 3)} mm")
        if (st.goalGain > 0.0) sb.append(", goal gain ${fmt(st.goalGain, 2)}")
        sb.append(". Interpretability ${fmt(st.interp, 2)}; effort ${fmt(st.cost, 2)}")
        sb.append(if (st.switched) " (includes a jaw-mode switch)." else ".")
        st.detection?.let { sb.append(" Detection limit: a discrepancy above ${fmt(it, 2)} mm would show.") }
        if (st.pinned) sb.append(" Chosen by user decision.")
        return sb.toString()
    }
}

/** Formats [x] with [digits] decimals without platform formatting. */
internal fun fmt(x: Double, digits: Int): String {
    if (x.isNaN()) return "NaN"
    if (x.isInfinite()) return if (x > 0) "inf" else "-inf"
    var f = 1L
    repeat(digits) { f *= 10 }
    val scaled = kotlin.math.round(abs(x) * f).toLong()
    val int = scaled / f
    val frac = (scaled % f).toString().padStart(digits, '0')
    val sign = if (x < 0 && scaled != 0L) "-" else ""
    return if (digits == 0) "$sign$int" else "$sign$int.$frac"
}
