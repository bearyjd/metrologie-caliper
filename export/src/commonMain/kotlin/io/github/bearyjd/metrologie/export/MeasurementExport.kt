package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.RawFrame

/**
 * JSON and CSV of readings with provenance and raw bytes (hex). Raw frames are resolved by (session, seq); a
 * measurement whose frames are not supplied exports an empty list and a `rawResolved: false` flag rather than
 * silently dropping the gap. Rows follow the order of the input; nothing is filtered, so rejected and superseded
 * readings stay visible with their confirmation state.
 */
/**
 * What a reading was taken for, from its live association (not part of the [Measurement]). `quantity` only says
 * LENGTH or ANGLE (DATA_MODEL X-8), so the dimension (Length, Width, Thickness) is identified by this reference.
 */
public data class ReadingTarget(val featureId: String?, val feature: String?, val planItemId: String?)

public object MeasurementExport {
    private const val PLACEHOLDER_LINE =
        "WARNING: PLACEHOLDER uncertainty. Rows with placeholder=true carry an unverified uncertainty budget; do not treat their sigma as accuracy."

    private fun hasPlaceholder(ms: List<Measurement>) = ms.any { it.uncertainty.isPlaceholder }

    private fun check(ms: List<Measurement>, policy: PlaceholderPolicy) {
        if (policy == PlaceholderPolicy.REFUSE && hasPlaceholder(ms)) {
            val ids = ms.filter { it.uncertainty.isPlaceholder }.map { it.id.v }
            throw ExportRefused(listOf("measurements ${ids.joinToString(", ")} rest on PLACEHOLDER uncertainty (policy REFUSE)"))
        }
    }

    private fun valueText(m: Measurement): String = when (val g = m.value.magnitude) {
        is Magnitude.Exact -> g.d.toString()
        is Magnitude.Approx -> Fmt.num(g.v, 9)
    }

    private fun frames(m: Measurement, raw: Map<Pair<String, Long>, RawFrame>): Pair<List<String>, Boolean> {
        val refs = m.raw?.frameRefs ?: return emptyList<String>() to true
        val found = refs.mapNotNull { raw[it.session to it.seq]?.bytesHex }
        return found to (found.size == refs.size)
    }

    private fun instrumentText(m: Measurement): String? = m.instrument?.let {
        listOfNotNull(it.make, it.model).joinToString(" ").ifEmpty { it.id.v } + (it.serial?.let { s -> " ($s)" } ?: "")
    }

    public fun json(
        measurements: List<Measurement>, rawFrames: List<RawFrame> = emptyList(), policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
        targets: Map<MeasurementId, ReadingTarget> = emptyMap(),
    ): String {
        check(measurements, policy)
        val raw = rawFrames.associateBy { it.session to it.seq }
        val rows = measurements.map { m ->
            val (hex, resolved) = frames(m, raw)
            linkedMapOf<String, Any?>(
                "id" to m.id.v, "revision" to m.revision, "supersedes" to m.supersedes?.v, "sequence" to m.sequence,
                "source" to m.source, "quantity" to m.quantity, "valueMm" to JsonOut.Raw(valueText(m)),
                "valueExact" to (m.value.magnitude is Magnitude.Exact),
                "resolutionMm" to m.resolution?.let { JsonOut.Raw(Fmt.num(it.magnitude.asDouble, 9)) },
                "contactMode" to m.contactMode, "instrumentMode" to m.instrumentMode,
                "instrument" to instrumentText(m), "instrumentId" to m.instrument?.id?.v,
                "driver" to m.instrument?.driver?.let { "${it.driverId} ${it.protocolId} ${it.decoderVersion}" },
                "uncertainty" to linkedMapOf<String, Any?>(
                    "standardMm" to m.uncertainty.standard, "basis" to m.uncertainty.basis,
                    "placeholder" to m.uncertainty.isPlaceholder, "modelVersion" to m.uncertainty.modelVersion,
                    "terms" to m.uncertainty.terms.map { t -> linkedMapOf<String, Any?>("name" to t.name, "standard" to t.standard, "source" to t.source) },
                ),
                "calibrationRefs" to m.calibrationRefs.map { "${it.id.v}@${it.version}" },
                "confirmation" to m.confirmation, "captureMethod" to m.captureMethod,
                "receivedWall" to m.timing.received.wall.toString(),
                "raw" to linkedMapOf<String, Any?>(
                    "frameBytesHex" to hex, "rawResolved" to resolved, "rawText" to m.raw?.rawText,
                    "decoder" to m.raw?.let { "${it.decoderId} ${it.decoderVersion}" },
                ),
                "notes" to m.notes,
                "featureId" to targets[m.id]?.featureId, "feature" to targets[m.id]?.feature, "planItemId" to targets[m.id]?.planItemId,
            )
        }
        val header = linkedMapOf<String, Any?>(
            "format" to "metrologie-readings", "formatVersion" to 2, "units" to "mm",
            "placeholderUncertainty" to hasPlaceholder(measurements),
            "warning" to if (hasPlaceholder(measurements)) PLACEHOLDER_LINE else null,
            "count" to measurements.size,
        )
        return JsonOut.write(linkedMapOf("export" to header, "measurements" to rows))
    }

    private val columns = listOf(
        "id", "revision", "supersedes", "sequence", "source", "quantity", "value_mm", "resolution_mm", "contact_mode", "instrument_mode",
        "instrument", "uncertainty_standard_mm", "uncertainty_basis", "placeholder", "confirmation", "capture_method", "received_wall",
        "raw_frames_hex", "raw_resolved", "raw_text", "notes", "feature_id", "feature", "plan_item_id",
    )

    // A signed number as instruments and manual entry write it: '.' or ',' as separators (also leading, as in "+.5"), an optional
    // exponent, an optional unit word. Nothing else may follow the digits.
    private val plainNumber = Regex("[+-]?[0-9.,]+([eE][+-]?[0-9]+)?( ?(mm|in|inch|inches|\"|”|''|deg|°|degree|degrees))?", RegexOption.IGNORE_CASE)

    /** First characters a spreadsheet may read as the start of a formula, full-width forms included. */
    private const val FORMULA_START = "=+-@\t\r\n\uFF1D\uFF0B\uFF0D\uFF20"

    /**
     * A field a spreadsheet would read as a formula gets a leading `'`, so it is shown as text. A number as an instrument writes it
     * (`-12.50`, `-12,50`, `+.5`, `-12.50 mm`) is left alone: it is a recorded reading, not a formula. `readings.json` holds every
     * text unchanged.
     */
    internal fun csvField(s: String?): String {
        var v = s ?: ""
        if (v.isNotEmpty() && v[0] in FORMULA_START && !(v.any { it in '0'..'9' } && plainNumber.matches(v))) v = "'$v"
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    /** RFC 4180-style CSV (columns are only ever appended; `quantity` is LENGTH or ANGLE, `feature` says which dimension) with CRLF-free LF rows; a leading `# ` comment line states the placeholder warning (strip lines starting with `#` to parse). */
    public fun csv(
        measurements: List<Measurement>, rawFrames: List<RawFrame> = emptyList(), policy: PlaceholderPolicy = PlaceholderPolicy.LABEL,
        targets: Map<MeasurementId, ReadingTarget> = emptyMap(),
    ): String {
        check(measurements, policy)
        val raw = rawFrames.associateBy { it.session to it.seq }
        val sb = StringBuilder()
        sb.append("# Metrologie readings, units mm, uncertainty sigma k=1\n")
        if (hasPlaceholder(measurements)) sb.append("# ").append(PLACEHOLDER_LINE).append('\n')
        sb.append(columns.joinToString(",")).append('\n')
        for (m in measurements) {
            val (hex, resolved) = frames(m, raw)
            sb.append(
                listOf(
                    m.id.v, m.revision.toString(), m.supersedes?.v, m.sequence.toString(), m.source.name, m.quantity.name, valueText(m),
                    m.resolution?.let { Fmt.num(it.magnitude.asDouble, 9) }, m.contactMode.name, m.instrumentMode.name, instrumentText(m),
                    Fmt.num(m.uncertainty.standard, 9), m.uncertainty.basis.name, m.uncertainty.isPlaceholder.toString(), m.confirmation.name,
                    m.captureMethod.name, m.timing.received.wall.toString(), hex.joinToString(";"), resolved.toString(), m.raw?.rawText, m.notes,
                    targets[m.id]?.featureId, targets[m.id]?.feature, targets[m.id]?.planItemId,
                ).joinToString(",") { csvField(it) },
            ).append('\n')
        }
        return sb.toString()
    }
}
