package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.api.bytes

/** Classification of a hardware key, made by the platform sink (the parser itself is KeyEvent-agnostic). */
enum class KeyKind {
    /** A printable character; [KeyInput.char] is set. */
    CHAR,
    ENTER,
    TAB,

    /** The `F24` prefix some iGaging units type before a reading (BLUETOOTH_PROTOCOLS section 4; scan code 194 is a HYPOTHESIS). */
    F24,

    /** Shift, Ctrl, Alt, Caps Lock, Fn... noise that must neither terminate nor extend a burst. */
    MODIFIER,

    /** Anything else (navigation, media, unknown). Ignored as noise. */
    OTHER,
}

/**
 * One key event, independent of `android.view.KeyEvent`. [timeNanos] is monotonic (elapsedRealtimeNanos);
 * [source] optionally links the raw frame this key was recorded as.
 */
data class KeyInput(
    val kind: KeyKind,
    val char: Char? = null,
    val timeNanos: Long,
    val rawCode: Int = 0,
    val scanCode: Int = 0,
    val device: String? = null,
    val down: Boolean = true,
    val source: RawFrameRef? = null,
) {
    /** Recorded form of a key: channel `hid:key`, payload UTF-8 of the char (empty for control keys). */
    fun toRawFrame(session: String, seq: Long, deviceId: InstrumentId?, stamp: ClockStamp): RawFrame = RawFrame(
        deviceId, session, seq, HidWedge.CHANNEL, if (down) FrameKind.KEY_DOWN else FrameKind.KEY_UP,
        Hex.encode((char?.toString() ?: "").encodeToByteArray()), stamp,
        buildMap {
            put("key", kind.name); put("code", rawCode.toString()); put("scan", scanCode.toString())
            if (device != null) put("dev", device)
        },
    )

    companion object {
        /** Inverse of [toRawFrame]; null when the frame is not a key frame or its metadata is unusable. */
        fun fromFrame(f: RawFrame): KeyInput? {
            if (f.channel != HidWedge.CHANNEL) return null
            if (f.kind != FrameKind.KEY_DOWN && f.kind != FrameKind.KEY_UP) return null
            val kind = f.meta["key"]?.let { n -> KeyKind.entries.firstOrNull { it.name == n } } ?: return null
            val text = f.bytes.decodeToString()
            // A release may have no payload (traces clear it); a character press without one is unusable.
            val ch = if (kind == KeyKind.CHAR) text.firstOrNull() else null
            if (kind == KeyKind.CHAR && ch == null && f.kind == FrameKind.KEY_DOWN) return null
            return KeyInput(
                kind, ch, f.stamp.bootNanos, f.meta["code"]?.toIntOrNull() ?: 0, f.meta["scan"]?.toIntOrNull() ?: 0,
                f.meta["dev"], f.kind == FrameKind.KEY_DOWN, f.ref,
            )
        }
    }
}

object HidWedge {
    const val CHANNEL = "hid:key"
    const val PROTOCOL_ID = "hid.wedge/1"
    const val SILENCE_NANOS = 400_000_000L
}

enum class Terminator { ENTER, TAB, SILENCE, NEW_PREFIX, OVERFLOW }

/** One assembled key burst: the typed text and when it began (the first key, which approximates the button press). */
data class Burst(
    val text: String,
    val firstNanos: Long,
    val lastNanos: Long,
    val sawF24: Boolean,
    val terminator: Terminator,
    val refs: List<RawFrameRef>,
    /** Started shortly after a burst that ran out without a terminator. */
    val tail: Boolean = false,
)

data class WedgeConfig(
    /** 400 ms silence ends a burst (the Blind-Calipers pattern, BLUETOOTH_PROTOCOLS section 4). */
    val silenceNanos: Long = HidWedge.SILENCE_NANOS,
    val maxLength: Int = 64,
    /** Characters to treat as a minus sign (BLE keyboards that print `'` or `/` for `-`; unverified workaround). */
    val altMinus: Set<Char> = emptySet(),
    /** Unit assumed when the burst has none (HID has no in-band unit). */
    val defaultUnit: TextUnit = TextUnit.MM,
    /**
     * A burst without a unit and with more fraction digits than this is NOT assumed to be millimetres. Observed on the GemRed
     * caliper (docs/results/2026-12-11-gemred-hid.md): mm sends 2 decimals, inch mode sends 4 and no unit, so assuming mm would
     * record 3.9370 in as 3.9370 mm. It also refuses unit-less 0.001 mm instruments; none is supported yet.
     */
    val maxUnitlessMmDecimals: Int = 2,
    /** A burst starting this soon after a cut-off one may be its tail (`10` + pause + `0.00`), so it is refused too. */
    val tailNanos: Long = 2_000_000_000,
    /** Record a unit-less burst only when it ended with Enter/Tab (or began with F24). Set false only for a device that sends neither. */
    val requireTerminator: Boolean = true,
)

data class WedgeState(
    val active: Boolean = false,
    val text: String = "",
    val firstNanos: Long = 0,
    val lastNanos: Long = 0,
    val sawF24: Boolean = false,
    val refs: List<RawFrameRef> = emptyList(),
    /** Last key time of the most recent burst that was cut off (no Enter/Tab, no F24), or null. */
    val cutOffNanos: Long? = null,
    /** This burst started within [WedgeConfig.tailNanos] of a cut-off one. */
    val tail: Boolean = false,
)

data class WedgeStep(val state: WedgeState, val bursts: List<Burst> = emptyList())

/**
 * Pure key-event assembler. Handles `F24 space value`, Enter/Tab terminators, 400 ms silence, noise keys, and
 * overlong input. Time is only compared through [KeyInput.timeNanos], so replay is deterministic.
 */
object WedgeParser {
    fun feed(state: WedgeState, key: KeyInput, config: WedgeConfig = WedgeConfig()): WedgeStep {
        if (!key.down) return WedgeStep(state)
        if (key.kind == KeyKind.MODIFIER || key.kind == KeyKind.OTHER) return WedgeStep(state)
        val bursts = ArrayList<Burst>()
        var s = state
        if (s.active && key.timeNanos - s.lastNanos >= config.silenceNanos) {
            flush(s, Terminator.SILENCE)?.let { bursts += it }
            s = after(s)
        }
        fun isTail() = s.cutOffNanos?.let { key.timeNanos - it < config.tailNanos } == true
        val refs = key.source
        when (key.kind) {
            KeyKind.F24 -> {
                if (s.active) flush(s, Terminator.NEW_PREFIX)?.let { bursts += it }
                s = WedgeState(true, "", key.timeNanos, key.timeNanos, true, listOfNotNull(refs))
            }
            KeyKind.ENTER, KeyKind.TAB -> {
                flush(s, if (key.kind == KeyKind.ENTER) Terminator.ENTER else Terminator.TAB, key.source)?.let { bursts += it }
                // A properly terminated burst ends the suspicion.
                s = WedgeState()
            }
            KeyKind.CHAR -> {
                val c = key.char
                if (c != null) {
                    if (!s.active) s = WedgeState(true, "", key.timeNanos, key.timeNanos, false, emptyList(), s.cutOffNanos, isTail())
                    val skip = s.sawF24 && s.text.isEmpty() && c == ' '
                    s = s.copy(
                        text = if (skip) s.text else s.text + c, lastNanos = key.timeNanos,
                        refs = s.refs + listOfNotNull(refs),
                    )
                    if (s.text.length > config.maxLength) {
                        flush(s, Terminator.OVERFLOW)?.let { bursts += it }
                        s = after(s)
                    }
                }
            }
            else -> {}
        }
        return WedgeStep(s, bursts)
    }

    /** Silence check without a key; call from a timer. */
    fun tick(state: WedgeState, nowNanos: Long, config: WedgeConfig = WedgeConfig()): WedgeStep {
        if (!state.active || nowNanos - state.lastNanos < config.silenceNanos) return WedgeStep(state)
        return WedgeStep(after(state), listOfNotNull(flush(state, Terminator.SILENCE)))
    }

    /** Idle state after a burst that ran out without a terminator. */
    private fun after(s: WedgeState) = WedgeState(cutOffNanos = if (s.sawF24) null else s.lastNanos)

    private fun flush(s: WedgeState, t: Terminator, extra: RawFrameRef? = null): Burst? {
        if (!s.active || s.text.isBlank()) return null
        return Burst(s.text, s.firstNanos, s.lastNanos, s.sawF24, t, s.refs + listOfNotNull(extra), s.tail)
    }
}

data class WedgeDecoderState(val wedge: WedgeState = WedgeState(), val firstStamp: ClockStamp? = null)

/**
 * Decoder over recorded key frames. Always user-confirmed downstream (HID_WEDGE). One reading per burst; its time
 * is the arrival of the **first** key of the burst (GUIDED_METROLOGY section 5.4). Text that does not parse
 * (for example AZERTY digits `&e"`) becomes a diagnostic carrying the raw text.
 */
class HidWedgeDecoder(private val config: WedgeConfig = WedgeConfig()) : ProtocolDecoder<WedgeDecoderState> {
    override val protocolId = HidWedge.PROTOCOL_ID
    override val version = "0.1.0"
    override fun initialState() = WedgeDecoderState()

    override fun decode(state: WedgeDecoderState, frame: RawFrame): Decoded<WedgeDecoderState> {
        val key = KeyInput.fromFrame(frame)
            ?: return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "not a usable key frame (${frame.channel}, ${frame.kind})", frame.ref)))
        val step = WedgeParser.feed(state.wedge, key, config)
        // The stamp of the burst start is kept across frames and replaced when this key opens a new burst.
        val old = state.wedge
        val newFirst = when {
            !step.state.active -> null
            old.active && step.state.firstNanos == old.firstNanos -> state.firstStamp ?: frame.stamp
            else -> frame.stamp
        }
        return Decoded(WedgeDecoderState(step.state, newFirst), step.bursts.map { toEvent(it, state.firstStamp ?: frame.stamp) })
    }

    override fun tick(state: WedgeDecoderState, now: ClockStamp): Decoded<WedgeDecoderState> {
        val first = state.firstStamp ?: return Decoded(state)
        if (first.bootId != now.bootId) return Decoded(state)
        val step = WedgeParser.tick(state.wedge, now.bootNanos, config)
        if (step.bursts.isEmpty()) return Decoded(state)
        return Decoded(WedgeDecoderState(step.state, null), step.bursts.map { toEvent(it, first) })
    }

    private fun toEvent(b: Burst, firstStamp: ClockStamp): DecodedEvent {
        val ref = b.refs.firstOrNull()
        return when (val r = NumericText.parse(b.text, config.altMinus)) {
            is NumberParse.Fail -> DecodedEvent.Diagnostic(DiagLevel.WARN, "key burst '${b.text.take(40)}' (${b.terminator}): ${r.reason}", ref)
            is NumberParse.Ok -> {
                // The caliper ends every reading with Enter. A unit-less burst that ran out instead may be a fragment (F24 devices,
                // which mark the start of a reading, are exempt).
                if (config.requireTerminator && r.number.unit == null && !b.sawF24 && (b.terminator == Terminator.SILENCE || b.terminator == Terminator.OVERFLOW || b.tail)) {
                    return DecodedEvent.Diagnostic(DiagLevel.WARN, "'${b.text.take(40)}' arrived incomplete (no Enter, or right after a cut-off one). Not recorded: press again.", ref)
                }
                if (r.number.unit == null && !b.sawF24 && config.defaultUnit == TextUnit.MM && r.number.decimals == 0) {
                    return DecodedEvent.Diagnostic(DiagLevel.WARN, "'${b.text.take(40)}' has no decimal point. Not recorded: press again.", ref)
                }
                if (r.number.unit == null && config.defaultUnit == TextUnit.MM && r.number.decimals > config.maxUnitlessMmDecimals) {
                    return DecodedEvent.Diagnostic(
                        DiagLevel.WARN,
                        "'${b.text.take(40)}' has no unit and ${r.number.decimals} decimals, which looks like inch mode. Not recorded: switch the caliper to mm and press again.",
                        ref,
                    )
                }
                val assumptions = ArrayList<String>()
                val unit = r.number.unit ?: run { assumptions += "unit assumed ${config.defaultUnit.label} (no in-band unit over HID)"; config.defaultUnit }
                assumptions += "US keyboard layout assumed"
                val c = Units.canonical(r.number.value, unit, r.number.decimals)
                    ?: return DecodedEvent.Diagnostic(DiagLevel.WARN, "key burst value out of range: '${b.text.take(40)}'", ref)
                DecodedEvent.Reading(ReadingKind.BUTTON, c.first, true, c.second, null, null, b.text, firstStamp, b.refs, assumptions)
            }
        }
    }
}
