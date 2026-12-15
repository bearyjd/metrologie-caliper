package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionId
import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.ParamRef
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.StandardSizeChoice
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class StandardSizesTest {
    private val hollow = ConstraintModel.of(Templates.byId("cylinder_hollow")!!)
    private val truth = mapOf("D" to 27.40, "H" to 36.80, "Di" to 16.04)
    private val readings = listOf("dia_a", "len_H", "dia_i_a", "wall").map { hollow.read(it, truth) }

    private fun choice(
        param: String = "Di", nominal: String = "16", size: String = "bearing:M8-16-4:D", reading: String = "m-dia_i_a",
        active: Boolean = true, decision: Confirmation = Confirmation.CONFIRMED_BY_USER,
    ) = Assumption(
        id = AssumptionId("standard-size:$param"), revision = 1, kind = AssumptionKind.STANDARD_SIZE, active = active,
        targets = listOf(ParamRef("ti-1", param)), nominal = Quantity.mm(nominal), decision = decision,
        testStatus = AssumptionTestStatus.UNTESTED, proposedBy = ValueSource.USER_ASSUMPTION,
        // What a record says about the reading is not believed: it is taken from the reading itself.
        standardSize = StandardSizeChoice(size, MeasurementId(reading), 999.0, 999.0),
    )

    private fun Analysis.ir() = toModelIR("ir-1", emptyMap(), ClockStamp("boot", 1, Instant.fromEpochMilliseconds(0)))

    private fun applied(vararg records: Assumption, analysis: Analysis = hollow.analyse(readings)) =
        analysis.applyStandardSizes(analysis.ir(), records.toList())

    @Test fun anAcceptedSizeReplacesTheValueAsAssumedAndKeepsTheReading() {
        val analysis = hollow.analyse(readings)
        val before = analysis.ir().parameters.associateBy { it.name }
        assertEquals(ValueClass.MEASURED, before.getValue("Di").valueClass)
        val result = applied(choice(), analysis = analysis)
        assertEquals(setOf("Di"), result.held)
        assertEquals(emptyList(), result.notApplied)
        val after = result.ir.parameters.associateBy { it.name }
        val bore = after.getValue("Di")
        assertEquals(16.0, bore.posterior.mean)
        assertEquals(before.getValue("Di").posterior.sigma, bore.posterior.sigma)
        assertEquals(ValueClass.ASSUMED, bore.valueClass)
        assertEquals(ValueSource.USER_ASSUMPTION, bore.posterior.source)
        assertEquals(listOf("standard-size:Di"), bore.evidence.filter { it.kind == EvidenceKind.ASSUMPTION }.map { it.id })
        assertTrue(bore.evidence.any { it.kind == EvidenceKind.MEASUREMENT && it.id == "m-dia_i_a" })
        for (name in listOf("D", "H")) assertEquals(before.getValue(name), after.getValue(name))
        val record = result.ir.assumptions.single { it.kind == AssumptionKind.STANDARD_SIZE }
        assertEquals(16.04, record.standardSize!!.readingMm, 1e-12)
        assertEquals(0.04, record.standardSize!!.differenceMm, 1e-12)
        assertEquals(ValueClass.MEASURED, analysis.parameters.single { it.name == "Di" }.valueClass)
    }

    @Test fun aRecordThatIsNotAcceptedOrNotActiveChangesNothing() {
        for (record in listOf(choice(active = false), choice(decision = Confirmation.PROPOSED), choice(decision = Confirmation.REJECTED))) {
            val result = applied(record)
            assertEquals(emptySet(), result.held)
            assertEquals(hollow.analyse(readings).ir(), result.ir)
        }
    }

    @Test fun aRecordThatDoesNotHoldIsReportedAndNotApplied() {
        val refused = mapOf(
            "unknown size" to choice(size = "bearing:M8-16-4:x"),
            "nominal differs from the table" to choice(nominal = "16.02"),
            "reading gone" to choice(reading = "m-gone"),
            "reading of something else" to choice(reading = "m-len_H"),
            "no such parameter" to choice(param = "Dx"),
            "not a diameter" to choice(param = "H"),
            "a shaft size for a bore" to choice(size = "bearing:M8-16-4:d", nominal = "8"),
            "too far from the reading" to choice(size = "bearing:M5-16-5:D", nominal = "16"),
        )
        for ((why, record) in refused - "too far from the reading") {
            val result = applied(record)
            assertEquals(emptySet(), result.held, why)
            assertEquals(1, result.notApplied.size, why)
            assertEquals(hollow.analyse(readings).ir(), result.ir, why)
        }
        val far = hollow.analyse(listOf("dia_a", "len_H", "dia_i_a").map { hollow.read(it, truth + ("Di" to 16.20)) })
        assertEquals(emptySet(), applied(refused.getValue("too far from the reading"), analysis = far).held)
    }

    /** The user accepted on one reading; later readings that move the fit away from the size take it back. */
    @Test fun aLaterReadingThatMovesTheFitAwayStopsTheSize() {
        val later = hollow.analyse(readings.take(3) + hollow.read("dia_i_b", truth + ("Di" to 16.20)))
        val result = applied(choice(), analysis = later)
        assertEquals(emptySet(), result.held)
        assertEquals(1, result.notApplied.size)
    }

    @Test fun aSharedDiameterCarriesToTheHolesTiedToIt() {
        val plate = ConstraintModel.of(Templates.plateWithHoles(2, 2))
        val t = plateTruth().mapValues { if (it.key.startsWith("d_")) 5.47 else it.value } + ("d" to 5.47)
        val ids = listOf("len_L", "len_W", "len_T", "dia_0_0", "pitch_lig_x_0_0", "pitch_lig_y_0_0", "edge_near_x_0", "edge_near_y_0")
        assertEquals("d", plate.diameterTarget("dia_0_0"))
        val analysis = plate.analyse(ids.map { plate.read(it, t) })
        val result = applied(choice("d", "5.5", "clearance:M5:normal", "m-dia_0_0"), analysis = analysis)
        assertEquals(setOf("d", "d_0_0", "d_0_1", "d_1_0", "d_1_1"), result.held)
        for (p in result.ir.parameters.filter { it.name in result.held }) {
            assertEquals(5.5, p.posterior.mean, p.name)
            assertEquals(ValueClass.ASSUMED, p.valueClass, p.name)
        }
        assertEquals(analysis.ir().parameters.filter { it.name !in result.held }, result.ir.parameters.filter { it.name !in result.held })
        assertEquals("d_0_0", plate.withAssumption("equal_diameter", false).diameterTarget("dia_0_0"))
    }

    /** A later revision of the same capture, as Undo writes it, keeps the size only while it reads the same. */
    @Test fun aRecordFollowsItsCaptureWhileTheValueIsUnchanged() {
        val analysis = hollow.analyse(readings)
        val value = analysis.readings.single { it.id.v == "m-dia_i_a" }.valueMm
        val earlier = choice(reading = "m-earlier").let { it.copy(standardSize = it.standardSize!!.copy(readingMm = value)) }
        val oneCapture = { id: MeasurementId -> if (id.v == "m-earlier") "m-dia_i_a" else id.v }

        val result = analysis.applyStandardSizes(analysis.ir(), listOf(earlier), oneCapture)
        assertEquals(setOf("Di"), result.held)
        assertEquals(MeasurementId("m-dia_i_a"), result.ir.assumptions.single().standardSize!!.measurementId)

        val otherValue = earlier.copy(standardSize = earlier.standardSize!!.copy(readingMm = value + 0.01))
        assertEquals(emptySet(), analysis.applyStandardSizes(analysis.ir(), listOf(otherValue), oneCapture).held)
        assertEquals(emptySet(), analysis.applyStandardSizes(analysis.ir(), listOf(earlier)).held)
    }

    /** The reasons reach the view and the exported files, so no text of a record may be in them. */
    @Test fun aReasonNamesOnlyParametersOfTheModel() {
        val result = applied(choice(param = "Dx\nimport os"))
        assertEquals(listOf("the accepted standard size for an unknown parameter was not applied: the reading it was accepted for no longer gives this diameter"), result.notApplied)
    }

    @Test fun onlyDiameterTechniquesHaveATarget() {
        assertEquals("Di", hollow.diameterTarget("dia_i_a"))
        assertEquals("D", hollow.diameterTarget("dia_a"))
        assertNull(hollow.diameterTarget("wall"))
        assertNull(hollow.diameterTarget("len_H"))
        assertNull(hollow.diameterTarget("nothing"))
    }

    @Test fun aModelHoldingAnAssumedSizeIsNotVerified() {
        val analysis = hollow.analyse(readings)
        val verified = analysis.ir().copy(status = ModelStatus.VERIFIED)
        assertEquals(ModelStatus.DETERMINED_UNVERIFIED, analysis.applyStandardSizes(verified, listOf(choice())).ir.status)
        assertEquals(ModelStatus.VERIFIED, analysis.applyStandardSizes(verified, emptyList()).ir.status)
    }
}
