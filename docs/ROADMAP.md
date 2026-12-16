# Roadmap (Wave 2): challenging the brief's eight-phase sequence

Status: 2026-12-06. Inputs: brief §21 and §22, `SYNTHESIS.md`, WS-A..G summaries, `VALIDATION.md` §7.1, `INSTRUMENT_TRACKING.md` §7, `EXPERIMENTS.md`, `MVP.md`. Evidence labels as in `workstreams/_RULES.md`. **No dates**: effort is relative (engineer-weeks, one engineer working with coding agents; every figure is a HYPOTHESIS built from wave-1 complexity estimates, not a measurement). Each phase lists deliverables, acceptance criteria, dependencies, risks and testable completion requirements, as the brief demands.

---

## 1. Verdict on the brief's sequence

The brief's order is: 1 connected foundation, 2 visual guidance, 3 spatial (ARCore), 4 planning and feature recognition, 5 scanning, 6 CAD interoperability, 7 tracked instruments, 8 XR. Wave-1 evidence argues against four things in that order.

| # | Brief assumption | Evidence | Change |
|---|---|---|---|
| 1 | Planning (Phase 4) comes after spatial work (Phase 3) | The planner is an identifiability problem on templates and is independent of AR and vision (MEASUREMENT_PLANNER rec. 8; WS-E 1) | **Move the planner up to Phase 2**, in parallel with the instrument layer |
| 2 | CAD interoperability is Phase 6 | Script/DXF/SVG/STL/3MF export is cheap, exact and native-code-free (CAD_INTEGRATION §7); it is the MVP's visible payoff and de-risks Exp 12 | **Merge the cheap export subset into the MVP phase**; keep STEP/FCStd with the companion |
| 3 | Spatial AR (ARCore) is the second big step | ARCore is optional, coarse, proprietary and unproven on GrapheneOS Pixel 10 (WS-C; Exp 19 untested); board fiducials give the datum, scale and calibration (WS-D, WS-F) | **Replace "Spatial (ARCore)" by a "Board and photo layer"**; ARCore becomes an optional provider inside it |
| 4 | Scanning (Phase 5) is core and precedes CAD | Phone-only 3D accuracy on small parts is cm-level for depth and unproven mm-level for photogrammetry (WS-D 1, 2); learned reconstruction is licence-poisoned (WS-A 5, WS-D 6) | **Demote scanning to an optional late phase**, mostly on the companion |
| 5 | Phase 0 ends in documents | Every number in the repo is a hypothesis (SYNTHESIS caveat); one to three weeks of experiments replace most of them | **Insert Phase 0b "feasibility sprint"** before any production code |

Resulting order: **0b feasibility sprint -> 1 capture/project foundation || 2 planner/estimator core -> 3 guided capture + export (MVP M1) -> 4 board/photo layer (optional ARCore) -> 5 companion and rich CAD -> 6 tracked instruments (research, gated) -> 7 scanning/reconstruction (optional) -> 8 XR/advanced (future)**, with three cross-cutting tracks: V (validation and calibration), L (legal and release), H (hardware and fixtures).

### 1.1 Mapping from the brief's phases

| Brief | Revised | Change |
|---|---|---|
| 0 Research | 0 + **0b feasibility sprint** | Added |
| 1 Connected foundation | **1** | Same, plus raw-frame log, instrument profile, characterisation entry |
| 2 Visual guidance | split: guided sequences, completeness and dimensioned sketches -> **3**; photo annotations on a calibrated board -> **4** | Split |
| 3 Spatial | **4** (board/photo first, ARCore optional) | Reshaped |
| 4 Planning | **2** (planner, estimator, constraint status) + recognition proposals -> 4/7 | Moved up; recognition demoted |
| 5 Scanning/reconstruction | **7** | Demoted |
| 6 CAD interoperability | **3** (scripts, DXF, STL, 3MF) + **5** (STEP/FCStd, companion) | Split |
| 7 Tracked instruments | **6** (spike Exp 13 in Phase 0b) | Same intent; early spike; research gate |
| 8 XR | **8** | Unchanged; interface hygiene only until hardware exists |

---

## 2. Dependency graph

```mermaid
flowchart TD
    P0b["Phase 0b<br/>Feasibility sprint<br/>(Exp 20, 0, 16, 1-3, 18, 19, 9, 10, 13)"]
    L["Track L<br/>Legal and release<br/>(DCO, licence, s7 text, patent read)"]
    P1["Phase 1<br/>Capture and project foundation"]
    P2["Phase 2<br/>Planner and estimator core"]
    P3["Phase 3<br/>Guided capture + export<br/>MVP release M1"]
    P4["Phase 4<br/>Board and photo layer<br/>(optional ARCore)"]
    P5["Phase 5<br/>Companion and rich CAD"]
    P6["Phase 6<br/>Tracked instruments<br/>(research, gated)"]
    P7["Phase 7<br/>Scanning and reconstruction<br/>(optional)"]
    P8["Phase 8<br/>XR and advanced<br/>(future)"]
    V["Track V<br/>Validation and calibration"]
    H["Track H<br/>Hardware and fixtures"]

    P0b --> P1
    P0b --> P2
    L --> P1
    P1 --> P3
    P2 --> P3
    P3 --> P4
    P3 --> P5
    P0b -. "GATE-C/D<br/>Exp 0,16,19" .-> P4
    P4 --> P6
    P0b -. "GATE-F<br/>Exp 13" .-> P6
    P4 --> P7
    P5 --> P7
    P6 --> P8
    P7 --> P8
    V --> P1
    V --> P3
    V --> P4
    H --> P0b
    H --> P4
    H --> P6
```

### 2.1 Relative effort and parallelism

| Phase | Relative effort (engineer-weeks) | Size | Can run in parallel with | On MVP critical path |
|---|---|---|---|---|
| 0b | 2-3 | M | Exp 9/10 software track with hardware experiments | Yes (entry gate) |
| 1 | 4-6 | M | Phase 2 | Yes |
| 2 | 5-7 | L | Phase 1 | Yes |
| 3 | 5-7 | L | - | Yes (**MVP**) |
| 4 | 6-10 | L | Phase 5 | No |
| 5 | 5-8 | L | Phase 4 | No |
| 6 | 8-12 | XL | Phase 4/5 (spike only before) | No |
| 7 | 10+ | XL | - | No |
| 8 | open | - | - | No |

MVP path: 0b + max(1, 2) + 3 = roughly 12-17 engineer-weeks by these (HYPOTHESIS) estimates, less if coding agents handle the driver, exporter and template boilerplate, more if Exp 9 triggers the Rust fallback.

---

## 3. Phases

### Phase 0b - Feasibility sprint (new)

- **Deliverables:** dated result notes for Exp 20, 0, 16, 1/2/3, 18, 19, 9, 10 and the Exp 13 spike; raw data in the project format; updated assumption register (SYNTHESIS §4: U1-U9 marked confirmed/refuted); GATE-A..F decisions recorded as ADR addenda; throwaway test apps archived, not productised.
- **Acceptance criteria:** the exit criteria of `EXPERIMENTS.md` §5; plus every threshold marked pre-registered there reported pass/fail, including failures.
- **Dependencies:** hardware purchase (EXPERIMENTS §6), owner answers OQ-17/18/19/20/22.
- **Risks:** parts lead time; Sylvac used-market availability; GrapheneOS release regressions invalidating Exp 19 within days; scope creep into production code.
- **Testable completion:** (1) a table of U1-U9 with status; (2) the instrument profile of every caliper owned with bias and U at 6 lengths; (3) a recorded decision on vision role (values vs proposals); (4) a pure-Kotlin vs Rust verdict; (5) no production module exists yet beyond the planner spike.

### Phase 1 - Connected capture and project foundation

- **Deliverables:** Android project scaffold with `foss`/`arcore` flavours (no separate `airgap` build; only `arcore` declares INTERNET) and CI deny-list; Transport/ProtocolDecoder/Capability/DriverRegistry; Sylvac driver; HID key-sink driver (if Exp 18 passes); manual entry; append-only raw-frame log with replay; instrument profile (resolution, MPE, per-length correction, U); local project store; provenance model (ESTIMATED/MEASURED/INFERRED/ASSUMED); CSV/JSON export-import; BLE inspector.
- **Acceptance criteria:** VALIDATION §7.1 Phase 1: AC-01, AC-02, AC-03, AC-05, AC-12 of MVP.md; permission audit AC-20.
- **Dependencies:** Phase 0b (GATE-A, GATE-B); legal track L (licence file, DCO, notice).
- **Risks:** BLE API churn (`connectGatt` deprecation in API 37); background reconnect on GrapheneOS; HID parsing with different keyboard layouts; Sylvac licence boundary (no vendoring of libraries).
- **Testable completion:** replaying a recorded 500-reading log yields identical output in CI; 20 forced disconnects meet AC-02 on the target phone; `aapt dump permissions` of the `foss` APK shows no INTERNET.

### Phase 2 - Planner and estimator core (moved up from brief Phase 4)

- **Deliverables:** data-in/data-out planner module (pure Kotlin; no Android deps) containing: linear algebra kernel, expression AD, template JSON loader, estimator (weighted LS with covariance), analyser (rank, DOF, redundancy, minimal detectable bias), ranker (staged), `PlannedMeasurement` builder, status predicate (UNDER / DETERMINED-UNVERIFIED / VERIFIED / INCONSISTENT); templates: block, cylinder, hollow cylinder, stepped shaft, plate with holes, L-bracket, slot; Linux oracles (NumPy, libslvs, ezpz) in CI.
- **Acceptance criteria:** AC-06..AC-10 and AC-11 (replayed offline), Exp 10 criteria.
- **Dependencies:** Phase 0b (Exp 9/10 spike); instrument profiles from Phase 1 improve sigma but are not required.
- **Risks:** pure-Kotlin numerics (rank tolerance, mixed units); template DSL over-engineering; discrete template choices entering silently; sigma placeholders.
- **Testable completion:** property tests green for all shipped templates; false "DETERMINED" count is zero over 10 000 randomised under-constrained sets; fallback to Rust/UniFFI not triggered, or triggered and equivalently green.

### Phase 3 - Guided capture and export: MVP release M1 (brief Phase 2 subset + Phase 6a)

- **Deliverables:** template picker, assumptions screen, instrument inventory, plan screen with next-reading highlight, capture/confirm/correct/undo, stable-reading rule, completeness status line, review table with provenance and U, dimensioned SVG/DXF, OpenSCAD/CadQuery/build123d scripts, STL, 3MF, FreeCAD macro (stretch), signed `foss` release on GitHub Releases/Obtainium and F-Droid metadata, the claims policy enforced in CI, user documentation including the first-day walkthrough.
- **Acceptance criteria:** MVP.md section 7 release rule (AC-01..AC-03, 05..10, 12..16, 20..22; AC-04 or HID declared unsupported).
- **Dependencies:** Phases 1, 2; Exp 12 (exporters); Exp 20 (profiles); track L before public release.
- **Risks:** on-device tessellator for holes/slots; Snapmaker Orca import of 3MF; users not finding the planner faster (AC-23); over-claim in docs.
- **Testable completion:** the section 9 walkthrough of MVP.md is executed end to end by someone other than the developer on a clean GrapheneOS install, producing a printable plate that fits a mating gauge within the stated U; value test (MVP §8) completed and published.

### Phase 4 - Board and photo layer; optional ARCore (replaces brief Phase 3; absorbs part of brief Phase 2)

- **Deliverables:** board generator (ChArUco, paper-on-rigid) and verification procedure; own high-res camera pipeline (CameraX/Camera2, focus lock, OIS off for calibration); intrinsics calibration UX (<2 min recalibration check); `ObjectFrameTracker` (board PnP, gyro bridge); object-frame annotation storage (no ARCore types in records); calibrated near-orthographic photo capture, rectification with height/parallax correction, dimension overlay; tap-to-fit circle/line proposals with covariance; `SpatialPerception` interface with `MarkerOnly` provider; **if GATE-D passes:** `ArCoreSdkPerception` in the `arcore` flavour with §7 permission text and user disclosure; depth visualisation as an optional layer (Exp 6/17).
- **Acceptance criteria:** Exp 0 criteria (RMS < 0.5 px, scale error < 0.15%); Exp 16 result recorded and the UI wording matches it (values vs proposals); Exp 7-B (median <= 0.5 deg, 2 mm); Exp 4 (median <= 3 mm, 95th <= 6 mm at 0.4 m, re-acquire <= 1 s) or declared "approximate"; overlay under 8 ms per frame; AC-19 soak.
- **Dependencies:** Phase 3 (planner, data model); Exp 0, 16, 7, 19, 4; fixtures track H.
- **Risks:** ARCore on GrapheneOS regressions; 640x480 CPU stream; Shared Camera instability; thermal; fold/unfold behaviour; intrinsics drift.
- **Testable completion:** annotations authored in the board frame re-appear within the Exp 4 tolerance after app restart and tracking loss; the photo layer's numbers carry the uncertainty measured in Exp 16, not the hypothesised one.

### Phase 5 - Companion and rich CAD (brief Phase 6b + optional Phase 5 offload)

- **Deliverables:** companion C0 (file/CLI): `cad_generate` from the declarative model and trusted templates -> STEP, FCStd (via FreeCAD macro with DoF == 0 check), ezdxf drawings, 3MF through build123d; pinned container; then C1 (LAN job service with QR pairing and pinned TLS) only if demanded; `scale_align` job using board/caliper readings; optional COLMAP photogrammetry job; `ACCESS_LOCAL_NETWORK`/NSD handling for targetSdk 37; network permission isolated to a `companion` flavour (the `foss` flavour stays network-free; there is no separate `airgap` build).
- **Acceptance criteria:** Exp 12b: STEP is a B-rep solid with named parameters; FCStd opens with DoF == 0 and regenerates when one parameter changes; companion job reproducibility (hash of inputs -> hash of outputs) in CI.
- **Dependencies:** Phase 3 export model (ModelIR); pinned CadQuery/OCP/build123d/FreeCAD versions.
- **Risks:** tight OCP version pins; pairing security unreviewed; companion becoming a requirement; Pixel Linux Terminal VM on GrapheneOS unverified.
- **Testable completion:** every MVP model exported on device is also generated by the companion and all backends agree within the Exp 12 tolerances; app remains fully usable with the companion switched off (UI test).

### Phase 6 - Tracked instruments (brief Phase 7; research track behind a flag)

- **Deliverables (each only on its gate):** Exp 13 result and tag/mount designs; roof bracket v1 and calibration plate; pivot/touch calibration solver and per-mount store; jaw model; association engine with covariances; suggested-association prompts (Level 6 only if GO).
- **Acceptance criteria (INSTRUMENT_TRACKING §7):** Level 4: detection >= 95%, jitter <= 0.3 mm lateral / 0.8 mm depth, flips < 2%; Level 5: RMS <= 1.0 mm, 95th <= 2.0 mm, recalibration < 2 min; Level 6: >= 200 trials, >= 95% correct (CI lower bound >= 90%), false auto-capture <= 1%, confirmation still required.
- **Dependencies:** Phase 4 (object frame); Exp 13/14/15; Exp 20.
- **Risks:** measured sigma_c above model; OIS/focus breathing; mount repeatability; false auto-captures eroding trust.
- **Testable completion:** the three go/no-go decisions are written with raw data; NO-GO outcomes leave Level 2 plus "suggested association" in the product.

### Phase 7 - Scanning and constrained reconstruction (brief Phase 5, demoted)

- **Deliverables:** photogrammetry via companion (COLMAP) with board/caliper scale alignment; primitive fitters with covariance (plane, cylinder, sphere RANSAC + Gauss-Newton); constrained fit "scan geometry + readings" in the estimator; VDI/VDE 2634-style sphere-plate tests; optional on-device depth for coverage hints.
- **Acceptance criteria (VALIDATION Phase 5):** T1 surface RMS <= 2 mm and scale error <= 0.5% on 3 artifacts x 5 repeats; constrained features within reading U; unconstrained geometry changes <= 0.1 mm when one reading is added; reduced chi-square in [0.3, 3].
- **Dependencies:** Phases 4, 5; the 3-part photogrammetry validation (WS-D (c)); Exp 17 for any depth use.
- **Risks:** no sub-mm phone evidence; licence traps (OpenMVS AGPL, NC model weights); thermal/battery; scope creep toward "scan to CAD".
- **Testable completion:** a published error table on the sphere plate and gauge artifacts; every claim in the UI maps to a row of that table.

### Phase 8 - XR and advanced (future)

- **Deliverables:** `JetpackXrPerception` provider if D-10 shows phone support or an XR device is owned; hands-free guidance; multi-instrument workflows; CAD inspection mode; complex geometry.
- **Acceptance criteria:** VALIDATION Phase 8 (latency p95 <= 100 ms reading->annotation; 30 min without thermal SEVERE; hands-free capture >= 95% of 100 trials).
- **Dependencies:** Phases 4-7; XR hardware; **legal review of US 9342743 before any see-through-HMD guidance** (section 5 below).
- **Risks:** patent; Jetpack XR phone coverage; platform churn.
- **Testable completion:** deferred until a device exists.

### Cross-cutting tracks

| Track | Content | Gate it owns |
|---|---|---|
| **V** Validation | Caliper characterisation tool, replay datasets, per-phase acceptance harness, Gauge R&R, soak tests P7, publication of every result with U | AC lint, per-phase pass/fail |
| **L** Legal and release | LICENSE file (after OQ-20), DCO bot, section-7 ARCore permission text, THIRD_PARTY_LICENSES/SBOM, CI licence allow-list, patent claims read (Tesa US 9342743; section 5), Google developer-verification check, F-Droid metadata, privacy statement | Must complete before the first external contribution and before the first public release |
| **H** Hardware | Purchases, fixtures (board, roof bracket, plate, stand), print measurements, instrument inventory | Feeds Phase 0b, 4, 6 |

---

## 4. Critical path and decision order

1. Owner answers (OQ-17..22) and parts ordered.
2. Exp 20 -> Exp 0 -> Exp 16 (GATE-B then GATE-C).
3. Exp 1/2/3/18 (GATE-A).
4. Exp 9/10 (GATE-E) in parallel from day one.
5. Phase 1 || Phase 2 -> Phase 3 (MVP).
6. Gate-driven branching: Phase 4 scope (GATE-C/D), Phase 6 scope (GATE-F).

---

## Wave-2 challenges

Places where this synthesis disagrees with, or sharpens, `SYNTHESIS.md`. Each cites the evidence.

1. **Ranking and order of the first experiments (SYNTHESIS §3: board = Experiment 0).** Experiment 0 (board) is correct as the most-depended-on artefact, but **Exp 20 (caliper vs gauge blocks) ranks above it** (score 70.7 vs 37.5, EXPERIMENTS §1.2): the board's scale verification itself uses the caliper (CALIBRATION §5.3), every estimator sigma and tier claim is a placeholder until it exists, and it is the cheapest experiment. SYNTHESIS lists U8 but does not schedule it.
2. **Board fiducials in the MVP (SYNTHESIS §6.1, C2 and §6.8).** SYNTHESIS puts the board in the MVP. Evidence for placing it **on the MVP critical path is absent**: Exp 0, 16, 7-B and 4 have not run; the planner and exporter are independent of any camera layer (MEASUREMENT_PLANNER rec. 8); and the MVP value (MVP.md §1) does not need photos. Challenge: the board is an **optional, gated layer (M1+)** in Phase 4, shipping when Exp 0/16 pass. The board remains the datum for everything spatial (agree with SYNTHESIS §6.1) from Phase 4 on.
3. **Three driver families as a baseline (SYNTHESIS §6.4).** The interface is justified now (Transport/Decoder/Capability). The *ESP32 family* is a separate hardware and firmware product; building it before Exp 1/18 would be speculative. Challenge: **MVP = Sylvac + HID (conditional) + manual**; ESP32 is promoted only if both cheap paths fail. This also exposes a gap in the brief: the only fully documented BLE caliper (Sylvac, about EUR 90-130 used) is not "inexpensive" in the brief's sense.
4. **Kotlin Multiplatform for the planner (SYNTHESIS §6.3/§6.9, ADR-004).** KMP is chosen to share the planner, but the sharing targets are Android, JVM tests and (per WS-G) a *Python* companion; no other Kotlin consumer is planned. Challenge: start as a **plain Kotlin/JVM Gradle module with no Android dependencies** ("KMP-ready"), use NumPy/libslvs/ezpz as the cross-language oracles, and add KMP targets only if a second Kotlin consumer appears. This removes build-tool complexity (and F-Droid build risk) from the critical path without losing portability. Exp 9 still decides pure Kotlin vs Rust/UniFFI (GATE-E).
5. **SpatialPerception with three providers (SYNTHESIS C11).** The interface is sound, but implementing `JetpackXrPerception` and `ArCoreSdkPerception` up front is premature: Jetpack XR phone support is undocumented (D-10) and ARCore on GrapheneOS is unproven (Exp 19). Challenge: ship `MarkerOnlyPerception` first; the other two providers are written only after their gates, and the interface is shaped by the first two consumers (board PnP and ARCore pose bridging) rather than by three.
6. **Tier claim for replacement parts (SYNTHESIS C7).** SYNTHESIS says MVP claims "hobbyist CAD / functional printing; replacement parts for clearance fits only". VALIDATION T4 requires U <= ±0.05 mm after caliper verification, while §2.4 shows caliper-only data verifies tolerance half-widths >= ~0.16 mm. Neither has been measured for the owner's caliper. Challenge: the MVP claims **T2-T3 only**; clearance-fit language is allowed per instrument **after Exp 20** shows U <= ±0.05 mm (MVP.md §6).
7. **Experiment 13 "run first of three" (INSTRUMENT_TRACKING Risk rank; SYNTHESIS U3).** Tracking is Phase 6 and off the MVP path (brief §22 and WS-F agree). Exp 13 scores 26.0, rank 9. Challenge: schedule it as a 3-day spike **after** Exp 0, not among the first five.
8. **Patent US 9342743 is a "check item" (SYNTHESIS §5).** Wave 2 fetched the Google Patents record (single fetch, content read only up to 100 000 characters of 121 243; legal status is Google's assumption, not a legal conclusion): filed 2014-06-02, granted 2016-05-17, assignee Tesa SARL, listed expiry 2035-01-27. **Claim 1 (VERIFIED on that page) requires a "see through head mounted display"**, a camera, a processor and a dimension measuring apparatus, plus image recognition of the part, a model of the part, a displayed indication of the dimension to measure, acquisition of the value and processing based on the model. A phone viewfinder is not a see-through HMD, so the MVP and Phases 4-7 appear to sit outside claim 1 (PLAUSIBLE; other independent claims were not readable and equivalents were not analysed). **Phase 8 (Android XR glasses with guided caliper measurement) maps closely onto claim 1's elements** if the glasses are see-through. Challenge: elevate the patent from "check" to a **gate on Phase 8** and on any marketed AR-glasses mode; not legal advice.
9. **Google developer verification (SYNTHESIS U10).** A search summary (low reliability, 2026-12-06) reports verification took effect 2026-09-30 in Brazil, Indonesia, Singapore and Thailand for apps installed via participating stores on certified devices, that sideloading of unverified apps remains possible, and that global expansion is expected in 2027 (one report states 2027-03-01, unconfirmed). GrapheneOS is not Play-certified (PLAUSIBLE), so the primary target is probably unaffected; stock-Android users of the `arcore` flavour may be. Challenge: this is no longer a FUTURE risk; add a release-time check and keep an `adb` install path documented (TECHNICAL_RISKS R-25).
10. **"Nothing mature exists" (SYNTHESIS §1).** Moderate confidence only; Reddit, Scholar, GitLab and Codeberg were unsearched and the Hasselt thesis, SPATA and ARCAD are unread. Challenge: add a **pre-publication prior-art task** to track L (OQ-35) before the decision memo or any "first of its kind" statement is released.
11. **DCO before the first outside contribution (SYNTHESIS §6.5).** Agree, but add: decide DCO vs CLA **and** write the section-7 permission text before the first public repository push that invites contributions, and obtain legal review of the ARCore-in-AGPL-APK question before any `arcore` binary is published (OQ-33). The permission is useless if a contributor has already signed off only AGPL without the exception (LICENSING §3.4).
12. **"Phase 0 ends the research" (brief §21).** Phase 0 ends with a document set that contains **no measurement of anything**. Challenge: Phase 0b (2-3 weeks) is mandatory before Phase 1, or the project risks building drivers, templates and UI around placeholder numbers.

---

## Recommendations

1. Adopt the revised order: 0b -> (1 || 2) -> 3 (MVP) -> 4 || 5 -> 6 -> 7 -> 8, with tracks V, L, H.
2. Treat Phase 0b as non-optional and fund it before any production code (EXPERIMENTS §4).
3. Keep the MVP camera-free on the critical path; make the board layer a gated Phase 4 deliverable.
4. Start the planner as a plain Kotlin/JVM module; add KMP only for a real second consumer.
5. Schedule track L work (licence, DCO, section 7, patent claims, developer verification) before the first public release and before any contributor joins.
6. Re-plan after each gate; update this roadmap with measured numbers, replacing effort guesses with actuals.

## Open questions / unverified

- All effort numbers are relative estimates from wave-1 complexity guesses; none are measured.
- Whether the Rust/UniFFI fallback is needed (Exp 9) and what it costs.
- Whether HID or ESP32 enters the MVP (Exp 1/18).
- Patent: other independent claims and dependent claims unread; EP counterpart status unknown; no legal analysis (OQ-32).
- Developer verification: official pages not read directly; scope for non-Play distribution outside the first-wave countries is unverified (OQ-34).
- Whether Phase 4 and Phase 5 can really run in parallel with one engineer (they compete for the same person).
- Whether the owner wants the companion at all (OQ-29).
