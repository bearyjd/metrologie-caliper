package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.ReadingSubject
import io.github.bearyjd.metrologie.core.model.ValueClass
import kotlin.math.abs
import kotlin.math.round

/** One reading beside what the model gives for the same thing. */
public data class ComparedReading(
    val id: String,
    /** A technique id of the template or a [CaseDimension]. */
    val item: String,
    val valueMm: Double,
    val modelMm: Double,
    /** Smallest step the reading could show. */
    val stepMm: Double,
    val synthetic: Boolean = false,
) {
    /** Reading minus model. */
    public val residualMm: Double get() = valueMm - modelMm

    /** True when the model value, shown with the reading's step, would not read as this reading. Not a tolerance. */
    public val differsOnDisplay: Boolean get() = abs(residualMm) > stepMm / 2 + 1e-9
}

/** One exported parameter and the readings that drive it: a change to any of them would move the value. */
public data class DeviationRow(
    val parameter: String,
    val modelMm: Double,
    val valueClass: ValueClass,
    val placeholder: Boolean,
    val readings: List<ComparedReading>,
)

/** The design constants of the exported phone case that a print can be compared with. */
public data class CaseConstants(val fitMm: Double, val wallMm: Double)

/** Sizes of a printed case that follow from its design and can be measured with a caliper. */
public object CaseDimension {
    public const val INNER_L: String = "case_inner_L"
    public const val INNER_W: String = "case_inner_W"
    public const val WALL: String = "case_wall"

    /** The designed size of [item] for a phone of this length and width; null when [item] is not a case dimension. */
    public fun designMm(item: String, lengthMm: Double, widthMm: Double, case: CaseConstants): Double? = when (item) {
        INNER_L -> lengthMm + 2 * case.fitMm
        INNER_W -> widthMm + 2 * case.fitMm
        WALL -> case.wallMm
        else -> null
    }
}

/** A fit profile value a person may choose to use; [constant] is the name of the FitProfile field. */
public data class OffsetSuggestion(val constant: String, val currentMm: Double, val suggestedMm: Double, val readings: List<String>)

/**
 * The model of one export beside the readings that drive it, and beside readings of an object printed from it. Nothing
 * here changes a reading, a model or a profile.
 */
public class DeviationReport(
    public val exportId: String,
    public val synthetic: Boolean,
    public val placeholder: Boolean,
    public val rows: List<DeviationRow>,
    public val printed: List<ComparedReading> = emptyList(),
    case: CaseConstants? = null,
    /** Parameters that carry an accepted standard size instead of a value fitted to their readings. */
    private val held: Set<String> = emptySet(),
) {
    public val suggestions: List<OffsetSuggestion>

    /** Why a value that follows from the print readings is not suggested. */
    public val withheld: List<String>

    init {
        val found = ArrayList<OffsetSuggestion>()
        val refused = ArrayList<String>()
        fun suggest(constant: String, current: Double, range: ClosedFloatingPointRange<Double>, share: Double, items: Set<String>) {
            val used = printed.filter { it.item in items }
            val off = used.filter { it.differsOnDisplay }
            if (off.isEmpty()) return
            if (off.any { it.residualMm > 0 } && off.any { it.residualMm < 0 }) {
                refused += "$constant: the readings differ from the design in opposite directions, so one value cannot " +
                    "follow from them; check what was measured"
                return
            }
            // A print smaller than designed inside, or thicker than designed, is corrected by the opposite amount.
            val mean = used.sumOf { it.residualMm } / used.size
            // Readings within their own display step can still outweigh a finer one and turn the correction round.
            if (mean * off.first().residualMm < 0) {
                refused += "$constant: the mean of the readings points the other way than the readings that differ from the " +
                    "design; measure again with one display step"
                return
            }
            val value = round((current - share * mean) * 1000) / 1000
            if (value == round(current * 1000) / 1000) return
            if (value in range) found += OffsetSuggestion(constant, current, value, used.map { it.id })
            else refused += "$constant ${Fmt.num(value, 3)} mm follows from the readings but is outside what a fit profile " +
                "accepts (${range.start} to ${range.endInclusive} mm); check what was measured"
        }
        if (case != null) {
            // A pocket size holds the clearance twice, once on each side; a wall reading holds the wall once.
            suggest("fitMm", case.fitMm, CaseDesign.MIN_FIT..CaseDesign.MAX_FIT, 0.5, setOf(CaseDimension.INNER_L, CaseDimension.INNER_W))
            suggest("wallMm", case.wallMm, CaseDesign.MIN_WALL..CaseDesign.MAX_WALL, 1.0, setOf(CaseDimension.WALL))
        }
        suggestions = found
        withheld = refused
    }

    private fun statements(): List<String> = buildList {
        add("A residual is a reading minus what the model gives for it. It is not an error of the part or of the model, " +
            "and not independent verification: the model was fitted to these readings.")
        add("differs on display: the model value would not read as the reading with its display step. This is not a tolerance.")
        if (held.isNotEmpty()) add("Held at an accepted standard size: ${held.joinToString(", ")}. Such a value is ASSUMED and does " +
            "not move with its readings; the readings beside it are compared with it.")
        if (synthetic) add("SYNTHETIC DATA: readings were simulated or replayed from an invented trace; these are not measurements.")
        if (placeholder) add("PLACEHOLDER uncertainty: no accuracy is claimed.")
    }

    public fun json(): String {
        fun compared(r: ComparedReading, modelKey: String, differenceKey: String) = linkedMapOf<String, Any?>(
            "id" to r.id, "item" to r.item, "readingMm" to mm(r.valueMm), modelKey to mm(r.modelMm), differenceKey to mm(r.residualMm),
            "displayStepMm" to mm(r.stepMm), "differsOnDisplay" to r.differsOnDisplay, "synthetic" to r.synthetic,
        )
        return JsonOut.write(
            linkedMapOf<String, Any?>(
                "format" to "metrologie-deviation", "formatVersion" to 1, "exportId" to exportId, "units" to "mm",
                "synthetic" to synthetic, "placeholderUncertainty" to placeholder, "statements" to statements(),
                "parameters" to rows.map { row ->
                    linkedMapOf<String, Any?>(
                        "name" to row.parameter, "modelMm" to mm(row.modelMm), "valueClass" to row.valueClass,
                        "placeholder" to row.placeholder, "readings" to row.readings.map { compared(it, "modelReadingMm", "residualMm") },
                    )
                },
                "printedPart" to linkedMapOf<String, Any?>(
                    "subject" to ReadingSubject.PRINT, "sourceExportId" to exportId, "statement" to PRINT_STATEMENT,
                    "readings" to printed.map { compared(it, "designMm", "differenceMm") },
                ),
                "suggestions" to suggestions.map {
                    linkedMapOf<String, Any?>(
                        "constant" to it.constant, "currentMm" to mm(it.currentMm), "suggestedMm" to mm(it.suggestedMm),
                        "readings" to it.readings, "statement" to SUGGESTION_STATEMENT,
                    )
                },
                "suggestionsWithheld" to withheld,
            ),
        )
    }

    public fun markdown(): String = buildString {
        fun line(text: String = "") = append(text).append('\n')
        fun table(header: List<String>, body: List<List<String>>) {
            line("| " + header.joinToString(" | ") + " |")
            line("|" + "---|".repeat(header.size))
            body.forEach { row -> line("| " + row.joinToString(" | ") { cell(it) } + " |") }
        }
        fun text(v: Double) = Fmt.num(v, DECIMALS)
        fun differs(r: ComparedReading) = if (r.differsOnDisplay) "yes" else "no"
        line("# Deviation report, export ${cell(exportId)}")
        line()
        line("All values in millimetres.")
        statements().forEach { line(); line(it) }
        line()
        line("## Model and the readings that drive it")
        line()
        table(
            listOf("parameter", "model", "class", "reading", "technique", "read", "model gives", "residual", "differs on display"),
            rows.flatMap { row ->
                val head = listOf(row.parameter, text(row.modelMm), row.valueClass.name)
                if (row.readings.isEmpty()) listOf(head + listOf("no reading", "", "", "", "", ""))
                else row.readings.map { head + listOf(plain(it.id), it.item, text(it.valueMm), text(it.modelMm), text(it.residualMm), differs(it)) }
            },
        )
        line()
        line("## Printed object (subject PRINT)")
        line()
        if (printed.isEmpty()) line("No reading of a printed object is recorded for this export.") else {
            line(PRINT_STATEMENT)
            line()
            table(
                listOf("reading", "item", "read", "design", "difference", "differs on display"),
                printed.map { listOf(plain(it.id), it.item, text(it.valueMm), text(it.modelMm), text(it.residualMm), differs(it)) },
            )
        }
        if (suggestions.isNotEmpty() || withheld.isNotEmpty()) {
            line()
            line("## Fit profile values to consider")
            line()
            suggestions.forEach { line("- ${it.constant}: ${text(it.currentMm)} to ${text(it.suggestedMm)} mm, from ${it.readings.joinToString(", ", transform = ::plain)}") }
            withheld.forEach { line("- withheld: $it") }
            if (suggestions.isNotEmpty()) { line(); line(SUGGESTION_STATEMENT) }
        }
    }

    private fun mm(v: Double) = JsonOut.Raw(Fmt.num(v, DECIMALS))

    /** An id comes from a ledger, so from any imported project: nothing in it may act as Markdown or HTML. */
    private fun plain(id: String) = id.replace(NOT_IN_AN_ID, "?")

    private fun cell(text: String) = Fmt.oneLine(text).replace("|", "\\|")

    private companion object {
        /** Finer than any step a reading is typed with here; it still hides the last bits of the fit. */
        const val DECIMALS = 6
        val NOT_IN_AN_ID = Regex("[^A-Za-z0-9-]")
        const val PRINT_STATEMENT = "Readings of an object printed from this export. They are kept apart from the part's readings and " +
            "the estimator does not use them. A difference mixes printer, material, caliper and operator, which are not " +
            "separated. It is not an accuracy, fit or slicer claim."
        const val SUGGESTION_STATEMENT = "Proposed only. Nothing is changed: a person decides whether to put a value into a fit " +
            "profile. That a new print would differ in the same way is a HYPOTHESIS."
    }
}
