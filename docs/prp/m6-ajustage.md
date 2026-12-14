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
