# M4c review: slotted plate export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`slot_plate`). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

Each was reproduced by a failing test before the fix.

1. **Low. The only end-to-end fixture had the slot centred across the width, so it could not tell the converted `ey` from the far ligament or from the `centred_slot` assumption.**
   **Disposition:** Fixed. The fixture slot now has `ey = 11.20` and reads 17.60 on `lig_side_far`, with probes rederived by hand. The template holds `centred_slot`, under which that reading is implausible, so the banc job now names the assumptions to relax, as the user can in the app.
2. **Low. A thickness under the 0.001 mm design limit was accepted and then rounded to zero by the writers.**
   **Disposition:** Fixed for the slotted plate: the exporter and atelier refuse it. The four-hole plate and the hole grid have the same gap, which predates this milestone and is not changed here.

## Round 1: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. atelier passed a device mesh with a floor left under a very narrow slot: the floor lay within the 0.01 mm face tolerance of the bottom face, and every slot probe was above it.**
   **Disposition:** Fixed. A slotted-plate mesh must also lie on its faces within a tenth of the thinnest web, wall or slot width (never more than 0.01 mm, never under twice the single-precision spacing), with chord sag allowed only at the round ends.
2. **Medium. atelier passed a device mesh with a cut through a web thinner than the face tolerance.**
   **Disposition:** Fixed by the same check.

The same face tolerance applies to the four-hole plate and the hole grid. That predates this milestone and was not examined or changed here.

## Round 2: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. On a plate several metres long the single-precision allowance grew wider than a 0.001 mm web, so atelier passed a mesh with a cut through it.**
   **Disposition:** Fixed. The exporter and atelier refuse a slotted plate when twice the single-precision spacing of its largest size is more than a quarter of its thinnest web, width or thickness: a binary STL cannot hold such a feature.
2. **Low. On such a plate atelier failed its own probe of a correct mesh after single-precision rounding.**
   **Disposition:** Fixed by the same refusal.

The round 2 fixes were checked by tests and the gates, not by a further review round.
