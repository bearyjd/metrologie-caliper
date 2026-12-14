# Decision log (overnight build, 2026-12-14)

Decisions taken without asking. Architecture decisions that outlive this run also get an ADR.

| # | Decision | Alternatives | Why |
|---|---|---|---|
| D1 | Existing `ROADMAP.md` renamed to `ROADMAP_RESEARCH.md`; new pipeline roadmap takes the requested name | append to the old file; other name | the brief asks for `docs/ROADMAP.md`; the research record must survive |
| D2 | Work in a separate git worktree | work in the main checkout | something else switched the main checkout's branch and pulled during the run |
| D3 | STEP is produced on a computer by `tools/atelier`, not on the phone | add an OpenCascade binding to the app | ADR-0005; native size and 16 KB alignment work |
| D4 | New tools and modules: `banc`, `atelier`, `ajustage`, `retouche`, `quincaillerie`, `envoi`, `silhouette` | English names | brief asks for French names; existing modules keep theirs |
| D5 | Replay path (M2, M3) built before the trace recorder (M1) | recorder first, as the brief says when no captures exist | the recorder yields nothing until the owner's next session, while M2/M3 are the definition-of-done path; M1 follows directly |
| D6 | Commits are DCO signed off with the repository's git identity, with a Claude co-author line | unsigned | CI requires sign-off and earlier agent commits did this; **the owner should confirm this is acceptable** |
| D7 | xr3d contributes ideas only | port code | its public repo has no Android code |
| D8 | No OrcaSlicer download to run locally | fetch and run a release binary | brief forbids running downloaded code and no slicer is installed; 3MF checked with lib3mf instead, slicer check left as H3 |
| D9 | Third-party Python packages (build123d, lib3mf) installed only in a throwaway virtualenv and in CI | vendor them | registry installs, pinned versions |
| D10 | The on-device case 3MF is an export option (`caseThreeMf`), OFF by default; the app does not ask for it and has no switch for it. `banc`, and so the CI chain, switches it on. A default export holds the case STL as before M5 | always write it; compress it or stream files to disk first; a UI switch | a phone-size export went to about 94 MB and, in a desktop JVM limited to 256 MB, ran out of memory with the 3MF and not without it; nothing has been tried on a device |
| D11 | A case mesh that fails validation is left out of the export, with the reason in `export.json` and in the export statement; the part export goes on. A part mesh that fails still refuses the export. A block too narrow for a usable screen opening (1.9 mm or less: under three mesh steps) gets no case files | refuse the whole export (M5 as first built) | the case is a by-product of every block export and must not take the measured part with it |
| D12 | No built-in clearance list or preset: the caller names the coupon's clearances. A profile accepts -0.5 to 2.0 mm per side (negative = interference), wall 0.9 to 10 mm, lip 0.6 to 5 mm; these bound what the writers accept and are not advice | a default ladder of values; a preset per material | no print has been tried and no source gives values for this printer |
| D13 | A profile cannot ask for no lip, or a lip under two mesh steps | loosen the volume limit of `atelier` for the case | with a lip of 0 the on-device case mesh missed that limit at some wall thicknesses, and with 0.3 mm a coupon probe under the lip failed; the check stays as it is |
| D14 | Standard sizes: M1.6 to M12 clearance and tapping holes and the deep groove ball bearings of bd_warehouse; a size is offered when the diameter reading is within 2 sigma of it (FEATURE_RECOGNITION 5.5), inside jaws for holes and bearing seats, outside jaws for bearing bores. An accepted size replaces only that diameter, as ASSUMED; the fit is not repeated, and the exported sigma stays that of the readings. It stops applying when the reading it was accepted for is replaced or the fit moves out of the window | the whole upstream files; screw, nut and washer sizes; refit with the size as a constraint; a sigma for the size | a refit would move other values by something nobody measured, and add redundancy that no reading gave; the upstream files state no tolerance to make a sigma from; no template reads across flats |

## Plan review (independent agent that saw only the plan files)

15 findings. All accepted and folded into the PRPs as amendments, with these limits:

| Finding | Disposition |
|---|---|
| Never execute bundle Python at all | Not taken: the brief wants the script run headless. Contained by AST allow-list plus sandbox instead |
| Require a unit field on every value | Existing names `valueMm`/`sigmaMm` already carry it; stated in the architecture doc |
| M4 is undersized | Split per family; CadQuery/OpenSCAD writers for new families deferred |
| Phone-side contract never exercised | `banc` uses the app's export entry point; on-device bundle transfer stays unverified (H3 session) |
| Claims tests have no milestone | Added to M3 (markers in STEP, 3MF, report) |
