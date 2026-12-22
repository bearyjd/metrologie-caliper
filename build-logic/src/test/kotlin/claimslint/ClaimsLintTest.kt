package claimslint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaimsLintTest {
    private fun lint(path: String, source: String, vararg allowed: ClaimsLint.Allowed) = ClaimsLint.lint(mapOf(path to source), allowed.toList())

    private fun rules(path: String, source: String) = lint(path, source).findings.map { it.rule }

    @Test fun `a seeded claim is reported with file and line in UI, exporter, resources and README`() {
        val seeded = mapOf(
            "feature/x/src/main/kotlin/Screen.kt" to "package x\n\nval title = \"Metrology-grade readings\"\n",
            "export/src/commonMain/kotlin/Header.kt" to "// header\nfun header() = \"# metrology-grade export\"\n",
            "ui/design/src/main/res/values/strings.xml" to "<resources>\n<string name=\"a\">Metrology grade</string>\n</resources>\n",
            "README.md" to "# App\n\nA **metrology-grade** tool.\n",
        )
        val found = ClaimsLint.lint(seeded, emptyList()).findings.associate { it.path to it.line }
        assertEquals(mapOf("feature/x/src/main/kotlin/Screen.kt" to 3, "export/src/commonMain/kotlin/Header.kt" to 2, "ui/design/src/main/res/values/strings.xml" to 2, "README.md" to 3), found)
    }

    @Test fun `every term of MVP 6_2 is caught`() {
        val claims = listOf(
            "Professional results", "industrial quality", "traceable to standards", "a calibrated app", "certified output",
            "metrology grade", "sub-0.01 mm", "sub 0.01mm", "accurate to 0.01 mm", "AR measurement is accurate", "±2 mm from the depth camera",
            "scan precision", "gives a press fit", "press-fit", "bearing seat", "tight sliding fit", "holds IT7", "IT7-IT9",
            "works with any Bluetooth caliper", "Works with any caliper", "reverse-engineer any object", "ISO compliant",
            "complies with the standard", "conforms to DIN", "meets ISO 2768", "Your model is complete", "Status: done",
        )
        assertEquals(emptyList<String>(), claims.filter { rules("README.md", it).isEmpty() })
    }

    @Test fun `depth and scanner accuracy are caught`() {
        val claims = listOf(
            "Depth accuracy ±5 mm", "Depth accurate to 2 mm", "Depth is accurate to 5 mm", "accurate depth", "Depth: ±2 mm",
            "Scanner accuracy 1 mm", "The scanner is accurate", "Depth accuracies",
        )
        assertEquals(emptyList<String>(), claims.filter { "scan/depth/AR accuracy" !in rules("README.md", it) })
        assertEquals(listOf("scan/depth/AR accuracy"), rules("A.kt", "val z = \"Depth accuracy ±5 mm\""))
    }

    @Test fun `underscore emphasis does not hide a claim`() {
        val claims = listOf("_metrology-grade_", "__certified__", "___industrial___", "a _press fit_.", "_traceable_, and more")
        for (path in listOf("README.md", "A.kt", "s.xml")) {
            val wrap: (String) -> String = { if (path == "A.kt") "val a = \"$it\"" else if (path == "s.xml") "<string name=\"a\">$it</string>" else it }
            assertEquals(emptyList<String>(), claims.filter { rules(path, wrap(it)).isEmpty() })
        }
        // Lines stay right after marks are removed, and an identifier keeps its underscores.
        assertEquals(listOf(3), lint("README.md", "__a__\n_b_\n_certified_").findings.map { it.line })
        assertTrue(rules("A.kt", "val a = \"calibrated_at\"").isEmpty())
    }

    @Test fun `ordinary wording of the app passes`() {
        val fine = listOf(
            "Done", "All 4 measurements done.", "Depth: use the thin rod at the end of the beam.", "bore depth", "Calibration board", "Scan for calipers", "BLE scan failed", "reverse-engineering physical parts",
            "Precision measurement meets spatial computing.", "Display resolution is not accuracy.", "it 7 times", "Bluetooth digital caliper",
            "Scan finished. No accuracy is claimed.",
        )
        assertEquals(emptyList<String>(), fine.filter { rules("README.md", it).isNotEmpty() })
    }

    @Test fun `only string literals of Kotlin are read`() {
        val source = """
            /** certified /* nested: industrial */ professional */
            // metrology-grade
            val calibrated = false
            val c = '"'
            val ok = "fine" // traceable
        """.trimIndent()
        assertTrue(rules("A.kt", source).isEmpty())
    }

    @Test fun `a claim split by concatenation, a line break or markup is still found`() {
        val dollar = '$'
        assertEquals(listOf(2), lint("A.kt", "val a =\n    \"this is metrology-\" + // why\n        \"grade\"").findings.map { it.line })
        assertEquals(listOf("press fit"), rules("A.kt", "val a = \"\"\"a press\n   fit\"\"\""))
        assertEquals(listOf("certified"), rules("A.kt", "val a = \"x $dollar{if (y) \"certified\" else \"\"} z\""))
        assertEquals(listOf("industrial"), rules("A.kt", "val a = \"$dollar{n} indus\\u0074rial\""))
        assertEquals(listOf("metrology-grade"), rules("s.xml", "<string name=\"a\">metrology&#8209;<b>grade</b></string>"))
        assertEquals(listOf("industrial"), rules("s.xml", "<plurals name=\"a\"><item quantity=\"one\">\\'industrial\\'</item></plurals>"))
        assertEquals(listOf("sub-0.01 mm"), rules("README.md", "accurate to\n0.01 mm"))
    }

    @Test fun `xml comments and names are not text`() {
        assertTrue(rules("s.xml", "<!-- <string>certified</string> -->\n<string name=\"certified\">fine</string>").isEmpty())
    }

    @Test fun `an exception covers its exact sentence in its file and nothing else`() {
        val entry = ClaimsLint.Allowed("README.md", "This is not a certified measuring tool.", "disclaimer")
        assertEquals(ClaimsLint.Result(emptyList(), emptyList()), lint("README.md", "This is not a\ncertified measuring tool.", entry))
        // The same term elsewhere in the file, and the same sentence in another file.
        assertEquals(listOf(3), lint("README.md", "This is not a certified measuring tool.\n\nCertified.", entry).findings.map { it.line })
        assertEquals(1, lint("NOTES.md", "This is not a certified measuring tool.", entry).findings.size)
        // A reworded sentence loses the exception, and the stale entry is reported.
        val reworded = lint("README.md", "This is a certified measuring tool.", entry)
        assertEquals(1, reworded.findings.size)
        assertEquals(listOf(entry), reworded.unused)
    }

    @Test fun `the allow-list refuses a bare term or a missing reason`() {
        assertEquals(1, ClaimsLint.parseAllowList("# c\n\nREADME.md | this is not a certified tool | disclaimer\n").size)
        assertThrows(IllegalArgumentException::class.java) { ClaimsLint.parseAllowList("README.md | certified | because") }
        assertThrows(IllegalArgumentException::class.java) { ClaimsLint.parseAllowList("README.md | this is not a certified tool") }
    }
}
