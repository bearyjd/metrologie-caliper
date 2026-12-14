package io.github.bearyjd.metrologie.engine.constraints

import kotlin.test.Test
import kotlin.test.assertEquals

class TemplateFeatureTest {
    /**
     * A reading is associated with its technique's feature. The one feature no template lists is the L-bracket's `stock`:
     * the session writes its record with the first reading that names it.
     */
    @Test fun onlyTheBracketWidthNamesAFeatureItsTemplateDoesNotList() {
        val undeclared = Templates.all().flatMap { t ->
            val declared = t.features.mapTo(HashSet()) { it.id }
            t.techniques.filterNot { it.feature in declared }.map { "${t.id} ${it.id}: ${it.feature}" }
        }
        assertEquals(listOf("l_bracket width: stock"), undeclared)
    }

    /** A project stores this hash and is refused if it differs, so projects made before L-bracket export must keep it. */
    @Test fun theBracketKeepsTheHashStoredProjectsPin() {
        assertEquals("27bcbf58e6264a2bebd2d032f7ed2a361056d10fedb191b58961285d976b2c8d", Templates.lBracket().hash)
    }
}
