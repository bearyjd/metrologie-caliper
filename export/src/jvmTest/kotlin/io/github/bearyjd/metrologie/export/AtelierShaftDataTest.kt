package io.github.bearyjd.metrologie.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The stepped-shaft scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierShaftDataTest {
    private fun data(bundle: String) = File(System.getProperty("atelier.data"), "$bundle/ir-0001_build123d.py").readText()

    @Test fun threeSteps() = assertEquals(data("shaft"), Scripts.build123d(syntheticModel("stepped_shaft_3", SHAFT)))

    @Test fun eightThinSteps() = assertEquals(data("shaft_thin"), Scripts.build123d(syntheticModel("stepped_shaft_8", THIN_SHAFT)))
}
