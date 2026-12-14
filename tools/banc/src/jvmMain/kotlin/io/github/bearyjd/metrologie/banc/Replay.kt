package io.github.bearyjd.metrologie.banc

import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.drivers.decoders.HidWedgeDecoder
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.errors
import io.github.bearyjd.metrologie.session.Attention
import io.github.bearyjd.metrologie.session.CaptureId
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
import java.nio.file.Path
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

/** How many symbolic links an output path may pass through, which also ends a loop of links. */
private const val MAX_LINKS = 40

/** Runs everything queued on the calling thread: after [drain], a frame or a command has been fully handled. */
private class QueueDispatcher : CoroutineDispatcher() {
    private val queue = ConcurrentLinkedQueue<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
    fun drain() { while (true) (queue.poll() ?: return).run() }
}

/**
 * Replays [traceFile] through a real [ProjectSession] as [jobFile] describes and writes the export bundle to [out]
 * (which must be absent or empty). With [report], the deviation report goes there, outside the bundle; the job's print
 * readings need it. Throws [ReplayFailure], leaving [out] untouched, on anything unexpected.
 */
fun replay(jobFile: File, traceFile: File, out: File, report: File? = null) {
    val target = emptyTarget(out)
    val reportTarget = report?.let { emptyTarget(it) }
    reportTarget?.let {
        val (a, b) = it.toPath() to target.toPath()
        if (a.startsWith(b) || b.startsWith(a)) fail("the report needs a directory of its own, outside the bundle")
    }
    val job = readJob(jobFile)
    val trace = readTrace(traceFile)
    val steps = job.steps.size + job.print.size
    if (trace.bursts.size != steps) fail("the trace holds ${trace.bursts.size} bursts but the job has $steps steps")
    if (job.print.isNotEmpty() && report == null) fail("the job holds print readings: name a directory for them with --report")

    val work = Files.createTempDirectory("banc").toFile()
    val dispatcher = QueueDispatcher()
    val scope = CoroutineScope(dispatcher + SupervisorJob())
    try {
        val output = Run(job, trace, work, scope, dispatcher).output()
        publish(listOfNotNull(output.bundle to target, reportTarget?.let { output.report to it }))
    } finally {
        scope.cancel()
        dispatcher.drain()
        work.deleteRecursively()
    }
}

/**
 * Where [out] would be written, which must be absent or an empty directory. What is checked is what is written: the path
 * with every link followed and no "." or ".." left.
 */
private fun emptyTarget(out: File): File {
    refuseSymlink(out.absoluteFile)
    val target = resolved(out).toFile()
    if (target.exists() && target.list()?.isEmpty() != true) fail("output ${out.path} exists and is not an empty directory")
    return target
}

internal fun refuseSymlink(file: File) {
    if (Files.isSymbolicLink(file.toPath())) fail("output ${file.path} is a symbolic link; nothing is written through one")
}

/** The directories of one run, both inside the working directory. */
private class Output(val bundle: File, val report: File)

/** Where [file] would really be written: every link on the way followed, also one whose target does not exist yet. */
private fun resolved(file: File): Path {
    var links = 0
    fun walk(from: Path, path: Path): Path = path.fold(from) { at, name ->
        when (name.toString()) {
            "." -> at
            ".." -> at.parent ?: at
            else -> at.resolve(name).let { next ->
                if (!Files.isSymbolicLink(next)) next else {
                    if (++links > MAX_LINKS) fail("output ${file.path}: too many symbolic links")
                    val to = Files.readSymbolicLink(next)
                    walk(to.root ?: at, to)
                }
            }
        }
    }
    val absolute = file.absoluteFile.toPath()
    return walk(absolute.root, absolute)
}

/**
 * Copies each source next to its target first and only then moves the finished directories into place, so that a failure
 * leaves neither a partial output nor one output without the other.
 */
private fun publish(outputs: List<Pair<File, File>>) {
    val stages = ArrayList<File>()
    val moved = ArrayList<File>()
    val wereThere = outputs.map { it.second }.filter { it.isDirectory }
    try {
        for ((source, target) in outputs) {
            val parent = target.parentFile.apply { mkdirs() }
            val stage = Files.createDirectory(parent.toPath().resolve(".banc-" + UUID.randomUUID())).toFile()
            stages += stage
            source.copyRecursively(stage)
        }
        outputs.forEachIndexed { i, (_, target) ->
            // Deletes only an empty directory, and the move then refuses to replace anything that appeared in between.
            Files.deleteIfExists(target.toPath())
            Files.move(stages[i].toPath(), target.toPath())
            moved += target
        }
    } catch (e: Exception) {
        moved.forEach { it.deleteRecursively() }
        wereThere.forEach { it.mkdirs() }
        throw e
    } finally {
        stages.forEach { it.deleteRecursively() }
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

    fun output(): Output {
        val projectId = checkNotNull(send(UserEvent.CreateProject(NewProjectRequest(job.name, job.template, job.discrete))).message)
        job.relax.forEach { send(UserEvent.ToggleAssumption(it, on = false)) }
        send(UserEvent.ConnectInstrument(instrument.id))
        val captures = job.steps.mapIndexed { i, step -> step.item to read("step ${i + 1} (${step.item})", step, trace.bursts[i]) }.toMap()
        // With print readings, what follows the last burst follows them, not the part's readings, and is left alone.
        if (job.print.isEmpty()) trace.rest.forEach { feed(it) }

        job.sizes.forEach { size ->
            val capture = captures[size.item] ?: fail("size for ${size.item}: no step reads it")
            send(UserEvent.AcceptStandardSize(capture, size.size, automated = true), "size for ${size.item}")
        }

        val guidance = checkNotNull(state.guidance)
        if (guidance.status == ModelStatus.UNDER_CONSTRAINED || guidance.status == ModelStatus.INCONSISTENT)
            fail("after the last step: ${guidance.statusText}")
        send(UserEvent.Export(ExportRequest(caseThreeMf = true, fitProfile = job.fitProfile, fitCouponMm = job.fitCouponMm)))
        val export = checkNotNull(state.export.last)
        job.print.forEachIndexed { i, step ->
            recordPrint("print step ${i + 1} (${step.item})", export.exportId, step, trace.bursts[job.steps.size + i])
        }
        send(UserEvent.Report(export.exportId))
        val deviation = checkNotNull(state.export.report)
        send(UserEvent.CloseProject)

        val project = work.toOkioPath() / projectId
        val problems = ProjectStore.open(FileSystem.SYSTEM, project, StoreConfig(TOOL, { clock.now() }), readOnly = true).verify().errors
        if (problems.isNotEmpty()) fail("the replayed project does not verify: " + problems.joinToString("; ") { "${it.subject}: ${it.message}" })
        val report = File(work, "report").apply { mkdirs() }
        File(report, "deviation.json").writeText(deviation.json)
        File(report, "deviation.md").writeText(deviation.markdown)
        return Output((project / export.directory).toFile(), report)
    }

    /**
     * Decodes one burst outside the session, so that it can never become a reading of the part, and records it for the
     * printed object. Like every reading of a replay it is synthetic.
     */
    private fun recordPrint(where: String, exportId: String, step: Step, burst: List<RawFrame>) {
        val decoder = HidWedgeDecoder()
        var decoding = decoder.initialState()
        val events = burst.flatMap { frame -> decoder.decode(decoding, frame).also { decoding = it.state }.events }
        val reading = events.singleOrNull() as? DecodedEvent.Reading
            ?: fail("$where: " + events.filterIsInstance<DecodedEvent.Diagnostic>().joinToString("; ") { it.message }.ifEmpty { "the burst gave no reading" })
        clock.setNanos(burst.last().stamp.bootNanos)
        val bytes = burst.filter { it.ref in reading.frames }.map { it.bytesHex }
        send(UserEvent.RecordPrintReading(exportId, step.item, checkNotNull(reading.rawText), step.jawMode, synthetic = true, rawBytesHex = bytes), where)
    }

    private fun read(where: String, step: Step, burst: List<RawFrame>): CaptureId {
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
        return capture.id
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
