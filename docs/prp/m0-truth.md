# PRP M0: Truth first

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
The 2x2 plate export replaces the measured y margin with the x margin and ignores the y pitch (ExportBridge renames only `sx`; PartGeometry derives `ey = ex`). README and the runbook contradict the hardware record.

## Approach
Give the export plate optional `ey` and `py`. Bridge maps `sy` to `py`; `ey` passes through. Use them in mesh, scripts, drawings. When absent, keep the ASSUMED convention and label it. A layout the exporter cannot represent is refused. Update README status, THURSDAY_RUNBOOK, EXPERIMENTS, STATUS (sketch is not wired into export).

## Interfaces
`PartGeometry.Plate(l, w, t, d, ex, px, ey?, py?)`; no change to `export.json` shape beyond the extra parameters.

## Test plan
Failing tests first: a session export of `plate_rect_holes_2x2` with L, W, ex, ey, sx, sy all distinct places hole centres at (ex+i*sx, ey+j*sy). Golden outputs for the old fixture must not change.

## Risks
Golden scripts change for models that have `ey`. Asymmetric margins may fail the old 'holes inside plate' check.
