package io.github.bearyjd.metrologie.feature.viewfinder

import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.fiducial.BoardDetector
import io.github.bearyjd.metrologie.perception.fiducial.GrayImage
import io.github.bearyjd.metrologie.perception.markeronly.BoardObservation
import java.nio.ByteBuffer

/** What the host wires to its perception provider; the viewfinder never sees the provider type. */
class BoardDetectionHooks(
    val onObservation: (BoardObservation) -> Unit,
    val onTick: (nowNs: Long) -> Unit,
    /** Detection was switched off or the camera went away: drop any stale registration. */
    val onStopped: () -> Unit,
)

/**
 * Delivers observations to the host only while active. [deactivate] and delivery share one lock, so once [deactivate]
 * has returned no observation (including one from a frame already inside the detector) can reach the host again. The
 * host's `onStopped` must run after [deactivate]; otherwise a late frame could re-register with no ticker to degrade it.
 */
internal class ObservationGate(private val sink: (BoardObservation) -> Unit) {
    private val lock = Any()
    private var active = true
    fun deliver(o: BoardObservation) { synchronized(lock) { if (active) sink(o) } }
    fun deactivate() { synchronized(lock) { active = false } }
    val isActive: Boolean get() = synchronized(lock) { active }
}

/** Frame count and newest-frame time of ONE analyzer; written on the analysis thread, read by the UI poll. */
internal class FrameStats {
    private val count = java.util.concurrent.atomic.AtomicLong(0)
    private val last = java.util.concurrent.atomic.AtomicLong(0)
    fun record(nowNs: Long) { count.incrementAndGet(); last.set(nowNs) }
    val frames: Long get() = count.get()

    private val detectNs = java.util.concurrent.atomic.AtomicLong(0)
    private val detectCount = java.util.concurrent.atomic.AtomicLong(0)
    /** Wall time spent inside the detector for one frame (excludes the luma copy). */
    fun recordDetect(durationNs: Long) { detectNs.addAndGet(durationNs.coerceAtLeast(0)); detectCount.incrementAndGet() }

    /** Mean detector time per frame in ms, or null before the first measured frame. Measured on this device, this build. */
    val meanDetectMs: Double? get() { val n = detectCount.get(); return if (n == 0L) null else detectNs.get().toDouble() / n / 1e6 }

    /** Processing-time ns of the newest frame, 0 when none yet. */
    val lastNs: Long get() = last.get()
}

internal object LumaCopy {
    /** Copies the luma plane (row stride and pixel stride aware) into [out] (width*height, no padding). */
    fun copy(plane: ByteBuffer, rowStride: Int, pixelStride: Int, width: Int, height: Int, out: ByteArray) {
        val buf = plane.duplicate()
        if (pixelStride == 1 && rowStride == width) {
            buf.position(0); buf.get(out, 0, width * height); return
        }
        val row = ByteArray(rowStride)
        for (y in 0 until height) {
            buf.position(y * rowStride)
            val n = minOf(rowStride, buf.remaining())
            buf.get(row, 0, n)
            for (x in 0 until width) out[y * width + x] = row[x * pixelStride]
        }
    }
}

/**
 * CameraX analysis use case body. Runs on the analysis executor (never the main thread). Frames are read once into a
 * reused luma buffer and the [ImageProxy] is closed in `finally` immediately; nothing is stored, logged or sent.
 * Observations are stamped with the processing-time clock ([SystemClock.elapsedRealtimeNanos]) so they share a clock with
 * the registration ticker; the camera sensor timestamp is not used (its clock source is not guaranteed).
 * The pose is in the analysis image's own orientation (rotation not applied). UNVERIFIED on device.
 */
internal class BoardFrameAnalyzer(
    private val detector: BoardDetector,
    private val hooks: BoardDetectionHooks,
    /** Extra per-frame hook (tests); [stats] is always updated. */
    private val onFrame: (nowNs: Long) -> Unit = {},
) : ImageAnalysis.Analyzer {
    /** This analyzer's own counters: a late frame from a replaced analyzer can never touch a newer one's. */
    val stats = FrameStats()
    private var luma = ByteArray(0)
    private val gate = ObservationGate(hooks.onObservation)

    /** Stop delivering observations for good (call before resetting perception; a new analyzer is created to resume). */
    fun deactivate() = gate.deactivate()

    override fun analyze(image: ImageProxy) {
        val w = image.width; val h = image.height
        process(w, h, { SystemClock.elapsedRealtimeNanos() }) { out ->
            try {
                val plane = image.planes[0]
                LumaCopy.copy(plane.buffer, plane.rowStride, plane.pixelStride, w, h, out)
                true
            } catch (e: Exception) {
                false
            } finally {
                // Always release the camera buffer (also on an Error such as OOM) before the slower detection runs.
                image.close()
            }
        }
    }

    /**
     * One frame: [copyLuma] fills the buffer and returns whether it succeeded (it must also release the camera buffer).
     * [onFrame] fires only for frames whose copy succeeded and that arrive while the analyzer is still active, so the
     * "frames analysed" count never includes failed copies or frames after [deactivate].
     */
    internal fun process(w: Int, h: Int, clockNs: () -> Long, copyLuma: (ByteArray) -> Boolean) {
        if (luma.size != w * h) luma = ByteArray(w * h)
        if (!copyLuma(luma)) return
        if (!gate.isActive) return
        val now = clockNs()
        stats.record(now)
        onFrame(now)
        val t0 = clockNs()
        try {
            detector.observe(GrayImage(w, h, luma), TimeNs(t0))?.let(gate::deliver)
        } catch (e: Exception) {
            // a detector failure must never take the camera down; the registration simply stays unregistered
        } finally {
            stats.recordDetect(clockNs() - t0)
        }
    }
}
