package io.github.bearyjd.metrologie.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The slot-plate scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierSlotDataTest {
    private fun data(bundle: String) = File(System.getProperty("atelier.data"), "$bundle/ir-0001_build123d.py").readText()

    @Test fun slotPlate() = assertEquals(data("slot"), Scripts.build123d(syntheticModel("slot_plate", SLOT)))

    @Test fun everyWebAtTheLimit() = assertEquals(
        data("slot_webs"),
        Scripts.build123d(syntheticModel("slot_plate", mapOf("L" to 40.0, "W" to 10.0, "T" to 3.0, "sw" to 9.998, "sl" to 39.998, "ex" to 0.001, "ey" to 0.001))),
    )
}
