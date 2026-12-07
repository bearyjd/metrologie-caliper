package io.github.bearyjd.metrologie.session

import io.github.bearyjd.metrologie.core.model.FrameKind
import io.github.bearyjd.metrologie.core.model.RawFrame
import io.github.bearyjd.metrologie.core.model.RawFrameRef
import io.github.bearyjd.metrologie.drivers.api.ManualStampClock
import io.github.bearyjd.metrologie.project.ProjectStore
import io.github.bearyjd.metrologie.project.StoreConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

class SessionRecorderTest {
    private fun frame(clock: ManualStampClock, seq: Long, session: String = "s1") =
        RawFrame(null, session, seq, "ch", FrameKind.NOTIFY, "00", clock.now())

    private val fs = FakeFileSystem().also { it.createDirectories("/".toPath()) }

    private fun store(clock: ManualStampClock): ProjectStore =
        ProjectStore.create(fs, "/p".toPath(), "p-1", "t", StoreConfig(testTool, { clock.now() }))

    @Test
    fun dedupeStateStaysBoundedOverALongStreamAndKeepsTheGuarantees() = runTest {
        val clock = ManualStampClock()
        val s = store(clock)
        val rec = SessionRecorder("k", { s }, { clock.now() }, flushMs = 250, windowFrames = 100)
        val n = 5_000L
        for (seq in 1..n) {
            clock.advanceMs(10)
            rec.append(frame(clock, seq))
            if (seq % 7 == 0L) rec.append(frame(clock, seq))   // a duplicate emission must not be recorded twice
        }
        rec.flush()
        // recent frames are persisted; I-2 holds for them
        assertTrue(rec.ensurePersisted(listOf(RawFrameRef("s1", n), RawFrameRef("s1", n - 50))))
        // a frame older than the window fails closed, and a never-seen frame is not persisted
        assertFalse(rec.ensurePersisted(listOf(RawFrameRef("s1", 1))))
        assertFalse(rec.ensurePersisted(listOf(RawFrameRef("s1", n + 10))))
        // an old duplicate is not recorded again
        rec.append(frame(clock, 3))
        rec.flush()
        assertEquals(1, recordedCount("k", 3), "frame 3 appears once")
        assertTrue(rec.retainedSeqCount() <= 2 * 100 + 1, "dedupe state is bounded, was ${rec.retainedSeqCount()}")
    }

    @Test
    fun liveSessionSurvivesManyReconnectSessionsWithoutReacceptanceOrLostPersistedFlags() = runTest {
        val clock = ManualStampClock()
        val s = store(clock)
        val rec = SessionRecorder("k", { s }, { clock.now() }, flushMs = 250, maxSessions = 8)
        for (seq in 1L..5L) rec.append(frame(clock, seq, "early"))
        rec.flush()
        for (n in 1..20) {   // a reconnect storm: many other sessions open while "early" is still live
            clock.advanceMs(10)
            rec.append(frame(clock, 1, "s$n"))
            rec.flush()
        }
        rec.append(frame(clock, 3, "early"))   // replay of an already recorded frame
        rec.flush()
        assertEquals(1, recordedCount("k", 3), "frame 3 of the live session is recorded once")
        assertTrue(rec.ensurePersisted(listOf(RawFrameRef("early", 3), RawFrameRef("early", 5))))
    }

    @Test
    fun closedSessionsAreEvictedMemoryStaysBoundedAndReplaysAreRefused() = runTest {
        val clock = ManualStampClock()
        val s = store(clock)
        val rec = SessionRecorder("k", { s }, { clock.now() }, flushMs = 250, maxSessions = 8)
        for (n in 1..200) {
            clock.advanceMs(10)
            rec.append(frame(clock, 1, "s$n"))
            rec.flush()
            rec.closeSessions()
        }
        assertTrue(rec.retainedSeqCount() <= 8, "closed sessions are evicted, retained ${rec.retainedSeqCount()}")
        rec.append(frame(clock, 1, "s1"))   // replay of an evicted session is refused, not re-recorded
        rec.flush()
        assertEquals(200, recordedCount("k", 1), "each session's seq 1 once; the replay of s1 is not recorded again")
        assertFalse(rec.ensurePersisted(listOf(RawFrameRef("s1", 1))), "an evicted session fails closed")
    }

    /** Lines in the raw logs of [key] whose frame has sequence number [seq]. */
    private fun recordedCount(key: String, seq: Long): Int =
        fs.listRecursively("/p/raw/$key".toPath()).filter { it.name.endsWith(".jsonl") }
            .sumOf { f -> fs.read(f) { readUtf8() }.lines().count { "\"seq\":$seq," in it } }
}
