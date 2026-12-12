# Photo-assisted templates: photograph a part, get a proposed template, be walked through the measurement

Date: 2026-12-12. Status: design, not built. Decision record: [ADR-0013](adr/0013-photo-assisted-template-proposals.md). Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE (`_RULES.md`). Nothing in this document has been measured on a phone.

## 1. Goal and non-goals

Goal: shorten and clarify the start of a project. The user photographs a part, the app proposes what kind of part it is and roughly how big, the user confirms or corrects, and the guided measurement starts with those sizes as visual priors.

Non-goals: the photo never produces a measured value; no 3D, no depth, no ARCore or XR, no cloud, no learned CAD model, no automatic start of measuring without the user's confirmation. Recognition remains a proposal (FEATURE_RECOGNITION §1 point 6, §5).

## 2. What the owner's first session showed (2026-12-11/12)

| Observation | Consequence for this design |
|---|---|
| Choosing a template meant reading a text list ("Rectangular block", "L-bracket") | Show templates as drawings. This is step 1 and the permanent fallback. |
| The app judged the first reading of any part against the template's default sizes ("expected 60 mm") | Fixed in PR #30 by treating a default as no prediction. A real prior from the photo would let the check work again from the first reading. |
| Jargon on the Measure screen ("Check", "second position", technique ids) | The proposal screen and the walk-through use plain words; the plan and status stay one tap away. |
| The caliper needed reconnecting after each restart | Independent; fixed in PR #31. |

## 3. User flow

```mermaid
flowchart TD
  A[New project] --> B{How to start?}
  B -->|Pictures| C[Pick a template from drawings]
  B -->|Photo| D[Photograph the part on the board]
  D --> E{Board registered and print verified?}
  E -->|No| F[Shape-only proposal, no sizes; say why]
  E -->|Yes| G[Outline + holes analysed]
  F --> H[Ranked proposals: up to 3, with the photo outline drawn on it]
  G --> H
  H --> I{Ambiguous?}
  I -->|Yes| J[Ask one plain question]
  J --> H
  I -->|No| K[User picks or corrects a template and the rough sizes]
  C --> K
  K --> L[Project created with visual priors, source VISION or TEMPLATE_DEFAULT]
  L --> M[Guided measurement, caliper readings]
```

Rules: the user can leave to the picker at any step; the photo is never required; a rejected proposal is remembered for that photo and not offered again (FEATURE_RECOGNITION §5 rule 3).

## 4. The photo setup and the board

The scale comes from a printed board of verified size. The current board (4 x 3 markers, 30 mm markers at 40 mm pitch, a scale bar beneath) leaves no space for a part. A second board layout is needed: markers around the edge framing a blank stage, so the part lies in the middle with markers on all sides.

| Item | Design | Status |
|---|---|---|
| Marker dictionary | 16 ids (`metrologie-own-5x5-16-v1`); a frame of at most 16 markers | PLAUSIBLE |
| Stage board (`BoardLayout.STAGE`, built 2026-12-12) | 12 markers of 30 mm in a 4 x 4 ring at 52 mm pitch, blank 126 x 126 mm stage, outer 186 mm; prints on A4 and Letter (PDF/SVG from the Camera tab). Detected in synthetic views (flat and tilted) by the existing detector told which layout to expect. Not yet printed or photographed; the app does not register against it yet (the viewfinder still assumes the grid board; phase 3 must choose the layout). | DEMONSTRATED on synthetic images only |
| Page | A4 or Letter, exact-size PDF (PR #29); the print's scale bar measured by the user | DEMONSTRATED for the PDF structure; one print measured 99.5 mm for 100 mm |
| Stage | Blank white area inside the frame; part lies flat on it, dark or mid-tone against white works best (contrast problem for white or reflective parts) | HYPOTHESIS |
| Shooting | Phone roughly above the board; the board homography rectifies the stage plane, so the outline is measured in that plane | PLAUSIBLE; height of the part above the paper makes its top face appear larger (parallax), so sizes are priors only |
| Detection | The existing detector (30 ms per frame on the profile build; registered on the owner's second print) | DEMONSTRATED, one session |

Parallax: a part of thickness t seen from height h above the paper appears larger by about t/h at its top edge (derived). At 300 mm and t = 20 mm that is about 7% (PLAUSIBLE, derived, not measured). This is why photo sizes are priors with a wide uncertainty and the caliper supplies the numbers.

## 5. Analysis pipeline (v1, pure Kotlin, offline)

1. **Rectify** the stage into a top-down image at a fixed mm per pixel using the board pose.
2. **Segment** the part from the white stage: threshold and connected component inside the frame (HYPOTHESIS that this works for most parts on white paper; fails for white parts, shiny parts, shadows).
3. **Outline**: polygon approximation of the largest component; measure area, bounding extents, rectangularity, convex hull ratio, vertex count.
4. **Holes**: inner contours of the part; circularity and elongation of each; count and diameters.
5. **Classify** with explainable rules (table below). Each rule yields a score and a sentence the user can read.
6. **Rough sizes**: from extents, hole diameters and positions, in stage millimetres, with a stated uncertainty.
7. **Ask** a single question if two templates remain within a margin (for example "Is it lying on its side?").

| Outline signature | Proposal | Sizes proposed |
|---|---|---|
| Near-rectangle, no holes | Rectangular block (or a shaft on its side: ask) | L, W from extents; height unknown |
| Near-rectangle with a grid of round holes | Plate with n x m holes | L, W, hole diameter, hole pitches; thickness unknown |
| Near-rectangle with one elongated hole | Plate with a slot | L, W, slot length and width, offsets |
| Circle, with or without a concentric hole | Cylinder, hollow cylinder (top view): ask for length | Diameter, bore |
| Six-vertex L outline | L-bracket | Leg lengths; thickness unknown |
| Long narrow shape of several widths | Stepped shaft | Step diameters and lengths (side view) |
| Anything else | No proposal; use the picker | none |

The thresholds are not chosen yet. They are set from the experiment in §8 and recorded with it; none is a measured value today.

## 6. Data and session changes

| Change | Detail |
|---|---|
| `NewProjectRequest.priors` | Optional `Map<parameter, PriorEstimate(valueMm, sigmaMm, source)>`; absent means template defaults. |
| Template prior source | Each prior says where it came from: `VISION` (this feature), `USER` (typed or confirmed), `TEMPLATE_DEFAULT`. |
| Estimator | `ESTIMATED` priors condition the estimate but never count toward "determined" (DATA_MODEL §4). Unchanged. |
| Plausibility (PR #30) | An item is judged against its prediction when every parameter it touches is determined by readings, or is covered by a `VISION` or `USER` prior; `TEMPLATE_DEFAULT` gives no prediction. |
| Prior uncertainty | A starting policy, HYPOTHESIS, to be set by the experiment: a fraction of the size with a floor, wide enough to include parallax. |
| Provenance | A ledger entry records the proposal, its basis and the user's choice (confirmed, corrected or rejected). The photo itself is kept only if the user chooses (OQ-44). |
| Raw data | The proposal's inputs (stage image hash, outline, rule scores) are recorded so the suggestion can be explained later. |

## 7. Screens

1. **New project: how to start?** Two large choices: "Choose from pictures" and "Photograph the part". The pictures use the existing schematic shapes.
2. **Photograph**: the live camera with a plain hint ("Lay the part on the white area inside the markers. Hold the phone above it."), the registration state in words, and a shutter that is enabled once the board is registered (or after an explicit "Continue without the board").
3. **Proposal**: the photo with the detected outline drawn on it, up to three template cards with the reason in one sentence, and sizes marked "rough, from the photo". Buttons: "Use this", "Not it", "Pick from pictures".
4. **Confirm sizes**: the rough sizes as editable fields. Then the project starts and the Measure screen asks for the first reading.

## 8. Experiment (not yet run)

| Part | Value |
|---|---|
| Set | At least 12 real parts spanning the templates, photographed on the new board in ordinary light, three times each at different heights and angles |
| Truth | Template chosen by the owner; sizes by the caliper (mm) |
| Metrics | Top-1 and top-3 template accuracy; for the right template, rough-size error against the caliper; failure causes (colour, reflections, shadows, thin parts) |
| Targets (HYPOTHESIS, not results) | Top-3 correct on at least 90% of parts; rough sizes within about 10% for extents. These are what would make the feature useful, not what it achieves. |
| If missed | Template proposals only (no sizes), or the picker only |

## 9. Phasing

| Phase | Content | Needs |
|---|---|---|
| 1 | Picture chooser for the template list | Nothing new; works offline |
| 2 | Board variant with a stage; exact-size PDF; stage rectification | One print and one registration test |
| 3 | Outline classifier and rough sizes; priors in `NewProjectRequest`; proposal screens | The experiment in §8 |
| 4 | Holes, slots, one-question disambiguation | Experiment extension |
| 5 | Optional proposal provider behind `TemplateProposer` (offline open model only) | A separate decision; FUTURE |

## 9a. Built so far (2026-12-12), all unverified on real photos

| Piece | State |
|---|---|
| Picture chooser, shape-only proposals | In the app (New project) |
| Stage board (ring) printable from the Camera tab | Merged; not yet printed and photographed by a test |
| `StageRectifier` + `ShapeProposer.roughSizes` | Merged; synthetic end-to-end tests only (flat, tilted, rotated parts, holes) |
| Photo flow in New project: full photo, find stage board, rectify, propose, rough sizes; photo deleted after reading | Built, never run on a real photo |
| `TemplateInstance.priors` (source VISION), `NewProjectRequest.priors`, plausibility uses them, never "determined" | Built, unit tested; the prior uncertainty (10% or 3 mm) is a HYPOTHESIS policy |

## 10. Privacy and licences

No network. No Google services, ML Kit or ARCore in any code path of this feature. The first version uses only own code (and OpenCV, Apache-2.0, only if later justified, with 16 KB page-aligned native libraries). Photos are not uploaded; share-export strips EXIF. Models with non-commercial licences (FEATURE_RECOGNITION §6) are excluded.

## Recommendations

1. Accept ADR-0013 or amend it, then build phase 1 (the picture chooser): it is useful on its own and carries no recognition risk.
2. Design and print the board with a stage (phase 2) before any classifier work, because every later step depends on a registered stage.
3. Run the §8 experiment before any in-app wording implies the suggestions are reliable.

## Open questions / unverified

- OQ-44: keep the photo inside the project or discard it after the proposal?
- Whether a 16-marker frame registers as reliably as the current 12-marker block (unmeasured).
- Whether simple thresholding separates the part from the paper well enough on real parts (unmeasured).
- Real size error from parallax and from the 0.5% print-scale shortfall seen on 2026-12-11 (one print, cause unexplained).
- Whether the owner wants plate or shaft templates proposed first (OQ-21 is still open).
