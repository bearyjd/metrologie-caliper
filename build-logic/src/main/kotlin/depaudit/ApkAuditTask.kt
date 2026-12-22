package depaudit

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails on a native library that is not 16 KB aligned and on a model weight that `config/models.lock` does not list. */
abstract class ApkAuditTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apks: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val modelsLock: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun audit() {
        val locked = parseModelsLock(modelsLock.get().asFile.readText())
        val files = apks.get().asFile.walk().filter { it.extension == "apk" }.sorted().toList()
        if (files.isEmpty()) throw GradleException("APK audit found no APK in ${apks.get().asFile}")
        val problems = files.flatMap { apk -> ApkAudit.problems(apk, locked).map { "${apk.name}: $it" } }
        report.get().asFile.writeText("${files.joinToString { it.name }}: ${problems.size} problems\n" + problems.joinToString("\n"))
        if (problems.isNotEmpty()) throw GradleException("APK policy (BACKLOG E1-2):\n" + problems.joinToString("\n"))
    }
}
