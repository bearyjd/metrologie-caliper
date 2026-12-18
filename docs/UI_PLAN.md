# UI overhaul plan: one easy path to a phone case (2026-12-14)

Labels per AGENTS.md. VERIFIED = read in the repo or the xr3d README today. The plan text below (sections 1, 2 and 5) was written before building and is kept as the design intent; **section "As built" right after the progress table is what is on `main` and wins where they differ** (LF-7, 2026-12-17).

## Progress (2026-12-17)

| PR | State |
|---|---|
| 1 Design system v2 | merged (#61) |
| 2 Home + three-tab shell | merged (#62) |
| 4 Phone case wizard | merged (#63) |
| 5 Measure screen | typed entry always visible, Details toggle (#64); big readout (5b, merged #90): live value in grey `ReadoutDisplay`, a capture seen waiting for confirmation shows green with a check glyph, spoken as "confirmed", once it is confirmed, until the next reading; not kept across tab switches or recreation; haptic CONFIRM already existed. The big readout and confirmation display were never run on a device (UNVERIFIED). Fix after the first on-device walkthrough (build 7b45519): the planner dropped a technique whose size prior exceeded the 150 mm default caliper range, so a typed phone length of about 150 mm or more was never asked (cause VERIFIED by a failing-then-passing planner test; a size known only as a prior no longer removes its reading, the range rule applies once the size is determined). The measure screen now ends in a next-step card (`NextStep`, JVM-tested): all dimensions determined and exportable gives a primary **See your case** button that makes the case files and opens the result screen; otherwise it names what is missing and offers the next measurement. Keyboard fix: on a Pixel 8 Pro the soft keyboard covered the typed-reading field and Enter button (edge-to-edge ignores adjustResize); the guided screen now applies `imePadding` and brings the entry row into view on focus. DEMONSTRATED once by hand on the Pixel 8 Pro attached to host tower, build 2f78d6c: field and Enter button visible above the numeric keyboard with a typed value. Observation only, no screenshot or log kept in the repo, no automated UI test (none exists for this screen); nothing else on the screen was checked. The phone wizard dialog already used `imePadding`; the project dialogs (AlertDialog) were not re-checked on the device. The rest of the screen (including the next-step card) was NOT run on a device; a phone longer than the real caliper still cannot be measured (OQ: caliper range) |
| 8 Phone-case STL on device | merged earlier (#60). Generation is now off the main thread with progress and Cancel on the next-step card (PR export-perf; see STATUS.md for the device timings, debug build only, still tens of seconds there). A2: the STL is now about 5 MB instead of 41 MB (flat regions merged; JVM numbers in STATUS.md, not measured on a device). B1: the progress card now names three stages (Making your case, Simplifying the surface, Saving your case) and never shows 100% while work goes on; simplification has a 12 s budget (a cut-short run is named in the STL header) and measured about 40 s before to about 12 to 14 s after on the device, but that is an estimate from totals and the device run may have been truncated by the budget (HYPOTHESIS, budgetHit not recorded there; the 5 MB figure is JVM only); on a Pixel 8 Pro debug build the whole run is still 36 to 45 s, above the 30 s hope (STATUS.md). C1: the result-screen preview now clusters per face class, so flat faces stay flat (0.937 of preview area within 2 degrees of an axis for budget-truncated cases, JVM; Pixel 8 Pro screenshots: flat floor, smooth walls, thin gaps and specks at the rim remain); drawing was about 4 fps while dragging in the debug build and about 10 fps in the profile build. C2: one `drawVertices` call per frame; profile build median frame time 97 to 101 ms before, 8 ms after (3 runs each, Pixel 8 Pro, not a true release; STATUS.md) |
| 5c Measure continues the wizard | no tab bar while measuring; header with Back and the wizard dots (step 6) when started from the wizard, plain Back otherwise; Library tab is not selected-by-surprise (the tab bar is simply hidden); names Length / Width / Thickness for every block-template project (display only; no phone-case marker is stored); green confirmed readout also for typed readings newly confirmed this session; diagram height label no longer clipped; no Connect button after "I'll type the numbers". Logic JVM-tested; screens UNVERIFIED on a device (this PR) |
| Flow polish after the second walkthrough | five fixes (no false "very unlikely" above the default range without a prior, bounded at an ASSUMED 4 x range; result screen tab; Bluetooth banner on Home/Settings/Instruments only, demo bar off the result screen; duplicate "Confirm reading"; capitalised labels). Logic JVM-tested; screens UNVERIFIED on a device (this PR) |
| LF-3 Bluetooth permission in context | banner removed from Home and Settings; asked only in the wizard caliper step, the pairing sheet and Instruments; last-paired id not stored (no storage). Logic JVM-tested; screens UNVERIFIED on a device |
| LF-6 Wizard draft and Resume | wizard step and entries persisted in a saved `WizardDraft` (Back, rotation, process death); Cancel clears it; Home shows Continue cards for a draft and the open project; photo sketch and chosen caliper not kept (resume clamps to the photo step; Start asks before replacing a draft; Cancel-clears and Back-keeps are Compose wiring, checked on a device only, not by JVM tests); Duplicate settings skipped (no such settings exist). Logic JVM-tested; screens UNVERIFIED on a device |
| LF-4 Typed-entry polish | auto-focus on a newly asked item (not under a confirm card), IME Done = Enter, digits and one separator ('.' or ',', raw text kept). No prior-range hint (removed: it would show template defaults and anchor, GUIDED 7.3). Rules JVM-tested; on-device behaviour UNVERIFIED |
| A4 Store sweep (docs only) | `docs/MARKET_STORE_SWEEP.md`: no screen change. Finding for the UI: the free Hoffmann app (VERIFIED) and Mitutoyo apps (PLAUSIBLE, search snippets only) appear to cover plain readout, so the wizard's value is feature-guided capture and provenance. Play pages were not readable, so store claims are PLAUSIBLE | none (docs) |
| LF-5 Wording pass | plain edge names (diagram letters B and C on a plate), one coaching line, "Optional: check another spot" with a visible "Skip this check" (records a waiver), "Not named yet" instead of a bare "Phone". Display mapping only; JVM-tested, on-device layout UNVERIFIED; whether non-owners understand it is untested (LF-1) |
| 6 Caliper step (wizard step 2) | nearby calipers list from the existing instrument state (re-read every 2 s while the step is showing and the app is started, so the scan starts once the permission is held; Search again; Connect), skipped when a caliper is connected, "I'll type the numbers" link; BLE permission prompt reused (neverForLocation, no location). Logic unit-tested; the composable and a real BLE scan are UNVERIFIED on a device. Caliper pill on Home and the pairing bottom sheet (same list and connect rules, PR pill-sheet) are built, logic unit-tested, not run on a device. Not done: screenshots  (merged #91) |
| 7, 7b, 9, 10 | built and merged (7 #92, 7b #93, 9 #95, 10 #96); not run on a device (details in the PR table below) |
| 11, 12 | not started |
| 3 Library cards (restyle only) | project cards (title, template, human date, open/status), per-card overflow (open/continue, share, close, rename, delete), top-bar overflow (Phone case, Other part, Import package); no wrapped chips; Home Recent shows a human date via `WallTimeFormat` (JVM-tested with an injected clock). Looked at on a Pixel 8 Pro debug build (Home and Library with one demo project); menus, rename/delete/share/import flows not re-exercised on a device. Thumbnails still FUTURE (PR 9) |
| LF-7 Plan matches the shipped app | docs only: the "As built" section below, a note on ADR-0016, STATUS.md; the on-device record of 2026-12-16/17 is in "On-device runs" below. No code changed |
| A1 Close wizard returns to origin | closing the phone wizard (Back, outside tap, Cancel) returns to Home when it was opened from Home (Start, Resume), and stays on Library when opened from Library; draft persistence unchanged. Rule `phoneWizardCloseDest` JVM-tested; the Compose wiring is checked on a device only (UNVERIFIED unless noted in STATUS) |

Decision record: [ADR-0016](adr/0016-wizard-and-three-tab-ia.md). Status overview: [STATUS.md](STATUS.md).
| D1 Release build type with R8 | this PR: `release` build type (R8, resource shrinking, unsigned in the repo, no keep rules needed); run end to end on a Pixel 8 Pro with the debug key signed locally: flow, preview drag (median 8 to 9 ms), Share STL sheet, Why, More, Resume all worked, no crash in logcat (DEMONSTRATED, one flow run, 3 drag runs; STATUS.md). The real release signing key and distribution are owner decisions, not made here |

## As built (VERIFIED by reading `main` at af6279f: `AppRoot.kt`, `PairingLogic.kt`, `PhoneWizard.kt`, `HomeScreens.kt`, `ProjectsScreen.kt`, `ExportScreen.kt`)

Where this differs from sections 1, 2 and 5 below, this section is the current state. Decision record unchanged: [ADR-0016](adr/0016-wizard-and-three-tab-ia.md) is not contradicted (it fixes three tabs, one question per screen, step dots, one primary button, and says nothing about step count); its note of 2026-12-17 points here.

- **Tabs.** Three: Home, Library, Settings (`Dest.tab`). The bar (a rail on wide screens) is shown on every screen except the measure screen (`Dest.GUIDED`). The result screen keeps the Library tab highlighted. Tools (Camera, Instruments, Export) are reached from Settings and highlight Settings. The wizard is a full-screen dialog over the shell. Back from the measure screen goes to the Library, from the result screen to the Export screen, from anything else to Home.
- **Wizard: five steps, and a sixth dot.** Order in code (`STEP_*`): 1 name ("Which phone?" with the ask-my-app and, in `arcore` only, key lookup), 2 size (length, width, thickness typed as a guess, USER_ASSUMPTION priors; button reads **Skip** when all three are empty), 3 caliper (nearby list, skipped going forward and back when a length-source caliper is already connected, "I'll type the numbers"), 4 cut-outs photo (button **Skip**, **Done** once an outline exists; the sketch is dropped on Back), 5 "Start measuring" (name and size summary; creates the project). The dot row shows **five** dots in the wizard dialog. Measuring is then **not** wizard steps 3-5 as planned: it is the existing measure screen with a Back header showing **six** dots (the sixth, filled, is Measure) when it came from the wizard. Cancel (top left) clears the draft; system Back or an outside tap keeps it.
- **Draft.** Step and typed entries are kept in `WizardDraft` (LF-6); Home shows a Resume card for the draft or the open project (`ResumeCard`).
- **Measure step.** One dimension at a time. A typed-reading field is always visible (auto-focus on a newly asked item, IME Done = Enter, `imePadding`); with a caliper the live value shows in grey in `ReadoutDisplay` and a confirmed capture shows green with a check glyph (rule G1). Names are Length / Width / Thickness (display only). Jaw help, "why" and Undo sit behind Details. The screen ends in the `NextStep` card: **See your case** when everything is determined and exportable, otherwise what is missing. The planned "Use 152.34 mm" button and slide-to-next animation were not built (HYPOTHESIS that they are wanted; not decided).
- **Result screen.** `CaseResultScreen`, opened by **See your case** (or from the Export screen): scrolling preview, pinned **Share STL** and a one-line caveat with a Why expander; Share OpenSCAD and the provenance bundle under More. Shared copies of a PLACEHOLDER bundle are named `..._PLACEHOLDER.stl|scad`. It shows no provenance chips or editable wall/clearance as planned in section 2 (not built).
- **Pairing.** A caliper pill on Home (connected with name / connecting / no caliper) opens a bottom sheet that reuses the wizard caliper step and its connect rules. The Bluetooth permission is asked in context only (LF-3), not by a banner.
- **Library.** Project cards (title, template, human date, status) with a per-card overflow (Continue guided, Share and Close for the open project, Open for the others; Rename and Delete for every card) and a top-bar overflow (new phone case, other template, Import). Thumbnails are not built (template pictogram plan stays FUTURE).
- **Not built.** Section 5 PRs 11 (model list, arcore) and 12 (delete dead screens) are not started.

## On-device runs (DEMONSTRATED by hand, observation only; no screenshots or logs kept in the repo)

On a Pixel 8 Pro attached to host tower, debug builds, 2026-12-16 and 2026-12-17: the flow ran end to end with **typed** readings (wizard, measure, See your case, result screen). Case generation took about 25 s on the latest run (earlier runs: about 5 min, 132 s, 49 s as recorded in STATUS.md; debug build, so a release speed is a HYPOTHESIS). **No case was printed** and **no caliper was captured or paired**: every reading was typed, every uncertainty is still `PLACEHOLDER`, and no accuracy claim follows. The BLE scan, the pairing sheet with a real caliper, the green confirmed readout from a real capture and the photo sketch on a real photo remain UNVERIFIED.

## 1. Information architecture

Before the overhaul (VERIFIED then, `AppRoot.kt`; now replaced, see "As built"): five tabs (Projects, Guided, Camera, Instruments, Export) with status glyphs as icons, and the phone-case flow is a stack of `AlertDialog`s (nine across `feature/projects`). `ProjectsScreen.kt` alone has 23 button/chip call sites.

Proposed: **three** destinations, hidden while a wizard is open.

| Tab | Holds |
|---|---|
| **Home** | Large title, one hero card "Make a phone case", a "Continue" card for the open project, a caliper status pill |
| **Library** | Project cards with thumbnail, name, status. Overflow menu: rename, share, delete. "Import" and "Other part (template)" in the top-bar menu |
| **Settings** | Caliper (pairing, today's Instruments screen), AI assist, Tools (board verification, viewfinder, raw BLE log, demo mode), accessibility (high contrast, spoken feedback), About/licences |

Guided and Export stop being tabs: they are steps inside a project. Pairing is also a bottom sheet from the caliper pill. Share profile, rename, API key, per-upload consent and "why this reading" become bottom sheets.

## 2. Phone-case wizard

**Plan, superseded by "As built" above** (shipped: five wizard dots Phone, Size, Caliper, Cut-outs, Start, then a sixth dot on the measure screen). Full screen, five-dot stepper (Phone, Caliper, Measure, Cut-outs, Case), one filled button pinned at the bottom. System back goes one step back and keeps data; from step 1 it returns Home and keeps the draft.

| # | Title | Shown | The button | Back |
|---|---|---|---|---|
| 1 | Which phone? | Name field. Text link "Fill in the sizes for me" opens a sheet: Type them / Ask my chat app / Look up with my key (arcore flavour only, ADR-0014) | **Next** | Home |
| 2 | Connect your caliper | Nearby calipers, one row each. Skipped when already connected. Text link "I'll type the numbers" | **Connect** | 1 |
| 3-5 | Length / Width / Thickness | Pictogram of where the jaws go, a huge live readout, "Press the red button on the caliper" | **Use 152.34 mm** (same as the red button) | previous reading |
| 6 | Cut-outs (optional) | Photo with fitted outline; segmented Camera / Button / Port / Speaker; drag to draw | **Done**; "Skip" in the top bar | 5 |
| 7 | Your case | Rotatable preview, L x W x T with provenance chips, wall and clearance, placeholder-uncertainty line | **Share STL**; overflow: OpenSCAD, full bundle | 6 |

Measure screen feel: the readout tracks the caliper live in grey (not yet a capture); the red button or the on-screen button gives a haptic tick, the number turns confirmed-green with its check glyph, and the screen slides to the next reading. With no caliper the readout is a numeric field with the keyboard open and the button reads **Next**. Jaw mode, "why", resolution/uncertainty and Undo sit behind one "Details" sheet; a jaw mismatch or conflict still surfaces inline. The capture/confirm rules of the session are untouched; if the session requires a separate confirm, the button label changes to **Confirm** in place rather than opening a dialog.

## 3. Design system (`ui/design`)

- **Colour.** Dynamic colour stays off (VERIFIED off today): wallpaper greens would collide with rule G1 (green only for confirmed). Light and dark neutral surfaces, **one** indigo accent for primary actions; Okabe-Ito tones stay for status only. Exact hex chosen in PR 1 by a contrast test, not here.
- **Type.** No `Typography` is set today (VERIFIED: `MaterialTheme(colorScheme = ...)` only). Add: large title 34, title 22, body 16, label 14, readout 64 with tabular figures. System font, nothing bundled.
- **Tokens.** Spacing 4/8/16/24/32; radius 12 (fields), 20 (cards), 28 (sheets); pill buttons 56 dp high.
- **Components.** `LargeTitleScaffold`, `HeroCard`, `ProjectCard`, `PrimaryButton`, `WizardScaffold` + `StepDots`, `ReadoutDisplay`, `ChoiceSheet`, `SegmentedChoice`, `SettingsRow`, `CaliperPill`, `MeshPreview`. Keep `StatusChip`, `ProvenanceChip`, `DimensionDiagram`, `GlyphIcon`.
- **Motion.** Shared-axis slide between steps, 200-300 ms, predictive back; honours "remove animations".
- **Export labels (A5).** `quantity` in `readings.csv`/`.json` is LENGTH or ANGLE only (a deliberate model choice); the `feature` column names which dimension (the template parameter label: length, width, height, ...) each reading is for.
- **Accessibility.** 48 dp minimum targets (56 dp primary); 4.5:1 text, 3:1 graphics, asserted in a JVM test; TalkBack label on every icon, readout announces value and unit as a polite live region only on capture and confirm, never the streaming live value (A3, `ReadoutPhase`; TalkBack and font scale 1.3 not yet run on a device); glyph plus colour always; high-contrast mode kept.
- **Delete.** Five-tab bar and glyph nav icons; all nine dialogs; the three-button project header; per-row "Open" buttons (the card is the target); the export checkbox matrix (moves to "Full bundle" sheet); always-visible jaw/help/why toggles; the mode strip and completeness text (move to Details). **Not deleted:** the placeholder-uncertainty notice (ADR-0001) shrinks to one line; provenance stays on the result.

## 4. From xr3d (README only, VERIFIED read; Apache-2.0)

Take: Home with a guided "First Print"-style shortcut that can be replayed from Settings; project library with thumbnails; viewer with camera presets (Front/Back/Side/Iso), grid and bounding box; "Settings -> AI model providers" with **Connect and load models** then pick a model returned for the key; "each feature asks before sending"; STL export Binary/ASCII from the viewer.

Leave out: printers, Printer Hub, slicing, print monitor, resin, metal, FEM, thermal, AR preview, server pairing, text-to-CAD, image-to-3D, ads.

Constraints: the provider screen exists only in the `arcore` flavour (ADR-0014); `foss` shows only "Ask my chat app". Add a NOTICE line and `docs/sources/` entry (accessed 2026-12-14); no code was or can be copied.

## 5. PRs (restyle and logic never mixed)

| # | PR | Check |
|---|---|---|
| 0 | ADR-0016 (IA, wizard, supersedes the tab layout) + this plan + source record + NOTICE line | review |
| 1 | Design system: scheme, typography, tokens, components above with previews; screenshot tooling | contrast test; preview per component, light/dark/high-contrast/font 1.3 |
| 2 | Home + three-tab shell; old screens reachable under Settings -> Tools | screenshots; nav state test |
| 3 | Library cards and sheets (restyle only) | screenshots; existing tests green |
| 4 | Wizard shell + step 1, sheets replace `PhoneCaseDialog`, key and consent dialogs | step-reducer test; screenshots |
| 5 | Measure screen (`ReadoutDisplay`), Details sheet; existing test tags kept | `GuidedPreview` screenshots; guided tests green |
| 6 | Caliper step + pill + pairing sheet | screenshots with fake instruments |
| 7 | Cut-outs as a full-screen step (**built, merged**: the photo sketch is inline in the wizard step, no dialog; pinned button Skip, then Done once an outline is found; NOT run on a device, no screenshot yet) | existing reducer tests; screenshot |
| 7b | Save the sketch into the project (**built, merged**: session event `SaveSketch` and read-back only; the wizard does not call it yet, because the project does not exist until the last step; NOT run on a device) | `SketchSaveTest` |
| 7c | Wire the sketch (**built**: the wizard keeps the sketch from step 4 and, after the project is created, sends `SaveSketch`; the session export passes the saved sketch to the case files; a sketch that does not fit the measured block is left out of the case files with a warning (the rest still exports); the sketch's mm scale comes from the typed length/width (ASSUMED), not the caliper; a failed save keeps the user on the Projects screen with the message; the sketch stays PROPOSED, ESTIMATED, no uncertainty; NOT run on a device; a sketch is dropped if you go back from step 4 or the screen is recreated; hand-off rule tested in `SketchHandOffTest`) | `SketchExportTest` (JVM, sketch -> session -> OpenSCAD/STL, refusal), `CaseSketchOfTest` |
| 8 | Logic: phone-case mesh, so STL exists | golden STL, watertight check |
| 9 | Logic: `MeshPreview` projection and presets (pure Kotlin, Compose Canvas) (**built, merged**: `MeshProjection` in `geometry`, `MeshPreview` in `ui:design`, shown on the Export screen until the result screen of PR 10 exists; NOT run on a device, performance on a real case mesh unmeasured) | projection unit test (`MeshProjectionTest`), STL read-back test |
| 10 | Result screen, Share STL / OpenSCAD (**built, merged**: a result card at the top of the Export screen once a bundle has a `*_phone_case.stl` or `.scad`: 3D preview, Share STL / Share OpenSCAD, the never-printed / assumed-fit / PLACEHOLDER caveat always beside the buttons; **LF-2 layout: preview scrolls; Share STL, a one-line caveat with a Why expander and a More menu (OpenSCAD, full bundle) are pinned at the bottom; shared geometry copies carry `_PLACEHOLDER` in the file name; not run on a device**; **now a separate navigated screen** (`Dest.RESULT`, `CaseResultScreen`): opened automatically after each export run from the Export tab that produces the case files (including a repeat with the same id), or from a button on the Export tab; Back returns to Export. Shared files are STL/SCAD (no photo), so there is no EXIF to strip; not reached directly from the wizard because export needs measurements first; NOT run on a device, no screenshot) | screenshots; `ExportLogicTest` (file pick only) |
| 11 | Logic, arcore only: list models for the key + Settings screen | wire test with canned JSON; foss manifest still has no INTERNET |
| 12 | Delete dead screens and strings | `check` green, lint unused resources |

## 6. Risks and unverified

- No screenshot-test library is in the version catalog (VERIFIED). Which one works with AGP 9.2.0 is UNVERIFIED; fallback is previews plus semantics tests.
- Whether Compose BOM 2026.12.00 ships stable Material 3 Expressive APIs was not checked; the plan uses only plain Material 3. HYPOTHESIS that this already looks modern enough.
- No 3D renderer exists in the repo (VERIFIED by search), and the phone case is OpenSCAD-only today; `Stl` and `PartGeometry.mesh` exist for templates. A Canvas software preview being smooth for a case mesh is PLAUSIBLE, unmeasured.
- Model-listing endpoints for the three providers were not read; `Providers.kt` has only a default model per provider (VERIFIED).
- Whether one tap can both capture and confirm without changing session rules was not checked.
- Caliper range against phone length (PHONE_CASE_PLAN risk) is still open; step 3 needs a "too long for my caliper" path.
- xr3d's actual screens were not seen: only its README. Nothing was run on a device; "slick" is the owner's judgement on the PR 2 screenshots.
- Thumbnails in Library depend on PR 9; until then a template pictogram. FUTURE.
