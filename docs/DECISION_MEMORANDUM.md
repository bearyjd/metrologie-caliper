# Métrologie — Phase 0 Decision Memorandum

Date: 2026-12-06. Status: **proposed for owner review**. Basis: seven wave-1 research workstreams, three wave-2 synthesis passes, `SYNTHESIS.md` (including its section 7 amendments).

## Read this first: how strong is the evidence?

Phase 0 produced a large body of **desk research, no measurements**. No agent ran code on a phone, touched a caliper, printed a fixture or benchmarked anything; the shell failed (disk full) late in most workstreams, so some source inspection was replaced by documentation fetches and search-engine summaries. Every accuracy figure below is PLAUSIBLE or HYPOTHESIS unless marked VERIFIED. Several negative findings (e.g. "nobody has built this") rest on searches that could not cover Reddit, Google Scholar, GitLab or Codeberg. Treat this memo as a **well-sourced plan for what to test**, not as proof of feasibility.

## Bottom line

**Métrologie is viable as a guided-measurement notebook with a planner and parametric exporter, and that product is not currently offered by anything found. It is not currently supported by evidence as "point the phone at an object and the app decides what to measure".** The research converged on one reframing: the caliper supplies the dimensions (a phone cannot approach its accuracy), a printed fiducial board supplies the datum, and vision's job is identity, layout and association. The next step is a 2–3 week measurement phase (Phase 0b), not production code.

## The 23 questions

| # | Question | Answer | Evidence strength |
|---|---|---|---|
| 1 | Does an existing app already accomplish this mission? | **No product, repo or paper found** that combines Bluetooth calipers, phone camera, AR guidance and constraint-based CAD. | Moderate: negative result; Reddit/Scholar/GitLab/Codeberg unsearched; three items (Hasselt thesis, SPATA, ARCAD) read only as summaries. Re-check before any "first" claim (A16). |
| 2 | Closest existing product? | No close one. Fragments: *Blind-Calipers* (MCP "request a measurement" loop, MIT, 8 days old, no geometry); *InstrumentInput* (caliper reading into a FreeCAD sketch field); *ARCAD* (hackathon, Snap Spectacles + BT calipers); closed cloud scan-to-CAD (*NoviVision*, *Backflip*) with no instrument input. Phone measurement apps (Polycam etc.) are scan/AR-only. | Moderate |
| 3 | Which projects to reuse or fork? | **Fork none.** Everything mature enough is a library: OpenCV (Apache-2.0; ChArUco, PnP, calibration), AprilTag (BSD-2), Kable or Nordic BLE (Apache-2.0/BSD-3) behind our own interface, Filament/SceneView (Apache-2.0, optional), COLMAP (BSD-3) and CadQuery/build123d/FreeCAD on the companion. Reference only: Sylvac vendor sample (MIT), `sylvac-measure` (Apache-2.0), the Digimatic readers, `D-POINT`. ScanDot/3d-recon/ReMeasure are weeks-old, single-developer, room-scale. | Moderate–strong |
| 4 | What is novel or underserved? | The **measurement planner** slice: which dimension next, tracked constraint state, "determined ≠ verified", provenance and uncertainty on every number, redundancy checks — field has reinvented "caliper into CAD field" for a decade without it. Second: a **calibrated-board near-orthographic photo** as the accurate phone-only route for plates/brackets. | Moderate (PLAUSIBLE) |
| 5 | Is the guided viewfinder technically feasible? | **Board-registered guidance: plausible, untested** (Exp 0, 4, 7, 16). **Free-space AR guidance without a board: not supported by evidence** (ARCore anchors are session-local; drift is cm–m; 1° pose error ≈ 5 mm overlay at 0.3 m). | PLAUSIBLE |
| 6 | Can the app determine required measurements for simple objects? | **Yes for parametric templates** (plate with holes, block, cylinder/shaft, bracket, slot), via identifiability analysis on named parameters. Hand-computed: 4-hole plate needs 8 readings for 8 parameters. Not demonstrated in code; Exp 9/10 decide pure-Kotlin vs Rust numerics. | PLAUSIBLE (hand-computed) |
| 7 | Can physical measurements constrain smartphone-derived geometry? | **Yes in parameter space** (soft-constraint weighted least squares with covariance; hard at export; scale from a caliper-verified board). **No for deforming meshes** — never attempted. Worked: 8.3 mm estimate + 8.02 mm reading → 8.023 ± 0.020 mm. | PLAUSIBLE; numbers use placeholder σ |
| 8 | Can inexpensive Bluetooth calipers be reliably integrated? | **Unproven.** Cheap models are mostly BLE HID keyboards (iGaging 100-700-B06 types "F24 ␣ value"): usable only as a manual-confirm key sink, no units/resolution, no streaming; whether F24 reaches an Activity is untested. No public GATT reverse engineering of any cheap caliper found (nothing at all on HARDELL). The reliable path is Sylvac (documented GATT) or an ESP32 adapter on a wired port. | Strong for the negative, untested for HID |
| 9 | Best initial development caliper(s)? | **Reference: used Sylvac S_Cal EVO BT Smart** (≈ EUR 90 used, 224 new; vendor-published protocol, two matching implementations read). **Cheap probes** (bought only to run Exp 1/2/18): SHAHE 5101L (≈ GBP 35), iGaging 100-700-B06 (≈ USD 65). **Fallback:** ESP32-C3 + wired Digimatic/24-bit caliper with our own open GATT profile. Prices are retail-snippet figures, unchecked. | Moderate |
| 10 | What can run entirely on Android? | Drivers, planner/estimator, project store, template guidance, photo annotation, OpenSCAD/CadQuery/build123d script, DXF/SVG export; board PnP and ChArUco photo analysis with OpenCV; STL/3MF with an on-device tessellator (not prototyped). | PLAUSIBLE |
| 11 | What works on GrapheneOS? | Pixel 10 Pro Fold is officially supported. BLE and camera need no Google services (PLAUSIBLE, untested). **ARCore is unproven** — needs sandboxed Google Play + "Google Play Services for AR"; install broke in early 2025, fixed 2025-03, reported broken again on Pixel 8 builds in 2026; no report of ARCore tracking on a Pixel 10 under GrapheneOS. GrapheneOS's Sensors toggle silently zeroes IMU data; the app must detect it. | Strong for the gap |
| 12 | What requires an external workstation? | STEP and FreeCAD (FCStd) output, dense photogrammetry (COLMAP; OpenMVS is AGPL), GPU AI inference, headless CAD validation. Value is unproven: Snapmaker Orca imports STL/3MF/STEP, so STEP is not needed for printing. Build only after a value test (A14). | Moderate |
| 13 | What accuracy does the evidence support? | See table below. Net: **the caliper sets the accuracy of directly measured dimensions** (≈ ±0.035–0.044 mm expanded, if the instrument meets spec — unverified); phone-only geometry has no verified sub-mm evidence. | Mixed |
| 14 | Can printable fiducials enable useful instrument tracking? | **For "which feature are the jaws touching": plausibly yes** (hypothesised 0.3–0.7 mm 1σ jaw-tip at 25–40 cm with a 25 mm AprilTag, **only** with a ≥1080p stream; a two-face "roof" mount avoids the face-on ambiguity). **For dimensions: no, and not needed.** No open-source marker-tracked caliper found. Exp 13 (3-day spike) decides. | HYPOTHESIS |
| 15 | Which geometric constraint solver? | **None as the core.** A purpose-built weighted-least-squares estimator over parametric templates (Kotlin, JVM-first, KMP-disciplined), because sketch solvers treat dimensions as exact, flag noisy redundancy as conflict and return no covariance. Use libslvs (GPLv3), planegcs (LGPL-2.1+) and ezpz (MIT) as **test oracles** and possible later export targets. Avoid ISOtope (Elastic License). | Moderate (source-inspected) |
| 16 | Which CAD generation approach? | **Code generation on device**: OpenSCAD, CadQuery and build123d scripts with named parameters and provenance comments, plus DXF/SVG; STL/3MF on device as a gated goal. STEP/FCStd (FreeCAD macro with a DoF == 0 assertion) via the optional companion. "Editable parametric CAD" means the script/FreeCAD model, **not** a mesh wrapped in STEP. | Moderate–strong |
| 17 | What should the MVP contain? | A guided measurement notebook: template choice → planner → caliper capture (Sylvac GATT; HID if Exp 18 passes; manual always) → provenance/uncertainty → completeness (determined vs verified) → script/DXF/SVG/STL/3MF/JSON/CSV export; `foss` flavour, no INTERNET. Camera is optional and off the critical path. See `MVP.md` (24 acceptance criteria). | — |
| 18 | What is explicitly excluded from the MVP? | Scanning, photogrammetry, depth geometry, learned scan-to-CAD, automatic recognition, ARCore anchors/persistent AR, caliper tracking (Levels 4–6), XR, companion, inspect mode, professional-metrology claims, and replacement-part claims beyond tiers T2–T3. | — |
| 19 | Largest unresolved technical risks? | (1) Cheap-caliper path may not exist without ESP32 hardware (R-01/R-02). (2) ARCore on GrapheneOS Pixel 10 unproven. (3) Caliper actual accuracy unmeasured; all σ are placeholders. (4) Camera calibration/intrinsics stability (OIS, focus) on the Pixel. (5) Pure-Kotlin numerics. (6) ARCore-in-AGPL licence legality. (7) Accuracy over-claiming. 37 risks in `TECHNICAL_RISKS.md`. | — |
| 20 | First five experiments? | **Exp 20** caliper vs gauge blocks; **Exp 0** board + calibration artefact; **Exp 16** ChArUco near-orthographic photo accuracy; **Exp 1/2/3** BLE bring-up on the Pixel/GrapheneOS; **Exp 19** ARCore on GrapheneOS. Planner Exp 9/10 run in parallel as a software-only track. | Scored method in `EXPERIMENTS.md` |
| 21 | Architectural decisions needed before implementation? | ADR-0001…0010 (proposed): caliper-authoritative dimensions; board-first/ARCore-optional; depth as coarse prior; own estimator; CAD codegen; tracking gates; driver families; licence/flavours; companion staging; project format/storage. Plus owner decisions: DCO vs CLA, licence confirmation, template priority, hardware purchase (OQ-17..22). | — |
| 22 | Is Métrologie technically viable? | **Viable as scoped (guided notebook + planner + exporter): yes, with moderate confidence, pending Phase 0b.** Viable as the brief's headline (auto-recognise, scan, decide): **not shown**, and several pieces are contradicted by evidence (depth too coarse for small features; learned scan-to-CAD licence-blocked). | Moderate |
| 23 | Is there a better approach to the same UX? | Yes, and it is the recommendation: **board-first, template-driven, caliper-authoritative**, with free-space AR/scanning as optional layers. | Moderate |

### Accuracy evidence (Q13)

| Source of a dimension | What evidence supports | Label |
|---|---|---|
| Calibrated caliper, careful technique | ±0.02 mm-spec caliper → U ≈ 0.035 mm (k=2, NPL worked budget); ±0.03 mm → ≈ 0.044 mm (scaled); repeats ≥ ≈ 0.015 mm (1σ); inside jaws on small holes add B²/(2d) error (0.016 mm at 8 mm, 0.042 mm at 3 mm). Applies if the owner's caliper meets spec — **not measured**. | VERIFIED method, UNVERIFIED instrument |
| Caliper-only verification | ≈ ±0.16 mm at TUR 4:1 (IT13): hobbyist CAD, functional printing, clearance fits. Press/bearing fits need micrometers/gauges. | PLAUSIBLE |
| ChArUco near-orthographic photo | ≈ 0.05–0.15 mm in-plane for plates/brackets, from a derived budget; two error terms (face height above board plane, hole-edge parallax ≈ 1 mm) | HYPOTHESIS |
| ARCore depth | "Best at 0.5–5 m"; no mm-level Pixel data; cannot see holes/slots/chamfers on parts < ~100 mm | VERIFIED limit, no accuracy data |
| LiDAR phones (comparator) | ≈ ±1 cm, ~5 cm detection limit | VERIFIED (one study) |
| Phone photogrammetry | ≈ 1–5 mm, weak sources | WEAK |
| Monocular metric depth | 4–14 % relative error | VERIFIED (paper) |
| Tag-tracked jaw tip | 0.3–0.7 mm 1σ (full budget 0.6–1.2 mm 3D) at 12 MP; ≈ 2.5 mm at ARCore's 640×480 stream | HYPOTHESIS (own model) |
| Professional metrology | Not supportable | — |

## Recommended decisions (for owner approval)

1. **Adopt the reframed product:** board-first, template-driven, caliper-authoritative guided measurement (ADR-0001/0002).
2. **Run Phase 0b first** (2–3 weeks; `EXPERIMENTS.md` §6 estimates roughly EUR 250–350 for the priced items, with wave-1 prices unchecked. Steel gauge blocks are unpriced and may exceed that alone) before any production code.
3. **License:** AGPL-3.0-or-later for app and companion; planner library MPL-2.0 only if it stays free of libslvs; fixtures CERN-OHL-S-2.0/CC-BY-SA-4.0 (unverified). **Create the `LICENSE` file only after** DCO-vs-CLA and the ARCore §7 permission text are decided; no `LICENSE` file has been added yet (legal review recommended for the ARCore question). The repo is currently public without a licence file, which means all rights are reserved by default.
4. **Ship `foss` first;** `arcore` flavour only after Exp 19 and legal review.
5. **Gate** XR/AR-glasses work on the Tesa patent review and developer-verification status.

## What I could not do

- Verify anything on hardware; run any code; read Reddit/Scholar/GitLab/Codeberg; read three prior-art items in full; read the other claims of US 9342743; confirm several licences (OpenSCAD "or later", ONNX Runtime, OCP, CERN-OHL-S with AGPL); check prices.
- Independently re-verify wave-1 claims with a second pass. Wave 2 spot-checked consistency, not truth.

## Prioritised implementation backlog

The full backlog (≈ 100 stories, S/M/L, acceptance criteria, dependencies) is `BACKLOG.md`. Highest-priority items for subsequent agents, in order:

1. **Phase 0b measurement sprint** (humans + a coding agent): Exp 20, Exp 0, Exp 16, Exp 1/2/3, Exp 19; record results into `EXPERIMENTS.md`.
2. **Planner spike (software-only, parallel):** pure Kotlin/JVM module `planner-core`: templates (plate-with-holes, block, cylinder), estimator, DOF/rank, staged ranking, with Python/NumPy oracle tests (Exp 9/10).
3. **Capture foundation:** `Transport`/`ProtocolDecoder` interfaces, Sylvac decoder, raw-frame replay, HID key-sink, manual entry; GATT/HID inspector.
4. **Project store:** `.metrologie` format, hash-chained JSONL ledgers, export/import round trip.
5. **Exporters:** OpenSCAD/CadQuery/build123d scripts, SVG/DXF; then STL/3MF (gated by Exp 12).
6. **Legal track:** DCO/CLA, §7 permission, licence check list, patent claims, developer-verification check.
7. **Pre-publication prior-art re-check** (Reddit, Scholar, GitLab, Codeberg; read the three unread items).

## Questions the owner must answer

Hardware owned (OQ-17); purchase budget for a Sylvac and ESP32 parts (OQ-18); DCO vs CLA (OQ-19); licence confirmation (OQ-20); plate vs shaft priority (OQ-21); sandboxed Google Play on the test Pixel (OQ-22); whether the companion is wanted at all (OQ-29); repository name settled by the owner as `metrologie-caliper` (OQ-24); owner already owns a GemRed 6" wireless caliper (OQ-17, partial; protocol unverified). Full list: `OPEN_QUESTIONS.md`.
