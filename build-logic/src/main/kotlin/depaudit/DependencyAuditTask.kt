package depaudit

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/** Writes the SBOM and the third-party listing of one variant, then fails on a denied group or a licence that is not known to be allowed. */
abstract class DependencyAuditTask : DefaultTask() {
    @get:Input abstract val app: Property<String>

    @get:Input abstract val appVersion: Property<String>

    @get:Input abstract val foss: Property<Boolean>

    @get:Input abstract val modules: ListProperty<Module>

    /** Modules that the project itself asks for, directly or in one of its own Gradle modules. */
    @get:Input abstract val direct: ListProperty<String>

    /** Local files on the classpath and dependencies that did not resolve: neither has a POM, so neither can pass. */
    @get:Input abstract val unidentified: ListProperty<String>

    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun audit() {
        val found = modules.get()
        val dir = output.get().asFile
        dir.resolve("sbom.cdx.json").writeText(DependencyAudit.sbom(app.get(), appVersion.get(), found, direct.get()))
        dir.resolve("THIRD_PARTY_LICENSES.txt").writeText(DependencyAudit.thirdParty(app.get(), appVersion.get(), found))
        // A classpath that was not read must not pass as a clean one.
        if (found.isEmpty()) throw GradleException("Dependency audit found no modules; check how it reads the classpath.")
        val problems = unidentified.get().map { "$it: no module coordinates, so no licence can be read" } +
            (if (foss.get()) DependencyAudit.deniedProblems(found) else emptyList()) +
            DependencyAudit.licenceProblems(found)
        if (problems.isNotEmpty()) {
            throw GradleException("Dependency policy (docs/LICENSING_AND_PRIVACY.md section 8) in ${app.get()}:\n" + problems.joinToString("\n"))
        }
    }
}
