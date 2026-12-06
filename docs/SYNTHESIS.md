# Phase 0 Synthesis — cross-workstream pass

Date: 2026-12-06. Inputs: the seven `docs/workstreams/WS-*-summary.md` files (full docs spot-checked only where noted). Evidence labels as in `workstreams/_RULES.md`.

**Caveat on the whole evidence base.** No workstream ran code on a phone, printed a fixture, or touched a caliper. The shell failed (disk full) late in most workstreams, so some source inspection was replaced by documentation fetches and search-engine summaries. Every numeric accuracy figure in this repo is a PLAUSIBLE/HYPOTHESIS value until the experiments in `EXPERIMENTS.md` replace it.

## 1. Where the workstreams converge

Seven independent investigations arrive at the same reframing of the brief:

| Convergent finding | Sources |
|---|---|
| **The caliper supplies the dimensions; vision supplies identity, association and layout.** Nothing in phone-only sensing (ARCore depth, monocular nets, photogrammetry) reaches the accuracy of a ±0.02–0.03 mm caliper, and depth cannot even see holes/slots on parts under ~100 mm. | WS-D 1–4, WS-F 1, WS-C 2 |
| **A printed fiducial board is the datum** (object frame, scale, camera calibration, near-orthographic photo plane), not ARCore world anchors. | WS-C 5–6, WS-D 3, WS-F 8 |
| **ARCore is optional, proprietary, coarse, and unproven on GrapheneOS Pixel 10.** It may help bridge marker dropouts and give coverage hints; it must never be a hard dependency. | WS-A, WS-C 1–6, WS-G 1–2 |
| **The planner is an identifiability/experiment-design problem on parametric templates**, not a sketch-solver client. | WS-E 1–5, WS-D 5 |
| **Nothing mature exists to fork; the "which measurement next" planner slice appears unoccupied.** | WS-A 1–4 |
| **Cheap "Bluetooth calipers" are mostly BLE HID keyboards;** Sylvac is the only documented GATT family; an ESP32 adapter with our own open profile is the cheap, hackable path. | WS-A, WS-B 1–4 |
| **AGPL-3.0-or-later is workable;** ARCore forces a `foss`/`arcore` flavour split and a §7 permission. | WS-G 1–3 |
| **Learned scan-to-CAD is research-only and licence-poisoned;** do not plan on it. | WS-A 5, WS-D 6 |

**Consequence — the product thesis, restated.** The brief's governing sentence ("point the phone at an object, let the viewfinder decide what to measure…") survives, but the realistic mechanism is: *template-driven, board-registered guided measurement*, where the user (or a light classifier) picks/confirms a part template, the planner derives the minimal reading set, the viewfinder overlays the next reading on a calibrated board-registered view, and a Bluetooth reading is bound to the planned measurement. 3D scanning is an optional context layer, not the foundation.

## 2. Contradictions and how they are resolved (proposed)

| # | Contradiction | Resolution (proposed; see ADR) |
|---|---|---|
| C1 | Brief §11 treats ARCore depth/TSDF as a main route to approximate geometry; WS-D/WS-C say it is cm-level, plane/extent only. | Demote depth to visualisation, coverage hints and a coarse prior. No metrology role. (ADR-003) |
| C2 | Brief §13/§21 puts fiducials in Phase 7; WS-F says board/mat fiducials belong in Phase 2/3; WS-C and WS-D independently need the board. | Board fiducials in MVP; *caliper*-mounted tag tracking stays Phase 7 and behind Exp 13 go/no-go. (ADR-002, ADR-006) |
| C3 | Brief puts CAD interoperability in Phase 6; WS-E says scripts/DXF/STL/3MF are cheap and exact enough for Phase 2. | Export of OpenSCAD/CadQuery/build123d scripts, DXF/SVG, STL, 3MF in Phase 2; STEP/FCStd only via companion. (ADR-005) |
| C4 | Brief treats the planner as "evaluate constraint solvers"; WS-E says sketch solvers treat dimensions as exact, flag noisy redundancy as conflict, return no covariance. | Purpose-built weighted-least-squares estimator in Kotlin Multiplatform; solvers used as Linux test oracles. (ADR-004) |
| C5 | WS-A says HID calipers work via a plain text field; WS-B says use a foreground key sink and that F24 may not reach an Activity. | Both are untested on the target phone. Experiment 1/2 tests both paths; the driver abstraction supports a key-sink *and* a text-field capture mode. (OQ-1) |
| C6 | Brief lists AprilTag/ArUco/ChArUco as peers; WS-F: only AprilTag-class on a 25 mm patch; ChArUco belongs on the board. | Board = ChArUco (calibration + scale); caliper tag = AprilTag tag36h11/tagStandard41h12. OpenCV ArUco default corners need sub-pixel refinement or the apriltag library. |
| C7 | Brief §19 tiers include "mechanical replacement parts"; WS-F/WS-D: caliper-only data reaches clearance fits (~±0.16 mm verification at TUR 4:1) at best. | MVP claims "hobbyist CAD / functional printing"; replacement parts for *clearance* fits only; press/bearing fits explicitly out of scope. (VALIDATION.md) |
| C8 | Brief assumes "Bluetooth calipers" are one class; evidence shows HID-wedge vs vendor GATT vs wired-port adapter. | Three driver families behind one capability interface; Sylvac as reference instrument. (ADR-007) |
| C9 | Brief names `SylvacCalipers` and `Bluetooth-Calipers` as leads; WS-B/WS-G: the former never decoded values, the latter is unlicensed. | Protocol facts only; use the vendor Sylvac sample (MIT) and `sylvac-measure` (Apache-2.0) as references. |
| C10 | Brief lists ScanDot, 3d-recon as leads; WS-A: weeks-old, single-developer, room-scale, one self-describes as unvalidated. | Reference only. Star counts are not a quality signal. |
| C11 | WS-C: Jetpack XR 1.0.0 is stable (2026-10-21) but phone support is documented inconsistently; brief assumed a shared abstraction. | `SpatialPerception` interface with three providers; Jetpack XR provider is FUTURE until probe D-10 passes. |

## 3. Dependency map between findings

- The **board design + calibration** (WS-F) is a prerequisite for the 2D-photo route (WS-D), object-frame annotations (WS-C), scale (WS-D fusion), and tag tracking (WS-F). It is the single most-depended-on artefact and should be Experiment 0.
- **Real caliper uncertainty** (WS-B instrument + WS-F `VALIDATION P1` gauge-block test) feeds the estimator's σ (WS-E) and the fusion examples (WS-D). All worked examples currently use placeholder σ.
- **Planner library licence** depends on solver choice (WS-G ↔ WS-E): own estimator ⇒ MPL-2.0 is available; libslvs ⇒ AGPL.
- **Camera stream** (WS-C ↔ WS-F): ARCore's 640×480 CPU image is too small for tags (≈2.5 mm error vs ≈0.4 mm at 12 MP), so the pipeline needs its own Camera2/CameraX high-res stream. Whether ARCore can coexist (Shared Camera) is unverified (D-1/D-2) and drives whether ARCore is useful at all.
- **Companion** (WS-G) value concentrates in STEP/FCStd generation (WS-E) and optional photogrammetry (WS-D); the phone must be fully useful without it.

## 4. Unverified-assumption register (top items)

| ID | Assumption | Why it matters | First test |
|---|---|---|---|
| U1 | ARCore runs on GrapheneOS + Pixel 10 Pro Fold with sandboxed Play | Decides whether the `arcore` flavour is real | WS-C G-1..G-5 |
| U2 | Cheap BLE HID calipers deliver usable keystrokes to an Android Activity | Decides the cheap-caliper path | Exp 1/2 |
| U3 | AprilTag corner noise ≈0.25 px on the Pixel main camera ⇒ 0.3–0.7 mm jaw tip | Decides Level 4–6 go/no-go | Exp 13 |
| U4 | Near-orthographic ChArUco photo gives ~0.05–0.15 mm in-plane | Decides whether vision can propose *dimensions* or only layout | WS-D experiment (a) |
| U5 | Pixel main-camera minimum focus distance ≤ 25 cm | Working distance for tag/board photos | Device check |
| U6 | Pure-Kotlin estimator is numerically adequate (rank tolerance, mixed units) | Decides KMP vs Rust/UniFFI core | Exp 9/10 |
| U7 | F-Droid/Obtainium handling of an ARCore flavour; AGPL + ARCore AAR legality | Distribution plan | Legal review |
| U8 | Cheap-caliper accuracy ≈ ±0.02–0.03 mm | All uncertainty budgets | Gauge-block test |
| U9 | Snapmaker Orca imports on-device 3MF correctly | CAD export value | Quick import test |
| U10 | Google developer-verification programme impact on sideloaded/GrapheneOS distribution | Distribution | Re-check before release |

## 5. Gaps still open in the research itself

- Reddit, Google Scholar, GitLab, Codeberg search were not reachable by WS-A; the negative finding on prior art is "moderately confident" only. Re-check before publishing the decision memo externally.
- The Hasselt AR-to-CAD thesis, SPATA and ARCAD were not read in full; US 9342743 claims not read (a patent on AR-supported manual measurement incl. calipers needs review before any commercial use).
- No ARCore depth accuracy-vs-distance data for Pixel exists in the literature found; Exp D-depth would be a new data point.
- HARDELL, SHAHE 5101L GATT behaviour unknown; the SHAHE review claiming sniffed protocol was unreadable.
- Wave-1 docs were not independently re-verified by a second pass; wave 2 spot-checks only. Treat unflagged PLAUSIBLE claims with care.

## 6. Proposed decision baseline for wave 2

The wave-2 documents (architecture, data model, UX, experiments, MVP, roadmap, risks) all assume the following unless an ADR says otherwise:

1. **Board-first, ARCore-optional** spatial layer; annotations stored in the object (board) frame. (ADR-002)
2. **Caliper-authoritative dimensions;** vision proposes/associates. Provenance classes `ESTIMATED / MEASURED / INFERRED / ASSUMED` are first-class. (ADR-001)
3. **Template-driven planner** over parametric templates; own estimator in Kotlin Multiplatform; staged measurement ranking; "determined" ≠ "verified". (ADR-004)
4. **Three driver families** (HID wedge, vendor GATT, ESP32 open profile) behind Transport / ProtocolDecoder / Capability interfaces with append-only raw frame log. (ADR-007)
5. **Flavours** `foss` (no GMS/ARCore) and `arcore`; AGPL-3.0-or-later; DCO + §7 permission before outside contributions. (ADR-008)
6. **CAD on device = code generation + DXF/SVG/STL/3MF;** STEP/FCStd = companion. (ADR-005)
7. **Companion** staged C0 (file/CLI) → C1 (LAN job service); optional, never required. (ADR-009)
8. **Tracking ladder:** Levels 1–2 MVP; board fiducials MVP; caliper tag Level 4–6 behind Exp 13. (ADR-006)
9. **Languages:** Kotlin app; KMP common module for planner/estimator/model; native code only for OpenCV (prebuilt) and anything proven necessary; 16 KB page alignment for any `.so`.
