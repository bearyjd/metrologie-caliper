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

/**
 * Replaces serials, BLE addresses and (optionally) device models in JSON, remembering aliases so they stay consistent.
 *
 * A value under a serial key is always replaced. The same serial is also looked for in every other text and in raw frame
 * bytes, but only once [learn] has seen it, and only where it cannot be mistaken for something else:
 *  - anywhere, if it has at least four characters with a letter and a digit, or at least six digits. From six characters on it
 *    is also found directly next to letters ("SN12345678") and written with other separators ([body]); a shorter one only as a
 *    word of its own. A digit at its end never matches part of a longer number.
 *  - whatever its length, directly after a word that says it is a serial ("S/N 60", "serial: 60"), and in brackets after the
 *    name of its instrument ("Make Model (60)", which is how exported files name an instrument).
 *
 * Aliases that an earlier redaction left in the project are kept, and their numbers are not given to anything else.
 */
internal class Scrubber(private val redactDeviceModel: Boolean, private val salt: String?) {
    private val serials = LinkedHashMap<String, String>()   // trimmed, lower case -> alias
    private val macs = LinkedHashMap<String, String>()      // 12 lower-case hex digits -> alias
    private val knownMacs = linkedSetOf<String>()
    private val learned = LinkedHashSet<String>()           // serials that wait for an alias until every taken number is known
    private val takenSerialNumbers = mutableSetOf<Int>()
    private val takenMacNumbers = mutableSetOf<Int>()
    private val instruments = LinkedHashSet<Pair<String, String>>()   // name as exports write it, serial as reported
    private var serialText: Regex? = null
    private var labelledText: List<Regex> = emptyList()
    private var namedText: List<Pair<Regex, String>> = emptyList()
    private var bodies: List<Pair<Regex, String>> = emptyList()
    private var macText: Regex? = null
    // Separated (AA:BB:.. / AA-BB-..), or 12 unseparated hex digits only directly after "ble-" (session ids such as
    // "ble-AABBCCDDEEFF-<ms>" and raw segment file names). A bare 12-hex run is NOT matched unless that address is known
    // from elsewhere in the project: it is indistinguishable from a 6-byte raw-frame payload or a timestamp and rewriting
    // it would corrupt shared evidence. Longer hashes are left alone.
    private val mac = Regex("(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}|(?<=ble-)[0-9A-Fa-f]{12}(?![0-9A-Fa-f])")
    val saltedUsed: Boolean get() = salt != null

    /** Never blank and always an alias, also for a serial read as empty text: a package may hold nothing else under a serial key (I-21). */
    fun serialAlias(s: String): String {
        settle()
        return if (aliasForm.matches(s)) s.also(::reserve) else newSerialAlias(s)   // an alias is from an earlier redaction
    }

    private fun newSerialAlias(s: String): String = serials.getOrPut(s.trim().lowercase()) {
        serialText = null
        if (salt != null) ALIAS + Sha256.hex(salt + s).take(8) else ALIAS + takenSerialNumbers.takeNext()
    }

    private fun settle() {
        if (learned.isEmpty()) return
        learned.forEach(::newSerialAlias)
        learned.clear()
    }

    private fun macAlias(hex12: String): String = macs.getOrPut(hex12) { "ble-${takenMacNumbers.takeNext()}" }

    private fun MutableSet<Int>.takeNext(): Int = generateSequence(1) { it + 1 }.first(::add)

    private fun reserve(s: String) {
        serialNumber.findAll(s).forEach { takenSerialNumbers += it.groupValues[1].toInt() }
        macNumber.findAll(s).forEach { takenMacNumbers += it.groupValues[1].toInt() }
    }

    private fun macDigits(s: String): String = s.filter { it != ':' && it != '-' }.lowercase()

    // ---- learning which identifiers the project holds

    /** Collects the serials and addresses of [e], so that [text] and [json] find them wherever else they are written. */
    fun learn(e: JsonElement, key: String? = null) {
        when (e) {
            is JsonObject -> {
                if (isFrameOf(e, SERIAL_CHANNEL)) e.string("bytesHex")?.let(::bytesOf)?.trim { it.code <= 0x20 }?.ifEmpty { null }?.let(::learnSerial)
                learnInstrument(e)
                e.forEach { (k, v) -> learnMacs(k); reserve(k); learn(v, k) }
            }
            is JsonArray -> e.forEach { learn(it, null) }
            is JsonPrimitive -> if (e.isString) {
                if (isSerialKey(key)) learnSerial(e.content)
                if (isAddressKey(key) && bareMac.matches(e.content.trim())) learnMac(e.content.trim())
                learnMacs(e.content)
                reserve(e.content)
            }
        }
    }

    private fun learnInstrument(e: JsonObject) {
        val serial = e.string("serial")?.takeIf { it.isNotBlank() && !aliasForm.matches(it) } ?: return
        val name = listOfNotNull(e.string("make"), e.string("model")).joinToString(" ").trim()
        for (n in listOfNotNull(name, e.string("id"))) if (n.isNotBlank() && instruments.add(n to serial)) serialText = null
    }

    private fun learnSerial(s: String) { if (!aliasForm.matches(s)) learned += s }
    private fun learnMacs(s: String) { mac.findAll(s).forEach { learnMac(it.value) } }
    private fun learnMac(s: String) { if (knownMacs.add(macDigits(s))) macText = null }

    private val findableSerials: List<String> get() = serials.keys.filter { s ->
        s.length >= 4 && s.any { it.isDigit() } && (s.any { !it.isDigit() } || s.length >= 6)
    }

    // ---- replacing

    /**
     * [s] with the known identifiers replaced. [code] is for text in which numbers are data (scripts, drawings): there a serial of
     * digits is not looked for in the digits on either side of a decimal point.
     */
    fun text(s: String, code: Boolean = false): String {
        settle()
        var t = mac.replace(s) { m -> macAlias(macDigits(m.value)) }
        if (knownMacs.isNotEmpty()) {
            val r = macText ?: Regex(knownMacs.joinToString("|", transform = ::notInLongerNumber), RegexOption.IGNORE_CASE).also { macText = it }
            t = r.replace(t) { m -> macAlias(macDigits(m.value)) }
        }
        // A string that is nothing but a decimal number is a value, not a note.
        return if (serials.isNotEmpty() && !decimalValue.matches(t)) serialsIn(t, code) else t
    }

    private fun serialsIn(s: String, code: Boolean): String {
        val r = serialText ?: compile()
        var t = s
        for ((named, alias) in namedText) t = named.replace(t) { it.groupValues[1] + alias }
        for (labelled in labelledText) t = labelled.replace(t) { it.groupValues[1] + (aliasOf(it.groupValues[2]) ?: it.groupValues[2]) }
        return r.replace(t) { m ->
            val exact = serials[m.value.lowercase()]
            when {
                code && insideDecimal(t, m.range) -> m.value
                exact != null -> exact
                recordId.matches(m.value) -> m.value   // "cal-0001" is a record, also when a serial is CAL0001
                else -> aliasOf(m.value) ?: m.value
            }
        }
    }

    /** Whether the digits at [r] are one side of a decimal number. */
    private fun insideDecimal(t: String, r: IntRange): Boolean {
        fun digit(i: Int) = t.getOrNull(i)?.let { it in '0'..'9' } == true
        return digit(r.first) && t.getOrNull(r.first - 1) == '.' && digit(r.first - 2) || digit(r.last) && t.getOrNull(r.last + 1) == '.' && digit(r.last + 2)
    }

    private fun aliasOf(written: String): String? =
        serials[written.lowercase()] ?: (bodies.firstOrNull { it.first.matches(written) } ?: bodies.firstOrNull { it.first.matches(written.trim()) })?.second

    private fun compile(): Regex {
        val known = serials.keys.filter { s -> s.any { it.isLetterOrDigit() } }.sortedByDescending { it.length }
        bodies = known.map { Regex(body(it), RegexOption.IGNORE_CASE) to serials.getValue(it) }
        namedText = instruments.map { (name, serial) ->
            Regex("(${literal(name)}[ \\t]?\\(\\s{0,9})${body(serial.trim())}(?=\\s{0,9}\\))", RegexOption.IGNORE_CASE) to serials.getValue(serial.trim().lowercase())
        }
        val (numbered, words) = known.partition { s -> s.any { it.isDigit() } }
        // A serial that is only a word ("PORT") needs more than "serial" before it: "serial port" is not one.
        labelledText = listOf(ANY_LABEL to numbered, CLEAR_LABEL to words).filter { it.second.isNotEmpty() }.map { (label, of) ->
            Regex("($label)(${of.joinToString("|", transform = ::body)})(?![0-9A-Za-z])(?!\\.[0-9])", RegexOption.IGNORE_CASE)
        }
        val findable = findableSerials.sortedByDescending { it.length }
        return (if (findable.isEmpty()) NOTHING else Regex("$KEPT|" + findable.joinToString("|") {
            if (it.length >= 6) notInLongerNumber(it, body(it)) else "(?<![0-9A-Za-z])(?<![0-9]\\.)${body(it)}(?![0-9A-Za-z])(?!\\.[0-9])"
        }, RegexOption.IGNORE_CASE)).also { serialText = it }
    }

    /** [s] as written in a file: the characters XML, CSV and JSON write differently match in each of those forms too. */
    private fun literal(s: String): String = s.map { c ->
        when {
            c.isWhitespace() -> "\\s"
            c == '"' -> "(?:\\\\?\"{1,2}|&quot;)"
            c == '\'' -> "(?:'|&apos;)"
            c == '&' -> "&(?:amp;)?"
            c == '<' -> "(?:<|&lt;)"
            c == '>' -> "(?:>|&gt;)"
            c == '\\' -> "\\\\{1,2}"
            c.isLetterOrDigit() -> c.toString()
            else -> Regex.escape(c.toString())
        }
    }.joinToString("")

    /**
     * Pattern of [serial] as people write it down. With six or more letters and digits (a digit among them) a space, dash, underscore
     * or slash in it may be another of these or missing, and may stand between a letter and a digit. A serial of only digits may have
     * zeros before it, and from eight digits on a space or dash between groups of at least three.
     */
    private fun body(serial: String): String {
        if (serial.count { it.isLetterOrDigit() } < 6 || serial.none { it.isDigit() }) return literal(serial)
        val digits = serial.all { it in '0'..'9' }
        val core = if (digits) serial.trimStart('0').takeIf { it.length >= 6 } ?: serial else serial
        fun separator(c: Char) = c.isWhitespace() || c in "-_/"
        return buildString {
            if (digits && core[0] != '0') append("(?:(?<![0-9][.,])0{1,12})?")
            var i = 0
            while (i < core.length) {
                val c = core[i]
                if (separator(c) && i > 0) {
                    var end = i
                    while (end < core.length && separator(core[end])) end++
                    if (end < core.length) append("[ \\t_/-]{0,${end - i}}") else append(literal(core.substring(i, end)))
                    i = end
                    continue
                }
                if (i > 0) {
                    val p = core[i - 1]
                    if (p.isLetter() && c.isDigit() || p.isDigit() && c.isLetter()) append("[ \\t_/-]?")
                    else if (digits && core.length >= 8 && i in 3..core.length - 3) append("(?:(?<=[0-9]{3})[ -](?=[0-9]{3}))?")
                }
                append(literal(c.toString()))
                i++
            }
        }
    }

    /** Pattern for [id] anywhere, but not where a digit at its end continues a longer number (a time stamp, another serial). */
    private fun notInLongerNumber(id: String, pattern: String = Regex.escape(id)): String =
        (if (id.first() in '0'..'9') "(?<![0-9])" else "") + pattern + (if (id.last() in '0'..'9') "(?![0-9])" else "")

    /** Whether the bytes hold a known serial as text, an address as text, or a known address as six bytes in either order. */
    fun holdsIdentifier(bytes: ByteArray): Boolean {
        settle()
        val s = bytes.asChars()
        if (mac.containsMatchIn(s)) return true
        val lower = s.lowercase()
        if (findableSerials.any { it in lower } || knownMacs.any { it in lower }) return true
        if (serials.isNotEmpty() && serialsIn(s, code = false) != s) return true
        return knownMacs.any { m -> bytesOf(m)!!.let { it in s || it.reversed() in s } }
    }

    fun json(e: JsonElement, key: String? = null): JsonElement = when (e) {
        is JsonObject -> {
            // The serial characteristic holds the serial as bytes and the system id is made from the address: emptied, the frame is kept.
            val whole = isFrameOf(e, IDENTITY_CHANNEL)
            JsonObject(e.entries.associate { (k, v) -> text(k) to if (whole && k == "bytesHex") JsonPrimitive("") else json(v, k) })
        }
        is JsonArray -> JsonArray(e.map { json(it, null) })
        is JsonPrimitive -> when {
            e is JsonNull || !e.isString -> e
            isSerialKey(key) -> JsonPrimitive(serialAlias(e.content))
            key == "deviceModel" && redactDeviceModel -> JsonNull
            key == "bytesHex" -> if (hexBytes(e.content)?.let(::holdsIdentifier) == true) JsonPrimitive("") else e
            isAddressKey(key) && bareMac.matches(e.content.trim()) -> JsonPrimitive(macAlias(macDigits(e.content.trim())))
            else -> JsonPrimitive(text(e.content))
        }
    }

    fun obj(o: JsonObject): JsonObject = json(o) as JsonObject

    companion object {
        const val ALIAS = "instrument-"
        val aliasForm = Regex("instrument-(?:[0-9]{1,6}|[0-9a-f]{8})")
        val serialNumber = Regex("instrument-([0-9]{1,6})(?![0-9A-Za-z])")
        val macNumber = Regex("(?<![0-9A-Za-z])ble-([0-9]{1,6})(?![0-9A-Za-z])")
        val NOTHING = Regex("(?!)")
        private const val AFTER_LABEL = "\\.?[ \\t]{0,3}(?:[:=#]|is|was)?[ \\t]{0,3}[\"'(]?"
        /** Words after which a text names a serial. */
        const val ANY_LABEL = "(?<![A-Za-z])(?:serial(?:[ _-]?(?:number|num|no|nr))?|s/n|s\\.n|sn)$AFTER_LABEL"
        const val CLEAR_LABEL = "(?<![A-Za-z])(?:(?:serial[ _-]?(?:number|num|no|nr)|s/n|s\\.n)$AFTER_LABEL|(?:serial|sn)[ \\t]{0,3}[:=#][ \\t]{0,3}[\"'(]?)"
        /** Ids the app gives to its own records and sessions. */
        val recordId = Regex("(?:a|cal|event|hid|ir|m|p|pi|ps|sim|ti)-[0-9]+")
        /** Text in which a serial is not looked for, because references and times would break: hashes, UUIDs, instants, and aliases. */
        const val KEPT = "(?<![0-9A-Za-z])(?:[0-9a-f]{32,}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|instrument-(?:[0-9]{1,6}|[0-9a-f]{8}))(?![0-9A-Za-z])|" +
            "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]+)?"
        val decimalValue = Regex("\\s*[+-]?[0-9]+[.,][0-9]+\\s*(?:mm|in|deg)?\\s*")
        val bareMac = Regex("[0-9A-Fa-f]{12}")
        /** Bluetooth SIG Device Information characteristics: 0x2A25 Serial Number String, 0x2A23 System ID. */
        val SERIAL_CHANNEL = Regex("(?:^|[^0-9a-f])(?:0x)?(?:0000)?2a25(?![0-9a-f])", RegexOption.IGNORE_CASE)
        val IDENTITY_CHANNEL = Regex("(?:^|[^0-9a-f])(?:0x)?(?:0000)?2a2[35](?![0-9a-f])", RegexOption.IGNORE_CASE)

        fun isSerialKey(k: String?) = k != null && k.lowercase().filter { it.isLetter() } in setOf("serial", "serialnumber")
        fun isAddressKey(k: String?) = k != null && k.lowercase() in setOf("address", "mac", "bdaddr")
        fun JsonObject.string(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        fun isFrameOf(o: JsonObject, channel: Regex) = o.string("channel")?.let { channel.containsMatchIn(it) } == true

        fun hexBytes(s: String): ByteArray? {
            if (s.length % 2 != 0 || s.any { it.digitToIntOrNull(16) == null }) return null
            return ByteArray(s.length / 2) { ((s[2 * it].digitToInt(16) shl 4) or s[2 * it + 1].digitToInt(16)).toByte() }
        }
        /** One character per byte (Latin-1), so text and byte patterns are found the same way. */
        fun ByteArray.asChars(): String = CharArray(size) { (this[it].toInt() and 0xFF).toChar() }.concatToString()
        fun bytesOf(hex: String): String? = hexBytes(hex)?.asChars()
    }
}

/** Hooks for [Stager] to rewrite a project into a new tree (redacted export or format migration). */
internal interface Rewrite {
    /** Called once before anything is rewritten, with every JSON line of the ledgers and then of the raw logs. */
    fun prepare(lines: Sequence<JsonObject>) {}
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
        // Generated files write the instrument with its serial into free text and into archives nothing here opens; they can be made again.
        if (o.profile != ExportProfile.FULL) removed += "exports"
    }

    override fun prepare(lines: Sequence<JsonObject>) { lines.forEach { scrub.learn(it) } }

    override fun entry(ledger: String, e: JsonObject): JsonObject = scrub.obj(e)
    override fun mapPath(p: String): String = scrub.text(p)

    /** By role or by place: an imported package chooses both. An earlier redaction's sidecar goes too; this pass writes its own. */
    private fun isExport(f: ManifestFile): Boolean =
        o.profile != ExportProfile.FULL && (f.role == "export" || f.path.startsWith("exports/", ignoreCase = true))

    /** Text that is not JSON, or bytes of an unknown kind: kept only when no identifier is in them. */
    private fun unlessIdentifying(bytes: ByteArray): ByteArray? =
        if (o.profile != ExportProfile.FULL && scrub.holdsIdentifier(bytes)) { removed += "files.unredactable"; null } else bytes

    override fun file(f: ManifestFile, bytes: ByteArray): ByteArray? = if (isExport(f)) null else when (f.role) {
        "photo" -> if (!o.includePhotos) null else JpegStripper.strip(bytes)?.also {
            originals[scrub.text(f.path)] = JsonObject(mapOf("originalSha256" to JsonPrimitive(f.sha256), "sha256" to JsonPrimitive(Sha256.hex(it))))
        } ?: run { removed += "photo.unstrippable"; null }
        "depth", "depth-confidence" -> if (o.includePhotos) bytes else null
        "pointcloud", "mesh" -> if (dataOnly) null else bytes
        "raw-log" -> if (dataOnly) null else bytes.decodeToString().lineSequence().filter { it.isNotEmpty() }.joinToString("") { line ->
            // A torn line cannot be searched field by field: an empty record takes its place, so the line numbers stay.
            (Jsons.parseObject(line)?.let { Jsons.compact(scrub.obj(it)) } ?: "{}".also { removed += "raw.torn-lines" }) + "\n"
        }.encodeToByteArray()
        "inspector-log" -> null
        "template" -> bytes   // content-addressed; the name is the hash of these exact bytes
        "photo-meta", "snapshot-plan", "snapshot-model", "snapshot-analysis", "calibration-observations", "export", "document" ->
            Jsons.parseObject(bytes.decodeToString())?.let { Jsons.compact(scrub.obj(it)).encodeToByteArray() } ?: unlessIdentifying(bytes)
        else -> unlessIdentifying(bytes)
    }

    override fun extraFiles(): List<Triple<String, String, ByteArray>> =
        if (originals.isEmpty()) emptyList()
        else listOf(Triple("exports/redaction/photo-originals.json", "document", Jsons.canonical(JsonObject(originals)).encodeToByteArray()))

    /** The title and fields of a newer app are free text too. */
    override fun manifestJson(o: JsonObject): JsonObject = scrub.obj(o)

    override fun manifest(m: ProjectManifest): ProjectManifest = m.copy(
        redaction = Redaction(o.profile, now, removed.toList(), scrub.saltedUsed,
            earlier = m.redaction?.let { listOf(it.copy(earlier = emptyList())) + it.earlier }.orEmpty()),
        createdBy = if (o.redactDeviceIds) m.createdBy.copy(deviceModel = null) else m.createdBy,
        lastWrittenBy = if (o.redactDeviceIds) m.lastWrittenBy.copy(deviceModel = null) else m.lastWrittenBy,
    )
}

internal fun JsonObject.encodeCompact(): String = ModelJson.json.encodeToString(JsonObject.serializer(), this)
