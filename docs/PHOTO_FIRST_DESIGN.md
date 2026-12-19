# Photo-first design: photograph the object, add a few caliper readings, get a printable design

Date: 2026-12-18. Status: **decided by [ADR-0018](adr/0018-tap-the-outline-photo-first-design.md) for the box case (Accepted) and proposed for general polygons; steps F2 (outline from taps, section 6a) and F3 (case generator from a polygon outline, STATUS.md "F3") are built as library code with synthetic tests only; nothing else is built and nothing is in the app.** The owner described tapping the outline as the input and said "any polygon, but start with the box" (section 1a). Scope A in section 5 is the author's choice of first step, not an owner decision. Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. Related: ADR-0013 (photo-assisted template proposals, status Proposed), ADR-0015 (photo-sketched case features), ADR-0017 (bump-out), ADR-0018 (tap the outline), [PHOTO_ASSISTED_TEMPLATES.md](PHOTO_ASSISTED_TEMPLATES.md), [PHOTO_SKETCH_PLAN.md](PHOTO_SKETCH_PLAN.md), [PHONE_CASE_PLAN.md](PHONE_CASE_PLAN.md). Nothing here has been printed or tested on a real photo. No accuracy claim is made.

## 1. The owner's goal (2026-12-18)

"Take a picture of what I want to measure and print; ultimately use the caliper to add some other measurements and then auto-generate the design."

Read as a flow when first proposed (step 2 was later changed by the owner to tapping the outline, section 1a):

1. **Photo.** One picture of the object.
2. **Proposal.** The app proposes an outline and the features it can see (corner radius, holes, openings, an attached part such as a plug).
3. **Questions, only the ones that matter.** The app lists what the photo cannot give and asks for those caliper readings, one at a time (thickness, depths, hole diameters, how far something stands out).
4. **Design.** The app builds the model from the confirmed numbers and exports STL and OpenSCAD with the usual labels.

## 1a. Owner decisions since the proposal, and what the project added (2026-12-18, recorded in ADR-0018)

The owner, in the same session: "in my mind i would tap on all the corners / outlines of a photo / ar mode and then you would compute what you could and then i would finish with exact measurements from the caliper", and then "any polygon, but start with the box."

What the owner said (ADR-0018 O-1 to O-4):

- **The owner taps the corners and the outline on a photo.**
- **The app computes what it can** from the taps.
- **The caliper finishes** with exact measurements.
- **Any polygon is the goal; the box comes first.**

What the project added (ADR-0018 P-1 to P-3 and its decisions). These are not owner statements and the owner can overrule them:

- Automatic detection is an optional helper: it may suggest an outline or snap a tap, the suggestion stays PROPOSED until accepted, and the flow works without it (P-2).
- Everything computed from taps is ESTIMATED with PLACEHOLDER uncertainty; scale and every fit-critical size come from confirmed caliper readings.
- AR is not a source of size (P-1). Basis: the ARCore scale attempt of 2026-12-13 failed (results doc) and STATUS.md records AR as dropped. The owner's sentence mentions "ar mode" as a place to tap and does not exclude AR.
- The first build step is the box on the existing generator, which makes a shell (P-3; option A in section 5).

Not said by the owner:

- What is to be printed from a tapped outline (a shell, the object's own shape, or both), for the box or for any other shape.
- Still open, not guessed: OQ-44 (keep the photo; default is to discard it after use and keep only the tapped points and derived numbers) and OQ-21 (template priority beyond boxy objects).

Where sections 3 to 6 below differ from the first proposal, they have been updated to this.

## 2. What exists (read from the repo and docs on 2026-12-18)

| Piece | State |
|---|---|
| Photo sketch for phone cases: outline fit, corner radius, four-corner straighten, edge snap, cut-out boxes (ADR-0015) | Built. DEMONSTRATED on synthetic images only; never run on a real photo (docs/STATUS.md). |
| Sketch saved into the project as ESTIMATED features outside the template; the case export uses it | Built, same caveat. |
| Case generator from length, width, thickness and a sketch (CaseMesh, signed-distance field) | Built, runs on the device. Fit constants are ASSUMED; nothing printed. |
| Bump-out for an attached plug (ADR-0017) | EDGE kind built and merged (PR #128). JVM tests only; no device run, nothing printed. |
| Four corner taps on the photo, straighten by homography, then read the corner radius (`SketchOnPhoto.kt`, `PhoneFrame`) | Built for the phone sketch (VERIFIED by reading, 2026-12-18). Synthetic images only. Its scale comes from the typed phone sizes (ASSUMED), which the new flow does not allow (section 3a). |
| Polygon outline (more than four tap points); a generator that takes a polygon outline | Built as library code in F2 (`perception/shape`) and F3 (`export`), JVM tests on synthetic input only; no screen, not called by the app (STATUS.md). |
| Photo-assisted template proposals: a ranked list of at most three templates from one photo of a part on a printed board (ADR-0013, PHOTO_ASSISTED_TEMPLATES.md) | Design only. ADR status Proposed. No `TemplateProposer` in the code (grep, 2026-12-18). |

So the phone-case path already has a photo step with four corner taps. What the owner describes generalises it: the owner taps the outline, the app computes what it can, the caliper completes, the design follows.

## 3. What a photo can and cannot give

| Quantity | From one top-down photo | Needs the caliper |
|---|---|---|
| Overall outline and corner radius | Yes, from taps, as ESTIMATED, once scale is known | Length and width of the box are the caliper readings themselves |
| Position and size of openings and holes in the plane of the photo | Yes, as ESTIMATED | Diameters and slot widths that must fit something |
| Scale | No. Only from confirmed caliper readings (section 3a) | Yes |
| Thickness, depth of pockets, height of a step | No (hidden in a top view) | Yes |
| How far an attached part stands out (a plug, a boss) | No from above; a side photo might estimate it (HYPOTHESIS) | Yes (depth rod or jaws) |
| Which wall or face a feature belongs to | Partly (nearest edge rule) | The user confirms |
| Tolerance and fit | No | Chosen by the user, then checked by a print |

Rule that follows: **the taps on the photo propose; every dimension that decides fit comes from a caliper reading with provenance.** A tap-derived or photo-derived value is `ESTIMATED` with `PLACEHOLDER` uncertainty and is never shown as measured (DATA_MODEL I-4, ADR-0001, ADR-0015).

## 3a. Scale rule (ADR-0018 decision 4)

- For the box, scale comes from **two confirmed caliper readings, length and width**. The four corner taps are mapped onto a rectangle of that length by that width (homography, as `PhoneFrame.fromCorners` does today). Both readings are inputs; neither is a check. The box needs both anyway.
- An earlier draft said one reading sets millimetres per pixel and a second checks it. That does not hold: any convex quadrilateral can be mapped onto a rectangle of any length and width, so after straightening a second reading has nothing to be compared with; and in a tilted photo one reading cannot give one scale without the camera's intrinsics, which are not used.
- The **tilt check is computed on the raw taps, before straightening**, from two numbers: (a) the percent difference in pixel length between opposite sides of the tapped quadrilateral, and (b) the percent difference between the scale along the long sides (pixels per confirmed length) and along the short sides (pixels per confirmed width). From straight above both are zero up to tap error. Beyond a gate the app says so and offers to re-tap or retake the photo from straight above. It does not average and does not choose silently.
- The check guards what the homography does not correct (thickness parallax, guessed corner points on a rounded outline, a mistyped or swapped reading). It cannot see an error that keeps the taps a rectangle of the right proportions, and it does not correct lens distortion. That these effects matter is a HYPOTHESIS.
- The gate values are not fixed. `PhoneFrame.MAX_SKEW_PERCENT` (3 percent, HYPOTHESIS) is used today only by the automatic-outline path (`PhoneFrame.build`); the tap path has no tilt check today. F2 states its gates as ASSUMED until the experiment in section 7 has run.
- Typed guesses, priors, template defaults, AR, depth and online lookups never set the scale.
- The generated box uses the caliper's length, width and thickness; the taps give only the corner radius and where features sit.
- Missing or unconfirmed length or width reading, or a tilt check beyond its gate: export refuses with a plain message (section 8).
- For a general polygon the scale rule is open (ADR-0018 decisions 4 and 9).
- **Changed on 2026-12-19 by an owner decision (ADR-0018 O-5, built as F5, section 6b):** where the two confirmed readings and the taps disagree, the readings adjust the tapped outline. The refusal for that disagreement moved from 3 percent to an upper limit of 15 percent (ASSUMED); between the two the case is made and the user is shown a notice with the numbers. A reading is still never adjusted or averaged. The opposite-sides number (a) is unchanged.

## 4. Flow (tap the outline first)

```
Photo from above (taken or picked; processed in memory)
      -> owner taps the outline: for the box, four corners, then the corner rounding
         (optional helper: detected outline or edge snap, PROPOSED until accepted)
      -> app lists "needs a reading": for the box, length and width (they set the scale),
         thickness, protrusion, hole sizes ...
      -> owner measures each (caliper data button or typed), one question per screen, each confirmed
      -> tilt check on the raw taps against length and width; beyond the gate: re-tap or retake
      -> app computes what it can: straightened outline, radius, feature positions (ESTIMATED, PLACEHOLDER)
      -> model built from confirmed readings plus ESTIMATED shape
      -> preview, then STL and OpenSCAD, labelled ESTIMATED / MEASURED / ASSUMED
```

- Each question names what to measure, shows where on the photo, and says which jaw to use.
- The taps are kept as raw points in picture coordinates with the picture's pixel size, so derived numbers can be recomputed. An edited tap is a new revision.
- Anything a detector suggests stays PROPOSED until the user accepts, edits or rejects it. Nothing is silently applied (ADR-0013 item 1).
- Tapping does not depend on the photo being machine-readable (glossy, low contrast). If the photo is unusable even for tapping, the fallback is typing numbers, as today.

## 5. Scope: the box first (owner, 2026-12-18); option A as the first step is the author's choice

The case generator is already generic: it takes a length, width, thickness, a corner radius, cut-outs and now bump-outs. That fits **phones, devices and other boxy objects that go inside a printed shell or sleeve**. It does not fit parts with arbitrary 3D shape.

| Option | What it covers | Cost | Risk |
|---|---|---|---|
| A. Boxy objects with a shell (phones, remotes, dongles, small electronics) | The photo-first flow on the existing generator plus generic "feature" kinds | Medium | Low; reuses what is built |
| B. Plates and brackets with holes (ADR-0013's plate templates) | Needs a plate/bracket generator and templates | Large | Medium; touches the template priority question (OQ-21) |
| C. Any object | Needs reconstruction beyond one photo plus a few numbers | Not scoped | High; learned CAD models are research-grade and mostly non-commercial licence (FEATURE_RECOGNITION) |

**The owner said on 2026-12-18: "any polygon, but start with the box."** (ADR-0018, O-4). The owner did not choose among A, B and C and did not say "shell". Building the box on the existing generator, which is option A and makes a shell, is the author's choice of first step because it reuses what is built (ADR-0018 P-3); it is a recommendation, not an owner decision. B still waits for the owner's answer on template priority (OQ-21) and is not guessed. C is FUTURE.

Not stated by the owner and not assumed: whether a tapped outline, box or not, should become a shell around the object, the object's own shape, or both (ADR-0018 open questions).

## 6. Build order F1 to F4 (ADR-0018; each its own reviewed PR)

| # | Step | Module | Test | State |
|---|---|---|---|---|
| F1 | ADR-0018 and these docs | docs | review | merged (PR #130) |
| F2 | Polygon outline from taps in pure Kotlin: validation (too few points, repeated points, self-crossing, zero area), tilt check on the raw taps of the four-corner box, straighten onto the confirmed length by width, rounded-corner estimate | `perception/shape` | JVM: synthetic taps with known truth; raw taps of a tilted view trip the check and taps from straight above pass it; a wrong reading trips the scale comparison; each refusal has its message; when the check passes, the straightened box equals `PhoneFrame.fromCorners` for the same taps and readings | built as library code, synthetic tests only, not wired into the app (section 6a) |
| F3 | Generator from a polygon outline | `export` | JVM: the box path is **byte-identical** to today's output; closed, manifold mesh; refusals | built as library code, not called by the app (STATUS.md "F3") |
| F4 | Wizard flow "Photograph something", the needs-a-reading list, persistence, device check | `feature/projects`, `session`, `project` | reducer and session tests; export refused while a reading is missing or unconfirmed; reopen restores the taps; a run on the attached device with exactly what was looked at written down | not started |

| F5 | The readings adjust the tapped outline (owner decision of 2026-12-19, ADR-0018 O-5): per-axis scale for an outline that is not a box, a higher refusal limit with a notice for both paths, the record of the adjustment, texts | `perception/shape`, `session`, `export`, `feature/projects` | JVM, synthetic taps: both edges equal their readings exactly; a turned and squashed outline comes back; fallback, limits, bad readings, marks, raw taps unchanged, round trip of the record, notice in the export text | built (section 6b); not run on a device |

The box with rounded corners is the accepted target of F2 to F4. General polygons are Proposed in ADR-0018 (decision 9): F2 and F3 carry the polygon data type and its validation, but curved edges, per-vertex rounding and straightening a non-rectangular outline are open.

Earlier steps of the first proposal that are not in F1 to F4 and stay unscheduled: generic feature kinds beyond the bump-out (recess, generic opening), automatic feature proposals from the photo, a side photo for protrusion (HYPOTHESIS), and the real-photo experiment of section 7 (recommended right after F4).

## 6a. F2 as built (2026-12-18)

Code: `perception/shape`, files `OutlineFromTaps.kt`, `TapScale.kt`, `BoxFit.kt`; tests in `OutlineFromTapsTest.kt`. Library only: no screen, nothing saved, nothing exported, not run on a device. All evidence is DEMONSTRATED on synthetic taps (a known shape through a pinhole camera, made-up noise); none of it is evidence about a real photo.

What ADR-0018 left to F2, and what F2 chose. Each is a project choice, ASSUMED where it is a number, and can be overruled:

| Left open by ADR-0018 | F2's choice | Basis |
|---|---|---|
| How the corner rounding is tapped (decision 8) | Tap the two points where the straight sides end at a corner **and at least one point on the rounding between them**. A sharp corner is one tap. Two taps at a corner with nothing between them are a straight cut (a chamfer), not a rounding: no radius is made from them, the outline is "not a box" (`CORNER_NOT_A_ROUNDING`) and is kept as tapped. The same holds when the taps between the two ends do not lie on a quarter circle touching both sides (ends within 25 % of each other from the corner, rounding taps within 15 % of the radius from the arc's centre; both ASSUMED). The radius is the mean, over the corners tapped as a rounding, of the distances from the corner (where the two sides would meet) to the two ends and of each rounding tap to the arc's centre, taken in the straightened plane. It is one number because the generator takes one radius; the result also lists the radius per corner, with none for a corner tapped as one point, and says in its basis text that using the radius on such a corner is ASSUMED. What F3 does with a box tapped with both sharp and rounded corners is open | simplest thing a finger can do that still tells a rounding from a cut; no data |
| Which edges are the straight sides | Not the longest edge: with a large rounding a chord of the rounding can be the longest. Every edge direction is tried; a reading counts only if each corner is one tap or passes the rounding test; the reading whose rounding taps lie closest (in pixels) to quarter circles is used. If a reading with other corners fits about as well (within 0.25 % of the picture's longer side, ASSUMED), the answer is "not a box" with `SIDES_UNCLEAR`, not a guess | a box with large rounding is close to a circle and can be read as a box turned on its corner; found in review of PR #131 |
| When a side is straight | Only when **every tap made between its two ends** lies within 0.25 % of the picture's longer side (10 px at 4000 px, ASSUMED; the same figure as the `SIDES_UNCLEAR` margin for want of data) of the line between those ends. That includes the taps the outline step left out of the vertices, and it holds for an outline of four vertices too. A vertex inside a run of edges read as one side must also bend outward. Otherwise, if no other reading is left, the answer is "not a box" with `SIDE_NOT_STRAIGHT` and the outline is kept as tapped. A dent or bulge whose taps all stay within that distance and bend by less than 3 degrees is passed over as tap error. The limit holds between the ends of a side as the box reading finds them; next to a rounded corner it can be missed (see "Known limits") | found in two reviews of PR #131. First: a 150 x 70 mm pentagon with a corner tapped 3 or 5 mm inside, or 5 mm outside, the middle of a long side came back as a box, because a run of edges within 8 degrees of the side direction was merged without looking at the vertices inside it. Second: the outline step leaves out a tap that bends by less than 3 degrees, which in the middle of a 3000 px side can be 39 px off it, and of 20 or 40 taps along a 2 mm bulge it leaves out all but one, so a 1.9 mm dent and a 2 mm bulge still came back as boxes. In a throwaway synthetic run that is not kept as a test (a 3000 x 1400 px box, 1, 3, 5 and 10 taps on each true side, 3 px of noise, 200 tap sets each) no honest box with evenly spaced side taps was refused by the 10 px limit; that says nothing about a real finger, and closely spaced taps can be refused (see "Known limits") |
| When a straight edge between two taps is a side | A straight edge between two neighbouring taps does not show that the object is straight there: taps on any curve are joined by straight edges. A reading is dropped when one curve lies at least as close to the taps as the reading does (largest distance, pixels): one circle fitted to a side and the rounding at each end of it, or, when all four corners are rounded, one ellipse fitted to all the taps. If no reading is left for that reason the answer is "not a box" with `ON_ONE_CURVE`. Taps exactly on a box are never dropped by this, and taps exactly on a half circle, a stadium, a circle or an ellipse are never a box, however many taps there are. No tolerance is added | the 25 % and 15 % rounding tolerances are wide: in review of PR #131 a half-round end tapped with 8 points came back as a box with a 17.25 mm radius (true: half circle of 20 mm, no flat end), an ellipse of 96 x 60 mm tapped with 16 points as a box on its corner, and both only for some tap counts |
| Radius when no rounding was tapped | With the picture: the existing automatic outline fit on the straightened view, marked PROPOSED until accepted (decision 2). Its PLACEHOLDER uncertainty is its own (model `outline-detect-0`: an ASSUMED outline error of 1 px in the straightened picture, 2.4 px in the radius because the fit divides the corner gap by sqrt 2 - 1), not the tap term, because the value was not tapped. Without: 0 mm, value class ASSUMED | 0 mm invents no number; the 1 px is a stand-in with no data behind it |
| Gates of the tilt check (decision 4) | (a) opposite sides 3 %, (b) two scales 3 % | (b) is `PhoneFrame.MAX_SKEW_PERCENT`, so taps are not held looser than the automatic path; (a) the same number for want of data. Both ASSUMED |
| Is it a box | Corners within 8 degrees of square and opposite sides within 10 % in the picture | wider than the tilt gates on purpose: a box at a slight slant is recognised and then refused with "retake from straight above" instead of "not a box". ASSUMED |
| Vertex cap (decision 9) | 3 to 64 | ASSUMED |
| What counts as a confirmed reading | Confirmation accepted (confirmed by the user or auto-accepted) and source instrument or manual entry; a prior, default, guess, vision or depth value gives "needs a reading" | DATA_MODEL I-3, ADR-0015 item 1 |

General polygons stay **Proposed** (ADR-0018 decision 9). F2 carries two candidate scale rules for them so a later step can try them; neither is accepted and neither changes the ADR:

- *Straight above:* one confirmed reading on a chosen edge sets the scale, a second on an edge at least 30 degrees off it is a check (refuses above 3 %, reports the percent, never averages). The photo is ASSUMED to be from straight above; the check sees only what shows between those two edges. This is the "one reading, a second as check" rule that ADR-0018 rejected for the box; it is offered for a polygon only under that stated assumption.
- *Four reference corners:* the user names four vertices that are a true rectangle; they are straightened as for the box and every other vertex goes through the same homography. Right only for points in the plane of those corners.

Known limits of F2 (the gate named "two scales" below refuses only above 15 percent since F5, section 6b; from 3 to 15 percent the box is fitted to the readings with a notice): a dent or a bulge of a side whose taps all stay within 0.25 % of the picture's longer side of the line between the side's ends (10 px at 4000 px, 0.5 mm at 20 px per mm) and bend by less than 3 degrees is not told from tap error and the outline is still a box, and a side with no tap between its ends is taken to be straight whatever the object does there; next to a rounded corner an outward peak tapped just before the rounding and farther than that 10 px from the side can be taken into the rounding, because the rounding tolerances (25 % and 15 % of the radius, about 30 px for a 10 mm radius at 20 px per mm) are wider than the straightness limit: the outline is then a box and the radius estimated at that corner is too large by up to about that tolerance (DEMONSTRATED on synthetic taps only: for a 150 x 70 mm box with 10 mm corners at 20 px per mm, a tap 60 px before the rounding and 20 px out gave 11.55 mm and one 80 px before and 30 px out gave 12.65 mm, both kept as a test; in the review of PR #131 16 of 220 such tap sets came back as a box); that radius is ESTIMATED with PLACEHOLDER uncertainty and the user confirms it; an honest box can be refused as `SIDE_NOT_STRAIGHT` when two taps on one side are within about 100 px of each other, or a side tap is that close to a corner, because a vertex inside a side must bend outward with no tolerance and tap error alone can turn it inward by more than 3 degrees (in the review of PR #131 about 5 % of sharp boxes and up to about 9 % of rounded boxes with 1 to 3 randomly placed side taps and up to 3 px of noise; none with evenly spaced taps; the refusal returns the outline as tapped and is not a wrong box; one such tap set is kept as a test); a straight cut across a corner (chamfer) is not a box and has no shape of its own yet, it stays a general polygon (Proposed); a rounding must have at least one tap on it; when the straight part of a side is only a few tap errors long, the side direction, the corners and the radius are poorly fixed, and the answer is then usually `SIDES_UNCLEAR` or a tilt-check refusal but can be a wrong box (in a throwaway synthetic run that is not kept as a test, a 44 x 40 mm box with 19 mm corners, 2 mm of straight, three taps on each rounding and 3 px of noise at 20 px per mm came back accepted with misplaced corners in 3 of 300 tap sets; with at least 8 mm of straight, 0 of 300; that run predates the one-curve check, which now turns most such tap sets into `ON_ONE_CURVE`); the one-curve check compares two fits as they come, so with tap error it can refuse a true box whose straight part is short against its rounding or whose roundings carry many closely spaced taps (in a throwaway synthetic run that is not kept as a test, 200 tap sets each at 20 px per mm and 3 px of noise: a 150 x 70 mm box with 10 mm corners was refused in 0 of 200 with one to three taps on each rounding and in 10 of 200 with six; a 100 x 40 mm box with 18 mm corners, 4 mm of straight on the short sides, in about a quarter with one to three taps); a curved end that is not part of a circle, such as half an oval on a straight body, is not caught by the circle and can still pass the rounding tolerances as two rounded corners; a tap between 0.1 % and 0.5 % of the picture's longer side from its neighbour is refused as too close instead of merged; the placeholder uncertainties are an assumed 3 px tap error and, for a detected radius, an assumed 1 px outline error, neither measured; lens distortion and thickness parallax are not handled.

## 6b. F5 as built (2026-12-19): the readings adjust the taps

Why: in a run on the phone on 2026-12-19 an eight-corner outline with edge A 155.47 mm and edge B 75.5 mm disagreed by 6.6 percent and no case was made. The owner then decided that the measurements adjust where the points were clicked (ADR-0018 O-5). How and how far are project choices (P-4 to P-7), all ASSUMED where they are numbers.

| Case | What happens | Shown to the user |
|---|---|---|
| Not a box, edges A and B within 15 degrees of a right angle, disagreement up to 3 % | one scale along edge A, a second across it; both edges equal their readings | nothing new; the number is in the basis text and the stored record |
| The same, above 3 % and up to 15 % | the same adjustment | a notice on "Make the case" and in the export: by how much the taps and the readings disagreed, by how much the taps were stretched or squeezed across edge A, and that a large adjustment can mean a point is off, the photo was not from straight above, or a reading belongs to another edge |
| The same, above 15 % | refused, as before F5 | "the readings and the points probably describe different edges" |
| Not a box, edges not roughly square | one scale from edge A; edge B only checks it; refused above 3 % | the refusal says the edges are not square enough to adjust to both |
| Box, readings and taps (number (b)) up to 3 %, above 3 % up to 15 %, above 15 % | the corners are fitted to both readings as since F2; silent, with a notice, refused | as for the polygon, naming side A and side B |
| Box, opposite sides (number (a)) above 3 % | refused, unchanged | the tilt message of F2 |

"Disagreement" is the number the old check refused on: for a polygon, edge B as tapped at edge A's scale against its reading, as a share of the reading; for the box, the two-scales number (b). "Stretch" is how much larger or smaller the scale across edge A is than the scale along it; for a 6.6 % disagreement it is 7.1 %.

Honesty rules kept: the raw taps are stored unchanged (picture pixels); the adjusted outline is derived and recomputed every time; only the lengths of edges A and B are MEASURED readings; every other position, every mark and the corner radius stay ESTIMATED with PLACEHOLDER uncertainty; the basis text says "ADJUSTED to the two confirmed readings, a derived outline and not a measurement" with the numbers.

Limits of F5:

- **It is one stretch of the whole picture across edge A, nothing more.** That is the right correction when the photo was tilted about edge A's direction and perspective is small. It is the wrong one when a single point is off, when a reading was taken on another edge, when the tilt is about another direction, or when edge B is short because of thickness parallax or lens distortion: then every other point is moved by an amount the taps never supported. Nothing in the taps can tell these cases apart, which is why the notice lists them and does not say which it was.
- **Only the two edge lengths are readings.** After the adjustment edge A and edge B have exactly the lengths read with the caliper (MEASURED). Every other corner position, every mark (opening, plug) and, for the box, the corner radius are still ESTIMATED from taps with PLACEHOLDER uncertainty. The adjusted outline is a derived value and is never shown or stored as measured.
- **An adjustment hides a disagreement that used to stop the user.** Between 3 and 15 percent the case is now made, with a notice; before F5 the user was sent back to check. The notice can be read past.
- **A swap or a wrong edge on a nearly square object is not caught** by the upper limit, and was not caught by the old check either.
- **The numbers are ASSUMED:** 3 percent (silent), 15 percent (upper limit), 15 degrees (how far from a right angle the two edges may be). None rests on a real photo.
- **Edges that are not roughly square:** nothing is adjusted; one scale from edge A, edge B only checks it, and above 3 percent the case is refused as before. Which edge is asked for as edge B (fixed after review of F5): the longest edge that is roughly square to edge A (within the same 15 degrees), even when a slanted edge is longer; only when no edge is roughly square is the old rule used (long and as square as possible, at least 30 degrees off), and only then does this row apply to the default choice. A square edge that is short is still preferred to a long slant; a tap error is a larger share of a short edge, and that is not weighed (untested on a real photo).
- **The placeholder uncertainty is not widened by the adjustment.** It is still the assumed 3 px tap error at the larger of the two scales; a 10 percent stretch says the taps or the photo were off by far more than that somewhere, and the number does not show it.
- **The opposite-sides gate of the box (number (a), 3 percent) is unchanged** and still refuses: it needs no reading, so no reading can overrule it.
- **Tested with made-up taps on the JVM only.** The taps of the real run of 2026-12-19 were not kept, so the 6.6 percent case in the tests is a synthetic outline with the same two readings and the same disagreement, not that run. No real object was measured with the adjusted path, nothing was printed, and the new texts were not looked at on a device.

## 7. Experiment (not run)

On the owner's objects, three photo conditions (bright, dim, glossy surface) by three repeats. For each feature compare the photo estimate with the caliper reading and report the error, how often the detector found nothing, and how often the user had to correct a proposal. Success is stated before running: the claimed error is HYPOTHESIS until the table exists. Until then the app calls these suggestions unmeasured.

## 8. Rules that stay

- Taps, photo and detector output are ESTIMATED, `PLACEHOLDER` uncertainty, never MEASURED. Caliper readings keep raw values and provenance. "Determined" is not "verified".
- Offline, pure Kotlin, all flavours. No network, no GMS or ML Kit in `foss`; no analytics. The photo stays on the device and is processed in memory; whether to keep it in the project is OQ-44 (pending; default: discard the photo after use, keep only the tapped points and derived numbers). Share-export strips EXIF.
- Scale comes only from confirmed caliper readings (section 3a, ADR-0015 item 1).
- A model with a missing or unconfirmed reading, or with a tilt check beyond its gate, is refused at export with a plain message. Since F5 (section 6b) a disagreement between the two readings and the taps refuses only above 15 percent; below that the outline is adjusted to the readings.
- No accuracy or fit claim until a print and Exp 20 have run. Nothing has been printed.

## Recommendations

1. F2 and F3 are built as library code (section 6a; STATUS.md "F3"). Build F4 next, box only, as ADR-0018 lists it.
2. In F4, run the box flow on a real photo on the device and write down what was seen: the sketch code has never met a real photo.
3. Run the experiment of section 7 right after F4; set the check gate and the margins from its data.
4. Print the plain phone case, a bump-out test piece and one tapped box before widening to polygons, so the fit constants have data.
5. Keep the caliper as the only source of scale and of every fit-critical dimension.

## Open questions / unverified

- Whether to keep the reference photo inside the project (OQ-44). Owner decision; default is to discard it.
- Template priority beyond boxy objects, including plates and brackets (scope B, OQ-21). Owner decision.
- What a tapped outline should produce, for the box or any other shape: a shell around the object, the object's shape, or both. Not stated by the owner; option A for the first step is the author's choice.
- Which objects, besides the phone, the owner wants to print first. This sets the first feature kinds after the bump-out.
- Whether an AR view is wanted as a place to tap only (no size from it). Nothing is built or planned. That AR gives no size is a project decision (ADR-0018 P-1), not an owner statement.
- Tap accuracy, the tilt-check gates, lens distortion and thickness parallax on real photos: UNVERIFIED; only synthetic images have been used.
- How well the optional outline detector works on real photos of glossy or dark objects: UNVERIFIED.
- Whether a side photo can estimate protrusion at all: HYPOTHESIS, untested.
- The general polygon design (ADR-0018 decision 9) is Proposed, not accepted. F2 carries two candidate scale rules for it (section 6a); which, if either, is right is open.
- Every tolerance and gate in F2 (section 6a) is ASSUMED; none has met a real photo.
- F5 (section 6b): the limits of 3 and 15 percent and the 15 degrees are ASSUMED; whether one stretch across edge A is the right correction for real photos is a HYPOTHESIS; whether the owner wants the notice, or other limits, is not stated.
- Whether tapping the two ends of the straight sides is a workable way to give a rounding on a phone screen: untried.
- ADR-0013 is still Proposed; accepting, narrowing or superseding it is the owner's call.
