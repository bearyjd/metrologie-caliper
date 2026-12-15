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
Fillets in BRep differ from the SDF surface. Sketch cut-outs reach the case from the Export screen since [m10-slice1-sketch-to-case.md](m10-slice1-sketch-to-case.md); build123d support for them follows the same geometry rules.

## Amendments after the plan review (2026-12-14; these override the text above)
- Depends on M2: a phone-case job and trace give the end-to-end test. Without sketch cut-outs the result is labelled "no camera, button or port openings".
- The case 3MF is an export option, off by default (decision D10). A case mesh that fails `validate()` is left out with a stated reason instead of refusing the export; the part mesh still refuses (D11). This replaces "export refuses a mesh that fails `validate()`" for the case mesh.
- Compare case geometry by probes at named locations (wall, floor, pocket, screen opening, lip), not by volume alone.
