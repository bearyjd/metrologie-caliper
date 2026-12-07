package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import kotlin.math.abs

/**
 * Parameters of the stable-reading rule (GUIDED_METROLOGY section 5.1). All defaults are HYPOTHESIS figures from
 * that document, not measurements; they are stored with every capture so the rule that fired is auditable.
 */
data class StableParams(
    /** S1 window `W`. */
    val windowNanos: Long = 300_000_000,
    /** S1 tolerance `k` in counts (1..3 adjustable). */
    val kCounts: Int = 1,
    /** S2 minimum samples inside the window. */
    val nMin: Int = 3,
    /** S4 "jaws closed" band around zero, mm. */
    val zeroBandMm: Double = 0.05,
    /** S5 re-arm distance `R`, mm. */
    val rearmMm: Double = 1.0,
    /**
     * For instruments in "send only on change" mode (Sylvac `SVR1`): a resting value produces no samples, so S2 is
     * waived and the held value is judged by time alone. Off by default.
     */
    val sendOnChange: Boolean = false,
    val ruleVersion: String = "stable/1",
)

/** One streaming sample; [mm] is null for an invalid sample (S3). [mm] is canonical (mm or degrees). */
data class StableSample(val timeNanos: Long, val mm: Double?, val exact: Decimal? = null, val mode: MeasureMode? = null) {
    companion object {
        /** From a decoded LIVE reading; null for readings that are not scalar lengths/angles with an exact or approximate value. */
        fun of(r: DecodedEvent.Reading): StableSample? {
            val t = r.at.bootNanos
            if (!r.valid || r.value == null) return StableSample(t, null, null, r.mode)
            val m = r.value!!.magnitude
            return StableSample(t, m.asDouble, (m as? Magnitude.Exact)?.d, r.mode)
        }
    }
}

/** Per-capture context supplied by the caller (planner / association engine). */
data class StableContext(
    /** S4 exemption: the active item is a zero check. */
    val zeroCheckActive: Boolean = false,
    /** S8: false when the plausibility check (GUIDED_METROLOGY section 7.2) rejects the value. */
    val plausible: Boolean = true,
    /** S7 (optional, Level 4+): null when tracking does not exist, otherwise whether tag visibility/speed are acceptable. */
    val trackingOk: Boolean? = null,
    /** Dimension of the active reading; the S4 zero band applies to lengths only. */
    val dimension: Dimension = Dimension.LENGTH,
)

data class StableState(
    val samples: List<StableSample> = emptyList(),
    val armed: Boolean = true,
    val lastCaptured: Double? = null,
    val discardedAt: Double? = null,
)

sealed interface StableOutput {
    /**
     * S1-S8 hold. [parameters] and [medianMm] belong in the measurement's provenance. [modeNote] is non-null when
     * the instrument is in min/max/delta mode (S6: capture allowed but typed as such, app-side hold rules off).
     */
    data class Captured(
        val timeNanos: Long, val mm: Double, val exact: Decimal?, val medianMm: Double, val samplesInWindow: Int,
        val mode: MeasureMode?, val modeNote: String?, val parameters: StableParams,
    ) : StableOutput

    /** S8: stable but implausible; discarded from capture, kept in the raw log, shown as a note. */
    data class Discarded(val timeNanos: Long, val mm: Double, val reason: String) : StableOutput
}

data class StableStep(val state: StableState, val output: StableOutput? = null)

/**
 * Stable-reading detector for **streaming drivers only** (Sylvac SDS, ESP32 profiles that stream); HID wedge calipers
 * send one value per button press and never reach this. Pure and deterministic: state in, state and at most one
 * output out. Feed it every LIVE sample, and call [tick] on a timer too, because an instrument in "send only on
 * change" mode (SMS `SVR1`) stops sending while resting; the last sample is then held.
 *
 * Window semantics (HYPOTHESIS, documented): the evaluation window is `[now - W, now]` plus the single most recent
 * sample before it (the value held at the window start). Coverage requires that held sample to exist, so a burst of
 * quick samples right after the jaws move cannot be "stable". S2 counts only samples inside the window.
 *
 * Unverified: notification rate (sets achievable `nMin`), tremor behaviour at 0.01 mm, drift cases.
 */
class StableReadingDetector(private val params: StableParams = StableParams(), private val resolutionStep: Double) {
    init { require(resolutionStep > 0) { "resolution step must be positive" } }

    fun onSample(state: StableState, sample: StableSample, ctx: StableContext = StableContext()): StableStep {
        var s = state.copy(samples = (state.samples + sample).sortedBy { it.timeNanos })
        val v = sample.mm
        if (v != null) {
            if (!s.armed && s.lastCaptured != null && abs(v - s.lastCaptured!!) > params.rearmMm) s = s.copy(armed = true)
            if (s.discardedAt != null && abs(v - s.discardedAt!!) > params.rearmMm) s = s.copy(discardedAt = null)
        }
        return evaluate(s, sample.timeNanos, ctx)
    }

    fun tick(state: StableState, nowNanos: Long, ctx: StableContext = StableContext()): StableStep = evaluate(state, nowNanos, ctx)

    /** Active item changed: re-arm (S5). */
    fun onItemChanged(state: StableState): StableState = state.copy(armed = true, lastCaptured = null, discardedAt = null)

    private fun evaluate(state: StableState, now: Long, ctx: StableContext): StableStep {
        val start = now - params.windowNanos
        val inWindow = state.samples.filter { it.timeNanos >= start }
        val before = state.samples.lastOrNull { it.timeNanos < start }
        val l = listOfNotNull(before) + inWindow
        val pruned = state.copy(samples = l)
        if (l.isEmpty()) return StableStep(pruned)
        if (before == null) return StableStep(pruned) // coverage: no held sample at the window start
        if (l.any { it.mm == null }) return StableStep(pruned) // S3
        if (!params.sendOnChange && inWindow.size < params.nMin) return StableStep(pruned) // S2
        val values = l.map { it.mm!! }
        val median = median(values)
        val tol = params.kCounts * resolutionStep * (1 + 1e-9)
        if (values.any { abs(it - median) > tol }) return StableStep(pruned) // S1
        val last = l.last()
        val v = last.mm!!
        if (!ctx.zeroCheckActive && ctx.dimension == Dimension.LENGTH && abs(v) <= params.zeroBandMm) return StableStep(pruned) // S4
        if (!pruned.armed) return StableStep(pruned) // S5
        if (ctx.trackingOk == false) return StableStep(pruned) // S7
        if (!ctx.plausible) { // S8
            if (pruned.discardedAt != null && abs(v - pruned.discardedAt) <= params.rearmMm) return StableStep(pruned)
            return StableStep(pruned.copy(discardedAt = v), StableOutput.Discarded(last.timeNanos, v, "stable value failed the plausibility check"))
        }
        val mode = last.mode
        val note = if (mode == null || mode == MeasureMode.UNDEFINED) null else "instrument in $mode mode; app-side hold rules disabled"
        val out = StableOutput.Captured(last.timeNanos, v, last.exact, median, inWindow.size, mode, note, params)
        return StableStep(pruned.copy(armed = false, lastCaptured = v, discardedAt = null), out)
    }

    private fun median(v: List<Double>): Double {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }
}
