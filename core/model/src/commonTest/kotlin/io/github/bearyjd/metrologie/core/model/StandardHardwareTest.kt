package io.github.bearyjd.metrologie.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StandardHardwareTest {
    private fun nominal(id: String): Double = assertNotNull(StandardHardware.byId(id), id).nominalMm

    @Test fun everyRowNamesItsSource() {
        assertTrue(StandardHardware.sizes.isNotEmpty())
        for (s in StandardHardware.sizes) {
            assertEquals("https://github.com/gumyr/bd_warehouse", s.source.repository)
            assertEquals("bd0ad3c0de32b0e192a1dc5974ab17675be2bb21", s.source.commit)
            assertTrue(s.source.file.startsWith("src/bd_warehouse/data/") && s.source.file.endsWith(".csv"), s.id)
            assertEquals("Apache-2.0", s.source.licence)
            assertEquals(s.nominalMm, s.nominal.magnitude.asDouble, s.id)
        }
        assertEquals(StandardHardware.sizes.size, StandardHardware.sizes.map { it.id }.distinct().size)
    }

    /** Rows copied by hand from the cited files, so that an edit of the table is seen. */
    @Test fun pinnedRows() {
        assertEquals(listOf(3.2, 3.4, 3.6), listOf("close", "normal", "loose").map { nominal("clearance:M3:$it") })
        assertEquals(listOf(13.0, 14.0, 15.0), listOf("close", "normal", "loose").map { nominal("clearance:M12:$it") })
        assertEquals(listOf(2.5, 2.7), listOf("soft", "hard").map { nominal("tap:M3-0.5:$it") })
        assertEquals(listOf(10.8, 11.2), listOf("soft", "hard").map { nominal("tap:M12-1.25:$it") })
        assertEquals(listOf(8.0, 22.0), listOf("d", "D").map { nominal("bearing:M8-22-7:$it") })
        assertEquals(listOf(10.0, 35.0), listOf("d", "D").map { nominal("bearing:M10-35-11:$it") })
        val count = StandardHardware.sizes.groupingBy { it.kind }.eachCount()
        assertEquals(14 * 3, count[HardwareKind.CLEARANCE_HOLE])
        assertEquals(31 * 2, count[HardwareKind.TAP_HOLE])
        assertEquals(31, count[HardwareKind.BEARING_OUTER])
        assertEquals(31, count[HardwareKind.BEARING_BORE])
        assertNull(StandardHardware.byId("clearance:M3:huge"))
    }

    @Test fun aHoleReadingIsOfferedTheSizesWithinTwoSigmaNearestFirst() {
        val found = StandardHardware.propose(3.38, 0.05, ContactMode.INSIDE)
        val first = found.first()
        assertEquals("clearance:M3:normal", first.id)
        assertEquals(HardwareKind.CLEARANCE_HOLE, first.kind)
        assertEquals(3.38, first.readingMm)
        assertEquals(-0.02, first.differenceMm, 1e-12)
        assertEquals(Quantity.mm("3.4"), first.nominal)
        assertEquals(StandardHardware.byId(first.id)!!.source, first.source)
        assertTrue(found.all { kotlin.math.abs(it.differenceMm) < 0.1 }, found.toString())
        assertEquals(found.map { kotlin.math.abs(it.differenceMm) }.sorted(), found.map { kotlin.math.abs(it.differenceMm) })
        assertTrue(found.none { it.kind == HardwareKind.BEARING_BORE })
    }

    @Test fun aShaftReadingIsOfferedBearingBoresOnly() {
        val found = StandardHardware.propose(8.01, 0.03, ContactMode.OUTSIDE)
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it.kind == HardwareKind.BEARING_BORE && it.nominal == Quantity.mm("8") }, found.toString())
    }

    /** FEATURE_RECOGNITION 5.5: |reading - nominal| < 2 sigma, strictly. */
    @Test fun theWindowIsStrictAndNothingIsOfferedOutsideIt() {
        assertTrue(StandardHardware.propose(16.25, 0.125, ContactMode.INSIDE).none { it.nominal == Quantity.mm("16") })
        assertTrue(StandardHardware.propose(16.249, 0.125, ContactMode.INSIDE).any { it.nominal == Quantity.mm("16") })
        assertEquals(emptyList(), StandardHardware.propose(200.0, 0.05, ContactMode.INSIDE))
    }

    @Test fun nothingIsOfferedForOtherJawsOrUnusableNumbers() {
        for (jaw in listOf(ContactMode.DEPTH, ContactMode.STEP, ContactMode.UNSPECIFIED))
            assertEquals(emptyList(), StandardHardware.propose(3.4, 0.05, jaw))
        for ((reading, sigma) in listOf(Double.NaN to 0.05, 3.4 to Double.POSITIVE_INFINITY, 3.4 to 0.0, 3.4 to -1.0, 3.4 to Double.NaN, 0.0 to 1.0, -0.1 to 1.0))
            assertEquals(emptyList(), StandardHardware.propose(reading, sigma, ContactMode.INSIDE))
    }
}
