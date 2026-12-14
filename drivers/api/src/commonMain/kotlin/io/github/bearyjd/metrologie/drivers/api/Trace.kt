package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What a frame may be in a shareable trace. */
enum class TraceRole {
    /** Not known to be free of identifiers: never exported. */
    EXCLUDED,

    /** Carries input the decoder turns into readings. */
    READING,

    /** Configuration the decoder needs to interpret later readings; the latest one is carried into a new trace. */
    STATE,
}

/** Protocol knowledge about which frames are safe and useful to publish. */
fun interface TracePolicy {
    fun role(frame: RawFrame): TraceRole
}

data class TraceState(
    val recording: Boolean = false,
    /** The size cap was reached, which ended the recording. */
    val full: Boolean = false,
    internal val source: InstrumentId? = null,
    internal val since: Long = 0,
    internal val captured: List<RawFrame> = emptyList(),
    internal val identifiers: Set<String> = emptySet(),
    internal val excluded: Int = 0,
    /** Latest [TraceRole.STATE] frame per device and channel, kept whether or not a recording is running. */
    internal val configuration: Map<Pair<InstrumentId?, String>, RawFrame> = emptyMap(),
) {
    val frameCount: Int get() = captured.size
}

/** What a trace file contains; [leftOut] counts recorded frames withheld as unclassified or as holding an identifier. */
data class TraceExport(val frames: List<RawFrame>, val leftOut: Int)

/**
 * In-memory recorder of one instrument's raw frames, for a trace that can be committed as a test fixture. Thread safe.
 *
 * Only frames the [policy] classifies are kept, and only those received since the recording started (configuration
 * excepted, see [TraceRole.STATE]). Key release payloads are cleared. [export] replaces device id, session, sequence
 * numbers and clocks (times count from the first frame), keeps only the key metadata the decoder reads, and withholds
 * frames whose payload bytes contain an identifier the caller named. An identifier nobody named cannot be found: the
 * content must be shown before sharing.
 */
class TraceRecorder(private val policy: TracePolicy, private val maxFrames: Int = MAX_FRAMES) {
    private val mutable = MutableStateFlow(TraceState())
    val state: StateFlow<TraceState> = mutable.asStateFlow()

    /** Discards any earlier trace and records frames of [source] received from [sinceNanos] (monotonic) on. */
    fun start(source: InstrumentId, sinceNanos: Long) = mutable.update { s ->
        val seed = s.configuration.values.filter { it.deviceId == source }.sortedBy { it.stamp.bootNanos }
        TraceState(
            recording = true, source = source, since = sinceNanos, captured = seed.map { it.receivedFrom(sinceNanos) },
            identifiers = s.identifiers, configuration = s.configuration,
        )
    }

    fun stop() = mutable.update { it.copy(recording = false) }

    /** [identifiers] are the source's address, name, serial: whatever must not appear in the file. */
    fun record(frame: RawFrame, identifiers: List<String> = emptyList()) {
        val role = policy.role(frame)
        mutable.update { s ->
            var next = s
            if (role == TraceRole.STATE) {
                next = next.copy(
                    configuration = next.configuration + ((frame.deviceId to frame.channel) to frame),
                    identifiers = next.identifiers + identifiers,
                )
            }
            val late = role != TraceRole.STATE && frame.stamp.bootNanos < s.since
            if (!s.recording || frame.deviceId != s.source || late || isStrayRelease(s.captured, frame)) return@update next
            if (role == TraceRole.EXCLUDED) return@update next.copy(excluded = next.excluded + 1)
            val kept = if (frame.kind == FrameKind.KEY_UP) frame.copy(bytesHex = "") else frame
            val captured = s.captured + kept.receivedFrom(s.since)
            val full = captured.size >= maxFrames
            next.copy(recording = !full, full = full, captured = captured, identifiers = next.identifiers + identifiers)
        }
    }

    /** Configuration read before the recording began counts as received at its start. */
    private fun RawFrame.receivedFrom(since: Long) =
        if (stamp.bootNanos >= since) this else copy(stamp = stamp.copy(bootNanos = since))

    /** A key that was already down when recording began: its press is not in the trace, so neither is its release. */
    private fun isStrayRelease(captured: List<RawFrame>, frame: RawFrame) =
        frame.kind == FrameKind.KEY_UP && captured.none { it.kind == FrameKind.KEY_DOWN && it.meta["code"] == frame.meta["code"] }

    fun export(): TraceExport {
        val s = mutable.value
        val withheld = framesContaining(s.captured, s.identifiers.flatMap(::needles))
        val kept = s.captured.filterIndexed { i, _ -> i !in withheld }
        val origin = kept.firstOrNull()?.stamp?.bootNanos ?: 0
        val frames = kept.mapIndexed { i, f ->
            val t = f.stamp.bootNanos - origin
            RawFrame(
                NEUTRAL_ID, SESSION, i + 1L, f.channel, f.kind, f.bytesHex,
                ClockStamp(SESSION, t, Instant.fromEpochMilliseconds(t / 1_000_000)), f.meta.filterKeys { it in KEPT_META },
            )
        }
        return TraceExport(frames, s.excluded + withheld.size)
    }

    /** JSON Lines readable by [RawFrameJsonl.decodeAll]. */
    fun toJsonl(): String = RawFrameJsonl.encodeAll(export().frames)

    /**
     * Indices of frames holding part of a needle. Payloads are joined in receive order, both across the whole trace and
     * per channel, so an identifier split over several frames is found too.
     */
    private fun framesContaining(frames: List<RawFrame>, needles: List<ByteArray>): Set<Int> {
        val hit = HashSet<Int>()
        val perChannel = frames.indices.groupBy { frames[it].channel }.values
        for (indices in perChannel + listOf(frames.indices.toList())) {
            val joined = ArrayList<Byte>()
            val owner = ArrayList<Int>()
            for (i in indices) for (b in frames[i].bytes) { joined += lower(b); owner += i }
            for (n in needles) {
                for (start in 0..joined.size - n.size) {
                    if (n.indices.all { joined[start + it] == n[it] }) n.indices.forEach { hit += owner[start + it] }
                }
            }
        }
        return hit
    }

    /** The byte forms under which [identifier] could be sent, ASCII case folded. */
    private fun needles(identifier: String): List<ByteArray> {
        if (identifier.length < MIN_IDENTIFIER) return emptyList()
        val forms = mutableListOf(identifier.encodeToByteArray())
        if (ADDRESS.matches(identifier)) {
            val digits = identifier.filter { it != ':' }
            val raw = Hex.decode(digits.lowercase())!!
            forms += listOf(digits.encodeToByteArray(), identifier.replace(':', '-').encodeToByteArray(), raw, raw.reversedArray())
        }
        return forms.map { n -> ByteArray(n.size) { lower(n[it]) } }
    }

    private fun lower(b: Byte): Byte = if (b in 'A'.code.toByte()..'Z'.code.toByte()) (b + 32).toByte() else b

    companion object {
        /** About 350 keyboard readings (some 14 key events each). */
        const val MAX_FRAMES = 5_000
        val NEUTRAL_ID = InstrumentId("trace-instrument")
        private const val SESSION = "trace"

        /** Shorter strings would match ordinary readings. */
        private const val MIN_IDENTIFIER = 4
        private val ADDRESS = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
        private val KEPT_META = setOf("key", "code", "scan")
    }
}
