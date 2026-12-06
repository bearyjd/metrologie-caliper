# Spatially tracked instruments (WS-F) — fiducial tracking of a Bluetooth caliper

Status: Phase 0 research, written 2026-12-06. Companion docs: [CALIBRATION.md](CALIBRATION.md), [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md), [VALIDATION.md](VALIDATION.md). Source numbers `[n]` refer to [sources/WS-F.md](sources/WS-F.md).

Evidence labels: **VERIFIED** (primary source or code/computation I inspected or ran), **DEMONSTRATED** (working implementation or benchmark by others, not independently reproduced), **PLAUSIBLE** (reasoned, untested), **HYPOTHESIS**, **FUTURE**.

---

## 0. Bottom line

1. **Tracking adds "where", never "how big".** The dimension always comes from the caliper (typically ±0.02–0.03 mm class, see [VALIDATION.md](VALIDATION.md) §2). Tag tracking only has to be good enough to say *which feature the jaws are touching*. That needs roughly 1 mm class localisation, not 0.01 mm. This reframes the question from "can a phone do metrology" (no) to "can a phone tell a 5 mm hole from its neighbour" (plausibly yes).
2. **A single printed 25 mm tag seen at 25–40 cm by the Pixel main camera has a first-order jaw-tip localisation error of roughly 0.3–0.7 mm (1 sigma, 3D) under optimistic noise assumptions, with depth (along the optical axis) dominating** (§4, computed by me, VERIFIED as arithmetic, HYPOTHESIS as a prediction of real-world behaviour). Realistic total budget including calibration and intrinsics: **~0.6–1.2 mm 1 sigma in 3D, ~0.2–0.5 mm in the image plane** (HYPOTHESIS, to be tested by Experiments 13/14).
3. **Resolution is decisive.** Error scales exactly as 1/f for a fixed corner noise in pixels. ARCore's CPU image stream is documented as 640x480 [12]. Running tag pose on that stream would be ~6x worse than on a 12 MP stream (~2.5 mm instead of ~0.4 mm for the reference case). Tag tracking needs its own full-resolution Camera2 stream (ARCore shared-camera mode permits extra streams [12]) or must run without ARCore on a fixed phone stand.
4. **Single coplanar tags have a near-frontal weak zone** (tilt < ~10 deg): the first-order model already shows 1.5 mm tip error at 0 deg versus 0.4 mm at 35 deg, and the real pose-flip ambiguity is worse than the linear model. **A "roof" mount with two tags tilted +/-25-35 deg, or any non-coplanar pair, removes the weak zone** (~0.18 mm in the same model).
5. **No open-source marker-tracked caliper exists** that I could find (§3). The closest demonstrated analogues are a webcam-tracked ArUco stylus (D-POINT, sub-mm *claimed*, thesis unpublished) and commercial optical probes (Creaform HandyPROBE, 0.030 mm point accuracy vendor-stated, using dedicated stereo cameras and retro-reflective targets). Tag-on-caliper is therefore a genuinely novel, unproven integration; treat accuracy numbers here as hypotheses until Experiments 13-15 are done.
6. **Challenge to the brief:** Phase 7 (tracked instruments) is correctly late for *jaw tracking*, but **fiducials on a board/mat that carries the object** (object-relative frame + scale + calibration reference) are cheap, independent of the caliper, and should be evaluated much earlier (Phase 2/3). Experiment 13 (is the tag stable?) is a 1-2 day spike and should not wait for Phase 7.

---

## 1. Fiducial systems evaluated

### 1.1 Comparison table

| System | Licence (inspected) | Maintenance | Android route | Accuracy evidence | Verdict for this project |
|---|---|---|---|---|---|
| **AprilTag 3** (tag36h11, tagStandard41h12, ...) | BSD-2-Clause (LICENSE.md read; GitHub API shows NOASSERTION because of the .md filename) [4]. AGPL-compatible. Redistribution needs the copyright notice retained. | `AprilRobotics/apriltag` HEAD `b7c0ebe` dated 2026-08-07; latest release v3.4.5 (2025-08-29); C, ~2.6k stars [4]. Active. | C library with minimal deps -> NDK/JNI (PLAUSIBLE, not built by me). OpenCV also ships AprilTag dictionaries (`DICT_APRILTAG_16h5/25h9/36h10/36h11`) and a `CORNER_REFINE_APRILTAG` option in `ArucoDetector` [5]. README states the ArUco families are now integrated in the C lib too [4]. | Best rotation accuracy and lowest position error among compared families in two independent benchmarks (§2). | **Primary choice.** README recommends tagStandard41h12 for most uses [4]; tag36h11 has the strongest published benchmark record (§2). Evaluate both. |
| **ArUco (OpenCV objdetect)** | Apache-2.0 (OpenCV core; opencv 5.1.0 released 2026-11-06; contrib also Apache-2.0) [6] | Very active | OpenCV Android SDK / AAR (Maven Central coordinates not verified by me) | Default corner detection is `CORNER_REFINE_NONE`; accuracy depends heavily on refinement choice [5]. FMAC: ArUco x/y std 5.4/3.8 mm, depth std 14.7 mm on 50 mm marker, yaw cycle ~90 deg [2]. | **Use OpenCV for PnP, board (ChArUco) and calibration anyway.** Use its AprilTag dictionaries with sub-pixel/AprilTag corner refinement, or feed corners from the AprilTag C detector into `solvePnP`. Pure default ArUco corners: avoid. |
| **ChArUco** | Apache-2.0 (OpenCV) [6] | Active | OpenCV | OpenCV docs: ChArUco corners are "much more accurate than marker corners" and are the recommended calibration target; plain chessboard only when ChArUco is impossible [22]. No head-to-head number found [22]. | **Calibration board + mat fiducial.** Not the tag on the caliper (too big for a 25 mm patch). |
| **STag** | `stag-python` wrapper MIT (HEAD `9521cf2`, 2025-06-04) [9]. Original C++ repo not located (bkg/stag returned 404); licence of the upstream implementation unverified. | Wrapper updated 2025-06 | Python/C++ wrapper, no Android port found | FMAC: markers < 40 px poorly detected, detection rate 84.27% vs AprilTag 99.74% on 10 000 synthetic poses; angular std "significantly higher" than AprilTag/ArUco [2]. | Not recommended. Designed for occlusion robustness via circular border, not for small-patch accuracy. |
| **CCTag** (concentric circles) | MPL-2.0 (GitHub API) [7]; HEAD `76f79a21d4` active; last release v1.0.4 2024-06-23 | Active (AliceVision) | CPU/GPU details and Android feasibility **not verified** | Not evaluated here; designed for robustness to blur/ distance in photogrammetry, with a lower info capacity | Reference only. Consider if blur dominates (FUTURE). |
| **RuneTag** | Not checked | Not checked | None found | In the TopoTag benchmark it failed to detect markers in the robot-arm sequence and was excluded [3] | Avoid. |
| **TopoTag** | Code on the authors' project page; licence **not checked** [3] | Unknown | None found | Best average position error (1.01 mm) vs AprilTag 36h11 (1.40 mm) in the authors' own table; AprilTag best on rotation; in FMAC only accurate/detectable ~500-1000 mm and needs > 50 px, detection 57.65% [2][3]. Self-benchmark, treat with care. | Research reference; not for production. |
| **ChromaTag** | Not checked | Not checked | None found | 29.6 mm average position error vs 1.4 mm for AprilTag 36h11 in the same table [3] (author-run by a competitor) | Avoid. |
| **ARCore Augmented Images** | Proprietary, requires Google Play Services for AR | n/a | Official | Not a fiducial: needs the reference image to fill >= 25% of the camera frame for initial detection, 300x300 px minimum reference, scores 0-100 recommended >= 75, no accuracy numbers published [12] | **Unsuitable** for a 25 mm patch on a hand tool and conflicts with GrapheneOS goals. Could serve to find a large printed *poster/board* only. |

Tag size convention (VERIFIED, README): `tagsize` is the distance between detection corners, i.e. the edge between the outer black border and the white region; it is *not* the outer printed size [4]. A tag36h11 is a 6x6-bit code plus a one-module black border, 8x8 modules overall (OpenCV dictionary header: "6x6 bits, minimum hamming distance 11, 587 codes") [5]. A 25 mm detection square is then ~3.1 mm/module (printable even on a 0.4 mm-nozzle FDM printer, see [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md)).

### 1.2 Planar pose ambiguity

- For a planar target, PnP has two near-equivalent solutions (a reflection of the plane about the line of sight), indistinguishable when the target is small/ distant/ nearly frontal. The IPPE authors state that OpenCV's default iterative `solvePnP` returns only one candidate and is wrong in a large fraction of ambiguous cases, that no PnP algorithm can fix it from a single planar target, and that a non-coplanar second marker resolves it [25] (DEMONSTRATED by the IPPE repository; I did not reproduce).
- OpenCV exposes `SOLVEPNP_IPPE` and `SOLVEPNP_IPPE_SQUARE` (VERIFIED in `calib3d.hpp`: IPPE requires >= 4 coplanar points and "Returns 2 solutions" in `solvePnPGeneric`; IPPE_SQUARE requires corner order `(-s/2, s/2), (s/2, s/2), (s/2, -s/2), (-s/2, -s/2)`) [5]. The AprilTag C library also exposes `estimate_tag_pose_orthogonal_iteration` returning `err1, pose1, err2, pose2` [4].
- **Policy recommended:** always request both solutions; reject the frame (or mark the pose "ambiguous") when `err2/err1 < ~1.5` (threshold HYPOTHESIS, tune in Exp 13) instead of picking the lower error; use temporal consistency and the caliper's known geometry (e.g. tag must be "above" the beam) as priors; do not seed an iterative solver with the previous pose without an ambiguity check (a stuck-in-wrong-pose failure mode reported in [25]).
- **Design fix (PLAUSIBLE, supported by §4 computation):** never present a single tag at <10 deg tilt to the camera; use the roof mount (§5.2).

---

## 2. Published accuracy evidence and what it means for a 20–30 mm tag

| Source | Setup | Result | Relevance / caveat |
|---|---|---|---|
| FMAC (arXiv 2601.07723, Jan 2026) [2] | Synthetic ray-traced; Logitech C270 webcam; 50x50 mm markers; 10 000 Halton poses; depth 500–1500 mm | AprilTag systematic x/y error mean 0.62 mm ("about half a pixel"); AprilTag rotation typical ~0.1 deg (best of four); ArUco rotation std "tens of degrees" with ~90 deg yaw cycle; STag worst below 40 px; TopoTag best translation (0.1 mm x/y, 0.7 mm z) but only ~500–1000 mm | Synthetic, not real optics (no real blur/rolling shutter). Good for *relative* ranking. Tag is 2x larger than ours and webcam resolution lower. Code `vernierlib/fmac` (GPL-3.0, HEAD `0023d0f` 2026-11-18) is a possible evaluation harness (reference only; do not copy) [10]. |
| TopoTag (arXiv 1908.01450) Table 3 [3] | 5 cm tags, industrial 1280x960 global-shutter camera, 98 deg diagonal FoV, robot arm; position error between adjacent poses; out-of-plane 0/30/60/75 deg | Position avg/max (mm): AprilTag 36h11 **1.402/3.824**; AprilTag other families 2.7–3.2; ArUco 8.2–10.0; ARToolKit(Plus) 8.6–8.9; ChromaTag 29.6; TopoTag 1.011. Rotation avg (deg): AprilTag 36h11 **0.010**; TopoTag 0.019; ArUco 0.078–0.248 | Camera-to-tag distances not stated; errors are step-to-step. Authors benchmark their own method. Supports "tag36h11 is the best common choice". Sanity check of my model: for f ~ 700 px, Z ~ 0.5 m, s = 50 mm, sigma 0.25 px the model gives ~1 mm depth-dominated error, same order as the 1.4 mm reported (PLAUSIBLE consistency, distance unknown). |
| Sensors 2019 AprilTag state-estimation paper [1] | Large outdoor tag (305 cm) at 30/50/70 cm lateral tests, yaw sweeps 70–110 deg, Vicon ground truth | Error and variance increase with distance; error grows as the camera is rotated away from facing the tag centre; uncorrected orientation uncertainty is a bigger error source than distance; ~16 cm error in worst fixed-yaw case | Different scale (robotics) and moving platform; qualitative support only. |
| AprilTag 3 README [4] | n/a | Detection range tuned by `quad_decimate` (reduce to 1 for small tags) and `decode_sharpening` | Settings matter for 20–30 mm tags. |
| Krogius et al. IROS 2019 (flexible layouts) [24] | n/a | PDF text layer unreadable with my tools; only a secondary summary says the smaller border of newer layouts "may reduce pose accuracy and detection distance" in exchange for more bits | **Not read.** Open question whether tagStandard41h12 is less accurate than tag36h11 at equal size. Test both. |

**Honest summary of the literature:** there is no published study of a ~25 mm tag at 25–40 cm with a modern phone main camera. All published numbers are for larger tags, other cameras, or synthetic images. What we have is a ranking (AprilTag 36h11 >= TopoTag > ArUco >> ChromaTag), a half-pixel systematic bias of the AprilTag detector in one synthetic study, and the qualitative statements that error grows with distance and with viewing angle away from face-on orientation.

---

## 3. Prior art: tracked hand tools, styluses and probes

| Project | What it demonstrates | Accuracy evidence | Status / licence | Lesson |
|---|---|---|---|---|
| **Creaform HandyPROBE (commercial)** [13] | Hand-held touch probe tracked by dedicated stereo cameras with retro-reflective targets, dynamic referencing | Vendor: point accuracy 0.030 mm (Next+), 0.025 mm (Elite); volumetric 0.086 mm over 9.1 m3 (Next+); acceptance test "based on ISO 10360". Figures from a search-result summary of the vendor pages; I did not open the datasheet myself. One vendor page lists 0.075 mm for the same volume — they disagree. | Proprietary | Upper bound of what optical tool tracking achieves with purpose-built stereo hardware. A phone + printed tag should not be expected to approach it. |
| **D-POINT** (`Jcparkyn/dpoint`) [8] | 3D-printed stylus with **eight printed ArUco markers**, USB webcam (Logitech C922 mentioned), OpenCV corner detection, rolling-shutter correction, PnP (VVS refinement, SQPnP fallback), IMU + EKF fusion, per-marker calibration script ("take at least 15 photos"), camera calibration script using a calib.io ChArUco PDF (`calib.io_charuco_297x210_8x12_24_18_DICT_4X4.pdf`) | README claims "sub-millimetre accuracy" **without numbers or method**; the thesis with the evaluation is "not yet published online" | MIT; HEAD `a108c19` dated 2023-11-27 (stale but complete); 154 commits, no releases; "not plug and play" | Demonstrates that multi-tag rigid bodies + marker self-calibration + PnP refinement is the accepted recipe. Note it solved the same two issues this project has: **rolling-shutter correction** and **per-marker geometry calibration**. Uses IMU fusion we cannot rely on for a handheld tool without hardware additions. |
| Surgical optical trackers (pivot-calibration literature) [14][15] | Passive-marker stylus tip localisation | Pivot-calibration precision ~0.25 mm with an NDI Vicra optical tracker (Yaniv 2015); stylus-tip RMS ~1.1–1.6 mm in one optical/EM comparison; OptiTrack: stationary single marker < 0.06 mm variation vs 0.2 mm at a pointer tip (lever-arm amplification) — all from search-result summaries of the papers | Papers | Tip error is dominated by *orientation* error times lever arm (`e ~ L tan(alpha)`) [15]; calibrated tip in commercial tracking is still ~0.25 mm class. Our target (~1 mm) is not unreasonable but not generous. |
| AR measuring apps / "virtual caliper" searches [16] | `ARTapeMeasure.js` (two-point WebXR), Meta Quest "realmeasure" web sample with a two-controller caliper mode, `RealityCheck` (printed ArUco to *measure AR drift* on Android), `vuexr` (ArUco in a Vue app) | None are marker-tracked physical calipers | Various | **No open-source project combining a physical caliper, a camera-tracked tag and jaw-surface estimation was found** in three searches (limited search; absence is not proof). |
| Zeiss T-POINT / T-SCAN | Not found in my search | n/a | n/a | Not researched further; commercial concepts only. |

---

## 4. Explicit error calculation: tag pose to jaw-face position

### 4.1 Assumptions (all stated; change them and rerun the script in Appendix A)

| # | Assumption | Basis | Label |
|---|---|---|---|
| A1 | Camera = Pixel 10 Pro Fold main wide: 25 mm-equivalent focal length, f/1.7, ~82 deg field of view, 48 MP sensor; I assume the diagonal FoV is 82 deg and a 4:3 12 MP binned stream (4000x3000). Then f = (5000/2)/tan(41 deg) = **2884 px** (5768 px in the 48 MP mode). | O2 spec sheet (f/1.7, 25 mm) and Three device guide (82 deg) from a search summary; Google's own store page failed to load for me [17] | Secondary sources; true intrinsics must be read from `LENS_INTRINSIC_CALIBRATION` at runtime |
| A2 | Pinhole camera, perfect intrinsics and distortion removal, perfect tag geometry, perfect tag-to-jaw calibration | Lower bound; real systematic errors are added in §4.4 | Optimistic by construction |
| A3 | Four tag corners, independent Gaussian noise sigma_c per axis, in 12 MP pixels. Central value 0.25 px (range 0.1–1.0) | FMAC reports ~0.5 px systematic AprilTag bias on a webcam [2]; sharp, static, well-lit corners may reach ~0.1 px; blur raises it. | **HYPOTHESIS** — the single most important number to measure in Exp 13 |
| A4 | Tag detection-square side s = 20/25/30 mm; distance Z = 250/300/400 mm; plane tilted about the camera y axis by 0–75 deg; beam axis = tag x axis | Brief: ~20–30 mm tag, 25–40 cm | |
| A5 | Jaw tip at tag-frame (L, 0, -10 mm) with lever arm L = 20–160 mm; error evaluated at the tip | Tag on beam top; outside jaw faces within ~30–60 mm; depth-rod tip up to ~150 mm | PLAUSIBLE geometry |
| A6 | Method: first-order covariance, `Cov(d) = sigma^2 (J^T J)^-1` for the 6-DoF perturbation `d = (dtheta, dt)` in the camera frame (Cramer-Rao-like bound for an unbiased estimator); tip error `= (-[X_tip]x | I) d` | Standard PnP error propagation (same lever-arm form as e = L tan(alpha) in [15]) | Linear: breaks down at near-frontal tilt (ambiguity) |

The computation is pure Python (no numpy was available) in `/tmp/metrologie-research/wsf-scripts/pose_error_propagation.py`; the full source is in Appendix A so the numbers are reproducible. **I ran it; the tables below are its output.**

### 4.2 Results (1 sigma, mm; "tip3D" = RMS over x,y,z in camera axes; "along-beam" = component along the measurement axis)

**(a) Corner noise and distance — tag 25 mm, tilt 35 deg, L = 60 mm, f = 2884 px**

| sigma_c (px) | Z = 250 mm: tag px / rot (deg) / tip3D / along-beam | Z = 400 mm: tag px / rot / tip3D / along-beam |
|---|---|---|
| 0.10 | 288 / 0.066 / 0.12 / 0.045 | 180 / 0.106 / 0.27 / 0.12 |
| **0.25** | 288 / 0.165 / **0.30** / 0.11 | 180 / 0.265 / **0.67** / 0.30 |
| 0.50 | 288 / 0.331 / 0.59 / 0.22 | 180 / 0.530 / 1.34 / 0.60 |
| 1.00 | 288 / 0.662 / 1.18 / 0.45 | 180 / 1.061 / 2.67 / 1.19 |

(Z = 300 mm, sigma 0.25: tip3D 0.40 mm; lateral x/y ~0.13/0.10 mm; depth 0.39 mm — the tip error is dominated by depth, because range is the weakest-observed coordinate of a monocular tag.)

**(b) Tag size and distance — tilt 35 deg, sigma_c 0.25 px, L = 60 mm — tip3D (mm)**

| Tag side | Z = 250 | Z = 300 | Z = 400 |
|---|---|---|---|
| 20 mm | 0.37 | 0.50 | 0.84 |
| **25 mm** | 0.30 | 0.40 | 0.67 |
| 30 mm | 0.24 | 0.33 | 0.56 |

Tag side sweep at Z = 300 mm: 15 mm -> 0.67, 20 -> 0.50, 25 -> 0.40, 30 -> 0.33, 40 -> 0.25 mm. Roughly error ~ 1/s.

**(c) Viewing tilt (single coplanar tag) — 25 mm, Z = 300, sigma 0.25, L = 60**

| Tilt (deg) | 0 | 5 | 10 | 20 | 35 | 50 | 60 | 70 |
|---|---|---|---|---|---|---|---|---|
| Rotation sd about camera x,y (deg) | 1.43 | 0.80 | 0.46 | 0.24 | 0.135 | 0.093 | 0.077 | 0.067 |
| tip3D (mm) | 1.56 | 1.07 | 0.73 | 0.51 | 0.40 | 0.36 | 0.34 | 0.33 |
| along-beam (mm) | 0.26 | 0.13 | 0.06 | 0.08 | 0.16 | 0.23 | 0.26 | 0.29 |

Out-of-plane rotation error blows up toward face-on (1.4 deg at 0 deg tilt vs 0.13 deg at 35 deg) — this is the linearised shadow of the planar ambiguity, and the real behaviour at < 10 deg includes discrete flips this linear model cannot show. Beyond ~60 deg the tag foreshortens and detection fails in practice (not modelled; practitioner guidance suggests limiting to 60–100 deg depending on setup [1], unverified for our case).

**(d) Lever arm — tag 25 mm, Z = 300, tilt 35, sigma 0.25** — tip3D: L = 20 mm 0.33; 40 mm 0.37; 60 mm 0.40; 100 mm 0.48; 160 mm 0.62. At this tilt, orientation error (0.135 deg = 2.4 mrad) times L is small relative to depth error; lever arm matters more at the poorly conditioned tilts. The along-beam component is independent of L (0.16 mm).

**(e) Multi-tag rigid body (same model, extra corners):** two coplanar 25 mm tags 40 mm apart: tip3D 0.175 mm at 0 deg tilt (vs 1.56 single), 0.285 at 10 deg, 0.23 at 35 deg (vs 0.40). Two non-coplanar tags (second on a perpendicular face, approximated): ~0.18 mm independent of tilt (0 / 10 / 35 deg), rotation total ~0.065 deg. (The second-tag geometry in the script is approximate; use as indicative, VERIFIED arithmetic / PLAUSIBLE design.)

**(f) Resolution of the stream actually used** — error is exactly proportional to 1/f at fixed sigma_c in pixels (reference case 25 mm, 300 mm, tilt 35, L 60: 0.40 mm at f = 2884):

| Stream | f (px, same FoV assumed) | tag size in image | tip3D |
|---|---|---|---|
| 640x480 (ARCore CPU stream [12]) | 461 | 38 px | **~2.5 mm** |
| 1920x1080 | 1384 | 115 px | **~0.84 mm** |
| 4000x3000 | 2884 | 240 px | 0.40 mm |
| 8000x6000 (48 MP; sigma doubles to 0.5 px in 48 MP pixels) | 5768 | 480 px | 0.40 mm (no gain unless noise is optics-limited < 0.5 px) |

The 640x480 case also approaches FMAC's detection limits (STag < 40 px poorly detected; TopoTag needs > 50 px [2]) — an AprilTag 36h11 at 38 px is only ~4.8 px per module. **Conclusion: use >= 1080p, preferably 12 MP crops around the tag.**

### 4.3 Rotation error times lever arm (small-angle, mm)

| Rotation error | L = 30 mm | L = 60 mm | L = 100 mm | L = 160 mm |
|---|---|---|---|---|
| 0.1 deg | 0.05 | 0.10 | 0.17 | 0.28 |
| 0.25 deg | 0.13 | 0.26 | 0.44 | 0.70 |
| 0.5 deg | 0.26 | 0.52 | 0.87 | 1.40 |
| 1 deg | 0.52 | 1.05 | 1.75 | 2.79 |
| 2 deg | 1.05 | 2.09 | 3.49 | 5.59 |
| 5 deg | 2.6 | 5.2 | 8.7 | 14.0 |

Rules of thumb: the tag must be rotated < 0.5 deg-class accurate for sub-0.5 mm tip error at 60 mm; mount the tag as close to the jaws as practical; the depth-rod tip (L ~ 150 mm) is the worst case.

### 4.4 Systematic error contributions not in the model (1 sigma guesses; all HYPOTHESIS until measured)

| Source | Magnitude | Effect | Mitigation |
|---|---|---|---|
| Focal-length error dZ/Z = df/f + ds/s | 0.2–0.5% | 0.6–1.5 mm in depth at 300 mm; lateral error scales with off-axis offset (0.5% of 100 mm = 0.5 mm) | Own ChArUco calibration at the working focus ([CALIBRATION.md](CALIBRATION.md)); compute caliper-tag and board poses **in the same image** so scale errors are common-mode |
| Printed tag scale/shape error | 0.1–0.5% paper print; FDM multicolour edges +/-0.1–0.2 mm on 25 mm = 0.4–0.8% | Same 1:1 mapping into depth | Self-calibrate tag corner coordinates (D-POINT does this with a >= 15 photo script [8]); measure the tag with the caliper |
| Principal point / OIS lens shift | Unquantified for Pixel; OIS is reported to change intrinsics [26]; Android defines `STATISTICS_LENS_INTRINSICS_SAMPLES` for intra-frame intrinsics changes "OIS could be the main driver", >= 200 Hz sampling "considered sufficient" [11] | A 50 px principal-point shift at 9.6 px/mm = 5 mm lateral if uncompensated | Phone on a stand; set OIS/EIS off for the tag stream; calibrate in the same mode; or read per-frame `LENS_INTRINSIC_CALIBRATION` |
| Motion blur | blur px = v t f / Z. v = 50 mm/s, t = 1/250 s: 0.2 mm -> **1.9 px** at 9.6 px/mm; v = 20 mm/s, t = 1/500: 0.38 px | Blur biases and noises corners; AprilTag2 reportedly fails beyond Gaussian sigma ~3 px in simulation [circle-tracking paper via search] | Capture only on a "stable" tag (tag centre speed < 5 mm/s for 150–300 ms), exposure <= 1/500 s with ISO raised, lock exposure |
| Rolling shutter | Skew = v x readout time. Readout time is device-specific (Camera2 exposes a rolling-shutter skew metadata key; not verified on Pixel by me) | D-POINT needed an explicit 2D motion-model correction for fast stylus motion [8]; for a *held-still* caliper the effect vanishes | Stationary capture policy; log skew |
| Glare / specular | Glossy print or polished steel saturates modules | Missed detections, biased corners | Matte-laminate-free matte paper or matte-black/white FDM filament; tag placed away from the polished beam face; diffuse light |
| Hand occlusion | Palm/thumb cover the slider; tag on the beam top is least often covered | Tag lost; wrong partial pose | Two-face roof mount (§5.2), per-frame tag validity check (all 4 corners, reprojection RMS < 0.5 px) |
| Tag-to-jaw calibration residual | 0.15–0.3 mm (pivot-calibration literature ~0.25 mm precision with a commercial tracker [14]) | Adds directly | [CALIBRATION.md](CALIBRATION.md) §3 |
| Slider/beam play | Typically a few tens of microns at the jaw | Small | Ignore at this level; use force-limited contact |

### 4.5 Putting it together: jaw-face localisation budget (HYPOTHESIS)

Reference case: 25 mm tags, Z = 300 mm, 12 MP stream, static caliper, matte print, own intrinsics, tilt 20–45 deg.

| Term | Single coplanar tag | Two-face roof | Note |
|---|---|---|---|
| Random pose (sigma_c 0.25 px) | 0.40 | 0.18 | §4.2 e |
| Tag-to-jaw calibration | 0.20 | 0.20 | pivot RMS target <= 0.3 |
| Intrinsics/scale (common-mode with board) | 0.5 | 0.5 | 0.2 if board and tag share the image |
| Tag geometry (after self-calibration) | 0.1 | 0.1 | |
| Residual blur/rolling shutter | 0.15 | 0.15 | static capture |
| **RSS total (3D)** | **~0.75 mm** | **~0.65 mm** | within a factor ~2 either way: **0.4–1.5 mm** |

Interpretation: the jaw-face positions are known to roughly +/-1 mm (1 sigma, 3D, depth-heavy). In the image plane (what the viewfinder overlay shows) it should be ~0.2–0.5 mm. That is sufficient to decide that the jaw is on the left or right hole of two holes 10 mm apart, or on an edge versus a face (Level 6), but **not** sufficient to distinguish features < ~3–4 mm apart, nor to refine the measured dimension itself. This also means **depth (distance from camera) of the jaws is the weakest component, and the object frame must be known in the *same* camera frame** — which favours board/mat fiducials in the same image over SLAM-world poses, whose drift is in a different error class (outside WS-F scope).

---

## 5. Rigid-body design

### 5.1 Principles
1. Tags small enough to not hinder use, large enough for >= 100 px across at 1080p, i.e. >= 20 mm at 30 cm (1080p f ~ 1384 px: 115 px for 25 mm at 300 mm).
2. Rigid carrier, no soft joints, mass < ~10 g (a heavier flag shifts the balance and tempts the user to hold it).
3. Faces tilted away from face-on; avoid any single viewing direction in the < 10 deg zone.
4. Rigid transform tag(s) -> caliper is **calibrated per mount**, not assumed from CAD (FDM tolerance, remount repeatability), see [CALIBRATION.md](CALIBRATION.md).
5. Tag(s) on the **beam** (the part that stays still in the user's hand and carries the fixed jaw) as default; optional second tag on the slider gives an independent vision-measured jaw separation as a consistency check on the Bluetooth stream (difference > ~1.5 mm flags a stale/mismatched reading) — PLAUSIBLE.

### 5.2 Candidate geometries

| Design | Tags | Pros | Cons | Verdict |
|---|---|---|---|---|
| Flat patch on beam | 1 coplanar | Simplest, tiny | Face-on weak zone; ambiguity; glare from beam | Baseline for Exp 13 only |
| **Roof / "V" bracket** | 2 tags on two faces tilted +/-25–35 deg about the beam axis | At least one face in a good tilt range; non-coplanar so ambiguity resolvable; redundancy under partial occlusion | Slightly bulkier; needs calibration | **Recommended default** |
| Flag with 3 faces (prism, cap) | 3 | Wider viewing cone (phone-in-hand) | Mass, reach, awkward | Optional |
| Cube | 5 | Omnidirectional | Too large for a caliper beam | Not for calipers; fits a turntable object or depth-gauge tool |
| ChArUco-style strip along beam | 1 long board | Large baseline along beam axis -> excellent in-plane rotation | Needs ~150 mm of beam; hand obscures | Evaluate for fixed-stand use |

Orientation convention: tag frame T, caliper frame C (origin at fixed-jaw measuring face at zero, x along the measurement axis, y along jaw depth, z normal), see §6.

---

## 6. Per-mode jaw geometry and jaw-surface positions

Definitions: `s` = Bluetooth-reported scale reading in the active mode (mm, incl. zero offset z0 determined at calibration); `u` = unit vector along the beam axis (+ = slider opening direction) in frame C; `T_cam<-tag` from PnP; `T_tag<-C` from calibration. Every measuring feature is rigidly on the beam (A) or on the slider (B); slider features move as `p(s) = p(0) + s u`. Then any feature point in camera coordinates is

`P_cam = T_cam<-tag * T_tag<-C * [p_A or p_B(0) + s u]`.

```mermaid
flowchart LR
  CAM[Camera frame] -- "PnP, 6 DoF + covariance" --> TAG[Tag / roof frame]
  TAG -- "calibrated rigid transform, per mount" --> C[Caliper frame C]
  C -- "beam features fixed" --> A[Fixed jaw faces / beam end face]
  C -- "slider features p(0)+s*u" --> B[Moving jaw faces / depth rod tip]
  BT[Bluetooth reading s, mode] --> B
  BOARD[Board / mat frame] -- "PnP in same image" --> CAM
  A --> OBJ[Object frame = board frame]
  B --> OBJ
```

| Mode | Measuring surfaces (PLAUSIBLE generic design; **verify per caliper model during calibration**) | Position model | Notes / failure modes |
|---|---|---|---|
| **Outside** (lower jaws) | Fixed face plane x = 0, normal +x; movable face plane x = s, normal -x; contact patch within jaw depth y in [0, ~40 mm] and jaw thickness | Two planes + patch extent. Face centre point = patch centre | Jaw tilt and the cosine error (§VALIDATION) change the *effective* contact line; plane normal needs calibration to within ~0.5 deg for sub-mm patch positioning |
| **Inside** (upper knife-edge jaws) | Generic design: upper jaw faces point outward, fixed upper face at x = 0 (normal -x), movable at x = s (normal +x), displaced in y toward the jaw tips; many calipers include a built-in jaw-width offset so the display equals the inside dimension | Same planes with reversed normals + y offset (calibrate) | Reading may include a fixed offset (`t_in`); confirm using a setting ring or inside-dimension gauge. The jaws are at the *far end* from the tag: lever arm 60–100 mm |
| **Depth rod** | Reference = beam end face E (rests on the reference surface); probe tip = E + s u along the beam axis | Point (tip) + reference plane (E). Tip lever arm up to ~150 mm | Most sensitive to tag rotation error; tip must be perpendicular to the bottom surface — ambiguity about which end is the reference. Verify slider-travel direction sign |
| **Step** | A pair of faces on slider and beam used against a step; geometry differs between models | Generic `PlanePair(mode)` with per-mode rigid offsets | **Not modelled generically.** Do not hard-code; learn offsets per caliper in calibration |

**Association logic (PLAUSIBLE):** for a candidate feature F with position covariance Sigma_F (from the board/object model), compute the Mahalanobis distance of the jaw-face contact patch to F in the camera frame, using `Sigma = Sigma_pose_propagated + Sigma_cal + Sigma_F`. Accept automatic association only if the best candidate has d < 3 and the second best has d > 6 (thresholds HYPOTHESIS); otherwise ask the user to select. Always store the covariance and the candidate ranking with the measurement (provenance, brief §6).

**Auto-capture eligibility (Level 6):** BLE reading stable (unchanged within +/-1 count for >= 300 ms), tag visible with ambiguity ratio OK, tag speed < 5 mm/s, jaw-face planes within tolerance of the feature plane (perpendicularity < ~3 deg for outside mode), and unique association. Still require the data-button or voice confirmation until false-capture rate is measured.

---

## 7. Level ladder (brief §13) with go / no-go criteria

| Level | Capability | Expected performance (evidence status) | Complexity | Dependencies | Go criterion | No-go / fallback |
|---|---|---|---|---|---|---|
| **1 Guided capture** | Highlight required measurement; next BT reading -> that slot | 0 vision error (pure UX). DEMONSTRATED concept in other apps (WS-A) | Low | BLE driver (WS-B) | MVP baseline; ship | n/a |
| **2 Confirmed capture** | User confirms feature and reading | Association error = human error; ~0 | Low | Level 1 | Ship | n/a |
| **3 Visual instrument recognition** | Detect a caliper-ish object / hand and approximate location | Centimetre-level; ML detector; **no evidence gathered by me** (WS-D) | Medium | model, dataset | Optional | If < 90% detection in a test set, drop — Level 4 tags are more reliable |
| **4 Fiducial tracking** | Tag pose in camera frame | tag centre sd ~0.1–0.4 mm, rotation ~0.1–0.3 deg at Z = 300, 12 MP (HYPOTHESIS, §4) | Medium (detector, camera pipeline, ambiguity handling) | OpenCV/AprilTag, calibrated camera, high-res stream | **Exp 13 GO:** detection >= 95% of static frames in 25–40 cm, tilt 15–60 deg; static jitter sd (tag centre) <= 0.3 mm lateral, <= 0.8 mm depth at 12 MP; ambiguity flips < 2% of frames; reprojection RMS < 0.5 px | **NO-GO** if jitter > 2 mm or flips > 5%: ship without tracking (Levels 1-2) |
| **5 Calibrated jaw tracking** | Jaw-face / rod-tip positions from tag + BT reading + calibration + mode | tip error ~0.6–1.2 mm 1 sigma 3D (HYPOTHESIS, §4.5) | High (calibration UX, per-mode geometry, mount repeatability) | Level 4, [CALIBRATION.md](CALIBRATION.md) procedure | **Exp 14 GO:** touch 5 known conical seats x 20 poses each; RMS 3D error <= 1.0 mm, 95th percentile <= 2.0 mm; stretch <= 0.5 mm; repeat-mount recalibration < 2 min | NO-GO if RMS > 2 mm: keep Level 4 as visual hint only (overlay of the caliper, no automatic association) |
| **6 Intelligent capture** | Auto-association + auto-capture when correctly positioned | Correct association for features >= 10 mm apart at >= 95% (HYPOTHESIS) | Very high (UX, false-positive control) | Level 5 + object-relative frame (WS-C/WS-G) | **Exp 15 GO:** >= 200 trials, >= 95% correct association for feature spacing >= 10 mm, false auto-capture <= 1%, with confirmation still required | NO-GO: ship Level 2 + "suggested association" prompts |

Verdict versus the brief: Levels 1-2 are the MVP (the brief agrees). Levels 4-6 are research-grade and **must not be on the MVP critical path** (brief §22 agrees).

---

## 8. Camera pipeline and Android availability

| Item | Finding | Label |
|---|---|---|
| ARCore camera config | CameraConfig exposes camera ID, FPS (30/60), CPU image size, GPU texture size, depth/stereo usage; no resolutions listed on the page [12] | VERIFIED (page) |
| ARCore shared camera | Default: one 1x YUV CPU stream "currently always 640x480" for motion tracking + a GPU stream (~1920x1080); high-end phones can add a second YUV stream (e.g. 1920x1080) and an occasional high-res (e.g. 12 MP) JPEG still; custom surfaces via `setAppSurfaces()`; extra surfaces cost performance [12] | VERIFIED (doc) |
| Consequence | Tag tracking on ARCore's own CPU frames would be ~6x worse (§4.2 f). Use shared camera with a 1080p+ stream or a separate pipeline | PLAUSIBLE |
| Whether Pixel 10 Pro Fold supports shared-camera extra high-res streams and ARCore concurrently with tag detection at 30 fps | **Not verified**; Experiment needed | OPEN |
| Camera2 intrinsics | `LENS_INTRINSIC_CALIBRATION` [fx, fy, cx, cy, s] in pre-correction active-array pixels; optional ("may be null on some devices"); `LENS_DISTORTION` Brown-Conrady (3 radial + 2 tangential), optional; `LENS_DISTORTION_COEFFICIENTS` / `..._PARAMETERS` preferred [11] | VERIFIED (docs) |
| OpenCV on Android | OpenCV Android SDK/AAR exists; `ArucoDetector`, `solvePnP`/`solvePnPGeneric`, `calibrateCamera`, ChArUco in core `objdetect`/`calib3d` (4.x header inspected) [5]. Maven Central coordinates **not verified** | VERIFIED (headers) / OPEN (packaging) |
| AprilTag native | C library, CMake build, BSD-2; Android build not attempted by me; no authoritative maintained Android port found (searches returned only generic forks) | OPEN |
| GrapheneOS | OpenCV/AprilTag are self-contained native libraries, no Google Play Services needed; ARCore Augmented Images would need Play Services for AR (WS-C owns GrapheneOS findings) | PLAUSIBLE |
| Latency | AprilTag detection speed on Pixel not measured; README says `quad_decimate` trades speed vs small-tag range [4] | OPEN |

Recommended pipeline: Camera2 (or shared camera) 12 MP / 1080p YUV stream with AF locked, OIS/EIS off for the tag stream, fixed exposure <= 1/500 s -> detect at reduced resolution to find ROI -> re-detect at full resolution inside ROI with `quad_decimate = 1` -> corner refine -> both IPPE solutions + LM refinement over all visible corners of all tags -> covariance from the reprojection Jacobian -> publish `{pose, covariance, ambiguity ratio, tag_ids, timestamp, intrinsics_version}`.

---

## 9. Experiments 13–15 (brief §20)

| | **Exp 13 — Track a caliper with a printable fiducial** | **Exp 14 — Estimate jaw-surface locations** | **Exp 15 — Auto-associate a reading with a feature** |
|---|---|---|---|
| Hypothesis | A 25 mm tag36h11/41h12 on a caliper gives stable pose (centre sd <= 0.3 mm lateral, <= 0.8 mm depth, rotation <= 0.3 deg) at 25–40 cm on the Pixel main camera at 12 MP | Tag pose + BT reading + calibrated transform give jaw-face/rod-tip positions within 1 mm RMS | Jaw-face positions + object-frame features allow >= 95% correct association for features >= 10 mm apart |
| Hardware | Pixel 10 Pro Fold (GrapheneOS), phone stand, any BLE caliper (WS-B), printed tags (paper on printed carrier and FDM multicolour), ChArUco board, desk lamp | + calibration plate with 5–8 conical seats, gauge block or setting ring, the roof mount | + test plate with holes/edges at 5/10/20 mm spacing, a ChArUco-framed mat |
| Software | Camera2 12 MP stream, OpenCV 5.x (Android SDK) and/or AprilTag C lib via NDK, logging of raw corners; offline Python analysis | Pivot/touch calibration solver (CALIBRATION.md §3); jaw-face model | Association engine with covariances; user confirm UI |
| Approach | 3 sessions x 5 distances x 5 tilts x 3 lighting conditions x 30 static frames; plus 20 slow-motion passes; log corner positions, pose, ambiguity ratio, blur; compare tag36h11 vs 41h12 vs ArUco dictionary; compare 640x480 / 1080p / 12 MP | 20 poses x 5 seats; outside jaw closed on a gauge block placed on the plate; repeated after remounting | 200 trials: operator places jaws on one of N labelled features; ground truth from the label |
| Success | Detection >= 95%; jitter limits above; flips < 2%; estimated sigma_c (px) recorded; model-vs-measurement ratio within 2x | RMS <= 1.0 mm, 95th <= 2.0 mm; remount recalibration < 2 min; calibration residual <= 0.3 mm | >= 95% correct, false auto-capture <= 1% |
| Limitations | Static only; no motion | Single caliper model | Depends on object-frame accuracy (WS-C/G) |
| Complexity | Low–medium (2–4 person-days) | Medium (5–8) | High (10+) |
| Dependencies | Camera access on GrapheneOS (WS-C), a BLE caliper for Exp 14 | Exp 13 GO | Exp 14 GO, object frame |
| Architecture implications | Camera pipeline must allow a dedicated high-res stream; pose service publishes covariance | Calibration store (`T_tag<-C`, per mount/caliper/mode) in the project format | Planner needs feature uncertainty; provenance records candidates |
| Go / no-go | §7 Level 4 | §7 Level 5 | §7 Level 6 |
| Risk rank | **High value, low cost: run first of the three** | Medium | Lowest priority; depends on others |

---

## 10. Contradictions and challenges to the brief

1. Brief §13 lists Level 4 as a given path; evidence shows the **camera stream resolution** (ARCore CPU 640x480) makes the naive integration ~6x worse than a dedicated 12 MP stream.
2. Brief lists "AprilTag, ArUco, ChArUco" as peers. For a 25 mm tag on the caliper only AprilTag-family (tag36h11/41h12) has solid benchmark support; ChArUco belongs on the board; default OpenCV ArUco corners are noticeably worse [2][3][5].
3. "Printable fiducial attachment" feasibility: the tag *carrier* is printable; the tag *artwork* should preferably be a printed paper/vinyl label with self-calibrated geometry. Multicolour FDM tags are plausible but unproven (see [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md)).
4. Object-relative tracking via board/mat fiducials is an alternative to SLAM-only anchors and supports Level 5/6 better; it should be evaluated in Phase 2/3, not Phase 7.

---

## Recommendations

1. Run Exp 13 immediately as a 2–4 day spike (printed tag on a pencil/caliper, fixed phone, 12 MP stream, tag36h11 + 41h12 + OpenCV AprilTag dictionary). Its main output is the measured sigma_c (px) and jitter, which replaces the largest assumption in §4.
2. Default instrument fiducial: roof bracket with two AprilTag faces tilted +/-25–35 deg, 25 mm detection squares, matte paper labels on a rigid printed carrier, per-mount calibration. Keep a flat single-tag option only as baseline.
3. Always request both PnP solutions (IPPE_SQUARE / `solvePnPGeneric`), keep the ambiguity ratio, and publish pose + covariance — never a bare matrix.
4. Run tag tracking on its own >= 1080p (ideally 12 MP ROI) Camera2/shared-camera stream with fixed focus and OIS/EIS off; do not use ARCore's 640x480 CPU image for tag pose.
5. Compute caliper-tag and board/mat poses in the same image so intrinsic/scale errors are common-mode; evaluate a ChArUco mat as the object frame early (Phase 2/3).
6. Treat Level 5/6 as research behind a feature flag; MVP = Levels 1–2 (brief agrees).
7. Store per mount: `T_tag<-C`, calibration residual, tag geometry, intrinsics version, and per-measurement pose covariance + candidate association list (data-model change for WS-H).
8. Use the capture-eligibility rule (stable BLE + static tag + unambiguous pose) even before any automatic association exists; it improves manual capture quality.

## Open questions / unverified

- Real corner noise sigma_c of AprilTag at 20–30 mm, 25–40 cm on this phone (Exp 13).
- Whether the Pixel 10 Pro Fold main camera focuses at 25 cm (query `LENS_INFO_MINIMUM_FOCUS_DISTANCE`), true FoV/intrinsics, OIS-on vs OIS-off intrinsics changes, and shared-camera extra-stream support.
- Whether tagStandard41h12 is less accurate than tag36h11 at equal size (Krogius IROS 2019 not readable by my tools).
- AprilTag/OpenCV detection latency on the Pixel at 12 MP.
- Exact caliper-mode geometry (inside offset, step) for the specific cheap BLE calipers WS-B recommends; I only describe a generic design.
- Upstream STag, RuneTag, TopoTag, apriltag-imgs licences not checked.
- Creaform HandyPROBE figures were read via search-result summaries, not the datasheet; Zeiss tracked-probe data not found.
- No monocular-tag tracked-pointer study with measured tip errors was found; my §4 numbers are first-order model predictions only.
- Disk space on the research machine ran out late in the session, so I could not re-run the script for extra sweeps (the 640x480/1080p scaling in §4.2 f is exact by 1/f proportionality, not a re-run).

---

## Appendix A — error-propagation script (pure Python)

Run as `python3 -I pose_error_propagation.py`. It was executed to produce §4.2 (a)–(e).

```python
import math

def skew(v):
    x, y, z = v
    return [[0, -z, y], [z, 0, -x], [-y, x, 0]]
def matmul(A, B):
    return [[sum(A[i][k]*B[k][j] for k in range(len(B))) for j in range(len(B[0]))] for i in range(len(A))]
def T(A): return [list(r) for r in zip(*A)]
def inv(M):
    n = len(M); A = [r[:] + [1.0 if i == j else 0.0 for j in range(n)] for i, r in enumerate(M)]
    for c in range(n):
        p = max(range(c, n), key=lambda r: abs(A[r][c])); A[c], A[p] = A[p], A[c]
        d = A[c][c]; A[c] = [x/d for x in A[c]]
        for r in range(n):
            if r != c:
                f = A[r][c]; A[r] = [a - f*b for a, b in zip(A[r], A[c])]
    return [r[n:] for r in A]
def rot_y(a):
    c, s = math.cos(a), math.sin(a); return [[c, 0, s], [0, 1, 0], [-s, 0, c]]
def mv(R, v): return [sum(R[i][k]*v[k] for k in range(3)) for i in range(3)]

def analyse(tag_mm, Z, tilt_deg, sigma_px, f_px, lever_mm, offplane_mm=-10.0, extra_pts=None):
    R = rot_y(math.radians(tilt_deg)); h = tag_mm/2.0
    pts = [(-h, h, 0), (h, h, 0), (h, -h, 0), (-h, -h, 0)] + (extra_pts or [])
    t = [0.0, 0.0, Z]; J = []
    for p in pts:
        Xc = [a+b for a, b in zip(mv(R, p), t)]; X, Y, Zc = Xc
        du = [[f_px/Zc, 0, -f_px*X/Zc**2], [0, f_px/Zc, -f_px*Y/Zc**2]]
        dX = [[-e for e in row] for row in skew(Xc)]
        dXdd = [dX[i] + [1.0 if i == j else 0.0 for j in range(3)] for i in range(3)]
        J.extend(matmul(du, dXdd))
    P = [[sigma_px**2*e for e in row] for row in inv(matmul(T(J), J))]
    Xtip = [a+b for a, b in zip(mv(R, (lever_mm, 0.0, offplane_mm)), t)]
    A = [[-e for e in r] for r in skew(Xtip)]
    A = [A[i] + [1.0 if i == j else 0.0 for j in range(3)] for i in range(3)]
    C = matmul(matmul(A, P), T(A))
    beam = mv(R, (1, 0, 0))
    var_beam = sum(beam[i]*C[i][j]*beam[j] for i in range(3) for j in range(3))
    return {'tip_3d_rms': math.sqrt(C[0][0]+C[1][1]+C[2][2]),
            'tip_along_beam': math.sqrt(max(var_beam, 0)),
            'rot_total_deg': math.degrees(math.sqrt(P[0][0]+P[1][1]+P[2][2])),
            'tag_px': f_px*tag_mm/Z}

# Example: analyse(25, 300, 35, 0.25, 2884.0, 60) -> tip_3d_rms ~0.40 mm
```
