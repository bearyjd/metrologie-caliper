# Market and UX study for low-friction measuring (2026-12-17)

Labels follow AGENTS.md: VERIFIED means the primary source was read in this study; PLAUSIBLE means supported by secondary material, search snippets or counts from screenshots and docs that were not run on a device; HYPOTHESIS means an untested idea or target. Numbers in square brackets cite `docs/sources/` entries (see the sources note). Nothing here is an accuracy claim. Uncertainties remain PLACEHOLDER until Exp 20. The phone case is the anchor use case; other templates are secondary. Owner decisions (hardware owned, budget, licence tiers, companion app, template priority) are listed as inputs and not guessed. Several UX findings were checked against the current main (flow polish, PR #106). Where a finding is stale on main, it says so.

## Summary

- PLAUSIBLE: no product was found that combines BLE caliper capture, feature-guided measuring, per-reading provenance and a parametric printable case on a phone. This comes from a limited, search-based sweep and is not proof of absence. Google Play and F-Droid were searched in a follow-up: see [MARKET_STORE_SWEEP.md](MARKET_STORE_SWEEP.md).
- VERIFIED: BLE caliper to phone to CSV is a commodity. Hoffmann HCT [1] and Sylvac Anywhere 2 [2] log numbers, but they do not know which feature a number belongs to and they do not generate parts. The app's value starts after the number arrives.
- VERIFIED: existing case generators take hand-typed numbers. Cuttlephone [3] says to measure with calipers but gives no per-feature guidance.
- PLAUSIBLE: the typed path costs about 16 to 18 phone taps. About 6 are spent before the first measurement, on steps that are optional or skippable. This is a count from screenshots and docs, not timed on a device.
- VERIFIED: the Cut-outs step needs typed length and width. Skipping the optional size guess silently disables the photo feature (p2, p5).
- PLAUSIBLE: with a Bluetooth caliper the phone-tap count is not lower than typing, because pairing and Confirm taps remain. The BLE path has never run on a device.
- The biggest low-friction gains are structural and cheap: fewer, labelled steps; typed entry as capture with Undo; permission asked in context; pinned Share button; resumable wizard. Each must keep raw readings, source and the four value classes intact.
- HYPOTHESIS: the app needs a fit loop (test ring) to replace ASSUMED fit constants. It adds friction for the first user, so it is a later item, gated on printer, material and Exp 20.

## Market landscape

| Product | What it does | Platform and price (as read) | Relevance | Label |
|---|---|---|---|---|
| Cuttlephone Phone Case Customizer [3] | OpenSCAD generator; user edits case type, thickness and phone dimensions in mm; guide says to measure with calipers | Desktop OpenSCAD, git clone or ZIP, needs BOSL2; licence and price not stated on the page | Direct precedent for caliper to OpenSCAD case. High input burden, no guided capture, no record of readings | VERIFIED |
| Hoffmann HCT Mobile App [1] | Live readings from BLE tools, preset or zero, tolerance warnings, CSV export | Free, iOS and Android; GARANT, HOLEX, Mitutoyo, Sylvac, Bowers Group, TESA | BLE capture is commodity; no feature awareness or part generation | VERIFIED |
| Sylvac Anywhere 2 [2] | Remote display, GO/NO GO, history, traceability, CSV | Free; Sylvac Bluetooth instruments, no models listed. The platform cell was ambiguous in the fetched table | Vendor app covers reading capture for Sylvac | VERIFIED for features; PLAUSIBLE for iOS and Android |
| LiDify [4] | Scans a part (LiDAR), the user measures the real part and types the number to rescale | iOS 18+, LiDAR iPhone Pro; Pro USD 7.99/month or USD 59.99/year, free week; developer says about 1 mm typical, a few percent without a physical measurement, "a measurement aid, not a metrology instrument" | Treats the typed caliper reading as scale authority, which matches our stance. Mesh copy, not a parametric case. The page text read "Measure the real part, type the number in, and everything is rescaled to match"; an earlier quote mentioning calipers was not confirmed verbatim | VERIFIED (substance, prices); the longer quote is unconfirmed |
| MyCaseBuilder Photo Tracer [5] | Photo, AI background removal, one typed dimension and depth, QR hand-off to a desktop foam-insert designer | iOS, free; 1.5/5 from 15 ratings; reviewers report QR-step failures; the listing does not say how scale is determined | One typed dimension for scale is the ESTIMATED versus MEASURED question. The two-device hand-off is a pitfall | VERIFIED |
| CaseStudio (MakerWorld crowdfunding) [6] | Paid online generator; "grab a ruler, follow our detailed measuring guide, and input your dimensions" | Search snippets corroborate the quote and USD 29 and USD 49 tiers; the USD 179 tier was not seen; in beta. The page was not fetched (403) | Closest commercial measure-then-generate flow. Ruler precision. "Perfect fit" has no evidence | PLAUSIBLE |
| MakerWorld parametric cases [7] | Free customizers (models 2329228, 478570, 2433039, 2806389) | Pages not fetched (403). A snippet for 2806389 mentions a 0.2 mm default tolerance for rigid filaments. The 0.2 to 0.6 mm offset and the licence restriction in the earlier claim are unverified | Users type dimensions; "fit" is an offset parameter. Check each licence before any reuse | PLAUSIBLE |
| Polycam [8] | Photo and LiDAR scan app | Fetched pricing page: STL export in Basic and above, free plan GLTF only, Pro no longer offered, Basic USD 150/year or USD 30/month. Earlier Pro prices are stale | Scan route to a mesh costs a subscription; no parametric case with cut-outs | PLAUSIBLE (with the corrections) |
| Other BLE caliper apps (EngView mCaliper, iGaging Caliper Voice, an accessible talking-caliper app, DialRead, DIGITAL TOOLS +4) [9] | QC, tolerance, CSV, voice readout | Search results only | None generates parts | PLAUSIBLE |
| Other scan and photo-measure apps (Mini 3D Scanner, ObjectForge, STL model scanner, Partometer3D) [10] | Scan or photo measurement against a reference object | Search results only; all found listings were iOS, which may reflect the search | Reference-object scale (credit card) is an established low-friction scale source, ESTIMATED class | PLAUSIBLE |
| Adjacent box generators and fit tests [11] | Parametric boxes, tolerance and fit test prints | Search summaries only | Ideas to borrow: small fit-test print, per-printer clearance | PLAUSIBLE |
| Done-for-you routes (Fiverr, Instructables, ELEGOO) [12] | Hire a designer or learn CAD | Pages not read | Higher input burden than a guided flow | PLAUSIBLE |

Market size: no report specific to 3D-printed phone cases was found. Analyst figures surfaced in search results were not opened and differ widely, so they are not used as demand evidence [13]. One qualitative snippet suggested low search interest (PLAUSIBLE, not verified). The owner is the first user, so market size should not drive the roadmap.

HYPOTHESIS: the positioning is "guided caliper-to-case with honest provenance, offline, Android, FOSS". A direct sweep of Google Play and F-Droid is needed to test it.

## What users struggle with

All of this is from vendor blogs and one forum thread. None of it is controlled test data.

- VERIFIED (single vendor blog, TPU) [14]: clearances per side are snap fit 0.2 to 0.3 mm, friction fit 0.3 to 0.5 mm, loose 0.6 mm and up. Undershooting on snap fit risks corner splits. A short test ring (the bottom 5 mm) with horizontal expansion adjusted in 0.1 mm steps is the recommended remedy. The author's savings claim is anecdote. The page says "at least six wasted full prints".
- VERIFIED (second vendor blog, general enclosures) [15]: about 0.2 to 0.3 mm per side for a close fit and 0.4 to 0.6 mm per side for an easy slide-in. 0.4 mm per side widens the opening by 0.8 mm. The UI must say per side or total.
- VERIFIED [14][15]: published sizes are "close but not exact", so measure the phone. Locate openings from one shared datum rather than feature by feature. Apply one tested compensation if every opening prints too small.
- VERIFIED (single source, TPU) [14]: leave at least 1 mm above the screen. Raise the camera lip 0.5 to 1 mm. Make the USB-C opening 0.5 to 1 mm larger than nominal. Open cut-outs are simpler than button overlays. A too-tight TPU case can crack at corners. Thin walls around cut-outs crack [15].
- PLAUSIBLE: in one forum thread [16], a user found a printed community case matched in width and depth but was off in height, with the case loose at the bottom and the model about 1.5 to 2 mm shorter than intended. Another found an ABS print snug and hard to remove, and another used double-sided tape on a loose case. The fetch tool returned a summary, not the raw page. Claims about a fingerprint cut-out, the source not being shared, and a "shorten at the top" suggestion were not confirmed and are excluded. One thread is weak evidence of a pattern: a single-axis length error plus no editable source.
- VERIFIED for most items [17][18]: caliper technique errors are inconsistent measuring force and tilt, jaws not perpendicular, temperature mismatch (about 20 C), a curved reference face, and zero offset. Taking the maximum of several readings is suggested when results run small. Hackaday commenters report cheap calipers needing re-zeroing and being "way, way off". These are anecdotes. A claim that calipers lack a constant-force device and a claim about jaw-tip error were not supported by the fetched pages and are excluded. HYPOTHESIS: a phone's rounded edges and soft surfaces make jaw placement matter more.
- HYPOTHESIS: a second-hand note that a SketchUp case needed four iterations [19] is not evidence of a typical count.

## UX friction inventory of the current flow

Counts come from screenshots and docs, not a timed device run. Screenshot ids: p0 Home, p1 Which phone, p2 size step, p3 caliper step, p4 Cut-outs, p5 first measure screen, q1 to q8 measuring, r5 result. Earlier audit text offset some ids by one. The ids here follow the verifier. Items marked "stale on main" were fixed by flow-polish PR #106 after the screenshots.

| # | Finding | Evidence | Count | Label |
|---|---|---|---|---|
| 1 | Typed happy path: Start, Next, Skip (size), "I'll type the numbers", Skip (cut-outs), final wizard step = 6 taps before measuring. Each reading costs focus (observed on readings 2 and 3 only), Enter, Confirm. Then See your case, Share STL, share target. About 16 to 18 taps plus 13 keystrokes for the demo values. The final wizard step is not in any screenshot. Export took about 49 s once on a Pixel 8 Pro debug build | p0 to p5, q3, q4, STATUS.md | about 17 taps, 6 in the preamble | PLAUSIBLE |
| 2 | Caliper path: about 16 phone taps plus 3 physical presses. Includes Allow Bluetooth plus at least one system dialog, pick caliper, Connect, 3 Confirm taps. Never run on a device | p3, UI_PLAN, STATUS.md | about 16 | PLAUSIBLE |
| 3 | Typed fields: name (1, optional), rough size L/W/T (3, optional), then 3 readings. The same dimensions can be asked twice. Skipping size disables photo cut-outs; the screen says "Enter length and width on the previous step to use a photo" | p2, p4 | 4 offered, 0 required | VERIFIED |
| 4 | Typed reading goes field, Enter, then a Confirm card with Confirm / Correct / Retake / Assign to item and a placeholder-uncertainty line. Undo already exists. In q2 the warning ("very unlikely for this item") sat beside a green Confirm. Stale on main: PR #106 removed the repeated card title and changed the cause of that warning | q2, q5, q7, STATUS.md | 1 extra tap per reading | VERIFIED for the q2 build; partly fixed on main |
| 5 | Jargon: "datum edge B", "outside jaws", "Assign to item", "Determined is not verified", permanent amber placeholder line, "PLACEHOLDER", "OpenSCAD". The owner called earlier builds "this is so confusing". No non-owner test exists | q1 to q8, p4, PROBLEM.md | n/a | VERIFIED |
| 6 | Wizard: 5 dots in the pre-steps, 6 on the measure screens, no labels, generic buttons (Next, Skip, Connect), top Cancel plus bottom Back, Back from measuring goes to the Library. The UI_PLAN and the app disagree on step order. UI_PLAN has a five-dot stepper plus a 7-row table, not a "7-step stepper" | p1 to p5, q1, UI_PLAN, STATUS.md | n/a | VERIFIED |
| 7 | Bluetooth banner on Home and the caliper step. Stale on main for the result screen. The Home banner still conflicts with asking in context | p0, p3, r5, STATUS.md | n/a | VERIFIED (screenshots); result banner fixed |
| 8 | Result screen (r5): wrong nav tab, Share buttons clipped under the nav bar, long caveat (about 7 lines), banners above the title. Tab and banner fixed on main. Clipped Share is not recorded as fixed | r5, STATUS.md | n/a | VERIFIED for r5 build; stale in part |
| 9 | Typed entry: numeric keyboard shows "-" and ","; both the Enter button and the keyboard Done key are visible; the field is unfocused on readings 2 and 3. Whether a comma decimal or negative is rejected was not checked | q1, q3, q4 | 2 refocus taps | VERIFIED |
| 10 | Accessibility: primary and Enter buttons look about 54 to 56 dp (estimate from pixels). Text-only controls have unknown touch targets. "Thickness mm" wraps in p2. A live-region readout could flood TalkBack if it updates continuously. None tested with TalkBack or font scale | p0, p2, q1 to q8, UI_PLAN | n/a | PLAUSIBLE |
| 11 | Pairing: the app lists calipers from its own scan, needs the permission first, and sends keyboard-style calipers to Android settings. CompanionDeviceManager offers a system chooser without ACCESS_FINE_LOCATION, but it needs Location Services on [20]. Untested with the target calipers | p3, STATUS.md | about 4 taps pairing | PLAUSIBLE |
| 12 | Recovery: Undo after capture, Back and Cancel, Cancel on generation. Gaps: photo sketch lost on Back or rotation, long phone beyond the assumed 150 mm range has no exit, and no time estimate beyond a percentage (plausible, not screenshotted). The "Double-check Width" card says "This is an extra reading", so it already signals optional | q2, q8, STATUS.md | n/a | VERIFIED (mostly) |
| 13 | Keep: one primary button pinned per wizard step, live versus confirmed readout with colour plus glyph plus words, typed fallback always visible, "See your case" only when sizes are determined, progress with Cancel, location-free permission wording, 3D preview, named Undo | p1 to p5, q1 to q8, r5 | n/a | VERIFIED |

Guidance used (all fetched 2026-12-17): NN/g on forms (eliminate, defer, infer) [21], confirmation dialogs (not for routine actions, provide undo) [22], user mistakes (constraints, validation) [23], progressive disclosure [24], wizards (label steps, save and resume, not gracefully interruptible) [25]; Android on in-context permissions [26], text-field input options [27], touch targets [28], Compose semantics and live regions [29], haptics principles [30], companion pairing [20]. These are general guidance, not evidence about this app's users.

## Low-friction proposals ranked

Ranking is (friction saved) / (effort). Effort was adjusted after the challenge pass. Savings are estimates from the counts above, not measurements. The "Honesty risk" column names the risk to measurement honesty. Targets such as 8 phone taps are HYPOTHESES.

| Rank | Proposal | Friction saved | Effort | Honesty risk | Label |
|---|---|---|---|---|---|
| 1 | Result screen: pin one Share STL button, secondary menu for OpenSCAD, keep a visible one-line "never printed / PLACEHOLDER" caveat with a Why expander, PLACEHOLDER marker in the file name, progress only (no time promise: one 49 s debug run) | Share without scrolling | S | Low. Do not shorten away the "never printed" statement. No "perfect fit" language | PLAUSIBLE |
| 2 | Permission in context: Bluetooth ask only in the caliper step and pairing sheet; quiet "No caliper connected" pill elsewhere; remember the last caliper | Removes banners from Home (result already fixed); about 1 to 2 taps for returning users | S to M | Low. Reconnect must never bind a reading to the wrong item | PLAUSIBLE |
| 3 | Typed-entry polish: auto-focus on each reading, IME action equals Enter, drop one submit button, digits and one decimal separator, range hint beside the field | About 2 refocus taps and one button | S | Low. The range hint is a prior, ESTIMATED, never a reading | PLAUSIBLE |
| 4 | Wording pass: plain edge names with a labelled diagram, one coaching line (zero first, square the jaws, seat deep, light force), "Optional: check another spot", keep a short persistent placeholder marker on the measure screen | Comprehension, no taps | S | Medium. Must not drop "determined is not verified" or imply accuracy. Needs a read-aloud test | PLAUSIBLE |
| 5 | Capture-and-confirm for typed entry with Undo; interrupt only on implausible values ("Use 155.48 anyway" / "Retype") | About 3 taps | M | Medium to high. Record implicit confirmation as AUTO_ACCEPTED with the policy named, not CONFIRMED_BY_USER, otherwise "confirmed by user" becomes false. Outlier thresholds are ASSUMED. The affected screens were only JVM-tested, not device-verified | PLAUSIBLE |
| 6 | Persist wizard and in-progress state across Back and rotation; Resume on Home; "Duplicate settings for another phone" (printer profile, fit mode, clearance) with every reading empty. Drop the idea of reusing another phone's lengths as priors | Second phone about 3 to 4 preamble taps | M (S for Duplicate settings) | Low if readings are never copied | PLAUSIBLE |
| 7 | Wizard restructure to labelled steps (Phone, Measure, Case) with optional work behind "Add details" | Preamble from about 6 taps to about 2 (estimate) | M to L | Low, but hiding cut-outs re-creates the prerequisite trap. Risk of churn right after four merges not yet run on a device | PLAUSIBLE |
| 8 | Size guess and cut-out scale: drop the rough-size step or ask inline when adding a photo | About 1 tap, up to 3 fields | M (not S): the sketch scale comes from typed length and width, so taking it from the first confirmed reading moves the sketch after measuring and needs hand-off rework. The planner's outlier check also uses the typed prior, so a replacement is needed | Low if the prior stays ESTIMATED / template default | PLAUSIBLE |
| 9 | Photo cut-outs: persist the sketch, shared-datum placement, standard open cut-out set as PROPOSED/ESTIMATED guesses, editable margins | Removes a dead-end Back trip | M to L | Medium to high. Photo positions are ESTIMATED. The sketch has never been confirmed on a real photo. Margins come from one TPU blog. A credit-card scale reference needs new vision code | PLAUSIBLE |
| 10 | Caliper capture on button press, CompanionDeviceManager spike | Possibly about 4 pairing taps and 3 Confirm taps | Hardware-gated spike | High. HID readings must stay PROPOSED with COARSE timing (invariant I-18), so they cannot be auto-accepted. A GATT auto-accept policy and a focused-item rule must be stated. CDM with Location Services is unverified | HYPOTHESIS |
| 11 | Test ring / fit coupon with a per-printer profile | Avoids full reprints (no rate claimed). Adds 1 tap plus a print | M to L | Medium. A tight / just right / loose answer is a user-tuned constant, not MEASURED. It must not feed uncertainty classes before Exp 20. The mesh pipeline has never been opened in a slicer | PLAUSIBLE |
| 12 | Second template reusing the flow | None for the first user | L | Needs template priority. Phone-specific wording must not leak | HYPOTHESIS |

## Think-aloud test plan

HYPOTHESIS (method not sourced from a read document; standard practice). Three non-owner participants, one scenario, typed entry first on the Pixel 8 Pro debug build. See the separate script for tasks, metrics and the consent note. Three participants reveal usability problems but give no rates. Baselines (about 17 typed taps, about 49 s export) are single counts from a debug build and are reference points only. The caliper session waits for owner hardware. Do not report fit or accuracy: no print is involved.

## Recommendations

1. Do the small, honesty-neutral fixes first: pinned Share button, in-context Bluetooth permission, typed-entry focus and keyboard polish, wording pass. (PLAUSIBLE)
2. Run the 3-participant think-aloud test before restructuring the wizard, so the redesign targets observed confusion and not only screenshot counts. Fix the top three issues, then rerun. (HYPOTHESIS)
3. Make resume and persisted wizard state a priority. It is a real gap and has no honesty cost. (PLAUSIBLE)
4. Treat capture-and-confirm merging as a data-model decision: use AUTO_ACCEPTED with a named policy, keep Undo, keep a persistent short placeholder marker. Get the owner's view first. (PLAUSIBLE)
5. Do not reorder cut-outs or drop the size step until the sketch hand-off is redesigned and a real photo has been tried. (PLAUSIBLE)
6. Hold caliper capture, CompanionDeviceManager and the fit coupon until Thursday-class hardware, a known caliper mode (HID or app mode) and Exp 20. (HYPOTHESIS)
7. Update UI_PLAN.md to match the shipped step order when any restructure is agreed. Do not edit it in this study.
8. Use vendor clearances only as labelled placeholder defaults, shown per side versus total. (VERIFIED as vendor numbers)

## Open questions / unverified

Owner inputs, not guessed:
- Which caliper and other hardware the owner has (HID versus vendor GATT versus app mode, OQ-17), printer and material, purchase budget.
- Whether a companion app is wanted. It may change where pairing lives.
- Template priority (OQ-21), and whether the online lookup (arcore flavour only) is wanted.
- How the owner weighs honesty labelling against simplicity, including whether implicit confirmation is acceptable.
- Participants and equipment for the think-aloud sessions.

Unverified:
- No Android competitor check: Google Play and F-Droid were not searched.
- MakerWorld pages, CaseStudio (USD 179 tier, fit evidence), mCaliper and the other search-only apps were not fetched. The 0.2 to 0.6 mm figure and the licence restrictions are unverified.
- Market-size figures were not opened. Polycam prices are stale as first reported.
- The HID-keyboard caliper claim comes from one forum post.
- Whether CompanionDeviceManager works with the target calipers and Location Services.
- Whether the confirm haptic uses predefined constants and how it feels (never run on a device).
- Tap counts: the final wizard step was not screenshotted, reading 1 focus behaviour is not established, nothing was timed. Release-build export speed is unknown.
- TalkBack, font scale 1.3 and touch targets of text-only controls were not tested.
- Whether comma decimals or negative numbers are rejected in the reading field.
- Which build r5 came from, and whether the clipped Share buttons are fixed on main.
- Unconfirmed forum details (fingerprint cut-out, unshared source, "shorten at the top") and the Abbe/jaw-tip and constant-force claims are excluded from conclusions.
