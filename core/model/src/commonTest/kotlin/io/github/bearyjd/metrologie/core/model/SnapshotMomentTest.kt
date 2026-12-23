package io.github.bearyjd.metrologie.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** Which records of a ledger a stored snapshot is judged by (I-3, I-7). */
class SnapshotMomentTest {
    private fun at(boot: String, nanos: Long) = T.stamp().copy(bootId = boot, bootNanos = nanos)
    private fun state(vararg at: ClockStamp?, profile: ExportProfile = ExportProfile.SHARE) = ProjectState(
        "p", exportProfile = profile, ledgerMarks = mapOf("measurements" to at.mapIndexed { i, a -> LedgerMark("h$i", a, i + 1) }, "features" to listOf(LedgerMark("f0", null, 1))),
    )
    private fun ProjectState.moment(at: ClockStamp, vararg heads: Pair<String, String>) = recordsAt("measurements", mapOf(*heads), at, ledgerMarks.getValue("measurements").size)

    private val three = state(at("a", 10), at("a", 20), at("a", 30))

    @Test fun aKnownHeadIsExactWhateverTheStampSays() {
        assertEquals(2..2, three.moment(at("a", 99), "measurements" to "h1"))
        assertEquals(0..0, three.moment(at("a", 99), "features" to "f0"), "no head although others are known: the ledger was empty")
    }

    @Test fun anUnknownHeadInARedactedPackageGoesByTheStamps() {
        assertEquals(2..2, three.moment(at("a", 25), "measurements" to "x"))
        assertEquals(1..2, three.moment(at("a", 20), "measurements" to "x"), "written at the same moment: before or after")
        assertEquals(3..3, three.moment(at("a", 40), "measurements" to "x"))
        assertEquals(0..0, three.moment(at("a", 5), "features" to "x"))
    }

    @Test fun stampsOfAnotherBootAreNotCompared() {
        val s = state(at("a", 10), at("b", 5), null, at("b", 50))
        assertEquals(1..4, s.moment(at("a", 40), "measurements" to "x"))
        assertEquals(2..3, s.moment(at("b", 6), "measurements" to "x"))
        assertEquals(0..4, s.moment(at("c", 6), "measurements" to "x"))
    }

    /** Two phones with the same boot count wrote one ledger. */
    @Test fun stampsThatGoBackSayNothing() = assertEquals(0..3, state(at("7", 100), at("7", 200), at("7", 50)).moment(at("7", 150), "measurements" to "x"))

    /** One phone wrote the whole ledger and the other made the snapshot: only the export and import lines show the change of phone. */
    @Test fun aChangeOfPhoneCountsForEveryLedger() {
        fun with(vararg events: ClockStamp) = three.copy(ledgerMarks = three.ledgerMarks + ("project-events" to events.mapIndexed { i, a -> LedgerMark("e$i", a, i + 1) }))
        assertEquals(0..3, with(at("a", 5), at("a", 35), at("a", 1)).moment(at("a", 2), "measurements" to "x"))
        assertEquals(0..3, with(at("a", 35), at("b", 7), at("a", 1)).moment(at("a", 2), "measurements" to "x"), "another phone in between")
        assertEquals(3..3, with(at("a", 5), at("a", 35), at("a", 40)).moment(at("a", 50), "measurements" to "x"), "in order: the stamps count")
        assertEquals(2..2, with(at("a", 5), at("b", 35), at("b", 1)).moment(at("a", 25), "measurements" to "x"), "another boot id")
        assertEquals(2..2, with(at("a", 35), at("a", 1)).moment(at("a", 2), "measurements" to "h1"), "a known head needs no stamp")
    }

    @Test fun anUnknownHeadOutsideARedactedPackageMeansToday() {
        val s = state(at("a", 10), at("a", 20), profile = ExportProfile.FULL)
        assertEquals(2..2, s.moment(at("a", 15), "measurements" to "x"))
        assertEquals(2..2, s.moment(at("a", 15)))
        assertEquals(7..7, ProjectState("p").recordsAt("measurements", mapOf("measurements" to "x"), at("a", 1), 7), "no ledger lines given")
    }

    /** Two readings of one model that were never live together do not fit any moment of the range. */
    @Test fun oneMomentMustFitAllTheEvidence() {
        val base = T.baseline()
        val old = base.measurements.single()
        val new = old.copy(id = MeasurementId("m2"), revision = old.revision + 1, supersedes = old.id)
        val ir = base.modelIRs.single()
        val s = base.copy(
            measurements = listOf(old, new), exportProfile = ExportProfile.SHARE,
            ledgerMarks = mapOf("measurements" to listOf(LedgerMark("h0", at("other", 1), 1), LedgerMark("h1", at("other", 2), 2))),
        )
        fun problems(ids: List<String>) = ProjectValidator.i3(s.copy(readingGroups = emptyList(), modelIRs = listOf(ir.copy(parameters = ir.parameters.map { p ->
            p.copy(evidence = ids.map { id -> p.evidence.first { it.kind == EvidenceKind.MEASUREMENT }.copy(id = id) })
        })))).map { it.message }.distinct()
        assertEquals(emptyList(), problems(listOf(old.id.v)))
        assertEquals(emptyList(), problems(listOf("m2")))
        assertEquals(listOf("evidence ${old.id.v} is superseded"), problems(listOf(old.id.v, "m2")))
    }
}
