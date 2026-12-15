# Métrologie — Unified data model (Phase 0, wave 2)

Status: PROPOSED. 2026-12-06. This document unifies the data structures that the wave-1 workstreams sketched separately: the brief §6 measurement record (`BLUETOOTH_PROTOCOLS.md` §8), `PlannedMeasurement` and `ModelIR` (`MEASUREMENT_PLANNER.md` §5, `CAD_INTEGRATION.md` §6), `SpatialPerception` poses (`ANDROID_XR.md` §8), annotations (`SPATIAL_ANNOTATIONS.md` §8), feature lifecycle (`FEATURE_RECOGNITION.md` §5), calibration records (`CALIBRATION.md` §7), and tracking outputs (`INSTRUMENT_TRACKING.md` §6). Companion documents: [ARCHITECTURE.md](ARCHITECTURE.md), [PROJECT_FORMAT.md](PROJECT_FORMAT.md).

The Kotlin below is a **sketch for review**, not compiled code: names and fields are proposals and will change when Phase 1 starts. Evidence labels follow `workstreams/_RULES.md`; most statements here are design decisions (PROPOSED) rather than findings. Every numeric accuracy figure referenced elsewhere in the repo is a placeholder until the experiments run, and the model is built so that placeholders cannot silently pass as measured accuracy (invariant I-6).

---

## 1. Principles

1. **Raw is evidence, everything else is derived.** Raw instrument frames and confirmed readings are append-only. Fits, plans, model parameters, overlays and exports are recomputable from them.
2. **Four axes, never merged.** *Value class* (what kind of knowledge: ESTIMATED / MEASURED / INFERRED / ASSUMED), *source* (who or what produced it), *confirmation* (has a human accepted it), and *model status* (is the whole model determined or verified). The brief's "clearly distinguish visual estimates, instrument readings, inferred dimensions and user assumptions" is the value-class axis; the other three exist because the wave-1 docs needed them (ARCHITECTURE challenge W2-1).
3. **Frames are explicit.** Geometry persisted in the project lives only in the board (object) frame or a part frame defined from it. World and camera frames exist only inside per-capture pose records tagged with a `worldEpoch`. No ARCore anchor or type is ever persisted (`SPATIAL_ANNOTATIONS.md` §8).
4. **Units.** Lengths are millimetres and angles are degrees in everything stored and everything the domain modules exchange. Perception providers work in metres and radians internally and convert at the adapter boundary. Instrument values are exact decimals; estimates are doubles. (Resolves wave-1 inconsistency X-2.)
5. **Uncertainty is mandatory.** A quantity that enters the estimator has a standard uncertainty greater than zero and a recorded basis. "Unknown" is a placeholder with a conservative default and a label, never zero.
6. **Pure Kotlin common code.** The types are `commonMain`-compatible: no `java.math.BigDecimal`, no `java.nio`, no `java.time` (`kotlinx.datetime` instead). Serialisation by `kotlinx.serialization`; JSON field names are camelCase, enum values UPPER_SNAKE.

---

## 2. Entity overview

```mermaid
erDiagram
  PROJECT ||--o{ BOARD : "defines object frame"
  PROJECT ||--o{ TEMPLATE_INSTANCE : contains
  PROJECT ||--o{ INSTRUMENT : uses
  PROJECT ||--o{ CALIBRATION_RECORD : holds
  PROJECT ||--o{ PHOTO : holds
  PROJECT ||--o{ DERIVED_ARTIFACT : holds
  INSTRUMENT ||--o{ RAW_FRAME : emits
  RAW_FRAME ||--o{ MEASUREMENT : "decoded into"
  MEASUREMENT ||--o{ ASSOCIATION : "bound by (revisioned)"
  ASSOCIATION }o--|| PLAN_ITEM : "targets"
  ASSOCIATION }o--o| FEATURE : "targets"
  TEMPLATE_INSTANCE ||--o{ FEATURE : "owns"
  TEMPLATE_INSTANCE ||--o{ ASSUMPTION : "carries"
  TEMPLATE_INSTANCE ||--|| MODEL_IR : "snapshots to"
  PLAN_SNAPSHOT ||--o{ PLAN_ITEM : "lists (derived)"
  MEASUREMENT }o--o{ CALIBRATION_RECORD : "refers"
  PHOTO }o--o| CALIBRATION_RECORD : "intrinsics"
  ANNOTATION }o--o| MEASUREMENT : "labels"
  DERIVED_ARTIFACT }o--|| PROJECT : "produced_by job"
```

Authoritative (append-only ledgers): `RAW_FRAME`, `MEASUREMENT`, `ASSOCIATION`, `FEATURE` decisions, `ASSUMPTION`, `CALIBRATION_RECORD`, `ANNOTATION` (user-authored), plan decisions (waive, pin). Derived (recomputed, snapshotted for provenance): parameter estimates, `PLAN_ITEM` lists, `MODEL_IR`, constraint graph, overlays. Immutable blobs: `PHOTO`, depth, point clouds, meshes, templates.

---

## 3. Provenance: value class, source, confirmation, status

### 3.1 Definitions

```kotlin
/** What kind of knowledge a value is. Derived by the analyzer from evidence, never typed in. (brief §3) */
enum class ValueClass { ESTIMATED, MEASURED, INFERRED, ASSUMED }

/** Who or what produced the evidence. Recorded at the moment of creation, immutable. */
enum class ValueSource {
    INSTRUMENT,        // decoded from an instrument's transport (raw frames exist)
    MANUAL_ENTRY,      // user typed the reading they saw on the display (no raw frames)
    VISION,            // 2D photo route, detector or tap-to-fit
    DEPTH,             // ARCore or other depth: coarse prior only
    COMPANION_JOB,     // derived by a companion job (carries produced_by)
    ESTIMATOR,         // computed by our estimator from other values
    USER_ASSUMPTION,   // a user-accepted assumption (equal diameters, nominal size, ...)
    TEMPLATE_DEFAULT,  // template prior, e.g. L ~ 60 +- 2 mm
    IMPORTED,          // from an external file with unknown history
    SIMULATED          // test data; marks the project synthetic (I-14)
}

/** Has a human (or a stated policy) accepted this item? Applies to readings, features, assumptions. */
enum class Confirmation { PROPOSED, CONFIRMED_BY_USER, AUTO_ACCEPTED, REJECTED, SUPERSEDED }

/** Status of the whole model, computed by the planner (MEASUREMENT_PLANNER §4). */
enum class ModelStatus { UNDER_CONSTRAINED, DETERMINED_UNVERIFIED, VERIFIED, INCONSISTENT }
```

### 3.2 Rules that define the value class

| Class | Definition (evidence rule) | Typical sources | May be shown as |
|---|---|---|---|
| **MEASURED** | A confirmed (`CONFIRMED_BY_USER` or `AUTO_ACCEPTED`) `Measurement` whose technique row for this parameter is a unit vector on it, with source `INSTRUMENT` or `MANUAL_ENTRY` | INSTRUMENT, MANUAL_ENTRY | solid green dimension |
| **INFERRED** | Rank analysis shows the parameter is determined by MEASURED and ASSUMED evidence, but no single reading equals it (for example `ex = ligament + d/2`) | ESTIMATOR | distinct inferred style |
| **ASSUMED** | Fixed or tied by an active `Assumption` (equal diameters, regular grid, nominal 8.0 mm H7, discrete template choice) | USER_ASSUMPTION, TEMPLATE_DEFAULT (discrete) | distinct assumed style, with its test |
| **ESTIMATED** | Supported only by a visual or depth estimate or a template prior | VISION, DEPTH, COMPANION_JOB, TEMPLATE_DEFAULT | dashed/neutral style with basis on long press |

Priority when evidence overlaps: MEASURED over INFERRED over ASSUMED over ESTIMATED, except that a MEASURED parameter that also contradicts an active assumption is reported as a conflict, not silently resolved. A `Measurement` itself is never "INFERRED" or "ESTIMATED": only parameters and derived dimensions have a class that can change as evidence arrives. (Wave-1 conflated the two; X-1.)

The planner computes rank and "determined" from MEASURED plus ASSUMED evidence only; ESTIMATED priors condition the estimator but never count toward rank (`MEASUREMENT_PLANNER.md` §4). A confirmed feature changes the feature's decision state, not the provenance of any value inside it (`FEATURE_RECOGNITION.md` §5 rule 4).

---

## 4. Primitives

```kotlin
// ---- ids: opaque strings, time-ordered generator (UUIDv7-like), never reused
@JvmInline value class MeasurementId(val v: String)
@JvmInline value class PlanItemId(val v: String)       // stable across replans: hash(template, feature, technique, targets)
@JvmInline value class FeatureId(val v: String)
@JvmInline value class AssumptionId(val v: String)
@JvmInline value class InstrumentId(val v: String)
@JvmInline value class CalibrationId(val v: String)
@JvmInline value class BlobRef(val sha256: String, val path: String, val sizeBytes: Long)

/** Exact decimal: value = unscaled * 10^-scale. Serialised as a string ("20.580"). Replaces java BigDecimal. */
data class Decimal(val unscaled: Long, val scale: Int)

enum class Dimension { LENGTH, ANGLE, RATIO }          // canonical units: millimetres, degrees, unitless

sealed interface Magnitude {
    val asDouble: Double
    /** From an instrument count x 10^exponent, or typed text. Conversions (inch -> mm = x 25.4) are exact. */
    data class Exact(val d: Decimal) : Magnitude { override val asDouble get() = d.unscaled * 10.0.pow(-d.scale) }
    data class Approx(val v: Double) : Magnitude { override val asDouble get() = v }
}
data class Quantity(val magnitude: Magnitude, val dimension: Dimension)

/** What the instrument showed, for fidelity only. Never used for computation. */
data class DisplayFormat(val unit: String /* "mm", "in" */, val decimals: Int)

/** A monotonic stamp tied to a boot, plus wall time for display and audit. Alignment uses bootNanos only. */
data class ClockStamp(
    val bootId: String,        // changes on reboot; comparisons across different bootIds are invalid (I-9)
    val bootNanos: Long,       // CLOCK_BOOTTIME = SystemClock.elapsedRealtimeNanos()
    val wall: Instant)         // kotlinx.datetime.Instant

enum class Actor { USER, APP, COMPANION, IMPORT, SIMULATOR }
data class ActorInfo(val kind: Actor, val appVersion: String?, val flavour: String?, val deviceModel: String?, val jobId: String?)
```

### 4.1 Uncertainty

Stored as a **standard uncertainty (k = 1)** with its budget. Expanded uncertainty `U = k * u` is computed for display (the VALIDATION and fusion docs quote U at k = 2; the planner uses sigma at k = 1; storing sigma and deriving U removes the ambiguity, X-11).

```kotlin
data class Uncertainty(
    val standard: Double,                  // 1-sigma in the quantity's canonical unit, must be > 0
    val effectiveDof: Double? = null,
    val terms: List<UncertaintyTerm>,      // the budget, for audit and for recomputation when calibration improves
    val basis: UncertaintyBasis,           // weakest basis among the terms
    val modelVersion: String)              // version of the budget formula

data class UncertaintyTerm(
    val name: String,                      // "resolution", "instrument MPE", "technique: inside-jaw offset", "repeatability"
    val type: TermType,                    // TYPE_A (statistical) | TYPE_B (other)
    val distribution: Distribution,        // RECTANGULAR, NORMAL, TRIANGULAR
    val parameter: Double,                 // half-width (rectangular) or sigma (normal)
    val standard: Double,                  // resolved standard uncertainty, e.g. 0.01/(2*sqrt(3)) for a 0.01 mm display step
    val source: String)                    // "datasheet", "gauge-block check <calibrationId>", "placeholder"

enum class UncertaintyBasis { PLACEHOLDER, MODEL_DEFAULT, DATASHEET_MPE, GAUGE_BLOCK_CHECK, REPEATABILITY_SAMPLE, USER_ASSERTED }
```

`PLACEHOLDER` is the honest state for every instrument today: wave-1 states that the +-0.02-0.03 mm cheap-caliper accuracy is unverified (SYNTHESIS U8). See invariant I-6.

### 4.2 Poses and frames

```kotlin
data class Vec3(val x: Double, val y: Double, val z: Double)
data class Quat(val x: Double, val y: Double, val z: Double, val w: Double)    // unit quaternion
/** T_parent_child. Translation in millimetres. Perception adapters convert from metres. */
data class RigidTransform(val tMm: Vec3, val q: Quat)

enum class PoseSource { VIO, MARKER_PNP, FUSED, IMU_ONLY, USER_MANUAL }

data class PoseEstimate(
    val transform: RigidTransform,
    val source: PoseSource,
    /** 6x6 covariance, upper triangle row-major (21 values), order [tx ty tz rx ry rz]; mm and radians. */
    val covariance: DoubleArray?,
    val sigmaSummary: PoseSigma?,          // scalar fallback (ANDROID_XR PoseSigma); required if covariance is null, except USER_MANUAL
    val ambiguityRatio: Double? = null,    // tag PnP: second-best/best reprojection error (INSTRUMENT_TRACKING §8)
    val stamp: ClockStamp,                 // exposure timestamp of the frame, not publish time
    val intrinsicsRef: CalibrationId? = null,
    val tagIds: List<Int> = emptyList())
data class PoseSigma(val transMm: Double, val rotDeg: Double)

sealed interface FrameRef {
    data class Board(val boardId: String) : FrameRef         // the object frame O: stored annotations and features live here
    data class Part(val partId: String) : FrameRef           // datum frame A/B/C from the template, defined relative to a board
    data class World(val epoch: Long) : FrameRef             // runtime only; valid for one worldEpoch; never persisted as geometry
    data class Camera(val cameraId: String) : FrameRef       // per capture; inside pose records only
    data class Caliper(val mountId: String) : FrameRef       // instrument tracking, Levels 4-6
    data class Tag(val tagId: Int) : FrameRef
}

data class PartFrame(
    val partId: String, val parent: FrameRef.Board,
    val partFromBoard: RigidTransform, val establishedBy: ActorInfo,   // user re-establishes it after turning the part (OBJECT_TRACKING §5, M2)
    val datums: List<DatumDef>, val revision: Int, val supersedes: String?)
data class DatumDef(val label: String /* A, B, C */, val rule: String /* largest_face, longest_edge_perp_A, perp_AB */, val featureId: FeatureId?, val confirmed: Confirmation)
```

### 4.3 Board and registration quality

```kotlin
data class BoardSpec(
    val boardId: String, val kind: BoardKind /* CHARUCO */,
    val squaresX: Int, val squaresY: Int,
    val squareMmNominal: Decimal, val markerMmNominal: Decimal, val dictionary: String,   // e.g. DICT_4X4
    val scale: BoardScale?,                // caliper-verified; null until verified
    val flatnessMmClaimed: Double?, val backing: String?, val jig: JigSpec?)           // 3-2-1 locating jig (OBJECT_TRACKING §5)
data class BoardScale(val factor: Double, val standard: Double,                       // k = measured/nominal, with uncertainty
                      val verifiedByMeasurements: List<MeasurementId>, val verifiedAt: Instant)

enum class RegistrationState { UNREGISTERED, ACQUIRING, REGISTERED, BRIDGED, REACQUIRE, OBJECT_MOVED }
data class RegistrationQuality(                                                        // stored per association (OBJECT_TRACKING §6, SPATIAL_ANNOTATIONS §8)
    val state: RegistrationState, val source: PoseSource,
    val residualPx: Double?, val boardPoseSigma: PoseSigma?,
    val boardId: String, val ageMs: Long?, val intrinsicsRef: CalibrationId?)
```

---

## 5. Instruments and calibration records

```kotlin
enum class InstrumentType { CALIPER, MICROMETER, DEPTH_GAUGE, DIAL_INDICATOR, LASER_DISTANCE, ANGLE_GAUGE, SCALE, OTHER }
enum class TransportKind { BLE_GATT, BLE_HID_KEYS, BT_CLASSIC_RFCOMM, USB_SERIAL, REPLAY, SIMULATED }

data class InstrumentRef(
    val id: InstrumentId,                   // serial > user label > address+fingerprint (BLUETOOTH_PROTOCOLS §7 identity rules)
    val type: InstrumentType, val make: String?, val model: String?, val serial: String?, val firmware: String?,
    val driver: DriverRef, val transport: TransportKind, val profileId: String?)
data class DriverRef(val driverId: String, val protocolId: String /* "sylvac.sds-sms/1" */, val decoderVersion: String)

/** What the instrument itself reported (Sylvac LCAL?/NCAL?). Advisory; not our calibration. */
data class InstrumentSelfReport(val lastCalibrated: LocalDate?, val nextDue: LocalDate?, val zeroOffsetMm: Decimal?, val batteryPercent: Int?)
```

Calibration is a family of versioned, immutable records (CALIBRATION.md §1, §7). A measurement refers to them by id and version; it does not embed a snapshot (replaces the inline `CalibrationSnapshot`, X-10).

```kotlin
sealed interface CalibrationRecord {
    val id: CalibrationId; val version: Int; val supersedes: CalibrationId?
    val createdAt: ClockStamp; val conditions: Map<String, String>      // lighting, temperature, OS build, camera stream config
    val residual: ResidualStats; val rawObservations: BlobRef?          // so it can be recomputed (brief §3)
}
data class ResidualStats(val metric: String /* "rms_px", "rms_mm" */, val value: Double, val n: Int, val maxValue: Double?)

/** L0: caliper against reference artefacts (VALIDATION P1). Replaces PLACEHOLDER uncertainty when present. */
data class InstrumentCheck(..., val instrument: InstrumentId, val references: List<ReferenceArtefact>,
    val readings: List<MeasurementId>, val zeroOffsetMm: Double?, val scaleErrorPpm: Double?,
    val repeatabilityStdMm: Double?, val insideJawOffsetMm: Double?, val derivedUncertainty: Uncertainty) : CalibrationRecord
data class ReferenceArtefact(val kind: String /* GAUGE_BLOCK, SETTING_RING */, val nominalMm: Decimal, val uncertaintyMm: Double?, val certificateRef: String?)

/** L1: camera intrinsics for one exact stream configuration. */
data class CameraCalibration(..., val cameraId: String, val physicalCameraId: String?, val outputSize: IntSize, val crop: IntRect?,
    val focusDiopters: Double, val oisMode: String, val eisMode: String, val distortionCorrection: String,
    val k: DoubleArray /* fx fy cx cy s */, val distortionModel: String, val coeffs: DoubleArray,
    val board: String /* boardId */, val views: Int, val rmsPx: Double, val focalStdErrPct: Double?,
    val date: Instant, val osBuild: String) : CalibrationRecord
/** L2: calibrated tag corner coordinates (printed or FDM). */
data class TagGeometry(..., val tagIds: List<Int>, val family: String, val nominalSizeMm: Decimal,
    val corners3dMm: List<Vec3>, val residualPx: Double, val method: String) : CalibrationRecord
/** L3: rigid transform tag -> caliper frame, per mount and per mode (INSTRUMENT_TRACKING §6). */
data class MountCalibration(..., val instrument: InstrumentId, val mountId: String, val mode: ContactMode,
    val tagFromCaliper: RigidTransform, val points: Map<String, Vec3>, val planes: Map<String, PlaneDef>,
    val transferErrorMm: Double) : CalibrationRecord
/** L4: BLE reading latency versus camera frame timestamps (C6). */
data class TimingCalibration(..., val instrument: InstrumentId, val lagMs: Double, val jitterMs: Double, val method: String) : CalibrationRecord
/** L5: board scale and flatness (BoardSpec.scale is a convenience copy of the latest). */
data class BoardScaleCalibration(..., val boardId: String, val factor: Double, val standard: Double,
    val xyScaleDifference: Double?, val measurements: List<MeasurementId>) : CalibrationRecord

data class CalibrationRef(val id: CalibrationId, val version: Int)
```

The `PLACEHOLDER` rule: until an `InstrumentCheck` exists for an instrument, its uncertainty basis is `PLACEHOLDER` or `MODEL_DEFAULT`.

---

## 6. The measurement record

### 6.1 Brief §6 mapping

| Brief §6 required field | Where it lives |
|---|---|
| measurement identifier | `Measurement.id`, plus `revision`, `supersedes` |
| instrument identity and type | `Measurement.instrument: InstrumentRef` |
| measurement type | `quantity: MeasuredQuantity` + `contactMode` + `instrumentMode` (split, see X-8) |
| timestamp | `timing.received: ClockStamp`, `timing.instrumentTimestamp` |
| value, units | `value: Quantity` (canonical mm or deg) + `display: DisplayFormat` |
| resolution | `resolution: Quantity?` |
| estimated uncertainty | `uncertainty: Uncertainty` |
| calibration metadata | `calibrationRefs: List<CalibrationRef>` + `selfReport` |
| raw protocol data | `raw: RawRef` (frame refs + decoder id and version) |
| associated geometric feature | **Association** ledger (not inline), see §7 |
| spatial context | `spatial: SpatialContext?` |
| capture method | `captureMethod` |
| user confirmation status | `confirmation`, `confirmedAt` |

### 6.2 Sketch

```kotlin
enum class MeasuredQuantity { LENGTH, ANGLE }                                     // what was measured
enum class ContactMode { OUTSIDE, INSIDE, DEPTH, STEP, NOT_APPLICABLE, UNSPECIFIED }  // jaw configuration; user- or plan-declared, instruments cannot report it
enum class InstrumentMode { NORMAL, MIN, MAX, DELTA, HOLD, UNKNOWN }       // Sylvac Parameters (BLUETOOTH_PROTOCOLS §3)
enum class CaptureMethod { BUTTON_ON_INSTRUMENT, APP_TRIGGER, STREAM_STABLE_AUTO, STREAM_USER_TAP, HID_WEDGE, LASER_TRIGGER, MANUAL_ENTRY, IMPORTED, SIMULATED }
enum class ModeDeclaredBy { USER, PLAN, DRIVER_PROFILE }
enum class TimingQuality { FINE, COARSE /* HID wedge */, UNKNOWN }
enum class AlignmentMethod { STATIC_WINDOW, INTERPOLATED, NONE }

data class RawRef(
    val frameRefs: List<RawFrameRef>,          // string refs into raw/ logs, not database row ids (I-13)
    val decoderId: String, val decoderVersion: String,
    val rawText: String?)                       // HID: the assembled characters; MANUAL_ENTRY: the typed text
data class RawFrameRef(val session: String, val seq: Long)

data class Timing(
    val received: ClockStamp,                  // taken as the first line of the transport callback
    val instrumentTimestamp: Instant?,         // if the instrument reports one
    val quality: TimingQuality,
    val latencyUsedMs: Double?, val alignment: AlignmentMethod)

data class SpatialContext(
    val objectFrame: FrameRef,                 // Board or Part
    val registration: RegistrationQuality?,
    val cameraFromObject: PoseEstimate?,       // aligned pose at capture, with source and covariance
    val window: PoseWindowStats?,              // evidence for the alignment decision
    val tagPose: PoseEstimate?, val jawContactsMm: List<JawContact>?,       // Levels 4-6 only
    val worldEpoch: Long?)
data class PoseWindowStats(val windowMs: Int, val maxTranslationMm: Double, val maxRotationDeg: Double, val samples: Int)
data class JawContact(val surface: String, val pointMm: Vec3, val covariance: DoubleArray?)

data class Measurement(
    val id: MeasurementId, val revision: Int, val supersedes: MeasurementId?,
    val projectId: String, val sequence: Long,
    val source: ValueSource,                                  // INSTRUMENT | MANUAL_ENTRY | IMPORTED | SIMULATED
    val instrument: InstrumentRef?,                           // null only for MANUAL_ENTRY without an instrument identity
    val quantity: MeasuredQuantity, val contactMode: ContactMode, val modeDeclaredBy: ModeDeclaredBy?,
    val instrumentMode: InstrumentMode,
    val value: Quantity, val display: DisplayFormat?, val resolution: Quantity?,
    val uncertainty: Uncertainty,
    val calibrationRefs: List<CalibrationRef>, val selfReport: InstrumentSelfReport?,
    val timing: Timing,
    val captureMethod: CaptureMethod,
    val confirmation: Confirmation, val confirmedAt: ClockStamp?, val confirmedBy: ActorInfo?,
    val raw: RawRef?,                                         // non-null iff source == INSTRUMENT
    val spatial: SpatialContext?,
    val conditions: MeasurementConditions?,                   // temperature, material, part state, user notes
    val notes: String?,
    val assumptions: List<String> = emptyList())              // what the decoder assumed because the instrument did not say (e.g. unit); [] on older rows
data class MeasurementConditions(val temperatureC: Double?, val material: String?, val softPart: Boolean?, val note: String?)
```

### 6.3 Notes

- `value.magnitude` is `Exact` for instruments and typed entries. For Sylvac the decoded integer `0x013A06A0` with exponent -9 is `Decimal(unscaled = 20_580_000, scale = 9)` metres, stored in canonical millimetres as `Decimal(20_580, 3)` = 20.580 mm, an exact shift of three digits (golden vector from `BLUETOOTH_PROTOCOLS.md` §7).
- A `MIN`, `MAX` or `DELTA` reading has a distinct `instrumentMode` and is excluded from estimation unless the user declares it. Otherwise a "max" reading would be silently treated as a length (`BLUETOOTH_PROTOCOLS.md` §8 design notes).
- `contactMode` is declared, because no instrument reports it (WS-B summary). The planner's technique (`jaws: outside`) supplies it by default; the tracking layer can later cross-check it.
- Edits never mutate. A correction is a new revision with `supersedes`; a retake is a new `Measurement` and the old one becomes `REJECTED` or `SUPERSEDED`.
- `Measurement` carries no feature or constraint link. Association is a separate ledger because a free capture can be reassigned after the fact (`MEASUREMENT_PLANNER.md` §11) without rewriting the immutable reading.
- HID wedge readings: `quality = COARSE`, `confirmation` starts `PROPOSED` (no units and no frame integrity), spatial auto-association disabled (`BLUETOOTH_PROTOCOLS.md` §4, ARCHITECTURE §7.3).

### 6.4 Raw frames

```kotlin
data class RawFrame(
    val deviceId: InstrumentId, val session: String, val seq: Long,
    val channel: String, val kind: FrameKind,            // NOTIFY, INDICATE, READ_RESPONSE, DESCRIPTOR_READ, KEY_DOWN, KEY_UP, WRITE_ECHO
    val bytesHex: String,
    val stamp: ClockStamp,
    val meta: Map<String, String> = emptyMap())          // HID device name/vendor/product, scancode, MTU, bond state
```

Appended before decoding; never edited (`BLUETOOTH_PROTOCOLS.md` §7). Share exports may redact MAC addresses and serials (PROJECT_FORMAT §9).

---

## 7. Association, plan items, planned measurements

### 7.1 Association (append-only, revisioned)

```kotlin
enum class AssociationMethod { PLANNED_ACTIVE, USER_ASSIGNED, SUGGESTION_ACCEPTED, AUTO_TRACKED, IMPORTED }

data class Association(
    val id: String, val revision: Int, val supersedes: String?,
    val measurementId: MeasurementId,
    val planItemId: PlanItemId?, val techniqueId: String?,           // template technique, e.g. "lig_exN"
    val featureId: FeatureId?, val targets: List<ParamRef>,           // parameters the technique's Jacobian row touches
    val method: AssociationMethod,
    val candidates: List<AssociationCandidate>,                       // ranking at decision time (INSTRUMENT_TRACKING §6 association logic)
    val registration: RegistrationQuality?,
    val decidedBy: ActorInfo, val decidedAt: ClockStamp)
data class AssociationCandidate(val planItemId: PlanItemId?, val featureId: FeatureId?, val score: Double, val mahalanobis: Double?)
data class ParamRef(val templateInstance: String, val name: String)

/** Repeated readings of one technique, aggregated for the estimator. */
data class ReadingGroup(
    val id: String, val techniqueId: String, val members: List<MeasurementId>,
    val aggregate: AggregateRule /* MEAN, MEDIAN, LAST */, val sigmaRepeat: Double,
    val sigmaTechnique: Double)    // technique bias is shared and does not average down: sigma^2 = sigmaRepeat^2/n + sigmaTechnique^2
```

### 7.2 PlannedMeasurement (derived) and its persisted state

`PlannedMeasurement` is the planner's output (MEASUREMENT_PLANNER §5). It is a **pure function** of template instance, active readings, assumptions, priors, options and planner version. Only the user's decisions are authoritative and stored; the full record is stored as a hashed `PlanSnapshot` so that "what did the app recommend, and why" is auditable.

```kotlin
enum class PlanRole { REQUIRED, REFINEMENT, CHECK, ASSUMPTION_TEST }
enum class PlanStatus { PENDING, ACTIVE, CAPTURED, CONFIRMED, WAIVED, SUPERSEDED, CONFLICT }  // derived from Confirmation of linked measurements + user decisions

data class PlannedMeasurement(
    val id: PlanItemId,                   // stable across replans
    val featureId: FeatureId, val role: PlanRole,
    val quantity: MeasuredQuantity, val technique: TechniqueRef,     // technique carries jaw mode and contact surfaces
    val geometry: ContactGeometry,        // endpoints / reference surfaces in the object or part frame, with uncertainty
    val modelExpr: FunctionalRef,         // h(theta) expression hash and the current Jacobian row
    val instrument: InstrumentRec,        // kind, jaw mode, range needed, minimum feature size, why
    val expected: Quantity?, val expectedUncertainty: Uncertainty,   // h(theta_hat) with predicted sigma: used as the plausibility gate
    val measurementIds: List<MeasurementId>,                          // was a single 'actual': repeats are allowed (I-16)
    val dependencies: List<Dependency>,   // HARD (needed to interpret) or SOFT (improves)
    val priority: Double, val score: ScoreBreakdown,                  // rankGain, infoGain, goalGain, interpretability, cost, redundancyNumber
    val status: PlanStatus,
    val instructions: Instructions, val capture: CaptureHint,         // BUTTON, AUTO_STABLE, VOICE, MANUAL
    val alternatives: List<AlternativeStrategy>)

/** The only plan state that is authoritative and ledgered. */
data class PlanDecision(val planItemId: PlanItemId, val kind: PlanDecisionKind /* WAIVE, PIN_NEXT, UNWAIVE */, val reason: String?, val decidedBy: ActorInfo, val at: ClockStamp)
data class PlanSnapshot(val id: String, val ledgerHeads: Map<String, String>, val plannerVersion: String,
                        val items: List<PlannedMeasurement>, val model: ModelStatus, val createdAt: ClockStamp)
```

`PlanStatus` and `Confirmation` are different vocabularies for different things (I-7): `Confirmation` is a property of one reading; `PlanStatus` is a plan item's progress, derived from its readings and decisions (`CAPTURED` = a PROPOSED reading exists, `CONFIRMED` = a confirmed reading exists, `CONFLICT` = the analyzer flags it, `WAIVED` = a PlanDecision).

---

## 8. Features, assumptions, constraints, template instances, ModelIR

### 8.1 Features

```kotlin
enum class FeatureKind { PLATE, BLOCK, CYLINDER, BORE, HOLE_THROUGH, HOLE_BLIND, SLOT, STEP, FACE, EDGE, CHAMFER, FILLET, PATTERN, SYMMETRY, OTHER }
enum class FeatureOrigin { TEMPLATE, DETECTOR, TAP_TO_FIT, USER_DRAWN, COMPANION_JOB }
/** The stored decision. MEASURED/CONSISTENT/CONFLICTING are NOT stored: they are analysis results (I-7). */
enum class FeatureDecision { PROPOSED, CONFIRMED, REJECTED }
enum class FeatureStatus { PROPOSED, CONFIRMED, REJECTED, MEASURED, CONSISTENT, CONFLICTING }   // derived view

data class Feature(
    val id: FeatureId, val revision: Int, val supersedes: FeatureId?,
    val kind: FeatureKind, val templateRole: String?,        // "hole[0,0]", "stock": ties the feature to a template slot
    val origin: FeatureOrigin, val decision: FeatureDecision,
    val frame: FrameRef,                                      // Board or Part only
    val geometry: FeatureGeometry?,
    val geometryUncertainty: Uncertainty?, val valueClass: ValueClass,    // ESTIMATED until measured; confirmation does not change it
    val basis: String, val score: Double?,                    // "ellipse fit, 214 edge points, RMS 0.08 px, view angle 3 deg"
    val corrected: Boolean, val params: List<ParamRef>,
    val photoRefs: List<String>)

sealed interface FeatureGeometry {
    data class Plane(val pointMm: Vec3, val normal: Vec3) : FeatureGeometry
    data class Cylinder(val axisPointMm: Vec3, val axisDir: Vec3, val radiusMm: Double, val lengthMm: Double?) : FeatureGeometry
    data class Circle2D(val centerMm: Vec3, val normal: Vec3, val diameterMm: Double) : FeatureGeometry
    data class Outline2D(val pointsMm: List<Vec3>, val planeNormal: Vec3) : FeatureGeometry
    data class Segment(val aMm: Vec3, val bMm: Vec3) : FeatureGeometry
}
```

A rejected proposal is stored as an observation (it suppresses re-proposal); it is never deleted (FEATURE_RECOGNITION §5 rule 3).

### 8.2 Assumptions

```kotlin
enum class AssumptionKind { EQUAL_DIAMETER, REGULAR_GRID, CENTRED_PATTERN, AXIS_ALIGNED, RIGHT_ANGLE, STANDARD_SIZE, USER_NOMINAL, DISCRETE_CHOICE }
enum class AssumptionTestStatus { UNTESTED, PASSED, FAILED, WAIVED }

data class Assumption(
    val id: AssumptionId, val revision: Int, val supersedes: AssumptionId?,
    val kind: AssumptionKind, val active: Boolean,
    val targets: List<ParamRef>, val nominal: Quantity?,       // USER_NOMINAL and STANDARD_SIZE
    val decision: Confirmation,                                 // standard-size snapping is offered, never silent (FEATURE_RECOGNITION §5 rule 5)
    val testPlanItems: List<PlanItemId>, val testStatus: AssumptionTestStatus, val waiveReason: String?,
    val proposedBy: ValueSource, val decidedBy: ActorInfo?,
    val standardSize: StandardSizeChoice? = null)              // STANDARD_SIZE only: size id, reading id, reading, difference; absent when null
```

Assumptions are first-class, toggleable and testable (MEASUREMENT_PLANNER recommendation 5). Discrete choices such as hole count or through/blind that were inferred rather than confirmed are assumptions (planner §3.3).

### 8.3 Constraints

A constraint is anything that restricts the parameter vector. Most are **derived** each solve; only user-authored relations are stored.

```kotlin
sealed interface Constraint {
    val id: String
    data class ReadingConstraint(override val id: String, val readingGroup: String, val techniqueId: String,
        val sigmaUsed: Double, val mode: ConstraintMode) : Constraint        // soft while estimating, hard at export (MEASUREMENT_FUSION §4)
    data class AssumptionConstraint(override val id: String, val assumptionId: AssumptionId) : Constraint   // applied by re-parametrisation, not as extra equations (CONSTRAINT_ENGINE §5)
    data class GeometricRelation(override val id: String, val kind: RelationKind, val a: FeatureId, val b: FeatureId,
        val decision: Confirmation) : Constraint                              // PARALLEL, PERPENDICULAR, CONCENTRIC, EQUAL, SYMMETRIC: FUTURE free-form mode
}
enum class ConstraintMode { SOFT, HARD_AT_EXPORT }
```

Only `GeometricRelation` is stored (FUTURE). The constraint graph shown in ARCHITECTURE §10 is the analyzer's derived view.

### 8.4 Template instance, parameter state, ModelIR

```kotlin
data class TemplateInstance(
    val id: String, val revision: Int,
    val templateId: String, val templateHash: String,      // content hash; the template JSON is stored in the project (I-20)
    val discrete: Map<String, DiscreteChoice>,             // nx, ny, pattern, through; each a Confirmation-bearing choice
    val partFrame: String?,                                // PartFrame.partId
    val features: List<FeatureId>, val assumptions: List<AssumptionId>)
data class DiscreteChoice(val value: String, val decision: Confirmation, val proposedBy: ValueSource)

data class Estimate(val mean: Double, val sigma: Double, val source: ValueSource, val basis: String)

/** Derived by the analyzer after every revision of the inputs. */
data class ParameterState(
    val name: String, val dimension: Dimension,
    val prior: Estimate?, val posterior: Estimate,
    val valueClass: ValueClass,
    val evidence: List<EvidenceRef>,                       // MeasurementId | AssumptionId | EstimateRef
    val nullSpaceFraction: Double)                         // 0 = determined (diagonal of the null-space projector)

data class ModelIR(
    val id: String, val templateId: String, val templateHash: String,
    val parameters: List<ParameterState>, val assumptions: List<Assumption>,
    val geometryProgramHash: String,                       // build sequence the exporters interpret (CAD_INTEGRATION §6)
    val status: ModelStatus, val accuracyClass: AccuracyClass?,
    val redundancy: RedundancySummary, val chiSquare: ChiSquare?,
    val ledgerHeads: Map<String, String>, val estimatorVersion: String, val generatedAt: ClockStamp)
```

`ModelIR` is a derived snapshot used for exports and companion jobs. It carries `ledgerHeads` so staleness is detectable. Exports draw dimensions from `ModelIR.parameters` and emit the class and sigma per parameter as comments or layers (`CAD_INTEGRATION.md` §5-6).

---

## 9. Photos, depth, derived artefacts, annotations

```kotlin
enum class PhotoRole { BOARD_VIEW, SCAN_KEYFRAME, DOCUMENTATION, CALIBRATION_VIEW }
data class Photo(
    val id: String, val blob: BlobRef, val role: PhotoRole,
    val stamp: ClockStamp, val meta: CaptureMetadata,
    val intrinsicsRef: CalibrationRef?,                     // stream-matching CameraCalibration, or null = factory prior
    val boardPose: PoseEstimate?,                           // T_C_O at exposure, with covariance
    val registration: RegistrationQuality?, val exif: ExifPolicy /* KEPT_IN_ORIGINAL | STRIPPED */)

/** Everything calibration-critical from Camera2 CaptureResult, so intrinsics can be audited (CALIBRATION §2.1, §2.3). */
data class CaptureMetadata(
    val cameraId: String, val physicalCameraId: String?, val outputSize: IntSize, val crop: IntRect?,
    val focusDiopters: Double?, val oisMode: String?, val eisMode: String?, val distortionCorrection: String?,
    val exposureNs: Long?, val iso: Int?,
    val factoryIntrinsics: DoubleArray?, val factoryDistortion: DoubleArray?, val distortionModel: String?,
    val sensorTimestampSource: String?,                     // REALTIME | UNKNOWN: decides whether stamps are BOOTTIME (ARCHITECTURE §7.2)
    val osBuild: String)

data class DepthCapture(
    val id: String, val blob: BlobRef, val confidence: BlobRef?, val kind: DepthKind /* RAW, SMOOTH, HARDWARE_TOF */,
    val size: IntSize, val intrinsics: DoubleArray, val worldFromCamera: PoseEstimate, val worldEpoch: Long,
    val valueClass: ValueClass /* ESTIMATED, always */)

enum class ArtifactKind { POINT_CLOUD, MESH, STEP, FCSTD, SCRIPT_OPENSCAD, SCRIPT_CADQUERY, SCRIPT_BUILD123D, DXF, SVG, STL, THREE_MF, CSV, JSON_EXPORT, SPLAT }
data class DerivedArtifact(
    val id: String, val kind: ArtifactKind, val blob: BlobRef,
    val producedBy: Producer, val inputsManifestHash: String,
    val valueClass: ValueClass?, val supersedes: String?)
data class Producer(val tool: String, val version: String, val containerDigest: String?, val paramsHash: String, val jobId: String?, val actor: ActorInfo)

/** User-authored annotation only. Overlays derived from plan items and measurements are regenerated and not stored. */
data class Annotation(
    val id: String, val revision: Int, val supersedes: String?,
    val kind: AnnotationKind /* LINEAR, DIAMETER, RADIUS, ANGLE, HIGHLIGHT, NOTE */,
    val frame: FrameRef,                                    // Board or Part
    val geometry: AnnotationGeometry, val target: AnnotationTarget?,
    val text: String?, val createdBy: ActorInfo, val createdAt: ClockStamp,
    val registrationAtCreation: RegistrationQuality?)      // provenance of where it was drawn
```

The wave-1 annotation record carried `valueClass: ... | PENDING` (SPATIAL_ANNOTATIONS §8). "Pending" is a UI state derived from the absence of a confirmed reading, not a value class (X-18). Overlays the viewfinder shows for plan items are derived from `PlannedMeasurement` plus `Measurement` plus `ParameterState.valueClass`.

---

## 10. Ledger envelope

All mutable entities are stored as revisions in append-only ledgers (PROJECT_FORMAT §6-7):

```kotlin
enum class LedgerOp { PUT, RETRACT }
data class LedgerEntry<T>(
    val seq: Long, val prev: String?,                      // SHA-256 of the previous line's bytes: hash chain
    val entity: String, val entityId: String, val revision: Int,
    val op: LedgerOp, val at: ClockStamp, val actor: ActorInfo, val reason: String?,
    val payload: T?)                                       // null for RETRACT
```

Current state is the fold of the ledgers; revision history is the ledgers; undo is a RETRACT or a superseding PUT, never an edit.

---

## 11. Invariants

Enforced in the `:session` command handlers and re-checked by a validator on import and in CI over golden projects.

| # | Invariant |
|---|---|
| I-1 | **Append-only.** Ledger entries and raw frames are never modified or deleted. Corrections are new revisions with `supersedes`; removal is a `RETRACT` entry. |
| I-2 | **Raw first.** A `RawFrame` is durably appended before it is decoded. `Measurement.raw != null` iff `source == INSTRUMENT`; for `MANUAL_ENTRY`, `raw == null` and `rawText` holds the typed text. A `SIMULATED` reading replayed through a decoder also carries `raw`, and the frames it cites must exist. Every decoded measurement stores decoder id and version. |
| I-3 | **MEASURED requires a confirmed instrument or manual reading.** Only a `Measurement` with `confirmation in {CONFIRMED_BY_USER, AUTO_ACCEPTED}` is estimator evidence; a `SIMULATED` one counts only in a project labelled `synthetic` (I-14). `PROPOSED` readings are pending; `REJECTED` and `SUPERSEDED` are excluded. |
| I-4 | **Vision, depth and companion output are never MEASURED.** Their class is at most ESTIMATED (or INFERRED if the estimator derived it from measured evidence) and their `source` says why. |
| I-5 | **Canonical units** are mm and degrees; instrument and typed values are `Magnitude.Exact` obtained by exact decimal conversion; the displayed unit and decimals are kept in `display`. |
| I-6 | **No silent accuracy.** Every estimator input has `standard > 0` and a `basis`. If any contributing term's basis is `PLACEHOLDER`, every output derived from it is labelled "uncalibrated instrument", `ModelStatus.VERIFIED` cannot be reported and no accuracy class above the roughest may be claimed until an `InstrumentCheck` replaces the placeholder (VALIDATION: no professional claim). |
| I-7 | **Vocabularies do not overlap.** `Confirmation` is per reading, feature decision or assumption; `PlanStatus` is derived plan progress; `FeatureStatus` adds analysis results (MEASURED, CONSISTENT, CONFLICTING) on top of the stored `FeatureDecision`; `ModelStatus` is global. |
| I-8 | **Rank and "determined" use MEASURED and ASSUMED evidence only.** ESTIMATED priors never count. `VERIFIED` requires: DOF 0, every active assumption's test passed or waived with a reason, every reading's redundancy number above threshold or waived, accuracy-class targets met. "Determined" is never labelled "done". |
| I-9 | **One clock.** All alignment uses `ClockStamp.bootNanos`; stamps with different `bootId` are never compared. Wall time is audit-only. |
| I-10 | **One live association per used measurement.** A measurement used in estimation has exactly one non-superseded `Association`; association edits are revisions. |
| I-11 | **Persisted geometry lives in Board or Part frames.** `World` and `Camera` frames appear only inside pose records with a `worldEpoch`; no ARCore anchor id, world pose or SDK type is persisted. |
| I-12 | **Poses carry uncertainty and source.** Every persisted `PoseEstimate` has `source` and `covariance` or `sigmaSummary`; only `USER_MANUAL` may omit both, and then `registration` quality is recorded as manual. |
| I-13 | **References are strings.** Cross-entity references use stable ids and (session, seq) pairs, never storage row ids. |
| I-14 | **Simulated data is labelled.** Any `SIMULATED` source or capture marks the project `synthetic`; an export containing such entries carries that label. |
| I-15 | **Derived never overwrites authoritative.** A `DerivedArtifact` has `producedBy` and `inputsManifestHash`; it is stale if the referenced ledger heads moved. Companion output cannot change a `Measurement`. |
| I-16 | **Repeats are explicit.** Several readings for one technique are grouped in a `ReadingGroup`; technique bias does not average down with n. |
| I-17 | **Instrument mode.** `MIN`, `MAX`, `DELTA`, `HOLD` readings are excluded from estimation unless the user declares them for a specific plan item. |
| I-18 | **HID readings are low-trust by construction.** `TimingQuality.COARSE`, confirmation default `PROPOSED`, no automatic spatial association. |
| I-19 | **Plan items are derived, decisions are stored.** `PlannedMeasurement` is reproducible from (template, ledgers, options, planner version); only `PlanDecision` entries are authoritative; `PlanItemId` is stable. |
| I-20 | **Self-contained.** The exact template JSON, `ModelIR` and calibration records used by any derived result are in the project, referenced by content hash; no result depends on an app-bundled template version. |
| I-21 | **Redaction is recorded.** A Share export that removes EXIF, serials or MAC addresses writes a `redaction` record naming what was removed (LICENSING_AND_PRIVACY §7.6). |

---

## 12. Inconsistencies found among the wave-1 documents, and their resolution

| # | Where | Inconsistency | Resolution here |
|---|---|---|---|
| X-1 | `BLUETOOTH_PROTOCOLS` §8, `MEASUREMENT_PLANNER` §4, `SPATIAL_ANNOTATIONS` §8, `FEATURE_RECOGNITION` §5 | Four vocabularies for provenance: `INSTRUMENT_READING / MANUAL_ENTRY / VISUAL_ESTIMATE / INFERRED / USER_ASSUMPTION`; `ESTIMATED / MEASURED / INFERRED / ASSUMED`; the same plus `PENDING`; lower-case `visual_estimate` etc. A single enum cannot say a MEASURED value was typed by hand. | `ValueClass` (four classes, per SYNTHESIS) is derived; `ValueSource` records origin; `Confirmation` records acceptance; `PENDING` becomes a UI state (§3). |
| X-2 | `BLUETOOTH` §8 (SI metres, radians, `BigDecimal`), `ANDROID_XR` §8 (metres, doubles), `SPATIAL_ANNOTATIONS` §8 and planner (millimetres) | Three length units and two angle units across the docs. | Stored and domain units are mm and degrees; adapters convert; `ANDROID_XR`'s `Pose3` becomes provider-internal `PoseM` and is converted to `RigidTransform` (mm) at the boundary. |
| X-3 | `BLUETOOTH` §8 | `BigDecimal` is not available in KMP `commonMain`, contradicting the module plan. | `Decimal(unscaled, scale)`; Sylvac counts times 10^exponent fit in a `Long`. |
| X-4 | `BLUETOOTH` §7 (`Capability` for instruments) and `ANDROID_XR` §8 (`Capability` enum for perception) | Same name, different meaning, both public. | Rename: `InstrumentCapability` and `PerceptionCapability`. |
| X-5 | `BLUETOOTH` §8 (`Pose` undefined), `ANDROID_XR` §8 (`Pose3` plus scalar `PoseSigma`), `INSTRUMENT_TRACKING` §8 / `CALIBRATION` §7 (covariance and ambiguity ratio) | Three pose representations; scalar sigma loses what tracking needs. | `PoseEstimate` with 6x6 covariance (upper triangle), optional scalar summary, ambiguity ratio, source, exposure stamp. |
| X-6 | `BLUETOOTH` §8 (`featureRef`, `constraintRef` inline), `MEASUREMENT_PLANNER` §5 (`actual: MeasurementId?`), `SPATIAL_ANNOTATIONS` §8 (`measurementId`, `plannedMeasurementId`) | Links stored on both sides; a reading is immutable but the planner allows reassigning a free capture after the fact. | `Association` ledger is the single source of truth; the other links are derived (§7.1). |
| X-7 | `BLUETOOTH` (`Confirmation`, 5 values), planner (`Status`, 7 values), `FEATURE_RECOGNITION` (8-state lifecycle) | `CONFIRMED` and `SUPERSEDED` appear in several with different meanings; the feature lifecycle mixes user decisions and analysis results (Measured, Consistent, Conflicting). | Per-entity vocabularies with clear derivation rules (I-7 above); only decisions are stored. |
| X-8 | `BLUETOOTH` §8 (`MeasurementType` mixes OUTSIDE_LENGTH, INSIDE_LENGTH, DIAMETER_*), planner techniques (`jaws: outside`), `INSTRUMENT_TRACKING` §6 (per-mode geometry), Sylvac min/max/delta | One enum conflates the quantity, the jaw configuration and the instrument's own mode. Instruments cannot report jaw configuration (WS-B). | Three fields: `quantity`, `contactMode` (+ `modeDeclaredBy`), `instrumentMode`. |
| X-9 | `ANDROID_XR` §8 | `SpatialPerception` exposes `HIGH_RES_IMAGE_STREAM` and `PerceptionConfig.wantHighResStream` but has no delivery channel; `PerceptionFrame.image` "may be lower resolution". Also `java.nio` types in an interface that would be KMP. | `FrameSource` interface delivered by the provider; `perception:api` is JVM-only (ARCHITECTURE §4.2). One component owns the camera per session. |
| X-10 | `BLUETOOTH` §8 (`CalibrationSnapshot` inline), `CALIBRATION` §1, §7 (five layered records) | Inline snapshot cannot represent camera, tag, mount, timing, or board calibration, and cannot be recomputed. | Versioned `CalibrationRecord` family referenced by `CalibrationRef`; instrument self-report kept separately as advisory. |
| X-11 | `BLUETOOTH` §8 (`Uncertainty` with resolution, MPE, technique, combined), planner (`expectedSigma: Uncertainty`), fusion/VALIDATION (budget with k = 2 and expanded U) | Different coverage factors and structures. | Store k = 1 standard uncertainty with a budget of terms; derive U for display; record `basis`. |
| X-12 | planner (datums A, B, C), `OBJECT_TRACKING` (board frame O; `part:<id>`), `SPATIAL_ANNOTATIONS` (`frame: "object"`) | Three names for object or datum frames; unclear which stores annotations. | `FrameRef.Board` is the stored object frame; `FrameRef.Part` is the template datum frame defined from it by `PartFrame` (user-re-established after a turn). |
| X-13 | `BLUETOOTH` §7-8 (`frameIds: List<Long>`, "SQLite table or length-prefixed binary") | Row ids assume a database; PROJECT_FORMAT uses files. | `RawFrameRef(session, seq)` strings. |
| X-14 | `LINUX_COMPANION` §1, §8 (`project.mtl` zip, `manifest.json` with role) | `.mtl` collides with the Wavefront OBJ material library extension (brief §14 lists OBJ); manifest roles unspecified. | Container extension `.metrologie`; roles enumerated in PROJECT_FORMAT §4. |
| X-15 | planner §5 | `PlannedMeasurement` embeds status and `actual` link, so it looks stateful, yet it is regenerated every replan. | Derived; `PlanDecision` and ledgers hold the state; snapshots hold provenance (§7.2). |
| X-16 | planner §11 (repeats), nothing else | No record for repeated readings or for how technique bias treats them. | `ReadingGroup`; estimator input is the group. |
| X-17 | `BLUETOOTH` §8 (`capturedMonotonicNanos`, `capturedAt`, `poseTimeOffsetMs`), `CALIBRATION` §6-7 (`TimingCalibration`), `ANDROID_XR` (`TimeNs`) | `poseTimeOffsetMs` is undefined; monotonic stamps are meaningless across reboots; camera stamps may not be BOOTTIME. | `ClockStamp(bootId, bootNanos, wall)`; `Timing.latencyUsedMs`, `alignment`, `PoseWindowStats`; `CaptureMetadata.sensorTimestampSource`. |
| X-18 | `SPATIAL_ANNOTATIONS` §8 | `valueClass: PENDING` is a UI state, not a class. | Derived at render time. |
| X-19 | `MEASUREMENT_PLANNER` §3.1 (templates are data) vs nothing on project storage | Template versions could drift between app releases and break reproducibility. | Templates are content-hashed blobs inside the project (I-20 in §11). |

---

## Recommendations

1. Implement `core:model` first with the invariants as property tests on golden projects (including a project with a deliberate placeholder uncertainty, a HID reading, a rejected reading, and a reassigned association).
2. Keep `Measurement` immutable and put every mutable relationship in the `Association` ledger; resist adding inline links later.
3. Make `PLACEHOLDER` uncertainty impossible to hide: every export header must state it (I-6). Schedule the gauge-block `InstrumentCheck` (VALIDATION P1) before any accuracy claim.
4. Rename the two `Capability` enums and the ANDROID_XR `Pose3` in the wave-1 sketches before any code copies them.
5. Store `CaptureMetadata` per photo from day one (intrinsics, OIS, focus, timestamp source). It is cheap now and impossible to reconstruct later.
6. Store the template JSON inside the project (I-20); it makes projects reproducible across app versions and companion versions.
7. Treat `ModelStatus.VERIFIED` as an earned state with a published definition (I-8); never display a single "complete" indicator.

## Open questions / unverified

- Whether `ClockStamp.bootId` can be derived reliably (a candidate is the platform boot counter setting; not verified on GrapheneOS) or must be a persisted random value regenerated when the elapsed-realtime clock goes backwards.
- Whether `Decimal(unscaled: Long, scale)` covers all instrument encodings: Sylvac int32 times 10^exponent and Digimatic 13-nibble BCD fit; the 24-bit scale variants and Bosch float32 (which is not exact decimal) need a decision: store the float's exact shortest decimal, flagged `Approx`.
- Whether `ReadingGroup` aggregation should average repeats or keep each as a correlated observation in the estimator; the planner doc does not specify (MEASUREMENT_PLANNER §11-12).
- The final form of the technique reference (`TechniqueRef`, `ContactGeometry`, `FunctionalRef`) belongs to the template DSL, which is itself a design proposal ("not a validated schema", MEASUREMENT_PLANNER §3.2).
- Whether the project should store the constraint-graph snapshot at all, or only `ModelIR`; stored snapshots help audits but cost space and can go stale.
- Free-form (non-template) geometry: `GeometricRelation` and sketch-style constraints are FUTURE and untested; the model reserves the shape but nothing exercises it.
- Whether companion-derived primitives (`primitive_fit`) should be `ESTIMATED` or `INFERRED`; this sketch says ESTIMATED unless the estimator derives them from measured evidence.
- Interplay of `exif: ExifPolicy` with Share export of originals: originals are never rewritten in place, so a stripped copy is a new blob (PROJECT_FORMAT §9).

---

## Implementation notes (`:core:model`, `:testing:fixtures`)

Status: IMPLEMENTED (unit-tested only; no device evidence). Deviations from the sketches above, recorded here so the sketch is not silently contradicted:

- **Arrays are lists.** `covariance`, camera `k` and `coeffs` are `List<Double>` (data-class equality, KMP-friendly). Covariance must have exactly 21 values (I-12).
- **MANUAL_ENTRY keeps `raw`.** Sections 6.2 and I-2 disagree about where typed text lives. Implemented: `raw` is non-null for INSTRUMENT and MANUAL_ENTRY; manual entries have no `frameRefs` and carry the typed text in `raw.rawText`. HID readings are INSTRUMENT with `rawText` and no frames.
- **`RawFrame.deviceId` is nullable**, because the PROJECT_FORMAT 8.2 line omits it (the instrument id is the directory name).
- **`UncertaintyBasis` order** is weakest to strongest (`PLACEHOLDER` < `MODEL_DEFAULT` < `USER_ASSERTED` < `DATASHEET_MPE` < `REPEATABILITY_SAMPLE` < `GAUGE_BLOCK_CHECK`), so it is comparable. `Uncertainty.isPlaceholder` also treats any term whose `source` starts with `PLACEHOLDER` as a placeholder.
- **Additions:** `PlannedMeasurement.targets` and `PlanSnapshot.templateHash` (needed to re-derive the stable `PlanItemId`, I-19); `ModelIR.accuracyTargetsMet` (I-8); concrete `RedundancySummary` and `EvidenceRef` shapes; `DerivedArtifact.inputsLedgerHeads` (staleness); `AccuracyClass` names ROUGH, HOBBY_CAD, FUNCTIONAL_PRINT, MECHANICAL_REPLACEMENT (names only, no numeric targets).
- **SPECULATIVE helper types** (`TechniqueRef`, `ContactGeometry`, `FunctionalRef`, `InstrumentRec`, `Dependency`, `ScoreBreakdown`, `Instructions`, `AlternativeStrategy`, `JigSpec`) are minimal placeholders for the unfinished template DSL. They are public because `PlannedMeasurement` exposes them; treat as unstable.
- **Not implemented:** `Photo`, `CaptureMetadata`, `DepthCapture`, `Annotation` (no consumer yet).
- **Instrument-side `Capability`** is `InstrumentCapability` (X-4), an enum used by the declarative `InstrumentProfile`; the runtime Flow-based capability interfaces belong to the driver module.
- **Unknown enum values are not coerced to `UNKNOWN`** (PROJECT_FORMAT 5.1): decoding fails. Unknown fields are ignored but **not preserved** on rewrite (5.2 rule 2). Both need a design decision before ledger folding is written.
- **Conventions chosen where the sketch is silent:** an I-17 "declaration" is a live `USER_ASSIGNED` association with a plan item plus `modeDeclaredBy == USER`; I-21 requires SHARE to name `photo.exif`, `instrument.serial`, `ble.mac` and DATA_ONLY to name `photo.exif`, `raw.frames` (a design choice, not from the source docs), and serials in a SHARE archive must look like `instrument-N`. I-1 over raw bytes is `LedgerChain.verify` and `ProjectValidator.checkAppendOnly`; on folded state it checks id reuse, revision monotonicity and raw-frame sequence gaps.
- **Wire format:** class discriminator `type` for sealed types (`FrameRef`, `FeatureGeometry`, `Constraint`, `CalibrationRecord`); ids are plain strings; `Decimal` is a string; `Quantity` is `{dimension, exact|approx}`; nulls are written explicitly. Golden tests round-trip the PROJECT_FORMAT section 13 and 8.2 examples (null and absent compare equal).
- SHA-256 is implemented in common code (`Sha256`) so hash chains need no `java.security`; checked against FIPS test vectors including one million `a`.
