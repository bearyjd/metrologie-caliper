package io.github.bearyjd.metrologie.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The L-bracket scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierBracketDataTest {
    private fun data(bundle: String) = File(System.getProperty("atelier.data"), "$bundle/ir-0001_build123d.py").readText()

    @Test fun plain() = assertEquals(data("bracket"), Scripts.build123d(syntheticModel("l_bracket", BRACKET)))

    @Test fun thin() = assertEquals(data("bracket_thin"), Scripts.build123d(syntheticModel("l_bracket", THIN_BRACKET)))
}
