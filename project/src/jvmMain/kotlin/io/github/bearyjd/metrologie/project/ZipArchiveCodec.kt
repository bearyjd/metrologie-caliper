package io.github.bearyjd.metrologie.project

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import okio.FileSystem
import okio.Path
import okio.buffer

/**
 * `.metrologie` ZIP codec on the JVM (PROJECT_FORMAT section 2). Already-compressed blobs (JPEG, PNG, zstd, GLB) use
 * the STORED method, JSON and JSONL use deflate. Entries get a fixed timestamp so identical content yields identical
 * archives. Extraction streams to disk and enforces [ImportLimits] and [ProjectPaths.problem].
 */
public object ZipArchiveCodec : ArchiveCodec {
    private const val FIXED_TIME_MILLIS: Long = 315_532_800_000L   // 1980-01-01T00:00:00Z
    private val stored = setOf("jpg", "jpeg", "png", "zst", "glb", "zip")

    override fun write(fs: FileSystem, root: Path, relPaths: List<String>, dest: Path) {
        dest.parent?.let { fs.createDirectories(it) }
        fs.sink(dest).buffer().outputStream().use { raw ->
            ZipOutputStream(raw).use { zip ->
                for (rel in relPaths) {
                    ProjectPaths.problem(rel)?.let { throw ArchiveException("refusing to write '$rel': $it") }
                    val bytes = fs.read(root / rel) { readByteArray() }
                    val e = ZipEntry(rel)
                    e.time = FIXED_TIME_MILLIS
                    if (rel.substringAfterLast('.', "").lowercase() in stored) {
                        e.method = ZipEntry.STORED
                        e.size = bytes.size.toLong()
                        e.compressedSize = bytes.size.toLong()
                        e.crc = CRC32().also { it.update(bytes) }.value
                    } else e.method = ZipEntry.DEFLATED
                    zip.putNextEntry(e)
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }
    }

    override fun extract(fs: FileSystem, archive: Path, dest: Path, limits: ImportLimits): List<String> {
        val seen = HashSet<String>()
        val out = mutableListOf<String>()
        var total = 0L
        fs.source(archive).buffer().inputStream().use { raw ->
            ZipInputStream(raw).use { zip ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name
                    ProjectPaths.problem(name)?.let { throw ArchiveException("entry '$name': $it") }
                    if (!seen.add(name.lowercase())) throw ArchiveException("duplicate or case-colliding entry '$name'")
                    if (seen.size > limits.maxEntries) throw ArchiveException("more than ${limits.maxEntries} entries")
                    val target = dest / name
                    target.parent?.let { fs.createDirectories(it) }
                    var size = 0L
                    fs.sink(target).buffer().use { sink ->
                        while (true) {
                            // a damaged entry (bad CRC, broken deflate stream, cut off) is named, not thrown as a bare I/O error
                            val n = try { zip.read(buf) }
                            catch (x: ZipException) { throw ArchiveException("entry '$name' is damaged: ${x.message}") }
                            catch (x: EOFException) { throw ArchiveException("entry '$name' is cut off") }
                            if (n < 0) break
                            size += n
                            total += n
                            if (size > limits.maxEntryBytes) throw ArchiveException("entry '$name' exceeds ${limits.maxEntryBytes} bytes")
                            if (total > limits.maxTotalBytes) throw ArchiveException("archive exceeds ${limits.maxTotalBytes} bytes")
                            sink.write(buf, 0, n)
                        }
                    }
                    val compressed = e.compressedSize
                    if (size > (1L shl 20) && compressed > 0 && size / compressed > limits.maxRatio)
                        throw ArchiveException("entry '$name' decompression ratio ${size / compressed} exceeds ${limits.maxRatio}")
                    out += name
                }
            }
        }
        return out
    }
}
