package io.github.bearyjd.metrologie.perception.fiducial

import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.math.abs

/** One printed length the user is asked to measure with the caliper. [nominalMm] is the design value from [BoardLayout]/[BoardSvg]. */
public data class VerificationTarget(val id: String, val instruction: String, val axis: BoardAxis, val nominalMm: Double)

/** Why a typed/captured value was not stored (the flow state is unchanged). */
public enum class EntryProblem { NOT_A_NUMBER, NOT_POSITIVE, NO_ACTIVE_TARGET, UNKNOWN_TARGET }

/** Outcome of [BoardVerificationFlow.start]. */
public sealed interface StartResult {
    public data class Ready(val flow: BoardVerificationFlow) : StartResult
    public data class Refused(val reason: String) : StartResult
}

public sealed interface VerificationStep {
    /** Measure [target] next ([index] is 0-based of [total]). */
    public data class Measure(val target: VerificationTarget, val index: Int, val total: Int) : VerificationStep
    /** All readings are in; [BoardVerificationFlow.finish] computes the calibration. */
    public data object ReadyToFinish : VerificationStep
    /** [BoardVerificationFlow.finish] produced a result (accepted or rejected). */
    public data class Finished(val result: ScaleResult) : VerificationStep
}

/**
 * Guided "verify printed board size" flow (E8-1): the six reference lengths of a printed [BoardLayout] (scale bar, outer
 * width and height, bottom-row and right-column marker pitch spans, one marker side), measured with a caliper. Pure,
 * immutable state machine: every call returns a new flow. Readings are user-entered values ([source], default MANUAL_ENTRY; unconfirmed, so not MEASURED) with their [instrument] (null when none is confirmed) and the
 * instrument's [uncertainty] (PLACEHOLDER until Exp 20, which then propagates to [BoardScaleCalibration]).
 *
 * Session path: the session's `UserEvent`s are bound to plan items of a project template and these lengths are not plan
 * items, so this flow cannot yet be fed through `ProjectSession` (see docs/OBJECT_TRACKING.md follow-up). Until a hook
 * exists the UI hands in the typed or live-captured value; nothing here touches session internals.
 *
 * Evidence: DEMONSTRATED on synthetic values only; the flow has not been used with a caliper.
 */
public data class BoardVerificationFlow(
    val layout: BoardLayout,
    val scaleBarMm: Double,
    val instrument: InstrumentId?,
    val uncertainty: Uncertainty,
    val targets: List<VerificationTarget>,
    val readings: Map<String, Double> = emptyMap(),
    /** The typed text of each reading (DATA_MODEL `rawText`); absent for values handed in as numbers. */
    val rawTexts: Map<String, String> = emptyMap(),
    val source: ValueSource = ValueSource.MANUAL_ENTRY,
    val finished: ScaleResult? = null,
    /** Why the last [finish] did not produce a result (an outlier reading was cleared and must be re-measured). */
    val lastRejection: ScaleRejection? = null,
    /** How many times an outlier reading was cleared and re-asked; capped at [MAX_OUTLIER_REASKS] so the flow always terminates. */
    val outlierReasks: Int = 0,
    /** True once the user chose [acceptAnyway]; cleared by any change to the readings. */
    val outlierAccepted: Boolean = false,
) {
    /** Targets whose reading is more than [FAR_FRACTION] from nominal: shown as a warning, never refused. */
    public val farFromNominal: List<String>
        get() = targets.filter { t -> readings[t.id]?.let { abs(it - t.nominalMm) > FAR_FRACTION * t.nominalMm } == true }.map { it.id }

    /** The first target without a reading, else null. */
    private val nextTarget: VerificationTarget? get() = targets.firstOrNull { it.id !in readings }

    public val step: VerificationStep
        get() = finished?.let { VerificationStep.Finished(it) }
            ?: nextTarget?.let { VerificationStep.Measure(it, targets.indexOf(it), targets.size) }
            ?: VerificationStep.ReadyToFinish

    public val measuredCount: Int get() = readings.size

    public sealed interface Entry {
        public data class Accepted(val flow: BoardVerificationFlow) : Entry
        public data class Refused(val problem: EntryProblem, val flow: BoardVerificationFlow) : Entry
    }

    /** Parses a typed value ("99.87", comma decimal accepted) and submits it for the active target. */
    public fun submitText(text: String): Entry {
        val raw = text.trim()
        // Whitelist: toDoubleOrNull alone also accepts "99d", "1e3", hex floats and "NaN".
        val v = if (raw.length <= MAX_TEXT_LENGTH && NUMBER.matches(raw)) raw.replace(',', '.').toDoubleOrNull() else null
        return if (v == null || !v.isFinite()) Entry.Refused(EntryProblem.NOT_A_NUMBER, this) else submit(v, null, raw)
    }

    /** Stores [mm] for the active target. Any positive value is stored: a badly misprinted board (e.g. 'fit to page' at 0.75) must stay enterable. Values further than [FAR_FRACTION] from nominal are listed in [farFromNominal] (flagged, not refused); a consistent very wrong scale ends in a 'reprint at 100%' result and a wrong-feature typo is caught by the outlier test. */
    public fun submit(mm: Double, targetId: String? = null, rawText: String? = null): Entry {
        if (finished != null) return Entry.Refused(EntryProblem.NO_ACTIVE_TARGET, this)
        val t = if (targetId == null) nextTarget else targets.firstOrNull { it.id == targetId }
        if (t == null) return Entry.Refused(if (targetId == null) EntryProblem.NO_ACTIVE_TARGET else EntryProblem.UNKNOWN_TARGET, this)
        if (!(mm > 0) || !mm.isFinite()) return Entry.Refused(EntryProblem.NOT_POSITIVE, this)
        return Entry.Accepted(copy(readings = readings + (t.id to mm), rawTexts = if (rawText != null) rawTexts + (t.id to rawText) else rawTexts - t.id, finished = null, lastRejection = null, outlierAccepted = false))
    }

    /** Clears the reading of [targetId] so it is measured again (a result already produced is discarded). */
    public fun redo(targetId: String): BoardVerificationFlow = copy(readings = readings - targetId, rawTexts = rawTexts - targetId, finished = null, lastRejection = null, outlierAccepted = false)

    /**
     * Computes the calibration from all six readings (original reading values preserved). Requires every target measured,
     * else returns this flow unchanged. A rejected outlier clears that reading so the guide asks for it again.
     */
    public fun finish(outlierTol: Double = BoardScaleCalibration.DEFAULT_OUTLIER_TOL, anisotropyTol: Double = BoardScaleCalibration.DEFAULT_ANISOTROPY_TOL): BoardVerificationFlow {
        if (nextTarget != null) return this
        val res = BoardScaleCalibration.compute(referenceReadings(), outlierTol, anisotropyTol)
        val rej = (res as? ScaleResult.Rejected)?.reason
        // The worst outlier is cleared and re-asked at most MAX_OUTLIER_REASKS times; after that the rejection stands and the
        // user chooses acceptAnyway() (marked) or stop(), so repeated bad entries can never loop forever.
        return if (rej is ScaleRejection.Outlier && outlierReasks < MAX_OUTLIER_REASKS) {
            copy(readings = readings - rej.label, rawTexts = rawTexts - rej.label, finished = null, lastRejection = rej, outlierReasks = outlierReasks + 1)
        } else copy(finished = res, lastRejection = null)
    }

    private fun referenceReadings(): List<ReferenceReading> = targets.map { ReferenceReading(it.id, it.axis, it.nominalMm, readings.getValue(it.id), instrument, uncertainty, source, rawTexts[it.id]) }

    /** True when the last result is an outlier rejection with no re-asks left: the user may [acceptAnyway] or [stop]. */
    public val canAcceptOutlier: Boolean get() = (finished as? ScaleResult.Rejected)?.reason is ScaleRejection.Outlier

    /** Computes the result keeping the disagreeing readings; the calibration lists them in `acceptedOutliers` (marked). */
    public fun acceptAnyway(anisotropyTol: Double = BoardScaleCalibration.DEFAULT_ANISOTROPY_TOL): BoardVerificationFlow {
        if (!canAcceptOutlier) return this
        return copy(finished = BoardScaleCalibration.compute(referenceReadings(), anisotropyTol = anisotropyTol, skipOutlierCheck = true), lastRejection = null, outlierAccepted = true)
    }

    /** Leaves the rejected result without accepting it: readings are kept and nothing is computed until the user acts again. */
    public fun stop(): BoardVerificationFlow = copy(finished = null, lastRejection = null)

    /**
     * The user-entered state as plain strings (for rememberSaveable across rotation or fold): readings with their raw text,
     * re-ask count, the last outlier re-ask reason, and whether a result had been produced (and accepted anyway). The result
     * itself is not stored; [restore] recomputes it deterministically from the readings.
     */
    public fun toSavedState(): List<String> {
        val mode = when { finished == null -> "-"; outlierAccepted -> "A"; else -> "F" }
        val o = lastRejection as? ScaleRejection.Outlier
        val head = listOf(SAVED_VERSION, outlierReasks.toString(), mode, o?.label ?: "", o?.ratio?.toString() ?: "", o?.medianRatio?.toString() ?: "", readings.size.toString())
        return head + readings.flatMap { (id, mm) -> listOf(id, mm.toString(), rawTexts[id] ?: "") }
    }

    /** The last result, if accepted. */
    public val calibration: BoardScaleCalibration? get() = (finished as? ScaleResult.Ok)?.calibration

    public companion object {
        /** A reading more than this fraction from nominal is flagged (wrong feature, typo or a badly misprinted board); a design choice. */
        public const val FAR_FRACTION: Double = 0.2

        /** Re-asks of an outlier reading before the user is offered accept-anyway / stop (a design choice, not a measured value). */
        public const val MAX_OUTLIER_REASKS: Int = 2

        private const val MAX_TEXT_LENGTH: Int = 16
        /** Optional minus, digits with an optional '.' or ',' decimal part (or only a decimal part); nothing else. */
        private val NUMBER = Regex("-?([0-9]+([.,][0-9]*)?|[.,][0-9]+)")

        private const val SAVED_VERSION: String = "bvf1"

        /** Applies [saved] (from [toSavedState]) onto [base], a fresh flow for the same layout; returns [base] if it is malformed. */
        public fun restore(base: BoardVerificationFlow, saved: List<String>): BoardVerificationFlow {
            try {
                if (saved.size < 7 || saved[0] != SAVED_VERSION) return base
                val n = saved[6].toInt()
                if (saved.size != 7 + 3 * n) return base
                val ids = base.targets.map { it.id }.toSet()
                val rd = LinkedHashMap<String, Double>(); val raw = LinkedHashMap<String, String>()
                for (i in 0 until n) {
                    val id = saved[7 + 3 * i]; val mm = saved[8 + 3 * i].toDouble()
                    if (id !in ids || !(mm > 0) || !mm.isFinite()) return base
                    rd[id] = mm; if (saved[9 + 3 * i].isNotEmpty()) raw[id] = saved[9 + 3 * i]
                }
                var f = base.copy(readings = rd, rawTexts = raw, outlierReasks = saved[1].toInt().coerceIn(0, MAX_OUTLIER_REASKS))
                when (saved[2]) {
                    "F" -> f = f.finish()
                    "A" -> f = f.finish().acceptAnyway()
                }
                if (saved[3].isNotEmpty() && f.finished == null) f = f.copy(lastRejection = ScaleRejection.Outlier(saved[3], saved[4].toDouble(), saved[5].toDouble()))
                return f
            } catch (e: NumberFormatException) {
                return base
            }
        }

        /** Validates the inputs and returns the flow, or a [StartResult.Refused] saying why (never throws on bad input). */
        public fun start(layout: BoardLayout, scaleBarMm: Double, instrument: InstrumentId?, uncertainty: Uncertainty): StartResult {
            if (layout.cols < 2 || layout.rows < 2) return StartResult.Refused("verification needs at least a 2 x 2 board")
            if (!(scaleBarMm > 0) || !scaleBarMm.isFinite()) return StartResult.Refused("scale bar length must be positive")
            if (!(uncertainty.standard > 0) || !uncertainty.standard.isFinite()) return StartResult.Refused("reading uncertainty must be finite and greater than zero")
            val targets = targetsFor(layout, scaleBarMm)
            if (targets.any { !(it.nominalMm > 0) || !it.nominalMm.isFinite() }) return StartResult.Refused("board layout gives a non-positive reference length")
            return StartResult.Ready(BoardVerificationFlow(layout, scaleBarMm, instrument, uncertainty, targets))
        }

        public fun targetsFor(l: BoardLayout, scaleBarMm: Double): List<VerificationTarget> = if (l.ring) ringTargets(l, scaleBarMm) else gridTargets(l, scaleBarMm)

        /**
         * A ring (stage) board is wider than a common 150 mm caliper reaches, so every length here is the scale bar, a marker, an
         * adjacent-marker pitch or the blank stage itself (all under the stage width). Two X and two Y lengths keep the anisotropy check.
         */
        private fun ringTargets(l: BoardLayout, scaleBarMm: Double): List<VerificationTarget> {
            val stage = l.stageMm()!!
            return listOf(
                VerificationTarget("scale-bar", "Printed scale bar, end to end", BoardAxis.X, scaleBarMm),
                VerificationTarget("stage-width", "Blank stage width: right edge of the top-left marker to left edge of the top-right marker", BoardAxis.X, stage[2] - stage[0]),
                VerificationTarget("stage-height", "Blank stage height: bottom edge of the top-left marker to top edge of the bottom-left marker", BoardAxis.Y, stage[3] - stage[1]),
                VerificationTarget("pitch-x", "Top row: left edge of the first marker to left edge of the second marker", BoardAxis.X, l.pitchMm),
                VerificationTarget("pitch-y", "Left column: top edge of the first marker to top edge of the second marker", BoardAxis.Y, l.pitchMm),
                VerificationTarget("marker-side", "Side of the top-left marker (black square, outer edge)", BoardAxis.X, l.markerMm),
            )
        }

        private fun gridTargets(l: BoardLayout, scaleBarMm: Double): List<VerificationTarget> = listOf(
            VerificationTarget("scale-bar", "Printed scale bar, end to end", BoardAxis.X, scaleBarMm),
            VerificationTarget("board-width", "Board width: left edge of the first marker to right edge of the last marker in the top row", BoardAxis.X, BoardSvg.boardWidthMm(l)),
            VerificationTarget("board-height", "Board height: top edge of the first marker to bottom edge of the last marker in the left column", BoardAxis.Y, BoardSvg.boardHeightMm(l)),
            VerificationTarget("pitch-span-x", "Bottom row: left edge of the first marker to left edge of the last marker", BoardAxis.X, (l.cols - 1) * l.pitchMm),
            VerificationTarget("pitch-span-y", "Right column: top edge of the first marker to top edge of the last marker", BoardAxis.Y, (l.rows - 1) * l.pitchMm),
            VerificationTarget("marker-side", "Side of the top-left marker (black square, outer edge)", BoardAxis.X, l.markerMm),
        )
    }
}
