# Sources: standard hardware sizes (M8)

Accessed 2026-12-14. Shallow clone outside the repository, read only, nothing executed. No code copied; data rows were copied.

Repository https://github.com/gumyr/bd_warehouse, commit `bd0ad3c0de32b0e192a1dc5974ab17675be2bb21` (2026-12-13). Licence: Apache-2.0 (`LICENSE` at that commit, copied to `LICENSES/Apache-2.0.txt`); `pyproject.toml` says the same. No `NOTICE` file at that commit.

| File (under `src/bd_warehouse/data/`) | Columns used | Rows used | Copyright line read |
|---|---|---|---|
| `clearance_hole_sizes.csv` | Size, Close, Normal, Loose | M1.6 to M12 (14) | `fastener.py`: 2024 Gumyr |
| `tap_hole_sizes.csv` | Size, Soft, Hard | M1.6 to M12 (31) | `fastener.py`: 2024 Gumyr |
| `single_row_deep_groove_ball_bearing_parameters.csv` | Size, SKT:d, SKT:D | all (31) | `bearing.py`: 2022 Gumyr |

The CSV files carry no header of their own; the copyright lines are those of the modules that load them. In the bearing file the width of each size key and the `SKT:d` and `SKT:D` columns agree on every row (checked once by script against the clone).

## Recommendations

- Take new families from the same commit, or move every row to a newer commit at once.
- Before a proposal is shown in the app, compare the clearance and tapping rows with the standard they are meant to follow.

## Open questions / unverified

- The files do not state which standard or catalogue their values come from; none was checked against ISO 273, ISO 15 or a maker's catalogue. VERIFIED here means only "equals the cited file".
- The `SKT` column prefix suggests a maker's catalogue; this is a HYPOTHESIS.
- Whether a part that reads near a size is that standard part cannot be known from one diameter.
