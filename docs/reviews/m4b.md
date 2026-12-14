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
