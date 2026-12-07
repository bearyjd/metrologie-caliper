package io.github.bearyjd.metrologie.feature.viewfinder

import org.junit.Test
import kotlin.test.assertEquals

class CameraPermissionLogicTest {
    private fun d(hasCamera: Boolean = true, granted: Boolean = false, asked: Boolean = false, rationale: Boolean = false) =
        CameraPermissionLogic.decide(hasCamera, granted, asked, rationale)

    @Test fun noHardwareWinsOverEverything() {
        assertEquals(CameraAccess.NoCamera, d(hasCamera = false, granted = true))
        assertEquals(CameraAccess.NoCamera, d(hasCamera = false))
    }

    @Test fun grantedIsGranted() = assertEquals(CameraAccess.Granted, d(granted = true, asked = true))

    @Test fun neverAskedRequestsWithoutRationale() = assertEquals(CameraAccess.NeedsRequest(false), d())

    @Test fun deniedOnceShowsRationale() = assertEquals(CameraAccess.NeedsRequest(true), d(asked = true, rationale = true))

    @Test fun askedAndNoRationaleMeansPermanentlyDenied() = assertEquals(CameraAccess.PermanentlyDenied, d(asked = true, rationale = false))

    @Test fun grantedViaSettingsAfterPermanentDenialIsGranted() = assertEquals(CameraAccess.Granted, d(granted = true, asked = true, rationale = false))
}
