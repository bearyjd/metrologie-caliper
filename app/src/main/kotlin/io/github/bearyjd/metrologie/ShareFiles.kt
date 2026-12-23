package io.github.bearyjd.metrologie

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream

/**
 * File handling for share and import (no broad storage permission: shares go through a `FileProvider` with a read
 * grant, imports through the system document picker). The path logic is pure and unit tested; the Intent and
 * provider calls are UNVERIFIED on a device.
 */
object ShareFiles {
    private val safeSegment = Regex("[A-Za-z0-9._-]+")

    const val SHARES_DIR = "shares"
    const val IMPORTS_DIR = "imports"
    const val PACKAGE_EXTENSION = "metrologie"

    /** Earlier shares younger than this are kept: the receiving app may still be reading or uploading them. */
    const val SHARE_RETENTION_MS: Long = 24L * 60 * 60 * 1000
    const val BOARD_PREFIX = "metrologie-board-"
    const val BOARD_RETENTION_MS: Long = SHARE_RETENTION_MS

    /** `<cache>/shares/<name>.metrologie`; the directory is created and shares older than [SHARE_RETENTION_MS] are removed (they are copies). */
    fun newShareDestination(cacheDir: File, wallMs: Long): File {
        val dir = File(cacheDir, SHARES_DIR).also { it.mkdirs() }
        dir.listFiles()?.forEach { if (wallMs - it.lastModified() > SHARE_RETENTION_MS) it.delete() }
        return File(dir, "project-$wallMs.$PACKAGE_EXTENSION")
    }

    /** `<cache>/imports/import-<ms>.metrologie`, after removing earlier imported copies. */
    fun newImportCopy(cacheDir: File, wallMs: Long): File {
        val dir = File(cacheDir, IMPORTS_DIR).also { it.mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "import-$wallMs.$PACKAGE_EXTENSION")
    }

    /**
     * Writes the printable board [svg] to `<cache>/shares/metrologie-board-<page>-<wallMs>.svg`: a unique name per share, so a
     * receiving app still holding an earlier URI is not overwritten. Earlier board files are pruned first (they are copies).
     */
    fun writeBoardSvg(cacheDir: File, pageName: String, svg: String, wallMs: Long): File =
        writeBoardFile(cacheDir, pageName, "svg", svg.toByteArray(Charsets.UTF_8), wallMs)

    /** Same as [writeBoardSvg] for the exact-size PDF (`...-<page>-<ms>.pdf`). */
    fun writeBoardPdf(cacheDir: File, pageName: String, pdf: ByteArray, wallMs: Long): File =
        writeBoardFile(cacheDir, pageName, "pdf", pdf, wallMs)

    private fun writeBoardFile(cacheDir: File, pageName: String, extension: String, bytes: ByteArray, wallMs: Long): File {
        require(safeSegment.matches(pageName)) { "unsafe page name" }
        val dir = File(cacheDir, SHARES_DIR).also { it.mkdirs() }
        dir.listFiles()?.forEach { if (it.name.startsWith(BOARD_PREFIX) && wallMs - it.lastModified() > BOARD_RETENTION_MS) it.delete() }
        return File(dir, "$BOARD_PREFIX${pageName.lowercase()}-$wallMs.$extension").also { it.writeBytes(bytes) }
    }

    /**
     * Name for a shared copy of an exported file. Geometry files (`stl`, `scad`, `3mf`) from a PLACEHOLDER-labelled bundle get
     * `_PLACEHOLDER` before the extension so the label survives outside the app; other files and unlabelled bundles keep
     * their name. Only the shared copy is renamed: the bundle on disk and its manifest are unchanged.
     */
    fun shareName(name: String, placeholderLabelled: Boolean): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val stem = name.substringBeforeLast('.')
        if (!placeholderLabelled || ext !in setOf("stl", "scad", "3mf") || name.indexOf('.') < 0 || stem.endsWith(PLACEHOLDER_SUFFIX)) return name
        return "$stem$PLACEHOLDER_SUFFIX.${name.substringAfterLast('.')}"
    }

    const val PLACEHOLDER_SUFFIX = "_PLACEHOLDER"

    /**
     * Where the copy of the exported file [name] goes: `<cache>/shares/stage-<ms>/<shareName>`; older shares are pruned. Only the place:
     * the session writes the copy (`UserEvent.ShareExportFile`), because a stored export names the instrument with its serial.
     */
    fun newStagedFile(cacheDir: File, name: String, placeholderLabelled: Boolean, wallMs: Long): File {
        val shares = File(cacheDir, SHARES_DIR).also { it.mkdirs() }
        shares.listFiles()?.forEach { if (it.isDirectory && it.name.startsWith(STAGE_PREFIX) && wallMs - it.lastModified() > SHARE_RETENTION_MS) it.deleteRecursively() }
        val dir = File(shares, "$STAGE_PREFIX$wallMs").also { it.mkdirs() }
        return File(dir, shareName(name, placeholderLabelled))
    }

    /** Whether [file] is one of the copies made for sharing. Nothing else is ever handed to another app by [sendIntent]. */
    fun isShareCopy(cacheDir: File, file: File): Boolean =
        file.canonicalFile.path.startsWith(File(cacheDir, SHARES_DIR).canonicalFile.path + File.separator)

    const val STAGE_PREFIX = "stage-"

    /** Copies [input] to [target]; deletes the partial file and rethrows on failure. */
    fun copy(input: InputStream, target: File) {
        try {
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
    }

    /**
     * The exported file `<projectsRoot>/<projectId>/exports/<exportId>/<relativePath>` if it exists and stays inside
     * that directory, else null. Ids and path segments come from the session; this is defence in depth against a
     * crafted package putting `..` into a name.
     */
    fun resolveExportFile(projectsRoot: File, projectId: String, exportId: String, relativePath: String): File? {
        if (!safeSegment.matches(projectId) || projectId == ".." || !safeSegment.matches(exportId) || exportId == "..") return null
        val segments = relativePath.split('/')
        if (relativePath.isEmpty() || segments.any { it.isEmpty() || it == "." || it == ".." || '\\' in it }) return null
        val base = File(projectsRoot, "$projectId/exports/$exportId").canonicalFile
        val file = File(base, relativePath).canonicalFile
        if (!file.path.startsWith(base.path + File.separator) || !file.isFile) return null
        return file
    }

    fun mimeFor(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "csv" -> "text/csv"
        "txt", "md", "scad", "py" -> "text/plain"
        "svg" -> "image/svg+xml"
        "dxf" -> "image/vnd.dxf"
        "stl" -> "model/stl"
        "3mf" -> "model/3mf"
        "pdf" -> "application/pdf"
        "jsonl" -> "application/x-ndjson"
        else -> "application/octet-stream"
    }

    fun authority(context: Context) = context.packageName + ".fileprovider"

    /** Chooser intent sending [file] (a copy in `cache/shares`, see [isShareCopy]) with a one-time read grant. */
    fun sendIntent(context: Context, file: File, mime: String, title: String): Intent {
        require(isShareCopy(context.cacheDir, file)) { "only a copy made for sharing may leave the app" }
        val uri: Uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
