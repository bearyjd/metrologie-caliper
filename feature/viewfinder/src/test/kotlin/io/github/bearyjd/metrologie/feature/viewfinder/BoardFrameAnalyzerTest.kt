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

    @Test fun framesAfterDeactivateAreNotCounted() {
        a.process(4, 4, { 1L }) { true }
        a.deactivate()
        a.process(4, 4, { 2L }) { true }
        assertEquals(listOf(1L), seen)
    }
}
