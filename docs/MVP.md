# Minimum viable product (Wave 2)

Status: 2026-12-06. Inputs: brief §22 and §19, `SYNTHESIS.md` §6, `VALIDATION.md`, `MEASUREMENT_PLANNER.md`, `CONSTRAINT_ENGINE.md`, `CAD_INTEGRATION.md`, `HARDWARE_COMPATIBILITY.md`, `INSTRUMENT_TRACKING.md` §7, `LICENSING_AND_PRIVACY.md`, `EXPERIMENTS.md`. Evidence labels as in `workstreams/_RULES.md`. Nothing here has been built or run; every accuracy figure is a PLAUSIBLE/HYPOTHESIS value that `EXPERIMENTS.md` Exp 20 and Exp 16 will replace.

---

## 1. The honest answer first: does the MVP deliver value without a scanning engine?

**Yes, but it delivers a different product from the brief's headline.** The brief's governing sentence is "point the phone at a physical object, let the intelligent viewfinder determine what needs to be measured". The MVP does **not** do that. The user picks a template (block, cylinder, plate with holes, bracket, slot); the app then tells them the minimum set of caliper readings, captures each reading from the Bluetooth caliper, tracks what is determined and what is verified, and exports an editable parametric model and a printable file. What is delivered is a **guided measurement notebook with a planner and an exporter**.

Why that is still worth building (evidence-weighted):

| Value lever | Evidence | Strength |
|---|---|---|
| The planner (which readings, in what order, when are you done, which reading looks wrong) is not offered by any product found | WS-A: no product or repo combines caliper input + planning + parametric export; negative result, moderate confidence (Reddit, Scholar, GitLab, Codeberg unsearched) | Moderate (PLAUSIBLE) |
| Removes transcription errors and the "walked away without the one dimension" failure | Design argument; common experience; no study | Plausible, **untested** |
| Provenance and uncertainty travel with every number (MEASURED / INFERRED / ASSUMED), and "determined" is not "verified" | Design in `MEASUREMENT_PLANNER.md` §4; no competitor does this in the sources read | Moderate |
| One-step export to OpenSCAD/CadQuery/build123d, DXF/SVG, STL and 3MF, with named parameters | `CAD_INTEGRATION.md` §7: cheap, exact, no native code | Strong feasibility, value depends on user |
| Works offline, on GrapheneOS, with no Google services (`foss` flavour) | `GRAPHENEOS_COMPATIBILITY.md` §6; AGPL-3.0 | Strong for this user |

Where the value is weak, stated plainly:

1. For someone who already types caliper readings into a spreadsheet and models in FreeCAD, the MVP's incremental value is **workflow speed and error prevention**, not new capability. Whether it is *meaningfully* faster is a HYPOTHESIS; section 8 defines the test that would settle it.
2. Without a camera layer the MVP is closer to a "smart checklist" than to "spatially aware engineering assistant". The camera layer (board-registered overlay) is deliberately **off the critical path** (section 2.2) because Exp 0/16/4/7 have not run.
3. The templates cover a small set of shapes. Parts outside them are not helped (section 3).
4. Cheap-caliper support is conditional: if Exp 18 shows HID calipers work only as a manual-confirm key sink and Exp 1 shows no cheap open GATT device, the only cheap *automatic* path is an ESP32 adapter (hardware work the MVP does not include). The only fully-supported instrument is then a Sylvac (about EUR 90-130 used), which is not what the brief means by "inexpensive". **This is the largest honesty risk on the brief's MVP definition** (TECHNICAL_RISKS R-01/R-02).

**Verdict:** the MVP is a valid, independently useful tool *if* the planner trial (Exp 9 (e)) and the MVP value test (section 8) pass. If they fail, the thesis is weaker than the research suggests, and that is a finding the project should want to learn at Phase 3 rather than Phase 6.

---

## 2. Scope

### 2.1 In scope (MVP release "M1")

| Area | In | Notes |
|---|---|---|
| Platform | Android app, Kotlin/Compose, min SDK 31, `foss` flavour first; the `foss` flavour declares no INTERNET permission | ADR-008; LICENSING §7 |
| Instruments | (a) **Sylvac BLE (SDS)** driver, reference instrument; (b) **HID key-sink** capture for BLE HID calipers, flagged degraded; (c) **manual entry** always available | HID in scope only if Exp 18 passes (GATE-A); ESP32 profile is a documented stretch, promoted into MVP only if Exp 1/18 fail |
| Projects | Local projects, append-only raw-frame log, export/import round trip, no cloud | Brief §22 |
| Measurement model | Provenance classes ESTIMATED / MEASURED / INFERRED / ASSUMED; instrument profile with uncertainty; technique (outside, inside, depth, step) recorded per reading | ADR-001, VALIDATION §2 |
| Planner | Template-driven planner, estimator (weighted least squares), staged ranking, redundancy and conflict flags, completeness status line | ADR-004; Exp 9/10 |
| Capture UX | Plan screen, next-reading highlight, confirm / correct / retake, stable-reading rule, undo, instrument inventory | Brief §22 "automatic association with the active measurement, confirmation and correction" (association is by planned slot, not by vision) |
| Visual guidance | Template diagram with the active measurement highlighted; optional live camera preview with a static diagram overlay and optional **photo capture with dimensions drawn on it** | No world-locked AR in M1 |
| Exports | JSON/CSV with provenance and raw bytes; SVG and DXF dimensioned drawing; **OpenSCAD, CadQuery and build123d scripts** with named parameters and provenance comments; **STL**; **3MF**; FreeCAD macro (stretch) | At least one editable CAD export satisfied by the scripts |
| Validation tools | Caliper characterisation entry (gauge-block table to instrument profile), replay of logged sessions | Exp 20; VALIDATION P1 |

### 2.2 Optional layer, gated (M1+; not on the MVP critical path)

| Item | Gate | If gate fails |
|---|---|---|
| Printed ChArUco board: scale and calibrated near-orthographic photo, object-frame annotations on the photo | Exp 0 passes (RMS < 0.5 px, pitch error < 0.15%); Exp 16 decides whether numbers shown are values or proposals | Photo annotation without numbers; or no photo layer |
| ARCore tracking, depth visualisation (`arcore` flavour) | Exp 19 passes on the owner's device; Exp 7-B and Exp 4 pass | `arcore` flavour deferred; marker-only provider only |

### 2.3 Out of scope for the MVP (explicit)

- 3D scanning, point clouds, photogrammetry, depth-based geometry, any "scan to CAD" or learned reconstruction (licence-poisoned and research-only, WS-A/WS-D).
- Automatic object or feature recognition. The user picks the template; recognition is a later *proposal* feature. (A narrow proposal-only form, photo to template and rough sizes, is proposed in ADR-0013 and [PHOTO_ASSISTED_TEMPLATES.md](PHOTO_ASSISTED_TEMPLATES.md); it is in scope only if the owner accepts that ADR.)
- ARCore anchors, persistent AR, depth occlusion, Cloud Anchors, Geospatial.
- Caliper tracking by fiducial tag, automatic association, auto-capture (Levels 4-6, behind Exp 13).
- Android XR / glasses; hands-free guidance.
- Mandatory companion or remote processing; STEP and FCStd output (companion only, Phase 5).
- Free-form profiles, curved or organic geometry, threads, chamfers and fillets as measured features (they may be entered as assumed annotations only).
- Micrometers, depth gauges, angle gauges, laser meters as supported drivers (the instrument interface allows them; none is promised).
- Press-fit, bearing-seat or other tight-tolerance claims; any "professional" or "industrial" claim.
- Analytics, accounts, telemetry, network of any kind in the `foss` flavour (no INTERNET permission).

---

## 3. Supported templates

The planner works on named-parameter templates (`MEASUREMENT_PLANNER.md` §3). Minimum reading counts equal the parameter count n under the stated default assumptions; the plate figure is from MEASUREMENT_PLANNER §9, the cylinder family from §10, the others are Wave-2 derivations (PLAUSIBLE, to be confirmed by Exp 9).

| Template | Parameters (default assumptions) | Minimum readings n | Planned checks (redundancy) | Notes |
|---|---|---|---|---|
| **Rectangular block** | L, W, T (right angles, flat faces) | 3 | opposite-edge repeats at 2 positions; squareness via diagonal if wanted | Warns on taper if repeats disagree |
| **Cylinder (solid)** | D, H | 2 | D at 90 degrees and at the other end (ovality, taper) | §10 |
| **Hollow cylinder / bushing** | Do, Di, H (+ blind depth Hb) | 3 (4) | wall thickness across the rim vs Di | §10; inside jaws are the weakest reading |
| **Stepped shaft** | D_i, l_i for k steps | 2k | chain vs baseline comparison | §10; this is the shaft template (see OQ-21 priority) |
| **Plate with holes** | L, W, T, d, sx, sy, ex, ey (equal diameter, regular 2x2 grid, axis-aligned) | 8 | opposite-edge ligaments, pitch span | §9 worked example; **pitch and offsets are INFERRED from ligament + d** |
| **Plate with a single hole or N holes in a row/grid** | generalisation of the above | 6 for one hole; grows with grid | same | Wave-2 generalisation |
| **Simple L-bracket** | A, B (leg lengths), Wd (width), T (thickness), optional inner radius (assumed 0 if unset) | 4 (+1 inner radius) | angle gauge or diagonal check on the right-angle assumption | Mounting holes as plate-with-holes sub-template |
| **Slot (obround)** | length, width, offsets x/y from datum (axis-aligned) | about 4 | slot width at both ends | Inside jaws only if wide enough; else pin gauges; PLAUSIBLE |

Discrete choices (regular grid yes/no, equal diameters yes/no) are **explicit, togglable assumptions** with an assumption test; they are never silent. The datum (which corner or hole is "1") is confirmed by the user and breaks symmetry.

Honest scope note: the brief lists the geometry list "rectangular blocks, cylinders, mounting plates, simple brackets, circular holes and basic slots". The table above covers each; the wave-1 documents work the plate and cylinder families numerically, the bracket and slot only at template-design level.

---

## 4. Supported instruments (MVP)

| Instrument | Status in M1 | Capabilities used | Caveats |
|---|---|---|---|
| Sylvac S_Cal EVO BT Smart (and other SDS-family Sylvac BLE calipers) | **Supported (reference)** | Measurement notify, unit/resolution in-band, button event | Sylvac libraries and PDFs under "Sylvac Free License": do not vendor; MIT sample code and Apache-2.0 `sylvac-measure` are references |
| BLE HID calipers (iGaging 100-700-B06 class, Garant/Hoffmann HCT in HID mode) | **Degraded, conditional on Exp 18** | Foreground key-sink, parse on Enter or 400 ms silence, always user-confirm | No units, mode or metadata; user must keep the app in the foreground; F24 may be dropped |
| Manual entry (keypad) | **Supported** | Any instrument | Provenance marks `manual`; no stable-reading rule |
| ESP32 + wired Digimatic/24-bit adapter with open GATT profile | **Stretch; promoted only if Exp 1/18 fail** | Same decoder as Sylvac | Separate hardware project; firmware and level shifting required |
| Mitutoyo U-WAVE, Mahr, INSIZE, Leica, Mileseey, laser meters, angle gauges | **Not supported** | - | No public protocol found; do not promise |

---

## 5. Exports

| Export | On device | Purpose | Verification |
|---|---|---|---|
| Project JSON (+ raw bytes, timestamps) and readings CSV | Yes | Archive, analysis, interchange | Round trip bit-exact (AC-12) |
| SVG and DXF dimensioned drawing | Yes | Print-out, 2D CAD | Opens in FreeCAD and LibreCAD with correct dimension text (Exp 12) |
| OpenSCAD `.scad`, CadQuery `.py`, build123d `.py` with named parameters and provenance comments | Yes | The editable parametric model | Builds unedited; parameter change regenerates (AC-14) |
| STL, 3MF | Yes (Kotlin tessellator for extruded polygon-with-holes and revolve) | Slicing on the U1 | Loads in Snapmaker Orca without repair (Exp 12, U9) |
| FreeCAD macro (`.FCMacro`) | Yes, stretch | Constrained sketch with `DoF == 0` assertion | Companion CI only |
| STEP, FCStd | **No** (companion, Phase 5) | B-rep for CAD users | Not in MVP |

---

## 6. What the MVP may claim about accuracy

Governing rule: the product states **what was measured, by what, with which uncertainty**, and never an accuracy it did not establish. The project does not claim conformance to ISO 5725, ISO 10360, VDI/VDE 2634 or any standard (VALIDATION.md introduction).

### 6.1 Allowed claims (with conditions)

| Claim | Condition | Basis |
|---|---|---|
| "Every exported dimension equals the stored caliper reading; the app introduces no more than 0.01 mm of change." | Tested by round trip (AC-12, AC-13) | VALIDATION T3 criterion (app-induced error <= 0.01 mm); to be measured |
| "Measured dimensions carry the instrument's stated uncertainty (k = 2) and the conditions of measurement." | Instrument profile loaded; else shows "uncharacterised, default U = ±0.07 mm" and a warning | VALIDATION §2.3 default budget; U ≈ ±0.04 mm for careful steel measurement is a HYPOTHESIS until Exp 20; printed/soft parts ±0.07-0.10 mm |
| "Suitable for hobbyist CAD and functional 3D-printing replacements (tiers T2-T3)." | Using measured primary dimensions; inferred dimensions flagged | VALIDATION §7 T2 (measured U <= ±0.2 mm; inferred <= ±1 mm) and T3 (±0.1 mm steel, ±0.1-0.15 mm printed) |
| "Loose and clearance fits are supported when the caliper has been characterised." | Only after Exp 20 shows U <= ±0.05 mm on the instruments used (T4 candidate) | VALIDATION §2.4: caliper-only data verifies tolerance half-widths >= about 0.16 mm at TUR 4:1 |
| "Determined" vs "Verified" vs "Inconsistent" status | Computed from readings and assumptions only | MEASUREMENT_PLANNER §4/§7; Exp 10 |
| Photo-derived dimensions, if the optional layer is enabled: "estimated from a calibrated photo, ±x mm (k = 2)" | Only with the number measured in Exp 16, shown as ESTIMATED | FEATURE_RECOGNITION §3 is a HYPOTHESIS (0.05-0.15 mm) until Exp 16 |

### 6.2 Prohibited claims (the product, README and store listing must not say these)

- "Professional", "industrial", "traceable", "calibrated", "metrology-grade", "certified", "sub-0.01 mm" (a 0.01 mm display step is not 0.01 mm accuracy; VALIDATION §1, principle 1).
- Any accuracy for the "scan", depth or AR measurement features (none exist in M1; any later AR value is T0, about ±5 mm or ±2%, PLAUSIBLE only).
- "Press fit", "bearing seat", "tight sliding fit", "IT7-IT9": caliper-only data cannot verify these (VALIDATION §2.4).
- "Works with any Bluetooth caliper" (HARDWARE_COMPATIBILITY: two families; only Sylvac documented).
- "Reverse-engineer any object" (templates only).
- Any claim of compliance with a standard.
- The status "done" or "complete" for a model with DOF 0 and no redundant check: the label is "determined, unverified".

### 6.3 UI/doc enforcement

Every dimension displayed or exported carries a provenance badge; ESTIMATED or ASSUMED values are never rendered without it; the export header carries instrument, mode, U, conditions and the tier statement; a CI check fails the build if a user-visible string contains any prohibited term (TECHNICAL_RISKS R-19).

---

## 7. Testable acceptance criteria

Numbers are pre-registered proposals carried from `VALIDATION.md` §7.1 and the experiment entries; each has a method and an evidence output.

| ID | Criterion | Method | Source |
|---|---|---|---|
| AC-01 | >= 99.9% of 500 Sylvac readings equal the displayed value (human spot-check of 100 plus automated range check) | Exp 2 | VALIDATION P1 |
| AC-02 | Reconnect succeeds >= 95% after 20 forced disconnects on the Pixel/GrapheneOS | Exp 2/3 | VALIDATION |
| AC-03 | Zero lost or duplicated readings in 200 button-triggered captures | Exp 2 | VALIDATION |
| AC-04 | HID key-sink: 100/100 captures parse to the displayed value (if HID is supported); otherwise HID is listed unsupported | Exp 18 | EXPERIMENTS |
| AC-05 | Decoders are pure functions; replaying a recorded raw log reproduces all readings bit-exact in CI | Replay test | BLUETOOTH_PROTOCOLS §7 |
| AC-06 | For every shipped template and 1000 random parameter sets: minimal set size equals n; DOF falls by exactly one per independent reading in any order | Exp 9(a), JVM tests | MEASUREMENT_PLANNER §13 |
| AC-07 | Rank/DOF agree with NumPy SVD (and libslvs/ezpz where sketchable) in 100% of generic cases | Exp 9(b) | same |
| AC-08 | Zero false "DETERMINED"/"VERIFIED" on under-constrained sets; <= 2% false "UNDER" | Exp 10 | same |
| AC-09 | A single injected 0.5 mm gross error is flagged in >= 95% of trials at <= 1% false-alarm, when redundancy exists | Exp 9(c) | same |
| AC-10 | Replan latency p95 < 50 ms for n <= 30 on the Pixel | Exp 9(d) | same |
| AC-11 | Plate-with-holes reconstruction: every parameter within 2 posterior sigma of reference in >= 95% of 30 trials (>= 3 operators); readings <= n + 4 | Exp 11 | CONSTRAINT_ENGINE §9 |
| AC-12 | Project export-import round trip is bit-exact including raw bytes and timestamps | Automated | VALIDATION Phase 1(d) |
| AC-13 | Stored dimension equals the displayed reading to <= 0.005 mm in every sketch and export | Automated | VALIDATION Phase 2(a) |
| AC-14 | Exported scripts build unedited in OpenSCAD, CadQuery and build123d; volume within 0.1% and bounding box within 0.05 mm of analytic values; one parameter change regenerates correctly | Exp 12 CI | CAD_INTEGRATION §9 |
| AC-15 | Exported STL and 3MF load without repair in Snapmaker Orca and slice | Exp 12 manual | CAD_INTEGRATION §9 |
| AC-16 | DXF opens in FreeCAD and LibreCAD with correct dimension text and arrowheads | Exp 12 manual | same |
| AC-17 | Wrong-feature rate (confirmed reading assigned to the wrong planned slot) <= 2% in a 100-measurement usability test | Usability test | VALIDATION Phase 2(b) |
| AC-18 | >= 4 of 5 users complete the plate without asking which reading is next | Exp 9(e) | MEASUREMENT_PLANNER §13 |
| AC-19 | A 20-minute guided session with BLE and camera preview completes with no thermal status >= SEVERE and no crash | P7 soak | VALIDATION §8 |
| AC-20 | `foss` build contains no `com.google.*`/`mlkit`/`firebase`/`play`/`ar` dependency (CI deny-list) and the `foss` APK declares no INTERNET permission (`aapt dump permissions`) | CI | LICENSING §6/§7 |
| AC-21 | No prohibited claim string appears in UI, exports or README (CI lint) | CI | section 6 |
| AC-22 | Every instrument has an uncertainty source: profile from Exp 20 or an explicit "uncharacterised" default; no unlabeled number is displayed | UI test | section 6 |
| AC-23 | Value test (section 8): median time-to-first-correct-model is at least 30% lower than baseline, with zero "missing dimension" re-measure trips in the app arm | 5-user study | HYPOTHESIS threshold |
| AC-24 | Accessibility basics: status never conveyed by colour alone; touch targets >= 48 dp | Manual review | WS-C UX note |

Release rule: M1 ships only if AC-01..AC-03, AC-05..AC-10, AC-12..AC-16, AC-20..AC-22 pass; AC-04 passes or HID is declared unsupported; AC-11, AC-17, AC-18 and AC-23 are reported honestly even if they fail (they inform the roadmap rather than block a labelled "preview" release).

---

## 8. MVP value test (settles section 1)

Protocol and data sheets: [VALUE_TEST.md](VALUE_TEST.md).

- **Design:** 5 participants (including at least 2 who are not the developer), each measures and models two parts (a plate with 4 holes, a stepped shaft). Arm A: app. Arm B: own tools (pen/paper or spreadsheet) with the same caliper. Counterbalanced order.
- **Metrics:** minutes to a CAD model that passes a fit check; number of re-measure trips for a missed dimension; number of transcription errors; participant preference.
- **Threshold:** AC-23 (median >= 30% faster, zero missed-dimension trips in the app arm). The threshold is a HYPOTHESIS; the *direction and effect size* matter more than the p-value at n = 5.
- **Interpretation rule:** if the app is not faster but removes missed dimensions and records provenance, the value is "quality, not speed" and the product is positioned that way; if neither, the planner thesis needs rethinking before Phase 4+.

---

## 9. First-day-of-use walkthrough (target 45-60 minutes, `foss` build, Sylvac, plate)

1. **Install (5 min).** Download the signed `foss` APK from GitHub Releases or Obtainium and install. First launch shows a one-screen statement: offline, no accounts, tiers T2-T3, no professional claim. Permissions asked: Nearby devices (BLE, no location); Camera only if the optional photo layer is used.
2. **Pair the caliper (5 min).** Switch on the Sylvac; the app lists it by name in a scan list; tap to connect; the first reading appears live with the unit and resolution read from the instrument. The app asks the user to close the jaws and confirm zero within 0.02 mm; otherwise it warns.
3. **Instrument profile (3 min).** The profile shows "uncharacterised". The user may enter a gauge-block table (Exp 20) now or later; until then the app labels numbers with the default budget and says so.
4. **New project and template (3 min).** Choose "Plate with holes", then confirm assumptions: equal diameters, regular grid, axis-aligned. The app explains in one sentence each what the assumption saves and which reading would test it. Enter the inventory (150 mm caliper; no micrometer).
5. **Datum (2 min).** Pick the corner/hole numbering on the template diagram (this breaks symmetry).
6. **Guided readings (15 min).** The diagram highlights "Length L (outside jaws)". The user measures; the reading appears; the app waits for a stable value, shows it, and offers Accept / Retake. Next highlights: W, T, d (inside jaws), then two ligament readings. After each reading the status line updates: `DOF 5 of 8` ... `DOF 0: determined, unverified`.
7. **Checks (5 min).** The app proposes the opposite-edge ligament and a pitch span as redundancy. One reading disagrees by 0.3 mm; status turns `INCONSISTENT: check "ligament x2"`; the app suggests re-measuring with the outside jaws rather than the inside jaws. The user retakes it; status goes to `Verified within U`.
8. **Review (3 min).** A table shows each parameter with provenance (MEASURED / INFERRED), value, U (k = 2), and the instrument and conditions. The photo layer, if enabled, shows the part with dimensions drawn on it.
9. **Export (3 min).** Share sheet: STL and 3MF (to the U1 slicer), CadQuery and OpenSCAD scripts, DXF drawing, project JSON. EXIF/metadata stripped; no network used.
10. **Print and check (outside the app, 30-60 min).** Print on the U1; measure the printed plate with the same caliper; the app offers a "compare print to model" screen that shows the deltas (informational; not a validation claim).

Failure paths the first-day flow must handle: caliper out of range or asleep; reading arrives while the app is in the background; wrong unit (inch vs mm); user taps Accept twice; Bluetooth permission denied; HID caliper typed text arrives in a different layout (parse failure -> manual entry with the raw string preserved).

---

## 10. Dependencies and gating

| MVP element | Needs | Gating experiment |
|---|---|---|
| Sylvac driver | Sylvac unit, BLE library behind an interface | Exp 1, 2, 3 |
| HID path | HID caliper | Exp 18 |
| Planner and templates | Pure Kotlin module | Exp 9, 10 |
| Real uncertainty | Gauge blocks | Exp 20 |
| Exports | On-device tessellator | Exp 12 |
| Optional photo layer | Board, camera facts | Exp 0, 16 |

---

## Recommendations

1. Define the MVP as Phases 1-3 of the revised roadmap (ROADMAP.md) and put the camera layer behind an explicit gate; do not let board or ARCore work block the planner-to-export path.
2. Ship Sylvac + manual entry as the supported instruments; add HID only if Exp 18 passes; build ESP32 only if both cheap paths fail. Tell the user plainly that "inexpensive Bluetooth caliper" means "HID, degraded" until that is settled.
3. Hard-code the claims policy of section 6 into the product (CI lint on UI strings, provenance badges, "determined, unverified"), because over-claiming is the project's largest credibility risk (R-19).
4. Run the section 8 value test at the first usable build; its outcome should be allowed to change the roadmap.
5. Do not add scanning, AR, or recognition to M1 to make it "feel like the brief"; instead make the template-driven flow excellent and measured.

## Open questions / unverified

- Whether the planner is meaningfully better than pen-and-paper for the owner's real parts (section 8; not tested).
- Whether the owner's actual target parts fit the template set (OQ-21, OQ-23): plates versus shafts priority.
- Which cheap caliper path survives Exp 1/18; this decides whether "inexpensive" is honestly met.
- Whether the Kotlin tessellator handles plates with holes and slots reliably (Exp 12) and whether Snapmaker Orca imports on-device 3MF correctly (U9).
- Bracket and slot templates are worked only at design level; their minimum reading counts are Wave-2 derivations.
- The default uncharacterised U (±0.07 mm) is a synthesis choice between the ±0.04 mm steel budget and the printed-part budget; it is not measured.
- The 30% faster threshold in AC-23 is an arbitrary proposal.
- Whether the ARCore flavour will be allowed to exist in the owner's distribution plan (OQ-22, OQ-25, OQ-33).
