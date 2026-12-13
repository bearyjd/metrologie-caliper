# Photo sketch for phone-case cut-outs: plan (2026-12-13)

Labels per AGENTS.md. Nothing was run or edited. VERIFIED = read in the source today. Every accuracy number is a HYPOTHESIS.

## 0. Where the step sits

The sketch comes **after** L and W are confirmed readings in the project (typed, or the caliper's data button, as today). The photo is scaled by those readings only, never by priors. If either is missing, "Add cut-outs from a photo" shows "Measure length and width first" and its one button opens the guided step for the missing reading. No scale is guessed.

## 1. Pipeline (pure Kotlin, `perception/shape`)

1. **Silhouette.** Reuse `ShapeProposer`'s Otsu segmentation, largest component and min-area oriented box. VERIFIED: they exist but `segment` is `internal` and `measure` is `private`, so add a small public `PhoneOutline.fit(gray, w, h)` returning centre, angle, `longPx`, `shortPx`, area.
2. **Corner radius.** Area deficit of a rounded rectangle: `r = sqrt((longPx*shortPx - area) / (4 - pi))`. Cross-check: the diagonal gap from each box corner to the mask is `r*(sqrt2 - 1)`; take the median of four. If the two disagree, show the radius as unsure with a drag handle. Squircle corners fit only roughly (PLAUSIBLE).
3. **px to mm.** `sx = longPx / L`, `sy = shortPx / W`. If `sx` and `sy` differ by more than a gate (3%, HYPOTHESIS), ask for a retake "straight above the phone".
4. **Failure modes.**
   - Thickness parallax: the scale comes from the phone's own top-face outline, so features on that face share it and the effect cancels to first order (PLAUSIBLE). An off-centre shot adds up to about `T*tan(angle)` on one side (about 0.8 mm for T = 8 mm, 30 mm off-centre at 300 mm; derived, not measured).
   - Tilt / perspective: caught by the sx/sy gate, not corrected in v1. FUTURE: fit the four straight sides and rectify with the existing `Homography.fit`.
   - Lens distortion: uncorrected; keep the phone mid-frame. Size of the effect is UNVERIFIED.
   - Segmentation: gloss, shadows and patterned tables break Otsu. Ask for a plain contrasting sheet; fallback is dragging the outline's sides by hand.
5. **Accuracy (HYPOTHESIS):** radius and cut-out positions within about 1 mm. **Experiment:** owner's phones, 3 heights x 2 lightings x 3 repeats. Caliper truth: radius solved from a corner-to-corner reading `D = sqrt((L-2r)^2 + (W-2r)^2) + 2r`; camera-bump size and its offsets from two edges; button start and end from the phone's end. Report signed error, spread, failure rate; set the cut-out margin from it.

## 2. Sketch screen (Compose, `feature/projects`)

One screen: the photo with the fitted outline drawn on it.

- Chips: **Camera, Button, Port, Speaker**, then **Undo**, **Done**.
- Tap a chip, drag a box. On release each side snaps to the strongest edge nearby (Sobel, computed once); otherwise it stays as drawn.
- Button, Port and Speaker snap to the nearest outline side and become a slot along it.
- Tap a shape to delete. Sizes show in mm with "from photo, not measured".
- Taps: photo, one chip + one drag per cut-out, Done.

`Canvas` + `detectDragGestures`; all state in a plain reducer class.

## 3. Data: no new entity type

VERIFIED: `Feature` already has `origin` (`USER_DRAWN`, `DETECTOR`), `Outline2D` / `Circle2D` geometry, `valueClass`, `basis`, `geometryUncertainty`; the `FEATURES` ledger exists.

- Cut-out = one `Feature`: `USER_DRAWN`, `ESTIMATED`, `Outline2D` in the Part frame (mm), `templateRole = "case.camera"` etc., basis naming the L and W reading ids used for scale, `PLACEHOLDER` uncertainty.
- Corner radius = one `Feature`: kind `FILLET`, `DETECTOR`, `Circle2D` of diameter 2r.
- Edits are new revisions; delete is a retract (I-1). Template, hash, `TemplateInstance` and `ModelIR` parameters are untouched, so "determined" and status cannot change (I-4, I-8, I-20).
- Only schema change: `ExportModel` gains optional `caseSketch` (radius + list of role and rectangle), filled by `ExportBridge` from the features.
- L or W re-measured later: cut-outs rescaled as new revisions.
- The photo is processed in memory; keeping it is the pending owner decision OQ-44.

## 4. Export (`Scripts.phoneCaseOpenScad`)

- `corner = <r>; // ESTIMATED from a photo` replaces the ASSUMED 8. With no sketch the output is exactly today's.
- `cut_margin = 1.0; // ASSUMED` on every side of every cut-out.
- Camera: rounded hole through the back. Button, port, speaker: notch through the side wall over the sketched length, open to the rim, because height within the thickness cannot be seen from above.
- The photo shows the back from outside; the case is modelled from the screen side. Mirror x once, in one place.

## 5. PRs

| # | PR | JVM-pure | Test |
|---|---|---|---|
| 0 | ADR-0015 (supersedes ADR-0014 item 8 for user-sketched cut-outs) + experiment protocol | - | review |
| 1 | `PhoneOutline.fit` + radius | yes | synthetic rounded rects, rotated, noisy, shaded: within about 1 px; flat image gives null |
| 2 | `PhotoScale` (mm mapping, gate) + `EdgeSnap` | yes | round trip; sloppy drag snaps to a synthetic rectangle; tilted image trips the gate |
| 3 | `caseSketch` + SCAD cuts | yes | no sketch is byte-identical; margins; mirror; cut-out outside the body refused |
| 4 | Session "save case sketch" + bridge | yes | rejected without confirmed L and W; hash and status unchanged; ledger verifies; reopen restores |
| 5 | Sketch screen + "measure first" gate | reducer only | drag to mm, gate states, undo |
| 6 | Run the experiment, results doc, set margin | - | - |
| 7 | Only if tilt dominates: four-side homography | yes | synthetic perspective image |

## 6. Risks and unverified

- No photo has been processed; Otsu on a glossy phone may fail often.
- Not checked: whether `ProjectValidator` or the planner accepts features absent from `TemplateInstance.features`; which capture path the screen should reuse.
- Side buttons barely show from above and the port and speaker do not show at all; those are the user's sketch, the port centred by default (ASSUMED).
- Caliper range for the corner-to-corner reading on larger phones is unchecked.
- Open: OQ-44; whether one back photo is enough.
