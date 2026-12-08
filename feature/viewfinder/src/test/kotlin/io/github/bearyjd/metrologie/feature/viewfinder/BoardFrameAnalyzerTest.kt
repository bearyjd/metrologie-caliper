package io.github.bearyjd.metrologie.feature.viewfinder

import io.github.bearyjd.metrologie.perception.fiducial.BoardDetector
import org.junit.Test
import kotlin.test.assertEquals

class BoardFrameAnalyzerTest {
    private val hooks = BoardDetectionHooks({}, {}, {})
    private val seen = mutableListOf<Long>()
    private val a = BoardFrameAnalyzer(BoardDetector(), hooks, onFrame = { seen += it })

    @Test fun successfulCopyCountsOnce() {
        a.process(4, 4, { 7L }) { true }
        assertEquals(listOf(7L), seen)
    }

    @Test fun failedCopyIsNotCounted() {
        a.process(4, 4, { 7L }) { false }
        assertEquals(emptyList(), seen)
    }

    @Test fun eachAnalyzerHasItsOwnStats() {
        val old = BoardFrameAnalyzer(BoardDetector(), hooks)
        val fresh = BoardFrameAnalyzer(BoardDetector(), hooks)
        old.process(4, 4, { 5L }) { true }
        assertEquals(1L, old.stats.frames)
        assertEquals(0L, fresh.stats.frames)
        // a late frame from the old analyzer must not look like a frame for the new one
        old.process(4, 4, { 9L }) { true }
        assertEquals(0L, fresh.stats.frames)
        assertEquals(0L, fresh.stats.lastNs)
        assertEquals(9L, old.stats.lastNs)
    }

    @Test fun failedAndInactiveFramesLeaveStatsAlone() {
        a.process(4, 4, { 3L }) { false }
        a.deactivate()
        a.process(4, 4, { 4L }) { true }
        assertEquals(0L, a.stats.frames)
        assertEquals(0L, a.stats.lastNs)
    }

    @Test fun framesAfterDeactivateAreNotCounted() {
        a.process(4, 4, { 1L }) { true }
        a.deactivate()
        a.process(4, 4, { 2L }) { true }
        assertEquals(listOf(1L), seen)
    }
}
