package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.PrintReading
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.p
import io.github.bearyjd.metrologie.core.numerics.Matrix
import io.github.bearyjd.metrologie.core.numerics.weightedLeastSquares
import io.github.bearyjd.metrologie.export.CaseConstants
import io.github.bearyjd.metrologie.export.CaseDimension
import io.github.bearyjd.metrologie.export.ComparedReading
import io.github.bearyjd.metrologie.export.DeviationReport
import io.github.bearyjd.metrologie.export.DeviationRow
import io.github.bearyjd.metrologie.project.Ledgers
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * One export as it was written: the parameter values come from its `export.json`, and what it gives for a reading from
 * the model snapshot that file names, not from the readings taken since.
 */
internal class ExportRecord private constructor(
    private val exportId: String,
    private val header: JsonObject,
    private val template: TemplateDef,
    private val model: ConstraintModel,
    private val theta: DoubleArray,
    /** Exported parameter name to the engine's, where they differ. */
    private val engineNames: Map<String, String>,
    /** Hash of the last association entry the exported model was fitted with; null when the model records none. */
    val associationsHead: String?,
) {
    private val parameters = header.getValue("model").jsonObject.getValue("parameters").jsonArray.map { it.jsonObject }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    /** Design constants of the phone case, when the export holds one. */
    private val case: CaseConstants? = header["assumed"]?.jsonArray?.map { it.jsonObject }?.associate { it.text("name") to it.number("value") }
        ?.let { constants -> constants["fit"]?.let { fit -> constants["wall"]?.let { wall -> CaseConstants(fit, wall) } } }

    /** What the exported model gives for [item]: a technique of the template or a case dimension. Null for anything else. */
    fun modelMm(item: String): Double? {
        if (template.technique(item) != null) return model.linearise(item, theta).value
        val sizes = parameters.associate { it.text("name") to it.number("valueMm") }
        return case?.let { CaseDimension.designMm(item, sizes["L"] ?: return null, sizes["W"] ?: return null, it) }
    }

    /** How [item] is measured on a print; null when the export gives no size for it. */
    fun jawFor(item: String): ContactMode? = when {
        modelMm(item) == null -> null
        item == CaseDimension.INNER_L || item == CaseDimension.INNER_W -> ContactMode.INSIDE
        item == CaseDimension.WALL -> ContactMode.OUTSIDE
        else -> template.technique(item)?.jaw
    }

    fun report(measurements: List<Measurement>, associations: List<Association>, printed: List<PrintReading>): DeviationReport {
        val readings = measurements.associateBy { it.id.v }
        // A reassigned reading is a new revision with its own association, so the last one for an id is the one that held.
        val techniques = associations.associate { it.measurementId.v to it.techniqueId }
        fun compared(id: String): ComparedReading? {
            val m = readings[id] ?: return null
            val technique = techniques[id] ?: return null
            val step = m.resolution?.magnitude?.asDouble ?: step(m.value, m.display)
            return ComparedReading(id, technique, m.value.magnitude.asDouble, modelMm(technique) ?: return null, step, m.isSimulated)
        }
        // Every reading that entered the fit is in some parameter's evidence.
        val used = parameters.flatMap { p -> p.getValue("evidence").jsonArray.map { it.jsonPrimitive.content } }.distinct()
            .mapNotNull { readings[it] }.sortedBy { it.sequence }
        val drivers = drivers(used, techniques)
        val rows = parameters.map { p ->
            DeviationRow(
                p.text("name"), p.number("valueMm"), ValueClass.valueOf(p.text("valueClass")), p.getValue("placeholder").jsonPrimitive.boolean,
                drivers(engineNames[p.text("name")] ?: p.text("name")).mapNotNull { compared(it) },
            )
        }
        val print = printed.mapNotNull { r ->
            ComparedReading(
                r.id, r.item, r.value.magnitude.asDouble, modelMm(r.item) ?: return@mapNotNull null, step(r.value, r.display),
                r.source == ValueSource.SIMULATED,
            )
        }
        val synthetic = header.getValue("synthetic").jsonPrimitive.boolean || print.any { it.synthetic }
        val held = header.getValue("model").jsonObject["standardSizes"]?.jsonArray.orEmpty()
            .flatMap { s -> s.jsonObject.getValue("parameters").jsonArray.map { it.jsonPrimitive.content } }.toSet()
        return DeviationReport(exportId, synthetic, header.getValue("placeholderUncertainty").jsonPrimitive.boolean, rows, print, case, held)
    }

    /**
     * For a parameter, the ids of the readings that would move its value if they changed. The evidence in `export.json`
     * names only the readings whose model holds the parameter, which leaves out a reading that reaches it through
     * another one: with A - t2 and t2 read, A follows from both. So this takes the fit itself, linearised at the
     * exported values and in the estimator's coordinates, and asks how far each reading moves each parameter.
     */
    private fun drivers(used: List<Measurement>, techniques: Map<String, String?>): (String) -> List<String> {
        val rows = used.filter { techniques[it.id.v]?.let(template::technique) != null }
        val scale = model.priorSigmas()
        val jacobian = Matrix.zeros(rows.size, model.n)
        rows.forEachIndexed { r, m ->
            val gradient = model.linearise(checkNotNull(techniques[m.id.v]), theta).gradient
            for (i in 0 until model.n) jacobian[r, i] = gradient[i] * scale[i] / m.uncertainty.standard
        }
        // Column r: how far the parameters move for a change of one millimetre in reading r.
        val moves = rows.indices.map { r ->
            val unit = DoubleArray(rows.size).also { it[r] = 1.0 / rows[r].uncertainty.standard }
            val z = weightedLeastSquares(jacobian, unit, DoubleArray(rows.size) { 1.0 }, equilibrate = false).estimate
            DoubleArray(model.n) { z[it] * scale[it] }
        }
        return { name ->
            val gradient = model.linearise(p(name), theta).gradient
            rows.indices.filter { r -> abs((0 until model.n).sumOf { gradient[it] * moves[r][it] }) > NO_EFFECT }.map { rows[it].id.v }
        }
    }

    /** The last digit the reading was written with, in mm. */
    private fun step(value: Quantity, display: DisplayFormat?): Double {
        val decimals = display?.decimals ?: return 0.0
        return 10.0.pow(-decimals) * if (display.unit == "in") 25.4 else 1.0
    }

    companion object {
        /** Millimetres per millimetre: below this a reading does not move a parameter, above the rounding of the solve. */
        private const val NO_EFFECT = 1e-9

        /** Null when the model snapshot that the export names is not in the project. */
        fun of(
            exportId: String, headerText: String, template: TemplateDef, instance: TemplateInstance, snapshot: (String) -> ModelIR?,
        ): ExportRecord? {
            val header = ModelJson.json.parseToJsonElement(headerText).jsonObject
            if (header.getValue("exportId").jsonPrimitive.content != exportId) return null
            val id = header.getValue("model").jsonObject.getValue("id").jsonPrimitive.content
            val ir = snapshot(id) ?: return null
            val model = ConstraintModel(template, instance, ir.assumptions).withPriors(instance.priors)
            val estimates = ir.parameters.associate { it.name to it.posterior.mean }
            val theta = DoubleArray(model.n) { estimates[model.parameters[it].name] ?: return null }
            return ExportRecord(exportId, header, template, model, theta, ExportBridge.engineNames(ir), ir.ledgerHeads[Ledgers.ASSOCIATIONS.name])
        }
    }
}
