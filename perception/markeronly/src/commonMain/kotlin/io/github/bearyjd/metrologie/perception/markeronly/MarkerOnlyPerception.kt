package io.github.bearyjd.metrologie.perception.markeronly

import io.github.bearyjd.metrologie.perception.Capabilities
import io.github.bearyjd.metrologie.perception.Capability
import io.github.bearyjd.metrologie.perception.CameraModel
import io.github.bearyjd.metrologie.perception.PerceptionConfig
import io.github.bearyjd.metrologie.perception.PerceptionLock
import io.github.bearyjd.metrologie.perception.PerceptionFrame
import io.github.bearyjd.metrologie.perception.PoseEstimate
import io.github.bearyjd.metrologie.perception.PoseSource
import io.github.bearyjd.metrologie.perception.Registration
import io.github.bearyjd.metrologie.perception.RegistrationState
import io.github.bearyjd.metrologie.perception.SpatialPerception
import io.github.bearyjd.metrologie.perception.StartResult
import io.github.bearyjd.metrologie.perception.TimeNs
import io.github.bearyjd.metrologie.perception.TrackingState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate

/**
 * One board sighting from a marker detector (board PnP). [boardFromCamera] is the object frame (board) seen from the
 * camera. This is the seam where the detector plugs in: the OpenCV ArUco/ChArUco or AprilTag detector named by
 * INSTRUMENT_TRACKING section 2 is NOT built in this slice (OpenCV packaging is unverified there, BACKLOG E8-4).
 */
public data class BoardObservation(
    val timestamp: TimeNs,
    val camera: CameraModel,
    val boardFromCamera: PoseEstimate,
    val markerCount: Int,
    val reprojectionRmsPx: Double?,
)

/** Thresholds are PLACEHOLDERS (HYPOTHESIS) until Exp 4 / E7-C measure registration; they carry no accuracy claim. */
public data class RegistrationPolicy(
    /** Fewer markers than this: ACQUIRING (no overlay placement). */
    val minMarkers: Int = 4,
    /** Reprojection RMS above this: ACQUIRING. */
    val maxResidualPx: Double = 1.5,
    /** No sighting for longer than this: REACQUIRE. A marker-only provider has no bridge, so it never reports BRIDGED. */
    val maxAgeMs: Long = 500,
)

/** Pure registration decision, shared by the provider and its tests. */
public object RegistrationLogic {
    public fun evaluate(last: BoardObservation?, nowNs: Long, policy: RegistrationPolicy = RegistrationPolicy()): Registration {
        if (last == null) return Registration.NONE
        val ageMs = ((nowNs - last.timestamp.ns) / 1_000_000L).coerceAtLeast(0)
        if (ageMs > policy.maxAgeMs) {
            return Registration(RegistrationState.REACQUIRE, PoseSource.MARKER_PNP, last.markerCount, last.reprojectionRmsPx, ageMs)
        }
        val good = last.markerCount >= policy.minMarkers && (last.reprojectionRmsPx?.let { it <= policy.maxResidualPx } ?: false)
        val state = if (good) RegistrationState.REGISTERED else RegistrationState.ACQUIRING
        return Registration(state, PoseSource.MARKER_PNP, last.markerCount, last.reprojectionRmsPx, ageMs)
    }
}

/**
 * ARCore-free provider: board PnP observations in, registration out. Reports METRIC_SCALE only while the board is
 * registered. With no observation source (the state of the app today) it stays UNREGISTERED forever, which is the
 * honest result: no overlay is placed on the camera image. The gyro bridge of BACKLOG E8-5 is FUTURE.
 */
public class MarkerOnlyPerception(
    private val policy: RegistrationPolicy = RegistrationPolicy(),
) : SpatialPerception {
    private val frameBus = MutableSharedFlow<PerceptionFrame>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val tracking = MutableStateFlow(TrackingState.STOPPED)
    private val reg = MutableStateFlow(Registration.NONE)
    private val lock = PerceptionLock()
    private var last: BoardObservation? = null // guarded by lock
    private var running = false // guarded by lock

    override val capabilities: Capabilities = Capabilities(setOf(Capability.MARKER_TRACKING, Capability.CAMERA_INTRINSICS), "marker-only", "0")
    override val frames: Flow<PerceptionFrame> get() = frameBus.conflate()
    override val trackingState: StateFlow<TrackingState> = tracking.asStateFlow()
    override val registration: StateFlow<Registration> = reg.asStateFlow()

    override suspend fun start(config: PerceptionConfig): StartResult {
        if (config.allowNetwork) return StartResult.Error("network features are not supported")
        lock.withLock { running = true; tracking.value = TrackingState.LOST }
        return StartResult.Ok
    }

    override suspend fun pause() { lock.withLock { running = false; tracking.value = TrackingState.STOPPED } }
    override suspend fun resume() { lock.withLock { running = true; tracking.value = TrackingState.LOST; last = null; reg.value = Registration.NONE } }
    override fun close() { lock.withLock { running = false; last = null; tracking.value = TrackingState.STOPPED; reg.value = Registration.NONE } }

    /** Called by a detector (any thread) with each board sighting. Ignored while not running. Serialised with [tick] and the lifecycle calls. */
    public fun onObservation(obs: BoardObservation) {
        lock.withLock {
            if (!running) return
            last = obs
            val r = RegistrationLogic.evaluate(obs, obs.timestamp.ns, policy)
            reg.value = r
            tracking.value = if (r.state == RegistrationState.REGISTERED) TrackingState.TRACKING else TrackingState.LIMITED
            frameBus.tryEmit(PerceptionFrame(obs.timestamp, tracking.value, obs.camera, obs.boardFromCamera.takeIf { r.canPlaceOverlay }))
        }
    }

    /** Called on a timer (any thread) with the sensor clock so a silent detector degrades the registration (REACQUIRE). */
    public fun tick(nowNs: Long) {
        lock.withLock {
            if (!running) return
            val l = last ?: return
            val r = RegistrationLogic.evaluate(l, nowNs, policy)
            reg.value = r
            if (r.state == RegistrationState.REACQUIRE) tracking.value = TrackingState.LOST
        }
    }
}
