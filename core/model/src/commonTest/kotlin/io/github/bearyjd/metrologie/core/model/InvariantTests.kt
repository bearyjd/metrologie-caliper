package io.github.bearyjd.metrologie.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** One test (at least) per DATA_MODEL invariant I-1..I-21, each mutating a valid baseline. */
class InvariantTests {
    private val base = T.baseline()

    @Test fun baselineIsClean() = assertEquals(emptyList(), ProjectValidator.validate(base))

    @Test fun i1AppendOnly() {
        val dup = base.copy(measurements = base.measurements + T.measurement(value = "61.000"))
        assertTrue(dup.violations(Invariant.I1_APPEND_ONLY).isNotEmpty())
        val revisionBack = base.copy(measurements = base.measurements + T.measurement(id = "m2", revision = 1, supersedes = "m1"))
        assertTrue(revisionBack.violations(Invariant.I1_APPEND_ONLY).isNotEmpty())
        val gap = base.copy(rawFrames = listOf(T.frame(1), T.frame(3)))
        assertTrue(gap.violations(Invariant.I1_APPEND_ONLY).any { "gap" in it.message })
        assertEquals(1, ProjectValidator.checkAppendOnly("m", listOf("a", "b"), listOf("a", "X", "c")).size)
        assertEquals(1, ProjectValidator.checkAppendOnly("m", listOf("a", "b"), listOf("a")).size)
        assertEquals(emptyList(), ProjectValidator.checkAppendOnly("m", listOf("a"), listOf("a", "b")))
    }

    @Test fun i2RawFirst() {
        assertTrue(base.copy(measurements = listOf(T.measurement(raw = null))).violations(Invariant.I2_RAW_FIRST).isNotEmpty())
        assertTrue(base.copy(rawFrames = emptyList()).violations(Invariant.I2_RAW_FIRST).any { "not appended" in it.message })
        val noDecoder = T.measurement(raw = RawRef(listOf(RawFrameRef("s-1", 1)), "", ""))
        assertTrue(base.copy(measurements = listOf(noDecoder)).violations(Invariant.I2_RAW_FIRST).isNotEmpty())
        val manualOk = T.measurement(source = ValueSource.MANUAL_ENTRY, raw = RawRef(emptyList(), "manual-entry", "1", "60.12"), capture = CaptureMethod.MANUAL_ENTRY)
        assertEquals(emptyList(), base.copy(measurements = listOf(manualOk)).violations(Invariant.I2_RAW_FIRST))
        val manualBad = T.measurement(source = ValueSource.MANUAL_ENTRY, raw = null)
        assertTrue(base.copy(measurements = listOf(manualBad)).violations(Invariant.I2_RAW_FIRST).isNotEmpty())
    }

    @Test fun i3MeasuredRequiresConfirmed() {
        for (c in listOf(Confirmation.PROPOSED, Confirmation.REJECTED, Confirmation.SUPERSEDED)) {
            val s = base.copy(measurements = listOf(T.measurement(confirmation = c)))
            assertTrue(s.violations(Invariant.I3_MEASURED_REQUIRES_CONFIRMED).isNotEmpty(), "$c")
        }
        assertEquals(emptyList(), base.copy(measurements = listOf(T.measurement(confirmation = Confirmation.AUTO_ACCEPTED))).violations(Invariant.I3_MEASURED_REQUIRES_CONFIRMED))
        val noEvidence = base.copy(modelIRs = listOf(T.modelIr(evidence = listOf(EvidenceRef(EvidenceKind.ASSUMPTION, "as1")))))
        assertTrue(noEvidence.violations(Invariant.I3_MEASURED_REQUIRES_CONFIRMED).isNotEmpty())
    }

    @Test fun i4VisionNeverMeasured() {
        for (o in listOf(FeatureOrigin.DETECTOR, FeatureOrigin.TAP_TO_FIT, FeatureOrigin.COMPANION_JOB))
            assertTrue(base.copy(features = listOf(T.feature(origin = o, valueClass = ValueClass.MEASURED))).violations(Invariant.I4_VISION_NEVER_MEASURED).isNotEmpty())
        assertEquals(emptyList(), base.copy(features = listOf(T.feature(origin = FeatureOrigin.DETECTOR, valueClass = ValueClass.ESTIMATED))).violations(Invariant.I4_VISION_NEVER_MEASURED))
        assertTrue(base.copy(measurements = listOf(T.measurement(source = ValueSource.VISION))).violations(Invariant.I4_VISION_NEVER_MEASURED).isNotEmpty())
        val ir = T.modelIr()
        val bad = ir.copy(parameters = ir.parameters.map { it.copy(posterior = it.posterior.copy(source = ValueSource.DEPTH)) })
        assertTrue(base.copy(modelIRs = listOf(bad)).violations(Invariant.I4_VISION_NEVER_MEASURED).isNotEmpty())
    }

    @Test fun i5CanonicalUnits() {
        val approx = T.measurement().copy(value = Quantity.mmApprox(60.12))
        assertTrue(base.copy(measurements = listOf(approx)).violations(Invariant.I5_CANONICAL_UNITS).isNotEmpty())
        val wrongDim = T.measurement().copy(value = Quantity.deg("60.12"))
        assertTrue(base.copy(measurements = listOf(wrongDim)).violations(Invariant.I5_CANONICAL_UNITS).isNotEmpty())
        val noDisplay = T.measurement().copy(display = null)
        assertTrue(base.copy(measurements = listOf(noDisplay)).violations(Invariant.I5_CANONICAL_UNITS).isNotEmpty())
    }

    @Test fun i6NoSilentAccuracy() {
        val ph = T.measurement(uncertainty = Uncertainty.placeholder(0.03, "unverified cheap caliper"))
        val s = base.copy(measurements = listOf(ph))
        assertTrue(s.violations(Invariant.I6_NO_SILENT_ACCURACY).any { "uncalibrated" in it.message })
        // DETERMINED_UNVERIFIED with the roughest class is allowed on placeholders.
        val ok = s.copy(modelIRs = listOf(T.modelIr(ModelStatus.DETERMINED_UNVERIFIED, accuracy = AccuracyClass.ROUGH)))
        assertEquals(emptyList(), ok.violations(Invariant.I6_NO_SILENT_ACCURACY))
        val zero = T.goodUncertainty.copy(standard = 0.0)
        assertTrue(base.copy(measurements = listOf(T.measurement(uncertainty = zero))).violations(Invariant.I6_NO_SILENT_ACCURACY).isNotEmpty())
        val mislabelled = T.goodUncertainty.copy(terms = listOf(T.goodUncertainty.terms[0].copy(source = "PLACEHOLDER: guess")))
        assertTrue(base.copy(measurements = listOf(T.measurement(uncertainty = mislabelled))).violations(Invariant.I6_NO_SILENT_ACCURACY).isNotEmpty())
        assertTrue(Uncertainty.placeholder(0.03, "x").isPlaceholder)
    }

    @Test fun i7Vocabularies() {
        val proposed = T.measurement(confirmation = Confirmation.PROPOSED)
        val s = base.copy(measurements = listOf(proposed))
        assertTrue(s.violations(Invariant.I7_VOCABULARIES).isNotEmpty(), "CONFIRMED plan item with only a PROPOSED reading")
        val captured = s.copy(planSnapshots = listOf(base.planSnapshots[0].copy(items = listOf(T.planItem(PlanStatus.CAPTURED)))))
        assertEquals(emptyList(), captured.violations(Invariant.I7_VOCABULARIES))
        val waivedNoDecision = base.copy(planSnapshots = listOf(base.planSnapshots[0].copy(items = listOf(T.planItem(PlanStatus.WAIVED, emptyList())))))
        assertTrue(waivedNoDecision.violations(Invariant.I7_VOCABULARIES).isNotEmpty())
        val decision = PlanDecision(T.planItem().id, PlanDecisionKind.WAIVE, "skip", T.user, T.stamp())
        assertEquals(emptyList(), waivedNoDecision.copy(planDecisions = listOf(decision)).violations(Invariant.I7_VOCABULARIES))
        assertEquals(FeatureStatus.CONFLICTING, deriveFeatureStatus(FeatureDecision.CONFIRMED, true, false))
        assertEquals(FeatureStatus.PROPOSED, deriveFeatureStatus(FeatureDecision.PROPOSED, true, true))
    }

    @Test fun i8RankAndVerified() {
        val ir = T.modelIr()
        fun with(m: ModelIR) = base.copy(modelIRs = listOf(m)).violations(Invariant.I8_RANK_AND_VERIFIED)
        assertEquals(emptyList(), with(ir))
        assertTrue(with(ir.copy(redundancy = ir.redundancy.copy(dof = 1))).isNotEmpty())
        assertTrue(with(ir.copy(redundancy = ir.redundancy.copy(waived = false, minRedundancyNumber = 0.1))).isNotEmpty())
        assertTrue(with(ir.copy(accuracyTargetsMet = false)).isNotEmpty())
        assertTrue(with(ir.copy(assumptions = listOf(T.assumption.copy(testStatus = AssumptionTestStatus.UNTESTED)))).isNotEmpty())
        assertTrue(with(ir.copy(assumptions = listOf(T.assumption.copy(testStatus = AssumptionTestStatus.WAIVED, waiveReason = null)))).isNotEmpty())
        assertEquals(emptyList(), with(ir.copy(assumptions = listOf(T.assumption.copy(testStatus = AssumptionTestStatus.WAIVED, waiveReason = "no gauge")))))
        val underdetermined = ir.copy(parameters = ir.parameters.map { it.copy(nullSpaceFraction = 0.4) })
        assertTrue(with(underdetermined).isNotEmpty())
        val priorsOnly = ir.copy(status = ModelStatus.UNDER_CONSTRAINED, parameters = ir.parameters.map { it.copy(valueClass = ValueClass.ESTIMATED, evidence = listOf(EvidenceRef(EvidenceKind.ESTIMATE, "prior"))) })
        assertTrue(with(priorsOnly).any { "priors never count" in it.message })
    }

    @Test fun i9OneClock() {
        val pose = PoseEstimate(RigidTransform(Vec3(0.0, 0.0, 300.0), Quat(0.0, 0.0, 0.0, 1.0)), PoseSource.MARKER_PNP, sigmaSummary = PoseSigma(0.2, 0.2), stamp = T.stamp(boot = "b-2"))
        val m = T.measurement(spatial = SpatialContext(FrameRef.Board("b"), cameraFromObject = pose))
        assertTrue(base.copy(measurements = listOf(m)).violations(Invariant.I9_ONE_CLOCK).isNotEmpty())
        val same = pose.copy(stamp = T.stamp(900))
        assertEquals(emptyList(), base.copy(measurements = listOf(T.measurement(spatial = SpatialContext(FrameRef.Board("b"), cameraFromObject = same)))).violations(Invariant.I9_ONE_CLOCK))
        assertEquals(null, T.stamp(boot = "b-2").nanosSince(T.stamp()))
        assertEquals(100L, T.stamp(1100).nanosSince(T.stamp()))
    }

    @Test fun i10OneLiveAssociation() {
        val two = base.copy(associations = listOf(T.association("a1"), T.association("a2")))
        assertTrue(two.violations(Invariant.I10_ONE_LIVE_ASSOCIATION).isNotEmpty())
        val revised = base.copy(associations = listOf(T.association("a1"), T.association("a2", supersedes = "a1", revision = 2)))
        assertEquals(emptyList(), revised.violations(Invariant.I10_ONE_LIVE_ASSOCIATION))
        assertTrue(base.copy(associations = emptyList()).violations(Invariant.I10_ONE_LIVE_ASSOCIATION).isNotEmpty())
    }

    @Test fun i11PersistedFrames() {
        assertTrue(base.copy(features = listOf(T.feature(frame = FrameRef.World(3)))).violations(Invariant.I11_PERSISTED_FRAMES).isNotEmpty())
        assertTrue(base.copy(features = listOf(T.feature(frame = FrameRef.Camera("c")))).violations(Invariant.I11_PERSISTED_FRAMES).isNotEmpty())
        assertTrue(base.copy(measurements = listOf(T.measurement(spatial = SpatialContext(FrameRef.World(1))))).violations(Invariant.I11_PERSISTED_FRAMES).isNotEmpty())
        assertEquals(emptyList(), base.copy(features = listOf(T.feature(frame = FrameRef.Part("A")))).violations(Invariant.I11_PERSISTED_FRAMES))
    }

    @Test fun i12PoseUncertainty() {
        fun pose(src: PoseSource, cov: List<Double>? = null, sigma: PoseSigma? = null) =
            PoseEstimate(RigidTransform(Vec3(0.0, 0.0, 1.0), Quat(0.0, 0.0, 0.0, 1.0)), src, cov, sigma, stamp = T.stamp())
        fun s(p: PoseEstimate, reg: RegistrationQuality? = null) =
            base.copy(measurements = listOf(T.measurement(spatial = SpatialContext(FrameRef.Board("b"), registration = reg, cameraFromObject = p)))).violations(Invariant.I12_POSE_UNCERTAINTY)
        assertTrue(s(pose(PoseSource.MARKER_PNP)).isNotEmpty())
        assertTrue(s(pose(PoseSource.MARKER_PNP, cov = List(20) { 1.0 })).isNotEmpty())
        assertEquals(emptyList(), s(pose(PoseSource.MARKER_PNP, cov = List(21) { 1.0 })))
        assertEquals(emptyList(), s(pose(PoseSource.VIO, sigma = PoseSigma(0.1, 0.1))))
        assertTrue(s(pose(PoseSource.USER_MANUAL)).isNotEmpty())
        val manualReg = RegistrationQuality(RegistrationState.REGISTERED, PoseSource.USER_MANUAL, boardId = "b")
        assertEquals(emptyList(), s(pose(PoseSource.USER_MANUAL), manualReg))
    }

    @Test fun i13StringReferences() {
        assertTrue(base.copy(associations = listOf(T.association(measurement = "ghost"))).violations(Invariant.I13_STRING_REFERENCES).isNotEmpty())
        assertTrue(base.copy(associations = listOf(T.association(feature = "ghost"))).violations(Invariant.I13_STRING_REFERENCES).isNotEmpty())
        assertTrue(base.copy(readingGroups = listOf(T.group(members = listOf("ghost")))).violations(Invariant.I13_STRING_REFERENCES).isNotEmpty())
        assertTrue(isSafeProjectPath("photos/ph-0001.jpg"))
        for (bad in listOf("../x", "/abs", "a//b", "a\\b", "")) assertTrue(!isSafeProjectPath(bad), bad)
    }

    @Test fun i14SimulatedLabelled() {
        val sim = T.measurement(source = ValueSource.SIMULATED, capture = CaptureMethod.SIMULATED, raw = null)
        val s = base.copy(measurements = listOf(sim))
        assertTrue(s.violations(Invariant.I14_SIMULATED_LABELLED).isNotEmpty())
        assertEquals(emptyList(), s.copy(synthetic = true).violations(Invariant.I14_SIMULATED_LABELLED))
    }

    @Test fun everySimulationMarkerMakesAReadingSimulated() {
        assertTrue(!T.measurement().isSimulated)
        assertTrue(T.measurement(source = ValueSource.SIMULATED).isSimulated)
        assertTrue(T.measurement(capture = CaptureMethod.SIMULATED).isSimulated)
        assertTrue(T.measurement(instr = T.instrument.copy(transport = TransportKind.SIMULATED)).isSimulated)
        assertTrue(T.measurement(confirmedBy = ActorInfo(Actor.SIMULATOR)).isSimulated)
    }

    @Test fun simulatedReadingThroughADecoderIsEvidenceOnlyInASyntheticProject() {
        val replayed = T.measurement(source = ValueSource.SIMULATED)
        val s = base.copy(measurements = listOf(replayed), synthetic = true)
        assertEquals(emptyList(), s.violations(Invariant.I2_RAW_FIRST))
        assertEquals(emptyList(), s.violations(Invariant.I3_MEASURED_REQUIRES_CONFIRMED))
        assertTrue(s.isEstimatorEvidence(replayed))
        val unlabelled = s.copy(synthetic = false)
        assertTrue(unlabelled.violations(Invariant.I3_MEASURED_REQUIRES_CONFIRMED).isNotEmpty())
        assertTrue(!unlabelled.isEstimatorEvidence(replayed))
        assertTrue(s.copy(rawFrames = emptyList()).violations(Invariant.I2_RAW_FIRST).isNotEmpty(), "cited frames must exist")
    }

    @Test fun i15DerivedNeverOverwrites() {
        val art = DerivedArtifact("d1", ArtifactKind.STEP, BlobRef(T.hex64, "derived/j1/a.step", 10), Producer("freecad", "1.0", null, "p", "j1", ActorInfo(Actor.COMPANION)), "short")
        assertTrue(base.copy(derivedArtifacts = listOf(art)).violations(Invariant.I15_DERIVED_NEVER_OVERWRITES).isNotEmpty())
        assertEquals(emptyList(), base.copy(derivedArtifacts = listOf(art.copy(inputsManifestHash = T.hex64))).violations(Invariant.I15_DERIVED_NEVER_OVERWRITES))
        assertTrue(base.copy(measurements = listOf(T.measurement(confirmedBy = ActorInfo(Actor.COMPANION)))).violations(Invariant.I15_DERIVED_NEVER_OVERWRITES).isNotEmpty())
        val entry = LedgerEntry<Unit>(0, null, "measurement", entityId = "m1", revision = 1, op = LedgerOp.PUT, at = T.stamp(), actor = ActorInfo(Actor.COMPANION))
        assertEquals(1, ProjectValidator.checkDerivedNeverOverwrites(listOf(entry)).size)
        assertTrue(art.copy(inputsLedgerHeads = mapOf("measurements" to "h1")).isStale(mapOf("measurements" to "h2")))
        assertTrue(!art.copy(inputsLedgerHeads = mapOf("measurements" to "h1")).isStale(mapOf("measurements" to "h1")))
    }

    @Test fun i16RepeatsExplicit() {
        val two = base.copy(
            measurements = listOf(T.measurement(), T.measurement("m2", value = "60.130")),
            associations = listOf(T.association("a1"), T.association("a2", measurement = "m2")),
            readingGroups = listOf(T.group()),
        )
        assertTrue(two.violations(Invariant.I16_REPEATS_EXPLICIT).isNotEmpty(), "m2 repeat is not grouped")
        assertEquals(emptyList(), two.copy(readingGroups = listOf(T.group(members = listOf("m1", "m2")))).violations(Invariant.I16_REPEATS_EXPLICIT))
        assertTrue(base.copy(readingGroups = listOf(T.group(members = emptyList()))).violations(Invariant.I16_REPEATS_EXPLICIT).isNotEmpty())
        assertTrue(base.copy(readingGroups = listOf(T.group().copy(sigmaTechnique = 0.0))).violations(Invariant.I16_REPEATS_EXPLICIT).isNotEmpty())
        val g = T.group(members = listOf("m1", "m2")).copy(sigmaRepeat = 0.03, sigmaTechnique = 0.02)
        assertTrue(g.combinedSigma() > 0.02 && g.combinedSigma() < kotlin.math.sqrt(0.03 * 0.03 + 0.02 * 0.02), "technique bias does not average down")
    }

    @Test fun i17InstrumentMode() {
        val max = T.measurement(mode = InstrumentMode.MAX)
        val s = base.copy(measurements = listOf(max))
        assertTrue(s.violations(Invariant.I17_INSTRUMENT_MODE).isNotEmpty())
        assertTrue(!s.isEstimatorEvidence(max))
        val declared = T.measurement(mode = InstrumentMode.MAX, modeDeclaredBy = ModeDeclaredBy.USER)
        val ok = s.copy(measurements = listOf(declared), associations = listOf(T.association(method = AssociationMethod.USER_ASSIGNED, plan = T.planItem().id)))
        assertEquals(emptyList(), ok.violations(Invariant.I17_INSTRUMENT_MODE))
        assertTrue(ok.isEstimatorEvidence(declared))
    }

    @Test fun i18HidLowTrust() {
        val hid = T.measurement(capture = CaptureMethod.HID_WEDGE, source = ValueSource.INSTRUMENT, raw = RawRef(emptyList(), "hid", "1", "60.12"))
        assertTrue(base.copy(measurements = listOf(hid)).violations(Invariant.I18_HID_LOW_TRUST).size >= 2)
        val good = hid.copy(confirmation = Confirmation.PROPOSED, timing = hid.timing.copy(quality = TimingQuality.COARSE))
        assertEquals(emptyList(), base.copy(measurements = listOf(good), readingGroups = emptyList()).violations(Invariant.I18_HID_LOW_TRUST))
        val auto = base.copy(measurements = listOf(good), associations = listOf(T.association(method = AssociationMethod.AUTO_TRACKED)))
        assertTrue(auto.violations(Invariant.I18_HID_LOW_TRUST).isNotEmpty())
    }

    @Test fun i19PlanDerivedDecisionsStored() {
        val tampered = base.planSnapshots[0].copy(items = listOf(T.planItem(id = PlanItemId("pi-deadbeef"))))
        assertTrue(base.copy(planSnapshots = listOf(tampered)).violations(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED).isNotEmpty())
        val noVersion = base.planSnapshots[0].copy(plannerVersion = "")
        assertTrue(base.copy(planSnapshots = listOf(noVersion)).violations(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED).isNotEmpty())
        val waive = PlanDecision(T.planItem().id, PlanDecisionKind.WAIVE, null, T.user, T.stamp())
        assertTrue(base.copy(planDecisions = listOf(waive)).violations(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED).isNotEmpty())
        // Stability: same inputs give the same id; different technique gives a different id.
        val a = PlanItemId.stable("h", FeatureId("f"), "t", emptyList())
        assertEquals(a, PlanItemId.stable("h", FeatureId("f"), "t", emptyList()))
        assertTrue(a != PlanItemId.stable("h", FeatureId("f"), "t2", emptyList()))
    }

    @Test fun i20SelfContained() {
        assertTrue(base.copy(storedTemplateHashes = emptySet()).violations(Invariant.I20_SELF_CONTAINED).size >= 3)
        val withRef = T.measurement(calibrationRefs = listOf(CalibrationRef(CalibrationId("cal-1"), 1)))
        assertTrue(base.copy(measurements = listOf(withRef)).violations(Invariant.I20_SELF_CONTAINED).isNotEmpty())
        val cal = CalibrationRecord.TimingCalibration(CalibrationId("cal-1"), 1, null, T.stamp(), emptyMap(), ResidualStats("ms", 1.0, 3), null, InstrumentId("instr-1"), 20.0, 3.0, "ble")
        assertEquals(emptyList(), base.copy(measurements = listOf(withRef), calibrations = listOf(cal)).violations(Invariant.I20_SELF_CONTAINED))
    }

    @Test fun i21RedactionRecorded() {
        val share = base.copy(exportProfile = ExportProfile.SHARE)
        assertTrue(share.violations(Invariant.I21_REDACTION_RECORDED).isNotEmpty())
        val manifest = ProjectManifest(
            projectId = "p-1", title = "t", createdAt = Instant.parse("2026-12-06T13:41:07Z"), createdBy = ToolInfo("app"), lastWrittenBy = ToolInfo("app"), synthetic = false,
            redaction = Redaction(ExportProfile.SHARE, Instant.parse("2026-12-06T13:41:07Z"), listOf("photo.exif", "instrument.serial", "ble.mac"), true),
        )
        // The baseline still carries SN-1: the claim "serials removed" is false.
        assertTrue(share.copy(manifest = manifest).violations(Invariant.I21_REDACTION_RECORDED).any { "serial" in it.message })
        val scrubbed = T.measurement(instr = T.instrument.copy(serial = "instrument-1"))
        assertEquals(emptyList(), share.copy(manifest = manifest, measurements = listOf(scrubbed)).violations(Invariant.I21_REDACTION_RECORDED))
        val incomplete = manifest.copy(redaction = manifest.redaction!!.copy(removed = listOf("photo.exif")))
        assertTrue(share.copy(manifest = incomplete, measurements = listOf(scrubbed)).violations(Invariant.I21_REDACTION_RECORDED).isNotEmpty())
        val mac = base.copy(exportProfile = ExportProfile.SHARE, manifest = manifest, measurements = listOf(scrubbed), rawFrames = listOf(T.frame().copy(meta = mapOf("address" to "AA:BB:CC:DD:EE:FF"))))
        assertTrue(mac.violations(Invariant.I21_REDACTION_RECORDED).any { "MAC" in it.message })
    }
}
