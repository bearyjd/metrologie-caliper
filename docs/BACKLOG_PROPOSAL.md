# Proposed re-ranked backlog (proposal only, 2026-12-17)

This is not an edit of docs/BACKLOG.md. Labels follow AGENTS.md: VERIFIED, PLAUSIBLE, HYPOTHESIS. Effort: S small, M medium, L large. "Friction saved" is an estimate from screenshot and doc counts, not a timed measure. Ids are proposal-local (LF-n). Nothing here makes an accuracy claim and uncertainties stay PLACEHOLDER until Exp 20.

## Status on `main` (2026-12-18)

The rows below are left as proposed. What has been done since, with the evidence label for each:

| Item | State | PR | Evidence |
|---|---|---|---|
| LF-1 think-aloud test | **Not done** (needs people) | none | script in THINK_ALOUD_SCRIPT.md |
| LF-2 result screen, pinned Share STL | Done | #108 | DEMONSTRATED on a Pixel 8 Pro (Share STL visible without scrolling, caveat line, More button); the Why expander, the More menu (Share OpenSCAD, Go to full bundle) and the PLACEHOLDER marker in the shared file name were **looked at on a Pixel 8 Pro on 2026-12-18** (non-debuggable build, one look each: the share sheet read ir-0004_phone_case_PLACEHOLDER.stl; the sheet was cancelled, nothing was sent; the Share OpenSCAD sheet named ir-0004_phone_case_PLACEHOLDER.scad and was also cancelled; Go to full bundle opened the Export tab) |
| LF-3 Bluetooth in context | Done | #109 | DEMONSTRATED on a Pixel 8 Pro (no Home banner, permission only on the caliper step) |
| LF-4 typed-entry polish | Done | #110 | DEMONSTRATED on a Pixel 8 Pro (auto-focus, Enter submits) |
| LF-5 wording pass | Done | #111 | DEMONSTRATED on a Pixel 8 Pro; read-aloud test with real people still depends on LF-1 |
| LF-6 persist wizard draft, Resume on Home | Done except Duplicate settings (no such settings exist yet; LF-16) | #112 | DEMONSTRATED for Back and force-stop with a name only; rotation and a draft past the name step not run on a device |
| LF-7 UI_PLAN matches the app | Done | #113 | VERIFIED (read) |
| LF-15 TalkBack announces only on capture and confirm | Policy and tests done | #116 | TalkBack and font scale 1.3 **not run** (UNVERIFIED) |
| LF-19 Play and F-Droid sweep | Done | #118 | F-Droid searched directly (nothing found); Play pages could not be fetched, so Play claims are PLAUSIBLE only |
| Not in this list: Back from the wizard returns to where it was opened | Done | #114 | DEMONSTRATED on a Pixel 8 Pro |
| Not in this list: smaller case STL (41 MB to about 5 MB) | Done | #115 | JVM tests; on a device the file was 4,976,884 and 5,076,384 bytes in two runs |
| Not in this list: readings export names the feature (`feature_id`, `feature`, `plan_item_id`) | Done; `quantity` stays LENGTH by design | #117 | DEMONSTRATED on a Pixel 8 Pro export |
| Not in this list: visible, faster simplification | Done | #119 | 66 s to 36.6 s in the debug build, at most about 4.5 s in a non-debuggable build (single runs, STATUS.md); the 12 s budget was hit in the debug build |
| Not in this list: preview keeps flat faces flat | Done | #120 | JVM tests; looked at on a device, thin white gaps remain at the rim and corners |

**New, found on the device and not yet planned:** dragging the 3D preview is about 10 frames per second even in a non-debuggable build (median frame 97 ms, 98% janky frames, one run, cause not profiled: HYPOTHESIS that the software projection on a Compose Canvas is too heavy). A true release build with R8 has not been built or timed. Nobody has opened the exported STL in a slicer, and nothing has been printed (fit unverified, no accuracy claim).

## Do next (no owner decision, no hardware)

| Id | Description | Effort | Friction saved | Depends on | Owner decision needed | Evidence |
|---|---|---|---|---|---|---|
| LF-1 | Run the 3-participant think-aloud test on the typed path (script supplied separately) | S, but recruiting and analysis cost more | Finds real confusion; no taps | none | Who the participants are | HYPOTHESIS (method not sourced) |
| LF-2 | Result screen: pin Share STL, move OpenSCAD to a secondary action, keep a visible one-line "never printed / PLACEHOLDER" caveat with a Why expander, PLACEHOLDER marker in the file name. Show progress only, no time promise | S | Share without scrolling | none | none | PLAUSIBLE (r5; clipped Share not recorded as fixed on main) |
| LF-3 | Bluetooth permission only in the caliper step and pairing sheet; quiet "No caliper connected" pill elsewhere; remove the Home banner | S | Fewer nag banners, 0 to 1 tap | none | none | VERIFIED for screenshots p0, p3; result banner already fixed on main |
| LF-4 | Typed-entry polish: auto-focus on each reading, IME action equals Enter, one submit button, digits and one decimal separator, range hint beside the field | S | About 2 refocus taps and one button | none | none | VERIFIED for q3 and q4 behaviour |
| LF-5 | Wording pass: plain edge names and labelled diagram, one coaching line, "Optional: check another spot". Keep a short persistent placeholder marker and "determined is not verified" somewhere visible. Read-aloud test with LF-1 | S | Comprehension | LF-1 for validation | none | VERIFIED (jargon on screens); PLAUSIBLE (rewrites help) |
| LF-6 | Persist wizard preamble and in-progress state across Back and rotation; Resume on Home. Duplicate settings only (printer profile, fit mode, clearance) for a second phone, with every reading empty and copying readings impossible | M (S for Duplicate settings) | Second phone about 3 to 4 preamble taps | none | none known | PLAUSIBLE (PhoneWizard uses plain state; STATUS.md notes the loss) |
| LF-7 | Update UI_PLAN.md so step order and dot count match the shipped app | S | Doc accuracy | any restructure | none | VERIFIED (mismatch) |

## Needs owner decision

| Id | Description | Effort | Friction saved | Depends on | Owner decision needed | Evidence |
|---|---|---|---|---|---|---|
| LF-8 | Capture-and-confirm for typed entry with Undo; interrupt only on implausible values with specific buttons. Record as AUTO_ACCEPTED with the policy named, not CONFIRMED_BY_USER | M | About 3 taps | LF-1 results | Whether implicit confirmation is acceptable; honesty versus simplicity | PLAUSIBLE; thresholds are ASSUMED (HYPOTHESIS) |
| LF-9 | Wizard restructure to labelled steps (Phone, Measure, Case) with "Add details". Must not hide the cut-out prerequisite | M to L | Preamble about 6 to about 2 taps (estimate) | LF-1, LF-8, LF-10 | Companion-app decision may move pairing | PLAUSIBLE |
| LF-10 | Size guess and cut-out scale: ask inline when adding a photo, or drop the step. Needs a stated replacement for the plausibility prior (stored as TEMPLATE_DEFAULT / ESTIMATED, never a reading) and rework of the sketch hand-off | M | About 1 tap, up to 3 fields | LF-11 | Whether the online lookup (arcore only) or a bundled size table is wanted; licence tiers | PLAUSIBLE; bundled table licence unchecked |
| E1 | Bump-out for an attached plug under a hard case (ADR-0017): EDGE kind built 2026-12-18 on the owner's choice of the bottom edge; BACK kind, chamfer and supports deferred until a test piece is printed | M | one extra chip and one typed number | LF-11 (sketch step) | the test print (clearance 0.6 mm and pocket height are ASSUMED) | PLAUSIBLE; JVM-tested only, no device run, nothing printed |
| LF-11 | Photo cut-outs: persist sketch, shared-datum placement, standard open cut-out set as PROPOSED/ESTIMATED guesses, editable margins. First confirm the sketch works on a real photo | M to L | Removes a dead-end Back trip | real-photo check | Template priority | PLAUSIBLE; margins from one TPU blog |
| LF-20 | Photo-first design by tapping the outline (ADR-0018, 2026-12-18: Accepted for the box with rounded corners, Proposed for general polygons). Owner decisions of 2026-12-18 (O-1 to O-4): the owner taps the corners and outline on a photo, the app computes what it can, the caliper finishes; any polygon is the goal, the box comes first. Project decisions, not owner statements (P-1 to P-3): detection only an optional helper, AR not a source of size, first step is the box on the existing shell generator (option A). Scale only from confirmed caliper readings: for the box the taps are straightened onto the confirmed length by width, with a tilt check on the raw taps before straightening; export refuses on a missing or unconfirmed reading or a failed check. Build order: F1 ADR and docs (this change), F2 polygon outline from taps (`perception/shape`), F3 generator from a polygon outline (`export`, box path byte-identical), F4 wizard flow "Photograph something" with the needs-a-reading list, persistence and a device check. **F2, F3 and F4 are built** (F4: the flow "Photograph something" with the list, saving in format 1.2 and export refusal; STATUS.md "F4"). The box with rounded corners is the supported path; other outlines are experimental. **F5 is built** (owner decision of 2026-12-19, ADR-0018 O-5: the caliper readings adjust the tapped outline; up to 15 percent disagreement the outline is adjusted instead of the case being refused, above 3 percent with a notice; the limits are ASSUMED; STATUS.md "F5"). Tested with made-up taps on the JVM only; no real object measured, nothing printed | L | fewer typed numbers (unmeasured; the number of taps is also unmeasured) | E1 (merged, #128); a real-photo run in F4 | OQ-44 (keep the photo; default discard) and OQ-21 (templates beyond boxy objects) still pending; what a tapped outline should produce (shell, the object's shape, or both) is not stated; the owner has not ruled on AR or detection | O-1 to O-5 are VERIFIED as a record of what the owner typed; P-1 to P-3 are the ADR's own decisions (AR rests on the failed spike of 2026-12-13, DEMONSTRATED as a failed attempt); that the flow works is a HYPOTHESIS (no code, no real photo, nothing printed, no accuracy claim) |
| LF-12 | Second template reusing the flow (template-driven step list) | L | none for the first user | LF-9, validated phone flow | Template priority (OQ-21); do not pick one | HYPOTHESIS |

## Needs hardware or Exp 20

| Id | Description | Effort | Friction saved | Depends on | Owner decision needed | Evidence |
|---|---|---|---|---|---|---|
| LF-13 | Remember last caliper and auto-reconnect; CompanionDeviceManager spike; inline help if the caliper acts as a keyboard | Spike, then M | Possibly about 4 pairing taps (unmeasured) | the real caliper; the BLE path has never run on a device | Which caliper (HID, GATT, app mode, OQ-17); budget for any adapter | PLAUSIBLE; CDM with Location Services unverified |
| LF-14 | Device-sent reading captured into the focused item, with a distinct haptic and a visual or spoken equivalent. HID readings stay PROPOSED (invariant I-18). Needs a GATT auto-accept policy and a focused-item rule | M | Up to 3 Confirm taps for device readings | LF-13, LF-8 | Same as LF-13 | HYPOTHESIS |
| LF-15 | TalkBack readout announces only on capture and confirm, not on live values; check touch targets and font scale 1.3 | S | Accessibility | device run | none | PLAUSIBLE |
| LF-16 | Test ring / fit coupon (bottom 5 mm plus one cut-out slice) and a per-printer profile with a 0.1 mm step. The profile is user-tuned, not MEASURED, and must not feed uncertainty classes | M to L | Avoids full reprints (no rate claimed); adds a print | slicer check of the STL, Exp 20 | Printer and material owned; whether Exp 20 runs first | PLAUSIBLE; vendor ranges from two TPU-focused blogs, no test data |
| LF-17 | Replace PLACEHOLDER uncertainties and ASSUMED fit constants with measured ones, citing the experiment | L | Honesty | Exp 20 | Hardware and budget | existing plan |

## Later

| Id | Description | Effort | Friction saved | Depends on | Owner decision needed | Evidence |
|---|---|---|---|---|---|---|
| LF-18 | Credit-card reference as an ESTIMATED photo scale source (new vision code) | L | Fewer typed numbers for photo | LF-11 | none known | HYPOTHESIS (Partometer3D seen in search only) |
| LF-19 | Direct Google Play and F-Droid competitor sweep | S | none; positioning | none | none | Done as A4 in `docs/MARKET_STORE_SWEEP.md`; Play pages unreadable, so Play claims are PLAUSIBLE |
| LF-20 | Long-phone exit for the assumed 150 mm caliper range | M | Unblocks long phones | caliper range known | Which caliper | VERIFIED (open question documented) |

## Would supersede, without editing

These are proposals. The existing files stay unchanged.
- UI_PLAN.md stepper description (five-dot stepper and 7-row table) would be superseded by LF-7 and LF-9. A new ADR is needed before contradicting ADR-0016.
- UI_PLAN.md explicit-confirmation flow and the green rule for confirmation would be amended by LF-8, which needs a data-model note on AUTO_ACCEPTED.
- Any BACKLOG item for the rough-size step or the cut-out prerequisite would be superseded by LF-10 and LF-11.
- Any BACKLOG caliper-pairing item would be refined by LF-3 and LF-13. The companion-app decision may override.
- Any BACKLOG result and share item would be superseded by LF-2. The tab and banner part is already done on main (PR #106).
- Exact BACKLOG ids were not matched in this study. The mapping needs a read of docs/BACKLOG.md by the owner or a follow-up.
