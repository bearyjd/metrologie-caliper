# UX workflows (Wave 2: UX synthesis)

Date: 2026-12-06. End-to-end flows for the guided viewfinder, the nine application modes of brief §16 evaluated against a unified guided workflow, and the recalibration budget. Companions: `VIEWFINDER_UX.md` (screens, visual language, degradation ladder), `GUIDED_METROLOGY.md` (guidance computation, capture and association rules).

**Method and limits.** Synthesis of wave-1 documents only. No new web research, no prototype, no user test, nothing run on a Pixel. Source documents are cited by file and section. Labels follow `workstreams/_RULES.md` (VERIFIED, DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE). Flow timings and thresholds below are proposals (HYPOTHESIS) unless a source is cited. Decisions D1-D9 are the nine items of `SYNTHESIS.md` §6 (D1 board-first and ARCore-optional, D2 caliper-authoritative with four provenance classes, D3 template planner and determined-vs-verified, D4 three driver families, D5 `foss`/`arcore` flavours, D6 CAD export by code generation, D7 optional companion, D8 tracking ladder, D9 Kotlin with KMP common module).

---

## 1. Design principles for the flows

1. **Useful before calibrated.** A user with a caliper and no board must be able to measure on the first run. Spatial layers are *enabled* by setup; they are not a gate (brief §4: "immediate useful functionality even when automatic recognition or instrument tracking is unavailable").
2. **Instrument first, then board.** The board scale is verified *with the caliper* (`CALIBRATION.md` §5.3), so the instrument must work before spatial setup.
3. **One workflow, several surfaces.** Capture, planning, association and export are one loop. The viewfinder, the checklist and the schematic are surfaces over the same planner state (D3).
4. **Nothing is lost on degradation.** Provenance, planner state and raw frames survive every fall-down (`VIEWFINDER_UX.md` §13).
5. **Append-only corrections.** Edits create new revisions. Readings are never deleted (`BLUETOOTH_PROTOCOLS.md` §8).
6. **No network needed** (D7). Every flow here runs offline. The companion only appears in export.

---

## 2. First run and calibration

### 2.1 State machine

```mermaid
stateDiagram-v2
  [*] --> Welcome
  Welcome --> Permissions: continue
  Permissions --> CapabilityProbe: BLE and (optional) camera decided
  CapabilityProbe --> InstrumentSetup: always
  InstrumentSetup --> InstrumentCheck: instrument connected or chosen
  InstrumentSetup --> ManualReady: "no instrument yet"
  InstrumentCheck --> SpatialChoice: zero + unit verified
  SpatialChoice --> BoardSetup: "set up board guidance now"
  SpatialChoice --> ReadyBasic: "later" (checklist and photo only)
  BoardSetup --> CameraCalibration: board printed and scale verified
  BoardSetup --> ReadyBasic: skip
  CameraCalibration --> LegendTour: RMS accepted
  CameraCalibration --> ReadyBasic: failed twice, offer retry later
  LegendTour --> ReadySpatial
  ReadyBasic --> [*]
  ReadySpatial --> [*]
  ManualReady --> [*]
```

`ReadyBasic` is a fully working app (rungs L3-L5 of the spatial ladder). `ReadySpatial` adds L0-L2.

### 2.2 Step details

| Step | What happens | Evidence / rule |
|---|---|---|
| Permissions | BLE: `BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`. Camera requested only when the user enters a camera screen. No location, no network in the `foss` flavour (no INTERNET permission) | `BLUETOOTH_PROTOCOLS.md` §5.1; `LICENSING_AND_PRIVACY.md` (privacy recommendations) |
| Capability probe | Detect: ARCore present and tracking (`arcore` flavour), camera streams, `FoldingFeature`, sensors toggle state (GrapheneOS Sensors toggle can zero IMU data silently) | `GRAPHENEOS_COMPATIBILITY.md`; WS-G note on the Sensors toggle. On `foss` flavour the probe reports "marker-only" without an error (D5) |
| Instrument setup | Pick a driver family: vendor GATT (Sylvac reference), keyboard (HID wedge), ESP32 adapter, or none. HID needs a pairing step in system settings, and a US keyboard layout (AZERTY gives `&`, `é` for digits) | `BLUETOOTH_PROTOCOLS.md` §3.1, §4 (D4) |
| Instrument check | "Close the jaws and press the data button" (zero check), then "Does your display show X?" to confirm unit and decimal parsing. Records an instrument profile: model, resolution, MPE from datasheet or user entry, `basis = datasheet` | Zero offset 0.01-0.03 mm is a plausible systematic (`VALIDATION.md` §2.2). MPE and technique uncertainty do not come over BLE (WS-B) |
| Spatial choice | Explicit, skippable. Shows what is gained and the time cost | Principle 1 |
| Board setup | Print the board PDF at 100%, mount on rigid flat backing, then **verify scale with the caliper**: measure a 6-square span in x and y, store `measuredPitch` with uncertainty | `CALIBRATION.md` §5.2-5.3; `OBJECT_TRACKING.md` §3 |
| Camera calibration | Phone on stand if available; lock focus; OIS/EIS off for the marker stream; auto-capture of views while guiding a ring of poses; target at least 30 views, RMS under 0.5 px | `CALIBRATION.md` §2, recommendation 1. Whether the Pixel exposes usable intrinsics and OIS control is unverified |
| Legend tour | One screen with all statuses and provenance classes (`VIEWFINDER_UX.md` §3.6) | |

### 2.3 Sequence: board scale check and camera calibration

```mermaid
sequenceDiagram
  actor U as User
  participant A as App UI
  participant D as Instrument driver
  participant C as Calibration service
  participant S as Project store
  U->>A: Start spatial setup
  A->>U: Print board at 100%, mount flat
  A->>U: Measure 6-square span, X then Y
  U->>D: Press data button (x2)
  D-->>A: reading(s) with raw frame ref
  A->>C: nominal span, readings, caliper U
  C-->>A: scale factor k, uncertainty
  A->>S: store boardSpec.measuredPitch, k, U, raw refs
  A->>U: Hold the board in view, tilt slowly
  loop until >= N views spread over poses
    A->>C: frame, detected ChArUco corners
    C-->>A: coverage map, RMS so far
    A->>U: next pose hint
  end
  C-->>A: K, distortion, RMS, n_views
  alt RMS < 0.5 px
    A->>S: store CameraCalibration (device, os build, stream config)
    A->>U: Done
  else RMS too high
    A->>U: Retake: check flatness, light, focus lock
  end
```

### 2.4 Calibration freshness

Each calibration layer carries a validity state used to decide whether spatial overlay is offered (`CALIBRATION.md` §1, §7).

```mermaid
stateDiagram-v2
  [*] --> NONE
  NONE --> VALID: calibrated, residual accepted
  VALID --> STALE: age or session count exceeded
  VALID --> SUSPECT: board residual spike, scale check failed, OIS state changed
  VALID --> INVALID: camera, resolution, OS build or stream config changed
  STALE --> VALID: quick recalibration passes
  SUSPECT --> VALID: quick recalibration passes
  SUSPECT --> INVALID: quick recalibration fails
  INVALID --> VALID: full calibration
```

A STALE or SUSPECT calibration does not block the app. It shows a banner and offers the quick recalibration (section 9). An INVALID calibration drops the spatial ladder to rung L3 or below until redone. Weekly re-verification for four weeks is the proposed stability test (C7 in `CALIBRATION.md` §6); the actual stale interval is an output of that test.

---

## 3. New project from template

```mermaid
flowchart TD
  A[New part] --> B{Template known?}
  B -- yes --> C[Pick template: block, plate with holes, cylinder, stepped shaft, flange, L-bracket, slot]
  B -- no --> B2[Free capture project: tray, no plan] --> Z[Quick measure surface]
  C --> D[Discrete choices: hole count, pattern, through or blind]
  D --> E[Mark each choice as an assumption]
  E --> F[Instrument inventory: caliper range, depth gauge, micrometer, pins, angle gauge]
  F --> G[Accuracy class: rough, hobby CAD, functional print, clearance fit]
  G --> H{Board registered?}
  H -- yes --> I[Place part against jig or L-stops on the board]
  H -- no --> J[Photo or schematic route]
  I --> K[Take plan photo, near face-on]
  K --> L[Optional recognition proposals as ghosts]
  L --> M[User confirms, rejects or corrects]
  J --> N[Confirm datum on schematic]
  M --> O[Confirm datum: which hole is hole 1, which edge is B and C]
  N --> O
  O --> P[Planner builds PlannedMeasurement list]
  P --> Q[Guided loop]
```

Notes and rules:

- **Datum confirmation is the first interaction with the plan.** The four holes of a plate are symmetric, so "hole 1" is undefined until the user fixes a corner or edge (`MEASUREMENT_PLANNER.md` §11). The viewfinder asks the user to tap the datum face and edges, then labels holes.
- **Discrete choices enter as assumptions.** Hole count, pattern type, through/blind and the template's own assumptions (equal diameters, regular grid, axis-aligned) are shown with "assumed" encoding and get their test readings in the plan (`MEASUREMENT_PLANNER.md` §3.3, §4).
- **The inventory shapes the plan.** The planner picks the lowest-sigma feasible technique per target given the instruments listed. If the accuracy class is tighter than about three times the caliper technique sigma, it recommends a micrometer or pin gauge or flags that the caliper cannot reach the class (`MEASUREMENT_PLANNER.md` §8).
- **Part placement matters.** The MVP requires a rigid or located setup, since free-moving parts are out of scope until E7-C (`OBJECT_TRACKING.md` recommendation 2; fixtures in `PRINTABLE_FIXTURES.md`).
- **Plan photo.** One near face-on, still photo of the part on the registered board. It serves as the L3 backdrop and as the input to optional recognition. The part thickness (planner reading T) is requested early because the overlay plane is the face height, not the board plane (`VIEWFINDER_UX.md` challenge 2).
- **Template choice is cheap to change** early on. Changing the template after readings exist re-associates readings to the closest compatible technique and flags what no longer fits.
- **Unknown shape.** There is no "scan and I will work it out" path in the MVP. A free-capture project (tray with typed labels) is available, and readings may be assigned to a template later (`MEASUREMENT_PLANNER.md` §5, free capture).

---

## 4. Guided measurement loop

### 4.1 Item state machine (from the planner)

This is the `PlannedMeasurement` lifecycle of `MEASUREMENT_PLANNER.md` §5, annotated with the user action behind each transition.

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> ACTIVE: planner ranks first, or user taps the item
  ACTIVE --> CAPTURED: reading arrives (button, stable, typed)
  CAPTURED --> CONFIRMED: tap, voice confirm, or timed auto-confirm (policy)
  CAPTURED --> ACTIVE: retake or reject
  CONFIRMED --> CONFLICT: residual test flags it
  CONFLICT --> ACTIVE: retake requested
  CONFLICT --> WAIVED: user overrides with a reason
  PENDING --> WAIVED: user skips
  PENDING --> SUPERSEDED: no longer informative after replan
  CONFIRMED --> [*]
```

### 4.2 Sequence: one reading

```mermaid
sequenceDiagram
  actor U as User
  participant K as Caliper
  participant Dr as Driver (decoder, raw log)
  participant P as Planner (KMP)
  participant V as Viewfinder
  V->>U: ACTIVE item: instruction, amber contact points, jaw icon
  U->>K: position jaws, press data button
  K-->>Dr: frame (BLE indicate / HID keys)
  Dr->>Dr: append raw frame, decode, validity check
  Dr-->>P: Reading(value, mode, method, t_monotonic)
  P->>P: associate with ACTIVE item, plausibility check
  P-->>V: CAPTURED + verdict (plausible or suspicious)
  V->>U: banner, earcon, optional speech
  alt plausible and policy allows timed confirm
    V->>U: auto-confirm in 1.5 s unless retake
  else needs user decision
    U->>V: Confirm / Retake / Reassign
  end
  V->>P: Confirm(itemId)
  P->>P: weighted least squares, rank, residuals, redundancy
  P-->>V: new GuidanceState (status, DOF, next item, flags)
  V->>U: green value, updated progress, next item
```

The rules inside "associate" and "plausibility" are in `GUIDED_METROLOGY.md` §5-7.

### 4.3 Loop-level behaviours

| Situation | Behaviour |
|---|---|
| Item needs a jaw-mode change | A "Switch to inside jaws" interstitial. The user taps "Done" (the instrument cannot report its mode). Optional zero check |
| Reading arrives with no ACTIVE item | Goes to the unassigned tray with ranked suggestions, never silently assigned (`MEASUREMENT_PLANNER.md` §11) |
| User taps another pending item | It becomes ACTIVE. The previous ACTIVE stays PENDING. Hysteresis keeps the planner from switching it back unless asked (`MEASUREMENT_PLANNER.md` §6.3) |
| Dependency not met | The reading is kept and the dependent dimension shows "pending d" |
| Instrument disconnects | Capture pauses, chip shows LOST, the item stays ACTIVE. Reconnect resumes |
| Session interrupted (call, app switch) | Project state is persisted on every confirmed reading. On return the registration state is REACQUIRE, not lost work |
| Fold/unfold | REACQUIRE only (`VIEWFINDER_UX.md` §9.4) |
| All required items CONFIRMED | Status moves to DETERMINED, UNVERIFIED. The app proposes redundancy checks and assumption tests, never "done" |

---

## 5. Manual-only fallback (no vision)

Triggers: camera permission denied, board unavailable, `foss` build without a working marker pipeline, thermal throttling, ARCore failure, or user preference. Also reached when no instrument is connected (typed entry).

```mermaid
flowchart TD
  A[Project from template] --> B{Camera and board usable?}
  B -- yes --> C[Spatial ladder L0 to L3]
  B -- no --> D[Rung L4: schematic checklist]
  D --> E[Planner orders items; schematic highlights the active feature]
  E --> F{Instrument connected?}
  F -- yes --> G[Reading binds to ACTIVE item via driver]
  F -- no --> H[Typed entry field with unit and U profile]
  G --> I[Confirm or correct]
  H --> I
  I --> J[Planner replans: DOF, redundancy, conflicts]
  J --> K{Another item?}
  K -- yes --> E
  K -- no --> L[Review and export]
```

What is identical to the vision flow: the planner, the status line, conflict handling, provenance, export. What differs: the schematic replaces the camera, the user locates features by the picture, and **association is entirely by the ACTIVE item and user confirmation (Level 1-2)**. The schematic draws the template's geometry with the same status and provenance encodings, so a user can switch between schematic and camera mid-project (`VIEWFINDER_UX.md` §8, §13).

Typed entry: the field requires a unit, shows the instrument profile's U (marked `typed`, `basis = datasheet` or `assumed`), and refuses to display more digits than the profile justifies in derived values (`GUIDED_METROLOGY.md` §8). A typed value is still classed MEASURED if the user states an instrument (micrometer, pin gauge); otherwise it enters as ASSUMED. Whether a separate class is better is open (`VIEWFINDER_UX.md` open questions).

This path is what makes the MVP meaningful without a scanning engine (brief §22). It is also the baseline for Phase 1 and 2 acceptance in `VALIDATION.md` §7.1 (100% of recorded dimensions equal the stored readings; wrong-feature rate at most 2% in a 100-measurement trial).

---

## 6. Inconsistency and redundancy resolution

### 6.1 Triggers

- **Planner status INCONSISTENT:** chi-square or a normalised residual fails (`MEASUREMENT_PLANNER.md` §6.4).
- **Plausibility flag at capture:** reading far from the model prediction (`GUIDED_METROLOGY.md` §7).
- **User-initiated:** "check this" on any dimension.
- **Prompted redundancy:** status DETERMINED, UNVERIFIED triggers an offer to add checks and assumption tests.

### 6.2 Resolution flow

```mermaid
flowchart TD
  A[Status INCONSISTENT] --> B[Planner lists suspects: leave-one-out, ranked by normalised residual and low redundancy number]
  B --> C[Viewfinder highlights suspects in vermillion with a side list]
  C --> D{What does the user choose?}
  D -- Retake --> E[Item becomes ACTIVE; old reading superseded and kept]
  D -- Reassign --> F[Choose a better item from ranked list]
  D -- Relax assumption --> G[Adds parameters; planner replans]
  D -- Add disambiguating reading --> H[Planner proposes the reading sensitive to the suspect but not to others]
  D -- Waive with reason --> I[Reading marked WAIVED; consequence shown]
  E --> J[Replan]
  F --> J
  G --> J
  H --> J
  I --> J
  J --> K{Consistent?}
  K -- yes --> L[Status moves to DETERMINED or VERIFIED]
  K -- no --> B
```

Rules:

1. **The planner never silently drops a reading.** Leave-one-out candidates are proposals; the user decides (`MEASUREMENT_PLANNER.md` §6.4).
2. **Template misfit looks like a bad reading.** If a test for assumption A fails while the independent stock readings are consistent, the proposal is to relax A, not to retake. The UI phrases it as a choice with both options explained: "Holes 1 and 2 differ by 0.30 mm. Retake, or the holes are not the same size [relax 'equal diameters']."
3. **Waiving needs a reason** (free text or preset list) and the waiver stays in the project log. The status line cannot reach VERIFIED while a CONFLICT is waived without the waiver being listed.
4. **Offer the minimum next step.** Show one recommended action with two alternatives, not the whole solver diagnostic.
5. **Redundancy prompts are optional.** "Add a check (about 20 s)" shows the predicted gain, in plain terms ("halves the uncertainty of hole pitch X", placeholder numbers from `MEASUREMENT_PLANNER.md` §9).

### 6.3 Sequence: conflict after a late reading

```mermaid
sequenceDiagram
  actor U as User
  participant V as Viewfinder
  participant P as Planner
  U->>V: Confirms reading 9 (opposite edge ligament X)
  V->>P: Confirm(item9)
  P->>P: residual test fails (z large), redundancy of reading 9 is high
  P-->>V: INCONSISTENT, suspects [reading 4 (d, inside jaws), reading 9], proposal: retake d
  V->>U: Banner: "Readings disagree by 0.4 mm. Most likely: hole diameter (inside jaws)."
  U->>V: Retake d
  V->>P: Reject(item4, reason RETAKE)
  P-->>V: item4 ACTIVE
  U->>V: new reading captured and confirmed
  V->>P: Confirm(item4')
  P-->>V: status DETERMINED, redundancy restored, chi-square OK
```

The example mirrors the placeholder analysis of the 4-hole plate: a noisy inside-jaw diameter enters the opposite-edge check twice, so errors above about 0.4 mm are the smallest detectable there (`MEASUREMENT_PLANNER.md` §9; hand-computed, placeholder sigmas).

---

## 7. Export

### 7.1 Gate and content

Export is available at any status. The gate is not a block but a **disclosure**: the exported file carries the status and the list of unverified parameters and active assumptions (`GUIDED_METROLOGY.md` §9).

```mermaid
sequenceDiagram
  actor U as User
  participant R as Review screen
  participant P as Planner / Model
  participant X as On-device exporter
  participant S as Android share / file picker
  participant C as Companion (optional)
  U->>R: Export
  R->>P: get ModelIR, parameters, status, provenance, U
  P-->>R: status = e.g. DETERMINED, UNVERIFIED; open assumptions
  R->>U: Summary: what is measured, inferred, assumed, estimated; accuracy class; warnings
  alt user accepts
    R->>X: choose formats
    X->>X: OpenSCAD / CadQuery / build123d script, DXF, SVG, STL, 3MF
    X->>X: sidecar: readings, raw refs, uncertainties, status, calibration snapshot
    X-->>S: files (EXIF stripped on share)
    opt STEP or FCStd needed
      R->>C: C0 file or C1 job: script + parameters
      C-->>R: STEP / FCStd
    end
  else user cancels
    R->>U: back to guided loop
  end
```

Constraints:

- **Round trip fidelity.** Exported parametric dimensions equal stored readings, with app-induced error at most 0.01 mm for the T3 tier and 0.001 mm for Phase 6 (`VALIDATION.md` §7 T3 and §7.1 Phase 6). The exporter writes the reading as captured and the uncertainty beside it as metadata, never rounded to U.
- **What is exported for each parameter:** value, provenance class, U and basis, instrument, jaw mode, date, a status stamp. ESTIMATED parameters are exported with a comment `ESTIMATE` and are listed in the summary (a model with ESTIMATED parameters is by definition UNDER-CONSTRAINED).
- **Formats on device (Phase 2, D6):** OpenSCAD/CadQuery/build123d scripts, DXF/SVG, STL, 3MF. **STEP/FCStd via the companion only** (D7). `Snapmaker Orca` import of the on-device 3MF is unverified (U9).
- **Generated scripts carry the status as a header comment**, and a FreeCAD macro asserts DoF == 0 as a free cross-check (`CAD_INTEGRATION.md`).
- **Privacy.** Strip EXIF from shared images; no location (`LICENSING_AND_PRIVACY.md`).
- **Accuracy language.** The review screen states the accuracy class the model is fit for and what it is not ("press and bearing fits not claimed"), per `VALIDATION.md` §7.

### 7.2 Review screen content

```text
+------------------------------------------------+
| REVIEW   plate_rect_holes_2x2        Draft      |
| Status: DETERMINED, not verified                |
| Measured 8   Inferred 2   Assumed 3   Est. 0    |
| Checks: 1 of 5 passed                           |
| Fit for: hobby CAD, functional print (FDM)      |
| Not claimed: press fits, bearing seats          |
| [Add checks]   [Edit assumptions]   [Export...] |
+------------------------------------------------+
```

---

## 8. The nine application modes versus a unified guided workflow

Brief §16 lists nine modes and asks for an evaluation against a unified viewfinder-driven workflow, prioritising the guided viewfinder.

### 8.1 Evaluation

| Mode (brief §16) | Evidence | Verdict | Where it lives in a unified design | Phase |
|---|---|---|---|---|
| **Measure**: connect instruments, capture structured readings | Phase 1 foundation. Needs no vision. Streaming vs button vs HID differ by driver (D4) | **Entry intent, not a mode** | "Quick measure": free-capture tray in a scratch project, plus the instrument chip everywhere. Same driver layer as Guide | 1 |
| **Annotate**: associate readings with photos and visible features | Calibrated 2D photo is the best phone-only route for flat parts; photo annotation is the fallback rung (`FEATURE_RECOGNITION.md` §1) | **Capability of the viewfinder (photo layer, rung L3)** | Plan photo plus dimension overlays; note-taking on a photo | 2 |
| **AR Measure**: estimate spatial dimensions from camera perception | ARCore depth is coarse, cm-level at bench scale, and cannot see holes under about 100 mm (WS-C, WS-D). T0 target is at most +/-5 mm or 2% on boxes (a placeholder, `VALIDATION.md` §7) | **Not a mode. Demote to an optional "rough extent" layer** | At most a prior for ESTIMATED values, labelled with the estimated encoding and never counted as progress | 3, optional |
| **Scan**: images, depth, tracking | No verified sub-mm phone-only 3D accuracy on small parts. Photogrammetry and learned reconstruction are research or companion work (WS-D) | **Optional context layer, companion-assisted** | "Add scan context" action inside a project (extent, photos for later). Not a separate mode in the MVP | 5 |
| **Guide**: determine required measurements and guide acquisition | The product thesis (`SYNTHESIS.md` §1) | **The primary workflow** | The guided viewfinder and its list/schematic surfaces | 2-4 |
| **Constrain**: associate readings with constraints | Association and constraint state are the planner's job (D3). Users need to see status and correct, not "enter a mode" | **Internal service with visible surfaces** | Status line, assumptions panel, reassign, conflicts (sections 4 and 6) | 4 |
| **Reconstruct**: generate an editable model | The preview updates on every planner change. Final model is built at export | **Continuous preview plus export step** | Model preview, review screen | 2-4 |
| **Inspect**: compare a physical object against an existing CAD model | Same loop with targets from a given model and tolerances. Caliper-only verification supports about IT13 / +/-0.16 mm at TUR 4:1 (`VALIDATION.md` §2.4). No professional claim | **A separate intent later, reusing the guided loop** | "Inspect" entry: ModelIR provides nominal and tolerance; planner replaced by a target-checking list; wording shows guard bands | 6+ |
| **Export**: measurements, images, scans, models, CAD | Phase 2 for scripts/DXF/STL/3MF, companion for STEP (D6, D7) | **A screen reachable from any status** | Review and export (section 7) | 2 |

### 8.2 Alternatives considered

| Option | For | Against |
|---|---|---|
| A. Nine tabs, one per mode | Matches the brief's list literally. Easy to describe | Readings captured in "Measure" are not tied to constraints. State and provenance sync across tabs. Contradicts the brief's priority on the guided viewfinder. Surfaces AR Measure and Scan, which the evidence does not support as measurement modes |
| B. Fully unified, no entry choice | Simplest | Hard to run quick one-off readings and, later, inspection |
| C. One guided workflow with three entry intents and a few destinations (**recommended**) | Matches the evidence: one planner, one data model, one provenance story. Easy fallbacks. Quick measure and Inspect remain possible | Needs careful navigation design so the entry intents do not turn into modes |

### 8.3 Recommended information architecture

```mermaid
flowchart LR
  H[Home: projects] --> N1[New part: template + guided workflow]
  H --> N2[Quick measure: free capture]
  H --> N3[Inspect: later]
  N1 --> V[Viewfinder / Plan list / Schematic / Model preview]
  N2 --> V2[Tray + instrument chip]
  V --> R[Review and export]
  V2 --> V
  N3 --> V3[Same loop, targets from a model]
  H --> S[Instruments and calibration]
  H --> L[Template library]
```

Navigation rules: the viewfinder is the default surface of a project. The checklist, schematic and model preview are *panes or sheets* inside it, not destinations. Instruments and calibration are reachable from a chip (instrument or registration) at any time, so the user fixes a problem where it appears.

### 8.4 Recommendation

Adopt option C. Implement only: Quick measure (Phase 1), New part with guided loop (Phase 2-4), Review and Export (Phase 2), Instruments and calibration (Phase 1-2). Treat AR Measure and Scan as layers or companion actions, and Inspect as a later intent. Revisit the demotion of AR Measure only if the ARCore depth experiment (WS-D experiment b) gives bench-scale accuracy that supports a T0 claim.

---

## 9. Recalibration in under two minutes

Requirement (WS-F to UX): the recalibration workflow must take under 2 minutes (`SYNTHESIS.md`/WS-F summary; Exp 14 also targets remount recalibration under 2 minutes).

### 9.1 Budget (HYPOTHESIS, to be timed in user trials)

| Step | Action | Budget | Purpose |
|---|---|---|---|
| 1 | Zero check: close jaws, press data button | 10 s | Instrument zero offset (`VALIDATION.md` §2.2) |
| 2 | Board scale check: one 6-square span in X and one in Y (2 readings) | 40 s | Detect print/humidity scale change; full procedure uses 3 + 3 spans (`CALIBRATION.md` §5.3) |
| 3 | Intrinsics verification: auto-capture about 10 views guided by a coverage map, compare with stored K | 45 s | Detect lens/OIS/focus drift |
| 4 | Automatic: lock focus, check OIS/EIS state, compare camera ID and stream config with stored | 5 s | Catch silent configuration changes (fold posture, OS update) |
| 5 | Verdict and store | 10 s | |
| Total | | **about 110 s** | |

### 9.2 Decision rule

- **Pass** (store a "verified on date" record, keep K): reprojection RMS under 0.5 px, focal length change under the proposed 0.3% (C3 focus-breathing threshold), scale factor within 0.15% of stored (C4), zero within the instrument's resolution (thresholds proposals from `CALIBRATION.md` §6).
- **Marginal:** offer a refit using the 10 new views merged with the stored observations (the project stores raw observations for recomputation, `CALIBRATION.md` recommendation 6).
- **Fail:** escalate to full calibration (at least 30 views, RMS under 0.5 px; about 4-6 minutes, HYPOTHESIS) and mark overlays STALE/INVALID until done.

### 9.3 Triggers

| Trigger | Action |
|---|---|
| New session, calibration older than the stale interval | Banner, quick recalibration offered |
| OS update, camera/stream configuration change, fold posture change with a different physical camera | Automatic verification at session start; INVALID on mismatch |
| Board replaced or reprinted | Scale check required |
| Large residuals during use (registration RMS spike) | SUSPECT, offer quick recalibration |
| Instrument zero drift or battery change | Zero check only |

### 9.4 Instrument-mount recalibration (Levels 5-6, not MVP)

For the caliper-mounted tag (D8), remount recalibration is the same budget: touch calibration at 5 seats, target under 2 minutes, success is RMS under 1.0 mm over 20 poses (`INSTRUMENT_TRACKING.md` §9, Exp 14). It is behind the Exp 13 gate and is not part of the MVP flows.

---

## Wave-2 challenges

1. **Brief §16 lists AR Measure and Scan as modes.** WS-C and WS-D find ARCore depth coarse and unable to resolve small features, and no verified sub-millimetre phone-only 3D route. The workflow demotes them to optional layers or companion actions (section 8). The brief's "Prioritize the guided viewfinder rather than overwhelming the user with separate tools" is supported by the evidence, not only by taste.
2. **First-run vs "immediate useful functionality".** The full calibration chain (printed board, caliper-verified scale, at least 30 calibration views) is expensive (about 4-6 minutes, hypothesis) relative to the brief's expectation of immediate usefulness. Resolution: spatial setup is optional and skippable, and the app is complete without it (rungs L3-L5).
3. **Dependency inversion.** Board scale is verified *with the caliper*, so the caliper is configured before the board. A user with a caliper that does not work (HID layout, AZERTY) cannot complete spatial setup.
4. **Recalibration under 2 minutes vs the full calibration spec.** The spec (30 views) cannot fit in 2 minutes. The design splits "verify" from "recalibrate": the 2-minute path is a verification with an escalation rule (section 9). The stale interval and thresholds are unmeasured.
5. **D8 vs brief §13.** The brief places tag-tracked instruments in Phase 7. Board fiducials are in the MVP (D1), caliper tags are not. The workflows therefore ask the user to *declare* jaw mode and *confirm* association. Several brief steps (step 9-11 of §4) implied automatic association.
6. **Discrete template choices (hole count, pattern) are assumptions.** A novice may treat them as facts. The workflow marks them and schedules a test reading, which adds checks the brief did not envisage.
7. **Export before Phase 6.** CAD export (scripts, DXF, STL, 3MF) appears in the Phase 2 workflow, as in `SYNTHESIS.md` C3, not Phase 6. STEP remains companion-only.
8. **HID wedge cannot signal jaw mode or unit, and has no streaming.** The "Instrument check" step needs a visual comparison with the caliper's LCD, because the app cannot verify unit or digits (`BLUETOOTH_PROTOCOLS.md` §4).

## Recommendations

1. Adopt the unified guided workflow (option C): one planner, one data model, three entry intents, the viewfinder as the default surface.
2. Make spatial setup optional and instrument setup first. Verify board scale with the caliper.
3. Persist raw calibration observations so verification can refit without a full re-run, and implement the quick recalibration as verify-then-escalate.
4. Treat datum confirmation and assumption confirmation as the first interactions of every project.
5. Specify the manual-only flow as a first-class path with its own acceptance test from `VALIDATION.md` Phase 1-2 criteria.
6. Treat INCONSISTENT as a guided resolution flow with one recommended action, and offer redundancy prompts from DETERMINED, UNVERIFIED.
7. Make export a disclosure, not a block: status, assumptions and U travel with the file.
8. Time every flow in the user trials (`VIEWFINDER_UX.md` §14) and replace the budgets in this document with measured values.

## Open questions / unverified

- Real durations of every step (board print and mount, calibration views, quick recalibration). All are estimates.
- Whether the Pixel exposes non-null intrinsics, whether OIS can be disabled for the marker stream, and whether the stream configuration is stable across fold states (`CALIBRATION.md` open questions).
- The stale interval for camera calibration (weekly re-verification, C7, not run).
- Whether users will accept a datum-and-assumption step before the first reading, or abandon the flow.
- Whether "Quick measure" should write to a scratch project that can be promoted to a template project, and how its readings reassign (free capture to technique, `MEASUREMENT_PLANNER.md` §11).
- Typed-entry classification (MEASURED with flag vs separate class).
- Android 17 local-network rules and the companion pairing UX were not designed here (`LICENSING_AND_PRIVACY.md`, WS-G); the export flow only references C0/C1.
- Snapmaker Orca import of on-device 3MF (U9) and DXF dimension rendering across viewers (WS-E) are unverified, so export acceptance tests are pending.
- Maximum part size supported by the board frame layout is not computed anywhere in the repo.
