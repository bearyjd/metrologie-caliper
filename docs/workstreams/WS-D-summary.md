# WS-D summary: feature recognition, reconstruction, measurement fusion

Docs: `docs/FEATURE_RECOGNITION.md`, `docs/RECONSTRUCTION_OPTIONS.md`, `docs/MEASUREMENT_FUSION.md`, `docs/sources/WS-D.md`. Date 2026-12-06.

## Top findings
1. **No verified evidence of sub-millimetre phone-only 3D accuracy on small mechanical parts.** Verified comparators: LiDAR phone depth about +-1 cm for objects over 10 cm, detection limit ~5 cm (Luetzenburg 2021); 2DGS best-case DTU Chamfer 0.80 (lab capture, GPU); monocular metric depth 4-14% relative error on room-scale benchmarks (MoGe-2 paper); phone photogrammetry 1-5 mm from low-quality sources and ~1-2 mm in human-body studies. Not found: any ARCore Depth accuracy-vs-distance study at mm level (Google gives only "best 0.5-5 m").
2. **ARCore depth cannot recognise holes/slots/chamfers/threads on parts under ~100 mm** (depth footprint of a few mm per pixel, cm-level noise). It is good for object frame, extents, planes, coverage feedback.
3. **Most accurate phone-only route for plates/brackets is a calibrated near-orthographic 2D photo on a ChArUco board** (HYPOTHESIS, ~0.05-0.15 mm if corrected). Two non-obvious error terms: height of the measured face above the board plane (t/Z: 2% for 6 mm at 300 mm) and top-vs-bottom hole-edge parallax (1 mm for t=6, 50 mm off-axis). No phone benchmark exists; run the experiment first.
4. **Caliper dominates final accuracy for measured dimensions.** NPL worked budget (opened the PDF): 0.02 mm-spec caliper gives u_c = 0.018 mm, U = 0.035 mm (k=2); +-0.03 mm caliper about U = 0.044 mm; inside jaws on small holes add B^2/(2d) error (0.016 mm at 8 mm, 0.042 mm at 3 mm). Repeats cannot go below ~0.015 mm (1 sigma).
5. **Fusion design:** soft-constraint MAP least squares in CAD-parameter space with covariance, hard-constrain only at export; scale from a caliper-verified ChArUco board (preferred) or heterogeneity-tested (Cochran Q) caliper ratios; closure redundancy for outlier detection; never deform meshes. Worked examples in the doc (8.3 vs 8.02 gives 8.023 +- 0.020; z=1.39; three-feature scale 0.978 +- 0.0056, Q=0.28; closure misclosure z=4.25).
6. **Learned CAD reconstruction is research-only and licence-poisoned for an AGPL app:** CAD-Recode (CC BY-NC code+weights), cadrille (Apache code, NC weights), Point2CAD (LICENSE file Apache vs README CC-BY-NC), ParSeNet (no licence), UniDepth (NC), Depth Anything V2 Base/Large/Giant (NC). Usable permissive: SPFN, Point2Cyl (MIT), MoGe code (MIT), Metric3D (BSD-2), SAM2/EdgeTAM/MobileSAM (Apache-2.0), COLMAP (BSD), Open3D (MIT).
7. **VLMs: modest value.** Quantitative spatial reasoning is weak (Q-Spatial); ML Kit Prompt API (Gemini Nano) is beta, quota-limited, 4k-token window and refuses unlocked bootloaders; GrapheneOS behaviour unverified.

## Key recommendations
- Order of experiments: (a) 2D calibrated-board hole/outline accuracy; (b) ARCore raw-depth bias/sigma vs distance with confidence filtering on a gauge plate (this would be the first such published Pixel number); (c) 3-part photogrammetry validation with/without board scale.
- Recognition = proposal + association; use confirm/reject/correct lifecycle; every proposal carries basis and uncertainty.
- Implement own plane/cylinder/sphere RANSAC + Gauss-Newton + covariance (Ceres/Eigen); CGAL Efficient RANSAC is GPL-3.0+ (combinable with AGPL) but heavy for Android.
- Workstation companion on COLMAP (BSD); OpenMVS is AGPL-3.0; AliceVision/OpenMVG MPL-2.0.
- Printable caliper-verified fiducial board plus raised-height tiles (WS-F fixture design).

## Contradictions with the brief
- Brief example (phone estimate 8.3 mm, hole) is only plausible from a calibrated 2D view; depth or monocular nets cannot see such a hole.
- Brief §11 treats ARCore depth/TSDF as a main route to "approximate geometry"; evidence supports only cm-level extent/planes.
- "Professional metrology" and sub-0.1 mm phone-derived geometry are unsupported; mating-part tier is borderline and only for caliper-measured dimensions under good practice.

## Other workstreams must know
- WS-B: need real BLE caliper models, their *specified* MPE and resolution (the +-0.03 mm cheap-caliper figure is unverified); jaw type metadata (outside/inside/depth) matters for correction.
- WS-C: Pixel 10 Pro Fold depth hardware (ToF?), depth image resolution, tele lens parameters, Camera2 OIS/focus lock, intrinsics reporting; AICore/GrapheneOS compatibility for Gemini Nano; LiteRT Tensor SDK is beta, sign-up gated, needs Ubuntu 22.04 + Bazel.
- WS-E: fusion outputs `Sigma_theta`, rank/null-space and redundancy numbers; planner should request closure measurements and choose datums to avoid chain accumulation.
- WS-F: calibration protocol must measure per-instrument sigma, inside-jaw offsets, soft-material force effect; fixtures at part height.
- WS-G: NC licences (CAD-Recode, cadrille weights, Point2CAD, UniDepth, DAv2 B/L/G), Apple Depth Pro licence, Gemma terms, ParSeNet no-licence, CGAL GPL.

## Unresolved risks
- Pixel Tensor latency/battery/thermal for any on-device model: unmeasured, no public numbers found.
- Intrinsics stability (OIS, focus breathing) on the Pixel camera: unverified.
- The vision sigmas (0.05-0.3 mm) used in worked examples are hypotheses, not measurements.
- Shell/disk failure late in the session: no code was run; worked numbers were hand-checked and should be unit-tested.
