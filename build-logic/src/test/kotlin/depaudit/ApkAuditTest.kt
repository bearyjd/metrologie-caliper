package depaudit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkAuditTest {
    @get:Rule val temp = TemporaryFolder()

    /** An ELF header with one PT_LOAD segment per alignment, after one segment of another type. */
    private fun elf(wide: Boolean, vararg alignments: Int): ByteArray {
        val header = if (wide) 64 else 52
        val size = if (wide) 56 else 32
        val data = ByteBuffer.allocate(header + size * (alignments.size + 1)).order(ByteOrder.LITTLE_ENDIAN)
        data.put(byteArrayOf(0x7f, 0x45, 0x4c, 0x46, if (wide) 2 else 1, 1))
        if (wide) data.putLong(0x20, header.toLong()) else data.putInt(0x1c, header)
        data.putShort(if (wide) 0x36 else 0x2a, size.toShort())
        data.putShort(if (wide) 0x38 else 0x2c, (alignments.size + 1).toShort())
        data.putInt(header, 6) // PT_PHDR, alignment 0
        alignments.forEachIndexed { i, alignment ->
            val at = header + size * (i + 1)
            data.putInt(at, 1)
            if (wide) data.putLong(at + 0x30, alignment.toLong()) else data.putInt(at + 0x1c, alignment)
        }
        return data.array()
    }

    private fun apk(name: String, content: ByteArray, stored: Boolean = false, dataOffset: Int = 0): File = temp.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            val entry = ZipEntry(name)
            if (stored) {
                entry.method = ZipEntry.STORED
                entry.size = content.size.toLong()
                entry.crc = CRC32().apply { update(content) }.value
                // One extra field pads the local header so that the data starts where the test wants it.
                val padding = dataOffset - 30 - name.length
                if (padding >= 4) entry.extra = ByteBuffer.allocate(padding).order(ByteOrder.LITTLE_ENDIAN).putShort(0x7777).putShort((padding - 4).toShort()).array()
            }
            zip.putNextEntry(entry)
            zip.write(content)
        }
    }

    private fun problems(file: File, vararg locked: LockedModel) = ApkAudit.problems(file, locked.toList())

    @Test fun `aligned libraries pass, 32 and 64 bit`() {
        for (wide in listOf(true, false)) {
            assertEquals(listOf(16384L, 65536L), ApkAudit.loadAlignments(elf(wide, 16384, 65536)))
            assertEquals(emptyList<String>(), problems(apk("lib/x/liba.so", elf(wide, 16384, 65536), stored = true, dataOffset = 16384)))
        }
    }

    @Test fun `one 4 KB segment fails, 32 and 64 bit, compressed or not`() {
        for (wide in listOf(true, false)) {
            val found = problems(apk("lib/x/liba.so", elf(wide, 16384, 4096)))
            assertEquals(listOf("lib/x/liba.so: LOAD segment aligned to 4096 bytes, not 16 KB"), found)
        }
    }

    @Test fun `a stored library off the 16 KB boundary fails`() {
        assertEquals(
            listOf("lib/x/liba.so: starts at byte 4096 of the APK, not on a 16 KB boundary"),
            problems(apk("lib/x/liba.so", elf(true, 16384), stored = true, dataOffset = 4096)),
        )
    }

    @Test fun `an unreadable library fails and a hidden one is still checked`() {
        val broken = listOf("text".toByteArray(), elf(true, 16384).copyOf(70), elf(true))
        for (content in broken) assertEquals(listOf("lib/x/liba.so: not a readable ELF library"), problems(apk("lib/x/liba.so", content)))
        assertEquals(1, problems(apk("assets/tool", elf(true, 4096))).size)
    }

    @Test fun `weights are recognised by extension, header or size`() {
        val zeros = ByteArray(16)
        for (name in listOf("assets/a.tflite", "res/aB.onnx", "a.BIN", "assets/x/a.safetensors")) assertTrue(name, ApkAudit.looksLikeWeight(name, zeros))
        assertTrue(ApkAudit.looksLikeWeight("assets/a.dat", "\u0000\u0000\u0000\u0000TFL3".toByteArray()))
        assertTrue(ApkAudit.looksLikeWeight("assets/a", "GGUF1234".toByteArray()))
        assertTrue(ApkAudit.looksLikeWeight("assets/a.dat", ByteArray(ApkAudit.LARGE.toInt())))
        val large = ByteArray(ApkAudit.LARGE.toInt())
        for (name in listOf("classes12.dex", "resources.arsc", "DebugProbesKt.bin", "res/a.webp")) assertEquals(name, false, ApkAudit.looksLikeWeight(name, large))
        assertEquals(false, ApkAudit.looksLikeWeight("assets/dexopt/baseline.prof", zeros))
    }

    @Test fun `a weight passes only with its own hash in the lock`() {
        val weight = "weights".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(weight).joinToString("") { "%02x".format(it) }
        val file = apk("assets/a.tflite", weight)
        assertEquals(listOf("assets/a.tflite: looks like a model weight and is not in models.lock (sha256 $hash)"), problems(file))
        assertEquals(1, problems(file, LockedModel("a.tflite", "0".repeat(64))).size)
        assertEquals(emptyList<String>(), problems(file, LockedModel("a.tflite", hash)))
    }

    @Test fun `lock lines are complete and allowed`() {
        val hash = "a".repeat(64)
        fun line(sha: String = hash, licence: String = "Apache-2.0", url: String = "https://example.org/a", date: String = "2026-12-22", share: String = "yes") =
            "# comment\n\na.tflite | $sha | $licence | $url | $date | $share\n"
        assertEquals(listOf(LockedModel("a.tflite", hash)), parseModelsLock(line()))
        val bad = listOf(line(sha = "abc"), line(licence = "CC-BY-NC-4.0"), line(licence = ""), line(url = "?"), line(date = "2026-13-01"), line(share = "no"), "a.tflite | $hash")
        for (text in bad) assertThrows(text, IllegalArgumentException::class.java) { parseModelsLock(text) }
    }
}
