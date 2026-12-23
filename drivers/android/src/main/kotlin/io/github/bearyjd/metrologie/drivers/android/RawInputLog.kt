package io.github.bearyjd.metrologie.drivers.android

import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.drivers.api.Advert
import io.github.bearyjd.metrologie.drivers.api.GattProperty
import io.github.bearyjd.metrologie.drivers.api.GattSnapshot
import io.github.bearyjd.metrologie.drivers.api.HidDeviceInfo
import io.github.bearyjd.metrologie.drivers.api.StampClock
import io.github.bearyjd.metrologie.drivers.decoders.KeyInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.transform

/** Pure text formatting for the diagnostic log (JVM-tested; no framework calls). */
object RawLogFormat {
    /** `HH:mm:ss.SSS` in UTC from epoch milliseconds. */
    fun clock(epochMs: Long): String {
        val dayMs = 86_400_000L
        val t = ((epochMs % dayMs) + dayMs) % dayMs
        fun p(v: Long, w: Int) = v.toString().padStart(w, '0')
        return "${p(t / 3_600_000, 2)}:${p(t / 60_000 % 60, 2)}:${p(t / 1000 % 60, 2)}.${p(t % 1000, 3)}"
    }

    /**
     * One line per key event: device name and descriptor, timestamps, and what the app did with it. Which key it was (character, key code,
     * scan code) is said only for the connected caliper: the codes of another keyboard give away what was typed as well as the characters do.
     */
    fun hidKey(wallMs: Long, info: HidDeviceInfo?, key: KeyInput, matched: Boolean, ignoredReason: String?): String = buildString {
        append(clock(wallMs)).append(' ')
        append(if (key.down) "DOWN" else "UP  ")
        if (matched) append(" keyCode=").append(key.rawCode).append(" scan=").append(key.scanCode)
        append(" kind=").append(key.kind)
        if (matched) key.char?.let { append(" char='").append(it).append('\'') }
        append(" bootMs=").append(key.timeNanos / 1_000_000)
        append(" dev='").append(info?.name ?: key.device ?: "?").append('\'')
        append(" vid=").append(info?.vendorId?.let { "0x" + it.toString(16) } ?: "?")
        append(" pid=").append(info?.productId?.let { "0x" + it.toString(16) } ?: "?")
        append(" desc=").append(info?.descriptor?.take(12) ?: "?")
        append(
            when {
                ignoredReason != null -> " IGNORED($ignoredReason)"
                matched -> " -> instrument"
                else -> " (not captured: not the connected keyboard caliper)"
            },
        )
    }

    fun advert(a: Advert, count: Int): String = buildString {
        append(a.name ?: "(no name)").append("  ").append(a.address)
        append("  rssi=").append(a.rssi ?: "?").append(" connectable=").append(a.connectable ?: "?").append(" n=").append(count)
        if (a.serviceUuids.isNotEmpty()) append("\n      services=").append(a.serviceUuids.sorted().joinToString(","))
        if (a.serviceDataHex.isNotEmpty()) append("\n      serviceData=").append(a.serviceDataHex.entries.joinToString(",") { "${it.key}:${it.value}" })
        if (a.manufacturerDataHex.isNotEmpty()) append("\n      manufacturer=").append(a.manufacturerDataHex.entries.joinToString(",") { "0x" + it.key.toString(16) + ":" + it.value })
    }

    fun gatt(label: String, s: GattSnapshot): List<String> = buildList {
        add("$label  services=${s.services.size}" + (s.mtu?.let { " mtu=$it" } ?: ""))
        for (svc in s.services) {
            add("  service ${svc.uuid}")
            for (c in svc.characteristics) {
                val props = c.properties.joinToString("|") { propName(it) }.ifEmpty { "-" }
                add("    char ${c.uuid} [$props]" + if (c.descriptors.isEmpty()) "" else " desc=" + c.descriptors.joinToString(",") { it.uuid.take(8) })
            }
        }
    }

    private fun propName(p: GattProperty) = when (p) {
        GattProperty.READ -> "read"; GattProperty.WRITE -> "write"; GattProperty.WRITE_NO_RESPONSE -> "writeNoRsp"
        GattProperty.NOTIFY -> "notify"; GattProperty.INDICATE -> "indicate"
    }

    fun frame(f: RawFrame, label: String): String =
        "${clock(f.stamp.wall.toEpochMilliseconds())} $label ${f.kind} ch=${f.channel} #${f.seq} hex=${f.bytesHex.ifEmpty { "(empty)" }}"
}

/**
 * Diagnostic log for the Thursday experiments (Exp 1/2/18): which input path does a caliper use (keyboard or GATT),
 * does F24 arrive, what services/characteristics does it expose, what do the notify bytes look like. State-based, not
 * a stream: it keeps the last [maxHid] key events and [maxFrames] frames, one row per advertising device (at most
 * [maxAdverts]) and the GATT tables of connected devices, and renders them as sections of text lines.
 *
 * [lines] is throttled (at most one emission per [throttleMs], trailing update guaranteed). Not persisted, never sent
 * anywhere; the user can copy it. MAC addresses appear in it (the user copies it deliberately).
 *
 * UNVERIFIED on hardware: only the formatting and the buffers are unit tested.
 */
class RawInputLog(
    private val clock: StampClock,
    private val maxHid: Int = 40,
    private val maxFrames: Int = 40,
    private val maxAdverts: Int = 30,
    private val throttleMs: Long = 250,
) {
    private class AdvertRow(var advert: Advert, var count: Int, var lastBootNanos: Long)

    private val lock = Any()
    private val hid = ArrayDeque<String>()
    private val frames = ArrayDeque<String>()
    private val notes = ArrayDeque<String>()
    private val adverts = LinkedHashMap<String, AdvertRow>()
    private val gatt = LinkedHashMap<String, List<String>>()
    private var ignoredHid = 0
    private val version = MutableStateFlow(0L)

    /** Rendered text lines; empty sections are labelled so the user sees "nothing arrived". */
    val lines: Flow<List<String>> = version.transform { emit(render()); delay(throttleMs) }

    private fun bump() { version.value = version.value + 1 }
    private fun <T> ArrayDeque<T>.pushNewest(v: T, max: Int) { addFirst(v); while (size > max) removeLast() }

    fun hidKey(info: HidDeviceInfo?, key: KeyInput, matched: Boolean, ignoredReason: String? = null) {
        val wall = clock.now().wall.toEpochMilliseconds()
        synchronized(lock) {
            if (ignoredReason != null) ignoredHid++
            hid.pushNewest(RawLogFormat.hidKey(wall, info, key, matched, ignoredReason), maxHid)
        }
        bump()
    }

    fun advert(a: Advert) {
        val now = clock.now().bootNanos
        synchronized(lock) {
            val row = adverts[a.address]
            if (row == null) {
                adverts[a.address] = AdvertRow(a, 1, now)
                if (adverts.size > maxAdverts * 2) dropOldestAdvert()
            } else {
                row.advert = a.copy(
                    name = a.name ?: row.advert.name,
                    serviceUuids = row.advert.serviceUuids + a.serviceUuids,
                    serviceDataHex = row.advert.serviceDataHex + a.serviceDataHex,
                    manufacturerDataHex = row.advert.manufacturerDataHex + a.manufacturerDataHex,
                )
                row.count++; row.lastBootNanos = now
            }
        }
        bump()
    }

    private fun dropOldestAdvert() {
        adverts.entries.minByOrNull { it.value.lastBootNanos }?.let { adverts.remove(it.key) }
    }

    fun gatt(label: String, snapshot: GattSnapshot) {
        synchronized(lock) { gatt[label] = RawLogFormat.gatt(label, snapshot) }
        bump()
    }

    /** A notify/indicate/read frame from a connected BLE device. */
    fun frame(label: String, f: RawFrame) {
        synchronized(lock) { frames.pushNewest(RawLogFormat.frame(f, label), maxFrames) }
        bump()
    }

    /** Free-form event (link state, errors). */
    fun note(text: String) {
        val wall = clock.now().wall.toEpochMilliseconds()
        synchronized(lock) { notes.pushNewest("${RawLogFormat.clock(wall)} $text", 20) }
        bump()
    }

    fun clear() {
        synchronized(lock) { hid.clear(); frames.clear(); notes.clear(); adverts.clear(); gatt.clear(); ignoredHid = 0 }
        bump()
    }

    /** Current text, for tests and for a copy action that wants the unthrottled state. */
    fun render(): List<String> = synchronized(lock) {
        buildList {
            add("== HID key events (newest first, last $maxHid; ignored so far: $ignoredHid) ==")
            if (hid.isEmpty()) add("(none: pair the caliper in Android Bluetooth settings, keep this app in the foreground and press its data button; key codes are shown once it is connected as an instrument)")
            addAll(hid)
            add("== BLE adverts (${adverts.size} devices, strongest first) ==")
            if (adverts.isEmpty()) add("(none: scanning needs the Nearby devices permission and the Instruments screen open)")
            adverts.values.sortedByDescending { it.advert.rssi ?: -127 }.take(maxAdverts)
                .forEach { add(RawLogFormat.advert(it.advert, it.count)) }
            add("== GATT tables ==")
            if (gatt.isEmpty()) add("(none: connect an instrument, which needs an open project)")
            gatt.values.forEach { addAll(it) }
            add("== Notify / read frames (newest first, last $maxFrames) ==")
            if (frames.isEmpty()) add("(none)")
            addAll(frames)
            add("== Notes ==")
            if (notes.isEmpty()) add("(none)")
            addAll(notes)
        }
    }
}
