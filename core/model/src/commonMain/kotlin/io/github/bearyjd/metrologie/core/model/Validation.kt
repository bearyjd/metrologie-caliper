package io.github.bearyjd.metrologie.core.model

/** The 21 invariants of DATA_MODEL section 11. */
public enum class Invariant {
    I1_APPEND_ONLY, I2_RAW_FIRST, I3_MEASURED_REQUIRES_CONFIRMED, I4_VISION_NEVER_MEASURED, I5_CANONICAL_UNITS,
    I6_NO_SILENT_ACCURACY, I7_VOCABULARIES, I8_RANK_AND_VERIFIED, I9_ONE_CLOCK, I10_ONE_LIVE_ASSOCIATION,
    I11_PERSISTED_FRAMES, I12_POSE_UNCERTAINTY, I13_STRING_REFERENCES, I14_SIMULATED_LABELLED,
    I15_DERIVED_NEVER_OVERWRITES, I16_REPEATS_EXPLICIT, I17_INSTRUMENT_MODE, I18_HID_LOW_TRUST,
    I19_PLAN_DERIVED_DECISIONS_STORED, I20_SELF_CONTAINED, I21_REDACTION_RECORDED,
}

/** A typed invariant violation. [subject] names the offending entity (id, ledger line, ...). */
public data class Violation(val invariant: Invariant, val subject: String, val message: String)

/** One entry line of a ledger: its [hash], when it was written, and how many folded records that ledger had with it. */
public data class LedgerMark(val hash: String, val at: ClockStamp?, val records: Int)

/**
 * Folded project state handed to the validators. Lists contain every revision (history), not just the latest;
 * "live" views are computed by the validators. All validators are pure functions of this value.
 */
public data class ProjectState(
    val projectId: String,
    val synthetic: Boolean = false,
    val measurements: List<Measurement> = emptyList(),
    val rawFrames: List<RawFrame> = emptyList(),
    val associations: List<Association> = emptyList(),
    val readingGroups: List<ReadingGroup> = emptyList(),
    val features: List<Feature> = emptyList(),
    val assumptions: List<Assumption> = emptyList(),
    val templateInstances: List<TemplateInstance> = emptyList(),
    /** Content hashes of the template JSON files stored inside the project (I-20). */
    val storedTemplateHashes: Set<String> = emptySet(),
    val calibrations: List<CalibrationRecord> = emptyList(),
    val planDecisions: List<PlanDecision> = emptyList(),
    val planSnapshots: List<PlanSnapshot> = emptyList(),
    val modelIRs: List<ModelIR> = emptyList(),
    val derivedArtifacts: List<DerivedArtifact> = emptyList(),
    val manifest: ProjectManifest? = null,
    /** Profile of the archive being validated; FULL for the live project. */
    val exportProfile: ExportProfile = ExportProfile.FULL,
    /** Entry lines by ledger name, so that a stored snapshot is judged by what was recorded when it was made ([recordsAt]). Without them it is judged by the whole ledgers. */
    val ledgerMarks: Map<String, List<LedgerMark>> = emptyMap(),
) {
    /** Measurements not superseded by a later revision. */
    public val liveMeasurements: List<Measurement>
        get() { val dead = measurements.mapNotNull { it.supersedes }.toSet(); return measurements.filter { it.id !in dead } }

    /** Associations not superseded by a later revision. */
    public val liveAssociations: List<Association>
        get() { val dead = associations.mapNotNull { it.supersedes }.toSet(); return associations.filter { it.id !in dead } }

    /** The redaction this project came from and those before it. */
    private val redactions: List<Redaction> get() = manifest?.redaction?.let { listOf(it) + it.earlier }.orEmpty()

    /** The revisions of readings that [r] speaks for ([Redaction.coversReadings] counts ledger entries, of which some may hold no reading). */
    internal fun coveredBy(r: Redaction): List<Measurement> {
        val entries = r.coversReadings ?: return measurements
        val marks = ledgerMarks["measurements"]
        return measurements.take(if (entries <= 0) 0 else if (marks == null) entries else marks.getOrNull(entries - 1)?.records ?: measurements.size)
    }

    /** Frames that a redaction left out: those cited by the readings it speaks for. */
    internal val framesLeftOut: Set<RawFrameRef> by lazy {
        redactions.filter { RAW_FRAMES in it.removed }.flatMap { r -> coveredBy(r).flatMap { it.raw?.frameRefs.orEmpty() } }.toSet()
    }

    /**
     * For a project that was imported before [Redaction.coversReadings] existed: the number of ledger entries up to the first reading
     * that contradicts [r], which must have been taken after the import. Null when nothing contradicts it.
     */
    public fun entriesTrueTo(r: Redaction): Int? {
        val frames = rawFrames.associateBy { it.ref }
        val first = measurements.indexOfFirst { m -> ProjectValidator.contradictions(r, listOf(m), m.raw?.frameRefs.orEmpty().mapNotNull(frames::get)).isNotEmpty() }
        if (first < 0) return null
        return ledgerMarks["measurements"]?.indexOfFirst { it.records > first }?.takeIf { it >= 0 } ?: first
    }

    /**
     * Boot ids whose time stamps go back within some ledger. The app's boot id is a boot count, so two phones can have the same one, and
     * then their stamps are of two clocks. Every export and every import adds a line to `project-events`, so a change to a phone with an
     * earlier clock shows there, whatever that phone wrote to the other ledgers.
     */
    internal val ambiguousBoots: Set<String> by lazy {
        ledgerMarks.values.flatMap { marks ->
            marks.mapNotNull { it.at }.groupBy { it.bootId }.filterValues { stamps -> stamps.zipWithNext().any { (a, b) -> b.bootNanos < a.bootNanos } }.keys
        }.toSet()
    }
}

/** True if this reading may be estimator evidence: accepted, not superseded and not an extremum/hold mode unless declared. */
public fun ProjectState.isEstimatorEvidence(m: Measurement): Boolean =
    m.confirmation.isAccepted && m.source.canBeMeasured && m.id in liveMeasurements.map { it.id }.toSet() &&
        (!m.instrumentMode.isExtremumOrHold || isModeDeclared(m))

/** I-17 declaration: a live USER_ASSIGNED association to a plan item and `modeDeclaredBy == USER`. */
public fun ProjectState.isModeDeclared(m: Measurement): Boolean =
    m.modeDeclaredBy == ModeDeclaredBy.USER &&
        liveAssociations.any { it.measurementId == m.id && it.method == AssociationMethod.USER_ASSIGNED && it.planItemId != null }

/**
 * How many of the [size] records of ledger [name] existed when the snapshot with [heads] was made at [at]. Normally one number: the
 * head names the line, and a ledger without a head was still empty.
 *
 * Redacted packages made before 2026-12-23 have new ledger lines but snapshots with the heads of the original, which name none of
 * them. For those it is the range the time stamps allow; only stamps of one boot are compared (I-9), so lines of another boot next to
 * the snapshot leave it open, and stamps of a boot id that two phones share say nothing ([ProjectState.ambiguousBoots]). In a
 * project that was never redacted such heads prove nothing, and the whole ledger counts.
 */
internal fun ProjectState.recordsAt(name: String, heads: Map<String, String>, at: ClockStamp, size: Int): IntRange {
    val marks = ledgerMarks[name].orEmpty()
    val head = heads[name]
    if (head != null) marks.firstOrNull { it.hash == head }?.let { return it.records..it.records }
    else if (heads.any { (n, h) -> ledgerMarks[n].orEmpty().any { it.hash == h } }) return 0..0
    if (exportProfile == ExportProfile.FULL || marks.isEmpty()) return size..size
    if (at.bootId in ambiguousBoots) return 0..size
    val before = marks.indexOfLast { m -> m.at?.nanosSince(at)?.let { it < 0 } == true }
    val after = (before + 1..marks.lastIndex).firstOrNull { i -> marks[i].at?.nanosSince(at)?.let { it > 0 } == true } ?: marks.size
    fun records(lines: Int) = if (lines == 0) 0 else marks[lines - 1].records
    return records(before + 1)..records(after)
}

/** Derives plan progress from linked readings and the latest decision (I-7). Returns the statuses consistent with the evidence. */
public fun derivePlanStatuses(linked: List<Measurement>, latestDecision: PlanDecisionKind?): Set<PlanStatus> {
    if (latestDecision == PlanDecisionKind.WAIVE) return setOf(PlanStatus.WAIVED, PlanStatus.SUPERSEDED, PlanStatus.CONFLICT)
    val accepted = linked.any { it.confirmation.isAccepted }
    val proposed = linked.any { it.confirmation == Confirmation.PROPOSED }
    return when {
        accepted -> setOf(PlanStatus.CONFIRMED, PlanStatus.CONFLICT, PlanStatus.SUPERSEDED)
        proposed -> setOf(PlanStatus.CAPTURED, PlanStatus.CONFLICT, PlanStatus.SUPERSEDED)
        else -> setOf(PlanStatus.PENDING, PlanStatus.ACTIVE, PlanStatus.SUPERSEDED, PlanStatus.CONFLICT)
    }
}

/** Derived feature view from the stored decision and analysis results (I-7). */
public fun deriveFeatureStatus(decision: FeatureDecision, measured: Boolean, consistent: Boolean?): FeatureStatus = when {
    decision == FeatureDecision.REJECTED -> FeatureStatus.REJECTED
    decision == FeatureDecision.PROPOSED -> FeatureStatus.PROPOSED
    consistent == false -> FeatureStatus.CONFLICTING
    measured && consistent == true -> FeatureStatus.CONSISTENT
    measured -> FeatureStatus.MEASURED
    else -> FeatureStatus.CONFIRMED
}

/** Invariant validators (DATA_MODEL section 11). Each `iN` function is pure and returns its violations. */
public object ProjectValidator {
    /** Runs I-2 to I-21 on [s] (I-1 needs raw ledger lines: see [LedgerChain.verify] and [checkAppendOnly]). */
    public fun validate(s: ProjectState): List<Violation> =
        i1(s) + i2(s) + i3(s) + i4(s) + i5(s) + i6(s) + i7(s) + i8(s) + i9(s) + i10(s) + i11(s) + i12(s) + i13(s) +
            i14(s) + i15(s) + i16(s) + i17(s) + i18(s) + i19(s) + i20(s) + i21(s)

    private fun v(i: Invariant, subject: String, msg: String) = Violation(i, subject, msg)
    private val hex64 = Regex("^[0-9a-f]{64}$")

    // ---------------------------------------------------------------- I-1
    /** I-1 on a before/after pair of ledgers: [after] must extend [before] with identical lines. */
    public fun checkAppendOnly(ledger: String, before: List<String>, after: List<String>): List<Violation> {
        val out = mutableListOf<Violation>()
        if (after.size < before.size) out += v(Invariant.I1_APPEND_ONLY, ledger, "ledger shrank from ${before.size} to ${after.size} lines")
        before.indices.filter { it < after.size && before[it] != after[it] }.forEach {
            out += v(Invariant.I1_APPEND_ONLY, "$ledger#$it", "existing line modified")
        }
        return out
    }

    /** I-1 on folded state: ids are never reused for different content and `supersedes` resolves to an earlier revision. */
    public fun i1(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.measurements.groupBy { it.id }.filter { it.value.size > 1 }.forEach {
            out += v(Invariant.I1_APPEND_ONLY, it.key.v, "measurement id used by ${it.value.size} records; corrections need a new id with supersedes")
        }
        val byId = s.measurements.associateBy { it.id }
        s.measurements.filter { it.supersedes != null }.forEach { m ->
            val prev = byId[m.supersedes]
            if (prev == null) out += v(Invariant.I1_APPEND_ONLY, m.id.v, "supersedes unknown measurement ${m.supersedes?.v}")
            else if (m.revision <= prev.revision) out += v(Invariant.I1_APPEND_ONLY, m.id.v, "revision ${m.revision} does not exceed superseded revision ${prev.revision}")
        }
        s.associations.groupBy { it.id }.filter { it.value.size > 1 }.forEach {
            out += v(Invariant.I1_APPEND_ONLY, it.key, "association id reused")
        }
        s.rawFrames.groupBy { it.session to it.seq }.filter { it.value.size > 1 }.forEach {
            out += v(Invariant.I1_APPEND_ONLY, "${it.key.first}#${it.key.second}", "raw frame (session, seq) duplicated")
        }
        s.rawFrames.groupBy { it.session }.forEach { (session, frames) ->
            val seqs = frames.map { it.seq }.sorted().distinct()
            if (seqs.zipWithNext().any { (a, b) -> b != a + 1 }) out += v(Invariant.I1_APPEND_ONLY, session, "raw frame sequence has a gap")
        }
        return out
    }

    // ---------------------------------------------------------------- I-2
    public fun i2(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val frames = s.rawFrames.map { it.ref }.toSet() + s.framesLeftOut
        for (m in s.measurements) {
            val raw = m.raw
            when (m.source) {
                ValueSource.INSTRUMENT -> {
                    if (raw == null) { out += v(Invariant.I2_RAW_FIRST, m.id.v, "INSTRUMENT reading has no raw reference"); continue }
                    if (raw.decoderId.isBlank() || raw.decoderVersion.isBlank()) out += v(Invariant.I2_RAW_FIRST, m.id.v, "decoder id and version are required")
                    if (raw.frameRefs.isEmpty() && raw.rawText == null) out += v(Invariant.I2_RAW_FIRST, m.id.v, "no raw frames and no raw text")
                    raw.frameRefs.filterNot { it in frames }.forEach { out += v(Invariant.I2_RAW_FIRST, m.id.v, "raw frame ${it.session}#${it.seq} not appended before decoding") }
                }
                ValueSource.MANUAL_ENTRY -> {
                    if (raw == null || raw.frameRefs.isNotEmpty() || raw.rawText.isNullOrBlank())
                        out += v(Invariant.I2_RAW_FIRST, m.id.v, "MANUAL_ENTRY must carry the typed text in raw.rawText and no frame refs")
                }
                else -> if (raw != null && raw.frameRefs.isNotEmpty()) out += v(Invariant.I2_RAW_FIRST, m.id.v, "${m.source} reading must not reference raw frames")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-3
    public fun i3(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val byId = s.measurements.associateBy { it.id }
        val size = s.measurements.size
        // A reading is live from its own record until the one that supersedes it; both are counted in records of the ledger.
        val since = HashMap<MeasurementId, Int>()
        val until = HashMap<MeasurementId, Int>()
        s.measurements.forEachIndexed { i, m ->
            if (m.id !in since) since[m.id] = i + 1
            m.supersedes?.let { if (it !in until) until[it] = i }
        }
        /** [records]: how many records there were when [id] was used. */
        fun check(use: String, id: MeasurementId, records: Int = size) {
            val m = byId[id]
            when {
                m == null -> out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, use, "evidence ${id.v} does not exist")
                !m.confirmation.isAccepted -> out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, use, "evidence ${id.v} is ${m.confirmation}, not confirmed")
                !m.source.canBeMeasured -> out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, use, "evidence ${id.v} has source ${m.source}")
                since.getValue(id) > records -> out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, use, "evidence ${id.v} was recorded after the model")
                (until[id] ?: size) < records -> out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, use, "evidence ${id.v} is superseded")
            }
        }
        s.readingGroups.forEach { g -> g.members.forEach { check("group ${g.id}", it) } }
        s.modelIRs.forEach { ir ->
            val measured = ir.parameters.filter { it.valueClass == ValueClass.MEASURED }
            val used = measured.flatMap { it.evidence }.filter { it.kind == EvidenceKind.MEASUREMENT }.map { MeasurementId(it.id) }
            // Where the moment is only known as a range, one moment in it must fit all the evidence of the model.
            val range = s.recordsAt("measurements", ir.ledgerHeads, ir.generatedAt, size)
            val from = maxOf(range.first, used.maxOfOrNull { since[it] ?: 0 } ?: 0)
            val to = minOf(range.last, used.minOfOrNull { until[it] ?: size } ?: size)
            val records = if (from <= to) to else range.last
            measured.forEach { p ->
                val ms = p.evidence.filter { it.kind == EvidenceKind.MEASUREMENT }
                if (ms.isEmpty()) out += v(Invariant.I3_MEASURED_REQUIRES_CONFIRMED, "${ir.id}/${p.name}", "MEASURED parameter has no measurement evidence")
                ms.forEach { check("${ir.id}/${p.name}", MeasurementId(it.id), records) }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-4
    private val estimatedOnlyOrigins = setOf(FeatureOrigin.DETECTOR, FeatureOrigin.TAP_TO_FIT, FeatureOrigin.COMPANION_JOB)
    private val estimatedOnlySources = setOf(ValueSource.VISION, ValueSource.DEPTH, ValueSource.COMPANION_JOB)

    public fun i4(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.features.filter { it.origin in estimatedOnlyOrigins && it.valueClass == ValueClass.MEASURED }.forEach {
            out += v(Invariant.I4_VISION_NEVER_MEASURED, it.id.v, "feature from ${it.origin} labelled MEASURED")
        }
        s.measurements.filter { it.source in estimatedOnlySources }.forEach {
            out += v(Invariant.I4_VISION_NEVER_MEASURED, it.id.v, "a Measurement cannot have source ${it.source}")
        }
        s.modelIRs.forEach { ir ->
            ir.parameters.filter { it.valueClass == ValueClass.MEASURED && it.posterior.source in estimatedOnlySources }.forEach {
                out += v(Invariant.I4_VISION_NEVER_MEASURED, "${ir.id}/${it.name}", "MEASURED parameter whose estimate source is ${it.posterior.source}")
            }
        }
        s.derivedArtifacts.filter { it.valueClass == ValueClass.MEASURED }.forEach {
            out += v(Invariant.I4_VISION_NEVER_MEASURED, it.id, "derived artefact labelled MEASURED")
        }
        return out
    }

    // ---------------------------------------------------------------- I-5
    public fun i5(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        for (m in s.measurements) {
            val want = if (m.quantity == MeasuredQuantity.LENGTH) Dimension.LENGTH else Dimension.ANGLE
            if (m.value.dimension != want) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "value dimension ${m.value.dimension} does not match quantity ${m.quantity}")
            if (m.source.canBeMeasured && m.value.magnitude !is Magnitude.Exact) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "instrument/typed value must be Exact decimal")
            if (!m.value.magnitude.asDouble.isFinite()) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "value is not finite")
            m.resolution?.let { r ->
                if (r.dimension != want || r.magnitude.asDouble <= 0.0) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "resolution must be positive and in the same dimension")
            }
            if (m.source.canBeMeasured && m.display == null) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "displayed unit and decimals are required")
            m.display?.let { if (it.decimals !in 0..9 || it.unit.isBlank()) out += v(Invariant.I5_CANONICAL_UNITS, m.id.v, "invalid display format") }
        }
        return out
    }

    // ---------------------------------------------------------------- I-6
    private fun uncertaintyProblems(u: Uncertainty): List<String> {
        val p = mutableListOf<String>()
        if (!(u.standard.isFinite() && u.standard > 0.0)) p += "standard uncertainty must be finite and > 0"
        if (u.modelVersion.isBlank()) p += "budget model version missing"
        u.terms.filterNot { it.standard.isFinite() && it.standard > 0.0 }.forEach { p += "term '${it.name}' standard must be > 0" }
        if (u.terms.any { it.source.startsWith(Uncertainty.PLACEHOLDER_PREFIX) } && u.basis != UncertaintyBasis.PLACEHOLDER)
            p += "a term is a placeholder but basis is ${u.basis}; basis must be the weakest term"
        return p
    }

    public fun i6(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.measurements.forEach { m -> uncertaintyProblems(m.uncertainty).forEach { out += v(Invariant.I6_NO_SILENT_ACCURACY, m.id.v, it) } }
        s.features.forEach { f -> f.geometryUncertainty?.let { u -> uncertaintyProblems(u).forEach { out += v(Invariant.I6_NO_SILENT_ACCURACY, f.id.v, it) } } }
        s.planSnapshots.forEach { sn -> sn.items.forEach { i -> uncertaintyProblems(i.expectedUncertainty).forEach { out += v(Invariant.I6_NO_SILENT_ACCURACY, i.id.v, it) } } }
        val byId = s.measurements.associateBy { it.id.v }
        s.modelIRs.forEach { ir ->
            val claimsMore = ir.status == ModelStatus.VERIFIED || (ir.accuracyClass != null && ir.accuracyClass != AccuracyClass.ROUGH)
            if (claimsMore) {
                val placeholders = ir.parameters.flatMap { it.evidence }.filter { it.kind == EvidenceKind.MEASUREMENT }
                    .mapNotNull { byId[it.id] }.filter { it.uncertainty.isPlaceholder }.map { it.id.v }.distinct()
                if (placeholders.isNotEmpty())
                    out += v(Invariant.I6_NO_SILENT_ACCURACY, ir.id, "uncalibrated instrument: ${ir.status}/${ir.accuracyClass} claimed on PLACEHOLDER readings ${placeholders.joinToString()}")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-7
    public fun i7(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val byId = s.measurements.associateBy { it.id }
        s.planSnapshots.forEach { sn ->
            /** Items whose status does not follow from their readings and the first [records] decisions. */
            fun underivable(records: Int): List<PlannedMeasurement> {
                val latest = s.planDecisions.take(records).filter { it.kind != PlanDecisionKind.PIN_NEXT }.associate { it.planItemId to it.kind }
                return sn.items.filter { item ->
                    val effective = latest[item.id].takeIf { it != PlanDecisionKind.UNWAIVE }
                    item.status !in derivePlanStatuses(item.measurementIds.mapNotNull { byId[it] }, effective)
                }
            }
            val range = s.recordsAt("plan-decisions", sn.ledgerHeads, sn.createdAt, s.planDecisions.size)
            if (range.none { underivable(it).isEmpty() }) {
                underivable(range.last).forEach { item ->
                    out += v(Invariant.I7_VOCABULARIES, item.id.v, "plan status ${item.status} is not derivable from its readings and decisions")
                }
            }
        }
        s.assumptions.forEach {
            if (it.decision == Confirmation.CONFIRMED_BY_USER && it.decidedBy == null)
                out += v(Invariant.I7_VOCABULARIES, it.id.v, "confirmed assumption has no decidedBy")
        }
        return out
    }

    // ---------------------------------------------------------------- I-8
    public fun i8(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        for (ir in s.modelIRs) {
            ir.parameters.filter { it.isDetermined() && it.evidence.none { e -> e.kind != EvidenceKind.ESTIMATE } }.forEach {
                out += v(Invariant.I8_RANK_AND_VERIFIED, "${ir.id}/${it.name}", "determined only by ESTIMATE priors; priors never count toward rank")
            }
            val undetermined = ir.parameters.filterNot { it.isDetermined() }.map { it.name }
            if ((ir.status == ModelStatus.DETERMINED_UNVERIFIED || ir.status == ModelStatus.VERIFIED) && undetermined.isNotEmpty())
                out += v(Invariant.I8_RANK_AND_VERIFIED, ir.id, "${ir.status} but parameters undetermined: ${undetermined.joinToString()}")
            if (ir.status == ModelStatus.VERIFIED) {
                if (ir.redundancy.dof != 0) out += v(Invariant.I8_RANK_AND_VERIFIED, ir.id, "VERIFIED requires DOF 0, got ${ir.redundancy.dof}")
                if (!ir.redundancy.meetsThreshold) out += v(Invariant.I8_RANK_AND_VERIFIED, ir.id, "VERIFIED requires redundancy above threshold or an explicit waiver")
                if (!ir.accuracyTargetsMet) out += v(Invariant.I8_RANK_AND_VERIFIED, ir.id, "VERIFIED requires accuracy-class targets met")
                ir.assumptions.filter { it.active }.forEach { a ->
                    val ok = a.testStatus == AssumptionTestStatus.PASSED || (a.testStatus == AssumptionTestStatus.WAIVED && !a.waiveReason.isNullOrBlank())
                    if (!ok) out += v(Invariant.I8_RANK_AND_VERIFIED, a.id.v, "active assumption test is ${a.testStatus}; VERIFIED needs passed or waived with reason")
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-9
    public fun i9(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        for (m in s.measurements) {
            if (m.timing.alignment == AlignmentMethod.NONE) continue
            val sp = m.spatial ?: continue
            listOfNotNull(sp.cameraFromObject, sp.tagPose).forEach { pose ->
                if (pose.stamp.nanosSince(m.timing.received) == null)
                    out += v(Invariant.I9_ONE_CLOCK, m.id.v, "pose stamp boot ${pose.stamp.bootId} aligned against reading boot ${m.timing.received.bootId}")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-10
    public fun i10(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val live = s.liveAssociations
        val assocById = s.associations.associateBy { it.id }
        s.associations.filter { it.supersedes != null }.forEach { a ->
            val prev = assocById[a.supersedes]
            if (prev == null) out += v(Invariant.I10_ONE_LIVE_ASSOCIATION, a.id, "supersedes unknown association")
            else if (prev.measurementId != a.measurementId) out += v(Invariant.I10_ONE_LIVE_ASSOCIATION, a.id, "revision changes the measurement it binds")
        }
        live.groupBy { it.measurementId }.filter { it.value.size > 1 }.forEach {
            out += v(Invariant.I10_ONE_LIVE_ASSOCIATION, it.key.v, "${it.value.size} live associations: ${it.value.joinToString { a -> a.id }}")
        }
        val used = s.readingGroups.flatMap { it.members }.toSet()
        val bound = live.map { it.measurementId }.toSet()
        used.filterNot { it in bound }.forEach { out += v(Invariant.I10_ONE_LIVE_ASSOCIATION, it.v, "measurement used in estimation has no live association") }
        return out
    }

    // ---------------------------------------------------------------- I-11
    public fun i11(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.features.filterNot { it.frame.isPersistable }.forEach { out += v(Invariant.I11_PERSISTED_FRAMES, it.id.v, "feature stored in ${it.frame}; only Board or Part frames may be persisted") }
        s.measurements.forEach { m ->
            m.spatial?.let { sp ->
                if (!sp.objectFrame.isPersistable) out += v(Invariant.I11_PERSISTED_FRAMES, m.id.v, "spatial.objectFrame is ${sp.objectFrame}")
                if (sp.objectFrame is FrameRef.World) out += v(Invariant.I11_PERSISTED_FRAMES, m.id.v, "world frame used as object frame")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-12
    private fun poseProblems(p: PoseEstimate, registration: RegistrationQuality?): List<String> {
        val out = mutableListOf<String>()
        val cov = p.covariance
        if (cov != null && cov.size != PoseEstimate.COVARIANCE_UPPER_TRIANGLE_SIZE) out += "covariance must have 21 upper-triangle values, has ${cov.size}"
        if (cov == null && p.sigmaSummary == null) {
            if (p.source != PoseSource.USER_MANUAL) out += "pose from ${p.source} has neither covariance nor sigmaSummary"
            else if (registration?.source != PoseSource.USER_MANUAL) out += "USER_MANUAL pose without uncertainty needs registration quality recorded as manual"
        }
        p.sigmaSummary?.let { if (!(it.transMm > 0.0 && it.rotDeg > 0.0)) out += "sigmaSummary must be positive" }
        return out
    }

    public fun i12(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.measurements.forEach { m ->
            m.spatial?.let { sp ->
                listOfNotNull(sp.cameraFromObject, sp.tagPose).forEach { p -> poseProblems(p, sp.registration).forEach { out += v(Invariant.I12_POSE_UNCERTAINTY, m.id.v, it) } }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-13
    private val macLike = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")

    public fun i13(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val mids = s.measurements.map { it.id }.toSet()
        val fids = s.features.map { it.id }.toSet()
        s.measurements.forEach { if (it.id.v.isBlank()) out += v(Invariant.I13_STRING_REFERENCES, "measurement", "blank id") }
        s.associations.forEach { a ->
            if (a.measurementId !in mids) out += v(Invariant.I13_STRING_REFERENCES, a.id, "measurement ${a.measurementId.v} not found")
            if (a.featureId != null && a.featureId !in fids) out += v(Invariant.I13_STRING_REFERENCES, a.id, "feature ${a.featureId.v} not found")
        }
        s.readingGroups.forEach { g -> g.members.filterNot { it in mids }.forEach { out += v(Invariant.I13_STRING_REFERENCES, g.id, "member ${it.v} not found") } }
        s.calibrations.mapNotNull { it.rawObservations }.plus(s.derivedArtifacts.map { it.blob }).filterNot { isSafeProjectPath(it.path) }
            .forEach { out += v(Invariant.I13_STRING_REFERENCES, it.path, "unsafe blob path") }
        s.manifest?.files?.filterNot { isSafeProjectPath(it.path) }?.forEach { out += v(Invariant.I13_STRING_REFERENCES, it.path, "unsafe manifest path") }
        return out
    }

    // ---------------------------------------------------------------- I-14
    public fun i14(s: ProjectState): List<Violation> {
        val simulated = s.measurements.filter { it.isSimulated }.map { it.id.v } + s.assumptions.filter { it.proposedBy == ValueSource.SIMULATED }.map { it.id.v.toString() }
        val flagged = s.synthetic && (s.manifest?.synthetic ?: true)
        return if (simulated.isNotEmpty() && !flagged)
            listOf(v(Invariant.I14_SIMULATED_LABELLED, simulated.first(), "simulated data present (${simulated.size} entries) but project/manifest is not marked synthetic"))
        else emptyList()
    }

    // ---------------------------------------------------------------- I-15
    /** I-15 on ledger entries: a COMPANION actor may never write or retract a measurement. */
    public fun checkDerivedNeverOverwrites(entries: List<LedgerEntry<*>>): List<Violation> =
        entries.filter { it.entity == "measurement" && it.actor.kind == Actor.COMPANION }
            .map { v(Invariant.I15_DERIVED_NEVER_OVERWRITES, "${it.entityId}@${it.seq}", "companion actor wrote a measurement entry") }

    public fun i15(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.derivedArtifacts.forEach { a ->
            if (!hex64.matches(a.inputsManifestHash)) out += v(Invariant.I15_DERIVED_NEVER_OVERWRITES, a.id, "inputsManifestHash must be 64 hex chars")
            if (a.producedBy.tool.isBlank() || a.producedBy.version.isBlank()) out += v(Invariant.I15_DERIVED_NEVER_OVERWRITES, a.id, "producedBy tool and version required")
        }
        s.measurements.filter { it.confirmedBy?.kind == Actor.COMPANION }.forEach {
            out += v(Invariant.I15_DERIVED_NEVER_OVERWRITES, it.id.v, "companion cannot confirm a measurement")
        }
        s.manifest?.derivedLayers?.filter { !hex64.matches(it.inputsManifestSha256) }?.forEach {
            out += v(Invariant.I15_DERIVED_NEVER_OVERWRITES, it.jobId, "derived layer inputsManifestSha256 invalid")
        }
        return out
    }

    // ---------------------------------------------------------------- I-16
    public fun i16(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val evidenceIds = s.measurements.filter { s.isEstimatorEvidence(it) }.map { it.id }.toSet()
        val groupOf = s.readingGroups.flatMap { g -> g.members.map { it to g.id } }.groupBy({ it.first }, { it.second })
        s.liveAssociations.filter { it.techniqueId != null && it.measurementId in evidenceIds }
            .groupBy { Triple(it.techniqueId, it.featureId, it.targets.map { t -> t.templateInstance + "/" + t.name }.sorted()) }
            .filter { it.value.size > 1 }.forEach { (key, assocs) ->
                val groups = assocs.map { groupOf[it.measurementId]?.toSet() }
                val shared = groups.firstOrNull()
                if (shared == null || shared.isEmpty() || groups.any { it == null || it.intersect(shared).isEmpty() })
                    out += v(Invariant.I16_REPEATS_EXPLICIT, key.first ?: "?", "${assocs.size} readings for one technique are not in a ReadingGroup")
            }
        val techByMeasurement = s.liveAssociations.associate { it.measurementId to it.techniqueId }
        s.readingGroups.forEach { g ->
            if (g.members.isEmpty()) out += v(Invariant.I16_REPEATS_EXPLICIT, g.id, "empty reading group")
            if (g.members.distinct().size != g.members.size) out += v(Invariant.I16_REPEATS_EXPLICIT, g.id, "duplicate members")
            if (g.sigmaRepeat < 0.0 || !(g.sigmaTechnique > 0.0)) out += v(Invariant.I16_REPEATS_EXPLICIT, g.id, "sigmaTechnique must be > 0 (technique bias does not average down) and sigmaRepeat >= 0")
            g.members.filter { techByMeasurement[it] != g.techniqueId }.forEach {
                out += v(Invariant.I16_REPEATS_EXPLICIT, g.id, "member ${it.v} is not associated to technique ${g.techniqueId}")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- I-17
    public fun i17(s: ProjectState): List<Violation> {
        val byId = s.measurements.associateBy { it.id }
        return s.readingGroups.flatMap { g -> g.members }.distinct().mapNotNull { byId[it] }
            .filter { it.instrumentMode.isExtremumOrHold && !s.isModeDeclared(it) }
            .map { v(Invariant.I17_INSTRUMENT_MODE, it.id.v, "${it.instrumentMode} reading used in estimation without a user declaration for a plan item") }
    }

    // ---------------------------------------------------------------- I-18
    public fun i18(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val hid = s.measurements.filter { it.captureMethod == CaptureMethod.HID_WEDGE }
        hid.forEach { m ->
            if (m.timing.quality != TimingQuality.COARSE) out += v(Invariant.I18_HID_LOW_TRUST, m.id.v, "HID reading must have COARSE timing")
            if (m.supersedes == null && m.confirmation != Confirmation.PROPOSED) out += v(Invariant.I18_HID_LOW_TRUST, m.id.v, "first revision of an HID reading must be PROPOSED")
            if (m.spatial?.cameraFromObject != null || m.spatial?.tagPose != null) out += v(Invariant.I18_HID_LOW_TRUST, m.id.v, "HID reading must not carry automatic spatial association")
        }
        val hidIds = hid.map { it.id }.toSet()
        s.associations.filter { it.measurementId in hidIds && it.method == AssociationMethod.AUTO_TRACKED }
            .forEach { out += v(Invariant.I18_HID_LOW_TRUST, it.id, "AUTO_TRACKED association on an HID reading") }
        return out
    }

    // ---------------------------------------------------------------- I-19
    public fun i19(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        s.planSnapshots.forEach { sn ->
            if (sn.plannerVersion.isBlank()) out += v(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED, sn.id, "plannerVersion required")
            if (sn.templateHash.isBlank()) out += v(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED, sn.id, "templateHash required")
            sn.items.groupBy { it.id }.filter { it.value.size > 1 }.forEach { out += v(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED, sn.id, "duplicate plan item id ${it.key.v}") }
            sn.items.forEach { i ->
                val expected = PlanItemId.stable(sn.templateHash, i.featureId, i.technique.id, i.targets)
                if (i.id != expected) out += v(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED, i.id.v, "id is not the stable hash (expected ${expected.v})")
            }
        }
        s.planDecisions.filter { it.kind == PlanDecisionKind.WAIVE && it.reason.isNullOrBlank() }
            .forEach { out += v(Invariant.I19_PLAN_DERIVED_DECISIONS_STORED, it.planItemId.v, "waiver needs a reason") }
        return out
    }

    // ---------------------------------------------------------------- I-20
    public fun i20(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        fun need(hash: String, who: String) { if (hash !in s.storedTemplateHashes) out += v(Invariant.I20_SELF_CONTAINED, who, "template $hash is not stored in the project") }
        s.templateInstances.forEach { need(it.templateHash, it.id) }
        s.modelIRs.forEach { need(it.templateHash, it.id) }
        s.planSnapshots.forEach { need(it.templateHash, it.id) }
        val cals = s.calibrations.map { it.id to it.version }.toSet()
        s.measurements.forEach { m -> m.calibrationRefs.filterNot { (it.id to it.version) in cals }.forEach { out += v(Invariant.I20_SELF_CONTAINED, m.id.v, "calibration ${it.id.v} v${it.version} not in project") } }
        val calIds = s.calibrations.map { it.id }.toSet()
        s.measurements.forEach { m ->
            listOfNotNull(m.spatial?.registration?.intrinsicsRef, m.spatial?.cameraFromObject?.intrinsicsRef).filterNot { it in calIds }
                .forEach { out += v(Invariant.I20_SELF_CONTAINED, m.id.v, "intrinsics ${it.v} not in project") }
        }
        return out
    }

    // ---------------------------------------------------------------- I-21
    public fun i21(s: ProjectState): List<Violation> {
        val out = mutableListOf<Violation>()
        val profile = s.exportProfile
        if (profile == ExportProfile.FULL) return out
        val red = s.manifest?.redaction
        if (red == null) return listOf(v(Invariant.I21_REDACTION_RECORDED, s.projectId, "$profile export has no redaction record"))
        if (red.profile != profile) out += v(Invariant.I21_REDACTION_RECORDED, s.projectId, "redaction profile ${red.profile} differs from export profile $profile")
        val required = when (profile) {
            ExportProfile.SHARE -> listOf("photo.exif", "instrument.serial", "ble.mac")
            ExportProfile.DATA_ONLY -> listOf("photo.exif", "raw.frames")
            else -> emptyList()
        }
        required.filterNot { it in red.removed }.forEach { out += v(Invariant.I21_REDACTION_RECORDED, s.projectId, "redaction does not name '$it'") }
        // A claim must be true of the content it speaks for, also one of an earlier redaction.
        for (r in listOf(red) + red.earlier) {
            val covered = s.coveredBy(r)
            val frames = if (r.coversReadings == null) s.rawFrames
                else covered.flatMap { it.raw?.frameRefs.orEmpty() }.toSet().let { cited -> s.rawFrames.filter { it.ref in cited } }
            contradictions(r, covered, frames).forEach { (subject, message) -> out += v(Invariant.I21_REDACTION_RECORDED, subject ?: s.projectId, message) }
        }
        return out
    }

    /** What in [measurements] and [frames] contradicts [r], as subject (null: the project) and message. */
    internal fun contradictions(r: Redaction, measurements: List<Measurement>, frames: List<RawFrame>): List<Pair<String?, String>> {
        val out = mutableListOf<Pair<String?, String>>()
        if ("instrument.serial" in r.removed) measurements.mapNotNull { it.instrument?.serial }.filterNot { it.startsWith("instrument-") }
            .forEach { out += it to "redaction claims serials removed but a serial is present" }
        if ("ble.mac" in r.removed &&
            (frames.any { f -> f.meta.values.any { macLike.containsMatchIn(it) } } || measurements.any { macLike.containsMatchIn(it.instrument?.id?.v ?: "") }))
            out += null to "redaction claims MAC addresses removed but one is present"
        if (RAW_FRAMES in r.removed && frames.isNotEmpty()) out += null to "redaction claims raw frames removed but frames are present"
        return out
    }
}

private const val RAW_FRAMES = "raw.frames"
