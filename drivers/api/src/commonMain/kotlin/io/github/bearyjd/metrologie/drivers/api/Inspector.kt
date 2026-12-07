package io.github.bearyjd.metrologie.drivers.api

import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame

/**
 * Data model for the GATT / HID inspector (BLUETOOTH_PROTOCOLS section 7, "Generic GATT inspector tool"). Pure data
 * and pure functions: the UI in :feature:instruments renders it, the Android transports fill it.
 */
data class InspectorSession(
    val advert: Advert?,
    val snapshot: GattSnapshot?,
    val log: List<InspectorEntry> = emptyList(),
    val hidDevice: HidDeviceInfo? = null,
)

/** HID device identity as logged by the key sink; needed to settle the F24 / layout questions. */
data class HidDeviceInfo(val name: String?, val vendorId: Int?, val productId: Int?, val descriptor: String? = null)

/** One raw log line with the interpretations the byte-finding workflow needs. */
data class InspectorEntry(
    val frame: RawFrame,
    val hex: String,
    val ascii: String,
    val views: ByteViews,
    /** Byte indices that differ from the previous value on the same channel (empty for the first). */
    val changedBytes: List<Int>,
)

/** Fixed-width interpretations of the leading bytes; null when too short. Floats are lossy views, not decodes. */
data class ByteViews(
    val u8: Int?, val i16le: Int?, val i16be: Int?, val i32le: Int?, val i32be: Int?, val f32le: Float?,
)

object Inspector {
    fun views(b: ByteArray): ByteViews {
        fun u(i: Int) = b[i].toInt() and 0xFF
        val i16le = if (b.size >= 2) ((u(1) shl 8) or u(0)).toShort().toInt() else null
        val i16be = if (b.size >= 2) ((u(0) shl 8) or u(1)).toShort().toInt() else null
        val i32le = if (b.size >= 4) (u(3) shl 24) or (u(2) shl 16) or (u(1) shl 8) or u(0) else null
        val i32be = if (b.size >= 4) (u(0) shl 24) or (u(1) shl 16) or (u(2) shl 8) or u(3) else null
        return ByteViews(if (b.isNotEmpty()) u(0) else null, i16le, i16be, i32le, i32be, i32le?.let { Float.fromBits(it) })
    }

    /** Printable ASCII, other bytes as `.`, `\r` and `\n` shown as `\\r`, `\\n`. */
    fun ascii(b: ByteArray): String = buildString {
        for (x in b) {
            val c = x.toInt() and 0xFF
            when {
                c == 13 -> append("\\r")
                c == 10 -> append("\\n")
                c in 32..126 -> append(c.toChar())
                else -> append('.')
            }
        }
    }

    fun changedBytes(prev: ByteArray?, cur: ByteArray): List<Int> {
        if (prev == null) return emptyList()
        return (0 until maxOf(prev.size, cur.size)).filter { i -> prev.getOrNull(i) != cur.getOrNull(i) }
    }

    /** Builds the annotated log for [frames], tracking the previous value per channel. */
    fun annotate(frames: List<RawFrame>): List<InspectorEntry> {
        val last = HashMap<String, ByteArray>()
        return frames.map { f ->
            val b = f.bytes
            val e = InspectorEntry(f, f.bytesHex, ascii(b), views(b), if (f.kind == FrameKind.KEY_DOWN || f.kind == FrameKind.KEY_UP) emptyList() else changedBytes(last[f.channel], b))
            last[f.channel] = b
            e
        }
    }

    /** `notify`/`indicate` characteristics, for the "subscribe to everything" action. */
    fun subscribable(s: GattSnapshot): List<ChannelRef> = s.services.flatMap { svc ->
        svc.characteristics.filter { GattProperty.NOTIFY in it.properties || GattProperty.INDICATE in it.properties }
            .map { ChannelRef(svc.uuid, it.uuid) }
    }

    /** Share-with-redaction (item 10): removes the MAC address and any serial-looking metadata values. */
    fun redact(advert: Advert): Advert = advert.copy(address = "redacted", name = advert.name)
}
