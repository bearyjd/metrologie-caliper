# Object-relative tracking: coordinate frames, registration, movement detection

Workstream WS-C. Research date: 2026-12-06. `[S#]` refers to `docs/sources/WS-C.md`. See also `SPATIAL_ANNOTATIONS.md` (rendering, error budget) and `ANDROID_XR.md` (`SpatialPerception`, `ObjectFrameTracker`).

**Labels:** VERIFIED, DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE.
**Method limits:** no on-device tests, no source inspection. Instrument-pose tracking (a marker on the caliper itself) belongs to another workstream. This document covers only the **object** frame.

---

## 1. Problem statement
- The user walks around a stationary object. Annotations (planned dimension lines, feature highlights, completed readings) must remain attached to physical features (brief section 8).
- ARCore gives a world frame that restarts on pause/resume and has no persistent local map (VERIFIED: local anchors valid only for the app instance [S21]). Drift is cm-level on walks [S45][S47].
- So the product needs an **object frame O** that is (a) physical, (b) re-acquirable, (c) metric, (d) independent of any one tracking provider.

## 2. Choosing the object-frame reference

| Option | Re-acquirable? | Metric scale | Accuracy (published or expected) | Cost / limits | Verdict |
|---|---|---|---|---|---|
| ARCore world anchor | No (app-instance only) [S21] | Yes (VIO) | cm-level over time [S45][S47] | No setup | Cache only |
| ARCore Augmented Image (printed reference image) | Yes, within a session; tracks moving images; up to 20 images [S13] | Yes if physical size given | **Not documented** | Needs image quality score at least 75, size at least 300x300 px, CPU cost [S13] | Coarse acquisition, relocaliser |
| AprilTag / ArUco single tag | Yes | Yes (printed size) | Benchmarks report AprilTag about 2.9 mm / 0.03 deg and ArUco about 8 to 10 mm / 0.08 to 0.25 deg (benchmark data) [S57]; drone study 12 to 16 mm median [S57] | Tag must be fully visible; yaw sensitivity [S58] | Fallback |
| **Multi-tag board or ChArUco plate around the object** | Yes | Yes | Better than a single tag because many corners constrain the pose (PLAUSIBLE; must be measured, E7-B) | Printing flatness and pitch must be checked; footprint on the table | **Primary** |
| Natural features / object model (no marker) | Needs a stored map | Needs scale | Unknown | Texture dependent | FUTURE |
| Jetpack XR / OpenXR object & marker tracking | Persistent anchors and marker tracking on XR devices [S4][S27] | Yes | Not documented | Not on phones | FUTURE |

**Decision:** a printed multi-tag board (AprilTag family; ChArUco as an alternative for calibration) is the object-frame datum. The brief independently asks for printable fiducials (section 2, section 13).

## 3. Fiducial board design guidance (PLAUSIBLE unless cited)
- **Layout:** tags around the perimeter of a "picture frame" or a ring, leaving the centre free for the object. This reduces occlusion by the object, hands, and caliper. Aim for at least 3 tags visible from any bench-top viewing azimuth.
- **Size:** big enough that corners are measured with sub-pixel precision at 0.3 to 0.6 m (tag corner spacing of several hundred pixels at the CPU image resolution). The 640x480 default ARCore CPU image [S12] is likely too small, so D-1/D-2 in `ANDROID_XR.md` decide the architecture.
- **Detection:** AprilTag C library is BSD-2-Clause (licence file read) [S56], with `estimate_tag_pose` and the note that OpenCV `solvePnP` with `SOLVEPNP_IPPE_SQUARE` is an alternative [S56]. OpenCV ArUco also provides board/ChArUco pose. The licensing workstream owns the OpenCV licence check.
- **Pose solution:** use all tag corners jointly (board PnP) with RANSAC for outlier tags, then Levenberg-Marquardt refinement. Weight by corner quality and viewing angle (yaw about the camera vertical axis is a dominant error source [S58]).
- **Datum validation:** print scale errors are systematic. Measure the printed tag pitch with the caliper once and store `boardSpec.measuredPitch` with uncertainty. This uses the product's own instrument to calibrate its reference.
- **Distortion:** Camera2 exposes `LENS_DISTORTION` and distortion-correction modes [S28]. ARCore's intrinsics page documents focal length and principal point only [S17]. Use a calibrated model from `CALIBRATION.md`, or verify the CPU image is already corrected (D-5).
- **Material:** matte, flat (rigid backing, not curled paper). Glare breaks detection.
- **Object fixing:** the datum is only useful if the object and board do not move relative to each other. See section 5.

## 4. Fusing marker pose with ARCore pose

State to estimate: T_W_O (object pose in the current ARCore world epoch). Measurements:
- ARCore: T_W_C(t) every frame while TRACKING [S16].
- Marker: T_C_O(t) when the board is detected.
- Observation: T_W_O = T_W_C(t) * T_C_O(t).

**Estimator (PLAUSIBLE):**
1. Initialise on the first N (about 10) consistent observations in a new epoch.
2. Maintain a smoothed T_W_O with covariance from marker reprojection residual, tag count, and viewing angle. A robust (Huber or Mahalanobis-gated) update rejects single bad frames.
3. Rendering ladder (from `SPATIAL_ANNOTATIONS.md` section 2.1): fresh marker, else bridged T_C_W * T_W_O, else freeze/ghost.
4. Time alignment: the marker image and the ARCore pose must come from the same sensor timestamp. With ARCore's own CPU image this is guaranteed by the `Frame`. With a Shared Camera secondary stream [S12] the timestamps must be matched explicitly (D-2).
5. On `worldEpoch` bump, discard T_W_O and re-acquire. Annotations are unaffected because they live in O.

**Why not just use the marker pose every frame?** It is preferable when visible. ARCore bridges dropouts, smooths jitter, and supplies gravity direction and a plane prior. Without ARCore (marker-only mode), bridging falls back to short gyro-integrated rotation and a freeze/ghost UX.

## 5. Object movement and rotation

There are three physical situations.

| Case | Setup | Effect of motion | Handling |
|---|---|---|---|
| M1. Object rigid with board | Clamped in a fixture, glued to a plate, or placed on a turntable fixed to the board | Object and board move together, so T_C_O is unchanged. World bridging (T_W_O) changes | **No special handling.** Pose from PnP stays right. The world estimate resets quickly. This is why the datum should be the board plus a rigid fixture |
| M2. Object loose on the board, intentionally rotated (turn over, reposition) | User turns the object to reach another face | The object changes relative to O | Treat as a **re-registration event**: prompt, or auto-detect (below), then rebind annotations to a new object sub-frame |
| M3. Object bumped accidentally | Accidental shift mid-measurement | Annotations are now wrong by an unknown offset | **Detect** and warn. This is a safety issue for the data, not only for the UI |

**Detection of M2/M3 (all PLAUSIBLE, to be tested in E7-C):**
1. **Locating geometry (deterministic, recommended).** Print L-shaped stops or a 3-2-1 corner jig on the board (see `PRINTABLE_FIXTURES.md`). Registration assumes the part is resting against them. Light pressure or contact marks make accidental movement obvious to the user, but it does not detect it automatically.
2. **Appearance consistency.** At registration, store image patches or ORB-type keypoints of the object's visible faces, expressed in O. During the session, project them with the current T_C_O and compare against the live image (photometric or inlier ratio). A drop below threshold raises "object may have moved". Cost: moderate. Failure mode: textureless or specular parts give no signal (common for metal parts).
3. **Silhouette or depth consistency.** Compare the proxy model's silhouette against edge/segmentation evidence, or compare raw depth (confidence gated) against the proxy. Depth at this scale is coarse (see `SPATIAL_ANNOTATIONS.md` section 4), so use only for gross displacement of more than a few mm (HYPOTHESIS).
4. **Instrument consistency (cheap and deterministic).** When a caliper reading arrives, compare it with the model-predicted dimension and its tolerance. A large discrepancy at an associated feature suggests wrong association, wrong model, or movement, and triggers a prompt. This reuses the measurement-planner's constraint check.
5. **User confirmation** ("I moved the part") as a first-class gesture and as the default for turning the object.

**Rotation by design (M2):** model the part as a rigid body with its own frame P and an object-to-part transform that the user re-establishes after a turn (select a known face and edge). The annotation record stores its frame (`board` or `part:<id>`). Do not attempt to track arbitrary 6DoF motion of an untextured part in the MVP.

## 6. Tracking-quality signals to expose
- `Camera.getTrackingState()` and `getTrackingFailureReason()` (documented as available; the reason enum was not listed on the page read) [S16].
- Marker detection: tag count, reprojection RMS (px), board coverage in the image, viewing angle, motion blur.
- Estimator: covariance of T_W_O, time since last marker, `worldEpoch`.

Expose these through `ObjectFrameTracker.registrationState` so the UI can fade or flag annotations, and write the registration quality into the record of each measurement association (provenance).

## 7. Sequence

```mermaid
sequenceDiagram
  participant P as SpatialPerception (ARCore or marker-only)
  participant M as MarkerDetector
  participant F as ObjectFrameTracker
  participant R as Renderer
  loop every frame
    P->>F: PerceptionFrame (timestamp, T_W_C, camera model, image)
    F->>M: image + camera model
    M-->>F: board corners, T_C_O, residual (or none)
    F->>F: update T_W_O, registration state
    F->>R: T_C_O (fresh / bridged / frozen) + quality
  end
```

## 8. Experiments (brief experiment 7 and supporting)

### E7-A. ARCore orbit drift without markers
- **Hypothesis:** over a 1 m-radius slow orbit around a table object, ARCore camera-pose drift between two visits to the same viewpoint is below 5 mm.
- **Setup:** Pixel 10 Pro Fold, ARCore 1.57.0, rear camera, good light, textured table. Reference: a fixed board seen from the start and end poses; the difference in T_W_O between visits gives drift.
- **Metric:** drift per orbit (mm and deg) across 20 orbits, with and without textured mats, fast and slow.
- **Success/no-go:** if drift exceeds 10 mm in over 20% of orbits, world bridging cannot be trusted for more than a few seconds and the UX must treat marker visibility as mandatory.
- **Complexity:** low (about 1 week).

### E7-B. Board pose accuracy on the Pixel
- **Hypothesis:** a printed multi-tag board yields T_C_O with at most 0.5 deg and 1.5 mm error at 0.3 to 0.6 m using a at least 1080p image.
- **Setup:** rigid printed board (checked pitch), second independent board on a machined jig with known relative placement for ground truth, OpenCV and AprilTag detectors, CPU image vs Shared Camera stream vs CameraX stream.
- **Metric:** error in the known board-to-board transform, jitter (std over 100 static frames), versus distance, angle, image size, lighting.
- **Success/no-go:** median at most 0.5 deg and 2 mm for the best config. If only 640x480 is achievable and error exceeds 1.5 deg, spatial overlay needs a different capture path (CameraX high-res stream and no ARCore).
- **Complexity:** medium (about 2 weeks including calibration).

### E7-C. Hybrid fusion and movement detection
- **Hypothesis:** the estimator holds registration across 60% marker occlusion for at least 10 s, and detects a 5 mm object shift within 2 s with at most 1 false alarm per 5 min.
- **Setup:** use E7-A/B rig. Scripted shifts. Compare detection methods 2 to 4 above.
- **Success/no-go:** if appearance and depth checks have false-alarm rates above 1 per 2 min on metal or textureless parts, rely on jig + instrument-consistency + user confirmation.
- **Complexity:** medium to high (about 3 weeks).

## 9. Relation to other modes
- **ARCore-free:** the board is the whole tracking system (see `GRAPHENEOS_COMPATIBILITY.md` section 6.2). Same `ObjectFrameTracker` code, with `MarkerOnlyPerception` supplying images and IMU.
- **Jetpack XR / OpenXR (FUTURE):** Android XR lists marker/AprilTag tracking, image tracking, QR tracking, object tracking and anchor persistence at the OpenXR layer [S27]. ARCore for Jetpack XR 1.0.0 includes persistent anchors [S4]. A `JetpackXrPerception` could supply the marker pose natively, and the same fusion layer would apply. The new `SpatialAnnotation` quad-tracking API (1.1.0-alpha, experimental) [S24] is a candidate for planar targets but its device scope is unknown.

---

## Recommendations
1. Make the **printed board the datum** and the tracker's primary measurement. Use ARCore for bridging, gravity, and planes only.
2. Require a rigid or located setup for the MVP (M1, or a 3-2-1 jig). Treat free-moving objects as out of scope until E7-C passes.
3. Detect movement through jig contact, instrument consistency, and user confirmation first. Add appearance checks only where they are reliable.
4. Calibrate the board with the caliper and store `measuredPitch` with uncertainty in the project file (provenance).
5. Run E7-B before choosing between ARCore Shared Camera and a CameraX-only capture path.
6. Keep the tracker independent of ARCore types, so the same code runs in marker-only and future XR modes.

## Open questions / unverified
- Marker-board accuracy at 0.3 to 0.6 m on this phone (E7-B). All numbers above are from other platforms, simulation, or distant cameras.
- Whether the ARCore CPU image can feed the marker detector at adequate resolution (D-1/D-2).
- Reliability of appearance and depth consistency checks on metal parts.
- ChArUco vs AprilTag multi-tag boards: expected accuracy and print robustness were not compared in a source I could read. The only marker-accuracy evidence was via search snippets [S57][S58].
- Pixel main camera optical stabilisation (OIS) effect on a fixed intrinsic model during marker PnP. Untested.
- ARCore behaviour when tags occlude much of the field of view while depth and plane finding run.

## Implementation note: first marker-only detector (2026-12-07)

`:perception:fiducial` (pure Kotlin, KMP discipline) detects a printed grid of fiducials from luma frames and publishes `BoardObservation`s to `MarkerOnlyPerception`. Status, per the evidence labels:

- **Marker family (deviation).** Not AprilTag/ArUco: an own 5x5-bit, 16-entry dictionary generated in code (min Hamming distance 6 over rotations, 1-bit correction). Reason: no OpenCV/AprilTag packaging was verified and the family had to be testable with synthetic images. The decision above (AprilTag-family board) is not overturned; this is a stand-in until E8-4 verifies OpenCV or an AprilTag port (rationale, limits and how to swap: [ADR-0011](adr/0011-own-marker-dictionary-interim.md)). The board generator (E8-1) must print this dictionary. DEMONSTRATED on synthetic images only (rotation, perspective, noise, blur, random-noise false-positive tests).
- **Pose.** Planar homography plus an ASSUMED pinhole camera (focal length 0.8 x image width, centred principal point, `calibrated = false`). ESTIMATED, no covariance, pixel-level corners (no sub-pixel refinement). The residual is a reprojection RMS under that assumed camera: a consistency indicator, not an error bound. Board dimensions are nominal PLACEHOLDERs until the E8-1 scale verification.
- **UNVERIFIED on device:** CameraX analysis stream, luma plane handling, frame rate, lighting robustness, sensor orientation handling (pose is in the analysis image's own orientation), battery cost.
- **Follow-ups:** sub-pixel corner refinement, real intrinsics (E8-3), robust outlier-marker rejection, AprilTag/OpenCV comparison (E8-4, E7-B), 12 MP still plus >= 1080p analysis (E8-2).

### Update: multi-scale detection and board generator (2026-12-07)

- **Close range.** The adaptive threshold used one window (max(w,h)/40, 16 px at 640 wide), so a large marker with a mostly dark payload could fail to decode. `BoardDetector` now runs the threshold, component and quad search at doubling window sizes (max(w,h)/40 up to max(w,h)/4), decodes every candidate with the same strict decoder, and merges duplicates of one marker (same id, centres within a quarter side). DEMONSTRATED on synthetic images only: single markers from 24 px up to 60% of the frame width at 640x480 and up to 85% of the frame height (about 48% of the width) at 1280x720, where 60% of the width would be taller than the frame, the darkest dictionary payload, perspective, roll and noise decode; all earlier false-positive tests (noise, stripes, checkerboards, text-like lines, near-miss and 2-bit-flipped codes) still pass. No device result; real lighting, blur and lens effects are UNVERIFIED.
- **Cost.** Host-JVM timing, not device: about 22 ms/frame at 640x480 and 58 ms at 1280x720 (single scale was about 7 and 15 ms). The test bound is deliberately generous. Device cost is UNMEASURED; lowering the largest window or the scale count is the first lever.
- **Board generator (E8-1, generator part only).** `BoardSvg.render(layout, page, quietMm, scaleBarMm)` in `:perception:fiducial` writes the detector's board (same grid, ids and 7x7-cell markers) as SVG with exact `mm` width and height, a white quiet zone, a scale bar of known length and a caption (dictionary id, marker side, gap, "Verify printed size with a ruler/caliper before use; printer scaling invalidates it."). Tests: well-formed XML, exact dimensions, and a round trip through a test-only rasteriser into the detector (all markers decode, corners where the layout puts them). Scale calibration, the verification flow and the share action are in the later update below. Board sizes stay PLACEHOLDER until a printed board is measured.
- **Getting a file without the app.** `./gradlew :perception:fiducial:writeBoardSvgs` (a declared-output task, so it recreates the files whenever they are missing) writes `perception/fiducial/build/boards/metrologie-board-a4.svg` and `-letter.svg`. Print at 100% (no fit-to-page), then measure the scale bar before trusting it.

### Update: printed-scale calibration, verification flow, share action (2026-12-07)

All DEMONSTRATED on synthetic readings only; no printed board has been measured and nothing ran on a device.

- **`BoardScaleCalibration`** (`:perception:fiducial`): least-squares factor `measured = s * nominal` from caliper readings of printed lengths (`ReferenceReading`: MEASURED value kept unchanged, instrument id, nominal design value, instrument uncertainty). The result is INFERRED. Its uncertainty sums the instrument terms as fully correlated (a jaw offset is common to all readings) plus the scatter; PLACEHOLDER propagates, `canSupportVerifiedClaim` stays false (ADR-0001). Rejects fewer than 2 readings, an outlier against the median ratio (0.5%), and x/y scale disagreement (0.3%); those tolerances are design choices, not measured limits. `BoardScaleCorrection.apply(layout)` returns the layout as printed. The result is a statement about the print, never a camera pose accuracy.
- **`BoardVerificationFlow`**: pure state machine over six lengths (scale bar, board width and height, bottom-row and right-column pitch spans, one marker side; these are spans and a square side, not six squares). Refuses non-numeric or non-positive entries only; readings more than 20% off nominal are flagged, not refused (a "fit to page" print at 0.75 stays enterable and ends in a "printed at 75.0% of nominal: reprint at 100%" result). At `finish()` the worst outlier (uncertainty-aware test, k = 3 and a 0.005 floor are design choices, not measured) is cleared and asked for again at most twice, then "accept anyway (marked)" or "stop" is offered; exactly two disagreeing readings cannot say which is wrong. Per-target redo keeps the other readings. The collapsed "Check printed board size" section on the Camera tab drives it with typed readings (source MANUAL_ENTRY with the typed raw text, no instrument identity claimed, label "typed reading (instrument not confirmed)", PLACEHOLDER 0.05 mm budget).
- **Missing session hook (follow-up).** `UserEvent`s bind readings to plan items of a project template; these lengths are not plan items, so the flow cannot use `EnterManualReading`/`ConfirmCapture` or the BLE capture path without invasive session changes, and the result is not persisted to the project (no `BoardSpec`/`BoardScaleCalibration` record in `:project`). Needed: a session command that records a reading against a non-plan reference artefact and stores the calibration record. Until then the correction is not wired into the detector's `BoardLayout`.
- **Share board**: A4 or Letter, PDF (recommended: `BoardPdf.render`, derived from the SVG, page exactly the paper size) or SVG, on the Camera tab. Written to `cache/shares/` and sent through `ShareFiles.sendIntent` (no network; no EXIF) with the 100%-print caveat. The share action is UNVERIFIED on a device; the PDF structure and geometry are unit tested, and the one PDF print made so far measured a 99.5 mm scale bar (2026-12-11, one printer; 0.5% short, cause unexplained, so exact printed size is not established).
