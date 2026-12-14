# M4d review: stepped shaft export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`stepped_shaft_<n>`, 2 to 8 steps). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

Each was reproduced by a failing test before the fix.

1. **Low. Very large numbers in `export.json` raised `OverflowError` in atelier, ending in a traceback instead of a refusal. Nothing was published.**
   **Disposition:** Fixed. A step size above the 10000 mm limit of the script allow-list is refused before any arithmetic, and a bundle whose numbers overflow is refused when loaded.
2. **Low. A hand-altered device mesh with a second, closed sliver shell on the corner circles of a step wall passed every mesh check.**
   **Disposition:** Fixed. Every device and atelier mesh of a part (not of a phone case) must be one surface connected across edges.

## Round 1: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. atelier passed a device mesh with a bevel in place of part of a thin square shoulder: flipping one edge keeps every vertex and moves the surface by less than the face tolerance.**
   **Disposition:** Fixed. Every triangle of a stepped shaft mesh must have its corners on one face, within a tenth of the thinnest step or shoulder (never more than 0.01 mm, never under twice the single-precision spacing).
2. **Low. An integer too large for a float in a script raised `OverflowError` in the allow-list.**
   **Disposition:** Fixed. The range comparison alone now refuses it, for every script family.
3. **Low. The exporter accepted a shaft step above 10000 mm, which atelier refuses.**
   **Disposition:** Fixed for the stepped shaft. Other templates have the same gap, which predates this milestone and is not changed here.

The bored cylinder's mesh checks have no corresponding one-face check within its thin tolerance. That predates this milestone and was not examined or changed here.

## Round 2: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. atelier refused a correct exporter STL: far from the origin single-precision rounding shortened a thin wide step, and the volume differed by more than the mesh tolerance.**
   **Disposition:** Fixed. The volume and area tolerances of a stepped shaft mesh now include one single-precision spacing on the length of every step.
2. **Low. A script diameter such as `5e-324` passed the allow-list and reached the CAD worker as a cylinder of no size; nothing could be published.**
   **Disposition:** Fixed for the stepped shaft: the allow-list refuses a step size under 0.001 mm.

The round 2 fixes were checked by tests and the gates, not by a further review round.
