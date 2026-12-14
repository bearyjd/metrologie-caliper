# PRP M3: STEP and 3MF on a computer

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
No STEP; the generated scripts have never been run by a test.

## Approach
Python package `tools/atelier`: load `export.json`, verify script hash, AST allow-list, execute, export STEP and 3MF, compare bounding box and volume with the parameters and with the on-device STL, check the 3MF (zip, XML, unit, manifold via lib3mf), write `verification.json`. CI job runs banc then atelier.

## Interfaces
`python -m atelier build <bundle> --out dir`; exit code non-zero on any failed check.

## Test plan
pytest: golden bundle succeeds; tampered script, forbidden import, wrong parameter, non-manifold 3MF each fail.

## Risks
OpenCascade wheels are large; pin versions. build123d license Apache-2.0, installed not vendored.

## Amendments after the plan review (2026-12-14; these override the text above)
- Containment: a strict AST **allow-list of node types and call names** (not an import block-list): no attribute access beyond `Align.*`, `Mode.*`, `part.part`; no dunder names; no rebinding of allowed names. Run in `bwrap` with no network and a read-only filesystem when available, always with a timeout and an empty environment. Reject absolute paths, `..` and symlinks in bundle file lists. The hash check detects corruption only, not tampering.
- Geometry checks probe features: points that must be solid or empty at hand-derived locations, on both the BRep and the on-device mesh. One mutation test per parameter.
- Tolerances: BRep bounding box within 0.001 mm of parameters; BRep volume within 1e-6 relative of analytic; tessellated meshes within 0.01 mm bbox and 0.2 % volume (chord tolerance 0.005 mm).
- Check both the on-device 3MF and the atelier 3MF, reported separately (zip, XML, unit, manifold, orientation). Neither says anything about a slicer (gate H3).
- The report is `consistency.json` ("geometry consistency, not verification of the part"). It, the STEP header and the 3MF metadata carry placeholder-uncertainty status, assumed list, data origin and export id, each tested.
