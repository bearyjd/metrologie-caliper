# Roadmap: caliper to printable file

Status: 2026-12-14. The research roadmap this replaces is [ROADMAP_RESEARCH.md](ROADMAP_RESEARCH.md) and remains the record of experiments and gates. Design: [ARCHITECTURE-PIPELINE.md](ARCHITECTURE-PIPELINE.md). Gap analysis: [research/03-feature-matrix.md](research/03-feature-matrix.md). Risks: [RISKS.md](RISKS.md).

Sizes: S one focused change; M one module; L several modules. Each milestone is a branch `overnight/<name>` with a PR into `overnight/integration`. Every exit criterion is a test or a command. Nothing in this roadmap establishes accuracy; that needs Exp 20 with gauge blocks ([EXPERIMENTS.md](EXPERIMENTS.md)), tracked here as gate H1.

| M | Goal and deliverables | Exit criteria (checked by) | Size | Depends | Branch / PRP |
|---|---|---|---|---|---|
| M0 | Truth first: plate export keeps measured `ey`, `sy`; unsupported layouts refused; README, runbook, EXPERIMENTS, STATUS say what the code and hardware record show | session-to-export test with distinct ex/ey holds all six values; README no longer says no caliper has connected | S | none | `m0-truth` / [prp](prp/m0-truth.md) |
| M1 | Trace recorder: record instrument frames without a project, redact, share as `.jsonl` | a recorded trace replays to the same readings (JVM test); no address or name in the file | M | none | `m1-trace` / [prp](prp/m1-trace.md) |
| M2 | `:banc` headless runner: trace to confirmed readings to export bundle | `./gradlew :banc:run` on fixtures for block, cylinder, plate; golden `export.json` values equal the trace values | M | M0 | `m2-banc` / [prp](prp/m2-banc.md) |
| M3 | `tools/atelier`: STEP and 3MF from the bundle's build123d script, checks, CI job. **Minimum end to end** | CI: replay to bundle to STEP + 3MF; bbox and volume match; 3MF reads in lib3mf, millimetres, manifold | M | M2 | `m3-atelier` / [prp](prp/m3-atelier.md) |
| M4 | Export coverage: NxM plate, hollow cylinders, stepped shaft, L-bracket, slot plate (mesh, build123d, CadQuery, OpenSCAD) | per template: mesh passes `validate()`; atelier volume within tessellation tolerance of the analytic volume | L (one PR per family) | M0, M2, M3 | `m4-coverage` / [prp](prp/m4-coverage.md) |
| M5 | Phone case as parametric source: build123d case, case 3MF, ASSUMED constants in `export.json`, manifold gate on every export | atelier builds case STEP; 3MF of case valid when asked for; no invalid mesh is written | M | M2, M3 | `m5-case` / [prp](prp/m5-case.md) |
| M6 | `ajustage`: clearance parameters for the case and a printable fit coupon; offsets stored per printer and material, never editing readings | coupon mesh valid; offsets change only design constants (test) | M | M5 | `m6-ajustage` / [prp](prp/m6-ajustage.md) |
| M7 | `retouche`: deviation report (model vs readings) and measure-the-print comparison | report on fixtures; a perturbed model fails the check | M | M2, M6 | `m7-retouche` / [prp](prp/m7-retouche.md) |
| M8 | `quincaillerie`: standard-hardware proposals the user confirms | proposals only from a sourced table; never alters a value without confirmation (test) | M | M4 | `m8-quincaillerie` / [prp](prp/m8-quincaillerie.md) |
| M9 | `envoi`: desktop upload to Moonraker with `print=false`; ADR first | fake-server test; no code path starts a print | S | M3 | `m9-envoi` / [prp](prp/m9-envoi.md) |
| M10 | `silhouette`: photo-to-profile, saved, corrected by readings, extruded | synthetic-image tests; photo values stay ESTIMATED | L | M5 | `m10-silhouette` / [prp](prp/m10-silhouette.md) |
| M11 | Proposal interface for AI suggestions, off by default | a proposal cannot determine a parameter (test) | M | M4 | `m11-propositions` / [prp](prp/m11-propositions.md) |
| M12 | Camera overlay: next measurement, photo per reading (context only) | replayed-frame tests; needs a device to finish | L | M4 | `m12-repere` / [prp](prp/m12-repere.md) |
| M13 | Scan-assisted rough reference (gated, experimental) | fit on synthetic clouds; readings always override | L | M4 | `m13-releve` / [prp](prp/m13-releve.md) |
| M14 | Learning mode: plain-language walk-through | UI logic tests; owner decides if wanted | M | M4 | `m14-apprenti` / [prp](prp/m14-apprenti.md) |
| M15 | Desktop viewer and FreeCAD bridge | opens a bundle | M | M3 | `m15-vitrine` / [prp](prp/m15-vitrine.md) |

**Tonight's order:** M0, M2, M3 (minimum end to end), then M1, M5, M4, M6, M7 as budget allows. M1 comes right after the core path: the replay path can run on synthetic traces, and no real capture can arrive before the owner's next session, which is when the recorder is needed. M8 onward are not planned for tonight.

**Merge rule:** a milestone's PR is merged into `overnight/integration` once the local build and its review findings are clean; a blocked milestone is left unmerged, recorded in `OVERNIGHT_STATUS.md`, and the next independent one starts from integration.

**Gates that need the owner or hardware**
- H1: gauge-block repeatability and bias (Exp 20). Until then every uncertainty stays `PLACEHOLDER`.
- H2: millimetre presses confirmed through the app and shared as a trace (first `captured` fixture).
- H3: one STL and one 3MF opened in Snapmaker Orca; one case printed and tried.
- H4: check the U1's Moonraker authorisation settings before any send-to-print.

## Recommendations
Do H2 and H3 at the next session; they unblock more than any further code.

## Open questions / unverified
Whether templates beyond the phone case matter to the owner now (M4 assumes yes, since they can be measured but not exported).
