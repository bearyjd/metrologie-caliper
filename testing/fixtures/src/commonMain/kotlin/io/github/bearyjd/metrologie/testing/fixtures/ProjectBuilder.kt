package io.github.bearyjd.metrologie.testing.fixtures

import io.github.bearyjd.metrologie.core.model.*
import kotlin.time.Instant
import kotlinx.serialization.KSerializer

/**
 * A complete, self-consistent synthetic project: model objects ([state]), the on-disk text files as they would be
 * written ([files], ledgers as hash-chained JSONL, templates, snapshots, raw logs) and the [manifest].
 * Every golden project is labelled synthetic (I-14): none of the numbers are measurements.
 */
public class GoldenProject(
    public val name: String,
    public val state: ProjectState,
    public val manifest: ProjectManifest,
    /** Project-relative path to file text, including `manifest.json` and the ledger JSONL files. */
    public val files: Map<String, String>,
    /** Ledger name to its JSONL lines (no trailing LF). */
    public val ledgers: Map<String, List<String>>,
) {
    /** `manifest.json` bytes as written. */
    public val manifestJson: String get() = files.getValue("manifest.json")
}

/** Deterministic clock and small factories shared by the golden projects and by other modules' tests. */
public object Fx {
    public const val BOOT_ID: String = "b-fixture"
    public val wall0: Instant = Instant.parse("2026-12-06T14:00:00Z")
    public val user: ActorInfo = ActorInfo(Actor.USER, "0.0.0-fixture", "foss", null, null)
    public val app: ActorInfo = ActorInfo(Actor.APP, "0.0.0-fixture", "foss", null, null)
    public val simulator: ActorInfo = ActorInfo(Actor.SIMULATOR, "0.0.0-fixture", "foss", null, null)

    /** Stamp at [ms] milliseconds after the fixture epoch, on the fixture boot. */
    public fun stamp(ms: Long, bootId: String = BOOT_ID): ClockStamp =
        ClockStamp(bootId, 9_000_000_000_000L + ms * 1_000_000L, Instant.fromEpochMilliseconds(wall0.toEpochMilliseconds() + ms))

    /** Simulated Sylvac-style caliper (replay transport so I-14 applies). */
    public fun caliper(id: String = "instr-sim-caliper"): InstrumentRef = InstrumentRef(
        id = InstrumentId(id), type = InstrumentType.CALIPER, make = "Simulated", model = "fixture caliper 0.01 mm", serial = "FIXTURE-0001",
        driver = DriverRef("sim", "sylvac.sds-sms/1", "0.0.0-fixture"), transport = TransportKind.SIMULATED,
    )

    /** PLACEHOLDER budget in the shape of PROJECT_FORMAT 13.2 (all terms unverified). */
    public fun placeholderUncertainty(): Uncertainty = Uncertainty(
        standard = 0.0231,
        terms = listOf(
            UncertaintyTerm("resolution", TermType.TYPE_B, Distribution.RECTANGULAR, 0.005, 0.00289, "display step 0.01 mm"),
            UncertaintyTerm("instrument MPE", TermType.TYPE_B, Distribution.RECTANGULAR, 0.03, 0.01732, "PLACEHOLDER: unverified cheap-caliper class"),
            UncertaintyTerm("technique: repeatability and jaw alignment", TermType.TYPE_B, Distribution.NORMAL, 0.015, 0.015, "PLACEHOLDER"),
        ),
        basis = UncertaintyBasis.PLACEHOLDER, modelVersion = "budget-0",
    )

    /** Budget that cites a gauge-block check record (only valid together with a matching InstrumentCheck). */
    public fun checkedUncertainty(check: CalibrationId, standard: Double = 0.012): Uncertainty = Uncertainty(
        standard = standard,
        terms = listOf(UncertaintyTerm("instrument check", TermType.TYPE_A, Distribution.NORMAL, standard, standard, "gauge-block check ${check.v}")),
        basis = UncertaintyBasis.GAUGE_BLOCK_CHECK, modelVersion = "budget-0",
    )

    /** Little-endian int32 hex of a Sylvac count (mm x 10^6 = count x 10^-9 m), for fixture raw frames. */
    public fun sylvacBytesHex(mm: Decimal): String {
        require(mm.scale <= 6) { "fixture values have at most 6 decimals" }
        var n = mm.unscaled
        repeat(6 - mm.scale) { n *= 10 }
        val v = n.toInt()
        return (0 until 4).joinToString("") { ((v ushr (8 * it)) and 0xff).toString(16).padStart(2, '0') }
    }
}

/**
 * Builds a [GoldenProject]. Each [reading] appends a raw frame, a measurement and an association in the right
 * order (raw first, I-2) with deterministic ids and clock. Everything else is added explicitly.
 */
public class ProjectBuilder(private val projectId: String, private val title: String, private val boardId: String = "board-a4-charuco-8x12") {
    private var clockMs = 0L
    private var frameSeq = 0L
    private val session = "s-0001"
    private val instrument = Fx.caliper()

    private val measurements = mutableListOf<Measurement>()
    private val frames = mutableListOf<RawFrame>()
    private val associations = mutableListOf<Association>()
    private val groups = mutableListOf<ReadingGroup>()
    private val features = mutableListOf<Feature>()
    private val assumptions = mutableListOf<Assumption>()
    private val templateInstances = mutableListOf<TemplateInstance>()
    private val calibrations = mutableListOf<CalibrationRecord>()
    private val decisions = mutableListOf<PlanDecision>()
    private val snapshots = mutableListOf<PlanSnapshot>()
    private val irs = mutableListOf<ModelIR>()
    private val templates = linkedMapOf<String, String>()

    /** Stores [json] as a content-addressed template and returns its SHA-256 (I-20). */
    public fun template(json: String): String = Sha256.hex(json).also { templates[it] = json }

    /** Next deterministic stamp, 250 ms after the previous. */
    public fun tick(): ClockStamp { clockMs += 250; return Fx.stamp(clockMs) }

    public fun feature(f: Feature): ProjectBuilder = apply { features += f }
    public fun assumption(a: Assumption): ProjectBuilder = apply { assumptions += a }
    public fun templateInstance(t: TemplateInstance): ProjectBuilder = apply { templateInstances += t }
    public fun calibration(c: CalibrationRecord): ProjectBuilder = apply { calibrations += c }
    public fun decision(d: PlanDecision): ProjectBuilder = apply { decisions += d }
    public fun group(g: ReadingGroup): ProjectBuilder = apply { groups += g }
    public fun snapshot(s: PlanSnapshot): ProjectBuilder = apply { snapshots += s }
    public fun modelIr(m: ModelIR): ProjectBuilder = apply { irs += m }

    /** Replaces the live association of a reading by appending a superseding revision (reassignment). */
    public fun reassign(old: Association, newId: String, feature: FeatureId?, technique: String? = old.techniqueId): Association {
        val a = old.copy(id = newId, revision = old.revision + 1, supersedes = old.id, featureId = feature, techniqueId = technique,
            method = AssociationMethod.USER_ASSIGNED, decidedBy = Fx.user, decidedAt = tick())
        associations += a
        return a
    }

    /**
     * Appends one reading. Returns the measurement and its first association. [capture] HID readings carry text
     * instead of a frame, are COARSE and PROPOSED, and get no automatic association (I-18).
     */
    public fun reading(
        id: String, valueMm: String, technique: String, feature: String, targets: List<ParamRef>,
        contact: ContactMode = ContactMode.OUTSIDE,
        confirmation: Confirmation = Confirmation.CONFIRMED_BY_USER,
        uncertainty: Uncertainty = Fx.placeholderUncertainty(),
        mode: InstrumentMode = InstrumentMode.NORMAL,
        capture: CaptureMethod = CaptureMethod.BUTTON_ON_INSTRUMENT,
        calibrationRefs: List<CalibrationRef> = emptyList(),
        method: AssociationMethod = AssociationMethod.PLANNED_ACTIVE,
        associate: Boolean = true,
    ): Pair<Measurement, Association?> {
        val value = Decimal.parse(valueMm)
        val received = tick()
        val hid = capture == CaptureMethod.HID_WEDGE
        val raw: RawRef = if (hid) RawRef(emptyList(), "hid.wedge/1", "0.0.0-fixture", valueMm) else {
            frameSeq += 1
            frames += RawFrame(instrument.id, session, frameSeq, "00005020-0000-1000-8000-00805f9b34fb", FrameKind.NOTIFY, Fx.sylvacBytesHex(value), received)
            RawRef(listOf(RawFrameRef(session, frameSeq)), "sylvac.sds-sms/1", "0.0.0-fixture")
        }
        val accepted = confirmation.isAccepted
        val m = Measurement(
            id = MeasurementId(id), revision = 1, projectId = projectId, sequence = (measurements.size + 1).toLong(),
            source = ValueSource.INSTRUMENT, instrument = instrument, quantity = MeasuredQuantity.LENGTH, contactMode = contact,
            modeDeclaredBy = ModeDeclaredBy.PLAN, instrumentMode = mode, value = Quantity(Magnitude.Exact(value), Dimension.LENGTH),
            display = DisplayFormat("mm", 2), resolution = Quantity.mm("0.01"), uncertainty = uncertainty, calibrationRefs = calibrationRefs,
            timing = Timing(received, null, if (hid) TimingQuality.COARSE else TimingQuality.FINE, null, AlignmentMethod.NONE),
            captureMethod = if (hid) CaptureMethod.HID_WEDGE else capture, confirmation = confirmation,
            confirmedAt = if (accepted) tick() else null, confirmedBy = if (accepted) Fx.user else null, raw = raw,
            spatial = SpatialContext(FrameRef.Board(boardId), RegistrationQuality(RegistrationState.REGISTERED, PoseSource.MARKER_PNP, 0.4, PoseSigma(0.15, 0.2), boardId)),
        )
        measurements += m
        val a = if (associate) Association(
            id = "a-$id", revision = 1, measurementId = m.id, techniqueId = technique, featureId = FeatureId(feature), targets = targets,
            method = if (hid) AssociationMethod.USER_ASSIGNED else method, decidedBy = if (hid) Fx.user else Fx.app, decidedAt = tick(),
        ).also { associations += it } else null
        return m to a
    }

    /** Assembles ledgers, files and manifest. [synthetic] must be true when any simulated input is present (I-14). */
    public fun build(name: String): GoldenProject {
        val ledgers = linkedMapOf<String, List<String>>()
        fun <T> ledger(file: String, entity: String, ser: KSerializer<T>, items: List<T>, idOf: (T) -> String, revOf: (T) -> Int, actor: (T) -> ActorInfo) {
            if (items.isEmpty()) return
            val s = LedgerEntry.serializer(ser)
            val lines = mutableListOf<String>()
            items.forEachIndexed { i, item ->
                val e = LedgerEntry(seq = i.toLong(), prev = null, entity = entity, entityId = idOf(item), revision = revOf(item), op = LedgerOp.PUT,
                    at = Fx.stamp(10_000L + i), actor = actor(item), payload = item)
                lines += LedgerChain.encodeNext(s, lines.lastOrNull(), e)
            }
            ledgers[file] = lines
        }
        ledger("measurements", "measurement", Measurement.serializer(), measurements, { it.id.v }, { it.revision }, { Fx.simulator })
        ledger("associations", "association", Association.serializer(), associations, { it.id }, { it.revision }, { it.decidedBy })
        ledger("features", "feature", Feature.serializer(), features, { it.id.v }, { it.revision }, { Fx.app })
        ledger("assumptions", "assumption", Assumption.serializer(), assumptions, { it.id.v }, { it.revision }, { Fx.user })
        ledger("templates-instances", "templateInstance", TemplateInstance.serializer(), templateInstances, { it.id }, { it.revision }, { Fx.app })
        ledger("calibrations", "calibration", CalibrationRecord.serializer(), calibrations, { it.id.v }, { it.version }, { Fx.user })
        ledger("plan-decisions", "planDecision", PlanDecision.serializer(), decisions, { it.planItemId.v }, { 1 }, { it.decidedBy })
        ledger("reading-groups", "readingGroup", ReadingGroup.serializer(), groups, { it.id }, { 1 }, { Fx.app })

        val files = linkedMapOf<String, String>()
        templates.forEach { (hash, json) -> files["templates/$hash.json"] = json }
        snapshots.forEach { files["snapshots/plan/${it.id}.json"] = ModelJson.json.encodeToString(PlanSnapshot.serializer(), it) }
        irs.forEach { files["snapshots/model/${it.id}.json"] = ModelJson.json.encodeToString(ModelIR.serializer(), it) }
        val rawLog = frames.joinToString("\n") { ModelJson.json.encodeToString(RawFrame.serializer(), it) }
        if (frames.isNotEmpty()) files["raw/${instrument.id.v}/$session-0001.jsonl"] = rawLog + "\n"

        val roles = mapOf("templates/" to "template", "snapshots/plan/" to "snapshot-plan", "snapshots/model/" to "snapshot-model", "raw/" to "raw-log")
        val manifestFiles = files.map { (path, text) ->
            ManifestFile(path, text.encodeToByteArray().size.toLong(), Sha256.hex(text), roles.entries.first { path.startsWith(it.key) }.value,
                if (path.endsWith(".jsonl")) "application/x-ndjson" else "application/json", true, Fx.wall0)
        }
        val checkpoints = ledgers.mapValues { (file, lines) ->
            LedgerCheckpoint(lines.size.toLong(), "ledgers/$file.jsonl", LedgerChain.head(lines), lines.size - 1L)
        }
        val tool = ToolInfo("metrologie-fixtures", "0.0.0-fixture", "foss", null)
        val manifest = ProjectManifest(
            projectId = projectId, title = title, createdAt = Fx.wall0, createdBy = tool, lastWrittenBy = tool, synthetic = true,
            ledgers = checkpoints, files = manifestFiles,
        )
        val manifestJson = ModelJson.json.encodeToString(ProjectManifest.serializer(), manifest)
        files["manifest.json"] = manifestJson
        files["manifest.sha256"] = Sha256.hex(manifestJson)
        ledgers.forEach { (file, lines) -> files["ledgers/$file.jsonl"] = lines.joinToString("\n") + "\n" }

        val state = ProjectState(
            projectId = projectId, synthetic = true, measurements = measurements.toList(), rawFrames = frames.toList(),
            associations = associations.toList(), readingGroups = groups.toList(), features = features.toList(), assumptions = assumptions.toList(),
            templateInstances = templateInstances.toList(), storedTemplateHashes = templates.keys.toSet(), calibrations = calibrations.toList(),
            planDecisions = decisions.toList(), planSnapshots = snapshots.toList(), modelIRs = irs.toList(), manifest = manifest,
        )
        return GoldenProject(name, state, manifest, files, ledgers)
    }
}
