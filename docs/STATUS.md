# Where we are (2026-12-16)

Labels per AGENTS.md. DEMONSTRATED = ran in this repo's tests or on the owner's device in the stated way; VERIFIED = read; UNVERIFIED = not run. The problem statement is in [PROBLEM.md](PROBLEM.md).

## Built and merged on `main` (last PR #96)

| Area | State | Evidence |
|---|---|---|
| Planner, estimator, project store, drivers, exporters | Built, JVM unit tests green | DEMONSTRATED (`./gradlew check`, CI) |
| Phone case from caliper readings: OpenSCAD script and **on-device STL** (signed-distance case, surface nets, 0.3 mm step), assumed fit constants (fit 0.3, wall 1.6, lip 0.8, corner 8, cut margin 1.0) | Built | DEMONSTRATED in unit tests (closed, manifold, plausible volume); **never opened in a slicer, never printed** |
| Photo sketch: outline fit, corner radius, four-corner straighten, edge snap, cut-out boxes (camera, button, port, speaker) feeding the case export (ADR-0015) | Built | DEMONSTRATED on synthetic images; **never confirmed on a real photo**; the wizard sends it to the saved project after creation and the export uses it (below) |
| Phone lookup: share-sheet route "ask my Claude/ChatGPT app" (all flavours, no network code) | Built | DEMONSTRATED in tests |
| Phone lookup: opt-in online (arcore flavour only; Gemini, Claude, OpenAI keys; ADR-0014) | Built | **No live call was ever made**; default model names are guesses (UNVERIFIED) |
| ARCore scale experiment | Done, **dropped**: no stable plane, mixed hit kinds; caliper scale is used instead | `docs/results/2026-12-13-arcore-scale-spike.md` |
| UI design system v2 (indigo, type scale, shapes, tokens, buttons, cards, step dots, readout) with contrast tests | Merged (#61) | contrast tests DEMONSTRATED |
| Three-tab shell: Home (Make a phone case card, recent), Library, Settings (tools as rows) | Merged (#62) | built and installed on the owner's Pixel 10 Pro Fold; owner feedback pending |
| Phone case wizard (4 steps: phone, size guess, optional photo, start measuring), replaces the dialog | Merged (#63) | same |
| Measure screen: typed entry always visible, jaw help and "why" behind Details | Merged (#64) | same |
| Measure screen big readout: live value grey, confirmed capture green with check glyph (rule G1), haptic on confirm (pre-existing) | PR 5b (#90), merged | contrast + pure-mapping tests DEMONSTRATED (they do not exercise the composable); the green readout on screen and the haptic are **not seen or felt on a device** (UNVERIFIED) |
| Wizard caliper step (5 steps now: phone, size, caliper, photo, go): nearby list, connect, skipped when connected, "I'll type the numbers" | PR 6 (part, #91), merged | step navigation and button logic DEMONSTRATED in unit tests; the screen and a real BLE scan are **not run on a device** (UNVERIFIED) |
| Save the sketch into the project: `SaveSketch` writes ESTIMATED features outside the template as new revisions (removed cut-outs kept as REJECTED); reopen restores it; the project validator and `verify()` accept it | PR sketch-save, merged | DEMONSTRATED in `SketchSaveTest` (JVM); the wizard is the caller (next row) |
| Sketch wired end to end: wizard step 4 -> `SaveSketch` after project creation -> session export passes the saved sketch to the case OpenSCAD and STL; a sketch that does not fit the measured block is left out of the case files with a warning in the export statement (all other outputs still export); its mm scale comes from the typed phone length/width (ASSUMED), not the caliper | PR sketch-wire | DEMONSTRATED in `SketchExportTest` (JVM: plain vs sketched files differ, `corner = 11`, warn-and-skip for an out-of-block cut-out, sketch saved before measuring survives reopen); the step-4 to final-step hand-off rule is DEMONSTRATED in `SketchHandOffTest` (an earlier version cleared the sketch when step 4 left composition, so it never reached the project; fixed after review); the composables and the screens are **not run on a device** (UNVERIFIED); the sketch is still PROPOSED, ESTIMATED, no uncertainty, no accuracy claim |
| Cut-outs as a full-screen wizard step: the photo sketch (ADR-0015) is inline in step 4, no dialog; button Skip, then Done once an outline exists | PR 7 (UI_PLAN), merged | button logic and step navigation DEMONSTRATED in unit tests; the screen is **not run on a device** (UNVERIFIED); sketch still never confirmed on a real photo, and a photo taken is lost if you leave the step |
| 3D preview of the generated case: pure projection (`MeshProjection`, orbit camera, back-face culling, painter's order, headlight shading), `Stl.parseBinary`, Compose `MeshPreview` (drag to turn, Iso/Front/Back/Side/Top), shown on the Export screen from the `*_phone_case.stl` read back from the latest bundle | PR preview (UI_PLAN 9), merged | projection (view extents, culling, ordering, drag clamp) and STL read-back (closed mesh, same volume, rejects truncated files) DEMONSTRATED in JVM tests; a default 150x72x8 mm case at 0.3 mm is 737,264 triangles / 36.9 MB (DEMONSTRATED, JVM run), so the preview reads it with a streaming vertex-clustering parser (`Stl.parseBinaryPreview`, about 12k triangles, off the main thread) and the volume of that coarse mesh is not the file's; the canvas drawing, on-device load time, drag speed and the look are **not run on a device** (UNVERIFIED); no result screen yet, it sits on the Export tab |
| Result screen (separate navigated screen `CaseResultScreen`, opened after an export that has the phone-case files or from the Export tab) with Share STL / Share OpenSCAD: preview, buttons and the caveat (never printed, fit constants assumed, PLACEHOLDER) together; shares via the existing FileProvider path | PR result (UI_PLAN 10), merged | file selection DEMONSTRATED in `ExportLogicTest`; the card and the share sheet are **not run on a device** (UNVERIFIED). The shared STL/SCAD hold no photo, so EXIF is not applicable to them; image stripping for the project package is unchanged (`JpegStripper`) |
| Caliper pill on Home (text states: connected with name / connecting / no caliper) and a pairing bottom sheet that reuses the wizard caliper step and its connect rules (`pairingAction`); BLE permission banner reused (neverForLocation, no location) | PR pill-sheet (UI_PLAN 6, rest) | pill state logic DEMONSTRATED in `PairingLogicTest` (JVM); the pill, the sheet and a real BLE scan are **not run on a device** (UNVERIFIED); no screenshots yet |
| Measure plan fix: a typed phone length of about 150 mm or more (above the assumed 150 mm caliper range) removed length from the plan, so only width and height were asked (on-device walkthrough, 7b45519). The planner now applies a technique's range rule only once its size is determined; the measure screen ends in a next-step card (See your case / what is missing and the next measurement to offer / why export is blocked) | PR measure-plan | cause and fix DEMONSTRATED in `PlannerTest` (fails without the fix, passes with it) and `NextStepTest` (JVM); the screen and the See-your-case path are **not re-run on a device** (UNVERIFIED); a part longer than the real caliper still cannot be measured, and the caliper range is an unconfirmed assumption. Plausibility: with an informed prediction (typed/vision prior or determined sizes) the fixed 150 mm range gate is relaxed to 1.05 x the prediction, not removed (JVM test: a 400 mm reading against a loose 160 mm prior is IMPLAUSIBLE); See-your-case is offered only for the `block` template (a plate or cylinder gets a no-button card) and opens only when the export holds phone-case files; the card says determined, not confirmed or verified. The planner drops a length whose prior is beyond 1.25 x the caliper range (JVM `PlannerTest`) |

## Not done yet

- The result screen has not been run on a device; it is reached from the Export tab (after an export with phone-case files, or its "Open the phone case result" button), not yet as the last step of the wizard itself, because the export needs measured values first (UI_PLAN PR 10).
- A sketch is dropped if you go back from wizard step 4 (the photo is not kept) and if the screen is recreated (rotation) before Start measuring, since it is not saved across that; no screen yet to view or edit a saved sketch after the project exists.
- Cut-outs with more than four tap points (polygon).
- Real-caliper session (Exp 20); every uncertainty is still `PLACEHOLDER`.

## Unverified, important

- Measure screen: the typed-reading field and Enter button stay above the soft keyboard (`imePadding` + bring-into-view; DEMONSTRATED once by hand on the Pixel 8 Pro on host tower, build 2f78d6c; observation only, no screenshot or log kept, no automated test). Other text fields (wizard, project dialogs) not re-checked on a device.
- No accuracy claim is made. No printed case. No real photo test of the sketch. No live online-lookup call. The owner has so far found the app confusing; the UI overhaul is the response and has not been user-tested beyond the owner's installs.
- There is no `airgap` build: the `foss` flavour has no `INTERNET` permission and the `arcore` flavour adds it (VERIFIED in `app/src/*/AndroidManifest.xml`). `AGENTS.md`, `MVP.md`, `ROADMAP.md` (the C0/C1 deliverable line included), `LICENSING_AND_PRIVACY.md`, `UX_WORKFLOWS.md`, `TECHNICAL_RISKS.md` and `UI_PLAN.md` now say so. Historical text in ADR-0013/0014, `BACKLOG.md`, `ARCHITECTURE.md`, `PHONE_CASE_PLAN.md`, `workstreams/WS-G-summary.md` and a few code comments still mention `airgap` (the later `net` flavour dimension at C1 is a separate, deferred idea); not yet reconciled.

## Where to look

[PROBLEM.md](PROBLEM.md) · [UI_PLAN.md](UI_PLAN.md) · [PHONE_CASE_PLAN.md](PHONE_CASE_PLAN.md) · [PHOTO_SKETCH_PLAN.md](PHOTO_SKETCH_PLAN.md) · ADRs 0014-0016 · [results/](results/)

## Recommendations

Finish the measure path (readout, pairing, result screen) before more features; print one case and compare to the phone before any fit claim.

## Open questions / unverified

OQ-45 (online assist) and the licence tiers remain with the owner (`OPEN_QUESTIONS.md`). Whether the owner wants a companion is undecided.
