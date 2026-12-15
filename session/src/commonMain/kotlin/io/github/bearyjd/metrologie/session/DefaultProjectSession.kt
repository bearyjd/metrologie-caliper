package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.Actor
import io.github.bearyjd.metrologie.core.model.ActorInfo
import io.github.bearyjd.metrologie.core.model.Assumption
import io.github.bearyjd.metrologie.core.model.Units
import io.github.bearyjd.metrologie.core.model.StandardSizeChoice
import io.github.bearyjd.metrologie.core.model.StandardHardware
import io.github.bearyjd.metrologie.core.model.ParamRef
import io.github.bearyjd.metrologie.core.model.AssumptionTestStatus
import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.Association
import io.github.bearyjd.metrologie.core.model.AssociationMethod
import io.github.bearyjd.metrologie.core.model.AlignmentMethod
import io.github.bearyjd.metrologie.core.model.AssumptionId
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
import io.github.bearyjd.metrologie.core.model.ModeDeclaredBy
import io.github.bearyjd.metrologie.core.model.ModelIR
import io.github.bearyjd.metrologie.core.model.PrintReading
import io.github.bearyjd.metrologie.core.model.PlanDecision
import io.github.bearyjd.metrologie.core.model.PlanDecisionKind
import io.github.bearyjd.metrologie.core.model.PlanItemId
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.PlannedMeasurement
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawRef
import io.github.bearyjd.metrologie.core.model.TemplateInstance
import io.github.bearyjd.metrologie.core.model.Timing
import io.github.bearyjd.metrologie.core.model.TimingQuality
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.core.model.Uncertainty
import io.github.bearyjd.metrologie.core.model.ValueClass
import io.github.bearyjd.metrologie.core.model.Estimate
import io.github.bearyjd.metrologie.core.model.ValueSource
import io.github.bearyjd.metrologie.core.model.isSimulated
import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.isAccepted
import io.github.bearyjd.metrologie.core.model.isExtremumOrHold
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import io.github.bearyjd.metrologie.drivers.decoders.ManualEntryDecoder
import io.github.bearyjd.metrologie.engine.constraints.Analysis
import io.github.bearyjd.metrologie.engine.constraints.ConstraintModel
import io.github.bearyjd.metrologie.engine.constraints.StandardSizeResult
import io.github.bearyjd.metrologie.engine.constraints.Reading
import io.github.bearyjd.metrologie.engine.constraints.TemplateDef
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.engine.constraints.applyStandardSizes
import io.github.bearyjd.metrologie.engine.constraints.diameterTarget
import io.github.bearyjd.metrologie.engine.planner.MeasurementPlanner
import io.github.bearyjd.metrologie.engine.planner.PlanInput
import io.github.bearyjd.metrologie.export.ExportContext
import io.github.bearyjd.metrologie.export.ExportSuite
import io.github.bearyjd.metrologie.export.PlaceholderPolicy
import io.github.bearyjd.metrologie.project.ImportOutcome
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectException
import io.github.bearyjd.metrologie.core.model.LedgerOp
import io.github.bearyjd.metrologie.project.ProjectPackager
import io.github.bearyjd.metrologie.project.ProjectPaths
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineStart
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
    val assumptions: List<String> = emptyList(),
)

/** Minimum spacing of state publishes caused by one repeating collector failure. */
private const val FAILURE_PUBLISH_MS = 1_000L
private const val FAILURE_QUIET_MS = 60_000L
private val snapshotId = Regex("ir-[0-9]{4,9}")
private val snapshotFile = Regex("(?:${ProjectPaths.SNAPSHOT_PLAN_DIR}/ps|${ProjectPaths.SNAPSHOT_MODEL_DIR}/ir)-([0-9]{1,9})\\.json")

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

    override val hasOpenProject: Boolean get() = doc != null

    fun start() {
        refreshOffers()
        refreshProjects()
        publish()
    }

    override suspend fun send(event: UserEvent): CommandResult {
        if (event is UserEvent.ConnectInstrument) {
            return try {
                connect(event.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutex.withLock { failed(e) }
            }
        }
        // Export, share and import leave the caller's thread only once they hold the lock, so commands keep the order in which
        // they were given. They are not cancelled with the screen that asked: half an export is worse than a whole one.
        return if (event is UserEvent.Export || event is UserEvent.SharePackage || event is UserEvent.ImportPackage)
            withContext(NonCancellable) { run(event, cfg.worker) }
        else run(event, EmptyCoroutineContext)
    }

    private suspend fun run(event: UserEvent, context: CoroutineContext): CommandResult =
        mutex.withLock {
            val r = try {
                withContext(context) { dispatch(event) }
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
            if (doc != null) closeProject()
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
        is UserEvent.SelectItem -> withDoc { selectItem(it, e.id, pin = false) }
        is UserEvent.PinItem -> withDoc { selectItem(it, e.id, pin = true) }
        is UserEvent.WaiveItem -> withDoc { waive(it, e.id, e.reason) }
        is UserEvent.UnwaiveItem -> withDoc { unwaive(it, e.id) }
        is UserEvent.ConfirmCapture -> withDoc { confirmFromEvent(it, e) }
        is UserEvent.CorrectCapture -> withDoc { correct(it, e.id, e.text) }
        is UserEvent.RetakeCapture -> withDoc { retake(it, e.id) }
        is UserEvent.AssignCapture -> withDoc { assign(it, e.id, e.item) }
        is UserEvent.EnterManualReading -> withDoc { manual(it, e.text, e.item) }
        is UserEvent.CaptureLive -> withDoc { captureLive(it, e.instrument) }
        is UserEvent.ToggleAssumption -> withDoc { toggleAssumption(it, e.id, e.on) }
        is UserEvent.AcceptStandardSize -> withDoc { acceptStandardSize(it, e) }
        is UserEvent.RemoveStandardSize -> withDoc { removeStandardSize(it, e.parameter) }
        UserEvent.Undo -> withDoc { undoLast() }
        is UserEvent.SetConfirmationPolicy -> { opts = opts.copy(confirmation = e.policy); CommandResult.Done() }
        is UserEvent.Export -> withDoc { export(it, e.request) }
        is UserEvent.RecordPrintReading -> withDoc { recordPrint(it, e) }
        is UserEvent.RetractPrintReading -> withDoc { retractPrint(it, e) }
        is UserEvent.Report -> withDoc { report(it, e.exportId) }
        is UserEvent.SharePackage -> withDoc { share(it, e) }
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

    override fun publish() {
        revision++
        val d = doc
        val now = cfg.clock.now()
        if (d != null && (dirty || guidance == null)) { guidance = GuidanceMapper.build(d, 0, false); dirty = false }
        val settling = d?.activeSince?.nanosSince(now)?.let { it > 0 } ?: false
        val g = if (d == null) null else guidance?.copy(revision = revision, settling = settling)
        flow.value = SessionViewState(
            revision = revision, projects = projects, project = d?.let { listItem(it) }, instruments = instrumentViews(), guidance = g,
            captures = if (d == null) emptyList() else captureViews(d, now), export = exportView, undo = undo.lastOrNull()?.label,
            settings = SettingsView(opts.confirmation), templates = cfg.templates.templates, notices = notices.toList(),
        )
    }

    private fun listItem(d: ProjectDoc) = ProjectListItem(
        d.projectId, d.store.manifestSnapshot.title, d.template.id, d.store.manifestSnapshot.createdAt.toString(),
        d.store.manifestSnapshot.synthetic, d.plan.analysis.status,
    )

    /** The unit of a live value follows its dimension: the value is canonical (mm, degrees), whatever the instrument's display shows. */
    private fun liveUnit(d: Dimension?): String = when (d) {
        Dimension.ANGLE -> Units().angle
        Dimension.RATIO -> ""
        else -> Units().length
    }

    private fun instrumentViews(): List<InstrumentView> {
        val known = offers.associateBy { it.id } + runtimes.mapValues { it.value.offer }
        return known.values.map { o ->
            val rt = runtimes[o.id]
            val link = rt?.link ?: LinkState.Idle
            InstrumentView(
                id = o.id, label = o.label, driverId = o.driverId, transport = o.transport, connected = rt != null,
                link = linkView(link), linkText = linkText(link), battery = rt?.battery, capabilities = rt?.instrument?.capabilities.orEmpty(),
                live = rt?.live?.takeIf { it.valid && it.value != null }?.let { LiveReading(it.value.toString(), liveUnit(it.dimension), it.at.bootNanos, it.kind.name) },
                declaredJaw = rt?.declaredJaw, simulated = o.synthetic || o.transport == TransportKind.SIMULATED || o.driverId == "sim",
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
        val discrete = discreteOf(tmpl, req).mapValues { DiscreteChoice(it.value.toString(), Confirmation.CONFIRMED_BY_USER, ValueSource.USER_ASSUMPTION) }
        val instance = TemplateInstance(
            id = "ti-0001", revision = 1, templateId = tmpl.id, templateHash = tmpl.hash, discrete = discrete,
            features = tmpl.features.map { FeatureId(it.id) }, assumptions = tmpl.assumptions.map { AssumptionId(it.id) },
            priors = req.priors.mapValues { (_, p) -> Estimate(p.mm, p.sigmaMm, p.source, if (p.source == ValueSource.VISION) "rough size from a photo of the part; ESTIMATED, not measured" else "published size the user confirmed; ESTIMATED, not measured") },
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
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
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
        s.assumptions.groupBy { it.id }.forEach { (aid, revs) -> d.assumptions[aid.v] = revs.maxBy { it.revision } }
        for (def in tmpl.assumptions) if (def.id !in d.assumptions) d.assumptions[def.id] = ConstraintModel.defaultAssumption(instance.id, def)
        d.nextMeasurement = (s.measurements.mapNotNull { it.id.v.removePrefix("m-").toIntOrNull() }.maxOrNull() ?: 0) + 1
        d.nextAssociation = (s.associations.mapNotNull { it.id.removePrefix("a-").toIntOrNull() }.maxOrNull() ?: 0) + 1
        // Model and plan snapshots share a number, and a model snapshot can be there without its plan: count the files, listed or
        // not (a crash can leave an unlisted one, and its number must not be reused with other bytes).
        val snapshotPaths = store.blobs().map { it.path } + store.unlistedPaths(ProjectPaths.SNAPSHOT_PLAN_DIR) + store.unlistedPaths(ProjectPaths.SNAPSHOT_MODEL_DIR)
        d.nextSnapshot = (snapshotPaths.mapNotNull { snapshotFile.matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1
        for (l in Ledgers.all) store.entries(l).lastOrNull()?.let { d.heads[l.name] = it.hash }
        d.lastIr = s.modelIRs.maxByOrNull { it.id }
        d.lastConfirmedJaw = d.accepted().maxByOrNull { it.sequence }?.contactMode?.takeIf { it != ContactMode.UNSPECIFIED }
        // A project saved before its readings' features were all recorded gets the missing ones.
        d.associations.mapNotNull { it.featureId }.distinct().forEach { d.declareFeature(it) }
        doc = d
        store.openNotes.forEach { notice(NoticeLevel.INFO, "Recovery: $it") }
        fold.quarantined.forEach { notice(NoticeLevel.WARN, "Unreadable record kept but not used: ${it.message}") }
        replan(d, persist = false)
        val pending = d.active().filter { it.confirmation == Confirmation.PROPOSED }
        for (m in pending) restoreNote(d, m)
        // The item with the newest unconfirmed capture is the active one again (the active item itself is not ledgered).
        pending.sortedBy { it.sequence }.lastOrNull { d.liveAssociation(it.id)?.planItemId != null }
            ?.let { activate(d, d.liveAssociation(it.id)!!.planItemId, 0) }
        refreshActive(d, afterConfirm = false)
        undo.clear()
        exportView = ExportView()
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
        for (rt in runtimes.values.toList()) stopRuntime(rt)
        runtimes.clear()
        d.store.close()
        doc = null
        guidance = null
        undo.clear()
        exportView = ExportView()
        refreshProjects()
        return CommandResult.Done("closed")
    }

    // ============================================================ instruments

    private suspend fun connect(id: InstrumentId): CommandResult {
        val rt: InstrumentRuntime = mutex.withLock {
            val d = doc ?: return CommandResult.Rejected("open a project before connecting an instrument (raw frames are recorded into it)")
            if (runtimes.containsKey(id)) return CommandResult.Done("already connected")
            if (offers.none { it.id == id }) refreshOffers()
            val offer = offers.firstOrNull { it.id == id } ?: return CommandResult.Rejected("unknown instrument ${id.v}")
            val recorder = SessionRecorder(id.v, { doc?.store }, { cfg.clock.now() }, opts.rawFlushMs)
            val inst = cfg.instrumentFactories.firstNotNullOfOrNull { it.create(id, recorder, cfg.scope) }
                ?: return CommandResult.Rejected("no driver available for ${offer.label}")
            val r = InstrumentRuntime(offer, inst, recorder)
            runtimes[id] = r
            if (r.simulated && !d.store.manifestSnapshot.synthetic) d.store.markSynthetic()   // I-14, before any frame is recorded
            d.putInstrument(instrumentRef(r))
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
            } else { publish(); CommandResult.Done() }
        }
    }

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
            val fitted = res.analysis.toModelIR("ir-${pad(n)}", d.evidenceHeads(), now)
            val ir = withSizes(d, res.analysis, fitted, d.assumptions.values).ir
            d.store.putModelIr(ir)
            d.lastIr = ir
        }
        d.sized = withSizes(d, res.analysis, res.analysis.toModelIR("ir-view", d.evidenceHeads(), now), d.assumptions.values)
        dirty = true
        exportView = exportView.copy(readiness = readiness(d, d.sized.ir))
    }

    private fun readiness(d: ProjectDoc, ir: ModelIR): ExportReadiness {
        val blockers = ExportBridge.blockers(ir, d.instance, d.accepted())
        val placeholder = d.accepted().any { it.uncertainty.isPlaceholder } || d.plan.snapshot.items.any { it.expectedUncertainty.isPlaceholder }
        val phoneCase = ExportBridge.hasPhoneCase(d.instance.templateId)
        val size = if (!phoneCase || blockers.isNotEmpty()) null else ExportBridge.model(ir, d.instance, d.accepted(), PlaceholderPolicy.LABEL).getOrNull()?.let { m ->
            val l = m.params.firstOrNull { it.name == "L" }; val w = m.params.firstOrNull { it.name == "W" }
            if (l != null && w != null && l.valueClass == ValueClass.MEASURED && w.valueClass == ValueClass.MEASURED && l.valueMm >= w.valueMm) CaseSize(l.valueMm, w.valueMm) else null
        }
        return ExportReadiness(blockers.isEmpty(), blockers, placeholder, ExportBridge.statusStatement(ir.status, placeholder), phoneCase, size)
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
    private fun verdictFor(d: ProjectDoc, item: PlannedMeasurement, valueMm: Double, readSigma: Double): Pair<Verdict, Double?> {
        // A VISION or user-entered prior (not a template default) is a real, if rough, prediction of this part's size.
        val informed = item.targets.isNotEmpty() && item.targets.all { d.plan.analysis.isDetermined(it.name) || d.instance.priors[it.name]?.source.let { s -> s == ValueSource.VISION || s == ValueSource.USER_ASSUMPTION } }
        val expected = item.expected?.magnitude?.asDouble?.takeIf { informed }
        val z = Plausibility.z(valueMm, expected, d.plan.predictedSigmaMm[item.id], readSigma)
        return Plausibility.verdict(valueMm, z, opts.planner.inventory.rangeMm, opts.stable.zeroBandMm, opts) to expected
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

    private fun instrumentMode(m: MeasureMode?): InstrumentMode = when (m) {
        MeasureMode.MIN -> InstrumentMode.MIN; MeasureMode.MAX -> InstrumentMode.MAX; MeasureMode.DELTA -> InstrumentMode.DELTA
        MeasureMode.UNDEFINED -> InstrumentMode.NORMAL; null -> InstrumentMode.UNKNOWN
    }

    private fun mdata(inc: IncomingReading): MData {
        val rt = inc.runtime
        val drv = rt.instrument.driver
        val quality = if (inc.method == CaptureMethod.HID_WEDGE) TimingQuality.COARSE else TimingQuality.FINE
        return MData(
            if (rt.simulated) ValueSource.SIMULATED else ValueSource.INSTRUMENT, instrumentRef(rt), inc.value, inc.display, inc.resolution, instrumentMode(inc.mode), inc.method, inc.receivedAt, quality,
            RawRef(inc.frames, drv.protocolId, drv.decoderVersion, inc.rawText), inc.note, rt.declaredJaw, rt.simulated, inc.assumptions,
        )
    }

    /** Builds the first revision of a capture for [item] (or unassigned). */
    private fun buildMeasurement(d: ProjectDoc, md: MData, item: PlannedMeasurement?, confirmation: Confirmation, by: ActorInfo?): Measurement {
        val now = cfg.clock.now()
        val accepted = confirmation.isAccepted
        val id = d.newMeasurementId()
        return Measurement(
            id = id, revision = 1, projectId = d.projectId, sequence = id.v.removePrefix("m-").toLong(), source = md.source, instrument = md.instrument,
            quantity = MeasuredQuantity.LENGTH, contactMode = item?.technique?.jawMode ?: ContactMode.UNSPECIFIED,
            modeDeclaredBy = when { item == null -> null; md.declaredJaw == item.technique.jawMode -> ModeDeclaredBy.USER; else -> ModeDeclaredBy.PLAN },
            instrumentMode = md.instrumentMode, value = Quantity(Magnitude.Exact(md.value), Dimension.LENGTH),
            display = md.display ?: DisplayFormat("mm", md.value.scale.coerceIn(0, 9)), resolution = md.resolution,
            uncertainty = uncertaintyFor(d, item),
            timing = Timing(md.receivedAt, null, md.quality, null, AlignmentMethod.NONE), captureMethod = md.method, confirmation = confirmation,
            confirmedAt = if (accepted) now else null, confirmedBy = if (accepted) by else null, raw = md.raw, notes = md.note, assumptions = md.assumptions,
        )
    }

    private fun associationFor(d: ProjectDoc, m: Measurement, item: PlannedMeasurement, method: AssociationMethod, by: ActorInfo): Association = Association(
        id = d.newAssociationId(), revision = 1, measurementId = m.id, planItemId = item.id, techniqueId = item.technique.id, featureId = item.featureId,
        targets = item.targets, method = method, decidedBy = by, decidedAt = cfg.clock.now(),
    )

    private fun ledgerActor(m: Measurement, fallback: ActorInfo): ActorInfo = 
        if (m.source == ValueSource.SIMULATED || m.instrument?.transport == TransportKind.SIMULATED) simActor else fallback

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
        val sigma = uncertaintyFor(d, item).standard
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
                if (d != null && d.liveOf(cid)?.id?.v == measurementId) confirm(d, cid, autoReason = "auto-confirmed after ${opts.timedConfirmMs} ms")
            }
        }
    }

    private suspend fun rejectCapture(d: ProjectDoc, m: Measurement, reason: String) {
        cancelTimer(d.captureIdOf(m))
        revise(d, m, userActor, reason, null, AssociationMethod.USER_ASSIGNED) { it.copy(confirmation = Confirmation.REJECTED, confirmedAt = null, confirmedBy = null) }
        d.notes.remove(d.captureIdOf(m))
    }

    // ============================================================ capture commands

    /** An automated confirmation is for replays only: a reading from hardware or the simulator needs the tap or the timer. */
    private suspend fun confirmFromEvent(d: ProjectDoc, e: UserEvent.ConfirmCapture): CommandResult {
        if (!e.automated) return confirm(d, e.id, autoReason = null)
        if (d.liveOf(e.id)?.instrument?.transport != TransportKind.REPLAY) return CommandResult.Rejected("only a replayed reading can be confirmed automatically")
        return confirm(d, e.id, autoReason = "confirmed automatically by a replay, no user tap")
    }

    /** [autoReason] is null when the user tapped; otherwise it is recorded as the reason of the automatic acceptance. */
    private suspend fun confirm(d: ProjectDoc, cid: CaptureId, autoReason: String?): CommandResult {
        val auto = autoReason != null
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
        val next = revise(d, m, actor, autoReason ?: "confirmed", item,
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
                assumptions = r.assumptions + "corrected by typing",
                notes = "corrected by typing from ${m.value.magnitude.asDouble} (${m.captureMethod}, ${m.id.v})" + (m.notes?.let { n -> "; earlier: $n" } ?: ""),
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
        val sigma = uncertaintyFor(d, target).standard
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
                contactMode = target.technique.jawMode, uncertainty = uncertaintyFor(d, target),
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
        val rt = runtimes[id] ?: return CommandResult.Rejected("${id.v} is not connected")
        val s = rt.live?.takeIf { it.kind == io.github.bearyjd.metrologie.drivers.api.ReadingKind.LIVE && it.valid && it.value != null }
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

    private suspend fun acceptStandardSize(d: ProjectDoc, e: UserEvent.AcceptStandardSize): CommandResult {
        val m = d.liveOf(e.id) ?: return CommandResult.Rejected("unknown capture ${e.id.v}")
        if (!m.confirmation.isAccepted) return CommandResult.Rejected("confirm the reading first")
        if (e.automated && m.instrument?.transport != TransportKind.REPLAY) return CommandResult.Rejected("only a replayed reading can take a size automatically")
        val reading = d.plan.analysis.readings.firstOrNull { it.id == m.id } ?: return CommandResult.Rejected("the model does not use this reading")
        val target = d.model.diameterTarget(reading.techniqueId) ?: return CommandResult.Rejected("only a diameter reading can take a standard size")
        val jaw = d.template.technique(reading.techniqueId)!!.jaw
        val proposal = StandardHardware.propose(reading.valueMm, reading.sigmaMm, jaw).firstOrNull { it.id == e.sizeId }
            ?: return CommandResult.Rejected("the table offers no size '${e.sizeId}' for this reading")
        val id = standardSizeId(target)
        val previous = d.assumptions[id]
        val actor = if (e.automated) appActor else userActor
        val record = Assumption(
            id = AssumptionId(id), revision = (previous?.revision ?: 0) + 1, kind = AssumptionKind.STANDARD_SIZE, active = true,
            targets = listOf(ParamRef(d.instance.id, target)), nominal = proposal.nominal,
            decision = if (e.automated) Confirmation.AUTO_ACCEPTED else Confirmation.CONFIRMED_BY_USER,
            testStatus = AssumptionTestStatus.UNTESTED, proposedBy = ValueSource.USER_ASSUMPTION, decidedBy = actor,
            standardSize = StandardSizeChoice(proposal.id, m.id, reading.valueMm, proposal.differenceMm),
        )
        // Other readings of the same diameter can hold the fit away from a size that this one reading looks like.
        val trial = withSizes(
            d, d.plan.analysis, d.plan.analysis.toModelIR("ir-view", d.evidenceHeads(), cfg.clock.now()),
            d.assumptions.values.filter { it.id != record.id } + record,
        )
        if (target !in trial.held) return CommandResult.Rejected(trial.notApplied)
        d.putAssumption(record, actor, "standard size accepted")
        undo += UndoStep("standard size for $target") {
            val current = d.assumptions.getValue(id)
            d.putAssumption((previous ?: record.copy(active = false)).copy(revision = current.revision + 1), userActor, "undo")
            replan(d, persist = true); refreshActive(d, afterConfirm = false); CommandResult.Done("restored")
        }
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("$target is now ASSUMED: ${proposal.label}")
    }

    /**
     * [fitted] with the accepted sizes of [records], taken one at a time: a table value can close a wall or a web that the
     * fitted values leave open, and one that does so is not applied. Later readings can bring that about, so it is checked
     * each time and not only on acceptance.
     */
    private fun withSizes(d: ProjectDoc, analysis: Analysis, fitted: ModelIR, records: Collection<Assumption>): StandardSizeResult {
        fun apply(some: List<Assumption>) = analysis.applyStandardSizes(fitted, some, d::captureKey)
        fun noSolid(ir: ModelIR) = ExportBridge.geometryRefusal(ir, d.instance, d.accepted())
        // A model with no solid as fitted has nothing for a size to spoil.
        val buildable by lazy { noSolid(fitted).isEmpty() }
        val kept = ArrayList<Assumption>()
        val spoilers = ArrayList<String>()
        for (record in records.filter { it.kind == AssumptionKind.STANDARD_SIZE }.sortedBy { it.id.v }) {
            val trial = apply(kept + record)
            val reasons = if (trial.held.isNotEmpty() && buildable) noSolid(trial.ir) else emptyList()
            if (reasons.isEmpty()) kept += record
            else spoilers += "the accepted standard size for ${record.targets.single().name} was not applied: " +
                "with it no solid can be built (${reasons.joinToString("; ")})"
        }
        val result = apply(kept)
        return result.copy(notApplied = result.notApplied + spoilers)
    }

    private suspend fun removeStandardSize(d: ProjectDoc, parameter: String): CommandResult {
        val id = standardSizeId(parameter)
        val record = d.assumptions[id]?.takeIf { it.active } ?: return CommandResult.Rejected("no standard size is accepted for '$parameter'")
        d.putAssumption(record.copy(revision = record.revision + 1, active = false), userActor, "standard size removed")
        undo += UndoStep("removal of the standard size for $parameter") {
            d.putAssumption(record.copy(revision = d.assumptions.getValue(id).revision + 1), userActor, "undo")
            replan(d, persist = true); refreshActive(d, afterConfirm = false); CommandResult.Done("restored")
        }
        replan(d, persist = true)
        refreshActive(d, afterConfirm = false)
        return CommandResult.Done("removed")
    }

    /** One record per parameter; the prefix keeps it apart from the template's assumption ids. */
    private fun standardSizeId(parameter: String) = "standard-size:$parameter"

    // ============================================================ export, share, import

    /**
     * The model to export, always computed here from the ledgers: a snapshot on disk can come from an imported package.
     * The stored one only lends its id and time to a computation that agrees with it in everything else.
     */
    private suspend fun currentIr(d: ProjectDoc): ModelIR {
        val stored = d.lastIr
        if (stored != null && snapshotId.matches(stored.id)) {
            val computed = d.sized.ir.copy(id = stored.id, generatedAt = stored.generatedAt)
            if (computed == stored && computed.ledgerHeads == d.evidenceHeads()) return computed
        }
        replan(d, persist = true)
        return d.lastIr!!
    }

    private suspend fun export(d: ProjectDoc, req: ExportRequest): CommandResult {
        runtimes.values.forEach { it.recorder.flush() }
        val ir = currentIr(d)
        val evidence = d.accepted()
        val policy = if (req.refusePlaceholder) PlaceholderPolicy.REFUSE else PlaceholderPolicy.LABEL
        val model = ExportBridge.model(ir, d.instance, evidence, policy, d.sized.notApplied, d.store.manifestSnapshot.synthetic).getOrElse { e ->
            val reasons = (e as? io.github.bearyjd.metrologie.export.ExportRefused)?.reasons ?: listOf(e.message ?: "export refused")
            exportView = exportView.copy(refusal = reasons)
            return CommandResult.Rejected(reasons)
        }
        val sketch = req.caseSketch
        val size = readiness(d, ir).caseSize
        if (sketch != null && req.caseSketchConfirmed) {
            val reasons = if (size == null) listOf("cut-outs from a photo need the phone's measured length and width, and this project has not both")
            else sketch.problems(size.lengthMm, size.widthMm)
            if (reasons.isNotEmpty()) return CommandResult.Rejected(reasons)
        }
        val usedSketch = sketch?.takeIf { req.caseSketchConfirmed }
        val sketchNote = when {
            sketch == null -> null
            usedSketch == null -> "The cut-outs from the photo sketch were not used because they were not confirmed. The case has no camera, button or port openings"
            else -> "${usedSketch.cutouts.size} cut-out${if (usedSketch.cutouts.size == 1) "" else "s"} from your photo sketch, confirmed by you: ESTIMATED from a photo, not measured" +
                if (usedSketch.cornerRadiusFitted) "" else "; no corner radius was found in the photo, so ${usedSketch.cornerRadiusMm} mm is a default, ASSUMED"
        }
        val frames = if (req.readings) d.store.fold().state.rawFrames else emptyList()
        val ctx = ExportContext("FULL", d.store.manifestSha256(), cfg.tool.appVersion ?: "dev", MeasurementPlanner.VERSION, emptyList(), ir.generatedAt.wall.toString())
        val bundle = try {
            val formats = ExportFormats(
                scripts = req.scripts, drawings = req.drawings, meshes = req.meshes, caseThreeMf = req.caseThreeMf, readings = req.readings, policy = policy,
                fitProfile = req.fitProfile, fitCouponMm = req.fitCouponMm, caseSketch = usedSketch,
            )
            ExportSuite.generate(model, ctx, evidence, frames, formats, d.measurements.toList())
        } catch (e: io.github.bearyjd.metrologie.export.ExportRefused) {
            exportView = exportView.copy(refusal = e.reasons)
            return CommandResult.Rejected(e.reasons)
        }
        val dir = "exports/${bundle.exportId}"
        d.store.replaceExport(bundle.exportId, bundle.files.map { Triple(it.path, it.bytes, it.mediaType) })
        d.store.appendEvent("exportBundle", kotlinx.serialization.json.JsonObject(mapOf(
            "exportId" to kotlinx.serialization.json.JsonPrimitive(bundle.exportId),
            "status" to kotlinx.serialization.json.JsonPrimitive(ir.status.name),
            "placeholder" to kotlinx.serialization.json.JsonPrimitive(model.hasPlaceholder),
        )))
        exportView = exportView.copy(
            refusal = emptyList(),
            last = ExportSummary(
                bundle.exportId, dir, bundle.files.map { ExportFileView(it.path, it.level.name, it.bytes.size, it.sha256) },
                model.hasPlaceholder, (listOf(model.statusLine()) + listOfNotNull(sketchNote) + bundle.omissions + d.sized.notApplied).joinToString(". "),
                bundle.coupon?.takeIf { it.omitted == null }?.let { CouponSummary(it.printFile, it.clearancesMm) },
            ),
        )
        return CommandResult.Done(bundle.exportId)
    }

    // ============================================================ the printed object

    /**
     * Only an export this project lists can be read, so an id cannot name another path, and only as it was written:
     * null when its header or the model snapshot it names no longer matches the manifest, or it names another export.
     */
    private fun exported(d: ProjectDoc, exportId: String): ExportRecord? {
        val path = "exports/$exportId/export.json"
        if (d.store.blobs("export").none { it.path == path }) return null
        return try {
            ExportRecord.of(exportId, d.store.readBlob(path).decodeToString(), d.template, d.instance) { id ->
                val snapshot = "${ProjectPaths.SNAPSHOT_MODEL_DIR}/$id.json"
                if (d.store.blobs().none { it.path == snapshot }) null
                else ModelJson.json.decodeFromString(ModelIR.serializer(), d.store.readBlob(snapshot).decodeToString())
            }
        } catch (_: ProjectException) {
            null
        }
    }

    private suspend fun recordPrint(d: ProjectDoc, e: UserEvent.RecordPrintReading): CommandResult {
        val export = exported(d, e.exportId) ?: return CommandResult.Rejected("this project has no readable export ${e.exportId}")
        val jaw = export.jawFor(e.item) ?: return CommandResult.Rejected("'${e.item}' is nothing that export ${e.exportId} gives a size for")
        if (e.jawMode != jaw) return CommandResult.Rejected("'${e.item}' is measured in ${jaw.name} mode, not ${e.jawMode.name}")
        val now = cfg.clock.now()
        val parsed = ManualEntryDecoder.parse(e.text, now)
        val r = parsed as? DecodedEvent.Reading ?: return CommandResult.Rejected((parsed as? DecodedEvent.Diagnostic)?.message ?: "not a number: '${e.text}'")
        val value = r.value?.takeIf { it.dimension == Dimension.LENGTH && it.magnitude.asDouble > 0 }
            ?: return CommandResult.Rejected("a length above zero is needed, not '${e.text}'")
        // The same bounds as for a reading of the part: within the caliper's range and clear of its jaws-closed band.
        val range = opts.planner.inventory.rangeMm
        if (Plausibility.verdict(value.magnitude.asDouble, null, range, opts.stable.zeroBandMm, opts) == Verdict.IMPLAUSIBLE)
            return CommandResult.Rejected("'${e.text}' is not a size the caliper can read (range $range mm)")
        // Counted over every entry, so that a retracted or unreadable reading does not give its id away again.
        val last = d.store.entries(Ledgers.PRINT_READINGS).mapNotNull { it.entityId.removePrefix("pr-").toIntOrNull() }.maxOrNull() ?: 0
        val id = "pr-${last + 1}"
        val reading = PrintReading(
            id = id, exportId = e.exportId, item = e.item, source = if (e.synthetic) ValueSource.SIMULATED else ValueSource.MANUAL_ENTRY,
            contactMode = e.jawMode, value = value, display = r.display, rawText = e.text.trim(), rawBytesHex = e.rawBytesHex, received = now,
        )
        if (e.synthetic && !d.store.manifestSnapshot.synthetic) d.store.markSynthetic()   // I-14, before the value is recorded
        d.store.put(Ledgers.PRINT_READINGS, PrintReading.serializer(), id, reading, if (e.synthetic) simActor else d.userActor)
        exportView = exportView.copy(report = null)
        dirty = true
        return CommandResult.Done(id)
    }

    /** The print readings that stand: the last revision of each, without the retracted ones. */
    private fun printReadings(d: ProjectDoc): Collection<PrintReading> {
        return d.store.fold().state.printReadings.associateBy { it.id }.values.filter { d.store.latest(Ledgers.PRINT_READINGS, it.id)?.op != LedgerOp.RETRACT.name }
    }

    private suspend fun retractPrint(d: ProjectDoc, e: UserEvent.RetractPrintReading): CommandResult {
        if (e.reason.isBlank()) return CommandResult.Rejected("say why the reading is withdrawn")
        if (printReadings(d).none { it.id == e.id }) return CommandResult.Rejected("there is no print reading ${e.id}")
        d.store.retract(Ledgers.PRINT_READINGS, e.id, e.reason.trim(), d.userActor)
        exportView = exportView.copy(report = null)
        dirty = true
        return CommandResult.Done(e.id)
    }

    private fun report(d: ProjectDoc, exportId: String): CommandResult {
        val export = exported(d, exportId) ?: return CommandResult.Rejected("this project has no readable export $exportId")
        val printed = printReadings(d).filter { it.exportId == exportId }
        // The bindings as they stood at the export. A redacted copy has re-chained ledgers and no such hash: then all of them.
        val last = d.store.entries(Ledgers.ASSOCIATIONS).indexOfFirst { it.hash == export.associationsHead }
        val bindings = if (last < 0) d.associations else d.associations.take(last + 1)
        val report = export.report(d.measurements, bindings, printed)
        exportView = exportView.copy(report = ReportView(exportId, report.json(), report.markdown()))
        return CommandResult.Done(exportId)
    }

    private suspend fun share(d: ProjectDoc, e: UserEvent.SharePackage): CommandResult {
        val codec = cfg.archiveCodec ?: return CommandResult.Rejected("no archive codec configured")
        runtimes.values.forEach { it.recorder.flush() }
        val r = ProjectPackager(cfg.fs, codec, storeConfig).export(d.store, e.destination, PackageOptions(profile = e.profile, salt = e.salt))
        exportView = exportView.copy(lastShare = ShareSummary(e.profile.name, e.destination.toString(), r.redaction?.removed.orEmpty()))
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
