package depaudit

import groovy.json.JsonSlurper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DependencyAuditTest {
    private val apache = PomLicence("The Apache Software License, Version 2.0", "http://www.apache.org/licenses/LICENSE-2.0.txt")

    private fun module(group: String, vararg licences: PomLicence, dependsOn: List<String> = emptyList()) =
        Module(group, "lib", "1.0", licences.toList(), dependsOn)

    @Test fun `every denied group and its subgroups are caught, look-alikes are not`() {
        val denied = DependencyAudit.FOSS_DENIED + "com.google.ar.sceneform"
        assertEquals(denied.size, DependencyAudit.deniedProblems(denied.map { module(it, apache) }).size)
        assertEquals(emptyList<String>(), DependencyAudit.deniedProblems(listOf("com.google.arrow", "com.google.guava", "androidx.core").map { module(it, apache) }))
    }

    @Test fun `allowed licences pass`() {
        val modules = listOf(module("a", apache), module("b", PomLicence("The MIT License", "http://opensource.org/licenses/MIT")), module("c", PomLicence("BSD-3-Clause", "")))
        assertEquals(emptyList<String>(), DependencyAudit.licenceProblems(modules))
    }

    @Test fun `unknown, missing, ambiguous and dynamic-only licences fail`() {
        val bad = listOf(
            module("none"),
            module("empty", PomLicence("", "")),
            module("custom", PomLicence("Some Custom Licence", "https://example.org/licence")),
            module("ambiguous", PomLicence("BSD", "")),
            module("gpl2", PomLicence("GPL-2.0-only", "")),
            module("lgpl", PomLicence("LGPL-2.1-or-later", "")),
            module("second", apache, PomLicence("Proprietary", "")),
        )
        assertEquals(bad.map { it.id }, DependencyAudit.licenceProblems(bad).map { it.substringBefore(": ") })
    }

    @Test fun `a name and a URL that disagree are unknown`() {
        assertNull(Licences.spdx(PomLicence("Some Custom Licence", apache.url)))
        assertNull(Licences.spdx(PomLicence("MIT", apache.url)))
        assertNull(Licences.spdx(PomLicence(apache.name, "https://example.org/apache")))
        assertEquals("Apache-2.0", Licences.spdx(apache))
    }

    @Test fun `a POM gives its own licences and its parent, not those of nested elements`() {
        val pom = parsePom(
            """<project xmlns="http://maven.apache.org/POM/4.0.0"><parent><groupId>g</groupId><artifactId>p</artifactId><version>2</version></parent>
            <!-- <licenses><license><name>MIT</name></license></licenses> -->
            <build><licenses><license><name>MIT</name></license></licenses></build>
            <licenses><license><name>The Apache
               License</name><url> https://a </url></license></licenses></project>""".toByteArray(),
        )
        assertEquals(Pom(listOf(PomLicence("The Apache License", "https://a")), "g:p:2"), pom)
        assertEquals(Pom(emptyList(), null), parsePom("<project/>".toByteArray()))
    }

    @Test fun `the SBOM lists modules, licences and edges and is reproducible`() {
        val modules = listOf(module("b", PomLicence("Odd \"one\"", "")), module("a", apache, dependsOn = listOf("b:lib:1.0")))
        val text = DependencyAudit.sbom("app", "1", modules, listOf("a:lib:1.0"))
        assertEquals(text, DependencyAudit.sbom("app", "1", modules.reversed(), listOf("a:lib:1.0")))
        val json = JsonSlurper().parseText(text) as Map<*, *>
        val components = json["components"] as List<*>
        assertEquals(listOf("pkg:maven/a/lib@1.0", "pkg:maven/b/lib@1.0"), components.map { (it as Map<*, *>)["purl"] })
        assertEquals(listOf(mapOf("license" to mapOf("id" to "Apache-2.0"))), (components[0] as Map<*, *>)["licenses"])
        assertEquals(listOf(mapOf("license" to mapOf("name" to "Odd \"one\""))), (components[1] as Map<*, *>)["licenses"])
        val edges = (json["dependencies"] as List<*>).associate { it as Map<*, *>; it["ref"] to it["dependsOn"] }
        assertEquals(listOf("pkg:maven/a/lib@1.0"), edges["app"])
        assertEquals(listOf("pkg:maven/b/lib@1.0"), edges["pkg:maven/a/lib@1.0"])
    }

    @Test fun `the third-party listing names every module under its licence`() {
        val text = DependencyAudit.thirdParty("app", "1", listOf(module("a", apache), module("b")))
        assertTrue(text, "Apache-2.0 (1)\n  ${apache.url}\n  - a:lib:1.0\n" in text)
        assertTrue(text, "UNKNOWN (none declared) (1)\n  - b:lib:1.0\n" in text)
    }
}
