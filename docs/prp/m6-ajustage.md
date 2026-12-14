# PRP M6: Fit presets and coupon

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
Fit constants are guesses and nothing lets the user find the right one without printing whole cases.

## Approach
Coupon: a short corner section of the case at several clearances, each labelled by geometry. The user picks the one that fits; the choice is stored as a design offset with printer and material text. Readings are never modified.

## Interfaces
`FitProfile(printer, material, fit, wall, lip)`; coupon mesh and script.

## Test plan
Coupon mesh valid; applying a profile changes design constants only.

## Risks
Clearance values offered are choices, not recommendations; no print has been tried.

## Amendments after the plan review (2026-12-14; these override the text above)
- Offsets are millimetres per side, positive = more clearance. The applied profile is recorded in `export.json`.

## As built (2026-12-14)
- `FitProfile(printer, material, fitMm, wallMm, lipMm)`; no built-in values (DECISIONS D12, D13).
- Coupon pieces are separate and lie in a row, so that a phone corner can be tried in one without the next in its way.
- Profiles are carried in the export request and in `export.json`. No store of profiles per printer and material, and no app UI.
- Not verified: no print, no slicer, no export on a device. A six-piece coupon STL was about 15 MB and is built in memory.

## Recommendations
- Print one coupon before adding any UI, and record what was learnt as an experiment.

## Open questions / unverified
- Whether the corner section predicts the fit of a whole case, and how much of a poor fit is the unmeasured corner radius.
- The case volume limit of `atelier` has no term for the mesh's sample clearance (0.01 of a grid step), so it can be tight for a case with few edges. The default case with the fixtures' sizes passes.
