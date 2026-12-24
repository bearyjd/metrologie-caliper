package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.CaptureMethod
import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.InstrumentCapability
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.core.model.TransportKind
import io.github.bearyjd.metrologie.drivers.api.AcquisitionEvent
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.Instrument
import io.github.bearyjd.metrologie.drivers.api.LinkState
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import io.github.bearyjd.metrologie.drivers.api.RawFrameRecorder
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.decoders.StableContext
import io.github.bearyjd.metrologie.drivers.decoders.StableOutput
import io.github.bearyjd.metrologie.drivers.decoders.StableReadingDetector
import io.github.bearyjd.metrologie.drivers.decoders.StableSample
import io.github.bearyjd.metrologie.drivers.decoders.StableState
import io.github.bearyjd.metrologie.project.ProjectStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A decoded reading on its way to association: everything the capture needs, nothing about the plan. */
internal class IncomingReading(
    val runtime: InstrumentRuntime,
    val value: Decimal,
    val method: CaptureMethod,
    val receivedAt: ClockStamp,
    val frames: List<RawFrameRef>,
    val rawText: String?,
    val display: DisplayFormat?,
    val resolution: Quantity?,
    val mode: MeasureMode?,
    val assumptions: List<String>,
    /** Provenance of the capture rule (stable-reading parameters), stored in the measurement's notes. */
    val note: String?,
)

/**
 * Persists raw frames of one instrument into the open project. [append] is what `DecodingInstrument` calls before it
 * decodes, so a frame is in the recorder (and buffered for the next flush) before any decoded event can exist. The
 * buffer is flushed every [flushMs] and always before a measurement is written ([ensurePersisted]), which keeps I-2:
 * a measurement never refers to a frame that is not on disk.
 */
internal class SessionRecorder(
    private val key: String,
    private val store: () -> ProjectStore?,
    private val now: () -> ClockStamp,
    private val flushMs: Long,
    /** Per frame session: how many of the newest sequence numbers are remembered (bounds memory for the whole connection). */
    private val windowFrames: Int = DEFAULT_WINDOW,
    private val maxSessions: Int = 8,
    /** Absolute ceiling on windows even when none was reported closed (a driver that never reports its link). */
    private val hardMaxSessions: Int = 64,
) : RawFrameRecorder {
    private val mutex = Mutex()
    private val buffer = ArrayList<RawFrame>()
    /** Insertion order is least-recent-use order: [window] re-inserts a session each time it is touched. */
    private val windows = LinkedHashMap<String, SeqWindow>()
    /** Sessions the driver reported ended (link lost or closed). Only these may be evicted below [hardMaxSessions]. */
    private val closedSessions = HashSet<String>()
    /** Highest sequence number of each evicted session: replays at or below it are refused, never re-recorded. */
    private val evicted = LinkedHashMap<String, Tombstone>()
    private class Tombstone(val highest: Long, val connection: Int)
    /** Bumped each time the link ends; a session id seen again in a later connection may restart its sequence. */
    private var connection = 0
    private val refusalNoticed = HashSet<String>()
    private val refusals = ArrayList<String>()
    private var lastFlushNanos: Long? = null
    private var lastFlushBoot: String? = null

    override suspend fun append(frame: RawFrame) {
        mutex.withLock {
            if (store() == null) return
            val tomb = evicted[frame.session]
            if (tomb != null) {
                if (tomb.connection < connection) { evicted.remove(frame.session); refusalNoticed.remove(frame.session) }   // new connection: a restarted sequence is legitimate
                else if (frame.seq <= tomb.highest) {   // replay of an evicted session
                    if (refusalNoticed.add(frame.session)) refusals += ("raw frame ${frame.session}#${frame.seq} refused: it replays an already-recorded frame session")
                    return
                }
            }
            if (!window(frame.session).markSeen(frame.seq)) return
            buffer += frame
            val t = now()
            val due = lastFlushNanos == null || lastFlushBoot != t.bootId || t.bootNanos - lastFlushNanos!! >= flushMs * 1_000_000
            if (due) flushLocked()
        }
    }

    /** Notices (once per session) for frames refused because of a tombstone of the same connection; drained by the pipeline. */
    suspend fun takeRefusals(): List<String> = mutex.withLock { refusals.toList().also { refusals.clear() } }

    override suspend fun flush() { mutex.withLock { flushLocked() } }

    private suspend fun flushLocked() {
        val s = store()
        if (s != null && buffer.isNotEmpty()) {
            s.appendRawFrames(key, buffer.toList())
            val flushed = buffer.toList()
            buffer.clear()   // frames are on disk now; their sessions become evictable
            flushed.forEach { windows[it.session]?.markPersisted(it.seq) }
        }
        val t = now()
        lastFlushNanos = t.bootNanos
        lastFlushBoot = t.bootId
    }

    /** Flushes and reports whether every frame in [refs] is on disk. */
    suspend fun ensurePersisted(refs: List<RawFrameRef>): Boolean = mutex.withLock {
        flushLocked()
        refs.all { r -> windows[r.session]?.isPersisted(r.seq) == true }
    }

    suspend fun reset() { mutex.withLock { flushLocked(); buffer.clear(); windows.clear(); closedSessions.clear(); evicted.clear(); refusalNoticed.clear(); refusals.clear() } }

    /** The link ended: every frame session seen so far is finished and may be evicted (least recently used first). */
    suspend fun closeSessions() { mutex.withLock { closedSessions.addAll(windows.keys); trim(); connection++ } }

    internal fun retainedSeqCount(): Int = windows.values.sumOf { it.retained() }

    private fun window(session: String): SeqWindow {
        val existing = windows.remove(session)
        if (existing != null) { windows[session] = existing; closedSessions.remove(session); return existing }   // touch: most recent
        val w = SeqWindow(windowFrames)
        windows[session] = w
        trim(keep = session)
        return w
    }

    /**
     * Evicts least-recently-used sessions beyond [maxSessions], but never one with frames in [buffer] and (below
     * [hardMaxSessions]) never one that is still open: its window is the only thing preventing a replayed frame from
     * being recorded twice and holding the persisted flags that [ensurePersisted] relies on. An evicted session
     * leaves a tombstone so a late replay is refused rather than accepted into a fresh window.
     */
    private fun trim(keep: String? = null) {
        if (windows.size <= maxSessions) return
        val buffered = buffer.mapTo(HashSet()) { it.session }
        for (pass in 0..1) {
            val it = windows.entries.iterator()
            while (windows.size > (if (pass == 0) maxSessions else hardMaxSessions) && it.hasNext()) {
                val (id, w) = it.next()
                if (id in buffered || id == keep) continue
                if (pass == 0 && id !in closedSessions) continue
                evicted[id] = Tombstone(w.highest(), connection)
                closedSessions.remove(id)
                it.remove()
            }
        }
        while (evicted.size > MAX_TOMBSTONES) evicted.remove(evicted.keys.first())
    }

    /**
     * Sequence numbers of one frame session within a sliding window below the highest seen number. A number older
     * than the window counts as a duplicate (never re-recorded) and as NOT persisted (fails closed: I-2 is never
     * weakened, a reading citing such an old frame is dropped with a notice).
     */
    private class SeqWindow(private val size: Int) {
        private var max = Long.MIN_VALUE
        private val seen = HashSet<Long>()
        private val persisted = HashSet<Long>()

        fun markSeen(seq: Long): Boolean {
            if (max != Long.MIN_VALUE && seq <= max - size) return false
            if (!seen.add(seq)) return false
            if (seq > max) max = seq
            if (seen.size > 2 * size) prune()
            return true
        }

        fun highest(): Long = max
        fun retained(): Int = seen.size
        fun markPersisted(seq: Long) { persisted += seq }
        fun isPersisted(seq: Long) = seq in persisted

        private fun prune() {
            val floor = max - size
            seen.removeAll { it <= floor }
            persisted.removeAll { it <= floor }
        }
    }

    companion object { const val DEFAULT_WINDOW = 32_768; const val MAX_TOMBSTONES = 1_024 }
}

/** One connected instrument with its collectors, live value, declared jaw mode and stable-reading state. */
internal class InstrumentRuntime(
    val offer: InstrumentOffer,
    val instrument: Instrument,
    val recorder: SessionRecorder,
) {
    val jobs = ArrayList<Job>()
    var live: LiveSample? = null
    /** [live] came over the connection that stands now. A value from before a loss is not offered again when the link comes back. */
    var liveIsCurrent: Boolean = false
    val currentLive: LiveSample? get() = live.takeIf { liveIsCurrent }
    var declaredJaw: ContactMode? = null
    var link: LinkState = LinkState.Idle
    var battery: Int? = null
    var detector: StableReadingDetector? = null
    var detectorStep: Double = 0.0
    var stable: StableState = StableState()
    /** The user was already told that this instrument streams a non-length value (one Notice per connection). */
    var warnedNonLength = false
    val recentFrames = ArrayDeque<Pair<Long, List<RawFrameRef>>>()

    val simulated: Boolean get() = instrument.transportKind == TransportKind.SIMULATED || instrument.driver.driverId == "sim"
    val streams: Boolean get() = InstrumentCapability.LIVE_STREAM in instrument.capabilities
}

internal class LiveSample(
    val value: Decimal?, val display: DisplayFormat?, val resolution: Quantity?, val mode: MeasureMode?,
    val at: ClockStamp, val frames: List<RawFrameRef>, val kind: ReadingKind, val valid: Boolean,
    /** Dimension of [value] (null when the instrument reported no value). Only LENGTH may become a capture. */
    val dimension: Dimension? = null,
    /** What the decoder took for granted for this value. */
    val assumptions: List<String> = emptyList(),
)

/** What the pipeline needs from the session (all calls happen under the session lock). */
internal interface PipelineHost {
    val options: SessionOptions
    val hasOpenProject: Boolean
    fun notice(level: NoticeLevel, text: String)
    /** Tells the user that a reading arrived with no project open and was not stored. */
    fun unusedReading(text: String)
    /** Called for every instrument reading that is a capture candidate. */
    suspend fun ingest(incoming: IncomingReading)
    /** Plausibility of a streaming value against the active item (S8). */
    fun plausibleLive(valueMm: Double): Boolean
    fun publish()
}

/**
 * Instrument events to capture candidates (ARCHITECTURE 7.5). It owns the live values and the stable-reading rule;
 * the association, confirmation and writes belong to the session. Raw frames are recorded here before anything is
 * decoded into a capture; a reading whose frames are not on disk is dropped with a notice, never stored (I-2).
 */
internal class AcquisitionPipeline(private val host: PipelineHost) {

    suspend fun onEvent(rt: InstrumentRuntime, e: AcquisitionEvent) {
        when (e) {
            is AcquisitionEvent.Frame -> {
                rt.recorder.append(e.frame)
                for (t in rt.recorder.takeRefusals()) { host.notice(NoticeLevel.WARN, "${rt.offer.label}: $t"); host.publish() }
            }
            is AcquisitionEvent.Link -> {
                rt.link = e.state
                rt.liveIsCurrent = false
                if (e.state is LinkState.Lost || e.state is LinkState.Reconnecting || e.state == LinkState.Closed || e.state == LinkState.Idle) rt.recorder.closeSessions()
                host.publish()
            }
            is AcquisitionEvent.Decoded -> onDecoded(rt, e)
        }
    }

    private suspend fun onDecoded(rt: InstrumentRuntime, e: AcquisitionEvent.Decoded) {
        when (val d = e.event) {
            is DecodedEvent.Reading -> onReading(rt, d)
            is DecodedEvent.Status -> { d.battery?.let { rt.battery = it }; host.publish() }
            is DecodedEvent.Diagnostic -> if (d.level != DiagLevel.INFO) {
                host.notice(if (d.level == DiagLevel.ERROR) NoticeLevel.ERROR else NoticeLevel.WARN, "${rt.offer.label}: ${d.message}")
                host.publish()
            }
            else -> {}
        }
    }

    private suspend fun onReading(rt: InstrumentRuntime, r: DecodedEvent.Reading) {
        val exact = (r.value?.magnitude as? Magnitude.Exact)?.d
        val sample = LiveSample(exact, r.display, r.resolution, r.mode, r.at, r.frames, r.kind, r.valid, r.value?.dimension, r.assumptions)
        if (r.kind == ReadingKind.LIVE) {
            rt.live = sample; rt.liveIsCurrent = true
            val dim = r.value?.dimension
            if (dim != null && dim != Dimension.LENGTH) {
                // An angle (or other non-length) stream must never reach the length-only stable-reading rule or a capture.
                if (!rt.warnedNonLength && host.hasOpenProject) {
                    rt.warnedNonLength = true
                    host.notice(NoticeLevel.WARN, "${rt.offer.label}: the live value is not a length (${dim.name.lowercase()}); it is shown but not captured")
                }
                host.publish()
                return
            }
            host.publish()
            if (host.hasOpenProject && host.options.autoStableCapture && rt.streams) feedStable(rt, r, sample)
            return
        }
        rt.live = sample; rt.liveIsCurrent = true
        if (!host.hasOpenProject) {
            // Nothing is stored and no project is made for it; the user must not believe it was kept.
            // Short, and the point first: Android shows two lines of it.
            val what = if (r.valid && exact != null) ": $exact" + if (r.value?.dimension == Dimension.LENGTH) " mm" else "" else ""
            host.unusedReading("Reading not saved, no project is open$what")
            host.publish(); return
        }
        if (!r.valid || r.value == null) { host.notice(NoticeLevel.WARN, "${rt.offer.label}: the instrument reported no valid reading"); host.publish(); return }
        if (exact == null || r.value!!.dimension != io.github.bearyjd.metrologie.core.model.Dimension.LENGTH) {
            host.notice(NoticeLevel.WARN, "${rt.offer.label}: only exact length readings are captured; ignored (kept in the raw log)")
            host.publish(); return
        }
        val method = when {
            r.kind == ReadingKind.TYPED -> CaptureMethod.MANUAL_ENTRY
            rt.instrument.transportKind == TransportKind.BLE_HID_KEYS || rt.instrument.driver.protocolId.startsWith("hid") -> CaptureMethod.HID_WEDGE
            r.kind == ReadingKind.TRIGGERED -> CaptureMethod.APP_TRIGGER
            else -> CaptureMethod.BUTTON_ON_INSTRUMENT
        }
        deliver(rt, IncomingReading(rt, exact, method, r.at, r.frames, r.rawText, r.display, r.resolution, r.mode, r.assumptions, null))
    }

    /** I-2: the frames must be on disk before the measurement that cites them. */
    private suspend fun deliver(rt: InstrumentRuntime, inc: IncomingReading) {
        if (inc.frames.isNotEmpty() && !rt.recorder.ensurePersisted(inc.frames)) {
            host.notice(NoticeLevel.ERROR, "${rt.offer.label}: reading dropped because its raw frame was not recorded")
            host.publish(); return
        }
        host.ingest(inc)
    }

    // ---- stable-reading rule (streaming drivers only; GUIDED_METROLOGY 5.1)

    private suspend fun feedStable(rt: InstrumentRuntime, r: DecodedEvent.Reading, s: LiveSample) {
        val p = host.options.stable
        val step = (r.resolution?.magnitude?.asDouble ?: 0.01).takeIf { it > 0.0 } ?: 0.01
        if (rt.detector == null || rt.detectorStep != step) {
            // A first detector keeps what [requireMove] set before it existed; a changed resolution starts afresh.
            if (rt.detector != null) rt.stable = StableState()
            rt.detector = StableReadingDetector(p, step); rt.detectorStep = step
        }
        val sample = StableSample.of(r) ?: return
        rt.recentFrames.addLast(r.at.bootNanos to r.frames)
        val horizon = r.at.bootNanos - 2 * p.windowNanos
        while (rt.recentFrames.isNotEmpty() && rt.recentFrames.first().first < horizon) rt.recentFrames.removeFirst()
        val plausible = sample.mm?.let { host.plausibleLive(it) } ?: true
        val out = rt.detector!!.onSample(rt.stable, sample, StableContext(plausible = plausible, dimension = r.value?.dimension ?: Dimension.LENGTH))
        rt.stable = out.state
        when (val o = out.output) {
            is StableOutput.Captured -> {
                val exact = o.exact ?: return
                val frames = rt.recentFrames.filter { it.first >= o.timeNanos - p.windowNanos }.flatMap { it.second }.distinct()
                val note = "stable-reading rule ${o.parameters.ruleVersion}: W=${o.parameters.windowNanos / 1_000_000} ms, k=${o.parameters.kCounts}, " +
                    "nMin=${o.parameters.nMin}, R=${o.parameters.rearmMm} mm, ${o.samplesInWindow} samples, median ${o.medianMm} mm" +
                    (o.modeNote?.let { "; $it" } ?: "")
                deliver(rt, IncomingReading(rt, exact, CaptureMethod.STREAM_STABLE_AUTO, r.at, frames, null, s.display, s.resolution, o.mode, r.assumptions, note))
            }
            is StableOutput.Discarded -> { host.notice(NoticeLevel.INFO, "${rt.offer.label}: ${o.mm} mm is stable but implausible; not captured (kept in the raw log)"); host.publish() }
            null -> {}
        }
    }

    /** The jaws may still rest on something that is not the part: a streamed value counts again only after it has moved (S5). */
    fun requireMove(runtimes: Collection<InstrumentRuntime>) {
        for (rt in runtimes) {
            val mm = rt.live?.takeIf { it.valid && it.dimension == Dimension.LENGTH }?.value?.asDouble ?: continue
            rt.stable = rt.stable.copy(armed = false, lastCaptured = mm)
        }
    }

    /** Active item changed: every detector re-arms (S5). */
    fun itemChanged(runtimes: Collection<InstrumentRuntime>) {
        for (rt in runtimes) { val d = rt.detector; if (d != null) rt.stable = d.onItemChanged(rt.stable) }
    }
}
