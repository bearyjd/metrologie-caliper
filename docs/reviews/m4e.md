# M4e review: L-bracket export

## Findings on the branch before the first push

Each was checked against the code, then reproduced by a failing test before the fix.

1. **High. Declaring the `stock` feature changed the `l_bracket` template hash at the same version, so `openProject` refused every L-bracket project made before the change.**
   **Disposition:** Fixed. The template text is unchanged again and a test pins its hash; the session writes the `stock` record with the first reading that names it, and on opening a project that has such a reading without the record.
2. **Low. The L-bracket script allow-list did not check that each leg reaches past the other, so a hand-edited script could hand the CAD kernel a degenerate or self-intersecting outline.**
   **Disposition:** Fixed. `_bracket_module` refuses `A - t2` or `B - t1` under the design limit, with hostile tests.
3. **Low. Just under a power of two, atelier's single-precision guard accepted a bracket that the exporter refuses.**
   **Disposition:** Fixed for the L-bracket: the largest size is rounded to single precision before its spacing is taken. The stepped shaft and slot plate guards take the spacing of the double as before and were not changed here.

## Round 1: `codex exec -s read-only` on the branch diff

No high or medium finding.

1. **Low. A bracket whose leg reaches past the other by the design limit passed the exporter, but its script, written at six decimals, was refused by the allow-list.**
   **Disposition:** Fixed. The allow-list now allows for that rounding; reproduced by a failing test first.
