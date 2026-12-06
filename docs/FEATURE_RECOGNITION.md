# Geometric feature recognition (WS-D, brief §10)

Date: 2026-12-06. Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE (see `_RULES.md`). Source ids `S#`/`R#` refer to `docs/sources/WS-D.md`.

## 1. Bottom line

1. For small mechanical parts (plates, brackets, blocks, bushings), the most accurate smartphone-only recognition route is **2D, not 3D**: a calibrated, near-orthographic photo of the part on a printed fiducial board, with sub-pixel edge and ellipse fitting. I could not find a published phone benchmark for this; the claim rests on an error budget I derive in §3 (PLAUSIBLE, needs experiment). It is the only phone-only route whose *pixel footprint* (about 0.1 mm/px at 300 mm, using an assumed focal length of about 3000 px) is smaller than the features of interest.
2. **ARCore depth cannot recognise holes, slots, chamfers, fillets or threads on parts under about 100 mm.** Google documents no error figures, only "most accurate at 0.5 to 5 m" (S1). The best peer-reviewed phone-depth comparator I found (LiDAR iPhone/iPad, S3) gives about +-1 cm for objects larger than 10 cm and a ~5 cm detection limit. ARCore on a non-LiDAR phone should be assumed no better (PLAUSIBLE; Pixel 10 Pro Fold depth hardware is WS-C's question). Depth is useful for planes, object extent, and coarse object-relative frames.
3. Learned parametric/CAD reconstruction (Point2CAD, ParSeNet, SPFN, CAD-Recode, cadrille, Point2Cyl) is **research-grade, trained on clean synthetic CAD data, GPU-only, and mostly non-commercial licensed** (§6). None is viable on-phone; none is safe to bundle in an AGPL app. Use as an optional workstation "suggest only" plugin at most.
4. Vision-language models give modest value: class-level hints and reading printed markings. They do not give metric values (S20). On-device Gemini Nano via ML Kit needs AICore and refuses unlocked bootloaders (S21); its behaviour on GrapheneOS is unverified.
5. The brief's own example (phone estimate 8.3 mm vs caliper 8.02 mm) is plausible only for a 2D calibrated view. From depth or monocular networks, a hole of that size is not observable at all (§4, §5).
6. The correct role of recognition in this product is **proposal + association**, not measurement: find candidate features, name them, locate them so that a caliper reading can be attached to the right one, and give a first-guess value with an honest uncertainty. The caliper supplies the number (see `MEASUREMENT_FUSION.md`).

## 2. Approaches evaluated

### 2.1 Classical 2D computer vision (phone RGB)

| Technique | Use | Notes | Licence/availability |
|---|---|---|---|
| Camera calibration + undistortion (ChArUco/chessboard) | foundation for any 2D metrology | OpenCV states ArUco corners are imprecise even with sub-pixel refinement; ChArUco/chessboard corners are the precision choice; turn marker corner refinement off for ChArUco (S16, VERIFIED docs). Smartphone intrinsics are reported less stable than DSLR (S19, search-summary only) | OpenCV Apache-2.0 (raw licence fetched) |
| Homography from board plane | metric rectification of the board plane | exact only for points *in the board plane*; see height error in §3.2 | - |
| Edge detection with sub-pixel refinement (gradient-based, Canny + parabolic/ERF edge fit) | edge locations to ~0.1-0.3 px | PLAUSIBLE (standard practice, no phone benchmark found) | OpenCV |
| Line detection (LSD/EDLines/Hough) | straight edges, rectangle/slot sides | proposals only | OpenCV |
| Circle/ellipse detection (Hough, EDCircles, or edge-point RANSAC + algebraic/geometric ellipse fit) | holes, cylinder ends | Fitted ellipse centre is not the projected circle centre under oblique views (S18); lens-distortion-induced conic bias can dominate (S17). Both vanish when the view is near-normal and the image is undistorted first | OpenCV |
| Contour/shape classification of the part outline | plate vs block vs L-bracket; slot = two parallel lines + two semicircles | rule-based, deterministic, explainable | own code |
| Segmentation (SAM-family) | ROI proposals, part/background separation | SAM2, EdgeTAM, MobileSAM are Apache-2.0 (R11-R13, VERIFIED). EdgeTAM reports 16 FPS on iPhone 15 Pro Max via CoreML and ~22x SAM 2 speed (S25); no Android/Tensor numbers found. Masks are pixel-quantised: use them to find the part, then refine the edge from raw gradients, never measure from the mask boundary | Apache-2.0 |

### 2.2 3D primitive fitting on depth or photogrammetric points

| Library | Primitives | Licence | Verdict |
|---|---|---|---|
| CGAL Shape Detection (Efficient RANSAC, region growing) | plane, sphere, cylinder, cone, torus; region growing also lines/circles in 2D (S30) | GPL v3 or later (licence file read, VERIFIED) | Technically ideal; GPLv3+ is combinable with an AGPL-3.0 app (GPLv3 section 13) but forces C++ build for Android and the Eigen/Boost/GMP-style dependency chain (not assessed). Randomised: "some small shapes might be missed" (S31) |
| PCL (RANSAC model library incl. cylinder, sphere, plane; region growing) | as listed | BSD-3 (raw licence fetched) | Mature, heavy for Android; port is non-trivial (not investigated) |
| Open3D | `segment_plane`, `detect_planar_patches`, DBSCAN, normals (S28). The tutorial page documents no cylinder/sphere RANSAC | MIT (R14) | Good for desktop companion. Android build not assessed |
| Own implementation (Kotlin/C++ with Eigen + Ceres) | plane, sphere, cylinder RANSAC + Gauss-Newton refinement + covariance | free | **Recommended for the app.** Planes/cylinders/spheres are small algorithms; the value is in weighting by ARCore confidence and returning covariances for the fusion step. Ceres is BSD-style (raw licence fetched) |

Accuracy caveat (derived, PLAUSIBLE): primitive fitting averages random depth noise (fit uncertainty falls roughly with 1/sqrt(N) of inlier count), so a large plane can be located to much better than the per-pixel noise, but systematic depth bias, multipath/smoothing on shiny surfaces, and VIO pose drift are *not* averaged away. Without a published ARCore error model, a fitted plane position should carry a conservative sigma of several millimetres until Experiment 6 measures it.

Resolution caveat (derived, PLAUSIBLE): ARCore documents neither depth-image resolution nor distance range numerically in the pages I read (S2). Depth maps are low-resolution relative to the colour image (I recall on the order of 160x120, UNVERIFIED). At 0.3 m with a ~65 degree FOV the footprint is then a few mm per depth pixel, so an 8 mm hole spans only 2-4 depth pixels. Recognition of small features from depth is a non-starter whatever the noise.

### 2.3 Photogrammetry-derived geometry
Sparse/dense points from COLMAP-class pipelines (see `RECONSTRUCTION_OPTIONS.md`) feed the same primitive fitters. Better than depth for edges and small holes because it is image-resolution-limited, but needs texture, a scale reference, and (on a phone) a workstation.

### 2.4 Learned segmentation of CAD primitives (research)

| Method | Code licence | Weights | Last commit | Input | Phone viable? | Notes |
|---|---|---|---|---|---|---|
| SPFN (supervised primitive fitting) R3 | MIT | not checked | 2020-12 | clean point cloud | No (PointNet++ TF1-era code) | Dated; trained on synthetic CAD |
| ParSeNet R2 | **no licence file** | linked from Point2CAD README | 2020-09 | point cloud (+normals) | No | Cannot be reused legally without permission |
| Point2CAD R1 | LICENSE file Apache-2.0 vs README "CC-BY-NC 4.0, research only" (contradiction) | needs ParSeNet/HPNet clustering output | 2024-09 | segmented points | No (PyMesh, GPU, Docker) | Treat as non-commercial; reconstructs surfaces/edges/corners, not editable parametric features |
| Point2Cyl R6 | MIT | in repo `results/` | 2023-10 | point cloud | No | Predicts extrusion cylinders + sketches; trained on DeepCAD/Fusion-style data |
| CAD-Recode R4 | CC BY-NC 4.0 | cc-by-nc-4.0 (HF) | 2025-11 | points (v1.5: xyz only, FPS-sampled, 0.01 noise augmentation in training) | No: 1.5B-parameter Qwen2 decoder | Outputs CadQuery Python. Trained on 1M procedural CAD sequences. Reported Chamfer (x1000, normalised units, per repo changelog): DeepCAD mean 0.298, Fusion360 0.354, real-scan CC3D 0.765 mean / IoU 74.2 (v1.5) |
| cadrille R5 | Apache-2.0 | cc-by-nc-4.0 (HF) | 2026-09 | points/images/text | No (Qwen2-VL base) | Multi-modal; code is Apache but usable weights are NC |

Interpretation: all benchmark numbers are on clean, normalised, mostly *prismatic CAD-like* shapes with a canonical pose; the one "real scan" set (CC3D) shows IoU dropping from ~92 to 74 (CAD-Recode v1.5). There is no evidence on phone-quality noise (cm-level depth, drifting poses, partial coverage). Their units are normalised, so they say nothing about millimetre accuracy. **HYPOTHESIS** that any of them works on a phone capture of a bracket.

Reasonable use: (a) a workstation plugin, user-installed, never bundled (licence), that returns a CadQuery *suggestion* to be compared against measurements; (b) research inspiration for the output representation (CAD as code is exactly the "editable parametric model" the brief wants).

### 2.5 Vision-language models (honest assessment)

| Option | Facts | Assessment |
|---|---|---|
| Gemini Nano through ML Kit GenAI Prompt API | up to 10 images per request, ~4000-token window, per-app inference quota, foreground only, API 26+, **not supported with an unlocked bootloader**, version `1.0.0-beta5` (S21); "best on Pixel 10" (S22) | Works only through AICore/Google Play services. GrapheneOS ships neither by default; behaviour on a relocked GrapheneOS device is **not verified**. Closed model, no AGPL concern as a system API, but it is a proprietary dependency the brief wants to avoid |
| Gemma 3n via LiteRT-LM | gated under Google's Gemma terms; benchmarks published on Galaxy S25 Ultra, not Pixel (S26); early checkpoints were text-only | Not OSI open source. Pixel latency unknown |
| Other open VLMs (SmolVLM, Qwen-VL etc.) | not researched in detail | FUTURE |
| What VLMs are bad at | Q-Spatial Bench (EMNLP 2024): quantitative distance/size reasoning is weak; success rates only improve with reference objects in the prompt; "reasoning about distances between objects is particularly challenging" (S20) | Never use for dimensions |
| What they might do | label the part type ("flanged bushing", "L-bracket"), notice a printed legend, propose "4 holes in a rectangular pattern" | Low value relative to deterministic contour classification; high battery/quota cost. **Defer (FUTURE).** If used, the output must be a *proposal chip* needing user confirmation and a geometric check |

### 2.6 On-device runtimes (Pixel Tensor)

| Runtime | Status on Pixel | Notes |
|---|---|---|
| LiteRT (ex-TFLite) | Apache-2.0 (licence fetched). CompiledModel GPU path ~1.4x the legacy GPU delegate; legacy delegates deprecated; NNAPI removal announced from 2027 (S24, search summary). Tensor G5/G6 TPU access via the Tensor SDK is **beta, sign-up gated, requires an Ubuntu 22.04 + Bazel build workstation** (S23, VERIFIED) | Best-supported path for small CNNs (EdgeTAM-class, ellipse/feature refiners). TPU path adds friction and a Google sign-up; plan for GPU/CPU first |
| ONNX Runtime Mobile | EPs listed: NNAPI, XNNPACK, QNN; nothing Pixel/Tensor-specific on the EP page (S27). NNAPI is the Android accelerator route and is slated for removal | OK for CPU/XNNPACK; no evidence of Tensor acceleration |
| NCNN | BSD-3 (licence fetched); Vulkan GPU | Viable fallback, no Pixel benchmark gathered |
| MoGe ONNX | MoGe README points to `docs/onnx.md` | export exists; phone latency unknown |

No Pixel Tensor latency numbers for any segmentation or depth model were found. All runtime choices need Experiment-style measurement (WS-C/WS-F).

## 3. The 2D route in detail (plates, brackets, flat parts)

### 3.1 Setup
Printed (or better, printed-then-caliper-verified) fiducial board with ChArUco pattern; part placed flat; phone at 250-500 mm looking straight down (ARCore pose gives gravity direction to guide levelling; viewfinder guidance WS-C/§8). Lock focus, disable OIS/EIS where Camera2 allows, since optical stabilisation moves the principal point (PLAUSIBLE, standard knowledge, verify on device). Calibrate intrinsics from many board frames in the same session.

### 3.2 Error budget (derived; none of this is measured on a Pixel)
Assume f ~ 3000 px (illustrative; WS-C supplies real values), Z = 300 mm. Ground sampling distance Z/f = 0.1 mm/px.

| Term | Magnitude | Comment |
|---|---|---|
| Random edge localisation | 0.1-0.3 px = 0.01-0.03 mm | PLAUSIBLE |
| Residual lens-distortion/calibration error after undistortion | 0.2-0.5 px at the edges = 0.02-0.05 mm | PLAUSIBLE; S19 suggests worse for phones |
| Board scale error (printer scaling, paper) | 0.1-0.5% = 0.15-0.75 mm on 150 mm | HYPOTHESIS; **remove by measuring two board features with the caliper** and storing the true pitch |
| **Height of the measured face above the board plane** | relative scale error t/Z: t=6 mm, Z=300 mm gives **2%** (3 mm on 150 mm) | Geometry. The homography is valid at the board plane only. Fix: correct with caliper-measured thickness and board-derived Z (residual ~0.02% if t known to 0.03 mm and Z to 3 mm), or stand fiducials at the same height (raised tiles/frame), or use a longer lens (Z=1000 mm cuts the effect 3x). A phone tele lens helps; Pixel 10 Pro Fold camera specs are WS-C's |
| **Parallax of hole edges (top vs bottom edge)** | relative shift t*rho/Z, with rho = radial offset from the optical axis: t=6, rho=50, Z=300 gives **1.0 mm** | Visible aperture of a through-hole shrinks off-axis; a dark-blob segmentation under- or over-estimates diameter by up to ~1 mm. Fit the *top-edge* contour only, keep the part near the axis, use thin parts or longer Z. Backlighting gives crisp silhouettes but measures the minimum aperture, not the top edge |
| Edge definition (burrs, chamfers, paint, glossy rim) | 0.05-0.3 mm | cannot be fixed by optics; user must define which edge |
| Ellipse-centre bias | zero for a near-normal, undistorted view; grows with obliquity (S17, S18) | Keep view near normal and undistort first |

Net, with the corrections above and a caliper-verified board: **about 0.05-0.15 mm (1 sigma) for in-plane dimensions of thin, flat parts is a plausible target (HYPOTHESIS)**; 0.3-1 mm if the corrections are skipped. The experiment is cheap (a printed board, a gauge plate with drilled holes, a caliper) and should come first: it decides whether vision supplies *values* (as the brief's example assumes) or only *proposals*.

### 3.3 What 2D gives per feature
- Hole centre positions and diameters (top-edge ellipse), slot width/length/centres, outline dimensions, corner radii of outline, pattern regularity/symmetry.
- Not: depth, through/blind, step heights, chamfer size, thread data.

## 4. Feature-class reliability table

Legend: **R** reliable enough to propose and give a useful first-guess value; **C** usable as a proposal that must be user-confirmed; **W** weak, expect frequent miss/false positives; **N** not feasible. "Manual" = user taps/selects and the app fits locally and/or the user supplies readings. Cell basis: D = demonstrated by others, P = plausible/derived, H = hypothesis. Phone-only means no external sensors; "Photogrammetry" assumes a multi-view capture with a scale reference.

| Feature | RGB only (1-2 calibrated views, ARCore pose) | RGB + ARCore depth | Photogrammetry (multi-view, scale ref) | Manual-assisted (tap + caliper/gauge) | Main failure mode |
|---|---|---|---|---|---|
| Rectangular block / prismatic body | C (silhouette + edges; top view gives 2 dims) [P] | C coarse bbox, cm-level [D for LiDAR phones, S3; P for ARCore] | R for shape, mm-level dims [H] | **R** (3 readings) [P] | thin parts, low contrast edges |
| Planes, parallel/perpendicular faces | W (vanishing lines; angles ~1-2 deg at best) [P] | **R** for large faces, angles ~1-3 deg [P]; ARCore plane detection itself is demonstrated by many apps [D] | R [P] | C (two caliper readings at both ends give parallelism) | faces <10 mm, glossy/transparent |
| Cylinders (external) | C (parallel silhouette lines + end ellipse) [P] | W for r < ~20 mm (depth footprint) [P] | C-R [P] | **R** (caliper at 2 positions gives diameter + taper) | thin rods, reflective |
| Circular holes | **R** in a near-normal calibrated view; detection and ~0.1 mm first guess [H for accuracy] | **N** for holes < ~10 mm (depth footprint) [P] | C for >5 mm textured parts [P] | **R** | oblique views, parallax, chamfered rims |
| Through vs blind | W (backlight/see-through test only) [P] | N | W | **R** (depth rod or light/pin check) | cannot be seen from outside |
| Slots / elongated holes | C (two lines + two semicircles; contour rules) [P] | N | C [P] | **R** | merging with outline |
| Steps / shoulders | W (shadow edges ambiguous) [P] | C if height > ~5 mm [P] | C [P] | **R** (depth rod) | direction ambiguity (up/down) |
| Chamfers | W (highlight bands; angle assumed) [P] | N | W (sub-mm features) [P] | C (user enters size; caliper cannot give angle, a chamfer gauge/photo can) | scale below pixel/noise |
| Fillets / radii | W | N | W | C (fit an arc to a calibrated side-profile photo; radius gauge) | tangent edges invisible |
| Threads | W for presence (periodic texture, macro) [P]; N for pitch/class | N | N | C (caliper major diameter, pitch gauge or photo; snap to ISO metric table as a *proposal*) | far below resolution |
| Freeform/organic | N for engineering geometry (silhouette only) | W (cm-level mesh) | C visual, mm-level at best [H] | W (template/section tracing) | out of parametric scope |

Reading the table: manual-assisted is the only column that is reliable for *every* parametric class, which is why guided measurement is the product's centre of gravity. Vision's reliable contribution is localisation and classification of planar-view features (holes, slots, outlines), planes/extent from depth, and shape topology from photogrammetry.

Pattern-level inference (extrusions, revolved parts, symmetry, repeated features): after primitives are fitted, test (a) parallel-plane pairs sharing an outline = extrusion candidate; (b) cylinder/hole axes colinear = revolved candidate; (c) mirrored parameter sets within 2 sigma = symmetry; (d) equal diameters and regular spacing = hole pattern. Present as *proposals* with the evidence listed; accepting a symmetry or pattern reduces the required measurement count (hand-off to WS-E planner).

## 5. Human-assisted recognition UX

The brief says "do not silently invent features" and "propose but allow confirm/reject/correct" (§10). Concrete scheme:

```mermaid
stateDiagram-v2
    [*] --> Observed: detector fires (with score and basis)
    Observed --> Proposed: shown as ghost overlay, never in model
    Proposed --> Confirmed: user taps accept (or measures it)
    Proposed --> Rejected: user taps reject (stored, suppresses re-proposal)
    Proposed --> Corrected: user drags/retypes class or extent
    Corrected --> Confirmed
    Confirmed --> Measured: caliper reading attached
    Measured --> Consistent: residual test passes
    Measured --> Conflicting: residual test fails (see fusion doc)
```

Design rules:
1. Every proposal carries `basis` (e.g. "ellipse fit, 214 edge points, RMS 0.08 px, view angle 3 deg"), `score`, and an uncertainty. The UI shows basis on long-press.
2. Tap-to-fit: the user taps a hole/face; the app fits the local primitive from that seed. Fewer false positives than automatic global detection, and it works with no depth at all.
3. A rejected proposal is stored as an observation ("user said not a hole"), not deleted.
4. Provenance classes in the data model: `visual_estimate`, `instrument_reading`, `inferred`, `user_assumption` (brief §3). Recognition output is always `visual_estimate` until confirmed; confirmation changes the *class* of the feature, not the value's provenance.
5. Standard-size snapping (e.g. 8.02 mm near 8 mm drill/pin, M-series thread major diameters) is offered as a `user_assumption` candidate with the test |reading - nominal| < 2 sigma, never applied silently.
6. Manual fallback mode: user selects the feature class from a palette and enters/measures dimensions with no recognition at all (brief: "immediate useful functionality even when automatic recognition is unavailable").

## 6. Licence and deployment summary for AGPL-3.0

| Item | AGPL-compatible to bundle? |
|---|---|
| OpenCV (Apache-2.0), Ceres (BSD), PCL (BSD), Open3D (MIT), NCNN (BSD-3), LiteRT (Apache-2.0), AprilTag (BSD-2), SAM2/EdgeTAM/MobileSAM (Apache-2.0), COLMAP (BSD), AliceVision/OpenMVG (MPL-2.0), CGAL Shape Detection (GPL-3.0+; combinable with AGPLv3), OpenMVS (AGPL-3.0) | Yes (OpenMVS and CGAL add copyleft obligations to the combined work; GPL/AGPL components are fine for a desktop companion) |
| CAD-Recode weights/code, cadrille weights, Point2CAD, UniDepth, Depth Anything V2 Base/Large/Giant | **No** (CC BY-NC) |
| ParSeNet | **No** (no licence granted) |
| Depth Pro (Apple licence), Gemma (Gemma terms), Gemini Nano (proprietary system API) | Not OSI; legal review (WS-G) |

## Recommendations

1. Run the 2D calibrated-board experiment first (it is not in the brief's list as such; fold it into Experiment 8/11): gauge plate with 4 drilled holes of known diameter (verify with pin gauges or caliper), phone at 300 and 600 mm, with and without the height/parallax corrections. Acceptance for "vision provides values": hole diameter 1-sigma <= 0.1 mm and centre-to-centre <= 0.1 mm. Otherwise vision is proposals-only.
2. Implement recognition as deterministic primitive fitters (plane, cylinder, sphere RANSAC + refinement with covariance output; ellipse fit on undistorted sub-pixel edges). Return a covariance with every fit.
3. Use depth for planes, extent and the object frame only; do not try to recognise features smaller than ~15-20 mm from depth.
4. Treat all learned CAD reconstruction as an optional, non-bundled workstation research plugin; do not depend on it. Record the NC licences in the licence ADR.
5. Treat VLMs as FUTURE; if tried, only as proposal chips. Do not build on the ML Kit Prompt API until GrapheneOS behaviour is tested.
6. Build the proposal -> confirm -> measure lifecycle (§5) into the data model from day one; it is cheap and encodes the brief's honesty requirements.
7. Provide caliper-verified fiducial boards (print, measure two spans, store the true pitch) and 3D-printable raised-height reference tiles.

## Verdict by accuracy tier (feature recognition alone)

| Tier | Credible for recognition-only (no caliper)? | Basis |
|---|---|---|
| Rough spatial measurement (cm) | Yes for extent/planes via ARCore depth | demonstrated analogues on LiDAR phones (S3); P for ARCore |
| General 3D scanning (1-2 mm) | Not from recognition alone; photogrammetry-class only, unverified on Pixel | secondary sources only (S12, S33) |
| Hobbyist CAD (~0.5 mm) | Plausible for flat parts via calibrated 2D view (HYPOTHESIS) | derived budget, no phone benchmark |
| Functional 3D printing (0.1-0.2 mm) | Only with caliper values for the critical dimensions; 2D vision might reach ~0.1 mm in-plane under controlled setup (HYPOTHESIS) | derived budget |
| Mechanical replacement part (0.02-0.05 mm on mating dims) | No: requires instrument readings | NPL budget (S13) |
| Professional metrology | No | no evidence |

**Phone-only evidence supports**: that LiDAR-class phone depth is cm/1 cm level on larger objects (S3); that ChArUco/chessboard corners are the precise fiducial primitive (S16); that VLMs are poor at quantitative spatial questions (S20). **Speculation**: 0.1 mm-class recognition from a phone photo, Pixel TPU latency, any learned-CAD robustness on phone data, ARCore depth accuracy on a tabletop.

## Open questions / unverified

- No published accuracy-vs-distance for ARCore Depth/Raw Depth was found; the ISPRS 2022 ARCore paper (S5) reportedly gives cm-level RMS but I only saw the abstract. Depth-image resolution/range numbers were not found in the pages read.
- Whether the Pixel 10 Pro Fold has a hardware depth sensor, its telephoto parameters, and Camera2 controls for OIS/focus lock (WS-C).
- Open3D cylinder/sphere RANSAC absence rests on the docs page I read, not on source inspection (shell failed late in the session).
- Efficient RANSAC (CGAL) Android feasibility and binary size not assessed.
- Whether MoGe-2/Depth Anything weights licences permit bundling (MoGe weights licence not checked).
- GrapheneOS + AICore/Gemini Nano behaviour is untested.
- Pixel Tensor latency/battery for SAM-class or ellipse-refinement networks: not measured anywhere I could find.
- Which learned CAD models (if any) survive phone-quality noise: HYPOTHESIS, needs a workstation experiment.
