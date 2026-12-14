package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.Estimate
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.EvidenceRef
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.StandardHardware
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.isAccepted

/** The parameter a reading of the diameter technique [techniqueId] gives by itself; null for any other technique. */
public fun ConstraintModel.diameterTarget(techniqueId: String): String? =
    template.technique(techniqueId)?.takeIf { it.kind == TechniqueKind.DIAMETER }
        ?.let { (techniqueExpr(techniqueId) as? Expr.Param)?.name }

/** A model with the accepted standard sizes in it. [held] names the parameters that now carry a table value. */
public data class StandardSizeResult(val ir: ModelIR, val held: Set<String>, val notApplied: List<String>)

/**
 * Puts the accepted [AssumptionKind.STANDARD_SIZE] records of [records] into [ir], the model of this analysis. The fit is
 * not repeated: the readings, and every value that does not take the size, stay as they were fitted. A held parameter is
 * ASSUMED, keeps the sigma of its readings and lists the record beside them.
 *
 * A record holds only while the size is still in the table with that nominal, the reading it was accepted for still enters
 * the fit of that diameter, and both the reading and the fitted value are still within the window that offered the size
 * ([StandardHardware.propose]). Otherwise the fitted value stays and [StandardSizeResult.notApplied] says why.
 *
 * "The reading it was accepted for" is the one the record names, or another revision of the same capture ([captureOf] gives
 * both the same key) with the same value: Undo writes a reading back under a new id. The record in the result names the
 * reading that was used; the ledger record stays as it was written.
 */
public fun Analysis.applyStandardSizes(
    ir: ModelIR,
    records: Collection<Assumption>,
    captureOf: (MeasurementId) -> String = { it.v },
): StandardSizeResult {
    var parameters = ir.parameters
    val held = LinkedHashSet<String>()
    val applied = ArrayList<Assumption>()
    val notApplied = ArrayList<String>()
    val accepted = records.filter { it.kind == AssumptionKind.STANDARD_SIZE && it.active && it.decision.isAccepted }
    for (record in accepted.sortedBy { it.id.v }) {
        val target = record.targets.singleOrNull()?.name
        val choice = record.standardSize
        fun refuse(why: String) {
            // The record can come from an imported project, and these words reach the exported files.
            val name = target?.takeIf { model.indexOf(it) >= 0 || it in model.eliminatedBy } ?: "an unknown parameter"
            notApplied += "the accepted standard size for $name was not applied: $why"
        }
        if (target == null || choice == null) { refuse("its record is incomplete"); continue }
        val size = StandardHardware.byId(choice.sizeId)
        if (size == null || record.nominal != size.nominal) { refuse("the table has no such size"); continue }
        val capture = captureOf(choice.measurementId)
        val reading = readings.firstOrNull {
            model.diameterTarget(it.techniqueId) == target &&
                (it.id == choice.measurementId || (captureOf(it.id) == capture && it.valueMm == choice.readingMm))
        }
        if (reading == null) { refuse("the reading it was accepted for no longer gives this diameter"); continue }
        val jaw = model.template.technique(reading.techniqueId)!!.jaw
        val fitted = thetaHat[model.indexOf(target)]
        val offered = listOf(reading.valueMm, fitted).all { value ->
            StandardHardware.propose(value, reading.sigmaMm, jaw).any { it.id == size.id }
        }
        if (!isDetermined(target) || !offered) { refuse("the readings are no longer close to it"); continue }

        val names = setOf(target) + eliminated.keys.filter { (model.resolve(p(it)) as? Expr.Param)?.name == target }
        parameters = parameters.map { state ->
            if (state.name !in names) state else state.copy(
                posterior = Estimate(size.nominalMm, state.posterior.sigma, ValueSource.USER_ASSUMPTION, "standard size accepted"),
                valueClass = ValueClass.ASSUMED,
                evidence = state.evidence + EvidenceRef(EvidenceKind.ASSUMPTION, record.id.v),
            )
        }
        held += names
        applied += record.copy(
            standardSize = choice.copy(measurementId = reading.id, readingMm = reading.valueMm, differenceMm = reading.valueMm - size.nominalMm),
        )
    }
    if (applied.isEmpty()) return StandardSizeResult(ir, held, notApplied)
    // An assumed value is not checked by its readings, so the model is no longer VERIFIED with it.
    val status = if (ir.status == ModelStatus.VERIFIED) ModelStatus.DETERMINED_UNVERIFIED else ir.status
    return StandardSizeResult(ir.copy(parameters = parameters, assumptions = ir.assumptions + applied, status = status), held, notApplied)
}
