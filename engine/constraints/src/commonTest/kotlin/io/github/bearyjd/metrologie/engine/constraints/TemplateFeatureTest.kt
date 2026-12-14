package io.github.bearyjd.metrologie.engine.constraints

import kotlin.test.Test
import kotlin.test.assertEquals

class TemplateFeatureTest {
    /** A reading is associated with its technique's feature; a project holds only the features the template declares. */
    @Test fun everyTechniqueNamesADeclaredFeature() {
        for (t in Templates.all()) {
            val declared = t.features.mapTo(HashSet()) { it.id }
            assertEquals(emptyList(), t.techniques.filterNot { it.feature in declared }.map { "${it.id}: ${it.feature}" }, t.id)
        }
    }
}
