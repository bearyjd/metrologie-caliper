# Métrologie — Preliminary software architecture (Phase 0, wave 2)

Status: PROPOSED. Written 2026-12-06 by the wave-2 synthesis pass. Nothing here has been built, compiled or run: it is a design derived from the wave-1 documents and it inherits their evidence labels (VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE, see `workstreams/_RULES.md`). Where this document introduces a design choice with no direct evidence behind it, the choice is labelled PROPOSED and the reason it is reversible is stated. Where I diverge from `SYNTHESIS.md` §6 the divergence is listed in the final section, `## Wave-2 challenges`.

Companion documents: [DATA_MODEL.md](DATA_MODEL.md), [PROJECT_FORMAT.md](PROJECT_FORMAT.md), [adr/](adr/). Brief reference: `PHASE0_BRIEF.md` §17 (module list), §3 (principles), §6 (measurement record).

Baseline decisions followed unless an ADR or the challenges section says otherwise (`SYNTHESIS.md` §6): board-first and ARCore-optional; caliper-authoritative dimensions with provenance classes ESTIMATED / MEASURED / INFERRED / ASSUMED; template-driven planner on an own estimator in Kotlin Multiplatform; three driver families behind Transport / ProtocolDecoder / Capability; flavours `foss` and `arcore`; AGPL-3.0-or-later; CAD on device is code generation plus DXF/SVG/STL/3MF; companion staged C0 then C1; tracking ladder Levels 1-2 for the MVP; Kotlin with native code only where proven necessary.

---

## 1. Architecture drivers

These are the forces that shaped the structure, each with its evidence.

| # | Driver | Consequence for the architecture | Evidence |
|---|---|---|---|
| D1 | The caliper supplies every dimension; vision supplies identity, association and layout | The measurement record and the estimator are the core; perception is a replaceable input. The planner and estimator must run with no camera at all | SYNTHESIS §1; FEATURE_RECOGNITION §1; MEASUREMENT_FUSION §1 |
| D2 | Honest provenance is a product principle (brief §3) | Provenance is in the type system (value class plus source plus confirmation), raw frames are never dropped, raw data is append-only | BLUETOOTH_PROTOCOLS §7-8; DATA_MODEL |
| D3 | ARCore is proprietary, optional, coarse, and unproven on GrapheneOS Pixel 10 (U1) | `foss` flavour must be a complete product, not a degraded one; ARCore sits behind `SpatialPerception` in one module | ANDROID_XR §8; GRAPHENEOS_COMPATIBILITY; LICENSING_AND_PRIVACY §6 |
| D4 | The board (ChArUco) is the datum: object frame, scale, calibration, near-orthographic photo plane | Object-frame tracking is a first-class module independent of the perception provider; annotations are never stored in a world frame | OBJECT_TRACKING; SPATIAL_ANNOTATIONS §2, §8 |
| D5 | Tag detection needs a >= 1080p stream; ARCore's CPU image is 640x480 | The camera abstraction (`FrameSource`) is separate from the pose provider, and one component owns the camera at a time | INSTRUMENT_TRACKING §4.2, §8; ANDROID_XR D-1/D-2 |
| D6 | The planner is identifiability and experiment design on named-parameter templates, not a solver client | Pure numeric core, data in and data out, no Android or AR dependency | MEASUREMENT_PLANNER §1, §12; CONSTRAINT_ENGINE §5 |
| D7 | Cheap calipers are mostly BLE HID keyboards; Sylvac is the documented GATT family; ESP32 adapters are the cheap hackable path | Transport / decoder / capability split; replay and simulated transports; GATT/HID inspector is a product feature | BLUETOOTH_PROTOCOLS §2, §4, §7 |
| D8 | Readings arrive tens of milliseconds after the physical event; camera frames arrive on a different clock | One monotonic clock everywhere, stamps taken as early as possible, static-window capture rule, optional latency calibration | BLUETOOTH_PROTOCOLS §8 (design notes); CALIBRATION §6 (C6); INSTRUMENT_TRACKING §6 |
| D9 | Local-first, offline, no mandatory cloud, F-Droid distributable | No network permission until the companion client exists; CI deny-list on `foss`; project is a self-contained directory | LICENSING_AND_PRIVACY §6-7; brief §3 |
| D10 | Expensive reconstruction and STEP/FCStd need a workstation, but the phone is source of truth | Companion only adds derived layers; project format is manifest-based and content-addressed | LINUX_COMPANION §1, §8 |
| D11 | Phone must stay usable under camera + CV + BLE load on a foldable | Bounded queues, frame dropping on vision paths only, never on raw instrument frames; foreground-service only while a session is open; fold events are first-class | ANDROID_XR §7, D-8, D-9; BLUETOOTH_PROTOCOLS §5.3 |

---

## 2. System context

```mermaid
flowchart TB
  user(["User<br/>(hands busy: caliper + part)"])
  subgraph phone["Pixel 10 Pro Fold: Métrologie app"]
    app["Métrologie<br/>Kotlin / Compose"]
  end
  cal_hid["Caliper: BLE HID keyboard<br/>(cheap family)"]
  cal_gatt["Caliper: vendor GATT<br/>(Sylvac SDS/SMS)"]
  esp["ESP32 adapter + wired caliper<br/>(own open GATT profile)"]
  other["Other instruments<br/>(Bosch GLM laser, angle gauge: FUTURE)"]
  board["Printed ChArUco board<br/>+ 3-2-1 locating jig"]
  tag["Caliper tag mount<br/>(roof bracket, Level 4-6, FUTURE)"]
  arcore["Google Play Services for AR<br/>(arcore flavour only, optional)"]
  comp["Linux companion (optional)<br/>FastAPI + Podman: CadQuery, build123d, FreeCAD, COLMAP"]
  cad["CAD / slicer tools<br/>FreeCAD, OpenSCAD, Snapmaker Orca"]
  share["Android share sheet / SAF / USB"]
  dist["F-Droid (foss) / GitHub + Obtainium (both)"]

  user --> app
  cal_hid -- "BLE HID keys" --> app
  cal_gatt -- "BLE GATT notify" --> app
  esp -- "BLE GATT notify" --> app
  other -. "BLE" .-> app
  app -- "camera" --- board
  app -. "camera" .- tag
  app <-. "AR session (optional)" .-> arcore
  app <-. "C0: file bundle / C1: HTTPS+mTLS (optional)" .-> comp
  app -- "export: scripts, DXF, STL, 3MF, CSV/JSON" --> share
  share --> cad
  comp -- "STEP, FCStd, derived meshes" --> app
  dist -. "installs" .-> app
```

Everything dotted is optional. The solid path (user, caliper, camera, board, export) is the MVP; it needs no Google component and no network.

---

## 3. Component architecture

### 3.1 Layers and data flow

```mermaid
flowchart TB
  subgraph UI["Presentation (Android, Compose)"]
    screens["feature:* screens<br/>projects, instruments+inspector, guided, calibrate, export"]
    vfc["viewfinder:compose<br/>Canvas overlay + optional Filament"]
    design["ui:design"]
  end
  subgraph APP["Orchestration"]
    sess["ProjectSession<br/>(single-writer actor, app-scoped)"]
    pipe["AcquisitionPipeline<br/>pose buffer, capture rules, association"]
  end
  subgraph DOMAIN["Domain (pure Kotlin, KMP commonMain)"]
    model["core:model"]
    num["core:numerics"]
    cons["engine:constraints<br/>templates, estimator, analyzer, ModelIR"]
    plan["engine:planner"]
    scene["viewfinder:scene<br/>OverlayScene builder"]
    trk["tracking<br/>object frame fusion, jaw model, association"]
    calib["calibration<br/>pivot, scale, timing"]
    reco["recognition<br/>proposal lifecycle"]
    geo["geometry<br/>fitting, tessellation"]
    exp["export<br/>scripts, DXF/SVG, STL/3MF, CSV/JSON"]
    recon["reconstruction<br/>coarse prior, job specs"]
    drvapi["drivers:api + drivers:decoders"]
    proj["project<br/>format, ledgers, hashing, migrations"]
  end
  subgraph PLAT["Platform adapters (Android)"]
    drvand["drivers:android<br/>BLE GATT, HID key sink, CDM, FGS"]
    cam["camera:camerax"]
    pa["perception:api"]
    pm["perception:markeronly"]
    pc["perception:arcore (arcore flavour)"]
    cv["cv:opencv (native, prebuilt)"]
    scan["scan"]
    projand["project:android<br/>SAF, EXIF strip, FileProvider"]
    cclient["companion:client (later)"]
  end
  screens --> sess
  vfc --> scene
  screens --> vfc
  sess --> pipe
  pipe --> plan
  pipe --> trk
  pipe --> drvapi
  plan --> cons --> num
  cons --> model
  scene --> model
  trk --> model
  trk --> num
  calib --> num
  reco --> geo --> num
  exp --> cons
  recon --> geo
  sess --> proj --> model
  drvand --> drvapi
  cam --> pa
  pm --> pa
  pc --> pa
  pm --> cam
  cv --> pa
  cv --> trk
  scan --> pa
  scan --> proj
  projand --> proj
  cclient --> proj
  screens -. "via app wiring only" .-> drvand
```

The two arrows that matter most: the UI talks to a `ProjectSession`, never to a driver, a perception provider or a file; and the domain layer has no arrow pointing at the platform layer.

### 3.2 Responsibilities: every module in brief §17

Platform column: **KMP** = Kotlin Multiplatform `commonMain`, no Android or `java.*` imports (compiles for the JVM and so runs on Android and on a Linux JVM); **AND** = Android library; **JVM** = pure JVM library (uses `java.nio` buffers; see §4.2); **NAT** = contains native code. Tier: **L** = candidate for the MPL-2.0 reusable library tier, **A** = AGPL-3.0-or-later (see §5.3, ADR-0008). Phase is my proposal for sequencing against brief §21; `ROADMAP.md` owns the final order.

| Brief §17 item | Gradle module(s) | Platform | Tier | Phase | Responsibility and key interfaces | Evidence |
|---|---|---|---|---|---|---|
| Application UI | `:app`, `:ui:design`, `:feature:projects`, `:feature:instruments`, `:feature:guided`, `:feature:calibrate`, `:feature:export` (later `:feature:scan`) | AND | A | 1+ | Compose screens, navigation, DI wiring, flavour source sets. Screens observe `StateFlow`s from `ProjectSession`; no business logic | brief §16; SYNTHESIS §1 |
| Viewfinder rendering | `:viewfinder:scene` (KMP), `:viewfinder:compose` (AND) | KMP + AND | A | 2 | `scene` turns plan items, measurements and registration state into an `OverlayScene` of styled primitives in the object frame (green MEASURED, amber next, dashed pending, distinct ESTIMATED/INFERRED/ASSUMED; status never colour-only). `compose` draws it with Canvas over the camera preview; Filament only for the optional 3D model preview | SPATIAL_ANNOTATIONS §1, §3 |
| Measurement domain model | `:core:model` | KMP | L | 1 | Quantity, Uncertainty, Provenance, Measurement, Feature, Association, PlanItem, calibration records, frames and poses. `kotlinx.serialization` schemas. See DATA_MODEL | BLUETOOTH_PROTOCOLS §8; brief §6 |
| (orchestration) | `:session` | KMP | A | 1 | `ProjectSession` (single-writer actor, command handlers, ledger fold, undo) and `AcquisitionPipeline` (pose window query, capture rules, association, plausibility gate). Consumes flows of decoded events and `PoseEstimate`s, so it has no Android types and is testable on the JVM with `testing:simulator` | §6.1, §7 of this document |
| (shared numerics) | `:core:numerics` | KMP | L | 1 | Dense QR/SVD/Cholesky (about 500 lines, validated against NumPy), forward-mode AD, SE(3) algebra | CONSTRAINT_ENGINE §5 |
| Instrument drivers | `:drivers:api`, `:drivers:decoders` | KMP | L | 1 | `Transport`, `ProtocolDecoder<S>`, `Capability`, `Instrument`, `DriverFactory`, `InstrumentProfile`; decoders for Sylvac SDS/SMS, Digimatic SPC, our ESP32 profile, HID wedge, Bosch GLM (later). Pure, replayable | BLUETOOTH_PROTOCOLS §7 |
| Bluetooth transport | `:drivers:android` | AND | A | 1 | `BleGattTransport` (Kable behind our interface; raw `BluetoothGatt` reference implementation), `HidKeySink`, `ConnectionSupervisor`, discovery (scan with filters, optional CDM), foreground service while a session is open. The only place that touches `BluetoothGatt` or `connectGatt` (deprecated in API 37) | BLUETOOTH_PROTOCOLS §5, §7 |
| Camera acquisition | `:camera:camerax` (AND); `FrameSource` lives in `:perception:api` | AND | A | 2 | Implements `FrameSource`: preview surface, high-resolution analysis stream, still capture with locked AF and OIS/EIS policy, `CaptureResult` metadata (intrinsics, distortion, focus, OIS) recorded per photo | CALIBRATION §2; INSTRUMENT_TRACKING §8 |
| Spatial perception | `:perception:api` (JVM), `:perception:markeronly` (AND), `:perception:arcore` (AND, `arcore` flavour only), `:perception:xr` (FUTURE, absent) | JVM / AND | A | 2-3 | `SpatialPerception`, `PerceptionFrame`, `PoseEstimate`, `Capabilities`, `worldEpoch`; providers per ANDROID_XR §8 | ANDROID_XR §8 |
| Object tracking | `:tracking` | KMP | L* | 2 | `ObjectFrameTracker`: board PnP pose fused with a provider pose, registration state machine (UNREGISTERED, ACQUIRING, REGISTERED, BRIDGED, REACQUIRE, OBJECT_MOVED), movement detection, quality signals. Consumes `MarkerDetection` data, not images | OBJECT_TRACKING; SPATIAL_ANNOTATIONS §2 |
| Feature recognition | `:recognition` | KMP | A | 2 (tap-to-fit), 4 | Proposal lifecycle (Observed, Proposed, Confirmed, Rejected, Corrected, Measured, Consistent, Conflicting), basis and score, standard-size snapping as ASSUMED candidates. Detectors implemented behind interfaces in `:cv:opencv` | FEATURE_RECOGNITION §5 |
| Scan acquisition | `:scan` | AND | A | 5 | Capture sessions: keyframe policy, pose and depth logging, turntable mode, writes immutable blobs and records into the project | RECONSTRUCTION_OPTIONS; brief §11 |
| Geometry processing | `:geometry` | KMP | L* | 2 | RANSAC plane/cylinder/sphere, Gauss-Newton fits with covariance, polygon-with-holes triangulation, tessellation of template shapes | FEATURE_RECOGNITION §2.2; CAD_INTEGRATION §6 |
| Measurement planner | `:engine:planner` | KMP | L | 2 | Candidate generation, rank gain, information gain, staged ranking with hysteresis, dependency DAG, alternatives; produces `PlannedMeasurement` | MEASUREMENT_PLANNER §5-6 |
| Constraint engine | `:engine:constraints` | KMP | L | 2 | Template DSL, expression kernel, weighted NLS estimator with Huber, analyzer (rank, null space, redundancy, chi-square), ModelIR. SketchSolver port optional | CONSTRAINT_ENGINE §5-6 |
| Instrument tracking | `:tracking` (jaw model, association, capture eligibility) with detection in `:cv:opencv` | KMP + NAT | L* | 7 (behind Exp 13) | Tag pose to jaw-face positions, Mahalanobis association, auto-capture eligibility. Disabled by default | INSTRUMENT_TRACKING §6-7 |
| Calibration | `:calibration` | KMP | A | 2 | Pivot calibration solver, board scale factor, timing cross-correlation, calibration records and quality gates. Camera-intrinsics solve runs in `:cv:opencv` (`calibrateCamera`) and returns a record | CALIBRATION §2-7 |
| Reconstruction | `:reconstruction` (KMP), heavy jobs on the companion | KMP | A | 5-6 | Depth-to-points transforms, coarse prior, scale alignment from readings, job specifications and result import (as derived, never authoritative) | RECONSTRUCTION_OPTIONS; LINUX_COMPANION §2 |
| Project storage | `:project` (KMP), `:project:android` (AND) | KMP + AND | L* | 1 | Versioned directory format, append-only ledgers, hashing, migrations, import and export. Android half: SAF, FileProvider, EXIF stripping, atomic file ops | PROJECT_FORMAT |
| Export | `:export` | KMP | L* | 1 (CSV/JSON), 2 (rest) | CSV/JSON, SVG and DXF dimensioned drawings (dimensions drawn as explicit geometry), OpenSCAD / CadQuery / build123d scripts with provenance comments, STL and 3MF writers | CAD_INTEGRATION §5-7 |
| Optional workstation connectivity | `:companion:client` (AND), `companion/` (Python, outside Gradle) | AND + Python | A | C0: 3, C1: 6 | C0 is file bundles only (no client module, no network permission). C1 adds QR pairing, SPKI-pinned TLS then mTLS, manifest diff, resumable upload, SSE | LINUX_COMPANION §3-8, §12 |
| (cross-cutting) | `:testing:fixtures`, `:testing:simulator` | KMP | L | 1 | Golden frames, `ReplayTransport`, `SimulatedTransport`, sample projects, oracle harness inputs | BLUETOOTH_PROTOCOLS §7 testing strategy |

`L*` means "library tier only after its dependencies are confirmed permissive; AGPL until then".

---

## 4. Gradle module layout

### 4.1 Layout

```text
metrologie-android/                    # repository (brief names it so)
  build-logic/                         # convention plugins: metrologie.kmp.library, .android.library, .android.feature, .jvm.library
  gradle/libs.versions.toml            # version catalogue; one place for pins
  settings.gradle.kts
  app/                                 # :app  (flavours foss | arcore; composition root)
    src/main  src/foss  src/arcore
  ui/design/                           # :ui:design
  feature/{projects,instruments,guided,calibrate,export}/   # :feature:*   (scan later)
  viewfinder/{scene,compose}/          # :viewfinder:scene (KMP), :viewfinder:compose (AND)
  core/{model,numerics}/               # KMP
  engine/{constraints,planner}/        # KMP
  drivers/{api,decoders,android}/      # api+decoders KMP; android AND
  perception/{api,markeronly,arcore}/  # api JVM; others AND
  camera/camerax/                      # AND
  cv/opencv/                           # AND + NAT (JNI)
  session/                             # :session (KMP): ProjectSession, AcquisitionPipeline
  tracking/  calibration/  recognition/  geometry/  reconstruction/  export/   # KMP
  scan/                                # AND
  project/{core,android}/              # :project (KMP), :project:android (AND)   (core is published as :project)
  companion/client/                    # AND, added at stage C1
  testing/{fixtures,simulator}/        # KMP, consumed as testImplementation only
  companion/                           # Python service (uv/pytest), NOT part of Gradle
  oracles/                             # Python harness: NumPy SVD, libslvs, ezpz as test oracles (not shipped)
  docs/  schemas/                      # JSON Schemas for the project format (Apache-2.0)
```

Modules are created when their first code lands, not up front; the table in §3.2 gives the phase. A module that would hold fewer than a few hundred lines of real code in its first phase should live in its nearest neighbour and be split later (for example `:calibration` can start inside `:tracking`).

### 4.2 KMP common versus Android versus native

| Kind | Modules | Rules |
|---|---|---|
| **KMP common (pure)** | `core:*`, `session`, `engine:*`, `drivers:api`, `drivers:decoders`, `tracking`, `calibration`, `recognition`, `geometry`, `reconstruction`, `export`, `project`, `viewfinder:scene`, `testing:*` | `commonMain` only for logic. No `android.*`, no `java.*` (so no `BigDecimal`, no `java.nio`, no `java.time`). Use `kotlinx.serialization`, `kotlinx.coroutines`, `kotlinx.datetime`, Okio for files (all Apache-2.0; PLAUSIBLE from prior knowledge, versions not checked here). Initial targets: `jvm()` only; it is consumed by the Android app and by Linux JVM tools. Add `linuxX64`/`wasmJs` only when a concrete need exists (see challenge W2-3) |
| **JVM-only** | `perception:api` | The `CameraImage` and `DepthFrame` types in ANDROID_XR §8 use `java.nio.ByteBuffer`, which is not available in `commonMain`. Keep this module JVM-only (it needs no multiplatform because nothing on Linux consumes it), or later swap to Okio `Buffer`/`ByteArray` slices if a KMP consumer appears |
| **Android** | `app`, `ui:*`, `feature:*`, `viewfinder:compose`, `drivers:android`, `camera:camerax`, `perception:markeronly`, `perception:arcore`, `scan`, `project:android`, `companion:client` | May use Android SDK, AndroidX, CameraX, Compose. Depend on KMP modules through interfaces |
| **Native** | `cv:opencv` only (plus an optional AprilTag C build gated by Exp 13) | See §14. Native code is never in a KMP module |
| **Python / non-Gradle** | `companion/`, `oracles/` | Separate toolchains; consume the project format and plan JSON, never Kotlin objects |

### 4.3 Build conventions

- **Pins in one place:** `libs.versions.toml`. ARCore (`com.google.ar:core`, 1.57.0 line per ANDROID_XR rec. 1), CameraX, Compose BOM, Kable (0.46.x per BLUETOOTH_PROTOCOLS §5.6), OpenCV 5.x. Versions in this paragraph are the wave-1 observations and must be re-checked when the build is created.
- **SDK levels:** minSdk 31 (no location permission for BLE scan, `BLUETOOTH_SCAN` with `neverForLocation`), targetSdk and compileSdk latest. targetSdk 37 triggers Android 17 local-network gating, which only matters once `companion:client` exists (LINUX_COMPANION §6.1).
- **ABIs:** `arm64-v8a` for release; `x86_64` only for emulator debug builds if needed.
- **Flavours live only in `:app`.** Library modules have no flavours, which avoids missing-dimension fallbacks across 25 modules. The `:perception:arcore` library module simply exists; only `:app`'s `arcore` source set depends on it.
- **Reproducibility:** pinned wrapper, dependency locking, no dynamic versions. F-Droid builds from source (LICENSING_AND_PRIVACY §3.6).

---

## 5. Dependency rules

### 5.1 The rules (each is mechanically checkable)

1. **Inward only.** Dependencies point toward `core:model`. The domain layer (KMP modules) never depends on a platform module.
2. **No Android in domain.** KMP modules compile with no Android or `java.*` API. CI: Gradle task that fails if a KMP module's `commonMain` imports `android.`, `java.` or `javax.`.
3. **ARCore containment.** Only `:perception:arcore` may reference `com.google.ar.*`. Only `:app`'s `arcore` source set may depend on `:perception:arcore`. CI: resolved dependency graph of `fossReleaseRuntimeClasspath` must contain none of `com.google.ar`, `com.google.android.gms`, `com.google.firebase`, `com.google.mlkit`, `com.google.android.play` (LICENSING_AND_PRIVACY §6 rule 2, §8).
4. **No provider type checks above the interface.** Code branches on `Capabilities`, never on `is ArCoreSdkPerception` (ANDROID_XR §8 design rules).
5. **Bluetooth containment.** Only `:drivers:android` imports `android.bluetooth.*`, Kable, or `android.hardware.input`/`KeyEvent` handling for HID. Everything else sees `Instrument`, `Capability`, `RawFrame`.
6. **UI never touches storage, drivers or providers directly.** `feature:*` depend on `:session` (`ProjectSession` and its view-state types) and `viewfinder:*` only. `feature:*` modules do not depend on each other; navigation and wiring happen in `:app`.
7. **Engine independence.** `engine:*` depend only on `core:*`. They do not depend on `tracking`, `perception:*`, `camera`, `cv` or `project` (the plan is computed from model objects; the session persists them).
8. **Project format is a leaf.** `:project` depends on `core:model` (+ serialization, Okio). Domain modules produce model objects and never read or write files; only `:session` (through `:project`) persists.
9. **Native isolation.** Only `:cv:opencv` has `externalNativeBuild`. No domain module has a JNI entry point.
10. **Licence direction.** Library-tier (MPL-2.0) modules may depend only on permissive or MPL modules and libraries. They must never depend on an AGPL-tier module, or the reusable library would be contaminated (LICENSING_AND_PRIVACY §5.2).
11. **Test-only modules.** `testing:*` are `testImplementation` of other modules, never `implementation`.
12. **No cycles; no `api` leaks of third-party types.** Kable, OpenCV, CameraX and ARCore types never appear in a public signature outside their adapter module.

### 5.2 Allowed dependency matrix (rows depend on columns; X = allowed)

| depends on -> | core:model | core:numerics | engine:* | drivers:api/dec | tracking | geometry | project | perception:api | camera | cv | Android SDK |
|---|---|---|---|---|---|---|---|---|---|---|---|
| core:numerics | X | | | | | | | | | | |
| engine:constraints | X | X | | | | | | | | | |
| engine:planner | X | X | X(constraints) | | | | | | | | |
| drivers:api/decoders | X | | | | | | | | | | |
| tracking | X | X | | | | | | | | | |
| geometry | X | X | | | | | | | | | |
| project | X | | | | | | | | | | |
| session | X | X | X | X (api) | X | | X | | | | |
| export | X | X | X(constraints) | | | X | | | | | |
| perception:api | X | | | | | | | | | | JVM only |
| camera:camerax | X | | | | | | | X | | | X |
| perception:markeronly | X | | | | X | | | X | X | | X |
| cv:opencv | X | | | | X | | | X | | | X (NAT) |
| drivers:android | X | | | X | | | | | | | X |
| scan | X | | | | | | X | X | | | X |
| feature:* | X | | | | | | | | | | X (+ session, viewfinder:*) |
| app | all | all | all | all | all | all | all | all | all | all | X |

Addition (2026-12-18, ADR-0018 step F4): `session` also depends on `perception:shape` (not a column above). That module is pure Kotlin with only `core:model` behind it; the session uses it to turn a saved tapped outline and the confirmed readings into what the export needs, and to refuse the export. No type of `perception:shape` appears in the session's public signatures.

### 5.3 Licence tiers (summary; decision in ADR-0008)

| Tier | Licence (PROPOSED) | Modules | Reason |
|---|---|---|---|
| Application and companion | AGPL-3.0-or-later, DCO, ARCore section 7 additional permission | `:app`, `feature:*`, Android adapters, `companion/` | LICENSING_AND_PRIVACY §5.1 |
| Reusable library (candidate) | MPL-2.0 (only valid because we own the estimator; libslvs would force AGPL) | `core:*`, `engine:*`, `drivers:api`, `drivers:decoders`, maybe `tracking`, `geometry`, `project`, `export` | §5.2; own estimator avoids GPL libslvs |
| Specifications | Apache-2.0 | JSON Schemas, `PROJECT_FORMAT` text, driver profile schema | patent grant, vendor adoption (§5.2; the document itself calls the extra split a HYPOTHESIS) |
| Fixtures and docs | CERN-OHL-S-2.0 (sources), CC-BY-SA-4.0 (meshes, docs), CC-BY-4.0 (validation data) | `docs/`, `fixtures/` | §5.3-5.4 |

### 5.4 Flavours and runtime capability negotiation

`:app` has one flavour dimension `spatial` with `foss` and `arcore`.

| Aspect | `foss` | `arcore` |
|---|---|---|
| Perception providers compiled in | `MarkerOnlyPerception` | `MarkerOnlyPerception` + `ArCoreSdkPerception` |
| `com.google.ar:core` AAR | absent (CI-enforced) | present, ARCore declared "optional" in the manifest so the app installs and runs without Play Services for AR (PLAUSIBLE from general ARCore practice; not re-verified here) |
| Distribution | F-Droid, GitHub Releases, Obtainium | GitHub Releases, Obtainium, optional Play |
| `applicationId` | base | base + `.arcore` suffix so both can be installed side by side, same signing key |
| Network permission | none until `companion:client` exists | `INTERNET`, for the opt-in phone lookup only (ADR-0014); ARCore cloud features never enabled (`allowNetwork = false`) |
| Required disclosure | none | ARCore privacy disclosure screen (LICENSING_AND_PRIVACY §7.3) |

Provider selection at runtime is a pure function of the probe result: `arcore` flavour tries `ArCoreSdkPerception.start()`; on `NeedsInstall`, `Unsupported`, `PermissionDenied` or any error it falls back to `MarkerOnlyPerception` and records why. On GrapheneOS without sandboxed Play the `arcore` flavour therefore behaves like `foss`. Because ARCore may not be able to deliver a >= 1080p stream alongside tracking (D-2 unverified), `MarkerOnlyPerception` is the reference implementation that all CI and all acceptance tests target; ARCore is an add-on that must justify itself (challenge W2-4).

The offline build is the `foss` flavour: it declares no `INTERNET` permission, and the `arcore` flavour declares it for the opt-in phone lookup (ADR-0014). A possible later dimension `net`, to keep the companion client's network access out of the offline build (LICENSING_AND_PRIVACY §7.2), is deferred until stage C1.

---

## 6. Threading, lifecycle and process model

### 6.1 Concurrency model

Kotlin coroutines everywhere; one owner per mutable thing.

| Component | Thread / dispatcher | Queue and drop policy | Notes |
|---|---|---|---|
| UI, Compose, `StateFlow` collection | Main | n/a | Never block; heavy work off main |
| BLE GATT operations | one serial executor per adapter | single operation queue with per-op timeout (BLUETOOTH_PROTOCOLS §7) | Callbacks arrive on binder threads: stamp `elapsedRealtimeNanos` first, then hand off |
| Raw instrument frames | unbounded `Channel` to the log writer | **never dropped** | Raw bytes are the evidence (brief §3). A frame is appended to the raw log before it is decoded |
| HID key events | Main (Activity `dispatchKeyEvent`) | assemble by terminator or 400 ms silence | Key sink exists only in a foreground activity |
| Camera callbacks | one `HandlerThread` per camera | `ImageReader` depth 2-3; close each image promptly | Images are pooled (ANDROID_XR §8) |
| CV detection (board, tag) | `Dispatchers.Default.limitedParallelism(2)` | conflated: newest frame wins, older frames closed | Vision may drop frames. Detection on a ROI after a coarse full-frame pass (INSTRUMENT_TRACKING §8) |
| Object-frame fusion, pose buffer | one coroutine, single owner | bounded ring buffer, about 2 s per source | Publishes `PoseEstimate` with covariance and source |
| Estimator and planner | `Dispatchers.Default`, one job at a time | a new reading cancels the running replan; result applied only if its input revision is still current (hysteresis in the ranker) | Planned latency target below 50 ms for n up to 30 (HYPOTHESIS, MEASUREMENT_PLANNER Exp 9) |
| Project persistence | `Dispatchers.IO.limitedParallelism(1)` (single writer) | measurement commits flush and `fsync` immediately; raw frames batch (flush at about 250 ms or on any measurement) | Readings must survive a crash; the raw-frame batch loss window is bounded |
| Companion transfer | WorkManager or an app-scoped coroutine with a foreground-service notification (later) | resumable chunks | Background transfer limits not researched (LINUX_COMPANION §8) |

**`ProjectSession`** is the single-writer actor that owns the in-memory project state. All mutations are commands (`CaptureReading`, `ConfirmMeasurement`, `Associate`, `WaivePlanItem`, `AcceptAssumption`, ...) that produce ledger entries; state is a fold of the ledgers. UI and pipeline read immutable snapshots via `StateFlow`. This gives crash recovery, undo, and revision history for free (PROJECT_FORMAT §7).

### 6.2 Lifecycle

- **Scope hierarchy:** `AppScope` (process) holds `ProjectSessionHolder` and `InstrumentManager`; `ProjectSession` (one open project) holds the pipeline; `ViewfinderScope` (camera on screen) holds the frame source and perception provider. Activity recreation, rotation, fold/unfold and posture changes recreate only the UI, not the sessions. BLE links therefore survive a fold event. (PROPOSED; D-9 will tell what the camera session does.)
- **Camera and perception** open in `onStart`/`onResume`-equivalent of the viewfinder screen and close in `onPause`; no camera in the background (privacy principle). A fold or unfold closes and reopens the camera session, increments `worldEpoch`, and moves registration to REACQUIRE; annotations are in the object frame so they survive (SPATIAL_ANNOTATIONS §2.1).
- **BLE:** foreground service of type `connectedDevice` is started only while a measurement session is open and stopped on session end (BLUETOOTH_PROTOCOLS §5.3). Without a session the app holds no BLE link and no service. CDM presence observation is an optional enhancement, not the primary path.
- **Process death:** the ledgers and raw log are durable; on restart the session replays them, the "active plan item" is restored from the ledger, the board must be re-acquired (registration is runtime state, not persisted truth).
- **GrapheneOS toggles:** a Sensors-off state returns zeroed IMU data silently; `MarkerOnlyPerception` and `ArCoreSdkPerception` both run a zero-IMU detector and surface "Sensors permission is off". Network-off must not break anything in the core (LICENSING_AND_PRIVACY §7.4).

---

## 7. Camera, BLE and CV pipeline timing, and Bluetooth-to-pose alignment

### 7.1 Pipeline

```mermaid
flowchart LR
  subgraph Camera["Camera clock domain"]
    FS["FrameSource<br/>sensor timestamp t_c per frame"]
  end
  subgraph CV["CV workers"]
    DET["MarkerDetector<br/>ROI, subpixel corners, both IPPE solutions"]
    SOLVE["Pose solver<br/>LM over all corners, covariance, ambiguity ratio"]
  end
  subgraph FUSE["Fusion"]
    OFT["ObjectFrameTracker<br/>T_C_O at t_c"]
    PB["PoseBuffer<br/>2 s ring per source"]
  end
  subgraph BLE["BLE clock domain"]
    GATT["GATT callback<br/>stamp t_rx = elapsedRealtimeNanos"]
    LOG["RawFrameLog<br/>append before decode"]
    DEC["ProtocolDecoder"]
  end
  CAP["Capture rule + association<br/>pose at t_rx - L"]
  FS --> DET --> SOLVE --> OFT --> PB
  GATT --> LOG --> DEC --> CAP
  PB --> CAP
  CAP --> SES["ProjectSession<br/>Measurement + Association ledger entries"]
```

### 7.2 One clock

All timestamps used for alignment are `CLOCK_BOOTTIME` nanoseconds: `SystemClock.elapsedRealtimeNanos()` for BLE and HID, and the camera timestamp for frames. `ANDROID_XR` §8 (`TimeNs`, CLOCK_BOOTTIME) and `BLUETOOTH_PROTOCOLS` §7 (`monotonicNanos = elapsedRealtimeNanos`) already agree. Wall-clock time is stored alongside for display and audit only; it is never used for alignment. `CLOCK_BOOTTIME` keeps counting in deep sleep, unlike uptime, which is why it is chosen.

Camera frame timestamps are only on that clock when the camera reports a realtime timestamp source (`SENSOR_INFO_TIMESTAMP_SOURCE`, Camera2). On devices reporting UNKNOWN the offset to BOOTTIME must be estimated. I did not verify the Pixel 10 Pro Fold value or the ARCore frame-timestamp clock; this is a day-one check (open question O-4). If the camera clock is not BOOTTIME, `FrameSource` must publish `t_c` already converted, with the offset uncertainty stated.

### 7.3 Where the latency comes from

All values below are unmeasured (HYPOTHESIS); the structure is what matters.

| Interval | Meaning | Magnitude | How handled |
|---|---|---|---|
| `t_e` to instrument emit | user presses the data button; instrument samples and formats | unknown, instrument-specific | absorbed into latency `L` |
| emit to radio delivery | BLE connection interval and retransmits | tens of ms (BLUETOOTH_PROTOCOLS §8: "tens of milliseconds") | absorbed into `L` |
| delivery to `t_rx` | binder and handler scheduling before our first line runs | ms, variable; extra with a coroutine library | stamp as early as the transport allows. Kable adds a coroutine dispatch before our code sees data; whether that adds measurable jitter versus a raw `BluetoothGatt` callback is untested (spike item; why a raw implementation is kept) |
| exposure to pose publish | detection and solve latency | unmeasured; AprilTag at 12 MP on the Pixel not measured | does not corrupt alignment because poses carry the **exposure** timestamp `t_c`, not the publish time. It only delays the overlay |
| HID wedge | digits arrive serially over several ms; reading time is the terminator key's event time | coarser (millisecond event time; whether a nanosecond event time is available on the target API was not verified) | HID readings carry a lower timing-quality flag; spatial auto-association is disabled for them |

### 7.4 Alignment strategy (PROPOSED)

1. **Prefer a static window over a calibrated latency.** A reading is spatially bound to the pose at `t_rx`, but only after checking that nothing moved: over the window `[t_rx - W, t_rx]` (default `W = 500 ms`) the board pose must be steady (translation below a threshold, rotation below a threshold) and, at Level 4+, the caliper tag pose must be steady. If steady, the exact latency is irrelevant (`alignmentMethod = STATIC_WINDOW`). This is the same stable-reading plus static-tag rule INSTRUMENT_TRACKING §6 proposes for Level 6, and it improves ordinary capture quality even with no tracking.
2. **Else interpolate.** If the window is not static and a `TimingCalibration` (lag `L`, jitter) exists, interpolate the pose at `t_rx - L` (linear in translation, SLERP in rotation) and record `alignmentMethod = INTERPOLATED` plus the pose spread over `L +/- jitter`. Auto-association is disabled if the spread exceeds the association margin.
3. **Else record and defer.** With no calibration and motion, store `poseAtCapture = null`, `alignmentMethod = NONE`, and fall back to user confirmation of the association.
4. **Estimate `L` once per instrument and mount** with calibration experiment C6 (slide the jaws with a tag on the slider, cross-correlate vision-derived `s(t)` with the BLE `s(t)`, target resolution +/- 20 ms; CALIBRATION §6). Store as `TimingCalibration`.
5. **Always store the evidence:** `t_rx`, `L` used, window statistics (max translation and rotation inside the window), pose source and covariance, ambiguity ratio. Nothing is silently corrected.

For Levels 1-2 (the MVP) association is by the active plan item, not by pose, so none of this blocks the MVP; pose context is recorded when available.

### 7.5 Measurement acquisition sequence

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant I as Instrument
  participant T as Transport (drivers.android)
  participant L as RawFrameLog
  participant D as ProtocolDecoder
  participant P as AcquisitionPipeline
  participant PB as PoseBuffer / ObjectFrameTracker
  participant S as ProjectSession
  participant E as Estimator + Planner
  participant V as Viewfinder

  V->>U: Highlight next planned measurement (amber), show expected value and tolerance gate
  U->>I: Position jaws on feature, press data button
  I-->>T: BLE notify (or HID keys)
  T->>T: stamp t_rx = elapsedRealtimeNanos (first line in callback)
  T->>L: append RawFrame (flush)
  T->>D: frame
  D-->>P: Reading(value, unit, resolution, mode, kind=BUTTON)
  P->>P: capture rule: button event, or stable +/-1 count for 300 ms
  P->>PB: pose window query [t_rx - W, t_rx]
  PB-->>P: PoseEstimate(cov, source), window stats, alignment method
  P->>P: association: active plan item, plausibility gate vs h(theta_hat) +/- k sigma
  alt reading within gate and association unambiguous
    P->>S: CaptureReading(auto-accept policy applies)
  else outside gate, HID wedge, ambiguous, or first reading
    P->>V: ask user to confirm / reassign / reject
    U->>V: confirm
    V->>S: ConfirmMeasurement
  end
  S->>S: append ledger entries (Measurement, Association), fsync
  S->>E: new readings revision
  E->>E: weighted NLS, rank, redundancy, chi-square, replan
  E-->>S: ModelState + new PlannedMeasurement list
  S-->>V: StateFlow update: green dimension, new amber, DOF, status
  V->>U: audible/haptic confirmation, next instruction
```

---

## 8. Guided viewfinder state machine

The guided flow is one state machine for the session. Registration state (board seen or not) and instrument link state are orthogonal inputs that gate transitions; they are modelled as guards, not as extra states, to keep the diagram readable. Manual mode (no recognition, no instrument tracking, even no camera) is a first-class branch, as the brief requires (§4, last paragraph).

```mermaid
stateDiagram-v2
  [*] --> ProjectOpen
  ProjectOpen --> ChooseObject: new or resume
  ChooseObject --> ChooseTemplate: user picks part type (or recogniser proposes, user confirms)
  ChooseTemplate --> Register: template instance created, discrete choices stored as ASSUMED
  Register --> ConfirmDatum: board REGISTERED, or manual 3-point registration, or no-camera checklist
  ConfirmDatum --> Guiding: datum frame A,B,C confirmed (breaks hole symmetry)

  state Guiding {
    [*] --> ShowNext
    ShowNext --> AwaitReading: next plan item highlighted
    AwaitReading --> ReadingReceived: instrument reading, or manual entry
    ReadingReceived --> Confirm: policy requires user confirmation
    ReadingReceived --> Applied: auto-accept policy and inside plausibility gate
    Confirm --> Applied: confirmed
    Confirm --> AwaitReading: rejected, retake
    Applied --> ShowNext: model updated, replanned, still open items
    Applied --> Conflict: residual test fails
    Conflict --> AwaitReading: disambiguating retake proposed
    Conflict --> Waived: user overrides with reason
    Waived --> ShowNext
    Applied --> Determined: DOF 0, no open required items
  }

  Guiding --> Review: user ends, or model Determined
  Review --> Guiding: add checks or relax an assumption
  Review --> Verified: redundancy and assumption tests pass
  Verified --> Export
  Review --> Export: export as determined-unverified (labelled)
  Export --> [*]
  Guiding --> Register: OBJECT_MOVED or tracking REACQUIRE needs re-registration
```

Status shown to the user is exactly the planner's four-way status: UNDER-CONSTRAINED, DETERMINED-UNVERIFIED, VERIFIED, INCONSISTENT (MEASUREMENT_PLANNER §4). "Determined" never means "verified" and the UI never uses the word "done" for DOF 0 without checks.

---

## 9. Measurement-planning feedback loop

```mermaid
flowchart TD
  A["New reading, user edit, assumption toggle, datum change"] --> B["Associate reading with technique and feature<br/>(Association ledger)"]
  B --> C["Estimator: weighted NLS + Huber<br/>theta_hat, covariance"]
  C --> D["Analyzer: rank, null space, determinacy,<br/>redundancy numbers, chi-square"]
  D --> F["Classify each parameter:<br/>ESTIMATED / MEASURED / INFERRED / ASSUMED"]
  D --> G{"Consistent?"}
  G -- no --> H["Flag suspects (leave-one-out),<br/>propose disambiguating retake or relax assumption"]
  G -- yes --> I["Generate candidates for open features<br/>(jaw-contact feasibility filter)"]
  F --> I
  I --> J["Score: rank gain, info gain, goal gain,<br/>interpretability, effort, hysteresis"]
  J --> K["Order, dependency DAG, alternatives"]
  K --> L["PlannedMeasurement list + ModelState"]
  H --> L
  L --> M["ProjectSession: persist plan decisions,<br/>snapshot plan on confirm"]
  M --> N["Viewfinder: next measurement (amber),<br/>DOF, accuracy class gap, status"]
  N --> O["User measures / confirms / overrides"]
  O --> A
```

Architectural consequences: the loop lives inside `ProjectSession` and calls `engine:planner`; the engine is a pure function `(TemplateInstance, readings, assumptions, priors, options) -> (ModelState, plan)`, so the same loop runs in a JVM unit test and on the phone. "Determined" and rank come from readings plus assumptions only, never from the visual prior (MEASUREMENT_PLANNER §4).

---

## 10. Constraint graph example

The constraint graph for the 2x2-hole plate under the regular-grid, equal-diameter and axis-aligned assumptions. Parameters are the 8 template parameters; readings are the 8 minimal techniques plus one closure check. Classes follow the planner's provenance rule. Derived dimensions (`ex`, `sx`) are INFERRED because no single reading equals them; the three assumptions are ASSUMED until tested. (Structure from CONSTRAINT_ENGINE §6; numbers not shown because every sigma in wave 1 is a placeholder.)

```mermaid
flowchart LR
  subgraph readings["Readings (Association ledger)"]
    rL["R1 outside L"]
    rW["R2 outside W"]
    rT["R3 outside T"]
    rd["R4 inside d"]
    rex["R5 ligament ex - d/2"]
    rsx["R6 ligament sx - d"]
    rey["R7 ligament ey - d/2"]
    rsy["R8 ligament sy - d"]
    rchk["R9 CHECK: L - ex - sx - d/2"]
  end
  subgraph params["Parameters theta"]
    L["L"]
    W["W"]
    T["T"]
    d["d"]
    ex["ex"]
    sx["sx"]
    ey["ey"]
    sy["sy"]
  end
  subgraph assume["Assumptions (ASSUMED until tested)"]
    a1["equal diameter"]
    a2["regular grid"]
    a3["axis aligned"]
  end
  rL --- L
  rW --- W
  rT --- T
  rd --- d
  rex --- ex
  rex --- d
  rsx --- sx
  rsx --- d
  rey --- ey
  rey --- d
  rsy --- sy
  rsy --- d
  rchk --- L
  rchk --- ex
  rchk --- sx
  rchk --- d
  a1 -. "tied" .- d
  a2 -. "tied" .- sx
  a2 -. "tied" .- sy
  a3 -. "test: angle gauge" .- ex
  classDef measured fill:#cfe8cf,stroke:#2d7a2d
  classDef inferred fill:#cfdcf2,stroke:#2d4f9a
  classDef assumed fill:#f2e6cf,stroke:#9a7a2d,stroke-dasharray: 4 3
  classDef check fill:#eeeeee,stroke:#666,stroke-dasharray: 2 2
  class L,W,T,d measured
  class ex,sx,ey,sy inferred
  class a1,a2,a3 assumed
  class rchk check
```

Reading: green parameters are MEASURED (a reading equals them), blue are INFERRED (determined by readings but never read directly), the dashed amber nodes are assumptions, and `R9` is the closure check with no parameter of its own: it is the over-determined part, which is exactly what upgrades "determined" to "verified".

---

## 11. Reconstruction data flow

```mermaid
flowchart TB
  subgraph capture["Capture on phone"]
    ph["Board photos (12 MP stills, locked AF)<br/>CaptureResult metadata"]
    cal["Camera calibration<br/>(ChArUco, L1) + board scale (caliper-verified, L5)"]
    rd["Caliper readings + raw frames (authoritative)"]
    dp["ARCore raw depth + poses (arcore flavour, optional)<br/>COARSE PRIOR ONLY"]
  end
  subgraph device["On-device estimation (KMP)"]
    v2d["2D route: calibrated near-orthographic photo<br/>outline, hole ellipses -> ESTIMATED proposals (basis, sigma)"]
    prior["Depth route: planes, extent, coverage hints<br/>ESTIMATED, cm-level, never a measurement"]
    est["Estimator<br/>soft constraints: priors + readings + assumptions<br/>theta_hat, covariance"]
    ir["ModelIR<br/>template + parameters + sigma + class per parameter"]
  end
  subgraph out["Outputs"]
    ex1["On-device exports: scripts, DXF/SVG, STL, 3MF"]
    bundle["Companion job bundle (features + readings, not images, for CAD jobs)"]
  end
  subgraph comp["Companion (optional)"]
    sfm["sfm_sparse / mvs_dense (COLMAP)"]
    sca["scale_align: uses readings + board"]
    pf["primitive_fit"]
    cad["cad_generate: STEP, FCStd"]
  end
  ph --> v2d
  cal --> v2d
  dp --> prior
  v2d --> est
  prior --> est
  rd --> est
  est --> ir --> ex1
  ir --> bundle --> cad
  ph -. "photos for SfM (Final tier)" .-> sfm --> sca
  rd --> sca --> pf
  pf -- "derived primitives: ESTIMATED / INFERRED, produced_by job id" --> est
  cad -- "derived artefacts (STEP, FCStd)" --> out
```

Rules encoded in the diagram: readings are authoritative and enter the estimator directly; vision and depth enter only as ESTIMATED priors with stated sigma; companion results come back as derived artefacts with `produced_by`, never overwriting a measurement; whether the 2D route can supply values (not just proposals) depends on experiment (a) in FEATURE_RECOGNITION §3 (U4). Soft constraints during estimation, hard constraints only at export (MEASUREMENT_FUSION §4).

---

## 12. Bluetooth driver architecture

```mermaid
flowchart TB
  subgraph UI["feature:instruments"]
    add["Add instrument flow"]
    insp["GATT / HID inspector<br/>raw adverts, services, byte-diff view, recorder, replay, profile draft"]
  end
  subgraph DA["drivers:android (AND, AGPL)"]
    dm["DiscoveryManager<br/>scan with registry filters + HID inventory + optional CDM"]
    cs["ConnectionSupervisor<br/>slots, backoff, autoConnect fallback, FGS only in session"]
    ble["BleGattTransport<br/>Kable behind interface; raw BluetoothGatt reference"]
    hid["HidKeySink<br/>foreground activity, InputDevice filter, terminator or 400 ms"]
  end
  subgraph KMP["drivers:api + drivers:decoders (KMP, pure)"]
    reg["DriverRegistry<br/>matchers + GATT fingerprint confirm + InstrumentProfile"]
    tr["Transport interface<br/>BLE_GATT, BLE_HID_KEYS, RFCOMM, USB_SERIAL, REPLAY, SIMULATED"]
    dec["ProtocolDecoder families"]
    cap["Capabilities<br/>LengthSource, AngleSource, LiveStream, ButtonCapture, RemoteTrigger, Zeroable, UnitControl, BatteryReporting, CalibrationInfoSource"]
    ins["Instrument"]
  end
  subgraph FAM["Decoder families (ADR-0007)"]
    f1["F1 HID wedge<br/>hid.wedge/1, always user-confirmed"]
    f2["F2 Vendor GATT<br/>sylvac.sds-sms/1, bosch.glm-mt/1 (later)"]
    f3["F3 ESP32 open profile<br/>wired Digimatic or 24-bit scale, mirrors Sylvac SDS"]
  end
  subgraph TEST["testing:simulator"]
    rp["ReplayTransport"]
    sim["SimulatedTransport"]
    gold["Golden frames: A0 06 3A 01 -> 20.58 mm"]
  end
  raw[("RawFrameLog<br/>append-only, before decode")]
  pipe["AcquisitionPipeline"]

  add --> dm --> reg --> cs
  cs --> ble
  cs --> hid
  ble --> tr
  hid --> tr
  tr --> raw
  tr --> dec
  raw --> dec
  dec --> f1
  dec --> f2
  dec --> f3
  dec --> ins --> cap --> pipe
  insp --> tr
  insp --> raw
  rp --> tr
  sim --> tr
  gold --> dec
```

Principles carried over from BLUETOOTH_PROTOCOLS §7: transport knows nothing about instruments; decoders are pure, deterministic and replayable on a Linux CI box with no Bluetooth; the UI consumes capabilities, not instrument classes; unparseable data becomes a `Diagnostic` event and stays in the raw log; the decoder id and version are stored with every reading so a decoder fix can re-decode history.

---

## 13. Storage: Room, SQLite or filesystem

### 13.1 Requirements the choice must meet

From brief §17 and the wave-1 docs: portable, versioned, self-describing project; original readings and raw frames immutable and append-only; revision history; large immutable blobs (photos, depth, meshes); content-hash manifest shared with the companion; readable by a Python service and by humans; diffable; crash-safe on a phone; small data volumes for the structured part (tens to hundreds of measurements per project, tens of thousands of raw lines at most); optional passphrase-encrypted export bundles.

### 13.2 Comparison

| Criterion | Room (SQLite, Android) | Plain SQLite file (e.g. single `.db` per project) | Filesystem (JSON, JSONL ledgers, blobs) |
|---|---|---|---|
| Portability to Linux/Python companion | Room is Android-centric; a Python reader needs the SQLite schema and to bypass Room. Room's multiplatform support exists in some form, but I did not verify its current targets (UNVERIFIED) | Good (SQLite everywhere) | Best: any language reads JSON |
| Append-only raw logs and hash chain | Possible with insert-only tables; immutability by convention only | Same | Natural: append to a file, hash lines, seal segments |
| Large blobs (12 MP photos) | Poor in-DB for content-addressed sync; files outside DB needed anyway | Same problem | Natural: files addressed by hash in the manifest |
| Content-hash manifest and companion diff | Needs an export step to produce a manifest | Needs an export step | The manifest is the format (LINUX_COMPANION §8) |
| Human diff and git-friendliness | None | None | Good for JSON; JSONL lines diff cleanly |
| Transactions across entities | Excellent | Excellent | None natively: emulate with single-writer actor + append-only ledgers + atomic rename for snapshots |
| Query power (UI lists, search) | Excellent, Flow integration | Excellent | In-memory after load; fine at these sizes (HYPOTHESIS: tens to hundreds of records) |
| Schema migration | Room migrations, well supported | Hand-written | Hand-written pure functions over JSON trees (PROJECT_FORMAT §5) |
| Crash safety | Excellent (WAL) | Excellent | Good if disciplined: fsync on commit, torn-last-line recovery, atomic rename |
| Dependencies and F-Droid | AndroidX; fine | Platform `android.database.sqlite` | None |
| Encryption of exports | SQLCipher adds a native dependency | same | Per-file or bundle AEAD with `javax.crypto` / Argon2id KDF (HYPOTHESIS, LICENSING_AND_PRIVACY §7.5) |
| KMP domain modules | Persistence would need a KMP-friendly abstraction anyway | same | Okio-based, KMP-friendly |

### 13.3 Recommendation (PROPOSED, ADR-0010)

1. **The filesystem project directory is canonical:** JSON manifest, append-only JSONL ledgers (measurements, associations, features, assumptions, plan decisions, annotations), JSONL raw-frame logs, immutable content-hashed blobs, immutable derived snapshots. It is exactly what the companion syncs, what a Python tool reads, and what a user can inspect.
2. **No Room in the first versions.** Structured project data is small enough to load into memory and hold as a fold of the ledgers inside `ProjectSession`. This keeps `:project` a pure KMP module and removes a second source of truth.
3. **Room (or plain SQLite) is allowed later only as a rebuildable cache,** never as a store of record: a project index for the project list and cross-project search, built from manifests. Trigger: measured list latency or search requirement (for example more than about 100 projects or a cross-project query feature), not before.
4. **Single writer, durable commits:** `fsync` after each measurement commit; atomic temp-file-plus-rename for manifest and snapshots; torn last JSONL line is ignored and reported on open.
5. **Reversal condition:** if multi-entity transactional updates or query load make the ledger-fold approach slow or error-prone in practice (Phase 2 measurement), switch the working store to SQLite *inside* the same directory, keep ledgers as the exported canonical form, and keep the format unchanged.

---

## 14. Native-code policy

Principle (brief §17, SYNTHESIS §6.9): Kotlin by default; native code only where performance or interoperability is proven to require it, behind an interface, in one module.

| Case | Policy | Evidence |
|---|---|---|
| OpenCV (ArUco/AprilTag dictionaries, PnP, ChArUco, `calibrateCamera`, contour and ellipse fitting) | **Allowed, `:cv:opencv` only.** Apache-2.0. Build source and pinned version recorded. Whether to consume an official prebuilt Android SDK or build from source for F-Droid reproducibility is open (O-6) | INSTRUMENT_TRACKING §8 (packaging OPEN); LICENSING_AND_PRIVACY §3.6 |
| AprilTag C library (BSD-2) | **Conditional.** Only if Exp 13 shows OpenCV's ArUco corners (default refinement) are too noisy and OpenCV's AprilTag-dictionary path with subpixel refinement does not fix it. Behind `MarkerDetector`; no maintained Android port found | INSTRUMENT_TRACKING §1, §8 |
| ARCore, Filament | Native inside their AARs; not our code; `arcore` flavour and optional preview only | ANDROID_XR §5 |
| Solvers (libslvs, planegcs), OCCT | **Not on device in the MVP.** Test oracles on Linux and companion-only tools | CONSTRAINT_ENGINE §8; CAD_INTEGRATION §8 |
| Estimator, planner, fitting, tessellation, writers | **Kotlin.** Reversible: if Exp 9/10 show unfixable rank-decision problems (U6), the fallback is a Rust core via UniFFI. That requires an ADR with benchmark evidence | MEASUREMENT_PLANNER §12, Exp 9 go/no-go |
| Image decode, DXF, 3MF zip | Kotlin/Java platform APIs | CAD_INTEGRATION §5-7 |

Rules for any native module: 16 KB page-aligned `.so` files (NDK r28+ aligns by default; enforcement date differs between Google pages, so treat it as required now; CI must verify alignment of every shipped `.so`, including prebuilt third-party ones); `arm64-v8a` first; no native code on the UI thread; JNI surface small and typed; every native dependency is listed with licence, version, source and build recipe in the SBOM (LICENSING_AND_PRIVACY §8); native crashes must not lose data (the raw log is flushed independently of the CV thread); no native code in any KMP module.

---

## 15. Android-to-Linux flow

```mermaid
sequenceDiagram
  autonumber
  participant P as Phone: ProjectSession
  participant X as project (manifest)
  participant C as companion:client (C1)
  participant S as Companion API (FastAPI, Podman)
  participant W as Workers (CadQuery, build123d, FreeCAD, COLMAP)

  Note over P,S: C0 (no network): export bundle -> run CLI -> import result bundle
  P->>X: seal ledgers, write manifest + manifest.sha256
  X-->>P: manifest_hash
  Note over C,S: C1 (LAN or tailnet, after QR pairing + mTLS)
  P->>C: submit job (type, params, manifest_hash)
  C->>S: POST /v1/projects/{pid}/manifest:diff
  S-->>C: missing blob hashes
  C->>S: resumable upload of missing blobs
  C->>S: POST /v1/jobs
  S->>W: claim job, start container
  W-->>S: stage events
  S-->>C: SSE: stage, progress, done
  C->>S: GET artifacts (by hash, Range)
  C->>X: write derived/<job_id>/ layer with produced_by
  X-->>P: new derived layer; readings untouched
  Note over P: phone is source of truth; stale jobs detected by manifest_hash vs ledger heads
```

Key points (LINUX_COMPANION §3, §8, §12): `cad_generate` takes the declarative model JSON (kilobytes) and instantiates trusted server-side templates, so no script execution and almost no upload; heavy jobs upload only missing blobs; derived results are a new layer with `produced_by` (tool, version, container digest, params), so there is no bidirectional merge. Android 17 gating of local-network access applies only to the C1 client.

---

## 16. Development dependency graphs

### 16.1 Module dependency graph (compile-time)

```mermaid
flowchart BT
  model["core:model"]
  num["core:numerics"]
  cons["engine:constraints"]
  plan["engine:planner"]
  drva["drivers:api"]
  drvd["drivers:decoders"]
  trk["tracking"]
  cal["calibration"]
  geo["geometry"]
  rec["recognition"]
  expt["export"]
  recon["reconstruction"]
  proj["project"]
  scn["viewfinder:scene"]
  pa["perception:api"]
  cam["camera:camerax"]
  pm["perception:markeronly"]
  pc["perception:arcore"]
  cv["cv:opencv"]
  drvand["drivers:android"]
  scan["scan"]
  pand["project:android"]
  vfc["viewfinder:compose"]
  feat["feature:*"]
  app["app"]
  num --> model
  cons --> num
  plan --> cons
  drva --> model
  drvd --> drva
  trk --> num
  cal --> num
  geo --> num
  rec --> geo
  expt --> cons
  expt --> geo
  recon --> geo
  proj --> model
  scn --> model
  pa --> model
  cam --> pa
  pm --> cam
  pm --> trk
  pc --> pa
  cv --> pa
  cv --> trk
  drvand --> drvd
  scan --> pa
  scan --> proj
  pand --> proj
  vfc --> scn
  sess["session"]
  sess --> plan
  sess --> drva
  sess --> trk
  sess --> proj
  feat --> vfc
  feat --> sess
  app --> feat
  app --> pm
  app --> pc
  app --> cv
  app --> drvand
  app --> pand
  app --> scan
  trk --> model
  cal --> model
  geo --> model
  cons --> model
```

(`model` is the sink; arrows point at what is depended on.)

### 16.2 Build and decision order (what gates what)

```mermaid
flowchart LR
  E1["Exp 1-3: Sylvac + HID on Pixel/GrapheneOS"] --> P1["Phase 1: core:model, drivers, project, CSV/JSON"]
  E0["Exp 0: board design + camera calibration (C1, C2, C4)"] --> P2
  E9["Exp 9-10: planner + sufficiency (JVM only)"] --> P2["Phase 2: camera, board tracking, planner, guided viewfinder, scripts/DXF/STL/3MF"]
  P1 --> P2
  U1["G-1..G-5: ARCore on GrapheneOS; D-1/D-2 shared camera"] --> AR["arcore flavour decision"]
  P2 --> AR
  E13["Exp 13: tag jitter (2-4 day spike)"] --> L4["Levels 4-6 go/no-go"]
  P2 --> C0["Companion C0: cad_generate via files"]
  E12["Exp 12: export cross-validation"] --> C0
  C0 --> C1["Companion C1: LAN service"]
  P2 --> P5["Phase 5: scan + constrained reconstruction"]
  AR --> P5
  C1 --> P6["Phase 6: STEP/FCStd, MVS"]
  L4 --> P7["Phase 7: tracked instruments"]
```

---

## 17. Testing architecture (what the structure buys)

- **Domain on the JVM, no device:** decoders from golden frames (`A0 06 3A 01` with exponent -9 gives 20.58 mm; the other vectors in BLUETOOTH_PROTOCOLS §7), estimator and planner from synthetic templates (Exp 9/10 success criteria), exporters compared to analytic volume and bounding box (Exp 12), project format round-trips and migrations from golden projects.
- **Oracles on Linux:** NumPy SVD, libslvs and ezpz verify rank and DOF on the sketchable cases (MEASUREMENT_PLANNER Exp 9 criterion b). They live in `oracles/`, never in the app.
- **Simulation:** `SimulatedTransport` and `ReplayTransport` drive the UI without a caliper; `testing:simulator` also feeds synthetic `MarkerDetection` streams to `tracking`.
- **Device tests only for adapters:** BLE, HID key delivery, camera, ARCore, fold behaviour, thermal (D-8). The verification list in ANDROID_XR §9 and the experiments in INSTRUMENT_TRACKING §9 are the plan.
- **Simulated data is labelled:** any reading with `captureMethod = SIMULATED` marks the project `synthetic` and cannot be exported as a measurement set without that label (DATA_MODEL invariant).

---

## 18. Degradation matrix (useful without X)

| Missing | What still works | Mechanism |
|---|---|---|
| ARCore / Google services | Everything in the MVP | `MarkerOnlyPerception`; annotations are in the board frame already |
| Board visible or registered | Checklist over a photo or schematic, same status/DOF logic | planner has no AR dependency (MEASUREMENT_PLANNER §11); manual 3-point registration optional |
| Camera permission | Manual entry plus schematic checklist | `MANUAL_ENTRY` source, flagged lower trust |
| BLE caliper | Manual entry | same |
| GATT-capable caliper (HID only) | Capture via key sink, always user-confirmed | family F1 |
| Camera calibration (intrinsics) | Factory intrinsics as prior, with a visible accuracy warning, if C2 shows them adequate | CALIBRATION §2.2 (C2 unverified) |
| Companion | Everything except STEP/FCStd and dense reconstruction | derived layers only (LINUX_COMPANION §1) |
| Instrument tracking (Levels 4-6) | Guided and confirmed capture (Levels 1-2) | brief §13, §22; INSTRUMENT_TRACKING §7 |
| Sensors toggle (GrapheneOS) | Marker-only registration and capture; IMU bridging disabled with a message | zero-IMU detector |
| Network toggle | Whole core (no network use) | LICENSING_AND_PRIVACY §7.4 |

---

## Recommendations

1. Adopt the module layout in §4 and create modules lazily; start Phase 1 with `core:model`, `core:numerics`, `drivers:*`, `project`, `testing:*`, `feature:instruments`, `app`.
2. Enforce the dependency rules in §5.1 from the first commit with Gradle checks (no `android.`/`java.` in KMP commonMain; `foss` classpath deny-list; native isolation; licence direction). Rules that are not mechanical will erode.
3. Make `MarkerOnlyPerception` the reference implementation, keep all CI and acceptance tests on it, and treat `ArCoreSdkPerception` as an optional provider that must pass D-1/D-2 and G-1..G-5 to be shipped.
4. Put `FrameSource` into `SpatialPerception` (or alongside it) so exactly one component owns the camera per session; fix the ANDROID_XR sketch accordingly (see DATA_MODEL inconsistency X-9).
5. Use a single `CLOCK_BOOTTIME` domain; verify the camera timestamp source on the Pixel on day one (O-4); implement the static-window capture rule before any latency calibration.
6. Make the filesystem project directory the store of record (ADR-0010); defer Room to a rebuildable index if and when a measured need appears.
7. Keep CI-verified 16 KB alignment of every `.so` and an OpenCV build recipe that F-Droid can reproduce; decide prebuilt-versus-source before Phase 2 (O-6).
8. Run Exp 9/10 on the JVM first (no device needed). It is the cheapest test of the architecture's biggest bet (own KMP estimator, U6).
9. Keep the companion at C0 until a user-value test shows STEP/FCStd or dense reconstruction is wanted (LINUX_COMPANION §12 go/no-go).

## Open questions / unverified

- **O-1** Whether Kotlin `commonMain` numerics (rank tolerance with mixed units) is adequate: untested (U6). Fallback is Rust via UniFFI.
- **O-2** Whether Kable exposes everything the inspector needs (raw descriptor reads, service-changed handling, per-op timeouts) and whether it adds timestamp jitter versus raw `BluetoothGatt`: not read, spike needed.
- **O-3** Whether ARCore Shared Camera can deliver a >= 1080p YUV stream alongside tracking on the Pixel 10 Pro Fold (D-1/D-2), and whether ARCore works at all on GrapheneOS Pixel 10 (G-1..G-5). These decide whether the `arcore` flavour is real.
- **O-4** Camera and ARCore frame timestamp clocks versus `CLOCK_BOOTTIME` on the Pixel; the HID event-time resolution on the target API.
- **O-5** Real BLE notify latency and jitter for Sylvac and for the cheap calipers; whether the static-window rule is enough in practice (C6 untested).
- **O-6** OpenCV on Android: Maven coordinates, whether an official prebuilt satisfies F-Droid build-from-source, and 16 KB alignment of its `.so` files (INSTRUMENT_TRACKING §8 lists packaging as OPEN).
- **O-7** Room's current multiplatform target support (not checked); irrelevant to the recommendation unless the index cache is built.
- **O-8** Whether `jvm()`-only KMP libraries are consumed cleanly by the Android app with the current Android Gradle plugin and Kotlin version: standard practice, but not verified in this phase; check in the first build.
- **O-9** Background transfer behaviour (WorkManager, foreground-service type limits, Doze) for the companion client: not researched (LINUX_COMPANION §8).
- **O-10** Thermal and CPU headroom for camera + 12 MP detection + estimator + BLE on the Pixel (D-8): unmeasured. The thread budget in §6.1 is a design, not a measurement.
- **O-11** Dependency injection choice (manual versus Hilt versus Koin): deliberately left to a spike; the rules in §5 do not depend on it.
- **O-12** Legal status of the `arcore` APK as an AGPL combination (needs a lawyer; U7).

## Wave-2 challenges

Disagreements between the wave-1 evidence and `SYNTHESIS.md` §6, or places where the synthesis is silent where the evidence is not. None changes the product thesis. Each lists the evidence and a proposed amendment to the baseline.

**W2-1. Four provenance classes are necessary but not sufficient (SYNTHESIS §6.2).** The wave-1 docs use four incompatible vocabularies for "where did this value come from" (BLUETOOTH_PROTOCOLS §8: INSTRUMENT_READING, MANUAL_ENTRY, VISUAL_ESTIMATE, INFERRED, USER_ASSUMPTION; MEASUREMENT_PLANNER §4: ESTIMATED, MEASURED, INFERRED, ASSUMED; SPATIAL_ANNOTATIONS §8: adds PENDING; FEATURE_RECOGNITION §5: lower-case variants) and three lifecycle vocabularies (Confirmation, PlanItem status, feature lifecycle). A value class alone cannot say that a MEASURED value was typed by hand, nor that it is unconfirmed, nor that the model is "determined but unverified". Amendment: keep the four classes as the value-class axis exactly as SYNTHESIS says, but make `source`, `confirmation` and model status separate axes (DATA_MODEL §3).

**W2-2. Board-first adds a camera-calibration flow to the MVP that SYNTHESIS does not count (SYNTHESIS §6.1, §6.8).** Registering the board and producing 0.05-0.15 mm in-plane vision proposals needs known intrinsics. CALIBRATION §2.2 specifies a ChArUco calibration of at least 30 views with RMS under 0.5 px, with OIS and AF locked, per stream configuration; factory `LENS_INTRINSIC_CALIBRATION` is optional and unverified on this phone (C2). Unless C2 shows factory intrinsics within about 0.5 percent, the MVP includes a calibrate-your-camera workflow, which is a real UX and testing cost. Amendment: add `feature:calibrate` and the board-scale verification step (caliper-measured square pitch) to the MVP scope explicitly; MVP vision output stays at "proposals" until Experiment (a) of FEATURE_RECOGNITION §3 passes.

**W2-3. "KMP" should start as JVM-only (SYNTHESIS §6.3, §6.9).** The only Linux consumer of the planner named in the evidence is a JVM jar run as a subprocess (LINUX_COMPANION §11); the companion is Python and consumes plan JSON. Kotlin/Native numerics are described as less mature (MEASUREMENT_PLANNER §12). A `jvm()`-only KMP module gives Android and Linux sharing with no Native target to maintain. Amendment: keep the KMP discipline (pure `commonMain`, no `java.*`; this also rules out `BigDecimal` as BLUETOOTH_PROTOCOLS §8 uses it) but ship only the `jvm` target until a concrete non-JVM consumer exists.

**W2-4. `foss` is the reference flavour, not the degraded one (SYNTHESIS §6.5, ARCore "optional").** The unresolved items all point against making ARCore the tested path: ARCore may not coexist with a >= 1080p stream (D-1/D-2), is unproven on GrapheneOS Pixel 10 (G-1..G-5), cannot ship on F-Droid, and the CPU image at 640x480 gives about 2.5 mm tag error versus about 0.4 mm at 12 MP (INSTRUMENT_TRACKING §4.2). Amendment: state in the baseline that all acceptance tests target `MarkerOnlyPerception`, and that ARCore is admitted only if it improves board-dropout bridging by a measured margin.

**W2-5. The flavour split does not remove the ARCore licence question for the `arcore` APK (SYNTHESIS §6.5).** The split keeps the AAR out of `foss` and F-Droid, but the `arcore` release APK still combines AGPL code with the proprietary AAR. The section 7 permission is therefore needed for that APK regardless; LICENSING_AND_PRIVACY labels its sufficiency HYPOTHESIS and its System-Libraries analysis as needing a lawyer. Amendment: record "legal review before the first `arcore` binary release" as a gate, and keep `foss` as the only artefact promised until then.

**W2-6. "Prebuilt OpenCV" (SYNTHESIS §6.9) conflicts with F-Droid and with 16 KB alignment evidence.** INSTRUMENT_TRACKING §8 lists OpenCV's Android packaging and Maven coordinates as OPEN; F-Droid policy is build-from-source with FLOSS tooling (LICENSING_AND_PRIVACY §3.6); a prebuilt `.so` must also be 16 KB aligned (CONSTRAINT_ENGINE §8, [S37]). Amendment: "native code only for OpenCV" becomes "OpenCV via a pinned, source-built or verified AAR with a CI alignment check; an AprilTag C build only if Exp 13 requires it".

**W2-7. SYNTHESIS is silent on storage and on timing; the evidence is not (SYNTHESIS §6).** The brief asks for Room versus SQLite versus filesystem (§17). The wave-1 docs already commit to an append-only raw log (BLUETOOTH_PROTOCOLS §7, "SQLite table or length-prefixed binary"), to a content-addressed manifest (LINUX_COMPANION §8), to a `project.mtl` zip name that collides with the Wavefront OBJ material extension, and to `poseTimeOffsetMs` without defining the clock. Amendment: add storage (ADR-0010) and the single-clock, static-window alignment rule (ARCHITECTURE §7) to the baseline.

**W2-8. The on-device CAD export is less de-risked than SYNTHESIS §6.6 implies.** STL/3MF on device need a polygon-with-holes triangulator that is "PLAUSIBLE, not prototyped" (CAD_INTEGRATION §6) and Snapmaker Orca import of an on-device 3MF is unverified (U9). Scripts and DXF are low-risk; meshes are not yet. Amendment: baseline says scripts, SVG and DXF are the Phase 2 commitment; STL/3MF on device are a Phase 2 goal gated by Experiment 12 criteria (1)-(3), with a companion STL fallback.

**W2-9. The companion should be gated on a value test, not scheduled (SYNTHESIS §6.7).** LINUX_COMPANION §12 itself sets a go/no-go (STEP/FCStd judged necessary, or dense reconstruction measurably helps), while CAD_INTEGRATION §7 notes that Orca imports STL/3MF/STEP and that STEP is not needed for printing. Amendment: C0 is built when a user-value test shows STEP/FCStd matters; otherwise stop at on-device scripts.

**W2-10. "Three driver families" is a transport statement plus a dialect statement (SYNTHESIS §6.4).** HID wedge is a transport; vendor GATT and the ESP32 profile are both GATT dialects, and wired Digimatic and 24-bit scales reach the phone only through the ESP32 adapter (BLUETOOTH_PROTOCOLS §3, HARDWARE_COMPATIBILITY). The Bosch GLM laser is a fourth GATT dialect with demonstrated frames. Amendment: keep three families as the planning unit but define them by acquisition semantics (F1 HID wedge, F2 vendor GATT with per-vendor decoders, F3 our open profile) and let `Transport` kinds RFCOMM and USB_SERIAL exist for future ones (ADR-0007).
