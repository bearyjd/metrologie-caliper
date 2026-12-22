package io.github.bearyjd.metrologie.core.model

import kotlin.time.Instant
import kotlinx.serialization.Serializable

@Serializable
public enum class MeasuredQuantity { LENGTH, ANGLE }

@Serializable
public enum class InstrumentMode { NORMAL, MIN, MAX, DELTA, HOLD, UNKNOWN }

/** True for modes that are excluded from estimation unless declared (I-17). */
public val InstrumentMode.isExtremumOrHold: Boolean
    get() = this == InstrumentMode.MIN || this == InstrumentMode.MAX || this == InstrumentMode.DELTA || this == InstrumentMode.HOLD

@Serializable
public enum class CaptureMethod {
    BUTTON_ON_INSTRUMENT, APP_TRIGGER, STREAM_STABLE_AUTO, STREAM_USER_TAP, HID_WEDGE, LASER_TRIGGER,
    MANUAL_ENTRY, IMPORTED, SIMULATED,
}

@Serializable
public enum class ModeDeclaredBy { USER, PLAN, DRIVER_PROFILE }

@Serializable
public enum class TimingQuality { FINE, COARSE, UNKNOWN }

@Serializable
public enum class AlignmentMethod { STATIC_WINDOW, INTERPOLATED, NONE }

/** Reference to a raw frame by (session, seq), not by storage row id (I-13). */
@Serializable
public data class RawFrameRef(val session: String, val seq: Long)

/**
 * Raw protocol data behind a reading. [frameRefs] point into `raw/` logs. [rawText] holds the assembled HID
 * characters or the typed text of a manual entry.
 */
@Serializable
public data class RawRef(
    val frameRefs: List<RawFrameRef>,
    val decoderId: String,
    val decoderVersion: String,
    val rawText: String? = null,
)

@Serializable
public data class Timing(
    /** Taken as the first line of the transport callback. */
    val received: ClockStamp,
    @Serializable(with = InstantSerializer::class) val instrumentTimestamp: Instant? = null,
    val quality: TimingQuality,
    val latencyUsedMs: Double? = null,
    val alignment: AlignmentMethod,
)

@Serializable
public data class PoseWindowStats(val windowMs: Int, val maxTranslationMm: Double, val maxRotationDeg: Double, val samples: Int)

@Serializable
public data class JawContact(val surface: String, val pointMm: Vec3, val covariance: List<Double>? = null)

/** Where the measurement happened, expressed in the board or part frame (I-11). */
@Serializable
public data class SpatialContext(
    val objectFrame: FrameRef,
    val registration: RegistrationQuality? = null,
    val cameraFromObject: PoseEstimate? = null,
    val window: PoseWindowStats? = null,
    val tagPose: PoseEstimate? = null,
    val jawContactsMm: List<JawContact>? = null,
    val worldEpoch: Long? = null,
)

@Serializable
public data class MeasurementConditions(
    val temperatureC: Double? = null,
    val material: String? = null,
    val softPart: Boolean? = null,
    val note: String? = null,
)

/**
 * An immutable reading (brief section 6). Carries no feature or constraint link: those live in the
 * [Association] ledger (X-6). A correction is a new revision with [supersedes]. Values are canonical mm / deg.
 *
 * Deviation from the DATA_MODEL sketch: for `MANUAL_ENTRY` [raw] is also non-null (empty `frameRefs`, `rawText` =
 * typed text), because DATA_MODEL sections 6.2 and I-2 disagree about where typed text lives.
 */
@Serializable
public data class Measurement(
    val id: MeasurementId,
    val revision: Int,
    val supersedes: MeasurementId? = null,
    val projectId: String,
    val sequence: Long,
    /** INSTRUMENT, MANUAL_ENTRY, IMPORTED or SIMULATED. */
    val source: ValueSource,
    val instrument: InstrumentRef? = null,
    val quantity: MeasuredQuantity,
    val contactMode: ContactMode,
    val modeDeclaredBy: ModeDeclaredBy? = null,
    val instrumentMode: InstrumentMode,
    val value: Quantity,
    val display: DisplayFormat? = null,
    val resolution: Quantity? = null,
    val uncertainty: Uncertainty,
    val calibrationRefs: List<CalibrationRef> = emptyList(),
    val selfReport: InstrumentSelfReport? = null,
    val timing: Timing,
    val captureMethod: CaptureMethod,
    val confirmation: Confirmation,
    val confirmedAt: ClockStamp? = null,
    val confirmedBy: ActorInfo? = null,
    val raw: RawRef? = null,
    val spatial: SpatialContext? = null,
    val conditions: MeasurementConditions? = null,
    val notes: String? = null,
    /**
     * What was taken for granted to turn the raw evidence into [value], in the decoder's words ("unit assumed mm (not stated)"), in
     * the order it was stated. Empty means nothing was recorded: the decoder stated nothing, or the reading was stored before this
     * field existed (readings written until 2026-12-22 have none).
     */
    val assumptions: List<String> = emptyList(),
)

/**
 * True when any part of the reading says it came from a simulator and not from an instrument (the markers of I-14, plus the
 * simulator's driver id). [Measurement.source] alone does not tell: the session stores INSTRUMENT for the simulated caliper too.
 */
public val Measurement.isSimulated: Boolean
    get() = source == ValueSource.SIMULATED || captureMethod == CaptureMethod.SIMULATED || confirmedBy?.kind == Actor.SIMULATOR ||
        instrument?.let { it.transport == TransportKind.SIMULATED || it.driver.driverId == SIMULATOR_DRIVER_ID } == true

/** Driver id of the simulated instruments. */
public const val SIMULATOR_DRIVER_ID: String = "sim"
