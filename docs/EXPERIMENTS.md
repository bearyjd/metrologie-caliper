# Technical feasibility experiments (Wave 2)

> **Hardware status, 2026-12-14.** Exploratory work only, no experiment's pass criteria are met: Exp 18 and Exp 1 partly for one caliper (GemRed, HID keyboard mode; [results/2026-12-11-gemred-hid.md](results/2026-12-11-gemred-hid.md)); one printed-board session ([results/2026-12-11-board-print-and-inch-check.md](results/2026-12-11-board-print-and-inch-check.md)); an ARCore scale spike on the Pixel, dropped ([results/2026-12-13-arcore-scale-spike.md](results/2026-12-13-arcore-scale-spike.md)). A caliper that connects and types readings is not an accuracy characterisation; Exp 20 (gauge blocks) is still required.

Status: 2026-12-06. Inputs: brief §20, `SYNTHESIS.md`, all WS summaries, `VALIDATION.md`, `INSTRUMENT_TRACKING.md` §7/§9, `MEASUREMENT_PLANNER.md` §13, `CONSTRAINT_ENGINE.md` §9, `CAD_INTEGRATION.md` §9, `SPATIAL_ANNOTATIONS.md` §9, `OBJECT_TRACKING.md` §8, `ANDROID_XR.md` §9 (D-1..D-10), `GRAPHENEOS_COMPATIBILITY.md` §7 (G-1..G-10), `HARDWARE_COMPATIBILITY.md` §7. Evidence labels as in `workstreams/_RULES.md`.

**Apart from the status note above, nothing in this file has been executed.** Every threshold is a pre-registered *proposal* (VALIDATION §1.4). Every number quoted from wave 1 is a PLAUSIBLE/HYPOTHESIS value until an experiment replaces it. Effort is in focused person-days for one engineer who already has the hardware in hand; waiting for parts is not counted.

Numbering: Exp 1-15 are the brief's §20 list in its order. Exp 0 and Exp 16-20 are the extra experiments wave 1 surfaced (Exp 0 board and calibration artefact; Exp 16 ChArUco near-orthographic photo accuracy; Exp 17 ARCore raw-depth bias/sigma vs distance; Exp 18 HID key-sink and F24; Exp 19 ARCore install on GrapheneOS; Exp 20 caliper characterisation vs gauge blocks).

---

## 1. Risk-reduction ranking (explicit method)

### 1.1 Scoring method

`Score = (I x U x F) / sqrt(E)`

| Factor | Scale | Meaning |
|---|---|---|
| I - impact if the hypothesis is wrong | 1-5 | 5 = invalidates the MVP or the product thesis; 3 = removes a post-MVP capability or forces a fallback; 1 = cosmetic |
| U - current uncertainty | 1-5 | 5 = no evidence of any kind for this device/pipeline; 3 = documented elsewhere but untested here; 1 = well established |
| F - fan-out | 1-5 | number of downstream decisions, experiments or document numbers that consume the result (5 = feeds most of the project) |
| E - effort | person-days | midpoint of the estimate in the experiment entry; the square root encodes diminishing penalty for long experiments (a 10-day experiment is penalised 3.2x, not 10x) |

Scores are judgement inputs, not measurements; they are written down so a reader can disagree with a specific number. **Dependency closure rule:** an experiment cannot be scheduled before its prerequisites, so prerequisites are pulled forward with it. **Sensitivity check:** ranking on `I x U x F` alone (ignore effort) gives Exp 20 and Exp 16 (100), Exp 0 and Exp 9 (75), Exp 1, 2, 3 and 11 (60); the only experiment whose rank rises materially is Exp 9, which is why it is placed on a parallel software track (section 4).

### 1.2 Ranking table

| Rank | Exp | Title | I | U | F | E (days) | Score | Main risk reduced |
|---|---|---|---|---|---|---|---|---|
| 1 | 20 | Caliper characterisation vs gauge blocks | 5 | 4 | 5 | 2 | **70.7** | Every accuracy number and estimator sigma is a placeholder (U8) |
| 2 | 16 | ChArUco near-orthographic photo accuracy | 5 | 5 | 4 | 5 | **44.7** | Whether vision supplies values or only proposals (U4) |
| 3 | 1 | Discover and connect to cheap BLE calipers | 5 | 3 | 4 | 2 | **42.4** | Cheap-caliper path may be HID-only or closed (U2) |
| 3 | 3 | BLE on Pixel 10 Pro Fold + GrapheneOS | 5 | 3 | 4 | 2 | **42.4** | Primary-target BLE behaviour entirely untested |
| 5 | 0 | Board and calibration artefact | 5 | 3 | 5 | 4 | **37.5** | Most-depended-on artefact (SYNTHESIS §3); camera facts (U5) |
| 6 | 19 | ARCore install on GrapheneOS | 3 | 5 | 3 | 1.5 | **36.7** | Is the `arcore` flavour real at all (U1) |
| 7 | 2 | Decode and capture readings | 5 | 3 | 4 | 3 | **34.6** | Decoder correctness, latency, units |
| 8 | 18 | HID key-sink and F24 test | 4 | 4 | 2 | 1.5 | **26.1** | Cheap-caliper path depends on it (C5, OQ-1) |
| 9 | 13 | Track a caliper with a printed fiducial | 3 | 5 | 3 | 3 | **26.0** | Levels 4-6 go/no-go (U3) |
| 10 | 9 | Measurement plans (rectangles, cylinders) | 5 | 3 | 5 | 10 | **23.7** | Core differentiator; pure-Kotlin numerics (U6) |
| 11 | 11 | Reconstruct a plate with holes | 5 | 4 | 3 | 8 | **21.2** | End-to-end proof of the thesis |
| 12 | 7 | Object-relative coordinate systems | 4 | 4 | 4 | 10 | **20.2** | Drift, board pose accuracy, capture path |
| 13 | 10 | Is the model sufficiently constrained | 5 | 2 | 4 | 4 | **20.0** | False "done" status (honesty of the product) |
| 14 | 4 | Persistent AR dimension annotations | 4 | 4 | 3 | 10 | **15.2** | Spatial overlay vs photo annotation |
| 15 | 12 | Export an editable parametric CAD representation | 4 | 3 | 3 | 8 | **12.7** | On-device tessellation, importer behaviour (U9) |
| 16 | 14 | Estimate caliper jaw-surface locations | 3 | 5 | 2 | 6 | **12.2** | Level 5 go/no-go |
| 17 | 17 | ARCore raw-depth bias/sigma vs distance | 2 | 4 | 2 | 3 | **9.2** | Closes a documented literature gap; depth already demoted |
| 18 | 8 | Recognise simple geometric primitives | 3 | 3 | 2 | 8 | **6.4** | Tap-to-fit quality; recognition is not MVP |
| 19 | 6 | Capture and visualise depth point clouds | 2 | 2 | 2 | 3 | **4.6** | Visualisation only |
| 19 | 5 | Associate readings with selected spatial features | 2 | 2 | 2 | 3 | **4.6** | UX-only (failure is a UX bug, not infeasibility) |
| 21 | 15 | Automatically associate a reading with a feature | 2 | 5 | 1 | 10 | **3.2** | Level 6 go/no-go; depends on 13, 14, 7 |

### 1.3 Decision gates the experiments feed

| Gate | Decided by | Decision |
|---|---|---|
| **GATE-A: instrument path** | Exp 1, 2, 3, 18 | Which of Sylvac GATT / HID key-sink / ESP32 adapter enters the MVP (MVP.md §3) |
| **GATE-B: accuracy statements** | Exp 20 (+ Exp 0 pitch check) | Whether the user's own caliper may be labelled with U <= ±0.05 mm (tier T4 candidate) or only T2-T3 |
| **GATE-C: vision role** | Exp 0, 16 | Vision supplies *values* (hole diameter and centre-to-centre sd <= 0.1 mm) or only *proposals* |
| **GATE-D: ARCore flavour** | Exp 19, Exp 0 camera facts (D-1/D-2), Exp 7 | `arcore` flavour is built in Phase 4, deferred, or dropped |
| **GATE-E: planner core language** | Exp 9, 10 | Pure Kotlin vs Rust/UniFFI core (U6) |
| **GATE-F: tracking** | Exp 13, then 14, 15 | Levels 4-6 stay behind a flag, or are dropped (INSTRUMENT_TRACKING §7) |

---

## 2. Experiments

Format per entry: hypothesis; hardware/software; approach; success criteria; expected limitations; complexity (days); dependencies; architectural implications; go/no-go. Thresholds marked (W1) come from a wave-1 doc and are cited; unmarked ones are Wave-2 proposals.

### Exp 0 - Board and calibration artefact (extra)

- **Hypothesis (HYPOTHESIS):** a printed ChArUco board on rigid backing, with its square pitch verified by the caliper, gives (a) camera intrinsics with reprojection RMS < 0.5 px, (b) scale error < 0.15% and flatness <= 0.2 mm over 300 mm (CALIBRATION §5), and (c) the Pixel main camera can focus at 25-40 cm (U5).
- **Hardware / software:** Pixel 10 Pro Fold; A4 laser print of the CALIBRATION §5.1 board (8 x 12 squares, 24 mm, 18 mm marker, DICT_4X4); rigid backing (aluminium composite, acrylic or glass); any caliper (the Exp 20 result improves the uncertainty of the pitch check); straight edge for flatness; Camera2 test app with OpenCV 5.x Android SDK; offline Python (OpenCV) for analysis.
- **Approach:** (0a) print at 100%, mount, measure pitch over 6 squares at 3 places in x and y, compute `k`; (0b) capture >= 30 views per CALIBRATION §2.2, lock AF, OIS/EIS off for the calibration stream, compute intrinsics and RMS; repeat on 3 days; (0c) camera facts sub-task: `LENS_INFO_MINIMUM_FOCUS_DISTANCE`, physical camera IDs (D-6), intrinsics from `LENS_INTRINSIC_CALIBRATION`, ARCore CPU image sizes (D-1) and Shared-Camera extra-stream test (D-2), reported vs calibrated intrinsics (D-5).
- **Success criteria:** RMS < 0.5 px (W1); pitch scale error after correction < 0.15% (W1); intrinsics spread across 3 days small enough that a stored calibration is reusable (proposal: focal length within 0.5%); minimum focus distance <= 25 cm; D-1 gives a >= 1920x1080 CPU config **or** records that only 640x480 exists.
- **Expected limitations:** paper expands with humidity (HYPOTHESIS); one phone unit; no 3D-printed board (CALIBRATION warns against it).
- **Complexity:** 4 days (0a 1, 0b 1.5, 0c 1.5).
- **Dependencies:** none. The caliper pitch check is better after the first hour of Exp 20.
- **Architectural implications:** fixes the camera pipeline decision (own Camera2/CameraX high-res stream vs ARCore Shared Camera); calibration store format (CALIBRATION §7); whether `SpatialPerception` needs a separate image provider.
- **Go/no-go:** NO-GO on "paper board is good enough" if flatness > 0.5 mm or scale unstable between days: switch to a glass/aluminium-backed or professionally printed board before Exp 16. NO-GO on 12 MP stream with focus lock if minimum focus distance > 40 cm: working distance moves to 40-60 cm and every pixel-footprint figure in FEATURE_RECOGNITION §3 must be recomputed.

### Exp 1 - Discover and connect to inexpensive Bluetooth calipers

- **Hypothesis:** the reference instrument (Sylvac S_Cal EVO BT Smart) connects and streams via the documented SDS service; at least one of SHAHE 5101L and iGaging 100-700-B06 is either an open GATT device or a HID keyboard, which tells us which cheap family exists (U2, C8).
- **Hardware / software:** Pixel 10 Pro Fold (GrapheneOS); second stock-Android phone; Sylvac, SHAHE, iGaging (HARDWARE_COMPATIBILITY §6.1); nRF Connect for Android; Linux laptop with `bluetoothctl`/bleak; optional nRF52840 sniffer dongle; Android HCI snoop log.
- **Approach:** scan, dump adverts and GATT tables for each instrument in each mode (app/HID/pair); for Sylvac enable notifications on `00005020-0000-1000-8000-00805f9b34fb` and compare with the display at 20 positions; for cheap units determine whether a connectable GATT exists, whether bonding/encryption is required, and which characteristic changes with jaw motion.
- **Success criteria:** Sylvac: value matches display at 20 of 20 positions; unit and resolution parsed (HARDWARE_COMPATIBILITY §7 item 1). Cheap units: a written classification (open GATT / encrypted GATT / HID-only / other) with evidence (GATT dump or `getevent` capture) for both.
- **Expected limitations:** three instruments only; firmware revisions vary by unit; no information about instruments we did not buy.
- **Complexity:** 2 days (plus parts lead time).
- **Dependencies:** purchases (section 6).
- **Architectural implications:** decides how many driver families the MVP needs (Transport/ProtocolDecoder/Capability interfaces are justified by the Sylvac result alone; the HID and ESP32 families are conditional).
- **Go/no-go:** GO on Sylvac as reference. If both cheap units are closed-GATT or HID-only, "generic cheap BLE caliper" is dropped from MVP claims and the cheap path becomes Exp 18 (HID) plus ESP32 (Exp 1 follow-on, HARDWARE_COMPATIBILITY §6.2).

### Exp 2 - Decode and capture instrument readings on Android

- **Hypothesis:** a Kotlin decoder (pure function over bytes, replayable) reproduces displayed values, units and resolution for Sylvac with <= 0.1% errors in 500 readings and lossless button-triggered capture (VALIDATION §7.1 Phase 1).
- **Hardware / software:** as Exp 1; throwaway Android app with Kable or Nordic BLE library behind an interface, append-only raw-frame log, JVM replay test.
- **Approach:** capture 500 readings including both unit modes, negative values, min/max/delta modes; spot-check 100 against the display; 20 forced disconnects (power-cycle, walk out of range 20 m, toggle phone Bluetooth, kill app) for reconnect statistics; measure notification rate and timestamp offset between physical event and receipt.
- **Success criteria:** >= 99.9% of 500 equal the display (W1); reconnect success >= 95% after 20 forced disconnects (W1); zero lost or duplicated readings in 200 button-triggered captures (W1); latency distribution recorded (feeds `poseTimeOffsetMs`).
- **Expected limitations:** one family; the decoder is validated only against the Sylvac spec and our unit.
- **Complexity:** 3 days.
- **Dependencies:** Exp 1.
- **Architectural implications:** `Measurement` record fields (monotonic receive time, raw bytes, unit, mode); replay-based tests become the CI regression harness for drivers.
- **Go/no-go:** NO-GO on any driver whose decode cannot be replayed bit-exact from the raw log.

### Exp 3 - Verify functionality on the Pixel 10 Pro Fold running GrapheneOS

- **Hypothesis:** BLE scan, connect, bonding, reconnect with the screen off, and three simultaneous BLE links work on the target phone with the `BLUETOOTH_SCAN` (neverForLocation) + `BLUETOOTH_CONNECT` permission set, and are no worse than on the stock reference phone.
- **Hardware / software:** Pixel 10 Pro Fold on current GrapheneOS release; stock phone as control; Sylvac plus two further BLE sources (e.g. second instrument, or ESP32 dev board advertising a test profile); Exp 2 app with `connectedDevice` foreground service.
- **Approach:** HARDWARE_COMPATIBILITY §7 items 2, 3, 9, 10: permission flow ("Nearby devices"), CompanionDeviceManager association (optional path), background reconnect with the screen off for 30 min, battery-optimisation kills, three links for 30 min with the camera running, fold/unfold during streaming.
- **Success criteria:** all Exp 2 criteria hold on GrapheneOS; no drop-out in 30 min with the screen off or document the mitigating setting; three links for 30 min with CPU/battery numbers recorded; behaviour on GrapheneOS no worse than on the control phone.
- **Expected limitations:** one phone, one OS build; GrapheneOS updates monthly, so results age (re-run each release, G-9).
- **Complexity:** 2 days.
- **Dependencies:** Exp 2 app.
- **Architectural implications:** foreground-service design; whether CDM is required; reconnect policy; scan permission text for the privacy statement.
- **Go/no-go:** NO-GO on background capture if the screen-off reconnect fails and cannot be fixed by a documented setting: guided capture then requires the screen on (acceptable for MVP).

### Exp 4 - Render persistent AR dimension annotations

- **Hypothesis (HYPOTHESIS, SPATIAL_ANNOTATIONS E4):** annotations authored in a board frame stay within 3 mm median of the true feature over 10 orbits at 0.3-0.6 m and survive tracking loss and re-acquisition.
- **Hardware / software:** Pixel 10 Pro Fold; ARCore SDK 1.57.0 (arcore flavour) with OpenCV/AprilTag; printed board from Exp 0; 3D-printed or machined step block with ~1 mm features.
- **Approach:** two rendering paths: board-only (CameraX + PnP + gyro bridge) and board + ARCore pose; measure overlay error by projecting known corners vs detected corners; occlude the board for 1-10 s; log frame time.
- **Success criteria (W1):** median <= 3 mm, 95th percentile <= 6 mm at 0.4 m, re-acquire within 1 s, overlay < 8 ms per frame.
- **Expected limitations:** needs Exp 0/7 outputs; static scene; one board design.
- **Complexity:** 10 days (WS-C estimated 2-3 weeks including the ARCore path; the board-only path is about 5 days).
- **Dependencies:** Exp 0, Exp 19 (for the ARCore path), Exp 7-B.
- **Architectural implications:** decides whether spatial overlay is a Phase 4 feature or becomes photo-only annotation; confirms object-frame storage.
- **Go/no-go:** NO-GO on world-locked overlay if median > 5 mm after fusion (W1): ship photo/board 2D annotation, label spatial overlay "approximate".

### Exp 5 - Associate Bluetooth readings with selected spatial features

- **Hypothesis:** a touched feature in the object frame binds to the active planned measurement, and a mock or real reading attaches deterministically with one-tap correction.
- **Hardware / software:** the Exp 4 rig or a photo-based fallback; mock BLE source; data model with `PlannedMeasurement` (MEASUREMENT_PLANNER §5).
- **Approach:** 50 scripted trials with injected wrong selections; check the stored record carries object-frame geometry, registration quality and instrument value.
- **Success criteria (W1):** 100% correct association over 50 scripted trials; correction is one tap.
- **Expected limitations:** tests software determinism, not physical association (that is Exp 15).
- **Complexity:** 3 days.
- **Dependencies:** data model, Exp 4 (or photo path).
- **Architectural implications:** association record schema, candidate list for later Level 6.
- **Go/no-go:** failure is a UX defect, not a feasibility result.

### Exp 6 - Capture and visualise ARCore depth-derived point clouds

- **Hypothesis:** raw depth + confidence can be captured and rendered as a point cloud for *visualisation and coverage hints* on the Pixel (D-3, D-4, G-7). It is not expected to resolve bench-scale features (WS-D).
- **Hardware / software:** Pixel 10 Pro Fold; ARCore 1.57.0 raw-depth config; SceneView/Filament or a Canvas point renderer.
- **Approach:** log depth image size and rate, `getDepthSensorUsage()`, confidence histogram; render a cloud of a tabletop scene; export one session to PLY for offline inspection. The quantitative error study is Exp 17.
- **Success criteria:** depth frames arrive at >= 15 Hz with confidence; cloud renders without crash for 5 min; sizes and rates recorded.
- **Expected limitations:** visual only; no accuracy claim.
- **Complexity:** 3 days.
- **Dependencies:** Exp 19 (ARCore working on the target OS).
- **Architectural implications:** whether the depth module exists at all in Phase 4; a `DepthSource` optional capability.
- **Go/no-go:** NO-GO is acceptable and cheap: depth is removed from the MVP and Phase 4 scope.

### Exp 7 - Maintain object-relative coordinate systems

- **Hypothesis:** (7-A) ARCore pose drift between two visits to a viewpoint is < 5 mm over a 1 m orbit; (7-B) a printed board yields board pose error <= 0.5 deg and 1.5 mm at 0.3-0.6 m with >= 1080p; (7-C) fusion holds registration across 60% marker occlusion for 10 s and detects a 5 mm object shift in 2 s (OBJECT_TRACKING §8).
- **Hardware / software:** Exp 0 board plus a second board on a machined jig with known relative placement; OpenCV + AprilTag detectors; CPU image vs Shared Camera vs CameraX streams.
- **Approach:** 7-B first (it is the cheap one and decides the capture path): known board-to-board transform, jitter over 100 static frames across distance/angle/lighting; then 7-A (20 orbits); 7-C only if 7-A/B pass.
- **Success criteria (W1):** 7-B median <= 0.5 deg and 2 mm in the best config; 7-A: drift > 10 mm in more than 20% of orbits means marker visibility is mandatory.
- **Expected limitations:** textured table, one phone, static objects; 7-C is the expensive part.
- **Complexity:** 10 days (7-B 4, 7-A 3, 7-C deferred 3+).
- **Dependencies:** Exp 0, Exp 19 for 7-A.
- **Architectural implications:** `ObjectFrameTracker` design, `worldEpoch`, rule "never persist ARCore anchors".
- **Go/no-go:** if only 640x480 is available and error exceeds 1.5 deg (W1), spatial overlay uses the CameraX high-res path without ARCore.

### Exp 8 - Recognise simple geometric primitives

- **Hypothesis:** tap-to-fit (user touches a hole/face; app fits local circle, line or plane) on the calibrated board photo gives usable *proposals*; fully automatic recognition is explicitly not an MVP goal.
- **Hardware / software:** Exp 16 photos; OpenCV sub-pixel edges + ellipse fit; optional depth plane RANSAC from Exp 6.
- **Approach:** 30 objects (blocks, plates, cylinders; matte, anodised, glossy, textureless) with CAD ground truth; measure precision/recall of proposals and parameter error.
- **Success criteria (W1 VALIDATION Phase 4):** precision >= 0.9 / recall >= 0.8 on the set; parameter error recorded per class.
- **Expected limitations:** reflective and transparent surfaces; recognition of arbitrary parts out of scope.
- **Complexity:** 8 days.
- **Dependencies:** Exp 16.
- **Architectural implications:** proposal lifecycle (confirm/reject/correct), covariance with every fit.
- **Go/no-go:** NO-GO on automatic recognition costs nothing for the MVP (template picked manually); tap-to-fit stays optional if parameter error > 0.3 mm.

### Exp 9 - Generate measurement plans for rectangular objects and cylinders

- **Hypothesis:** template + Jacobian analysis yields a minimal, correct, explainable reading plan for block, plate with holes, cylinder, hollow cylinder, stepped shaft, L-bracket, slot (MEASUREMENT_PLANNER §13).
- **Hardware / software:** JVM unit tests only; then a paper walkthrough on 3 printed and 2 machined parts. NumPy SVD, libslvs and ezpz as Linux oracles.
- **Approach:** kernel (QR/SVD/Cholesky), expression AD, JSON templates, estimator, analyser, ranker, `PlannedMeasurement` builder.
- **Success criteria (W1):** (a) for every template and 1000 random theta, minimal set size equals n and DOF falls by one per independent reading in any order; (b) rank/DOF agree with the oracle in 100% of generic cases; (c) injected 0.5 mm error flagged >= 95% of trials at <= 1% false alarm; (d) replan latency < 50 ms for n <= 30 on the phone; (e) >= 4 of 5 users complete the plate without asking which reading is next.
- **Expected limitations:** instrument sigmas are placeholders until Exp 20; tiny user trial.
- **Complexity:** 10 days.
- **Dependencies:** none for (a)-(c); Exp 20 improves (c); a phone for (d).
- **Architectural implications:** the planner module boundary (data in/out, no Android deps); KMP vs plain JVM decision (ROADMAP Wave-2 challenge 4).
- **Go/no-go (W1):** GO if (a)-(c) hold. If (b) shows unexplained rank disagreements, fall back to a Rust core via UniFFI.

### Exp 10 - Determine whether a model is sufficiently constrained

- **Hypothesis:** DOF, redundancy and covariance criteria classify status correctly, including non-generic configurations.
- **Hardware / software:** as Exp 9; synthetic and logged readings with removed, duplicated and conflicting readings.
- **Approach:** property-based tests over the status predicate (UNDER / DETERMINED-UNVERIFIED / VERIFIED / INCONSISTENT); perturbed-point rank check for zero offsets and collinear patterns.
- **Success criteria (W1):** zero false "VERIFIED" or "DETERMINED" on under-constrained sets; <= 2% false "UNDER" on sufficient sets; inconsistent sets reported whenever the injected error exceeds the minimal detectable bias.
- **Expected limitations:** relies on the honesty of the instrument sigma.
- **Complexity:** 4 days.
- **Dependencies:** Exp 9.
- **Architectural implications:** the completeness line shown to users; "determined" never equals "done".
- **Go/no-go (W1):** any false "sufficient" is a no-go for shipping the status line until fixed.

### Exp 11 - Reconstruct a rectangular mounting plate with holes using physical readings

- **Hypothesis:** the planner plus estimator recovers the 8-parameter plate from ordinary caliper readings within stated uncertainty and exports an editable model (CONSTRAINT_ENGINE §9).
- **Hardware / software:** printed plate (U1) and a machined aluminium plate with micrometer/surface-plate reference values; Sylvac caliper; Exp 9/10/12 modules. Phase 1: replay logged readings; Phase 2: live capture on the Pixel.
- **Approach:** follow the planner order, record readings, fit, compare, export `.scad` and CadQuery, compare volume and bounding box.
- **Success criteria (W1):** every parameter within 2 posterior sigma of reference in >= 95% of 30 trials by >= 3 operators; total readings <= n + 4; volume within 0.1%, bbox within 0.05 mm; a deliberately wrong reading detected whenever its error exceeds the minimal detectable bias.
- **Expected limitations:** reference accuracy bounds the claim; printed parts have form error; 3 operators requires recruiting.
- **Complexity:** 8 days.
- **Dependencies:** Exp 2, 9, 10, 12, 20.
- **Architectural implications:** validates the whole data path; reveals technique bias missing from the sigma model.
- **Go/no-go (W1):** GO on the machined plate; systematic offsets on the printed plate prompt a technique-bias investigation before any no-go.

### Exp 12 - Export an editable parametric CAD representation

- **Hypothesis:** one ModelIR drives on-device exporters (script text, DXF/SVG, STL, 3MF) that agree geometrically and open in standard tools (CAD_INTEGRATION §9). STEP/FCStd (companion) is sub-experiment 12b.
- **Hardware / software:** planner/estimator; on-device Kotlin exporters; pinned Linux container (FreeCAD, CadQuery, build123d, OpenSCAD, ezdxf); Snapmaker Orca; U1.
- **Approach:** plate and stepped cylinder first; CI job builds every backend and compares with analytic values; import the 3MF/STL into Snapmaker Orca and slice (U9); open the DXF in FreeCAD and LibreCAD.
- **Success criteria (W1):** all backends build unedited; volume within 0.1%, bbox within 0.05 mm; STL/3MF load in Orca without repair; DXF dimension text present and arrowheads correct; changing one named parameter regenerates correctly in CadQuery, build123d and OpenSCAD. 12b: FreeCAD macro yields a sketch with DoF == 0.
- **Expected limitations:** template shapes only; STEP validity checked only through OCCT tools.
- **Complexity:** 8 days (12a on-device 6, 12b companion 2-4 more).
- **Dependencies:** Exp 9-11 data structures; no hardware needed for the first CI pass.
- **Architectural implications:** the Kotlin tessellator for polygon-with-holes extrusion; whether STL is produced on device or only on companion.
- **Go/no-go (W1):** GO if criteria 1-3 hold; if the tessellator is unreliable for holes, restrict MVP shapes or produce STL on the companion only (loses independence).

### Exp 13 - Track a caliper using a printable fiducial attachment

- **Hypothesis (HYPOTHESIS):** a 25 mm tag36h11/tagStandard41h12 gives pose with tag-centre sd <= 0.3 mm lateral, <= 0.8 mm depth, rotation <= 0.3 deg at 25-40 cm, 12 MP.
- **Hardware / software:** Pixel; phone stand; any BLE caliper; paper tags on a printed carrier and FDM multicolour variant; board from Exp 0; Camera2 12 MP stream, OpenCV 5.x and/or AprilTag C library; raw-corner logging.
- **Approach (W1, trimmed):** static sessions across distance x tilt x lighting, 30 frames per cell; 20 slow passes; compare tag36h11, 41h12 and the OpenCV ArUco dictionary; compare 640x480 / 1080p / 12 MP. Run as a 2-3 day spike first and expand only on a pass.
- **Success criteria (W1):** detection >= 95%; jitter limits above; ambiguity flips < 2%; reprojection RMS < 0.5 px; measured sigma_c (px) recorded and within 2x of the model.
- **Expected limitations:** static only; one phone; no caliper motion.
- **Complexity:** 3 days spike (W1: 2-4).
- **Dependencies:** Exp 0 (intrinsics, focus), a printed tag.
- **Architectural implications:** the pose service publishes covariance; high-res dedicated stream.
- **Go/no-go (W1):** NO-GO if jitter > 2 mm or flips > 5%: ship without tracking (Levels 1-2).

### Exp 14 - Estimate locations of the caliper measurement surfaces

- **Hypothesis:** tag pose + BLE reading + calibrated transform gives jaw-face and rod-tip positions within 1.0 mm RMS.
- **Hardware / software:** Exp 13 rig; calibration plate with 5-8 conical seats; gauge block or setting ring; roof mount; pivot/touch solver (CALIBRATION §3).
- **Approach:** 20 poses x 5 seats; outside jaw closed on a gauge block on the plate; repeat after remounting.
- **Success criteria (W1):** RMS <= 1.0 mm, 95th percentile <= 2.0 mm, remount recalibration < 2 min, calibration residual <= 0.3 mm.
- **Expected limitations:** one caliper model; mount repeatability unknown.
- **Complexity:** 6 days (W1: 5-8).
- **Dependencies:** Exp 13 GO, Exp 20 (jaw geometry reference).
- **Architectural implications:** calibration store `T_tag<-C` per mount/caliper/mode.
- **Go/no-go (W1):** NO-GO if RMS > 2 mm: keep Level 4 as a visual hint, no automatic association.

### Exp 15 - Automatically associate a reading with a physical geometric feature

- **Hypothesis:** jaw-face positions plus object-frame features give >= 95% correct association for features >= 10 mm apart.
- **Hardware / software:** Exp 14 rig; test plate with holes/edges at 5/10/20 mm spacings; ChArUco-framed mat; association engine with covariances; confirm UI.
- **Approach:** 200 blinded trials; ground truth from the label; confusion matrix and Clopper-Pearson CI (VALIDATION §5.3).
- **Success criteria (W1):** >= 95% correct (CI lower bound >= 90%), false auto-capture <= 1%, confirmation still required.
- **Expected limitations:** limited by object-frame accuracy (Exp 7).
- **Complexity:** 10 days.
- **Dependencies:** Exp 14 GO, Exp 7.
- **Architectural implications:** candidate lists in provenance records.
- **Go/no-go (W1):** NO-GO: ship Level 2 + "suggested association" prompts.

### Exp 16 - ChArUco near-orthographic photo accuracy (extra)

- **Hypothesis (HYPOTHESIS, FEATURE_RECOGNITION §3):** a calibrated, near-orthographic 12 MP photo of a thin flat part on the verified board gives hole diameter and centre-to-centre errors of 0.05-0.15 mm (1 sigma) *after* correcting for the height of the measured face above the board plane (t/Z, 2% for 6 mm at 300 mm) and top/bottom edge parallax (about 1 mm for t = 6 mm, 50 mm off-axis); 0.3-1 mm without the corrections.
- **Hardware / software:** Exp 0 board and intrinsics; gauge plate with 4 drilled holes whose diameters are verified with pin gauges or Exp 20-characterised caliper and whose centres are verified (micrometer/CNC report); stand at 300 and 600 mm; OpenCV sub-pixel edge and ellipse fitting; Python analysis.
- **Approach:** 3 plate thicknesses (3, 6, 10 mm); distances 300/600 mm; 2 lighting setups; matte and anodised; with and without height/parallax correction; 10 repeated captures per cell; Bland-Altman against reference.
- **Success criteria (W1):** "vision provides values" if hole diameter 1-sigma <= 0.1 mm and centre-to-centre <= 0.1 mm; otherwise vision is proposals-only. Also record bias (not just sigma).
- **Expected limitations:** thin flat parts only; reference accuracy ~0.01-0.02 mm; one lens; focus breathing and OIS state matter.
- **Complexity:** 5 days (after Exp 0).
- **Dependencies:** Exp 0, Exp 20 (reference quality).
- **Architectural implications:** decides whether `ESTIMATED` photo dimensions may ever be promoted to `MEASURED` by calibration, or stay proposals; whether the photo overlay carries numbers.
- **Go/no-go:** GO on "vision supplies values" only at <= 0.1 mm *and* unbiased within 0.05 mm; 0.1-0.3 mm: proposals plus layout, numbers displayed as ESTIMATED; > 0.3 mm: photo layer reduced to layout/association only. MVP is unaffected in all cases.

### Exp 17 - ARCore raw-depth bias and sigma vs distance (extra)

- **Hypothesis:** raw depth + confidence on a gauge plate shows bias of several mm and sigma of several mm at 0.2-0.6 m, worse at 0.2 m (documented best range 0.5-5 m), improving with confidence gating. No Pixel mm-level figure exists in the literature found (RECONSTRUCTION_OPTIONS).
- **Hardware / software:** Pixel; ARCore 1.57.0; flat gauge plate and a step block (heights verified with caliper); board for pose; D-3/D-4 logging.
- **Approach:** record raw depth + confidence at 0.2/0.3/0.5/1.0 m, textured and plain surfaces, 3 lighting conditions; fit planes; report bias and sigma per confidence threshold; step height error for a 5/10/20 mm step.
- **Success criteria:** a published table of bias/sigma per distance/confidence (W1 D-4: RMS error in mm vs caliper ground truth). No pass/fail on accuracy; the output *is* the result.
- **Expected limitations:** one device; depth-from-motion depends on the motion path.
- **Complexity:** 3 days.
- **Dependencies:** Exp 19, Exp 6.
- **Architectural implications:** supports or relaxes the "depth has no metrology role" rule (ADR-003).
- **Go/no-go:** if step height at 10 mm is resolved with error < 2 mm at 0.3 m, record as a surprise and re-open C1; otherwise confirm the demotion.

### Exp 18 - HID key-sink and F24 test (extra)

- **Hypothesis:** a BLE HID caliper (iGaging B06 types F24 + space + value; Garant HCT) delivers key events to a foreground Activity key sink on the Pixel/GrapheneOS even if F24 is unmapped (old `Generic.kl` has it commented out), and a text-field capture mode works as a second path (C5, OQ-1).
- **Hardware / software:** Pixel; iGaging B06; `adb shell getevent -lt`; test Activity with `dispatchKeyEvent` sink (not a text field) filtering by `InputDevice`; parser ending on Enter or 400 ms silence.
- **Approach:** log scan codes, key codes and `KeyEvent.getScanCode` for 100 captures; test with screen locked/unlocked, with/without an IME, Bluetooth reconnect, two keyboards connected; repeat in text-field mode.
- **Success criteria:** 100/100 captures parsed to the displayed value in sink mode; behaviour with F24 documented (delivered / dropped / remappable); reconnect behaviour documented; value arrives within 400 ms.
- **Expected limitations:** no units, no mode, no raw-device identity beyond the input device descriptor; one unit.
- **Complexity:** 1.5 days.
- **Dependencies:** purchase of iGaging B06 (or any HID caliper).
- **Architectural implications:** the HID driver family is a `KeySinkTransport` + `HidDecoder`; capture mode UX (user must keep the app foreground).
- **Go/no-go:** NO-GO on HID as a supported path if F24 is dropped and no text-field workaround works: HID is documented "unsupported", and ESP32 (open profile) is promoted into the MVP. GO-degraded otherwise: HID = "manual-confirm only, no automatic unit".

### Exp 19 - ARCore install and operation on GrapheneOS (extra)

- **Hypothesis (HYPOTHESIS):** with sandboxed Google Play and "Google Play Services for AR" installed, a minimal ARCore app tracks on the Pixel 10 Pro Fold with only CAMERA granted (G-1..G-5; U1).
- **Hardware / software:** Pixel 10 Pro Fold on current GrapheneOS; sandboxed Play; ARCore 1.57.0 hello-AR build; Network and Sensors toggles; optional second stock device (G-10).
- **Approach:** run G-1 to G-5 in order; then G-6/G-7 if tracking works; record the OS release and Play-Services-for-AR version; also test whether tracking works with Network off for the app and for the AR services package (LICENSING_AND_PRIVACY §7.3 test) and observe outbound traffic on the router.
- **Success criteria (W1):** install succeeds (G-1); `ArCoreApk.checkAvailability()` returns SUPPORTED_INSTALLED in the chosen profile (G-2); TRACKING within 10 s (G-3); sensor and network findings documented (G-4, G-5). Repeat once after the next OS release (G-9).
- **Expected limitations:** install fragility has recurred (issue #4956: 2025, 2026-01, 2026-07), so a pass is a point-in-time result.
- **Complexity:** 1.5 days.
- **Dependencies:** user willingness to install sandboxed Play on the test device (OQ-22).
- **Architectural implications:** `arcore` flavour becomes real or stays a marker-only world; `ArCoreSdkPerception` provider priority.
- **Go/no-go:** NO-GO on ARCore as a supported feature on GrapheneOS if G-1 to G-3 fail on two consecutive OS releases: `foss` marker-only is the default product; ARCore stays a stock-Android flavour at best.

### Exp 20 - Caliper characterisation vs gauge blocks (extra; VALIDATION P1)

- **Hypothesis (HYPOTHESIS):** the user's commodity/BLE caliper has bias and sd at 6 lengths consistent with ±0.02-0.03 mm MPE; U (k = 2) about ±0.04 mm for careful steel measurement (VALIDATION §2.3). The cheap-caliper accuracy figure is unverified (U8).
- **Hardware / software:** steel gauge blocks (5, 25, 50, 75, 100, 150 mm or nearest; grade 1 or 2 is adequate), pin-gauge set and a setting ring (inside mode), micrometer with setting standard (second opinion), thermometer; every caliper in the project; Exp 2 app or a spreadsheet.
- **Approach:** VALIDATION P1: acclimate 2 h at 20 +/- 2 C; zero; 10 readings per length re-seating each time; 5 readings at 3 jaw-tilt conditions; inside mode (rings/pins) and depth mode on a flat; fit bias vs length; compute U (k = 2); store in the instrument profile. Optionally a small Gauge R&R (10 parts x 3 repeats, one operator on different days).
- **Success criteria:** a bias/sd table at 6 points for each caliper, with a recorded correction and U; comparison with the vendor claim; per-instrument repeatability sd <= 0.015 mm expected (floor from NPL budget, W1). Pass for "T4 candidate": U <= ±0.05 mm after correction on the instruments used.
- **Expected limitations:** blocks certify length to well below caliper uncertainty, but technique effects (jaw force on soft parts, thermal, FDM surface) are not captured by steel blocks.
- **Complexity:** 2 days (plus a day to read the data into the instrument profile).
- **Dependencies:** purchase of gauge blocks (section 6); any caliper.
- **Architectural implications:** instrument-profile schema (`Uncertainty` with per-length correction); defaults that planner sigma use until a profile exists.
- **Go/no-go:** NO-GO on any numeric accuracy claim for an instrument without this table. If bias exceeds the vendor claim, record it, apply the correction, and rerun the planner examples with real sigma.

---

## 3. Recommended first five

Selected by rank with dependency closure (section 1.1). Exp 2 is bundled into Exp 1/3 because a connection cannot be judged without decoding the value.

| # | Work item | Why it is in the five | Output that unblocks |
|---|---|---|---|
| 1 | **Exp 20** caliper characterisation | Highest score; cheapest; replaces every placeholder sigma | Instrument profile, GATE-B; planner examples with real sigma |
| 2 | **Exp 0** board and calibration artefact (incl. camera facts) | Most-depended-on artefact; contains D-1/D-2/D-5 and U5 | Intrinsics, scale-verified board, capture-path decision; prerequisite of Exp 16, 7, 13 |
| 3 | **Exp 16** ChArUco photo accuracy | Largest unknown that shapes the product's spec; fully independent of ARCore | GATE-C: vision values or proposals |
| 4 | **Exp 1 + 2 + 3** BLE bring-up on the target phone | Without it no driver code can be trusted; tests GrapheneOS BLE | GATE-A (with Exp 18) |
| 5 | **Exp 19** ARCore on GrapheneOS | One day, no purchases; decides whether the `arcore` flavour is real before architecture hardens | GATE-D |

Just missed: Exp 18 (1.5 days; schedule alongside the BLE bring-up as soon as an HID caliper arrives) and Exp 13 (3-day spike; run as soon as Exp 0 is done). **Parallel software track (not in the five because it is long, not because it is unimportant):** Exp 9 and 10 need no hardware and should start on day one; they gate the core differentiator and GATE-E.

---

## 4. Two-to-three-week sequencing plan

Relative days, not dates. "Wait" means parts in transit. One engineer; the owner (hardware user) is assumed to have the Pixel and the Snapmaker U1 (brief §2).

| Window | Hardware track (Pixel + bench) | Software track (JVM only) | Gate / output |
|---|---|---|---|
| Day 0 | Place the section-6 order; start the board print on any printer; check which caliper(s) the owner already has | Repo scaffold for a planner module (no Android) | OQ-owner questions answered (OPEN_QUESTIONS section B) |
| Days 1-2 | **Exp 19** (G-1..G-5) while parts ship; if the owner has any caliper, do the **Exp 20 quick check** (150 mm block or setting standard) and begin Exp 0a | Exp 9: kernel, expression AD, template JSON | Exp 19 result; first board scale `k` |
| Days 3-5 | **Exp 0** (0a-0c) complete; wait for Sylvac / gauge blocks | Exp 9: estimator, analyser, oracles in tests | Intrinsics; camera facts (U5, D-1, D-2); capture-path decision |
| Days 6-8 | **Exp 20** full P1 on blocks arrive; **Exp 1/2/3** on Sylvac | Exp 9 ranker + 5-user paper trial prep | GATE-B; GATE-A part 1 |
| Days 9-12 | **Exp 16** (needs Exp 0 and 20); **Exp 18** on iGaging B06 when it arrives | Exp 10 status predicate and property tests | GATE-C; GATE-A complete |
| Days 13-15 | **Exp 13** 3-day spike (tag jitter); SHAHE probing if delivered | Exp 9/10 results written; decide pure Kotlin vs Rust (GATE-E) | GATE-F pre-read |
| Days 16-21 (optional third week) | Exp 7-B (board pose accuracy, 4 days) or Exp 12a (on-device exporters) depending on gate outcomes | Exp 11 live trial on printed + machined plate once Exp 12a exports exist | Phase 1 entry decision (ROADMAP Phase 0b exit criteria) |

Critical path: parts lead time -> Exp 20 -> Exp 16 -> GATE-C. If the owner already owns gauge blocks and a Sylvac or HID caliper, the whole table compresses to about two weeks. If parts are late, the hardware-free work (Exp 9, 10, 19, Exp 0 with the owner's existing caliper) still fills about ten working days.

**Do-not-do list for the first three weeks:** no UI beyond throwaway test apps; no ARCore point-cloud work (Exp 6, 17) before Exp 19 passes; no fiducial caliper mount design (Exp 14) before Exp 13 passes; no companion work.

---

## 5. Exit criteria for the experiment phase (Phase 0b)

Phase 1 may start when: (1) GATE-A and GATE-B are decided and recorded; (2) the board and intrinsics procedure is repeatable (Exp 0); (3) Exp 9 (a)-(c) pass or the Rust fallback is chosen; (4) Exp 19 result and Exp 16 result are written into `docs/` with raw data location; (5) licensing decisions in OQ-19 and OQ-20 in OPEN_QUESTIONS.md are answered.

---

## 6. One-page hardware purchase and preparation list

Prices come from wave-1 docs and were **not re-checked**; "not priced" means wave 1 did not find a trustworthy figure. Tier: **M** = must have for the first five, **S** = should have by week 2, **C** = could have later.

| Tier | Item | Purpose (experiment) | Qty | Wave-1 price guide | Notes |
|---|---|---|---|---|---|
| M | Used Sylvac S_Cal EVO BT Smart 150 mm (810.1506.10 or 810.9506.10) | Reference GATT instrument (1, 2, 3, 20) | 1 | about EUR 90-130 used, EUR 224 new | Documented protocol + MIT sample; spare SR44/CR2032 cells |
| M | Steel gauge blocks, grade 1 or 2: 5, 25, 50, 75, 100, 150 mm or a small set | Exp 20, Exp 16 reference, Exp 0 pitch check | 6 blocks or a set | not priced reliably (one distributor: 25 mm grade 0 at US $75.53) | Biggest unknown cost; check vendors. Grade 2 is adequate (W1) |
| M | Rigid backing for a board (aluminium composite, acrylic or glass), A4 or slightly larger | Exp 0, 16, 7 | 2 | not priced | Foam board is not acceptable (CALIBRATION §5.2) |
| M | Matte paper + access to a laser printer | ChArUco board, tags | - | - | Print at 100%; keep a spare print |
| M | Phone stand: tripod/boom with 1/4-20 clamp, levelling | Exp 0, 16, 13 | 1 | not priced | Stiff column; printed arms sag (PRINTABLE_FIXTURES §2.3) |
| M | iGaging 100-700-B06 | HID probe (18) | 1 | about USD 63-70 | Same behaviour as most cheap BT calipers (HARDWARE_COMPATIBILITY §6.1) |
| S | SHAHE 5101L | Cheap-GATT probe (1) | 1 | about GBP 35-45 | May turn out HID/closed |
| S | Pin-gauge set (metric, 0.01 steps) and a 25 and 40 mm setting ring | Inside-mode tests (20), hole reference (16) | 1 set | not priced | |
| S | Micrometer 0-25 mm + setting standard | Second reference for printed/machined parts (11, 16) | 1 | not priced | |
| S | Machined aluminium plate with 4 holes and an inspection report (online CNC service) | Exp 11, 16 | 1 | not priced | Report accuracy depends on the vendor |
| S | ESP32-C3 dev boards, transistors/resistors, level-shift parts, 5-pin and Digimatic connectors | ESP32 adapter prototype (conditional on GATE-A) | 2 | about USD 15-20 per board | Verify signal levels on a scope first; wrong level can zero the caliper |
| S | One wired-port caliper (Digimatic or cheap 24-bit) | ESP32 target | 1 | about USD 15-40 | Which 24-bit variant needs capture per model |
| S | Second phone on stock Android | Control for OS-vs-device (3, 19, G-10) | 1 | owner may already have one | |
| C | nRF52840 USB dongle + Wireshark | BLE sniffing | 1 | about USD 10-15 | Needed only if HCI snoop is insufficient |
| C | USB logic analyser | ESP32 decode | 1 | not priced | |
| C | Mitutoyo U-WAVE-TCB | proprietary BLE probe | 1 | about USD 205 (WS-B) | Defer until budget allows |
| C | Bosch GLM 50-27 CG | Laser driver (later) | 1 | not priced | Second driver after Sylvac works |
| C | Precision spheres or ball bar | Phase 7 scan validation | 1 | not priced | |

**Print/prep list (own printer, Snapmaker U1; do not print the intrinsics board):** ChArUco A4 board on rigid backing; roof-bracket v0 with paper tags (Exp 13); calibration plate frame; test plate (4 holes, 3 thicknesses 3/6/10 mm) for Exp 16/11; stepped test block; reference block with compensation coupon (PRINTABLE_FIXTURES §5 priorities 1-4). Measure every print with the characterised caliper and store the measured values.

**Approximate priced total for the first three weeks (priced items only, mid-range):** Sylvac (EUR 90-130) + iGaging (USD 63-70) + SHAHE (GBP 35-45) + ESP32 kit and one wired caliper (about USD 50-80) is roughly EUR 250-350; the gauge-block set is the unpriced variable and may exceed this alone.

---

## Recommendations

1. Start with Exp 20, Exp 0 and Exp 19 in the first two days: they need almost no purchases, and the first two replace placeholders that every later number depends on.
2. Treat Exp 16 as the experiment that sets the product's spec (values vs proposals) and run it before any UI is designed around photo dimensions.
3. Run Exp 9/10 in parallel from day one on the JVM; they are the only experiments that test the thesis rather than the plumbing.
4. Bundle Exp 1/2/3/18 into one BLE bring-up so both HID and GATT classification and the GrapheneOS check use the same app.
5. Defer Exp 4, 5, 6, 8, 14, 15, 17 until their gates open; none blocks the MVP (MVP.md).
6. Pre-register thresholds (done above), keep raw data in the project format, and write each result as a short dated note referencing the experiment ID.

## Open questions / unverified

- Real lead times and prices for gauge blocks, pin sets, rings and micrometer; all prices are wave-1 figures.
- Which instruments the owner already has (OQ-17); this changes the critical path.
- Whether the Pixel 10 Pro Fold main camera focuses at 25 cm and keeps intrinsics under OIS (Exp 0).
- Whether Shared Camera allows an extra >= 1080p stream while tracking (D-2).
- Reference accuracy for the machined plate; whether one operator can legitimately serve as "3 operators" in Exp 11.
- Effort numbers are estimates by synthesis, not measured; Exp 4, 7 and 15 are the most uncertain.
- Whether the scoring inputs (I, U, F) would be changed by a second reviewer; they are judgements.
