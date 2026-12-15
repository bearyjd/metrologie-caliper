package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ExportProfile
import io.github.bearyjd.metrologie.core.model.ManifestFile
import io.github.bearyjd.metrologie.core.model.ModelJson
import io.github.bearyjd.metrologie.core.model.ProjectManifest
import io.github.bearyjd.metrologie.core.model.Redaction
import io.github.bearyjd.metrologie.core.model.Sha256
import kotlin.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.Buffer

/** What a non-FULL export does (PROJECT_FORMAT 9.2). */
public class ExportOptions(
    public val profile: ExportProfile = ExportProfile.FULL,
    /** Include photos and depth maps. SHARE photos are re-written without EXIF/XMP/maker notes (see [JpegStripper]). */
    public val includePhotos: Boolean = profile == ExportProfile.FULL || profile == ExportProfile.SHARE,
    /** Replace `deviceModel` values with null everywhere (manifest, actors). */
    public val redactDeviceIds: Boolean = profile != ExportProfile.FULL,
    /** If set, instrument serials become `instrument-<8 hex of sha256(salt+serial)>`; else `instrument-<n>` by first appearance. */
    public val salt: String? = null,
)

/**
 * Lossless EXIF removal for JPEG: drops APP1 to APP15 (EXIF, XMP, maker notes, MPF, thumbnails) except the ICC
 * profile (APP2 `ICC_PROFILE`) and Adobe APP14, and COM; drops everything after the first EOI (secondary images). The
 * compressed image data is copied byte for byte, so there is no re-encoding loss. Returns null if [jpeg] is not parseable.
 */
public object JpegStripper {
    private val icc = "ICC_PROFILE\u0000".encodeToByteArray()

    public fun strip(jpeg: ByteArray): ByteArray? {
        if (jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) return null
        val out = Buffer()
        out.writeByte(0xFF).writeByte(0xD8)
        var i = 2
        var sawScan = false
        while (i < jpeg.size) {
            if (jpeg[i] != 0xFF.toByte()) return null
            var j = i
            while (j < jpeg.size && jpeg[j] == 0xFF.toByte()) j++
            if (j >= jpeg.size) return null
            val marker = jpeg[j].toInt() and 0xFF
            when {
                marker == 0xD9 -> { out.writeByte(0xFF).writeByte(0xD9); return if (sawScan) out.readByteArray() else null }
                marker == 0x00 -> return null
                marker == 0x01 || marker in 0xD0..0xD8 -> { out.writeByte(0xFF).writeByte(marker); i = j + 1 }
                else -> {
                    if (j + 2 >= jpeg.size) return null
                    val len = ((jpeg[j + 1].toInt() and 0xFF) shl 8) or (jpeg[j + 2].toInt() and 0xFF)
                    val end = j + 1 + len
                    if (len < 2 || end > jpeg.size) return null
                    val keep = when (marker) {
                        in 0xE1..0xEF, 0xFE -> (marker == 0xE2 && startsWith(jpeg, j + 3, icc)) || marker == 0xEE
                        else -> true
                    }
                    if (keep) out.write(jpeg, j - 1, end - (j - 1))
                    i = end
                    if (marker == 0xDA) {
                        sawScan = true
                        // entropy-coded data: copy until a marker that is not a stuffed byte, RSTn or fill
                        var k = i
                        while (k < jpeg.size - 1) {
                            if (jpeg[k] == 0xFF.toByte()) {
                                val n = jpeg[k + 1].toInt() and 0xFF
                                if (n == 0x00 || n in 0xD0..0xD7 || n == 0xFF) { k += if (n == 0xFF) 1 else 2; continue }
                                break
                            }
                            k++
                        }
                        if (k >= jpeg.size - 1) return null
                        out.write(jpeg, i, k - i)
                        i = k
                    }
                }
            }
        }
        return null
    }

    private fun startsWith(b: ByteArray, at: Int, p: ByteArray): Boolean = at + p.size <= b.size && p.indices.all { b[at + it] == p[it] }
}

/** Replaces serials, BLE addresses and (optionally) device models in JSON, remembering aliases so they stay consistent. */
internal class Scrubber(private val redactDeviceModel: Boolean, private val salt: String?) {
    private val serials = LinkedHashMap<String, String>()
    private val macs = LinkedHashMap<String, String>()
    // Separated (AA:BB:.. / AA-BB-..), or 12 unseparated hex digits only directly after "ble-" (session ids such as
    // "ble-AABBCCDDEEFF-<ms>" and raw segment file names). A bare 12-hex run is NOT matched: it is indistinguishable from
    // a 6-byte raw-frame payload or a timestamp and rewriting it would corrupt shared evidence. Longer hashes are left alone.
    private val mac = Regex("(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}|(?<=ble-)[0-9A-Fa-f]{12}(?![0-9A-Fa-f])")
    val saltedUsed: Boolean get() = salt != null

    fun serialAlias(s: String): String = serials.getOrPut(s) {
        if (s.startsWith("instrument-")) s
        else if (salt != null) "instrument-" + Sha256.hex(salt + s).take(8) else "instrument-${serials.size + 1}"
    }

    fun text(s: String): String = mac.replace(s) { m -> macs.getOrPut(m.value.lowercase()) { "ble-${macs.size + 1}" } }

    fun json(e: JsonElement, key: String? = null): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { (k, v) -> json(v, k) })
        is JsonArray -> JsonArray(e.map { json(it, null) })
        is JsonPrimitive -> when {
            e is JsonNull || !e.isString -> e
            key == "serial" -> JsonPrimitive(serialAlias(e.content))
            key == "deviceModel" && redactDeviceModel -> JsonNull
            else -> JsonPrimitive(text(e.content))
        }
    }

    fun obj(o: JsonObject): JsonObject = json(o) as JsonObject
}

/** Hooks for [Stager] to rewrite a project into a new tree (redacted export or format migration). */
internal interface Rewrite {
    fun entry(ledger: String, e: JsonObject): JsonObject = e
    fun mapPath(p: String): String = p
    /** New bytes for [f], or null to leave the file out. */
    fun file(f: ManifestFile, bytes: ByteArray): ByteArray? = bytes
    fun extraFiles(): List<Triple<String, String, ByteArray>> = emptyList()   // path, role, bytes
    fun manifest(m: ProjectManifest): ProjectManifest = m
    fun manifestJson(o: JsonObject): JsonObject = o
}

/** Redaction by export profile (PROJECT_FORMAT 9). Never edits the source project. */
internal class RedactionRewrite(private val o: ExportOptions, private val now: Instant) : Rewrite {
    private val scrub = Scrubber(o.redactDeviceIds, o.salt)
    private val originals = LinkedHashMap<String, JsonObject>()
    private val removed = linkedSetOf<String>()
    private val dataOnly = o.profile == ExportProfile.DATA_ONLY

    private companion object {
        /** Bluetooth SIG Device Information, Serial Number String (0x2A25). */
        const val SERIAL_CHARACTERISTIC = "00002a25-"
    }

    init {
        when (o.profile) {
            ExportProfile.SHARE -> removed += listOf("photo.exif", "instrument.serial", "ble.mac")
            ExportProfile.DATA_ONLY -> removed += listOf("photo.exif", "raw.frames", "instrument.serial", "ble.mac")
            ExportProfile.COMPANION_JOB -> removed += listOf("instrument.serial", "ble.mac")
            ExportProfile.FULL -> Unit
        }
        if (o.redactDeviceIds) removed += "device.model"
        if (!o.includePhotos) removed += "photos"
        if (o.profile != ExportProfile.FULL) removed += "inspector.logs"
        if (dataOnly) removed += "scans"
        // Export files write identifiers into free text, where nothing here can find them; they can be made again.
        if (o.profile != ExportProfile.FULL) removed += "exports"
    }

    override fun entry(ledger: String, e: JsonObject): JsonObject {
        val kept = scrub.obj(e)
        // A print reading carries its frame payloads in the ledger itself; DATA_ONLY keeps what was read, not the frames.
        val payload = kept["payload"] as? JsonObject
        return if (!dataOnly || ledger != Ledgers.PRINT_READINGS.name || payload == null) kept
        else JsonObject(kept + ("payload" to JsonObject(payload - "rawBytesHex")))
    }
    override fun mapPath(p: String): String = scrub.text(p)

    override fun file(f: ManifestFile, bytes: ByteArray): ByteArray? = if (isExport(f)) null else when (f.role) {
        "photo" -> if (!o.includePhotos) null else JpegStripper.strip(bytes)?.also {
            originals[scrub.text(f.path)] = JsonObject(mapOf("originalSha256" to JsonPrimitive(f.sha256), "sha256" to JsonPrimitive(Sha256.hex(it))))
        } ?: run { removed += "photo.unstrippable"; null }
        "depth", "depth-confidence" -> if (o.includePhotos) bytes else null
        "pointcloud", "mesh" -> if (dataOnly) null else bytes
        "raw-log" -> if (dataOnly) null else bytes.decodeToString().lineSequence().filter { it.isNotEmpty() }.joinToString("") { line ->
            (Jsons.parseObject(line)?.let { Jsons.compact(scrub.obj(withoutSerial(it))) } ?: line) + "\n"
        }.encodeToByteArray()
        "inspector-log" -> null
        "template" -> bytes   // content-addressed; the name is the hash of these exact bytes
        "photo-meta", "snapshot-plan", "snapshot-model", "snapshot-analysis", "calibration-observations", "export", "document" ->
            Jsons.parseObject(bytes.decodeToString())?.let { Jsons.compact(scrub.obj(it)).encodeToByteArray() } ?: bytes
        else -> bytes
    }

    /**
     * By role or by place: an imported package chooses both. That takes an earlier redaction's sidecar with it, so that its
     * content is never trusted; this pass writes its own.
     */
    private fun isExport(f: ManifestFile): Boolean =
        o.profile != ExportProfile.FULL && (f.role == "export" || f.path.startsWith("exports/", ignoreCase = true))

    /** A frame of the serial-number characteristic holds the serial as bytes, which no text scrubbing sees: emptied, kept. */
    private fun withoutSerial(frame: JsonObject): JsonObject {
        val channel = (frame["channel"] as? JsonPrimitive)?.content.orEmpty()
        if (o.profile == ExportProfile.FULL || !channel.startsWith(SERIAL_CHARACTERISTIC, ignoreCase = true)) return frame
        removed += "instrument.serial"
        return JsonObject(frame + ("bytesHex" to JsonPrimitive("")))
    }

    override fun extraFiles(): List<Triple<String, String, ByteArray>> =
        if (originals.isEmpty()) emptyList()
        else listOf(Triple("exports/redaction/photo-originals.json", "document", Jsons.canonical(JsonObject(originals)).encodeToByteArray()))

    override fun manifest(m: ProjectManifest): ProjectManifest = m.copy(
        redaction = Redaction(o.profile, now, removed.toList(), scrub.saltedUsed),
        createdBy = if (o.redactDeviceIds) m.createdBy.copy(deviceModel = null) else m.createdBy,
        lastWrittenBy = if (o.redactDeviceIds) m.lastWrittenBy.copy(deviceModel = null) else m.lastWrittenBy,
    )
}

internal fun JsonObject.encodeCompact(): String = ModelJson.json.encodeToString(JsonObject.serializer(), this)
