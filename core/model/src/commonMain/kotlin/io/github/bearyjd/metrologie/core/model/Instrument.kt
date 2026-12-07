package io.github.bearyjd.metrologie.core.model

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public enum class InstrumentType { CALIPER, MICROMETER, DEPTH_GAUGE, DIAL_INDICATOR, LASER_DISTANCE, ANGLE_GAUGE, SCALE, OTHER }

@Serializable
public enum class TransportKind { BLE_GATT, BLE_HID_KEYS, BT_CLASSIC_RFCOMM, USB_SERIAL, REPLAY, SIMULATED }

/** Which decoder produced a reading: driver, protocol id (e.g. `sylvac.sds-sms/1`) and decoder version. */
@Serializable
public data class DriverRef(val driverId: String, val protocolId: String, val decoderVersion: String)

/** Instrument identity as stored with a measurement. */
@Serializable
public data class InstrumentRef(
    val id: InstrumentId,
    val type: InstrumentType,
    val make: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val firmware: String? = null,
    val driver: DriverRef,
    val transport: TransportKind,
    val profileId: String? = null,
)

/**
 * What the measuring workflow can ask of an instrument (renamed from the instrument-side `Capability`, X-4; the
 * perception side will own `PerceptionCapability`).
 */
@Serializable
public enum class InstrumentCapability {
    LENGTH_SOURCE, ANGLE_SOURCE, LIVE_STREAM, BUTTON_CAPTURE, REMOTE_TRIGGER, ZEROABLE, UNIT_CONTROL,
    BATTERY_REPORTING, CALIBRATION_INFO,
}

/** Advert-level match rule of a declarative profile. */
@Serializable
public data class ProfileMatch(val namePrefix: String? = null, val serviceUuids: List<String> = emptyList())

/** One decoded channel of a declarative profile, e.g. `char=00005020-..., decode=int32le, scale="1e-9 m"`. */
@Serializable
public data class ProfileChannel(val char: String, val decode: String, val scale: String, val capability: InstrumentCapability? = null)

/**
 * Declarative profile for simple devices (BLUETOOTH_PROTOCOLS section 7). [specMaxError] is the manufacturer
 * claim only; it feeds an uncertainty with basis `DATASHEET_MPE` at best, never a verified accuracy.
 */
@Serializable
public data class InstrumentProfile(
    val id: String,
    val schemaVersion: Int,
    val match: ProfileMatch,
    val channels: List<ProfileChannel>,
    val capabilities: Set<InstrumentCapability> = emptySet(),
    val specMaxError: Quantity? = null,
)

/** What the instrument itself reported (Sylvac LCAL?/NCAL?). Advisory; not our calibration. */
@Serializable
public data class InstrumentSelfReport(
    val lastCalibrated: LocalDate? = null,
    val nextDue: LocalDate? = null,
    val zeroOffsetMm: Decimal? = null,
    val batteryPercent: Int? = null,
)

@Serializable
public enum class FrameKind { NOTIFY, INDICATE, READ_RESPONSE, DESCRIPTOR_READ, KEY_DOWN, KEY_UP, WRITE_ECHO }

/** One raw instrument frame, appended before decoding and never edited (I-1, I-2). One JSONL line in `raw/`. */
@Serializable
public data class RawFrame(
    val deviceId: InstrumentId? = null,
    val session: String,
    val seq: Long,
    val channel: String,
    val kind: FrameKind,
    val bytesHex: String,
    val stamp: ClockStamp,
    val meta: Map<String, String> = emptyMap(),
) {
    /** Reference form used by measurements (I-13). */
    public val ref: RawFrameRef get() = RawFrameRef(session, seq)
}

// ---- calibration records (DATA_MODEL section 5)

@Serializable
public data class ResidualStats(val metric: String, val value: Double, val n: Int, val maxValue: Double? = null)

/** Reference by id and version; a measurement refers to calibration records, it never embeds a snapshot (X-10). */
@Serializable
public data class CalibrationRef(val id: CalibrationId, val version: Int)

@Serializable
public data class ReferenceArtefact(val kind: String, val nominalMm: Decimal, val uncertaintyMm: Double? = null, val certificateRef: String? = null)

@Serializable
public enum class ContactMode { OUTSIDE, INSIDE, DEPTH, STEP, NOT_APPLICABLE, UNSPECIFIED }

/**
 * Versioned, immutable calibration record family. JSON discriminator is `type`. A new version supersedes an older
 * one; nothing is edited in place.
 */
@Serializable
public sealed interface CalibrationRecord {
    public val id: CalibrationId
    public val version: Int
    public val supersedes: CalibrationId?
    public val createdAt: ClockStamp
    public val conditions: Map<String, String>
    public val residual: ResidualStats
    public val rawObservations: BlobRef?

    /** L0: caliper against reference artefacts. Replaces PLACEHOLDER uncertainty when present (ADR-0001). */
    @Serializable @SerialName("InstrumentCheck")
    public data class InstrumentCheck(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val instrument: InstrumentId, val references: List<ReferenceArtefact>, val readings: List<MeasurementId>,
        val zeroOffsetMm: Double? = null, val scaleErrorPpm: Double? = null, val repeatabilityStdMm: Double? = null,
        val insideJawOffsetMm: Double? = null, val derivedUncertainty: Uncertainty,
    ) : CalibrationRecord

    /** L1: camera intrinsics for one exact stream configuration. */
    @Serializable @SerialName("CameraCalibration")
    public data class CameraCalibration(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val cameraId: String, val physicalCameraId: String? = null, val outputSize: IntSize, val crop: IntRect? = null,
        val focusDiopters: Double, val oisMode: String, val eisMode: String, val distortionCorrection: String,
        /** fx fy cx cy s */ val k: List<Double>, val distortionModel: String, val coeffs: List<Double>,
        val board: String, val views: Int, val rmsPx: Double, val focalStdErrPct: Double? = null,
        @Serializable(with = InstantSerializer::class) val date: Instant, val osBuild: String,
    ) : CalibrationRecord

    /** L2: calibrated tag corner coordinates. */
    @Serializable @SerialName("TagGeometry")
    public data class TagGeometry(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val tagIds: List<Int>, val family: String, val nominalSizeMm: Decimal, val corners3dMm: List<Vec3>,
        val residualPx: Double, val method: String,
    ) : CalibrationRecord

    /** L3: rigid transform tag -> caliper frame, per mount and per mode. */
    @Serializable @SerialName("MountCalibration")
    public data class MountCalibration(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val instrument: InstrumentId, val mountId: String, val mode: ContactMode, val tagFromCaliper: RigidTransform,
        val points: Map<String, Vec3>, val planes: Map<String, PlaneDef>, val transferErrorMm: Double,
    ) : CalibrationRecord

    /** L4: BLE reading latency versus camera frame timestamps. */
    @Serializable @SerialName("TimingCalibration")
    public data class TimingCalibration(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val instrument: InstrumentId, val lagMs: Double, val jitterMs: Double, val method: String,
    ) : CalibrationRecord

    /** L5: board scale and flatness. */
    @Serializable @SerialName("BoardScaleCalibration")
    public data class BoardScaleCalibration(
        override val id: CalibrationId, override val version: Int, override val supersedes: CalibrationId? = null,
        override val createdAt: ClockStamp, override val conditions: Map<String, String> = emptyMap(),
        override val residual: ResidualStats, override val rawObservations: BlobRef? = null,
        val boardId: String, val factor: Double, val standard: Double, val xyScaleDifference: Double? = null,
        val measurements: List<MeasurementId>,
    ) : CalibrationRecord
}
