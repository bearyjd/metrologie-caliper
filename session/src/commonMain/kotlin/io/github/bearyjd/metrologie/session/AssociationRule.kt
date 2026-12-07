package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.PlanItemId
import kotlin.math.abs
import kotlin.math.sqrt

/** Plausibility verdict at capture (GUIDED_METROLOGY 7.2). */
internal enum class Verdict { PLAUSIBLE, SUSPICIOUS, IMPLAUSIBLE, UNKNOWN }

/** The ACTIVE item as the rule sees it. [since] is when it became active (for a settling item: when it will be). */
internal data class ActiveItem(
    val id: PlanItemId,
    val since: ClockStamp,
    /** The item that was active before it, if any (null for the first activation after opening). */
    val previous: PlanItemId?,
    val jaw: ContactMode,
    val needs: InstrumentType,
)

internal data class LastCapture(val value: Decimal, val method: CaptureMethod, val at: ClockStamp)

internal data class RuleWindows(val contestedMs: Long, val duplicateMs: Long)

internal data class RuleInput(
    val receivedAt: ClockStamp,
    val value: Decimal,
    val method: CaptureMethod,
    val instrumentType: InstrumentType,
    val last: LastCapture?,
    val active: ActiveItem?,
    /** Items that have an unconfirmed (PROPOSED) capture bound to them. */
    val pendingItems: Set<PlanItemId>,
    /** The jaw mode the user last declared for the sending instrument, or null if never declared. */
    val declaredJaw: ContactMode?,
    val windows: RuleWindows,
)

/** Outcome of the association rule (GUIDED_METROLOGY 6.2 flowchart). */
internal sealed interface Decision {
    /** Same value, same method, within the duplicate window: log only. */
    data object Duplicate : Decision

    /** No ACTIVE item, still settling, or wrong instrument class: the reading goes to the tray. */
    data class Tray(val why: Attention) : Decision

    /** An unconfirmed capture of the active item exists: the new reading is its retake (rule 5). */
    data object Retake : Decision

    /** An unconfirmed capture of another item exists: ask. */
    data class AskPending(val otherItems: Set<PlanItemId>) : Decision

    /** The active item changed within the contested window: ask between [previous] and [active]. */
    data class Contested(val previous: PlanItemId, val active: PlanItemId) : Decision

    data class ModeMismatch(val item: PlanItemId, val declared: ContactMode) : Decision

    data class Bind(val item: PlanItemId) : Decision
}

/** The pure association rule. One ACTIVE item, one binding; never binds to an item that became active later (rule 1). */
internal object AssociationRule {
    fun decide(i: RuleInput): Decision {
        val last = i.last
        if (last != null && last.method == i.method && last.value.valueEquals(i.value)) {
            val gapNs = i.receivedAt.nanosSince(last.at)
            if (gapNs != null && gapNs in 0..(i.windows.duplicateMs * 1_000_000)) return Decision.Duplicate
        }
        val a = i.active ?: return Decision.Tray(Attention.UNASSIGNED)
        // Rule 1 and 3: an item that is not active yet (settling) cannot take the reading.
        val sinceNs = i.receivedAt.nanosSince(a.since)
        if (sinceNs != null && sinceNs < 0) return Decision.Tray(Attention.UNASSIGNED)
        if (a.needs != i.instrumentType) return Decision.Tray(Attention.INSTRUMENT_MISMATCH)
        if (a.id in i.pendingItems) return Decision.Retake
        val others = i.pendingItems - a.id
        if (others.isNotEmpty()) return Decision.AskPending(others)
        val prev = a.previous
        if (prev != null && sinceNs != null && sinceNs < i.windows.contestedMs * 1_000_000) return Decision.Contested(prev, a.id)
        val d = i.declaredJaw
        if (d != null && d != a.jaw) return Decision.ModeMismatch(a.id, d)
        return Decision.Bind(a.id)
    }
}

/** Plausibility of a bound reading against the planner's prediction (GUIDED_METROLOGY 7.2). */
internal object Plausibility {
    /** `z = (r - h) / sqrt(sigmaPred^2 + sigmaRead^2)`, or null if there is no prediction. */
    fun z(valueMm: Double, expectedMm: Double?, predictedSigma: Double?, readSigma: Double): Double? {
        if (expectedMm == null || !expectedMm.isFinite()) return null
        val sp = predictedSigma ?: 0.0
        val den = sqrt(sp * sp + readSigma * readSigma)
        if (!(den > 0.0)) return null
        return (valueMm - expectedMm) / den
    }

    /**
     * Implausible also when negative, beyond the instrument range, or inside the jaws-closed band for a non-zero item;
     * without a prediction the verdict is UNKNOWN (treated as needing a tap, never as plausible).
     */
    fun verdict(valueMm: Double, z: Double?, rangeMm: Double, zeroBandMm: Double, o: SessionOptions): Verdict = when {
        valueMm < 0.0 || valueMm > rangeMm || abs(valueMm) <= zeroBandMm -> Verdict.IMPLAUSIBLE
        z == null -> Verdict.UNKNOWN
        abs(z) < o.plausibleZ -> Verdict.PLAUSIBLE
        abs(z) <= o.suspiciousZ -> Verdict.SUSPICIOUS
        else -> Verdict.IMPLAUSIBLE
    }
}
