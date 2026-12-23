package io.github.bearyjd.metrologie.project

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class ExportFileShareTest {
    private fun scrubber(vararg serials: String) = Scrubber(true, null).also { s ->
        serials.forEach { s.learn(JsonObject(mapOf("make" to JsonPrimitive("Make"), "model" to JsonPrimitive("Model"), "serial" to JsonPrimitive(it)))) }
    }
    private fun shared(name: String, text: String, vararg serials: String) = ExportFileShare.redact(name, text.encodeToByteArray(), scrubber(*serials)).decodeToString()

    @Test fun numbersThatAreDataStayAsTheyAre() {
        val scad = "x = 0.123456;\ny = 123456.5;\nw = 60.12;  // instrument Make Model (123456), note 123456\n"
        assertEquals(scad.replace("(123456)", "(instrument-1)").replace("note 123456", "note instrument-1"), shared("a.scad", scad, "123456"))
        val json = "{\n  \"size\": 123456,\n  \"valueMm\": 1.123456,\n  \"valueText\": \"1.123456\",\n  \"instrument\": \"Make Model (123456)\"\n}\n"
        assertEquals(json.replace("(123456)", "(instrument-1)"), shared("readings.json", json, "123456"))
        val csv = "# note, with comma\nid,value_mm,instrument\nm-1,0.123456,\"Make \"\"Model\"\"\"\nm-2,123456.75,Make Model (123456)\n"
        assertEquals(csv.replace("(123456)", "(instrument-1)"), shared("readings.csv", csv, "123456"))
    }

    @Test fun rawFrameBytesThatHoldTheSerialAreEmptied() {
        val hex = "SN-12345".encodeToByteArray().joinToString("") { it.toString(16) }
        assertEquals("a,;2f7b3903,b\n", shared("readings.csv", "a,$hex;2f7b3903,b\n", "SN-12345"))
        assertEquals("[\"\", \"2f7b3903\"]", shared("readings.json", "[\"$hex\", \"2f7b3903\"]", "SN-12345"))
    }

    @Test fun aSerialInAnStlHeaderIsReplacedAndTheMeshStays() {
        val stl = ByteArray(134) { if (it < 80) ' '.code.toByte() else (it * 7).toByte() }.also { "bin caliper SN-12345".encodeToByteArray().copyInto(it) }
        val out = ExportFileShare.redact("a.stl", stl, scrubber("SN-12345"))
        assertEquals("bin caliper instrument-1".padEnd(80), out.copyOf(80).decodeToString())
        assertEquals(stl.drop(80), out.drop(80))
    }

    @Test fun aFileThatCannotBeRewrittenIsRefused() {
        assertFailsWith<ProjectException> { shared("a.3mf", "PK meta SN-12345 <mesh>1 2 3", "SN-12345") }
        assertFailsWith<ProjectException> { shared("a.bin", "x SN-12345", "SN-12345") }
        val clean = "PK meta <mesh> SN-12345".encodeToByteArray()
        assertSame(clean, ExportFileShare.redact("a.3mf", clean, scrubber("SN-12345")), "only what stands before the mesh is text")
    }
}
