package depaudit

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/**
 * Fails on a native library that is not 16 KB aligned, on a model weight that `config/models.lock` does not list, and when
 * the permissions aapt2 reports are not exactly the flavour's table in `docs/PRIVACY.md`.
 */
abstract class ApkAuditTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apks: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val modelsLock: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val privacyDocument: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val aapt2: RegularFileProperty

    @get:Input
    abstract val flavour: Property<String>

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun audit() {
        val locked = parseModelsLock(modelsLock.get().asFile.readText())
        val files = apks.get().asFile.walk().filter { it.extension == "apk" }.sorted().toList()
        if (files.isEmpty()) throw GradleException("APK audit found no APK in ${apks.get().asFile}")
        val document = privacyDocument.get().asFile.readText()
        val problems = files.flatMap { apk ->
            val permissions = PermissionInventory.problems(document, flavour.get(), applicationId.get(), dumpPermissions(apk))
            (ApkAudit.problems(apk, locked) + permissions).map { "${apk.name}: $it" }
        }
        report.get().asFile.writeText("${files.joinToString { it.name }}: ${problems.size} problems\n" + problems.joinToString("\n"))
        if (problems.isNotEmpty()) throw GradleException("APK policy (BACKLOG E1-2, L-5):\n" + problems.joinToString("\n"))
    }

    private fun dumpPermissions(apk: File): String {
        val process = ProcessBuilder(aapt2.get().asFile.path, "dump", "permissions", apk.path).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (process.waitFor() != 0) throw GradleException("aapt2 dump permissions failed on ${apk.name}:\n$output")
        return output
    }
}
