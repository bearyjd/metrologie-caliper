# WS-C sources (Android spatial computing, Pixel 10 Pro Fold, GrapheneOS, annotations)

All accessed 2026-12-06. Reliability scale: HIGH = primary vendor/project page or release notes; MED = reputable secondary or search snippet of a primary page; LOW = forum report, README claim, or search-engine summary only.

**Collection caveats.**
- Pages were read through a summarising fetch tool, so facts are as summarised from the page, not raw HTML.
- GrapheneOS forum threads S37 were read as raw JSON posts from the forum's API.
- The agent shell became unusable (disk full) midway. No repositories were cloned, so no commit hashes or source files were inspected. Repo licence, activity, and star facts come from GitHub web pages only.
- Items marked "search snippet" were seen only in web-search result summaries, not on the page itself.

| ID | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://developers.google.com/ar/devices | ARCore supported devices list | Pixel 10 Pro Fold supported + Depth API; no ToF notes for Pixel 10 | HIGH |
| S2 | https://github.com/google-ar/arcore-android-sdk/releases | ARCore SDK release notes | Latest 1.57.0 (16 Oct, year not printed), 1.56.0 float-metre depth APIs, targetSdk 37 | HIGH (no years shown) |
| S3 | https://developer.android.com/develop/xr/jetpack-xr-sdk | Jetpack XR SDK overview | Library list, Developer Preview banner, ARCore-for-Jetpack-XR "only supports Android XR" warning | HIGH |
| S4 | https://developer.android.com/jetpack/androidx/releases/xr-arcore | ARCore for Jetpack XR release notes | 1.0.0 stable 2026-10-21, 1.1.0-alpha02 2026-11-18, alpha08 GPS-for-AR support, SpatialAnnotation, AugmentedImage, QrCode | HIGH |
| S5 | https://developer.android.com/jetpack/androidx/releases/xr-scenecore | SceneCore release notes | 1.0.0 stable, 1.1.0-alpha02 (2026-11-18) | HIGH |
| S6 | https://developers.google.com/ar/develop/depth | ARCore Depth concept | Depth-from-motion + ML, optional ToF fusion, 0 to 65 m, best 0.5 to 5 m | HIGH |
| S7 | https://developers.google.com/ar/develop/java/depth/raw-depth | Raw Depth guide | uint16 depth, Y8 confidence 0 to 255, no sensor needed | HIGH |
| S8 | https://developer.android.com/develop/xr/jetpack-xr-sdk/work-with-arcore | ARCore for Jetpack XR guide | Session create on XR device or supported ARCore device | HIGH |
| S9 | https://developer.android.com/develop/xr/jetpack-xr-sdk/arcore/depth.md.txt | Jetpack XR depth guide | DepthEstimationMode, permission, device types listed (headsets/wired glasses) | HIGH |
| S10 | https://developers.google.com/ar/reference/java/com/google/ar/core/Config | ARCore Config reference | Config options list | HIGH |
| S11 | https://developers.google.com/ar/develop/java/camera-configs | Camera configs | 30/60 fps filter, depth sensor usage, fixed focus default, no high-res CPU sizes stated | HIGH |
| S12 | https://developers.google.com/ar/develop/java/camera-sharing | Shared Camera API | CPU 640x480 + GPU ~1920x1080 default, extra streams, undocumented limits | HIGH |
| S13 | https://developers.google.com/ar/develop/java/augmented-images | Augmented Images | 20 images, quality score, moving images | HIGH |
| S14 | https://developers.google.com/ar/develop/java/cloud-anchors/overview-android | Cloud Anchors | Needs internet, uploads feature map | HIGH |
| S15 | https://developers.google.com/ar/develop/geospatial | Geospatial API | VPS from Street View, outdoor focus | HIGH |
| S16 | https://developers.google.com/ar/reference/java/com/google/ar/core/Camera | Camera reference | getPose, intrinsics, tracking state/failure reason; no extrinsics or physical camera ID | HIGH |
| S17 | https://developers.google.com/ar/reference/java/com/google/ar/core/CameraIntrinsics | CameraIntrinsics reference | fx, fy, cx, cy in pixels; distortion not mentioned | HIGH |
| S18 | https://developers.google.com/ar/reference/java/com/google/ar/core/CameraConfig | CameraConfig reference | Image/texture size, FPS range, camera ID, depth/stereo usage | HIGH |
| S19 | https://developers.google.com/ar/discover/supported-devices | What "supported" means | Certification, shipped with Google Play, 85% Depth API support Nov 2026 | HIGH |
| S20 | https://developers.google.com/ar/develop/java/enable-arcore | Enable ARCore | Play Store install flow, requestInstall downloads device profile, network may be needed | HIGH |
| S21 | https://developers.google.com/ar/develop/anchors | Anchors guidance | Local anchors app-instance only, drift, 8 m guidance | HIGH |
| S22 | https://developers.google.com/ar/develop/java/instant-placement/developer-guide | Instant Placement | Approximate distance, no accuracy figures | HIGH |
| S23 | https://developers.google.com/ar/develop/java/depth/overview | Depth overview | Occlusion use, accuracy statements | HIGH |
| S24 | https://developer.android.com/reference/kotlin/androidx/xr/arcore/SpatialAnnotation | SpatialAnnotation reference | Experimental quad tracking API, 1.1.0-alpha02 | HIGH |
| S25 | https://developer.android.com/reference/kotlin/androidx/xr/runtime/SessionCreateResult | SessionCreateResult | ApkRequired / UnsupportedDevice cases | HIGH |
| S26 | https://developer.android.com/develop/xr/devices | Android XR device types | Headsets, wired glasses, audio/display glasses | HIGH |
| S27 | https://developer.android.com/develop/xr/openxr | OpenXR on Android XR | OpenXR 1.1; marker/image/object tracking, depth, anchors, scene mesh | HIGH |
| S28 | https://developer.android.com/media/camera/camera2/multi-camera | Camera2 multi-camera | Logical vs physical cameras, LENS_DISTORTION, physical IDs | HIGH |
| S29 | https://developer.android.com/media/camera/camera2/foldable-devices | Foldable devices and cameras | Active physical ID changes on fold, do not cache characteristics | HIGH |
| S30 | https://developer.android.com/develop/ui/compose/layouts/adaptive/foldables/make-your-app-fold-aware | Fold-aware Compose | FoldingFeature, tabletop/book posture, no hinge angle | HIGH |
| S31 | https://en.wikipedia.org/wiki/Pixel_10 | Pixel 10 family article | Tensor G5 TSMC 3 nm, base Pixel 10 specs (Pro Fold section not on page) | MED |
| S32 | https://store.google.com/us/product/pixel_10_pro_fold_specs?hl=en-US (and regional variants) | Google Store Pixel 10 Pro Fold specs | Camera specs, LDAF, sensors, Bluetooth 6, UWB, 16 GB RAM. Direct fetch was truncated; facts from search-result snippets | MED |
| S33 | https://www.notebookcheck.net/Tensor-G5-exhibits-middling-performance-alongside-Pixel-10-Pro-Fold-on-Geekbench.1055149.0.html ; https://9to5google.com/2025/08/27/google-pixel-10-tensor-g5-chip-benchmarks-heat/ ; Beebom and HotHardware Pixel 10 reviews | Tensor G5 benchmark and thermal reviews | GPU name for Pro Fold (leak), sustained-load numbers for Pixel 10 Pro/XL (search snippets) | LOW-MED |
| S34 | https://grapheneos.org/usage | GrapheneOS usage guide | Sandboxed Play model, Sensors/Network toggles, camera permission, Storage Scopes | HIGH |
| S35 | https://grapheneos.org/faq | GrapheneOS FAQ | Pixel 10 Pro Fold supported to Oct 2032, Network permission, USB-C | HIGH |
| S36 | https://grapheneos.org/releases | GrapheneOS release notes | Latest 2026120400; 2025030700 AR install fix; auto-install disable; kernel notes | HIGH |
| S37 | https://discuss.grapheneos.org/d/8671 ; /d/2643 ; /d/20509 ; /d/1512 (read via https://discuss.grapheneos.org/api/discussions/<id>) | GrapheneOS forum threads on Play Services for AR | Install history and user reports | LOW (user reports) |
| S38 | https://github.com/GrapheneOS/os-issue-tracker/issues/4956 | "Cannot enable Google AR services" | ENABLE button bug, fix in 2025030700, 2026 recurrences | MED |
| S39 | https://github.com/GrapheneOS/os-issue-tracker/issues/7679 | Pixel 10a Google Camera crash | EdgeTPU SELinux denial; fixed via adevtool PR 335 (2026-06-05) | MED |
| S40 | https://github.com/GrapheneOS/os-issue-tracker/issues/4332 | Google Camera Add Me crash | Open issue; AR services installed | MED |
| S41 | https://github.com/streetcomplete/StreetMeasure/issues/19 | StreetMeasure issue | Maintainer confirms the app needs Google Play Services for AR | MED |
| S42 | https://github.com/beldatronai/scan-and-map/pull/3 | ScanMap PR | Claims GrapheneOS Pixel use, Network toggle on AR services, unverified across versions | LOW |
| S43 | https://github.com/SceneView/sceneview and /releases | SceneView repo | Apache-2.0, v4.79.0 (2026-12-02), Android stable, single named maintainer | MED |
| S44 | https://github.com/google/filament/releases | Filament releases | v1.81.1 (04 Dec), v1.81.0 (17 Nov) | HIGH (licence not shown) |
| S45 | https://pmc.ncbi.nlm.nih.gov/articles/PMC9785098/ | Kim et al., Sensors 2022, four proprietary VIO systems | ARCore drift numbers (LG V60, ARCore 1.29) | HIGH |
| S46 | https://arxiv.org/pdf/1807.09828 | ADVIO dataset | ARCore loop-closure jumps (search snippet) | MED |
| S47 | https://par.nsf.gov/biblio/10358173 | Scargill et al., Here To Stay, 2022 | Position errors above 10 cm on best phones. The 3.4 cm / 25.1 cm figures came from a search summary and are not confirmed | HIGH (abstract) / LOW (extra numbers) |
| S48 | https://arxiv.org/pdf/2204.01693 | Monocular social-distance depth study | ARCore depth error versus LiDAR on OnePlus 6 (search snippet) | LOW |
| S49 | https://github.com/rpng/open_vins | OpenVINS | GPL-3.0, v2.7 (2023-05), ROS | MED |
| S50 | https://github.com/UZ-SLAMLab/ORB_SLAM3 | ORB-SLAM3 | GPLv3, V1.0 2021-12-22, commercial licence available | MED |
| S51 | https://github.com/VladyslavUsenko/basalt | Basalt | BSD-3-Clause, desktop only | MED |
| S52 | https://github.com/HKUST-Aerial-Robotics/VINS-Mono | VINS-Mono | GPL-3.0, iOS port referenced | MED |
| S53 | https://github.com/AaltoML/HybVIO | HybVIO | GPLv3, research-only | MED |
| S54 | https://github.com/goldbattle/open_vins_mobile | OpenVINS mobile (Android) | GPL-3.0, Camera2 to JNI, 57 stars, no performance claims | MED |
| S55 | https://github.com/openxrlab/xrslam | XRSLAM | Apache-2.0, iOS app listed | MED |
| S56 | https://github.com/AprilRobotics/apriltag and raw LICENSE.md | AprilTag | BSD-2-Clause, estimate_tag_pose, IPPE_SQUARE note | HIGH |
| S57 | https://arxiv.org/pdf/1908.01450 (TopoTag) ; https://arxiv.org/pdf/2103.09141 ; AprilTag drone study (search results) | Marker pose accuracy results | Tag position and rotation error figures (search snippets) | LOW-MED |
| S58 | https://www.ncbi.nlm.nih.gov/pmc/articles/PMC6960891/ | Analysis and Improvements in AprilTag Based State Estimation | Yaw error dominance (search snippet) | MED |
| S59 | https://github.com/lturing/ORB_SLAM3_modified ; https://www.graphics.tu-bs.de/publications/moller2020porting ; https://github.com/openxrlab/xrslam ; OpenVIO arXiv result | Android-adjacent VIO items found by search | ORB-SLAM3 data-capture Android app; VINS-Mobile Android port; OpenVIO; Kimera-VIO licence (search snippets only) | LOW |
| S60 | https://blog.google/products-and-platforms/platforms/android/samsung-galaxy-xr/ | Galaxy XR launch post | First Android XR headset, 2025-10-22 | HIGH |
| S61 | https://github.com/google-ar/arcore-android-sdk | ARCore SDK repo page | Additional Terms of Service, disclosure requirement, repo layout | MED |
| S62 | https://www.androidauthority.com/no-grapheneos-google-pixel-11-3704622/ | Android Authority on Pixel 11 | Reported lack of GrapheneOS support for Pixel 11 (search result) | LOW |
| S63 | https://xdaforums.com/t/pixel-11-series-will-not-get-graphaneos-support.4799981/ | XDA thread | Same, with conflicting follow-up report (search result) | LOW |
