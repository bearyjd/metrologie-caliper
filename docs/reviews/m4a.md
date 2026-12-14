# M4a review: hole-grid plate export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`rect_plate_hole_grid`). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

Each was reproduced by a failing test before the fix.

1. **High. The cap triangulator failed on valid hole layouts (for example a 2x3 plate with one larger hole), and the exception aborted the whole export without a reason.**
   **Disposition:** Fixed. The bridge search now takes only outline edges that face the hole and, where earlier bridges left two nodes on one point, the node that faces it. A mesh that still cannot be built is an `ExportRefused` with the reason. Seeded tests cover unequal diameters, jittered grids and scattered holes; a one-off run of 180,000 such layouts on the JVM had no failure.
2. **High. Some layouts gave folded cap triangles that `Mesh.validate()` accepted.**
   **Disposition:** Fixed. The escalation that clipped a corner with vertices inside it is removed, and a clockwise last triangle is refused; the tests require every cap triangle to be counter-clockwise. Writer revision raised to 6.
3. **Low. With a web under 0.02 mm, atelier's probes left the plate or fell into the next hole.**
   **Disposition:** Fixed. The probe offset of a drilled plate is at most half its thinnest web.

## Round 1: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. A thin web on a very long plate failed to triangulate: the tolerance grew with the square of the plate length.**
   **Disposition:** Fixed. The tolerance is now set by the rounding of the coordinates. A seeded thin-web test was added; a one-off run of 120,000 layouts, thin webs included, had no failure.
2. **Medium. atelier rejected correct meshes of many small holes: their polygons move the surface area by more than the volume tolerance it applied to it.**
   **Disposition:** Fixed. The area has its own bound for a hole grid.
3. **Low. atelier's probe crossed a hole smaller than the probe offset.**
   **Disposition:** Fixed. The offset is at most half the smallest radius.
4. **Low. Rounding in `export.json` could make atelier refuse the thinnest accepted web.**
   **Disposition:** Fixed. atelier allows 1e-8 mm below the limit.

## Round 2: `codex exec -s read-only` on the branch diff

No high or medium finding.

1. **Low. atelier's probes sat above a plate thinner than the probe offset.** Fixed: the offset is at most half the thickness.
2. **Low. Scripts carry six decimals, so atelier refuses the solid of a plate about 0.05 mm thick whose thickness has more.** Not changed: the rounding is shared by every script writer, and the refusal is visible.

The round 2 fix was checked by tests and the gates, not by a further review round.
