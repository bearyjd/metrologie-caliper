package io.github.bearyjd.metrologie.core.model

import kotlin.time.Instant

/** Minimal valid baseline used by the invariant tests (richer builders live in :testing:fixtures). */
internal object T {
    const val TEMPLATE_HASH = "954e0fa9348385e8b1b9398921d55c9962b0b83a134dd8407ecaa4df75d39136"
    val hex64 = "a".repeat(64)

    fun stamp(nanos: Long = 1_000, boot: String = "b-1") = ClockStamp(boot, nanos, Instant.parse("2026-12-06T14:03:11.482Z"))
    val user = ActorInfo(Actor.USER, "0.0.0-test", "foss")
    val app = ActorInfo(Actor.APP, "0.0.0-test", "foss")

    val instrument = InstrumentRef(
        id = InstrumentId("instr-1"), type = InstrumentType.CALIPER, make = "Sylvac", model = "test", serial = "SN-1",
        driver = DriverRef("sylvac", "sylvac.sds-sms/1", "0.0.0"), transport = TransportKind.BLE_GATT,
    )

    val goodUncertainty = Uncertainty(
        standard = 0.02,
        terms = listOf(UncertaintyTerm("instrument MPE", TermType.TYPE_B, Distribution.RECTANGULAR, 0.03, 0.02, "datasheet")),
        basis = UncertaintyBasis.DATASHEET_MPE, modelVersion = "budget-0",
    )

    fun frame(seq: Long = 1, session: String = "s-1") =
        RawFrame(InstrumentId("instr-1"), session, seq, "00005020", FrameKind.NOTIFY, "c05b9503", stamp())

    fun measurement(
        id: String = "m1", revision: Int = 1, supersedes: String? = null, source: ValueSource = ValueSource.INSTRUMENT,
        confirmation: Confirmation = Confirmation.CONFIRMED_BY_USER, value: String = "60.120",
        mode: InstrumentMode = InstrumentMode.NORMAL, capture: CaptureMethod = CaptureMethod.BUTTON_ON_INSTRUMENT,
        uncertainty: Uncertainty = goodUncertainty, raw: RawRef? = RawRef(listOf(RawFrameRef("s-1", 1)), "sylvac.sds-sms/1", "0.0.0"),
        spatial: SpatialContext? = null, timing: Timing = Timing(stamp(), null, TimingQuality.FINE, null, AlignmentMethod.STATIC_WINDOW),
        modeDeclaredBy: ModeDeclaredBy? = ModeDeclaredBy.PLAN, calibrationRefs: List<CalibrationRef> = emptyList(),
        instr: InstrumentRef? = instrument, confirmedBy: ActorInfo? = user,
    ) = Measurement(
        id = MeasurementId(id), revision = revision, supersedes = supersedes?.let(::MeasurementId), projectId = "p-1", sequence = 1,
        source = source, instrument = instr, quantity = MeasuredQuantity.LENGTH, contactMode = ContactMode.OUTSIDE,
        modeDeclaredBy = modeDeclaredBy, instrumentMode = mode, value = Quantity.mm(value), display = DisplayFormat("mm", 2),
        resolution = Quantity.mm("0.01"), uncertainty = uncertainty, calibrationRefs = calibrationRefs, timing = timing,
        captureMethod = capture, confirmation = confirmation, confirmedAt = stamp(), confirmedBy = confirmedBy, raw = raw, spatial = spatial,
    )

    fun association(
        id: String = "a1", measurement: String = "m1", technique: String? = "t1", feature: String? = "f1",
        method: AssociationMethod = AssociationMethod.PLANNED_ACTIVE, supersedes: String? = null, plan: PlanItemId? = null,
        revision: Int = 1,
    ) = Association(
        id = id, revision = revision, supersedes = supersedes, measurementId = MeasurementId(measurement), planItemId = plan,
        techniqueId = technique, featureId = feature?.let(::FeatureId), targets = listOf(ParamRef("ti-1", "L")), method = method,
        decidedBy = app, decidedAt = stamp(),
    )

    fun feature(
        id: String = "f1", frame: FrameRef = FrameRef.Board("board-1"), origin: FeatureOrigin = FeatureOrigin.TEMPLATE,
        valueClass: ValueClass = ValueClass.ESTIMATED,
    ) = Feature(
        id = FeatureId(id), revision = 1, kind = FeatureKind.PLATE, templateRole = "stock", origin = origin,
        decision = FeatureDecision.CONFIRMED, frame = frame, valueClass = valueClass, basis = "template",
    )

    fun group(id: String = "g1", technique: String = "t1", members: List<String> = listOf("m1")) =
        ReadingGroup(id, technique, members.map(::MeasurementId), AggregateRule.MEAN, 0.01, 0.02)

    fun planItem(status: PlanStatus = PlanStatus.CONFIRMED, measurements: List<String> = listOf("m1"), id: PlanItemId? = null): PlannedMeasurement {
        val targets = listOf(ParamRef("ti-1", "L"))
        return PlannedMeasurement(
            id = id ?: PlanItemId.stable(TEMPLATE_HASH, FeatureId("f1"), "t1", targets), featureId = FeatureId("f1"),
            role = PlanRole.REQUIRED, quantity = MeasuredQuantity.LENGTH, technique = TechniqueRef("t1", ContactMode.OUTSIDE),
            targets = targets, geometry = ContactGeometry(FrameRef.Board("board-1")), modelExpr = FunctionalRef("h", mapOf("L" to 1.0)),
            instrument = InstrumentRec(InstrumentType.CALIPER, ContactMode.OUTSIDE, why = "length"), expectedUncertainty = goodUncertainty,
            measurementIds = measurements.map(::MeasurementId), priority = 1.0, score = ScoreBreakdown(1.0, 1.0, 1.0, 1.0, 1.0),
            status = status, instructions = Instructions("Measure L"), capture = CaptureHint.BUTTON,
        )
    }

    val assumption = Assumption(
        AssumptionId("as1"), 1, null, AssumptionKind.EQUAL_DIAMETER, true, emptyList(), null, Confirmation.CONFIRMED_BY_USER,
        emptyList(), AssumptionTestStatus.PASSED, null, ValueSource.USER_ASSUMPTION, user,
    )

    fun modelIr(status: ModelStatus = ModelStatus.VERIFIED, evidence: List<EvidenceRef> = listOf(EvidenceRef(EvidenceKind.MEASUREMENT, "m1")),
                accuracy: AccuracyClass? = AccuracyClass.HOBBY_CAD) = ModelIR(
        id = "ir-1", templateId = "plate", templateHash = TEMPLATE_HASH,
        parameters = listOf(ParameterState("L", Dimension.LENGTH, null, Estimate(60.12, 0.02, ValueSource.ESTIMATOR, "wls"), ValueClass.MEASURED, evidence, 0.0)),
        assumptions = listOf(assumption), geometryProgramHash = "g", status = status, accuracyClass = accuracy, accuracyTargetsMet = true,
        redundancy = RedundancySummary(dof = 0, readings = 1, minRedundancyNumber = null, threshold = 0.3, waived = true),
        ledgerHeads = mapOf("measurements" to hex64), estimatorVersion = "est-0", generatedAt = stamp(),
    )

    fun baseline() = ProjectState(
        projectId = "p-1",
        measurements = listOf(measurement()), rawFrames = listOf(frame()), associations = listOf(association()),
        readingGroups = listOf(group()), features = listOf(feature()),
        templateInstances = listOf(TemplateInstance("ti-1", 1, "plate", TEMPLATE_HASH)), storedTemplateHashes = setOf(TEMPLATE_HASH),
        planSnapshots = listOf(PlanSnapshot("ps-1", TEMPLATE_HASH, mapOf("measurements" to hex64), "planner-0", listOf(planItem()), ModelStatus.VERIFIED, stamp())),
        modelIRs = listOf(modelIr()),
    )
}

internal fun ProjectState.violations(i: Invariant): List<Violation> = ProjectValidator.validate(this).filter { it.invariant == i }
