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
- Coupon pieces are one end of the case each, not the corner the approach above names: a corner has no opposing walls, so a phone could be pushed against both of its walls at any clearance (review finding, docs/reviews/m6.md). A piece holds the end wall and both side walls, the phone's width plus twice the clearance apart. It tries the width only, not the length, and takes no cut-outs.
- The pieces are separate and lie in a row along x.
- Profiles are carried in the export request and in `export.json`. No store of profiles per printer and material.
- The app's export screen has fields for the coupon's clearances and for a profile, shown for a block (phone case) project only; empty fields are left out and nothing is filled in (DECISIONS D21). The result names the coupon STL to print and the clearance of each piece; `export.json` names it as `fitCoupon.printFile`. UNVERIFIED-ON-HARDWARE: the screen and an export with a coupon have not been run on a phone.
- Not verified: no print, no slicer, no export on a device. The four-piece coupon STL of the fit fixture (phone 71.5 mm wide) is about 27 MB; it grows with the width and the number of pieces and is built in memory.

## Recommendations
- Print one coupon and record what was learnt as an experiment. The app fields were added before any print.

## Open questions / unverified
- Whether the end section predicts the fit of a whole case, and how much of a poor fit is the unmeasured corner radius.
- The case volume limit of `atelier` has no term for the mesh's sample clearance (0.01 of a grid step), so it can be tight for a case with few edges. The default case with the fixtures' sizes passes.
