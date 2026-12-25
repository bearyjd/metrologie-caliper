package depaudit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LicenceTextsTest {
    private val apache = Module("a", "lib", "1", listOf(PomLicence("Apache-2.0", "")))
    private val mit = Module("m", "lib", "1", listOf(PomLicence("MIT", "")))
    private val shared = mapOf("Apache-2.0" to "Apache text\n  here")

    private fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    @Test fun `licence and notice files are found, also in the jar inside an aar, and code is not`() {
        val inner = zip("META-INF/NOTICE" to "inner".toByteArray(), "x/License.class" to byteArrayOf(1))
        val f = File.createTempFile("lib", ".aar").apply { deleteOnExit(); writeBytes(zip("META-INF/a/LICENSE.txt" to "outer".toByteArray(), "classes.jar" to inner, "res/licensed.xml" to byteArrayOf(1))) }
        assertEquals(mapOf("META-INF/a/LICENSE.txt" to "outer", "classes.jar!META-INF/NOTICE" to "inner"), LicenceTexts.inArchive(f))
    }

    @Test fun `a missing text is a problem, except for a module without an archive`() {
        assertEquals(1, LicenceTexts.problems(listOf(apache), mapOf(apache.id to emptyMap()), emptyMap()).size)
        assertEquals(1, LicenceTexts.problems(listOf(mit), mapOf(mit.id to emptyMap()), shared).size)
        val carried = mapOf(apache.id to emptyMap(), mit.id to mapOf("LICENSE" to "(c) M. Permission is hereby\n granted, free of charge"))
        assertEquals(emptyList<String>(), LicenceTexts.problems(listOf(apache, mit), carried, shared))
        assertEquals(emptyList<String>(), LicenceTexts.problems(listOf(mit), emptyMap(), shared))
    }

    @Test fun `each licence of a module needs its own text, the shared one does not stand in for it`() {
        val both = Module("c", "lib", "1", listOf(PomLicence("Apache-2.0", ""), PomLicence("BSD-3-Clause", "")))
        val apacheOnly = mapOf("LICENSE" to shared.getValue("Apache-2.0"))
        assertEquals(1, LicenceTexts.problems(listOf(both), mapOf(both.id to apacheOnly), shared).size)
        val twoClause = "(c) Y. Redistribution and use in source and binary forms"
        assertEquals(1, LicenceTexts.problems(listOf(both), mapOf(both.id to apacheOnly + ("added" to twoClause)), shared).size)
        val withBsd = apacheOnly + ("added" to "$twoClause. Neither the name of Y")
        assertEquals(emptyList<String>(), LicenceTexts.problems(listOf(both), mapOf(both.id to withBsd), shared))
        assertTrue("(c) Y" in LicenceTexts.page("n", "l", listOf(both), mapOf(both.id to withBsd), shared))
    }

    @Test fun `the page has every text once and names who it is from`() {
        val b = apache.copy(group = "b")
        val carried = mapOf(apache.id to mapOf("LICENSE" to "Apache  text here", "NOTICE" to "same notice"), b.id to mapOf("NOTICE" to "same\nnotice"), mit.id to mapOf("LICENSE" to "(c) M"))
        val page = LicenceTexts.page("our notice", "our licence", listOf(apache, b, mit), carried, shared)
        for (t in listOf("our notice", "our licence", "Apache text", "(c) M", "  - ${mit.id}")) assertEquals(t, 1, page.split(t).size - 1)
        assertTrue("FROM ${apache.id}, ${b.id}" in page)
        assertFalse("Apache  text here" in page)
    }
}
