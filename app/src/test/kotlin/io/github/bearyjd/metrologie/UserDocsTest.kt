package io.github.bearyjd.metrologie

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The user documents name screens by their labels (bold) and must keep to the claims rules of MVP section 6.2. */
class UserDocsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    private fun labels(): Set<String> {
        val strings = root.walkTopDown().onEnter { it.name != "build" && !it.name.startsWith(".") }
            .filter { it.name == "strings.xml" && it.path.replace('\\', '/').endsWith("src/main/res/values/strings.xml") }
            .flatMap { Regex("<string name=\"[^\"]+\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(it.readText()) }
            .map { it.groupValues[1].replace("\\'", "'").replace("\\\"", "\"").replace("&amp;", "&") }
        return strings.toSet()
    }

    @Test fun everyBoldLabelInTheFirstDayGuideIsAStringOfTheApp() {
        val known = labels()
        val guide = File(root, "docs/FIRST_DAY.md").readText()
        val bold = Regex("\\*\\*([^*]+)\\*\\*").findAll(guide).map { it.groupValues[1] }.toList()
        // Sentences set in bold for emphasis rather than as a label.
        val emphasis = setOf("nothing made by this app has been printed.", "The guide as a whole has not been walked through on a device.", "open project")
        assertTrue(bold.size > 50, "the guide's labels were not found")
        assertEquals(emptyList(), bold.filter { it !in known && it !in emphasis }.distinct())
    }

    /** The Devices screen shows this note with no project open, where connecting works (session: ConnectWithoutProjectTest). */
    @Test fun theDevicesNoteWithNoProjectOpenDoesNotSayConnectingNeedsOne() {
        val xml = File(root, "feature/instruments/src/main/res/values/strings.xml").readText()
        val note = Regex("<string name=\"instruments_open_project_note\">(.*?)</string>").find(xml)!!.groupValues[1]
        assertTrue("connect only while a project is open" !in note, note)
        assertTrue("saved only while a project is open" in note, note)
    }

    @Test fun userDocsUseNoProhibitedClaim() {
        val prohibited = listOf(
            "professional", "industrial", "traceable", "\\bcalibrated\\b", "metrology-grade", "certified", "sub-0\\.01",
            "press[- ]fit", "bearing[- ]seat", "tight sliding fit", "\\bIT[7-9]\\b", "works with any", "reverse[- ]engineer any",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }
        val releases = File(root, "docs/releases").listFiles().orEmpty().map { "docs/releases/${it.name}" }
        assertTrue(releases.isNotEmpty())
        val hits = (listOf("README.md", "docs/FIRST_DAY.md", "docs/INSTRUMENT_SUPPORT.md", "docs/CLAIMS.md") + releases).flatMap { path ->
            val text = File(root, path).readText()
            prohibited.filter { it.containsMatchIn(text) }.map { "$path: ${it.pattern}" }
        }
        assertEquals(emptyList(), hits)
    }
}
