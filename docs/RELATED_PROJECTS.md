# Related projects (open-source candidates), WS-A

Date of research: 2026-12-06. Source numbers [n] refer to docs/sources/WS-A.md. Evidence labels: VERIFIED (I read source/LICENSE/API data), DEMONSTRATED (others show it working), PLAUSIBLE, HYPOTHESIS, FUTURE.

Scope: Android/spatial, scanning, caliper-interface and AI scan-to-CAD candidates from brief §15, plus extra finds. CV libraries (OpenCV, COLMAP, etc.) get a maturity/licence check only; other workstreams go deep.

Licence-compatibility key (target: AGPL-3.0 for Métrologie): Apache-2.0, MIT, BSD, MPL-2.0 (file-level copyleft), GPL-3.0 and AGPL-3.0 can be combined with AGPL-3.0 code (GPL-3.0 §13 / AGPL-3.0 §13 allow it). GPL-2.0-only, CC-BY-NC(-SA), "no licence" and proprietary terms cannot be incorporated. This is an engineering reading, not legal advice.

## 0. Headline findings

1. No inspected project combines caliper + camera + AR guidance + constraint-based CAD (see COMPETITIVE_LANDSCAPE.md). The nearest open artefacts are fragments: Blind-Calipers (guided caliper prompts via MCP, no camera), InstrumentInput (caliper into FreeCAD sketch fields), ReMeasure (AR ruler), 3d-recon / ScanDot (scanning).
2. Almost every relevant open repo is very young (created Sept-Nov 2026) and has one contributor. Stars are not a quality signal: ScanDot shows 490 stars on a repo created 2026-11-13 (three weeks old, unexplained). Nothing here is a mature base to fork.
3. The GATT protocol for premium (Sylvac) calipers is documented by the vendor, and the vendor documents/libraries have a no-modification licence; the Apache-2.0 `sylvac-measure` is a clean re-implementation reference. Most cheap calipers are HID keyboards (no GATT), which on Android means key-event capture.
4. All the best AI scan-to-CAD research code reviewed has non-commercial licences (CAD-Recode, Text2CAD, Point2CAD README) and needs GPU; it cannot be bundled into an AGPL app and cannot run on-phone. Candidate for an optional self-hosted Linux service at most, and only where licence terms are acceptable.
5. ARCore is proprietary at the binary level (ARCore Additional Terms of Service) and depends on Google Play Services for AR; GrapheneOS support is unresolved in public sources (user threads only). SceneView, ReMeasure and any ARCore sample inherit that dependency.

## 1. Caliper / instrument interface candidates

### 1.1 Sylvac developer tools (SylvacDev/BluetoothDevTools)
- URL: https://github.com/SylvacDev/BluetoothDevTools [5]. Licence: three-part LICENSE file (VERIFIED): MIT for sample code (C#, Rust, python example, header, udev rules, snippets); "Sylvac Free License" for the compiled libraries and the PDF specs (use to develop software for Sylvac instruments, redistribute unmodified, no modification, not sellable alone); third-party components under their own licences.
- Language: C/Rust/C#/Python samples and PDFs. Latest release: none (no GitHub releases, API 404). Last activity: commit 2026-11-26 (VERIFIED). Contributors: 5 (API). Maintenance: vendor-maintained, active.
- Actual functionality: documentation of SDS (Simple Data Service) and SMS (Sylvac Metrology Service) GATT profiles, PDF specs, samples, BLED112 dongle docs.
- Android/Linux: protocol is plain BLE GATT, works on both. Hardware: any Sylvac BLE instrument in SIMPLE profile (no pairing, per [4]); instrument cost 90 EUR used S_Cal EVO per [1].
- Limitations: Sylvac-specific; premium price tier. Integration complexity: low (spec is public). AGPL compatibility: MIT samples yes; the Free-licensed libs/PDFs no (cannot modify or relicence; do not bundle). Recommendation: REFERENCE the spec; implement own Kotlin driver; do not vendor Sylvac binaries/PDFs.

### 1.2 sylvac-python / sylvac-measure (stv0g)
- URL: https://codeberg.org/stv0g/sylvac-python [4]; PyPI `sylvac-measure` 0.3.0 per pyproject (VERIFIED). Licence Apache-2.0 (VERIFIED, LICENSE and pyproject). Python (bleak >=3, aiostream). Last commit 2026-06-21. Single author (clone shows one commit; shallow).
- Verified in source: SDS measurement characteristic `00005020-0000-1000-8000-00805f9b34fb` (notify, signed 32-bit LE), parameters `00005021-...` (UINT16 bitmap), SMS service `c1b25000-caaf-6d0e-4c33-7dae30052840` with data-send (indicate), remote request (write w/o response) and response (notify) characteristics, plus DIS/battery. Only one tested device (S_Cal EVO). ~1.8k lines.
- Limitations: Python/desktop only; untested on other Sylvac models. Integration: protocol is directly portable to Kotlin (BluetoothGatt). AGPL: compatible. Recommendation: REFERENCE (port constants and decode logic with attribution).

### 1.3 InstrumentInput (stv0g, FreeCAD addon)
- URL: https://codeberg.org/stv0g/InstrumentInput [3]; coverage [1][62]. Apache-2.0 (VERIFIED, SPDX headers). Python/PySide6, ~460 lines. Last commit 2026-06-13.
- Implemented (VERIFIED in `focus_handler.py`/`sylvac_handler.py`): global Qt event filter tracks the focused QLineEdit/QuantitySpinBox and writes the incoming measurement into it; Sylvac only. No constraint solving, no feature association, no camera. This is "caliper as keyboard with units", i.e. the manual workflow Métrologie wants to automate.
- Recommendation: REFERENCE (UX pattern: reading goes to the active field). Useful ideas: target-field focus model maps to Métrologie "active measurement".

### 1.4 Blind-Calipers (JPDoesDev)
- URL: https://github.com/JPDoesDev/Blind-Calipers [10]. MIT (VERIFIED). Rust, Linux (evdev), release v0.1.0 2026-12-03; created 2026-11-28 (a week old). One contributor.
- Implemented (VERIFIED from README; src not audited): reads HID-keyboard calipers through evdev (grabs device), shows large text, averaging/statistics, saved averages, JSON export (units not recorded), and an MCP server exposing `request_measurement(prompt,count,timeout,save_as)`, `get_reading`, `get_session` etc. An AI assistant asks the user for a named measurement ("Bore diameter, top face"), blocks until it arrives, returns mean/stdev/spread. The README names reverse-engineering a part from a 3D scan in CAD as the use case.
- Significance: closest existing artefact to the guided-measurement loop, but the "plan" lives in an LLM chat, there is no geometry model, no camera/AR, no constraint association. Prompt-driven and unit-less. Android: not applicable (Linux evdev). Recommendation: REFERENCE (validates demand; shows `request_measurement` as an API shape; possible Linux-companion integration via MCP). Risk: a week-old project; may change or vanish.

### 1.5 SpeakingCaliperApp (MachineryEnchantress; Hackaday 2020 [7])
- URL: https://github.com/MachineryEnchantress/SpeakingCaliperApp [6]. GPL-3.0 (API). Java, 125-line MainActivity. Last commit 2020-07-23. Abandoned; ~24 stars.
- VERIFIED in source: it contains an `EditText` and `TextToSpeech`; no BluetoothGatt/UUIDs. It works because HID-keyboard calipers type into the focused EditText, then the app speaks the text. Evidence that on Android a HID caliper needs no BLE code but also gives no unit/metadata and relies on focus.
- Recommendation: REFERENCE only (confirms HID-keyboard path on Android works as input; useful negative: no GATT).

### 1.6 SylvacCalipers (cesine, 2016) and other adapters
- https://github.com/cesine/SylvacCalipers [8]: Apache-2.0, Java, Android BLE-GATT sample modified for S_Cal EVO, last commit 2016-02-22 (VERIFIED), README says the meaning of characteristics is unknown. ABANDONED; superseded by the vendor documentation and sylvac-python. Useful as proof an Android GATT client was built in 2016. Recommendation: avoid (outdated), reference only.
- Adapters that add BLE to wired calipers (iGaging/Mitutoyo SPC): Benjaminbburn/Bluetooth-Calipers [9] (no licence, ESP32 as BLE keyboard, STEP/STL case, tested on iGaging 5-pin), Mew463/esp32-caliper [12] (no licence; author says ~40 hours, 3 PCB revisions), mirdej/calipers [13] (no licence), captainchorche/CardCaliper [11] (M5Stack Cardputer; licence flagged NOASSERTION by GitHub, LICENSE text reads MIT/2018 Marius G, so provenance unclear). Without a licence no code may be copied (default copyright). Recommendation: REFERENCE for hardware ideas; Métrologie should document the SPC/Digimatic-over-ESP32 route as a driver family, not depend on any of these.

## 2. Android AR / spatial candidates

### 2.1 ARCore SDK and samples (google-ar/arcore-android-sdk)
- URL: https://github.com/google-ar/arcore-android-sdk [44]. Licence (VERIFIED from LICENSE): samples/source Apache-2.0; ARCore binaries, `arcore_c_api.h`, aar/apk under ARCore Additional Terms of Service (proprietary). Latest release 1.57.0 (2026-10-16). Contributors 18 (API). Pushed 2026-10-16. Open issues 465. C/Java/Kotlin; Google-maintained.
- Samples present (VERIFIED, repo listing): hello_ar_kotlin/java/c, raw_depth_java, augmented_image (reference-image tracking), computervision, shared_camera, recording_playback, semantics, geospatial, cloud anchors.
- Depth (VERIFIED, official docs [45]): depth-from-motion works without a depth sensor, fuses ToF if present; "most accurate results" 0.5 to 5 m; low-feature surfaces give imprecise depth. So close-range (<0.5 m) small-part geometry sits outside the documented sweet spot (PLAUSIBLE that mm accuracy is unattainable at that range; a feasibility experiment is needed; another workstream owns this).
- Accuracy evidence (B): ARCore drift/position errors are cm-scale in published tests [54]; no mm-scale ARCore-vs-caliper study found.
- GrapheneOS: needs Google Play Services for AR; only user forum threads found, unanswered [53]. Treat as unresolved risk.
- Integration: easy (Kotlin). Recommendation: REUSE as an optional pose/anchor provider behind an interface (do not make it mandatory), plan an ARCore-free path (image-fiducial/photo-only mode).

### 2.2 ARCore for Jetpack XR / Android XR
- Docs [46]: session creation works "on either an Android XR device, or on a supported ARCore device"; offers planes, anchors, hands, face, depth, device pose. Alpha/beta status not verified here. Recommendation: REFERENCE and design the AR abstraction so a Jetpack XR Session can replace the phone ARCore session later (FUTURE).

### 2.3 SceneView (sceneview/sceneview)
- URL: https://github.com/sceneview/sceneview [43]. Apache-2.0 (VERIFIED). Kotlin, Compose, Filament + ARCore; v4.79.0 released 2026-12-02; 46 contributors, 144 open issues, ~1.4k stars, pushed 2026-12-05 (API). Described as maintained successor of Sceneform; README says versions 2.x and 3.x are outdated and API changed (migration section); README lists production use (claims, unverified).
- Risk: very fast version churn (ReMeasure pins 2.3.0 per its version catalogue, VERIFIED) and "AI-first" marketing; inherits ARCore dependency. Recommendation: ADAPT/REUSE as the AR + 3D rendering layer candidate, subject to a prototype (anchored dimension lines, performance on Pixel 10 Pro Fold).

### 2.4 Filament (google/filament)
- Apache-2.0, C++, 20.8k stars, pushed 2026-12-05 [49]. Google renderer; the engine under SceneView. Recommendation: REUSE (indirectly).

### 2.5 ReMeasure (Qu4X/ReMeasure)
- URL: https://github.com/Qu4X/ReMeasure [42]. Apache-2.0 (VERIFIED). Kotlin/Compose/Material 3, ~4.4k lines, release 1.0.0 (2026-09-16), single contributor (also a fork by arad71). SceneView 2.3.0 + ARCore 1.47.0.
- Implemented (VERIFIED in file list and MeasurementMath.kt): two-point AR distance via hit-test, snapping of a candidate point to vertical/horizontal axes within 3.5 cm, unit formatting (min displayed unit 0.1 mm, but ARCore accuracy is cm-scale), history, level, snapshot. No Bluetooth, no CAD, no accuracy validation.
- Recommendation: REFERENCE for UI patterns (reticle, snapping, history sheet); Apache so small pieces can be adapted. Not a base.

### 2.6 ScanDot (faizwashere/ScanDot)
- URL: https://github.com/faizwashere/ScanDot [40]. MIT (VERIFIED). Kotlin app (~2.6k lines main) + Python/COLMAP workstation pipeline. Created 2026-11-13; 490 stars (unexplained); CI badge; release `v0.3.0-preview.1`; I could not establish contributor count (history hidden by shallow clone; API shows 1).
- Implemented (VERIFIED in `DepthFusion.kt`, README): ARCore depth to a bounded voxel cloud (default 25 mm voxel, max 150k points, confidence threshold), local storage, viewer, unit tests for fusion. README says it is "not validated measurements" and "does not reconstruct ordinary video on the phone".
- Limitations: room-scale defaults (package `com.roomscan`), 25 mm voxel is useless for small parts, requires ARCore Depth support. Recommendation: REFERENCE (clean worked example of ARCore depth to cloud); not reuse.

### 2.7 3d-recon (ChRotsides/3d-recon)
- URL: https://github.com/ChRotsides/3d-recon [41]. AGPL-3.0 (VERIFIED LICENSE). Python, Kotlin, Rust (`recon_core` via uniffi), C++ (OpenVINS native), ~39k lines. Repo created 2026-11-07; its docs reference work dating from Aug-Oct 2026, so history predates the repo. One contributor.
- README claims: phone-only room scanning without ARCore/LiDAR: OpenVINS VIO, monocular depth (Depth Anything V2 / Metric3D / UniDepth), voxel-hash TSDF, relocalisation, simulator. VERIFIED limits from its own docs: HANDOFF (2026-08-19) says frame alignment "is not happening correctly", ROADMAP lists reliable handheld start, drift on long walks and calibration for non-S23 Ultra phones as open; native build needs separately patched OpenVINS sources; models are not shipped.
- Fit: room-scale, not part-scale; mono depth has per-frame scale error by its own admission. Same licence as Métrologie, so ideas/code could legally be adapted. Recommendation: REFERENCE now; revisit as a Phase 2 ARCore-free scanning option.

### 2.8 RTAB-Map
- https://github.com/introlab/rtabmap [48]: BSD-3-Clause (VERIFIED LICENSE), C++, 4.1k stars, release 0.24.2 (2026-10-25), pushed 2026-12-06, 585 open issues. Android app (package com.introlab.rtabmap) exists per ROS source docs and Play (listing details unverified [48]); iOS app exports PLY/LAS/OBJ with loop closure (store listing). Mature but heavy. Recommendation: REFERENCE; consider only if SLAM is needed beyond ARCore.

### 2.9 ARCore Depth Lab
- https://github.com/googlesamples/arcore-depth-lab: Apache-2.0, Unity C#, release 2.0.0 (2021-05-22), pushed 2026-05-14 [47]. Reference only (Unity).

## 3. Computer-vision and reconstruction libraries (high-level only)

| Project | Licence (verified how) | Lang | Stars / last push | Notes for Métrologie | Rec. |
|---|---|---|---|---|---|
| OpenCV (opencv/opencv) | Apache-2.0 (API) | C++ | 91.9k / 2026-12-06 | ArUco/ChArUco, calibration, Android SDK exist; foundation for markers | REUSE |
| AprilTag (AprilRobotics/apriltag) | BSD-2-Clause (LICENSE text) | C | 2.6k / 2026-08-07 | fiducials; low overhead | REUSE |
| Open3D (isl-org/Open3D) | MIT (LICENSE text) | C++/Py | 14.3k / 2026-12-02 | desktop/Linux service; no Android build assumed | REUSE (companion) |
| COLMAP | new BSD (LICENSE text; "dependencies may change resulting licence") | C++ | 13.4k / 2026-12-04 | SfM/MVS on Linux; ScanDot uses it for offline pipeline | REUSE (companion) |
| AliceVision / Meshroom | MPL-2.0 (COPYING.md) | C++ | 3.5k / 2026-12-06 | photogrammetry; MPL file-level | REFERENCE/REUSE (companion) |
| OpenMVS | AGPL-3.0 (API) | C++ | 4.3k / 2026-12-04 | same licence family as target | REUSE (companion) |
| ORB-SLAM3 | GPL-3.0 (API) | C++ | 9.3k / last push 2024-07-24 | dormant; ROS/desktop; GPL ok with AGPL | AVOID for mobile |
| OpenVINS | GPL-3.0 (API) | C++ | 3.2k / 2025-11-30 | VIO used by 3d-recon on Android (patched) | REFERENCE |
| Depth Anything V2 | code Apache-2.0; only Small model Apache-2.0, Base/Large/Giant CC-BY-NC-4.0 (README) | Python | 9.3k / 2026-03-24 | relative depth; mono depth is not metric by itself | REUSE Small only |
| Metric3D | BSD-2-Clause (API) | Python | 2.4k / 2025-03-13 | metric depth needs intrinsics; semi-dormant | REFERENCE |

OpenMVG not checked (not reached). Others (WS for CV/SLAM) own performance, mobile builds and accuracy.

## 4. AI scan-to-CAD / CAD generation code

| Project | Licence | Input to output | Hardware | Verdict |
|---|---|---|---|---|
| CAD-Recode (filaPro/cad-recode) [33] | CC BY-NC 4.0 (LICENSE.md VERIFIED; GitHub reports NOASSERTION); model v1.5 on Hugging Face; base Qwen2-1.5B (paper) | point cloud to CadQuery Python (sketch-extrude) | GPU, Python/Docker | AVOID bundling; licence incompatible. Idea: emit CadQuery program (also what Métrologie would export). Trained on synthetic 1M sequences; limited to sketch-extrude primitives. |
| Point2CAD (prs-eth) [34] | LICENSE file = Apache-2.0, README = CC-BY-NC 4.0 (contradiction VERIFIED) | segmented point cloud to surfaces/edges/corners | GPU or CPU, PyMesh, Docker | Treat as non-commercial; AVOID; last push 2024-09-24, 2 contributors, requires pre-segmentation (ParseNet/HPNet). |
| Text2CAD (SadilKhan) | CC BY-NC-SA 4.0 (LICENSE fetched) | text to DeepCAD-style sequences | GPU | AVOID code; reference paper. |
| DeepCAD (ChrisWu1997) | MIT (LICENSE fetched) | dataset/representation | - | REFERENCE (sketch-extrude sequence format; not constraints). |
| cadrille, CADmium, Text-to-CadQuery, CAD-GPT etc. | not verified | image/point cloud/text to CadQuery | GPU | Not licence-checked; research-grade. |
| MiCADangelo (NeurIPS 2025) [37] | code/licence not checked | scan to constrained sketches + extrusions | GPU | Closest in spirit (sketch constraints), but input is dense scans, not instrument readings. |
| Zoo modeling-app (KittyCAD) [32] | MIT (LICENSE fetched) | text to CAD (KCL), cloud geometry engine | cloud | Open front end but geometry engine is hosted; conflicts with local-first. Reference only. |

## 5. Photo/sketch utilities

- imagetosketch (open-madscience) [50]: FreeCAD addon tracing a top-down photo to a scaled sketch using a four-marker sheet or known scale; v0.2.0-wip, "not yet run inside real FreeCAD", no repo URL or licence stated on the page. Useful prior art for fiducial-based scale; recommend REFERENCE only; do not rely on it. Related manual workflow: Adafruit FreeCAD photo tutorial [51].
- F-Droid [52]: searches for "caliper", "measure", "bluetooth measurement" return no AR or caliper measurement apps (only a photo-reference "Tape Measure (Privacy Friendly)" and a level). F-Droid gap is real for this domain.

## 6. Abandoned projects with useful ideas
- cesine/SylvacCalipers (2016): first public Android GATT client for Sylvac; idea of manual "request data" vs notify mode.
- SpeakingCaliperApp (2020): the HID-keyboard text-field path, with accessibility TTS; relevant to a "speak the next measurement" accessibility feature.
- Google Measure (closed, discontinued 2021 [23]) and ReMeasure's attempt to recreate it: shows the AR ruler is a commodity. Google said it could no longer support maintenance; reviewers had complained of instability and inaccuracy [23] (the cause of the shutdown is not stated by Google).
- ORB-SLAM3 (dormant since mid-2024): good algorithm, desktop-class.
- Point2CAD (dormant since 2024): primitive-intersection topology idea (surfaces, clipping, edges, corners).

## Recommendations
1. Do not fork any project as the app base. Write a Kotlin/Compose app; reuse libraries (SceneView/Filament, OpenCV/AprilTag) and treat everything else as reference.
2. Implement caliper drivers in Kotlin: (a) HID-keyboard capture (key-event/text-field path, works on any cheap BT caliper), (b) native GATT for Sylvac SDS using the vendor spec and `sylvac-measure` as the decoding reference, (c) optional ESP32 SPC/Digimatic adapter documentation. Do not vendor Sylvac Free-licensed libraries or PDFs.
3. Hide ARCore behind an interface; keep a no-ARCore capture path (photo + fiducial sheet via OpenCV ArUco/AprilTag) so MVP does not depend on Google Play Services for AR on GrapheneOS.
4. Keep AI scan-to-CAD (CAD-Recode etc.) out of the MVP and out of the app binary; if explored later run only on the optional Linux service and re-check licences, which are non-commercial for the strongest models.
5. Contact/monitor Blind-Calipers and InstrumentInput authors; their MCP/active-field patterns are good API shapes. Consider an MCP/companion bridge in the Linux service.

## Open questions / unverified
- ARCore on GrapheneOS (sandboxed Play Services for AR): unresolved; needs a device test.
- Whether ARCore depth/tracking on Pixel 10 Pro Fold reaches usable accuracy at <0.5 m (no study found).
- Licences of cadrille, MiCADangelo, CADmium, Text-to-CadQuery code, OpenMVG, and the Qwen2 base weights not verified.
- Contributor counts for several repos came from API calls that cannot distinguish "1" from "unknown"; ScanDot star count unexplained.
- Blind-Calipers source (beyond README) and 3d-recon's actual runtime performance were not audited; nothing was built or run.
- Source of the "Android Jetpack XR" maturity (alpha/beta/stable) not verified.
