# Prioritised implementation backlog (Wave 2)

Status: written 2026-12-06, story status added 2026-12-22. Handed to coding agents. Phases follow `ROADMAP.md`; acceptance numbers (AC-nn) are defined in `MVP.md` §7; experiment IDs in `EXPERIMENTS.md`; open questions in `OPEN_QUESTIONS.md`. Module, type, path and format names follow `ARCHITECTURE.md` (§3-5), `DATA_MODEL.md`, `PROJECT_FORMAT.md` and `adr/` (reconciled 2026-12-06; see "Reconciliation notes" at the end). **Most of Phases 1 to 3 is built; see "Status per story", checked against the code on 2026-12-22.** The story texts below are the original plan and were not rewritten. Every threshold is a pre-registered proposal; if an experiment changes a number, update this file in the same change.

## How to use this backlog

- **Order:** phases in order; within a phase, epics in priority order; within an epic, rows top to bottom. A story may start when its "Depends" are done. Stories in different epics of the same phase may run in parallel unless a dependency says otherwise.
- **Size (engineer-days, including tests and review):** **S** <= 2; **M** 3-8; **L** 9-20. An L story should be split before assignment if more than one agent works on it.
- **Definition of Done (all stories):** unit tests for new logic; CI green on the `foss` and `arcore` flavours of `:app` (flavour dimension `spatial`; library modules have no flavours; ARCHITECTURE §5.4, ADR-0008); no new dependency outside the SPDX allow-list (LICENSING §8); no ARCore, GMS, ML Kit, Firebase or Play types in the `foss` flavour or in any persisted record; no `INTERNET` permission in any variant until companion stage C1 (ADR-0009); every user-visible number carries its provenance badge (`ValueClass`, with `ValueSource` and `Confirmation` available on long press) and uncertainty (stored as standard uncertainty k = 1, displayed as U at k = 2; DATA_MODEL §4.1); new strings pass the claims lint (AC-21); a short note in the relevant doc if behaviour or a number changed; evidence labels (VERIFIED/DEMONSTRATED/PLAUSIBLE/HYPOTHESIS/FUTURE) kept in any doc touched.
- **Rules for agents:** do not vendor Sylvac libraries or PDFs (Sylvac Free License); do not copy code from unlicensed repos (`Bluetooth-Calipers`, `esp32-caliper`, `pymtprotocol`); do not add NC-licensed model weights; do not use `security-crypto`; never persist ARCore anchors or world poses (DATA_MODEL I-11); keep every KMP module (`:core:*`, `:engine:*`, `:drivers:api`, `:drivers:decoders`, `:session`, `:project`, ...) free of `android.*`, `java.*` and `javax.*` imports in `commonMain` (ARCHITECTURE §5.1 rule 2; ADR-0004); append every raw instrument frame (bytes plus `ClockStamp`, `CLOCK_BOOTTIME`) to the raw log before decoding and keep decoder id and version with every reading (DATA_MODEL I-2); never rewrite ledger lines or raw frames (I-1); do not claim accuracy (MVP §6).
- **Conditional stories** are marked **[GATE-x]** and must not be started until the gate in `EXPERIMENTS.md` §1.3 has a recorded decision.

---

## Status per story (2026-12-22, `main` at 3751a50; E4-12, E4-13 and E5-2 updated 2026-12-23)

Checked against the code and tests (VERIFIED by reading; test results are DEMONSTRATED on the JVM or in CI only). **Done**: the software criteria are met. **Built**: the code exists, but an acceptance criterion needs a device, a program or people. **Partly**: the listed part is missing. No state here says that anything ran on a phone, and uncertainties stay `PLACEHOLDER`.

| Story | State | Evidence or what is missing |
|---|---|---|
| E0-1 | Done | `:calibration:analyseCaliperCheck`, unit-tested |
| E0-2 | Needs hardware | Exp 20 not run; there is no instrument-profile file or schema |
| E0-3 | Replaced | Own marker board instead of ChArUco (ADR-0011), SVG and PDF. One print measured 99.5 mm on a 100 mm bar, so the 0.15 % criterion is not shown |
| E0-4, E0-5, E0-6 | Not built | Need a phone and prints. GATE-C has no recorded decision |
| E0-7 | Needs hardware | Bluetooth driver is in the app; no GATT caliper has been connected (OQ-18) |
| E0-8 | Partly | One GemRed session, five presses recorded, not 100 (`results/2026-12-11-gemred-hid.md`) |
| E0-9 | Partly | ARCore scale spike ran on 2026-12-13 and was dropped; no G-1 to G-5 report or network-off test |
| E0-10 | Not built | Only a synthetic sweep of the app's own detector exists |
| E0-11 | Not done | No gate decision is recorded; the owner approved building ahead of the experiments |
| E1-1 | Done | Fewer modules than planned: no `:project:android`, `:testing:simulator` or `:perception:arcore` |
| E1-2 | Partly | #153, #160. Missing: licence-direction rule and ARCore, Bluetooth and native containment rules |
| E1-3 | Done | #143. Finds wording, not paraphrases |
| E1-4 | Done | `dco.yml`, `CONTRIBUTING.md` |
| E1-5 | Partly | Application `LICENSE`, `NOTICE` and generated listing (#153). Other tiers need OQ-20; licence texts and NOTICE files of dependencies are in the app (Settings > Licences and source code), collected by the build |
| E2-1 | Done | Replay and simulated instrument live in `:drivers:api` |
| E2-2 | Built | Checked against the published example and synthetic frames; AC-01 and AC-03 need a Sylvac |
| E2-3 | Partly | Kable transport with reconnect; no raw `BluetoothGatt` implementation. AC-02 needs hardware |
| E2-4 | Not built | No foreground service; reconnecting pauses while the app is in the background |
| E2-5, E2-6 | Done | Manual entry; stable-reading rule |
| E2-7 | Partly | #154, outside jaws. Missing: inside-jaw offset, depth, reuse in another project, a stored `InstrumentProfile`. No real check |
| E2-8 | Partly | Raw input log on the Devices screen. Missing: stored inspector sessions and replay in the app |
| E2-9 | Built | A GemRed's keys reached the app and an inch-mode press was refused (2026-12-11); AC-04 (100 of 100) not run |
| E2-10 | Done | I-17 tested |
| E2-11 | Not built | GATE-A; needs hardware |
| E3-1 | Partly | Types done. Only the template schema is published; there are no JSON Schemas for the data model |
| E3-2, E3-3 | Done | JVM tests, including torn tails, forks and damaged archives. `:project:android` was not needed as a module |
| E3-4 | Done | Readings format 3 (#164). Not opened in LibreOffice |
| E3-5 | Done | #151; limits in PROJECT_FORMAT 9.3; not checked against a real caliper's frames |
| E3-6 | Done | JVM tests, reopen included |
| E3-7 | Partly | #163. Missing: a golden project per past format version; the Python verifier waits for the companion |
| E4-1 | Done | #157. No Cholesky kernel, and nothing uses one |
| E4-2 | Partly | `+ - * /` and `sqrt`; no `sin`, `cos`, `atan2` (no template needs them) |
| E4-3 | Partly | #162. The geometry program is not part of a template |
| E4-4, E4-5, E4-6 | Done | #149, synthetic readings |
| E4-7 | Partly | Least squares with covariance; no Huber loss |
| E4-8 | Done | AC-07, #157 |
| E4-9 | Done | `PlannerTest` |
| E4-10 | Done | AC-08, #149 |
| E4-11 | Partly | Assumptions toggle and replan. Missing: a datum confirmation step, discrete choices stored as assumptions |
| E4-12 | Partly | #149, #168: with up to three extra checks, 71 of 74 simulated variants reach 95 % (synthetic readings, PLACEHOLDER uncertainties). AC-09 is not met for three 4x3 plate variants, which get a "weaker check" warning (ADR-0022, Proposed) |
| E4-13 | Done | #157. Runs on a GitHub runner, not in a container; a required check on `main` since 2026-12-23 (administrators can bypass it) |
| E4-14 | Not built | Needs a phone (AC-10) |
| E4-15 | Partly | #166, SYNTHETIC logs only; needs a recorded session |
| E4-16 | Not needed so far | GATE-E is not recorded; the oracles found no unexplained disagreement |
| E5-1 | Partly | App, project list and settings; no first-launch statement |
| E5-2 | Partly | Connect, live value and check summary; no zero-check step. Connect works with no project open (#169). Not run with a Sylvac |
| E5-3 | Partly | Template picker and assumptions; no datum or instrument-inventory step |
| E5-4, E5-5 | Built | AC-18 and AC-17 need people |
| E5-6 | Built | Wording tested in JVM tests; the colour rule (AC-24) has no recorded review |
| E5-7 | Built | **All readings** on Measure and **Check all readings** on Export: every reading with class, U (k = 2), basis, source and whether it is confirmed, the sizes worked out from them, correct and retake. Missing: temperature and other conditions (the app records none) and a reason typed for a correction. The logic is unit-tested, the screen is not |
| E5-8 | Partly | Live preview with a schematic list; no photo with drawn dimensions |
| E5-9 | Done | #165; not for a printed case; not seen on a device |
| E5-10 | Partly | No recorded pass over the failure paths |
| E5-11 | Not built | Needs a phone (AC-19) |
| E6-1, E6-2, E6-3 | Done | #144, #152, #155, all built-in templates (AC-14 in CI) |
| E6-4 | Built | STL and 3MF are read back in CI; AC-15 needs Snapmaker Orca |
| E6-5 | Built | Read by ezdxf in CI; AC-16 needs FreeCAD and LibreCAD |
| E6-6 | Partly | #144. FreeCAD is not in the job |
| E6-7 | Partly | Macro written, never run in FreeCAD and not offered in the app |
| E6-8 | Done | `export.json` and the level shown on the Export screen; SYNTHETIC label #164 |
| E7-1 | Partly | #156, reproducible unsigned build; signed release workflow ([RELEASING.md](RELEASING.md)), not yet run with a key. No release, no F-Droid metadata |
| E7-2 | Partly | #142. Review by someone other than the author has not happened |
| E7-3 | Done | #147; the protocol has not been used |
| E7-4 | Partly | #146, computation only; no capture in the app, no study |
| E7-5 | Needs people and hardware | OQ-28 |
| E8-1 | Partly | Board PDF and six-length check; the result is not saved to the project |
| E8-2 | Partly | CameraX preview and analysis in `:feature:viewfinder`; no 12 MP capture, focus lock or `FrameSource` |
| E8-3 | Not built |  |
| E8-4 | Partly | Own detector with an assumed camera model, not OpenCV; accuracy not measured |
| E8-5 | Partly | Interface and `MarkerOnlyPerception`; no gyro bridge or object tracking |
| E8-6, E8-7, E8-8 | Not built | E8-7 and E8-8 depend on GATE-C |
| E8-9 | Not built | The photo sketch and tapped outline (ADR-0015, 0018, 0019) are a different feature; they give ESTIMATED shapes |
| E8-10, E8-11 | Not built | GATE-D; legal review. The `arcore` flavour links no ARCore |
| E8-12 | Needs hardware |  |
| E9-1 to E9-5 | Not built | E9-1 is gated by the value test; whether a companion is wanted is the owner's decision |
| E10-1 to E12-3 | Not built | Gated or future |
| L-1 | Done | #150. Counsel's review is open (OQ-32) |
| L-2 | Partly | Section 7 wording is in `NOTICE`; the owner reports a lawyer's review of the wording. Releasing an `arcore` binary is still gated (OQ-31) |
| L-3 | Done for 2026-12-22 | #148; repeat at each release |
| L-4 | Partly | #150. Hasselt thesis, ARCAD and the SPATA paper not readable; Reddit, Scholar and Codeberg not searched |
| L-5 | Done | #160; permission tables are checked against the APKs |
| V-1 | Not done | Needs recorded logs and a dataset licence (OQ-20) |
| V-2 | Not built |  |
| V-3 | Needs hardware |  |
| H-1, H-2 | Needs hardware | OQ-17, OQ-18 |

---

## Phase 0b - Feasibility sprint (throwaway code lives in `/spikes/`, not in the app)

### Epic E0: Experiments and spikes

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E0-1 | Exp 20 data harness: spreadsheet or small JVM tool that ingests gauge-block readings and outputs bias, sd, fit vs length, U (k = 2), jaw-tilt table | S | Given a CSV of readings, outputs the table of EXPERIMENTS Exp 20; unit-tested against hand-computed example | none |
| E0-2 | Exp 20 execution notes and instrument-profile JSON for each owned caliper | S | Dated note with raw data location; profile JSON validates against the driver-profile schema (`schemas/`, Apache-2.0) and carries the fields of an `InstrumentCheck` calibration record (DATA_MODEL §5) once E3-1 exists | E0-1, hardware (H-1) |
| E0-3 | Exp 0: ChArUco board generator script (A4, 8x12, 24/18 mm, DICT_4X4) with pitch-correction input, plus procedure doc | M | Printed board's measured 6-square span within 0.15% after correction; script reproduces the board PDF byte-identically | none |
| E0-4 | Exp 0: camera facts probe app (min focus distance, physical IDs, intrinsics, CPU image sizes, Shared Camera extra stream, ARCore-reported vs calibrated intrinsics, `SENSOR_INFO_TIMESTAMP_SOURCE` and whether camera timestamps are `CLOCK_BOOTTIME`) | M | Logs to JSON; answers D-1, D-2, D-5, D-6, U5 and ARCHITECTURE O-4 with raw data | none |
| E0-5 | Exp 0: intrinsics calibration analysis (Python/OpenCV) over >= 30 views, 3 days | S | RMS < 0.5 px reported with spread across days | E0-3, E0-4 |
| E0-6 | Exp 16: capture app + analysis for near-orthographic hole/outline measurements with and without height and parallax corrections | M | Produces Bland-Altman for 3 plate thicknesses x 2 distances; reports bias and sd; verdict "values" or "proposals" per GATE-C | E0-5, E0-2 |
| E0-7 | Exp 1/2/3: BLE bring-up app (scan, connect, notify, raw log, reconnect statistics, permission flow) on Pixel/GrapheneOS and control phone | M | Meets Exp 2 criteria on Sylvac; report on 3 concurrent links and screen-off reconnect | hardware (H-1) |
| E0-8 | Exp 18: HID key-sink and text-field capture test activity | S | 100 captures logged with scan/key codes; F24 behaviour documented | HID caliper |
| E0-9 | Exp 19: minimal ARCore hello-AR with G-1..G-5 report page (profile, availability, tracking state, failure reasons) | S | Result note with OS release and Play Services for AR version; network-off test recorded | OQ-22 |
| E0-10 | Exp 13 spike: static tag jitter harness (tag36h11, 41h12, OpenCV ArUco; 640/1080/12 MP) | M | Reports corner noise (px), jitter (mm), flip rate; GO/NO-GO against INSTRUMENT_TRACKING §7 | E0-5, printed tags |
| E0-11 | Result notes + updated assumption register (U1-U10) and ADR addenda for GATE-A..F | S | Each GATE has a recorded decision with a link to raw data | E0-2..E0-10 |

(Exp 9/10 continue as E4-x below; they begin in Phase 0b.)

---

## Phase 1 - Connected capture and project foundation

### Epic E1: Project scaffold, CI and compliance

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E1-1 | Gradle multi-module scaffold per ARCHITECTURE §4: `build-logic/` convention plugins, `libs.versions.toml`, `:app` (flavour dimension `spatial`: `foss`, `arcore` with a stub `:perception:arcore`), and the Phase 1 modules created lazily: `:core:model`, `:core:numerics`, `:drivers:api`, `:drivers:decoders`, `:drivers:android`, `:project` (KMP) + `:project:android`, `:session`, `:testing:fixtures`, `:testing:simulator`, `:feature:instruments`; KMP modules use the `jvm()` target only (ADR-0004, ARCHITECTURE W2-3). Later modules (`:engine:*`, `:export`, `:geometry`, `:perception:*`, `:camera:camerax`, `:cv:opencv`, `:tracking`, `:calibration`, `:recognition`, `:viewfinder:*`, `:scan`, `:companion:client`) are added when their first code lands (reconciled with ADR-0004) | M | `./gradlew build` green on `foss` and `arcore`; KMP modules compile with no Android SDK on the classpath; `:engine:*` depends only on `:core:*` | E0-11 |
| E1-2 | CI pipeline: unit tests, lint, licence allow-list (SPDX) check with SBOM per flavour, deny-list for `com.google.ar`, `com.google.android.gms`, `com.google.firebase`, `com.google.mlkit`, `com.google.android.play` on the `foss` runtime classpath, `models.lock` check for any bundled weight, 16 KB page-alignment check for any `.so`, `aapt dump permissions` check, and the mechanical module rules of ARCHITECTURE §5.1 (no `android.`/`java.`/`javax.` in KMP `commonMain`; ARCore, Bluetooth and native containment; licence direction MPL-tier to AGPL-tier forbidden) | M | Pipeline fails on a seeded forbidden dependency and on an INTERNET permission in any variant (AC-20; the `airgap` APK of AC-20 is every variant until the `net` dimension exists at C1, reconciled with ADR-0009) | E1-1 |
| E1-3 | Claims lint: scan UI strings, exports and README for prohibited terms (MVP §6.2) | S | CI fails when a seeded string such as "metrology-grade" is added (AC-21) | E1-2 |
| E1-4 | DCO sign-off check and contribution guide **[after OQ-19]** | S | PR without `Signed-off-by` fails | OQ-19 |
| E1-5 | LICENSE files per tier (AGPL-3.0-or-later for `:app`, `feature:*`, Android adapters and `companion/`; MPL-2.0 candidate for `:core:*`, `:engine:*`, `:drivers:api`, `:drivers:decoders`; Apache-2.0 for `schemas/` and format specs), section-7 ARCore permission text, NOTICE/THIRD_PARTY_LICENSES generation **[after OQ-20]** (reconciled with ADR-0008) | S | Files present; THIRD_PARTY generated in CI; text reviewed by the owner; ADR-0008 status updated by the maintainer | OQ-20 |

### Epic E2: Instrument layer

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E2-1 | `:drivers:api` interfaces `Transport` (kinds `BLE_GATT`, `BLE_HID_KEYS`, `BT_CLASSIC_RFCOMM`, `USB_SERIAL`, `REPLAY`, `SIMULATED`), `ProtocolDecoder<S>`, `InstrumentCapability` (renamed from `Capability`, DATA_MODEL X-4), `Instrument`, `DriverRegistry`; `RawFrame` append-only log (`raw/<instrumentId>/<session>-NNNN.jsonl`, `bytesHex` + `ClockStamp`; PROJECT_FORMAT §8); `ReplayTransport` and `SimulatedTransport` in `:testing:simulator` | M | Decoders are pure functions; replaying a recorded log reproduces identical readings (AC-05); no Android types in `ProtocolDecoder`; frame is appended before decode; `seq` gaps detected | E1-1 |
| E2-2 | Sylvac SDS/SMS decoder `sylvac.sds-sms/1` in `:drivers:decoders` (int32 LE, exponent/unit, resolution, `InstrumentMode`) written from the spec; sample-code references only (family F2, ADR-0007) | M | 500-reading replay equals expected values; golden vector `A0 06 3A 01` with exponent -9 gives exact `Decimal(20_580, 3)` = 20.580 mm; unit and resolution parsed; no vendored Sylvac library | E2-1, E0-7 |
| E2-3 | `BleGattTransport` in `:drivers:android` (the only module touching `android.bluetooth.*`): Kable behind the `Transport` interface with a raw `BluetoothGatt` reference implementation kept (reconciled with ADR-0007); `ConnectionSupervisor`; permission handling (`BLUETOOTH_SCAN` neverForLocation, `BLUETOOTH_CONNECT`, minSdk 31); reconnect policy; receive stamp is the first line of the callback | M | AC-02 on Pixel/GrapheneOS (95% reconnect after 20 forced disconnects); no location permission in manifest | E2-1 |
| E2-4 | Foreground service (type `connectedDevice`) in `:drivers:android`, only while a `ProjectSession` measurement session is open | S | Service starts/stops with session; reconnect works with screen off per Exp 3 outcome | E2-3 |
| E2-5 | Manual entry capability (`ValueSource.MANUAL_ENTRY`, `CaptureMethod.MANUAL_ENTRY`) | S | Keypad entry creates a `Measurement` with `raw = null`, typed text in `rawText`, and `source = MANUAL_ENTRY` (DATA_MODEL I-2) | E2-1 |
| E2-6 | Stable-reading and capture-eligibility rule in `AcquisitionPipeline` (`:session`): button event, or count stable within +-1 for 300 ms (`CaptureMethod.STREAM_STABLE_AUTO`; ARCHITECTURE §7.5) | S | Unit tests for jitter and hold behaviour; configurable | E2-1 |
| E2-7 | `InstrumentProfile` model plus characterisation entry UI that writes an `InstrumentCheck` calibration record (gauge-block table to zero offset, scale error, repeatability, inside-jaw offset, `derivedUncertainty` with basis `GAUGE_BLOCK_CHECK`) | M | Profile and `InstrumentCheck` round-trip in a `.metrologie` export; affected `Measurement`s carry the `CalibrationRef`; the decoded value and raw frames stay unchanged and the correction is shown beside them; the `PLACEHOLDER` basis is replaced (DATA_MODEL I-6) | E3-1, E0-1 |
| E2-8 | BLE/HID inspector in `:feature:instruments` with session replay; built before the guided screens (ADR-0007 item 5) | M | Shows advert, GATT table, raw frames; sessions stored under `inspector/` (role `inspector-log`, prunable); replay via `ReplayTransport` works offline | E2-3 |
| E2-9 | `HidKeySink` (`:drivers:android`) + `hid.wedge/1` parser, family F1 (Enter or 400 ms silence; `InputDevice` filter; text-field fallback) **[GATE-A: only if Exp 18 passes]** | M | AC-04 on the owner's HID caliper; parse failure preserves raw string in `rawText`; readings are `TimingQuality.COARSE`, `PROPOSED` until confirmed, no automatic spatial association (DATA_MODEL I-18) | E2-1, E0-8 |
| E2-10 | Contact-mode model: `ContactMode` (OUTSIDE/INSIDE/DEPTH/STEP) declared by the user or plan per reading (`modeDeclaredBy`), kept separate from the instrument's own `InstrumentMode` (NORMAL/MIN/MAX/DELTA/HOLD; DATA_MODEL X-8) | S | `contactMode` is part of each `Measurement`; planner can read it; MIN/MAX/DELTA/HOLD readings are excluded from estimation unless declared (I-17) | E3-1 |
| E2-11 | ESP32 open-GATT profile spec (family F3, mirrors Sylvac SDS semantics) and firmware for one wired caliper family (Digimatic or 24-bit scale) **[GATE-A: only if Exp 1/18 fail]** | L | Spec published (Apache-2.0); decode matches display at 20 positions across range and both units; our own firmware (no copied code) | E0-7, hardware |

### Epic E3: Project, data model and session (`:core:model`, `:project`, `:project:android`, `:session`)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E3-1 | `:core:model` per DATA_MODEL: `Decimal`/`Quantity`, `ClockStamp`, `Uncertainty` (standard k = 1 with terms and basis), `ValueClass` (ESTIMATED/MEASURED/INFERRED/ASSUMED) with `ValueSource`, `Confirmation` and `ModelStatus`, `InstrumentRef`, `RawFrame`, `Measurement` (value, display, `contactMode`, `instrumentMode`, `timing`, `conditions`), `Association`, `Feature`, `Assumption`, `TemplateInstance`, `PlannedMeasurement`/`PlanDecision`, `CalibrationRecord` family, `PoseEstimate`, `LedgerEntry`; JSON Schemas in `schemas/` (Apache-2.0); `kotlinx.serialization`, camelCase fields, UPPER_SNAKE enums | M | Types and JSON schema checked in; the DATA_MODEL §6.3 Sylvac example and the PROJECT_FORMAT §13 examples validate; no Android/ARCore/`java.*` types | E1-1 |
| E3-2 | `:project` (KMP) filesystem store of record per `PROJECT_FORMAT.md` and ADR-0010: `filesDir/projects/<projectId>/`, `manifest.json` + `manifest.sha256`, hash-chained JSONL ledgers under `ledgers/`, `fsync` on every commit, atomic manifest rewrite at checkpoints, torn-tail recovery; `:project:android` for SAF, FileProvider and atomic file ops; no Room or SQLite as store of record; backups disabled; no storage permission | M | Create/open/save/delete projects; survive process death and a torn last line (recorded as `tornTail`); unknown fields preserved on rewrite; golden-project migration test v1 -> v1 | E3-1 |
| E3-3 | `.metrologie` archive (ZIP, MIME `application/vnd.metrologie.project+zip`) export/import round trip, profile FULL, with raw frames and `ClockStamp`s; import runs the safety checks, hash/chain verification and the invariant validator (PROJECT_FORMAT §11.1) | M | Round trip is bit-exact (AC-12): ledgers, blobs and sealed raw segments byte-identical; diverging ledgers import as a fork with `forkedFrom` | E3-2 |
| E3-4 | CSV and JSON readings export (DATA_ONLY profile) with the PROJECT_FORMAT §11.2 columns: value class, standard uncertainty (k = 1) and uncertainty basis | S | Opens in LibreOffice; header documents units and conditions and states when any basis is `PLACEHOLDER`; written with an `exports/<exportId>/export.json` provenance header | E3-1 |
| E3-5 | Share-sheet export, profile SHARE: EXIF/XMP stripped into new blobs, salted hashes for instrument serials and BLE MACs, `redaction` object in the manifest (DATA_MODEL I-21) | S | Test image with GPS EXIF exports without it; the private project still holds the unmodified original; redaction record lists what was removed | E3-3 |
| E3-6 | `:session` (KMP): `ProjectSession` single-writer actor (commands `CaptureReading`, `ConfirmMeasurement`, `Associate`, `WaivePlanItem`, `AcceptAssumption`; state is a fold of the ledgers; undo is a superseding `PUT` or `RETRACT`) and `AcquisitionPipeline` (pose-window query, capture rules, association, plausibility gate). Added in reconciliation: ARCHITECTURE §3.2 and §6.1 require it and no story owned it | M | State rebuilt after a kill from ledgers and raw log; every commit is `fsync`ed; runs on the JVM with `:testing:simulator`; no Android types; replan hook to `:engine:planner` wired when E4-9 lands | E2-1, E3-2 |
| E3-7 | Invariant validator (DATA_MODEL §11), golden-project suite (one project per format version plus deliberately damaged variants; release gate per ADR-0010) and standalone `metrologie verify` (Kotlin JVM; Python equivalent for the companion). Added in reconciliation | M | Validator runs on import and in CI; damaged golden projects report the exact failing entry and are never auto-repaired | E3-2 |

---

## Phase 2 - Planner and estimator core (parallel with Phase 1)

### Epic E4: Estimator and planner (`:core:numerics`, `:engine:constraints`, `:engine:planner`; KMP `commonMain`, `jvm()` target only, no Android or `java.*`; ADR-0004)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E4-1 | `:core:numerics` dense linear algebra kernel: QR with column pivoting, SVD, Cholesky, rank with columns scaled by prior sigma | M | Rank agrees with NumPy on 1000 random and 100 adversarial matrices (mixed units, near-singular) | E1-1 |
| E4-2 | `:core:numerics` forward-mode AD over the expression set (`+ - * /`, sqrt, sin, cos, atan2) | M | Jacobians match finite differences within 1e-8 on test expressions | E1-1 |
| E4-3 | `:engine:constraints` template DSL: JSON schema, loader, validation (parameters, assumptions, datums, features, techniques, geometry program); templates are content-hashed JSON stored in the project (`templates/<sha256>.json`, DATA_MODEL I-20) | M | Invalid templates rejected with line-level errors; round trip; schema published in `schemas/`; `TemplateInstance.templateHash` resolves to the stored file | E4-2 |
| E4-4 | Templates: block, cylinder, hollow cylinder, stepped shaft | M | AC-06 holds for each (minimal set = n; DOF falls by one per independent reading in any order, 1000 random theta) | E4-3, E4-8 |
| E4-5 | Template: plate with holes (regular grid, equal diameters, axis-aligned) with assumptions and assumption tests | M | Reproduces MEASUREMENT_PLANNER §9 table (n = 8; rank/DOF per step) | E4-3, E4-8 |
| E4-6 | Templates: L-bracket and slot (+ single-hole plate generalisation) | M | AC-06; documented minimum counts replace the Wave-2 estimates in MVP §3 | E4-5 |
| E4-7 | `:engine:constraints` estimator: weighted NLS (Levenberg-Marquardt, Huber) in parameter space with covariance, fed by `ReadingGroup`s; shared calibration parameters optional | M | Reproduces the fusion worked examples (e.g. 8.3 vs 8.02 -> 8.023 +- 0.020) in tests | E4-1, E4-2 |
| E4-8 | `:engine:constraints` analyzer: rank, DOF, null space, per-parameter determinacy, redundancy numbers, chi-square, minimal detectable bias, per-reading check groups; also classifies each parameter into a `ValueClass` | M | AC-07 vs NumPy/libslvs/ezpz oracles on 100% of generic cases | E4-1, E4-2 |
| E4-9 | `:engine:planner` ranker: staged (rank-increasing first, then interpretability-adjusted gain per effort, then checks) + `PlannedMeasurement` builder (stable `PlanItemId`) + explanation text | M | Plate example picks the order recorded in MEASUREMENT_PLANNER §9; every proposal has a reason string | E4-8, E4-7 |
| E4-10 | `ModelStatus` predicate: UNDER_CONSTRAINED / DETERMINED_UNVERIFIED / VERIFIED / INCONSISTENT with accuracy-class check; VERIFIED needs DOF 0, assumption tests passed or waived, redundancy above threshold (DATA_MODEL I-8) and no `PLACEHOLDER` uncertainty basis in any contributing term (I-6; reconciled with ADR-0001) | M | AC-08: zero false DETERMINED/VERIFIED over 10 000 randomised under-constrained sets; a model whose readings all use `PLACEHOLDER` uncertainty never reports VERIFIED | E4-8 |
| E4-11 | Assumption handling by re-parametrisation (ADR-0004 item 4) using the `Assumption` ledger; assumption-test readings (`PlanRole.ASSUMPTION_TEST`); discrete template choices carried as marked assumptions (`DISCRETE_CHOICE`) | M | Toggling an assumption replans; datum confirmation breaks symmetry in tests | E4-5, E4-9 |
| E4-12 | Gross-error detection (normalised residuals, leave-one-out) | S | AC-09: 0.5 mm injected error flagged in >= 95% of trials at <= 1% false alarms | E4-7, E4-8 |
| E4-13 | Oracle CI job (Linux, `oracles/` Python harness, outside Gradle): NumPy, libslvs and ezpz comparison on sketchable profiles | M | Job runs headless in a container; failure blocks merge; GPL oracles never linked into the app (test oracles only, ADR-0004 item 3) | E4-8 |
| E4-14 | Replan latency benchmark on the Pixel | S | p95 < 50 ms for n <= 30 (AC-10); result written to the experiment note | E4-9, E1-1 |
| E4-15 | Replay harness: feed E2 raw logs (`ReplayTransport`) through decoder -> `ProjectSession` -> planner for offline Exp 11 | S | A recorded plate session reproduces the same final parameters twice | E2-2, E4-9 |
| E4-16 | **Fallback [GATE-E]:** Rust core with UniFFI bindings for kernel and estimator behind the same data-in/data-out interface; requires a new ADR superseding ADR-0004 (reconciled with ADR-0004) | L | Same test suite green against the Rust core; 16 KB aligned `.so` | E4-1..E4-12 (only if Exp 9 fails) |

---

## Phase 3 - Guided capture and export (MVP release M1)

### Epic E5: Guided-capture UX (Kotlin/Compose: `:app`, `:feature:projects|instruments|guided|calibrate|export`, `:viewfinder:scene|compose`; screens observe `ProjectSession` only)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E5-1 | `:app` shell and `:feature:projects`: navigation, project list, settings, first-launch statement (offline, tiers, no professional claim) | M | Statement matches MVP §6; no `INTERNET` permission in any variant | E3-2, E3-6 |
| E5-2 | Instrument connect flow (scan list, connect, live value, unit, zero check, profile status) | M | Walkthrough steps 2-3 of MVP §9 pass on the Pixel with Sylvac | E2-3, E2-7 |
| E5-3 | Template picker, assumptions screen with one-line explanations, instrument inventory, datum confirmation (`PartFrame` datums A/B/C) | M | Walkthrough steps 4-5; assumptions toggle replans | E4-11 |
| E5-4 | Plan screen: template diagram with the active measurement highlighted; next-reading explanation; skip/alternative | L | Highlight matches `PlannedMeasurement`; works without camera; usability test AC-18 | E4-9 |
| E5-5 | Capture/confirm/correct/retake/undo (each a ledger revision, never an edit) with the stable-reading rule and `contactMode` selection | M | Walkthrough step 6; wrong-slot rate <= 2% in a 100-measurement test (AC-17) | E2-6, E5-4 |
| E5-6 | Completeness status line from `ModelStatus` (DOF n of N; determined, unverified; verified; inconsistent) and conflict guidance | M | Status strings from the Exp 10 test matrix; never "done" for DOF 0 with no checks; "verified" unavailable while any uncertainty basis is `PLACEHOLDER` (reconciled with ADR-0001); colour not the only channel (AC-24) | E4-10 |
| E5-7 | Review table with provenance badge (`ValueClass`), value, U (k = 2, derived from stored k = 1), uncertainty basis, instrument, conditions; edit/override as a new revision with logged `reason` | M | AC-22: no unlabelled number | E5-6 |
| E5-8 | Optional live camera preview with static diagram overlay and photo capture with drawn dimensions (no registration); `Photo` + `CaptureMetadata` sidecar stored per photo from day one | M | Photo export carries dimensions identical to stored values (AC-13); EXIF stripped in the SHARE export, original kept unmodified in the private project (reconciled with ADR-0010) | E5-7 |
| E5-9 | "Compare print to model" screen (informational) | S | Shows deltas; label states it is not a validation | E5-7 |
| E5-10 | Accessibility and error-state pass (permissions denied, caliper asleep, inch/mm mismatch, background reading) | M | Walkthrough failure paths pass; touch targets >= 48 dp | E5-5 |
| E5-11 | Soak test harness P7 (20-minute guided session, thermal/battery log) | S | AC-19 on the Pixel | E5-5 |

### Epic E6: Export (`:export`, `:geometry`; outputs recorded under `exports/<exportId>/` with an `export.json` provenance header)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E6-1 | `ModelIR` from template instance (named parameters with `ValueClass` and sigma, geometry program hash, provenance comments; snapshot under `snapshots/model/`) | M | Round trip from planner state; unit-tested | E4-5 |
| E6-2 | OpenSCAD, CadQuery and build123d script generators | M | AC-14 on plate and stepped cylinder: builds unedited in the pinned container; parameter change regenerates | E6-1 |
| E6-3 | **[GATE: Exp 12 criteria (1)-(3)]** Kotlin tessellator in `:geometry` for extruded polygon-with-holes and revolve profiles (earcut port, hole bridging); companion STL is the fallback (reconciled with ADR-0005) | L | Watertight meshes; volume within 0.1% of analytic for plate with 4 holes, slot and L-bracket | E6-1 |
| E6-4 | **[GATE: Exp 12 criteria (1)-(3)]** STL (binary) and 3MF (millimetre unit metadata) writers in `:export` | M | AC-15: loads in Snapmaker Orca and slices without repair | E6-3 |
| E6-5 | SVG and DXF dimensioned drawings | M | AC-16: opens in FreeCAD and LibreCAD with correct dimension text | E6-1 |
| E6-6 | Export CI container (pinned CadQuery/OCP/build123d/FreeCAD/OpenSCAD/ezdxf): builds every backend, compares volume and bbox with analytic values | M | Volume within 0.1%, bbox within 0.05 mm on all templates | E6-2, E6-4 |
| E6-7 | FreeCAD macro template with DoF == 0 assertion [stretch]; a companion-side `cad_generate` asset (the phone never writes FCStd or STEP; reconciled with ADR-0005 and ADR-0009) | M | Macro produces constrained sketch with no conflicts in CI | E6-6 |
| E6-8 | `export.json` header and tier statement (instrument, mode, U, conditions, provenance, `PLACEHOLDER` statement per DATA_MODEL I-6) in every format, plus the output level stated in the UI (parametric script, dimensioned sketch, mesh, B-rep; ADR-0005 item 3) | S | AC-22; claims lint passes | E5-7 |

### Epic E7: Release and value test

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E7-1 | Signed `foss` release pipeline (the only artefact promised until legal review L-2 for `arcore`, ADR-0008 item 6), reproducible-build settings, F-Droid metadata, GitHub Releases + Obtainium config | M | F-Droid lint passes; APK reproducible across two CI runs | E1-2 |
| E7-2 | User documentation: first-day guide (MVP §9), instrument matrix, claims page | S | Reviewed by someone other than the author; claims lint passes | E5-5 |
| E7-3 | Value-test protocol and data sheets (MVP §8), including whether STEP/FCStd or dense reconstruction is wanted (input to the E9-1 gate) | S | 5-participant protocol with counterbalancing and logging forms | E5-7 |
| E7-4 | Gauge R&R workflow (10 parts x 3 repeats) using the app | S | Produces %GRR and ndc for one operator across sessions | E2-7 |
| E7-5 | MVP acceptance run: execute MVP §7 release rule and publish results (including failures) | M | A table of AC-01..AC-24 with pass/fail and data links | all of Phase 3 |

---

## Phase 4 - Board and photo layer; optional ARCore (gated by Exp 0/16/19/7/4)

### Epic E8: Board, camera pipeline and photo annotations (`:camera:camerax`, `:perception:api|markeronly|arcore`, `:cv:opencv`, `:tracking`, `:calibration`, `:recognition`)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E8-1 | In-app board PDF generator with pitch-correction field and verification wizard (6-square caliper span) writing `BoardSpec` and a `BoardScaleCalibration` record | M | Board scale error after correction < 0.15% on the owner's print | E0-3 |
| E8-2 | `:camera:camerax` implementing `FrameSource` (declared in `:perception:api`; one owner of the camera per session): 12 MP still + >= 1080p analysis stream, focus lock, OIS/EIS off for calibration stream, `CaptureMetadata` per photo | L | Meets Exp 0 outcomes; no ARCore dependency | E0-4 |
| E8-3 | Intrinsics calibration (`:feature:calibrate`, `:calibration`; solve in `:cv:opencv`) (>= 30 views, RMS check) and quick-check (< 2 min) | M | RMS < 0.5 px; stored as a `CameraCalibration` record with detections in `calibration/<id>.observations.json`, not 30 kept images (PROJECT_FORMAT §10) | E8-2 |
| E8-4 | Board detection and PnP in `:cv:opencv` (OpenCV 5.x via a pinned, source-built or verified AAR with a CI 16 KB alignment check; reconciled with ARCHITECTURE W2-6; sub-pixel corners); `PoseEstimate` with covariance + ambiguity | M | E7-B: median <= 0.5 deg and 2 mm at 0.3-0.6 m with >= 1080p | E8-2, E8-3 |
| E8-5 | `SpatialPerception` interface (`:perception:api`, JVM-only) + `MarkerOnlyPerception` (`:perception:markeronly`; board PnP + gyro bridge; the reference implementation for all acceptance tests); `ObjectFrameTracker` and `PoseBuffer` in `:tracking`; static-window alignment rule (`AlignmentMethod.STATIC_WINDOW`, W = 500 ms) | L | Registration holds across 60% occlusion for 10 s (E7-C subset) or documented limit; every `Measurement.timing` records the alignment method and window statistics | E8-4 |
| E8-6 | Object-frame `Annotation` ledger (`frame` is `Board` or `Part`; no ARCore types; `registrationAtCreation` as `RegistrationQuality`) | M | Annotations survive app restart and tracking loss within Exp 4 tolerance | E8-5, E3-1 |
| E8-7 | Near-orthographic photo capture, rectification, height/parallax correction | L | Exp 16 numbers reproduced inside the app; UI shows values or proposals per GATE-C | E8-4, E0-6 |
| E8-8 | Dimension overlay on the calibrated photo with U from Exp 16 | M | Overlay error vs reference <= Exp 4 criteria; numbers labelled ESTIMATED unless GATE-C says otherwise | E8-7 |
| E8-9 | Tap-to-fit circle/line proposals in `:recognition` with covariance; `Feature` decisions PROPOSED/CONFIRMED/REJECTED stored (rejections kept, never deleted); correct lifecycle | M | Proposal precision >= 0.9 / recall >= 0.8 on the 30-object set (Exp 8) | E8-7 |
| E8-10 | `arcore` flavour: `ArCoreSdkPerception` in `:perception:arcore` (the only module that may reference `com.google.ar.*`; `applicationId` suffix `.arcore`) bridging marker dropouts, section-7 notice, user disclosure **[GATE-D]**; no `arcore` binary release before legal review L-2 (reconciled with ADR-0008) | L | G-1..G-3 pass on the owner's device; `foss` unaffected; AC-20; falls back to `MarkerOnlyPerception` on any ARCore error | E8-5, E1-5, Exp 19 |
| E8-11 | Depth visualisation and coverage hints **[GATE-D; optional]** | M | Visual only; no value enters the estimator | E8-10, Exp 17 |
| E8-12 | Fixtures: roof bracket v0, board frame, phone stand, test plate series (track H) | M | Printed parts measured and stored in fixture records | H-1 |

---

## Phase 5 - Companion and rich CAD

### Epic E9: Companion (`companion/` Python service outside Gradle; `:companion:client` Android module only at C1)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E9-1 | **[GATE: user-value test (E7-3/E7-5) shows STEP/FCStd or dense reconstruction matters; reconciled with ADR-0009]** Companion C0 CLI `metrologie-companion run <archive.metrologie> --job cad_generate\|primitive_fit\|scale_align` (COMPANION_JOB profile in, `kind: derived-layer` archive out under `derived/<jobId>/layer.json`); `cad_generate` uses the declarative model plus trusted templates and never runs uploaded scripts; outputs STEP and FCStd (via FreeCAD macro) in a pinned container | L | STEP is a B-rep solid with named parameters; FCStd regenerates after changing one parameter, DoF == 0; import verifies `inputsManifestSha256` and marks stale layers; no measurement is altered (DATA_MODEL I-15) | E6-6, E3-3 |
| E9-2 | ezdxf drawings and build123d 3MF through the companion | M | Outputs agree with on-device exports within Exp 12 tolerances | E9-1 |
| E9-3 | `scale_align` job using board/caliper readings | M | Recovers known scale of a COLMAP reconstruction within 0.5% on 3 test sets | E9-1, E8-4 |
| E9-4 | Optional COLMAP photogrammetry jobs (BSD): `sfm_sparse` at C1, `mvs_dense` at C2 (not available through the C0 CLI; reconciled with ADR-0009) | L | Produces point cloud/mesh with board scale as a derived layer; documented runtime/disk | E9-3, E9-5 |
| E9-5 | C1 LAN job service: FastAPI + SQLite (WAL), QR pairing with SPKI-pinned TLS then mTLS, manifest diff, resumable upload, SSE progress; `:companion:client` module and the `net` flavour dimension of `:app` (`airgap` / `companion`; the only place `INTERNET` appears) with `ACCESS_LOCAL_NETWORK`/NSD handling; threat-model review and fuzzing of `/v1/pair` before C1 ships (ADR-0009 item 5) | L | Security review checklist passed; `airgap` build unchanged | E9-1, OQ-37 |

---

## Phase 6 - Tracked instruments (research; each story starts only on its gate)

### Epic E10: Tracking ladder

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E10-1 | Tag detector (AprilTag C library via NDK or OpenCV 5 ArUco-AprilTag) on a dedicated >= 1080p stream, publishing pose + covariance + ambiguity ratio **[GATE-F: Exp 13 GO]** | L | Level 4: detection >= 95%, jitter <= 0.3 mm lateral / 0.8 mm depth, flips < 2% | E8-2, Exp 13 |
| E10-2 | Roof-bracket mount v1 + per-mount `MountCalibration` records (`tagFromCaliper` per mount and `ContactMode`) and `TagGeometry` **[Level 5]** | M | Remount recalibration < 2 min; residual <= 0.3 mm | E10-1 |
| E10-3 | Pivot/touch calibration solver (`:calibration`) and jaw model per mode (`:tracking`); `TimingCalibration` (C6) | L | RMS <= 1.0 mm, 95th <= 2.0 mm on 5 seats x 20 poses (Exp 14) | E10-2 |
| E10-4 | Association engine in `:tracking` writing `Association` ledger entries with candidate lists (`AssociationMethod` `SUGGESTION_ACCEPTED` / `AUTO_TRACKED`) and a "suggested association" prompt **[Level 6]** | L | >= 95% correct over >= 200 trials with CI lower bound >= 90%; false auto-capture <= 1% (Exp 15) | E10-3, E8-6 |

---

## Phase 7 - Scanning and constrained reconstruction (optional)

### Epic E11: Scanning

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E11-1 | Primitive fitters with covariance in `:geometry` (plane, cylinder, sphere RANSAC + Gauss-Newton) | L | Recover synthetic and sphere-plate primitives within 2x CRLB; unit-tested | E4-7 |
| E11-2 | Constrained fit in `:reconstruction`: scan geometry (`:scan` captures, blobs under `scans/`) + readings in the estimator; unconstrained geometry unchanged by one reading to <= 0.1 mm | L | VALIDATION Phase 5(b) | E11-1, E9-4 |
| E11-3 | Sphere-plate / ball-bar validation (VDI/VDE 2634 concepts) | M | Probing and sphere-spacing error tables published; UI claims map to table rows | E11-2, hardware |

---

## Phase 8 - XR and advanced (future; no work scheduled)

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| E12-1 | `JetpackXrPerception` provider (`:perception:xr`, absent until then) **[after D-10 or XR device]** | L | Provider passes the same `SpatialPerception` contract tests as MarkerOnly | E8-5 |
| E12-2 | Hands-free guidance | L | Capture success >= 95% in 100 trials | E12-1 |
| E12-3 | Patent review before any see-through-HMD guided-caliper feature | S | Written counsel opinion or decision to omit (OQ-32) | OQ-31 |

---

## Cross-cutting tracks

### Track L: Legal and release

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| L-1 | Read all claims of US 9342743 and the EP counterpart; write a one-page non-legal summary for counsel | S | Summary lists each independent claim element vs M1 features | none |
| L-2 | Legal review request for ARCore AAR inside an AGPL APK + draft section-7 text | S | Request sent; answer recorded; text updated | OQ-31 |
| L-3 | Developer-verification and F-Droid status check at each release (read official pages) | S | Dated note; documented `adb` install path | none |
| L-4 | Prior-art re-check: Hasselt thesis, SPATA, ARCAD, Reddit, Scholar, GitLab, Codeberg | M | Updated PRIOR_ART.md before any publication | none |
| L-5 | Privacy statement and permission inventory page | S | Matches `aapt` output per flavour | E1-2 |

### Track V: Validation

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| V-1 | Replay dataset repository (raw logs + references, CC-BY-4.0) | S | Datasets referenced by tests; licences recorded | E2-1 |
| V-2 | Per-phase acceptance harness reading VALIDATION §7.1 thresholds from one config file | M | Thresholds not duplicated in code; harness outputs a pass/fail table | E7-5 |
| V-3 | Weekly calibration quick-check (P8) | S | 4-week run recorded | E8-3 |

### Track H: Hardware and fixtures

| ID | Story | Size | Acceptance criteria | Depends |
|---|---|---|---|---|
| H-1 | Purchase and receive the section-6 list of EXPERIMENTS.md; record instrument serial numbers and calibration state | S | Inventory file with each item's role | OQ-17, OQ-18 |
| H-2 | Print and measure fixtures (compensation coupon, test plates 3/6/10 mm, step block, reference block) | M | Measured values stored in fixture records | E0-2 |

---

## Recommendations

1. Run the Phase 0b experiments that need hardware next (E0-2, E0-7, E0-8). The original rule, no E1-1 before the gates, was superseded by the owner's decision of 2026-12-07 to build first.
2. Let agents take S and M stories independently; assign L stories (E5-4, E6-3, E8-2, E8-5, E8-7, E9-1) only with a written design note and a second reviewer.
3. Keep conditional stories (E2-9, E2-11, E4-16, E6-3, E6-4, E8-10, E8-11, E9-1, E10-x) out of sprints until their gate is recorded.
4. Treat the Definition of Done as a merge gate: the claims lint, licence allow-list and provenance rules are cheap now and expensive to retrofit.
5. Re-size after Phase 0b: replace the S/M/L guesses with actuals from the spike stories.

## Open questions / unverified

- Sizes are estimates by synthesis; E5-4, E6-3 and E8-7 are the least certain.
- Module, type and format names were reconciled with `ARCHITECTURE.md`, `DATA_MODEL.md`, `PROJECT_FORMAT.md` and ADR-0001..0010 on 2026-12-06; all of those are PROPOSED, so this backlog must be re-checked whenever one of them changes.
- Kable is the first `Transport` implementation with a raw `BluetoothGatt` reference kept (ADR-0007); the Nordic library is no longer a planned alternative unless Exp 1-3 or ARCHITECTURE O-2 show Kable is inadequate.
- `airgap` here means "no `INTERNET` permission in any variant until C1" (ARCHITECTURE §5.4). `MVP.md` (AC-20) and `ROADMAP.md` have since been reconciled and no longer use the term.
- Conditional stories depend on gate outcomes that do not yet exist; the Phase 4+ rows are intentionally coarse.
- Counts: S/M/L effort for E9-5 and E10-x assume no security surprises and no hardware surprises.

---

## Reconciliation notes

Reconciled 2026-12-06 against `ARCHITECTURE.md`, `DATA_MODEL.md`, `PROJECT_FORMAT.md` and `adr/0001-0010`. Only this file was changed for the reconciliation.

- **Modules:** `app`, `instrument`, `project`, `planner`, `export` replaced by the Gradle modules of ARCHITECTURE §3.2/§4: `:app`, `:core:model`, `:core:numerics`, `:engine:constraints`, `:engine:planner`, `:drivers:api|decoders|android`, `:project` + `:project:android`, `:session`, `:export`, `:geometry`, `:perception:*`, `:camera:camerax`, `:cv:opencv`, `:tracking`, `:calibration`, `:recognition`, `:viewfinder:*`, `:feature:*`, `:companion:client`, `:testing:*`. Modules are created lazily (E1-1).
- **"Plain Kotlin/JVM" planner:** now KMP `commonMain` with the `jvm()` target only and no `android.*`/`java.*` (reconciled with ADR-0004); the Rust/UniFFI fallback E4-16 needs a new ADR.
- **Flavours:** `foss` + `airgap` replaced by `foss` + `arcore` (dimension `spatial`, `:app` only; ADR-0008). `airgap` survives only as the later `net` dimension value at C1 (E9-5; ADR-0009); until then no variant declares `INTERNET`. CI deny-list, SBOM and module-rule checks made explicit (E1-2).
- **Data model:** E3-1 now lists the DATA_MODEL types; uncertainty is stored at k = 1 and shown at k = 2 (X-11); `Capability` became `InstrumentCapability` (X-4); jaw mode became `ContactMode`, separate from `InstrumentMode` (X-8); provenance is `ValueClass` plus `ValueSource` plus `Confirmation` plus `ModelStatus`; manual entry is `MANUAL_ENTRY` with `raw = null`; instrument calibration is an `InstrumentCheck` record, not an inline correction table.
- **Storage and format:** the project store is the filesystem directory with hash-chained JSONL ledgers, raw JSONL segments, `manifest.json` and the `.metrologie` ZIP archive (ADR-0010); no Room; export profiles FULL/SHARE/DATA_ONLY/COMPANION_JOB map to E3-3..E3-5; EXIF is kept in the private project and stripped only on SHARE export (E5-8).
- **ADR-driven story changes:** E4-10/E5-6 cannot report VERIFIED while any uncertainty basis is `PLACEHOLDER` (ADR-0001); E6-3/E6-4 gated by Exp 12 criteria (1)-(3) with companion STL fallback, E6-7 is companion-side only (ADR-0005); E9-1 gated by the user-value test, E9-4 moved behind C1 (ADR-0009); E8-10 and E7-1 keep `arcore` binaries behind legal review (ADR-0008); E2-3 keeps a raw `BluetoothGatt` reference beside Kable (ADR-0007).
- **Added stories:** E3-6 (`:session`: `ProjectSession`, `AcquisitionPipeline`) and E3-7 (invariant validator, golden-project suite, `metrologie verify`), because the architecture requires them and no story owned them; E3-6 is now a dependency of E5-1.
- **Not changed:** phase order, story IDs, sizes, acceptance numbers (AC-nn), experiment IDs and gates. `MVP.md` and `ROADMAP.md` were reconciled separately (see STATUS.md).
