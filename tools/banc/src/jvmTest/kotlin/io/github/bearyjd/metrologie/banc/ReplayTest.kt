package io.github.bearyjd.metrologie.banc

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.hypot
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
private val NAMES = listOf("blindbore", "block", "cylinder", "hollow", "lbracket", "phonecase", "phonecasefit", "plate", "plategrid", "shaft", "slot", "standardsize")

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
            val mesh = triangles(out.listFiles()!!.single { it.name.endsWith(".stl") && !it.name.endsWith("_phone_case.stl") && !it.name.endsWith("_fit_coupon.stl") })
            val expected = json(File(fixtures, "$name.expected.json"))
            for (p in expected.points("solid")) assertTrue(inside(p, mesh), "$name: $p should be solid")
            for (p in expected.points("empty")) assertFalse(inside(p, mesh), "$name: $p should be empty")
        }
    }

    @Test fun thePhoneCaseBundleMatchesTheHandDerivedCaseProbes() {
        val out = bundle("phonecase")
        val files = out.list()!!
        for (suffix in listOf("_phone_case_build123d.py", "_phone_case.stl", "_phone_case.3mf", "_phone_case.scad"))
            assertTrue(files.any { it.endsWith(suffix) }, suffix)
        val header = json(File(out, "export.json"))
        assertEquals("no camera, button or port openings", header.getValue("phoneCase").jsonObject.getValue("openings").text())
        assertEquals(
            listOf("fit", "wall", "lip", "lip_t", "corner"),
            header.getValue("assumed").jsonArray.map { it.jsonObject.getValue("name").text() },
        )
        val mesh = triangles(out.listFiles()!!.single { it.name.endsWith("_phone_case.stl") })
        val case = json(File(fixtures, "phonecase.expected.json")).getValue("case").jsonObject
        for (p in case.points("solid")) assertTrue(inside(p, mesh), "$p should be solid")
        for (p in case.points("empty")) assertFalse(inside(p, mesh), "$p should be empty")
    }

    @Test fun anAcceptedSizeIsAssumedInTheBundleAndTheReadingKeepsItsValue() {
        // The fixture's bore reads the seat size exactly; here its last digit is 4 instead.
        val over = edited(trace("standardsize")) { text ->
            text.lines().joinToString("\n") { if ("\"seq\":17," in it) it.replace("\"bytesHex\":\"30\"", "\"bytesHex\":\"34\"") else it }
        }
        val out = bundle("standardsize", trace = over)
        val model = json(File(out, "export.json")).getValue("model").jsonObject
        val bore = model.getValue("parameters").jsonArray.map { it.jsonObject }.single { it.getValue("name").text() == "Di" }
        assertEquals("ASSUMED", bore.getValue("valueClass").text())
        val record = model.getValue("standardSizes").jsonArray.single().jsonObject
        assertEquals("AUTO_ACCEPTED", record.getValue("acceptedBy").text())
        assertEquals(16.0, record.getValue("nominalMm").jsonPrimitive.double)
        assertEquals(16.04, record.getValue("readingMm").jsonPrimitive.double, 1e-9)
        assertEquals(0.04, record.getValue("differenceMm").jsonPrimitive.double, 1e-9)
        assertTrue(readings(out).any { it.getValue("valueMm").text() == "16.04" })
    }

    @Test fun aSizeThatTheReadingDoesNotLookLikeEndsTheRun() {
        val wrong = edited(job("standardsize")) { it.replace("bearing:M8-16-4:D", "bearing:M5-19-6:D") }
        assertTrue("size for dia_i_a" in refused(wrong, trace("standardsize")))
    }

    @Test fun aJobsFitProfileAndCouponReachTheBundleWithoutTouchingTheReadings() {
        val out = bundle("phonecasefit")
        val header = json(File(out, "export.json"))
        val profile = header.getValue("fitProfile").jsonObject
        assertEquals("synthetic printer (fixture)", profile.getValue("printer").text())
        assertEquals(0.5, profile.getValue("fitMm").jsonPrimitive.double)
        assertEquals(4, header.getValue("fitCoupon").jsonObject.getValue("pieces").jsonArray.size)
        val expected = json(File(fixtures, "phonecasefit.expected.json"))
        for ((suffix, key) in listOf("_phone_case.stl" to "case", "_fit_coupon.stl" to "coupon")) {
            val mesh = triangles(out.listFiles()!!.single { it.name.endsWith(suffix) })
            val probes = expected.getValue(key).jsonObject
            for (p in probes.points("solid")) assertTrue(inside(p, mesh), "$key: $p should be solid")
            for (p in probes.points("empty")) assertFalse(inside(p, mesh), "$key: $p should be empty")
        }
        assertTrue(out.list()!!.any { it.endsWith("_fit_coupon_build123d.py") })
        fun values(bundle: File) = readings(bundle).map { it.getValue("valueMm").toString() }
        assertEquals(values(bundle("phonecase")), values(out))
    }

    @Test fun anUnusableFitProfileFailsTheRun() {
        val wide = edited(job("phonecasefit")) { it.replace("\"fitMm\": 0.5", "\"fitMm\": 9") }
        assertTrue("clearance" in refused(wide, trace("phonecasefit")))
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

    @Test fun aTraceWithoutTheSyntheticMarkerStillGivesSimulatedReadings() {
        val unmarked = edited(trace("block")) { it.replace(",\"synthetic\":\"true\"", "") }
        val out = bundle("block", trace = unmarked)
        assertTrue(readings(out).all { it.getValue("source").text() == "SIMULATED" })
        assertEquals("true", json(File(out, "export.json")).getValue("synthetic").text())
    }

    /** Checks that the bundle's mesh has the expected holes and no other opening; returns them as x, y, d. */
    private fun assertExactlyTheExpectedHoles(out: File, name: String): List<List<Double>> {
        val expected = json(File(fixtures, "$name.expected.json"))
        val params = expected.getValue("parameters").jsonObject.mapValues { it.value.jsonPrimitive.double }
        val holes = expected.getValue("holes").jsonArray.map { h -> listOf("x", "y", "d").map { h.jsonObject.getValue(it).jsonPrimitive.double } }

        // Mesh: every bottom-face vertex that is not on the outline lies on the rim of one expected hole.
        val rim = triangles(out.listFiles()!!.single { it.name.endsWith(".stl") })
            .flatMap { t -> (0 until 3).map { Triple(t[it * 3], t[it * 3 + 1], t[it * 3 + 2]) } }
            .filter { (x, y, z) -> abs(z) < 1e-4 && x > 1e-3 && y > 1e-3 && x < params.getValue("L") - 1e-3 && y < params.getValue("W") - 1e-3 }
            .map { it.first to it.second }.distinct()
        var onExpectedRims = 0
        for ((x, y, d) in holes) {
            val own = rim.filter { hypot(it.first - x, it.second - y) < d }
            assertTrue(own.size >= 8, "hole at $x, $y has ${own.size} rim vertices")
            for (p in own) assertEquals(d / 2, hypot(p.first - x, p.second - y), 1e-4, "hole at $x, $y")
            assertEquals(x, (own.minOf { it.first } + own.maxOf { it.first }) / 2, 1e-2)
            assertEquals(y, (own.minOf { it.second } + own.maxOf { it.second }) / 2, 1e-2)
            onExpectedRims += own.size
        }
        assertEquals(rim.size, onExpectedRims, "no other opening")
        return holes
    }

    @Test fun thePlateGridMeshHoldsExactlyTheExpectedHoles() {
        assertEquals(6, assertExactlyTheExpectedHoles(bundle("plategrid"), "plategrid").size)
    }

    @Test fun thePlateMeshAndDrawingHoldExactlyTheExpectedHoles() {
        val out = bundle("plate")
        val holes = assertExactlyTheExpectedHoles(out, "plate")

        // Drawing: the DXF holds the same circles.
        val dxf = out.listFiles()!!.single { it.name.endsWith(".dxf") }.readLines().map { it.trim() }.chunked(2)
        val circles = ArrayList<MutableMap<String, String>>()
        var current: MutableMap<String, String>? = null
        for ((code, value) in dxf) {
            if (code == "0") current = if (value == "CIRCLE") HashMap<String, String>().also { circles += it } else null
            else current?.put(code, value)
        }
        val drawn = circles.map { c -> listOf(c.getValue("10").toDouble(), c.getValue("20").toDouble(), c.getValue("40").toDouble() * 2) }
        assertEquals(holes.sortedBy { it.toString() }, drawn.sortedBy { it.toString() })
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

    /** The slot of the fixture is off centre, which the template's centred_slot assumption rules out until it is relaxed. */
    @Test fun aReadingAgainstAnAssumptionFailsUnlessTheJobRelaxesIt() {
        val held = edited(job("slot")) { it.replace("\"centred_slot\"", "") }
        val message = refused(held, trace("slot"))
        assertTrue("lig_side_far" in message && "IMPLAUSIBLE" in message, message)
    }

    @Test fun relaxingAnAssumptionTheTemplateDoesNotHaveFails() {
        val job = edited(job("slot")) { it.replace("centred_slot", "centred_slit") }
        assertTrue("centred_slit" in refused(job, trace("slot")))
    }

    @Test fun aJobNameThatIsNotASafePathComponentFails() {
        for (name in listOf("..", "a/b", "../x", "", " lead")) {
            val job = edited(job("block")) { it.replace("Synthetic block", name) }
            assertTrue("name" in refused(job, trace("block")), name)
        }
    }

    @Test fun nothingIsWrittenThroughASymlink() {
        val elsewhere = File(tmp, "elsewhere").apply { mkdirs() }
        val link = File(tmp, "link")
        Files.createSymbolicLink(link.toPath(), elsewhere.toPath())
        assertTrue("symbolic link" in assertFailsWith<ReplayFailure> { replay(job("block"), trace("block"), link) }.message!!)
        assertEquals(emptyList(), elsewhere.list()!!.toList())
    }

    @Test fun anOutputDirectoryInUseIsNotOverwritten() {
        val out = File(tmp, "used").apply { mkdirs(); File(this, "keep.txt").writeText("keep") }
        assertFailsWith<ReplayFailure> { replay(job("block"), trace("block"), out) }
        assertEquals(listOf("keep.txt"), out.list()!!.toList())
    }
}
