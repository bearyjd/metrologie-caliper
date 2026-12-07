package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.Hex
import io.github.bearyjd.metrologie.drivers.api.Uuids

/**
 * Parser for raw advertisement bytes (Bluetooth Core Supplement "AD structures"). Pure Kotlin, so it is unit
 * tested on the JVM even though it lives in the Android module next to its only consumer. It exists because the
 * scanner library exposes service data per UUID only, while the inspector wants the full advert dump and the
 * Sylvac profile is identified by the Flags AD type (0x06 SIMPLE, 0x05/0x04 PAIR). Never throws; a truncated
 * structure ends parsing.
 */
object AdParser {
    data class Parsed(
        val flags: Int?,
        val name: String?,
        val serviceUuids: Set<String>,
        val serviceDataHex: Map<String, String>,
        val manufacturerDataHex: Map<Int, String>,
    )

    fun parse(bytes: ByteArray): Parsed {
        var flags: Int? = null
        var name: String? = null
        val uuids = LinkedHashSet<String>()
        val svc = LinkedHashMap<String, String>()
        val man = LinkedHashMap<Int, String>()
        var i = 0
        while (i < bytes.size) {
            val len = bytes[i].toInt() and 0xFF
            if (len == 0) break
            if (i + 1 + len > bytes.size) break
            val type = bytes[i + 1].toInt() and 0xFF
            val data = bytes.copyOfRange(i + 2, i + 1 + len)
            when (type) {
                0x01 -> if (data.isNotEmpty()) flags = data[0].toInt() and 0xFF
                0x02, 0x03 -> data.asList().chunked(2).filter { it.size == 2 }.forEach { uuids += Uuids.sig(le(it.toByteArray(), 0, 2)) }
                0x04, 0x05 -> data.asList().chunked(4).filter { it.size == 4 }.forEach { uuids += Uuids.normalize(le(it.toByteArray(), 0, 4).toString(16).padStart(8, '0')) }
                0x06, 0x07 -> data.asList().chunked(16).filter { it.size == 16 }.forEach { uuids += uuid128(it.toByteArray()) }
                0x08, 0x09 -> name = data.decodeToString()
                0x16 -> if (data.size >= 2) svc[Uuids.sig(le(data, 0, 2))] = Hex.encode(data.copyOfRange(2, data.size))
                0x20 -> if (data.size >= 4) svc[Uuids.normalize(le(data, 0, 4).toString(16).padStart(8, '0'))] = Hex.encode(data.copyOfRange(4, data.size))
                0x21 -> if (data.size >= 16) svc[uuid128(data.copyOfRange(0, 16))] = Hex.encode(data.copyOfRange(16, data.size))
                0xFF -> if (data.size >= 2) man[le(data, 0, 2)] = Hex.encode(data.copyOfRange(2, data.size))
            }
            i += 1 + len
        }
        return Parsed(flags, name, uuids, svc, man)
    }

    /** Merges a parse into an [Advert] skeleton supplied by the scanner (address, rssi, scanner-provided name). */
    fun toAdvert(address: String, name: String?, rssi: Int?, connectable: Boolean?, raw: ByteArray?): Advert {
        val p = raw?.let { parse(it) }
        return Advert(
            address = address, name = name ?: p?.name, flags = p?.flags, serviceUuids = p?.serviceUuids ?: emptySet(),
            serviceDataHex = p?.serviceDataHex ?: emptyMap(), manufacturerDataHex = p?.manufacturerDataHex ?: emptyMap(),
            rssi = rssi, connectable = connectable,
        )
    }

    private fun le(b: ByteArray, off: Int, n: Int): Int {
        var v = 0
        for (k in n - 1 downTo 0) v = (v shl 8) or (b[off + k].toInt() and 0xFF)
        return v
    }

    private fun uuid128(littleEndian: ByteArray): String {
        val h = Hex.encode(littleEndian.reversedArray())
        return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20, 32)}"
    }
}
