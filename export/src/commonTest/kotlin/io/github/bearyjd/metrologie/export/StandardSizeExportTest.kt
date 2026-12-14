package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.AssumptionId
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.EvidenceKind
import io.github.bearyjd.metrologie.core.model.EvidenceRef
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.ParamRef
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.StandardSizeChoice
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StandardSizeExportTest {
    private val context = ExportContext("foss", null, "0.1.0", createdWall = "2026-01-01T00:00:00Z")
    private val sizes = mapOf("D" to 31.6, "L" to 47.2, "Di" to 16.0)

    private val record = Assumption(
        id = AssumptionId("standard-size:Di"), revision = 1, kind = AssumptionKind.STANDARD_SIZE, active = true,
        targets = listOf(ParamRef("ti-1", "Di")), nominal = Quantity.mm("16"), decision = Confirmation.CONFIRMED_BY_USER,
        testStatus = AssumptionTestStatus.UNTESTED, proposedBy = ValueSource.USER_ASSUMPTION,
        standardSize = StandardSizeChoice("bearing:M8-16-4:D", MeasurementId("m-3"), 16.04, 0.04),
    )

    private val cited = GoldenProjects.block().state.measurements.first()
    private val evidence = listOf(cited, cited.copy(id = MeasurementId("m-3"), value = Quantity.mm("16.04")))

    private fun ir(assumption: Assumption = record, valueClass: ValueClass = ValueClass.ASSUMED): ModelIR {
        val base = syntheticIr("cylinder_hollow", sizes)
        return base.copy(
            assumptions = listOf(assumption),
            parameters = base.parameters.map {
                if (it.name != "Di") it else it.copy(valueClass = valueClass, evidence = it.evidence + EvidenceRef(EvidenceKind.ASSUMPTION, "standard-size:Di"))
            },
        )
    }

    @Test fun theExportSaysAssumedWithNominalReadingDifferenceAndSource() {
        val bundle = ExportSuite.generate(ExportModel.from(ir(), measurements = evidence), context)
        val header = bundle.file("export.json").bytes.decodeToString()
        for (part in listOf(
            "\"standardSizes\"", "\"nominalMm\": 16,", "\"readingMm\": 16.04,", "\"differenceMm\": 0.04,", "\"readingId\": \"m-3\"",
            "\"sizeId\": \"bearing:M8-16-4:D\"", "\"acceptedBy\": \"CONFIRMED_BY_USER\"", "\"licence\": \"Apache-2.0\"",
            "bd0ad3c0de32b0e192a1dc5974ab17675be2bb21", "single_row_deep_groove_ball_bearing_parameters.csv",
        )) assertTrue(part in header, "$part\n$header")
        val script = bundle.files.single { it.path.endsWith("_build123d.py") }.bytes.decodeToString()
        assertTrue(
            "ASSUMED standard size, not measured: Di = 16 mm" in script && "reading 16.04 mm, reading minus nominal 0.04 mm" in script, script,
        )
        assertTrue("\nDi = 16" in script, script)
        val bore = Regex("\"name\": \"Di\",[^}]*?\"valueClass\": \"(\\w+)\"").find(header)!!.groupValues[1]
        assertEquals("ASSUMED", bore)
    }

    @Test fun anExportWithoutOneSaysNothingAboutStandardSizes() {
        val bundle = ExportSuite.generate(syntheticModel("cylinder_hollow", sizes), context)
        for (file in bundle.files) assertFalse("standard size" in file.bytes.decodeToString().lowercase(), file.path)
        assertFalse("standardSizes" in bundle.file("export.json").bytes.decodeToString())
    }

    /** The record arrives from a ledger, so from any imported project. */
    @Test fun aRecordThatDoesNotAgreeWithTheTableOrTheModelRefusesTheExport() {
        val bad = listOf(
            ir(record.copy(standardSize = null)),
            ir(record.copy(standardSize = record.standardSize!!.copy(sizeId = "bearing:x\nimport os"))),
            ir(record.copy(nominal = Quantity.mm("16.02"))),
            ir(valueClass = ValueClass.MEASURED),
            ir(record.copy(id = AssumptionId("standard-size:other"))),
        )
        for (model in bad) {
            val reasons = assertFailsWith<ExportRefused> { ExportModel.from(model, measurements = evidence) }.reasons.joinToString()
            assertTrue("standard size" in reasons && "import os" !in reasons, reasons)
        }
    }

    /** What a record says about its reading is written into the files, so it must be what the reading says. */
    @Test fun aRecordThatDoesNotAgreeWithItsReadingRefusesTheExport() {
        val choice = record.standardSize!!
        val bad = listOf(
            choice.copy(measurementId = MeasurementId("m-999")),
            choice.copy(readingMm = 16.03, differenceMm = 0.03),
            choice.copy(differenceMm = 9.0),
        )
        for (lie in bad) {
            val reasons = assertFailsWith<ExportRefused> {
                ExportModel.from(ir(record.copy(standardSize = lie)), measurements = evidence)
            }.reasons.joinToString()
            assertTrue("standard size" in reasons, reasons)
        }
    }

    @Test fun theDeviationReportSaysWhichValuesDoNotFollowTheirReadings() {
        val row = DeviationRow("Di", 16.0, ValueClass.ASSUMED, true, listOf(ComparedReading("m-3", "dia_i_a", 16.04, 16.0, 0.01)))
        val report = DeviationReport("ex-0123456789ab", false, true, listOf(row), held = setOf("Di"))
        for (text in listOf(report.json(), report.markdown())) assertTrue("Held at an accepted standard size: Di." in text, text)
        assertFalse("standard size" in DeviationReport("ex-0123456789ab", false, true, listOf(row)).markdown())
    }
}
