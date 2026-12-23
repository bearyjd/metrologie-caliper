package io.github.bearyjd.metrologie.cli

import io.github.bearyjd.metrologie.core.model.ToolInfo
import io.github.bearyjd.metrologie.project.Ledgers
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import io.github.bearyjd.metrologie.testing.fixtures.Fx
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProject
import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path.Companion.toOkioPath

private class Result(val exit: Int, val out: String, val err: String) {
    val errors: List<String> get() = out.lines().filter { it.startsWith("ERROR ") }
}

private fun invoke(vararg args: String): Result {
    val out = ByteArrayOutputStream()
    val err = ByteArrayOutputStream()
    val exit = run(args.toList(), PrintStream(out, true), PrintStream(err, true))
    return Result(exit, out.toString(), err.toString())
}

/** Every file and directory below [root] with its bytes and modification time. */
private fun snapshot(root: File): Map<String, String> = root.walkTopDown().associate {
    it.relativeTo(root).path to "${it.lastModified()} ${if (it.isFile) it.readBytes().joinToString(",") else "dir"}"
}

class VerifyTest {
    private val work = Files.createTempDirectory("verify-test-").toFile()
    private var n = 0

    @AfterTest fun cleanUp() { work.deleteRecursively() }

    private fun write(g: GoldenProject): File {
        val dir = File(work, "${g.name.replace(Regex("[^A-Za-z0-9]"), "-")}-${++n}")
        for ((rel, text) in g.files) File(dir, rel).also { it.parentFile.mkdirs() }.writeText(text)
        return dir
    }

    /** Verifies [input] and checks that nothing in the work directory changed. */
    private fun verify(input: File): Result {
        val before = snapshot(work)
        val r = invoke("verify", input.path)
        assertEquals(before, snapshot(work), "verify changed something on disk")
        return r
    }

    private fun lines(f: File) = f.readText().trimEnd('\n').split('\n')
    private fun File.writeLines(l: List<String>) = writeText(l.joinToString("\n") + "\n")

    /** Damages a fresh copy of [g] and expects exit 1 with an error naming [subject] as the first failing thing. */
    private fun damaged(g: GoldenProject, subject: String, message: String, damage: (File) -> Unit): Result {
        val dir = write(g)
        damage(dir)
        val r = verify(dir)
        assertEquals(Exit.FAILED, r.exit, "${g.name}: ${r.out}${r.err}")
        assertTrue(r.errors.any { it.startsWith("ERROR $subject: ") && message in it }, "${g.name}: expected $subject '$message' in\n${r.out}")
        assertContains(r.out, "FAILED: ")
        return r
    }

    private val ledger = "ledgers/measurements.jsonl"

    /** Written by the app before 2026-12-23 (see `RetakenPackageTest`): readings retaken, undone and corrected, an item waived and unwaived, and two phones with one boot id. */
    @Test fun packagesWithReplacedReadingsPass() {
        val files = File("../session/src/jvmTest/resources/from8486e59").listFiles()!!.filter { it.name.endsWith(".metrologie") }
        assertEquals(13, files.size)
        for (f in files) {
            val r = invoke("verify", f.path)
            assertEquals(Exit.OK, r.exit, "${f.name}: ${r.out}${r.err}")
            assertContains(r.out, "0 warning(s)")
        }
    }

    @Test fun intactGoldenProjectsPassAsDirectoriesAndArchives() {
        for (g in GoldenProjects.all()) {
            val dir = write(g)
            val r = verify(dir)
            assertEquals(Exit.OK, r.exit, "${g.name}: ${r.out}")
            assertContains(r.out, "OK: no integrity errors, 0 warning(s)")
            val a = verify(archive(dir))
            assertEquals(Exit.OK, a.exit, "${g.name}: ${a.out}")
        }
    }

    @Test fun flippedByteInALedgerLineNamesThatLine() {
        for (g in GoldenProjects.all()) {
            val last = lines(write(g).resolve(ledger)).lastIndex
            for (line in 0..last) damaged(g, "$ledger#$line", "") { dir ->
                val f = dir.resolve(ledger)
                // one byte of the boot id: the line stays a well formed entry, only the hashes can tell
                f.writeLines(lines(f).mapIndexed { i, l -> if (i == line) l.replaceFirst("b-fixture", "b-fixturf") else l })
            }
        }
    }

    @Test fun removedLedgerLineNamesTheEntry() {
        for (g in GoldenProjects.all()) {
            damaged(g, "$ledger#1", "seq is 2, expected 1") { dir ->
                val f = dir.resolve(ledger)
                f.writeLines(lines(f).filterIndexed { i, _ -> i != 1 })
            }
            val size = lines(write(g).resolve(ledger)).size
            damaged(g, "$ledger#${size - 1}", "the first missing entry is seq ${size - 1}") { dir ->
                val f = dir.resolve(ledger)
                f.writeLines(lines(f).dropLast(1))
            }
        }
    }

    @Test fun reorderedLinesNameTheFirstLineOutOfPlace() {
        for (g in GoldenProjects.all()) {
            val r = damaged(g, "$ledger#1", "seq is 2, expected 1") { dir ->
                val f = dir.resolve(ledger)
                val l = lines(f).toMutableList()
                l[1] = l[2].also { l[2] = l[1] }
                f.writeLines(l)
            }
            assertTrue(r.errors.first().startsWith("ERROR $ledger#1: "), r.out)
        }
    }

    @Test fun tornTailIsReportedAndNotRecovered() {
        for (g in GoldenProjects.all()) {
            val size = lines(write(g).resolve(ledger)).size
            // a partial append after the last entry
            damaged(g, "$ledger#$size", "torn tail") { dir -> dir.resolve(ledger).appendText("{\"seq\":$size,\"prev\":\"ab") }
            // the last entry cut in half
            damaged(g, "$ledger#${size - 1}", "torn tail") { dir ->
                val f = dir.resolve(ledger)
                f.writeText(f.readText().dropLast(lines(f).last().length / 2 + 1))
            }
        }
    }

    /** After the app recovers a torn tail the fragment stays in the file, so an entry's seq is no longer its line. */
    @Test fun findingsAfterARecoveredTornTailNameTheLineNotTheSeq() {
        for (g in GoldenProjects.all()) {
            val n = lines(write(g).resolve(ledger)).size
            // line n is the fragment, lines n+1 and n+2 hold seq n and n+1
            fun recovered(dir: File) = runBlocking {
                dir.resolve(ledger).appendText("{\"seq\":$n,\"prev\":\"ab")
                var ms = 500_000L
                val config = StoreConfig(ToolInfo("metrologie-cli-tests", "0.0.0-test", "foss", "none"), { Fx.stamp(++ms) })
                val store = ProjectStore.open(FileSystem.SYSTEM, dir.toOkioPath(), config)
                // payloads the model cannot decode: kept and quarantined, so they add warnings and no evidence
                for (id in listOf("later-1", "later-2")) store.putRaw(Ledgers.MEASUREMENTS, id, JsonObject(emptyMap()))
                store.close()
            }
            fun damagedAfter(line: Int, message: String, edit: (List<String>) -> List<String>) =
                damaged(g, "$ledger#$line", message) { dir ->
                    recovered(dir)
                    val f = dir.resolve(ledger)
                    f.writeLines(edit(lines(f)))
                }
            fun List<String>.changed(at: Int) = mapIndexed { i, l -> if (i == at) l.replace("\"revision\":1", "\"revision\":4") else l }

            val intact = write(g).also { recovered(it) }
            val r = verify(intact)
            assertEquals(Exit.OK, r.exit, "${g.name}: ${r.out}")
            assertContains(r.out, "WARNING $ledger#${n + 1}: quarantined")
            assertContains(r.out, "WARNING $ledger#${n + 2}: quarantined")

            damagedAfter(n + 2, "does not match manifest headHash") { it.changed(n + 2) }
            damagedAfter(n + 1, "line was changed") { it.changed(n + 1) }
            damagedAfter(n + 2, "first missing entry is seq ${n + 1}") { it.dropLast(1) }
            damagedAfter(n + 1, "first missing entry is seq $n") { it.dropLast(2) }
            // cut back through the fragment: the first missing entry still belongs after the line it took
            damagedAfter(n + 1, "first missing entry is seq $n") { it.take(n) }
        }
    }

    @Test fun missingBlobNamesTheFile() {
        for (g in GoldenProjects.all()) for (path in g.manifest.files.map { it.path }) {
            damaged(g, path, "missing") { dir -> assertTrue(dir.resolve(path).delete()) }
        }
    }

    @Test fun flippedByteInABlobNamesTheFile() {
        for (g in GoldenProjects.all()) for (path in g.manifest.files.map { it.path }) {
            damaged(g, path, "sha256") { dir -> flip(dir.resolve(path), 3) }
        }
    }

    @Test fun badManifestHashIsReportedFromEitherSide() {
        for (g in GoldenProjects.all()) {
            damaged(g, "manifest.json", "differs from manifest.sha256") { dir -> dir.resolve("manifest.sha256").writeText("0".repeat(64)) }
            damaged(g, "manifest.json", "differs from manifest.sha256") { dir ->
                val f = dir.resolve("manifest.json")
                f.writeText(f.readText().replace("metrologie-fixtures", "metrologie-fixturez"))
            }
            damaged(g, "manifest.sha256", "missing") { dir -> assertTrue(dir.resolve("manifest.sha256").delete()) }
            damaged(g, "manifest.json", "") { dir -> dir.resolve("manifest.json").writeText("{ not json") }
            damaged(g, "manifest.json", "missing") { dir -> assertTrue(dir.resolve("manifest.json").delete()) }
        }
    }

    @Test fun anUnlistedFileIsAWarningOnly() {
        val dir = write(GoldenProjects.block())
        dir.resolve("note.txt").writeText("x")
        val r = verify(dir)
        assertEquals(Exit.OK, r.exit, r.out)
        assertContains(r.out, "WARNING note.txt: ")
    }

    @Test fun damagedArchivesFail() {
        val g = GoldenProjects.fourHolePlate()
        val good = archive(write(g))
        val path = g.manifest.files.first().path

        fun rewritten(edit: (String, ByteArray) -> ByteArray?): File {
            val out = File(work, "edited-${++n}.metrologie")
            ZipOutputStream(out.outputStream()).use { z ->
                ZipInputStream(good.inputStream()).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        val bytes = edit(e.name, zin.readBytes()) ?: continue
                        z.putNextEntry(ZipEntry(e.name)); z.write(bytes); z.closeEntry()
                    }
                }
            }
            return out
        }
        val missing = verify(rewritten { name, b -> b.takeIf { name != path } })
        assertEquals(Exit.FAILED, missing.exit, missing.out)
        assertContains(missing.out, "ERROR $path: ")
        val changed = verify(rewritten { name, b -> if (name == path) b + 0x20.toByte() else b })
        assertEquals(Exit.FAILED, changed.exit, changed.out)
        assertContains(changed.out, "ERROR $path: ")

        // a byte flipped inside the compressed data of the first entry, the manifest
        val flipped = File(work, "flipped.metrologie").also { good.copyTo(it); flip(it, 30 + "manifest.json".length + 20) }
        val r = verify(flipped)
        assertEquals(Exit.FAILED, r.exit, r.out)
        assertContains(r.out, "manifest.json")

        val cut = File(work, "cut.metrologie").also { it.writeBytes(good.readBytes().let { b -> b.copyOf(b.size - 30) }) }
        assertEquals(Exit.FAILED, verify(cut).exit)

        val notZip = File(work, "not.metrologie").also { it.writeText("hello") }
        assertEquals(Exit.FAILED, verify(notZip).exit)
    }

    @Test fun usageAndMissingInputExitWithTwo() {
        assertEquals(Exit.NOT_VERIFIED, invoke().exit)
        assertEquals(Exit.NOT_VERIFIED, invoke("verify").exit)
        assertEquals(Exit.NOT_VERIFIED, invoke("repair", work.path).exit)
        val r = invoke("verify", File(work, "nope").path)
        assertEquals(Exit.NOT_VERIFIED, r.exit)
        assertContains(r.err, "no such file")
        assertEquals(Exit.OK, invoke("--help").exit)
    }

    private fun flip(f: File, at: Int) {
        val b = f.readBytes()
        b[at] = (b[at].toInt() xor 1).toByte()
        f.writeBytes(b)
    }

    private fun archive(dir: File): File {
        val out = File(work, "${dir.name}.metrologie")
        val rel = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }
            .sortedBy { if (it == "manifest.json") "" else it }.toList()
        ZipArchiveCodec.write(FileSystem.SYSTEM, dir.toOkioPath(), rel, out.toOkioPath())
        return out
    }
}
