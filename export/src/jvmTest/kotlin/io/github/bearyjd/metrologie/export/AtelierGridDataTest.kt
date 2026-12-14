package io.github.bearyjd.metrologie.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The hole-grid scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierGridDataTest {
    private fun data(bundle: String) = File(System.getProperty("atelier.data"), "$bundle/ir-0001_build123d.py").readText()

    @Test fun tiedGrid() = assertEquals(data("grid"), Scripts.build123d(gridModel(3, 2, tiedValues(3, 2))))

    @Test fun relaxedHoles() = assertEquals(data("grid_free"), Scripts.build123d(gridModel(2, 3, FREE_2X3)))
}
