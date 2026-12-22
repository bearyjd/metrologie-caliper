package claimslint

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

/** Runs [ClaimsLint] over [sources] and fails on a prohibited claim or on an allow-list line that lets nothing through. */
abstract class ClaimsLintTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val allowList: RegularFileProperty

    @get:Internal
    lateinit var root: File

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun lint() {
        val files = sources.files.associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }
        // A broken file pattern must not pass as a clean tree.
        val missing = listOf("README.md", ".kt", ".xml").filter { suffix -> files.keys.none { it.endsWith(suffix) } }
        if (missing.isNotEmpty()) throw GradleException("Claims lint found no input for $missing; check its file patterns.")
        val result = ClaimsLint.lint(files, ClaimsLint.parseAllowList(allowList.get().asFile.readText()))
        val problems = result.findings.map { it.toString() } +
            result.unused.map { "${allowList.get().asFile.relativeTo(root).invariantSeparatorsPath}: unused entry for ${it.path}: \"${it.phrase}\"" }
        report.get().asFile.writeText("${files.size} files, ${problems.size} problems\n" + problems.joinToString("\n"))
        if (problems.isNotEmpty()) {
            throw GradleException("Prohibited claims (docs/MVP.md section 6.2):\n" + problems.joinToString("\n"))
        }
    }
}
