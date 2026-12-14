# Current state of the code (audit, 2026-12-14)

Audited at `6e610a9`. Labels: VERIFIED = read in code or docs; DEMONSTRATED = a test ran (result XML under `*/build/test-results`, baseline `check` passed 2026-12-14) or it was observed on the device as recorded in `docs/results/`; PLAUSIBLE / HYPOTHESIS = not checked. Gradle was not run for this audit. Nothing here is an accuracy statement; instrument uncertainties are `PLACEHOLDER`.

## 1. Findings that change planning

1. **The exported 2x2 plate drops measured y positions.** VERIFIED by reading, no test covers it. The engine template has measured `ey` and `sy` (`Templates.kt`, `plateWithHoles`). `ExportBridge.kt:26` renames only `sx`, so both pass through. Scripts write the measured `ey`, then `ey = ex` (`Scripts.kt` `assumedLine`), and never use `sy`. The mesh, STL, 3MF and drawings also place rows at `ey = ex` and `W - ex` (`PartGeometry.kt:34`). The script note "template has no y-edge parameter" is false for this template. The export tests use a fixture plate that has no `ey`.
2. **The photo sketch never reaches an export.** VERIFIED. `DefaultProjectSession.kt:1077` builds `ExportOptions` without `caseSketch`, no code in `app/`, `feature/` or `session/` constructs a `CaseSketch`, and `SketchOnPhoto` only copies a text summary to the clipboard. `STATUS.md` says the sketch is "feeding the case export". Only the `:export` library does that, in tests.
3. **No headless or CLI path exists, but the parts are JVM code** (section 5). No test drives keystrokes through `ProjectSession` to a bundle.
4. **README is out of date** on hardware and the board detector (section 3).

## 2. What works, per module

Test counts are from the result XML. There are no instrumented (`androidTest`) or Compose UI tests.

| Module | Tests | State |
|---|---|---|
| `core:model`, `core:numerics` | 37, 31 | Working data model, JSON, invariants, linear algebra. DEMONSTRATED |
| `engine:constraints`, `engine:planner` | 16, 20 | Templates, estimator, planner. DEMONSTRATED. Priors never determine a parameter (`PriorIsNotAPredictionTest`) |
| `drivers:api`, `drivers:decoders` | 24, 66 | Pipeline, replay transport, simulator, HID wedge, manual entry. DEMONSTRATED. Sylvac and Digimatic decoders have never met hardware |
| `drivers:android` | 29 | Pure parts tested (classifier, eligibility, factories, log). BLE GATT path never run against an instrument (no record). HID path see section 4 |
| `session` | 57 | Capture, confirm, plan, export, share/import, on a simulator and fake file system. DEMONSTRATED |
| `project` | 37 | Ledger store, `.metrologie` package, redaction, verify. DEMONSTRATED |
| `geometry`, `export` | 16, 44 | Meshes and all writers. DEMONSTRATED as tests only; see section 7 |
| `calibration` | 16 | Exp 20 analysis plus `analyseCaliperCheck` Gradle task. Not used by the app. No real data yet |
| `perception:api`, `markeronly` | 3, 9 | Interfaces, replay, board-only registration |
| `perception:fiducial` | 86 | Detector, board SVG/PDF, scale check. Ran on device (2026-12-11): one failed registration frame, one refusal of the print's size, one PLAUSIBLE "REGISTERED" report. Otherwise synthetic |
| `perception:shape` | 25 | Outline fit, phone frame, shape proposer. Synthetic images only |
| `testing:fixtures` | 10 | Synthetic golden projects |
| `ui:design` | 15 | Theme, components; contrast and logic tests |
| `feature:projects` / `guided` / `instruments` / `export` / `viewfinder` | 23 / 12 / 6 / 9 / 61 | Compose screens; only their plain logic is tested |
| `app` | 5 (foss), 14 (arcore) | Wiring, sharing, demo mode. Arcore tests cover online-assist wire formats; no live call (STATUS.md) |
| `spikes/arcore-scale` | none | Throwaway, standalone, not in the build or CI. Result: dropped |

Stubbed or absent (VERIFIED): no ARCore provider in the app's perception (`AppRoot.kt:208` uses `MarkerOnlyPerception`); no sketch persistence; no FreeCAD macro from the app (`session` passes `false`, although the Export screen's format list includes it); no live readout, pairing screen, result screen or 3D preview; no STEP or companion.

**CI** (`.github/workflows/`): `check :app:assembleFossDebug`, a permission check on the foss APK (no INTERNET, network state or location), report upload; DCO check on PRs. `check` ran the arcore unit tests locally; no arcore APK is assembled.

**GitHub:** no open PRs. One open issue, #23, the Renovate "Dependency Dashboard". Last merged PR #66.

## 3. Gaps between docs and code

| Claim | Reality |
|---|---|
| README: "No real caliper has been connected" | Contradicted by `docs/results/2026-12-11-*.md` |
| README: board detector "has only run on synthetic images"; device use was "only a smoke test" | Contradicted by the 2026-12-11 board session |
| STATUS: sketch feeds the case export | Library only (finding 2) |
| `TemplateCatalogue`: plate is `exportable = true` | Only 2x2 exports; `nx`, `ny` go to 6 (`SessionConfig.kt`, `ExportBridge.kt:26`) |
| `CaseDesign` constants are "shared by the OpenSCAD script and the on-device mesh" | The script hard-codes its own literals (0.3, 1.6, 0.8, 1.2, 8, 1.0); they agree today and can drift |
| Code comments "UNVERIFIED on hardware" for the whole HID path (`HidKeySink`, `HidWedgeInstrumentFactory`, `SessionViewModel`) | Partly stale (section 4) |
| `Scripts.kt`: no script has been run in OpenSCAD, CadQuery, build123d or FreeCAD | Still no record of any run |
| MVP, ROADMAP, LICENSING, UX_WORKFLOWS say "airgap build" | No such build (already noted in STATUS) |

## 4. Hardware

**Caliper:** GemRed, identified as I-DCB family from an owner-supplied product page (`docs/sources/owner-hardware.md`); advertises a name starting `GR-CP`. **Protocol:** Bluetooth HID keyboard. **Code path:** `HidKeySink` -> `HidKeyTransport` -> `HidWedgeDecoder` (`hid.wedge/1`). **Phone:** Pixel 10 Pro Fold. No other instrument or driver has a hardware record.

Observed (DEMONSTRATED, one caliper, one session, `docs/results/2026-12-11-gemred-hid.md`):

- Android lists keyboard, consumer-control and mouse devices; vendor and product id 0.
- Five bursts, each ended by Enter: `0.00`, `25.00`, `100.00`, `3.9370` (inch screen), `-14.54` (numpad minus). Period separator; no unit, no F24, no prefix or suffix; about 0.6 s from first digit to Enter on the first press.
- These five were read from a temporary, uncommitted log line, **not through the app's parser**.
- Through the app (build at `f5718d5`): one inch press `3.1530` in a block project was refused with the inch notice and nothing was recorded. This shows sink, decoder and session notice running on the device.
- Scale-bar readings 90.03 and 99.5 mm were taken with the caliper; the record does not say they were captured by the app.

So the preliminary reading is right about device, mode and phone, but **no record shows a millimetre press being decoded by `hid.wedge`, held as pending and confirmed.** The results file lists exactly that as "not yet tested". The owner reports (2026-12-13) that a real Bluetooth caliper connected and works. That is an owner report; the repo has no record of the build or behaviour.

Never observed (per the repo): refusal of a cut-off or no-decimal burst; reconnect after power-off; interference from the mouse or consumer interfaces; Enter leaking to a focused control while not connected.

Changed after `f5718d5` and not re-observed in any record: one-reading-at-a-time and pending blocking (`35b66d2`, `8c8c47c`), first-reading plausibility and confirmation gating (`b6c55e4`, `067d846`, `1940303`), the Connect button (`79a8c4e`), the Measure screen and shell redesign (`ba04808`, `1eb5699`). `drivers/` itself has no commits since `f5718d5`.

### Raw captures and replay

- **No raw capture is in the repo** (no `.jsonl`). The observed strings can seed *synthetic* fixtures; their key timing and codes would be invented, so label them as such.
- `RawInputLog` (`drivers/android`) is in memory only: last 40 key events (down and up, so only a few readings), 40 frames. The only way out is **Copy as text** on the Instruments screen. It is not `RawFrame` JSONL, and it contains BLE addresses, so redact before committing anything.
- **A better source exists.** While a project is open and the keyboard caliper is connected, every consumed key is stored as a `RawFrame` JSON line under `raw/<instrument>/<session>-NNNN.jsonl` (`ProjectStore.appendRawFrames`). The app can share a `.metrologie` package with profile FULL or SHARE, which includes these (DATA_ONLY drops them). Unzipped, they should load with `RawFrameJsonl.decodeAll` (PLAUSIBLE: same serialiser, not tried on a real package). "Consumed" means any eligible external keyboard, so check the content first.

## 5. Headless pipeline: keystrokes to export bundle

`:drivers:api`, `:drivers:decoders`, `:session`, `:project` and `:export` are KMP with a `jvm()` target and no Android dependency (VERIFIED). `calibration` shows the `jvmMain` + `JavaExec` pattern. APIs a CLI would call:

| Step | API | Location |
|---|---|---|
| Clock | `ManualStampClock(bootId, nanos, wall)`, `advanceMs`, `setNanos` | `drivers/api/.../Basics.kt:64` |
| Strings to frames | `KeyInput(...).toRawFrame(session, seq, deviceId, stamp)` | `drivers/decoders/.../HidWedge.kt:37,48` |
| Recorded frames | `RawFrameJsonl.decodeAll(text)` | `drivers/api/.../Replay.kt:13,22` |
| Transport | `ReplayTransport(frames, pace)` | `Replay.kt:49` |
| Decoder | `HidWedgeDecoder()` | `HidWedge.kt:196` |
| Instrument | `DecodingInstrument(id, type, DriverRef, transport, decoder, clock, scope, capabilities, recorder, tickIntervalMs)` | `drivers/api/.../Pipeline.kt:57` |
| Inject it | implement `InstrumentFactory.offers()/create()` returning an `InstrumentOffer` | `session/.../SessionConfig.kt:38,32` |
| Session | `ProjectSession.create(SessionConfig(fs, projectsRoot, tool, clock, scope, factories, ZipArchiveCodec))` | `ProjectSession.kt:27`, `SessionConfig.kt:144`, `ZipArchiveCodec.kt:17` |
| Project | `send(UserEvent.CreateProject(NewProjectRequest(name, "block")))` | `UserEvent.kt:45,12` |
| Connect | `send(UserEvent.ConnectInstrument(id))`, `DeclareJawMode` when needed | `UserEvent.kt:56,60` |
| Confirm | read `session.state.value.captures`, `send(UserEvent.ConfirmCapture(id))` | `UserEvent.kt:73` |
| Export | `send(UserEvent.Export(ExportRequest()))`, then `state.value.export.last` | `UserEvent.kt:100,29`; `DefaultProjectSession.kt:1064` |
| Files | `<projectsRoot>/<projectId>/exports/<exportId>/…`, or `ProjectStore.readBlob` | `ProjectStore.kt:118,378` |

Things to handle (VERIFIED in code, not tried):

- **No replay `InstrumentFactory` exists.** It is the main missing piece (small). `HidKeyTransport` is in the Android module; `ReplayTransport` replaces it.
- HID readings are never auto-confirmed, so the CLI must confirm each one.
- The session compares frame stamps with its own clock (settle 800 ms, contested 500 ms, duplicate 1 s; `SessionOptions`). Feed one reading at a time and keep the clock in step.
- A replay instrument (`TransportKind.REPLAY`) is not marked synthetic; only SIMULATED or driver `sim` is. Mark fixture runs deliberately.
- `ExportBridge` is internal, so calling `ExportSuite.generate` (`ExportSuite.kt:70`) with `ExportModel.from` (`ExportModel.kt`) directly on a session `ModelIR` fails on template names. Go through `UserEvent.Export`.
- A shortcut, `UserEvent.EnterManualReading(text, item)` (`UserEvent.kt:85`), skips the decoder and records `MANUAL_ENTRY` with no raw frames; it does not test the keystroke path.
- Lower level, if needed: `ConstraintModel.analyse` (`Estimator.kt:246`), `MeasurementPlanner.plan` (`Planner.kt:64`).

## 6. Provenance and assumed constants

- **Scripts** (OpenSCAD, CadQuery, build123d, FreeCAD): each parameter line has value class, sigma, instrument, evidence measurement ids and uncertainty basis, under a banner with status and the PLACEHOLDER warning. They do not carry the raw text, time, jaw mode, or say "typed": a typed reading shows as `instrument none`. A serial number is included if the instrument reports one.
- **`export.json`** has the same per parameter; **`readings.json/csv`** have every accepted reading with raw bytes and driver.
- **SVG/DXF** carry the banner and put assumed `ey` on an ASSUMED layer. **STL** has a header string; **3MF** has Title, Description (banner) and Application. Neither mesh has per-dimension provenance.
- Template parameters export only when determined; a template default or prior alone is refused. Parameters tied by an assumption are exported as `ASSUMED`, with the assumption as evidence and no reading of their own.
- **Constants with no reading:** phone case `fit 0.3`, `wall 1.6`, `lip 0.8`, `lip_t 1.2`, `corner 8`, `cut_margin 1.0` (sketch only), mesh step 0.3 mm (HYPOTHESIS), plate `ey = ex` (finding 1), circle tolerance 0.005 mm. The case ones are labelled ASSUMED in the `.scad`; the case STL only says "ASSUMED fit and wall".

## 7. Mesh formats

- **3MF:** hand-written stored ZIP with `[Content_Types].xml`, `_rels/.rels`, `3D/3dmodel.model`, millimetre unit, core namespace (VERIFIED). Structure is tested (`threeMfPackageStructure`). Conformance is PLAUSIBLE only: never validated with a 3MF library or opened in a slicer; the code says its format facts are "as recalled".
- **Manifold check:** `Mesh.validate()` (`geometry/.../Mesh.kt:60`) checks closure, winding, manifoldness, volume and degenerate triangles. Tests assert it for part and case meshes. **The export does not call it**, so a user's mesh is not checked at run time.
- **Block exports:** `<stem>.stl` and `<stem>.3mf` are the solid block (the phone's shape). The case is only `<stem>_phone_case.stl`/`.scad`, produced for every block project, phone or not. There is no case 3MF.

## 8. Templates

| Template (UI) | Measure and plan | Export |
|---|---|---|
| Plate with holes, `nx`,`ny` 1..6 | yes | **2x2 only**, with finding 1 |
| Rectangular block (also the phone case) | yes | yes |
| Cylinder | yes | yes |
| Hollow cylinder; blind bore | yes | no |
| Stepped shaft, 2..8 steps | yes | no |
| L-bracket | yes | no |
| Plate with a through slot | yes | no |

## Recommendations

1. Fix or refuse the plate export (finding 1) before any plate is printed; add a session-to-export test using the engine template.
2. Build the replay factory and a JVM CLI, and make keystrokes-to-bundle a test.
3. Ask the owner to make one block project with millimetre presses, confirm them, and share it with profile SHARE; redact-check it and keep its `raw/` lines as the first real fixture. Record the run in `docs/results/`.
4. Either wire the sketch into the export (needs persistence) or correct STATUS.
5. Run `Mesh.validate()` at export time; validate one 3MF and STL in a slicer.
6. Update README's status paragraph.

## Open questions / unverified

- Which build and which behaviours does the owner's "connected and works" report cover? Was a millimetre reading confirmed into a project?
- Does inch mode always send 4 decimals, and can any millimetre mode send 3 or more?
- Do real `.metrologie` raw lines replay to the same decoded readings?
- Do the generated scripts run in their target tools, and does a printed case fit? No record of either.
