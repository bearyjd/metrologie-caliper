# Audit fixes: findings, checks and review dispositions

Branch `overnight/audit-fixes`, 2026-12-14. The audit looked at commit e33d5e55; new tests reproduced each finding below on the current code before it was changed, except the threading and copy findings.

## Audit findings

| Finding | What changed |
|---|---|
| High: an imported package could put code into a generated script | The exported model is computed from the ledgers; a stored ModelIR only lends its id and time when it equals that computation. Strings of the model that reach a generated file are checked against plain character sets; control characters become spaces in comments. |
| High: export kept files already listed under `exports/<id>/` | The folder is made to hold exactly the fresh bytes; anything else there, listed or not, is removed (`ProjectStore.replaceExport`). |
| High: exporting a large block ran out of memory | A case or coupon mesh over 15 million grid samples or 600 000 vertices is left out with the reason; the other files are written. |
| High: export, share and import ran on the UI thread | `SessionConfig.worker`; the app passes `Dispatchers.Default`. The switch happens under the session lock, so commands keep their order. |
| High: copy promised photo cut-outs | Home and wizard strings say the sketch is not added to the case file. |
| Medium: a redacted package kept the serial in export files | No profile but FULL carries `exports/`. |
| Medium: a typed correction removed the SYNTHETIC label | The project's synthetic flag is passed into the export. |
| Medium copy: which file is the phone case | The export screen names `_phone_case.stl`. |

Found by the new tests: a fit-coupon mesh that was left out was never reported (a local variable shadowed the coupon record's reason). Fixed.

## Codex review (read-only, adversarial)

| Finding | Disposition |
|---|---|
| High: the serial is still recoverable from the raw frame of the serial characteristic | Fixed: non-FULL packages keep the frame with empty bytes. |
| High: a symlink planted on the device could redirect an export write | Not changed. It needs write access to the app's private storage, which an imported package does not give: the archive codec creates files and directories only. |
| Medium: unlisted files or a directory left in an export folder | Fixed. |
| Medium: an under-budget flat block still exhausts the heap | Fixed with the vertex cap. Reproduced on a desktop JVM at a 256 MB heap (230x180x4 and 300x145x1); with the cap both are omitted and 180x85x10 is still built. |
| Medium: an export loads the whole raw-frame history | Not changed: separate from these findings and present before. Open. |
| Medium: a project switch could overtake a queued export or share | Fixed by switching threads only after the lock is held. |
| Medium: an imported redaction sidecar was trusted | Fixed: every incoming file under `exports/` is dropped from a non-FULL package, and the sidecar is written again. A second redaction therefore records the hashes of the already-redacted photos, not of the first originals. |
| Medium: `readings.csv` and `readings.json` lost the SYNTHETIC label | Fixed. |
| Medium: the Home subtitle claimed the case fits | Fixed. |
| Tests that could pass without the fix (threading, redaction) | Replaced by a session test that records where the writes run, and by a redaction test that plants a serial frame and an address. |

## Limits

- Nothing was run on a device. The mesh limits are HYPOTHESIS values measured on a desktop JVM; whether the app stays within a phone's heap, and whether the screen stays responsive, is unverified.
- A shared (redacted) package no longer carries earlier exports, and its re-chained ledgers give new export ids, so print readings recorded against an earlier export cannot be reported by the recipient.
- The audit's other medium and low findings are untouched.
