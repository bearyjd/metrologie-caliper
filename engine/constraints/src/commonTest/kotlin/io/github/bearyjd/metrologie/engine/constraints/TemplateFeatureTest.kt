package io.github.bearyjd.metrologie.engine.constraints

import kotlin.test.Test
import kotlin.test.assertEquals

class TemplateFeatureTest {
    /**
     * A reading is associated with the feature its technique names. The one such feature no template lists is the L-bracket's
     * `stock`; the session writes its record with the first reading that names it.
     */
    @Test fun onlyTheBracketWidthNamesAFeatureItsTemplateDoesNotList() {
        val unlisted = Templates.all().flatMap { t ->
            val listed = t.features.mapTo(HashSet()) { it.id }
            t.techniques.filterNot { it.feature in listed }.map { "${t.id} ${it.id}: ${it.feature}" }
        }
        assertEquals(listOf("l_bracket width: stock"), unlisted)
    }

    /** A project stores this hash and does not open if it differs, so listing `stock` in the template is not an option. */
    @Test fun theBracketKeepsTheHashStoredProjectsPin() {
        assertEquals("27bcbf58e6264a2bebd2d032f7ed2a361056d10fedb191b58961285d976b2c8d", Templates.lBracket().hash)
    }
}
