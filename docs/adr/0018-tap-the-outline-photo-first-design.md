# ADR-0018: Tap the outline on a photo, then finish with the caliper

Date: 2026-12-18. Related: ADR-0001 (caliper-authoritative dimensions, PLACEHOLDER uncertainty), ADR-0002, ADR-0003, ADR-0013 (photo-assisted template proposals, Proposed), ADR-0015 (photo-sketched case features), ADR-0016 (wizard and three tabs), ADR-0017 (bump-out), DATA_MODEL I-1, I-4, I-20, [PHOTO_FIRST_DESIGN.md](../PHOTO_FIRST_DESIGN.md), [PHOTO_SKETCH_PLAN.md](../PHOTO_SKETCH_PLAN.md), [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5, [results/2026-12-13-arcore-scale-spike.md](../results/2026-12-13-arcore-scale-spike.md).

Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. This ADR is a decision record. When it was written nothing in it was built; what has been built since is under "Consequences of F3" and "Consequences of F4". Nothing has been tried on a real object or printed. No accuracy or fit claim is made.

## Status

- **Accepted for the box case, 2026-12-18:** an object whose outline from above is a rectangle with rounded corners.
- **Proposed for general polygons, 2026-12-18:** the owner named any polygon as the goal; the design for it (decision 9) is not settled and is not accepted here.

Docs only, plus one JVM test that pins how today's four-corner path behaves (decision 4). No code of the new flow exists when this ADR is written. Build steps F2 to F4 are listed under "Build order". Since then F2 and F3 have been built as library code and F4 as the flow in the app; what they showed is under "Consequences of F3" and "Consequences of F4". None changes the status above: F4 lets an outline that is not a box through as an experimental path and says so on screen, which does not accept decision 9.

## Owner decisions (2026-12-18)

Typed by the owner in the working session of 2026-12-18 and relayed to the author of this ADR. Only what the three quoted sentences say is recorded as an owner decision. Everything this ADR adds to them is listed under "Project decisions that are not owner statements" and is not attributed to the owner.

1. The goal, as first stated: "Take a picture of what I want to measure and print; ultimately use the caliper to add some other measurements and then auto-generate the design."
2. How the owner sees the input: "in my mind i would tap on all the corners / outlines of a photo / ar mode and then you would compute what you could and then i would finish with exact measurements from the caliper".
3. Order of work: "any polygon, but start with the box." The same message said to proceed without further check-ins.

Read as decisions:

| # | Decision | Source |
|---|---|---|
| O-1 | The owner **taps** the corners and the outline on a photo. | Owner, item 2 |
| O-2 | The app computes what it can from the taps. | Owner, item 2 |
| O-3 | The owner then **finishes with exact caliper measurements**. | Owner, items 1 and 2 |
| O-4 | Any polygon outline is the goal; the **box with rounded corners comes first**. | Owner, item 3 |

### Project decisions that are not owner statements

The owner did not type these. They are this ADR's own decisions, each with its basis, and the owner can overrule any of them.

| # | Decision | Basis |
|---|---|---|
| P-1 | AR is **not a source of size** in this flow. | The ARCore scale attempt of 2026-12-13 (DEMONSTRATED as a failed attempt: no stable plane, edge lengths unusable; results doc) and the project record (STATUS.md "dropped"; ADR-0002; ADR-0015 alternatives). The owner's sentence names "photo / ar mode" as a place to tap and says nothing for or against AR as a source of size. No owner statement excludes AR. |
| P-2 | Automatic detection is an **optional helper**, not the primary input (decision 2). | An inference from O-1 (the owner described tapping, not detection) and from the detector's state (synthetic images only). The owner did not rule on detection. |
| P-3 | The first build step is the box on the generator that exists, which makes a **shell around the object** (PHOTO_FIRST_DESIGN section 5, option A). | Chosen by the author because it is the smallest step that reuses built code. The owner said "start with the box" and did not say what is to be printed from it (see Open questions). |

**Not decided, and not guessed here:**

- Whether AR is wanted at all, as a place to tap or otherwise (the owner's sentence mentions "ar mode"). P-1 only says no size is taken from it.
- What is printed from a tapped outline: a shell around the object, the object's own shape, or both. This is open for the box as well as for polygons.

- Whether the photo is kept inside the project (OQ-44). Until the owner decides, the default in decision 6 applies.
- Template priority beyond boxy objects (OQ-21).
- What is printed from a general polygon outline (see Open questions).

## Context

- VERIFIED (read of `feature/projects/.../SketchOnPhoto.kt` and `perception/shape/.../PhoneFrame.kt`, 2026-12-18): the phone-case sketch already lets the user tap four corners; the picture is straightened from them by a homography and the corner radius is then read from the straightened picture. So the box case has a starting point in the code. It is DEMONSTRATED on synthetic images only and has never been confirmed on a real photo (STATUS.md).
- VERIFIED (STATUS.md): in the wizard today the sketch's millimetre scale comes from the phone length and width typed as a guess (ASSUMED), not from confirmed readings. ADR-0015 item 1 asks for confirmed readings. This ADR holds the new flow to item 1.
- VERIFIED (read of `export/.../CaseSketch.kt`, `CaseMesh.kt`): the case generator takes a length, width, thickness, one corner radius, rectangular cut-outs and an edge bump-out (ADR-0017, merged as PR #128). Its outline is a rounded rectangle. It has no polygon outline.
- STATUS.md "Not done yet" lists polygon cut-outs (more than four tap points) as not built.
- Automatic outline detection (Otsu segmentation in `ShapeProposer`, `PhoneOutline`) exists and is DEMONSTRATED on synthetic images only. PHOTO_SKETCH_PLAN section 6 names gloss, shadows and patterned tables as likely failures (HYPOTHESIS, no real photo processed).
- Project rules: vision output is never MEASURED (DATA_MODEL I-4); a proposal is never silently applied; `foss` has no network, no Google services and no analytics; share-export strips EXIF.

## Decision

1. **Tap the outline (O-1).** The user takes or picks one photo from above and taps the outline's corners in order. For the box: four corners, then the corner rounding (decision 8). The taps are the input of record. They are kept as raw points in picture coordinates together with the picture's pixel size, so every derived number can be recomputed (measurement honesty: raw input is preserved). Editing a tap makes a new revision; removing one is a retraction (I-1).
2. **Detection is an optional helper (P-2, a project decision).** The app may offer a detected outline or snap a tap to a nearby edge. Such a suggestion is PROPOSED until the user accepts, moves or rejects it, and the flow must work with detection switched off or failing. Nothing detected is applied silently (ADR-0013 item 1).
3. **The app computes what it can (O-2), and labels all of it ESTIMATED.** From the taps: the straightened outline, the corner radius, the outline's proportions, and the position and size of tapped features in the plane of the photo. Each is value class `ESTIMATED` with `PLACEHOLDER` uncertainty and a basis text naming the taps and the readings used for scale. None is ever `MEASURED`, none counts toward "determined", and none is shown with more digits than a tap can carry (display resolution is not accuracy).
4. **Scale comes only from confirmed caliper readings (ADR-0015 item 1). For the box these are two: length and width.**
   - **Straightening uses both readings.** The four corner taps are mapped onto a rectangle of the confirmed length by the confirmed width with a homography, as `PhoneFrame.fromCorners` does today. Both readings are inputs of that mapping; neither is a check. The box needs both anyway, so this adds no reading.
   - **Why not "one reading sets the scale, a second checks it".** An earlier draft of this ADR said that. It does not hold for the straightened box, for two reasons. First, a homography from a convex quadrilateral onto a rectangle of any chosen length and width always exists, so once the picture is straightened there is nothing left to compare a second reading with (DEMONSTRATED for today's code in `PhoneFrameTest.cornerTapsAcceptAnyConvexQuadAndAnyReadingsWithNoTiltCheck`: a strongly tilted quadrilateral is accepted with any pair of readings). Second, in a photo that is not from straight above the millimetres per pixel differ across the picture, so one reading cannot give one scale without the camera's intrinsics, which this flow does not use.
   - **Tilt check on the raw taps, before straightening.** The check is computed from the tapped pixel positions as they were tapped, plus the two confirmed readings. It is not computed on the straightened picture. Two numbers:
     - (a) *opposite sides*: for each pair of opposite sides of the tapped quadrilateral, the percent difference of their pixel lengths. Needs no reading.
     - (b) *the two scales*: mean pixel length of the long sides divided by the confirmed length, against mean pixel length of the short sides divided by the confirmed width, as a percent difference. This is the quantity `PhoneFrame.build` calls skew.

     A rectangle photographed from straight above gives zero for both, up to tap error and lens distortion. If either exceeds its gate, the app says so in plain words and offers to re-tap or to retake the photo from straight above. It does not average, does not adjust a reading and does not pick silently.
   - **What the check is for.** The homography already removes the tilt of a flat rectangle, so the check is not needed for that. It is a guard for what the homography does not correct, all of which grow with tilt or show up as a disagreement: taps on the top face of a thick object while the readings are of the body (thickness parallax), corner taps on a rounded outline (the corner of a rounded rectangle is a guessed point), a mistyped or swapped reading, and a corner radius read from a heavily resampled picture. That these effects matter at the sizes involved is a HYPOTHESIS; none is measured.
   - **What the check cannot see.** Any error that leaves the tapped quadrilateral looking like a rectangle of the right proportions (for example all four taps too far out by the same factor). A failing (b) says the taps and the readings disagree; it does not say which is wrong. Lens distortion is not corrected by either the homography or the check.
   - **Gate values are not fixed here.** `PhoneFrame.MAX_SKEW_PERCENT` (3 percent, a HYPOTHESIS) is used today only by `PhoneFrame.build`, the automatic-outline path. The tap path `PhoneFrame.fromCorners` has no tilt check at all and reports skew as the constant 0.0 (VERIFIED by reading, 2026-12-18, and pinned by the test named above). Whether 3 percent suits taps is unknown. F2 states the gates it uses as ASSUMED until the experiment has run.
   - Typed guesses, priors, template defaults, AR, depth and online lookups never set the scale.
   - **General polygon (proposed):** how scale and a check work for a non-rectangular outline is open (decision 9). One reading gives one scale only if the photo is assumed to be from straight above; nothing in the taps of an unknown shape can test that assumption.
5. **The caliper finishes (O-3): a needs-a-reading list.** The app lists what the taps cannot give and asks for each, one question per screen (ADR-0016): thickness, depths, how far something stands out, and any size that must fit something. For the box, the generated model's length, width and thickness **are the confirmed caliper readings**; the taps supply only the corner radius and where features sit. A caliper reading keeps its raw value and provenance as today.
6. **Photo handling.** The photo stays on the device and is processed in memory. Default until OQ-44 is decided: the photo is **discarded after use**; the project keeps only the tapped points, the picture's pixel size and the derived numbers. No network, no Google services, no analytics, in every flavour. Any image that is ever shared has EXIF stripped (`JpegStripper`), as today. A consequence of the default is stated under Consequences.
7. **Export refuses on a missing or unconfirmed reading.** If the length or the width reading or any item on the needs-a-reading list is missing or not confirmed, or the tilt check on the raw taps (decision 4) is beyond its gate, export refuses with a plain message that names what is missing and offers the step that supplies it. It never falls back to a guess, a default or a plain shape. Exports label every tap-derived value `ESTIMATED from taps on a photo` and every margin `ASSUMED`, as ADR-0015 item 5 and ADR-0017 item 6 do.
8. **Box first (O-4, accepted).** The first shape is a rectangle with rounded corners: four corner taps, the tilt check on the raw taps, straighten onto the confirmed length by width (decision 4), one corner radius. How the rounding is tapped (for example the two points where a straight side ends at one corner) is settled in F2 and stated there; the radius is ESTIMATED either way. The existing box path of the generator must stay **byte-identical** for the same inputs.
9. **General polygon (O-4, proposed, not accepted).** An ordered list of tapped vertices forms a closed, simple polygon. Validation refuses fewer than three points, repeated or collinear-only points, self-crossing outlines and an area of zero, each with a plain message. Open design points, none decided: curved edges, per-vertex rounding, how a non-rectangular outline is straightened when the photo is tilted (a homography needs four points of known shape), how scale is set and what can be checked when the true shape is unknown (decision 4, last point), and a cap on the number of vertices.
10. **No template change by tapping.** As in ADR-0015 item 4, tapped outlines and features sit outside the template and its hash (I-20), so tapping cannot change "determined" status. If a later step needs template items for the new readings, that is its own ADR (as ADR-0017 decision 4 says for the plug).
11. **No accuracy or fit claim.** Nothing has been printed. Until the experiment in PHOTO_FIRST_DESIGN section 7 has run on real photos against caliper truth, the app and the docs call tap-derived values unmeasured estimates. Fit constants stay ASSUMED until a print.

## Relation to earlier ADRs

- **ADR-0013** (Proposed) is neither accepted nor superseded. It concerns ranked template proposals from a part on a printed board. This flow needs no board and no template proposer. ADR-0013 item 3 ("deterministic 2D analysis first") is not the primary input of this flow; detection is a helper (decision 2). Accepting or dropping ADR-0013 remains the owner's call (OQ-44).
- **ADR-0015** stays in force. Item 1 (scale only from confirmed readings) is applied strictly; the wizard's present use of typed sizes for the sketch scale does not carry over to this flow.
- **ADR-0016** is not contradicted: the entry is one more start on Home, one question per screen.
- **ADR-0017** is unchanged; a bump-out remains a feature on the box.
- **ADR-0002, ADR-0003:** unchanged; AR and depth give no size here (P-1).

## Build order

Each step is its own reviewed PR. None is started when this ADR is written. (Later: F2 merged as PR #131; F3 as PR #132, see "Consequences of F3"; F4 built, see "Consequences of F4".)

| # | Step | Module | Test |
|---|---|---|---|
| F1 | This ADR and the docs | docs | review |
| F2 | Polygon outline from taps: validation (decision 9 list), tilt check on the raw taps of the four-corner box (decision 4, both numbers), straighten onto the confirmed length by width, rounded-corner estimate. Pure Kotlin, no Android imports | `perception/shape` | JVM: synthetic taps with known truth; raw taps of a tilted view trip the check and taps from straight above pass it; a wrong reading trips number (b); each refusal has its message; when the check passes, the straightened box equals `PhoneFrame.fromCorners` for the same taps and readings |
| F3 | Generator from a polygon outline | `export` | JVM: the box path is byte-identical to today's output (hash test as in ADR-0017); closed, manifold mesh for a polygon; refusals |
| F4 | Wizard flow "Photograph something", the needs-a-reading list, persistence, device check | `feature/projects`, `session`, `project` | reducer and session tests; export refused while a reading is missing; reopen restores taps; run on the attached device and say exactly what was looked at |

Persistence in F4 follows PROJECT_FORMAT 5.1 and 5.2. Whether it needs a format version bump and a raised `minReaderVersion` is decided when it is built (ADR-0017 is the precedent); no version is invented here.

## Alternatives considered

| Alternative | Why not (now) |
|---|---|
| Automatic detection first | The owner described tapping (O-1). The detector has only seen synthetic images; gloss, shadows and patterned backgrounds are expected to break it (HYPOTHESIS, PHOTO_SKETCH_PLAN section 6). A wrong automatic outline has to be corrected by hand anyway, so tapping is the path that always works. Kept as an optional helper (decision 2, P-2). |
| AR (ARCore) for scale or size | Tried on 2026-12-13: no stable plane, mixed hit kinds, edge lengths of 67 to 814 mm for a 115.49 x 75.70 mm phone (DEMONSTRATED as a failed attempt, not as a limit of ARCore). Proprietary and outside `foss` (ADR-0002). Depth cannot resolve features under about 100 mm (ADR-0003, FEATURE_RECOGNITION). Excluded as a source of size by this ADR (P-1, a project decision; the owner has not ruled on AR). |
| Vision-language model reads the photo | Weak at sizes; the on-device option depends on Google services and so cannot be in `foss`; a network model breaks the privacy rule (ADR-0013 alternatives, sources S20, S21 cited there). FUTURE at most, proposal only, never a source of size. |
| Scale from a reference object in the photo (card, printed bar) | New vision code and a second thing to keep flat in the frame; backlog LF-18, HYPOTHESIS. The caliper is already in the user's hand. |
| One reading sets millimetres per pixel, a second reading is the check (an earlier draft of this ADR) | Vacuous once the box is straightened and wrong under perspective without camera intrinsics (decision 4). Replaced by two readings as inputs plus a tilt check on the raw taps. |
| Scale from typed guesses (as the wizard sketch does today) | A guess is ASSUMED; it would let an unmeasured number size the model. Contradicts ADR-0015 item 1. |
| Type every number, no photo | Always available as the fallback, but gives no outline shape, radius or feature positions. |

## Consequences

Positive:

- One input method that does not depend on lighting, surface or a detector. The box case reuses code that exists.
- Sizes that decide fit come from the caliper with provenance; the picture only proposes shape.
- Offline and the same in every flavour.

Negative and costs:

- More taps than automatic detection would need when detection works. How many is unmeasured.
- Tap accuracy is limited by finger size, zoom and where the user thinks a rounded corner ends. The size of that error is UNVERIFIED. HYPOTHESIS: a magnifier or zoom while dragging a point is needed; not designed here.
- With the photo discarded by default (decision 6), the taps cannot be shown on their picture again after the session ends, and nobody can re-check a tap against the picture later. The points and numbers remain. This is the provenance cost of the privacy default and is the substance of OQ-44.
- Tilt and lens distortion: four corner taps correct a tilted rectangle, but only on the assumption that the object really is a rectangle. Lens distortion is uncorrected (size of effect UNVERIFIED). The tilt check on the raw taps (decision 4) is the only guard; what it cannot see is listed there.
- Thickness parallax: taps on the top face of a thick object and on the table plane are at different scales (PHOTO_SKETCH_PLAN section 1, derived, not measured). The flow must say which face to tap.
- A general polygon cannot be straightened from its own taps without knowing its true shape (decision 9). That is why only the box is accepted.
- The tilt check adds no reading for the box (length and width are needed anyway), but it can refuse a tilted photo that the homography alone would have straightened. How often that happens is unmeasured.

### Consequences of F3 (added 2026-12-18, when the generator was built)

F3 is library code in `export`; the app does not call it. It was tested on the JVM with made-up outlines only. Nothing was printed, opened in a slicer or run in OpenSCAD, and general polygons stay Proposed.

- **A shell, as a project choice.** F3 builds a shell around the outline because that is the generator that exists (P-3). It does not settle what the owner wants printed from an outline; that question stays open for every shape.
- **Module boundary.** `export` may not depend on `perception/shape` (ARCHITECTURE section 5). F3 therefore has its own small input types that mirror F2's point and reading types. The mapping from F2's scaled outline is left to the session layer in F4 and is not written.
- **Decision 7 is enforced at the generator for the readings it sees:** the height and the readings that set the scale must be accepted caliper readings, or the export refuses with a plain message. The tilt-check refusal of decision 7 is not in F3: it belongs to F2's result and the F4 flow.
- **Corner rounding comes from the offsets, plus one more ASSUMED radius for the corners an offset leaves sharp.** A convex corner of the outline gets radius fit (0.3 mm) in the pocket and fit + wall (1.9 mm) outside; both follow from ASSUMED constants. An offset leaves the other corners sharp: a reflex corner in the pocket and in the outer wall, and a convex corner in the top opening. Those are rounded with `CaseDesign.OUTLINE_ROUND` = 0.45 mm, which is 1.5 steps of the 0.3 mm mesh. It is ASSUMED, it is not a fit value, and it was chosen for the mesh (see "Sharp corners" below), not from a print. The pocket and the outer shape are grown by that much more and shrunk back, so the pocket only gets larger and material is only added outside. The top opening is shrunk by that much more and grown back, so the rim covers more of a pointed corner: at an 18 degree corner the opening ends 5.56 mm from the tip instead of 3.16 mm (computed, not measured on a part). The tapped polygon itself is not rounded, so the pocket always holds the tapped polygon grown by the fit. A rounded corner of the object has to be tapped as several points. Per-vertex rounding (decision 9) is still open and not built.
- **An outline too narrow for a top opening is refused.** The opening is the outline shrunk by lip - fit + 0.45 = 0.95 mm. When no part of the outline is wider than 1.9 mm nothing is left of it, and the case would be a closed box around the object. Review found that such a case was written without a warning for a thin outline lying at an angle (the smallest-side limit looks at the bounding box only); it is now refused with a plain message (JVM-tested). Still open: a wide outline with a part narrower than 1.9 mm is built, and the rim closes over that part. Whether the object can then be put in is not checked and UNVERIFIED.
- **Side features are limited to one straight edge.** A side cut-out or a bump-out is placed on the nearest edge and cut square to it. It is refused when it would run past the end of that edge or come within fit + wall of another wall. So on an outline with a tapped rounding, an opening across the rounding cannot be made. The box path keeps its own rule and is unchanged.
- **Byte identity.** With no outline every output equals what `main` gave before F3 (pinned SHA-256 of meshes, scripts and whole bundles). The box path still uses the rounded-rectangle code.
- **A rectangle as an outline is not the box path.** It agrees with the box path at corner radius 0 to within one mesh step (0.3 mm) vertex to vertex, 0.02 mm on the bounding box and 0.1 % in volume. A box with rounded corners stays on the box path (decision 8).
- **Sharp corners needed two repairs, and one limit stays open.** First: a sharp corner of the field on a grid point gives mesh vertices on one spot and triangles of zero area. The outline path joins such vertices; the box path is not touched. Second, found in review: joining was not enough. A plain triangle with corners of about 48, 62 and 70 degrees did not give a closed surface ("6 directed edge(s) used more than once") until the corners the offsets leave sharp were rounded with the 0.45 mm above; a sharp corner narrower than about a mesh step puts two sheets of the surface in one grid cell. The outline case is checked to be one closed surface before it is written, and the export refuses otherwise. What is not shown: after the rounding no outline tried at the export step (0.3 mm) fails the check, so the refusal path itself is untested, and nothing is proved for every outline. At a coarser step (0.5 mm, which the export does not use) 3 of 500 made-up outlines with a corner of a few degrees still failed: the pocket's 0.3 mm corner radius is then under one step. The check counts no shells, so it does not see a closed cavity; the narrow-outline refusal above is what covers that case.
- **Limits are ASSUMED:** 3 to 64 points, neighbouring points at least 0.5 mm apart, sides 5 to 250 mm (of the bounding box), height 1 to 100 mm, at most 40 million grid points. None comes from data. The memory guard was not tried on a device.
- **Time:** 521 to 603 ms on the JVM for a ten-sided outline the size of a phone (154 x 75 x 10 mm), two runs, after the corner rounding; the simplify budget was not hit. Before the rounding it was 537 to 834 ms over five runs. Two runs are too few to say the rounding costs or saves time. No device timing (UNVERIFIED; a phone is much slower).

### Consequences of F4 (added 2026-12-18, when the flow was built)

F4 is the flow "Photograph something" in the app (Home and Library menu). It was tested on the JVM with made-up taps. What was seen on a device is in STATUS.md "F4". No real object was measured with it and nothing was printed.

Built:

- **Four steps, one question each:** photo (take or pick), tap the outline, the needs-a-reading list, make the case. The list is computed by a pure function from the saved taps and the readings (`PhotoOutline.evaluate`); the same function gives the export's refusal sentences, so the list and the refusal cannot disagree.
- **The project is a `block`.** The session ties every reading to a plan item of a template, so the three readings are the block's length, width and thickness. For the box that is what they are (side A is the pair of sides longer in the picture; when the first reading is the smaller one the frame is turned a quarter). For an outline that is not a box, "length" is the reading on the edge that sets the scale and "width" the one that checks it. That is a wart, not a design: the block is then not the object. The export therefore writes only the outline case (`outlineOnly`), relabels the two readings in `readings.csv`, says in `export.json` that the block is not the object (`model.describesObject` false, a `meaning` on each parameter; second review of PR #133), and the Library opens such a project in this flow, not in the measure screen. A proper answer needs a template or a reading kind for "length of this edge"; not designed here (OQ-21 is not decided).
- **The box goes through the rounded-rectangle generator** (decision 8), with the radius from the rounding taps or 0 for corners tapped sharp (ASSUMED, said on screen). F3 is used only for an outline that is not a box.
- **Decision 7 is enforced in the session:** export is refused with a plain sentence while a reading is missing or not confirmed, when the tilt check fails, and when a marked feature cannot be built or lacks its number.
- **Persistence, format 1.2** (MINOR, additive; PROJECT_FORMAT 5.2a): raw taps and marks as features outside the template (`tap-outline`, `tap-mark-N`), the derived outline in mm as `tap-outline-derived` at export; all ESTIMATED with PLACEHOLDER uncertainty; readings are MEASURED captures. A project with a tapped outline gets `minReaderVersion` 1.2, so an older app refuses it and cannot export the bare block.
- **The photo is not kept** (decision 6, the default while OQ-44 is open): process memory only, never in the project, gone after process death; the taps stay.
- **A side reading stays on the edge it was taken on** (added after review of PR #133). The two side readings sit on the block's length and width items; which outline edge each belongs to is worked out from the saved outline. So the session refuses to save an outline that would put side A or side B on another edge while that side has a reading, confirmed or not (`PhotoOutline.movedSides`: another picture size, another number of points or corners, another kind of shape, the other pair of a box becoming the longer one in the picture, or another edge chosen or now suggested). The flow asks first; if the owner goes on, those readings are rejected as retakes in the same command (kept in the ledger with the reason, after the outline revision they were taken on) and asked for again. The height is not bound to an edge and stays. Limit: a point that is only moved keeps the edge numbers and the chosen edges (the tap screen drops a chosen edge only when a point is added or removed), so the readings stay; that the moved point still marks the same corner of the object cannot be seen from taps, and only the scale check tests it. The edge is not written into the reading's own record; it follows from the outline revision that was current when the reading was taken.
- **The picture in memory belongs to one draft.** It is held under a token that the draft carries and is shown only to that draft, so a picture from other work is never drawn under another project's points (two photos from one camera have the same pixel size). A project opened from the Library has no picture.
- **A draft with work that is in no project is not replaced without a question** when a saved project with a tapped outline is opened from Home or the Library; the draft of that same project is continued as it is.
- **Module rule:** `session` depends on `perception:shape`; its public types are its own.

Not built, or built less than the task named:

- **Feature readings are not captured readings.** "How far it sticks out" is a number the owner types, stored with the mark as an estimate (the E1 precedent). The size of an opening comes only from the dragged box. Storing these as captures with provenance needs plan items that the block template does not have.
- **BACK-kind bump-outs** and a second bump-out: not built (as in E1).
- **Side cut-outs and bump-outs across a rounding or a corner** are refused by the generator with its message; the flow shows the refusal and does not work around it.
- **General polygons beyond this:** curved edges, per-vertex rounding, any check that the photo was taken from straight above. The path stays experimental and Proposed.
- No zoom or magnifier while tapping; no automatic detection as a helper; the measure screen is not relabelled for a project whose outline is not a box.

Time on the JVM, whole export including storing, two runs each (not a benchmark; the second while the whole build ran in parallel): 1023 and 1709 ms for a box outline 150 x 70 x 9 mm with rounded corners and one opening, 1249 and 2026 ms for an L-shaped outline 120 x 90 x 12 mm. No device timing.

## Revisit if

- The real-photo experiment shows tap-derived radius or positions too poor to be useful even as estimates.
- The owner decides OQ-44 (keep the photo) or OQ-21 (template priority).
- The tilt check rejects good photos often (gate too tight) or passes bad ones (too loose).
- The owner states what is to be printed from the box, or rules on AR or on detection (P-1 to P-3).
- An AR view is wanted as a tapping surface only.

## Recommendations

1. Build F2, F3 and F4 in that order, box only, each as its own reviewed PR with the tests listed.
2. Run the box flow on a real photo on the attached device in F4 and record exactly what was seen; it would be the first real photo the sketch code has met.
3. Run the experiment of PHOTO_FIRST_DESIGN section 7 before any wording implies the estimates are reliable; set the check gate and the margins from its data.
4. Print one box-shaped piece before widening to polygons, so the fit constants have data.
5. Write the polygon design (decision 9) as an amendment or a new ADR once the box flow has run on real objects.

## Open questions / unverified

- OQ-44: keep the photo in the project or discard it. Owner decision; the default above is a default, not a decision.
- OQ-21: template priority beyond boxy objects. Owner decision; not guessed.
- What is printed from the outline: a shell around the object (what the existing case generator makes), the object's own shape, or both. The owner asked how to measure "something other than a phone case"; which output is wanted is not stated, for the box or for any other shape. The box path of F3 reuses the existing shell generator as a project choice (P-3), not as an owner decision; F3 is written as "generator from a polygon outline" and must not assume the answer for non-box shapes.
- Whether an AR view is wanted as a place to tap, with no size taken from it. The owner's sentence mentions "ar mode"; nothing is built or planned for it. That AR gives no size is a project decision (P-1); the owner has not confirmed or rejected it.
- Which objects the owner will try first after the box.
- How the corner rounding is tapped, and whether one radius for all four corners is enough.
- The gate values of the tilt check, and whether its two numbers are the right ones: ASSUMED until the experiment. Whether the check should block export or only warn is decided here as blocking (decision 7) without data.
- Tap accuracy on a real device and photo: UNVERIFIED. No real photo has been processed by any of the sketch code.
- Lens distortion and thickness parallax: sizes of the effects UNVERIFIED.
- Whether persistence needs a project format version bump: decided in F4: yes, 1.2 (MINOR), with `minReaderVersion` 1.2 on projects that hold a tapped outline.
- Which template or reading kind an outline that is not a box should use in place of the block (see "Consequences of F4"): open, tied to OQ-21.
- Whether the size of an opening and "how far it sticks out" should be captured caliper readings: not built in F4; needs plan items outside the block template.
- Whether the existing wizard sketch (scale from typed sizes) should move to confirmed readings as well: not changed by this ADR.
- ADR-0013 and ADR-0015 still carry the status Proposed although parts of ADR-0015 are built; reconciling their status lines is the owner's call.
