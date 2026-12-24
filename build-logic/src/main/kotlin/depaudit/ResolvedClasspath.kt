package depaudit

import org.gradle.api.GradleException
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.api.provider.Provider
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact

/** Reads what [DependencyAuditTask] needs from a resolved runtime classpath. Nothing resolves before the task runs. */
class ResolvedClasspath(private val configuration: Configuration, private val dependencies: DependencyHandler) {
    private val components: Provider<Set<ResolvedComponentResult>> =
        configuration.incoming.resolutionResult.rootComponent.map { root ->
            val seen = linkedSetOf(root)
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) {
                queue.removeFirst().dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { if (seen.add(it.selected)) queue.add(it.selected) }
            }
            seen
        }

    val modules: Provider<List<Module>> = components.map { all ->
        val external = all.filter { it.id is ModuleComponentIdentifier }
        val licences = declaredLicences(external.map { it.id.coordinates() })
        external.map {
            val id = it.id as ModuleComponentIdentifier
            Module(id.group, id.module, id.version, licences.getValue(id.coordinates()), it.externalDependencies())
        }.sortedBy { it.id }
    }

    val direct: Provider<List<String>> = components.map { all ->
        all.filter { it.id is ProjectComponentIdentifier }.flatMap { it.externalDependencies() }.distinct().sorted()
    }

    val unidentified: Provider<List<String>> = components.map { all ->
        val unresolved = all.flatMap { it.dependencies }.filterIsInstance<UnresolvedDependencyResult>().map { "${it.attempted}" }
        val others = all.map { it.id }.filter { it !is ModuleComponentIdentifier && it !is ProjectComponentIdentifier }.map { it.displayName }
        // Local files are not part of the graph, only of its artifacts.
        val files = configuration.incoming.artifactView {
            lenient(true)
            componentFilter { it !is ModuleComponentIdentifier && it !is ProjectComponentIdentifier }
        }.artifacts.artifacts.map { "local file ${it.file.name}" }
        (unresolved + others + files).distinct().sorted()
    }

    /** The JARs and AARs of the external modules. */
    val archives = configuration.incoming.artifactView { componentFilter { it is ModuleComponentIdentifier } }.artifacts

    /** Path of each of [archives] to the id of its module. */
    val owners: Provider<Map<String, String>> = archives.resolvedArtifacts.map { all -> all.associate { it.file.path to it.id.componentIdentifier.coordinates() } }

    private fun ResolvedComponentResult.externalDependencies() = dependencies.filterIsInstance<ResolvedDependencyResult>()
        .filter { !it.isConstraint }.map { it.selected.id }.filterIsInstance<ModuleComponentIdentifier>().map { it.coordinates() }.distinct().sorted()

    /** Follows parent POMs, because Maven inherits `<licenses>` from the nearest one that has them. */
    private fun declaredLicences(modules: List<String>): Map<String, List<PomLicence>> {
        val poms = mutableMapOf<String, Pom>()
        var wanted = modules.toSet()
        while (wanted.isNotEmpty()) {
            poms += readPoms(wanted)
            wanted = wanted.mapNotNull { id -> poms.getValue(id).let { if (it.licences.isEmpty()) it.parent else null } }.toSet() - poms.keys
        }
        return modules.associateWith { module ->
            generateSequence(poms.getValue(module)) { if (it.licences.isEmpty()) it.parent?.let(poms::getValue) else null }.last().licences
        }
    }

    private fun readPoms(ids: Set<String>): Map<String, Pom> {
        val query = dependencies.createArtifactResolutionQuery().withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
        ids.forEach { id -> id.split(":").let { (group, name, version) -> query.forModule(group, name, version) } }
        val found = query.execute().resolvedComponents.mapNotNull { component ->
            val pom = component.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<ResolvedArtifactResult>().singleOrNull()
            pom?.let { component.id.coordinates() to parsePom(it.file.readBytes()) }
        }.toMap()
        val missing = ids - found.keys
        if (missing.isNotEmpty()) throw GradleException("No POM, so no licence, for:\n" + missing.sorted().joinToString("\n"))
        return found
    }
}

private fun ComponentIdentifier.coordinates() = (this as ModuleComponentIdentifier).let { "${it.group}:${it.module}:${it.version}" }
