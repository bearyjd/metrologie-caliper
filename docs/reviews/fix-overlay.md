# Review: provenance on the camera overlay

Status: 2026-12-14. Scope: the camera overlay labelled every confirmed plan row "Measured", simulated readings included (`docs/DATA_MODEL.md` section 3). Nothing here was viewed on a phone or an emulator.

## Round 1: `codex exec -s read-only` on the branch diff

1. **High. Rows marked simulated only by capture method or confirming actor still showed "Measured".**
   **Disposition:** Fixed. `Measurement.isSimulated` honours every marker that I-14 does, and I-14 now uses it.
2. **High. The overlay matched the determined value to a capture by number, so two equal readings could borrow each other's source.**
   **Disposition:** Fixed. `ItemValueView` names its measurement and the overlay matches on that.
3. **Medium. A reading associated by technique alone, without a plan item, was called not from an instrument or typed entry.**
   **Disposition:** Fixed by the same change.
4. **Medium. A simulated confirmed row kept the green status chip, against rule G1 (`docs/VIEWFINDER_UX.md` 3.1).**
   **Disposition:** Fixed. A row with a source note gets a neutral chip. The status word stays "Confirmed".
5. **Reported medium, assessed low and not changed. With two disagreeing repeats, the conflict row shows the latest one, not necessarily the one the estimator flagged.**
   **Disposition:** Not changed. Which repeat is shown was not changed by this branch, the item as a whole is in conflict, and the source note now belongs to the number shown.
6. **Low. The active row says "No reading yet" while its capture awaits confirmation.**
   **Disposition:** Not changed; predates this branch.
7. **Low. Tests did not cover older rows or equal values.**
   **Disposition:** Fixed with tests for both.

## Round 2: `codex exec -s read-only` on the branch diff

1. **Medium. The wider `isSimulated` changes export output for older rows, but the export writer revision was unchanged, so a re-export kept the earlier files.**
   **Disposition:** Fixed. Writer revision raised to 7. This fix came after the last review round and was not reviewed again.

## Open

- The guided screen, its schematic and the parameter `valueClass` of simulated evidence were not audited for the same labelling problem.
