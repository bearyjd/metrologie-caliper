package depaudit

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/** Writes the asset `licences.txt` of one variant, and fails when the text of a licence is missing ([LicenceTexts]). */
abstract class LicencePageTask : DefaultTask() {
    @get:Input abstract val modules: ListProperty<Module>

    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) abstract val archives: ConfigurableFileCollection

    /** Path of an archive to the id of its module. */
    @get:Input abstract val owners: MapProperty<String, String>

    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val notice: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val licence: RegularFileProperty

    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val shared: DirectoryProperty

    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun write() {
        val found = modules.get()
        val carried = owners.get().entries.groupBy({ it.value }, { File(it.key) })
            .mapValues { (_, files) -> files.sortedBy { it.name }.flatMap { f -> LicenceTexts.inArchive(f).map { "${f.name}:${it.key}" to it.value } }.toMap() }
        val used = found.flatMap { m -> m.licences.mapNotNull(Licences::spdx) }.toSet()
        val texts = shared.get().asFile.listFiles().orEmpty().filter { it.extension == "txt" && it.nameWithoutExtension in used }.associate { it.nameWithoutExtension to it.readText() }
        if (found.isEmpty() || carried.isEmpty()) throw GradleException("Licence page: no modules or no archives found; check how it reads the classpath.")
        // What a module says it is under but does not carry the text of.
        val added = shared.get().dir("modules").asFile.listFiles().orEmpty().associateBy { it.nameWithoutExtension }
        val all = carried.mapValues { (id, own) -> own + id.split(":").let { added["${it[0]}_${it[1]}"] }?.let { mapOf(it.name to it.readText()) }.orEmpty() }
        val problems = LicenceTexts.problems(found, all, texts)
        if (problems.isNotEmpty()) throw GradleException("Licence page:\n" + problems.joinToString("\n"))
        output.get().asFile.resolve("licences.txt").writeText(LicenceTexts.page(notice.get().asFile.readText(), licence.get().asFile.readText(), found, all, texts))
    }
}
