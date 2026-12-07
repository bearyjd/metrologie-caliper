package io.github.bearyjd.metrologie.drivers.decoders

import io.github.bearyjd.metrologie.core.model.Decimal
import io.github.bearyjd.metrologie.core.model.Dimension
import io.github.bearyjd.metrologie.core.model.DisplayFormat
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.Magnitude
import io.github.bearyjd.metrologie.core.model.Quantity
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.drivers.api.ChannelRef
import io.github.bearyjd.metrologie.drivers.api.DecodedEvent
import io.github.bearyjd.metrologie.drivers.api.Decoded
import io.github.bearyjd.metrologie.drivers.api.DescriptorRef
import io.github.bearyjd.metrologie.drivers.api.DiagLevel
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.MeasureMode
import io.github.bearyjd.metrologie.drivers.api.ProtocolDecoder
import io.github.bearyjd.metrologie.drivers.api.ReadingKind
import io.github.bearyjd.metrologie.drivers.api.SetupPlan
import io.github.bearyjd.metrologie.drivers.api.Uuids
import io.github.bearyjd.metrologie.drivers.api.bytes
import io.github.bearyjd.metrologie.drivers.api.descriptorChannel
import kotlin.math.PI
import kotlin.math.pow

/** Sylvac UUIDs and advert helpers (BLUETOOTH_PROTOCOLS section 3.1; VERIFIED from vendor README tables, not from the PDFs). */
object Sylvac {
    val SDS_SERVICE = Uuids.sig(0x5000)
    val SDS_MEASUREMENT = Uuids.sig(0x5020)
    val SDS_PARAMETERS = Uuids.sig(0x5021)
    val SMS_SERVICE = Uuids.sylvacSms(0x5000)
    val SMS_DATA = Uuids.sylvacSms(0x5010)
    val SMS_REQUEST = Uuids.sylvacSms(0x5012)
    val SMS_RESPONSE = Uuids.sylvacSms(0x5013)
    val BATTERY_SERVICE = Uuids.sig(0x180F)
    val BATTERY_LEVEL = Uuids.sig(0x2A19)
    val DEVICE_INFO_SERVICE = Uuids.sig(0x180A)
    val DIS_MANUFACTURER = Uuids.sig(0x2A29)
    val DIS_MODEL = Uuids.sig(0x2A24)
    val DIS_SERIAL = Uuids.sig(0x2A25)
    val DIS_FIRMWARE = Uuids.sig(0x2A26)

    /** Advertisement name prefixes: `SY` (Sylvac) and `MTY` (OEM-compatible). */
    val NAME_PREFIXES = listOf("SY", "MTY")

    const val UNIT_METRE = 0x2701
    const val UNIT_RADIAN = 0x2720
    const val UNIT_DEGREE = 0x2763

    enum class BtProfile { SIMPLE, PAIR_UNBONDED, PAIR_BONDED, UNKNOWN }

    /** Advertising Flags: 0x06 SIMPLE, 0x05 PAIR not bonded, 0x04 PAIR bonded (not discoverable). */
    fun profileFromFlags(flags: Int?): BtProfile = when (flags) {
        0x06 -> BtProfile.SIMPLE
        0x05 -> BtProfile.PAIR_UNBONDED
        0x04 -> BtProfile.PAIR_BONDED
        else -> BtProfile.UNKNOWN
    }

    /**
     * Live value in the advertisement's service data on 0x5000: int32 LE in **display units x 10^-4** (spec example
     * `E8 23 03 00` = 20.58). Returns an exact [Decimal] in display units, or null for a wrong length / invalid value.
     */
    fun advertValue(bytes: ByteArray): Decimal? {
        if (bytes.size != 4) return null
        val v = int32le(bytes, 0)
        if (v == Int.MAX_VALUE || v == Int.MIN_VALUE) return null
        return Decimal(v.toLong(), 4)
    }

    internal fun int32le(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
}

/** Parameters bitmap (0x5021): bits 15-12 unit, 11-8 resolution, 1-0 mode. Byte order LE is UNVERIFIED. */
data class SdsParameters(
    val bitmap: Int,
    val displayUnit: String?,
    val textUnit: TextUnit?,
    val resolution: Quantity?,
    val displayDecimals: Int?,
    val mode: MeasureMode,
)

data class SylvacState(
    /** Exponent from the 0x2904 Presentation Format descriptor of Measurement; null until read. */
    val exponent: Int? = null,
    val unitCode: Int? = null,
    val params: SdsParameters? = null,
    /** Partial ASCII lines per channel, with the frames that built them. */
    val partial: Map<String, Partial> = emptyMap(),
) {
    data class Partial(val text: String, val refs: List<RawFrameRef>)
}

/**
 * Decoder for Sylvac SDS (live Measurement + Parameters) and SMS (button DataSend, Response), plus Battery and
 * Device Information reads. Pure and replayable; never throws.
 *
 * UNVERIFIED on hardware: everything here follows vendor README tables and the MIT sample. Notification rate,
 * Parameters byte order and the presentation-format layout (byte 1 = exponent, bytes 2-3 LE = unit) are
 * transcribed from BLUETOOTH_PROTOCOLS section 3.1 and have not been exercised against an instrument.
 */
class SylvacSdsDecoder(
    private val subscribeLive: Boolean = true,
    private val subscribeButton: Boolean = true,
    private val readIdentity: Boolean = true,
) : ProtocolDecoder<SylvacState> {
    override val protocolId = "sylvac.sds-sms/1"
    override val version = "0.1.0"

    override fun initialState() = SylvacState()

    override fun setupPlan(gatt: GattSnapshot?): SetupPlan {
        val sds = Sylvac.SDS_SERVICE
        val sms = Sylvac.SMS_SERVICE
        val subscribe = buildList {
            if (subscribeLive) { add(ChannelRef(sds, Sylvac.SDS_MEASUREMENT)); add(ChannelRef(sds, Sylvac.SDS_PARAMETERS)) }
            if (subscribeButton) { add(ChannelRef(sms, Sylvac.SMS_DATA)); add(ChannelRef(sms, Sylvac.SMS_RESPONSE)) }
        }
        return SetupPlan(
            descriptorReads = listOf(DescriptorRef(sds, Sylvac.SDS_MEASUREMENT, Uuids.sig(0x2904))),
            reads = buildList {
                add(ChannelRef(sds, Sylvac.SDS_PARAMETERS))
                if (readIdentity) {
                    listOf(Sylvac.DIS_MANUFACTURER, Sylvac.DIS_MODEL, Sylvac.DIS_SERIAL, Sylvac.DIS_FIRMWARE).forEach { add(ChannelRef(Sylvac.DEVICE_INFO_SERVICE, it)) }
                    add(ChannelRef(Sylvac.BATTERY_SERVICE, Sylvac.BATTERY_LEVEL))
                }
            },
            subscribe = subscribe,
            // Only the first (primary data) subscription is required; Parameters, button data and the response channel
            // may be absent on some firmware and must not abort the session.
            optionalSubscribe = subscribe.drop(1).map { Uuids.normalize(it.characteristic) }.toSet(),
        )
    }

    override fun decode(state: SylvacState, frame: RawFrame): Decoded<SylvacState> = try {
        decodeUnsafe(state, frame)
    } catch (e: Exception) { // belt and braces: decoders never throw
        Decoded(state, listOf(diag(DiagLevel.ERROR, "internal decoder error: ${e::class.simpleName}", frame)))
    }

    private fun decodeUnsafe(state: SylvacState, frame: RawFrame): Decoded<SylvacState> {
        val ch = Uuids.normalize(frame.channel)
        val b = frame.bytes
        if (frame.bytesHex.isNotEmpty() && b.isEmpty()) return Decoded(state, listOf(diag(DiagLevel.WARN, "frame bytes are not valid hex", frame)))
        return when (ch) {
            Sylvac.SDS_MEASUREMENT -> measurement(state, frame, b)
            descriptorChannel(Sylvac.SDS_MEASUREMENT) -> presentation(state, frame, b)
            Sylvac.SDS_PARAMETERS -> parameters(state, frame, b)
            Sylvac.SMS_DATA -> line(state, frame, b, isData = true)
            Sylvac.SMS_RESPONSE -> line(state, frame, b, isData = false)
            Sylvac.BATTERY_LEVEL -> if (b.size == 1 && (b[0].toInt() and 0xFF) <= 100) {
                Decoded(state, listOf(DecodedEvent.Status(battery = b[0].toInt() and 0xFF)))
            } else Decoded(state, listOf(diag(DiagLevel.WARN, "battery level payload not 1 byte 0..100", frame)))
            Sylvac.DIS_MANUFACTURER -> Decoded(state, listOf(DecodedEvent.Identity(manufacturer = text(b))))
            Sylvac.DIS_MODEL -> Decoded(state, listOf(DecodedEvent.Identity(model = text(b))))
            Sylvac.DIS_SERIAL -> Decoded(state, listOf(DecodedEvent.Identity(serial = text(b))))
            Sylvac.DIS_FIRMWARE -> Decoded(state, listOf(DecodedEvent.Identity(firmware = text(b))))
            else -> Decoded(state, listOf(diag(DiagLevel.INFO, "unhandled channel ${frame.channel}", frame)))
        }
    }

    private fun text(b: ByteArray) = b.decodeToString().trim { it.code < 33 }

    private fun diag(level: DiagLevel, msg: String, frame: RawFrame) = DecodedEvent.Diagnostic(level, msg, frame.ref)

    // ---- 0x2904 Presentation Format: [format, exponent(s8), unit lo, unit hi, namespace, desc lo, desc hi]
    private fun presentation(state: SylvacState, frame: RawFrame, b: ByteArray): Decoded<SylvacState> {
        if (b.size < 4) return Decoded(state, listOf(diag(DiagLevel.WARN, "presentation format shorter than 4 bytes (${b.size})", frame)))
        val exp = b[1].toInt() // signed byte
        val unit = (b[2].toInt() and 0xFF) or ((b[3].toInt() and 0xFF) shl 8)
        return Decoded(state.copy(exponent = exp, unitCode = unit))
    }

    // ---- 0x5020 Measurement: int32 LE x 10^exponent in SI units
    private fun measurement(state: SylvacState, frame: RawFrame, b: ByteArray): Decoded<SylvacState> {
        if (b.size != 4) return Decoded(state, listOf(diag(DiagLevel.WARN, "SDS measurement must be 4 bytes, got ${b.size}", frame)))
        val raw = Sylvac.int32le(b, 0)
        val p = state.params
        val assumptions = ArrayList<String>()
        val exp = state.exponent ?: run { assumptions += "exponent assumed -9 (0x2904 not read)"; -9 }
        val unit = state.unitCode ?: run { assumptions += "unit assumed metre (0x2904 not read)"; Sylvac.UNIT_METRE }
        val res = p?.resolution
        val mode = p?.mode
        if (raw == Int.MAX_VALUE || raw == Int.MIN_VALUE) {
            return Decoded(state, listOf(reading(frame, null, false, null, res, mode, assumptions, "invalid sample")))
        }
        val q: Quantity = try {
            when (unit) {
                Sylvac.UNIT_METRE -> Quantity(Magnitude.Exact(Decimal.millimetresFromMetreCount(raw.toLong(), exp)), Dimension.LENGTH)
                Sylvac.UNIT_DEGREE -> Quantity(Magnitude.Exact(scaled(raw.toLong(), exp)), Dimension.ANGLE)
                Sylvac.UNIT_RADIAN -> Quantity(Magnitude.Approx(raw.toDouble() * 10.0.pow(exp) * 180.0 / PI), Dimension.ANGLE)
                else -> return Decoded(state, listOf(diag(DiagLevel.WARN, "unsupported unit code 0x${unit.toString(16)}", frame)))
            }
        } catch (e: IllegalArgumentException) {
            return Decoded(state, listOf(diag(DiagLevel.WARN, "value not representable with exponent $exp", frame)))
        }
        val fmt = p?.let { pp -> pp.displayUnit?.let { u -> pp.displayDecimals?.let { DisplayFormat(u, it) } } }
        return Decoded(state, listOf(reading(frame, q, true, fmt, res, mode, assumptions, null)))
    }

    /** count x 10^exp as an exact Decimal; throws IllegalArgumentException when out of range. */
    private fun scaled(count: Long, exp: Int): Decimal {
        if (exp <= 0) return Decimal(count, -exp)
        var u = count
        repeat(exp) { require(u in Long.MIN_VALUE / 10..Long.MAX_VALUE / 10) { "overflow" }; u *= 10 }
        return Decimal(u, 0)
    }

    private fun reading(
        frame: RawFrame, q: Quantity?, valid: Boolean, fmt: DisplayFormat?, res: Quantity?, mode: MeasureMode?,
        assumptions: List<String>, rawText: String?,
    ) = DecodedEvent.Reading(ReadingKind.LIVE, q, valid, fmt, res, mode, rawText, frame.stamp, listOf(frame.ref), assumptions)

    // ---- 0x5021 Parameters
    private fun parameters(state: SylvacState, frame: RawFrame, b: ByteArray): Decoded<SylvacState> {
        if (b.size != 2) return Decoded(state, listOf(diag(DiagLevel.WARN, "SDS parameters must be 2 bytes, got ${b.size}", frame)))
        val p = parseParameters((b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8))
        val ev = mutableListOf<DecodedEvent>(DecodedEvent.Status(displayUnit = p.displayUnit, resolution = p.resolution, mode = p.mode))
        if (p.displayUnit == null) ev += diag(DiagLevel.WARN, "unknown display unit code ${(p.bitmap shr 12) and 0xF}", frame)
        if (p.displayUnit != null && p.resolution == null) ev += diag(DiagLevel.INFO, "resolution code ${(p.bitmap shr 8) and 0xF} not documented for unit ${p.displayUnit}", frame)
        return Decoded(state.copy(params = p), ev)
    }

    companion object {
        /** Bits 15-12 unit (1 mm, 2 inch, 4 rad, 5 deg, 6 deg-min), 11-8 resolution, 1-0 mode (01 min, 10 max, 11 delta). */
        fun parseParameters(bitmap: Int): SdsParameters {
            val unitCode = (bitmap shr 12) and 0xF
            val resCode = (bitmap shr 8) and 0xF
            val mode = when (bitmap and 3) { 1 -> MeasureMode.MIN; 2 -> MeasureMode.MAX; 3 -> MeasureMode.DELTA; else -> MeasureMode.UNDEFINED }
            fun mm(u: Long, s: Int) = Quantity(Magnitude.Exact(Decimal(u, s)), Dimension.LENGTH)
            return when (unitCode) {
                1 -> SdsParameters(bitmap, "mm", TextUnit.MM, if (resCode in 1..5) mm(1, resCode) else null, if (resCode in 1..5) resCode else null, mode)
                2 -> when (resCode) { // 5 mil = 0.127 mm, 0.5 mil = 0.0127 mm
                    1 -> SdsParameters(bitmap, "in", TextUnit.INCH, mm(127, 3), 3, mode)
                    2 -> SdsParameters(bitmap, "in", TextUnit.INCH, mm(127, 4), 4, mode)
                    else -> SdsParameters(bitmap, "in", TextUnit.INCH, null, null, mode)
                }
                4 -> SdsParameters(bitmap, "rad", null, if (resCode == 2) Quantity(Magnitude.Approx(0.0001 * 180.0 / PI), Dimension.ANGLE) else null, if (resCode == 2) 4 else null, mode)
                5 -> SdsParameters(bitmap, "deg", TextUnit.DEG, if (resCode == 2) Quantity(Magnitude.Exact(Decimal(1, 2)), Dimension.ANGLE) else null, if (resCode == 2) 2 else null, mode)
                6 -> SdsParameters(bitmap, "deg-min", null, null, null, mode)
                else -> SdsParameters(bitmap, null, null, null, null, mode)
            }
        }

        private const val MAX_LINE = 256
    }

    // ---- SMS ASCII lines (CR terminated, up to 20 bytes per chunk)
    private fun line(state: SylvacState, frame: RawFrame, b: ByteArray, isData: Boolean): Decoded<SylvacState> {
        val chan = Uuids.normalize(frame.channel)
        val old = state.partial[chan]
        var buf = (old?.text ?: "") + b.decodeToString()
        var refs = (old?.refs ?: emptyList()) + frame.ref
        val events = ArrayList<DecodedEvent>()
        while (true) {
            val cr = buf.indexOf('\r')
            if (cr < 0) break
            val lineText = buf.substring(0, cr).trim { it == '\n' || it == ' ' }
            buf = buf.substring(cr + 1)
            if (lineText.isNotEmpty()) events += if (isData) dataLine(state, lineText, frame, refs) else DecodedEvent.Response(lineText, refs)
            refs = if (buf.isEmpty()) emptyList() else listOf(frame.ref)
        }
        if (buf.length > MAX_LINE) {
            events += diag(DiagLevel.WARN, "ASCII line over $MAX_LINE bytes without CR; discarded", frame)
            buf = ""; refs = emptyList()
        }
        val partial = if (buf.isEmpty()) state.partial - chan else state.partial + (chan to SylvacState.Partial(buf, refs))
        return Decoded(state.copy(partial = partial), events)
    }

    private fun dataLine(state: SylvacState, text: String, frame: RawFrame, refs: List<RawFrameRef>): DecodedEvent {
        val p = state.params
        val assumptions = ArrayList<String>()
        val unit = p?.textUnit ?: run {
            // Parameters were received but give no usable text unit: do not claim an assumption, refuse to guess.
            if (p != null) return DecodedEvent.Diagnostic(
                DiagLevel.WARN,
                if (p.displayUnit != null) "display unit ${p.displayUnit} not supported for DataSend text '$text'"
                else "display unit code unknown in Parameters; DataSend text '$text' not interpreted",
                frame.ref,
            )
            assumptions += "display unit assumed mm (Parameters not received)"; TextUnit.MM
        }
        return when (val r = NumericText.parse(text)) {
            is NumberParse.Fail -> DecodedEvent.Diagnostic(DiagLevel.WARN, "DataSend text '${text.take(40)}': ${r.reason}", frame.ref)
            is NumberParse.Ok -> {
                val used = r.number.unit ?: unit
                val c = Units.canonical(r.number.value, used, r.number.decimals)
                    ?: return DecodedEvent.Diagnostic(DiagLevel.WARN, "DataSend value out of range: '${text.take(40)}'", frame.ref)
                DecodedEvent.Reading(ReadingKind.BUTTON, c.first, true, c.second, p?.resolution, p?.mode, text, frame.stamp, refs, assumptions)
            }
        }
    }
}
