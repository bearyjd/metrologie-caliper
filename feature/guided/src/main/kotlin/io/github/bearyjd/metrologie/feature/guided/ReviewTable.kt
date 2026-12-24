package io.github.bearyjd.metrologie.feature.guided

import androidx.annotation.StringRes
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
)

/** One size of the model. [determined] false: the number is only a starting guess. */
internal data class ReviewSize(val name: String, val label: String, val valueText: String, val valueClass: ValueClass, val uncertaintyText: String?, val placeholder: Boolean, val determined: Boolean)

internal data class ReviewTable(
    val readings: List<ReviewReading>,
    val sizes: List<ReviewSize>,
    /** The project's template sizes are not the object's (an outline that is not a box): [sizes] is empty and the screen says why. */
    val sizesAreOutline: Boolean,
    val confirmed: Int,
) {
    /** Readings that wait for the user; none of them counts. */
    val open: Int get() = readings.size - confirmed

    companion object {
        fun of(s: SessionViewState): ReviewTable {
            val phoneCase = usesPhoneCaseWords(s.project?.templateId)
            val plate = s.guidance?.let { GuidedMapping.shapeFor(s.project?.templateId, it) } is io.github.bearyjd.metrologie.ui.design.DiagramShape.Plate
            val outline = s.outline?.takeIf { it.evaluation.shape !is OutlineShape.Box }
            fun plain(label: String) = GuidedMapping.plainLabel(label, phoneCase, plate).replaceFirstChar { it.uppercase() }
            val readings = s.captures.map { c ->
                val confirmed = c.status == CaptureStatus.CONFIRMED
                ReviewReading(
                    capture = c,
                    label = when {
                        c.planItemId == null -> null
                        // The template calls the two sides length and width; on an outline they are two of its edges.
                        outline != null && c.planItemId == outline.firstItem -> "Side A"
                        outline != null && c.planItemId == outline.secondItem -> "Side B"
                        else -> c.itemLabel?.let(::plain)
                    },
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
                )
            }
            val g = s.guidance
            val placeholder = g?.banner != null
            val names = g?.parameters.orEmpty().map { it.name }.toSet()
            val sizes = if (g == null || outline != null) emptyList() else
                g.parameters.map { ReviewSize(it.name, plain(it.label), ValueFormat.mm(it.valueMm, 3), it.valueClass, if (it.determined) expanded(it.sigmaMm) else null, placeholder, it.determined) } +
                    g.outputs.filter { it.name !in names }.map { ReviewSize(it.name, plain(it.label), ValueFormat.mm(it.valueMm, 3), it.valueClass, if (it.determined) expanded(it.sigmaMm) else null, it.placeholder, it.determined) }
            return ReviewTable(readings, sizes, outline != null, readings.count { it.capture.status == CaptureStatus.CONFIRMED })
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
