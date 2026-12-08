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

    @Test fun oneMsOverThresholdIsStalled() {
        val s = of(true, Registration.NONE, age = 3_001)
        assertEquals(DetectionStatusKind.STALLED, s.kind)
        assertEquals(3L, s.stalledSeconds)
    }

    @Test fun negativeAgeIsTreatedAsZero() {
        val s = of(true, reg(RegistrationState.REGISTERED, 4, 0.3), age = -5_000)
        assertEquals(DetectionStatusKind.RUNNING, s.kind)
        assertEquals(0L, s.stalledSeconds)
        assertEquals(RegistrationState.REGISTERED, s.state)
    }

    @Test fun hugeAgeIsStalledWithoutOverflow() {
        val s = of(true, Registration.NONE, age = Long.MAX_VALUE)
        assertEquals(DetectionStatusKind.STALLED, s.kind)
        assertEquals(Long.MAX_VALUE / 1000, s.stalledSeconds)
    }

    @Test fun negativeCountsAreClampedToZero() {
        val s = of(true, reg(RegistrationState.ACQUIRING, -3, 0.5), frames = -7)
        assertEquals(0, s.markerCount)
        assertEquals(0L, s.framesAnalysed)
    }

    @Test fun offWithLargeAgeIsOffNotStalled() {
        val s = of(false, reg(RegistrationState.REGISTERED, 4, 0.3), age = 999_999)
        assertEquals(DetectionStatusKind.OFF, s.kind)
        assertEquals(0L, s.stalledSeconds)
        assertEquals(RegistrationState.UNREGISTERED, s.state)
    }

    @Test fun nonRegisteredStatesPassThroughWhileRunning() {
        for (st in listOf(RegistrationState.BRIDGED, RegistrationState.REACQUIRE, RegistrationState.OBJECT_MOVED)) {
            val s = of(true, reg(st, 1, 0.9))
            assertEquals(DetectionStatusKind.RUNNING, s.kind)
            assertEquals(st, s.state)
        }
    }

    @Test fun staleStatesAreHiddenWhenStalled() {
        val s = of(true, reg(RegistrationState.BRIDGED, 3, 0.9), age = 10_000)
        assertEquals(RegistrationState.UNREGISTERED, s.state)
        assertEquals("?", s.residualText)
    }

    @Test fun exactlyAtThresholdIsNotStalled() {
        assertEquals(DetectionStatusKind.RUNNING, of(true, Registration.NONE, age = 3_000).kind)
    }
}
