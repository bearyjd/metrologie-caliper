# M4c review: slotted plate export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`slot_plate`). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

Each was reproduced by a failing test before the fix.

1. **Low. The only end-to-end fixture had the slot centred across the width, so it could not tell the converted `ey` from the far ligament or from the `centred_slot` assumption.**
   **Disposition:** Fixed. The fixture slot now has `ey = 11.20` and reads 17.60 on `lig_side_far`, with probes rederived by hand. The template holds `centred_slot`, under which that reading is implausible, so the banc job now names the assumptions to relax, as the user can in the app.
2. **Low. A thickness under the 0.001 mm design limit was accepted and then rounded to zero by the writers.**
   **Disposition:** Fixed for the slotted plate: the exporter and atelier refuse it. The four-hole plate and the hole grid have the same gap, which predates this milestone and is not changed here.
