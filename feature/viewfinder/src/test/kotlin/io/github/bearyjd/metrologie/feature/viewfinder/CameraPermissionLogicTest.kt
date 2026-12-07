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

    @Test fun sequenceAskDenyAskAgainWhereSystemSkipsTheDialogIsPermanentlyDenied() {
        // 1. never asked
        assertEquals(CameraAccess.NeedsRequest(false), d())
        // 2. user denied once: the system now reports a rationale is due
        assertEquals(CameraAccess.NeedsRequest(true), d(asked = true, rationale = true))
        // 3. asked again; the system skips the dialog (second denial / don't ask again): callback denied, no rationale
        assertEquals(CameraAccess.PermanentlyDenied, d(granted = false, asked = true, rationale = false))
    }

    @Test fun permanentDenialStaysPermanentAcrossRecompositionsUntilGranted() {
        repeat(3) { assertEquals(CameraAccess.PermanentlyDenied, d(asked = true, rationale = false)) }
        assertEquals(CameraAccess.Granted, d(granted = true, asked = true))
    }

    @Test fun rationaleBeforeFirstAskIsStillAFirstAsk() = assertEquals(CameraAccess.NeedsRequest(false), d(asked = false, rationale = true))
}
