# WS-D sources (feature recognition, reconstruction, measurement fusion)

All accessed 2026-12-06. "Reliability": H = primary source opened this session; M = primary abstract/page only, or peer-reviewed but seen via a search-engine summary; L = vendor/blog/aggregator or search-summary only (do not rely on without re-checking).

Note on tooling: web search returns model-written summaries, so any number that I did not confirm on the primary page is marked "summary only". Late in the session the shell became unusable (disk full on the temp volume), so a few planned repo checks (e.g. Open3D header inspection) were replaced by documentation fetches; these are flagged in the docs.

## A. Papers, standards, documentation

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://developers.google.com/ar/develop/depth | ARCore Depth overview | "0-65 m", "most accurate 0.5-5 m", no error figures stated | H |
| S2 | https://developers.google.com/ar/develop/java/depth/raw-depth | ARCore Raw Depth guide | confidence image semantics (0-255), no HW sensor required, resolution/units not stated | H |
| S3 | https://pmc.ncbi.nlm.nih.gov/articles/PMC8593014 | Luetzenburg et al. 2021, iPhone 12 Pro / iPad Pro LiDAR accuracy (Sci Rep) | LiDAR phone comparator: +-1 cm for objects >10 cm, detection limit ~5 cm, 14 boxes 14x6x2..50x30x52 cm | H |
| S4 | https://arxiv.org/pdf/2204.01693 | Social-distancing depth paper; compares ARCore SLAM points vs LiDAR | MAE 23-30 cm, OnePlus 6, single scene (sparse SLAM points, NOT Depth API) | L (search summary only) |
| S5 | https://isprs-archives.copernicus.org/articles/XLIII-B2-2022/201/2022/ | ISPRS 2022: ARCore depth maps to point clouds in real time | abstract only fetched; a search summary quoted RMS 13-15 cm / dense cloud ~7 cm, which I could NOT confirm | L for numbers |
| S6 | https://arxiv.org/abs/2012.06044 | Mesoscopic photogrammetry with unstabilised phone camera | abstract: "tens-of-micron accuracy" for mm-scale HEIGHT variation at several-cm range; a different problem from part dimensions; do not extrapolate | M |
| S7 | https://arxiv.org/html/2507.02546v1 | MoGe-2 paper | metric point-map Rel error tables (MoGe-2, UniDepth V2, Depth Pro, Metric3D V2); stated limitations | H |
| S8 | https://arxiv.org/abs/2410.02073 | Depth Pro paper (abstract) | zero-shot metric depth, 0.3 s / 2.25 MP on a standard GPU; no accuracy numbers on abstract page | M |
| S9 | https://arxiv.org/html/2403.17888 | 2DGS paper | DTU Chamfer: 2DGS 0.80, SuGaR 1.33, 3DGS 1.96, NeuS 0.84; 800x600 images; unit not stated in text | H |
| S10 | https://arxiv.org/abs/2404.10772 | Gaussian Opacity Fields (abstract) | abstract only; no numbers fetched (a search summary said GOF ~0.74 on DTU, unconfirmed) | M |
| S11 | https://isprs-archives.copernicus.org/articles/XLIX-B2-2026/451/2026/ ; https://www.ncbi.nlm.nih.gov/pmc/articles/PMC12300396/ | 2026 ISPRS and 2025 Sensors comparisons 3DGS/2DGS vs photogrammetry | qualitative: photogrammetry still better geometry than 3DGS on opaque objects; seen via search summary | L |
| S12 | https://3dprinting.com/scanners/3d-scanning-with-your-phone/ ; https://www.yidimu.com/en/resources/photogrammetry-vs-structured-light-scanning-for-small-parts.html | Blog/vendor guides | "1-5 mm" shoebox-size smartphone photogrammetry; ">0.5 mm" small parts. Vendor claims, treat as anecdote | L |
| S13 | https://eprintspublications.npl.co.uk/2043/1/mgpg40.pdf | NPL Measurement Good Practice Guide No. 40, "Callipers and micrometers", D. Flack, 2014 | worked caliper uncertainty budget (u_c 0.018 mm, U 0.035 mm k=2), Abbe, parallax, temperature, small-hole inside-jaw error table | H (I downloaded and text-extracted the PDF) |
| S14 | https://uk.rs-online.com/web/p/calipers/2455676 | Distributor listing, Mitutoyo 500-196-30 | +-0.02 mm accuracy, 0.01 mm resolution, 150 mm. Mitutoyo datasheet NOT opened | M |
| S15 | https://mitutoyo.com/metrology-insights/mitutoyo-calipers-digital-dial-and-vernier-calipers-precision-measurement-tools-for-manufacturing/ | Mitutoyo explainer | caliper not Abbe-compliant | M |
| S16 | https://docs.opencv.org/4.x/df/d4a/tutorial_charuco_detection.html | OpenCV ChArUco tutorial | ArUco corners imprecise; ChArUco preferred for precision; disable marker corner refinement | H |
| S17 | https://arxiv.org/abs/2403.04583 | Song et al., CVPR 2024, unbiased estimator for distorted conics | ellipse-centre bias from lens distortion; checkerboard corners unbiased | M (search summary) |
| S18 | https://arxiv.org/abs/1902.04541 ; https://isprs-archives.copernicus.org/articles/XLVIII-2-W7-2024/65/2024/ | Ellipse centre != projected circle centre; eccentricity error | perspective bias of circle centre | M (search summary) |
| S19 | https://api.crossref.org/works/10.3390%2FS23020728 | Sensors 2023: 14 smartphones calibrated on a checkerboard field | intrinsic parameters less stable than DSLR (abstract truncated in my view) | L |
| S20 | https://arxiv.org/abs/2409.09788 | Q-Spatial Bench (EMNLP 2024) | VLMs weak at quantitative distances; reference-object prompting helps | M |
| S21 | https://developers.google.com/ml-kit/genai/prompt/android/get-started | ML Kit GenAI Prompt API | up to 10 images/request, ~4000-token window, quota per app, API 26+, not on unlocked bootloader, 1.0.0-beta5 | H |
| S22 | https://android-developers.googleblog.com/2025/10/ml-kit-genai-prompt-api-alpha-release.html | Prompt API alpha announcement | "performs best on Pixel 10 (Gemini Nano v3)" | M (search summary) |
| S23 | https://developers.google.com/edge/litert/next/tensor-sdk | Google Tensor SDK for LiteRT | Tensor G5/G6, beta, sign-up for experimental access, Ubuntu 22.04 + Bazel workstation | H |
| S24 | https://developers.googleblog.com/en/litert-the-universal-framework-for-on-device-ai/ | LiteRT overview | CompiledModel GPU path, legacy delegates deprecated, NNAPI removal from 2027 (per search summary) | M |
| S25 | https://arxiv.org/abs/2501.07256 | EdgeTAM | 16 FPS on iPhone 15 Pro Max (CoreML), 22x faster than SAM 2; no Android numbers | M |
| S26 | https://huggingface.co/google/gemma-3n-E4B-it-litert-preview ; https://developers.google.com/edge/litert-lm/overview | Gemma 3n LiteRT / LiteRT-LM | gated under Gemma terms; benchmarks on Galaxy S25 Ultra, not Pixel | M |
| S27 | https://onnxruntime.ai/docs/execution-providers/ | ONNX Runtime execution providers | NNAPI, XNNPACK, QNN listed; no Tensor/Pixel-specific EP | H |
| S28 | https://www.open3d.org/docs/latest/tutorial/geometry/pointcloud.html | Open3D point-cloud tutorial | `segment_plane` RANSAC, `detect_planar_patches`, DBSCAN; no cylinder/sphere RANSAC on that page | H |
| S29 | https://www.open3d.org/docs/latest/tutorial/pipelines/rgbd_integration.html | Open3D RGBD integration tutorial | ScalableTSDFVolume, voxel 7.8 mm, "lower voxel = more sensitive to depth noise" | H |
| S30 | https://doc.cgal.org/latest/Shape_detection/index.html ; https://raw.githubusercontent.com/CGAL/cgal/master/Shape_detection/package_info/Shape_detection/license.txt | CGAL Shape Detection (6.2.1 docs) + licence file | Efficient RANSAC (plane, sphere, cylinder, cone, torus), region growing; licence file reads "GPL (v3 or later)" | H |
| S31 | https://cg.cs.uni-bonn.de/backend/v1/files/publications/schnabel-2007-efficient.pdf | Schnabel, Wahl, Klein 2007, Efficient RANSAC | original method, randomised, may miss small shapes | M |
| S32 | https://www.bipm.org/documents/20126/2071204/JCGM_100_2008_E.pdf | JCGM 100:2008 (GUM) | URL resolves to a PDF (binary not parsed); cited for law of propagation of uncertainty and u/U/k conventions from general knowledge | M |
| S33 | https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10648760/ ; https://link.springer.com/article/10.1007/s00414-026-03921-y | Smartphone photogrammetry on heads/faces | S22 head measurement bias about -1.15 +- 0.53 mm; faces vs structured light: caution. Human-body, not machined parts. Search summary only | L |

## B. Repositories inspected (shallow clone, read only, nothing executed, no code copied)

| # | Repo | Commit inspected | Last commit date | Licence found (file / README / model card) |
|---|---|---|---|---|
| R1 | https://github.com/prs-eth/point2cad | 81e15bfa952aee62cf06cdf4b0897c552fe4fb3a | 2024-09-25 | LICENSE file is Apache-2.0 text, README says "CC-BY-NC 4.0 ... research only". CONFLICT; treat as non-commercial. Needs PyMesh/Docker + GPU |
| R2 | https://github.com/Hippogriff/parsenet-codebase | 223ed936b456b3a6cc3259222303b93143c3fee2 | 2020-09-25 | NO licence file found (default: all rights reserved). Pretrained weights linked from Point2CAD README |
| R3 | https://github.com/lingxiaoli94/SPFN | 8c0ce59d762781b5e13d18826bac3a3d4e94ce8c | 2020-12-03 | MIT (LICENSE + README) |
| R4 | https://github.com/filaPro/cad-recode | 03e3262119b38939feaa44b8368ad8db99243d47 | 2025-11-16 | LICENSE.md = CC BY-NC 4.0; HF models filapro/cad-recode and -v1.5 = cc-by-nc-4.0 (HF API); base model Qwen2-1.5B |
| R5 | https://github.com/col14m/cadrille | d72acc687273d31d62afe62eb9ded8b66b835321 | 2026-09-01 | code Apache-2.0; HF weights maksimko123/cadrille(-rl) = cc-by-nc-4.0 (HF API); Qwen2-VL based |
| R6 | https://github.com/mikacuy/point2cyl | 6a6b67e940cbad83dc0d3ab4ad8a10c7e3669fca | 2023-10-09 | MIT |
| R7 | https://github.com/colmap/colmap | 950bddb | 2026-12-04 | BSD (new BSD) |
| R8 | https://github.com/cdcseacave/openMVS | 8dad1e7 | 2026-11-26 | AGPL-3.0 |
| R9 | https://github.com/alicevision/AliceVision | 659b330 | 2026-12-04 | MPL-2.0 (some libmv MIT) |
| R10 | https://github.com/openMVG/openMVG | e0162ae | 2026-11-06 | MPL-2.0 |
| R11 | https://github.com/ChaoningZhang/MobileSAM | f706ad9 | 2026-05-05 | Apache-2.0 |
| R12 | https://github.com/facebookresearch/EdgeTAM | 7711e01 | 2026-01-26 | Apache-2.0 |
| R13 | https://github.com/facebookresearch/sam2 | 2b90b9f | 2024-12-15 | Apache-2.0 |
| R14 | https://github.com/isl-org/Open3D | 2ce4f7e | 2026-11-13 | MIT |
| R15 | https://github.com/microsoft/MoGe | 74fbce0 | 2026-08-19 | code MIT (DINOv2 parts Apache-2.0); weights licence not checked; README now lists MoGe-3 (arXiv 2607.17967, not evaluated) |
| R16 | https://github.com/apple/ml-depth-pro | 9e65e4d | 2026-09-11 | Apple custom software licence (applies to code and weights per README); not OSI; read before use |
| R17 | https://github.com/DepthAnything/Depth-Anything-V2 | a561b84 | 2026-03-24 | Small = Apache-2.0; Base/Large/Giant = CC-BY-NC-4.0 |
| R18 | https://github.com/lpiccinelli-eth/UniDepth | 8d8cfe4 | 2025-05-18 | CC BY-NC 4.0 |
| R19 | https://github.com/YvanYin/Metric3D | eb5b6fa | 2025-03-13 | BSD 2-clause code; commercial enquiries redirected to authors |

Raw licence files fetched via URL (not cloned): PCL (BSD-3, https://raw.githubusercontent.com/PointCloudLibrary/pcl/master/LICENSE.txt), ncnn (BSD-3, Tencent/ncnn LICENSE.txt), Ceres Solver (BSD-style, ceres-solver/ceres-solver LICENSE), AprilTag (BSD-2, AprilRobotics/apriltag LICENSE.md), OpenCV 4.x (Apache-2.0), LiteRT (Apache-2.0).

Not fetched / not found: any peer-reviewed ARCore Depth API accuracy-vs-distance study; any Android latency benchmark for MobileSAM/EdgeTAM; any ONNX Runtime Tensor-G5 acceleration statement; Mitutoyo manufacturer datasheet; any phone-photogrammetry study on small machined parts with CMM reference.
