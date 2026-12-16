# Licensing, dependency compatibility and privacy (WS-G)

Status: Phase 0 research, 2026-12-06. This is engineering analysis, not legal advice. Evidence labels follow `docs/workstreams/_RULES.md` (VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE). Source tags `[S#]` refer to `docs/sources/WS-G.md`.

Method: licence texts and SPDX headers were read at the source (GitHub contents API / raw files, Hugging Face model metadata, vendor pages) on 2026-12-06. GitHub's own "licence detector" returned `NOASSERTION` for several repos with custom or multi-part licence files; those were opened and read by hand. No upstream code was cloned or built (the research disk filled up part-way; see Open questions).

---

## 1. Headline conclusions

1. **AGPL-3.0-or-later is workable as the project licence for the application and the Linux companion.** Every *software* candidate with a permissive licence (MIT, BSD, Apache-2.0), MPL-2.0, LGPL-2.1+ or GPL-3 is combinable with it; GPL-3 and AGPL-3 modules may be linked together (GNU FAQ) [S45]. Apache-2.0 is one-way compatible with GPLv3 [S44].
2. **The one real blocker is the ARCore client AAR (`com.google.ar:core`).** Its licence is the proprietary "ARCore Additional Terms of Service" [S24][S25]. The sample *source* is Apache-2.0 (fine), the binary AAR is not. It cannot be in an F-Droid build and its status inside an AGPL-licensed APK needs an explicit additional permission from the copyright holders (AGPL section 7; only copyright holders can grant it [S45]). **That permission must be written into the licence notice before the first external contribution is merged.**
3. **Split-flavour distribution is the only coherent plan**: a `foss` flavour (no ARCore, no Google Play Services; F-Droid-eligible) and an `arcore` flavour (GitHub Releases, Obtainium, optionally Play). F-Droid's inclusion policy explicitly demands "a FLOSS alternative or a build flavour that avoids these dependencies" [S40].
4. **Several attractive AI model weights are non-commercial or research-only and must not be bundled**: Depth Anything V2 Base/Large/Giant (CC-BY-NC-4.0), Depth Anything 3 Large/Giant (CC-BY-NC-4.0), Apple Depth Pro weights (Apple ML Research licence, "sole purpose of scientific research"), and the original Inria 3D Gaussian Splatting code (research licence). Model-by-model table in section 4.
5. **Do not copy code from `Bluetooth-Calipers` (no licence = all rights reserved)**; `SylvacCalipers` is Apache-2.0 and safe to reference/adapt.
6. **Privacy posture is achievable and checkable**: core flavour with no `INTERNET` permission in the manifest is possible until the companion client is added; BLE can be done without location permission; EXIF stripping on export; no analytics or crash-reporting SDKs (forbidden by F-Droid policy anyway [S40]).
7. **GrapheneOS-specific gotcha**: its per-app *Sensors* toggle returns zeroed accelerometer/gyro data (not an error) [S50]; ARCore and any IMU-based feature would silently misbehave unless the app detects an all-zero IMU stream and tells the user.

---

## 2. Licence compatibility matrix

Legend for the "vs AGPL-3.0-or-later" column: **OK** = may be linked/bundled into an AGPL work; **OK (process)** = fine as a separate executable invoked over pipes/CLI/sockets ("arms length" [S45]) but problematic or unnecessary to link; **NO** = incompatible; **CAUTION** = depends on exact terms.

"Version / date" is the latest GitHub release tag and the last push date returned by the API on 2026-12-06 (access via `gh api`; commit hashes were not recorded because nothing was cloned).

### 2.1 Android / spatial computing

| Component | Licence (verified at) | Version / last push | vs AGPL-3.0+ | Android / F-Droid implications | Verdict |
|---|---|---|---|---|---|
| ARCore SDK **binary** (`com.google.ar:core` AAR, `arcore_c_api.h`, APK) | "Governed by the ARCore Additional Terms of Service" (LICENSE section 1 [S24]; POM `<licenses>` [S25]). Proprietary. VERIFIED | 1.57.0 (2026-10-16) | CAUTION. Proprietary binary shipped inside APK. AGPL "System Libraries" exception covers components included in normal packaging of a Major Component (e.g. the OS) [S46]; an app-bundled AAR is not obviously within it. HYPOTHESIS: needs section-7 additional permission | F-Droid: not buildable (non-free binary); app that requires Play Services for AR would carry **NonFreeDep** ("require things that are not Free Software in order to run") [S39]. Precedent: StreetComplete had ARCore removed from F-Droid builds [S41] (secondary, search-result level) | Use only in `arcore` flavour; grant AGPL additional permission; keep behind `SpatialPerception` interface |
| ARCore SDK samples / source (`google-ar/arcore-android-sdk`) | Apache-2.0 for source files, Section 2 [S24]. VERIFIED | | OK (Apache-2.0 to GPLv3 one-way, [S44]) | Fine to adapt sample code with notices | Reuse/adapt |
| ARCore terms obligations | Must disclose use of Google Play Services for AR and link to Google privacy policy; extra notice for Cloud Anchors/Geospatial [S26][S27]; no Cloud Anchors/Geospatial in child-directed apps [S26] | | n/a (contractual, not a copyright licence) | Applies to `arcore` flavour only. Sample manifest demands only `CAMERA` (+ `POST_NOTIFICATIONS`) and `<meta-data com.google.ar.core=required>` [S28]; no `INTERNET` | Avoid Cloud Anchors/Geospatial entirely |
| ARCore for Jetpack XR / AndroidX XR | AndroidX is Apache-2.0 by convention; **not individually verified this pass** | | PLAUSIBLY OK | Requires XR runtime; WS-C owns | Defer to WS-C |
| SceneView | Apache-2.0 [S20] | v4.79.0 (2026-12-02), pushed 2026-12-05 | OK | Pure Kotlin/Compose lib on Filament | Reuse |
| Filament | Apache-2.0 [S21] | v1.81.1 (2026-12-04) | OK | Native `.so`, ships in APK | Reuse |
| Nordic Android-BLE-Library | BSD-3-Clause [S22] | 2.11.0 (2025-09-11); active | OK | none | Reuse |
| Kable (JuulLabs) | Apache-2.0 [S23] | 0.46.0 (2026-11-17) | OK | Kotlin Multiplatform; Android BLE underneath | Reuse candidate |
| LiteRT (TFLite successor) / MediaPipe | Apache-2.0 [S66] | LiteRT v2.4.1; MediaPipe v1.3.0 | OK | Use the open artefacts, **not** ML Kit / Play Services ML (GMS, non-free) | Reuse |
| ncnn | BSD-3-Clause with listed third-party components [S66] | 20261020 | OK (audit third-party list when adopted) | | Reuse candidate |
| ONNX Runtime | MIT per upstream; **GitHub licence endpoint returned 404, not verified** | | PLAUSIBLY OK | | Verify before adopting |

### 2.2 Computer vision / reconstruction (mostly companion-side; some may be native on Android)

| Component | Licence | Version / last push | vs AGPL-3.0+ | Notes | Verdict |
|---|---|---|---|---|---|
| OpenCV | Apache-2.0 (LICENSE `d6456956`) [S1]. VERIFIED. (Apache since 4.5 per brief; 5.x branch also Apache) | 5.1.0 (2026-11-06); pushed 2026-12-06 | OK | ArUco is inside OpenCV; Android SDK builds exist (WS-D to verify) | Reuse |
| Open3D | MIT [S2]. VERIFIED (file text) | v0.20.0 (2026-09-16) | OK | Python wheels bundle third-party libs with own licences (not audited) | Reuse (companion) |
| COLMAP | New BSD; file notes that "building COLMAP with these dependencies may affect the resulting COLMAP license" [S3]. VERIFIED | 4.2.1 (2026-09-29) | OK; **CAUTION** on optional GPL dependencies at build time (e.g. CGAL is GPL; not checked which are enabled by default) | CUDA recommended, CPU build possible [S59] | Reuse (companion, process or pycolmap) |
| OpenMVS | **AGPL-3.0** [S4]. VERIFIED | v2.4.0 (2026-01-20) | OK; **same licence family**, so copyleft cascades *into* anything linked with it | If an Apache/MPL component linked it, that component would become AGPL. Use as separate process; AGPL section 13 only bites if we *modify* it and let users interact remotely | Reuse via process |
| AliceVision | MPL-2.0 (kvld file BSD-2, libmv-derived code MIT) [S5]. VERIFIED | v3.3.0 (2025-08-19) | OK (MPL-2.0 section 3.3 secondary-licence route to AGPL [S44]) | CUDA for features and depth maps [S60] | Reuse via process |
| Meshroom | MPL-2.0 [S6]. VERIFIED | v2025.1.0 (2025-08-19) | OK | GUI app; headless CLI not verified | Reuse via process |
| OpenMVG | **MPL-2.0** [S7]. VERIFIED (brief asked "MPL2 now?": yes) | v2.1 (2023-12-28); pushed 2026-11-07 | OK | `third_party/` not audited | Reference/reuse |
| RTAB-Map | BSD-style (full text in LICENSE; GitHub `NOASSERTION`) [S8]. VERIFIED header | 0.24.2 (2026-10-25) | OK; CAUTION: optional dependencies can change the effective licence of a binary | | Reuse/reference |
| ORB-SLAM3 | GPL-3.0 [S9]. VERIFIED | v1.0 (2021-12-22), pushed 2024-07-24 | OK in an AGPL work (GPLv3 and AGPLv3 can be combined [S45]) but **drags any planned permissive/MPL library to GPL if linked**; also near-dormant | | Reference only |
| OpenVINS | GPL-3.0 [S10]. VERIFIED | v2.7 (2023-06-20), pushed 2025-11-30 | as above | | Reference only |
| Basalt | BSD-3-Clause [S11]. VERIFIED | pushed 2026-03-22, no release | OK | Candidate for permissively licensed VIO research (WS-D/E) | Reuse/adapt candidate |
| AprilTag (AprilRobotics) | BSD-2-Clause [S12]. VERIFIED | v3.4.5 (2025-08-29) | OK | Small C library, NDK-friendly | Reuse |
| Depth Anything / Metric3D / SAM / MobileSAM / Depth Pro | see section 4 (code and weights differ) | | | | |

### 2.3 CAD / constraint solving

| Component | Licence | vs AGPL-3.0+ | Pitfalls | Verdict |
|---|---|---|---|---|
| SolveSpace + `libslvs` (`include/slvs.h`) | GPL-3.0; README: "GPL v3 **or later**" [S13]. VERIFIED. v3.3 (2026-10-21) | OK to link into AGPL-3.0-or-later app | Linking `libslvs` forces *whatever links it* to be (A)GPL-compatible, i.e. it **forbids an MPL/Apache planner library that links libslvs**. Licence choice for the planner library is therefore coupled to the solver decision (WS-F) | Reuse if planner library is AGPL; else run out-of-process |
| planegcs (FreeCAD Sketcher) | `SPDX: LGPL-2.1-or-later` in `GCS.h/.cpp` [S14]. VERIFIED. FreeCAD repo as a whole LGPL-2.1 | OK (LGPL-2.1+ is compatible with GPLv3 [S44]) | LGPL: dynamic linking / relinkability on Android means shipping as a separate `.so`; static link into APK would require offering object files. Extraction from the FreeCAD tree is a build task, not a licence problem | Preferred solver licence-wise if the planner library should be MPL/Apache |
| Open CASCADE (OCCT) | LGPL-2.1 **with the "Open CASCADE exception 1.0"** (object code using headers may be distributed under terms of choice with prominent notice) [S15]. VERIFIED. V8_0_2 (2026-11-22) | OK | LGPL-2.1 *only* is fine here: FSF lists LGPL-2.1 as compatible with GPLv2 and v3 [S44]. Obligations: notice, relink/replace capability, ship the exception text | Reuse (companion via CadQuery/build123d wheels; Android native is WS-E's call) |
| CadQuery | Apache-2.0 (LICENSE text says "Apache Public License, v 2.0"; GitHub `NOASSERTION`) [S16]. VERIFIED. v2.8.0 | OK | Depends on OCCT bindings (OCP) whose own licence was **not verified** | Reuse (companion) |
| build123d | Apache-2.0 [S17]. VERIFIED. v0.14.0 (2026-12-04) | OK | same OCP caveat | Reuse (companion) |
| FreeCAD | LGPL-2.1 [S14]. VERIFIED. tag 26.3 (2026-12-03) | OK (process / `FreeCADCmd`) | FreeCAD documents and macros can carry Python, see companion sandboxing | Reuse via process |
| OpenSCAD | GPL **version 2** text + CGAL linking exception in `COPYING` [S18]; GitHub `NOASSERTION`. Per-file "or later" grants **not verified** | **CAUTION: possibly GPL-2.0-only.** GPLv2-only is incompatible with GPLv3/AGPLv3 in one combined work [S44][S45] | Never link, never copy code. Invoke `openscad` CLI only; *generated `.scad` output files are our data, not derivatives of OpenSCAD* (PLAUSIBLE; standard position for GPL tool output, not tested in court) | Reference / process only |
| Blender | GPL-3 for the whole ("Blender as a whole is licensed under GPL version 3; individual files may have a different but compatible license") [S19]. VERIFIED | OK in principle; but `bpy` embedding is a derivative-work question | Not needed for MVP; process only | Avoid in core |

### 2.4 Other candidates relevant to the companion

| Component | Licence | Notes |
|---|---|---|
| WebODM v4.1.1 / NodeODM v3.6.2 / ODM v3.6.2 | AGPL-3.0 [S57] | Same licence family as the project. API shape is reusable as inspiration; aerial-photogrammetry focus (see LINUX_COMPANION.md) |
| nerfstudio v1.1.5, gsplat v1.5.3 | Apache-2.0 [S63] | gsplat active (pushed 2026-12-03); nerfstudio quiet since 2025-07 |
| graphdeco-inria/gaussian-splatting (original 3DGS) | Custom Inria/MPII licence: "Licensor's goal is to allow the research community to use, test and evaluate the Software" [S67]. Non-commercial research | **Do not use**; use gsplat |
| OpenSplat | AGPL-3.0 [S63] | OK but visual, not metric |
| tusd v2.10.4 | MIT [S62] | Optional upload sidecar |
| tus-android-client 0.1.12 | **No top-level LICENSE file found (API 404); not verified** | Do not adopt until licence confirmed |
| Tailscale client, Headscale v0.29.8 | BSD-3-Clause [S64] | Transport only; no linking |
| KDE Connect Android | GPL-2.0 per GitHub [S65] | Read for pairing design; do not copy (GPL-2.0 vs AGPL-3.0: treat as incompatible until per-file "or later" is verified) |

### 2.5 Instrument-protocol repos (reference value)

| Repo | Licence | Last push | Verdict |
|---|---|---|---|
| `cesine/SylvacCalipers` | Apache-2.0 [S37]. "Reverse engineering of sylvac calipers Bluetooth Low Energy services and characteristics" | 2016-02-23 | Safe to read/adapt with notice; stale, verify against hardware |
| `Benjaminbburn/Bluetooth-Calipers` | **None** (GitHub licence = null; contents: Arduino IDE, Design Files, Images, README.md, platformio.ini, src) [S38] | 2022-05-31 | Default copyright = all rights reserved. Read for *facts* about protocol only; reimplement independently; ask author for a licence if code is wanted |

---

## 3. Specific pitfalls and how to handle them

### 3.1 GPL-3 and Apache-2.0
Apache-2.0 code may flow into a GPLv3/AGPLv3 work (one-way); the reverse is not true [S44]. Consequence: if we want a permissively usable planner library, it must not link GPL/AGPL code (OpenMVS, ORB-SLAM3, OpenVINS, libslvs, GPL-licensed Blender internals).

### 3.2 "GPLv2-only"
GPLv2-only code cannot be combined with GPLv3/AGPLv3 code in one program [S44][S45]. Of the candidates, OpenSCAD is the main risk (GPLv2 text, no verified "or later" grant) [S18]; KDE Connect Android is listed GPL-2.0 [S65]. Rule: GPLv2-only tools are used **only as separate executables**.

### 3.3 AGPL section 13
Section 13 requires a modified version offered to remote users to prominently offer its Corresponding Source [S46]. Relevant to the companion: ship an `/about` endpoint that reports source URL, version and commit. Not triggered by calling an unmodified AGPL tool (OpenMVS) as a subprocess.

### 3.4 Adding an exception
"Only the copyright holders of that code can add the exception" [S45]; AGPL section 7 lets the copyright holder add permissions to material they own [S46]. Therefore:
- Adopt **DCO sign-off with inbound=outbound AGPL-3.0-or-later** from commit one, or a lightweight CLA that lets the maintainer grant exceptions; whichever is chosen must be decided before accepting outside patches (otherwise the ARCore exception later requires every contributor's consent).
- Draft permission text (for the maintainer/lawyer, not final): "As an additional permission under section 7, you may link this program with the proprietary ARCore client library (`com.google.ar:core`) and convey the resulting combined work, provided that you also convey the Corresponding Source of the parts covered by this licence. Recipients of the ARCore library are bound by its own terms." (HYPOTHESIS: would satisfy the FAQ's "explicit notice giving permission to link" practice [S45]; needs legal review.)
- Mitigation that needs no exception: keep ARCore in a clearly separate Gradle module/APK feature that is never built into the `foss` flavour.

### 3.5 Model weights and datasets are licensed separately from code
A repo licence (e.g. Apache-2.0 code) says nothing about the weights file; Hugging Face "license" tags are uploader-asserted. Always open the LICENSE inside each model repo and pin a SHA-256 of the exact weight file.

### 3.6 F-Droid mechanics
- Inclusion policy: all apps must be FLOSS; Google Play Services, Firebase, Crashlytics "strictly forbidden"; non-free dependencies need a FLOSS alternative or a flavour; proprietary build tools forbidden; downloads of executable add-ons only with explicit opt-in [S40].
- Anti-features: **NonFreeDep** (needs non-free things to run), **NonFreeNet** ("promote or depend entirely on a proprietary network service"), **NonFreeAssets** (non-free media, e.g. CC-BY-NC training images or sample models shipped in the APK), **Tracking** [S39]. Our companion is self-hosted FOSS, so it should not trigger NonFreeNet or Tethered Network Services (PLAUSIBLE; reviewers decide).
- Google Maven is not guaranteed FOSS; F-Droid has historically found proprietary libs sneaking in through Maven dependencies [S42]. Audit the Gradle dependency tree for `com.google.android.gms`, `com.google.mlkit`, `com.google.android.play`, `com.google.ar` and `firebase` on every release (add as CI check).
- Policy risk (FUTURE): Google's Android developer verification (announced to start September 2026 for certified devices; F-Droid is a signatory of an open letter opposing it [S43]). Current enforcement status was **not verified**. GrapheneOS is not Play-certified (PLAUSIBLE), so its effect on the primary target is unclear. Track.

---

## 4. Model weights and datasets (verified model by model)

Hugging Face tags were read from `huggingface.co/api/models/...` on 2026-12-06 [S30][S31][S34][S35][S36]; GitHub READMEs were read for upstream statements.

### 4.1 Depth estimation

| Model / weights | Licence | Status for us |
|---|---|---|
| Depth-Anything-V2 **Small** (`-Small`, `-Small-hf`) | Apache-2.0 (HF tag; upstream README: "Depth-Anything-V2-Small model is under the Apache-2.0 license") [S29][S30] | OK to bundle with attribution |
| DA-V2 **Base, Large, Giant** | CC-BY-NC-4.0 (README and HF tags) [S29][S30]; Giant not publicly listed with a tag in the API call | **Do not bundle or ship; NC is not FLOSS and triggers F-Droid NonFreeAssets-type problems** |
| DA-V2 **Metric** (Hypersim / VKITTI, Small/Base/Large; `-hf` variants) | HF tags say Apache-2.0 for the non-`-hf` Metric-* repos and for `Metric-Outdoor-Large-hf`; **no licence tag at all** on `Metric-Indoor-{Small,Base,Large}-hf` and `Metric-Outdoor-{Small,Base}-hf` [S30] | **CONTRADICTION**: upstream README says only Small is Apache and Base/Large/Giant are NC [S29], yet Large/Base metric fine-tunes carry Apache tags. Metric checkpoints are fine-tunes of those encoders and were trained on Hypersim (CC BY-SA 3.0 [S54]) and Virtual KITTI 2 (CC BY-NC-SA 3.0, verified on NAVER LABS page [S55]). Treat Base/Large metric weights as unsafe until upstream clarifies; Small metric is the least risky but the NC-SA training-data question is unresolved (legal effect of dataset licence on weights is HYPOTHESIS-level uncertain) |
| **Depth Anything 3** (code `ByteDance-Seed/Depth-Anything-3`: Apache-2.0 [S31]) | Weights per HF tags: `DA3-SMALL`, `DA3-BASE`, `DA3MONO-LARGE`, `DA3METRIC-LARGE`, `DA3-LARGE-1.1`: Apache-2.0; `DA3-LARGE`, `DA3-GIANT`, `DA3-GIANT-1.1`, `DA3NESTED-GIANT-LARGE` (+1.1): CC-BY-NC-4.0 [S31] | Per-variant. `DA3METRIC-LARGE` (Apache) is notable: metric-scale monocular depth under a permissive tag. Accuracy is a WS-D/E question, not licensing |
| Depth Anything "prompt-depth-anything-*" | Apache-2.0 tags [S31] | Note ARCore/LiDAR-prompted depth could suit our "sparse depth prompt" idea (WS-E) |
| **Metric3D** (`YvanYin/Metric3D`) | Code: "2-clause BSD License" per README [S32]. Weights: the HF repo `JUGGHM/Metric3D` has no model card/licence tag (README "Entry not found") [S33] | Weights licence **undefined**: treat as not redistributable. Also commercial enquiries are directed to the authors [S32] |
| **Apple Depth Pro** | GitHub `LICENSE` is an Apple software-licence permitting use, modification and redistribution (and states weights are under the same LICENSE) [S36]; but the HF model repo carries `apple-amlr` and its LICENSE opens "specifically developed and released by Apple Inc. for the sole purpose of scientific research" [S36] | **CONTRADICTION between GitHub and HF**; the stricter research-only text governs for weights. Avoid. Not FLOSS-redistributable either way (named-licence not OSI) |
| ARCore Depth API | Not a model licence; part of ARCore ToS [S26] | `arcore` flavour only |

### 4.2 Segmentation

| Model | Licence | Status |
|---|---|---|
| Segment Anything (SAM) | Code Apache-2.0 (repo licence endpoint); HF `facebook/sam-vit-base`, `sam-vit-huge`: Apache-2.0 [S34] | OK |
| SAM 2 / 2.1 (`facebook/sam2-hiera-small`, `sam2.1-hiera-small`) | Apache-2.0 tags [S34] | OK |
| MobileSAM | Code Apache-2.0 (repo licence endpoint); HF `dhkim2810/MobileSAM` tagged **MIT** [S35] | Both permissive; note the mismatch in attribution file |

### 4.3 Datasets (for validation/benchmarking, never shipped in the app)

| Dataset | Licence | Note |
|---|---|---|
| Hypersim | CC BY-SA 3.0 (confirmed on a mirror of the Apple repo, not on the official one) [S54] | ShareAlike; keep out of repo |
| Virtual KITTI 2 | CC BY-NC-SA 3.0, verified [S55] | Non-commercial; keep out |
| ARKitScenes | README defers to repo LICENSE, which was **not read**; I believe it is non-commercial (UNVERIFIED) [S56] | Check before any use |
| Our own validation captures (WS-H/VALIDATION.md) | Recommend **CC-BY-4.0** for data, **CC0** for calibration tables | Strip EXIF, no faces/addresses in backgrounds |

---

## 5. Recommended licensing

### 5.1 Application and companion service: **AGPL-3.0-or-later**
Reasons:
- Brief section 3 prefers AGPL-3.0; nothing in the *software* dependency set prevents it (section 2).
- The **companion** is a network service. AGPL section 13 is the only widely used licence that stops someone offering a modified companion as a closed hosted service, which is exactly the "proprietary backend" outcome the project principles exclude.
- For a purely local Android app, AGPL vs GPL-3.0 is functionally identical; choosing one licence for both avoids a second licence file. GPL-3.0-or-later would be the fallback if a corporate contributor objects.
- Apache-2.0 for the app would permit closed forks and hosted services and undermines "avoid vendor lock-in"; rejected. MPL-2.0 for the whole app would be weaker than needed.
- Use `-or-later` so future FSF versions can be adopted and to keep GPLv3 combinability.
- Add **section 7 additional permission for the ARCore client library** (3.4), and a `NOTICE`/`THIRD_PARTY_LICENSES` file generated in CI (e.g. via a Gradle licence-report plugin; not yet evaluated).
- Contribution mechanism: **DCO**, decided now.

Practical consequences: GitHub, Obtainium, F-Droid and (by the copyright holder) Google Play can all distribute an AGPL app (PLAUSIBLE; Play policy text not re-read). Third-party redistributors on Play should check Play's terms against AGPL section 10 (no additional restrictions); that is their burden.

### 5.2 Reusable planner / constraint library: **MPL-2.0 if solver permits, otherwise AGPL-3.0-or-later**
- MPL-2.0 gives file-level copyleft (improvements to the library files stay open), allows use inside proprietary and GPL programs, and is explicitly combinable with GPL/LGPL/AGPL via section 3.3 [S44]. This maximises reuse by other projects (e.g. a FreeCAD workbench) without the all-or-nothing stance of AGPL.
- **Constraint**: it may not link libslvs (GPL-3+), OpenMVS, ORB-SLAM3 or OpenVINS. With **planegcs (LGPL-2.1+)** as a dynamically linked component, or a custom solver, MPL-2.0 is fine. Decision depends on WS-F's solver choice; record as an ADR.
- Pure data-model/format specifications (project-format JSON Schema, driver interface definitions): **Apache-2.0** (patent grant, maximum adoption by third-party instrument vendors writing drivers). HYPOTHESIS that a split this fine is worth the cognitive cost; the simplest alternative is MPL-2.0 for both.
- Instrument drivers that embed reverse-engineered protocol knowledge: same licence as the driver SPI, but keep a clean-room provenance note per driver (see `Bluetooth-Calipers`).

### 5.3 Hardware fixtures (printable markers, caliper adapters, calibration boards, phone stands, turntables)
- **CERN-OHL-S-2.0** (strongly reciprocal; OSI-approved; the family is described by its authors as comparable to GPLv3 / MPL-2.0 / Apache-2.0 for -S / -W / -P) [S53] for the CAD sources (CadQuery/build123d scripts and STEP). Choose -W-2.0 if you want makers to combine fixtures into proprietary assemblies without opening the assembly.
- If distributing meshes on maker sites that expect Creative Commons, **dual-license the same files CC-BY-SA-4.0** (one-way compatible with GPLv3 [S44]; the FSF says CC licences "should not be used on software", so keep scripts under CERN-OHL/AGPL and only the exported STL/3MF under CC). We hold the copyright so dual licensing is possible if contributions are DCO-covered.
- Do not use NC variants (they are not free [S44]).
- Fiducial patterns (AprilTag family images) are generated under BSD-2 upstream [S12]; keep upstream notice.
- Caveat: the detailed obligations of each CERN-OHL variant were taken from OSI/CERN summaries, not re-read clause by clause [S53].

### 5.4 Docs and data
Docs: CC-BY-SA-4.0 (or same AGPL; either is fine); sample/validation data: CC-BY-4.0.

---

## 6. Distribution plan

| Channel | Flavour | What ships | Why / constraints |
|---|---|---|---|
| **F-Droid (main repo)** | `foss` | No ARCore, no GMS, no ML Kit, no analytics. Camera2/CameraX, BLE, IMU-based photo/annotation workflow (this is the MVP per brief section 22). Built from source by F-Droid; reproducible-build option to be evaluated | Policy requires flavour/FLOSS alternative [S40]; expected anti-features: none. If an optional `ARCore` code path were present at runtime via reflection it would still need disclosure; recommend absent |
| **GitHub Releases** (signed APKs, SHA-256, build provenance) | `foss` and `arcore` | Both APKs, different file names/ABIs; ARCore release carries required privacy disclosure [S27] | Primary channel for Pixel 10 Pro Fold / GrapheneOS users who install ARCore via Sandboxed Play |
| **Obtainium** | either (user picks) | Points at GitHub Releases; needs a stable asset naming scheme so a filter can select the flavour (Obtainium filter features not verified this pass) | Zero extra infra |
| **Google Play** | `arcore` | Optional; AGPL permits the copyright holder to publish | Needs ARCore disclosure on a main menu/notice screen with link to Google privacy policy [S27]; Play account is the maintainer's, not the user's. Not required for GrapheneOS users |
| **IzzyOnDroid** | `foss` (maybe `arcore`) | UNVERIFIED how it treats ARCore | Open question |

Rules for the flavour split:
1. Gradle product flavours `foss` / `arcore` with a **single** interface module `spatial-perception-api`; ARCore implementation in `spatial-arcore`, only a dependency of the `arcore` flavour.
2. CI job fails the `foss` build if the resolved dependency graph contains `com.google.ar`, `com.google.android.gms`, `com.google.firebase`, `com.google.mlkit`, `com.google.android.play`.
3. Same `applicationId` base with `applicationIdSuffix` for the second flavour so both can coexist on a test device; same signing key.
4. Documentation tells GrapheneOS users: `foss` works without any Google component; `arcore` needs Sandboxed Google Play plus "Google Play Services for AR" (details: WS-C; forum evidence only so far [S51]).

---

## 7. Privacy design

### 7.1 Principles
No accounts, no analytics, no crash-reporting SDK, no advertising ID, no network by default, no background capture, minimal permissions, data stays in app-private storage until the user exports. F-Droid policy independently forbids Firebase/Crashlytics-style libraries [S40].

### 7.2 Permission inventory

| Capability | Android permission(s) | Minimisation |
|---|---|---|
| Camera viewfinder | `CAMERA` (runtime) | Request only when entering a camera screen; release camera in `onPause`; no background use; no `RECORD_AUDIO` unless voice control (opt-in feature, FUTURE) |
| BLE caliper | Android 12+: `BLUETOOTH_SCAN` with `android:usesPermissionFlags="neverForLocation"`, `BLUETOOTH_CONNECT`; legacy `BLUETOOTH*` and `ACCESS_FINE_LOCATION` only with `maxSdkVersion=30` [S48]. VERIFIED | No location permission at all. Caveat from docs: `neverForLocation` filters some BLE beacons from scan results [S48]; calipers are ordinary GATT peripherals but this must be tested per device |
| BLE via system picker | `CompanionDeviceManager` association: system performs the scan on the app's behalf **without** `ACCESS_FINE_LOCATION`; it creates no connection itself; requires Location *Services* switched on [S49] | Good option for first pairing; ask WS-B whether it works with the target calipers' advertising |
| Photos/scans | None (app-private storage); export via SAF `ACTION_CREATE_DOCUMENT` / share sheet | No `READ_MEDIA_*`/storage permission |
| Companion link | `INTERNET` (only in the build that contains the client). Android 16: LAN access implied by `INTERNET`; **Android 17 / targetSdk 37+: local network is blocked by default and requires `ACCESS_LOCAL_NETWORK` (in the NEARBY_DEVICES group) or use of `NsdManager` picker `FLAG_SHOW_PICKER`, which yields an IP without the permission** [S47]. VERIFIED | Plan for targetSdk 37: use the system picker for discovery and QR-pairing for the address; fall back to the runtime permission |
| ARCore | `CAMERA`, manifest `<meta-data com.google.ar.core>`; no `INTERNET` in the official sample [S28] | Never enable Cloud Anchors or Geospatial |
| Notifications | `POST_NOTIFICATIONS` only if long-running job progress needs it | Optional |

Build-time guarantee for the offline build: **the `foss` flavour declares no `INTERNET` permission** (there is no separate `airgap` build; only the `arcore` flavour adds `INTERNET`, for the opt-in lookup of ADR-0014). Anyone can check with `aapt dump permissions`. A single-APK alternative (INTERNET declared, networking disabled in code) is weaker because it relies on trust; decide when the companion client is added (open question).

### 7.3 ARCore-specific privacy
ARCore requires a prominent disclosure that the app "runs on Google Play Services for AR ... governed by the Google Privacy Policy" and, for Cloud Anchors/Geospatial, that "Google will process sensor data (e.g., camera and location)" [S27]. The fetched pages do **not** say whether ordinary tracking/depth frames are processed purely on-device (UNVERIFIED). Experiment (HYPOTHESIS test, cheap): on the GrapheneOS Pixel, install Sandboxed Google Play + Google Play Services for AR, **revoke the Network toggle for Play Services for AR**, run a hello-AR session, and check that tracking and depth still work; additionally observe outbound traffic from the device on the router. If it works offline, "ARCore flavour sends nothing to Google at runtime" becomes a verified claim.

### 7.4 GrapheneOS-friendly practices
- **Core flavour has no GMS hard dependency**: no Play Integrity, no FCM push, no Play Core, no ML Kit, no Google Maps.
- **Network permission toggle** (GrapheneOS): when off, the OS makes networks "appear down" including localhost; apps should show an actionable offline state, not crash [S50]. The `foss` flavour is unaffected.
- **Sensors permission toggle**: blocked sensors "return zeroed data"; detect zero/constant IMU (and ARCore tracking failure) and show "Sensors permission is off for this app; enable it in App info" [S50]. Any IMU-based feature (ARCore, VIO, tilt gauge) needs this check.
- Storage Scopes / Contact Scopes: irrelevant if we only use SAF and app-private storage.
- Hardware-backed keys: use Android Keystore (and StrongBox where present) for any key material (companion client key, optional project key).
- Verify installs via published SHA-256/signing certificate fingerprint (GrapheneOS users commonly verify APK signatures; fingerprint goes in README).

### 7.5 Local project storage and encryption
- Baseline: app-private directory (`filesDir`), `android:allowBackup="false"` plus `dataExtractionRules` excluding projects so photos/measurements do not land in cloud backups (standard Android behaviour; not re-verified in this pass). Android's platform file-based encryption already protects at rest when locked (PLAUSIBLE; standard, not re-verified).
- **`androidx.security:security-crypto` (EncryptedFile / EncryptedSharedPreferences) is deprecated**, all APIs deprecated at 1.1.0-alpha07 / no further versions [S52] (official page described via search results; exact release-notes wording not retrieved). Do not build on it.
- Opt-in encryption options (all HYPOTHESIS until prototyped): (a) AES-256-GCM per-file with a Keystore-held key via `javax.crypto` + `KeyGenerator` ("AndroidKeyStore") [S52 replacement guidance]; (b) passphrase-encrypted *export bundles* (Argon2id KDF + AEAD) so projects shared via email/cloud are protected; (c) SQLCipher if SQLite is chosen for project storage. Keystore-bound keys make projects non-portable between devices; passphrase-based export solves portability.
- Threat model reminder: encryption at app level mainly protects exports, backups, shared devices and seized-but-unlocked scenarios poorly; it does not protect against a compromised phone.

### 7.6 EXIF and metadata on export
- Internally keep everything (provenance principle in brief section 3): original JPEGs untouched, hashed in the manifest.
- Export profiles: **Full (private archive)** keeps originals; **Share** strips EXIF/XMP/maker notes (model, serial, timestamps, GPS if any, thumbnails) and re-writes only what is needed in a sidecar (focal length, sensor size, intrinsics) so recipients can still reconstruct. Use AndroidX `ExifInterface` attribute removal or re-encode via a metadata-free writer (library choice not verified here).
- The app never requests location permission, so GPS EXIF should be absent by construction; still strip in case the camera app/OS embeds it.
- Also redact on Share: instrument serial numbers, BLE MACs, device model unless the user opts in. Measurement exports (CSV/JSON) include a `redaction` field recording what was removed (so provenance stays honest).

### 7.7 Companion-link privacy and security
Summarised here, detailed in `LINUX_COMPANION.md`: self-signed TLS with SPKI pinning from QR code, mTLS after pairing, no cloud relay, binds only to chosen interfaces, optional Tailscale/Headscale/WireGuard as transport (not as the only authentication).

### 7.8 What we log
Local rotating log only, user-triggered export, redacted of file paths and device identifiers by default; no remote crash upload.

---

## 8. Dependency-audit procedure (to adopt in CI from Phase 1)

1. Generate an SBOM (CycloneDX) per flavour and per container image; diff against an allow-list of SPDX identifiers: `MIT, BSD-2-Clause, BSD-3-Clause, Apache-2.0, MPL-2.0, LGPL-2.1-or-later (dynamic only), LGPL-2.1-only (dynamic only), GPL-3.0-or-later, AGPL-3.0-or-later, CC-BY-4.0, CC0-1.0`. Anything else fails the build.
2. Deny-list for `foss`: group IDs listed in section 6.
3. Model/weights manifest (`models.lock`): file name, SHA-256, licence SPDX, source URL, date verified, "redistributable: yes/no".
4. Quarterly re-check of the GitHub licence endpoint for each top-level dependency (licences do change: OpenCV moved to Apache-2.0 in 4.5; Depth Anything 3 variants mix Apache and NC within one family).

## Recommendations

1. Adopt **AGPL-3.0-or-later** for the app and the companion; commit a `LICENSE` only after the maintainer confirms the ARCore additional permission wording with legal review (I did not create a LICENSE file).
2. Choose **DCO** now; add the ARCore section-7 permission in the licence header before any external contribution.
3. Planner/constraint library under **MPL-2.0**, contingent on avoiding libslvs (prefer planegcs or a custom/ceres-style solver); if the solver ADR selects libslvs, make the library AGPL-3.0-or-later instead.
4. Fixtures: **CERN-OHL-S-2.0** (sources) plus optional CC-BY-SA-4.0 for exported meshes.
5. Two flavours (`foss`, `arcore`), CI dependency deny-list, F-Droid for `foss` only, GitHub/Obtainium for both, Play optional.
6. Bundle only: Depth Anything V2 Small, DA3-Small/Base/DA3METRIC-LARGE (after verifying each repo's LICENSE file), SAM/SAM2/MobileSAM. Never bundle DA-V2 Base/Large/Giant, DA3 Large/Giant, Depth Pro, original 3DGS, or Metric3D weights.
7. Treat `Bluetooth-Calipers` as read-only reference; use `SylvacCalipers` (Apache-2.0) and own reverse engineering.
8. Privacy defaults: no INTERNET in the `foss` flavour, BLE with `neverForLocation` (or CDM), no location permission, EXIF stripping on Share export, detect zeroed sensors on GrapheneOS, do not use `security-crypto`.
9. Run the ARCore offline-network experiment (7.3).

## Open questions / unverified

- Whether the AGPL "System Libraries" definition could cover the ARCore AAR without an extra permission: legal judgement, needs a lawyer; I labelled it HYPOTHESIS-level.
- Per-file licence headers of OpenSCAD (GPL-2.0-only vs "or later") and of KDE Connect Android; ONNX Runtime licence file (API 404); OCP (OCCT Python bindings) licence; tus-android-client licence; ARKitScenes licence; AndroidX XR licence; SQLCipher, Tink, age, Obtainium, IzzyOnDroid details; CGAL/other optional GPL deps in COLMAP/RTAB-Map builds; `third_party/` directories in OpenMVG, AliceVision, Open3D wheels.
- Whether F-Droid's scanner hard-rejects `com.google.ar:core` or merely flags it (only the StreetComplete MR was found, via search result, not opened).
- Status of Google's developer-verification programme after September 2026 and its effect on GrapheneOS and sideloading.
- Play Store policy re AGPL apps was not re-read.
- Whether `neverForLocation` hides the target calipers from scans (hardware test).
- CERN-OHL clause-level obligations (only summaries read).
- Research-environment limitation: the sandbox disk filled during research; no repositories were cloned, so commit hashes are not recorded (licence blob SHAs prefixes are in the matrix where noted). Re-run `scripts` (kept in `/tmp/metrologie-research/scripts/lic.sh`, may be gone) to capture commit IDs.
