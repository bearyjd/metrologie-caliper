package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.api.bytes

/** Result of parsing one 13-nibble Digimatic frame. */
sealed interface DigimaticParse {
    data class Ok(val value: Decimal, val unit: TextUnit, val decimals: Int, val unitNibble: Int) : DigimaticParse
    data class Bad(val reason: String) : DigimaticParse
}

/**
 * Mitutoyo Digimatic SPC 13-nibble frame (BLUETOOTH_PROTOCOLS section 3.2). Nibbles 0-3 are `F`, nibble 4 is the sign
 * (0 positive, 8 negative), nibbles 5-10 six BCD digits (most significant first), nibble 11 the number of decimals,
 * nibble 12 the unit (0 mm, non-zero inch).
 *
 * DOCUMENTED but UNVERIFIED on hardware: the layout agrees between two open-source readers, bit/nibble order and
 * logic levels were never checked against a Mitutoyo instrument, and the meaning of unit nibble values other than 0
 * is unknown. Nibble frames come from our own ESP32 adapter (F3 family), which clocks the nibbles in.
 */
object Digimatic {
    const val CHANNEL = "digimatic:nibbles"
    const val NIBBLES = 13

    fun parse(n: IntArray): DigimaticParse {
        if (n.size != NIBBLES) return DigimaticParse.Bad("expected 13 nibbles, got ${n.size}")
        if (n.any { it !in 0..15 }) return DigimaticParse.Bad("nibble out of range 0..15")
        if ((0..3).any { n[it] != 0xF }) return DigimaticParse.Bad("header nibbles 0-3 are not all F")
        val neg = when (n[4]) { 0 -> false; 8 -> true; else -> return DigimaticParse.Bad("sign nibble ${n[4]} is neither 0 nor 8") }
        var digits = 0L
        for (i in 5..10) {
            if (n[i] > 9) return DigimaticParse.Bad("nibble $i (${n[i]}) is not a BCD digit")
            digits = digits * 10 + n[i]
        }
        val dec = n[11]
        if (dec > 6) return DigimaticParse.Bad("decimal-places nibble $dec exceeds 6 digits")
        val unit = if (n[12] == 0) TextUnit.MM else TextUnit.INCH
        return DigimaticParse.Ok(Decimal(if (neg) -digits else digits, dec), unit, dec, n[12])
    }
}

/**
 * Decoder over nibble frames: channel `digimatic:nibbles`, payload 13 bytes, one nibble (0..15) per byte, nibble 0
 * first. Readings are request-driven (kind TRIGGERED).
 */
class DigimaticDecoder : ProtocolDecoder<Unit> {
    override val protocolId = "digimatic.spc/1"
    override val version = "0.1.0"
    override fun initialState() = Unit

    override fun decode(state: Unit, frame: RawFrame): Decoded<Unit> {
        val b = frame.bytes
        if (frame.channel != Digimatic.CHANNEL) return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.INFO, "unhandled channel ${frame.channel}", frame.ref)))
        val nibbles = IntArray(b.size) { b[it].toInt() and 0xFF }
        return when (val p = Digimatic.parse(nibbles)) {
            is DigimaticParse.Bad -> Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "digimatic: ${p.reason}", frame.ref)))
            is DigimaticParse.Ok -> {
                val c = Units.canonical(p.value, p.unit, p.decimals)
                    ?: return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.WARN, "digimatic value out of range", frame.ref)))
                val a = buildList {
                    if (p.unitNibble > 1) add("unit nibble ${p.unitNibble} treated as inch (meaning beyond 0 = mm is unverified)")
                    add("digimatic layout UNVERIFIED on hardware")
                }
                Decoded(state, listOf(DecodedEvent.Reading(ReadingKind.TRIGGERED, c.first, true, c.second, null, null, frame.bytesHex, frame.stamp, listOf(frame.ref), a)))
            }
        }
    }
}

/**
 * Manual entry: typed text goes through the same parser as the HID wedge. Typed values are not instrument readings;
 * the session layer stores them with provenance MANUAL_ENTRY and normally no raw frame, so this "decoder" mainly
 * exists for symmetry, validation and tests ([parse] is the useful entry point).
 */
class ManualEntryDecoder(private val defaultUnit: TextUnit = TextUnit.MM) : ProtocolDecoder<Unit> {
    override val protocolId = "manual.entry/1"
    override val version = "0.1.0"
    override fun initialState() = Unit

    override fun decode(state: Unit, frame: RawFrame): Decoded<Unit> {
        if (frame.channel != CHANNEL || frame.kind != FrameKind.READ_RESPONSE) {
            return Decoded(state, listOf(DecodedEvent.Diagnostic(DiagLevel.INFO, "unhandled channel ${frame.channel}", frame.ref)))
        }
        return Decoded(state, listOf(parse(frame.bytes.decodeToString(), frame.stamp, defaultUnit, frame)))
    }

    companion object {
        const val CHANNEL = "manual:text"

        /** Reading (kind TYPED) or a diagnostic. [frame] is optional because typed values normally have no raw frame. */
        fun parse(text: String, at: ClockStamp, defaultUnit: TextUnit = TextUnit.MM, frame: RawFrame? = null): DecodedEvent =
            when (val r = NumericText.parse(text)) {
                is NumberParse.Fail -> DecodedEvent.Diagnostic(DiagLevel.WARN, "manual entry '${text.take(40)}': ${r.reason}", frame?.ref)
                is NumberParse.Ok -> {
                    val a = ArrayList<String>()
                    val unit = r.number.unit ?: run { a += "unit assumed ${defaultUnit.label}"; defaultUnit }
                    val c = Units.canonical(r.number.value, unit, r.number.decimals)
                    if (c == null) DecodedEvent.Diagnostic(DiagLevel.WARN, "manual entry out of range", frame?.ref)
                    else DecodedEvent.Reading(ReadingKind.TYPED, c.first, true, c.second, null, null, text, at, listOfNotNull(frame?.ref), a)
                }
            }
    }
}
