# Android spatial computing for Métrologie: ARCore, Jetpack XR, Pixel 10 Pro Fold

Workstream WS-C. Research date: 2026-12-06. Source numbers `[S#]` refer to `docs/sources/WS-C.md`.

**Evidence labels:** VERIFIED (primary doc page read), DEMONSTRATED (others' benchmark/implementation), PLAUSIBLE (reasoned, untested), HYPOTHESIS, FUTURE.

**Method limits (read first).**
- Web pages were read through a summarising fetch tool, so "VERIFIED" means "stated on the primary page as summarised", not "I read the raw HTML".
- No repository was cloned and no source code was inspected. The shell tool became unusable partway through (disk full on the agent's temp volume). Repo facts (licence, commits) therefore come from GitHub web pages only, with no commit hashes.
- Nothing here was run on a Pixel 10 Pro Fold. Section 9 lists what must be verified on device.

---

## 1. Executive summary

1. **ARCore SDK is the only production path on a phone today.**
   - Latest SDK is 1.57.0 (16 Oct; year not printed on the page, inferred 2026 because 1.56.0 raised targetSdk to 37) [S2].
   - The Pixel 10 Pro Fold is on the ARCore supported list and is marked "Supports Depth API" [S1] (VERIFIED).
2. **ARCore for Jetpack XR reached stable 1.0.0 on 2026-10-21; 1.1.0-alpha02 followed on 2026-11-18 [S4] (VERIFIED).**
   - Its official positioning is Android XR devices: headsets, wired glasses, and audio/display glasses [S3][S8][S26].
   - Phone support is documented inconsistently (section 4), and the depth guide lists only headsets and wired glasses [S9].
   - It is not yet a drop-in replacement for the ARCore SDK on a phone.
3. **The Pixel 10 Pro Fold has no LiDAR or dedicated ToF depth sensor.**
   - The ARCore device list has no ToF note for any Pixel 10 row [S1].
   - Google's spec listing, seen via search snippets because the page fetch was truncated, lists a "Multi-zone LDAF (laser detect autofocus)" in the rear camera block and no ToF/LiDAR in the sensor list [S32].
   - ARCore depth on this phone is therefore depth-from-motion plus ML [S6] (VERIFIED for the method).
   - Whether ARCore consumes the LDAF is UNKNOWN. `CameraConfig.getDepthSensorUsage()` will show it (on-device item D-3).
4. **ARCore depth is not millimetre-grade and is tuned for 0.5 to 5 m.**
   - Google states best accuracy at 0.5 to 5 m, imprecise depth on low-texture surfaces, and that the user must move for valid depth [S6][S23] (VERIFIED).
   - Métrologie's objects are 10 to 300 mm and viewed from about 0.2 to 0.6 m, which is at or below the documented sweet spot.
   - I found no published millimetre-level depth error table for Pixel phones. One third-party paper reports 23 to 30 cm error on a OnePlus 6 against LiDAR in a room scene [S48] (DEMONSTRATED, weak evidence).
   - Treat ARCore depth as a coarse prior and for point-cloud visualisation. It is not a measurement source.
5. **Use ARCore for pose and tracking, but anchor annotations to a fiducial-defined object frame (details in `SPATIAL_ANNOTATIONS.md` and `OBJECT_TRACKING.md`).**
   - ARCore local anchors live only within the app instance [S21], and ARCore has no persistent local map.
   - Published VIO drift is centimetres to metres over long walks [S45], and virtual-object position error above 10 cm is reported even on the best phones [S47].
6. **ARCore is proprietary and depends on Google Play Services for AR, which the Play Store installs [S20][S19].**
   - It conflicts with the project principles of no proprietary dependency and offline-first, so it must be an optional provider behind an interface.
   - Section 8 proposes a `SpatialPerception` abstraction with three providers: ARCore (today), marker-only/CameraX (fallback), and Jetpack XR (later).

---

## 2. ARCore capabilities relevant to Métrologie

### 2.1 Version and licensing
| Item | Finding | Label |
|---|---|---|
| Latest SDK | 1.57.0 (16 Oct). 1.56.0 (04 Sep) set ARCore `targetSdkVersion` to 37 and added `AcquireDepthImageMeters` / `AcquireRawDepthImageMeters` (float metres). 1.54.0 (22 Apr) added `ArCoreNativeInterop` for Java/C++ object passing [S2] | VERIFIED (release page has no years) |
| Licence | Repo has a LICENSE file (not read). SDK use is governed by the "ARCore Additional Terms of Service". Apps must prominently disclose use of Google Play Services for AR and how it handles data [S61] | VERIFIED (terms); licence text NOT read |
| Runtime | Closed-source "Google Play Services for AR" APK, installed through the Play Store. `ArCoreApk.requestInstall()` also downloads device profile data and may need network [S20] | VERIFIED |
| Device gate | Device must have passed Google certification and have originally shipped with Google Play (Play list). Docs do not address custom ROMs [S19] | VERIFIED (silence on custom ROMs) |

### 2.2 Depth, Raw Depth, confidence
- **Depth API.**
  - It uses depth-from-motion and ML. If a hardware depth sensor such as ToF exists, it is fused in [S6].
  - Range is 0 to 65 m, with best accuracy at 0.5 to 5 m. Low-texture surfaces such as white walls are imprecise [S6][S23] (VERIFIED).
- **Raw Depth.**
  - Depth is uint16 from `acquireRawDepthImage16Bits()` and confidence is Y8 (0 to 255) from `acquireRawDepthConfidenceImage()`. Pixels with no estimate have confidence 0 [S7].
  - Raw is more accurate than smoothed depth but sparse. Compute cost is about half that of full depth [S7].
  - It works on all Depth-API devices, with or without a hardware sensor [S7].
  - Not every frame carries a new depth image, so compare timestamps [S7] (VERIFIED).
- **Float metres.** SDK 1.56.0 added `AcquireDepthImageMeters` and `AcquireRawDepthImageMeters` [S2] (VERIFIED). Use these rather than manual uint16-to-mm conversion.
- **Not found in the docs I read:** depth image resolution, update rate, per-pixel error. Treat these as unknown until measured (D-4).
- **Config.** `Config.DepthMode` (check `Session.isDepthModeSupported()`) [S10]. The Jetpack XR equivalent is `DepthEstimationMode` {DISABLED, RAW_ONLY, SMOOTH_ONLY, SMOOTH_AND_RAW}, with an XR runtime permission `SCENE_UNDERSTANDING_FINE` [S9].

### 2.3 Camera intrinsics and extrinsics
- `Camera.getImageIntrinsics()` returns unrotated intrinsics for the CPU image. `getTextureIntrinsics()` does the same for the GPU texture [S16].
- `CameraIntrinsics` gives focal length {fx, fy} in pixels, principal point {cx, cy}, and image dimensions. It may change every `Session.update()` [S17] (VERIFIED).
- **No lens distortion is documented on that page [S17]** (VERIFIED absence on the page). For mm-level fiducial PnP, either:
  - use Camera2 `LENS_DISTORTION` and `DISTORTION_CORRECTION_MODE` data where available [S28], or
  - calibrate once with a ChArUco board.
  - Open question D-5: does ARCore's CPU image come distortion-corrected?
- `Camera.getPose()` is the physical camera pose in world space. `getDisplayOrientedPose()` is the render camera [S16].
  - There is **no true extrinsics or physical-camera-ID query** on the Camera page.
  - `CameraConfig.getCameraId()` matches Camera2 `CameraManager` IDs [S18], so the logical camera ID is obtainable.
  - Which physical lens (wide, ultrawide, tele) ARCore binds to is not exposed in the docs I read (D-6).
- Intrinsics expressed in pixels convert to mm with `SENSOR_INFO_PHYSICAL_SIZE` and `SENSOR_INFO_PIXEL_ARRAY_SIZE` [S17].

### 2.4 Config options (Java) [S10]
`DepthMode`, `FocusMode`, `UpdateMode`, `PlaneFindingMode`, `InstantPlacementMode`, `AugmentedImageDatabase`, `CloudAnchorMode`, `GeospatialMode`, `LightEstimationMode`, `ImageStabilizationMode` (EIS), `StreetscapeGeometryMode`, `SemanticMode`, `AugmentedFaceMode`, `FlashMode`, `TextureUpdateMode` (VERIFIED).
- **Focus:** most devices default to fixed focus. Fixed focus is better for tracking, but autofocus is needed when nearby objects must be sharp [S11].
  - This matters for Métrologie: close-up marker detection at 20 to 40 cm may need autofocus.
  - It is unclear whether autofocus degrades ARCore tracking on the Pixel (D-7).
- **Minimum config for Métrologie:** planes (horizontal only, for the table), depth (raw), `UpdateMode.LATEST_CAMERA_IMAGE`. Disable every cloud-bearing feature (`CloudAnchorMode`, `GeospatialMode`, `StreetscapeGeometryMode`, `SemanticMode`).
  - Google advises disabling unused features for thermal and battery reasons [S13].

### 2.5 Camera configs, FPS, CPU image
- A `CameraConfig` has camera ID, depth-sensor usage, facing, FPS range, CPU image size, GPU texture size, and stereo usage [S11][S18].
- `CameraConfigFilter` can target 30 fps and 60 fps. Without a filter, ARCore prefers 60 fps configs on devices that support them, and prefers depth-sensor configs when a sensor exists [S11]. Frame rate drops in low light [S18].
- **No high-resolution CPU-image figure is documented.**
  - The default is a 640x480 YUV CPU stream plus a roughly 1920x1080 GPU stream, per the Shared Camera page (VERIFIED) [S12].
  - Exact supported CPU sizes on the Pixel 10 Pro Fold must be enumerated on device (D-1).
  - This is a design driver. AprilTag/ChArUco detection at 640x480 and 0.4 m gives poor corner precision (PLAUSIBLE).
- **Shared Camera (Java only in the docs I read).**
  - It lets the app and ARCore share a Camera2 device. The session is created with `Session.Feature.SHARED_CAMERA` and the capture session uses `TEMPLATE_RECORD` [S12].
  - You can add app surfaces such as an `ImageReader` for extra YUV or JPEG streams.
  - Google says high-end phones can typically support two YUV CPU streams, one GPU stream, and one occasional high-res JPEG still. The page states exact concurrency limits are not documented [S12] (VERIFIED).
  - This is the documented route for a higher-resolution marker-detection stream alongside ARCore. It must be tested on the Pixel (D-2).
- **CameraX alongside ARCore.** I found no documented way. ARCore owns the camera, and Shared Camera is the sanctioned sharing mechanism. CameraX cannot open the same camera concurrently (PLAUSIBLE, standard Camera2 exclusivity).

### 2.6 Anchors, Augmented Images, Instant Placement, cloud features
| Feature | Finding | Implication | Label |
|---|---|---|---|
| Local anchors | Stored in the app, valid only for that app instance. Objects can drift as ARCore refines its model. Keep content within 8 m of its anchor. Reuse anchors for nearby objects; detach unused anchors [S21] | No persistence. Anchors are a per-session cache only | VERIFIED |
| Augmented Images | Up to 20 tracked images at once. Reference images at least 300x300 px, quality score at least 75 (arcoreimg). Moving images supported. Providing a physical size improves tracking. Database up to 1,000 images, one active. CPU use rises [S13] | A printed reference board can be an ARCore-native fiducial for coarse registration. Pose accuracy is not documented, so do not use it for mm work | VERIFIED; accuracy unknown |
| Instant Placement | Uses a developer-supplied approximate distance, then upgrades to FULL_TRACKING when depth is available. Objects visibly scale on the switch. No accuracy figures [S22] | Not useful for measurement | VERIFIED |
| Cloud Anchors | Needs a working internet connection. ARCore uploads a 3D feature map to Google's ARCore API endpoint [S14] | Violates the offline-first rule. Do not use | VERIFIED |
| Geospatial / VPS | Google VPS matches camera views against Street View derived models. Outdoor, location-based. Indoor behaviour unclear [S15] | Irrelevant to bench-top metrology. Do not use | VERIFIED |
| Hit testing / planes | Standard ARCore. Plane detection is on by default [S10] | Use horizontal plane only to get a table height prior | VERIFIED |

### 2.7 Drift and tracking accuracy in the literature
- **Kim et al., Sensors 2022 [S45] (DEMONSTRATED).**
  - Device and version: LG V60, ARCore 1.29, Android 10.
  - Final drift error (FDE) for ARCore: 0.12 m over 145 m (corridor), 0.09 m over 84 m (hallway), 3.98 m over 114 m (stairs), 0.07 m over 514 m (outdoor campus), 1.14 m over 446 m (parking lot, dim), 140 m over 3.05 km (vehicle).
  - Authors conclude ARCore is accurate but second to ARKit. It diverged under fast motion or poor lighting, and its corridor trajectory did not match the floor plan well.
- **ADVIO [S46] (search snippet only).** ARCore used visual loop closure more aggressively than ARKit, producing "jumps" in tracks. For anchored overlays this matters more than average drift.
- **Scargill et al., 2022 [S47] (VERIFIED abstract).** Position errors above 10 cm for virtual objects, even on the best smartphones, across six user actions and five phones. Separate search-engine text quoted 3.4 cm (ARCore 1.23, Nokia 7.1) against 25.1 cm (ARKit, iPhone 11). I could not confirm those figures on the page (UNVERIFIED).
- **Consequence for Métrologie (PLAUSIBLE).**
  - Room-scale walking drift (centimetres to decimetres) is too large for a mm-scale overlay.
  - Over the short, slow orbit of a bench object the relative drift is likely small, but loop-closure jumps can displace anchors by cm.
  - No published ARCore-on-Pixel orbit-scale numbers were found, so measure them (OBJECT_TRACKING experiment E7-A).

---

## 3. Pixel 10 Pro Fold specifics

| Item | Finding | Source / label |
|---|---|---|
| ARCore | Listed, "Supports Depth API". Same for Pixel 10, 10 Pro, 10 Pro XL, 10a | [S1] VERIFIED |
| Depth ecosystem | "As of November 2026, over 85% of active devices support the Depth API" | [S19] VERIFIED |
| SoC | Google Tensor G5 on TSMC 3 nm (stated for the Pixel 10 family). GPU PowerVR DXT-48-1536. RAM 16 GB on the Pro Fold per Google store snippet | [S31][S33][S32]; Pro Fold GPU/RAM from a Geekbench leak report and search snippets (MEDIUM) |
| Rear cameras | 48 MP wide (Quad PD), 10.5 MP ultrawide (Dual PD, AF, f/2.2, 127 deg), 10.8 MP 5x telephoto (Dual PD, OIS, f/3.1, 23 deg) | [S32] search snippets of regional store pages (MEDIUM) |
| Inner / cover camera | Inner 10 MP Dual PD f/2.2 87 deg. Cover camera spec NOT found | [S32] |
| Sensors | Proximity, ambient light, accelerometer, gyrometer, magnetometer, barometer, Hall effect. Multi-zone LDAF listed with the rear cameras. No ToF or LiDAR listed. Bluetooth 6 and UWB chip listed | [S32] search snippets (MEDIUM) |
| TPU | Tensor G5 TPU exists. No Métrologie-relevant developer API was researched. NNAPI/LiteRT delegate behaviour on G5 is UNVERIFIED | open |
| Thermals | No sustained-load review of the Pro Fold found. Reviews of the Pixel 10 Pro and Pro XL report CPU settling to about 61% of peak after about 2 min in one 15-min test, and 85.6% stability in 3DMark Wild Life Stress (HotHardware) | [S33] third-party reviews; LOW-MEDIUM. Pro Fold not measured |

**Interpretation.**
- The cameras give a 48 MP main sensor with Quad PD. ARCore will still deliver a modest CPU stream unless you use Shared Camera.
- The 5x telephoto is attractive for close-up pose and marker work but has a minimum focus distance that must be measured. It is not obviously exposed to ARCore (D-6).
- A bench session runs the camera, ARCore, a depth computation, a BLE link, and Compose rendering. Sustained-load behaviour is the largest unknown (D-8).

### Folded vs unfolded posture
- On foldables, a logical camera may switch between physical cameras as fold state changes [S29]. The docs say to watch `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID`, re-read `SENSOR_ORIENTATION` and `LENS_FACING`, and not cache camera characteristics. They recommend CameraX unless low-level control is needed [S29] (VERIFIED).
- The sensor-orientation hazard applies to inner/cover **front** cameras. The rear camera is the one ARCore uses for Métrologie.
- Fold/unfold changes window size and triggers a configuration change. If the activity recreates, the ARCore session pauses and resumes, and **world-frame tracking restarts** (PLAUSIBLE; verify, D-9). Mitigation: handle `configChanges` yourself, or re-register the object frame after resume using the fiducial board.
- `FoldingFeature` exposes state (FLAT, HALF_OPENED), orientation, and bounds, but not the hinge angle [S30] (VERIFIED).
  - Tabletop posture (half-open, horizontal hinge) is a useful hands-free mode: the phone can stand while the user uses both hands on a caliper. The Google camera codelab shows the viewfinder above the fold and controls below [S30].
  - Whether ARCore keeps tracking when the phone is in half-open posture on a table is untested. IMU orientation changes, but ARCore handles any pose.
- **Recommendation:** use the rear camera and keep the device unfolded for guidance. Test tabletop posture as a "phone stand" mode.

---

## 4. Jetpack XR SDK and ARCore for Jetpack XR (status 2026-12-06)

| Library | Latest stable | Latest pre-release | Target devices | Label |
|---|---|---|---|---|
| ARCore for Jetpack XR (`androidx.xr.arcore:arcore`) | 1.0.0 (2026-10-21) | 1.1.0-alpha02 (2026-11-18) | XR headsets, wired glasses, audio/display glasses. Phone support unclear | VERIFIED [S4] |
| Jetpack SceneCore | 1.0.0 | 1.1.0-alpha02 (2026-11-18) | XR headsets and wired glasses | VERIFIED [S5] |
| Compose for XR, Material for XR, Glimmer, Projected | Release notes linked; "Developer Preview" banner still on the SDK landing page | | headsets, glasses | VERIFIED [S3] |

**Contradictions to note.**
- The SDK landing page still says the libraries "are part of the Android XR Developer Preview" and shows a warning that ARCore for Jetpack XR "currently only supports Android XR" [S3].
- The ARCore for Jetpack XR release notes announce 1.0.0 as stable and, in alpha08 (2025-11-19), say it "now supports devices where Google Play Services for AR is available" [S4].
- The user guide says a session can be created "on either an Android XR device, or on a supported ARCore device" [S8].
- Its `SessionCreateResult` has an `ApkRequired` case [S25].
- Net: phone support exists in some form, but the feature set on phones is undocumented in what I read. The depth guide lists only headsets and wired glasses [S9].
- Treat "ARCore for Jetpack XR on a Pixel" as a probe to run (D-10), not a plan.

**API surface relevant to Métrologie.**
- Stable 1.0.0 covers motion tracking, persistent anchors, hit testing, planes with semantic labels, and Geospatial poses [S4].
- The XR depth map API (`Depth.left/right/mono`, raw/smooth plus confidence, metres) exists [S9], but the supported device types are headsets and wired glasses.
- `AugmentedImage` was added in alpha14 and `QrCode` in alpha15 [S4].
- **`SpatialAnnotation` (1.1.0-alpha01/02, experimental)** is a new API for "tracking arbitrary bounded 3D quadrilateral geometries (`Quad`) targeted at physical real-world spatial environments", configured from camera image buffers [S4][S24]. It is `@ExperimentalSpatialAnnotationsApi`. Its purpose and device scope are not explained in the page I read.
  - It is potentially relevant to tracking a printed fiducial or a planar target, but FUTURE and unproven.
- I did **not** find, in the pages read, a Jetpack XR API for raw camera frames or camera intrinsics on phones. UNVERIFIED absence. Métrologie needs the CPU image and the intrinsics for fiducial PnP, so the Jetpack XR path may force a separate camera path (D-10).

**OpenXR on Android.** Android XR supports OpenXR 1.1 plus vendor extensions on headsets and wired glasses [S27]. It lists planes, anchors, anchor persistence, depth textures, scene meshing, object tracking, and image/marker tracking (AprilTag and ArUco markers explicitly) and QR tracking [S27].
- This confirms the **future** XR runtime offers marker tracking natively.
- No evidence that phones expose an OpenXR runtime (PLAUSIBLE: none).
- Unity/Unreal/Godot are the documented engines.

**Device availability.** Samsung Galaxy XR (the first Android XR headset) launched 2025-10-22, US and Korea [S60] (VERIFIED). A statement of Android XR glasses availability by Dec 2026 was not found [S26 describes types, not dates].

---

## 5. SceneCore, Filament, SceneView, Compose, NDK

| Component | Status | Fit for Métrologie |
|---|---|---|
| SceneCore (Jetpack) | 1.0.0 stable; XR devices [S5] | FUTURE. Provides anchors, panels, glTF, and spatial audio on headsets and glasses. Not applicable to a phone viewfinder today |
| Filament | v1.81.1 on 04 Dec (latest), v1.81.0 on 17 Nov. Android AAR artifacts. Active [S44]. Licence not stated on the releases page (Apache-2.0 from my prior knowledge, UNVERIFIED here) | Good 3D renderer for CAD preview and depth-tested annotation passes. Needs custom code for AR camera background |
| SceneView (`io.github.sceneview`) | v4.79.0 (2026-12-02), v4.78.0 and v4.77.0 (2026-11-30). Apache-2.0. Android marked Stable; iOS/Flutter/RN end-of-life at 4.68.0. About 1.4k stars. Wraps Filament + ARCore with `ARSceneView {}` composables. Single named maintainer [S43] | Candidate for a quick prototype. Bus factor is a risk. Both Filament and ARCore dependencies stay behind my abstraction |
| Compose | Native | Draw 2D dimension overlays with `Canvas` over `AndroidView`/GL surface. See `SPATIAL_ANNOTATIONS.md` |
| NDK | ARCore C API exists. Release notes mention native interop [S2] | Needed only if OpenCV/AprilTag run native. Kotlin plus OpenCV Android is enough for the prototype |

---

## 6. Which capabilities exist where

| Capability | Conventional Android phone (ARCore SDK) | Android XR headset / glasses |
|---|---|---|
| 6DoF tracking | Yes (VIO) [S19] | Yes (OpenXR / Jetpack XR) [S27] |
| Planes, hit test, local anchors | Yes [S21] | Yes (+ persistence) [S4][S27] |
| Persistent anchors across sessions | No local persistence; Cloud Anchors only | Yes (anchor persistence) [S4][S27] |
| Depth | Depth-from-motion + ML; Raw + confidence [S6][S7] | Depth maps via Jetpack XR / OpenXR depth textures [S9][S27] |
| Camera frames to app | CPU YUV image + intrinsics via ARCore; Shared Camera for Camera2 | Not established for XR in the pages read |
| Marker/image tracking | Augmented Images (20 images) [S13] | OpenXR image + AprilTag/ArUco marker tracking [S27] |
| Object tracking | None native | OpenXR "object tracking" (mouse, keyboard, physical objects) [S27] |
| Scene mesh | No | Yes (scene meshing) [S27] |

---

## 7. Pixel + GrapheneOS + Bluetooth concurrency (summary)
- Details on GrapheneOS are in `GRAPHENEOS_COMPATIBILITY.md`.
- Camera and BLE use separate subsystems, and I found no documented conflict (PLAUSIBLE).
- Android 12+ BLE requires `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` ("Nearby devices"). A foreground service of the appropriate types is needed to keep BLE alive in the background (standard Android, not re-researched here).
- Thermals and CPU contention under camera + ARCore + CV + BLE are unmeasured (D-8).

---

## 8. Proposed `SpatialPerception` abstraction

**Goals.**
- One interface for the phone ARCore SDK, an ARCore-free fallback, and a future Jetpack XR / OpenXR provider.
- Metric provenance and uncertainty are first-class, matching the project rule to distinguish estimates from readings.
- No ARCore types leak above the interface.

```kotlin
// ---- Geometry and time (double precision, metres, right-handed; world frame is +Y up when gravity is known)
@JvmInline value class TimeNs(val ns: Long)            // monotonic sensor clock (CLOCK_BOOTTIME), never wall time

data class Pose3(val tx: Double, val ty: Double, val tz: Double,
                 val qx: Double, val qy: Double, val qz: Double, val qw: Double)

enum class PoseSource { VIO, MARKER_PNP, FUSED, IMU_ONLY }

data class PoseEstimate(
    val pose: Pose3,                  // T_parent_child; the frame names are in the carrying type
    val source: PoseSource,
    val sigma: PoseSigma? = null      // 1-sigma translation (m) and rotation (rad), null if unknown
)
data class PoseSigma(val trans: Double, val rot: Double)

// ---- Camera model (per frame; ARCore may change it each update; fold state can change the physical camera)
data class CameraModel(
    val width: Int, val height: Int,
    val fx: Double, val fy: Double, val cx: Double, val cy: Double,
    val distortion: DoubleArray? = null,           // null = undistorted or unknown
    val distortionKnown: Boolean,                  // false = intrinsics from the provider, not calibrated
    val sensorOrientationDeg: Int,
    val cameraId: String,                          // logical id
    val activePhysicalId: String? = null
)

// ---- Frame payloads
enum class TrackingState { TRACKING, LIMITED, LOST, STOPPED }
enum class LimitedReason { NONE, INSUFFICIENT_LIGHT, EXCESSIVE_MOTION, INSUFFICIENT_FEATURES, RELOCALIZING, UNKNOWN }

class CameraImage(val timestamp: TimeNs, val width: Int, val height: Int,
                  val yPlane: java.nio.ByteBuffer, val rowStride: Int,
                  val uPlane: java.nio.ByteBuffer? = null, val vPlane: java.nio.ByteBuffer? = null,
                  val release: () -> Unit)       // MUST be closed: ARCore/CameraX images are pooled

class DepthFrame(val timestamp: TimeNs, val width: Int, val height: Int,
                 val metres: java.nio.FloatBuffer,       // NaN where no estimate
                 val confidence: java.nio.ByteBuffer?,   // 0..255, null if provider has none
                 val model: CameraModel,                 // depth has its own intrinsics
                 val kind: DepthKind, val release: () -> Unit)
enum class DepthKind { RAW, SMOOTH, HARDWARE_TOF }

data class PerceptionFrame(
    val timestamp: TimeNs,
    val tracking: TrackingState, val limitedReason: LimitedReason,
    val worldFromCamera: PoseEstimate?,        // null while not tracking
    val camera: CameraModel,
    val image: CameraImage?,                    // may be lower resolution than a high-res stream
    val depth: DepthFrame?
)

// ---- Capabilities: callers branch on these, never on provider type
enum class Capability {
    METRIC_SCALE, GRAVITY_ALIGNED_WORLD, CPU_IMAGE, HIGH_RES_IMAGE_STREAM, DEPTH_RAW, DEPTH_SMOOTH,
    PLANE_DETECTION, HIT_TEST, LOCAL_ANCHORS, PERSISTENT_ANCHORS, IMAGE_TARGETS, MARKER_TRACKING,
    CAMERA_INTRINSICS, LENS_DISTORTION, NETWORK_REQUIRED /* true => violates offline-first */
}
data class Capabilities(val supported: Set<Capability>, val providerName: String, val providerVersion: String)

// ---- Anchors (world-frame cache; the project format stores object-frame annotations, not these)
interface SpatialAnchor { val id: String; val state: StateFlow<AnchorState>; fun detach() }
data class AnchorState(val tracking: TrackingState, val worldFromAnchor: Pose3?)

// ---- Session
interface SpatialPerception : AutoCloseable {
    val capabilities: Capabilities
    val frames: Flow<PerceptionFrame>                       // hot, conflated, newest-wins
    val trackingState: StateFlow<TrackingState>
    suspend fun start(config: PerceptionConfig): StartResult   // StartResult: Ok | NeedsInstall | Unsupported | PermissionDenied | Error
    suspend fun pause(); suspend fun resume()                  // pause may reset the world frame; callers must re-register
    fun createAnchor(worldFromAnchor: Pose3): SpatialAnchor?   // null if LOCAL_ANCHORS unsupported
    fun hitTest(xPx: Float, yPx: Float, frame: PerceptionFrame): List<HitResult>
    /** Epoch increments whenever the provider's world frame is re-initialised (pause/resume, tracking loss, fold change). */
    val worldEpoch: StateFlow<Long>
}
data class PerceptionConfig(
    val wantDepth: DepthKind? = DepthKind.RAW,
    val wantHighResStream: Boolean = true,
    val targetFps: Int = 30,
    val allowNetwork: Boolean = false,       // ARCore provider must disable every cloud feature when false
    val imageTargets: List<ImageTarget> = emptyList()
)

// ---- Object-relative layer built ON TOP of any SpatialPerception (see OBJECT_TRACKING.md)
interface ObjectFrameTracker {
    val objectFromCamera: Flow<PoseEstimate?>      // from fiducial board PnP, fused with worldFromCamera
    val registrationState: StateFlow<Registration> // UNREGISTERED | ACQUIRING | REGISTERED(quality) | LOST | OBJECT_MOVED
    suspend fun register(board: BoardSpec): RegistrationResult
}
```

**Providers.**
1. `ArCoreSdkPerception` (today). Wraps `com.google.ar:core`. Requires Play Services for AR. Reports `NETWORK_REQUIRED` only if the app enables cloud features. Maps `Frame`, `Camera.getImageIntrinsics`, `acquireCameraImage`, `acquireRawDepthImageMeters` (since 1.56.0 [S2]), and the confidence image. Optionally uses Shared Camera for a high-res stream (D-2).
2. `MarkerOnlyPerception` (ARCore-free). CameraX `ImageAnalysis`, `SensorManager` IMU, optional OpenCV. Reports `METRIC_SCALE` only while a board of known size is visible. No depth, no planes, no world frame beyond the board (see `GRAPHENEOS_COMPATIBILITY.md` section 6).
3. `JetpackXrPerception` (FUTURE). Wraps `androidx.xr.arcore`. Maps anchors, planes, depth, and marker/QR/AugmentedImage to the same types.

**Design rules.**
- Poses carry `source` and `sigma`, so the data model can store provenance.
- `worldEpoch` makes world-frame resets explicit. Anything stored in the world frame is invalid after a bump, so annotations belong in the object frame.
- Images and depth buffers are released explicitly, because ARCore/CameraX images are pooled.
- Capabilities, not provider type checks, drive UI. If `CAMERA_INTRINSICS` is absent, calibrated intrinsics from `CALIBRATION.md` are used.

---

## 9. On-device verification list (Pixel 10 Pro Fold)
| ID | Question | Method | Pass criterion |
|---|---|---|---|
| D-1 | Which CPU image and GPU texture sizes and FPS does ARCore offer? | Log `getSupportedCameraConfigs()` for the rear camera, with and without filters | At least one config with CPU image of 1920x1080 or more, or confirm only 640x480 |
| D-2 | Can Shared Camera deliver an extra high-res YUV stream while tracking stays stable? | ARCore sample plus an `ImageReader` surface at 1080p or 4K | Tracking holds, 30 fps sustained for 5 min |
| D-3 | `getDepthSensorUsage()` and whether LDAF is used | Log configs | Documented result |
| D-4 | Depth image size, rate, and error at 0.2 to 0.6 m on a known object | Raw depth over a calibrated step block, confidence-gated | Report RMS error in mm vs caliper ground truth |
| D-5 | Is the CPU image distortion-corrected, and what are real intrinsics? | ChArUco calibration of the ARCore CPU image vs reported intrinsics | Reprojection residual below 0.5 px |
| D-6 | Which physical lens does ARCore use? Is tele/ultrawide reachable via Camera2 physical IDs? | `getPhysicalCameraIds()` and `CameraConfig.getCameraId()` | Documented |
| D-7 | Does autofocus break tracking? | Run with `FocusMode.AUTO` vs `FIXED`, close range | No tracking loss in 10 orbits |
| D-8 | Sustained 15-min thermal and FPS behaviour with ARCore, depth, CV, BLE | Thermal API, `dumpsys thermalservice` | FPS at least 24 and no emergency throttle |
| D-9 | What does fold/unfold do to an active ARCore session? | Fold/unfold and half-open tests | Session survives or is recreated cleanly with `worldEpoch` bump |
| D-10 | Does ARCore for Jetpack XR 1.0.0 create a Session on the phone? Which features? | `Session.create(context)` and the result type | Record result and features |

---

## Recommendations
1. Use the ARCore SDK (not Jetpack XR) for the phone provider behind `SpatialPerception`. Pin to the current 1.57.0 line and keep every cloud feature disabled.
2. Build the Jetpack XR provider only after D-10 shows phone support with camera-image access, or when an Android XR device is in hand.
3. Do not rely on ARCore depth for measurement. Use it for point-cloud visualisation, coarse occlusion cues, and plane priors. Metrology must come from calipers, fiducial geometry, and fitted primitives.
4. Plan for a high-resolution CPU stream. Test Shared Camera first (D-2). If it fails, the fallback is the CameraX path with its own marker tracking, which gives up ARCore world tracking.
5. Store annotations in an object frame defined by a fiducial board. Treat ARCore world anchors as a short-lived cache keyed to `worldEpoch`.
6. Keep SceneView/Filament as optional rendering helpers. Do not let them own the data model.
7. Use tabletop posture as a "phone stand" mode, subject to D-9.

## Open questions / unverified
- Whether ARCore uses the Pixel 10 Pro Fold LDAF (D-3). Depth image resolution and error (D-4). Real CPU image sizes (D-1).
- Whether the Google store specs for the Pro Fold are as seen in search snippets, because the page fetch truncated. Cover camera spec not found.
- Whether ARCore for Jetpack XR provides camera frames and intrinsics on phones (D-10).
- Purpose and device scope of `SpatialAnnotation` (experimental, alpha).
- Filament licence on its release page not displayed; Apache-2.0 from memory only.
- Tensor G5 TPU access for the feature-recognition workstream, and Pro Fold sustained thermals.
- Exact ARCore SDK release years. The page prints day and month only.
