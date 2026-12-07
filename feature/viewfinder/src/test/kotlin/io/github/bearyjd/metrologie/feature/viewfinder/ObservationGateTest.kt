package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.perception.CameraModel
import io.github.bearyjd.metrologie.perception.Pose3
import io.github.bearyjd.metrologie.perception.PoseEstimate
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.markeronly.BoardObservation
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ObservationGateTest {
    private fun obs() = BoardObservation(
        TimeNs(1), CameraModel(640, 480, 512.0, 512.0, 320.0, 240.0, calibrated = false, cameraId = "t"),
        PoseEstimate(Pose3(0.0, 0.0, 0.3, 0.0, 0.0, 0.0, 1.0), PoseSource.MARKER_PNP), 12, 0.3,
    )

    @Test fun deliversWhileActive() {
        var n = 0
        ObservationGate { n++ }.deliver(obs())
        assertEquals(1, n)
    }

    @Test fun lateFrameAfterDeactivateNeverReachesTheHost() {
        var n = 0
        val gate = ObservationGate { n++ }
        gate.deactivate() // toggle off / camera lost, then onStopped resets perception
        gate.deliver(obs()) // a frame that was already inside detect()
        assertEquals(0, n)
        assertFalse(gate.isActive)
    }
}
