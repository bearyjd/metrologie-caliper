package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.ChiSquare
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.Distribution
import io.github.bearyjd.metrologie.core.model.Estimate
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.EvidenceRef
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ParameterState
import io.github.bearyjd.metrologie.core.model.RedundancySummary
import io.github.bearyjd.metrologie.core.model.TermType
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.UncertaintyTerm
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.core.numerics.ConvergenceStatus
import io.github.bearyjd.metrologie.core.numerics.DEFAULT_RANK_TOLERANCE
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.NonlinearMethod
import io.github.bearyjd.metrologie.core.numerics.NonlinearOptions
import io.github.bearyjd.metrologie.core.numerics.PivotedQr
import io.github.bearyjd.metrologie.core.numerics.ResidualFunction
import io.github.bearyjd.metrologie.core.numerics.analyseRows
import io.github.bearyjd.metrologie.core.numerics.chiSquareSurvival
import io.github.bearyjd.metrologie.core.numerics.solveNonlinearLeastSquares
import io.github.bearyjd.metrologie.core.numerics.weightedLeastSquares
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One caliper reading as the estimator sees it: a value in millimetres, the technique it was taken with and its
 * standard uncertainty. [Confirmation] decides whether it counts: only accepted readings enter the fit
 * (GUIDED_METROLOGY 9.5: a captured but unconfirmed reading is pending).
 */
public data class Reading(
    val id: MeasurementId,
    val techniqueId: String,
    val valueMm: Double,
    val uncertainty: Uncertainty,
    val confirmation: Confirmation = Confirmation.CONFIRMED_BY_USER,
    /**
     * The part of the standard uncertainty that other readings share (an instrument's bias), from 0 to `uncertainty.standard`. It never averages
     * down: in a parameter or output it adds up linearly, as if every shared error had its worst sign (DATA_MODEL I-16).
     */
    val sharedMm: Double = 0.0,
) {
    init { require(sharedMm.isFinite() && sharedMm >= 0.0) { "the shared part of an uncertainty must be finite and not negative" } }

    /** What is left for independent scatter; with [sharedMm] it adds up to the standard uncertainty of a single reading. */
    internal val independentMm: Double get() = (uncertainty.standard - sharedMm).coerceAtLeast(0.0)

    public companion object {
        /**
         * Builds a reading from a stored [Measurement] associated with [techniqueId] (the association is :session's job). A budget taken from a
         * calibration record is common to every reading that cites the record: its bias is not corrected, and how much of the rest is
         * independent from reading to reading is not known. So all of it is [sharedMm].
         */
        public fun of(m: Measurement, techniqueId: String): Reading =
            Reading(m.id, techniqueId, m.value.magnitude.asDouble, m.uncertainty, m.confirmation, if (m.calibrationRefs.isEmpty()) 0.0 else m.uncertainty.standard)
    }
}

/**
 * Estimator thresholds. All numeric defaults are HYPOTHESES to be tuned in Experiments 9 and 10; none is a measured
 * accuracy.
 */
public data class EstimatorOptions(
    val rankTolerance: Double = DEFAULT_RANK_TOLERANCE,
    /**
     * Upper bound on the probability that a set of readings without any gross error is called inconsistent, *for the whole
     * set* and if the reading sigmas are right. Half goes to the global chi-square test and half to the per-reading test,
     * the latter divided by the number of distinct residual tests (Bonferroni); with one redundant reading the two are the
     * same test and it gets all of it. ASSUMED: half of the 1% that AC-09 allows, so that the limit is kept with margin.
     */
    val falseAlarmRate: Double = 0.005,
    /** Size of the single wrong reading that the checks should catch (AC-09). */
    val grossErrorMm: Double = 0.5,
    /** VERIFIED needs [Analysis.flagProbability] to reach this, unless [redundancyWaived] (AC-09, ADR-0022). */
    val grossErrorTarget: Double = 0.95,
    /** Every used reading needs a redundancy number above this (or [redundancyWaived]) for VERIFIED. */
    val redundancyThreshold: Double = 0.10,
    /** Multiplier of the standard deviation of a check's discrepancy giving its minimal detectable error. */
    val detectionLambda: Double = 3.29,
    val redundancyWaived: Boolean = false,
    /** Target standard deviation (mm) per output name; VERIFIED needs every targeted output within its target. */
    val outputTargetsMm: Map<String, Double> = emptyMap(),
    /** Template assumption id to the reason its test was waived. */
    val assumptionWaivers: Map<String, String> = emptyMap(),
    /** Readings excluded by user decision (waived or retaken). */
    val excluded: Set<MeasurementId> = emptySet(),
    val maxIterations: Int = 30,
)

/** Per-reading diagnostics. [standardisedResidual] is null when the reading has no redundancy (nothing checks it). */
public data class ReadingDiagnostic(
    val id: MeasurementId,
    val techniqueId: String,
    val valueMm: Double,
    val predictedMm: Double,
    val residualMm: Double,
    val sigmaMm: Double,
    val standardisedResidual: Double?,
    /** Hat-matrix diagonal; 1 means the reading alone fixes a direction. */
    val leverage: Double,
    /** `1 - leverage`; 0 means critical: nothing checks this reading. */
    val redundancyNumber: Double,
    val critical: Boolean,
    val flagged: Boolean,
    val placeholder: Boolean,
)

/** A reading that did not enter the estimate, with the reason. */
public data class IgnoredReading(val id: MeasurementId, val reason: String)

/** A flagged reading, ranked by |standardised residual|. [chiSquareWithout] is chi-square with it left out. */
public data class Suspect(val id: MeasurementId, val techniqueId: String, val standardisedResidual: Double, val redundancyNumber: Double, val chiSquareWithout: Double)

/** Test state of one active or inactive assumption. */
public data class AssumptionReport(
    val id: String,
    val label: String,
    val active: Boolean,
    val status: AssumptionTestStatus,
    val testReadings: List<MeasurementId>,
    /** For a FAILED assumption: whether relaxing it makes the readings consistent (then relax, do not retake). */
    val relaxingResolvesConflict: Boolean?,
    val relaxHint: String,
)

/** A derived dimension with propagated uncertainty. [valueClass] follows MEASUREMENT_PLANNER section 4. */
public data class OutputEstimate(
    val name: String,
    val label: String,
    val valueMm: Double,
    val uncertainty: Uncertainty,
    val valueClass: ValueClass,
    val determined: Boolean,
    val key: Boolean,
    /** Null if no target was given. */
    val meetsTarget: Boolean?,
    val evidence: List<MeasurementId>,
)

/**
 * Result of [analyse]: estimate, determinacy, redundancy, consistency and the model status. Everything here is a
 * pure function of the model, readings and options. "Determined" (DOF 0 from readings plus assumptions) is kept
 * separate from "verified" (determined, redundant, assumption tests passed, non-placeholder uncertainties, targets met).
 */
public class Analysis internal constructor(
    public val model: ConstraintModel,
    public val options: EstimatorOptions,
    public val parameterNames: List<String>,
    public val thetaHat: List<Double>,
    /** Posterior covariance (with the prior) in parameter units, row-major as nested lists. Treats every reading as independent ([Reading.sharedMm] is not in it). */
    public val posteriorCovariance: List<List<Double>>,
    public val parameters: List<ParameterState>,
    public val eliminated: Map<String, String>,
    public val outputs: List<OutputEstimate>,
    public val readings: List<ReadingDiagnostic>,
    public val ignored: List<IgnoredReading>,
    public val rank: Int,
    public val chiSquare: ChiSquare?,
    public val consistent: Boolean,
    public val suspects: List<Suspect>,
    public val assumptions: List<AssumptionReport>,
    public val assumptionRecords: List<Assumption>,
    public val nonGeneric: Boolean,
    public val fitConverged: Boolean,
    public val status: ModelStatus,
    public val verifiedBlockers: List<String>,
    public val accuracyTargetsMet: Boolean,
    /** [GrossErrorCheck.flagProbability] of the readings used; null if nothing checks any of them. Not a property of a real caliper: do not show it. */
    public val flagProbability: Double?,
    internal val nullFractions: DoubleArray,
) {
    /** Number of effective parameters. */
    public val n: Int get() = parameterNames.size

    /** Readings used. */
    public val m: Int get() = readings.size

    /** Degrees of freedom: effective parameters minus the rank of the readings' Jacobian. Priors never count. */
    public val dof: Int get() = n - rank

    /** Total redundancy `m - rank`. */
    public val redundancy: Int get() = m - rank

    /** Smallest redundancy number over used readings, or null if none. */
    public val minRedundancyNumber: Double? get() = readings.minOfOrNull { it.redundancyNumber }

    /** True if some used reading carries a PLACEHOLDER uncertainty (blocks VERIFIED, I-6). */
    public val anyPlaceholder: Boolean get() = readings.any { it.placeholder }

    /** Determined parameters: null-space weight below [ParameterState.DETERMINED_TOLERANCE]. */
    public fun isDetermined(name: String): Boolean = parameters.firstOrNull { it.name == name }?.isDetermined() ?: false

    /** Parameter value estimate (mm) by name. */
    public fun valueOf(name: String): Double? = parameterNames.indexOf(name).takeIf { it >= 0 }?.let { thetaHat[it] }

    /** Output by name. */
    public fun output(name: String): OutputEstimate? = outputs.firstOrNull { it.name == name }

    /**
     * The derived [ModelIR] for storage/export. [geometryProgramHash] defaults to the template hash because no
     * geometry program exists yet (FUTURE).
     */
    public fun toModelIR(id: String, ledgerHeads: Map<String, String>, generatedAt: ClockStamp, geometryProgramHash: String = model.template.hash): ModelIR =
        ModelIR(
            id = id, templateId = model.template.id, templateHash = model.template.hash, parameters = parameters,
            assumptions = assumptionRecords, geometryProgramHash = geometryProgramHash, status = status, accuracyClass = null,
            accuracyTargetsMet = accuracyTargetsMet,
            redundancy = RedundancySummary(dof, m, minRedundancyNumber, options.redundancyThreshold, options.redundancyWaived),
            chiSquare = chiSquare, ledgerHeads = ledgerHeads, estimatorVersion = ESTIMATOR_VERSION, generatedAt = generatedAt,
        )

    public companion object { public const val ESTIMATOR_VERSION: String = "constraints-0.3" }
}

private class Row(val reading: Reading, val expr: Expr, val sigma: Double)

/** Whitened residual function in prior-scaled coordinates z, with `theta = mu + s0 * z`. */
private class ZFn(val model: ConstraintModel, val rows: List<Row>, val mu: DoubleArray, val s0: DoubleArray) : ResidualFunction {
    override val parameterCount: Int get() = mu.size
    override val residualCount: Int get() = rows.size
    fun theta(z: DoubleArray) = DoubleArray(mu.size) { mu[it] + s0[it] * z[it] }
    override fun residuals(x: DoubleArray): DoubleArray {
        val th = theta(x)
        return DoubleArray(rows.size) { i ->
            val v = rows[i].expr.eval { nm -> th[model.indexOf(nm)] }
            (v - rows[i].reading.valueMm) / rows[i].sigma
        }
    }
    override fun jacobian(x: DoubleArray): Matrix {
        val th = theta(x)
        val j = Matrix.zeros(rows.size, mu.size)
        for (i in rows.indices) {
            val g = model.linearise(rows[i].expr, th).gradient
            for (k in g.indices) j[i, k] = g[k] * s0[k] / rows[i].sigma
        }
        return j
    }
}

private fun weakestBasis(bases: List<UncertaintyBasis>): UncertaintyBasis = bases.minByOrNull { it.ordinal } ?: UncertaintyBasis.PLACEHOLDER

/**
 * Weighted nonlinear least squares over the effective parameters of [this], with covariance, rank/null space,
 * redundancy, consistency flags, assumption tests and the model status.
 *
 * Method (DEMONSTRATED by unit tests only): the fit uses readings only, in coordinates scaled by the prior sigmas and
 * starting at the prior means, with minimum-norm steps, so determined directions fit the readings exactly (the prior
 * does not pull them) and undetermined directions stay at their prior values. Rank, null space and "determined"
 * come from the readings' Jacobian alone. Posterior covariance adds the prior as ordinary whitened rows; the
 * measurement-only (pseudo-inverse) covariance is used for determined quantities. The covariance takes readings as independent, so
 * [Reading.sharedMm] is taken out of it and added linearly to the sigma of every parameter and output. The consistency test keeps the
 * full sigma: a bias that all readings share is invisible to it, and a large one makes it less sensitive.
 *
 * Thresholds are in [EstimatorOptions] and are HYPOTHESES (Experiments 9 and 10).
 */
public fun ConstraintModel.analyse(readings: List<Reading>, options: EstimatorOptions = EstimatorOptions()): Analysis =
    analyseInternal(this, readings, options, diagnoseRelaxations = true)

private fun analyseInternal(model: ConstraintModel, all: List<Reading>, o: EstimatorOptions, diagnoseRelaxations: Boolean): Analysis {
    val n = model.n
    val mu = model.priorMeans()
    val s0 = model.priorSigmas()
    val ignored = mutableListOf<IgnoredReading>()
    val rows = mutableListOf<Row>()
    for (r in all) {
        val why = when {
            r.id in o.excluded -> "excluded by decision"
            !r.confirmation.isAccepted -> "not confirmed (${r.confirmation})"
            model.template.technique(r.techniqueId) == null -> "unknown technique ${r.techniqueId}"
            !(r.uncertainty.standard > 0.0 && r.uncertainty.standard.isFinite()) -> "uncertainty must be positive and finite"
            !r.valueMm.isFinite() -> "non-finite value"
            else -> null
        }
        if (why != null) ignored += IgnoredReading(r.id, why) else rows += Row(r, model.techniqueExpr(r.techniqueId), r.uncertainty.standard)
    }
    val m = rows.size
    val fn = ZFn(model, rows, mu, s0)

    var z = DoubleArray(n)
    var converged = true
    var wres = DoubleArray(0)
    var chi2 = 0.0
    var meas = Matrix.zeros(n, n)
    var jw = Matrix.zeros(0, n)
    if (m > 0) {
        val res = solveNonlinearLeastSquares(
            fn, z, NonlinearOptions(method = NonlinearMethod.GAUSS_NEWTON, maxIterations = o.maxIterations, rankTolerance = o.rankTolerance),
        )
        z = res.estimate
        converged = res.status == ConvergenceStatus.CONVERGED || res.status == ConvergenceStatus.NO_PROGRESS
        wres = fn.residuals(z)
        chi2 = wres.sumOf { it * it }
        meas = res.covariance
        jw = fn.jacobian(z)
    }
    val theta = fn.theta(z)

    // Rank and null space from readings only (never from the prior).
    var rank = 0
    var nullBasis = Matrix.identity(n)
    if (m > 0) {
        val qr = PivotedQr.decompose(jw, o.rankTolerance)
        rank = qr.rank
        nullBasis = qr.nullSpace()
    }
    val nullFractions = DoubleArray(n) { i -> var s = 0.0; for (k in 0 until nullBasis.cols) s += nullBasis[i, k] * nullBasis[i, k]; s.coerceIn(0.0, 1.0) }

    // Generic-rank guard: rank at a deterministic perturbed point must agree (non-generic configuration otherwise).
    var nonGeneric = false
    if (m > 0) {
        var seed = 12345L
        val zp = DoubleArray(n) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            z[it] + (((seed ushr 33).toDouble() / (1L shl 31).toDouble()) - 0.5)
        }
        val jp = fn.jacobian(zp)
        if (jp.data.all { it.isFinite() }) nonGeneric = PivotedQr.decompose(jp, o.rankTolerance).rank != rank
    }

    // Posterior covariance with the prior as whitened rows (z coordinates, then back to mm).
    val aug = Matrix.zeros(m + n, n)
    for (i in 0 until m) for (k in 0 until n) aug[i, k] = jw[i, k]
    for (k in 0 until n) aug[m + k, k] = 1.0
    val postZ = weightedLeastSquares(aug, DoubleArray(m + n), DoubleArray(m + n) { 1.0 }, true, o.rankTolerance).covariance
    fun scaled(c: Matrix, i: Int, j: Int) = c[i, j] * s0[i] * s0[j]
    val post = List(n) { i -> List(n) { j -> scaled(postZ, i, j) } }

    // Row diagnostics.
    val nu = m - rank
    val lev = DoubleArray(m)
    val crit = BooleanArray(m)
    var stdRes = DoubleArray(m) { Double.NaN }
    var distinctTests = 0
    if (m > 0) {
        val ra = analyseRows(jw, o.rankTolerance)
        distinctTests = ra.distinctTests
        for (i in 0 until m) { lev[i] = ra.leverage[i]; crit[i] = ra.rankDrop[i] > 0 }
        stdRes = ra.standardisedResiduals(wres)
    }
    val pValue = if (nu >= 1) chiSquareSurvival(chi2, nu) else Double.NaN
    // Two consistency tests share the false-alarm budget. A fixed per-reading threshold would add up over the readings.
    val globalFails = pValue < (if (distinctTests <= 1) o.falseAlarmRate else o.falseAlarmRate / 2.0)
    val readingLevel = o.readingLevel(distinctTests)
    val flagProbability = if (m == 0) null else GrossErrorCheck.flagProbability(DoubleArray(m) { 1.0 - lev[it] }, DoubleArray(m) { rows[it].sigma }, distinctTests, o)
    val absZ = DoubleArray(m) { if (stdRes[it].isNaN()) 0.0 else abs(stdRes[it]) }
    val largestZ = absZ.maxOrNull() ?: 0.0
    val byReading = BooleanArray(m) { absZ[it] > 0.0 && chiSquareSurvival(absZ[it] * absZ[it], 1) < readingLevel }
    // Only the global test fails: name the largest residual (and its ties), so INCONSISTENT always comes with a suspect.
    val flags = if (globalFails && byReading.none { it }) BooleanArray(m) { absZ[it] > 0.0 && absZ[it] >= largestZ * (1.0 - 1e-9) } else byReading
    val chi = if (m > 0) ChiSquare(chi2, nu.coerceAtLeast(0), pValue.takeIf { !it.isNaN() }) else null
    val diag = rows.mapIndexed { i, r ->
        val predicted = r.reading.valueMm + wres[i] * r.sigma
        val zi = stdRes[i].takeIf { !it.isNaN() }
        ReadingDiagnostic(
            r.reading.id, r.reading.techniqueId, r.reading.valueMm, predicted, r.reading.valueMm - predicted, r.sigma, zi,
            lev[i], (1.0 - lev[i]).coerceIn(0.0, 1.0), crit[i], flags[i], r.reading.uncertainty.isPlaceholder,
        )
    }
    val flagged = diag.filter { it.flagged }
    val consistent = flagged.isEmpty()
    val suspects = flagged.map {
        val i = diag.indexOf(it)
        Suspect(it.id, it.techniqueId, it.standardisedResidual!!, it.redundancyNumber, chi2 - wres[i] * wres[i] / (1.0 - lev[i]))
    }.sortedWith(compareByDescending<Suspect> { abs(it.standardisedResidual) }.thenBy { it.redundancyNumber }.thenBy { it.id.v })

    /** Standard deviation of `gz . z` under the covariance [c], with the part the readings share added linearly instead of averaged. */
    fun sigmaOf(gz: DoubleArray, c: Matrix): Double {
        val cg = DoubleArray(n) { a -> var s = 0.0; for (b in 0 until n) s += c[a, b] * gz[b]; s }
        var v = 0.0
        for (a in 0 until n) v += gz[a] * cg[a]
        var shared = 0.0
        for ((i, r) in rows.withIndex()) if (r.reading.sharedMm > 0.0) {
            var gain = 0.0   // change of the quantity per millimetre of error in reading i
            for (a in 0 until n) gain += jw[i, a] * cg[a]
            gain /= r.sigma
            val independent = r.reading.independentMm
            v -= gain * gain * (r.sigma * r.sigma - independent * independent)
            shared += abs(gain) * (r.sigma - independent)
        }
        return sqrt(v.coerceAtLeast(0.0)) + shared
    }

    // Parameters.
    val names = model.parameters.map { it.name }
    val tol = ParameterState.DETERMINED_TOLERANCE
    val jTheta = rows.map { model.linearise(it.expr, theta).gradient }
    val states = mutableListOf<ParameterState>()
    for ((i, ps) in model.parameters.withIndex()) {
        val determined = nullFractions[i] <= tol
        val direct = rows.indices.filter { r -> abs(abs(jTheta[r][i]) - 1.0) < 1e-9 && jTheta[r].indices.all { k -> k == i || abs(jTheta[r][k]) < 1e-9 } }
        val involved = rows.indices.filter { r -> abs(jTheta[r][i]) > 1e-12 }
        val cls = when { !determined -> ValueClass.ESTIMATED; direct.isNotEmpty() -> ValueClass.MEASURED; else -> ValueClass.INFERRED }
        val sigma = sigmaOf(DoubleArray(n) { if (it == i) s0[i] else 0.0 }, if (determined) meas else postZ)
        val evidence = if (determined) involved.map { EvidenceRef(EvidenceKind.MEASUREMENT, rows[it].reading.id.v) }
        else listOf(EvidenceRef(EvidenceKind.ESTIMATE, "prior:${ps.name}")) + involved.map { EvidenceRef(EvidenceKind.MEASUREMENT, rows[it].reading.id.v) }
        states += ParameterState(
            ps.name, Dimension.LENGTH, ps.prior, Estimate(theta[i], sigma, ValueSource.ESTIMATOR, if (determined) "weighted least squares on readings" else "prior, not determined"),
            cls, evidence, nullFractions[i],
        )
    }

    fun propagate(g: DoubleArray): Pair<Double, Boolean> {
        val gz = DoubleArray(n) { g[it] * s0[it] }
        val nrm = sqrt(gz.sumOf { it * it })
        if (nrm == 0.0) return 0.0 to true
        var frac = 0.0
        for (k in 0 until nullBasis.cols) { var d = 0.0; for (i in 0 until n) d += nullBasis[i, k] * gz[i] / nrm; frac += d * d }
        val determined = frac <= tol
        return sigmaOf(gz, if (determined) meas else postZ) to determined
    }

    // Eliminated parameters are ASSUMED: value follows the tie expression.
    for ((name, assumptionId) in model.eliminatedBy) {
        val def = model.template.params.first { it.name == name }
        val lin = model.linearise(p(name), theta)
        val (sigma, determined) = propagate(lin.gradient)
        states += ParameterState(
            name, Dimension.LENGTH, Estimate(def.prior, def.priorSigma, ValueSource.TEMPLATE_DEFAULT, "template default prior"),
            Estimate(lin.value, sigma, ValueSource.ESTIMATOR, "tied by assumption $assumptionId"),
            ValueClass.ASSUMED, listOf(EvidenceRef(EvidenceKind.ASSUMPTION, assumptionId)), if (determined) 0.0 else 1.0,
        )
    }

    val baseBasis = weakestBasis(rows.map { it.reading.uncertainty.basis })
    val sharedBias = rows.any { it.reading.sharedMm > 0.0 }
    val anyPlaceholderReading = rows.any { it.reading.uncertainty.isPlaceholder }
    val readParams = rows.flatMap { model.template.technique(it.reading.techniqueId)!!.expr.params() }.toSet()
    val outputs = model.template.outputs.map { od ->
        val lin = model.linearise(od.expr, theta)
        val (sigma, determined) = propagate(lin.gradient)
        val sameText = rows.filter { model.template.technique(it.reading.techniqueId)!!.expr.toString() == od.expr.toString() }
        val tied = od.expr.params().any { it in model.eliminatedBy && it !in readParams }
        val cls = when {
            !determined -> ValueClass.ESTIMATED
            sameText.isNotEmpty() -> ValueClass.MEASURED
            tied -> ValueClass.ASSUMED
            else -> {
                val gz = lin.gradient
                val direct = jTheta.any { row -> row.indices.all { k -> abs(row[k] - gz[k]) < 1e-9 } }
                if (direct) ValueClass.MEASURED else ValueClass.INFERRED
            }
        }
        val basis = if (determined && rows.isNotEmpty()) baseBasis else UncertaintyBasis.MODEL_DEFAULT
        val placeholder = determined && anyPlaceholderReading
        val unc = Uncertainty(
            standard = sigma.coerceAtLeast(1e-12), effectiveDof = null,
            terms = listOf(UncertaintyTerm(
                "first-order propagation", TermType.TYPE_B, Distribution.NORMAL, sigma.coerceAtLeast(1e-12), sigma.coerceAtLeast(1e-12),
                if (placeholder) "PLACEHOLDER: propagated from placeholder reading uncertainties" else if (determined) "propagated from reading uncertainties" + (if (sharedBias) "; what readings share (instrument bias) is added linearly, not averaged" else "") else "template prior",
            )),
            basis = if (placeholder) UncertaintyBasis.PLACEHOLDER else basis, modelVersion = if (sharedBias) "propagation-2" else "propagation-1",
        )
        val target = o.outputTargetsMm[od.name]
        val gradient = lin.gradient
        val evidence = if (determined) rows.indices.filter { r -> gradient.indices.any { k -> abs(gradient[k]) > 1e-12 && abs(jTheta[r][k]) > 1e-12 } }.map { rows[it].reading.id } else emptyList()
        OutputEstimate(od.name, od.label, lin.value, unc, cls, determined, od.key, target?.let { determined && sigma <= it }, evidence)
    }
    val targetsMet = o.outputTargetsMm.keys.all { name -> outputs.firstOrNull { it.name == name }?.meetsTarget == true }

    // Assumption tests.
    val reports = mutableListOf<AssumptionReport>()
    val records = mutableListOf<Assumption>()
    for (def in model.template.assumptions) {
        val rec = model.assumptions.first { it.id.v == def.id || it.id.v.endsWith("/" + def.id) }
        val active = model.isAssumptionActive(def.id)
        val tests = diag.filter { it.techniqueId in def.testTechniques && it.redundancyNumber > 1e-6 }
        val waiver = o.assumptionWaivers[def.id]
        val status = when {
            !waiver.isNullOrBlank() -> AssumptionTestStatus.WAIVED
            !active || tests.isEmpty() -> AssumptionTestStatus.UNTESTED
            tests.any { it.flagged } -> AssumptionTestStatus.FAILED
            consistent -> AssumptionTestStatus.PASSED
            else -> AssumptionTestStatus.UNTESTED
        }
        val relaxes = if (diagnoseRelaxations && active && status == AssumptionTestStatus.FAILED)
            analyseInternal(model.withAssumption(def.id, false), all, o, false).consistent else null
        reports += AssumptionReport(def.id, def.label, active, status, tests.map { it.id }, relaxes, def.relaxHint)
        records += rec.copy(testStatus = status, waiveReason = waiver?.takeIf { it.isNotBlank() } ?: rec.waiveReason)
    }

    // Model status. Determined is not verified (ADR-0001, I-8).
    val dof = n - rank
    val blockers = mutableListOf<String>()
    if (m > 0 && dof == 0) {
        if (nu < 1) blockers += "no redundancy: nothing cross-checks the readings"
        val minR = diag.minOfOrNull { it.redundancyNumber }
        if (!o.redundancyWaived && minR != null && minR <= o.redundancyThreshold) {
            val weak = diag.filter { it.redundancyNumber <= o.redundancyThreshold }.map { it.techniqueId }.distinct()
            blockers += "readings with redundancy number <= ${o.redundancyThreshold}: ${weak.joinToString()}"
        }
        if (!o.redundancyWaived && flagProbability != null && flagProbability < o.grossErrorTarget)
            blockers += "weaker check: a wrong reading is more likely to go unnoticed with these readings"
        reports.filter { it.active && it.status != AssumptionTestStatus.PASSED && it.status != AssumptionTestStatus.WAIVED }
            .forEach { blockers += "assumption '${it.id}' test is ${it.status}" }
        if (!targetsMet) blockers += "accuracy targets not met"
        if (anyPlaceholderReading) blockers += "placeholder uncertainty: uncalibrated instrument cannot support VERIFIED (I-6)"
        if (nonGeneric) blockers += "non-generic configuration at the current estimate"
    }
    val status = when {
        !consistent && m > 0 -> ModelStatus.INCONSISTENT
        dof > 0 || m == 0 -> ModelStatus.UNDER_CONSTRAINED
        blockers.isEmpty() -> ModelStatus.VERIFIED
        else -> ModelStatus.DETERMINED_UNVERIFIED
    }

    return Analysis(
        model, o, names, theta.toList(), post, states, model.eliminatedBy, outputs, diag, ignored, rank, chi, consistent, suspects,
        reports, records, nonGeneric, converged, status, blockers, targetsMet, flagProbability, nullFractions,
    )
}

/**
 * Placeholder reading uncertainties by technique (MEASUREMENT_PLANNER section 9). Every value is a PLACEHOLDER
 * (ADR-0001): the doc's illustrative figures for outside, ligament and inside readings; depth and step reuse the
 * inside value because the doc gives none. Replace by instrument-profile data once the gauge-block check exists.
 */
public open class SigmaProfile(
    public val outsideMm: Double = 0.03,
    public val ligamentMm: Double = 0.04,
    public val insideMm: Double = 0.05,
    public val depthMm: Double = 0.05,
    public val stepMm: Double = 0.05,
) {
    /** Placeholder standard uncertainty for [t], with a budget line that says so. */
    public open fun uncertaintyFor(t: TechniqueDef): Uncertainty {
        val (sigma, name) = when {
            t.jaw == ContactMode.INSIDE -> insideMm to "inside-jaw reading"
            t.jaw == ContactMode.DEPTH -> depthMm to "depth-rod reading"
            t.jaw == ContactMode.STEP -> stepMm to "step-mode reading"
            t.kind == TechniqueKind.LIGAMENT -> ligamentMm to "ligament reading"
            else -> outsideMm to "outside-jaw reading"
        }
        return Uncertainty.placeholder(sigma, "placeholder $name")
    }
}
