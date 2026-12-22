# Technical risk register (Wave 2)

Status: 2026-12-06. Inputs: all WS summaries, `SYNTHESIS.md` §4-5, `VALIDATION.md`, `INSTRUMENT_TRACKING.md`, `LICENSING_AND_PRIVACY.md`, `EXPERIMENTS.md`, `MVP.md`, `ROADMAP.md`. Evidence labels as in `workstreams/_RULES.md`.

Scales: **Likelihood (L)** and **Impact (I)**: H / M / L. Likelihood is the probability the risk materialises *given current evidence*; since nothing has been run on a device, several likelihoods are judgements (PLAUSIBLE) and will move after Phase 0b. Impact: H = invalidates the MVP or the product's credibility; M = forces a fallback or removes a post-MVP capability; L = cosmetic or localised. "Owner" is the experiment or track that reduces the uncertainty (EXPERIMENTS.md IDs; tracks V/L/H from ROADMAP.md). "Pivot trigger" is a concrete observation that changes the plan.

## Top risks at a glance

| Rank | ID | Risk | L | I |
|---|---|---|---|---|
| 1 | R-19 | Accuracy over-claim (UI, README, store, user trust) | H | H |
| 2 | R-12 | Planner is not actually more useful than pen and paper | M | H |
| 3 | R-01 | Cheap BLE calipers are HID-only and the key-sink fails | M | H |
| 4 | R-28 | Scope creep / bus factor in a small project | H | H |
| 5 | R-21 | ARCore AAR inside an AGPL APK (legal status) | M | H |
| 6 | R-24 | Patent US 9342743 (Tesa) on AR-supported caliper measurement | L-M | H (for Phase 8) |
| 7 | R-14 | Technique error dominates (cosine, force, soft parts, inside jaws) | H | M |
| 8 | R-05 | ARCore does not work on GrapheneOS Pixel 10 Pro Fold | M | M |

---

## A. Instruments and protocols

| ID | Risk | L | I | Evidence | Mitigation | Owner | Pivot trigger |
|---|---|---|---|---|---|---|---|
| R-01 | Most cheap "Bluetooth calipers" are BLE HID keyboards; key events (F24) may not reach an Activity; no units or mode metadata; user must keep the app foreground | M | H | WS-B 2: iGaging B06 types F24 + space + value; old `Generic.kl` has F24 commented out; WS-A vs WS-B disagreement C5 | Foreground key-sink + text-field fallback; filter by `InputDevice`; always user-confirm; degraded label; ESP32 open-profile adapter as fallback | Exp 18, Exp 2 | F24 dropped and no text-field workaround on Pixel/GrapheneOS: HID declared unsupported, ESP32 promoted into the MVP |
| R-02 | Cheap-caliper GATT (SHAHE 5101L, HCT APP mode) is closed or encrypted; no public RE exists | M | M | WS-B 2: "no public reverse engineering of any cheap caliper's GATT"; the SHAHE review claim was unreadable | Treat as probe only; ESP32 path; do not promise "generic" support | Exp 1 | Both cheap probes closed: drop "generic cheap BLE" from claims |
| R-03 | The only fully documented BLE caliper (Sylvac) is not "inexpensive" (about EUR 90-130 used, 224 new); the brief's MVP says inexpensive | H | M | HARDWARE_COMPATIBILITY §6.1 | State it plainly in MVP.md and README; support the ESP32 + wired caliper path (USD 30-60 total) | Exp 1, GATE-A | Owner unwilling to buy Sylvac (OQ-18): MVP runs on HID or ESP32 only |
| R-04 | ESP32 adapter scope: level shifting, per-model 24-bit variants, firmware ownership, instrument damage (zeroing or soldering) | M | M | HARDWARE_COMPATIBILITY §6.2, §7 items 7-8; variants A/B | Separate project; open firmware; scope probes first; avoid modifying calibrated instruments | Exp 1 follow-on | More than 2 variants needed per caliper model: support only named models |
| R-33 | Sylvac licence boundary: libraries and PDFs under "Sylvac Free License" (no modification/resale); only the sample is MIT | L | M | WS-A, WS-B | Do not vendor; write own decoder from the spec; cite sample | Track L | Sylvac objects: replace by independently captured protocol facts |
| R-06 | Decode errors: units (mm/inch), resolution, sign, min/max/delta modes, stale values | M | H | BLUETOOTH_PROTOCOLS; VALIDATION P1 | Pure replayable decoders; raw log; unit in-band checks; display-compare test 500 readings | Exp 2 | Any decoder not replayable bit-exact: block release |
| R-07 | Measurement timing: BLE notifications arrive tens of ms after the physical event; stable-reading rule absent for HID/manual | M | L | WS-B summary | `receiveTime`, `poseTimeOffsetMs` fields; stable-reading rule; static-capture rule | Exp 2 | Jitter > 200 ms: hold-to-capture UX |

## B. Platform: Android, GrapheneOS, ARCore, camera

| ID | Risk | L | I | Evidence | Mitigation | Owner | Pivot trigger |
|---|---|---|---|---|---|---|---|
| R-05 | ARCore fails or is fragile on GrapheneOS Pixel 10 Pro Fold (sandboxed Play + Play Services for AR; install broke 2025-03, reported again 2026-01 and 2026-07 in issue #4956; no success report found) | M | M | GRAPHENEOS_COMPATIBILITY §2; WS-C | ARCore optional behind `SpatialPerception`; marker-only default; documented install steps; retest each OS release | Exp 19 | G-1..G-3 fail on two consecutive releases: `arcore` flavour dropped for GrapheneOS; marker-only is the product |
| R-08 | ARCore CPU image is 640x480 by default (about 2.5 mm tag error vs 0.4 mm at 12 MP); Shared Camera extra stream may be unstable | M | M | WS-F 3; ANDROID_XR §2.5 | Own Camera2/CameraX high-res stream; ARCore only for bridging | Exp 0 (D-1, D-2) | No stable concurrent high-res stream: spatial overlay uses CameraX without ARCore |
| R-09 | Camera intrinsics unstable (OIS, focus breathing, EIS); minimum focus distance may exceed 25 cm | M | M | CALIBRATION §2.3; INSTRUMENT_TRACKING open questions | Lock AF, OIS/EIS off for calibration stream; recalibration quick-check; store intrinsics version | Exp 0 | Spread > 0.5% across days or min focus > 40 cm: change working distance, recompute budgets |
| R-10 | Thermal and battery with camera + CV + BLE (no Pixel 10 Pro Fold numbers found) | M | M | WS-C; WS-D unresolved risks | Soak tests P7; frame-rate governors; tag stream ROI | D-8, G-8 | Thermal SEVERE inside 15 min: lower resolution, shorter sessions |
| R-11 | Fold/unfold and posture change disturb camera selection and ARCore session | M | L | ANDROID_XR §3, D-9 | `worldEpoch` bump; recreate session; test postures | D-9 | Session cannot survive: lock posture during capture |
| R-34 | Android API churn: `connectGatt` deprecation (API 37), Android 17 local-network permission, 16 KB page alignment for `.so` | M | L | WS-B, WS-G, WS-E | Wrap BLE behind our interface; companion network isolated; CI check for page alignment | Track L / CI | A blocking API change in a release: pin targetSdk, schedule fix |
| R-35 | Jetpack XR does not provide phone camera frames/intrinsics; "design for XR" is only interface hygiene today | H | L | ANDROID_XR §4 | No Jetpack XR provider until D-10 passes | D-10 | n/a |

## C. Vision and accuracy

| ID | Risk | L | I | Evidence | Mitigation | Owner | Pivot trigger |
|---|---|---|---|---|---|---|---|
| R-12 | Product value: the planner may be no faster or better than pen/paper/spreadsheet for the owner; "smart checklist" | M | H | MVP.md §1; WS-A negative-result moderate confidence | Value test (5 users); build planner first and measure; position as quality tool if only quality improves | Exp 9(e), MVP §8 | Fewer than 4 of 5 users complete the plate unaided, or no gain in the value test: rethink before Phase 4 |
| R-13 | Near-orthographic photo accuracy is worse than 0.1 mm (height/parallax terms, intrinsics) | M | M | FEATURE_RECOGNITION §3: HYPOTHESIS, no phone benchmark | Run Exp 16 first; treat vision as proposals until proven | Exp 16 | sd > 0.1 mm or bias > 0.05 mm: photo layer shows layout only, numbers ESTIMATED |
| R-14 | Technique error dominates: cosine/Abbe error, jaw force, soft or printed parts, inside-jaw bias (0.016 mm at 8 mm, 0.042 mm at 3 mm), thermal | H | M | VALIDATION §2.2; WS-D 4 | Instrument profile; coaching UX; stable-reading rule; U shown with technique; Gauge R&R | Exp 20 | Gauge R&R %GRR > 30%: add coaching/fixturing before accuracy statements |
| R-15 | Model misfit on real parts (worn, non-ideal) looks like bad readings | H | M | WS-E 7; CONSTRAINT_ENGINE | Assumption tests; form checks; relax-assumption proposals | Exp 11 | > 20% of real parts INCONSISTENT despite correct readings: add form parameters to templates |
| R-16 | Tag tracking sigma much worse than model (Levels 4-6) | M | L | WS-F 2 (no published study of this case) | Behind a flag; spike early | Exp 13 | Jitter > 2 mm or flips > 5%: ship without tracking |
| R-17 | Depth cannot see small features and has an unmeasured Pixel error | H | L | WS-D 2; RECONSTRUCTION_OPTIONS | Depth excluded from metrology; visualisation only | Exp 17 | n/a (already demoted) |
| R-18 | Caliper accuracy of commodity BLE calipers unknown (assumed ±0.02-0.03 mm) | M | H | VALIDATION §2.1: not verified | Characterise every caliper; label "uncharacterised" until done | Exp 20 | Bias beyond vendor claim: apply correction, change tier language |

## D. Claims, trust and process

| ID | Risk | L | I | Evidence | Mitigation | Owner | Pivot trigger |
|---|---|---|---|---|---|---|---|
| R-19 | **Accuracy over-claim**: UI, README, store listing or contributors imply professional or sub-0.01 mm accuracy; users print or machine parts that do not fit | H | H | VALIDATION §1, §2.4; brief §19 | MVP.md §6 claims policy; provenance badges; "determined, unverified"; U on every dimension; CI lint (AC-21); tier statement in every export | Track V; AC-21, AC-22 | A reproducible failed fit attributed to app-stated accuracy: freeze claims and publish a correction |
| R-20 | Users treat ESTIMATED/INFERRED values as MEASURED; export strips provenance | M | H | ADR-001 | Provenance in every export header and field; export gating for ESTIMATED | MVP ACs | Any export path without provenance: block release |
| R-36 | All numeric figures in the repo are hypotheses, so decisions rest on placeholder numbers | H | M | SYNTHESIS caveat | Phase 0b before Phase 1; pre-registered thresholds | Phase 0b | Experiments contradict a placeholder by > 2x: re-plan the affected phase |
| R-37 | Landscape moves fast (Blind-Calipers, 3d-recon appeared within weeks); prior art not fully searched (Reddit, Scholar, GitLab, Codeberg; Hasselt thesis, SPATA, ARCAD unread) | M | M | WS-A; SYNTHESIS §5 | Re-check before publishing the decision memo; read the three works | Track L / OQ-35 | A product combining planner + caliper input appears: differentiate on provenance/uncertainty, or contribute upstream |
| R-28 | Scope creep and bus factor: the brief is wide (AR, XR, scanning, CAD, companion); small team; coding-agent handoff errors | H | H | Brief §22 vs §1 | MVP scope fences; backlog sizing; phase gates; no scanning/AR in M1 | ROADMAP | Phase 3 slips beyond 2x of its effort estimate: cut stretch items (FreeCAD macro, HID) |
| R-29 | Pure-Kotlin numerics inadequate (rank tolerance, mixed units, scaled columns) | M | M | WS-E | Oracles in CI; property tests; Rust/UniFFI fallback | Exp 9, 10 | Unexplained rank disagreements: switch to Rust core |
| R-30 | On-device export defects: tessellation of plates with holes, 3MF import in Snapmaker Orca, DXF dimension rendering across viewers | M | M | CAD_INTEGRATION unresolved risks | CI against analytic values; restrict MVP shapes; companion STL fallback | Exp 12 | Tessellator unreliable: produce STL on companion only, narrow template set |

## E. Legal, licensing, distribution

| ID | Risk | L | I | Evidence | Mitigation | Owner | Pivot trigger |
|---|---|---|---|---|---|---|---|
| R-21 | The proprietary ARCore AAR (`com.google.ar:core`, ARCore Additional ToS) inside an AGPL-3.0 APK: legal status unclear; cannot enter F-Droid | M | H | LICENSING §1, §3.4 (sources S24/S25/S45) | `foss`/`arcore` flavour split; AGPL section-7 additional permission; legal review before publishing an `arcore` binary | Track L; OQ-33 | Counsel advises against: distribute `arcore` only as build instructions, or drop ARCore |
| R-22 | Late DCO/CLA decision: a first external contribution without the exception makes later relicensing/permission require every contributor's consent | L (controllable) | H | LICENSING §3.4 | Decide DCO vs CLA and write the permission text before accepting any PR | Track L; OQ-19/20 | Any outside commit merged before the decision: rewrite or obtain consent |
| R-23 | Dependency licence traps: libslvs GPL-3 (forces AGPL planner), OpenMVS AGPL-3, NC model weights (CAD-Recode, Depth Anything V2 Base/Large/Giant, Depth Pro), unlicensed repos (Bluetooth-Calipers, esp32-caliper), OpenSCAD GPLv2 text | M | M | WS-G, WS-A, WS-B | CI allow-list of SPDX ids; do not copy unlicensed code; process-only OpenSCAD; no NC weights | Track L | A required component fails the allow-list: replace or isolate in the companion |
| R-24 | **Patent US 9342743** (Tesa SARL; filed 2014-06-02, granted 2016-05-17; Google lists expiry 2035-01-27; legal status not a legal conclusion). Claim 1 (read on Google Patents) needs a see-through head-mounted display, camera, processor, dimension measuring apparatus; recognise the part; obtain a model; display the intended dimension; acquire the measured value; process it using the model. Update 2026-12-22: all claims of the US patent and of EP 2953094 B1 were read; each has a single independent claim (claim 1) and both require a see-through head mounted display ([PATENT_US9342743.md](PATENT_US9342743.md), no legal opinion) | L-M | H for Phase 8 only | PRIOR_ART [57]; Google Patents fetch 2026-12-06 | Phone viewfinder is not a see-through HMD, so M1 and Phases 4-7 appear outside claim 1 (PLAUSIBLE, not legal advice); read all claims; defer XR-glasses guidance until counsel reviews; consider defensive publication; open-source non-commercial status does not remove infringement exposure | Track L; OQ-32 | Counsel finds any independent claim reading on phone-based guidance: restrict AR guidance modes in US distribution or redesign |
| R-25 | **Google developer verification / distribution**: reported effective 2026-09-30 in Brazil, Indonesia, Singapore, Thailand for apps installed via participating stores on certified devices; sideloading of unverified apps still reported possible via an advanced flow; global expansion reported for 2027 (one unconfirmed report: 2027-03-01) | M | M | Search summary 2026-12-06 (low reliability); LICENSING §3.6 | Distribute via GitHub Releases + F-Droid + Obtainium; GrapheneOS is not Play-certified so likely unaffected (PLAUSIBLE); keep `adb install` path documented; check status at each release; decide whether to register as a developer (identity disclosure trade-off) | Track L; OQ-25, OQ-34 | Verification becomes mandatory without sideload exemption on a target device class: Play listing for `arcore`, document alternatives |
| R-26 | F-Droid inclusion of the `foss` flavour fails for a dependency (NonFreeDep) or reproducibility | L | M | LICENSING §3.6 | CI deny-list; reproducible build settings | Track L | n/a |
| R-27 | Privacy regressions: location permission creep for BLE, EXIF GPS in photos, ARCore telemetry unknown, companion link exposure | L | M | LICENSING §7 | `neverForLocation`; strip EXIF; `foss` flavour without INTERNET; Exp 19 network-off test; pairing review | Exp 19, Track L | Any unexpected outbound traffic: document or remove feature |
| R-31 | Companion security: QR pairing/SPKI pinning unreviewed; LAN access under Android 17 | M | M | WS-G | Companion only in Phase 5; security review; opt-in script execution only in sandbox | Phase 5 | Review finds design flaws: restrict to C0 file mode |
| R-32 | GrapheneOS-specific permission toggles (Sensors, Network) silently break ARCore; Sandboxed Play requires user acceptance of Google services on the device | M | M | GRAPHENEOS_COMPATIBILITY §3 | Detection path for zeroed IMU; install guide; marker-only default | Exp 19 | Owner will not install sandboxed Play (OQ-22): `arcore` flavour is not tested on-device |

---

## Risk-reduction mapping (which experiment retires which risk)

| Experiment | Risks addressed |
|---|---|
| Exp 20 | R-14, R-18, R-19 (evidence for claims) |
| Exp 0 | R-08, R-09, R-13 prerequisites |
| Exp 16 | R-13 |
| Exp 1, 2, 3, 18 | R-01, R-02, R-03, R-06, R-07 |
| Exp 19 | R-05, R-32, R-27 |
| Exp 9, 10, 11 | R-12, R-15, R-29 |
| Exp 12 | R-30 |
| Exp 13 | R-16 |
| Exp 17 | R-17 |
| Track L | R-21..R-27 |

## Recommendations

1. Put the claims policy (R-19) and the provenance rules (R-20) into CI before the first release; they cost almost nothing early and are expensive to retrofit.
2. Retire R-18, R-01/R-02, R-05 and R-13 in Phase 0b; they decide scope for every later phase.
3. Complete track L (licence file, DCO, section-7 text, claims of US 9342743 including all independent claims, developer-verification check) before accepting outside contributions or publishing binaries.
4. Keep the `arcore` flavour and all tracking levels behind explicit gates; none of them is required by the MVP.
5. Review this register at each phase gate and replace judgement likelihoods with experiment outcomes.

## Open questions / unverified

- Likelihood and impact ratings are judgements; no measurement supports any of them yet.
- Patent: only claim 1 was read; the Google Patents page was read up to 100 000 of 121 243 characters; legal status is Google's assumption; the EP counterpart (priority 2015-05-20, EP15168488.3A) was not examined; no freedom-to-operate analysis exists.
- Developer verification: official Google pages were returned by search but not read; the 2027 timing is from a secondary report; effect on GrapheneOS and F-Droid is unverified.
- Whether GrapheneOS releases after 2026-11-27 resolved the recurring ARCore install breakage (issue #4956).
- Legal effect of AGPL section-7 permission for a proprietary binary distributed inside the APK: unreviewed.
- Whether any cheap BLE caliper has open GATT.
