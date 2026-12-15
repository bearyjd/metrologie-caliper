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

## Decisions by the lead during execution

| # | Decision | Alternatives | Why |
|---|---|---|---|
| D15 | Everything `banc` replays is `SIMULATED` and the project synthetic, even a trace from a real caliper | trust a "captured" flag | a trace file is unauthenticated; real parts come from readings taken in the app |
| D16 | The built-in simulator and demo mode record `SIMULATED`; a simulated reading may be evidence only in a synthetic project (changes invariants I-2, I-3) | keep `INSTRUMENT` in a synthetic project | exports could not tell invented values from measured ones |
| D17 | `ConfirmCapture(automated = true)` only for a replay instrument | any capture without warnings | it would have skipped the tap a live reading needs |
| D18 | `atelier` refuses to run without a working `bwrap` unless `--allow-unsandboxed` | fall back silently | it executes a script from a file |
| D19 | A trace is bound to one input-device id and consumes keys only while recording | match by descriptor | two keyboards can share a descriptor, and the trace is meant to be public |
| D20 | Redacted (non-FULL) packages no longer carry `exports/` (PR #84) | rewrite old export files | old exports carried the serial number; they can be regenerated |
| D21 | Export screen fit fields: empty means left out; a coupon needs no profile; wall or lip of one's own needs printer, material and case clearance (a whole profile); the assumed clearance, wall and lip are stated as text, never put into a field; a coupon needs the Meshes group; typed text is kept per project on screen only, not stored | require a profile for every coupon; prefill the defaults; store profiles | D12 forbids suggestions, but a constant that goes into a file should be seen; a clearance is what the coupon is there to find; the app names an STL to print, so it must write one |
| D22 | The live value on the instrument card is labelled mm, the unit it is in; the instrument's display unit is not shown with it (n2) | convert back to the display unit; show both | the number is the canonical mm value, so "in" beside it was wrong, and a conversion would add a rounding the reading never had |
| D23 | A reading keeps the decoder's assumptions (`Measurement.assumptions`, default empty so older projects load) and readings.json and readings.csv list them; a tap on a live value adds its own line there | fold them into `notes`; leave them out of the export | an assumed unit or scale is part of what a value is; `notes` is free text a person edits |
| D24 | readings.json and readings.csv list every revision in the ledger (rejected, superseded, retaken, pending), each with its confirmation; the model still gets only accepted readings (`ExportSuite.generate(history = ...)`) | keep the accepted-only file and add a count | the file's contract is that nothing is filtered, and a retaken outlier should be visible beside the value that replaced it |
| D25 | A readings.csv cell that starts with `=`, `+`, `-`, `@`, tab or CR and is not a plain number gets a leading `'`; plain numbers such as `-12.50` are written as they are (n3) | prefix every field; leave it to the reader | a spreadsheet runs such a cell as a formula, and a prefixed number would no longer be one |
| D26 | `replaceExport` keeps only the newest export: every other file under `exports/` is removed, nothing outside it. A print reading against an older export id is then refused as "no readable export" (n3) | keep the last N; prune by age | exports are regenerable; the folder grew with every option change and a shared project carried the old meshes. N or an age needs an owner choice |
| D27 | `putBlob` adopts an unlisted file of the same bytes at the same path (left by a crash between the rename and the manifest checkpoint); other bytes stay refused (n3) | adopt every unlisted file at open | at open nothing says where an unlisted file came from; a retry of the same write does |
| D28 | A plate thinner than 0.001 mm (the web limit of the other parts) is refused with the design-limit reason (n3) | no floor above 0 | a 1e-9 mm plate passed as "positive" and produced a degenerate mesh |
| D29 | Overlapping sketch rectangles (any role) count as one opening, a chain counts once; touching edges stay apart (n3) | count rectangles | the case has one hole where they cut the same material |
| D30 | While another keyboard is recorded, presses of the keyboard that is the instrument are counted and the trace card says so. UNVERIFIED-ON-HARDWARE (n3) | silent; pause the recording | readings were lost without a word |
| D31 | The photo sketch moves from the new-project wizard to the Export screen. It is offered only when L and W are MEASURED and L >= W; a person confirms the radius and every cut-out with a tick box; the confirmed sketch is held on the screen for that project and size, not stored; unconfirmed means no cut-outs and the export says so (n5) | keep the wizard step with typed sizes; store the sketch as ledger features now | typed sizes are priors and ADR-0015 allows only readings; the ledger is plan PR 4 and was not needed to reach the case file. UNVERIFIED-ON-HARDWARE |
| D32 | A corner radius not fitted from the photo (no outline, or it touches the border) is the 8 mm default exported as ASSUMED, shown as such on the sketch screen, in the confirmation and in the scripts; cut-outs stay ESTIMATED (n5 review) | keep it ESTIMATED with an unsure flag; require a typed radius | the person still sees and ticks the number; a typed radius needs a new input the screen has no place for |
