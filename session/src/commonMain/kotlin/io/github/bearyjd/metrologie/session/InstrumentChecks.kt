package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.calibration.GaugeBlockOutcome
import io.github.bearyjd.metrologie.calibration.GaugeBlockReadings
import io.github.bearyjd.metrologie.calibration.GaugeBlockSummary
import io.github.bearyjd.metrologie.calibration.GaugeBlockTable
import io.github.bearyjd.metrologie.calibration.TypedLength
import io.github.bearyjd.metrologie.core.model.BlobRef
import io.github.bearyjd.metrologie.core.model.CalibrationId
import io.github.bearyjd.metrologie.core.model.CalibrationRecord.InstrumentCheck
import io.github.bearyjd.metrologie.core.model.CalibrationRef
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Distribution
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentMode
import io.github.bearyjd.metrologie.core.model.InstrumentRef
import io.github.bearyjd.metrologie.core.model.ReferenceArtefact
import io.github.bearyjd.metrologie.core.model.ResidualStats
import io.github.bearyjd.metrologie.core.model.TermType
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.UncertaintyBasis
import io.github.bearyjd.metrologie.core.model.UncertaintyTerm
import io.github.bearyjd.metrologie.core.model.isExtremumOrHold
import io.github.bearyjd.metrologie.engine.constraints.TechniqueDef
import io.github.bearyjd.metrologie.engine.constraints.TechniqueKind
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A typed gauge-block table that can be recorded, or why it cannot. */
internal class ParsedCheck(
    val blocks: List<Pair<Decimal, List<Decimal>>>, val resolution: Decimal, val blockTolerance: Decimal, val summary: GaugeBlockSummary,
)

/**
 * Gauge-block checks of an instrument (BACKLOG E2-7, CALIBRATION L0): typed table to [InstrumentCheck], and which readings a check covers.
 *
 * A check never changes a value. The recorded zero offset and scale error are shown beside a reading, and the uncertainty is the one of an
 * *uncorrected* reading, so it contains the largest bias found.
 */
internal object InstrumentChecks {
    private const val MODE = "contactMode"
    private const val RESOLUTION = "resolutionMm"
    /** Number of the newest measurement revision that existed when the check was recorded. */
    private const val AFTER = "recordedAfterMeasurement"
    private const val BUDGET = "gauge-block-check-1"

    class Refused(val reasons: List<String>) : Exception()

    fun parse(req: InstrumentCheckRequest): ParsedCheck {
        val why = mutableListOf<String>()
        fun number(text: String, what: String): Decimal? {
            val t = text.trim()
            if (t.isEmpty()) { why += "$what is missing"; return null }
            return try { Decimal.parse(t) } catch (_: IllegalArgumentException) { why += "$what '$t' is not a plain number in mm (decimal point, no comma; a space between readings)"; null }
        }
        val resolution = number(req.resolution, "the display step")
        val tolerance = number(req.blockTolerance, "the block tolerance")
        val blocks = req.blocks.filterNot { it.nominal.isBlank() && it.readings.all(String::isBlank) }.map { b ->
            val typed = b.readings.filter { it.isNotBlank() }
            number(b.nominal, "a block length") to typed.map { number(it, "the reading") }
        }
        if (why.isNotEmpty() || resolution == null || tolerance == null) throw Refused(why.distinct())
        val rows = blocks.map { (n, rs) -> n!! to rs.map { it!! } }
        // Trailing zeros of the step carry no information (0.010 is a 0.01 mm step); those of a reading say how it was read.
        val step = resolution.canonical()
        return when (val o = GaugeBlockTable.evaluate(rows.map { (n, rs) -> GaugeBlockReadings(typed(n), rs.map(::typed)) }, typed(step), tolerance.asDouble)) {
            is GaugeBlockOutcome.Refused -> throw Refused(o.reasons)
            is GaugeBlockOutcome.Accepted -> ParsedCheck(rows, step, tolerance, o.summary)
        }
    }

    private fun typed(d: Decimal) = TypedLength(d.toString(), d.asDouble, d.scale)

    /** What was typed, so that the record can be recomputed (PROJECT_FORMAT section 3, `calibration/<id>.observations.json`). */
    fun observations(p: ParsedCheck): JsonObject = JsonObject(mapOf(
        "schema" to JsonPrimitive("gauge-block-observations/1"), "source" to JsonPrimitive("typed by the user"),
        MODE to JsonPrimitive(ContactMode.OUTSIDE.name), RESOLUTION to JsonPrimitive(p.resolution.toString()),
        "blockToleranceMm" to JsonPrimitive(p.blockTolerance.toString()),
        "blocks" to JsonArray(p.blocks.map { (n, rs) ->
            JsonObject(mapOf("nominalMm" to JsonPrimitive(n.toString()), "readingsMm" to JsonArray(rs.map { JsonPrimitive(it.toString()) })))
        }),
    ))

    fun record(p: ParsedCheck, id: CalibrationId, instrument: InstrumentId, previous: InstrumentCheck?, at: ClockStamp, afterMeasurement: Int, observations: BlobRef): InstrumentCheck {
        val s = p.summary
        return InstrumentCheck(
            id = id, version = (previous?.version ?: 0) + 1, supersedes = previous?.id, createdAt = at,
            conditions = mapOf(
                MODE to ContactMode.OUTSIDE.name, RESOLUTION to p.resolution.toString(), "blockToleranceMm" to p.blockTolerance.toString(),
                AFTER to afterMeasurement.toString(), "jawTilt" to "not measured", "temperature" to "not recorded", "correction" to "not applied to any value",
            ),
            residual = ResidualStats("bias_fit_residual_sd_mm", s.residualSdMm, s.readings, s.maxResidualMm), rawObservations = observations,
            instrument = instrument,
            references = p.blocks.map { (n, _) -> ReferenceArtefact("GAUGE_BLOCK", n, p.blockTolerance.asDouble / sqrt(3.0)) },
            // The block readings are not measurements of the part, so they live in the observations file, not in the measurement ledger.
            readings = emptyList(),
            zeroOffsetMm = s.zeroOffsetMm, scaleErrorPpm = s.scaleErrorPpm, repeatabilityStdMm = s.repeatabilitySdMm, insideJawOffsetMm = null,
            derivedUncertainty = uncertainty(s, id),
        )
    }

    /**
     * Budget [BUDGET]: `standard = (k * root-sum-square(terms except the bias) + largest bias) / 2`, which makes the usual `U = 2 * standard` equal the
     * analysis' U for uncorrected readings, small samples (k above 2) included. The bias line therefore adds linearly, not in quadrature.
     */
    private fun uncertainty(s: GaugeBlockSummary, id: CalibrationId): Uncertainty {
        val source = "gauge-block check ${id.v}"
        val terms = s.analysis.terms.filter { it.second > 0.0 }.map { (name, u) ->
            when {
                name.startsWith("reference") -> UncertaintyTerm("gauge blocks", TermType.TYPE_B, Distribution.RECTANGULAR, u * sqrt(3.0), u, source)
                name == "quantisation" -> UncertaintyTerm(name, TermType.TYPE_B, Distribution.RECTANGULAR, u * sqrt(3.0), u, source)
                else -> UncertaintyTerm(name, TermType.TYPE_A, Distribution.NORMAL, u, u, source)
            }
        } + listOfNotNull(s.maxBiasMm.takeIf { it > 0.0 }?.let {
            UncertaintyTerm("largest bias, not corrected (added linearly)", TermType.TYPE_B, Distribution.RECTANGULAR, it, it / 2.0, source)
        })
        return Uncertainty(s.expandedUncorrectedMm / 2.0, s.analysis.dofUsed.toDouble(), terms, UncertaintyBasis.GAUGE_BLOCK_CHECK, BUDGET)
    }

    /**
     * Whether an instrument id over [transport] stands for one physical caliper. All keyboard-type calipers share one id (Android's key path gives the
     * app no caliper identity, and any external keyboard may be behind it), so a check of one would be applied to another: they have none.
     * The serial and RFCOMM transports have no driver yet; they join when their ids are shown to be per device.
     */
    fun isOneDevice(transport: TransportKind): Boolean = when (transport) {
        TransportKind.BLE_GATT, TransportKind.SIMULATED, TransportKind.REPLAY -> true
        TransportKind.BLE_HID_KEYS, TransportKind.BT_CLASSIC_RFCOMM, TransportKind.USB_SERIAL -> false
    }

    /**
     * The newest check of [instrument] recorded before the reading whose first revision has number [sequence]: a later one never reaches
     * back. Ordered by the project's own numbering, because stamps of different boots cannot be compared (I-9).
     */
    fun at(checks: List<InstrumentCheck>, instrument: InstrumentRef, sequence: Long): InstrumentCheck? = if (!isOneDevice(instrument.transport)) null else
        checks.lastOrNull { c -> c.instrument == instrument.id && c.conditions[AFTER]?.toLongOrNull()?.let { it < sequence } == true }

    /**
     * Whether [check] covers a reading: outside jaws closed flat on the part, inside the range of block lengths, a plain (not min/max/hold/delta)
     * reading and a display step no coarser than the one checked. Ligaments (webs, wall and step lengths) are left out: they need a jaw
     * placement that blocks do not exercise. Anything not covered keeps its PLACEHOLDER.
     */
    fun covers(check: InstrumentCheck, technique: TechniqueDef, valueMm: Double, mode: InstrumentMode, resolutionMm: Double?): Boolean {
        val lengths = check.references.map { it.nominalMm.asDouble }
        val step = check.conditions[RESOLUTION]?.toDoubleOrNull() ?: return false
        return check.conditions[MODE] == ContactMode.OUTSIDE.name && technique.jaw == ContactMode.OUTSIDE && technique.kind != TechniqueKind.LIGAMENT &&
            check.derivedUncertainty.basis == UncertaintyBasis.GAUGE_BLOCK_CHECK && !check.derivedUncertainty.isPlaceholder &&
            check.derivedUncertainty.standard.let { it.isFinite() && it > 0.0 } &&
            lengths.isNotEmpty() && valueMm >= lengths.min() && valueMm <= lengths.max() &&
            !mode.isExtremumOrHold && (resolutionMm == null || resolutionMm <= step * (1 + 1e-9))
    }

    fun ref(c: InstrumentCheck): CalibrationRef = CalibrationRef(c.id, c.version)

    fun view(c: InstrumentCheck): InstrumentCheckView? {
        val lengths = c.references.map { it.nominalMm.asDouble }
        if (lengths.isEmpty() || c.conditions[MODE] != ContactMode.OUTSIDE.name) return null
        return InstrumentCheckView(
            c.id.v, c.createdAt.wall.toString(), c.references.size, c.residual.n, lengths.min(), lengths.max(),
            c.zeroOffsetMm ?: return null, c.scaleErrorPpm ?: return null, c.repeatabilityStdMm ?: return null, c.derivedUncertainty.expanded(),
        )
    }

    /** The error the check found at this length (reading minus true length), for display beside the unchanged value. */
    fun errorAt(c: InstrumentCheck, valueMm: Double): Double? {
        return (c.zeroOffsetMm ?: return null) + (c.scaleErrorPpm ?: return null) * 1e-6 * valueMm
    }
}
