package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState
import org.junit.Test
import kotlin.test.assertEquals

class DetectionStatusTest {
    private fun reg(s: RegistrationState, n: Int, r: Double?) = Registration(s, PoseSource.MARKER_PNP, n, r)
    private fun of(detecting: Boolean, r: Registration, frames: Long = 10, age: Long = 100) =
        DetectionStatusLogic.of(detecting, r, frames, age, 1.5)

    @Test fun offShowsNothingAnalysed() {
        val s = of(false, reg(RegistrationState.REGISTERED, 4, 0.3), frames = 99)
        assertEquals(DetectionStatusKind.OFF, s.kind)
        assertEquals(0L, s.framesAnalysed)
        assertEquals(0, s.markerCount)
    }

    @Test fun onWithNoMarkers() {
        val s = of(true, Registration.NONE)
        assertEquals(DetectionStatusKind.RUNNING, s.kind)
        assertEquals(RegistrationState.UNREGISTERED, s.state)
        assertEquals(0, s.markerCount)
        assertEquals("?", s.residualText)
        assertEquals(10L, s.framesAnalysed)
    }

    @Test fun twoMarkersAcquiring() {
        val s = of(true, reg(RegistrationState.ACQUIRING, 2, 0.8))
        assertEquals(RegistrationState.ACQUIRING, s.state)
        assertEquals(2, s.markerCount)
        assertEquals("0.8 px", s.residualText)
    }

    @Test fun fourMarkersRegistered() {
        val s = of(true, reg(RegistrationState.REGISTERED, 5, 0.4))
        assertEquals(RegistrationState.REGISTERED, s.state)
        assertEquals(5, s.markerCount)
        assertEquals("0.4 px", s.residualText)
    }

    @Test fun residualOverGateIsNotShownAsPassing() {
        assertEquals(">1.5 px", of(true, reg(RegistrationState.ACQUIRING, 4, 2.7)).residualText)
    }

    @Test fun nanResidualIsUnknown() {
        assertEquals("?", of(true, reg(RegistrationState.ACQUIRING, 4, Double.NaN)).residualText)
    }

    @Test fun stalledAnalyserIsVisibleAndHidesStaleRegistration() {
        val s = of(true, reg(RegistrationState.REGISTERED, 4, 0.3), frames = 0, age = 3_400)
        assertEquals(DetectionStatusKind.STALLED, s.kind)
        assertEquals(3L, s.stalledSeconds)
        assertEquals(0, s.markerCount)
        assertEquals(RegistrationState.UNREGISTERED, s.state)
    }

    @Test fun exactlyAtThresholdIsNotStalled() {
        assertEquals(DetectionStatusKind.RUNNING, of(true, Registration.NONE, age = 3_000).kind)
    }
}
