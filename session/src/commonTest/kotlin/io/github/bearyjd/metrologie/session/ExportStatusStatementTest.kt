package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.ModelStatus
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportStatusStatementTest {
    @Test fun underConstrainedIsNeverCalledDetermined() {
        for (placeholder in listOf(true, false)) {
            val s = ExportBridge.statusStatement(ModelStatus.UNDER_CONSTRAINED, placeholder)
            assertTrue("under-constrained" in s, s)
            assertFalse("determined, unverified" in s, s)
        }
    }

    @Test fun inconsistentIsNeverCalledDetermined() {
        val s = ExportBridge.statusStatement(ModelStatus.INCONSISTENT, true)
        assertTrue("inconsistent" in s && "PLACEHOLDERS" in s, s)
        assertFalse("determined, unverified" in s, s)
    }

    @Test fun determinedUnverifiedAndVerifiedKeepTheirWording() {
        assertTrue("determined, unverified" in ExportBridge.statusStatement(ModelStatus.DETERMINED_UNVERIFIED, false))
        assertTrue("PLACEHOLDERS" in ExportBridge.statusStatement(ModelStatus.DETERMINED_UNVERIFIED, true))
        assertTrue("VERIFIED" in ExportBridge.statusStatement(ModelStatus.VERIFIED, false))
        // ADR-0001: a placeholder uncertainty can never be presented as VERIFIED.
        assertFalse("Model status VERIFIED" in ExportBridge.statusStatement(ModelStatus.VERIFIED, true))
    }
}
