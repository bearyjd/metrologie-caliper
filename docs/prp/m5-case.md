# PRP M5: Phone case as parametric source

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
The case exists as OpenSCAD and an SDF mesh only: no build123d, no STEP, no case 3MF; ASSUMED constants are absent from export.json; meshes are not validated at export.

## Approach
One `CaseDesign` constant set used by all writers; build123d case script; case 3MF; `assumed` list in export.json; export refuses a mesh that fails `validate()`.

## Interfaces
`<stem>_phone_case_build123d.py`, `<stem>_phone_case.3mf`, export.json `assumed[]`.

## Test plan
atelier builds the case; volume difference to the SDF mesh within a stated bound; refusal test.

## Risks
Fillets in BRep differ from the SDF surface. Sketch cut-outs are not wired from the app; build123d support for them follows the same geometry rules.
