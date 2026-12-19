# ADR-0017: Bump-out for an attached plug under a hard case

Date: 2026-12-18. Related: ADR-0015 (photo-sketched case features), ADR-0001 (PLACEHOLDER uncertainty), DATA_MODEL I-4 and I-20, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5, [PHONE_CASE_PLAN.md](../PHONE_CASE_PLAN.md).

## Status

**Accepted for the EDGE kind, 2026-12-18** (built on branch `feat/e1-bumpout-edge`; the BACK kind is **deferred and not built**). The owner chose a bump-out at the bottom edge on 2026-12-18: the plug is attached to the phone, stands out of the short end wall where the charging port is, and goes under a hard case. Originally proposed the same day.

What is decided and built (DEMONSTRATED in JVM tests only; nothing is run on a device, nothing is printed):

- Decisions 1, 2, 3, 5, 6, 7 for `EDGE`. The data model holds a `kind` (`EDGE`, `BACK`) so `BACK` can be added later without a format change; `BACK` is refused by `problems()` with the message "not built yet".
- **Clearance: `CaseDesign.BUMP_CLEARANCE` = 0.6 mm, ASSUMED, not verified by a print.** Reason for the value: twice the 0.3 mm `FIT` (the plug is rigid on a phone that already has `FIT` of play in the pocket) and FDM tolerances of a few tenths of a millimetre. A test print decides the real value.
- Protrusion limits (ASSUMED): 0.5 to 20 mm. Below 0.5 mm the bulge is inside the fit gap and the 0.3 mm mesh step; above 20 mm it is far more than a plug and most likely a unit slip (centimetres typed for millimetres). At most one bump-out per sketch. **Changed on 2026-12-19, see "Note of 2026-12-19" below: above 20 mm the number is asked about, not refused; the hard limit is 80 mm. The rule for where the footprint may be drawn changed on the same day.**
- Project format: minor version 1.1 (see the section "Project format" below).
- **Still open (a test print decides):** print orientation, supports, and a 45 degree underside chamfer on the bulge. None is built; no chamfer and no supports logic exist. The `EDGE` bulge overhangs the side when the floor is on the bed (HYPOTHESIS, unprinted).
- The plug dimensions are not known at build time and are not invented: the user types the protrusion at runtime. The plug's height is not asked; the pocket is ASSUMED to span the whole phone thickness (the plug is taken to be no taller than the phone). A plug taller than the phone is the `BACK` kind, which is not built.

Nothing is printed. No accuracy or fit claim is made.

## Context

- VERIFIED (read of `CaseSketch.kt` and `CaseMesh.kt`): the case is a signed-distance tray made of an outer rounded box, a cavity, a lip and cut-outs. Cut-outs only remove material (roles CAMERA, BUTTON, PORT, SPEAKER, rectangular boxes). The case cannot bulge outward or add a pocket.
- VERIFIED (read of PHONE_CASE_PLAN.md): the camera bump is outside the published thickness, so the camera area was left out of scope. A plug under the case is a different need: the case wall must make room for something that stands proud of the phone body.
- Axes (VERIFIED, `CaseMesh.build`): z = 0 is the outside of the floor, the inner floor is at z = wall, the phone sits between wall and wall + thickness + 2 x fit, x runs along the length and y along the width, in millimetres from the phone's centre as the photo shows it.
- Where the plug sits is not yet known (see Open questions). It matters: a plug that stands out of the phone's back needs the floor to bulge; a plug on an edge needs a side wall to bulge.
- ADR-0015 rules stay: sketched features are `ESTIMATED`, `PLACEHOLDER`, never `MEASURED` (I-4); the template and its hash are untouched, so "determined" status cannot change by sketching (I-20); with no sketch the output is byte-identical to today's.

## Decision (proposed)

1. **A new sketched feature kind, the bump-out.** It sits next to the cut-outs in `CaseSketch` as a separate list (`bumpouts`), not as a new `CutoutRole` value, so an old reader that does not know bump-outs does not mistake it for a cut-out. Each bump-out has: a footprint rectangle on the photo (same coordinates and edit gestures as a cut-out), a **kind** (`BACK`: the plug stands out of the phone's back; `EDGE`: it stands out of a side), and a **protrusion** in millimetres (how far the plug stands out of the phone body).
2. **Geometry in the existing signed-distance field.** Two boolean operations, no new meshing code.
   - Outer shape = (outer tray) union (bulge box). Cavity = (phone cavity) union (pocket box).
   - `BACK`: the pocket box is the footprint grown by a clearance margin, from `z = wall - (protrusion + clearance)` to `z = wall`; the bulge box is that footprint grown by the wall as well, so the outer back face under the plug lies `protrusion + clearance` below z = 0. The bounding box grows by the same amount in -z.
   - `EDGE`: the same construction in the nearest side wall, using the nearest-edge rule the button and port cut-outs already use.
   - The clearance margin is a new named constant in `CaseDesign`, labelled `ASSUMED`, next to `CUT_MARGIN`. Its value is chosen at implementation time and stated in the script header and the docs. No value is fixed here.
3. **Value classes.** The footprint is `ESTIMATED` (read from pixels and edited by hand, as in ADR-0015). The protrusion is a number the user types from a caliper depth reading. In phase 1 it is stored on the sketch as `ESTIMATED` with the basis "typed by the user from a caliper reading; not captured as a reading" and a `PLACEHOLDER` uncertainty. It is not a `Measurement` and is never shown as `MEASURED`. Note: a `Feature` has no source field, so a hand-typed number sits in the `ESTIMATED` class with the basis text naming its source; `ESTIMATED` here means "not captured by an instrument", not "from vision". The typed text is normalised to a number (comma to point) and the original string is not kept. Both are limits of the phase-1 feature record; a later change that adds a source and raw text to features (DATA_MODEL I-2, I-5) should move this value there.
4. **Phase 2, later, needs its own ADR:** capturing the plug dimensions (base length, width, protrusion, offset from the edge) as optional plan items on the phone template so they are real captures with provenance. That changes the template and its hash and so supersedes ADR-0015 item 4 for those items. Not proposed now.
5. **Validation (`problems()`):** the footprint must lie on or near the phone (the same edge slack as a cut-out), the protrusion must be finite and between limits stated in code and in the user-visible message (limits fixed at implementation, with the reason), the number of bump-outs is capped, and a bump-out may not overlap a cut-out. The export refuses with a plain message, as it does today.
6. **Export labelling.** The OpenSCAD script and the STL header say the bump-out is `ESTIMATED` and its margin `ASSUMED`; the readings export names the protrusion as typed, not measured. A case with no bump-out is byte-identical to today's.
7. **Project format.** Bump-outs are a new optional field. Per PROJECT_FORMAT 5.1 an old reader ignores unknown fields, but an old app that exports a project without showing the bump-out would silently make a case that does not fit the plug. So the format change must set `minReaderVersion` high enough that older apps refuse to export such a project (read-only view stays allowed), and the project format document gets an entry. The exact version is chosen when it is built; none is invented here.
8. **Print orientation is a recorded risk, not a decided design.** HYPOTHESIS: with the floor on the bed, a `BACK` bulge stands below the rest of the floor and needs supports or a raft shaped to it; an `EDGE` bulge overhangs the side. Options to try on a test piece: supports, or a 45 degree underside chamfer on the bulge so it prints without support. This is decided by a print, not here.

## As built (EDGE, 2026-12-18)

- `export`: `CaseBumpout(kind, x0, y0, x1, y1, protrusionMm)` and `CaseSketch.bumpouts` (default empty). `problems()` checks: finite numbers, kind built, at least 0.5 mm in each direction, centred on the phone, sticking out of it by at most 3 mm (the cut-out slack), footprint touching the nearest edge within that slack ("a plug on an edge stands out of that edge"), protrusion within limits, at most one, no overlap with a cut-out. While a sketch is saved before the phone is measured, the position checks are skipped (`dimensionFree`) and the export repeats them.
- `CaseMesh.build`: outer shape is the plain outer tray union a bulge box; the cavity is the phone cavity union a pocket box; both in the side wall nearest the footprint centre (same nearest-side rule and tie order as the button and port cut-outs, `nearestSide`). The bulge ends exactly `protrusion + BUMP_CLEARANCE` past the plain outer wall, so the bounding box grows by that amount at that end only (JVM test, 0.05 mm tolerance). The pocket reaches `protrusion + BUMP_CLEARANCE` past the plain cavity end, one extra `FIT` beyond the phone end (conservative), over the footprint grown by the clearance, and over the phone cavity height. The sampling grid grows with the bulge. A case with no bump-out is byte-identical to the case built before this change (JVM test against two SHA-256 values taken on `main` before the change).
- Export: the OpenSCAD script gets `bump_clear` (ASSUMED) and a block of comments naming the footprint ESTIMATED, the protrusion as typed by the user and not a captured reading, the clearance ASSUMED and the pocket-height assumption; with no bump-out the script is unchanged. The STL header starts with `BUMP-OUT ESTIMATED, margin ASSUMED` (or `PARTLY SIMPLIFIED;` first when the time budget was hit), tested against the 80-byte limit. A sketch with a bump-out that fails validation makes the export refuse with the reasons: it never falls back to a plain case, which would not fit the plug.
- Storage: `sketch-bumpout-N` features (kind OTHER, role `bumpout:EDGE:protrusion-mm:VALUE`, Outline2D footprint, ESTIMATED, PROPOSED, basis text "protrusion typed by the user from a caliper reading, not captured as a reading, PLACEHOLDER uncertainty"). Removing it writes a REJECTED revision, as for cut-outs. The readings export is untouched: the protrusion is not a reading.
- UI: a Bump-out chip next to Camera, Button, Port and Speaker in the sketch step; the footprint is drawn with the same drag gesture; a text field "How far the plug stands out (mm)" with a hint, shown back as typed ("as you typed it (not measured)"). A bump-out without a usable number is saved as not-a-number so the save is refused and reported, never left out of the case silently.
- Not built: `BACK` kind, a second bump-out, chamfer, supports, the template items of decision 4, a device run.

## Note of 2026-12-19: the footprint rule and the upper limit changed (step F6)

**Why.** The owner ran "Photograph something" on a real phone on 2026-12-19 (a photo taken with a Samsung phone; a box with four sharp corners; side A 155.47 mm, side B 75.5 mm, height 8.3 mm, all caliper readings; the plug measured with the caliper and typed: it stands out 22.27 mm). "Make the case" refused twice:

1. "Bump-out 1 is centred outside the object." The screen said "Drag a box over it on the picture". The owner did that, over the visible plug below the bottom edge of the phone. The check required the centre of the box to be on the phone, and the message did not say what to do instead.
2. "How far the plug stands out must be between 0.5 and 20 mm (typed 22.27)." The 20 mm ceiling was an ASSUMED guard against a typing slip. A real caliper measurement was refused by a guess.

Both are faults of the E1 rules, not of the input. Both rules below are **ASSUMED**; neither was tried on a device or on a print.

**A. Where the box may be drawn (both entry points: the phone wizard's Bump-out chip and "Something sticks out" in "Photograph something"; box case and outline case).** The dragged box is kept as drawn (raw input) and is read like this:

1. The edge is the one nearest the centre of the box, by the nearest-edge rule the button and port cut-outs use. The distances are signed, so the rule holds for a centre outside the object: a box over a plug below the bottom edge has its centre past that edge, and that edge is the nearest.
2. The box must meet that edge. Seen across the edge it may end at most 3 mm (`EDGE_SLACK`, the slack of E1) short of the edge on the inside, and may begin at most 3 mm away from it on the outside. So a box on the object touching the edge (E1), a box across the edge, and a box only over the visible plug are all accepted.
3. **The footprint is the extent of the box along that edge.** It must stay on the edge (box case: within 3 mm of its two ends, as in E1; outline case: the footprint with clearance and wall must fit on the one straight edge, as in F3).
4. How far the box reaches across the edge is not used for anything. The part outside the object is the plug itself. **How far the plug stands out is always the typed number; it is never taken from the picture.**
5. A box that meets no edge is refused, with what to do: "bump-out N is not at an edge of the phone (it is X mm away from the nearest edge): drag the box over the place where the plug meets the edge of the phone; the box may reach past the edge". A box on the object that ends more than 3 mm short of the edge is refused as before, with the same advice.

Not changed: at most one bump-out; EDGE only; the geometry of the bulge and the pocket (`CaseMesh`, the scripts) is the E1 geometry, which already used only the extent along the edge. Consequence: a box on the edge, one across it and one over the plug with the same extent along the edge give the same case, byte for byte (JVM test). The footprint stays ESTIMATED (read from pixels).

Overlap with a cut-out (changed in review of F6, 2026-12-19). In E1 the test was on the drawn boxes only. With rule 2 that test no longer covers the usual case: the plug sits in the port, the port is drawn on the object and the plug box only over the visible plug, so the two boxes do not overlap although the opening and the bulge are both built at the same place on the same edge, and the opening would cut through the walls of the bulge. The rule is now: a bump-out is refused ("bump-out N overlaps cut-out M (ROLE): move one of them") when the drawn boxes overlap (as in E1, any role), or when a button, port or speaker cut-out is built on the same edge and its extent along that edge overlaps the footprint. The second test needs the edge, so it is made only for a box that meets an edge, and not while a sketch is saved before the object is measured (it is made at export). A camera cut-out goes through the back and is tested on the drawn boxes only. Not covered: the test is on the extents as drawn, without the cut margin (1 mm) and the clearance and wall of the bulge, so an opening drawn directly beside the footprint is accepted and its margin reaches into the bulge's side wall, as it did in E1. ASSUMED, not tried on a print.

Limits of the rule: the width of the plug is whatever the box is wide along the edge, so a box dragged generously over the plug gives a wider pocket. On an edge that is not parallel to the box's sides the footprint is wider than the plug; how much is in the review note below. A box drawn over a plug far out along a cable, more than 3 mm from the edge, is refused. Whether 3 mm is the right slack for a finger drag is not known.

**Review of F6 (2026-12-19, second round): an edge at an angle to the box, and a box at two edges.** Both changes are **ASSUMED** and not tried on a device or a print; the numbers are from JVM tests (`BumpoutFootprintTest`, `TappedOutlineTest`).

*Rule 3 on an edge at an angle.* The box is upright in the picture. When the edge is not parallel to its sides (a slanted edge of an outline; any edge of a box-shaped object that lies turned in the photo, where the mapped rectangle is turned in the object's frame), the four corners of the box spread along the edge the farther they are from it. The first F6 code took the span of all four corners, so rule 4 was not true there: on the test's roof edge (33.7 degrees) the upright box around a plug 6 mm wide and 20 mm long gave a footprint of 24.46 mm, against 8.32 mm for a 6 x 6 mm box on the edge, and the footprint grew with the length of the plug. A wider footprint also runs into "runs past the end" and port-overlap refusals that the plug does not deserve. Rule 3 is now: **the footprint is the extent along the edge of the part of the box that lies within 3 mm (`EDGE_SLACK`) of the edge**; a box that does not reach the edge is first moved straight across it until it touches (`footprintSpan`; in the box case of "Photograph something" the session applies it to the turned rectangle with `CaseSketch.bumpoutBox`, and across the edge the bounding box is kept). On an edge parallel to the box's sides this is the whole extent, bit for bit, so the phone wizard and every object that is not turned are unchanged.

What this gives, and what it does not:

- The upright box around a plug that stands square on the edge gives the plug's width plus at most 3 mm x (tan a + 1/tan a), a being the angle between the edge and the box. On the roof edge that is at most 6.5 mm more, and the same footprint for a plug 20, 40 or 70 mm long.
- At a small angle the bound is large (17.5 mm at 10 degrees) and is not reached: a side of the box runs within 3 mm of the edge for a long way, so the footprint still grows with the reach, less than before. For an object turned by 10 degrees and a plug 12 mm wide: 22 mm out gives about 16.3 mm (19.5 mm before), 30 mm out about 17.7 mm (22.3 mm before), 60 mm out about 22.8 mm (32.5 mm before). **Rule 4 is therefore exact only for an edge parallel to the box's sides.** The footprint is never narrower than the plug the box was drawn around.
- Not done, because each makes a pocket narrower than the plug when the box is drawn a little off, and that is the worse error: taking only the stretch of the edge that the box covers (exact for a box drawn exactly around the plug; a box 1 mm off loses 1 mm x (tan a + 1/tan a), 5.8 mm at 10 degrees), and working the plug's width out of the box's two sides (assumes the box was drawn tightly). A box that follows the object's turn in the photo would remove the limit; that is a change to the drawing screen and is not built.
- The cut-outs are not changed: an opening on a slanted edge still takes the span of all four corners (F3). A cut-out must lie on the object within 3 mm, so its reach is limited.

*Rule 6 (new): one edge only.* E1 refused a box that stuck out of the object by more than 3 mm. Rule 2 removed that check, so a box right across the object, out at two opposite edges, was accepted and built on whichever edge the centre or the tie order picked, without a word. Now refused: in the box case when the box, seen from the edge it is read on, reaches to within 3 mm of the opposite edge or past it; in the outline case when a corner of the box that lies more than 3 mm on the object's side of that edge sticks out of the outline by more than 3 mm. The sentence: "bump-out N is at more than one edge of the phone (...), so it is not clear which edge the plug is on: drag the box over the place where the plug meets one edge of the phone; the box may reach past that edge, but not across the phone". Limits: the two cases are not the same test (a box on an outline that ends just short of the far edge is accepted, in the box case it is refused); a box along the whole length whose centre is nearer a long edge that it does not meet is refused as "not at an edge", as before, with the same advice.

**B. The upper limit.** Named constants in `CaseSketch`, each with its reason in the KDoc:

| Constant | Value | Meaning |
|---|---|---|
| `MIN_PROTRUSION` | 0.5 mm | unchanged: below it the number is refused |
| `PROTRUSION_CHECK_ABOVE` | 20 mm | the old ceiling, now a question: a number above it is used only after the user has seen the one-line check "22.27 is more than 20 mm. Is this number in millimetres?" on the screen where the number is typed and answered "Yes, use it" |
| `MAX_PROTRUSION` | 80 mm | hard limit, refused whatever was confirmed |

Why 80 mm: 4 times the old value. One plug has been measured (22.27 mm); nothing is known about others, so the limit sits well above it. A number above 80 mm is more likely a missing decimal point (2227 for 22.27), a number in another unit, or the length of a cable than a rigid plug a case wall is to enclose. It is a guess and is labelled ASSUMED; a longer real plug would need it changed, with the reason recorded here.

The answer is stored with the bump-out (`CaseBumpout.unitChecked`, `OutlineMark.protrusionChecked`). The generator refuses a number above 20 mm without it, so the export cannot be reached past the question, and a project saved before this change with such a number shows the question when its line is opened. The answer says only that the user confirmed the unit. It does not make the number right, and it does not make it a measurement: the plug size stays a TYPED estimate (ESTIMATED, PLACEHOLDER uncertainty), not a captured reading, exactly as in decision 3.

Storage (no format version change): `:mm-checked` is appended to the `sketch-bumpout-N` role and `;mm-checked=true` to the `tap-mark-N` role, only when the answer was given. Records without it are the same text as before. An app from before this change reads the number, ignores the addition and refuses the number at export, because its ceiling was 20 mm; it cannot make a case that leaves the plug out. The export id of a bump-out without the answer is unchanged (JVM test).

Evidence (JVM, DEMONSTRATED on made-up boxes with the sizes of the run): `BumpoutFootprintTest`, `TappedOutlineTest`, `TappedOutlineSessionTest`, `SketchSaveTest`, `PhotoFlowLogicTest`. **UNVERIFIED:** everything on a device (the phone was in use by the owner; no install, no input); the real photo and taps of the run (they were not kept); whether a case with a 22.27 mm bulge prints or fits. Nothing has been printed. No accuracy or fit claim.

## Note of 2026-12-19 (second): a box a few millimetres off the edge is accepted with a notice; distances rounded (step F7)

**Why.** After F6 the owner ran the flow on the phone again on 2026-12-19. The box dragged over the visible plug was refused: "Bump-out 1 is not at an edge of the object (it is 5.232393 mm away from the nearest edge)". Rule A.2 allowed 3 mm (`EDGE_SLACK`, ASSUMED, no data). A finger drag on a photo misses by that much easily, and the tapped outline had been adjusted to the caliper readings by 7 percent (F5), which moves the edge under a mark that was drawn before. The six decimals are arithmetic, not accuracy. The taps and the photo of that run were not kept; what is recorded here is the message and the owner's report.

**What changed (both entry points, box case and outline case, one rule; ASSUMED, not tried on a device or a print).**

| Miss (the gap between the box's nearest face and the line of the edge nearest its centre, on either side of the edge) | Result |
|---|---|
| 0 to 3 mm (`EDGE_SLACK`) | accepted, nothing said. Unchanged from F6 |
| above 3 mm, up to 15 mm (`EDGE_NEAR_MISS`, new) | **accepted**: the same edge, the same footprint as for the same box moved straight across until it touches the edge (so the same bulge, byte for byte), and a **notice** |
| above 3 mm, up to 15 mm, and another edge about as near | **refused**, the edge is not guessed (below) |
| above 15 mm | refused with the sentence of F6 ("is not at an edge of ...: drag the box over the place where the plug meets the edge ...") |

- **The notice** (`CaseSketch.nearMissNotice`): "bump-out 1: the plug box was 5.2 mm from the nearest edge (it lay outside the edge), so the bulge is built at that edge and the width of the box along the edge was used. Check that the case bulge is where the plug is. The place and width of the bulge are an estimate from a box dragged on a photo, not a measurement". For a box on the object it reads "(it ended short of the edge)". It is not an error and not a claim: nothing checks that the bulge is where the plug is.
- **Where it is shown.** "Photograph something": on "Make the case", under its own heading, when the case can be made (`OutlineEvaluation.notices`). Phone wizard: under the Bump-out chip's number field, in the normal text colour (`CaseSketch.notices`). Export, both entry points: `ExportSuite.generate` computes it from the sketch that is built and writes it as a `// NOTE:` line into the case script, into `caseNotes` of `export.json` (the field F5 introduced) and into the export's warnings, which the result statement shows. A refused box gets no notice.
- **Nothing is stored and no format changes.** The notice is a function of the stored box and the sizes; it is computed again each time. No role gained a field, so there is nothing for an older reader to ignore. An app from before this change refuses the same box at export (its limit was 3 mm); it cannot build a different case from it. The export id does not change (JVM test).
- **`EDGE_NEAR_MISS` = 15 mm, ASSUMED.** There is one observation: a miss of 5.2 mm. 15 mm is about three times that and five times the slack; that is the whole reason, and one run is not a distribution. A larger miss is more likely a box drawn on the wrong thing (a button, a camera, a shadow, a neighbouring object), or on the wrong side of a small object, than a plug box that slipped; building a bulge for it at "the nearest edge" would be a guess the user did not make, so it stays refused with what to do. The 3 mm band was kept as it is.
- **Two edges about equally near: refused.** In the near-miss band another edge counts when the box could be read on it (it misses that edge's line by at most 15 mm and its extent along it lies on that edge) and it misses it by less than the chosen edge's miss plus 3 mm. The 3 mm is the slack again: what a drag may be off without a word cannot tell two edges apart. This covers a box near a corner and a box whose centre is nearest one edge while the box itself touches another. The sentence: "bump-out 1 is not at an edge of the phone (it is 6 mm from the nearest edge) and another edge is about as near, so it is not clear which edge the plug is on: drag the box over the place where the plug meets the edge of the phone; the box may reach past the edge". A box diagonally off a corner is refused as before ("runs past the end of the edge"). Consequence, accepted: on a small object (narrower than about twice the miss plus the box) a box that ends short of an edge is often about as near a second edge and is refused; the advice in the sentence gets it accepted.
- **Rounding.** Distances in the bump-out messages (the two "not at an edge" sentences, the "more than one edge" sentence of the outline case, the notice) have at most one decimal (`CaseSketch.MM_DECIMALS`); a whole number is written without ".0". The number the user typed for how far the plug stands out is still shown as typed (22.27): it is their input. Consequence: a miss of 15.02 mm is refused with "15 mm away".
- **Unchanged.** Rules A.3 to A.6 (footprint on one edge, the overlap with a cut-out, "more than one edge"), one bump-out at most, the bulge geometry, the limits of the typed number. The overlap test with a cut-out on the same edge now also applies to a near-miss box, since it is built there. A sketch saved before the object is measured is still not checked against an edge. On a slanted edge the footprint is the part of the box within 3 mm of its face nearest the edge (`footprintSpan`, which already moved the box to the edge), so the limits of rule A.3 on slanted edges hold as before.

**Honesty.** The footprint from a drag stays ESTIMATED; how far the plug stands out stays a typed estimate (PLACEHOLDER uncertainty); the clearance stays ASSUMED; both `EDGE_SLACK` and `EDGE_NEAR_MISS` are ASSUMED. A near miss makes the place of the bulge less certain, not more, and the uncertainty is not widened for it; the notice is the only mitigation. Nothing was printed. No accuracy or fit claim.

Evidence (JVM, DEMONSTRATED on made-up boxes with the sizes of the run): `BumpoutNearMissTest` (the 5.232393 mm box: accepted, the exact notice, the placement and STL bytes of the box on the edge, script equal; on each of the four sides, outside and on the object: exactly 3 mm silent, 3 mm + 1/64 with a notice, exactly 15 mm accepted, 15 mm + 1/64 refused; corners and a box touching a second edge refused, 6 mm against 10 mm accepted; one decimal in every distance; the house outline with a straight and a slanted edge, mesh closed and manifold and equal to the on-edge one; the export: note line, `caseNotes`, warning, and none of the three without a near miss), `TappedOutlineTest` (the evaluation's notices for a box and an L; an export of an outline adjusted by about 7 percent with a near-miss mark carries both notes and stores nothing new), and the changed limits in `BumpoutFootprintTest` and `OutlineCaseTest`. **UNVERIFIED:** everything on a device (the phone was not used for this step at all: no install, no input, no screenshot), including that the owner's photo and mark now give a case, how the notice looks and wraps on "Make the case" and under the Bump-out chip, and whether 15 mm suits real drags.

## Project format (decision 7, done as PROJECT_FORMAT 5.1 and 5.2 prescribe)

Bump-outs are an additive, optional record, so this is a MINOR bump: `formatVersion` becomes `1.1` (`ModelJson.FORMAT_VERSION`; the reader's own version). A project's `minReaderVersion` stays `1.0` until its first bump-out is saved; then the store raises it to `1.1` (`ProjectStore.requireReader`, never lowered, because the history still holds the bump-out). An app that reads only 1.0 then refuses to open the project (rule 3 of 5.2), so it cannot export a case without the pocket; read-only export is allowed by the rule but not offered by this app. Projects without a bump-out still open in a 1.0 app. No migration is needed (nothing renamed or removed). Tests: `StoreTest.requireReaderRaisesTheGuardOnceAndAnOlderReaderRefusesToOpen` (a simulated 1.0 reader), `SketchSaveTest` (round trip, guard raised only with a bump-out, never lowered).

## Measured cost (JVM, one run each, 155.48 x 74.25 x 10 mm, 0.3 mm step)

Plain case 650 ms, with a 10 x 5 mm bump-out 716 ms; the simplify budget (12 s) was not hit in either. DEMONSTRATED on the JVM for this one run only. On the device: **UNVERIFIED**, because the sketch screen needs a photo of a phone and no photo could be supplied without pushing files or using another app; the plain case's device times are in UI_PLAN.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Use a port cut-out | Only removes material. It cannot make room for a plug that stands proud under a closed hard case. Fine if the plug fits through a wall opening. |
| Make the whole case thicker | Wastes material, changes the fit of the whole phone, and hides the real requirement. |
| New `CutoutRole` value | An old reader would treat it as a cut-out or as `UNKNOWN`; a separate list is safer (decision 1). |
| Capture plug dimensions as template items now | Correct long term (decision 4) but changes the template and its hash; too large for a first print. |
| Draw the bump-out freehand (polygon) | Polygon cut-outs are not built yet; a rectangle is enough for a first plug. |

## Consequences

Positive: the case can cover an attached plug using the existing field and sketch screen; no new dependency, no network; a no-bump-out case is unchanged.

Negative: more geometry for the 0.3 mm surface-nets step and the simplifier, so generation time and the 12 s simplify budget must be re-measured on the device; the protrusion is typed, not captured, in phase 1; print orientation is open; one more state in the sketch screen and the project format.

## Test plan (to be built with the feature)

- JVM: with a bump-out the bounding box grows by the stated amount and nothing else; the mesh stays closed and manifold; the pocket contains the plug box plus the clearance; a case with no bump-out is byte-identical to the current output; validation refuses the listed bad inputs.
- Device (non-debuggable and release builds): generation time and simplify-budget behaviour with a bump-out; the 3D preview shows the bulge; the share file name still carries `PLACEHOLDER`.
- Print: a small test piece first (a slice of the back with the bulge, not the whole case) to settle clearance and orientation before printing a full case. This is the same idea as the test ring in the backlog (LF-16).

## Recommendations

1. Print the plain case first (with a port cut-out only if the plug fits through an opening). It gives the first real fit data and costs one print.
2. In parallel, measure the plug with the caliper (base length and width, how far it stands out, where it sits) so the bump-out has real inputs.
3. Then build decisions 1, 2, 3, 5 and 6 as a reviewed change, with the JVM tests above, and print the test piece before a full case.
4. Leave decision 4 (template items) until the caliper path has run on a real device.

## Open questions / unverified

- Does the plug stand out of the phone's back or out of a side? How far, and what are its base length and width? (Owner.)
- Is the plug permanently attached, as stated, or does it ever come off? A removable plug changes the pocket (no need to enclose it when absent).
- Material and printer for the hard case (affects clearance and orientation). Not guessed here.
- Clearance margin and the protrusion limits: values chosen above (ASSUMED); the first test print confirms or changes them. The upper limit was changed on 2026-12-19 by a real plug, not by a print (see the note of that day); 80 mm and the 3 mm slack of the footprint rule have no data behind them.
- A bulge of 22.27 mm plus clearance is a long overhang at the end of the case. Whether it prints without support, and whether the case can still be put on with the plug attached, is UNVERIFIED (HYPOTHESIS: it needs supports or another orientation).
- Print orientation and whether a chamfer removes the need for supports: HYPOTHESIS until printed. Open on purpose; nothing is built for it.
- Effect on generation time and on the simplify budget on the device: UNVERIFIED (JVM figures above only).
- The 3D preview shows the bulge (JVM test of the capped preview parse: bounds within 3 mm of the full mesh, bulge present); not looked at on a device (UNVERIFIED).
- `minReaderVersion`: resolved, 1.1 (section "Project format").
- Whether 0.6 mm clearance and the pocket height (whole phone thickness) suit the real plug: UNVERIFIED until a test piece is printed.
- The `BACK` kind: deferred; build it only if a plug ever stands out of the back.
