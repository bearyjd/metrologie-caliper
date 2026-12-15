# Review: CI run of the generated OpenSCAD and CadQuery scripts

Scope: the `scripts` job of CI, `tools/atelier/atelier/scripts*.py` and their tests. Review by `codex exec` in a read-only sandbox, one pass and one re-review; each finding was checked against the code. This is about geometry consistency only, not about any physical part.

## First pass

| Severity | Finding | Disposition |
|---|---|---|
| HIGH | A CadQuery script ran in the process that wrote the verdict, so it could write its own passing report. | Fixed, and reproduced by a test first: `scripts_runner` only makes geometry, `scripts_verify` measures it in a second sandboxed process. |
| MEDIUM | A fixture whose bundle was not built went unnoticed. | Fixed: every `*.job.json` and `*.expected.json` of the fixtures needs a bundle. |
| MEDIUM | The phone-case script was required only if the bundle still held a case. | Fixed: the expected file's `case` requires it too. |
| MEDIUM | The expected parameters were not compared with `export.json`. | Fixed, with the same check as `atelier build`. |
| MEDIUM | The 0.2 % OpenSCAD volume limit let a circle coarser than the chord tolerance, or a small stray hole, pass. | Fixed: the limit follows from the chord tolerance (phone case: its 64-sided corners are computed exactly). |
| MEDIUM | Script output was printed as is and could issue GitHub workflow commands. | Fixed: one line per result, `##[` broken up. |
| MEDIUM | "Repository fixtures only" describes how CI calls the check; the command does not enforce it. | No change: each script also runs in the bwrap sandbox, and the restriction is stated in the code. |
| MEDIUM | The FreeCAD macro and the case with cut-outs have no real-tool run. | Outside this change; the status comment in `Scripts.kt` says so. |
| LOW | An empty CadQuery result ended in a traceback. | Fixed with the split: it is reported as a script that did not run. |
| LOW | Editing a parameter is not exercised; nested or dash-leading script names; CI image and action versions not pinned by digest; the case formula assumes a wall of at least 0.01 mm. | Open. |

## Re-review

| Severity | Finding | Disposition |
|---|---|---|
| MEDIUM | An OpenSCAD circle that is too wide and too coarse cancels out in the volume and stays within the bounding-box limit. | Fixed, and reproduced by a test first: every mesh vertex has to lie on a circle of the part or on a box corner. Covered by tests, not reviewed a third time. |

The two MEDIUM findings answered without a change were judged not to be defects of this change: the task allows either guard of the first, and no fixture bundle holds the scripts of the second.
