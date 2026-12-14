# M4d review: stepped shaft export

Status: 2026-12-14. Plan: [../prp/m4-coverage.md](../prp/m4-coverage.md), one family only (`stepped_shaft_<n>`, 2 to 8 steps). Nothing here was printed, sliced, calibrated or run on a phone.

## Round 0: findings handed to the milestone

Each was reproduced by a failing test before the fix.

1. **Low. Very large numbers in `export.json` raised `OverflowError` in atelier, ending in a traceback instead of a refusal. Nothing was published.**
   **Disposition:** Fixed. A step size above the 10000 mm limit of the script allow-list is refused before any arithmetic, and a bundle whose numbers overflow is refused when loaded.
2. **Low. A hand-altered device mesh with a second, closed sliver shell on the corner circles of a step wall passed every mesh check.**
   **Disposition:** Fixed. Every device and atelier mesh of a part (not of a phone case) must be one surface connected across edges.
