package io.github.bearyjd.metrologie.session.replay

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Confirmation
import io.github.bearyjd.metrologie.core.model.DriverRef
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.InstrumentType
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DecodingInstrument
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.RawFrameJsonl
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.ReplayTransport
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.api.Transport
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.decoders.Sylvac
import io.github.bearyjd.metrologie.drivers.decoders.SylvacSdsDecoder
import io.github.bearyjd.metrologie.drivers.decoders.SylvacState
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.session.CaptureId
import io.github.bearyjd.metrologie.session.CaptureStatus
import io.github.bearyjd.metrologie.session.CommandResult
import io.github.bearyjd.metrologie.session.InstrumentFactory
import io.github.bearyjd.metrologie.session.InstrumentOffer
import io.github.bearyjd.metrologie.session.NewProjectRequest
import io.github.bearyjd.metrologie.session.Notice
import io.github.bearyjd.metrologie.session.NoticeLevel
import io.github.bearyjd.metrologie.session.ParameterView
import io.github.bearyjd.metrologie.session.ProjectSession
import io.github.bearyjd.metrologie.session.SessionConfig
import io.github.bearyjd.metrologie.session.UserEvent
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import okio.ByteString.Companion.encodeUtf8
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

/** A log made by a program, not by an instrument, carries this in every frame's `meta`. */
internal const val ORIGIN_KEY = "origin"
internal const val ORIGIN_SYNTHETIC = "SYNTHETIC"

/** What the user did with the capture a frame completed. A raw log does not record this. */
internal enum class ReplayDecision { CONFIRM, RETAKE, LEAVE }

/**
 * What a raw log does not say: the part's template and the user's decisions. A frame without an entry in [decisions] has its
 * capture confirmed when the session bound it to the active item and raised no attention; any other capture is left and reported.
 */
internal data class ReplaySpec(
    val templateId: String,
    val discrete: Map<String, Int> = emptyMap(),
    val decisions: Map<RawFrameRef, ReplayDecision> = emptyMap(),
)

/** One stored reading after the replay (rejected ones included). */
internal data class ReplayReading(
    val value: String,
    val rawText: String?,
    val technique: String?,
    val confirmation: Confirmation,
    val frames: List<RawFrameRef>,
    val sigmaMm: Double,
    val placeholder: Boolean,
)

internal data class ReplayOutcome(
    val status: ModelStatus,
    val parameters: List<ParameterView>,
    val readings: List<ReplayReading>,
    /**
     * SHA-256 of the replayed frames as JSON Lines. Parameters and readings need not move when a byte changes (a live sample
     * inside a stable window, a space before a value), so this is what makes every changed byte change the outcome.
     */
    val framesSha256: String,
    /** Anything that makes the replay differ from a clean session: warnings, frames not used, unused captures, refused decisions. Empty when clean. */
    val problems: List<String>,
    val synthetic: Boolean,
)

/** The log cannot be replayed, or no reading comes out of it; no result is produced. */
internal class ReplayRefused(message: String) : Exception(message)

/** The session's only clock is the stamp of the frame being replayed. */
private class LogClock(var stamp: ClockStamp) : StampClock {
    override fun now(): ClockStamp = stamp
}

/** Hands frames to the decoder one at a time, each through [ReplayTransport], so the decisions between them can be applied. */
private class SteppedReplay(override val kind: TransportKind, private val frames: Channel<RawFrame>, base: ReplayTransport) : Transport by base {
    override val inbound: Flow<RawFrame> = flow { for (f in frames) emitAll(ReplayTransport(listOf(f)).inbound) }
}

/**
 * The Sylvac decoder, noting what the session does not surface: frames that are empty, on a channel the decoder does not
 * handle (INFO diagnostics), or that are text (button or response) but end up in no reading.
 */
private class WatchedDecoder(private val base: SylvacSdsDecoder = SylvacSdsDecoder()) : ProtocolDecoder<SylvacState> by base {
    val problems = ArrayList<String>()
    private val text = LinkedHashSet<RawFrameRef>()
    private val read = HashSet<RawFrameRef>()

    override fun decode(state: SylvacState, frame: RawFrame): Decoded<SylvacState> {
        val result = base.decode(state, frame)
        val channel = Uuids.normalize(frame.channel)
        if (frame.bytesHex.isEmpty()) problems += "${label(frame.ref)}: empty payload"
        if (channel == Sylvac.SMS_DATA || channel == Sylvac.SMS_RESPONSE) text += frame.ref
        for (e in result.events) {
            when (e) {
                is DecodedEvent.Reading -> read += e.frames
                is DecodedEvent.Response -> problems += "${e.frames.joinToString { label(it) }}: response '${e.text}' is not a reading"
                // Warnings and errors reach the session as notices.
                is DecodedEvent.Diagnostic -> if (e.level == DiagLevel.INFO) problems += "${label(frame.ref)}: ${e.message}"
                else -> {}
            }
        }
        return result
    }

    /** Call after the last frame: text frames that completed no line. */
    fun unused(): List<String> = (text - read).map { "${label(it)}: text frame gave no reading (empty, unfinished or unreadable line)" }
}

private fun label(ref: RawFrameRef) = "${ref.session}#${ref.seq}"

private fun parse(log: String): List<RawFrame> {
    val parsed = RawFrameJsonl.decodeAll(log)
    if (parsed.errors.isNotEmpty()) throw ReplayRefused("unreadable lines: ${parsed.errors.joinToString("; ")}")
    val frames = parsed.frames
    if (frames.isEmpty()) throw ReplayRefused("the log has no frames")
    if (frames.map { it.deviceId }.distinct().size != 1 || frames.first().deviceId == null) throw ReplayRefused("the log must name exactly one instrument")
    val twice = frames.groupBy { it.ref }.filterValues { it.size > 1 }.keys
    if (twice.isNotEmpty()) throw ReplayRefused("frames recorded twice: ${twice.joinToString { "${it.session}#${it.seq}" }}")
    return frames
}

/**
 * BACKLOG E4-15: a raw log through [ReplayTransport], the Sylvac decoder, [ProjectSession] and the planner, in a project held in
 * memory. The same log and [spec] give the same outcome. The jaw declared before each frame is the one the active item asks for:
 * ASSUMED, the log does not record it. Uncertainties are PLACEHOLDER; the outcome says nothing about accuracy.
 */
internal suspend fun TestScope.replayLog(log: String, spec: ReplaySpec): ReplayOutcome {
    val frames = parse(log)
    val id: InstrumentId = frames.first().deviceId!!
    val synthetic = frames.any { it.meta[ORIGIN_KEY] == ORIGIN_SYNTHETIC }
    // A synthetic log is simulated data: the project is marked synthetic (I-14).
    val kind = if (synthetic) TransportKind.SIMULATED else TransportKind.REPLAY
    val clock = LogClock(frames.first().stamp.let { it.copy(bootNanos = it.bootNanos - 1_000_000_000, wall = Instant.fromEpochMilliseconds(it.wall.toEpochMilliseconds() - 1_000)) })
    val feed = Channel<RawFrame>(Channel.UNLIMITED)
    val driver = DriverRef("sylvac", "sylvac.sds-sms/1", "0.1.0")
    val decoder = WatchedDecoder()
    val factory = object : InstrumentFactory {
        override fun offers() = listOf(InstrumentOffer(id, "Replayed caliper (${id.v})", driver.driverId, kind))
        override fun create(id: InstrumentId, recorder: RawFrameRecorder, scope: CoroutineScope): Instrument = DecodingInstrument(
            id, InstrumentType.CALIPER, driver, SteppedReplay(kind, feed, ReplayTransport(emptyList())), decoder, clock, scope,
            setOf(InstrumentCapability.LENGTH_SOURCE, InstrumentCapability.BUTTON_CAPTURE, InstrumentCapability.LIVE_STREAM), recorder,
        )
    }
    val fs = FakeFileSystem().also { it.createDirectories("/projects".toPath()) }
    val tool = ToolInfo("metrologie-replay", "0", "foss", "replay")
    val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob(coroutineContext.job))
    val session = ProjectSession.create(SessionConfig(fs, "/projects".toPath(), tool, clock, scope, listOf(factory)))

    val problems = ArrayList<String>()
    val noticed = HashSet<Notice>()
    fun collectNotices() {
        for (n in session.state.value.notices) if (n.level != NoticeLevel.INFO && noticed.add(n)) problems += n.text
    }
    suspend fun send(e: UserEvent): CommandResult = session.send(e).also { runCurrent(); collectNotices() }
    suspend fun must(e: UserEvent): CommandResult = send(e).also { if (it is CommandResult.Rejected) throw ReplayRefused("$e refused: ${it.reasons}") }

    try {
        val projectId = (must(UserEvent.CreateProject(NewProjectRequest("Replay", spec.templateId, spec.discrete))) as CommandResult.Done).message!!
        must(UserEvent.ConnectInstrument(id))
        val seen = HashSet<CaptureId>()
        val used = HashSet<RawFrameRef>()
        for (frame in frames) {
            val gapNanos = if (frame.stamp.bootId == clock.stamp.bootId) frame.stamp.bootNanos - clock.stamp.bootNanos else 0
            clock.stamp = frame.stamp
            advanceTimeBy(maxOf(0, gapNanos / 1_000_000))
            runCurrent()
            val active = session.state.value.guidance?.active
            val jaw = session.state.value.instruments.first { it.id == id }.declaredJaw
            if (active != null && jaw != active.jaw) must(UserEvent.DeclareJawMode(id, active.jaw))
            feed.trySend(frame)
            runCurrent()
            collectNotices()
            val decision = spec.decisions[frame.ref]
            val new = session.state.value.captures.filter { seen.add(it.id) }
            if (decision != null && new.isNotEmpty()) used += frame.ref
            for (c in new) {
                val event = when (decision) {
                    ReplayDecision.CONFIRM -> UserEvent.ConfirmCapture(c.id)
                    ReplayDecision.RETAKE -> UserEvent.RetakeCapture(c.id)
                    ReplayDecision.LEAVE -> null
                    null -> UserEvent.ConfirmCapture(c.id).takeIf { c.status == CaptureStatus.AWAITING_CONFIRMATION && c.planItemId != null && c.attention.name == "NONE" }
                }
                if (event == null) {
                    if (decision == null) problems += "${frame.session}#${frame.seq}: ${c.valueText} mm not confirmed (${c.status}, ${c.attention})"
                } else {
                    val r = send(event)
                    if (r is CommandResult.Rejected) problems += "${frame.session}#${frame.seq}: ${r.reasons.joinToString()}"
                }
            }
        }
        problems += decoder.problems + decoder.unused()
        for (ref in spec.decisions.keys - used) problems += "${ref.session}#${ref.seq}: a decision was given but the frame completed no capture"
        val guidance = session.state.value.guidance!!
        must(UserEvent.CloseProject)
        val state = ProjectStore.open(fs, "/projects".toPath() / projectId, StoreConfig(tool, { clock.now() }), readOnly = true).fold().state
        val techniques = state.liveAssociations.associate { it.measurementId to it.techniqueId }
        val readings = state.liveMeasurements.sortedBy { it.sequence }.map { m ->
            ReplayReading(
                m.value.magnitude.asDouble.toString(), m.raw?.rawText, techniques[m.id], m.confirmation,
                m.raw?.frameRefs.orEmpty(), m.uncertainty.standard, m.uncertainty.isPlaceholder,
            )
        }
        // Without a reading the parameters are only the template's starting estimates.
        if (readings.isEmpty()) throw ReplayRefused("no reading was replayed${problems.joinToString("") { "\n  $it" }}")
        val digest = RawFrameJsonl.encodeAll(frames).encodeUtf8().sha256().hex()
        return ReplayOutcome(guidance.status, guidance.parameters, readings, digest, problems, state.manifest!!.synthetic)
    } finally {
        session.shutdown()
        scope.coroutineContext.job.cancel()
        feed.close()
    }
}
