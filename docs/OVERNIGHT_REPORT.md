# Overnight report (2026-12-14, updated 2026-12-15)

Nothing here establishes accuracy or fit. Nothing was printed, sliced, calibrated or run on a phone.

## 1. What shipped

All merged into `overnight/integration` after CI passed; `main` is untouched.

| Milestone | What | PR |
|---|---|---|
| Plan | research, architecture, roadmap, PRPs, risks | #67 |
| M0 | 2x2 plate export dropped the measured y layout; fixed. Stale docs corrected | #68 |
| M1 | record a redacted, replayable caliper trace from the app | #69 |
| M2 | `:banc`, headless replay to export bundle | #70 |
| M3 | `tools/atelier`, STEP and 3MF with geometry consistency checks, CI job | #71 |
| M9 | `envoi`, upload sliced G-code to Moonraker without starting a print | #72 |
| M5 | phone case as build123d source; case 3MF as an option | #73 |
| M4a-e | export for NxM plates, hollow and blind cylinders, slot plate, stepped shaft, L-bracket | #74-#77, #80 |
| M6 | clearance profile and printable fit coupon | #81 |
| M7 | deviation report and print readings | #82 |
| M8 | sourced standard sizes, accepted only as ASSUMED | #83 |

Test evidence: each PR ran `check :app:assembleFossDebug` and CI; the `atelier` job replays fixtures to STEP and 3MF. Reviews and dispositions are in `docs/reviews/`. M6, M7 and M8 are library, session and `banc` level; check each PR for what has no app UI.

**Merged afterwards, with the owner's approval**
- #84: high findings of a four-reviewer audit (code injection from an imported project, stale or planted export files, out of memory on large blocks, export on the UI thread, cut-out wording, serial number in redacted packages, lost SYNTHETIC label).
- #78: simulated readings no longer shown as MEASURED on the camera overlay.
- #79: CI runs the OpenSCAD and CadQuery scripts. Its merge with later work broke the `atelier` tests (a renamed constant); CI caught it and it was fixed before merging.

## 2. UNVERIFIED-ON-HARDWARE

Everything on a device since the 2026-12-11 session: trace recorder, redesigned screens, export time and memory, the BLE path, AR and camera changes. No file has been opened in Snapmaker Orca, OrcaSlicer or a CAD program. `envoi` has only met a fake server.

**Next caliper session**
1. Build `overnight/integration` and install it.
2. Record a trace: [THURSDAY_RUNBOOK.md](THURSDAY_RUNBOOK.md), "Recording a trace". Capture 0.00, 25.00, 100.00, one negative value and one inch press, then a second file after powering the caliper off and on.
3. Take a millimetre reading into a block project and confirm it. No record of this exists yet.
4. Make the phone case. Note how long export takes and whether the app stays responsive.
5. Open `*_phone_case.stl` in Snapmaker Orca. Do not print the `.3mf` or plain `.stl` of a block: they are the solid phone-sized block.
6. Print the fit coupon before a whole case.
7. Try `atelier` on a real bundle (a FULL project package holds `exports/`; getting it off the phone this way is untried).
8. Before any use of `envoi`, check the U1's Moonraker authorisation settings.

## 3. Skipped or blocked

- The auto mode check first denied merging #78 and #79; they were merged after the owner asked for it.
- M10 to M15 not started: M10 needs a design decision and real photos; M11 would be an interface with no model behind it; M12 to M14 need a device or your interest; M15 is low value.
- Audit findings not fixed: live value labelled with the inch unit while showing millimetres; decoder assumptions (such as "unit assumed mm") not stored with readings; export loads the whole raw-frame history; stale lines in `ARCHITECTURE-PIPELINE.md` and `ROADMAP.md`; the low findings.
- The last review fixes of several PRs passed tests but had no further review round (each PR says which).

## 4. Decisions to review ([DECISIONS.md](DECISIONS.md))

1. D6: commits are DCO signed off with your identity.
2. D16: simulator and demo readings are now SIMULATED, and two data-model invariants changed.
3. D10 and D11: the case 3MF is off in the app, and a case mesh that fails validation is left out.
4. D20: redacted packages drop `exports/`.
5. D12 to D14: limits for fit profiles and standard-size matching.

## 5. Top risks

1. No slicer has opened any output.
2. Android memory and time for phone-case export are unmeasured; limits come from a desktop JVM.
3. One caliper, keyboard mode, sends no unit: inch mode can only be caught by its format.
4. Fit constants are assumed until a coupon is printed.
5. The integration branch is large (over 300 files against `main`) and only machine-reviewed.

## 6. Recommended next

1. A hardware and slicer session (section 2); turn the recorded traces into test fixtures.
2. The remaining medium audit findings, then measure export memory on the phone.
3. Wire the photo sketch into the case export (M10's first slice), so the app can offer cut-outs.
