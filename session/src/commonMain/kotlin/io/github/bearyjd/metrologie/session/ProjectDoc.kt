package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.CalibrationRecord
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureId
import io.github.bearyjd.metrologie.core.model.FeatureKind
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.FrameRef
import io.github.bearyjd.metrologie.core.model.InstrumentRef
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.planner.PlanResult
import io.github.bearyjd.metrologie.project.LedgerSpec
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore

/** Per-capture state that is not part of the ledgers (it is re-derived on reopen). */
internal class CaptureNote(
    val attention: Attention = Attention.NONE,
    val verdict: Verdict = Verdict.UNKNOWN,
    val expectedMm: Double? = null,
    /** Items offered first in the chooser (contested: previous and active). */
    val offered: List<PlanItemId> = emptyList(),
    val note: String? = null,
    /** Clock nanos at which TIMED confirmation fires. */
    val autoConfirmAtNanos: Long? = null,
)

/**
 * The open project as the session sees it: a mirror of the ledgers kept in step with every write (so that the view
 * does not re-read disk) plus the current plan. All writes go through here, in an order that keeps I-2 (raw before
 * measurement) and I-13 (association after the measurement it names). Not thread-safe: the session's mutex guards it.
 */
internal class ProjectDoc(
    val store: ProjectStore,
    val template: TemplateDef,
    var instance: TemplateInstance,
    val appActor: ActorInfo,
    val userActor: ActorInfo,
) {
    val projectId: String get() = store.projectId
    val measurements = ArrayList<Measurement>()
    val associations = ArrayList<Association>()
    val decisions = ArrayList<PlanDecision>()
    val assumptions = LinkedHashMap<String, Assumption>()
    val features = ArrayList<Feature>()
    /** Gauge-block checks in the order they were recorded. */
    val checks = ArrayList<CalibrationRecord.InstrumentCheck>()
    val heads = LinkedHashMap<String, String>()
    val notes = HashMap<CaptureId, CaptureNote>()

    var nextMeasurement = 1
    var nextAssociation = 1
    var nextSnapshot = 1
    var lastIr: ModelIR? = null
    lateinit var plan: PlanResult
    lateinit var model: ConstraintModel

    // ---- active item (session state, not ledgered)
    var activeId: PlanItemId? = null
    var activeSince: io.github.bearyjd.metrologie.core.model.ClockStamp? = null
    var previousActive: PlanItemId? = null
    var lastNext: PlanItemId? = null
    var lastCapture: LastCapture? = null
    var duplicatesIgnored = 0
    var lastConfirmedJaw: io.github.bearyjd.metrologie.core.model.ContactMode? = null

    private val byId = HashMap<MeasurementId, Measurement>()

    fun newMeasurementId(): MeasurementId = MeasurementId("m-" + (nextMeasurement++).toString().padStart(4, '0'))
    fun newAssociationId(): String = "a-" + (nextAssociation++).toString().padStart(4, '0')

    // ---- queries

    private fun supersededIds(): Set<MeasurementId> = measurements.mapNotNull { it.supersedes }.toSet()

    /** Measurements not superseded by a later revision (any confirmation, including REJECTED). */
    fun live(): List<Measurement> { val dead = supersededIds(); return measurements.filter { it.id !in dead } }

    /** Live measurements that are neither rejected nor superseded: pending, confirmed or tray. */
    fun active(): List<Measurement> = live().filter { it.confirmation != Confirmation.REJECTED && it.confirmation != Confirmation.SUPERSEDED }

    fun accepted(): List<Measurement> = active().filter { it.confirmation.isAccepted }

    fun measurement(id: MeasurementId): Measurement? = byId[id]

    fun index(m: Measurement) { byId[m.id] = m }

    fun liveAssociation(m: MeasurementId): Association? {
        val dead = associations.mapNotNull { it.supersedes }.toSet()
        return associations.lastOrNull { it.measurementId == m && it.id !in dead }
    }

    /** First revision of the capture that [m] belongs to. */
    fun captureIdOf(m: Measurement): CaptureId {
        var cur = m
        while (true) cur = cur.supersedes?.let { byId[it] } ?: return CaptureId(cur.id.v)
    }

    /** Number of the first revision of capture [id]: when the reading entered the project, whatever was done to it since. */
    fun firstSequence(id: CaptureId): Long = byId[MeasurementId(id.v)]?.sequence ?: 0L

    fun liveOf(id: CaptureId): Measurement? = live().firstOrNull { captureIdOf(it) == id }

    /** Items with an unconfirmed capture bound to them. */
    fun pendingItems(): Set<PlanItemId> =
        active().filter { it.confirmation == Confirmation.PROPOSED }.mapNotNull { liveAssociation(it.id)?.planItemId }.toSet()

    fun pendingFor(item: PlanItemId): Measurement? =
        active().firstOrNull { it.confirmation == Confirmation.PROPOSED && liveAssociation(it.id)?.planItemId == item }

    // ---- ledger writes (each returns after the line is flushed)

    private suspend fun head(spec: LedgerSpec, e: io.github.bearyjd.metrologie.project.RawEntry) { heads[spec.name] = e.hash }

    suspend fun putMeasurement(m: Measurement, actor: ActorInfo, reason: String? = null) {
        head(Ledgers.MEASUREMENTS, store.put(Ledgers.MEASUREMENTS, Measurement.serializer(), m.id.v, m, actor, m.revision, reason))
        measurements += m
        byId[m.id] = m
    }

    /**
     * Records feature [id] if a technique of the template names it and the project has no record of it. The width of the
     * L-bracket names `stock`, which its template does not list; listing it there would change the hash stored projects pin.
     */
    suspend fun declareFeature(id: FeatureId) {
        if (features.any { it.id == id } || template.techniques.none { it.feature == id.v }) return
        putFeature(
            Feature(
                id = id, revision = 1, kind = FeatureKind.OTHER, templateRole = id.v, origin = FeatureOrigin.TEMPLATE,
                decision = FeatureDecision.CONFIRMED, frame = FrameRef.Part(instance.id), valueClass = ValueClass.ESTIMATED,
                basis = "named by a technique of the template; values are priors until measured",
            ),
            appActor,
        )
    }

    suspend fun putAssociation(a: Association) {
        a.featureId?.let { declareFeature(it) }   // the feature first, so that no association names a missing one (I-13)
        head(Ledgers.ASSOCIATIONS, store.put(Ledgers.ASSOCIATIONS, Association.serializer(), a.id, a, a.decidedBy, a.revision))
        associations += a
    }

    suspend fun putDecision(d: PlanDecision) {
        head(Ledgers.PLAN_DECISIONS, store.put(Ledgers.PLAN_DECISIONS, PlanDecision.serializer(), d.planItemId.v, d, d.decidedBy, null, d.reason, d.at))
        decisions += d
    }

    suspend fun putAssumption(a: Assumption, actor: ActorInfo, reason: String? = null) {
        head(Ledgers.ASSUMPTIONS, store.put(Ledgers.ASSUMPTIONS, Assumption.serializer(), a.id.v, a, actor, a.revision, reason))
        assumptions[a.id.v] = a
    }

    suspend fun putFeature(f: Feature, actor: ActorInfo, reason: String? = null) {
        head(Ledgers.FEATURES, store.put(Ledgers.FEATURES, Feature.serializer(), f.id.v, f, actor, f.revision, reason))
        features += f
    }

    suspend fun putCheck(c: CalibrationRecord.InstrumentCheck) {
        head(Ledgers.CALIBRATIONS, store.put(Ledgers.CALIBRATIONS, CalibrationRecord.serializer(), c.id.v, c, userActor, at = c.createdAt))
        checks += c
    }

    /**
     * True while any uncertainty in play is a PLACEHOLDER (I-6): that of an accepted reading, or the planned one of an item still without an
     * accepted reading. The planned figure of an item that has its reading is history; the reading's own budget counts. What was marked on
     * a photo (sketch or tapped outline) never has a measured budget.
     */
    fun placeholderInPlay(): Boolean = SketchFeatures.current(features) != null || TapOutlineFeatures.current(features) != null || accepted().any { it.uncertainty.isPlaceholder } ||
        plan.snapshot.items.any { it.expectedUncertainty.isPlaceholder && it.status != PlanStatus.CONFIRMED && it.status != PlanStatus.CONFLICT }

    suspend fun putInstrument(ref: InstrumentRef) {
        if (store.latest(Ledgers.INSTRUMENTS, ref.id.v) == null)
            store.put(Ledgers.INSTRUMENTS, InstrumentRef.serializer(), ref.id.v, ref, appActor)
    }

    /** Heads of the ledgers that carry evidence; a [ModelIR] stamped with these is stale once any of them moves. */
    fun evidenceHeads(): Map<String, String> = heads.filterKeys { it in EVIDENCE }.toSortedMap()

    companion object {
        val EVIDENCE: Set<String> = setOf(
            Ledgers.MEASUREMENTS, Ledgers.ASSOCIATIONS, Ledgers.FEATURES, Ledgers.ASSUMPTIONS, Ledgers.TEMPLATE_INSTANCES,
            Ledgers.PLAN_DECISIONS, Ledgers.CALIBRATIONS,
        ).map { it.name }.toSet()
    }
}
