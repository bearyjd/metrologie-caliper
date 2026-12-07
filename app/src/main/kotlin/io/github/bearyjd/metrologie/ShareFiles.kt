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

    /** Writes the printable board [svg] to `<cache>/shares/metrologie-board-<page>.svg` (replacing an earlier copy) and returns it. */
    fun writeBoardSvg(cacheDir: File, pageName: String, svg: String): File {
        require(safeSegment.matches(pageName)) { "unsafe page name" }
        val dir = File(cacheDir, SHARES_DIR).also { it.mkdirs() }
        return File(dir, "metrologie-board-${pageName.lowercase()}.svg").also { it.writeText(svg, Charsets.UTF_8) }
    }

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
        "pdf" -> "application/pdf"
        "jsonl" -> "application/x-ndjson"
        else -> "application/octet-stream"
    }

    fun authority(context: Context) = context.packageName + ".fileprovider"

    /** Chooser intent sending [file] (inside the app's `files/projects` or `cache/shares`) with a one-time read grant. */
    fun sendIntent(context: Context, file: File, mime: String, title: String): Intent {
        val uri: Uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
