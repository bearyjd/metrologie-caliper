package io.github.bearyjd.metrologie.testing.fixtures

import io.github.bearyjd.metrologie.core.model.*

/**
 * Three golden projects (4-hole plate, block, cylinder) as model objects plus the exact JSON/JSONL they serialise to.
 * All numbers are synthetic (source = simulated transport); none is a measurement and none supports an accuracy claim.
 * They are deterministic: calling a factory twice yields identical bytes.
 */
public object GoldenProjects {
    public fun all(): List<GoldenProject> = listOf(fourHolePlate(), block(), cylinder())

    private fun p(instance: String, name: String) = ParamRef(instance, name)

    private fun planItem(
        templateHash: String, feature: String, technique: String, targets: List<ParamRef>, measurements: List<String>,
        status: PlanStatus, contact: ContactMode = ContactMode.OUTSIDE, role: PlanRole = PlanRole.REQUIRED, priority: Double = 1.0,
    ) = PlannedMeasurement(
        id = PlanItemId.stable(templateHash, FeatureId(feature), technique, targets), featureId = FeatureId(feature), role = role,
        quantity = MeasuredQuantity.LENGTH, technique = TechniqueRef(technique, contact), targets = targets,
        geometry = ContactGeometry(FrameRef.Board("board-a4-charuco-8x12")), modelExpr = FunctionalRef("h-$technique", targets.associate { it.name to 1.0 }),
        instrument = InstrumentRec(InstrumentType.CALIPER, contact, why = "fixture"), expectedUncertainty = Fx.placeholderUncertainty(),
        measurementIds = measurements.map(::MeasurementId), priority = priority, score = ScoreBreakdown(1.0, 1.0, 1.0, 1.0, 1.0),
        status = status, instructions = Instructions("Measure $technique"), capture = CaptureHint.BUTTON,
    )

    private fun feature(id: String, kind: FeatureKind, role: String, params: List<ParamRef>) = Feature(
        id = FeatureId(id), revision = 1, kind = kind, templateRole = role, origin = FeatureOrigin.TEMPLATE, decision = FeatureDecision.CONFIRMED,
        frame = FrameRef.Board("board-a4-charuco-8x12"), valueClass = ValueClass.ESTIMATED, basis = "template instance (fixture)", params = params,
    )

    private fun param(name: String, mean: Double, sigma: Double, cls: ValueClass, evidence: List<EvidenceRef>, prior: Double?, nullSpace: Double = 0.0) =
        ParameterState(
            name, Dimension.LENGTH, prior?.let { Estimate(it, 2.0, ValueSource.TEMPLATE_DEFAULT, "template prior") },
            Estimate(mean, sigma, ValueSource.ESTIMATOR, "weighted least squares (fixture)"), cls, evidence, nullSpace,
        )

    private fun meas(id: String) = EvidenceRef(EvidenceKind.MEASUREMENT, id)

    private fun templateJson(id: String, params: List<String>) =
        """{"templateId":"$id","fixture":true,"parameters":[${params.joinToString(",") { "\"$it\"" }}]}"""

    /** Rectangular plate with four through holes: placeholder uncertainty, a rejected retake, a reassigned association. */
    public fun fourHolePlate(): GoldenProject {
        val b = ProjectBuilder("p-fixture-plate", "Bracket plate, 4 holes (synthetic fixture)")
        val th = b.template(templateJson("rect_plate_4_holes", listOf("L", "W", "T", "d", "ex", "px")))
        val ti = "ti-0001"
        b.templateInstance(TemplateInstance(ti, 1, "rect_plate_4_holes", th, mapOf("nx" to DiscreteChoice("2", Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION)),
            features = listOf(FeatureId("f-stock"), FeatureId("f-hole-0"), FeatureId("f-hole-1")), assumptions = listOf(AssumptionId("as-equal-d"))))
        b.feature(feature("f-stock", FeatureKind.PLATE, "stock", listOf(p(ti, "L"), p(ti, "W"), p(ti, "T"))))
        b.feature(feature("f-hole-0", FeatureKind.HOLE_THROUGH, "hole[0,0]", listOf(p(ti, "d"), p(ti, "ex"))))
        b.feature(feature("f-hole-1", FeatureKind.HOLE_THROUGH, "hole[1,0]", listOf(p(ti, "d"), p(ti, "px"))))
        val assumption = Assumption(AssumptionId("as-equal-d"), 1, null, AssumptionKind.EQUAL_DIAMETER, true, listOf(p(ti, "d")), null,
            Confirmation.CONFIRMED_BY_USER, emptyList(), AssumptionTestStatus.UNTESTED, null, ValueSource.USER_ASSUMPTION, Fx.user)
        b.assumption(assumption)

        b.reading("m-L-bad", "61.90", "len_L", "f-stock", listOf(p(ti, "L")), confirmation = Confirmation.REJECTED)
        b.reading("m-L", "60.12", "len_L", "f-stock", listOf(p(ti, "L")))
        b.reading("m-W", "40.05", "len_W", "f-stock", listOf(p(ti, "W")))
        b.reading("m-T", "6.00", "len_T", "f-stock", listOf(p(ti, "T")))
        b.reading("m-d", "8.01", "dia_d", "f-hole-0", listOf(p(ti, "d")), contact = ContactMode.INSIDE)
        b.reading("m-ex", "6.98", "lig_exN", "f-hole-0", listOf(p(ti, "ex"), p(ti, "d")))
        val (_, aPx) = b.reading("m-px", "28.04", "span_px", "f-hole-0", listOf(p(ti, "px"), p(ti, "d")))
        b.reassign(aPx!!, "a-m-px-r2", FeatureId("f-hole-1"))   // user moved the span from hole 0 to hole 1

        b.group(ReadingGroup("g-L", "len_L", listOf(MeasurementId("m-L")), AggregateRule.MEAN, 0.01, 0.015))
        for ((id, tech) in listOf("m-W" to "len_W", "m-T" to "len_T", "m-d" to "dia_d", "m-ex" to "lig_exN", "m-px" to "span_px"))
            b.group(ReadingGroup("g-$id", tech, listOf(MeasurementId(id)), AggregateRule.MEAN, 0.01, 0.015))

        val items = listOf(
            planItem(th, "f-stock", "len_L", listOf(p(ti, "L")), listOf("m-L-bad", "m-L"), PlanStatus.CONFIRMED),
            planItem(th, "f-stock", "len_W", listOf(p(ti, "W")), listOf("m-W"), PlanStatus.CONFIRMED),
            planItem(th, "f-stock", "len_T", listOf(p(ti, "T")), listOf("m-T"), PlanStatus.CONFIRMED),
            planItem(th, "f-hole-0", "dia_d", listOf(p(ti, "d")), listOf("m-d"), PlanStatus.CONFIRMED, ContactMode.INSIDE),
            planItem(th, "f-hole-0", "lig_exN", listOf(p(ti, "ex"), p(ti, "d")), listOf("m-ex"), PlanStatus.CONFIRMED),
            planItem(th, "f-hole-0", "span_px", listOf(p(ti, "px"), p(ti, "d")), listOf("m-px"), PlanStatus.CONFIRMED),
        )
        val heads = mapOf("measurements" to Sha256.hex("plate-heads"))
        b.snapshot(PlanSnapshot("ps-0001", th, heads, "planner-0.0.0-fixture", items, ModelStatus.DETERMINED_UNVERIFIED, Fx.stamp(20_000)))
        b.modelIr(ModelIR(
            "ir-0001", "rect_plate_4_holes", th, listOf(
                param("L", 60.12, 0.0231, ValueClass.MEASURED, listOf(meas("m-L")), 60.0),
                param("W", 40.05, 0.0231, ValueClass.MEASURED, listOf(meas("m-W")), 40.0),
                param("T", 6.00, 0.0231, ValueClass.MEASURED, listOf(meas("m-T")), 6.0),
                param("d", 8.01, 0.0231, ValueClass.MEASURED, listOf(meas("m-d"), EvidenceRef(EvidenceKind.ASSUMPTION, "as-equal-d")), 8.0),
                param("ex", 10.985, 0.0327, ValueClass.INFERRED, listOf(meas("m-ex"), meas("m-d")), 10.0),
                param("px", 20.03, 0.0327, ValueClass.INFERRED, listOf(meas("m-px"), meas("m-d")), 20.0),
            ), listOf(assumption), "gp-plate", ModelStatus.DETERMINED_UNVERIFIED, AccuracyClass.ROUGH, false,
            RedundancySummary(dof = 0, readings = 6, minRedundancyNumber = 0.0, threshold = 0.3),
            null, heads, "estimator-0.0.0-fixture", Fx.stamp(20_100),
        ))
        return b.build("fourHolePlate")
    }

    /** Block with repeated length readings in a ReadingGroup and a low-trust HID reading that is not evidence. */
    public fun block(): GoldenProject {
        val b = ProjectBuilder("p-fixture-block", "Rectangular block (synthetic fixture)")
        val th = b.template(templateJson("rect_block", listOf("L", "W", "H")))
        val ti = "ti-0001"
        b.templateInstance(TemplateInstance(ti, 1, "rect_block", th, features = listOf(FeatureId("f-block"))))
        b.feature(feature("f-block", FeatureKind.BLOCK, "stock", listOf(p(ti, "L"), p(ti, "W"), p(ti, "H"))))
        val lp = listOf(p(ti, "L"))
        b.reading("m-L1", "80.10", "len_L", "f-block", lp)
        b.reading("m-L2", "80.14", "len_L", "f-block", lp)
        b.reading("m-L3", "80.12", "len_L", "f-block", lp)
        b.reading("m-W", "50.02", "len_W", "f-block", listOf(p(ti, "W")))
        b.reading("m-H", "25.40", "len_H", "f-block", listOf(p(ti, "H")))
        b.reading("m-H-hid", "25.43", "len_H", "f-block", listOf(p(ti, "H")), confirmation = Confirmation.PROPOSED, capture = CaptureMethod.HID_WEDGE)
        b.group(ReadingGroup("g-L", "len_L", listOf("m-L1", "m-L2", "m-L3").map(::MeasurementId), AggregateRule.MEAN, 0.02, 0.015))
        b.group(ReadingGroup("g-W", "len_W", listOf(MeasurementId("m-W")), AggregateRule.MEAN, 0.01, 0.015))
        b.group(ReadingGroup("g-H", "len_H", listOf(MeasurementId("m-H")), AggregateRule.MEAN, 0.01, 0.015))
        val items = listOf(
            planItem(th, "f-block", "len_L", lp, listOf("m-L1", "m-L2", "m-L3"), PlanStatus.CONFIRMED),
            planItem(th, "f-block", "len_W", listOf(p(ti, "W")), listOf("m-W"), PlanStatus.CONFIRMED),
            planItem(th, "f-block", "len_H", listOf(p(ti, "H")), listOf("m-H", "m-H-hid"), PlanStatus.CONFIRMED),
        )
        val heads = mapOf("measurements" to Sha256.hex("block-heads"))
        b.snapshot(PlanSnapshot("ps-0001", th, heads, "planner-0.0.0-fixture", items, ModelStatus.DETERMINED_UNVERIFIED, Fx.stamp(20_000)))
        b.modelIr(ModelIR(
            "ir-0001", "rect_block", th, listOf(
                param("L", 80.12, 0.0189, ValueClass.MEASURED, listOf("m-L1", "m-L2", "m-L3").map(::meas), 80.0),
                param("W", 50.02, 0.0231, ValueClass.MEASURED, listOf(meas("m-W")), 50.0),
                param("H", 25.40, 0.0231, ValueClass.MEASURED, listOf(meas("m-H")), 25.0),
            ), emptyList(), "gp-block", ModelStatus.DETERMINED_UNVERIFIED, AccuracyClass.ROUGH, false,
            RedundancySummary(dof = 0, readings = 5, minRedundancyNumber = 0.0, threshold = 0.3), null, heads, "estimator-0.0.0-fixture", Fx.stamp(20_100),
        ))
        return b.build("block")
    }

    /**
     * Cylinder whose readings cite a (synthetic) gauge-block [CalibrationRecord.InstrumentCheck], so the model may be
     * VERIFIED under I-6/I-8. This demonstrates the positive path only; it is not evidence about any real caliper.
     */
    public fun cylinder(): GoldenProject {
        val b = ProjectBuilder("p-fixture-cylinder", "Cylinder (synthetic fixture)")
        val th = b.template(templateJson("cylinder", listOf("D", "L")))
        val ti = "ti-0001"
        val calId = CalibrationId("cal-check-001")
        val calRef = CalibrationRef(calId, 1)
        val u = Fx.checkedUncertainty(calId)
        b.templateInstance(TemplateInstance(ti, 1, "cylinder", th, features = listOf(FeatureId("f-cyl"))))
        b.feature(feature("f-cyl", FeatureKind.CYLINDER, "stock", listOf(p(ti, "D"), p(ti, "L"))))
        // Gauge-block readings feeding the check (taken before the check existed, so still PLACEHOLDER-based).
        b.reading("m-gb1", "25.00", "gauge", "f-cyl", emptyList(), associate = false)
        b.reading("m-gb2", "25.01", "gauge", "f-cyl", emptyList(), associate = false)
        b.calibration(CalibrationRecord.InstrumentCheck(
            calId, 1, null, b.tick(), mapOf("note" to "synthetic"), ResidualStats("rms_mm", 0.005, 2), null,
            InstrumentId("instr-sim-caliper"), listOf(ReferenceArtefact("GAUGE_BLOCK", Decimal.parse("25.000"), 0.001, "synthetic")),
            listOf(MeasurementId("m-gb1"), MeasurementId("m-gb2")), 0.005, null, 0.01, null, u,
        ))
        val dp = listOf(p(ti, "D"))
        for (i in 1..3) b.reading("m-D$i", listOf("30.02", "30.00", "30.01")[i - 1], "dia_D", "f-cyl", dp, uncertainty = u, calibrationRefs = listOf(calRef))
        b.reading("m-L", "100.03", "len_L", "f-cyl", listOf(p(ti, "L")), uncertainty = u, calibrationRefs = listOf(calRef))
        b.group(ReadingGroup("g-D", "dia_D", listOf("m-D1", "m-D2", "m-D3").map(::MeasurementId), AggregateRule.MEAN, 0.01, 0.01))
        b.group(ReadingGroup("g-L", "len_L", listOf(MeasurementId("m-L")), AggregateRule.MEAN, 0.01, 0.01))
        val items = listOf(
            planItem(th, "f-cyl", "dia_D", dp, listOf("m-D1", "m-D2", "m-D3"), PlanStatus.CONFIRMED),
            planItem(th, "f-cyl", "len_L", listOf(p(ti, "L")), listOf("m-L"), PlanStatus.CONFIRMED),
        )
        val heads = mapOf("measurements" to Sha256.hex("cyl-heads"))
        b.snapshot(PlanSnapshot("ps-0001", th, heads, "planner-0.0.0-fixture", items, ModelStatus.VERIFIED, Fx.stamp(20_000)))
        b.modelIr(ModelIR(
            "ir-0001", "cylinder", th, listOf(
                param("D", 30.01, 0.0098, ValueClass.MEASURED, listOf("m-D1", "m-D2", "m-D3").map(::meas), 30.0),
                param("L", 100.03, 0.012, ValueClass.MEASURED, listOf(meas("m-L")), 100.0),
            ), emptyList(), "gp-cylinder", ModelStatus.VERIFIED, AccuracyClass.HOBBY_CAD, true,
            RedundancySummary(dof = 0, readings = 4, minRedundancyNumber = 0.0, threshold = 0.3, waived = true),
            null, heads, "estimator-0.0.0-fixture", Fx.stamp(20_100),
        ))
        return b.build("cylinder")
    }
}
