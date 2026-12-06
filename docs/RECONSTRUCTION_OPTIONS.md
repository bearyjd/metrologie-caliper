# 3D reconstruction options (WS-D, brief §11)

Date: 2026-12-06. Evidence labels as in `_RULES.md`. Source ids `S#`/`R#` are in `docs/sources/WS-D.md`.

## 1. Bottom line

1. **No phone-only 3D reconstruction path has published evidence of sub-millimetre accuracy on small mechanical parts.** The evidence I could verify is: LiDAR-class phone depth about +-1 cm for objects over 10 cm (S3); smartphone photogrammetry reported at 1-5 mm (low-quality sources, S12) and about 2 mm RMSE or -1.15 +- 0.53 mm bias in human-body studies (S33, search summaries only); best-case Gaussian-splat surface error about 0.8 mm mean Chamfer on DTU with 49-69 calibrated images and a GPU (S9); monocular metric depth 4-14% relative error on room-scale benchmarks (S7).
2. Reconstruction should therefore supply **object-relative frame, extents, plane/axis estimates, and association context**, while dimensions come from (a) the caliper and (b) a calibrated 2D/multi-view photo route with fiducials. This matches brief §11.D (hybrid) and §12.
3. **ARCore depth**: no millimetre-level accuracy figure was found anywhere. Google says "most accurate half a metre to about five metres" and gives no error numbers (S1, S2). Treat as cm-level until Experiment 6 measures it on the Pixel 10 Pro Fold.
4. **Photogrammetry** is the only route with a credible path to sub-millimetre *relative* accuracy on small objects, but only with a scale reference, calibrated/locked intrinsics, texture, and (realistically) workstation processing. It is a hypothesis for this project, not a result.
5. **Gaussian splatting and NeRF-family** methods are visual-quality tools. Best geometry-oriented variants (2DGS, GOF) are roughly 0.8 mm mean Chamfer on DTU in lab-controlled capture, and 2026 comparisons still find photogrammetry geometrically better on opaque objects (S11, low-confidence summaries). Use for preview/mesh aids, never as the measurement source.
6. **Monocular metric depth** (Depth Pro, MoGe-2, UniDepth, Metric3D v2, Depth Anything V2) gives a scale error that is at least an order of magnitude too large for dimensions, but because the caliper fixes scale, their *relative* geometry may still be a helpful prior (HYPOTHESIS).

## 2. Option summary

| Option | Credible accuracy for small parts (evidence) | Runs on | Licence of main implementations | Main risk |
|---|---|---|---|---|
| A1. ARCore depth, raw points, confidence-filtered | cm-level (DEMONSTRATED only for LiDAR analogue; PLAUSIBLE for ARCore) | phone | ARCore proprietary (WS-C) | no error spec; small features below depth resolution |
| A2. TSDF fusion of ARCore depth (Open3D-style) | limited by depth noise and VIO drift; voxel size must exceed noise (S29) | workstation easily; phone possible with custom code | Open3D MIT (R14) | drift, smoothing of edges |
| B1. SfM + MVS photogrammetry (COLMAP + OpenMVS/AliceVision) | mm-level reported on people/heritage; sub-mm on small parts unverified (HYPOTHESIS) | workstation (phone capture) | COLMAP BSD (R7), OpenMVS AGPL-3.0 (R8), AliceVision MPL-2.0 (R9), OpenMVG MPL-2.0 (R10) | needs texture, scale ref, stable intrinsics |
| B2. Marker-based sparse multi-view triangulation of user-tapped points | theoretical 0.03-0.05 mm (PLAUSIBLE lower bound, section 5) | phone | OpenCV, Ceres, AprilTag (permissive) | pose/calibration error dominates |
| C1. Monocular metric depth | 4-14% relative on room scenes (S7); not tested at 0.3 m on small objects | workstation; phone only for small models (unmeasured) | mixed, several NC (section 4) | scale ambiguity, smoothing of edges |
| C2. 2DGS/GOF/SuGaR surface extraction | DTU Chamfer 0.80 (2DGS), 1.33 (SuGaR), 1.96 (3DGS) (S9); unit not printed in the text I read, DTU protocol is millimetres (PLAUSIBLE) | workstation GPU | research repos, licences not audited | geometry looser than MVS, GPU-only |
| D. Hybrid: board + photos + ARCore pose prior + caliper constraints | determined by caliper readings for measured dims; see `MEASUREMENT_FUSION.md` | phone + optional workstation | permissive stack | integration complexity |

## 3. A. ARCore depth reconstruction

### 3.1 What is known
- Google: depth "robust, accurate ... 0 to 65 metres", most accurate 0.5-5 m; low-texture surfaces like white walls give imprecise depth (S1).
- Raw Depth: higher accuracy than the smoothed full depth but not every pixel has a value; a per-pixel 8-bit confidence image (0 least, 255 most); textured regions score higher, textureless often zero; no hardware depth sensor required, but if one exists it is used and near-range confidence rises (S2). The pages do not state depth units, resolution, or minimum range.
- Independent evidence: none for Depth API millimetre accuracy. A study comparing ARCore SLAM points against LiDAR reports 23-30 cm MAE for a OnePlus 6 in one scene (S4, search summary; sparse SLAM points, not Depth API). An ISPRS 2022 paper on ARCore depth integration targets close-range outdoor scenes (S5, abstract only; a summary quoted RMS about 13-15 cm, not confirmed). Both are far from the mm range; do not use them as quantitative anchors beyond "cm-level and above".
- Comparator: iPhone 12 Pro/iPad Pro LiDAR, controlled tests on 14 boxes (14x6x2 cm up to 50x30x52 cm): about +-1 cm absolute accuracy, precision ~1 cm, reliable above 10 cm side length, detection limit ~5 cm; point density falls from 7225 pts/m2 at 25 cm to 150 pts/m2 at 250 cm (S3, VERIFIED on the paper). A LiDAR sensor is a better depth source than ARCore monocular/multi-view depth on a phone without ToF, so ARCore should be expected to be no better (PLAUSIBLE).

### 3.2 Pipeline (PLAUSIBLE; standard)
Raw depth + confidence + camera pose per frame -> reject confidence < threshold -> unproject using intrinsics of the depth image (not the colour image) -> transform to the object/world frame -> voxel-downsample/accumulate -> optional TSDF -> primitive fitting. Specific hazards:
- Depth/colour timestamp mismatch: not every ARCore frame has a new raw depth image; compare depth timestamp to frame timestamp (S2).
- Pose drift: ARCore is visual-inertial odometry. Typical VIO drift is of the order of ~1% of the travelled path (general knowledge; not measured for ARCore here). Orbiting a part with a 1.5 m path could shift by ~1.5 cm unless re-anchored to the fiducial board. **Anchor the object frame to a ChArUco board and use ARCore pose only as an initial guess** (PLAUSIBLE).
- Systematic bias: depth smoothing blurs edges and thin features; averaging many frames reduces random noise, not bias.

### 3.3 TSDF
Open3D `ScalableTSDFVolume` (MIT) is the reference implementation; its tutorial notes that a smaller voxel is more sensitive to depth noise (S29). Rule of thumb (PLAUSIBLE): voxel >= 1.5-2x the per-point depth sigma, truncation 3-5 voxels. For cm-level sigma that means voxels of ~1 cm, i.e. blurring any feature smaller than ~2 cm; TSDF cannot rescue small-feature recognition. Memory for a dense 200^3 grid at 8 bytes/voxel is 64 MB, fine on phone with a hashed/sparse structure; the cost is custom C++ since Open3D Android support was not assessed. A realistic split: phone collects depth+poses, workstation runs TSDF/mesh.

### 3.4 Use in this product
Object-relative frame, bounding extents, large planar faces (tabletop plane + part top face), approach direction cues for the viewfinder, and coverage feedback ("you have not scanned this side"). Not for dimensions below ~2 cm and not as a replacement for caliper readings.

## 4. B. Photogrammetry

### 4.1 Packages (all repos inspected, shallow clones)
| Package | Role | Licence (file read) | Last commit seen | Notes |
|---|---|---|---|---|
| COLMAP R7 | SfM + MVS, custom camera models, bundle adjustment | BSD | 2026-12-04 | Most-used open pipeline; C++ with CUDA optional; no Android port found in a web search (absence of evidence, no URL). Good for the workstation companion |
| OpenMVS R8 | dense MVS, meshing, texturing | AGPL-3.0 | 2026-11-26 | AGPL fits the project's own licence; any linking makes the combined work AGPL |
| AliceVision (Meshroom) R9 | full pipeline | MPL-2.0 | 2026-12-04 | Alternate pipeline; file-level copyleft |
| OpenMVG R10 | SfM library | MPL-2.0 | 2026-11-06 | Library for custom pipelines |
| OpenCV + Ceres | custom light pipeline (PnP from board, triangulation, bundle adjustment) | Apache-2.0 / BSD | - | The only realistic on-phone option; see section 5 |

No open-source on-device (Android/NDK) full SfM-MVS pipeline was found (web search only; absence of evidence, no URL). Commercial phone apps (Polycam/Luma etc.) exist; their accuracy numbers (e.g. residual-limb RMSE about 2.0 mm Polycam and 2.4 mm Luma against an Artec scanner, search summary of a peer-reviewed study) are human-body scale and not machined-part evidence.

### 4.2 Accuracy evidence for small objects
- Blog/vendor claims: 1-5 mm for shoebox-size careful phone photogrammetry; >0.5 mm for small parts; structured-light scanners 0.03-0.1 mm (S12, LOW reliability).
- Peer-reviewed human-body studies: head measurements with a Galaxy S22 about -1.15 +- 0.53 mm mean error (S33, summary only).
- An unstabilised-phone paper reports "tens-of-micron" accuracy, but for mm-scale *height variation* at several-cm range, a stitched macro height-map problem, not part dimensions (S6, abstract only). Do not extrapolate.
- Smartphone intrinsics are less stable than DSLR in a 14-phone checkerboard study (S19, abstract truncated).
- **No study found on machined or printed parts with a CMM/calibrated reference.** The sub-mm hypothesis is therefore unsupported by evidence I could verify.

### 4.3 What would make sub-mm plausible (HYPOTHESES, to test)
1. Ratio reasoning: good convergent photogrammetry networks reach relative precision on the order of 1:5000-1:20000 of object extent in the literature of the field (general knowledge, no source fetched here), i.e. 0.01-0.03 mm on a 100-mm part for very good networks; phone reality will be 5-20x worse. Treat 0.2-0.5 mm as the *hope*, 1-2 mm as the *base case*.
2. Scale from a fiducial board with caliper-verified spacing, in the same images as the part; coded targets placed on or next to the part.
3. Locked focus, stabilisation off, many frames for self-calibration, matte/spray-free textured surfaces (FDM prints usually have layer texture; machined metal is shiny and fails).
4. Photos at 150-300 mm, 40-80 images from 3 elevation rings, sharp (shutter fast enough, rolling shutter minimal).

### 4.4 Problem materials (PLAUSIBLE)
Glossy, transparent, bare machined metal, black plastic and uniformly coloured parts reduce feature matching; dulling spray changes the surface (user may not want that); markers/scatter pattern on the board or cloth help only the background.

## 5. Lightweight alternative: marker-based triangulation of tapped points (recommended on-phone option)

Instead of dense reconstruction, estimate a handful of user-selected 3D points (hole centres, corner points, edge endpoints) by multi-view triangulation, with camera poses from board PnP and bundle adjustment. This is cheap enough for a phone (OpenCV + Ceres) and aligned with the product (the measurement plan only needs specific features).

Idealised triangulation precision (two views, no pose error; illustrative camera f ~ 2900 px, which WS-C should replace with the real Pixel intrinsics): depth sigma ~ Z^2 * sigma_px / (f * B), lateral ~ Z * sigma_px / f. With Z = 0.30 m, baseline B = 0.20 m, sigma_px = 0.3 px: sigma_depth = 0.09 * 0.3 / (2900 * 0.2) m = 0.047 mm, lateral = 0.031 mm. Real accuracy will be dominated by board-pose error, intrinsics, and feature definition (see `FEATURE_RECOGNITION.md` section 3.2), so treat 0.05 mm as a lower bound and 0.1-0.3 mm as the plausible operating range (HYPOTHESIS).

## 6. C. AI-assisted reconstruction

### 6.1 Monocular metric depth/geometry
Numbers from the MoGe-2 paper (S7, VERIFIED, metric point-map relative error "Rel", lower is better; delta1 higher is better), averaged over 7 datasets:

| Model | Avg point Rel / delta1 | Selected per-dataset Rel | Licence (repo inspected) |
|---|---|---|---|
| MoGe-2 | 8.19% / 93.6 | NYUv2 4.44, iBims-1 5.63, KITTI 7.44, HAMMER 13.4, DDAD 11.4 | code MIT (R15); weights licence not checked |
| UniDepth V2 | 10.1% / 91.9 | NYUv2 4.83, ETH3D 9.46, DIODE 17.0 | **CC BY-NC 4.0** (R18) |
| Depth Pro | 13.7% / 81.9 | NYUv2 6.13, ETH3D 21.2 | Apple custom licence (R16) |
| Metric3D V2 (depth with GT intrinsics) | n/a point map; depth Rel 18.3 avg | NYUv2 7.16, ETH3D 11.8, DIODE 49.1 | BSD-2 code (R19); commercial inquiries to authors |
| Depth Anything V2 | relative depth model; metric fine-tuned variants exist | not in this table | Small Apache-2.0; Base/Large/Giant CC BY-NC (R17) |

Interpretation:
- The benchmarks are room/street scenes (NYUv2, KITTI, ETH3D, DDAD...). **None is a 30-cm tabletop part benchmark.** A 4-8% scale error on a 100-mm part is 4-8 mm; on 8 mm hole that is 0.3-0.6 mm even in the best case, 10-100x larger than caliper uncertainty. MoGe-2's authors list "ambiguity in real-world metric scale ... deviations in out-of-distribution scenarios" as a limitation (S7).
- Depth Pro's paper abstract claims sharp boundaries and 0.3 s per 2.25 MP on a standard GPU (S8); it gives no mm-scale accuracy.
- Possible value: relative/affine-invariant geometry as a prior, for segmentation boundaries, and for plane orientation when depth is missing. Because the caliper later fixes scale, only *relative* error matters (HYPOTHESIS).
- On-device: MoGe publishes an ONNX route (R15 README); Pixel latency not measured; LiteRT conversion for ViT-L-class models is unproven here (FUTURE).

### 6.2 Gaussian splatting / NeRF
From the 2DGS paper (S9, VERIFIED): DTU mean Chamfer distance: NeRF 1.49, VolSDF 0.86, NeuS 0.84, 3DGS 1.96, SuGaR 1.33, 2DGS-15k 0.83, 2DGS-30k 0.80; 2DGS trains in about 5.5-10.9 minutes (their hardware not captured here); images downsampled to 800x600; 15 scenes with 49 or 69 images. DTU objects are 10-20 cm scale and the benchmark metric is in millimetres (PLAUSIBLE; not printed in the text I read). GOF is reported to edge out 2DGS by about 0.06 (secondary summary only; the abstract I fetched had no numbers, S10).
- That is a *mean of accuracy and completeness* error of ~0.8 mm at best, with calibrated robot-arm poses and tuned hyper-parameters. Edges and thin features are typically worse than the mean (PLAUSIBLE).
- 2026 comparisons (low-confidence summaries, S11): 3DGS has better rendering but slightly lower geometric accuracy than photogrammetry; 2DGS better than 3DGS on glass; photogrammetry "remains the more reliable choice for high-precision geometry".
- Training needs a desktop GPU; on-phone training is not credible.
- **Visually convincing != metrically useful**: a splat has no explicit surface; geometry must be extracted (TSDF over rendered depth, Poisson, marching cubes), adding another error layer.

Verdict: use for human-facing preview and sanity checks (and perhaps segmentation), never as the measurement source.

### 6.3 Single-/few-image reconstruction and learned CAD
See `FEATURE_RECOGNITION.md` section 2.4. Not metric.

## 7. D. Hybrid reconstruction (recommended architecture)

```mermaid
flowchart LR
    subgraph Phone
        A[Camera frames + ARCore pose + raw depth] --> B[Board PnP + intrinsics self-calibration]
        B --> C["Object-relative frame<br/>(board anchored)"]
        C --> D1["Depth planes / extent<br/>cm-level, proposals"]
        C --> D2["Calibrated 2D photo features<br/>holes, outline, slots"]
        C --> D3["Tap-to-triangulate points<br/>sparse BA with scale"]
        E[Caliper readings] --> F
        D1 --> F["Parametric constraint solve<br/>+ covariance + provenance"]
        D2 --> F
        D3 --> F
    end
    subgraph WS ["Workstation (optional)"]
        G[COLMAP/OpenMVS dense model] --> H[Deviation check vs parametric model]
        F --> H
    end
    F --> I[Editable CAD export]
```

Principles:
1. Frame and scale come from a **fiducial board whose true pitch was verified with the caliper** (removes printer scale error, HYPOTHESIS 0.1-0.5%).
2. ARCore pose and depth are priors/hints, not measurements of record.
3. Dense mesh, if produced, is used as a *check* (deviation heat-map against the parametric model), never edited by caliper readings (avoids mesh distortion; see fusion doc section 5).
4. Everything downstream consumes `(value, sigma, source)` triples.

## 8. Phone vs optional workstation

| Task | Phone (Pixel 10 Pro Fold) | Workstation |
|---|---|---|
| Frame capture, ARCore pose/depth, confidence filtering | yes | - |
| Board PnP, ellipse/edge fits, tap-to-triangulate BA, primitive fitting, constraint solving | yes (small matrices; OpenCV/Ceres/Eigen) - feasibility on Pixel not measured | optional |
| SAM-class segmentation | maybe (EdgeTAM 16 FPS on an iPhone 15 Pro Max, S25; Android/Tensor not measured) | yes |
| TSDF / dense point cloud | possible, custom code, memory fine, battery/thermals unmeasured | yes (Open3D) |
| SfM + MVS | no open on-device pipeline found | yes (COLMAP/OpenMVS/AliceVision) |
| 2DGS/GOF, monocular depth ViT-L, learned CAD | no | yes (GPU) |
Battery/thermal numbers: **none found; measure** (Experiments in WS-F plan).

## Recommendations

1. Keep reconstruction out of the critical path: ship the 2D-photo + triangulation + caliper-constraint path first; treat ARCore depth as object-frame/coverage aid.
2. Run Experiment 6 with a measurement protocol, not just visualisation: record raw depth + confidence of a known gauge block/plate at 0.2/0.3/0.5/1.0 m, fit planes, report bias and sigma per confidence threshold. Output becomes the first Pixel ARCore error table anywhere I could find.
3. Run a small photogrammetry validation on 3 parts (FDM plate with holes, aluminium bracket, steel block) against caliper/gauge references, with and without board scale, to replace the unsupported sub-mm hypothesis with data.
4. Build the workstation companion on COLMAP (BSD) for SfM; add OpenMVS only if AGPL coupling is acceptable; use Open3D (MIT) for TSDF/mesh checks.
5. Do not use NC-licensed models (UniDepth, Depth Anything V2 B/L/G, CAD-Recode, cadrille weights, Point2CAD) in the shipped app; MoGe code is MIT but check its weights licence before any use.
6. Disable stabilisation and lock focus during calibrated capture; record intrinsics per session.

## Verdict by accuracy tier

| Tier | ARCore depth | Photogrammetry (phone capture) | Monocular depth | Gaussian splat | Hybrid with board + caliper |
|---|---|---|---|---|---|
| Rough spatial (cm) | Yes (P; D for LiDAR analogue) | Yes | Marginal | Yes (visual) | Yes |
| General 3D scanning (1-2 mm) | No evidence | Plausible, mm-level reported on humans/heritage (low-quality sources) | No (4-14%) | No (0.8 mm best-case lab, GPU) | n/a |
| Hobbyist CAD (~0.5 mm) | No | Hypothesis (needs scale ref) | No | No | Plausible for flat parts (H) |
| Functional printing (0.1-0.2 mm) | No | Not demonstrated | No | No | Only for dims fixed by caliper; unmeasured dims 0.1-0.3 mm at best (H) |
| Mechanical replacement part (0.02-0.05 mm) | No | No | No | No | Only caliper-measured dims, U ~0.035 mm k=2 under good practice (S13) |
| Professional metrology | No | No | No | No | No |

Phone-only evidence supports only the first rows (cm-level, LiDAR analogue; mm-level photogrammetry on non-mechanical objects). Everything sub-mm is speculation until our own experiments.

## Open questions / unverified

- ARCore depth numeric error and resolution on Pixel 10 Pro Fold; whether it has a ToF/laser sensor (WS-C).
- ISPRS 2022 ARCore paper figures (RMS 13-15 cm, ~7 cm) came from a search summary, not read from the paper.
- GOF DTU number (~0.74) unconfirmed; DTU unit (mm) not printed in the paper text I read.
- Any phone photogrammetry study on machined/printed parts with CMM reference: not found.
- Real ARCore drift rate; the ~1% figure is general VIO knowledge, not measured.
- OpenMVS/AliceVision Android feasibility; COLMAP NDK port absence rests on a search, not exhaustive.
- MoGe weights licence, Depth Pro licence implications, Gemma terms: legal review (WS-G).
- Battery/thermal cost of any on-phone pipeline: unmeasured.
