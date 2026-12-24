package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.AssociationMethod
import io.github.bearyjd.metrologie.core.model.AlignmentMethod
import io.github.bearyjd.metrologie.core.model.AssumptionId
import io.github.bearyjd.metrologie.core.model.CalibrationId
import io.github.bearyjd.metrologie.core.model.CalibrationRecord
import io.github.bearyjd.metrologie.core.model.CalibrationRef
import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.DiscreteChoice
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.Feature
import io.github.bearyjd.metrologie.core.model.FeatureDecision
import io.github.bearyjd.metrologie.core.model.FeatureId
import io.github.bearyjd.metrologie.core.model.FeatureOrigin
import io.github.bearyjd.metrologie.core.model.FrameRef
import io.github.bearyjd.metrologie.core.model.InstrumentMode
import io.github.bearyjd.metrologie.core.model.InstrumentRef
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.MeasuredQuantity
import io.github.bearyjd.metrologie.core.model.Measurement
import io.github.bearyjd.metrologie.core.model.MeasurementId
import io.github.bearyjd.metrologie.core.model.ModeDeclaredBy
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.PlannedMeasurement
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawRef
import io.github.bearyjd.metrologie.core.model.Sha256
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.Timing
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.Estimate
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.core.model.isExtremumOrHold
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import io.github.bearyjd.metrologie.drivers.decoders.ManualEntryDecoder
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.TemplateJson
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.planner.MeasurementPlanner
import io.github.bearyjd.metrologie.engine.planner.PlanInput
import io.github.bearyjd.metrologie.export.ExportContext
import io.github.bearyjd.metrologie.export.ExportSuite
import io.github.bearyjd.metrologie.export.PlaceholderPolicy
import io.github.bearyjd.metrologie.project.ImportOutcome
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectException
import io.github.bearyjd.metrologie.project.ProjectPackager
import io.github.bearyjd.metrologie.project.ProjectPaths
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.github.bearyjd.metrologie.export.ExportOptions as ExportFormats
import io.github.bearyjd.metrologie.project.ExportOptions as PackageOptions

private class UndoStep(val label: String, val run: suspend () -> CommandResult)

private fun pad(n: Int) = n.toString().padStart(4, '0')
private fun ClockStamp.plusMs(ms: Long): ClockStamp = copy(bootNanos = bootNanos + ms * 1_000_000, wall = wall + ms.milliseconds)

/** Everything a measurement revision is built from (instrument reading, typed value or restored revision). */
private class MData(
    val source: ValueSource,
    val instrument: InstrumentRef?,
    val value: Decimal,
    val display: DisplayFormat?,
    val resolution: Quantity?,
    val instrumentMode: InstrumentMode,
    val method: CaptureMethod,
    val receivedAt: ClockStamp,
    val quality: TimingQuality,
    val raw: RawRef,
    val note: String?,
    val declaredJaw: ContactMode?,
    val simulated: Boolean,
    /** What the decoder (or the way of capture) took for granted; stored with the reading. */
    val assumptions: List<String>,
)

/** The unit values of [d] are kept in ([Quantity] is canonical). */
private fun canonicalUnit(d: Dimension): String = when (d) { Dimension.LENGTH -> "mm"; Dimension.ANGLE -> "deg"; Dimension.RATIO -> "" }

/** Minimum spacing of state publishes caused by one repeating collector failure. */
private const val FAILURE_PUBLISH_MS = 1_000L
private const val FAILURE_QUIET_MS = 60_000L

private const val COMPARING_PRINT = "a print is being compared with the model; leave that screen to measure the part"

internal class DefaultProjectSession(private val cfg: SessionConfig) : ProjectSession, PipelineHost {
    private val mutex = Mutex()
    private var settleJob: Job? = null
    private val flow = MutableStateFlow(SessionViewState.EMPTY)
    override val state: StateFlow<SessionViewState> = flow.asStateFlow()

    private var opts: SessionOptions = cfg.options
    override val options: SessionOptions get() = opts
    private val storeConfig = StoreConfig(cfg.tool, { cfg.clock.now() })
    private val appActor: ActorInfo = storeConfig.actor
    private val userActor: ActorInfo = appActor.copy(kind = Actor.USER)
    private val simActor: ActorInfo = appActor.copy(kind = Actor.SIMULATOR)

    private var doc: ProjectDoc? = null
    /** The last reading that arrived with no project open ([SessionViewState.unusedReading]). */
    private var unused: Notice? = null
    private val runtimes = LinkedHashMap<InstrumentId, InstrumentRuntime>()
    private var offers: List<InstrumentOffer> = emptyList()
    private var projects: List<ProjectListItem> = emptyList()
    private val notices = ArrayList<Notice>()
    private var exportView = ExportView()
    private val undo = ArrayList<UndoStep>()
    private val timers = HashMap<CaptureId, Job>()
    private val pipeline = AcquisitionPipeline(this)
    private var revision = 0L
    private var guidance: GuidanceState? = null
    private var dirty = true
    /** While true the user measures a print, not the part ([UserEvent.SetPrintComparison]): nothing may become a capture. */
    private var comparingPrint = false

    override val hasOpenProject: Boolean get() = doc != null

    fun start() {
        refreshOffers()
        refreshProjects()
        publish()
    }

    /** The running export, so [UserEvent.CancelExport] can stop it and the UI leaving (rotation, back) does not. */
    @kotlin.concurrent.Volatile private var exportJob: Deferred<CommandResult>? = null
    /** True from the point the bundle is stored (not cancellable) until the export ends. */
    @kotlin.concurrent.Volatile private var exportStoring = false
    /** The result of a store that completed, so a late Cancel that still ends the Deferred as cancelled reports what really happened. */
    @kotlin.concurrent.Volatile private var exportStored: CommandResult? = null

    override suspend fun send(event: UserEvent): CommandResult {
        if (event === UserEvent.CancelExport) {
            // Once the bundle is being stored it is written whole; cancelling then would report "nothing stored" falsely.
            if (exportStoring) return CommandResult.Rejected("The case is being saved and can no longer be cancelled.")
            exportJob?.cancel(); return CommandResult.Done()
        }
        if (event is UserEvent.Export) {
            if (exportJob?.isActive == true) return CommandResult.Rejected("A case is already being made.")
            // Runs in the session scope on the work dispatcher: the caller (the main thread) only waits, and a caller that goes
            // away (rotation, back) does not stop it. The state machine stays serialised by [mutex].
            val job = cfg.scope.async(cfg.workDispatcher) { sendLocked(event) }
            exportJob = job
            exportStored = null
            // Cleared when the work ends, not when this caller leaves: a rotated-away caller must not orphan a running export.
            job.invokeOnCompletion { if (exportJob === job) exportJob = null }
            try {
                return job.await()
            } catch (e: CancellationException) {
                // The export was cancelled (CancelExport) while this caller is still wanted: a result, not a cancellation. A cancelled caller rethrows.
                exportStored?.let { if (job.isCancelled) return it }
                if (job.isCancelled && coroutineContext[Job]?.isActive != false) return CommandResult.Rejected("Making the case was cancelled.")
                throw e
            }
        }
        return sendLocked(event)
    }

    private suspend fun sendLocked(event: UserEvent): CommandResult {
        if (event is UserEvent.ConnectInstrument) {
            return try {
                connect(event.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutex.withLock { failed(e) }
            }
        }
        return mutex.withLock {
            val r = try {
                dispatch(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProjectException) {
                notice(NoticeLevel.ERROR, e.message ?: "project error")
                CommandResult.Rejected(e.message ?: "project error")
            } catch (e: IllegalArgumentException) {
                CommandResult.Rejected(e.message ?: "invalid argument")
            } catch (e: Exception) {
                // IllegalStateException, IOException, ZipException (corrupt archive), disk-full errors, ...
                failed(e)
            }
            publish()
            r
        }
    }

    /** An unexpected failure of a command: tell the user and keep the session usable. Call under the lock. */
    private fun failed(e: Exception): CommandResult.Rejected {
        val text = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "internal error"
        notice(NoticeLevel.ERROR, text)
        publish()
        return CommandResult.Rejected(text)
    }

    /**
     * Repeated-failure state of one collector source: how often it failed, its Notice (showing the latest message), when
     * it last published, whether a count is still unpublished and the trailing publish that will flush it.
     */
    private class FailureRun(var count: Int, var lastFailNanos: Long, var lastPublishNanos: Long, var notice: Notice) {
        var dirty = false
        var trailing: Job? = null
    }
    private val failures = HashMap<String, FailureRun>()

    private fun clearFailures() {
        failures.values.forEach { it.trailing?.cancel() }
        failures.clear()
    }

    /**
     * Runs one collector step under the lock; a failure becomes a Notice instead of killing the collector or the app.
     * Failures are keyed on the source ([what]), not on their text: however the message varies (path, byte count,
     * sequence) and however successes interleave, one source shows one Notice ("repeated N times", latest message,
     * latest time). Publishes are rate-limited per source to one per [FAILURE_PUBLISH_MS]; a skipped publish is flushed by
     * a trailing publish so the displayed count never stays stale. A source quiet for [FAILURE_QUIET_MS] starts afresh.
     */
    private suspend fun collectorStep(what: String, block: suspend () -> Unit) {
        mutex.withLock {
            var failed: String? = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = "$what: ${e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName}"
            }
            if (failed == null) {
                publish()
                return@withLock
            }
            val now = cfg.clock.now().bootNanos
            val run = failures[what]?.takeIf { now < it.lastFailNanos || now - it.lastFailNanos < FAILURE_QUIET_MS * 1_000_000 }
            if (run != null) {
                run.count++
                run.lastFailNanos = now
                val merged = Notice(NoticeLevel.ERROR, "$failed (repeated ${run.count} times)", now)
                val i = notices.indexOfFirst { it === run.notice }
                if (i >= 0) notices[i] = merged else addNotice(merged)   // already rolled out of the list: show it again
                run.notice = merged
                if (now - run.lastPublishNanos < FAILURE_PUBLISH_MS * 1_000_000 && now >= run.lastPublishNanos) {
                    run.dirty = true
                    if (run.trailing == null) run.trailing = cfg.scope.launch {
                        delay(FAILURE_PUBLISH_MS)
                        mutex.withLock {
                            if (failures[what] === run && run.dirty) { run.dirty = false; run.lastPublishNanos = cfg.clock.now().bootNanos; publish() }
                            run.trailing = null
                        }
                    }
                    return@withLock
                }
                run.lastPublishNanos = now
                run.dirty = false
            } else {
                failures[what]?.trailing?.cancel()
                val n = Notice(NoticeLevel.ERROR, failed, now)
                addNotice(n)
                failures[what] = FailureRun(1, now, now, n)
            }
            publish()
        }
    }

    override suspend fun shutdown() {
        mutex.withLock {
            clearFailures()
            if (doc != null) closeProject() else stopAllInstruments()
            publish()
        }
    }

    // ============================================================ dispatch

    private suspend fun dispatch(e: UserEvent): CommandResult = when (e) {
        is UserEvent.CreateProject -> createProject(e.request)
        is UserEvent.OpenProject -> openProject(e.projectId)
        is UserEvent.RenameProject -> renameProject(e.projectId, e.title)
        is UserEvent.DeleteProject -> deleteProject(e.projectId)
        UserEvent.CloseProject -> if (doc == null) CommandResult.Rejected("no project is open") else closeProject()
        UserEvent.RefreshProjects -> { refreshProjects(); CommandResult.Done() }
        UserEvent.RefreshInstruments -> { refreshOffers(); CommandResult.Done() }
        is UserEvent.ConnectInstrument -> CommandResult.Rejected("handled elsewhere")
        is UserEvent.DisconnectInstrument -> disconnect(e.id)
        is UserEvent.DeclareJawMode -> declare(e)
        is UserEvent.RecordInstrumentCheck -> withDoc { recordCheck(it, e) }
        is UserEvent.SelectItem -> withDoc { selectItem(it, e.id, pin = false) }
        is UserEvent.PinItem -> withDoc { selectItem(it, e.id, pin = true) }
        is UserEvent.WaiveItem -> withDoc { waive(it, e.id, e.reason) }
        is UserEvent.UnwaiveItem -> withDoc { unwaive(it, e.id) }
        is UserEvent.ConfirmCapture -> withDoc { confirm(it, e.id, auto = false) }
        is UserEvent.CorrectCapture -> withDoc { correct(it, e.id, e.text) }
        is UserEvent.RetakeCapture -> withDoc { retake(it, e.id) }
        is UserEvent.AssignCapture -> withDoc { assign(it, e.id, e.item) }
        is UserEvent.EnterManualReading -> withDoc { manual(it, e.text, e.item) }
        is UserEvent.CaptureLive -> withDoc { captureLive(it, e.instrument) }
        is UserEvent.SetPrintComparison -> { if (comparingPrint && !e.on) pipeline.requireMove(runtimes.values); comparingPrint = e.on; CommandResult.Done() }
        is UserEvent.ToggleAssumption -> withDoc { toggleAssumption(it, e.id, e.on) }
        UserEvent.Undo -> withDoc { undoLast() }
        is UserEvent.SetConfirmationPolicy -> { opts = opts.copy(confirmation = e.policy); CommandResult.Done() }
        is UserEvent.SaveSketch -> withDoc { saveSketch(it, e.sketch) }
        is UserEvent.EditSketch -> withDoc { editSketch(it, e.base, e.sketch) }
        is UserEvent.SaveTappedOutline -> withDoc { saveTappedOutline(it, e.outline, e.retakeMovedReadings) }
        is UserEvent.Export -> withDoc { export(it, e.request) }
        UserEvent.CancelExport -> CommandResult.Done()
        is UserEvent.SharePackage -> withDoc { share(it, e) }
        is UserEvent.ShareExportFile -> withDoc { shareExportFile(it, e) }
        is UserEvent.ImportPackage -> importPackage(e)
    }

    private suspend fun withDoc(block: suspend (ProjectDoc) -> CommandResult): CommandResult =
        doc?.let { block(it) } ?: CommandResult.Rejected("no project is open")

    // ============================================================ notices, publish

    override fun notice(level: NoticeLevel, text: String) {
        addNotice(Notice(level, text, cfg.clock.now().bootNanos))
    }

    private fun addNotice(n: Notice) {
        notices += n
        while (notices.size > opts.maxNotices) notices.removeAt(0)
    }

    override fun unusedReading(text: String) {
        val n = Notice(NoticeLevel.INFO, text, cfg.clock.now().bootNanos)
        addNotice(n)
        unused = n
    }

    override fun publish() {
        revision++
        val d = doc
        val now = cfg.clock.now()
        if (d != null && (dirty || guidance == null)) { guidance = GuidanceMapper.build(d, 0, false); dirty = false }
        val settling = d?.activeSince?.nanosSince(now)?.let { it > 0 } ?: false
        val g = if (d == null) null else guidance?.copy(revision = revision, settling = settling)
        val sketch = d?.let { SketchFeatures.current(it.features) }
        flow.value = SessionViewState(
            revision = revision, projects = projects, project = d?.let { listItem(it) }, instruments = instrumentViews(), guidance = g,
            captures = if (d == null) emptyList() else captureViews(d, now), export = exportView, undo = undo.lastOrNull()?.label,
            settings = SettingsView(opts.confirmation), templates = cfg.templates.templates, notices = notices.toList(),
            sketch = sketch,
            outline = d?.let { outlineView(it) },
            sketchSize = if (d != null && sketch != null) sketchSize(d) else null,
            comparingPrint = comparingPrint,
            unusedReading = unused,
        )
    }

    private fun listItem(d: ProjectDoc) = ProjectListItem(
        d.projectId, d.store.manifestSnapshot.title, d.template.id, d.store.manifestSnapshot.createdAt.toString(),
        d.store.manifestSnapshot.synthetic, d.plan.analysis.status,
    )

    private fun instrumentViews(): List<InstrumentView> {
        val known = offers.associateBy { it.id } + runtimes.mapValues { it.value.offer }
        return known.values.map { o ->
            val rt = runtimes[o.id]
            val link = rt?.link ?: LinkState.Idle
            InstrumentView(
                id = o.id, label = o.label, driverId = o.driverId, transport = o.transport, connected = rt != null,
                link = linkView(link), linkText = linkText(link), battery = rt?.battery, capabilities = rt?.instrument?.capabilities.orEmpty(),
                live = rt?.currentLive?.takeIf { it.valid && it.value != null }?.let { LiveReading(it.value.toString(), canonicalUnit(it.dimension ?: Dimension.LENGTH), it.at.bootNanos, it.kind.name) },
                declaredJaw = rt?.declaredJaw, simulated = o.transport == TransportKind.SIMULATED || o.driverId == "sim",
                check = doc?.checks?.lastOrNull { it.instrument == o.id && InstrumentChecks.isOneDevice(o.transport) }?.let(InstrumentChecks::view),
                canRecordCheck = InstrumentChecks.isOneDevice(o.transport) && doc?.store?.latest(Ledgers.INSTRUMENTS, o.id.v) != null,
            )
        }
    }

    private fun linkView(l: LinkState): LinkView = when (l) {
        LinkState.Idle -> LinkView.IDLE; LinkState.Connecting -> LinkView.CONNECTING; LinkState.Bonding -> LinkView.BONDING
        LinkState.SettingUp -> LinkView.SETTING_UP; LinkState.Ready -> LinkView.READY; is LinkState.Reconnecting -> LinkView.RECONNECTING
        is LinkState.Lost -> LinkView.LOST; LinkState.Closed -> LinkView.CLOSED
    }

    private fun linkText(l: LinkState): String = when (l) {
        is LinkState.Lost -> "Lost" + (l.reason?.let { ": $it" } ?: "")
        is LinkState.Reconnecting -> "Reconnecting (attempt ${l.attempt})"
        else -> linkView(l).name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    // ============================================================ projects

    private fun refreshOffers() { offers = cfg.instrumentFactories.flatMap { it.offers() }.distinctBy { it.id } }

    private fun refreshProjects() {
        val fs = cfg.fs
        val root = cfg.projectsRoot
        if (!fs.exists(root)) { projects = emptyList(); return }
        fs.list(root).filter { it.name.startsWith(".trash-") }.forEach { try { fs.deleteRecursively(it) } catch (_: Exception) { } }
        projects = fs.list(root).filter { !it.name.startsWith(".") && fs.exists(it / ProjectPaths.MANIFEST) }.mapNotNull { dir ->
            try {
                val m = ModelJson.json.decodeFromString(ProjectManifest.serializer(), fs.read(dir / ProjectPaths.MANIFEST) { readUtf8() })
                val template = try {
                    ProjectStore.open(fs, dir, storeConfig, readOnly = true).fold().state.templateInstances.lastOrNull()?.templateId
                } catch (_: Exception) { null }
                ProjectListItem(m.projectId, m.title, template, m.createdAt.toString(), m.synthetic)
            } catch (_: Exception) { null }
        }.sortedByDescending { it.createdWall }
    }

    private suspend fun createProject(req: NewProjectRequest): CommandResult {
        if (doc != null) closeProject()
        val tmpl = cfg.templates.resolve(req.templateId, req.discrete)
            ?: return CommandResult.Rejected("unknown template '${req.templateId}' or choices out of range")
        val known = tmpl.params.map { it.name }.toSet()
        for ((name, p) in req.priors) {
            if (name !in known) return CommandResult.Rejected("unknown parameter '$name' for template ${tmpl.id}")
            if (!(p.mm.isFinite() && p.mm > 0.0 && p.mm <= 5000.0 && p.sigmaMm.isFinite() && p.sigmaMm > 0.0)) return CommandResult.Rejected("rough size of '$name' is out of range")
            if (p.source != ValueSource.VISION && p.source != ValueSource.USER_ASSUMPTION) return CommandResult.Rejected("a rough size can only come from a photo or a user-confirmed published size")
        }
        val pid = cfg.ids.projectId()
        val title = req.partName.trim().ifEmpty { tmpl.label }
        val store = ProjectStore.create(cfg.fs, cfg.projectsRoot / pid, pid, title, storeConfig)
        val hash = store.putTemplate(tmpl.canonicalText())
        check(hash == tmpl.hash) { "stored template hash differs from the template hash (I-20)" }
        store.putTemplate(TemplateJson.write(tmpl)) // the whole definition with its wording, for readers without this app (ADR-0021)
        val discrete = discreteOf(tmpl, req).mapValues { DiscreteChoice(it.value.toString(), Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) }
        val instance = TemplateInstance(
            id = "ti-0001", revision = 1, templateId = tmpl.id, templateHash = tmpl.hash, discrete = discrete,
            features = tmpl.features.map { FeatureId(it.id) }, assumptions = tmpl.assumptions.map { AssumptionId(it.id) },
            priors = req.priors.mapValues { (_, p) -> Estimate(p.mm, p.sigmaMm, p.source, priorBasis(p.source)) },
        )
        val d = ProjectDoc(store, tmpl, instance, appActor, userActor)
        store.put(Ledgers.TEMPLATE_INSTANCES, TemplateInstance.serializer(), instance.id, instance, appActor, instance.revision)
        for (f in tmpl.features) {
            val feature = Feature(
                id = FeatureId(f.id), revision = 1, kind = f.kind, templateRole = f.label, origin = FeatureOrigin.TEMPLATE,
                decision = FeatureDecision.CONFIRMED, frame = FrameRef.Part(instance.id), valueClass = ValueClass.ESTIMATED,
                basis = "template instance; values are priors until measured",
            )
            store.put(Ledgers.FEATURES, Feature.serializer(), f.id, feature, appActor, 1)
            d.features += feature
        }
        for (a in tmpl.assumptions) d.putAssumption(ConstraintModel.defaultAssumption(instance.id, a), appActor)
        store.appendEvent("projectCreated", kotlinx.serialization.json.JsonObject(buildMap {
            put("templateId", kotlinx.serialization.json.JsonPrimitive(tmpl.id))
            req.accuracyClass?.let { put("accuracyClass", kotlinx.serialization.json.JsonPrimitive(it.name)) }
        }))
        for (l in listOf(Ledgers.TEMPLATE_INSTANCES, Ledgers.FEATURES)) store.entries(l).lastOrNull()?.let { d.heads[l.name] = it.hash }
        doc = d
        attachInstruments(d)
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        pipeline.requireMove(runtimes.values)
        undo.clear()
        refreshProjects()
        notice(NoticeLevel.INFO, "Created project '$title' from template ${tmpl.id}")
        return CommandResult.Done(pid)
    }

    private fun discreteOf(t: TemplateDef, req: NewProjectRequest): Map<String, Int> {
        val m = LinkedHashMap(req.discrete)
        Regex("^plate_rect_holes_(\\d+)x(\\d+)$").matchEntire(t.id)?.let { m["nx"] = it.groupValues[1].toInt(); m["ny"] = it.groupValues[2].toInt() }
        Regex("^stepped_shaft_(\\d+)$").matchEntire(t.id)?.let { m["steps"] = it.groupValues[1].toInt() }
        return m
    }

    private fun safeProjectDir(id: String): okio.Path? =
        if (id.isEmpty() || id.startsWith('.') || id.contains('/') || id.contains('\\') || id.contains("..")) null
        else (cfg.projectsRoot / id).takeIf { cfg.fs.exists(it / ProjectPaths.MANIFEST) }

    private suspend fun renameProject(id: String, raw: String): CommandResult {
        val title = raw.filter { !it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(80)
        if (title.isEmpty()) return CommandResult.Rejected("the name cannot be empty")
        val dir = safeProjectDir(id) ?: return CommandResult.Rejected("no project '$id'")
        val open = doc
        if (open != null && open.store.projectId == id) { if (open.store.manifestSnapshot.title != title) open.store.rename(title) }
        else {
            val s = ProjectStore.open(cfg.fs, dir, storeConfig)
            try { if (s.manifestSnapshot.projectId == id && s.manifestSnapshot.title != title) s.rename(title) } finally { s.close() }
        }
        refreshProjects()
        notice(NoticeLevel.INFO, "Renamed to '$title'")
        return CommandResult.Done(title)
    }

    private suspend fun deleteProject(id: String): CommandResult {
        val dir = safeProjectDir(id) ?: return CommandResult.Rejected("no project '$id'")
        if (doc?.store?.projectId == id) closeProject()
        // Move out of the list atomically first, then delete; a leftover ".trash-*" folder is purged on the next refresh.
        val trash = cfg.projectsRoot / ".trash-$id"
        if (cfg.fs.exists(trash)) cfg.fs.deleteRecursively(trash)
        cfg.fs.atomicMove(dir, trash)
        try { cfg.fs.deleteRecursively(trash) } catch (_: Exception) { /* purged by refreshProjects */ }
        refreshProjects()
        notice(NoticeLevel.INFO, "Deleted a project from this device")
        return CommandResult.Done()
    }

    private suspend fun openProject(id: String): CommandResult {
        if (doc != null) closeProject()
        val dir = cfg.projectsRoot / id
        if (!cfg.fs.exists(dir / ProjectPaths.MANIFEST)) return CommandResult.Rejected("no project '$id'")
        val store = ProjectStore.open(cfg.fs, dir, storeConfig)
        val fold = store.fold()
        val s = fold.state
        val instance = s.templateInstances.lastOrNull() ?: run { store.close(); return CommandResult.Rejected("project has no template instance") }
        val tmpl = Templates.byId(instance.templateId)
        if (tmpl == null || tmpl.hash != instance.templateHash) {
            store.close()
            return CommandResult.Rejected("template '${instance.templateId}' is not available in this version of the app (hash ${instance.templateHash.take(12)}); the project cannot be re-planned")
        }
        val d = ProjectDoc(store, tmpl, instance, appActor, userActor)
        d.measurements += s.measurements
        s.measurements.forEach { d.index(it) }
        d.associations += s.associations
        d.decisions += s.planDecisions
        d.features += s.features
        d.checks += s.calibrations.filterIsInstance<CalibrationRecord.InstrumentCheck>()
        s.assumptions.groupBy { it.id }.forEach { (aid, revs) -> d.assumptions[aid.v] = revs.maxBy { it.revision } }
        for (def in tmpl.assumptions) if (def.id !in d.assumptions) d.assumptions[def.id] = ConstraintModel.defaultAssumption(instance.id, def)
        d.nextMeasurement = (s.measurements.mapNotNull { it.id.v.removePrefix("m-").toIntOrNull() }.maxOrNull() ?: 0) + 1
        d.nextAssociation = (s.associations.mapNotNull { it.id.removePrefix("a-").toIntOrNull() }.maxOrNull() ?: 0) + 1
        // Plan and model snapshots share a number, and a model snapshot can be there without its plan (imported package): count the files,
        // listed or not. A crash can leave an unlisted one, and its number must not be used again with other bytes.
        val snapshotPaths = store.blobs().map { it.path } + store.unlistedPaths(ProjectPaths.SNAPSHOT_PLAN_DIR) + store.unlistedPaths(ProjectPaths.SNAPSHOT_MODEL_DIR)
        d.nextSnapshot = (snapshotPaths.mapNotNull { snapshotFile.matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        for (l in Ledgers.all) store.entries(l).lastOrNull()?.let { d.heads[l.name] = it.hash }
        d.lastIr = s.modelIRs.maxByOrNull { it.id }
        d.lastConfirmedJaw = d.accepted().maxByOrNull { it.sequence }?.contactMode?.takeIf { it != ContactMode.UNSPECIFIED }
        // A project saved before every feature its readings name was recorded gets the missing records.
        d.associations.mapNotNull { it.featureId }.distinct().forEach { d.declareFeature(it) }
        doc = d
        attachInstruments(d)
        store.openNotes.forEach { notice(NoticeLevel.INFO, "Recovery: $it") }
        fold.quarantined.forEach { notice(NoticeLevel.WARN, "Unreadable record kept but not used: ${it.message}") }
        exportView = ExportView() // before replan: replan fills in the readiness, and a reset after it showed "no project open" on a reopened, finished project
        replan(d, persist = false)
        val pending = d.active().filter { it.confirmation == Confirmation.PROPOSED }
        for (m in pending) restoreNote(d, m)
        // The item with the newest unconfirmed capture is the active one again (the active item itself is not ledgered).
        pending.sortedBy { it.sequence }.lastOrNull { d.liveAssociation(it.id)?.planItemId != null }
            ?.let { activate(d, d.liveAssociation(it.id)!!.planItemId, 0) }
        refreshActive(d, afterConfirm = false)
        pipeline.requireMove(runtimes.values)
        undo.clear()
        return CommandResult.Done("opened ${store.manifestSnapshot.title}")
    }

    private fun restoreNote(d: ProjectDoc, m: Measurement) {
        val a = d.liveAssociation(m.id)
        val item = a?.planItemId?.let { id -> d.plan.snapshot.items.firstOrNull { it.id == id } }
        val (verdict, expected) = if (item != null) verdictFor(d, item, m.value.magnitude.asDouble, m.uncertainty.standard) else Verdict.UNKNOWN to null
        val attention = when {
            item == null -> Attention.UNASSIGNED
            m.instrumentMode.isExtremumOrHold -> Attention.INSTRUMENT_MODE
            verdict == Verdict.SUSPICIOUS -> Attention.SUSPICIOUS
            verdict == Verdict.IMPLAUSIBLE -> Attention.IMPLAUSIBLE
            else -> Attention.NONE
        }
        d.notes[d.captureIdOf(m)] = CaptureNote(attention, verdict, expected)
    }

    private suspend fun closeProject(): CommandResult {
        clearFailures()
        val d = doc ?: return CommandResult.Done()
        timers.values.forEach { it.cancel() }
        timers.clear()
        stopAllInstruments()
        d.store.close()
        doc = null
        guidance = null
        undo.clear()
        exportView = ExportView()
        refreshProjects()
        return CommandResult.Done("closed")
    }

    // ============================================================ instruments

    private suspend fun stopAllInstruments() {
        for (rt in runtimes.values.toList()) stopRuntime(rt)
        runtimes.clear()
    }

    /** Makes a connected instrument part of the open project, before any of its frames or readings is stored there. */
    private suspend fun attach(d: ProjectDoc, rt: InstrumentRuntime) {
        if (rt.simulated && !d.store.manifestSnapshot.synthetic) d.store.markSynthetic()   // I-14, before any frame is recorded
        d.putInstrument(instrumentRef(rt))
    }

    /**
     * Carries the connections made while no project was open into the project just opened or created. The one exception: a
     * simulated instrument is not carried into a project that holds real readings, because that would mark it SYNTHETIC for good.
     */
    private suspend fun attachInstruments(d: ProjectDoc) {
        unused = null
        for ((id, rt) in runtimes.entries.map { it.key to it.value }) {
            if (rt.simulated && !d.store.manifestSnapshot.synthetic && d.measurements.isNotEmpty()) {
                stopRuntime(rt)
                runtimes.remove(id)
                notice(NoticeLevel.WARN, "${rt.offer.label}: disconnected, because connecting a simulated instrument would mark this project SYNTHETIC; connect it again to do that")
            } else attach(d, rt)
        }
    }

    private suspend fun connect(id: InstrumentId): CommandResult {
        val rt: InstrumentRuntime = mutex.withLock {
            // No project is needed: with none open nothing is stored, and opening or creating one takes the connection over.
            val old = runtimes[id]
            if (old != null && !ended(old)) return CommandResult.Done("already connected")
            if (old != null || offers.none { it.id == id }) refreshOffers()
            val offer = offers.firstOrNull { it.id == id } ?: return CommandResult.Rejected(
                if (old == null) "unknown instrument ${id.v}" else "${old.offer.label}: this connection is over. Switch the caliper on, then connect its new entry in the list",
            )
            if (old != null) { stopRuntime(old); runtimes.remove(id); publish() }   // its link is over: connecting again starts a new one
            val recorder = SessionRecorder(id.v, { doc?.store }, { cfg.clock.now() }, opts.rawFlushMs)
            val inst = cfg.instrumentFactories.firstNotNullOfOrNull { it.create(id, recorder, cfg.scope) }
                ?: return CommandResult.Rejected("no driver available for ${offer.label}")
            val r = InstrumentRuntime(offer, inst, recorder)
            runtimes[id] = r
            doc?.let { attach(it, r) }
            r.jobs += cfg.scope.launch(start = CoroutineStart.UNDISPATCHED) {
                inst.events.collect { e -> collectorStep(r.offer.label) { pipeline.onEvent(r, e) } }
            }
            r.jobs += cfg.scope.launch(start = CoroutineStart.UNDISPATCHED) {
                inst.status.collect { st -> collectorStep(r.offer.label) { r.link = st.link; st.battery?.let { b -> r.battery = b } } }
            }
            publish()
            r
        }
        // The (possibly slow) connect runs outside the lock so commands and events keep flowing.
        val failure = try { rt.instrument.start(); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e }
        return mutex.withLock {
            if (failure != null) {
                notice(NoticeLevel.ERROR, "${rt.offer.label}: connect failed: ${failure.message}")
                if (runtimes[id] === rt) { stopRuntime(rt); runtimes.remove(id) }
                publish()
                CommandResult.Rejected("connect failed: ${failure.message}")
            } else {
                // A keyboard that went away never comes back under its old id, so its entry is of no more use once one is connected.
                if (rt.offer.transport == TransportKind.BLE_HID_KEYS)
                    runtimes.values.filter { it !== rt && it.offer.transport == TransportKind.BLE_HID_KEYS && ended(it) }.forEach { stopRuntime(it); runtimes.remove(it.offer.id) }
                publish(); CommandResult.Done()
            }
        }
    }

    private fun ended(rt: InstrumentRuntime): Boolean = rt.link is LinkState.Lost || rt.link == LinkState.Closed

    private suspend fun stopRuntime(rt: InstrumentRuntime) {
        rt.jobs.forEach { it.cancel() }
        rt.jobs.clear()
        try { rt.recorder.flush() } catch (e: CancellationException) { throw e } catch (e: Exception) { notice(NoticeLevel.ERROR, "raw flush failed: ${e.message}") }
        try { rt.instrument.close() } catch (e: CancellationException) { throw e } catch (e: Exception) { notice(NoticeLevel.WARN, "close failed: ${e.message}") }
    }

    private suspend fun disconnect(id: InstrumentId): CommandResult {
        val rt = runtimes.remove(id) ?: return CommandResult.Rejected("${id.v} is not connected")
        stopRuntime(rt)
        return CommandResult.Done()
    }

    private fun declare(e: UserEvent.DeclareJawMode): CommandResult {
        val rt = runtimes[e.id] ?: return CommandResult.Rejected("${e.id.v} is not connected")
        rt.declaredJaw = e.mode
        return CommandResult.Done()
    }

    /** E2-7. The observations are written before the record that cites them; no measurement is touched. */
    private suspend fun recordCheck(d: ProjectDoc, e: UserEvent.RecordInstrumentCheck): CommandResult {
        val known = d.store.latest(Ledgers.INSTRUMENTS, e.id.v)?.payload
            ?: return CommandResult.Rejected("connect ${e.id.v} in this project first, so that the check names a known instrument")
        if (!InstrumentChecks.isOneDevice(ModelJson.json.decodeFromJsonElement(InstrumentRef.serializer(), known).transport))
            return CommandResult.Rejected("the app cannot tell one keyboard-type caliper from another, so a check of one would also be used for the others; readings over this connection stay PLACEHOLDER")
        val parsed = try { InstrumentChecks.parse(e.request) } catch (r: InstrumentChecks.Refused) { return CommandResult.Rejected(r.reasons) }
        // Numbered from the ledger and the stored files: a file left by a write that stopped before its record keeps its name.
        val used = d.store.entries(Ledgers.CALIBRATIONS).map { it.entityId } +
            d.store.blobs("calibration-observations").map { it.path.substringAfterLast('/').removeSuffix(".observations.json") }
        val id = CalibrationId("cal-" + pad((used.mapNotNull { it.removePrefix("cal-").toIntOrNull() }.maxOrNull() ?: 0) + 1))
        val text = ModelJson.json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), InstrumentChecks.observations(parsed))
        val blob = d.store.putBlob("calibration/${id.v}.observations.json", text.encodeToByteArray(), refs = listOf("calibrations:${id.v}"))
        val previous = d.checks.lastOrNull { it.instrument == e.id }
        d.putCheck(InstrumentChecks.record(parsed, id, e.id, previous, cfg.clock.now(), d.nextMeasurement - 1, io.github.bearyjd.metrologie.core.model.BlobRef(blob.sha256, blob.path, blob.size)))
        replan(d, persist = true)
        return CommandResult.Done(id.v)
    }

    private fun instrumentRef(rt: InstrumentRuntime): InstrumentRef {
        val i = rt.instrument.identity.value
        return InstrumentRef(rt.instrument.id, rt.instrument.type, i.manufacturer, i.model, i.serial, i.firmware, rt.instrument.driver, rt.instrument.transportKind)
    }

    // ============================================================ planning

    private fun readingsOf(d: ProjectDoc): List<Reading> = d.active().sortedBy { it.sequence }.mapNotNull { m ->
        val a = d.liveAssociation(m.id) ?: return@mapNotNull null
        val tech = a.techniqueId ?: return@mapNotNull null
        // I-17: min/max/delta/hold readings are evidence only after the user declared the mode for that item.
        if (m.instrumentMode.isExtremumOrHold && !(m.modeDeclaredBy == ModeDeclaredBy.USER && a.method == AssociationMethod.USER_ASSIGNED)) return@mapNotNull null
        Reading.of(m, tech)
    }

    /** Re-estimates and replans (ConstraintModel.analyse + MeasurementPlanner.plan); optionally persists snapshot and ModelIR. */
    private suspend fun replan(d: ProjectDoc, persist: Boolean) {
        d.model = ConstraintModel(d.template, d.instance, d.assumptions.values.toList()).withPriors(d.instance.priors)
        val now = cfg.clock.now()
        val n = d.nextSnapshot
        val input = PlanInput(
            model = d.model, readings = readingsOf(d), createdAt = now, decisions = d.decisions.toList(), previousNext = d.lastNext,
            ledgerHeads = d.evidenceHeads(), options = opts.planner, snapshotId = if (persist) "ps-${pad(n)}" else "ps-live",
        )
        val res = MeasurementPlanner.plan(input)
        d.plan = res
        d.lastNext = res.next?.id
        if (persist) {
            d.nextSnapshot = n + 1
            d.store.putPlanSnapshot(res.snapshot)
            val ir = res.analysis.toModelIR("ir-${pad(n)}", d.evidenceHeads(), now)
            d.store.putModelIr(ir)
            d.lastIr = ir
        }
        dirty = true
        exportView = exportView.copy(readiness = readiness(d, res.analysis.toModelIR("ir-view", d.evidenceHeads(), now)))
    }

    private fun readiness(d: ProjectDoc, ir: ModelIR): ExportReadiness {
        // A tapped outline adds its own reasons (a missing reading, the tilt check, a feature that does not fit): ADR-0018 decision 7.
        val blockers = (outlineView(d)?.evaluation?.problems.orEmpty() + ExportBridge.blockers(ir, d.instance, d.accepted())).distinct()
        val placeholder = d.placeholderInPlay()
        return ExportReadiness(blockers.isEmpty(), blockers, placeholder, ExportBridge.statusStatement(ir.status, placeholder))
    }

    /** Keeps the active item while it still awaits a reading; otherwise takes the planner's next (rule 3: settle after a confirmation). */
    private fun refreshActive(d: ProjectDoc, afterConfirm: Boolean) {
        val cur = d.activeId
        val keep = cur != null && (cur in d.pendingItems() || d.plan.queue.any { it.id == cur })
        if (!keep) activate(d, d.plan.next?.id, if (afterConfirm) opts.settleMs else 0)
        dirty = true
    }

    private fun activate(d: ProjectDoc, id: PlanItemId?, settleMs: Long) {
        if (id == d.activeId) return
        d.previousActive = d.activeId
        d.activeId = id
        d.activeSince = id?.let { cfg.clock.now().plusMs(settleMs) }
        // `settling` is computed at publish time, so publish again when it ends: no instrument event may follow.
        settleJob?.cancel()
        settleJob = if (id != null && settleMs > 0) cfg.scope.launch { delay(settleMs + 1); mutex.withLock { publish() } } else null
        pipeline.itemChanged(runtimes.values)
        dirty = true
    }

    private fun item(d: ProjectDoc, id: PlanItemId): PlannedMeasurement? = d.plan.snapshot.items.firstOrNull { it.id == id }

    private fun snapshotStatuses(d: ProjectDoc): Map<PlanItemId, PlanStatus> = d.plan.snapshot.items.associate { it.id to it.status }

    /** "2 items changed: ..." for the cascade summary of a reassignment (GUIDED_METROLOGY 7.5). */
    private fun describeChanges(d: ProjectDoc, before: Map<PlanItemId, PlanStatus>): String? {
        val tm = d.template
        val ch = d.plan.snapshot.items.filter { before[it.id] != null && before[it.id] != it.status }
            .map { "${tm.technique(it.technique.id)?.label ?: it.technique.id}: ${before[it.id]} to ${it.status}" }
        return if (ch.isEmpty()) null else "${ch.size} item(s) changed: " + ch.joinToString("; ") + ". Status ${d.plan.analysis.status}."
    }

    /**
     * Plausibility needs a prediction that rests on measurements. Until every parameter the item touches is determined by
     * confirmed readings, the "expected" value is only the template's default guess (a 60 x 40 x 20 block, say), not the
     * user's part: judging against it would call the first honest reading of any other size implausible and show the guess
     * as "expected". Without an informed prediction the verdict is UNKNOWN (a tap is needed, never auto-plausible); the
     * range and jaws-closed checks still apply.
     */
    private val OVER_RANGE_TOLERANCE = 1.05

    /**
     * Without an informed prior the instrument range is only generic, but a gross over-range value (a slipped digit, a glitch) is still implausible.
     * ASSUMED: the factor 4 is a judgement, not a measured or sourced figure (it admits a 200 mm caliper or a long phone, and rejects a slipped
     * decimal such as 1554.8); revisit after Exp 20 and the owner decision on caliper range. The 150 mm range is itself a PLACEHOLDER.
     */
    private val NO_PRIOR_RANGE_FACTOR = 4.0

    private fun verdictFor(d: ProjectDoc, item: PlannedMeasurement, valueMm: Double, readSigma: Double): Pair<Verdict, Double?> {
        // A VISION or user-entered prior (not a template default) is a real, if rough, prediction of this part's size.
        val informed = item.targets.isNotEmpty() && item.targets.all { d.plan.analysis.isDetermined(it.name) || d.instance.priors[it.name]?.source.let { s -> s == ValueSource.VISION || s == ValueSource.USER_ASSUMPTION } }
        val expected = item.expected?.magnitude?.asDouble?.takeIf { informed }
        val z = Plausibility.z(valueMm, expected, d.plan.predictedSigmaMm[item.id], readSigma)
        // The 150 mm range is an assumption about the instrument (PlannerOptions), so a reading just above it is not rejected
        // outright when it agrees with an informed prediction (a typed phone length of 158 mm). The gate is relaxed only to
        // OVER_RANGE_TOLERANCE above the prediction, never removed: a loose prior must not accept a wildly over-range reading.
        // With no informed prior the 150 mm default is only a generic assumption (a 200 mm caliper, a long phone), so a modestly
        // over-range reading is UNKNOWN (the user confirms with a tap), but beyond NO_PRIOR_RANGE_FACTOR x range it is IMPLAUSIBLE.
        val range = if (expected != null) maxOf(opts.planner.inventory.rangeMm, expected * OVER_RANGE_TOLERANCE) else opts.planner.inventory.rangeMm * NO_PRIOR_RANGE_FACTOR
        return Plausibility.verdict(valueMm, z, range, opts.stable.zeroBandMm, opts) to expected
    }

    override fun plausibleLive(valueMm: Double): Boolean {
        val d = doc ?: return true
        val a = d.activeId?.let { item(d, it) } ?: return false
        val sigma = d.template.technique(a.technique.id)?.let { opts.planner.sigmaProfile.uncertaintyFor(it).standard } ?: a.expectedUncertainty.standard
        // UNKNOWN (nothing measured yet to judge against) passes this live gate: capturing still needs a confirmation tap.
        return verdictFor(d, a, valueMm, sigma).first != Verdict.IMPLAUSIBLE
    }

    // ============================================================ measurement construction

    private fun uncertaintyFor(d: ProjectDoc, item: PlannedMeasurement?): Uncertainty {
        val t = item?.let { d.template.technique(it.technique.id) }
        return t?.let { opts.planner.sigmaProfile.uncertaintyFor(it) }
            ?: Uncertainty.placeholder(opts.planner.sigmaProfile.outsideMm, "placeholder: reading not yet assigned to a technique")
    }

    /**
     * Budget of a reading and the calibration records behind it. A gauge-block check replaces the placeholder only for a reading the instrument
     * itself sent, first recorded after the check ([sequence]), that the check covers; everything else (typed values included) stays PLACEHOLDER (I-6).
     */
    private fun budgetFor(
        d: ProjectDoc, item: PlannedMeasurement?, source: ValueSource, instrument: InstrumentRef?, valueMm: Double, sequence: Long, mode: InstrumentMode, resolution: Quantity?,
    ): Pair<Uncertainty, List<CalibrationRef>> {
        val tech = item?.let { d.template.technique(it.technique.id) }
        val check = instrument?.takeIf { source == ValueSource.INSTRUMENT && tech != null }?.let { InstrumentChecks.at(d.checks, it, sequence) }
        if (check == null || !InstrumentChecks.covers(check, tech!!, valueMm, mode, resolution?.magnitude?.asDouble)) return uncertaintyFor(d, item) to emptyList()
        return check.derivedUncertainty to listOf(InstrumentChecks.ref(check))
    }

    private fun budgetFor(d: ProjectDoc, item: PlannedMeasurement?, md: MData) =
        budgetFor(d, item, md.source, md.instrument, md.value.asDouble, d.nextMeasurement.toLong(), md.instrumentMode, md.resolution)

    private fun instrumentMode(m: MeasureMode?): InstrumentMode = when (m) {
        MeasureMode.MIN -> InstrumentMode.MIN; MeasureMode.MAX -> InstrumentMode.MAX; MeasureMode.DELTA -> InstrumentMode.DELTA
        MeasureMode.UNDEFINED -> InstrumentMode.NORMAL; null -> InstrumentMode.UNKNOWN
    }

    private fun mdata(inc: IncomingReading): MData {
        val rt = inc.runtime
        val drv = rt.instrument.driver
        val quality = if (inc.method == CaptureMethod.HID_WEDGE) TimingQuality.COARSE else TimingQuality.FINE
        return MData(
            ValueSource.INSTRUMENT, instrumentRef(rt), inc.value, inc.display, inc.resolution, instrumentMode(inc.mode), inc.method, inc.receivedAt, quality,
            RawRef(inc.frames, drv.protocolId, drv.decoderVersion, inc.rawText), inc.note, rt.declaredJaw, rt.simulated, inc.assumptions,
        )
    }

    /** Builds the first revision of a capture for [item] (or unassigned). */
    private fun buildMeasurement(d: ProjectDoc, md: MData, item: PlannedMeasurement?, confirmation: Confirmation, by: ActorInfo?): Measurement {
        val now = cfg.clock.now()
        val accepted = confirmation.isAccepted
        val (uncertainty, refs) = budgetFor(d, item, md)
        val id = d.newMeasurementId()
        return Measurement(
            id = id, revision = 1, projectId = d.projectId, sequence = id.v.removePrefix("m-").toLong(), source = md.source, instrument = md.instrument,
            quantity = MeasuredQuantity.LENGTH, contactMode = item?.technique?.jawMode ?: ContactMode.UNSPECIFIED,
            modeDeclaredBy = when { item == null -> null; md.declaredJaw == item.technique.jawMode -> ModeDeclaredBy.USER; else -> ModeDeclaredBy.PLAN },
            instrumentMode = md.instrumentMode, value = Quantity(Magnitude.Exact(md.value), Dimension.LENGTH),
            display = md.display ?: DisplayFormat("mm", md.value.scale.coerceIn(0, 9)), resolution = md.resolution,
            uncertainty = uncertainty, calibrationRefs = refs,
            timing = Timing(md.receivedAt, null, md.quality, null, AlignmentMethod.NONE), captureMethod = md.method, confirmation = confirmation,
            confirmedAt = if (accepted) now else null, confirmedBy = if (accepted) by else null, raw = md.raw, notes = md.note, assumptions = md.assumptions,
        )
    }

    private fun associationFor(d: ProjectDoc, m: Measurement, item: PlannedMeasurement, method: AssociationMethod, by: ActorInfo): Association = Association(
        id = d.newAssociationId(), revision = 1, measurementId = m.id, planItemId = item.id, techniqueId = item.technique.id, featureId = item.featureId,
        targets = item.targets, method = method, decidedBy = by, decidedAt = cfg.clock.now(),
    )

    private fun ledgerActor(m: Measurement, fallback: ActorInfo): ActorInfo = if (m.instrument?.transport == TransportKind.SIMULATED) simActor else fallback

    /** Writes a new revision of [prev] (new id, `supersedes`), plus an association when [item] is given (I-10, I-13). */
    private suspend fun revise(
        d: ProjectDoc, prev: Measurement, actor: ActorInfo, reason: String, item: PlannedMeasurement?, method: AssociationMethod,
        change: (Measurement) -> Measurement,
    ): Measurement {
        val next = change(prev.copy(id = d.newMeasurementId(), revision = prev.revision + 1, supersedes = prev.id))
        d.putMeasurement(next, ledgerActor(prev, actor), reason)
        if (item != null) d.putAssociation(associationFor(d, next, item, method, actor))
        return next
    }

    private fun cancelTimer(c: CaptureId) { timers.remove(c)?.cancel() }

    // ============================================================ ingest: association, capture

    override suspend fun ingest(incoming: IncomingReading) {
        val d = doc ?: return
        val rt = incoming.runtime
        if (comparingPrint) {
            notice(NoticeLevel.INFO, "Reading ${incoming.value} mm not used: a print is being compared, so it is not a reading of the part (kept in the raw log)")
            publish()
            return
        }
        val active = d.activeId?.let { item(d, it) }
        val ai = active?.let { ActiveItem(it.id, d.activeSince ?: incoming.receivedAt, d.previousActive, it.technique.jawMode, it.instrument.kind) }
        val decision = AssociationRule.decide(
            RuleInput(
                incoming.receivedAt, incoming.value, incoming.method, rt.instrument.type, d.lastCapture, ai, d.pendingItems(), rt.declaredJaw,
                RuleWindows(opts.contestedMs, opts.duplicateMs),
            ),
        )
        when (decision) {
            Decision.Duplicate -> {
                d.duplicatesIgnored++
                notice(NoticeLevel.INFO, "Duplicate reading ${incoming.value} ignored (kept in the raw log)")
                return
            }
            is Decision.Tray -> capture(d, mdata(incoming), null, decision.why, emptyList(), AssociationMethod.PLANNED_ACTIVE, incoming.value)
            Decision.Retake -> {
                val old = d.pendingFor(active!!.id)
                if (old != null) rejectCapture(d, old, "retake: superseded by a newer reading")
                capture(d, mdata(incoming), active, Attention.NONE, emptyList(), AssociationMethod.PLANNED_ACTIVE, incoming.value)
            }
            is Decision.AskPending -> capture(d, mdata(incoming), null, Attention.OTHER_CAPTURE_PENDING, decision.otherItems.toList() + active!!.id, AssociationMethod.PLANNED_ACTIVE, incoming.value)
            is Decision.Contested -> capture(d, mdata(incoming), null, Attention.CONTESTED, listOf(decision.previous, decision.active), AssociationMethod.PLANNED_ACTIVE, incoming.value)
            is Decision.ModeMismatch -> capture(d, mdata(incoming), null, Attention.MODE_MISMATCH, listOf(decision.item), AssociationMethod.PLANNED_ACTIVE, incoming.value)
            is Decision.Bind -> capture(d, mdata(incoming), item(d, decision.item)!!, Attention.NONE, emptyList(), AssociationMethod.PLANNED_ACTIVE, incoming.value)
        }
        d.lastCapture = LastCapture(incoming.value, incoming.method, incoming.receivedAt)
        dirty = true
    }

    /**
     * Persists one new capture: measurement first, then its association (I-13). Raw frames are already on disk
     * (the pipeline checked). Streaming user-tap and typed readings confirm on entry; everything else waits.
     */
    private suspend fun capture(
        d: ProjectDoc, md: MData, item: PlannedMeasurement?, attention0: Attention, offered: List<PlanItemId>, method: AssociationMethod, value: Decimal,
    ): CaptureId {
        val sigma = budgetFor(d, item, md).first.standard
        val (verdict, expected) = item?.let { verdictFor(d, it, value.asDouble, sigma) } ?: (Verdict.UNKNOWN to null)
        val extremum = md.instrumentMode.isExtremumOrHold
        val attention = when {
            item == null -> attention0
            extremum -> Attention.INSTRUMENT_MODE
            verdict == Verdict.SUSPICIOUS -> Attention.SUSPICIOUS
            verdict == Verdict.IMPLAUSIBLE -> Attention.IMPLAUSIBLE
            else -> Attention.NONE
        }
        // A first reading of a dimension (UNKNOWN: nothing measured to compare with) is shown for a tap, typed or not: a
        // slipped digit would otherwise enter the estimate as a confirmed reading with nothing to catch it.
        val confirmNow = item != null && !extremum && verdict != Verdict.IMPLAUSIBLE && verdict != Verdict.UNKNOWN &&
            (md.method == CaptureMethod.STREAM_USER_TAP || md.method == CaptureMethod.MANUAL_ENTRY)
        val m = buildMeasurement(d, md, item, if (confirmNow) Confirmation.CONFIRMED_BY_USER else Confirmation.PROPOSED, userActor)
        d.putMeasurement(m, if (md.simulated) simActor else if (confirmNow) userActor else appActor)
        if (item != null) d.putAssociation(associationFor(d, m, item, method, if (confirmNow) userActor else appActor))
        val cid = CaptureId(m.id.v)
        val timed = !confirmNow && item != null && opts.confirmation == ConfirmationPolicy.TIMED && attention == Attention.NONE &&
            verdict == Verdict.PLAUSIBLE && (md.method == CaptureMethod.BUTTON_ON_INSTRUMENT || md.method == CaptureMethod.APP_TRIGGER) &&
            d.lastConfirmedJaw == item.technique.jawMode
        val at = if (timed) cfg.clock.now().bootNanos + opts.timedConfirmMs * 1_000_000 else null
        d.notes[cid] = CaptureNote(attention, verdict, expected, offered, md.note, at)
        undo += UndoStep("capture of ${value}") { undoCapture(d, cid) }
        replan(d, persist = confirmNow)
        refreshActive(d, afterConfirm = confirmNow)
        if (confirmNow) d.lastConfirmedJaw = item!!.technique.jawMode
        if (timed) scheduleTimed(cid, m.id.v)
        return cid
    }

    private fun scheduleTimed(cid: CaptureId, measurementId: String) {
        cancelTimer(cid)
        timers[cid] = cfg.scope.launch {
            delay(opts.timedConfirmMs)
            collectorStep("auto-confirm") {
                timers.remove(cid)
                val d = doc
                if (d != null && d.liveOf(cid)?.id?.v == measurementId) confirm(d, cid, auto = true)
            }
        }
    }

    private suspend fun rejectCapture(d: ProjectDoc, m: Measurement, reason: String) {
        cancelTimer(d.captureIdOf(m))
        revise(d, m, userActor, reason, null, AssociationMethod.USER_ASSIGNED) { it.copy(confirmation = Confirmation.REJECTED, confirmedAt = null, confirmedBy = null) }
        d.notes.remove(d.captureIdOf(m))
    }

    // ============================================================ capture commands

    private suspend fun confirm(d: ProjectDoc, cid: CaptureId, auto: Boolean): CommandResult {
        val m = d.liveOf(cid) ?: return CommandResult.Rejected("unknown capture ${cid.v}")
        if (m.confirmation != Confirmation.PROPOSED) return CommandResult.Rejected("capture is already ${m.confirmation}")
        val a = d.liveAssociation(m.id) ?: return CommandResult.Rejected("choose an item for this reading first")
        val item = a.planItemId?.let { item(d, it) } ?: return CommandResult.Rejected("choose an item for this reading first")
        if (auto && d.notes[cid]?.attention != Attention.NONE) return CommandResult.Rejected("needs an explicit confirmation")
        val before = snapshotStatuses(d)
        cancelTimer(cid)
        val prevNote = d.notes[cid]
        val actor = if (auto) appActor else userActor
        val extremum = m.instrumentMode.isExtremumOrHold
        val now = cfg.clock.now()
        val next = revise(d, m, actor, if (auto) "auto-confirmed after ${opts.timedConfirmMs} ms" else "confirmed", item,
            if (extremum) AssociationMethod.USER_ASSIGNED else a.method,
        ) {
            it.copy(
                confirmation = if (auto) Confirmation.AUTO_ACCEPTED else Confirmation.CONFIRMED_BY_USER, confirmedAt = now, confirmedBy = actor,
                modeDeclaredBy = if (extremum) ModeDeclaredBy.USER else it.modeDeclaredBy,
            )
        }
        d.notes[cid] = CaptureNote()
        d.lastConfirmedJaw = item.technique.jawMode
        undo += UndoStep("confirmation of ${m.value.magnitude.asDouble}") { restore(d, cid, m, a, prevNote) }
        replan(d, persist = true)
        refreshActive(d, afterConfirm = true)
        return CommandResult.Done(describeChanges(d, before) ?: "confirmed ${next.id.v}")
    }

    private suspend fun retake(d: ProjectDoc, cid: CaptureId): CommandResult {
        val m = d.liveOf(cid) ?: return CommandResult.Rejected("unknown capture ${cid.v}")
        if (m.confirmation == Confirmation.REJECTED) return CommandResult.Rejected("capture was already retaken")
        val a = d.liveAssociation(m.id)
        val wasAccepted = m.confirmation.isAccepted
        val before = snapshotStatuses(d)
        val prevNote = d.notes[cid]
        rejectCapture(d, m, "retake requested")
        undo += UndoStep("retake of ${m.value.magnitude.asDouble}") { restore(d, cid, m, a, prevNote) }
        replan(d, persist = wasAccepted)
        a?.planItemId?.let { id -> if (d.plan.queue.any { it.id == id }) activate(d, id, 0) }
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done(describeChanges(d, before) ?: "retake")
    }

    private suspend fun correct(d: ProjectDoc, cid: CaptureId, text: String): CommandResult {
        val m = d.liveOf(cid) ?: return CommandResult.Rejected("unknown capture ${cid.v}")
        if (m.confirmation == Confirmation.REJECTED) return CommandResult.Rejected("capture was retaken; there is nothing to correct")
        val now = cfg.clock.now()
        val parsed = ManualEntryDecoder.parse(text, now)
        val r = parsed as? DecodedEvent.Reading ?: return CommandResult.Rejected((parsed as? DecodedEvent.Diagnostic)?.message ?: "not a number: '$text'")
        val value = (r.value?.magnitude as? Magnitude.Exact)?.d ?: return CommandResult.Rejected("not an exact length: '$text'")
        if (r.value!!.dimension != Dimension.LENGTH) return CommandResult.Rejected("a length is needed")
        val a = d.liveAssociation(m.id)
        val item = a?.planItemId?.let { item(d, it) }
        val (verdict, _) = item?.let { verdictFor(d, it, value.asDouble, m.uncertainty.standard) } ?: (Verdict.UNKNOWN to null)
        val wasAccepted = m.confirmation.isAccepted
        // Unlike a fresh entry, a correction is typed on the confirmation sheet while looking at the reading it replaces, so it confirms (GuidedSessionTest.undoCorrectAndRetakeKeepHistory).
        val confirmNow = item != null && verdict != Verdict.IMPLAUSIBLE
        val before = snapshotStatuses(d)
        cancelTimer(cid)
        val prevNote = d.notes[cid]
        revise(d, m, userActor, "value corrected by typing", item, AssociationMethod.USER_ASSIGNED) {
            it.copy(
                source = ValueSource.MANUAL_ENTRY, instrument = null, value = Quantity(Magnitude.Exact(value), Dimension.LENGTH),
                display = r.display ?: DisplayFormat("mm", value.scale.coerceIn(0, 9)), resolution = r.resolution,
                instrumentMode = InstrumentMode.NORMAL, modeDeclaredBy = it.modeDeclaredBy.takeIf { _ -> item != null },
                timing = Timing(now, null, TimingQuality.UNKNOWN, null, AlignmentMethod.NONE), captureMethod = CaptureMethod.MANUAL_ENTRY,
                confirmation = if (confirmNow) Confirmation.CONFIRMED_BY_USER else Confirmation.PROPOSED,
                confirmedAt = if (confirmNow) now else null, confirmedBy = if (confirmNow) userActor else null,
                raw = RawRef(emptyList(), "manual.entry/1", "0.1.0", text.trim()),
                // A typed value did not come from the checked instrument, so it does not inherit its check.
                uncertainty = if (it.calibrationRefs.isEmpty()) it.uncertainty else uncertaintyFor(d, item), calibrationRefs = emptyList(),
                notes = "corrected by typing from ${m.value.magnitude.asDouble} (${m.captureMethod}, ${m.id.v})" + (m.notes?.let { n -> "; earlier: $n" } ?: ""),
                assumptions = r.assumptions + "corrected by typing",
            )
        }
        d.notes[cid] = CaptureNote(if (item == null) Attention.UNASSIGNED else if (verdict == Verdict.IMPLAUSIBLE) Attention.IMPLAUSIBLE else Attention.NONE, verdict)
        if (confirmNow) d.lastConfirmedJaw = item!!.technique.jawMode
        undo += UndoStep("correction to $text") { restore(d, cid, m, a, prevNote) }
        replan(d, persist = confirmNow || wasAccepted)
        refreshActive(d, afterConfirm = confirmNow)
        return CommandResult.Done(describeChanges(d, before) ?: "corrected")
    }

    private suspend fun assign(d: ProjectDoc, cid: CaptureId, itemId: PlanItemId): CommandResult {
        val m = d.liveOf(cid) ?: return CommandResult.Rejected("unknown capture ${cid.v}")
        if (m.confirmation == Confirmation.REJECTED) return CommandResult.Rejected("capture was retaken")
        val target = item(d, itemId) ?: return CommandResult.Rejected("unknown plan item")
        if (target.status == PlanStatus.WAIVED) return CommandResult.Rejected("that item is waived; unwaive it first")
        val a = d.liveAssociation(m.id)
        if (a?.planItemId == itemId) return CommandResult.Done("already assigned")
        val taken = d.accepted().firstOrNull { it.id != m.id && d.liveAssociation(it.id)?.planItemId == itemId }
        if (taken != null) return CommandResult.Rejected("that item already has a confirmed reading; retake it first")
        // The check that existed when the reading arrived, not a later one: assigning does not upgrade an earlier reading.
        val (budget, refs) = budgetFor(d, target, m.source, m.instrument, m.value.magnitude.asDouble, d.firstSequence(cid), m.instrumentMode, m.resolution)
        val sigma = budget.standard
        val (verdict, _) = verdictFor(d, target, m.value.magnitude.asDouble, sigma)
        val wasAccepted = m.confirmation.isAccepted
        if (wasAccepted && verdict == Verdict.IMPLAUSIBLE)
            return CommandResult.Rejected("the value ${m.value.magnitude.asDouble} mm is implausible for that item; it stays where it is")
        val before = snapshotStatuses(d)
        d.pendingFor(itemId)?.let { if (it.id != m.id) rejectCapture(d, it, "retake: replaced by a reassigned reading") }
        cancelTimer(cid)
        val prevNote = d.notes[cid]
        val extremum = m.instrumentMode.isExtremumOrHold
        revise(d, m, userActor, "assigned to ${target.technique.id}", target, AssociationMethod.USER_ASSIGNED) {
            it.copy(
                contactMode = target.technique.jawMode, uncertainty = budget, calibrationRefs = refs,
                modeDeclaredBy = if (extremum) ModeDeclaredBy.USER else ModeDeclaredBy.PLAN,
            )
        }
        val attention = when { verdict == Verdict.SUSPICIOUS -> Attention.SUSPICIOUS; verdict == Verdict.IMPLAUSIBLE -> Attention.IMPLAUSIBLE; extremum -> Attention.INSTRUMENT_MODE; else -> Attention.NONE }
        d.notes[cid] = CaptureNote(attention, verdict, target.expected?.magnitude?.asDouble)
        undo += UndoStep("assignment of ${m.value.magnitude.asDouble}") { restore(d, cid, m, a, prevNote) }
        replan(d, persist = wasAccepted)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done(describeChanges(d, before) ?: "assigned")
    }

    private suspend fun manual(d: ProjectDoc, text: String, itemId: PlanItemId?): CommandResult {
        if (comparingPrint) return CommandResult.Rejected(COMPARING_PRINT)
        val now = cfg.clock.now()
        val parsed = ManualEntryDecoder.parse(text, now)
        val r = parsed as? DecodedEvent.Reading ?: return CommandResult.Rejected((parsed as? DecodedEvent.Diagnostic)?.message ?: "not a number: '$text'")
        val value = (r.value?.magnitude as? Magnitude.Exact)?.d ?: return CommandResult.Rejected("not an exact length: '$text'")
        if (r.value!!.dimension != Dimension.LENGTH) return CommandResult.Rejected("a length is needed")
        val target = (itemId ?: d.activeId)?.let { item(d, it) } ?: return CommandResult.Rejected("no item is waiting for a reading")
        if (target.status == PlanStatus.WAIVED) return CommandResult.Rejected("that item is waived")
        if (d.accepted().any { d.liveAssociation(it.id)?.planItemId == target.id }) return CommandResult.Rejected("that item already has a confirmed reading; retake it first")
        d.pendingFor(target.id)?.let { rejectCapture(d, it, "retake: replaced by a typed reading") }
        val md = MData(
            ValueSource.MANUAL_ENTRY, null, value, r.display, r.resolution, InstrumentMode.NORMAL, CaptureMethod.MANUAL_ENTRY, now, TimingQuality.UNKNOWN,
            RawRef(emptyList(), "manual.entry/1", "0.1.0", text.trim()), null, null, simulated = false, assumptions = r.assumptions,
        )
        capture(d, md, target, Attention.NONE, emptyList(), AssociationMethod.USER_ASSIGNED, value)
        d.lastCapture = LastCapture(value, CaptureMethod.MANUAL_ENTRY, now)
        return CommandResult.Done()
    }

    private suspend fun captureLive(d: ProjectDoc, id: InstrumentId): CommandResult {
        if (comparingPrint) return CommandResult.Rejected(COMPARING_PRINT)
        val rt = runtimes[id] ?: return CommandResult.Rejected("${id.v} is not connected")
        if (rt.link != LinkState.Ready) return CommandResult.Rejected("${rt.offer.label} is not ready; its last value is not a reading")
        val s = rt.currentLive?.takeIf { it.kind == io.github.bearyjd.metrologie.drivers.api.ReadingKind.LIVE && it.valid && it.value != null }
            ?: return CommandResult.Rejected("no live value from ${rt.offer.label}")
        if (s.dimension != io.github.bearyjd.metrologie.core.model.Dimension.LENGTH) return CommandResult.Rejected("the live value of ${rt.offer.label} is not a length; only lengths can be captured")
        if (!rt.recorder.ensurePersisted(s.frames)) return CommandResult.Rejected("the raw frame of that value was not recorded")
        ingest(IncomingReading(rt, s.value!!, CaptureMethod.STREAM_USER_TAP, s.at, s.frames, null, s.display, s.resolution, s.mode, s.assumptions + "user tap on a live value", null))
        return CommandResult.Done()
    }

    // ---- undo

    private suspend fun undoCapture(d: ProjectDoc, cid: CaptureId): CommandResult {
        val m = d.liveOf(cid) ?: return CommandResult.Rejected("capture no longer exists")
        if (m.confirmation == Confirmation.REJECTED) return CommandResult.Done()
        val wasAccepted = m.confirmation.isAccepted
        rejectCapture(d, m, "undo")
        replan(d, persist = wasAccepted)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("capture undone")
    }

    /** Writes [prev] back as the newest revision of the capture (history is never edited). */
    private suspend fun restore(d: ProjectDoc, cid: CaptureId, prev: Measurement, prevAssoc: Association?, prevNote: CaptureNote?): CommandResult {
        val cur = d.liveOf(cid) ?: return CommandResult.Rejected("capture no longer exists")
        cancelTimer(cid)
        val item = prevAssoc?.planItemId?.let { item(d, it) }
        val next = prev.copy(id = d.newMeasurementId(), revision = cur.revision + 1, supersedes = cur.id)
        d.putMeasurement(next, ledgerActor(prev, userActor), "undo")
        if (prevAssoc != null && item != null) d.putAssociation(prevAssoc.copy(id = d.newAssociationId(), revision = 1, supersedes = null, measurementId = next.id, decidedBy = userActor, decidedAt = cfg.clock.now()))
        d.notes[cid] = prevNote ?: CaptureNote()
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("restored")
    }

    private suspend fun undoLast(): CommandResult {
        val step = undo.removeLastOrNull() ?: return CommandResult.Rejected("nothing to undo")
        val r = step.run()
        return if (r is CommandResult.Done) CommandResult.Done("undid ${step.label}") else r
    }

    // ============================================================ plan commands

    private suspend fun selectItem(d: ProjectDoc, id: PlanItemId, pin: Boolean): CommandResult {
        val ok = d.plan.queue.any { it.id == id } || id in d.pendingItems()
        if (!ok) return CommandResult.Rejected("that item is not waiting for a reading (it is confirmed, waived or unknown)")
        if (pin) {
            d.putDecision(PlanDecision(id, PlanDecisionKind.PIN_NEXT, null, userActor, cfg.clock.now()))
            replan(d, persist = true)
        }
        activate(d, id, 0)
        return CommandResult.Done()
    }

    private suspend fun waive(d: ProjectDoc, id: PlanItemId, reason: String): CommandResult {
        if (reason.isBlank()) return CommandResult.Rejected("a waiver needs a reason (I-19)")
        val it = item(d, id) ?: return CommandResult.Rejected("unknown plan item")
        if (it.status == PlanStatus.WAIVED) return CommandResult.Done("already waived")
        val before = snapshotStatuses(d)
        d.putDecision(PlanDecision(id, PlanDecisionKind.WAIVE, reason.trim(), userActor, cfg.clock.now()))
        undo += UndoStep("waiver of ${it.technique.id}") { unwaive(d, id) }
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done(describeChanges(d, before) ?: "waived")
    }

    private suspend fun unwaive(d: ProjectDoc, id: PlanItemId): CommandResult {
        val it = item(d, id) ?: return CommandResult.Rejected("unknown plan item")
        if (it.status != PlanStatus.WAIVED) return CommandResult.Rejected("that item is not waived")
        d.putDecision(PlanDecision(id, PlanDecisionKind.UNWAIVE, null, userActor, cfg.clock.now()))
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("unwaived")
    }

    private suspend fun toggleAssumption(d: ProjectDoc, id: String, on: Boolean): CommandResult {
        val a = d.assumptions[id] ?: return CommandResult.Rejected("unknown assumption '$id'")
        if (a.active == on && a.decision == Confirmation.CONFIRMED_BY_USER) return CommandResult.Done("no change")
        val before = snapshotStatuses(d)
        val next = a.copy(revision = a.revision + 1, active = on, decision = Confirmation.CONFIRMED_BY_USER, decidedBy = userActor)
        d.putAssumption(next, userActor, if (on) "assumption accepted" else "assumption relaxed")
        undo += UndoStep("assumption '$id' ${if (on) "on" else "off"}") {
            d.putAssumption(d.assumptions.getValue(id).let { cur -> a.copy(revision = cur.revision + 1) }, userActor, "undo")
            replan(d, persist = true); refreshActive(d, afterConfirm = false); CommandResult.Done("restored")
        }
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done(describeChanges(d, before) ?: "assumption updated")
    }

    private suspend fun saveSketch(d: ProjectDoc, sketch: io.github.bearyjd.metrologie.export.CaseSketch): CommandResult {
        // The sketch is often drawn before the phone is measured, so only dimension-free sanity is checked here
        // (finite numbers, size, count). Whether it fits the measured block is checked again at export, which refuses.
        val problems = sketch.problems(SketchCheck.SANE_PHONE_MM, SketchCheck.SANE_PHONE_MM, dimensionFree = true)
        if (problems.isNotEmpty()) return CommandResult.Rejected(problems)
        if (SketchFeatures.current(d.features) == sketch) return CommandResult.Done("no change")
        requireSketchReader(d, sketch)
        for (f in SketchFeatures.revisions(sketch, d.features, FrameRef.Part(d.instance.id))) d.putFeature(f, userActor, "photo sketch saved")
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("sketch saved")
    }

    private suspend fun requireSketchReader(d: ProjectDoc, sketch: io.github.bearyjd.metrologie.export.CaseSketch) {
        // Before the first bump-out is written: an older app must refuse to open (and so to export) a project that holds one (ADR-0017, PROJECT_FORMAT 5.2).
        if (sketch.bumpouts.isNotEmpty()) d.store.requireReader(SketchFeatures.BUMPOUT_MIN_READER)
        // The same for a cut-out tapped point by point (ADR-0019): an older app would make the case without that opening.
        if (sketch.cutouts.any { it.isPolygon }) d.store.requireReader(SketchFeatures.POLYGON_MIN_READER)
    }

    private suspend fun editSketch(d: ProjectDoc, base: io.github.bearyjd.metrologie.export.CaseSketch, sketch: io.github.bearyjd.metrologie.export.CaseSketch): CommandResult {
        val saved = SketchFeatures.current(d.features) ?: return CommandResult.Rejected("this project has no saved sketch")
        if (TapOutlineFeatures.current(d.features) != null) return CommandResult.Rejected("the case of this project is made from its tapped outline, not from a sketch")
        if (saved != base) return CommandResult.Rejected("the saved sketch has changed since it was opened; open it again")
        if (saved == sketch) return CommandResult.Done("no change")
        val problems = SketchCheck.problems(sketch, sketchSize(d))
        if (problems.isNotEmpty()) return CommandResult.Rejected(problems)
        requireSketchReader(d, sketch)
        val before = d.features.toList()
        val written = SketchFeatures.edit(sketch, before, FrameRef.Part(d.instance.id))
        putSketch(d, written, "photo sketch edited")
        undo += UndoStep("change of the sketch") {
            if (SketchFeatures.current(d.features) != sketch) return@UndoStep CommandResult.Rejected("the sketch has changed since")
            putSketch(d, SketchFeatures.restore(written, before, d.features), "undo")
            refreshActive(d, afterConfirm = false)
            CommandResult.Done("restored")
        }
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("sketch changed")
    }

    /** All of them or none: a caller that goes away half way (a rotation) must not leave a sketch that is neither the old nor the new one. */
    private suspend fun putSketch(d: ProjectDoc, features: List<Feature>, reason: String) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { for (f in features) d.putFeature(f, userActor, reason) }

    /** See [SketchSize]. A size that is neither determined by readings nor entered or read from a photo is a template default and says nothing about this phone. */
    private fun sketchSize(d: ProjectDoc): SketchSize? {
        if (d.template.id != "block") return null
        val a = d.plan.analysis
        fun mm(name: String): Double? = (if (a.isDetermined(name)) a.valueOf(name) else d.instance.priors[name]?.takeIf { it.source == ValueSource.VISION || it.source == ValueSource.USER_ASSUMPTION }?.mean)
            ?.takeIf { it.isFinite() && it > 0 }
        return SketchSize(mm("L") ?: return null, mm("W") ?: return null, a.isDetermined("L") && a.isDetermined("W"))
    }

    // ============================================================ tapped outline (ADR-0018 step F4)

    /** The accepted reading on the plan item that measures template parameter [param] alone, else the one waiting to be confirmed. */
    private fun outlineItem(d: ProjectDoc, param: String): PlannedMeasurement? = d.plan.snapshot.items.firstOrNull { it.targets.map { t -> t.name } == listOf(param) }

    private fun outlineReading(d: ProjectDoc, param: String): OutlineReading? {
        val item = outlineItem(d, param) ?: return null
        val m = d.accepted().lastOrNull { d.liveAssociation(it.id)?.planItemId == item.id } ?: d.pendingFor(item.id) ?: return null
        return OutlineReading(m.id.v, m.value.magnitude.asDouble, m.confirmation, m.source)
    }

    private var outlineMemo: Pair<Pair<TappedOutline, OutlineReadings>, OutlineEvaluation>? = null

    /**
     * The tapped outline of [d] judged against its readings, or null when the project has none. The first reading is the block
     * template's length, the second its width and the third its height (for an outline that is not a box they hold the two outline
     * edges and the height; see ADR-0018 "Consequences of F4").
     */
    private fun outlineView(d: ProjectDoc): OutlineView? {
        val o = TapOutlineFeatures.current(d.features) ?: return null
        val r = OutlineReadings(outlineReading(d, "L"), outlineReading(d, "W"), outlineReading(d, "T"))
        val key = o to r
        val eval = outlineMemo?.takeIf { it.first == key }?.second ?: PhotoOutline.evaluate(o, r).also { outlineMemo = key to it }
        return OutlineView(o, eval, outlineItem(d, "L")?.id, outlineItem(d, "W")?.id, outlineItem(d, "T")?.id)
    }

    /** The readings (accepted or waiting to be confirmed) bound to the plan item of the first or the second side. */
    private fun sideReadings(d: ProjectDoc, kind: NeedKind): List<Measurement> {
        val item = outlineItem(d, if (kind == NeedKind.FIRST_SIDE) "L" else "W") ?: return emptyList()
        return d.active().filter { d.liveAssociation(it.id)?.planItemId == item.id }
    }

    private suspend fun saveTappedOutline(d: ProjectDoc, given: TappedOutline, retakeMoved: Boolean): CommandResult {
        // The edges the side readings are taken on are stored as numbers, never as "the suggested edge": see PhotoOutline.withEdgesNamed.
        val o = PhotoOutline.withEdgesNamed(given)
        if (d.template.id != "block") return CommandResult.Rejected("a tapped outline can only be saved into a project made by Photograph something")
        val numbers = o.taps.flatMap { listOf(it.x, it.y) } + o.marks.flatMap { listOf(it.a.x, it.a.y, it.b.x, it.b.y) } + o.marks.mapNotNull { it.protrusionMm }
        if (numbers.any { !it.isFinite() }) return CommandResult.Rejected("a point of the outline has a value that is not a number")
        if (o.marks.size > TappedOutline.MAX_MARKS) return CommandResult.Rejected("there are more than ${TappedOutline.MAX_MARKS} marked features; remove some")
        (PhotoOutline.shape(o) as? OutlineShape.Invalid)?.let { return CommandResult.Rejected(it.message) }
        val saved = TapOutlineFeatures.current(d.features)
        if (saved == o) return CommandResult.Done("no change")
        // A side reading belongs to the edge it was taken on. Which edge that is, is worked out from the outline, so a change that puts
        // side A or side B on another edge may not leave a reading behind on it: the reading is taken again, or the save is refused.
        val moved = if (saved == null) setOf(NeedKind.FIRST_SIDE, NeedKind.SECOND_SIDE) else PhotoOutline.movedSides(saved, o)
        val stale = moved.associateWith { sideReadings(d, it) }.filterValues { it.isNotEmpty() }
        if (stale.isNotEmpty() && !retakeMoved) return CommandResult.Rejected(stale.keys.sortedBy { it.ordinal }.map { PhotoOutline.movedReason(it) })
        // Before the first record is written: an older app must refuse to open (and so to export) a project that holds a tapped outline.
        // It would otherwise make a plain box from the three readings, without the outline and without its checks (PROJECT_FORMAT 5.2).
        d.store.requireReader(TapOutlineFeatures.MIN_READER)
        // Nothing is deleted: the reading stays in the ledger as a rejected revision with this reason, after the outline it was taken on.
        for (m in stale.values.flatten()) rejectCapture(d, m, "the tapped outline changed under this reading; it was taken on the outline as it was before")
        // An undo step from before the change could put a reading back on an edge it was not taken on.
        if (moved.isNotEmpty()) undo.clear()
        for (f in TapOutlineFeatures.revisions(o, d.features, FrameRef.Part(d.instance.id))) d.putFeature(f, userActor, "tapped outline saved")
        replan(d, persist = stale.values.flatten().any { it.confirmation.isAccepted }) // the export readiness now includes the outline's own reasons
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done(if (stale.isEmpty()) "outline saved" else "outline saved; ${stale.values.sumOf { it.size }} reading(s) to take again")
    }

    // ============================================================ export, share, import

    /**
     * The model to export, always computed here from the ledgers: a snapshot on disk can come from an imported package and say
     * anything. The stored one only lends its id and time, and only to a computation that agrees with it in everything else.
     */
    private suspend fun currentIr(d: ProjectDoc): ModelIR {
        val stored = d.lastIr
        if (stored != null && stored.ledgerHeads == d.evidenceHeads() && snapshotId.matches(stored.id)) {
            val computed = d.plan.analysis.toModelIR(stored.id, d.evidenceHeads(), stored.generatedAt)
            if (computed == stored) return computed
        }
        replan(d, persist = true)
        return d.lastIr!!
    }

    /**
     * What each reading was taken for. The feature column names the dimension (the label of the template parameter the plan item
     * targets: length, width, height), because a block has one feature for all three. Every revision is a row. A rejection writes no
     * association of its own, so its row says what the rejected revision was taken for. No other revision inherits: a reading that is put
     * back unassigned by an undo has no association because it has no target, and the assignment that was undone is not its target.
     */
    private fun ProjectDoc.readingTargets(): Map<MeasurementId, io.github.bearyjd.metrologie.export.ReadingTarget> {
        val counting = active().map { it.id }.toSet()
        return measurements.mapNotNull { m ->
            val a = liveAssociation(m.id)
                ?: m.takeIf { it.confirmation == Confirmation.REJECTED }?.supersedes?.let { liveAssociation(it) }
                ?: return@mapNotNull null
            val poly = TapOutlineFeatures.current(features)?.let { PhotoOutline.shape(it) as? OutlineShape.Polygon }
            // An outline that is not a box keeps its readings on the block template: say what each one really is, not "length" and "width".
            fun label(param: String): String? = when {
                poly == null -> template.params.firstOrNull { it.name == param }?.label
                // The outline may have been changed since a reading that no longer counts, so no edge of the present one is named for it.
                m.id !in counting && (param == "L" || param == "W") -> "a side of the outline as it was then (which one is not known now)"
                param == "L" -> "outline edge ${poly.firstEdge + 1} (sets the scale of the tapped outline)"
                param == "W" -> "outline edge ${(poly.secondEdge ?: -1) + 1} (second reading: the tapped outline is adjusted to it, or it only checks the scale)"
                else -> "height of the object"
            }
            val dims = a.targets.mapNotNull { r -> label(r.name) }.distinct()
            val name = if (dims.isNotEmpty()) dims.joinToString(" / ") else a.featureId?.let { fid -> features.lastOrNull { it.id == fid } }?.templateRole
            m.id to io.github.bearyjd.metrologie.export.ReadingTarget(a.featureId?.v, name, a.planItemId?.v)
        }.toMap()
    }

    private suspend fun export(d: ProjectDoc, req: ExportRequest): CommandResult {
        runtimes.values.forEach { it.recorder.flush() }
        // A project with a tapped outline (ADR-0018): a missing or unconfirmed reading, a failed tilt check or a feature that does not fit
        // refuses the whole export with plain reasons. Nothing falls back to a plain shape (decision 7).
        val tapped = outlineView(d)
        if (tapped != null && !tapped.evaluation.ready) {
            val reasons = tapped.evaluation.problems.ifEmpty { listOf("the tapped outline cannot be made into a case yet") }
            exportView = exportView.copy(refusal = reasons)
            return CommandResult.Rejected(reasons)
        }
        val casePlan = tapped?.evaluation?.plan
        val policy = if (req.refusePlaceholder) PlaceholderPolicy.REFUSE else PlaceholderPolicy.LABEL
        // A case from a tapped outline always rests on PLACEHOLDER uncertainty (ADR-0018 decision 3), box or not and whatever budgets
        // the readings carry, so "refuse placeholder" refuses it here, before anything is written.
        if (tapped != null && policy == PlaceholderPolicy.REFUSE) {
            val reasons = listOf("the outline was tapped on a photo and rests on PLACEHOLDER uncertainty, so no case is built from it (policy REFUSE)")
            exportView = exportView.copy(refusal = reasons)
            return CommandResult.Rejected(reasons)
        }
        fun refused(e: Throwable): CommandResult.Rejected {
            val reasons = (e as? io.github.bearyjd.metrologie.export.ExportRefused)?.reasons ?: listOf(e.message ?: "export refused")
            exportView = exportView.copy(refusal = reasons)
            return CommandResult.Rejected(reasons)
        }
        var ir = currentIr(d)
        var evidence = d.accepted()
        var model = ExportBridge.model(ir, d.instance, evidence, policy, d.store.manifestSnapshot.synthetic, d.plan.weakerCheck != null).getOrElse { return refused(it) }
        // What was derived from the taps for this export goes into the ledger before the files are made (ESTIMATED, PLACEHOLDER
        // uncertainty), so the export's ledger heads cover it. It is written only once the model has passed every check above, so a
        // refused export leaves no derived record. An export that fails or is cancelled after this point withdraws it (below).
        val derived = tapped?.evaluation?.derived?.let { der -> TapOutlineFeatures.derivedRevision(der, casePlan is OutlineCasePlan.BoxCase, d.features, FrameRef.Part(d.instance.id)) }
        if (derived != null) {
            d.putFeature(derived, appActor, "derived from the taps and the readings for an export")
            try { ir = currentIr(d) } catch (e: Throwable) { withdrawDerived(d, derived); throw e }
            evidence = d.accepted()
            model = ExportBridge.model(ir, d.instance, evidence, policy, d.store.manifestSnapshot.synthetic, d.plan.weakerCheck != null).getOrElse { e -> withdrawDerived(d, derived); return refused(e) }
        }
        val frames = if (req.readings) d.store.fold().state.rawFrames else emptyList()
        val targets = if (req.readings) d.readingTargets() else emptyMap()
        val ctx = ExportContext("FULL", d.store.manifestSha256(), cfg.tool.appVersion ?: "dev", MeasurementPlanner.VERSION, emptyList(), ir.generatedAt.wall.toString())
        exportView = exportView.copy(running = true, progress = 0f, stage = ExportStage.MAKING)
        publish()
        val job = coroutineContext[Job]
        var lastPublished = 0f
        val bundle = try {
            val caseSketch = when (casePlan) {
                is OutlineCasePlan.BoxCase -> casePlan.sketch
                is OutlineCasePlan.PolygonCase -> casePlan.features
                null -> SketchFeatures.current(d.features)
            }
            val caseOutline = (casePlan as? OutlineCasePlan.PolygonCase)?.outline
            ExportSuite.generate(model, ctx, evidence, frames, ExportFormats(req.scripts, req.drawings, req.meshes, false, req.readings, policy = policy, caseSketch = caseSketch), targets, caseOutline, outlineOnly = caseOutline != null, caseNotes = tapped?.evaluation?.exportNotes ?: listOfNotNull(SketchFeatures.EDITED_NOTE.takeIf { d.template.id == "block" && SketchFeatures.edited(d.features) }), allReadings = d.measurements.toList()) { p ->
                cfg.onExportProgress?.invoke(p)
                job?.ensureActive()   // cooperative cancel
                val stage = when {
                    p >= 1f -> ExportStage.SAVING // the mesh is complete; the files are still to be written
                    p > io.github.bearyjd.metrologie.export.CaseMesh.SIMPLIFY_START -> ExportStage.SIMPLIFYING
                    else -> ExportStage.MAKING
                }
                if (p - lastPublished >= 0.02f || stage != exportView.stage) {
                    lastPublished = p
                    exportView = exportView.copy(progress = p, stage = stage)
                    flow.value = flow.value.copy(export = exportView)
                }
            }
        } catch (e: io.github.bearyjd.metrologie.export.ExportRefused) {
            withdrawDerived(d, derived)
            exportView = exportView.copy(refusal = e.reasons, running = false, progress = 0f, stage = ExportStage.MAKING)
            return CommandResult.Rejected(e.reasons)
        } catch (e: Throwable) {
            // cancelled or failed: nothing was stored; the busy state ends and the caller gets the exception
            withdrawDerived(d, derived)
            exportView = exportView.copy(running = false, progress = 0f, stage = ExportStage.MAKING); publish()
            throw e
        }
        // Storing is part of the busy state (a tens-of-MB mesh is hashed and written) and is not cancelled half way.
        if (job?.isActive == false) withdrawDerived(d, derived)
        job?.ensureActive()
        exportStoring = true
        exportView = exportView.copy(progress = 1f, stage = ExportStage.SAVING); publish()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            try { storeBundle(d, model, ir, bundle, tapped != null).also { exportStored = it } }
            finally { exportStoring = false; exportView = exportView.copy(running = false, progress = 0f, stage = ExportStage.MAKING); publish() }
        }
    }

    /**
     * The export a derived record was written for was not made (refused, failed or cancelled): the record gets a REJECTED revision
     * saying so. The ledger only grows, so the record cannot be taken out; without this it would read as the snapshot of an export
     * that does not exist. The next export writes a fresh PROPOSED revision. Runs to the end even when the command was cancelled.
     */
    private suspend fun withdrawDerived(d: ProjectDoc, derived: Feature?) {
        derived ?: return
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            d.putFeature(derived.copy(revision = derived.revision + 1, decision = FeatureDecision.REJECTED), appActor, "the export this was derived for was not made; no file was written from it")
        }
    }

    /** Whether the stored folder of [bundle] can hold it as it is: see [foldersDiffer]. A file left there unlisted must be byte for byte one of the bundle's. */
    private fun fits(d: ProjectDoc, bundle: io.github.bearyjd.metrologie.export.ExportBundle): Boolean {
        val dir = "exports/${bundle.exportId}"
        val stored = d.store.blobs().associate { it.path to it.sha256 }
        val wanted = bundle.files.associate { "$dir/${it.path}" to it.sha256 }
        if (d.store.unlistedPaths(dir).any { wanted[it] != Sha256.hex(d.store.readBlob(it)) }) return false
        return !foldersDiffer(
            stored, dir, bundle.files.associate { it.path to it.sha256 },
            storedHeader = { try { d.store.readBlob("$dir/export.json").decodeToString() } catch (_: Exception) { "" } },
            newHeader = { bundle.file("export.json").bytes.decodeToString() },
        )
    }

    private suspend fun storeBundle(d: ProjectDoc, model: io.github.bearyjd.metrologie.export.ExportModel, ir: ModelIR, generated: io.github.bearyjd.metrologie.export.ExportBundle, tappedOutline: Boolean = false): CommandResult {
        // A case from a tapped outline always rests on PLACEHOLDER uncertainty (ADR-0018 decision 3), whatever the readings carry.
        // The same holds for a photo sketch: its cut-outs and bump-outs are estimates without a measured budget (ADR-0015, 0017).
        val placeholder = model.hasPlaceholder || tappedOutline || SketchFeatures.current(d.features) != null
        val sketched = !tappedOutline && SketchFeatures.current(d.features) != null
        val tappedNote = if (sketched && !model.hasPlaceholder) "The corner radius and cut-outs were sketched on a photo: unmeasured estimates with PLACEHOLDER uncertainty. Only the caliper readings are measurements." else if (tappedOutline) "The outline, the corner radius and the marked features were tapped on a photo: unmeasured estimates with PLACEHOLDER uncertainty. Only the caliper readings are measurements. Nothing has been printed; no fit or accuracy claim." else null
        // Stored files are never rewritten, and never trusted either: a folder that holds other bytes than this export (planted by an
        // imported package, or written by another version of the app) is left as it is and the export goes to the next free folder.
        var bundle = generated
        var copy = 1
        while (!fits(d, bundle)) bundle = generated.withId("${generated.exportId}-${++copy}")
        val dir = "exports/${bundle.exportId}"
        val listed = d.store.blobs().associateBy { it.path }
        for (f in bundle.files) {
            val path = "$dir/${f.path}"
            if (path !in listed) d.store.putBlob(path, f.bytes, "export", f.mediaType)
        }
        d.store.appendEvent("exportBundle", kotlinx.serialization.json.JsonObject(mapOf(
            "exportId" to kotlinx.serialization.json.JsonPrimitive(bundle.exportId),
            "status" to kotlinx.serialization.json.JsonPrimitive(ir.status.name),
            "placeholder" to kotlinx.serialization.json.JsonPrimitive(placeholder),
        )))
        exportView = exportView.copy(
            refusal = emptyList(),
            last = ExportSummary(
                // What is in the folder: a file stored by an earlier export of the same id was kept, so its size and hash are the stored
                // ones (export.json differs on every run: it holds the manifest hash and the time).
                bundle.exportId, dir, bundle.files.map { f -> listed["$dir/${f.path}"]?.let { ExportFileView(f.path, f.level.name, it.size.toInt(), it.sha256) } ?: ExportFileView(f.path, f.level.name, f.bytes.size, f.sha256) },
                placeholder, (listOfNotNull(model.statusLine(photoShape = sketched || tappedOutline), if (model.synthetic) io.github.bearyjd.metrologie.export.ExportModel.SYNTHETIC_STATEMENT else null,
                    if (model.weakerCheck) io.github.bearyjd.metrologie.export.ExportModel.WEAKER_CHECK_STATEMENT else null, tappedNote) + bundle.warnings).filter { it.isNotBlank() }.joinToString("\n"),
            ),
        )
        return CommandResult.Done(bundle.exportId)
    }

    private suspend fun share(d: ProjectDoc, e: UserEvent.SharePackage): CommandResult {
        val codec = cfg.archiveCodec ?: return CommandResult.Rejected("no archive codec configured")
        runtimes.values.forEach { it.recorder.flush() }
        val r = ProjectPackager(cfg.fs, codec, storeConfig).export(d.store, e.destination, PackageOptions(profile = e.profile, salt = e.salt))
        exportView = exportView.copy(lastShare = ShareSummary(e.profile.name, e.destination.toString(), r.redaction?.removed.orEmpty()))
        return CommandResult.Done(e.destination.toString())
    }

    private suspend fun shareExportFile(d: ProjectDoc, e: UserEvent.ShareExportFile): CommandResult {
        runtimes.values.forEach { it.recorder.flush() }
        kotlinx.coroutines.withContext(cfg.workDispatcher) {
            io.github.bearyjd.metrologie.project.ExportFileShare.copy(cfg.fs, d.store, "exports/${e.exportId}/${e.path}", e.destination)
        }
        return CommandResult.Done(e.destination.toString())
    }

    private suspend fun importPackage(e: UserEvent.ImportPackage): CommandResult {
        val codec = cfg.archiveCodec ?: return CommandResult.Rejected("no archive codec configured")
        val outcome = ProjectPackager(cfg.fs, codec, storeConfig).import(e.archive, cfg.projectsRoot, cfg.ids::projectId, openProjectIds = setOfNotNull(doc?.projectId))
        val s = when (outcome) {
            is ImportOutcome.Imported -> ImportSummary("IMPORTED", outcome.projectId, outcome.warnings.map { it.message }, null)
            is ImportOutcome.Updated -> ImportSummary("UPDATED", outcome.projectId, emptyList(), null)
            is ImportOutcome.AlreadyCurrent -> ImportSummary("ALREADY_CURRENT", outcome.projectId, emptyList(), null)
            is ImportOutcome.Forked -> ImportSummary("FORKED", outcome.projectId, emptyList(), "diverged from ${outcome.forkedFrom.projectId}; imported as a new project")
            is ImportOutcome.Rejected -> ImportSummary("REJECTED", null, outcome.problems.map { it.message }, outcome.reason)
        }
        exportView = exportView.copy(lastImport = s)
        refreshProjects()
        publish()
        return if (outcome is ImportOutcome.Rejected) CommandResult.Rejected(listOfNotNull(outcome.reason) + s.warnings) else CommandResult.Done(s.projectId)
    }

    // ============================================================ capture views

    private fun captureViews(d: ProjectDoc, now: ClockStamp): List<CaptureView> = d.active().sortedBy { it.sequence }.map { m ->
        val cid = d.captureIdOf(m)
        val a = d.liveAssociation(m.id)
        val itemId = a?.planItemId
        val note = d.notes[cid] ?: CaptureNote()
        val bound = itemId != null
        val status = when {
            m.confirmation.isAccepted -> CaptureStatus.CONFIRMED
            bound -> CaptureStatus.AWAITING_CONFIRMATION
            else -> CaptureStatus.NEEDS_ASSIGNMENT
        }
        val showExpected = note.verdict == Verdict.SUSPICIOUS || note.verdict == Verdict.IMPLAUSIBLE
        CaptureView(
            id = cid, measurementId = m.id, revision = m.revision, status = status, attention = note.attention,
            verdict = when (note.verdict) { Verdict.PLAUSIBLE -> VerdictView.PLAUSIBLE; Verdict.SUSPICIOUS -> VerdictView.SUSPICIOUS; Verdict.IMPLAUSIBLE -> VerdictView.IMPLAUSIBLE; Verdict.UNKNOWN -> VerdictView.UNKNOWN },
            valueText = (m.value.magnitude as? Magnitude.Exact)?.d?.toString() ?: m.value.magnitude.asDouble.toString(), valueMm = m.value.magnitude.asDouble,
            method = m.captureMethod, instrumentId = m.instrument?.id, planItemId = itemId,
            itemLabel = itemId?.let { id -> item(d, id)?.let { d.template.technique(it.technique.id)?.label } },
            choices = if (status == CaptureStatus.CONFIRMED || (note.attention == Attention.NONE && bound)) emptyList() else choicesFor(d, m, note),
            expectedMm = if (showExpected) note.expectedMm else null, confirmation = m.confirmation, timing = m.timing.quality,
            placeholderUncertainty = m.uncertainty.isPlaceholder, sigmaMm = m.uncertainty.standard,
            autoConfirmInMs = note.autoConfirmAtNanos?.let { ((it - now.bootNanos) / 1_000_000).coerceAtLeast(0) }, note = m.notes, atNanos = m.timing.received.bootNanos,
            source = if (m.isSimulated) ValueSource.SIMULATED else m.source,
            check = m.calibrationRefs.firstNotNullOfOrNull { r -> d.checks.firstOrNull { InstrumentChecks.ref(it) == r } }
                ?.let { c -> InstrumentChecks.errorAt(c, m.value.magnitude.asDouble)?.let { CaptureCheckView(c.id.v, it) } },
            basis = m.uncertainty.basis, assumptions = m.assumptions,
        )
    }

    private fun choicesFor(d: ProjectDoc, m: Measurement, note: CaptureNote): List<ItemChoice> {
        val candidates = (note.offered.mapNotNull { item(d, it) } + d.plan.queue + listOfNotNull(d.activeId?.let { item(d, it) }) + d.pendingItems().mapNotNull { item(d, it) }).distinctBy { it.id }
        val v = m.value.magnitude.asDouble
        val ranked = candidates.map { it to Plausibility.z(v, it.expected?.magnitude?.asDouble, d.plan.predictedSigmaMm[it.id], it.expectedUncertainty.standard) }
        val offeredIds = note.offered.toSet()
        return ranked.sortedWith(compareBy({ if (it.first.id in offeredIds) 0 else 1 }, { it.second?.let { z -> kotlin.math.abs(z) } ?: Double.MAX_VALUE }))
            .map { (it, z) -> ItemChoice(it.id, d.template.technique(it.technique.id)?.label ?: it.technique.id, z) }
    }
}

/**
 * Whether the folder [dir] holds anything that is not part of the new bundle: a file with other bytes, a file the bundle does not
 * have, or an `export.json` that differs in more than the hash of the project manifest it was made from (that changes with every
 * export). [stored] is path to SHA-256 of all listed files, [bundle] the same for the new files, relative to [dir]. Files of the
 * bundle that are not stored yet are no difference: a store that stopped half way is completed.
 */
internal fun foldersDiffer(stored: Map<String, String>, dir: String, bundle: Map<String, String>, storedHeader: () -> String, newHeader: () -> String): Boolean {
    val inFolder = stored.filterKeys { it.equals(dir, ignoreCase = true) || it.startsWith("$dir/", ignoreCase = true) }
    val others = inFolder.filterKeys { it != "$dir/export.json" }
    if (others.any { (path, sha) -> !path.startsWith("$dir/") || bundle[path.removePrefix("$dir/")] != sha }) return true
    if ("$dir/export.json" !in inFolder) return false
    // A finished folder: its header lists its files, so nothing may be added to it.
    if (others.size != bundle.size - 1) return true
    fun comparable(s: String) = manifestHashInHeader.replaceFirst(s, "\"manifestSha256\": null")
    return comparable(storedHeader()) != comparable(newHeader())
}

private val manifestHashInHeader = Regex("\"manifestSha256\": \"[0-9a-f]{64}\"")
private val snapshotId = Regex("ir-[0-9]{4,9}")
private val snapshotFile = Regex("snapshots/(?:plan/ps|model/ir)-([0-9]{1,8})\\.json")

/**
 * Provenance wording for a rough-size prior, chosen by its source. A prior is ESTIMATED, never MEASURED (I-4); what the
 * wording may say about where it came from depends on the source only, so it never claims a confirmation or a published
 * origin the source does not record.
 */
internal fun priorBasis(source: ValueSource): String = when (source) {
    ValueSource.VISION -> "rough size from a photo of the part; ESTIMATED, not measured"
    ValueSource.USER_ASSUMPTION -> "size the user entered or accepted (for example a published or looked-up size), not measured; ESTIMATED, source USER_ASSUMPTION"
    else -> "rough size from source $source; ESTIMATED, not measured"
}
