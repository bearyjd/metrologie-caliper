package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.api.FakeConfig
import io.github.bearyjd.metrologie.drivers.api.FakeInstrument
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.engine.constraints.Templates
import io.github.bearyjd.metrologie.project.ArchiveCodec
import io.github.bearyjd.metrologie.project.LedgerSpec
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.Problem
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.errors
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

internal val testTool = ToolInfo("metrologie-session-tests", "0.0.0-test", "foss", "Pixel Test")
internal val SIM = InstrumentId("sim-caliper")

/**
 * A session over a fake file system with one simulated caliper and a manual clock. Everything is deterministic:
 * the scheduler is virtual and the only clock is [clock] (advance it with [tick]).
 */
internal class Rig(
    val test: TestScope,
    val fs: FakeFileSystem = FakeFileSystem().also { it.createDirectories("/".toPath()) },
    val options: SessionOptions = SessionOptions(),
    val codec: ArchiveCodec? = null,
    extraFactories: List<InstrumentFactory> = emptyList(),
    val fake: FakeInstrument? = null,
    val clock: ManualStampClock = ManualStampClock(),
    /** What the session sees; defaults to [fs]. Tests wrap it to inject failures. */
    sessionFs: okio.FileSystem = fs,
    workDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.Default,
    onExportProgress: ((Float) -> Unit)? = null,
    serial: String = "SIM-0001",
    /** Name of the instrument connection; two rigs that write to copies of one project need different ones. */
    link: String = "sim-1",
) {
    val root: Path = "/projects".toPath()
    val scope = CoroutineScope(StandardTestDispatcher(test.testScheduler) + SupervisorJob())
    val sim = SimulatedInstrumentFactory()
    val caliper: FakeInstrument = fake ?: FakeInstrument(SIM, clock = clock, config = FakeConfig(session = link, serial = serial)).also { sim.add(it) }
    val session: ProjectSession = ProjectSession.create(
        SessionConfig(sessionFs, root, testTool, clock, scope, listOf(sim) + extraFactories, codec, options = options, workDispatcher = workDispatcher, onExportProgress = onExportProgress),
    )
    val state: SessionViewState get() = session.state.value

    fun run() = test.testScheduler.runCurrent()

    /** Advances the one clock and the virtual scheduler together. */
    fun tick(ms: Long) {
        clock.advanceMs(ms)
        test.testScheduler.advanceTimeBy(ms)
        run()
    }

    suspend fun send(e: UserEvent): CommandResult = session.send(e).also { run() }

    suspend fun ok(e: UserEvent): CommandResult { val r = send(e); assertTrue(r.ok, "$e -> $r"); return r }

    suspend fun createPlate(nx: Int = 2, ny: Int = 2, name: String = "Bracket plate"): String {
        val r = ok(UserEvent.CreateProject(NewProjectRequest(name, "plate_rect_holes", mapOf("nx" to nx, "ny" to ny))))
        return (r as CommandResult.Done).message!!
    }

    suspend fun connect() { ok(UserEvent.ConnectInstrument(SIM)); run() }

    /** Presses the instrument button at [mm] after waiting [gapMs] (default clears the settle and contested windows). */
    fun press(mm: Double, gapMs: Long = 1500) {
        tick(gapMs)
        caliper.setTrueValueMm(mm)
        caliper.pressButton()
        run()
    }

    val guidance: GuidanceState get() = state.guidance!!
    val pending: List<CaptureView> get() = state.captures.filter { it.status != CaptureStatus.CONFIRMED }
    fun capture(id: CaptureId): CaptureView = state.captures.first { it.id == id }

    /** Ground truth plate: L 60.12, W 40.05, T 4.02, d 5.03, first hole at (10.10, 9.90), pitch 40.02 x 20.05. */
    val truth: Map<String, Double> = buildMap {
        put("L", 60.12); put("W", 40.05); put("T", 4.02); put("d", 5.03); put("ex", 10.10); put("ey", 9.90); put("sx", 40.02); put("sy", 20.05)
        for (i in 0..1) for (j in 0..1) {
            put("x_${i}_$j", 10.10 + i * 40.02); put("y_${i}_$j", 9.90 + j * 20.05); put("d_${i}_$j", 5.03)
        }
    }

    /** What the active item's technique reads on the true plate. */
    fun truthFor(techniqueId: String, template: String = "plate_rect_holes_2x2"): Double =
        Templates.byId(template)!!.technique(techniqueId)!!.expr.eval { truth.getValue(it) }

    /** Measures the active item on the true plate and confirms it. Returns the technique id read. */
    suspend fun measureAndConfirm(offset: Double = 0.0): String {
        val item = assertNotNull(guidance.active, "no active item; status ${guidance.status}")
        if (state.instruments.first { it.id == SIM }.declaredJaw != item.jaw) ok(UserEvent.DeclareJawMode(SIM, item.jaw))
        press(truthFor(item.techniqueId) + offset)
        val c = pending.single { it.planItemId == item.id }
        ok(UserEvent.ConfirmCapture(c.id))
        return item.techniqueId
    }

    /** Opens the stored project read-only for ledger inspection. */
    fun reopen(id: String): ProjectStore = ProjectStore.open(fs, root / id, StoreConfig(testTool, { clock.now() }), readOnly = true)

    fun problems(id: String): List<Problem> = reopen(id).verify().errors

    fun heads(id: String): Map<String, String?> {
        val s = reopen(id)
        return Ledgers.all.associate { it.name to s.entries(it).lastOrNull()?.hash }.filterValues { it != null }
    }

    fun entries(id: String, spec: LedgerSpec) = reopen(id).entries(spec)
}

internal fun jawOf(g: GuidanceState, id: io.github.bearyjd.metrologie.core.model.PlanItemId): ContactMode? =
    (listOfNotNull(g.active) + g.queue + g.completed).firstOrNull { it.id == id }?.jaw

internal fun assertNoProblems(problems: List<Problem>) = assertEquals(emptyList(), problems.map { "${it.subject}: ${it.message}" })

/**
 * Like [assertNoProblems] but tolerates the two checks that judge HISTORICAL immutable blobs against the CURRENT ledger
 * state: I-3 "evidence ... is superseded" on earlier ModelIR snapshots and I-7 "not derivable" on earlier plan snapshots
 * after an UNWAIVE. Blobs are immutable, so a superseded revision necessarily leaves such traces; all else must be clean.
 */
internal fun assertNoProblemsExceptHistoricSnapshots(problems: List<Problem>) = assertNoProblems(
    problems.filterNot { "I3_MEASURED" in it.message && "is superseded" in it.message || "I7_VOCABULARIES" in it.message && "not derivable" in it.message },
)
