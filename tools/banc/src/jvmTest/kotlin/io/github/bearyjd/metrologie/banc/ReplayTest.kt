package io.github.bearyjd.metrologie.banc

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val fixtures = File(System.getProperty("banc.fixtures"))
private val NAMES = listOf("block", "cylinder", "plate")

private fun json(f: File): JsonObject = Json.parseToJsonElement(f.readText()).jsonObject
private fun JsonElement.text() = jsonPrimitive.content
private fun JsonObject.points(key: String) = getValue(key).jsonArray.map { p -> p.jsonArray.map { it.jsonPrimitive.double } }

/** Binary STL triangles as 9 coordinates each. */
private fun triangles(f: File): List<DoubleArray> {
    val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    return (0 until b.getInt(80)).map { i ->
        val at = 84 + i * 50 + 12
        DoubleArray(9) { b.getFloat(at + it * 4).toDouble() }
    }
}

/** Ray parity along a slightly skewed direction, so that no probe ray runs along a triangle edge. */
private fun inside(p: List<Double>, mesh: List<DoubleArray>): Boolean {
    val d = doubleArrayOf(1.0, 0.0137, 0.0071)
    var hits = 0
    for (t in mesh) {
        val e1 = DoubleArray(3) { t[3 + it] - t[it] }
        val e2 = DoubleArray(3) { t[6 + it] - t[it] }
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val h = cross(d, e2)
        val det = dot(e1, h)
        if (abs(det) < 1e-12) continue
        val s = DoubleArray(3) { p[it] - t[it] }
        val u = dot(s, h) / det
        val q = cross(s, e1)
        val v = dot(d, q) / det
        if (u >= 0 && v >= 0 && u + v <= 1 && dot(e2, q) / det > 0) hits++
    }
    return hits % 2 == 1
}

class ReplayTest {
    private val tmp = Files.createTempDirectory("banc-test").toFile()

    @AfterTest fun clean() { tmp.deleteRecursively() }

    private fun job(name: String) = File(fixtures, "$name.job.json")
    private fun trace(name: String) = File(fixtures, "$name.trace.jsonl")
    private fun bundle(name: String, job: File = job(name), trace: File = trace(name)) = File(tmp, "out-$name").also { replay(job, trace, it) }

    private fun edited(file: File, edit: (String) -> String) = File(tmp, "edited-${file.name}").apply { writeText(edit(file.readText())) }

    private fun refused(job: File, trace: File): String {
        val out = File(tmp, "refused")
        val message = assertFailsWith<ReplayFailure> { replay(job, trace, out) }.message!!
        assertFalse(out.exists(), "a failed run must not leave a bundle")
        return message
    }

    private fun readings(bundle: File) = json(File(bundle, "readings.json")).getValue("measurements").jsonArray.map { it.jsonObject }

    @Test fun exportedParametersEqualTheTypedValues() {
        for (name in NAMES) {
            val model = json(File(bundle(name), "export.json")).getValue("model").jsonObject
            val exported = model.getValue("parameters").jsonArray.map { it.jsonObject }.associate { it.getValue("name").text() to it.getValue("valueMm").jsonPrimitive.double }
            for ((param, value) in json(File(fixtures, "$name.expected.json")).getValue("parameters").jsonObject)
                assertEquals(value.jsonPrimitive.double, exported.getValue(param), 1e-6, "$name $param")
        }
    }

    @Test fun exportedMeshMatchesTheProbePoints() {
        for (name in NAMES) {
            val out = bundle(name)
            val mesh = triangles(out.listFiles()!!.single { it.name.endsWith(".stl") && !it.name.endsWith("_phone_case.stl") })
            val expected = json(File(fixtures, "$name.expected.json"))
            for (p in expected.points("solid")) assertTrue(inside(p, mesh), "$name: $p should be solid")
            for (p in expected.points("empty")) assertFalse(inside(p, mesh), "$name: $p should be empty")
        }
    }

    @Test fun theBundleHoldsEveryFileItLists() {
        val out = bundle("plate")
        val listed = json(File(out, "export.json")).getValue("files").jsonArray.map { it.jsonObject.getValue("path").text() }
        assertEquals((listed + "export.json").toSet(), out.list()!!.toSet())
    }

    @Test fun aSyntheticRunNeverEmitsAnInstrumentReading() {
        for (name in NAMES) {
            val rows = readings(bundle(name))
            assertTrue(rows.isNotEmpty())
            assertTrue(rows.none { it.getValue("source").text() == "INSTRUMENT" }, name)
            val accepted = rows.filter { it.getValue("confirmation").text() == "AUTO_ACCEPTED" }
            assertTrue(accepted.isNotEmpty() && accepted.all { it.getValue("source").text() == "SIMULATED" }, name)
        }
    }

    @Test fun aCapturedTraceGivesInstrumentReadingsConfirmedAutomatically() {
        val captured = edited(trace("block")) { it.replace(",\"synthetic\":\"true\"", "") }
        val job = edited(job("block")) { it.replace("\"synthetic\"", "\"captured\"") }
        val rows = readings(bundle("block", job, captured))
        assertTrue(rows.all { it.getValue("source").text() == "INSTRUMENT" })
        assertTrue(rows.none { it.getValue("confirmation").text() == "CONFIRMED_BY_USER" })
    }

    @Test fun aSyntheticTraceCannotBePassedOffAsCaptured() {
        val job = edited(job("block")) { it.replace("\"synthetic\"", "\"captured\"") }
        assertTrue("synthetic" in refused(job, trace("block")))
    }

    @Test fun anInchLikeBurstFailsTheRun() {
        // 37.80 typed as 1.4882 ("1.4882" is 6 key frames, one more than "37.80").
        val lines = trace("block").readLines()
        val at = lines.indexOfFirst { "\"bytesHex\":\"33\"" in it }
        val wide = lines.toMutableList()
        "1.4882".forEachIndexed { i, c ->
            val line = lines[at + minOf(i, 4)].replace(Regex("\"bytesHex\":\"..\""), "\"bytesHex\":\"%02x\"".format(c.code))
            val spread = line.replace(Regex("\"bootNanos\":(\\d+)")) { "\"bootNanos\":" + (it.groupValues[1].toLong() + if (i == 5) 10_000_000 else 0) }
            if (i < 5) wide[at + i] = spread else wide.add(at + i, spread)
        }
        var seq = 0
        val renumbered = wide.joinToString("\n") { it.replace(Regex("\"seq\":\\d+"), "\"seq\":${++seq}") }
        val message = refused(job("block"), edited(trace("block")) { renumbered })
        assertTrue("inch mode" in message, message)
    }

    @Test fun aJobThatLeavesTheModelUndeterminedFails() {
        val job = edited(job("cylinder")) { it.replace(Regex("\\{\\s*\"item\": \"len_H\",\\s*\"jawMode\": \"OUTSIDE\"\\s*},"), "") }
        // Drop the matching burst (keys 6..11 of the trace: "53.40" and Enter).
        val short = edited(trace("cylinder")) { t -> t.lines().filterIndexed { i, _ -> i !in 6..11 }.joinToString("\n").let { s -> var seq = 0; s.replace(Regex("\"seq\":\\d+")) { "\"seq\":${++seq}" } } }
        val message = refused(job, short)
        assertTrue("determined" in message, message)
    }

    @Test fun unexpectedInputFailsWithAClearMessage() {
        val block = trace("block")
        val bursts = "bursts"
        assertTrue(bursts in refused(job("block"), edited(block) { t -> t.trimEnd().lines().dropLast(6).joinToString("\n") }))
        assertTrue("unterminated" in refused(job("block"), edited(block) { t -> t.trimEnd().lines().dropLast(1).joinToString("\n") }))
        assertTrue("len_Q" in refused(edited(job("block")) { it.replace("len_W", "len_Q") }, block))
        assertTrue("mm" in refused(edited(job("block")) { it.replace("\"units\": \"mm\"", "\"units\": \"inch\"") }, block))
        assertTrue(refused(edited(job("block")) { it.replaceFirst("OUTSIDE", "INSIDE") }, block).contains("MODE_MISMATCH"))
        assertTrue("line 1" in refused(job("block"), edited(block) { "not json\n$it" }))
        // A value far from the reading it repeats is not confirmed automatically.
        val off = edited(block) { t -> t.lines().toMutableList().also { l -> l[18] = l[18].replace("\"bytesHex\":\"36\"", "\"bytesHex\":\"39\"") }.joinToString("\n") }
        assertTrue("IMPLAUSIBLE" in refused(job("block"), off))
    }

    @Test fun anOutputDirectoryInUseIsNotOverwritten() {
        val out = File(tmp, "used").apply { mkdirs(); File(this, "keep.txt").writeText("keep") }
        assertFailsWith<ReplayFailure> { replay(job("block"), trace("block"), out) }
        assertEquals(listOf("keep.txt"), out.list()!!.toList())
    }
}
