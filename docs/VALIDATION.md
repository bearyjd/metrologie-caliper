# Validation methodology (WS-F, brief §19)

Status: Phase 0 research, 2026-12-06. Companions: [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md), [CALIBRATION.md](CALIBRATION.md), [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md). `[n]` = [sources/WS-F.md](sources/WS-F.md). Labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

This document is a **design for testing**, not test results. No measurements were taken. Every numeric acceptance threshold is a proposal; where a number comes from a standard or datasheet it is labelled, and where I recalled a standard's value without re-fetching I say so. Standards (ISO 5725, ISO 10360, VDI/VDE 2634, ISO 3650, ISO 13385-1, ISO 286, GUM) are used for *concepts* and *vocabulary*; **this project does not claim conformance to any of them.**

---

## 1. Principles

1. **Three separate accuracies — never conflate them (brief §12):**
   - **Instrument accuracy**: what the caliper reading says about the part (±0.02–0.03 mm class).
   - **Association/tracking accuracy**: whether the right reading is attached to the right feature (mm-class, [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md)).
   - **Model accuracy**: how close the reconstructed CAD is to the object, which depends on the inferred/unmeasured dimensions and the estimated geometry.
   A 0.01 mm display increment does not imply 0.01 mm model accuracy.
2. **Distinguish resolution, accuracy, repeatability, and uncertainty.** Resolution = displayed step; accuracy (trueness) = bias against a reference; repeatability = scatter under identical conditions; uncertainty = a stated interval with a coverage factor (GUM-style, k = 2 ≈ 95%).
3. **Independent references.** Reference values must come from something better than the system under test by at least 4:1 (test uncertainty ratio), ideally 10:1. Where no better reference exists (e.g. printed artifacts), state that the test shows *consistency* not *trueness*.
4. **Pre-registered thresholds, raw data retained.** Set acceptance thresholds before running; store raw captures in the project format; report all failures.
5. **No professional metrology claim.** A phone + commodity caliper + printed tag has no traceability chain, no accredited calibration and no ISO 10360-type test. The highest tier we may discuss is limited by the caliper (§2) and the reference artifacts available (§3).

---

## 2. Caliper error budget (the floor for every dimension claim)

### 2.1 Definitions
| Term | Meaning for a caliper | Typical value |
|---|---|---|
| Resolution | Display step | 0.01 mm (0.0005 in) |
| Accuracy (MPE) | Maximum permissible error over a range, vs a reference | Mitutoyo 500-196-30 (0–150 mm): RS Online lists ±0.02 mm [20]; another Mitutoyo-derived table lists ±0.0010 in (~±0.025 mm) — the sources disagree, and a Mitutoyo sheet for another series states accuracy "excluding quantizing error" [20]. A cheap Bluetooth caliper's accuracy was **not verified**; ±0.03 mm is assumed (HYPOTHESIS, WS-B should confirm). The European standard DIN 862 was withdrawn and replaced by DIN EN ISO 13385-1:2020 [32]; I could not retrieve its MPE table. |
| Repeatability | Scatter of repeated readings | Mitutoyo lists 0.01 mm for a solar series [20]; unknown for commodity calipers |
| Quantisation | Digital step; uniform error ±0.5 digit | σ = 0.01/√12 = 0.0029 mm |

### 2.2 Systematic mechanisms specific to calipers
- **Abbe error (VERIFIED principle; magnitude assumed).** A caliper violates the Abbe principle: the scale axis is offset by h from the measuring line. A jaw tilt θ produces an error ε ≈ h·θ. Example: h = 30 mm, θ = 0.02° (0.35 mrad) → 0.0105 mm; θ = 0.1° → 0.052 mm. Jaw play of this size is plausible but not measured.
- **Cosine error.** If the jaw axis is tilted by α from the perpendicular between two parallel faces of true separation W, the reading is W / cos α, i.e. it reads long and the error is always positive (for a cylinder or ball the reading follows a chord and is not described by this formula). For W = 50 mm: α = 1° → +0.0076 mm; 2° → +0.030 mm; 5° → +0.19 mm (arithmetic). Operator-dependent; the largest user-controllable error.
- **Jaw force/contact.** Metal parts: elastic deflection and jaw bending ~0.01–0.02 mm per few newtons of variation (HYPOTHESIS, not measured here); **soft or 3D-printed parts compress more**: for FDM PLA/PETG with a poorly controlled grip 0.02–0.1 mm is plausible. Use the friction thumb-wheel/ratchet consistently and specify the same force in tests.
- **Edge/geometry contact.** Rounded edges, burrs, chamfers, FDM layer lines and bulging "elephant foot" make the jaw touch a peak; surface texture adds ±0.02–0.05 mm of apparent size for printed parts (PLAUSIBLE).
- **Temperature.** Steel α ≈ 11.5e-6 /K, PLA ~ 70e-6 /K (typical datasheet value; PLAUSIBLE). If part and caliper are both at 25 °C instead of 20 °C: steel part error ≈ 0.006 mm per 100 mm; a PLA part vs a steel caliper ≈ (70–11.5)e-6 × 5 × 100 mm = 0.029 mm. Warm hands and sunlight can add several kelvin to the part.
- **Zero offset.** Slider drift, dirt on jaws, and zero set on a dirty edge give a constant offset of 0.01–0.03 mm; check zero before each session; for step/depth modes verify with gauge blocks ([CALIBRATION.md](CALIBRATION.md) §3.4).
- **Slider/beam play, wear, and battery/ADC noise:** small, include as repeatability.

### 2.3 Worked example (assumptions explicit)
Steel part, nominal 50 mm, careful use, commodity-to-good caliper:

| Component | Distribution | Standard uncertainty u (mm) |
|---|---|---|
| Quantisation 0.01 mm | rectangular ±0.005 | 0.0029 |
| Scale accuracy ±0.02 mm | rectangular | 0.0115 (0.0173 if ±0.03) |
| Repeatability (sd of 10 readings) | normal | 0.008 |
| Abbe (h = 30 mm, θ = 0.02°) | rectangular ±0.0105 | 0.006 |
| Cosine (α ≤ 1°, bias 0..0.0076) | rectangular | 0.0044 |
| Jaw force | rectangular ±0.017 | 0.010 |
| Temperature (±3 K on steel) | rectangular | 0.002 |
| **Combined u_c (root-sum-square)** | | **0.019 mm (0.023 with ±0.03 scale)** |
| **Expanded U (k = 2)** | | **≈ ±0.04 mm (±0.046)** |

For a printed PLA part held with variable force and 5 K warm, add ~0.03 mm (thermal) and 0.02–0.05 mm (compression/surface) → U ≈ ±0.07–0.10 mm. (All HYPOTHESIS: the budget is arithmetic on assumed inputs; **measure** the caliper against gauge blocks, §3, to replace the guesses.)

### 2.4 What caliper accuracy permits (test uncertainty ratio)
With U ≈ 0.04 mm and a typical rule that the measurement uncertainty should be <= 1/4 of the tolerance band half-width (TUR 4:1; GUM/ISO 14253 style guard-banding), a caliper-only measurement can *verify* features with tolerance band half-width >= 0.16 mm, i.e. **roughly IT13 at 18–30 mm** (IT13 = 0.33 mm band; I recalled ISO 286 IT values from memory, not re-fetched: IT11 = 0.13, IT12 = 0.21, IT13 = 0.33 mm for 18–30 mm). It can *report* dimensions to ±0.04 mm (the stated uncertainty) but cannot verify IT7–IT9 fits. **Consequence for the brief's tier "mechanical replacement parts":** only loose/clearance fits are supported by caliper-only data; press fits, bearing seats and tight sliding fits would require a micrometer or gauges (a modular instrument driver, brief §6, makes that a natural extension). Do not state otherwise in the product.

---

## 3. Reference artifacts

| Artifact | Role | Evidence/notes | Cost class (not verified) |
|---|---|---|---|
| **Steel gauge blocks** (ISO 3650 grades K, 0, 1, 2) [31] | Primary length reference; calibrate the caliper at 5–6 points (e.g. 5, 25, 50, 75, 100, 150 mm), test jaw parallelism and zero | ISO 3650 defines calibration grade K and grades 0, 1, 2 (page reviewed 2025); distributor catalog summary: grade 0 for testing measuring devices, grade 1 for checking gauges, grade 2 for workshop setting [33]. Block tolerance (sub-micron to ~1 µm class at <= 100 mm; recalled, not fetched) is far below caliper uncertainty (~20–40 µm), so even grade 2 is adequate. A distributor listed a 25 mm grade 0 block at US $75.53 and a 47-piece grade 0 set with an implausible per-piece price: prices were inconsistent, **check vendors** | single blocks to sets |
| **Pin gauges** (metric 0.01-step sets) | Inside/hole diameter references; check inside-jaw mode | Generic; no source fetched | Low–medium |
| **Setting rings / ring gauges** (25, 40 mm) | Inside-mode check, cylinder reference | Generic; no source fetched | Medium |
| **Micrometer + setting standard** (0–25 mm) | Second instrument with ~±0.002–0.004 mm class; used to transfer values to printed artifacts | Generic | Low–medium |
| **Precision spheres/ball bar** (steel/ceramic balls in a rigid bar) | Sphere spacing / probing error per VDI/VDE 2634 concept; low-cost calibrated artefacts are explicitly part of that guideline [28] | Spacing certified only to the caliper level unless measured elsewhere | Low |
| **Machined plates/brackets** from an online CNC service with an inspection report | "Mounting plate" test objects with known hole centres | Report accuracy depends on vendor (not verified) | Medium |
| **3D-printed artifacts** | Pipeline consistency, association tests, occlusion/texture tests | Dimensions *measured* with micrometer/caliper; unknown trueness; creep/warp [23]; see [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md) | Cheap |
| **Anodised/ polished/ glossy and textureless objects** | Reflective and textureless surfaces for scan/feature tests | Realism, not accuracy | Cheap |

Hierarchy: gauge blocks and a micrometer define the reference; machined artifacts and printed artifacts are *transfer artifacts* with uncertainties from the instrument used to measure them. Never claim trueness to better than the reference × TUR.

---

## 4. Measurement-system concepts adapted

| Concept | Source | Adaptation here |
|---|---|---|
| Trueness vs precision; repeatability vs reproducibility conditions | ISO 5725-1:2023 (accuracy of measurement methods/results, Part 1 general principles; edition 2, 2023-07) [30] | Report bias (trueness) and sd under repeatability (same operator, device, session) and intermediate precision (different days/operators/orientations) separately |
| Gauge R&R | AIAG MSA practice (not fetched); crossed design | Use for caliper+operator and for "reading → feature association" as an attribute study |
| Length measurement error `E`, repeatability `R`, MPE concept; tests at multiple positions | ISO 10360-2 defines E0/E150 with a calibrated test length at 7 positions and 5 lengths (ZEISS summary) [29]; ISO 10360-8 covers CMMs with *optical distance sensors* but only Cartesian CMMs unless the parties agree [29] | Borrow: test known lengths at many positions/orientations, report E and R; **not applicable as a compliance test** |
| Probing error (form + size), sphere-spacing error, plane-spacing error, length measurement error; multi-view systems; low-cost artefacts | VDI/VDE 2634 Parts 1–3 [28] | Adopt for the scan/reconstruction tests (Phase 5): sphere plates and gauge bars placed at ≥ 10 positions, probing error = radial spread vs best-fit sphere; sphere spacing error vs reference distance |
| Uncertainty budget and guard banding | GUM / ISO 14253 (not fetched) | Report U (k = 2) and use it in pass/fail decisions with guard bands |

### 4.1 Gauge R&R design for this project (PLAUSIBLE)
- **Caliper+operator study (Phase 1):** crossed, 10 parts (gauge blocks and printed/machined items spanning 3–100 mm) × 3 operators × 3 repeats = 90 readings (standard industry layout). If only one operator is available, treat *sessions on different days* and *re-grips* as the reproducibility factor and say so. Report repeatability sd, reproducibility sd, %GRR relative to the tolerance (or study variation) and number of distinct categories. Common industry guidance (not re-verified here): %GRR < 10% good, 10–30% marginal, > 30% unacceptable; ndc >= 5.
- **Association study (Phase 2/7):** attribute agreement analysis — operator labels the intended feature; app proposes association; compute accuracy and Cohen's kappa.

---

## 5. Statistical design: how many repeats, how many orientations

### 5.1 Repeats for a standard deviation (chi-square, 95% two-sided CI for σ as multiples of the sample sd s)
| n | df | CI factor on s |
|---|---|---|
| 10 | 9 | 0.69 – 1.83 |
| 20 | 19 | 0.76 – 1.46 |
| 30 | 29 | 0.80 – 1.34 |
| 50 | 49 | 0.84 – 1.25 |
(computed: sqrt(df/chi2_{0.975}) and sqrt(df/chi2_{0.025}))

→ Use **n >= 10** repeats per condition for a first look, **n = 30** for numbers that go into a table.

### 5.2 Repeats to detect a bias δ
n ≈ 7.85 (σ/δ)² for 5% two-sided, 80% power. If σ = 0.010 mm and the bias to detect is 0.010 mm → n = 8; σ = 0.020, δ = 0.010 → n = 31.

### 5.3 Trials to demonstrate a success rate (e.g. association correct)
For zero failures in n trials the one-sided 95% lower confidence bound on the success rate is 1 − 0.05^(1/n): n = 59 → ≥ 95%; n = 299 → ≥ 99%. With f failures use the exact binomial (Clopper–Pearson) bound. The Level 6 target in INSTRUMENT_TRACKING (≥ 95%, ≥ 200 trials) is only borderline demonstrated with ~5 failures in 200 (one-sided 95% lower bound ≈ 95%, normal approximation); with more failures the claim fails. Report the CI, not the point estimate.

### 5.4 Orientation/pose coverage
- **Caliper tests:** orientations of the part in the jaws: at least 4 (0/90 deg, two rolled), plus 3 jaw-tilt conditions (0, ~2, ~5 deg) to estimate cosine/Abbe sensitivity.
- **Tracking tests:** space-filling design over distance {25, 32, 40 cm} × tilt {15, 30, 45, 60 deg} × roll {0, 90, 180 deg} × lighting {50, 300, 1000 lux; directional glare} × 30 static frames per cell (180–400 cells; random subsets in Phase 7).
- **Scan/reconstruction tests:** 3 orientations of each artifact on the stand/turntable × 5 repeated scans; 3 lighting conditions; 3 surface classes (matte, glossy, textureless) per VDI/VDE 2634-Part 3 style position-dependence tests (≥ 10 positions of a sphere plate).
- Blocking by day to estimate intermediate precision; randomise order.

### 5.5 Agreement analysis
Prefer **Bland–Altman** (mean difference ± 1.96 sd, vs mean) and residual plots against distance/tilt, not only RMSE. Report bias, sd, 95% limits of agreement, max error, and counts of outliers (> 3σ).

---

## 6. Metrics (brief §19) with definitions

| Metric | Definition | Reference | Notes |
|---|---|---|---|
| Absolute dimensional error | measured − reference (mm), per feature | gauge block/micrometer value | Report bias and U |
| Relative error | absolute / nominal (%) | same | Used for tier T0/T1 |
| Repeatability | sd of n repeats (same conditions) | — | §5.1 |
| Reproducibility/intermediate precision | sd across days/operators/orientations | — | §4.1 |
| Scale drift | change in recovered board pitch / known length over a session | caliper-verified pitch | Target < 0.15% |
| Camera pose drift (SLAM) | position error vs a stationary fiducial at t = 0 vs t = 60 s, plus return-to-start error | board in view | WS-C's domain |
| Feature recognition | precision/recall/F1 per feature class; IoU/parameter error (hole diameter, plane normal) | labelled ground truth (CAD of the artifact) | ≥ 30 objects |
| Point-cloud registration error | RMS of nearest-point residuals after best fit; also vs reference mesh/CAD | reference geometry | VDI 2634-style probing error for spheres |
| Reconstruction error | RMS/max signed distance model ↔ reference; per-dimension error for planned features | reference | |
| Marker tracking accuracy | static jitter (sd) of tag pose; accuracy vs touched seats; flip rate | touch plate | INSTRUMENT_TRACKING §7 |
| Calibration stability | spread of calibration parameters across repeats and over weeks; recompute reprojection RMS after N days | — | CALIBRATION §6 C5/C7 |
| Association error | confusion matrix of intended vs assigned feature; false auto-capture rate | operator label | §5.3 |
| Constraint consistency | reduced χ² of the solved model given measurement uncertainties; max normalised residual | solver | Expect ~1 if U is honest; > 3 flags a wrong reading/association |
| Processing latency | p50/p95 end-to-end (reading → UI update; frame → tag pose) | device clock | Log |
| Battery | % per 10 min (screen on, camera, BLE) in a controlled session | battery stats | Log |
| Thermal | `PowerManager` thermal status transitions (API 29), skin/battery temperature, throttling events over 20 min | device | Log |

Conditions to stratify results by: lighting (dim 50 lux, office 300–500 lux, bright 1000+ lux, mixed colour temperature, directional glare); surfaces (matte, anodised, polished/reflective, black, transparent, textureless); hand occlusion; room temperature.

---

## 7. Accuracy tiers and per-tier criteria

Quantities are **95% limits of the error (|bias| + 2σ) on the stated feature class**, evaluated against an independent reference at least 4× better. These are proposals for the project, not industry definitions.

| Tier | Intended use | Achievable by | Proposed criterion | Evidence status |
|---|---|---|---|---|
| **T0 Rough spatial measurement** | AR tape-style dimensions, plan a measurement | Camera/AR only | ≤ ±5 mm or ±2% (greater) at 0.3–1 m on box edges | Plausible from phone AR in general (WS-C to verify); no data here |
| **T1 General 3D scan** | Visual replica, bounding volume | Depth/photogrammetry, board scale | surface RMS ≤ 1–2 mm vs reference on 50–300 mm objects; scale error ≤ 0.5% | Hypothesis; WS-E |
| **T2 Hobbyist CAD** | Reconstruct a bracket in FreeCAD | Instrument-measured primary dimensions + inferred secondary | measured dims U ≤ ±0.2 mm; inferred dims flagged and ≤ ±1 mm | Caliper alone supports this (§2) |
| **T3 Functional 3D printing** | Printable replacement with FDM tolerances | Caliper readings carried through unchanged | measured dims U ≤ ±0.1 mm (steel parts), ±0.1–0.15 mm (printed/soft); **app-induced error ≤ 0.01 mm** (round-trip) | Supported by caliper uncertainty of ±0.04–0.10 mm (§2.3) |
| **T4 Mechanical replacement (clearance fits)** | Housings, brackets, loose slip fits | Caliper + disciplined technique + gauge checks | measured critical dims U ≤ ±0.05 mm after caliper verification against gauge blocks (Table in §8); **press/bearing fits not claimed** without micrometer/gauge instruments | Marginal: needs verified caliper, good technique; budget §2.3 gives ±0.04 |
| **T5 Professional metrology** | Traceable inspection, tolerance acceptance | Not this system | **No claim.** Prerequisites: accredited calibration, uncertainty budget, ISO 10360-type tests, controlled environment | None; explicitly out of scope |

### 7.1 Per-phase quantitative acceptance (brief §21)

| Phase | Deliverable | Quantitative acceptance (proposed) | Evidence to collect |
|---|---|---|---|
| **1 Connected foundation** | BLE caliper capture, local projects, provenance, CSV/JSON export | (a) ≥ 99.9% of 500 captured readings equal the displayed value (human spot-check of 100 + automated range check); (b) reconnect success ≥ 95% after 20 forced disconnects; (c) zero lost/duplicated readings in 200 button-triggered captures; (d) export→import round trip bit-exact incl. raw bytes and timestamps; (e) caliper characterised vs gauge blocks (§8): bias and U at 6 points recorded in the project | Gauge-block calibration table, Gauge R&R (§4.1) |
| **2 Visual guidance** | Photo annotations, manual feature selection, guided sequences, dimensioned sketches | (a) 100% of recorded dimensions in sketch equal the stored reading (no rounding drift > 0.005 mm); (b) association by user confirmation: wrong-feature rate ≤ 2% in a 100-measurement usability test; (c) sketch overlay position on photo within 3 px or 1% of image width | Usability test, round-trip checks |
| **3 Spatial** | ARCore anchors, camera poses, object-relative tracking | (a) AR measure on boxes: T0 limits (≤ ±5 mm / 2%) in ≥ 95% of 50 trials; (b) object-frame drift ≤ 3 mm over 60 s walkaround with a stationary board (hypothesis, WS-C refine); (c) relocalisation within 2 s after occlusion in ≥ 90% of trials; (d) board-based scale error ≤ 0.3% | WS-C numbers; board scale test |
| **4 Planning** | Simple feature recognition, planner, completeness tracking | (a) planner reaches a fully constrained model for ≥ 95% of 30 reference objects (blocks, plates with holes, cylinders); (b) number of requested measurements ≤ expert minimum + 1 in ≥ 90% of objects; (c) feature classification precision/recall ≥ 0.9/0.8 on the same set; (d) inconsistent-reading detection: injected 0.5 mm errors flagged with ≥ 90% sensitivity at ≤ 5% false alarm | WS-F/ planner tests |
| **5 Scan + constrained reconstruction** | Point clouds, primitive fit, fusion | (a) T1: surface RMS ≤ 2 mm, scale error ≤ 0.5% on 3 test artifacts × 5 repeats; (b) fusion: constrained features match readings within the reading U (0.04 mm); **unconstrained geometry changes ≤ 0.1 mm** when one reading is added; (c) probing error (sphere) ≤ 1 mm, sphere-spacing error ≤ 1 mm (VDI-style concept); (d) reduced χ² of constraint solve in [0.3, 3] | Gauge/ball-bar artifacts |
| **6 CAD interoperability** | FreeCAD/OpenSCAD/CadQuery/STEP export | (a) Exported parametric dims equal stored readings to 0.001 mm; (b) opens and rebuilds in FreeCAD/CadQuery without errors in 100% of test models; (c) printed-part fit test: ≥ 90% of printed replacements fit the original mating part at T3 tolerances on first print; (d) STEP is a B-rep solid with named parameters (not mesh-converted) | Fit tests with gauges/mating parts |
| **7 Tracked instruments** | Fiducials, pose, jaw tracking, association | Levels 4–6 criteria in [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md) §7: detection ≥ 95%, jitter ≤ 0.3 mm lateral/0.8 mm depth; touch RMS ≤ 1.0 mm (95th ≤ 2.0 mm); association ≥ 95% (CI lower bound ≥ 90%) for ≥ 10 mm spacing; false auto-capture ≤ 1% | Exp 13–15 |
| **8 Advanced / XR** | XR, hands-free, multi-instrument | Latency p95 ≤ 100 ms reading→annotation; 30-minute session without thermal status ≥ SEVERE; hands-free capture success ≥ 95% in 100 trials | Device logs |

The thresholds in Phase 3–8 are placeholders for the owning workstreams to refine; WS-F's contribution is the *method* (n, CIs, references) and the Phase 1/2/5/6/7 numbers.

---

## 8. Test protocols (concrete)

### P1 Caliper characterisation (Phase 1)
1. Environment: 20 ± 2 °C, instrument and blocks acclimated 2 h; clean jaws; zero on closed jaws; note battery.
2. Steel gauge blocks at 5, 25, 50, 75, 100, 150 mm (or nearest available); 10 readings each, re-seating between readings; also 5 readings at 3 jaw-tilt conditions.
3. Compute bias and sd per length; fit bias vs length; combine into a per-instrument correction (optional) and into U(k=2); store in the project.
4. Repeat in inside mode (setting ring/pin gauge pairs) and depth mode (block on flat).
5. Compare against the vendor's claim; if bias exceeds the claim, record it.

### P2 Pipeline consistency (Phases 1–6)
Measure printed artifacts with micrometer (reference) and with the system; Bland–Altman. Feature-parameter errors (hole diameter, spacing) per feature class.

### P3 Tracking accuracy (Exp 13/14)
Touch plate ([PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md) §2.2), calibrated plate geometry (seat spacing measured with the caliper), 100+ poses, RMS/95th percentile 3D error; plot error vs distance, tilt, roll, lighting; report ambiguity flip rate (frames whose pose differs from the correct branch by > 20 deg).

### P4 Association (Exp 15)
Plate with features at 5, 10, 20 mm spacings; blinded target list; 200 trials with random targets; confusion matrix, CI.

### P5 Scan/reconstruction (Phase 5)
Sphere plate/ball bar (≥ 10 positions) for probing and spacing errors; stepped block and mounting plate with holes for feature-parameter errors; reflective and textureless objects; 3 lighting conditions; compare against a reference mesh or gauge-block-derived lengths.

### P6 Printed-replacement fit (Phase 6)
Print from the exported model; measure the print with the caliper; compare against the original (consistency) and test fit with mating parts/gauges.

### P7 Soak: battery/thermal/latency
20-minute guided session with camera + BLE; log battery %, thermal status, frame time, BLE notification gaps.

### P8 Calibration stability
Weekly quick-check (CALIBRATION §2.4) for 4 weeks.

---

## 9. Evidence ledger: what exists vs what is hypothesis

| Claim | Status | Source |
|---|---|---|
| Caliper accuracy ±0.02 mm class for a good 150 mm caliper | DEMONSTRATED (vendor listing; sources disagree on ±0.02 vs ±0.025 mm) | [20] |
| Accuracy of a commodity Bluetooth caliper | **Not verified** | — |
| DIN 862 replaced by ISO 13385-1:2020 | VERIFIED (standards catalogue) | [32] |
| AprilTag family most accurate in two independent comparisons | DEMONSTRATED (author-run and synthetic) | [2][3] |
| Tag pose error vs distance/tilt/tag px for a 25 mm tag with this phone | **HYPOTHESIS** (computed model) | INSTRUMENT_TRACKING §4 |
| Tip/jaw localisation ~1 mm | **HYPOTHESIS** | INSTRUMENT_TRACKING §4.5 |
| Pivot calibration precision ~0.25 mm with commercial tracker | DEMONSTRATED (summary of Yaniv 2015) | [14] |
| Creaform HandyPROBE 0.030 mm point accuracy | DEMONSTRATED (vendor, summary only) | [13] |
| PLA creep depends on layer height/infill/pattern | VERIFIED (study abstract) | [23] |
| Snapmaker U1 accuracy ±0.1 mm | Third-party anecdote; official spec silent | [27] |
| Any professional-metrology claim | **No evidence; not claimed** | — |

---

## Recommendations

1. Characterise the caliper first (P1): without gauge-block data no accuracy claim can be made. Buy at least a few steel gauge blocks (grade 1 or 2 is adequate), a pin-gauge set, a ring, and a micrometer with setting standard as the project's reference kit.
2. Publish every dimension with an uncertainty and conditions (instrument, mode, temperature, operator, date), using the §2.3 budget as the default until P1 data replaces it; store the correction and U in the project.
3. State the supported tiers plainly in the product: T2–T3 supported by caliper data; T4 only for clearance fits with verified instruments; **no T5**. Tell users that press/bearing fits need micrometers/gauges.
4. Adopt the statistical design: n >= 10 repeats for exploration, n = 30 for reported repeatability, >= 59 zero-failure trials for a 95% association claim (299 for 99%), Bland–Altman analysis, CIs always.
5. Borrow concepts from VDI/VDE 2634 (probing error, sphere spacing, length error with low-cost artefacts) and ISO 10360 (length measurement error at multiple positions) for the scan and tracking tests, but never claim compliance.
6. Use printed artifacts only as measured transfer artifacts or for pipeline-consistency tests; never as trueness references.
7. Pre-register thresholds per phase before testing; keep raw data in the project format; run P7 (battery/thermal/latency) on the Pixel from Phase 3.
8. Run the Gauge R&R early (Phase 1) so operator technique (cosine, force) is quantified and coached via UX.

## Open questions / unverified

- Actual accuracy and repeatability of the target commodity Bluetooth calipers (WS-B).
- ISO 13385-1 MPE tables, ISO 286 IT values, ISO 3650 block tolerances, AIAG %GRR thresholds: recalled or summarised, not retrieved; verify before citing.
- Real jaw-force, Abbe and cosine magnitudes for the chosen caliper; magnitude of FDM surface/compression effects.
- Reference cost/availability of gauge blocks, pin sets and rings (prices from distributor listings were inconsistent).
- Whether a printed ball bar/sphere plate can be certified well enough for scan tests below ~0.3 mm.
- Phase 3–8 thresholds depend on other workstreams' measurements (ARCore drift, scan accuracy, XR latency).
- Applicability of ISO 10360-8 to non-Cartesian, hand-held optical systems: parties would have to agree; not applicable by default [29].
