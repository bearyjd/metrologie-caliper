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
