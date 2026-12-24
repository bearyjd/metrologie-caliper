package depaudit

import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** The text of the app's **Licences** page: its own licence, every module it contains, and the licence and NOTICE files these carry. */
object LicenceTexts {
    /** Licences whose text is the same for everybody, so one copy serves. Others name their copyright holder and must come from the module. */
    val SHARED = setOf("Apache-2.0")

    private val fileName = Regex("(?i)(.*/)?(licen[cs]e|notice|copying)([-_.][^/]*)?")
    private val code = Regex("(?i).*\\.(class|kt|java|version|kotlin_module)")

    /** Name to text of every licence or notice file in a JAR or AAR, also in the JARs inside an AAR. */
    fun inArchive(file: File): Map<String, String> = ZipFile(file).use { zip ->
        val found = sortedMapOf<String, String>()
        zip.entries().asSequence().filter { !it.isDirectory }.forEach { e ->
            if (isText(e.name)) found[e.name] = zip.getInputStream(e).readBytes().decodeToString()
            if (e.name.endsWith(".jar")) ZipInputStream(zip.getInputStream(e)).use { inner ->
                generateSequence { inner.nextEntry }.filter { !it.isDirectory && isText(it.name) }.forEach { found["${e.name}!${it.name}"] = inner.readBytes().decodeToString() }
            }
        }
        found
    }

    private fun isText(name: String) = fileName.matches(name) && !code.matches(name)

    /** [carried]: per module id the texts in its archive; a module without an archive (a BOM) is not a key. [shared]: SPDX id to text. */
    fun problems(modules: List<Module>, carried: Map<String, Map<String, String>>, shared: Map<String, String>): List<String> {
        val used = modules.flatMap { m -> m.licences.mapNotNull(Licences::spdx) }.toSortedSet()
        return used.filter { it in SHARED && shared[it].isNullOrBlank() }.map { "config/licences/$it.txt is missing" } +
            modules.filter { m -> m.licences.any { Licences.spdx(it) !in SHARED } && m.id in carried && carried.getValue(m.id).values.all { it.isBlank() } }
                .map { "${it.id}: its archive holds no licence text; ${it.licences.joinToString()} needs one that names the copyright holder" }
    }

    fun page(notice: String, licence: String, modules: List<Module>, carried: Map<String, Map<String, String>>, shared: Map<String, String>): String = buildString {
        fun section(title: String, text: String) { appendLine(title); appendLine(); appendLine(text.trimEnd().replace("\r\n", "\n")); appendLine(); appendLine(RULE); appendLine() }
        section("NOTICE", notice)
        section("GNU AFFERO GENERAL PUBLIC LICENSE, VERSION 3", licence)
        section("LIBRARIES IN THIS APP", DependencyAudit.byLicence(modules).trim())
        shared.toSortedMap().forEach { (id, text) -> section("LICENCE TEXT: $id", text) }
        // Most modules carry the same text: each different one is shown once, under all modules that have it.
        val known = (shared.values + licence).map(::normal).toSet()
        carried.toSortedMap().flatMap { (id, texts) -> texts.values.map { id to it } }.filter { (_, t) -> t.isNotBlank() && normal(t) !in known }
            .groupBy { normal(it.second) }.values.forEach { same -> section("FROM " + same.map { it.first }.distinct().joinToString(", "), same.first().second) }
    }.trimEnd() + "\n"

    private const val RULE = "----------------------------------------"

    private fun normal(text: String) = text.replace(Regex("\\s+"), " ").trim()
}
