package io.github.bearyjd.metrologie.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public data class Vec3(val x: Double, val y: Double, val z: Double)

/** Unit quaternion. */
@Serializable
public data class Quat(val x: Double, val y: Double, val z: Double, val w: Double)

/** T_parent_child. Translation in millimetres; perception adapters convert from metres (X-2). */
@Serializable
public data class RigidTransform(val tMm: Vec3, val q: Quat)

@Serializable
public enum class PoseSource { VIO, MARKER_PNP, FUSED, IMU_ONLY, USER_MANUAL }

/** Scalar pose uncertainty summary. */
@Serializable
public data class PoseSigma(val transMm: Double, val rotDeg: Double)

/**
 * Object-frame pose with uncertainty (X-5). Either [covariance] or [sigmaSummary] must be present unless the
 * source is [PoseSource.USER_MANUAL] (I-12).
 */
@Serializable
public data class PoseEstimate(
    val transform: RigidTransform,
    val source: PoseSource,
    /** 6x6 covariance, upper triangle row-major (21 values), order [tx ty tz rx ry rz]; mm and radians. */
    val covariance: List<Double>? = null,
    val sigmaSummary: PoseSigma? = null,
    /** Tag PnP ambiguity: second-best / best reprojection error. */
    val ambiguityRatio: Double? = null,
    /** Exposure timestamp of the frame, not publish time. */
    val stamp: ClockStamp,
    val intrinsicsRef: CalibrationId? = null,
    val tagIds: List<Int> = emptyList(),
) {
    public companion object { public const val COVARIANCE_UPPER_TRIANGLE_SIZE: Int = 21 }
}

/**
 * Coordinate frame reference. Persisted geometry lives only in [Board] or [Part]; [World] and [Camera] appear only
 * inside per-capture pose records (I-11). JSON discriminator is `type`.
 */
@Serializable
public sealed interface FrameRef {
    /** The object frame O; stored annotations and features live here. */
    @Serializable @SerialName("Board") public data class Board(val boardId: String) : FrameRef
    /** A datum frame defined from a board by a [PartFrame]. */
    @Serializable @SerialName("Part") public data class Part(val partId: String) : FrameRef
    /** Runtime only; valid for one world epoch. */
    @Serializable @SerialName("World") public data class World(val epoch: Long) : FrameRef
    /** Per capture. */
    @Serializable @SerialName("Camera") public data class Camera(val cameraId: String) : FrameRef
    /** Instrument tracking, levels 4-6. */
    @Serializable @SerialName("Caliper") public data class Caliper(val mountId: String) : FrameRef
    @Serializable @SerialName("Tag") public data class Tag(val tagId: Int) : FrameRef
}

/** True for frames that may hold persisted geometry (I-11). */
public val FrameRef.isPersistable: Boolean get() = this is FrameRef.Board || this is FrameRef.Part

@Serializable
public data class DatumDef(val label: String, val rule: String, val featureId: FeatureId? = null, val confirmed: Confirmation)

/** A datum frame defined relative to a board, re-established by the user after turning the part. */
@Serializable
public data class PartFrame(
    val partId: String,
    val parent: FrameRef.Board,
    val partFromBoard: RigidTransform,
    val establishedBy: ActorInfo,
    val datums: List<DatumDef>,
    val revision: Int,
    val supersedes: String? = null,
)

@Serializable
public enum class BoardKind { CHARUCO }

/** Caliper-verified board scale k = measured / nominal with uncertainty. */
@Serializable
public data class BoardScale(
    val factor: Double,
    val standard: Double,
    val verifiedByMeasurements: List<MeasurementId>,
    @Serializable(with = InstantSerializer::class) val verifiedAt: kotlin.time.Instant,
)

/** SPECULATIVE: locating-jig description (OBJECT_TRACKING section 5); free text until that design settles. */
@Serializable
public data class JigSpec(val description: String)

@Serializable
public data class BoardSpec(
    val boardId: String,
    val kind: BoardKind,
    val squaresX: Int,
    val squaresY: Int,
    val squareMmNominal: Decimal,
    val markerMmNominal: Decimal,
    val dictionary: String,
    /** Null until caliper-verified. */
    val scale: BoardScale? = null,
    val flatnessMmClaimed: Double? = null,
    val backing: String? = null,
    val jig: JigSpec? = null,
)

@Serializable
public enum class RegistrationState { UNREGISTERED, ACQUIRING, REGISTERED, BRIDGED, REACQUIRE, OBJECT_MOVED }

/** Registration quality, stored per association and per spatial context. */
@Serializable
public data class RegistrationQuality(
    val state: RegistrationState,
    val source: PoseSource,
    val residualPx: Double? = null,
    val boardPoseSigma: PoseSigma? = null,
    val boardId: String,
    val ageMs: Long? = null,
    val intrinsicsRef: CalibrationId? = null,
)

@Serializable
public data class IntSize(val width: Int, val height: Int)

@Serializable
public data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

@Serializable
public data class PlaneDef(val pointMm: Vec3, val normal: Vec3)
