package io.github.bearyjd.metrologie.perception

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * SpatialPerception contract (docs/ANDROID_XR.md section 8, reconciled with DATA_MODEL X-9 and ARCHITECTURE section 4.2).
 * Pure Kotlin, KMP discipline: no java.*, no android.*. Metres, right-handed. Nothing here is a measurement: poses
 * are registration inputs for overlays and never become a Measurement value (SPATIAL_ANNOTATIONS section 5).
 *
 * Deliberately left out of this first slice (FUTURE, tracked by BACKLOG E8-2/E8-10): CameraImage / DepthFrame
 * (they need byte buffers; the FrameSource that owns the camera arrives with :camera:camerax), anchors, hit tests,
 * worldEpoch (no world frame exists without ARCore).
 */

/** Monotonic sensor clock in nanoseconds (never wall time). */
public data class TimeNs(val ns: Long)

public data class Pose3(
    val tx: Double, val ty: Double, val tz: Double,
    val qx: Double, val qy: Double, val qz: Double, val qw: Double,
)

public enum class PoseSource { VIO, MARKER_PNP, FUSED, IMU_ONLY }

/** 1-sigma translation (m) and rotation (rad). */
public data class PoseSigma(val trans: Double, val rot: Double)

public data class PoseEstimate(val pose: Pose3, val source: PoseSource, val sigma: PoseSigma? = null)

public data class CameraModel(
    val width: Int, val height: Int,
    val fx: Double, val fy: Double, val cx: Double, val cy: Double,
    /** False = intrinsics reported by the provider, not calibrated (CALIBRATION.md). */
    val calibrated: Boolean,
    val cameraId: String,
)

public enum class TrackingState { TRACKING, LIMITED, LOST, STOPPED }

public data class PerceptionFrame(
    val timestamp: TimeNs,
    val tracking: TrackingState,
    val camera: CameraModel,
    /** Board (object frame) from camera, when a board is registered in this frame. */
    val objectFromCamera: PoseEstimate?,
)

/** Callers branch on capabilities, never on provider type. */
public enum class Capability { METRIC_SCALE, CAMERA_INTRINSICS, MARKER_TRACKING, GRAVITY_ALIGNED_WORLD, DEPTH_RAW, NETWORK_REQUIRED }

public data class Capabilities(val supported: Set<Capability>, val providerName: String, val providerVersion: String) {
    public fun has(c: Capability): Boolean = c in supported
}

/** DATA_MODEL RegistrationState. BRIDGED (carried by IMU/VIO) is never produced by a marker-only provider. */
public enum class RegistrationState { UNREGISTERED, ACQUIRING, REGISTERED, BRIDGED, REACQUIRE, OBJECT_MOVED }

/**
 * How well annotations drawn in the object frame sit on the image. A property of the overlay, never of a measurement.
 * [residualPx] is the marker reprojection RMS, null when unknown; [ageMs] is the time since the last marker sighting.
 */
public data class Registration(
    val state: RegistrationState,
    val source: PoseSource?,
    val markerCount: Int = 0,
    val residualPx: Double? = null,
    val ageMs: Long? = null,
) {
    /** True only when an overlay may be positioned in the image from this registration. */
    public val canPlaceOverlay: Boolean get() = state == RegistrationState.REGISTERED || state == RegistrationState.BRIDGED

    public companion object {
        public val NONE: Registration = Registration(RegistrationState.UNREGISTERED, null)
    }
}

public sealed interface StartResult {
    public data object Ok : StartResult
    public data object Unsupported : StartResult
    public data object PermissionDenied : StartResult
    public data class Error(val message: String) : StartResult
}

public data class PerceptionConfig(
    val targetFps: Int = 30,
    /** Providers must disable every network feature when false (offline-first). Default false. */
    val allowNetwork: Boolean = false,
)

/**
 * Threading contract: every member is safe to call from any thread, concurrently. Providers receive input (detector
 * callbacks, timers) on their own threads, so implementations must serialise mutable state themselves (see
 * [PerceptionLock]); the flows are safe to collect from any thread. [close] must win over late input: after it returns
 * no observation changes [registration] or [trackingState] until the provider is started again.
 */
public interface SpatialPerception {
    public val capabilities: Capabilities

    /** Hot, conflated, newest-wins. */
    public val frames: Flow<PerceptionFrame>
    public val trackingState: StateFlow<TrackingState>

    /** Object-frame registration; the viewfinder shows it and never infers a measurement from it. */
    public val registration: StateFlow<Registration>

    public suspend fun start(config: PerceptionConfig = PerceptionConfig()): StartResult
    public suspend fun pause()
    public suspend fun resume()
    public fun close()
}
