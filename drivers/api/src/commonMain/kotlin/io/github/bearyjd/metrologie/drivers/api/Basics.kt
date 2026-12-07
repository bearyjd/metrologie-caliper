package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.ClockStamp
import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.InstrumentId
import io.github.bearyjd.metrologie.core.model.RawFrame
import kotlin.time.Instant

/** Hex helpers (lower case, no separators). `RawFrame.bytesHex` is the canonical byte carrier. */
object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(DIGITS[v ushr 4]).append(DIGITS[v and 0xF])
        }
        return sb.toString()
    }

    /** Decodes hex, ignoring spaces; returns null for odd length or non-hex characters (never throws). */
    fun decode(text: String): ByteArray? {
        val clean = text.filter { it != ' ' }
        if (clean.length % 2 != 0) return null
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = clean[2 * i].digitToIntOrNull(16) ?: return null
            val lo = clean[2 * i + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

/** UUID string helpers. Channels and services are lower-case 128-bit strings; no `kotlin.uuid` dependency. */
object Uuids {
    const val SIG_SUFFIX = "-0000-1000-8000-00805f9b34fb"
    const val SYLVAC_SMS_SUFFIX = "-caaf-6d0e-4c33-7dae30052840"

    /** `0x5020` to `00005020-0000-1000-8000-00805f9b34fb`. */
    fun sig(short: Int): String = "0000" + short.toString(16).padStart(4, '0') + SIG_SUFFIX

    /** Sylvac SMS 128-bit base `C1B2xxxx-CAAF-6D0E-4C33-7DAE30052840`. */
    fun sylvacSms(short: Int): String = "c1b2" + short.toString(16).padStart(4, '0') + SYLVAC_SMS_SUFFIX

    /** Lower-cases and expands 4- or 8-hex-digit short forms onto the Bluetooth SIG base. */
    fun normalize(text: String): String {
        val t = text.trim().lowercase().removePrefix("0x")
        return when (t.length) {
            4 -> "0000$t$SIG_SUFFIX"
            8 -> t + SIG_SUFFIX
            else -> t
        }
    }
}

/** Source of monotonic receive stamps (one clock everywhere; ARCHITECTURE section 7.2). */
fun interface StampClock {
    fun now(): ClockStamp
}

/** Deterministic clock for tests, replay and the simulator. */
class ManualStampClock(
    private val bootId: String = "sim-boot",
    private var nanos: Long = 1_000_000_000L,
    private val wallEpochMs: Long = 1_796_000_000_000L,
) : StampClock {
    override fun now(): ClockStamp = ClockStamp(bootId, nanos, Instant.fromEpochMilliseconds(wallEpochMs + nanos / 1_000_000))
    fun advanceMs(ms: Long) { nanos += ms * 1_000_000 }
    fun setNanos(n: Long) { nanos = n }
}

/** Stamps raw frames and numbers them per session. The stamp is taken as early as the transport can (rule D8). */
class FrameSequencer(
    private val session: String,
    private val deviceId: InstrumentId?,
    private val clock: StampClock,
    firstSeq: Long = 1,
) {
    private var seq = firstSeq

    fun next(
        channel: String,
        kind: FrameKind,
        bytes: ByteArray,
        meta: Map<String, String> = emptyMap(),
        stamp: ClockStamp = clock.now(),
    ): RawFrame = RawFrame(deviceId, session, seq++, channel, kind, Hex.encode(bytes), stamp, meta)
}

/** Bytes of a [RawFrame]; empty when `bytesHex` is not valid hex (never throws). */
val RawFrame.bytes: ByteArray get() = Hex.decode(bytesHex) ?: ByteArray(0)

/** Channel name for a descriptor read frame (`DESCRIPTOR_READ`): `<characteristic uuid>/<descriptor short hex>`. */
fun descriptorChannel(characteristic: String, descriptorShort: String = "2904"): String = "${Uuids.normalize(characteristic)}/$descriptorShort"
