package depaudit

import groovy.json.JsonOutput
import java.io.Serializable

/** An external module on a runtime classpath. [dependsOn] holds the coordinates of external modules only. */
data class Module(
    val group: String,
    val name: String,
    val version: String,
    val licences: List<PomLicence>,
    val dependsOn: List<String> = emptyList(),
) : Serializable {
    val id get() = "$group:$name:$version"
    val purl get() = "pkg:maven/$group/$name@$version"
}

object DependencyAudit {
    /** ADR-0008 decision 5: never on a foss runtime classpath. Subgroups are covered too. */
    val FOSS_DENIED = listOf("com.google.ar", "com.google.android.gms", "com.google.firebase", "com.google.mlkit", "com.google.android.play")

    fun deniedProblems(modules: List<Module>): List<String> = modules.filter { m ->
        FOSS_DENIED.any { m.group == it || m.group.startsWith("$it.") }
    }.map { "${it.id}: not allowed in the foss flavour (ADR-0008)" }

    /** Every licence a module declares must be allowed: a POM does not say whether several are a choice or all apply. */
    fun licenceProblems(modules: List<Module>): List<String> = modules.flatMap { m ->
        if (m.licences.isEmpty()) return@flatMap listOf("${m.id}: no licence in its POM or a parent POM")
        m.licences.mapNotNull { licence ->
            when (Licences.spdx(licence)) {
                null -> "${m.id}: unknown licence: $licence"
                in Licences.ALLOWED -> null
                else -> "${m.id}: $licence is allowed only when linked dynamically, which an APK does not do"
            }
        }
    }

    /** CycloneDX 1.6 JSON. No timestamp or serial number, so equal inputs give equal files. */
    fun sbom(app: String, version: String, modules: List<Module>, direct: List<String>): String {
        val sorted = modules.sortedBy { it.id }
        val purls = sorted.associate { it.id to it.purl }
        fun refs(ids: List<String>) = ids.mapNotNull { purls[it] }.distinct().sorted()
        val document = linkedMapOf(
            "bomFormat" to "CycloneDX",
            "specVersion" to "1.6",
            "version" to 1,
            "metadata" to mapOf("component" to linkedMapOf("type" to "application", "bom-ref" to app, "name" to app, "version" to version)),
            "components" to sorted.map { m ->
                linkedMapOf(
                    "type" to "library",
                    "bom-ref" to m.purl,
                    "group" to m.group,
                    "name" to m.name,
                    "version" to m.version,
                    "licenses" to m.licences.map { l ->
                        val id = Licences.spdx(l)
                        mapOf("license" to if (id != null) mapOf("id" to id) else mapOf("name" to l.toString()))
                    }.distinct(),
                    "purl" to m.purl,
                )
            },
            "dependencies" to listOf(linkedMapOf("ref" to app, "dependsOn" to refs(direct))) +
                sorted.map { linkedMapOf("ref" to it.purl, "dependsOn" to refs(it.dependsOn)) },
        )
        return JsonOutput.prettyPrint(JsonOutput.toJson(document)) + "\n"
    }

    fun thirdParty(app: String, version: String, modules: List<Module>): String = buildString {
        appendLine("Third-party modules in $app $version")
        appendLine()
        appendLine("Generated from the resolved runtime classpath and the licence each module declares in its Maven POM. Platforms (BOMs) and")
        appendLine("metadata-only modules are included. The licence texts and NOTICE files are on the Licences page of the app.")
        append(byLicence(modules))
    }

    /** The modules grouped by the licence they declare. */
    fun byLicence(modules: List<Module>): String = buildString {
        val byLicence = modules.sortedBy { it.id }.groupBy { m ->
            m.licences.map { Licences.spdx(it) ?: "UNKNOWN ($it)" }.distinct().sorted().joinToString(" and ").ifEmpty { "UNKNOWN (none declared)" }
        }
        byLicence.toSortedMap().forEach { (licence, members) ->
            appendLine()
            appendLine("$licence (${members.size})")
            members.flatMap { m -> m.licences.map { it.url } }.filter { it.isNotEmpty() }.distinct().sorted().forEach { appendLine("  $it") }
            members.forEach { appendLine("  - ${it.id}") }
        }
    }
}
