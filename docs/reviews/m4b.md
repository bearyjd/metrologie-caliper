# M4b review: hollow and blind-bore cylinder export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`cylinder_hollow`, `cylinder_hollow_blind`). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

1. **Medium. atelier rejected the STEP of a correct thin-walled bored cylinder: the script rounds to six decimals and the expected volume came from the nine of `export.json`.**
   **Disposition:** Fixed. Once the script matches `export.json`, the B-rep volume and area of a bored cylinder are expected from the script's own values; the B-rep tolerance is unchanged. Tests use thin walls with more than six decimals.
2. **Medium. `export.json` did not record the ASSUMED bore geometry.**
   **Disposition:** Fixed. `model.geometryAssumptions` carries the same sentence as the banner; atelier keeps its own wording and does not read the field. The STL header also ends with `bore ASSUMED`.
3. **Low. For extremely thin walls the widened mesh volume tolerance let an inward-wound mesh pass.**
   **Disposition:** Fixed. A mesh must have a positive signed volume, and the widened tolerance stops at 50 %. A very thin wall is still checked loosely by volume; the surface, probe and area checks remain.
4. **Low. atelier's probes could fail on its own tessellation of a very thin wall.**
   **Disposition:** Fixed. atelier meshes a bored cylinder with a deflection of at most a quarter of the wall. A case at the thinnest accepted wall runs end to end.
5. **Low. A bore or depth near zero was accepted and then rounded or collapsed away.**
   **Disposition:** Fixed. The exporter and atelier refuse a bore diameter or depth under the 0.001 mm design limit.
6. **Low. `Parts.cylinder` with a NaN bore returned a mesh of NaN vertices.**
   **Disposition:** Fixed. It throws, with a test.

## Round 1: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. atelier passed a device mesh whose very thin wall was far thicker than the model's: the widened volume tolerance, the face tolerance and the probes all allowed it.**
   **Disposition:** Fixed. Every vertex of a bored cylinder mesh must lie on a wall or the axis at the height of an end or the floor, within a tenth of the thinner of wall and floor and never more than 0.01 mm.
2. **Low. A wall or floor exactly on the 0.001 mm limit was refused by the exporter and accepted by atelier.**
   **Disposition:** Fixed. The exporter allows 1e-8 mm below the limit, as atelier does.
3. **Low. A through-bored cylinder of near-zero length passed, and its script said `L = 0`.**
   **Disposition:** Fixed. The exporter and atelier refuse a bored cylinder shorter than 0.001 mm.

## Round 2: `codex exec -s read-only` on the branch diff

Each was reproduced by a failing test before the fix.

1. **Medium. atelier passed a mesh whose two walls crossed between their vertices, on a wall thinner than the sag of a chord.**
   **Disposition:** Fixed. Every corner of the bore must lie inside the chords of the outer wall.
2. **Low. atelier rejected its own mesh of a very shallow blind bore: the radial probes followed the depth.**
   **Disposition:** Fixed. Radial and axial probe offsets are separate, and the mesh deflection is also at most a quarter of the bore radius. The vertex tolerance includes a tenth of the depth.
3. **Low. The vertex check rejected single-precision coordinates of a thin tube of several metres.**
   **Disposition:** Fixed. The vertex tolerance is never under twice the single-precision spacing of the part's size.

The round 2 fixes were checked by tests and the gates, not by a further review round.
