package io.github.bearyjd.metrologie.feature.guided

import androidx.annotation.StringRes
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.canBeMeasured
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CaptureView
import io.github.bearyjd.metrologie.session.OutlineShape
import io.github.bearyjd.metrologie.session.SessionViewState
import io.github.bearyjd.metrologie.ui.design.ValueFormat

/** One reading as the table shows it. Every number has its class (or the reason it has none), its uncertainty and where it came from (AC-22). */
internal data class ReviewReading(
    val capture: CaptureView,
    /** Null for a reading that belongs to no dimension yet. */
    val label: String?,
    /** MEASURED for a confirmed reading of a caliper or typed by the user; null for a simulated or an unconfirmed one, which are no measurements. */
    val valueClass: ValueClass?,
    val uncertaintyText: String,
    @param:StringRes val basis: Int,
    @param:StringRes val source: Int,
    /** Name of the caliper, when it is known now. */
    val instrument: String?,
    @param:StringRes val status: Int,
    /** Named in a conflict: it does not agree with another reading, or with an assumption. */
    val disagrees: Boolean,
)

/** One determined size of the model. [valueClass] is null in a project with simulated readings: the model calls those MEASURED, and nothing was. */
internal data class ReviewSize(val name: String, val label: String, val valueText: String, val valueClass: ValueClass?, val uncertaintyText: String?, @param:StringRes val basis: Int)

internal data class ReviewTable(
    val readings: List<ReviewReading>,
    val sizes: List<ReviewSize>,
    /** Labels of the sizes no reading determines yet. The model holds a starting value for them, which is not shown: it says nothing about the part. */
    val missing: List<String>,
    /** The readings of every conflict, in the order of `GuidanceState.conflicts`. */
    val disagreements: List<List<GuidedMapping.SuspectReading>>,
    val confirmed: Int,
) {
    /** Readings that wait for the user; none of them counts. */
    val open: Int get() = readings.size - confirmed

    companion object {
        /** The words for a template's label in this project, the same as on the screen where the reading was asked for. */
        fun words(s: SessionViewState): (String) -> String {
            val phoneCase = usesPhoneCaseWords(s.project?.templateId)
            val plate = s.guidance?.let { GuidedMapping.shapeFor(s.project?.templateId, it) } is io.github.bearyjd.metrologie.ui.design.DiagramShape.Plate
            val outline = s.outline
            // The sides of a tapped outline are called A and B there; "length" and "width" are the template's words.
            if (outline != null) {
                val side = if (outline.evaluation.shape is OutlineShape.Box) "side" else "edge"
                return { GuidedMapping.plainLabel(it).replace(lengthWord, "$side A").replace(widthWord, "$side B").replaceFirstChar { c -> c.uppercase() } }
            }
            return { GuidedMapping.plainLabel(it, phoneCase, plate).replaceFirstChar { c -> c.uppercase() } }
        }

        private val lengthWord = Regex("\\blength\\b", RegexOption.IGNORE_CASE)
        private val widthWord = Regex("\\bwidth\\b", RegexOption.IGNORE_CASE)

        fun of(s: SessionViewState): ReviewTable {
            val words = words(s)
            val g = s.guidance
            val conflicts = g?.conflicts.orEmpty()
            val disagreeing = conflicts.flatMap { it.captureIds }.toSet()
            val readings = s.captures.map { c ->
                val confirmed = c.status == CaptureStatus.CONFIRMED
                ReviewReading(
                    capture = c,
                    label = c.itemLabel?.takeIf { c.planItemId != null }?.let(words),
                    valueClass = if (confirmed && c.source.canBeMeasured) ValueClass.MEASURED else null,
                    uncertaintyText = expanded(c.sigmaMm) ?: "?",
                    basis = basisRes(if (c.placeholderUncertainty) UncertaintyBasis.PLACEHOLDER else c.basis),
                    source = sourceRes(c.source),
                    instrument = c.instrumentId?.takeIf { c.source == ValueSource.INSTRUMENT }?.let { id -> s.instruments.firstOrNull { it.id == id }?.label },
                    status = when (c.status) {
                        CaptureStatus.CONFIRMED -> R.string.review_status_confirmed
                        CaptureStatus.AWAITING_CONFIRMATION -> R.string.review_status_unconfirmed
                        CaptureStatus.NEEDS_ASSIGNMENT -> R.string.review_status_unassigned
                    },
                    disagrees = c.id in disagreeing,
                )
            }
            // The outputs only: the model's parameters repeat them and hold helpers without a name.
            val outputs = g?.outputs.orEmpty()
            val simulated = s.project?.synthetic == true || s.captures.any { it.source == ValueSource.SIMULATED }
            val sizes = outputs.filter { it.determined }.map {
                ReviewSize(
                    it.name, words(it.label), ValueFormat.mm(it.valueMm, 3), if (simulated) null else it.valueClass,
                    // The uncertainty supposes that the readings agree.
                    if (g?.status == ModelStatus.INCONSISTENT) null else expanded(it.sigmaMm),
                    basisRes(if (it.placeholder) UncertaintyBasis.PLACEHOLDER else it.basis),
                )
            }
            return ReviewTable(
                readings, sizes, outputs.filter { !it.determined }.map { words(it.label) },
                conflicts.map { k -> k.captureIds.mapNotNull { id -> readings.firstOrNull { it.capture.id == id } }.map { GuidedMapping.SuspectReading(it.capture.id, it.label ?: "reading", it.capture.valueText, it.capture.valueMm) } },
                readings.count { it.capture.status == CaptureStatus.CONFIRMED },
            )
        }

        /** U = 2 sigma; null when there is none to state. */
        private fun expanded(sigmaMm: Double): String? = if (sigmaMm.isFinite() && sigmaMm > 0) "±" + ValueFormat.mm(2 * sigmaMm, 3) + " mm (k = 2)" else null

        @StringRes
        private fun basisRes(b: UncertaintyBasis): Int = when (b) {
            UncertaintyBasis.PLACEHOLDER -> R.string.review_basis_placeholder
            UncertaintyBasis.MODEL_DEFAULT -> R.string.review_basis_default
            UncertaintyBasis.USER_ASSERTED -> R.string.review_basis_user
            UncertaintyBasis.DATASHEET_MPE -> R.string.review_basis_datasheet
            UncertaintyBasis.REPEATABILITY_SAMPLE -> R.string.review_basis_repeat
            UncertaintyBasis.GAUGE_BLOCK_CHECK -> R.string.review_basis_check
        }

        @StringRes
        private fun sourceRes(v: ValueSource): Int = when (v) {
            ValueSource.INSTRUMENT -> R.string.review_source_caliper
            ValueSource.MANUAL_ENTRY -> R.string.review_source_typed
            ValueSource.SIMULATED -> R.string.review_source_simulated
            ValueSource.IMPORTED -> R.string.review_source_imported
            else -> R.string.review_source_other
        }
    }
}
