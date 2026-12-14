package io.github.bearyjd.metrologie.banc

import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.errors
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.ExportRequest
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.NoticeLevel
import io.github.bearyjd.metrologie.session.ProjectSession
import io.github.bearyjd.metrologie.session.SessionConfig
import io.github.bearyjd.metrologie.session.UserEvent
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import okio.FileSystem
import okio.Path.Companion.toOkioPath

private val TOOL = ToolInfo("metrologie-banc", "0.1.0", "foss", "headless replay")

/** How long before the first key the project is opened, so that the first reading is not contested. */
private const val LEAD_NANOS = 2_000_000_000L

/** Runs everything queued on the calling thread: after [drain], a frame or a command has been fully handled. */
private class QueueDispatcher : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
    fun drain() { while (true) (queue.poll() ?: return).run() }
}

/**
 * Replays [traceFile] through a real [ProjectSession] as [jobFile] describes and writes the export bundle to [out]
 * (which must be absent or empty). Throws [ReplayFailure], leaving [out] untouched, on anything unexpected.
 */
fun replay(jobFile: File, traceFile: File, out: File) {
    val target = out.absoluteFile
    refuseSymlink(target)
    if (target.exists() && target.list()?.isEmpty() != true) fail("output ${out.path} exists and is not an empty directory")
    val job = readJob(jobFile)
    val trace = readTrace(traceFile)
    if (trace.bursts.size != job.steps.size) fail("the trace holds ${trace.bursts.size} bursts but the job has ${job.steps.size} steps")

    val work = Files.createTempDirectory("banc").toFile()
    val dispatcher = QueueDispatcher()
    val scope = CoroutineScope(dispatcher + SupervisorJob())
    try {
        publish(Run(job, trace, work, scope, dispatcher).bundle(), target)
    } finally {
        scope.cancel()
        dispatcher.drain()
        work.deleteRecursively()
    }
}

internal fun refuseSymlink(file: File) {
    if (Files.isSymbolicLink(file.toPath())) fail("output ${file.path} is a symbolic link; nothing is written through one")
}

/** Copies next to [target] first and moves the finished directory into place, so that no partial bundle is left there. */
private fun publish(bundle: File, target: File) {
    val parent = target.parentFile.apply { mkdirs() }
    val stage = Files.createDirectory(parent.toPath().resolve(".banc-" + UUID.randomUUID())).toFile()
    try {
        bundle.copyRecursively(stage)
        // Deletes only an empty directory, and the move then refuses to replace anything that appeared in between.
        Files.deleteIfExists(target.toPath())
        Files.move(stage.toPath(), target.toPath())
    } finally {
        stage.deleteRecursively()
    }
}

private class Run(
    private val job: Job,
    private val trace: Trace,
    private val work: File,
    private val scope: CoroutineScope,
    private val dispatcher: QueueDispatcher,
) {
    private val stamp = trace.first.stamp
    private val clock = ManualStampClock(stamp.bootId, stamp.bootNanos - LEAD_NANOS, stamp.wall.toEpochMilliseconds() - stamp.bootNanos / 1_000_000)
    private val transport = FedTransport()
    private val instrument = ReplayInstrumentFactory(transport, clock)
    private val session = ProjectSession.create(
        SessionConfig(FileSystem.SYSTEM, work.toOkioPath(), TOOL, clock, scope, listOf(instrument)),
    )
    private val state get() = session.state.value

    /** The directory of the export bundle inside the working project. */
    fun bundle(): File {
        val projectId = checkNotNull(send(UserEvent.CreateProject(NewProjectRequest(job.name, job.template, job.discrete))).message)
        job.relax.forEach { send(UserEvent.ToggleAssumption(it, on = false)) }
        send(UserEvent.ConnectInstrument(instrument.id))
        job.steps.forEachIndexed { i, step -> read("step ${i + 1} (${step.item})", step, trace.bursts[i]) }
        trace.rest.forEach { feed(it) }

        val guidance = checkNotNull(state.guidance)
        if (guidance.status == ModelStatus.UNDER_CONSTRAINED || guidance.status == ModelStatus.INCONSISTENT)
            fail("after the last step: ${guidance.statusText}")
        send(UserEvent.Export(ExportRequest(caseThreeMf = true, fitProfile = job.fitProfile, fitCouponMm = job.fitCouponMm)))
        val export = checkNotNull(state.export.last)
        send(UserEvent.CloseProject)

        val project = work.toOkioPath() / projectId
        val problems = ProjectStore.open(FileSystem.SYSTEM, project, StoreConfig(TOOL, { clock.now() }), readOnly = true).verify().errors
        if (problems.isNotEmpty()) fail("the replayed project does not verify: " + problems.joinToString("; ") { "${it.subject}: ${it.message}" })
        return (project / export.directory).toFile()
    }

    private fun read(where: String, step: Step, burst: List<RawFrame>) {
        val guidance = checkNotNull(state.guidance)
        val waiting = listOfNotNull(guidance.active) + guidance.queue
        val item = waiting.firstOrNull { it.techniqueId == step.item }
            ?: fail("$where: not an item waiting for a reading; waiting: ${waiting.joinToString { it.techniqueId }}")
        send(UserEvent.SelectItem(item.id), where)
        send(UserEvent.DeclareJawMode(instrument.id, step.jawMode), where)
        burst.forEach { feed(it, where) }

        val capture = state.captures.singleOrNull { it.status != CaptureStatus.CONFIRMED }
            ?: fail("$where: the burst gave no new reading" + (state.notices.lastOrNull()?.let { ": ${it.text}" } ?: ""))
        if (capture.attention != Attention.NONE || capture.planItemId != item.id)
            fail("$where: unexpected reading ${capture.valueText} mm needs attention (${capture.attention})")
        send(UserEvent.ConfirmCapture(capture.id, automated = true), where)
    }

    /** Hands one frame to the instrument at its recorded time; any warning from the pipeline ends the run. */
    private fun feed(frame: RawFrame, where: String = "after the last step") {
        clock.setNanos(frame.stamp.bootNanos)
        transport.feed(frame)
        dispatcher.drain()
        state.notices.firstOrNull { it.level != NoticeLevel.INFO }?.let { fail("$where: ${it.text}") }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun send(event: UserEvent, where: String = job.template): CommandResult.Done {
        val result = scope.async { session.send(event) }
        dispatcher.drain()
        check(result.isCompleted) { "$event did not complete" }
        return when (val r = result.getCompleted()) {
            is CommandResult.Done -> r
            is CommandResult.Rejected -> fail("$where: ${r.reasons.joinToString("; ")}")
        }
    }
}
