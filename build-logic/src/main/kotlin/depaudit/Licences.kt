package depaudit

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.Serializable
import javax.xml.parsers.DocumentBuilderFactory

/** One `<license>` element of a POM, as written there. */
data class PomLicence(val name: String, val url: String) : Serializable {
    override fun toString() = listOf(name, url).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "(empty)" }
}

data class Pom(val licences: List<PomLicence>, val parent: String?)

fun parsePom(xml: ByteArray): Pom {
    val factory = DocumentBuilderFactory.newInstance().apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    val project = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml)).documentElement
    val licences = project.child("licenses")?.children("license").orEmpty().map { PomLicence(it.text("name"), it.text("url")) }
    val parent = project.child("parent")?.let { "${it.text("groupId")}:${it.text("artifactId")}:${it.text("version")}" }
    return Pom(licences, parent)
}

private fun Element.children(tag: String): List<Element> =
    (0 until childNodes.length).map { childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == tag }

private fun Element.child(tag: String) = children(tag).firstOrNull()

private fun Element.text(tag: String) = child(tag)?.textContent.orEmpty().trim().replace(Regex("\\s+"), " ")

/** Licence policy of docs/LICENSING_AND_PRIVACY.md section 8 and ADR-0008. Changing it is a licence decision, not a build fix. */
object Licences {
    val ALLOWED = setOf(
        "MIT", "BSD-2-Clause", "BSD-3-Clause", "Apache-2.0", "MPL-2.0", "GPL-3.0-or-later", "AGPL-3.0-or-later", "CC-BY-4.0", "CC0-1.0",
    )

    /** Allowed by the policy only when linked dynamically. An APK merges its bytecode, and no check here can show that, so these fail. */
    val DYNAMIC_ONLY = setOf("LGPL-2.1-or-later", "LGPL-2.1-only")

    // Exact spellings only. Ambiguous ones ("BSD", "GPL") are left out on purpose, so that they fail.
    private val names = (ALLOWED + DYNAMIC_ONLY).associateBy { it.lowercase() } + mapOf(
        "the apache software license, version 2.0" to "Apache-2.0",
        "the apache license, version 2.0" to "Apache-2.0",
        "apache license, version 2.0" to "Apache-2.0",
        "apache license 2.0" to "Apache-2.0",
        "apache 2.0" to "Apache-2.0",
        "the mit license" to "MIT",
        "mit license" to "MIT",
    )

    private val urls = mapOf(
        "apache.org/licenses/license-2.0" to "Apache-2.0",
        "opensource.org/licenses/apache-2.0" to "Apache-2.0",
        "opensource.org/licenses/mit" to "MIT",
        "opensource.org/licenses/bsd-2-clause" to "BSD-2-Clause",
        "opensource.org/licenses/bsd-3-clause" to "BSD-3-Clause",
        "mozilla.org/mpl/2.0" to "MPL-2.0",
    )

    /** The SPDX identifier, or null unless every field that is present is known and they agree. */
    fun spdx(licence: PomLicence): String? {
        val ids = buildList {
            if (licence.name.isNotEmpty()) add(names[licence.name.lowercase()])
            if (licence.url.isNotEmpty()) add(urls[normalise(licence.url)])
        }
        return ids.distinct().singleOrNull()
    }

    private fun normalise(url: String) =
        url.lowercase().replace(Regex("^https?://(www\\.)?"), "").trimEnd('/').replace(Regex("\\.(txt|html|php)$"), "")
}
