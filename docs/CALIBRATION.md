# Calibration (WS-F)

Status: Phase 0 research, 2026-12-06. Companions: [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md), [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md), [VALIDATION.md](VALIDATION.md). `[n]` = [sources/WS-F.md](sources/WS-F.md). Labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

Nothing in this document was executed on a Pixel; the procedures are designed from primary documentation and from published pivot/camera calibration practice. Every numeric target is a proposal to be confirmed by experiment.

---

## 1. Calibration layers (what must be known, and how it is stored)

```mermaid
flowchart TD
  L0["L0 Caliper itself: zero offset, scale error, repeatability (VALIDATION.md §2)"]
  L1["L1 Camera intrinsics K, distortion, per camera ID / resolution / focus / OIS state"]
  L2["L2 Fiducial geometry: tag corner coordinates in the tag frame (printed or FDM)"]
  L3["L3 Rigid transform tag(s) -> caliper frame, per mount, per mode (jaw planes, axis u, rod tip)"]
  L4["L4 Timing: BLE reading latency vs frame timestamp"]
  L5["L5 Object frame: board/mat scale and flatness"]
  L0 --> L3
  L1 --> L2 --> L3 --> L4
  L1 --> L5
  L5 -.shared image.-> L3
```

Each layer is stored in the project with a version, date, conditions, residual statistics and the raw observations so it can be recomputed (brief §3: preserve provenance). A calibration that cannot state its residual and conditions is not usable by the planner.

---

## 2. Camera intrinsics on the Pixel (L1)

### 2.1 What Android gives us (VERIFIED from the Camera2 reference [11])

- `LENS_INTRINSIC_CALIBRATION` = `[f_x, f_y, c_x, c_y, s]` in pixels of `SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE`; pixel centres at (x+0.5, y+0.5); the "perfect" optical centre of a 10x10 sensor is (5.0, 5.0). Documented as **optional**: "may be null on some devices". Present in both `CameraCharacteristics` and `CaptureResult`.
- Order of operations in the docs: pose + intrinsic transform first, **then** the lens distortion transform, **then** adjustment to `ACTIVE_ARRAY_SIZE` coordinates for processed (non-RAW) output.
- `LENS_DISTORTION`: Brown-Conrady, 3 radial (kappa1..3) + 2 tangential (kappa4, kappa5). The docs say applications should prefer `LENS_DISTORTION_COEFFICIENTS` / `..._PARAMETERS` (and the `distortionModel`, which may be Kannala-Brandt on some devices — then the old `LENS_DISTORTION` key "does not represent the true lens model"). `LENS_RADIAL_DISTORTION` is deprecated (API 28).
- `STATISTICS_LENS_INTRINSICS_SAMPLES`: intra-frame intrinsic updates; docs say OIS "could be the main driver", focus distance and focal length also change it, and OIS samples must not be applied on top of the intrinsic samples; >= 200 Hz sampling "considered sufficient". Optional.
- `LENS_POSE_REFERENCE`, `LENS_POSE_ROTATION/TRANSLATION` give inter-camera extrinsics (relevant if fusing main + another lens; not needed for a single main-camera tag pipeline).
- `DISTORTION_CORRECTION_MODE` is linked to how the intrinsic key is interpreted (from the doc cross-reference: intrinsics are tied to the correction mode). Calibrate the stream you actually consume.

### 2.2 Approach: factory prior + own calibration

1. **Read factory values** at runtime as the prior and a sanity bound. If `LENS_INTRINSIC_CALIBRATION` is null (possible), start from a field-of-view-based guess (§4 of INSTRUMENT_TRACKING: f ~ 2884 px at 4000x3000 assuming 82 deg diagonal FoV, HYPOTHESIS).
2. **Own calibration with a ChArUco board** at the working distance (25–40 cm), with the consumed stream configuration (main camera only, fixed output size/crop, AF locked, distortion-correction mode as used in tracking, OIS/EIS as used in tracking). OpenCV's documentation recommends ChArUco corners over marker corners for calibration and permits partial board views [22] (VERIFIED docs). Use `calibrateCameraCharuco`/the objdetect `CharucoDetector` + `calibrateCamera` (OpenCV 4.x header API; exact 5.x names to confirm).
3. **Model:** pinhole + Brown-Conrady (k1, k2, k3, p1, p2) is enough for the narrow main lens; compare with the factory model; if a Kannala-Brandt model is reported, calibrate with `cv::fisheye` or compare the residuals (OPEN).
4. **Capture protocol (PLAUSIBLE, standard practice):** >= 30 views, board covering 30–80% of the frame, tilts up to ~45 deg, 3 distances (25/32/40 cm), positions filling the corners (distortion), rolled +/-30 deg about the optical axis, static (tripod or phone stand), auto-exposure locked. Reject views with reprojection RMS > 1.0 px; accept the final calibration when **RMS < 0.3–0.5 px** and the focal-length standard error (from the covariance of `calibrateCamera`) is **< 0.2%** (targets are HYPOTHESIS; with a flat board, a 12 MP stream and 30+ views these are commonly reachable).
5. **Cross-validation:** split views 2/3 train, 1/3 test; compare the test reprojection error and the board-square pitch recovered from vision vs the caliper-measured pitch (§5.3). The pitch ratio is the **end-to-end scale check** of the camera + board system.
6. **Store** per `{camera_id (physical id), sensor mode / output size / crop, focus distance (diopters), OIS mode, distortion correction mode, calibration date, temperature if available}`; recompute or at least verify when any key changes.

### 2.3 Distortion, OIS, EIS, and focus

| Effect | Finding | Action |
|---|---|---|
| Lens distortion | Android reports Brown-Conrady coefficients (optional) [11]. Processed outputs are usually distortion-corrected by the ISP depending on `DISTORTION_CORRECTION_MODE`; calibrating the processed stream directly avoids ambiguity. | Calibrate the exact output; do not mix factory distortion with a corrected image |
| OIS | A research paper on camera-model inconsistency reports that OIS alters intrinsic parameters when active and that AR APIs embed or pre-calibrate intrinsics at stationary positions to avoid triggering OIS [26] (secondary, via search summary). Android defines intra-frame intrinsics samples because OIS/focus change the effective intrinsics [11]. | **Disable OIS** (`LENS_OPTICAL_STABILIZATION_MODE_OFF`, if listed in `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION`) for the tracking stream; the phone sits on a stand. **Unquantified for Pixel:** measure principal-point shift with OIS on/off (Exp C1, §6). |
| EIS | ARCore's EIS is a gyroscope-driven homography mesh applied to the *rendered camera texture*, separate from OIS [26]. Camera2 video stabilization mode also crops/warps. | Turn video stabilisation off for the tracking stream; verify the crop is constant |
| Focus breathing | Moving the lens changes the effective focal length by a small percentage (magnitude for the Pixel unknown). Depth bias = same percentage (0.5% = 1.5 mm at 300 mm). | **Lock AF at ~30 cm** (manual focus, `LENS_FOCUS_DISTANCE` in diopters ~3.3), confirm `LENS_INFO_FOCUS_DISTANCE_CALIBRATION` quality; calibrate at that setting; re-calibrate if the focus value changes |
| Min focus distance | `LENS_INFO_MINIMUM_FOCUS_DISTANCE` exists [11]; value for the Pixel 10 Pro Fold main camera not obtained | Query at runtime; if > 25 cm, raise the working distance |
| Logical multi-camera | Pixel main/ultrawide/tele are exposed as a logical camera that may switch lens; the intrinsics differ per physical camera | Open the **physical** main camera ID and pin it (OPEN: confirm physical-ID streams on the Fold) |
| Temperature | Sensor/lens warm-up can shift focus/intrinsics slightly | Warm up 2–3 min; log; re-verify with a quick board check (RMS < 0.5 px) |

### 2.4 Stability and re-verification
- **Quick check (30 s):** show the ChArUco mat; require reprojection RMS < 0.5 px and recovered square pitch within +/-0.1% of the stored value; otherwise recalibrate.
- Track the calibration history; large parameter jumps indicate focus/OIS/mode changes, not an updated lens.

---

## 3. Tag-to-jaw rigid transform (L3)

The mount (print tolerance +/-0.1–0.2 mm, remount variation) makes CAD-nominal transforms unreliable; the transform is **calibrated per mount**.

### 3.1 Unknowns
For each tag j: `T_C<-tag_j` (6 DoF). For the caliper frame C, define from calibration: the beam axis `u`; the fixed-jaw face plane(s) (point + normal) per mode; the slider-fixed point set `p_B(0)` per mode; the depth-rod tip/reference-face point. Mode geometry in [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md) §6.

### 3.2 Procedure A — touch (pivot-style) calibration of points (PLAUSIBLE, standard pivot calibration [14])
Target: tip/corner points `q_k` in the tag frame (outside-jaw corner points, depth-rod tip, inside-jaw faces).

1. Place the **calibration plate** (CALIBRATION board + conical seats, [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md) §2) in view; its ChArUco frame B gives `T_cam<-B` per image.
2. Seat the point (e.g. depth-rod tip) in a **conical dimple** whose position `X_B` in the board frame is known (design coordinates, later verified with the caliper or solved).
3. Rotate the caliper through the dimple at >= 15 distinct orientations (tilts spanning at least +/-30 deg about two axes). Keep the BLE reading constant, record frames with the tag pose.
4. For each frame i: `R_i q + t_i = X_B` with `[R_i, t_i] = T_B<-tag_i = (T_cam<-B)^-1 T_cam<-tag_i`. Stack the 3 equations per frame: `[R_i  -I] [q; X_B] = -t_i`. Solve linear least squares for `q` (3) (and `X_B` if the seat position is unknown — the algebraic pivot calibration). Yaniv found algebraic pivot calibration more precise and accurate than sphere fitting with an NDI Vicra (precision 0.25 mm, std 0.11 vs 0.35 mm) [14] (DEMONSTRATED, search summary).
5. **Report the RMS residual and the condition number.** Proposed acceptance: RMS <= 0.3 mm, no rotation range < 40 deg about any axis. Repeat for each point.
6. Do the same on a second seat to estimate the **transfer error**: using `q` from seat 1 to predict seat 2's coordinates `X_B2`; this is an independent validation (target <= 0.5 mm).

Because B is in the same image as the tag, camera-scale and intrinsic errors are partly common-mode, which improves on a pivot calibration against a world-fixed frame.

### 3.3 Procedure B — beam axis and scale (slide calibration)
With the tag on the slider (or tags on both), slide through the full range with the board stationary: tag-position changes lie along `u`; the principal axis of the tag-centre trajectory gives `u` in the tag frame, and the **vision-measured travel vs the BLE reading** gives a scale consistency check (expected agreement ~1 mm class, HYPOTHESIS; not a way to calibrate the caliper). With the tag on the beam and none on the slider, `u` comes from the beam's reference edge placed against a straight ledge on the plate (Procedure C).

### 3.4 Procedure C — face planes and normals
1. **Closed-jaw zero:** zero the caliper (closed on a clean reference); record reading `z0`.
2. **Face normals:** rest the outside-jaw outer/inner flat on the *known plate plane* (board plane B_z = 0); the contact normal is `B_z` in the tag frame (from several poses, average). Repeat with the beam's side flat on a ledge.
3. **Face offsets with a gauge block:** clamp a gauge block of thickness g between the jaws lying on the plate; the BLE reading must equal g within the caliper's budget; the fixed face plane is then fitted and the moving face plane is `x = s` (validates `u`/scale). For inside mode use a setting ring or an inside-dimension gauge (or two stacked gauge blocks with a spacer); for depth mode use a gauge block as a step.
4. **Step mode** is *not* inferred from design assumptions; it is calibrated as an arbitrary plane pair using a stepped gauge or the printed reference block (after measuring it, PRINTABLE_FIXTURES §2.5).

### 3.5 Observability checklist
- Rotation range about each camera axis >= 40 deg in the touch data, else q is poorly determined along the pivot axis.
- Include both tags (roof) in one joint PnP so that all frames share a common body frame; calibrate each tag relative to the beam frame by hand-eye style averaging (OPEN: choose between calibrating tag-to-tag once on the plate and tag-to-jaw per mount).
- Re-calibration needed after any remount, tag swap, or jaw-force/zero change; the UI should guide this in < 2 minutes (HYPOTHESIS: 15–20 seconds of data capture).

---

## 4. Tag geometry calibration (L2)

Printed or FDM tags have scale and corner errors (paper printers scale outputs [21]; FDM multi-colour edges inherit toolhead registration error, see [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md)). Procedure (follows D-POINT's marker calibration script idea: >= 15 photos from different angles of the multi-marker body [8]):

1. Measure the tag detection square with the caliper along both axes at 3 positions (2 mm of paper/FDM edge uncertainty expected); enter as the initial size.
2. Capture >= 15–20 images at 3 distances and varied tilts of the *rigid body* (both tags) with the camera calibrated.
3. Bundle adjustment: unknowns = tag corner coordinates in the rigid-body frame (gauge: fix tag 1 pose and the distance between two corners from the caliper reading). Objective: minimise reprojection error across images.
4. Accept when per-corner residual RMS < 0.3 px and corner coordinates change < 0.05 mm on a repeat. Store as the tag's geometry; the pose estimator uses these 3D corners instead of an idealised square.

Gauge/scale: the single scale anchor is a caliper-measured length on the tag/board (not vision). The caliper's own error (~0.02–0.03 mm over 150 mm) is 0.02% — two orders better than print scale error (0.1–0.5%).

---

## 5. Calibration board (ChArUco) and scale verification (L5)

### 5.1 Design choice
- **Board:** ChArUco, A4 landscape (297x210 mm) with 8 x 12 squares, 24 mm square, 18 mm marker, `DICT_4X4` — this is exactly the PDF D-POINT's author used for webcam calibration (filename `calib.io_charuco_297x210_8x12_24_18_DICT_4X4.pdf` in `dpoint/markers`) [8] (VERIFIED file name; DEMONSTRATED use). At Z = 300 mm and f = 2884 px (assumed) the 288 mm x 192 mm active area fills roughly 70% of the image width (HFoV ~69 deg gives ~416 mm), a good size; at 400 mm still fits.
- **Size trade-off:** larger boards constrain distortion in the corners and scale better but need longer working distances; the board must stay inside the 25–40 cm working volume. A second, smaller board (A5 / 10 x 7 squares of 15 mm) can be used for close-up intrinsics.
- **Quiet zone:** keep >= 1 square of white border [21].

### 5.2 Backing, printing, flatness
- **Rigid, flat backing:** the algorithm assumes the detected points lie on a plane; mount on rigid backing (aluminium composite, acrylic, glass) rather than foam board; warp or pattern inconsistency affects the result more for intrinsics than for extrinsics [21] (secondary guidance from Caliscope and kalibr docs). Target flatness <= 0.2 mm over 300 mm (HYPOTHESIS): at 45 deg viewing, 0.2 mm out-of-plane gives ~0.2 mm lateral corner error (<= 1.5 px at 12 MP), comparable to sub-pixel noise.
- **Print at exactly 100%** (disable "fit to page"), laser printer on matte paper; do not laminate glossy; matte vinyl/adhesive sheet or spray-mount on the backing; avoid bubbles. Common printers scale output — re-measure the key lengths and update the board configuration rather than trusting the file [21].
- **3D-printed boards** (Snapmaker U1 bed 270 mm, no accuracy figure published [27]) are not suitable as the *intrinsics* target because of PLA/PETG warp (~tenths of a mm over 250 mm is typical; not measured here); use them only as carriers or for secondary features measured in situ.

### 5.3 Scale verification with the caliper itself (PLAUSIBLE)
1. Measure the board **square pitch** at 3 locations along x and 3 along y: measure across 6 squares (144 mm) with the caliper's outside jaws set on the black-white edges (use an edge loupe), or measure between ChArUco marker corners. Average; compute the scale factor `k = measured / nominal`.
2. Uncertainty: caliper ±0.03 mm over 144 mm = 0.02% plus edge placement (~0.1 mm) = ~0.07%. Since print scale error is typically 0.1–0.5% [21 for direction; magnitude is HYPOTHESIS], the caliper is sufficient to correct it.
3. Update the board configuration with the corrected square size. Verify non-uniform scale (x vs y) and skew.
4. Cross-check: vision-recovered pitch (from calibration) vs `k * nominal`; the discrepancy is the end-to-end camera+board scale error (target < 0.15%).
5. For the ChArUco board, a 1-second **repeat measurement test** quantifies print stability under humidity/temperature (paper expands with humidity: HYPOTHESIS; measure at two conditions).

### 5.4 Accuracy of a ChArUco-based board pose
No published numbers specific to our setup (OPEN). OpenCV recommends ChArUco corners as accurate calibration features [22]. A 2026 benchmark paper reports a ChArUco board residual of 1.086 px mean, 1.312 px RMS over 6480 corners in a different, wider-area setup [source via search, not verified]; this is a reminder that residuals depend on pipeline, lens and lighting, not a claim for our system.

---

## 6. Calibration experiments (proposed)

| ID | Question | Method | Pass |
|---|---|---|---|
| C1 | Does OIS change the intrinsics on the Pixel main camera? | Calibrate with OIS on vs off, phone fixed and also with taps/vibration; compare cx, cy, f | Difference in cx,cy < 2 px with OIS off; if OIS on differs > 5 px, mandate OIS off |
| C2 | Is factory `LENS_INTRINSIC_CALIBRATION` good enough? | Compare factory vs ChArUco f, c, distortion; reprojection RMS with each | Factory f within 0.5% -> usable as prior; else mandatory own calibration |
| C3 | Focus breathing | Calibrate at 3 manual focus distances (25/32/40 cm) | f change < 0.3% or modelled |
| C4 | Pitch scale check | §5.3 on 3 printed boards | Vision pitch vs caliper pitch < 0.15% |
| C5 | Tag-to-jaw calibration repeatability | 5 remounts x pivot calibration | q spread < 0.3 mm, transfer error < 0.5 mm |
| C6 | Latency between BLE reading and tag-derived motion | Move the slider continuously, cross-correlate vision `s(t)` (second tag) with the BLE `s(t)` | Lag estimated to +/-20 ms; stable across sessions |
| C7 | Calibration stability over time | Re-verify intrinsics weekly for 4 weeks | RMS < 0.5 px; f drift < 0.2% |

BLE latency measurement (C6) matters because capture decisions are made on readings that may lag frame timestamps (notification interval, connection interval; values depend on the caliper and are WS-B's domain).

---

## 7. What gets stored (feeds WS-H data model)

`CameraCalibration { cameraId, streamConfig{size,crop,format}, focus_diopters, ois, eis, distortionCorrection, K[fx,fy,cx,cy,s], distortionModel, coeffs, rms_px, n_views, boardSpec{type,squares,squareMm,markerMm,dict,scaleFactor}, date, device, osBuild }`

`TagGeometry { tagId(s), family, nominalSizeMm, corners3d (calibrated), residual_px, method }`

`MountCalibration { instrumentId, mountId, mode, T_tag<-C, points{tipRod,...}, planes{fixedFace,movingFace0,u}, residual_mm, transferError_mm, conditions, date, rawObservationsRef }`

`TimingCalibration { instrumentId, lag_ms, jitter_ms }`

---

## Recommendations

1. Treat camera calibration as mandatory: read the factory intrinsics as a prior, but calibrate the actual tracking stream with a ChArUco board (>= 30 views, RMS < 0.5 px target) after fixing focus, OIS and stabilisation state.
2. Disable OIS/EIS and lock focus for the tag stream; put the phone on a stand. Quantify OIS and focus effects on the Pixel (C1–C3) before trusting any sub-millimetre claim.
3. Use paper-on-rigid-backing ChArUco boards for intrinsics, with the board scale verified by the caliper (6-square span); use 3D-printed plates only for features that are calibrated in situ.
4. Calibrate tag geometry (corner coordinates) and tag-to-jaw transform per mount; use algebraic pivot calibration with the board in the same image; report RMS and transfer error and refuse tracking features if they exceed thresholds.
5. Calibrate mode geometry with gauge blocks / a setting ring rather than assuming design offsets, particularly inside and step modes.
6. Persist raw observations with each calibration for later recomputation; design a < 2 minute recalibration workflow (UX WS).

## Open questions / unverified

- Whether the Pixel 10 Pro Fold reports non-null `LENS_INTRINSIC_CALIBRATION`, which distortion model, and per-frame intrinsics under OIS (not tested; docs only).
- Magnitude of OIS-induced principal point shift and focus breathing on this device.
- Whether physical main-camera streams can be pinned independently of the logical camera on the Fold.
- Exact OpenCV 5.x API names for ChArUco calibration (headers inspected were 4.x branch).
- Achievable flatness/scale of the proposed boards and of FDM carriers; paper dimensional stability.
- Calibration accuracy numbers (0.2% focal, 0.3 mm pivot RMS) are targets, not evidence.
- No automated test of the pivot solver was written (scope: research only).
