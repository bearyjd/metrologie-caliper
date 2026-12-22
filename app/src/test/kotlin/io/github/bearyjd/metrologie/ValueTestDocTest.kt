package io.github.bearyjd.metrologie

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** docs/VALUE_TEST.md and its blank sheets (BACKLOG E7-3): the schedule is as balanced as it says, the threshold is MVP's. */
class ValueTestDocTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
    private val protocol = File(root, "docs/VALUE_TEST.md").readText()
    private val sheets = File(root, "docs/value-test")

    private data class Row(val armFirst: String, val partFirst: String, val appVariant: String, val trials: List<String>)

    private fun schedule(): List<Row> = protocol.lines().filter { Regex("\\| [1-5] \\| [AB] then [AB] \\|.*").matches(it) }.map { line ->
        val c = line.trim('|').split('|').map { it.trim() }
        Row(c[1].substringBefore(' '), c[2].substringBefore(','), c[3], c[4].split(';').map { it.trim() })
    }

    @Test fun eachScheduleRowSpellsOutItsFactors() {
        val rows = schedule()
        assertEquals(5, rows.size)
        for (r in rows) {
            val arms = if (r.armFirst == "A") listOf("A", "B") else listOf("B", "A")
            val parts = if (r.partFirst == "plate") listOf("plate", "shaft") else listOf("shaft", "plate")
            val other = if (r.appVariant == "X") "Y" else "X"
            assertEquals(arms.flatMap { arm -> parts.map { "$arm $it ${if (arm == "A") r.appVariant else other}" } }, r.trials)
        }
    }

    @Test fun theScheduleIsAsBalancedAsFiveAllows() {
        val rows = schedule()
        val factors = listOf<(Row) -> String>({ it.armFirst }, { it.partFirst }, { it.appVariant })
        for (f in factors) assertEquals(listOf(2, 3), rows.groupingBy(f).eachCount().values.sorted())
        for ((i, f) in factors.withIndex()) for (g in factors.drop(i + 1)) {
            val cells = rows.groupingBy { f(it) to g(it) }.eachCount()
            assertEquals(4, cells.size)
            assertTrue(cells.values.all { it in 1..2 }, "$cells")
            assertEquals(4, rows.take(4).map { f(it) to g(it) }.distinct().size, "rows 1 to 4 balance each pair")
        }
    }

    @Test fun thresholdsAreThoseOfMvp() {
        val mvp = File(root, "docs/MVP.md").readText()
        val ac23 = mvp.lines().first { it.startsWith("| AC-23 |") }
        val percent = Regex("at least (\\d+)% lower").find(ac23)!!.groupValues[1].toInt()
        assertTrue("zero \"missing dimension\"" in ac23)
        assertTrue("at least $percent% lower" in protocol)
        assertTrue("at most 0.${100 - percent} times median B" in protocol)
        assertTrue("zero missed-dimension re-measure trips" in protocol)
        assertTrue("5 participants" in mvp && "**5 participants**" in protocol)
        assertTrue("at least 2" in mvp && "at least 2 of whom are not the developer" in protocol)
    }

    @Test fun sheetsAreListedAndHoldNoResults() {
        val files = sheets.listFiles()!!.filter { it.extension == "csv" }
        assertEquals(7, files.size)
        for (file in files) {
            assertTrue("`${file.name}`" in protocol, "${file.name} is not described")
            val lines = file.readLines().filter { it.isNotBlank() }
            val columns = lines.first().split(',').size
            assertTrue(lines.all { it.split(',').size == columns }, "${file.name} has a ragged row")
            if (file.name != "reference_dimensions.csv") assertEquals(1, lines.size, "${file.name} must be blank")
            else assertTrue(lines.drop(1).all { it.endsWith(",,,,") }, "no reference value has been measured")
        }
    }

    @Test fun platesAreCentredAndTellColumnFromRowOffset() {
        val design = File(sheets, "reference_dimensions.csv").readLines().drop(1).map { it.split(',') }
            .associate { Triple(it[0], it[1], it[2]) to it[3].toInt() }
        for (v in listOf("X", "Y")) {
            fun p(name: String) = design.getValue(Triple(v, "plate", name))
            assertEquals(p("L"), 2 * p("ex") + p("sx"))
            assertEquals(p("W"), 2 * p("ey") + p("sy"))
            assertTrue(p("ex") != p("ey"))
        }
        assertEquals(28, design.size)
    }
}
