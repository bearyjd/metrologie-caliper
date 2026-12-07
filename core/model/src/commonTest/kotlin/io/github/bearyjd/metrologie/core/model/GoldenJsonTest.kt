package io.github.bearyjd.metrologie.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer

/** Round-trips the examples of docs/PROJECT_FORMAT.md: decode to the model, encode, compare as JSON. */
class GoldenJsonTest {
    private val j = ModelJson.json

    /** Drops nulls (absent == null by PROJECT_FORMAT 5.2) and compares numbers numerically. */
    private fun norm(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterValues { it !is JsonNull }.mapValues { norm(it.value) })
        is JsonArray -> JsonArray(e.map(::norm))
        else -> e
    }

    private fun same(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { same(a[it]!!, b[it]!!) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive ->
            if (!a.isString && !b.isString) a.content.toDoubleOrNull() == b.content.toDoubleOrNull() && a.content.toDoubleOrNull() != null || a.content == b.content
            else a.isString == b.isString && a.content == b.content
        else -> false
    }

    private inline fun <reified T> roundTrip(text: String): T {
        val model = j.decodeFromString<T>(text)
        val back = norm(j.parseToJsonElement(j.encodeToString(model)))
        val orig = norm(j.parseToJsonElement(text))
        assertTrue(same(orig, back), "round trip differs\nORIG: $orig\nBACK: $back")
        assertEquals(model, j.decodeFromString<T>(j.encodeToString(model)))
        return model
    }

    @Test fun rawFrameExample() {
        val f = roundTrip<RawFrame>(DocExamples.RAW_FRAME)
        assertEquals(412, f.seq)
        assertEquals(FrameKind.NOTIFY, f.kind)
    }

    @Test fun manifestExample() {
        val m = roundTrip<ProjectManifest>(DocExamples.MANIFEST)
        assertEquals("metrologie-project", m.format)
        assertEquals(7, m.ledgers.size)
        assertEquals(-1, m.ledgers["plan-decisions"]!!.headSeq)
        assertEquals(null, m.ledgers["plan-decisions"]!!.headHash)
        assertEquals(5, m.files.size)
        assertEquals(false, m.synthetic)
    }

    @Test fun measurementLedgerEntryExample() {
        val e = roundTrip<LedgerEntry<Measurement>>(DocExamples.MEASUREMENT_ENTRY)
        val m = e.payload!!
        assertEquals(1, e.v)
        assertEquals(ValueSource.INSTRUMENT, m.source)
        assertTrue(m.value.magnitude.let { it is Magnitude.Exact && it.d.valueEquals(Decimal(60_120, 3)) })
        assertTrue(m.uncertainty.isPlaceholder)
        assertEquals(UncertaintyBasis.PLACEHOLDER, m.uncertainty.basis)
        assertEquals(FrameRef.Board("board-a4-charuco-8x12"), m.spatial!!.objectFrame)
        assertEquals(RawFrameRef("s-0007", 412), m.raw!!.frameRefs.single())
        // RSS of the three terms reproduces the stated combined value (PROJECT_FORMAT 13.2).
        val rss = kotlin.math.sqrt(m.uncertainty.terms.sumOf { it.standard * it.standard })
        assertTrue(kotlin.math.abs(rss - m.uncertainty.standard) < 1e-4, "rss=$rss")
        // The four axes stay separate fields.
        assertEquals(Confirmation.CONFIRMED_BY_USER, m.confirmation)
    }

    @Test fun associationLedgerEntryExample() {
        val e = roundTrip<LedgerEntry<Association>>(DocExamples.ASSOCIATION_ENTRY)
        assertEquals(AssociationMethod.PLANNED_ACTIVE, e.payload!!.method)
        assertEquals(PlanItemId("pi-9c1f0b7a"), e.payload!!.planItemId)
    }

    @Test fun unknownFieldsAreIgnoredAndUnknownEnumsRejectedExplicitly() {
        val withExtra = DocExamples.RAW_FRAME.replaceFirst("{", """{"x-future":123,""")
        assertEquals(412, j.decodeFromString<RawFrame>(withExtra).seq)
        // Unknown enum values are not silently coerced in v1 (PROJECT_FORMAT 5.1 asks for UNKNOWN: see Implementation notes).
        assertFailsWith<Exception> { j.decodeFromString<RawFrame>(DocExamples.RAW_FRAME.replace("NOTIFY", "TELEPATHY")) }
    }

    @Test fun featureDecisionCannotStoreAnalysisResults() {
        // I-7: MEASURED/CONSISTENT/CONFLICTING are derived, never stored.
        val json = j.encodeToString(T.feature()).replace("\"CONFIRMED\"", "\"MEASURED\"")
        assertFailsWith<Exception> { j.decodeFromString<Feature>(json) }
    }

    @Test fun sealedTypesUseTypeDiscriminator() {
        assertEquals("""{"type":"Board","boardId":"b"}""", j.encodeToString(FrameRef.serializer(), FrameRef.Board("b")))
        val c: Constraint = Constraint.AssumptionConstraint("c1", AssumptionId("as1"))
        assertEquals(c, j.decodeFromString(serializer<Constraint>(), j.encodeToString(serializer<Constraint>(), c)))
        val g: FeatureGeometry = FeatureGeometry.Circle2D(Vec3(1.0, 2.0, 0.0), Vec3(0.0, 0.0, 1.0), 8.0)
        assertEquals(g, j.decodeFromString(serializer<FeatureGeometry>(), j.encodeToString(serializer<FeatureGeometry>(), g)))
    }

    @Test fun everyPersistedTypeRoundTrips() {
        val cal: CalibrationRecord = CalibrationRecord.CameraCalibration(
            CalibrationId("cam-1"), 1, null, T.stamp(), mapOf("light" to "daylight"), ResidualStats("rms_px", 0.3, 30), null,
            "0", null, IntSize(4000, 3000), null, 2.5, "OFF", "OFF", "ON", listOf(3000.0, 3000.0, 2000.0, 1500.0, 0.0), "brown", listOf(0.1, 0.0, 0.0, 0.0, 0.0),
            "board-1", 30, 0.3, 0.2, kotlin.time.Instant.parse("2026-12-06T10:00:00Z"), "os-1",
        )
        assertEquals(cal, j.decodeFromString(serializer<CalibrationRecord>(), j.encodeToString(serializer<CalibrationRecord>(), cal)))
        val s = T.baseline()
        for (ir in s.modelIRs) assertEquals(ir, j.decodeFromString<ModelIR>(j.encodeToString(ir)))
        for (p in s.planSnapshots) assertEquals(p, j.decodeFromString<PlanSnapshot>(j.encodeToString(p)))
        for (t in s.templateInstances) assertEquals(t, j.decodeFromString<TemplateInstance>(j.encodeToString(t)))
        val profile = InstrumentProfile("sylvac-generic", 1, ProfileMatch("SY"), listOf(ProfileChannel("00005020", "int32le", "1e-9 m", InstrumentCapability.LENGTH_SOURCE)), setOf(InstrumentCapability.BUTTON_CAPTURE), Quantity.mm("0.03"))
        assertEquals(profile, j.decodeFromString<InstrumentProfile>(j.encodeToString(profile)))
        val board = BoardSpec("b", BoardKind.CHARUCO, 8, 12, Decimal.parse("20.0"), Decimal.parse("15.0"), "DICT_4X4")
        assertEquals(board, j.decodeFromString<BoardSpec>(j.encodeToString(board)))
        val pf = PartFrame("A", FrameRef.Board("b"), RigidTransform(Vec3(0.0, 0.0, 0.0), Quat(0.0, 0.0, 0.0, 1.0)), T.user, listOf(DatumDef("A", "largest_face", null, Confirmation.PROPOSED)), 1)
        assertEquals(pf, j.decodeFromString<PartFrame>(j.encodeToString(pf)))
        val decision = PlanDecision(PlanItemId("pi-1"), PlanDecisionKind.WAIVE, "r", T.user, T.stamp())
        assertEquals(decision, j.decodeFromString<PlanDecision>(j.encodeToString(decision)))
    }
}
