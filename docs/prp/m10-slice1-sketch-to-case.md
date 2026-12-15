# PRP M10 slice 1: photo sketch to the phone case

Status: 2026-12-15. Roadmap: [../ROADMAP.md](../ROADMAP.md). Related: [../PHOTO_SKETCH_PLAN.md](../PHOTO_SKETCH_PLAN.md), ADR-0015, [m5-case.md](m5-case.md), [m10-silhouette.md](m10-silhouette.md). Labels per AGENTS.md; nothing here was run on a phone.

## Problem
The sketch screen ends in clipboard text. `ExportOptions.caseSketch` and the case writers (OpenSCAD, build123d, mesh) already take a corner radius and cut-outs, but no path from the app fills them, so every exported case has no camera, button or port openings. The wizard also scaled the photo by typed sizes, which are priors (ASSUMED), not readings; ADR-0015 item 1 allows only confirmed readings.

## Approach
1. The sketch moves from the new-project wizard to the Export screen of a phone-case project, where the length and width are readings. The wizard step is removed.
2. The session offers `ExportReadiness.caseSize` only when L and W are both MEASURED and L >= W (the photo is straightened with its long side along x). Otherwise the card says "Measure the phone's length and width first".
3. `CaseSketchEditor` (the existing sketch screen) lists the corner radius and every cut-out with its values, says they are estimated from a photo and not measured, and enables "Use in export" only after a tick box confirming each of them. Any later edit of a cut-out clears the tick. Closing hands nothing on.
4. The Export screen holds the confirmed sketch (shown again with its values and a Remove button) for that project and size only; a new reading of L or W, or another project, discards it. It goes into `ExportRequest.caseSketch` with `caseSketchConfirmed = true`.
5. The session uses the sketch only when confirmed and valid for the measured size (`CaseSketch.problems`); an invalid one is rejected with the reasons. An unconfirmed one is dropped: the case has no cut-outs and the export summary says "not used because not confirmed".
6. Labels: the scripts already say `ESTIMATED from a photo`; `export.json` `phoneCase.cutouts[]` lists each cut-out with role, values, `valueClass: ESTIMATED`, `confirmedByUser: true`; the summary statement names the count. The writer revision is raised, so the export id changes.

## Interfaces
`ExportRequest(caseSketch, caseSketchConfirmed)`, `ExportReadiness.caseSize: CaseSize?`, `ExportScreen(caseSketchEditor = ...)`, `CaseSketchEditor(phone, onConfirmed, onClose)`, export.json `phoneCase.cutouts[]`.

## Test plan
- export: export.json lists every cut-out as ESTIMATED and confirmed; absent without a sketch or with a radius only.
- session: size offered only for measured L >= W blocks; a confirmed sketch reaches scripts and export.json; an unconfirmed one yields a case without cut-outs and says so; an off-phone sketch and one without measured sizes are rejected.
- feature logic: pixel box to millimetres (picture axes), role mapping, problems block confirmation; request carries the sketch only for a phone case and only as confirmed.
- gate: Gradle check, atelier tests, atelier build of every bench bundle.

## Not done
- The sketch is not saved in the project ledger (plan PR 4): it lives on the Export screen until the app is left, and the photo is never kept (OQ-44).
- No cut-out is stored as a `Feature`; no revision or retraction history.
- Placement accuracy, margin and segmentation quality are unmeasured (plan section 1.5 experiment). No accuracy, fit or print claim.

## Risks
- UNVERIFIED-ON-HARDWARE: the sketch screen, tick box and card have not been run on a device.
- The 1 mm margin (`cut_margin`) is ASSUMED.
- A confirmed sketch is only as good as the person's check against the phone.

## Recommendations
Run the plan's experiment on the owner's phones before anyone prints a case with cut-outs; then persist the sketch as ledger features (plan PR 4).

## Open questions / unverified
- Whether the Export screen is the right home or the guided flow should offer the sketch after the length and width readings.
- OQ-44 (keeping the photo) is open.
- Behaviour on a real camera capture path is unverified.
