package io.github.bearyjd.metrologie.perception

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReplayPerceptionTest {
    private val cam = CameraModel(1920, 1080, 1500.0, 1500.0, 960.0, 540.0, calibrated = false, cameraId = "0")
    private val frame = PerceptionFrame(TimeNs(1), TrackingState.TRACKING, cam, null)

    @Test fun pushIsIgnoredBeforeStart() {
        val p = ReplayPerception()
        p.push(frame, Registration(RegistrationState.REGISTERED, PoseSource.MARKER_PNP))
        assertEquals(Registration.NONE, p.registration.value)
    }

    @Test fun registeredAfterStartThenClosedResets() = runTest {
        val p = ReplayPerception()
        assertEquals(StartResult.Ok, p.start())
        p.push(frame, Registration(RegistrationState.REGISTERED, PoseSource.MARKER_PNP, markerCount = 8))
        assertTrue(p.registration.value.canPlaceOverlay)
        p.close()
        assertEquals(Registration.NONE, p.registration.value)
        assertEquals(TrackingState.STOPPED, p.trackingState.value)
    }

    @Test fun onlyRegisteredAndBridgedMayPlaceOverlay() {
        RegistrationState.entries.forEach {
            assertEquals(it == RegistrationState.REGISTERED || it == RegistrationState.BRIDGED, Registration(it, null).canPlaceOverlay)
        }
        assertFalse(Registration.NONE.canPlaceOverlay)
    }
}
