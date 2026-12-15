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
    /** What the decoder had to assume because the instrument did not say it (for example the unit). Empty on rows stored before this field. */
    val assumptions: List<String> = emptyList(),
)

/**
 * True for invented readings (I-14). Any one marker is enough: the source, or, on rows stored before the simulator
 * recorded SIMULATED as the source, the capture method, the transport or the confirming actor.
 */
public val Measurement.isSimulated: Boolean
    get() = source == ValueSource.SIMULATED || captureMethod == CaptureMethod.SIMULATED ||
        instrument?.transport == TransportKind.SIMULATED || confirmedBy?.kind == Actor.SIMULATOR
