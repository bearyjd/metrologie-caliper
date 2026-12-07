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
) : ImageAnalysis.Analyzer {
    private var luma = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes[0]
            val w = image.width; val h = image.height
            if (luma.size != w * h) luma = ByteArray(w * h)
            LumaCopy.copy(plane.buffer, plane.rowStride, plane.pixelStride, w, h, luma)
        } catch (e: Exception) {
            image.close()
            return
        }
        val w = image.width; val h = image.height
        image.close() // release the camera buffer before the (slower) detection runs
        try {
            detector.observe(GrayImage(w, h, luma), TimeNs(SystemClock.elapsedRealtimeNanos()))?.let(hooks.onObservation)
        } catch (e: Exception) {
            // a detector failure must never take the camera down; the registration simply stays unregistered
        }
    }
}
