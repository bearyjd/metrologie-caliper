# Sources: WS-G (licensing, privacy, Linux companion)

All accessed 2026-12-06. GitHub data via authenticated `gh api` (read-only) or raw.githubusercontent.com; Hugging Face via the public model API. "Reliability": H = primary source/file read; M = primary but summarised by a fetch tool; L = secondary/search-result only. No repository was cloned (disk full); no commit hashes recorded. Blob-SHA prefixes of the licence files read are given where useful.

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://github.com/opencv/opencv (API: repos/opencv/opencv/license, LICENSE blob d6456956) | OpenCV licence file; release 5.1.0 (2026-11-06) | Apache-2.0 | H |
| S2 | https://github.com/isl-org/Open3D (LICENSE blob c3c3641b, read) | Open3D MIT licence text; v0.20.0 | MIT | H |
| S3 | https://github.com/colmap/colmap (LICENSE blob 9750cb7c, read) | COLMAP licence, "new BSD" + dependency caveat; v4.2.1 | BSD-3, caveat quote | H |
| S4 | https://github.com/cdcseacave/openMVS (API licence AGPL-3.0, blob e2aaab20) | OpenMVS; v2.4.0 (2026-01-20) | AGPL-3.0 | H |
| S5 | https://github.com/alicevision/AliceVision/blob/develop/COPYING.md | AliceVision licensing statement (MPL-2.0, kvld BSD-2, libmv MIT) | MPL-2.0 | H |
| S6 | https://github.com/alicevision/Meshroom/blob/develop/COPYING.md | Meshroom licence (MPL-2.0) | MPL-2.0 | H |
| S7 | https://github.com/openMVG/openMVG (API licence MPL-2.0, blob 14e2f777) | OpenMVG; v2.1 (2023-12-28), pushed 2026-11-07 | MPL-2.0 confirmation | H |
| S8 | https://github.com/introlab/rtabmap (LICENSE blob 6f319b03, read header) | RTAB-Map BSD-style licence; 0.24.2 | BSD | H (header only) |
| S9 | https://github.com/UZ-SLAMLab/ORB_SLAM3 (API licence GPL-3.0) | ORB-SLAM3; last push 2024-07-24 | GPL-3.0 | H |
| S10 | https://github.com/rpng/open_vins (API licence GPL-3.0) | OpenVINS v2.7 | GPL-3.0 | H |
| S11 | https://github.com/VladyslavUsenko/basalt (API licence BSD-3-Clause) | Basalt; pushed 2026-03-22 | BSD-3 | H |
| S12 | https://github.com/AprilRobotics/apriltag/blob/master/LICENSE.md | AprilTag BSD-2-Clause; v3.4.5 | BSD-2 | H |
| S13 | https://github.com/SolveSpace/solvespace (COPYING.txt GPL-3.0; README "GPL v3 or later"; include/slvs.h) | SolveSpace / libslvs | GPL-3.0-or-later | H |
| S14 | https://github.com/FreeCAD/FreeCAD/blob/main/src/Mod/Sketcher/App/planegcs/GCS.h (SPDX LGPL-2.1-or-later) | FreeCAD planegcs source headers; repo licence LGPL-2.1; tag 26.3 | planegcs and FreeCAD licence | H |
| S15 | https://github.com/Open-Cascade-SAS/OCCT (README licence section; OCCT_LGPL_EXCEPTION.txt) | OCCT LGPL-2.1 + exception 1.0; V8_0_2 | LGPL exception text | H |
| S16 | https://github.com/CadQuery/cadquery (LICENSE read) | CadQuery Apache 2.0; v2.8.0 | Apache-2.0 | H |
| S17 | https://github.com/gumyr/build123d (API licence Apache-2.0) | build123d v0.14.0 | Apache-2.0 | H |
| S18 | https://github.com/openscad/openscad/blob/master/COPYING | OpenSCAD: GPLv2 text + CGAL exception | GPLv2 caution | H (per-file notices not read) |
| S19 | https://github.com/blender/blender (README License section; COPYING) | Blender GPL v3 statement | Blender licence | H |
| S20 | https://github.com/SceneView/sceneview-android (API licence Apache-2.0) | SceneView v4.79.0 | Apache-2.0 | H |
| S21 | https://github.com/google/filament (API licence Apache-2.0) | Filament v1.81.1 | Apache-2.0 | H |
| S22 | https://github.com/NordicSemiconductor/Android-BLE-Library (API licence BSD-3-Clause) | Nordic BLE lib 2.11.0 | BSD-3 | H |
| S23 | https://github.com/JuulLabs/kable (API licence Apache-2.0) | Kable 0.46.0 | Apache-2.0 | H |
| S24 | https://github.com/google-ar/arcore-android-sdk/blob/main/LICENSE | ARCore SDK three-section licence (binary under ARCore Additional ToS, source Apache-2.0); release 1.57.0 | ARCore licensing | H |
| S25 | https://dl.google.com/dl/android/maven2/com/google/ar/core/1.57.0/core-1.57.0.pom | Maven POM for AAR: licence "ARCore Additional Terms of Service" | AAR licence | H |
| S26 | https://developers.google.com/ar/develop/terms | ARCore Additional Terms of Service | disclosure, child-directed limit, precedence | M |
| S27 | https://developers.google.com/ar/develop/privacy-requirements | ARCore user privacy requirements | required disclosure text | M |
| S28 | https://raw.githubusercontent.com/google-ar/arcore-android-sdk/main/samples/hello_ar_kotlin/app/src/main/AndroidManifest.xml | Sample manifest: CAMERA, POST_NOTIFICATIONS, `com.google.ar.core=required` | permission minimisation | M |
| S29 | https://github.com/DepthAnything/Depth-Anything-V2 (README "LICENSE" section) | DA-V2 upstream licence statement | Small Apache vs Base/Large/Giant NC | H |
| S30 | https://huggingface.co/api/models/depth-anything/Depth-Anything-V2-{Small,Base,Large,Metric-*} (and `?author=depth-anything`) | HF model tags per repo | per-model licence table | M (uploader-asserted tags) |
| S31 | https://huggingface.co/api/models?author=depth-anything ; https://github.com/ByteDance-Seed/Depth-Anything-3 | DA3 family tags and code licence | DA3 per-variant licences | M |
| S32 | https://github.com/YvanYin/Metric3D (README "License and Contact") | Metric3D code BSD-2 statement | Metric3D | H |
| S33 | https://huggingface.co/JUGGHM/Metric3D | HF repo, no model card ("Entry not found") | weights licence undefined | H (absence) |
| S34 | https://github.com/facebookresearch/segment-anything ; https://huggingface.co/facebook/sam-vit-base ; https://huggingface.co/facebook/sam2.1-hiera-small | SAM / SAM2 code and weight tags | Apache-2.0 | H/M |
| S35 | https://github.com/ChaoningZhang/MobileSAM ; https://huggingface.co/dhkim2810/MobileSAM | MobileSAM code Apache-2.0; HF tag MIT | MobileSAM | H/M |
| S36 | https://github.com/apple/ml-depth-pro/blob/main/LICENSE ; https://huggingface.co/apple/DepthPro/raw/main/LICENSE ; HF tag `apple-amlr` | Depth Pro: GitHub Apple software licence vs HF "Apple Machine Learning Research Model" licence (research purpose) | contradiction | H |
| S37 | https://github.com/cesine/SylvacCalipers | Sylvac BLE reverse engineering, Apache-2.0, last push 2016-02-23 | licence | H |
| S38 | https://github.com/Benjaminbburn/Bluetooth-Calipers | Caliper adapter repo; GitHub licence null; push 2022-05-31 | no-licence finding | H |
| S39 | https://f-droid.org/docs/Anti-Features/ | F-Droid anti-feature definitions | NonFreeDep/NonFreeNet etc. | M |
| S40 | https://f-droid.org/docs/Inclusion_Policy/ | F-Droid inclusion policy | GMS forbidden, flavour requirement | M |
| S41 | https://gitlab.com/fdroid/fdroiddata/-/merge_requests/11785 | Patch to remove non-free ARCore from StreetComplete (seen via search result, not opened) | F-Droid ARCore precedent | L |
| S42 | https://f-droid.org/2022/07/22/maven-central.html (via search) | "Maven Central is not as free as it looks" | Maven audit risk | L |
| S43 | https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html (via search) | F-Droid open letter on Android developer verification (Sept 2026 plan) | distribution risk | L/M |
| S44 | https://www.gnu.org/licenses/license-list.html | FSF licence list (Apache/GPL, MPL-2.0, LGPL-2.1, BSD, CC BY-SA, CC BY-NC) | compatibility statements | M |
| S45 | https://www.gnu.org/licenses/gpl-faq.html | GPL FAQ (AGPL/GPL linking, arm's-length, exceptions, GPLv2-only) | compatibility reasoning | M |
| S46 | https://raw.githubusercontent.com/OpenDroneMap/NodeODM/master/LICENSE (AGPL-3.0 text copy; gnu.org returned HTTP 429) | AGPL sections 1 (System Libraries), 7, 13 | AGPL clauses | M |
| S47 | https://developer.android.com/privacy-and-security/local-network-permission | Android local network permission (Android 16 opt-in, Android 17 enforcement, NsdManager picker) | companion discovery, permissions | H |
| S48 | https://developer.android.com/develop/connectivity/bluetooth/bt-permissions | BLE permissions, `neverForLocation` | permission minimisation | H |
| S49 | https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing | CompanionDeviceManager pairing without location permission | BLE permission minimisation | H |
| S50 | https://grapheneos.org/features | GrapheneOS Network/Sensors toggles, Sandboxed Google Play | GrapheneOS practices | M |
| S51 | https://discuss.grapheneos.org/d/8671-sandboxed-play-services-for-ar (via search) and related threads | Forum evidence on Play Services for AR under Sandboxed Play | ARCore on GrapheneOS | L |
| S52 | https://developer.android.com/jetpack/androidx/releases/security (via search results) | security-crypto deprecation | encryption options | M/L |
| S53 | https://opensource.org/license/cern-ohl-w ; https://cern-ohl.web.cern.ch/ ; https://ohwr.org/project/cernohl/wikis/Documents/CERN-OHL-version-2 (via search) | CERN-OHL v2 S/W/P summaries; OSI approval | hardware licence | M/L |
| S54 | https://github.com/stjordanis/ml-hypersim (mirror of apple/ml-hypersim) | Hypersim CC BY-SA 3.0 statement | dataset licence | L |
| S55 | https://europe.naverlabs.com/research/computer-vision/proxy-virtual-worlds-vkitti-2/ | Virtual KITTI 2 CC BY-NC-SA 3.0 | dataset licence | M |
| S56 | https://github.com/apple/ARKitScenes | ARKitScenes README defers to LICENSE (not read) | unverified licence | M |
| S57 | https://github.com/OpenDroneMap/WebODM ; /NodeODM ; /ODM | AGPL-3.0; WebODM v4.1.1, NodeODM v3.6.2 | reuse candidate | H |
| S58 | https://raw.githubusercontent.com/OpenDroneMap/NodeODM/master/README.md | NodeODM Docker/GPU usage; API docs link | API reference | M |
| S59 | https://colmap.github.io/install.html | COLMAP install: CUDA recommended, HIP/ROCm, Docker image | GPU requirements | M |
| S60 | https://raw.githubusercontent.com/alicevision/AliceVision/develop/INSTALL.md | AliceVision CUDA >= 11.0 for features and depth maps; nvidia/cuda images | GPU requirements | M |
| S61 | https://raw.githubusercontent.com/alicevision/Meshroom/develop/README.md | Meshroom README (no CUDA/headless statement) | absence finding | M |
| S62 | https://github.com/tus/tusd | tusd resumable upload server, MIT, v2.10.4 | upload reuse | H |
| S63 | https://github.com/nerfstudio-project/nerfstudio ; /gsplat ; https://github.com/pierotofy/OpenSplat | Apache-2.0 / Apache-2.0 / AGPL-3.0 | splat licences | H |
| S64 | https://github.com/tailscale/tailscale ; https://github.com/juanfont/headscale | BSD-3-Clause both | overlay licences | H |
| S65 | https://github.com/kde/kdeconnect-android | KDE Connect Android, GPL-2.0 per GitHub | pairing prior art | H (licence per-file not read) |
| S66 | https://github.com/google-ai-edge/LiteRT ; /mediapipe ; https://github.com/Tencent/ncnn (LICENSE.txt) | Apache-2.0, Apache-2.0, BSD-3 + third-party | on-device inference libs | H |
| S67 | https://github.com/graphdeco-inria/gaussian-splatting/blob/main/LICENSE.md | Inria/MPII research licence | 3DGS avoid | H |
| S68 | https://github.com/tus/tus-android-client | Android tus client; no LICENSE file at top level (API 404) | unverified licence | H (absence) |

Not obtained / not verified (see docs): AGPL full text from gnu.org (HTTP 429, used S46 copy); official GrapheneOS statement on Google Play Services for AR; ONNX Runtime licence endpoint (404); tus protocol specification; Play Store policy on AGPL apps; OpenMVS GPU requirements; Obtainium and IzzyOnDroid policies.
