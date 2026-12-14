package io.github.bearyjd.metrologie.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The bored-cylinder scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierBoreDataTest {
    private fun data(bundle: String) = File(System.getProperty("atelier.data"), "$bundle/ir-0001_build123d.py").readText()

    @Test fun throughBore() = assertEquals(data("tube"), Scripts.build123d(syntheticModel(PartGeometry.CYLINDER_HOLLOW, TUBE)))

    @Test fun blindBore() = assertEquals(data("cup"), Scripts.build123d(syntheticModel(PartGeometry.CYLINDER_HOLLOW_BLIND, CUP)))
}
