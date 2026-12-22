package depaudit

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** A line of `config/models.lock`: a model weight that may be bundled. Matched by content, because resource shrinking renames files. */
data class LockedModel(val file: String, val sha256: String)

fun parseModelsLock(text: String): List<LockedModel> = text.lines().withIndex()
    .filter { (_, line) -> line.isNotBlank() && !line.startsWith("#") }
    .map { (index, line) ->
        val where = "models.lock:${index + 1}"
        val fields = line.split("|").map { it.trim() }
        require(fields.size == 6) { "$where: expected file | sha256 | SPDX licence | source URL | date verified | redistributable" }
        val (file, sha256, licence, url, date) = fields
        require(file.isNotEmpty()) { "$where: no file name" }
        require(sha256.matches(Regex("[0-9a-f]{64}"))) { "$where: SHA-256 must be 64 lower-case hex digits" }
        require(licence in Licences.ALLOWED) { "$where: licence \"$licence\" is not on the allow-list" }
        require(url.startsWith("https://")) { "$where: source URL must start with https://" }
        require(runCatching { LocalDate.parse(date) }.isSuccess) { "$where: date verified must be YYYY-MM-DD" }
        require(fields[5] == "yes") { "$where: a bundled weight must be redistributable (\"yes\")" }
        LockedModel(file, sha256)
    }

object ApkAudit {
    const val PAGE = 16 * 1024L

    /** ASSUMED: any other file at least this big could be a weight in a format not listed here. */
    const val LARGE = 1024 * 1024L

    private val WEIGHT_EXTENSIONS = setOf(
        "tflite", "lite", "litertlm", "task", "onnx", "ort", "pt", "pth", "ptl", "pte", "safetensors", "gguf", "ggml", "pb", "binarypb",
        "caffemodel", "weights", "param", "mnn", "dlc", "h5", "hdf5", "keras", "npy", "npz", "ckpt", "mlmodel", "nnue", "bin",
    )
    private val MEDIA_EXTENSIONS = setOf("png", "webp", "jpg", "jpeg", "gif", "ttf", "otf", "ogg", "mp3", "wav", "mp4", "webm")

    /** Not weights: the debugger stub of kotlinx-coroutines, compiled code and the resource table. */
    private val KNOWN = Regex("DebugProbesKt\\.bin|classes\\d*\\.dex|resources\\.arsc")

    fun problems(apk: File, locked: List<LockedModel>): List<String> {
        val bytes = apk.readBytes()
        val offsets = dataOffsets(bytes)
        val hashes = locked.map { it.sha256 }.toSet()
        return ZipFile(apk).use { zip ->
            zip.entries().toList().filter { !it.isDirectory }.flatMap { entry ->
                val content = zip.getInputStream(entry).use { it.readBytes() }
                if (entry.name.endsWith(".so") || content.startsWith(ELF)) {
                    libraryProblems(entry, content, offsets.getValue(entry.name))
                } else if (looksLikeWeight(entry.name, content) && sha256(content) !in hashes) {
                    listOf("${entry.name}: looks like a model weight and is not in models.lock (sha256 ${sha256(content)})")
                } else {
                    emptyList()
                }
            }
        }
    }

    fun looksLikeWeight(path: String, content: ByteArray): Boolean {
        if (KNOWN.matches(path)) return false
        val extension = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return extension in WEIGHT_EXTENSIONS || content.startsWith(GGUF) || content.drop4StartsWith(TFLITE) ||
            (content.size >= LARGE && extension !in MEDIA_EXTENSIONS)
    }

    private fun libraryProblems(entry: ZipEntry, content: ByteArray, offset: Long): List<String> = buildList {
        val alignments = runCatching { loadAlignments(content) }.getOrNull()
        when {
            alignments.isNullOrEmpty() -> add("${entry.name}: not a readable ELF library")
            alignments.any { it < PAGE || it % PAGE != 0L } -> add("${entry.name}: LOAD segment aligned to ${alignments.min()} bytes, not 16 KB")
        }
        // Only a stored library is mapped straight from the APK; a compressed one is extracted first.
        if (entry.method == ZipEntry.STORED && offset % PAGE != 0L) add("${entry.name}: starts at byte $offset of the APK, not on a 16 KB boundary")
    }

    /** `p_align` of every PT_LOAD segment of a little-endian ELF file, 32 or 64 bit. */
    fun loadAlignments(elf: ByteArray): List<Long> {
        require(elf.startsWith(ELF) && elf[5] == 1.toByte()) { "not a little-endian ELF file" }
        val data = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        val wide = elf[4] == 2.toByte()
        val table = if (wide) data.getLong(0x20).toInt() else data.getInt(0x1c)
        val size = data.getShort(if (wide) 0x36 else 0x2a).toInt()
        val count = data.getShort(if (wide) 0x38 else 0x2c).toInt()
        return (0 until count).map { table + it * size }.filter { data.getInt(it) == 1 }
            .map { if (wide) data.getLong(it + 0x30) else data.getInt(it + 0x1c).toLong() }
    }

    /** Where the data of each entry starts. java.util.zip does not tell. An APK in Zip64 format is out of range here and fails. */
    fun dataOffsets(zip: ByteArray): Map<String, Long> {
        val data = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN)
        val end = (zip.size - 22 downTo 0).first { data.getInt(it) == 0x06054b50 }
        var at = data.getInt(end + 16)
        return (0 until data.getShort(end + 10).toUShort().toInt()).associate {
            require(data.getInt(at) == 0x02014b50) { "damaged zip directory" }
            val nameLength = data.getShort(at + 28).toUShort().toInt()
            val name = String(zip, at + 46, nameLength, Charsets.UTF_8)
            val local = data.getInt(at + 42)
            at += 46 + nameLength + data.getShort(at + 30).toUShort().toInt() + data.getShort(at + 32).toUShort().toInt()
            name to local + 30L + data.getShort(local + 26).toUShort().toInt() + data.getShort(local + 28).toUShort().toInt()
        }
    }

    private fun sha256(content: ByteArray) = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    private val ELF = byteArrayOf(0x7f, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())
    private val GGUF = "GGUF".toByteArray()
    private val TFLITE = "TFL3".toByteArray()

    private fun ByteArray.startsWith(magic: ByteArray) = size >= magic.size && magic.indices.all { this[it] == magic[it] }
    private fun ByteArray.drop4StartsWith(magic: ByteArray) = size >= 8 && magic.indices.all { this[it + 4] == magic[it] }
}
