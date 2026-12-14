package io.github.bearyjd.metrologie.banc

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val fixtures = File(System.getProperty("banc.fixtures"))

/** The deviation report of a replay, and invented readings of an object printed from its export. */
class PrintReplayTest {
    private val tmp = Files.createTempDirectory("banc-print-test").toFile()

    @AfterTest fun clean() { tmp.deleteRecursively() }

    private val partJob = File(fixtures, "phonecase.job.json")
    private val partTrace = File(fixtures, "phonecase.trace.jsonl")

    /** The phone case job with invented readings of the printed case after the part's readings. */
    private fun printRun(vararg readings: Pair<String, String>): Pair<File, File> {
        val job = File(tmp, "print.job.json")
        val print = readings.joinToString(",") { (item, _) -> "{\"item\":\"$item\",\"jawMode\":\"${if (item.startsWith("case_inner")) "INSIDE" else "OUTSIDE"}\"}" }
        job.writeText(partJob.readText().trimEnd().removeSuffix("}") + ",\"print\":[$print]}")

        val lines = partTrace.readText().trimEnd().lines().toMutableList()
        var seq = lines.size
        var nanos = Regex("\"bootNanos\":(\\d+)").find(lines.last())!!.groupValues[1].toLong()
        for ((_, typed) in readings) {
            nanos += 5_000_000_000
            for (key in typed.toList() + null) {
                nanos += 50_000_000
                val hex = key?.let { "%02x".format(it.code) }.orEmpty()
                lines += "{\"deviceId\":\"synthetic-replay\",\"session\":\"synthetic-phonecase\",\"seq\":${++seq},\"channel\":\"hid:key\"," +
                    "\"kind\":\"KEY_DOWN\",\"bytesHex\":\"$hex\",\"stamp\":{\"bootId\":\"synthetic-boot\",\"bootNanos\":$nanos," +
                    "\"wall\":\"2000-01-01T00:01:00.000Z\"},\"meta\":{\"key\":\"${if (key == null) "ENTER" else "CHAR"}\",\"synthetic\":\"true\"}}"
            }
        }
        return job to File(tmp, "print.trace.jsonl").apply { writeText(lines.joinToString("\n") + "\n") }
    }

    private fun json(f: File): JsonObject = Json.parseToJsonElement(f.readText()).jsonObject
    private fun JsonObject.list(key: String) = getValue(key).jsonArray.map { it.jsonObject }
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

    // The fixture types 146.70 x 71.50 x 7.80 and the default clearance is 0.3, so the designed pocket is 147.30 x 72.10.

    @Test fun printReadingsAreReportedBesideTheExportWithoutChangingIt() {
        val plain = File(tmp, "plain").also { replay(partJob, partTrace, it) }
        val (job, trace) = printRun("case_inner_L" to "147.10", "len_L" to "146.40")
        val out = File(tmp, "out")
        val reports = File(tmp, "reports")
        replay(job, trace, out, reports)

        assertEquals(plain.list()!!.sorted(), out.list()!!.sorted(), "the report is not part of the bundle")
        fun parameters(bundle: File) = json(File(bundle, "export.json")).getValue("model").toString()
        assertEquals(parameters(plain), parameters(out))
        assertEquals(File(plain, "readings.json").readText(), File(out, "readings.json").readText())

        assertEquals(listOf("deviation.json", "deviation.md"), reports.list()!!.sorted())
        val report = json(File(reports, "deviation.json"))
        assertEquals(json(File(out, "export.json")).text("exportId"), report.text("exportId"))
        assertTrue(report.list("parameters").flatMap { it.list("readings") }.all { it.text("differsOnDisplay") == "false" })
        val printed = report.getValue("printedPart").jsonObject
        assertEquals("PRINT", printed.text("subject"))
        val (inner, length) = printed.list("readings")
        assertEquals(147.3, inner.number("designMm"), 1e-3)
        assertEquals(-0.2, inner.number("differenceMm"), 1e-3)
        assertEquals(-0.3, length.number("differenceMm"), 1e-3)
        val suggestion = report.list("suggestions").single()
        assertEquals("fitMm", suggestion.text("constant"))
        assertEquals(0.4, suggestion.number("suggestedMm"), 1e-3)
        val markdown = File(reports, "deviation.md").readText()
        assertTrue("SYNTHETIC" in markdown && "Nothing is changed" in markdown, markdown)
    }

    @Test fun aRunWithoutPrintReadingsStillReportsTheModel() {
        val reports = File(tmp, "reports")
        replay(partJob, partTrace, File(tmp, "out"), reports)
        val report = json(File(reports, "deviation.json"))
        assertEquals(listOf("H", "L", "W"), report.list("parameters").map { it.text("name") }.sorted())
        assertTrue(report.getValue("printedPart").jsonObject.list("readings").isEmpty())
    }

    private fun modelReadings(name: String, trace: File = File(fixtures, "$name.trace.jsonl")): List<JsonObject> {
        val reports = File(tmp, "report-$name")
        replay(File(fixtures, "$name.job.json"), trace, File(tmp, "bundle-$name"), reports)
        return json(File(reports, "deviation.json")).list("parameters").flatMap { it.list("readings") }
    }

    /** Each fixture types the values of one exact part, so the model must give every reading back. */
    @Test fun theModelOfEveryFixtureGivesItsReadingsBack() {
        val names = fixtures.list()!!.filter { it.endsWith(".job.json") }.map { it.removeSuffix(".job.json") }
        assertTrue(names.size >= 11, "$names")
        for (name in names) {
            val readings = modelReadings(name)
            assertTrue(readings.isNotEmpty(), name)
            assertEquals(emptyList(), readings.filter { it.text("differsOnDisplay") != "false" }.map { "$name $it" })
        }
    }

    @Test fun aModelThatCannotGiveBothReadingsIsFlagged() {
        // The second length of the block is typed 61.27 instead of 61.25; the model lies between the two.
        val lines = File(fixtures, "block.trace.jsonl").readLines().toMutableList()
        val last = lines.indexOfLast { "\"bytesHex\":\"35\"" in it }
        lines[last] = lines[last].replace("\"bytesHex\":\"35\"", "\"bytesHex\":\"37\"")
        val off = File(tmp, "off.trace.jsonl").apply { writeText(lines.joinToString("\n") + "\n") }
        val flagged = modelReadings("block", off).filter { it.text("differsOnDisplay") == "true" }
        assertEquals(listOf("len_L", "len_L_2"), flagged.map { it.text("item") }.sorted())
        assertEquals(listOf(-0.01, 0.01), flagged.map { it.number("residualMm") }.sorted())
    }

    /** The L-bracket without the step for leg 1's outer length: A then follows from leg 1's inner length and leg 2's thickness. */
    @Test fun aValueThatFollowsFromTwoReadingsListsBoth() {
        fun rows(job: File, trace: File, name: String): Map<String, List<String>> {
            val reports = File(tmp, "report-$name")
            replay(job, trace, File(tmp, "bundle-$name"), reports)
            return json(File(reports, "deviation.json")).list("parameters")
                .associate { row -> row.text("name") to row.list("readings").map { it.text("item") } }
        }
        val job = File(fixtures, "lbracket.job.json")
        val trace = File(fixtures, "lbracket.trace.jsonl")
        assertTrue(rows(job, trace, "full").getValue("A").containsAll(listOf("outer_A", "inner_A", "thick_2")))

        val outerA = Regex("\\{\\s*\"item\": \"outer_A\",\\s*\"jawMode\": \"OUTSIDE\"\\s*},")
        val less = File(tmp, "less.job.json").apply { writeText(job.readText().replace(outerA, "")) }
        // The first burst is the first step's.
        val lines = trace.readLines()
        val rest = lines.drop(lines.indexOfFirst { "\"ENTER\"" in it } + 1)
        val lessTrace = File(tmp, "less.trace.jsonl").apply { writeText(rest.joinToString("\n") + "\n") }
        val rows = rows(less, lessTrace, "less")
        assertEquals(listOf("inner_A", "thick_2"), rows.getValue("A").sorted())
        assertEquals(listOf("thick_2"), rows.getValue("t2"))
    }

    @Test fun aReportCannotBeSteeredIntoTheBundleThroughALink() {
        val out = File(tmp, "bundle")
        val alias = File(tmp, "alias")
        Files.createSymbolicLink(alias.toPath(), out.toPath())
        val message = assertFailsWith<ReplayFailure> { replay(partJob, partTrace, out, File(alias, "report")) }.message!!
        assertTrue("report" in message, message)
        assertFalse(out.exists())
    }

    @Test fun aReportThatCannotBeWrittenLeavesNoBundle() {
        val file = File(tmp, "file").apply { writeText("x") }
        val out = File(tmp, "out")
        assertFailsWith<Exception> { replay(partJob, partTrace, out, File(file, "report")) }
        assertFalse(out.exists())
        assertEquals(listOf("file"), tmp.list()!!.toList(), "no staging directory is left behind")
    }

    @Test fun aReportPathEndingInADotIsWrittenWhereItPoints() {
        val out = File(tmp, "out").apply { mkdirs() }
        replay(partJob, partTrace, out, File(tmp, "reports/."))
        assertTrue(File(out, "export.json").isFile)
        assertEquals(listOf("deviation.json", "deviation.md"), File(tmp, "reports").list()!!.sorted())
    }

    @Test fun aFailedRunLeavesAnEmptyOutputDirectoryThatWasThere() {
        val out = File(tmp, "out").apply { mkdirs() }
        val file = File(tmp, "file").apply { writeText("x") }
        assertFailsWith<Exception> { replay(partJob, partTrace, out, File(file, "report")) }
        assertEquals(emptyList(), out.list()!!.toList())
    }

    @Test fun aPathThroughAMissingDirectoryCannotReplaceAFile() {
        val notes = File(tmp, "notes.txt").apply { writeText("keep") }
        for ((out, reports) in listOf(File(tmp, "out") to File(tmp, "missing/../notes.txt"), File(tmp, "missing/../notes.txt") to null)) {
            val message = assertFailsWith<ReplayFailure> { replay(partJob, partTrace, out, reports) }.message!!
            assertTrue("not an empty directory" in message, message)
            assertEquals("keep", notes.readText())
        }
        assertFalse(File(tmp, "out").exists())
    }

    private fun refused(job: File, trace: File, reports: File?): String {
        val out = File(tmp, "refused")
        val message = assertFailsWith<ReplayFailure> { replay(job, trace, out, reports) }.message!!
        assertFalse(out.exists(), "a failed run must not leave a bundle")
        return message
    }

    @Test fun printReadingsNeedAReportDirectoryOfTheirOwn() {
        val (job, trace) = printRun("len_L" to "146.40")
        assertTrue("--report" in refused(job, trace, null))
        assertTrue("report" in refused(job, trace, File(tmp, "refused")))
        assertTrue("report" in refused(job, trace, File(tmp, "refused/inside")))
        val used = File(tmp, "used").apply { mkdirs(); File(this, "keep.txt").writeText("keep") }
        assertTrue("not an empty directory" in refused(job, trace, used))
        assertEquals(listOf("keep.txt"), used.list()!!.toList())
    }

    @Test fun aPrintReadingThatCannotBeUsedFailsTheRun() {
        val (unknown, unknownTrace) = printRun("case_outer_L" to "150.00")
        assertTrue("case_outer_L" in refused(unknown, unknownTrace, File(tmp, "r1")))
        val (inch, inchTrace) = printRun("len_L" to "5.7638")
        assertTrue("inch mode" in refused(inch, inchTrace, File(tmp, "r2")))
        val (short, _) = printRun("len_L" to "146.40")
        assertTrue("bursts" in refused(short, partTrace, File(tmp, "r3")))
    }
}
