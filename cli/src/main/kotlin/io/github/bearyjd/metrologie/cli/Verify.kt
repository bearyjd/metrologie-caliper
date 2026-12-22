package io.github.bearyjd.metrologie.cli

import io.github.bearyjd.metrologie.project.ArchiveException
import io.github.bearyjd.metrologie.project.ImportLimits
import io.github.bearyjd.metrologie.project.Problem
import io.github.bearyjd.metrologie.project.Severity
import io.github.bearyjd.metrologie.project.ZipArchiveCodec
import io.github.bearyjd.metrologie.project.verifyProject
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import java.util.zip.ZipFile
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** Exit codes of `metrologie verify`. */
public object Exit {
    public const val OK: Int = 0
    /** The input was read and failed verification. */
    public const val FAILED: Int = 1
    /** Nothing was verified: bad arguments, no such input, or it could not be read. */
    public const val NOT_VERIFIED: Int = 2
}

private const val USAGE = """usage: metrologie verify <project directory | file.metrologie>

Checks the manifest hash, the listed files, the ledger hash chains and checkpoints, raw log sequence numbers and the
data model invariants. Nothing is repaired and the input is not written to. An archive is unpacked into a temporary
directory that is removed afterwards. Ledger entries are named file#line, counting from 0.

exit status: 0 no errors (warnings allowed), 1 verification failed, 2 nothing was verified"""

/** A finding about the archive container itself, before or besides the project checks. */
private class Finding(val error: Boolean, val subject: String, val message: String)

private fun Problem.finding() = Finding(severity == Severity.ERROR, subject, message)

/** Runs the command and returns its exit status. */
public fun run(args: List<String>, out: PrintStream, err: PrintStream): Int {
    if (args == listOf("--help") || args == listOf("-h")) { out.println(USAGE); return Exit.OK }
    if (args.size != 2 || args[0] != "verify") { err.println(USAGE); return Exit.NOT_VERIFIED }
    val input = File(args[1]).absoluteFile
    if (!input.isDirectory && !input.isFile) { err.println("metrologie: no such file or directory: ${args[1]}"); return Exit.NOT_VERIFIED }
    val findings = try {
        if (input.isDirectory) verifyDirectory(input) else verifyArchive(input)
    } catch (e: IOException) {
        err.println("metrologie: could not read ${args[1]}: ${e.message}")
        return Exit.NOT_VERIFIED
    }
    for (f in findings) out.println("${if (f.error) "ERROR" else "WARNING"} ${f.subject}: ${f.message}")
    val errors = findings.count { it.error }
    val warnings = findings.size - errors
    return if (errors > 0) {
        out.println("FAILED: $errors error(s), $warnings warning(s)")
        Exit.FAILED
    } else {
        out.println("OK: no integrity errors, $warnings warning(s)")
        Exit.OK
    }
}

private fun verifyDirectory(dir: File): List<Finding> =
    verifyProject(FileSystem.SYSTEM, dir.canonicalFile.toOkioPath()).map { it.finding() }

/** Unpacks with the import safety rules into a fresh temporary directory, verifies that, and removes it. */
private fun verifyArchive(file: File): List<Finding> {
    val tmp = Files.createTempDirectory("metrologie-verify-").toFile()
    try {
        val dir = tmp.canonicalFile.toOkioPath()
        val extracted = try {
            ZipArchiveCodec.extract(FileSystem.SYSTEM, file.toOkioPath(), dir, ImportLimits())
        } catch (e: ArchiveException) {
            return listOf(Finding(true, file.name, "unsafe or damaged archive: ${e.message}"))
        } catch (e: IllegalArgumentException) {   // an entry name that is not valid UTF-8
            return listOf(Finding(true, file.name, "damaged archive: ${e.message}"))
        }
        val problems = verifyProject(FileSystem.SYSTEM, dir)
        return containerFindings(file, extracted.toSet()) + problems.map { it.finding() }
    } finally {
        tmp.deleteRecursively()
    }
}

/**
 * The codec reads the archive front to back and stops silently at a damaged entry header or a cut-off end. The central
 * directory at the end of the file says which entries there should be.
 */
private fun containerFindings(file: File, extracted: Set<String>): List<Finding> = try {
    ZipFile(file).use { zip ->
        zip.entries().asSequence().filter { !it.isDirectory && it.name !in extracted }
            .map { Finding(true, it.name, "in the archive directory but could not be unpacked") }.toList()
    }
} catch (e: IOException) {
    listOf(Finding(true, file.name, "archive is incomplete or not a ZIP file: ${e.message}"))
}
