package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.PlanItemId
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AssociationRuleTest {
    private val a = PlanItemId("pi-a")
    private val b = PlanItemId("pi-b")
    private fun at(ms: Long) = ClockStamp("boot", ms * 1_000_000, Instant.fromEpochMilliseconds(1_700_000_000_000 + ms))
    private val w = RuleWindows(contestedMs = 500, duplicateMs = 1000)
    private fun active(since: Long, prev: PlanItemId? = null, id: PlanItemId = a, jaw: ContactMode = ContactMode.OUTSIDE) =
        ActiveItem(id, at(since), prev, jaw, InstrumentType.CALIPER)

    private fun input(
        now: Long = 10_000, value: String = "10.00", method: CaptureMethod = CaptureMethod.BUTTON_ON_INSTRUMENT,
        type: InstrumentType = InstrumentType.CALIPER, last: LastCapture? = null, active: ActiveItem? = active(0),
        pending: Set<PlanItemId> = emptySet(), declared: ContactMode? = null,
    ) = RuleInput(at(now), Decimal.parse(value), method, type, last, active, pending, declared, w)

    @Test fun bindsToTheActiveItem() = assertEquals(Decision.Bind(a), AssociationRule.decide(input()))

    @Test fun noActiveItemGoesToTray() {
        assertEquals(Decision.Tray(Attention.UNASSIGNED), AssociationRule.decide(input(active = null)))
    }

    @Test fun settlingItemCannotTakeTheReading() {
        // the item becomes active at t=10_800; the reading arrives at 10_000 (rule 1: never bind to a later-active item)
        assertEquals(Decision.Tray(Attention.UNASSIGNED), AssociationRule.decide(input(active = active(since = 10_800))))
    }

    @Test fun wrongInstrumentClassGoesToTray() {
        assertEquals(Decision.Tray(Attention.INSTRUMENT_MISMATCH), AssociationRule.decide(input(type = InstrumentType.MICROMETER)))
    }

    @Test fun duplicateWithinWindowIsLoggedOnly() {
        val last = LastCapture(Decimal.parse("10.00"), CaptureMethod.BUTTON_ON_INSTRUMENT, at(9_500))
        assertEquals(Decision.Duplicate, AssociationRule.decide(input(last = last)))
        assertEquals(Decision.Bind(a), AssociationRule.decide(input(value = "10.01", last = last)))
        assertEquals(Decision.Bind(a), AssociationRule.decide(input(method = CaptureMethod.STREAM_USER_TAP, last = last)))
        assertEquals(Decision.Bind(a), AssociationRule.decide(input(last = last.copy(at = at(8_000)))))
    }

    @Test fun pendingCaptureOfTheActiveItemIsARetake() {
        assertEquals(Decision.Retake, AssociationRule.decide(input(pending = setOf(a))))
    }

    @Test fun pendingCaptureOfAnotherItemAsks() {
        assertEquals(Decision.AskPending(setOf(b)), AssociationRule.decide(input(pending = setOf(b))))
    }

    @Test fun recentlyChangedActiveItemIsContested() {
        assertEquals(Decision.Contested(b, a), AssociationRule.decide(input(now = 10_200, active = active(since = 10_000, prev = b))))
        assertEquals(Decision.Bind(a), AssociationRule.decide(input(now = 10_600, active = active(since = 10_000, prev = b))))
    }

    @Test fun declaredJawMismatchAsksButMatchBinds() {
        assertEquals(Decision.ModeMismatch(a, ContactMode.INSIDE), AssociationRule.decide(input(declared = ContactMode.INSIDE)))
        assertEquals(Decision.Bind(a), AssociationRule.decide(input(declared = ContactMode.OUTSIDE)))
    }

    @Test fun plausibilityBands() {
        val o = SessionOptions()
        fun v(value: Double, expected: Double?, sp: Double? = 0.02) =
            Plausibility.verdict(value, Plausibility.z(value, expected, sp, 0.01), 150.0, 0.05, o)
        assertEquals(Verdict.PLAUSIBLE, v(10.01, 10.0))
        assertEquals(Verdict.SUSPICIOUS, v(10.1, 10.0))
        assertEquals(Verdict.IMPLAUSIBLE, v(12.0, 10.0))
        assertEquals(Verdict.UNKNOWN, v(10.0, null))
        assertEquals(Verdict.IMPLAUSIBLE, v(-1.0, 10.0))
        assertEquals(Verdict.IMPLAUSIBLE, v(200.0, 10.0))
        assertEquals(Verdict.IMPLAUSIBLE, v(0.02, 10.0))
        assertNull(Plausibility.z(10.0, null, 0.1, 0.1))
    }
}
