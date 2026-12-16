package io.github.bearyjd.metrologie.ui.design

import androidx.compose.ui.geometry.Size
import io.github.bearyjd.metrologie.core.model.ModelStatus
import io.github.bearyjd.metrologie.core.model.PlanStatus
import io.github.bearyjd.metrologie.core.model.ValueClass
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesignLogicTest {
    @Test fun valueTextDiffersPerClass() {
        val texts = ValueClass.entries.map { ValueFormat.forClass("40.02", "mm", it) }
        assertEquals(texts.size, texts.toSet().size, "each class has its own text format")
        assertEquals("40.02 mm", ValueFormat.forClass("40.02", "mm", ValueClass.MEASURED))
        assertEquals("(40.02) mm", ValueFormat.forClass("40.02", "mm", ValueClass.INFERRED))
        assertEquals("≈ 40.02 mm", ValueFormat.forClass("40.02", "mm", ValueClass.ESTIMATED))
        assertEquals("40.02 mm =", ValueFormat.forClass("40.02", "mm", ValueClass.ASSUMED))
    }

    @Test fun everyStatusAndProvenanceHasADistinctGlyphOrLine() {
        // Colour must never be the only channel: glyph+label are unique per status and per provenance class.
        assertEquals(StatusKind.entries.size, StatusKind.entries.map { it.glyph }.toSet().size)
        assertEquals(ProvenanceKind.entries.size, ProvenanceKind.entries.map { it.glyph }.toSet().size)
        StatusKind.entries.forEach { assertNotEquals(0, it.label) }
    }

    @Test fun greenIsOnlyForConfirmedAndMeasured() {
        val greenTones = Tone.entries.filter { lightMetrologieColors().of(it) == lightMetrologieColors().confirmed }
        assertEquals(setOf(Tone.CONFIRMED, Tone.MEASURED), greenTones.toSet())
        assertEquals(Tone.CONFIRMED, StatusKind.CONFIRMED.tone)
        assertTrue(StatusKind.entries.filter { it.tone == Tone.CONFIRMED } == listOf(StatusKind.CONFIRMED))
        assertTrue(ProvenanceKind.entries.filter { it.tone == Tone.CONFIRMED || it.tone == Tone.MEASURED } == listOf(ProvenanceKind.MEASURED))
    }

    @Test fun planStatusMapping() {
        assertEquals(StatusKind.NEXT, StatusKind.of(PlanStatus.ACTIVE))
        assertEquals(StatusKind.CAPTURED, StatusKind.of(PlanStatus.CAPTURED))
        assertEquals(StatusKind.CONFIRMED, StatusKind.of(PlanStatus.CONFIRMED))
        assertEquals(StatusKind.CONFLICT, StatusKind.of(PlanStatus.CONFLICT))
        assertEquals(StatusKind.PENDING, StatusKind.of(PlanStatus.PENDING))
        assertEquals(StatusKind.WAIVED, StatusKind.of(PlanStatus.WAIVED))
    }

    @Test fun modelStatusIsFourStates() {
        assertEquals(4, ModelStatusStyle.entries.size)
        assertEquals(ModelStatusStyle.DETERMINED_UNVERIFIED, ModelStatusStyle.of(ModelStatus.DETERMINED_UNVERIFIED))
        // "Determined" is never styled like "verified".
        assertNotEquals(ModelStatusStyle.of(ModelStatus.DETERMINED_UNVERIFIED).tone, ModelStatusStyle.of(ModelStatus.VERIFIED).tone)
        assertNotEquals(ModelStatusStyle.of(ModelStatus.DETERMINED_UNVERIFIED).glyph, ModelStatusStyle.of(ModelStatus.VERIFIED).glyph)
    }

    @Test fun resolutionFromDisplayIsNotAccuracy() {
        assertEquals("0.01 mm", ValueFormat.resolutionFromDisplay("12.34", "mm"))
        assertEquals("0.001 mm", ValueFormat.resolutionFromDisplay("-0.123", "mm"))
        assertEquals("1 mm", ValueFormat.resolutionFromDisplay("12", "mm"))
        assertNull(ValueFormat.resolutionFromDisplay("OL", "mm"))
    }

    @Test fun statusTextChannel() {
        assertEquals("4.01 ?", ValueFormat.withStatus("4.01", StatusKind.CAPTURED))
        assertEquals("! 7.9", ValueFormat.withStatus("7.9", StatusKind.CONFLICT))
        assertEquals("59.98", ValueFormat.withStatus("59.98", StatusKind.CONFIRMED))
    }

    @Test fun mmFormatting() {
        assertEquals("0.070", ValueFormat.mm(0.07))
        assertEquals("-1.25", ValueFormat.mm(-1.25, 2))
        assertEquals("3", ValueFormat.mm(2.6, 0))
    }

    @Test fun dedupeKeepsActiveOverRecheck() {
        val dims = listOf(
            DiagramDim(DiagramAnchor.Length, StatusKind.CONFIRMED, "60.0"),
            DiagramDim(DiagramAnchor.Length, StatusKind.NEXT, null),
            DiagramDim(DiagramAnchor.Width, StatusKind.PENDING, null),
        )
        val out = DiagramGeometry.dedupe(dims)
        assertEquals(2, out.size)
        assertEquals(StatusKind.NEXT, out.single { it.anchor == DiagramAnchor.Length }.status)
        assertEquals(StatusKind.NEXT, out.last().status, "active draws last (on top)")
    }

    @Test fun geometryPlacesPlateAnchors() {
        val layout = DiagramGeometry.layout(DiagramShape.Plate(2, 2), Size(600f, 400f), 16f)
        for (a in listOf(
            DiagramAnchor.Length, DiagramAnchor.Width, DiagramAnchor.Height, DiagramAnchor.HoleDia(1, 1),
            DiagramAnchor.EdgeX(0, false), DiagramAnchor.EdgeX(1, true), DiagramAnchor.EdgeY(0, false), DiagramAnchor.EdgeY(1, true),
            DiagramAnchor.PitchX(0, 0, false), DiagramAnchor.PitchX(0, 1, true), DiagramAnchor.PitchY(1, 0, false),
        )) assertNotNull(DiagramGeometry.segment(layout, a), a.toString())
        assertNull(DiagramGeometry.segment(layout, DiagramAnchor.Diameter))
        val len = DiagramGeometry.segment(layout, DiagramAnchor.Length)!!
        assertEquals(layout.body.width, len.b.x - len.a.x, 0.01f)
        assertTrue(layout.body.right <= 600f && layout.body.bottom <= 400f)
    }

    @Test fun blockHeightDimensionLeavesRoomForItsLabelOnTheRight() {
        // A phone-width canvas (about 330 x 220 px at 1x): the height line plus a six-character label (about 40 px) must fit.
        val size = Size(330f, 220f)
        val layout = DiagramGeometry.layout(DiagramShape.Block, size, 16f)
        val h = DiagramGeometry.segment(layout, DiagramAnchor.Height)!!
        assertTrue(h.b.x + 48f <= size.width, "height line at ${h.b.x} leaves under 48 px for its label")
    }

    @Test fun cylinderHasDiameterNotWidth() {
        val layout = DiagramGeometry.layout(DiagramShape.Cylinder, Size(600f, 400f), 16f)
        assertNotNull(DiagramGeometry.segment(layout, DiagramAnchor.Diameter))
        assertNull(DiagramGeometry.segment(layout, DiagramAnchor.Width))
        assertNull(DiagramGeometry.segment(layout, DiagramAnchor.Height))
    }
}
