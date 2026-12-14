package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Association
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
import io.github.bearyjd.metrologie.export.CaseConstants
import io.github.bearyjd.metrologie.export.CaseDimension
import io.github.bearyjd.metrologie.export.ComparedReading
import io.github.bearyjd.metrologie.export.DeviationReport
import io.github.bearyjd.metrologie.export.DeviationRow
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
        val rows = parameters.map { p ->
            DeviationRow(
                p.text("name"), p.number("valueMm"), ValueClass.valueOf(p.text("valueClass")), p.getValue("placeholder").jsonPrimitive.boolean,
                p.getValue("evidence").jsonArray.mapNotNull { compared(it.jsonPrimitive.content) },
            )
        }
        val print = printed.mapNotNull { r ->
            ComparedReading(
                r.id, r.item, r.value.magnitude.asDouble, modelMm(r.item) ?: return@mapNotNull null, step(r.value, r.display),
                r.source == ValueSource.SIMULATED,
            )
        }
        val synthetic = header.getValue("synthetic").jsonPrimitive.boolean || print.any { it.synthetic }
        return DeviationReport(exportId, synthetic, header.getValue("placeholderUncertainty").jsonPrimitive.boolean, rows, print, case)
    }

    /** The last digit the reading was written with, in mm. */
    private fun step(value: Quantity, display: DisplayFormat?): Double {
        val decimals = display?.decimals ?: return 0.0
        return 10.0.pow(-decimals) * if (display.unit == "in") 25.4 else 1.0
    }

    companion object {
        /** Null when the model snapshot that the export names is not in the project. */
        fun of(exportId: String, headerText: String, template: TemplateDef, instance: TemplateInstance, snapshots: List<ModelIR>): ExportRecord? {
            val header = ModelJson.json.parseToJsonElement(headerText).jsonObject
            val id = header.getValue("model").jsonObject.getValue("id").jsonPrimitive.content
            val ir = snapshots.firstOrNull { it.id == id } ?: return null
            val model = ConstraintModel(template, instance, ir.assumptions).withPriors(instance.priors)
            val estimates = ir.parameters.associate { it.name to it.posterior.mean }
            val theta = DoubleArray(model.n) { estimates[model.parameters[it].name] ?: return null }
            return ExportRecord(exportId, header, template, model, theta)
        }
    }
}
