package io.github.bearyjd.metrologie.perception.markeronly

import io.github.bearyjd.metrologie.perception.CameraModel
import io.github.bearyjd.metrologie.perception.PerceptionConfig
import io.github.bearyjd.metrologie.perception.Pose3
import io.github.bearyjd.metrologie.perception.PoseEstimate
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState
import io.github.bearyjd.metrologie.perception.StartResult
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.TrackingState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkerOnlyPerceptionTest {
    private val cam = CameraModel(1920, 1080, 1500.0, 1500.0, 960.0, 540.0, calibrated = false, cameraId = "0")
    private val pose = PoseEstimate(Pose3(0.0, 0.0, 0.4, 0.0, 0.0, 0.0, 1.0), PoseSource.MARKER_PNP)
    private fun obs(tMs: Long, markers: Int = 12, rms: Double? = 0.4) = BoardObservation(TimeNs(tMs * 1_000_000), cam, pose, markers, rms)

    @Test fun noDetectorMeansUnregistered() = runTest {
        val p = MarkerOnlyPerception()
        assertEquals(Registration.NONE, p.registration.value)
        assertEquals(StartResult.Ok, p.start(PerceptionConfig()))
        assertEquals(RegistrationState.UNREGISTERED, p.registration.value.state)
        assertFalse(p.registration.value.canPlaceOverlay)
    }

    @Test fun networkIsRefused() = runTest {
        assertTrue(MarkerOnlyPerception().start(PerceptionConfig(allowNetwork = true)) is StartResult.Error)
    }

    @Test fun enoughMarkersAndLowResidualRegisters() = runTest {
        val p = MarkerOnlyPerception(); p.start()
        p.onObservation(obs(0))
        assertEquals(RegistrationState.REGISTERED, p.registration.value.state)
        assertTrue(p.registration.value.canPlaceOverlay)
        assertEquals(TrackingState.TRACKING, p.trackingState.value)
    }

    @Test fun fewMarkersOrHighResidualOnlyAcquires() {
        assertEquals(RegistrationState.ACQUIRING, RegistrationLogic.evaluate(obs(0, markers = 2), 0).state)
        assertEquals(RegistrationState.ACQUIRING, RegistrationLogic.evaluate(obs(0, rms = 3.0), 0).state)
        assertEquals(RegistrationState.ACQUIRING, RegistrationLogic.evaluate(obs(0, rms = null), 0).state)
    }

    @Test fun silenceDegradesToReacquireAndNeverBridges() = runTest {
        val p = MarkerOnlyPerception(); p.start()
        p.onObservation(obs(0))
        p.tick(400L * 1_000_000)
        assertEquals(RegistrationState.REGISTERED, p.registration.value.state)
        p.tick(900L * 1_000_000)
        assertEquals(RegistrationState.REACQUIRE, p.registration.value.state)
        assertFalse(p.registration.value.canPlaceOverlay)
        assertEquals(TrackingState.LOST, p.trackingState.value)
    }

    @Test fun observationsAreIgnoredWhenNotRunning() = runTest {
        val p = MarkerOnlyPerception()
        p.onObservation(obs(0))
        assertEquals(Registration.NONE, p.registration.value)
        p.start(); p.pause(); p.onObservation(obs(1))
        assertEquals(Registration.NONE, p.registration.value)
    }

    @Test fun resumeDropsStaleRegistration() = runTest {
        val p = MarkerOnlyPerception(); p.start()
        p.onObservation(obs(0)); p.pause(); p.resume()
        assertEquals(RegistrationState.UNREGISTERED, p.registration.value.state)
    }

    @Test fun capabilitiesDoNotClaimMetricScaleOrNetwork() {
        val c = MarkerOnlyPerception().capabilities
        assertFalse(c.has(io.github.bearyjd.metrologie.perception.Capability.NETWORK_REQUIRED))
        assertFalse(c.has(io.github.bearyjd.metrologie.perception.Capability.METRIC_SCALE))
    }
}

class MarkerOnlyPerceptionConcurrencyTest {
    private val cam = CameraModel(1920, 1080, 1500.0, 1500.0, 960.0, 540.0, calibrated = false, cameraId = "0")
    private val pose = PoseEstimate(Pose3(0.0, 0.0, 0.4, 0.0, 0.0, 0.0, 1.0), PoseSource.MARKER_PNP)
    private fun obs(tMs: Long) = BoardObservation(TimeNs(tMs * 1_000_000), cam, pose, 12, 0.4)

    @Test fun observationsTicksAndLifecycleFromManyThreadsLeaveAConsistentClosedState() = runTest {
        val p = MarkerOnlyPerception()
        p.start()
        withContext(Dispatchers.Default) {
            val jobs = (0 until 4).map { w ->
                launch {
                    repeat(2_000) { i ->
                        p.onObservation(obs((w * 10_000 + i).toLong()))
                        p.tick(i * 1_000_000_000L)
                        if (i % 500 == 0) { p.pause(); p.resume() }
                    }
                }
            }
            jobs.joinAll()
        }
        p.close()
        p.onObservation(obs(1)) // a late detector callback after close is ignored
        p.tick(1_000_000_000_000L)
        assertEquals(Registration.NONE, p.registration.value)
        assertEquals(TrackingState.STOPPED, p.trackingState.value)
    }
}
