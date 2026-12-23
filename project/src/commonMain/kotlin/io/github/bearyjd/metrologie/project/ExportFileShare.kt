package io.github.bearyjd.metrologie.project

import io.github.bearyjd.metrologie.core.model.ModelJson
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import okio.FileSystem
import okio.Path

/**
 * Copy of one stored export file for another app, with the identifiers a SHARE package replaces replaced the same way (the aliases
 * are the same too). Everything else in the file is kept byte for byte, and the stored file is only read.
 */
public object ExportFileShare {
    private val textTypes = setOf("scad", "py", "fcmacro", "svg", "dxf", "txt", "md")

    /**
     * Writes the copy of the listed export file [path] (`exports/<exportId>/<name>`) to [dest] and returns what was replaced (empty
     * when the copy equals the stored file). Throws [ProjectException] and leaves no file when the path is not a listed export, or
     * when an identifier is in a place that cannot be rewritten: the file is then not to be shared.
     */
    public fun copy(fs: FileSystem, store: ProjectStore, path: String, dest: Path): List<String> {
        if (store.blobs("export").none { it.path == path } || !path.startsWith("exports/")) throw ProjectException("'$path' is not an export file of this project")
        val stored = store.readBlob(path)
        val copy = redact(path.substringAfterLast('/'), stored, scrubber(fs, store.root))
        dest.parent?.let(fs::createDirectories)
        try {
            fs.write(dest) { write(copy) }
        } catch (t: Throwable) {
            try { fs.delete(dest, mustExist = false) } catch (_: Exception) { }
            throw t
        }
        return if (copy === stored) emptyList() else REMOVED
    }

    private val REMOVED = listOf("instrument.serial", "ble.mac")

    /** Learns in the order a SHARE package does, so both use the same aliases. */
    private fun scrubber(fs: FileSystem, root: Path) = Scrubber(redactDeviceModel = true, salt = null).also { s ->
        for (rel in Disk.ledgerFiles(fs, root)) ScannedFile.scan(fs.readBytes(root / rel)).entries.forEach { s.learn(it.json) }
        for (rel in fs.filesUnder(root, ProjectPaths.RAW_DIR)) if (rel.endsWith(".jsonl"))
            fs.readBytes(root / rel).decodeToString().lineSequence().forEach { line -> if (line.isNotEmpty()) Jsons.parseObject(line)?.let { s.learn(it) } }
    }

    internal fun redact(name: String, bytes: ByteArray, s: Scrubber): ByteArray {
        val type = name.substringAfterLast('.', "").lowercase()
        return when {
            type == "json" || type == "jsonl" -> text(bytes) { t -> json(t, s).let { if (it != t && name == "export.json") it.replaceFirst("\"redactions\": []", REDACTIONS) else it } }
            type == "csv" -> text(bytes) { csv(it, s) }
            type in textTypes -> text(bytes) { s.text(it, code = true) }
            type == "stl" && bytes.size >= STL_HEADER -> stl(bytes, s)
            // The metadata stands before the mesh. The app writes no instrument there; if one is found, the package is not taken apart.
            type == "3mf" -> { refuseIf(name, latin1(bytes, meshStart(bytes)).let { s.text(it, code = true) != it }); bytes }
            else -> { refuseIf(name, s.holdsIdentifier(bytes)); bytes }
        }
    }

    private fun refuseIf(name: String, found: Boolean) {
        if (found) throw ProjectException("$name names the instrument in a place that cannot be changed, so it was not shared")
    }

    private const val STL_HEADER = 80
    private const val REDACTIONS = "\"redactions\": [\"instrument.serial\", \"ble.mac\"]"

    private inline fun text(bytes: ByteArray, change: (String) -> String): ByteArray {
        val before = bytes.decodeToString()
        val after = change(before)
        return if (after == before) bytes else after.encodeToByteArray()
    }

    private fun latin1(b: ByteArray, end: Int): String = CharArray(end) { (b[it].toInt() and 0xff).toChar() }.concatToString()

    /** Only the 80 header bytes of a binary STL are text; the rest is numbers. */
    private fun stl(bytes: ByteArray, s: Scrubber): ByteArray {
        val header = latin1(bytes, STL_HEADER)
        val clean = s.text(header, code = true)
        if (clean == header) return bytes
        return bytes.copyOf().also { out -> for (i in 0 until STL_HEADER) out[i] = (clean.getOrNull(i) ?: ' ').code.toByte() }
    }

    private fun meshStart(b: ByteArray): Int {
        val tag = "<mesh".encodeToByteArray()
        for (i in 0..b.size - tag.size) if (tag.indices.all { b[i + it] == tag[it] }) return i
        return b.size
    }

    /** One value of a data file. Raw frame bytes (hex, several joined by `;`) that hold an identifier are emptied, as in a SHARE package. */
    private fun value(v: String, s: Scrubber): String {
        val frames = v.split(';')
        if (frames.all(::isHex) && frames.any { it.length >= 8 }) return frames.joinToString(";") { if (it.length >= 8 && s.holdsIdentifier(bytes(it))) "" else it }
        return s.text(v)
    }

    private fun isHex(h: String) = h.length % 2 == 0 && h.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** Rewrites the string literals that need it; numbers, order and layout stay as they are. */
    private fun json(t: String, s: Scrubber): String = buildString(t.length) {
        var i = 0
        var key: String? = null
        while (i < t.length) {
            if (t[i] != '"') { append(t[i++]); continue }
            var end = i + 1
            while (end < t.length && t[end] != '"') end += if (t[end] == '\\') 2 else 1
            end = minOf(end + 1, t.length)
            val literal = t.substring(i, end)
            val content = try { ModelJson.json.parseToJsonElement(literal).jsonPrimitive.content } catch (_: Exception) { literal }
            i = end
            var next = end
            while (next < t.length && t[next].isWhitespace()) next++
            val isKey = t.getOrNull(next) == ':'
            val clean = if (!isKey && key != null && Scrubber.isSerialKey(key)) s.serialAlias(content) else value(content, s)
            append(if (clean == content) literal else JsonPrimitive(clean).toString())
            if (isKey) key = content
        }
    }

    /** Rewrites the fields that need it. Comment lines have no quoted fields, so their pieces between commas are fields like any other. */
    private fun csv(t: String, s: Scrubber): String = buildString(t.length) {
        var i = 0
        while (i < t.length) {
            val c = t[i]
            if (c == ',' || c == '\n' || c == '\r') { append(c); i++; continue }
            var end = i
            if (c == '"') {
                end++
                while (end < t.length) { if (t[end] == '"') { if (t.getOrNull(end + 1) == '"') end++ else break }; end++ }
                end = minOf(end + 1, t.length)
            } else while (end < t.length && t[end] !in ",\n\r") end++
            val field = t.substring(i, end)
            val quoted = c == '"' && field.length >= 2
            val content = if (quoted) field.substring(1, field.length - 1).replace("\"\"", "\"") else field
            val clean = value(content, s)
            append(if (clean == content) field else if (quoted) "\"" + clean.replace("\"", "\"\"") + "\"" else clean)
            i = end
        }
    }
}
