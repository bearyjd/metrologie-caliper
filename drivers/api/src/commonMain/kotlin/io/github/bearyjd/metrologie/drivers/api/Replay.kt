package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.TransportKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

/** JSON Lines form of recorded sessions (the `raw/` ledger line format of core:model `RawFrame`). */
object RawFrameJsonl {
    private val json = Json { encodeDefaults = true }

    fun encode(frame: RawFrame): String = json.encodeToString(RawFrame.serializer(), frame)
    fun encodeAll(frames: List<RawFrame>): String = frames.joinToString("\n") { encode(it) } + if (frames.isEmpty()) "" else "\n"

    data class Parsed(val frames: List<RawFrame>, val errors: List<String>)

    /** Lenient: malformed lines are reported (1-based line numbers) and skipped; never throws. */
    fun decodeAll(text: String): Parsed {
        val frames = ArrayList<RawFrame>()
        val errors = ArrayList<String>()
        text.lineSequence().forEachIndexed { i, line ->
            if (line.isBlank()) return@forEachIndexed
            try {
                frames += json.decodeFromString(RawFrame.serializer(), line)
            } catch (e: Exception) {
                errors += "line ${i + 1}: ${e.message?.take(120)}"
            }
        }
        return Parsed(frames, errors)
    }
}

enum class ReplayPace {
    /** Emit everything immediately; deterministic and fastest. */
    INSTANT,

    /** Reproduce inter-frame gaps (`stamp.bootNanos` differences) with `delay`; use virtual time in tests. */
    RECORDED,
}

/**
 * Transport that feeds a recorded session to a decoder. Frames are emitted unchanged (original stamps, seq and
 * session), so a replayed run reproduces the original decoded events exactly (replay determinism).
 */
class ReplayTransport(
    private val frames: List<RawFrame>,
    private val pace: ReplayPace = ReplayPace.INSTANT,
    private val snapshot: GattSnapshot? = null,
) : Transport {
    override val kind: TransportKind = TransportKind.REPLAY
    private val state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val link: StateFlow<LinkState> get() = state

    override val inbound: Flow<RawFrame> = flow {
        state.value = LinkState.Ready
        var prev: RawFrame? = null
        for (f in frames) {
            if (pace == ReplayPace.RECORDED) {
                val gap = prev?.let { f.stamp.nanosSince(it.stamp) }
                if (gap != null && gap > 0) delay(gap / 1_000_000)
            }
            prev = f
            emit(f)
        }
        state.value = LinkState.Closed
    }

    override suspend fun open(plan: SetupPlan) { if (state.value == LinkState.Idle) state.value = LinkState.Ready }
    override suspend fun write(channel: ChannelRef, bytes: ByteArray, withResponse: Boolean) {
        throw TransportException("replay transport is read-only")
    }
    override suspend fun read(channel: ChannelRef): ByteArray = throw TransportException("replay transport has no live reads")
    override suspend fun snapshot(): GattSnapshot? = snapshot
    override suspend fun close() { state.value = LinkState.Closed }
}
