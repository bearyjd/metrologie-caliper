# Open questions (Wave 2)

Status: 2026-12-06. Numbered `OQ-n` (OQ-1 is the HID question referenced from `SYNTHESIS.md` C5). "Blocking" says what the question blocks: **B-0b** blocks the start or completion of the Phase 0b experiments, **B-1** blocks Phase 1 (production code), **B-MVP** blocks the MVP release, **B-pub** blocks publication/external contributions, **No** does not block anything scheduled. "Default" is what the plan assumes if nobody answers; defaults are chosen to be reversible.

## Questions the project owner must answer (summary)

| ID | Question | Blocks | Needed by |
|---|---|---|---|
| OQ-17 | Which hardware do you already own? **Update 2026-12-07: the GemRed caliper is not in hand yet; owner expects it Thursday 2026-12-10, so Phase 0b hardware experiments start then.** **Partial 2026-12-06:** a GemRed Wireless Digital Caliper 6" (Amazon listing: "Data Transfer to Excel/Phone/PC"; purchased 2026-12-05; part I-DCB / ASIN B0DF7N6VFF; retailer listings say Bluetooth 5.0, HID direct-connection mode and a vendor app, so it may have both HID and app modes; all unverified, see HARDWARE_COMPATIBILITY addendum). Pixel 10 Pro Fold and Snapmaker U1 per brief; everything else still to confirm. | B-0b | Day 0 |
| OQ-18 | Will you buy a Sylvac and ESP32 parts, and what is the budget? | B-0b | Day 0 |
| OQ-22 | May a sandboxed Google Play be installed on the test Pixel for the ARCore experiment? | B-0b (Exp 19) | Day 1 |
| OQ-19 | DCO or CLA? **DECIDED 2026-12-08: DCO** (owner). Takes effect when draft PR #22 merges. | B-pub | Before first outside contribution |
| OQ-20 | Confirm the licence set (AGPL-3.0-or-later, section-7 ARCore permission, planner library, fixtures, docs). **PARTLY DECIDED 2026-12-08:** application tier AGPL-3.0-or-later, copyright holder Ventoux Advisory; library, spec, docs and fixture tiers remain open. The owner reports a lawyer found the section 7 permission wording legally sufficient (wording only, as reported). | B-1 (LICENSE file), B-pub | Before Phase 1 ends |
| OQ-21 | Priority between plate templates and shaft templates | B-1 (template order) | Before Phase 2 |
| OQ-44 | Photo-assisted templates (ADR-0013): accept the ADR? Keep the reference photo inside the project, or discard it after the proposal? Plate or shaft proposals first (see OQ-21)? | Whether the feature starts; project format if photos are kept | Owner | No (after Phase 1 picture chooser) | Accept; discard the photo unless the user keeps it; plates first |
| OQ-45 | Opt-in online assist (ADR-0014): accept sending a downscaled phone photo to Gemini (arcore flavour only) with a user-supplied API key? Use ARCore for a rough scale? | Whether the photo-first phone-case start ships | Before the arcore client is released |
| OQ-23 | Which real parts and which accuracy tier do you need? | B-MVP | Before Phase 3 |
| OQ-24 | Repo and project name: `metrologie-android` or `metrologie-caliper`? **RESOLVED 2026-12-06: keep `metrologie-caliper`** (owner). Package id **DECIDED 2026-12-24:** `com.ventouxlabs.metrologie` (owner); the repository moved to `ventouxlabs` the same day. Trademark/domain check still open (see detail table). | B-pub | Before first push |
| OQ-25 | Distribution channels; willing to register with Google if required? **PARTLY DECIDED 2026-12-24** (owner): GitHub Releases, for Obtainium, under `ventouxlabs`; Google Play "probably". Registration of this app with Google and F-Droid remain open ([RELEASING.md](RELEASING.md)). | B-pub | Before first release |
| OQ-26 | Team size and weekly hours; coding agents used? | No (affects estimates) | Phase 1 start |

---

## A. Resolved by experiment or measurement

| ID | Question | Why it matters | Resolved by | Blocking | Default |
|---|---|---|---|---|---|
| OQ-1 | Do cheap BLE HID calipers deliver usable keystrokes (including F24) to a foreground Activity key sink on Pixel 10 Pro Fold/GrapheneOS, and does a text-field mode work? | Decides the cheap-caliper path (C5, R-01) | Exp 18 (and Exp 2) | B-MVP (GATE-A) | HID treated as unsupported until proven; manual entry works |
| OQ-2 | Is any cheap BLE caliper (SHAHE 5101L, Garant/Hoffmann HCT, others) an open GATT device? | Cheap-path decision (R-02) | Exp 1 | B-MVP (GATE-A) | Closed; ESP32 is the cheap path |
| OQ-3 | What are the real bias, repeatability and U of each caliper we own (6 lengths, inside/depth modes)? | Every accuracy figure and sigma; tier claims (R-18) | Exp 20 | B-MVP (GATE-B); not blocking Phase 1 code | Default budget U = ±0.04 mm (steel) / ±0.07-0.10 mm (printed), labelled "uncharacterised" |
| OQ-4 | Does ARCore install and track on GrapheneOS Pixel 10 Pro Fold with sandboxed Play, and does it survive the next OS update? | Whether the `arcore` flavour exists (R-05, U1) | Exp 19 (G-1..G-5, G-9) | B-0b exit for GATE-D; not blocking MVP | Marker-only default; ARCore unsupported |
| OQ-5 | Camera facts: minimum focus distance, intrinsics stability under OIS/AF, ARCore CPU image sizes, Shared Camera extra stream | Working distance, capture path (U5, R-08, R-09) | Exp 0 (0c; D-1, D-2, D-5) | B-0b exit | Own CameraX/Camera2 stream; working distance 30-40 cm |
| OQ-6 | Does a verified-board near-orthographic photo supply values (sd <= 0.1 mm) or only proposals? | Photo-layer UI wording; whether vision may fill MEASURED slots (U4, R-13) | Exp 16 | B-0b exit for GATE-C; not blocking M1 | Proposals only |
| OQ-7 | Is pure-Kotlin numerics adequate for rank/DOF decisions (rank tolerance, mixed units)? | Core language (U6, R-29) | Exp 9, 10 | B-1 (Phase 2 language) | Pure Kotlin; Rust/UniFFI fallback |
| OQ-8 | What are the real AprilTag corner noise and pose jitter on the Pixel at 25-40 cm, 12 MP? | Level 4-6 go/no-go (U3, R-16) | Exp 13 | No | Tracking off |
| OQ-9 | Does the on-device tessellator handle plates with holes and slots; does Snapmaker Orca import on-device 3MF; do DXF dimensions render in FreeCAD/LibreCAD? | Export deliverable (U9, R-30) | Exp 12 | B-MVP | STL via restricted shapes; companion fallback. **Note 2026-12-20 (G1, owner asked for STL and 3MF of the case): the case 3MF is written** next to the case STL (`<stem>_phone_case.3mf`, `<stem>_outline_case.3mf`), from the same mesh, stored zip; JVM tests read it back with the test's own reader. **The slicer check is still open:** no on-device 3MF, of the case or of the plain part, has been opened in Snapmaker Orca or any other slicer, so the question stays unanswered and the STL stays the main share button |
| OQ-10 | Sustained thermal and battery behaviour with camera + CV + BLE | Session length (R-10) | D-8, G-8, P7 | No (B-MVP only for AC-19) | 20-minute sessions |
| OQ-11 | What does fold/unfold do to an active camera or ARCore session? | UX posture rules (R-11) | D-9 | No | Lock posture during capture |
| OQ-12 | Does ARCore for Jetpack XR 1.0.0 create a session on the phone and expose camera frames/intrinsics? | XR provider (R-35) | D-10 | No | No Jetpack XR provider |
| OQ-13 | Do users prefer staged ranking to raw information-gain order; is the planner actually faster/better than pen and paper? | Product value (R-12) | Exp 9(e); MVP §8 value test | B-MVP (to interpret) | Staged ranking; value test run at first usable build |
| OQ-14 | Can assumption tests separate real-part misfit from bad readings? | Planner trust (R-15) | Exp 11 with worn and non-ideal parts | No | Show INCONSISTENT and propose relaxing assumptions |
| OQ-15 | What does ARCore (Play Services for AR) send, and does it work with Network off? | "No network" claim for the `arcore` flavour (R-27) | Exp 19 + router traffic capture | B-pub for any `arcore` privacy claim | Statement: "runs on Google Play Services for AR; not verified offline" |
| OQ-16 | ARCore raw-depth bias and sigma vs distance on the Pixel | Closes the literature gap; confirms depth demotion | Exp 17 | No | Depth is visualisation only |
| OQ-38 | Real behaviour of Android Bluetooth under 3 simultaneous BLE links plus camera | Multi-instrument plans | Exp 3 | No | One instrument at a time |

## B. Owner decisions

| ID | Question | Why it matters | Resolved by | Blocking | Default |
|---|---|---|---|---|---|
| OQ-17 | Hardware owned: Pixel 10 Pro Fold (confirmed?), which GrapheneOS release, any second phone; which calipers (brand, model, BLE or wired); micrometer; gauge blocks; pin gauges; rings; printer(s) besides Snapmaker U1; filament types (PLA/PETG); printer to produce the board; tripod/stand; Linux workstation specs (CPU/GPU/RAM) | Changes the critical path and shopping list (EXPERIMENTS §4, §6) | Owner | B-0b | Assume only the Pixel and the U1 |
| OQ-18 | Willingness and budget to buy: used Sylvac S_Cal EVO BT Smart (EUR 90-130), cheap probes (SHAHE, iGaging B06), ESP32-C3 boards and a wired caliper, gauge-block set, pin gauges, micrometer, rigid backing | Determines whether GATT, HID or ESP32 is the MVP path; whether Exp 20 can run | Owner | B-0b | Buy Sylvac used + iGaging + gauge blocks; defer SHAHE/ESP32 |
| OQ-19 | DCO sign-off vs lightweight CLA for contributions (CLA lets the maintainer grant exceptions; DCO is lighter) | The ARCore section-7 permission and any later relicensing need contributor consent otherwise (R-22) | Owner (recommendation: DCO + explicit maintainer-granted exception statement in the licence notice) | B-pub | DCO |
| OQ-20 | Confirm licence set: app + companion AGPL-3.0-or-later; section-7 ARCore permission text; planner library MPL-2.0 (only if no libslvs) or AGPL; project-format and driver specs Apache-2.0; fixtures CERN-OHL-S-2.0 (+ CC-BY-SA-4.0 for exported meshes); docs CC-BY-SA-4.0; validation data CC-BY-4.0 | LICENSE file is deliberately not created yet (brief §23) | Owner (after legal read of OQ-33) | B-1 (LICENSE file), B-pub | AGPL-3.0-or-later for everything software; planner AGPL until the solver choice is final |
| OQ-21 | Priority between **plate/bracket** templates and **shaft/cylinder** templates | Template build order; which worked example gets the first paper trial | Owner (what do you actually reverse-engineer?) | B-1 (Phase 2 ordering) | Plate with holes first (the brief's example), then cylinder family |
| OQ-22 | May sandboxed Google Play and Google Play Services for AR be installed on the GrapheneOS test device (in a separate profile if preferred)? | Exp 19 cannot run otherwise; is a privacy trade-off the owner must accept | Owner | B-0b (Exp 19 only) | If no: ARCore flavour untested and marked unsupported |
| OQ-23 | Which real parts and which accuracy tier (T2/T3/T4) do you need first; is any press/bearing fit in the target set? | Tests whether M1 is valuable to the owner; whether micrometer support is needed | Owner | B-MVP | T3, clearance fits only |
| OQ-24 | Repository and project name: brief says `metrologie-android`; this checkout is `metrologie-caliper`; is "Métrologie" free to use (trademark/domain/package id)? | Package id and signing cannot easily change after release | Owner | B-pub | `metrologie-android`, package id decided before the first release |
| OQ-25 | Distribution plan: GitHub Releases, F-Droid, Obtainium, Play (for `arcore`)? Willing to register as an Android developer if Google verification applies? | Release engineering; R-25 | Owner | B-pub | GitHub Releases + F-Droid (`foss`); no Play |
| OQ-26 | Team: solo or more; weekly hours; will coding agents implement the backlog under review? | Effort estimates (ROADMAP §2.1) and backlog sizing | Owner | No | One engineer + coding agents |
| OQ-27 | Units, locale and languages: metric only or inch support; UI language(s) | Parser and display design (inch calipers, fractional inches) | Owner | B-1 | mm and decimal inch; English |
| OQ-28 | Who can serve as user-trial participants (5 users; 3 operators for Exp 11)? | AC-18, AC-23, Exp 11 | Owner | B-MVP (for the value test) | Developer + 2-4 friends; limited statistical weight, documented |
| OQ-29 | Is a Linux companion wanted soon, and where would it run (workstation, NAS, Pixel Linux Terminal)? | Phase 5 scope; STEP/FCStd delivery | Owner | No | Phase 5 C0 CLI only |
| OQ-30 | Will findings and the decision memo be published? | Prior-art recheck and patent review first (OQ-35, OQ-32) | Owner | B-pub | Keep private until re-check done |
| OQ-31 | Is there budget for a legal opinion (ARCore in AGPL APK, patent claims)? | Gating `arcore` binaries and XR-glasses features | Owner | B-pub for `arcore`; Phase 8 gate | No budget: `arcore` ships only as build-from-source instructions; no XR-glasses mode |
| OQ-39 | Safety stance on modifying calibrated instruments (ESP32 soldering) and on warranty | Documentation; whether the project recommends modifications | Owner | No | Recommend only dedicated cheap calipers for modification |

## C. Legal and external facts

| ID | Question | Why it matters | Resolved by | Blocking | Default |
|---|---|---|---|---|---|
| OQ-32 | US 9342743 (Tesa SARL): what do all independent and dependent claims say; does any read on phone-viewfinder guidance; does equivalence apply; what about the EP counterpart? (Claims read 2026-12-22: one independent claim each in US and EP, both requiring a see-through HMD; see [PATENT_US9342743.md](PATENT_US9342743.md). Scope, equivalence and status remain for counsel.) | Gate on Phase 8 and any AR-glasses mode (R-24) | Patent attorney or a careful read of the PDF claims | B-pub for any AR-glasses feature; not blocking M1 | No XR-glasses guidance feature |
| OQ-33 | Is an AGPL-3.0 APK that includes the proprietary ARCore AAR with a section-7 permission acceptable; what must the notice say? | `arcore` flavour legality (R-21) | Lawyer review | B-pub (`arcore` binaries only) | `arcore` flavour not published as a binary |
| OQ-34 | Exact current state of Google developer verification (countries, dates, sideload paths, effect on GrapheneOS and F-Droid). **CHECKED 2026-12-22** ([DISTRIBUTION.md](DISTRIBUTION.md)): enforced since 2026-09-30 in Brazil, Indonesia, Singapore and Thailand for seven participating stores; Google says the global rollout begins January 2027 and expands over several months; adb and a one-time advanced flow remain for unregistered apps. **Still open:** dates per country and for non-store installs, GrapheneOS behaviour (PLAUSIBLE unaffected, untested), F-Droid's plan. Re-check at each release | Distribution plan (R-25) | Read official Google pages and F-Droid statements at release time | B-pub | Distribute via GitHub/F-Droid; document `adb install` |
| OQ-35 | Prior art not read: Hasselt AR-to-CAD thesis, ARCAD (SPATA read through its author's thesis 2026-12-22); unsearched Reddit, Scholar; Codeberg and GitLab searched in part ([PRIOR_ART.md](PRIOR_ART.md) section 7) | Novelty claim strength | Read and search | B-pub | No "first of its kind" claim |
| OQ-36 | OpenSCAD per-file licence ("GPL-2.0-or-later"?) and whether process-only use is clean | Companion packaging | Read source headers | No | Treat as GPL-2.0-only, process-only |
| OQ-37 | Pairing and transport security of the companion link | Phase 5 | Security review | No (Phase 5) | C0 file mode only |
| OQ-40 | Calibrated accuracy of Snapmaker U1 prints (no published figure) | Fixture design (R-04 family) | Print and measure compensation coupon | No | Measure every fixture; never rely on printed accuracy |
| OQ-41 | Protocols of Mitutoyo U-WAVE-TMB/TCB, Mahr, INSIZE, Leica, Mileseey, angle gauges | Future driver breadth | Buy and probe, or vendor documentation | No | Not supported |
| OQ-42 | ISO 13385-1 MPE tables, ISO 286 IT values, ISO 3650 block tolerances: figures were recalled, not retrieved | Citable tier language | Read standards or vendor datasheets | No | Do not cite numbers from these standards in the UI |
| OQ-43 | Does Android 17 targetSdk 37 break BLE or camera flows we rely on? | Release planning (R-34) | Test on a developer preview/emulator | No | Target the current stable SDK |

---

## Recommendations

1. Get answers to OQ-17, OQ-18 and OQ-22 on day 0; they decide the experiment order and the critical path.
2. Decide OQ-19 and OQ-20 before any outside contributor appears; write the LICENSE file only after OQ-20 is confirmed.
3. Keep every "default" reversible; do not build features around an unanswered owner question.
4. Re-read this list at each phase gate; remove questions only with a pointer to the experiment result or decision record that closed them.

## Open questions / unverified

- Whether the owner has already purchased any of the instruments or fixtures; EXPERIMENTS.md assumes only the Pixel and the U1.
- Whether the question set is complete; Phase 0b results will add new ones (expected: caliper-model quirks, board material, camera surprises).
- Several defaults (DCO, AGPL-everything, plate-first) are recommendations, not decisions.
