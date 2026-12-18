# ADR-0018: Tap the outline on a photo, then finish with the caliper

Date: 2026-12-18. Related: ADR-0001 (caliper-authoritative dimensions, PLACEHOLDER uncertainty), ADR-0002, ADR-0003, ADR-0013 (photo-assisted template proposals, Proposed), ADR-0015 (photo-sketched case features), ADR-0016 (wizard and three tabs), ADR-0017 (bump-out), DATA_MODEL I-1, I-4, I-20, [PHOTO_FIRST_DESIGN.md](../PHOTO_FIRST_DESIGN.md), [PHOTO_SKETCH_PLAN.md](../PHOTO_SKETCH_PLAN.md), [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5, [results/2026-12-13-arcore-scale-spike.md](../results/2026-12-13-arcore-scale-spike.md).

Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. This ADR is a decision record. Nothing in it is built, run on a device, tried on a real photo or printed. No accuracy or fit claim is made.

## Status

- **Accepted for the box case, 2026-12-18:** an object whose outline from above is a rectangle with rounded corners.
- **Proposed for general polygons, 2026-12-18:** the owner named any polygon as the goal; the design for it (decision 9) is not settled and is not accepted here.

Docs only. No code exists for this ADR when it is written. Build steps F2 to F4 are listed under "Build order".

## Owner decisions (2026-12-18)

Typed by the owner in the working session of 2026-12-18 and relayed to the author of this ADR. They are recorded as owner decisions, not as findings.

1. The goal, as first stated: "Take a picture of what I want to measure and print; ultimately use the caliper to add some other measurements and then auto-generate the design."
2. How the owner sees the input: "in my mind i would tap on all the corners / outlines of a photo / ar mode and then you would compute what you could and then i would finish with exact measurements from the caliper".
3. Order of work: "any polygon, but start with the box." The same message said to proceed without further check-ins.

Read as decisions:

| # | Decision | Source |
|---|---|---|
| O-1 | The primary input is **tapping** the corners and the outline on a photo. Automatic detection is not the primary input. | Owner, item 2 |
| O-2 | The app computes what it can from the taps. | Owner, item 2 |
| O-3 | The owner then **finishes with exact caliper measurements**. | Owner, items 1 and 2 |
| O-4 | Any polygon outline is the goal; the **box with rounded corners comes first**. | Owner, item 3 |
| O-5 | AR is **not a source of size**. | The owner's sentence names "photo / ar mode"; the task that ordered this ADR records AR as excluded by the owner. The evidence is the ARCore scale attempt of 2026-12-13 (DEMONSTRATED: no stable plane, edge lengths unusable; results doc) and the existing project record (STATUS.md "dropped"; ADR-0015 alternatives). Whether an AR view is ever wanted only as a place to tap, with no size taken from it, is an open question below. |

**Not decided, and not guessed here:**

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
2. **Detection is an optional helper.** The app may offer a detected outline or snap a tap to a nearby edge. Such a suggestion is PROPOSED until the user accepts, moves or rejects it, and the flow must work with detection switched off or failing. Nothing detected is applied silently (ADR-0013 item 1).
3. **The app computes what it can (O-2), and labels all of it ESTIMATED.** From the taps: the straightened outline, the corner radius, the outline's proportions, and the position and size of tapped features in the plane of the photo. Each is value class `ESTIMATED` with `PLACEHOLDER` uncertainty and a basis text naming the taps and the readings used for scale. None is ever `MEASURED`, none counts toward "determined", and none is shown with more digits than a tap can carry (display resolution is not accuracy).
4. **Scale comes only from confirmed caliper readings (ADR-0015 item 1).**
   - The user chooses **one edge** of the tapped outline and measures it with the caliper. That confirmed reading sets millimetres per pixel.
   - A **second confirmed reading** on a different edge is the **check**. The app compares it with the length the first reading predicts for that edge. If they disagree by more than a gate, the app says so in plain words and offers to re-tap or retake the photo from straight above. It does not average the two and does not pick one silently.
   - The gate value is not fixed here. `PhoneFrame.MAX_SKEW_PERCENT` is 3 percent today and is a HYPOTHESIS; F2 states the value it uses as ASSUMED until the experiment has run.
   - Typed guesses, priors, template defaults, AR, depth and online lookups never set the scale.
   - For the box, the two edges are length and width, which the box needs anyway.
5. **The caliper finishes (O-3): a needs-a-reading list.** The app lists what the taps cannot give and asks for each, one question per screen (ADR-0016): thickness, depths, how far something stands out, and any size that must fit something. For the box, the generated model's length, width and thickness **are the confirmed caliper readings**; the taps supply only the corner radius and where features sit. A caliper reading keeps its raw value and provenance as today.
6. **Photo handling.** The photo stays on the device and is processed in memory. Default until OQ-44 is decided: the photo is **discarded after use**; the project keeps only the tapped points, the picture's pixel size and the derived numbers. No network, no Google services, no analytics, in every flavour. Any image that is ever shared has EXIF stripped (`JpegStripper`), as today. A consequence of the default is stated under Consequences.
7. **Export refuses on a missing or unconfirmed reading.** If the scale reading, the check reading or any item on the needs-a-reading list is missing or not confirmed, or the check disagrees beyond the gate, export refuses with a plain message that names what is missing and offers the step that supplies it. It never falls back to a guess, a default or a plain shape. Exports label every tap-derived value `ESTIMATED from taps on a photo` and every margin `ASSUMED`, as ADR-0015 item 5 and ADR-0017 item 6 do.
8. **Box first (O-4, accepted).** The first shape is a rectangle with rounded corners: four corner taps, straighten, one corner radius. How the rounding is tapped (for example the two points where a straight side ends at one corner) is settled in F2 and stated there; the radius is ESTIMATED either way. The existing box path of the generator must stay **byte-identical** for the same inputs.
9. **General polygon (O-4, proposed, not accepted).** An ordered list of tapped vertices forms a closed, simple polygon. Validation refuses fewer than three points, repeated or collinear-only points, self-crossing outlines and an area of zero, each with a plain message. Open design points, none decided: curved edges, per-vertex rounding, how a non-rectangular outline is straightened when the photo is tilted (a homography needs four points of known shape), which edges may carry the scale and the check, and a cap on the number of vertices.
10. **No template change by tapping.** As in ADR-0015 item 4, tapped outlines and features sit outside the template and its hash (I-20), so tapping cannot change "determined" status. If a later step needs template items for the new readings, that is its own ADR (as ADR-0017 decision 4 says for the plug).
11. **No accuracy or fit claim.** Nothing has been printed. Until the experiment in PHOTO_FIRST_DESIGN section 7 has run on real photos against caliper truth, the app and the docs call tap-derived values unmeasured estimates. Fit constants stay ASSUMED until a print.

## Relation to earlier ADRs

- **ADR-0013** (Proposed) is neither accepted nor superseded. It concerns ranked template proposals from a part on a printed board. This flow needs no board and no template proposer. ADR-0013 item 3 ("deterministic 2D analysis first") is not the primary input of this flow; detection is a helper (decision 2). Accepting or dropping ADR-0013 remains the owner's call (OQ-44).
- **ADR-0015** stays in force. Item 1 (scale only from confirmed readings) is applied strictly; the wizard's present use of typed sizes for the sketch scale does not carry over to this flow.
- **ADR-0016** is not contradicted: the entry is one more start on Home, one question per screen.
- **ADR-0017** is unchanged; a bump-out remains a feature on the box.
- **ADR-0002, ADR-0003:** unchanged; AR and depth give no size here.

## Build order

Each step is its own reviewed PR. None is started when this ADR is written.

| # | Step | Module | Test |
|---|---|---|---|
| F1 | This ADR and the docs | docs | review |
| F2 | Polygon outline from taps: validation (decision 9 list), straighten for the four-corner box, scale from one reading, check against a second, rounded-corner estimate. Pure Kotlin, no Android imports | `perception/shape` | JVM: synthetic taps with known truth, tilted taps trip the check, each refusal has its message, box result matches the existing four-corner path |
| F3 | Generator from a polygon outline | `export` | JVM: the box path is byte-identical to today's output (hash test as in ADR-0017); closed, manifold mesh for a polygon; refusals |
| F4 | Wizard flow "Photograph something", the needs-a-reading list, persistence, device check | `feature/projects`, `session`, `project` | reducer and session tests; export refused while a reading is missing; reopen restores taps; run on the attached device and say exactly what was looked at |

Persistence in F4 follows PROJECT_FORMAT 5.1 and 5.2. Whether it needs a format version bump and a raised `minReaderVersion` is decided when it is built (ADR-0017 is the precedent); no version is invented here.

## Alternatives considered

| Alternative | Why not (now) |
|---|---|
| Automatic detection first | The owner chose tapping (O-1). The detector has only seen synthetic images; gloss, shadows and patterned backgrounds are expected to break it (HYPOTHESIS, PHOTO_SKETCH_PLAN section 6). A wrong automatic outline has to be corrected by hand anyway, so tapping is the path that always works. Kept as an optional helper (decision 2). |
| AR (ARCore) for scale or size | Tried on 2026-12-13: no stable plane, mixed hit kinds, edge lengths of 67 to 814 mm for a 115.49 x 75.70 mm phone (DEMONSTRATED as a failed attempt, not as a limit of ARCore). Proprietary and outside `foss` (ADR-0002). Depth cannot resolve features under about 100 mm (ADR-0003, FEATURE_RECOGNITION). Recorded as excluded as a source of size (O-5). |
| Vision-language model reads the photo | Weak at sizes; the on-device option depends on Google services and so cannot be in `foss`; a network model breaks the privacy rule (ADR-0013 alternatives, sources S20, S21 cited there). FUTURE at most, proposal only, never a source of size. |
| Scale from a reference object in the photo (card, printed bar) | New vision code and a second thing to keep flat in the frame; backlog LF-18, HYPOTHESIS. The caliper is already in the user's hand. |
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
- Tilt and lens distortion: four corner taps correct a tilted rectangle, but only on the assumption that the object really is a rectangle. Lens distortion is uncorrected (size of effect UNVERIFIED). The second reading is the only guard, and it checks one direction only.
- Thickness parallax: taps on the top face of a thick object and on the table plane are at different scales (PHOTO_SKETCH_PLAN section 1, derived, not measured). The flow must say which face to tap.
- A general polygon cannot be straightened from its own taps without knowing its true shape (decision 9). That is why only the box is accepted.
- Requiring the check reading costs one more measurement on every object.

## Revisit if

- The real-photo experiment shows tap-derived radius or positions too poor to be useful even as estimates.
- The owner decides OQ-44 (keep the photo) or OQ-21 (template priority).
- The check reading rejects good photos often (gate too tight) or passes tilted ones (too loose).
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
- What is printed from the outline: a shell around the object (what the existing case generator makes), the object's own shape, or both. The owner asked how to measure "something other than a phone case"; which output is wanted is not stated. F3 is written as "generator from a polygon outline" and must not assume the answer for non-box shapes.
- Whether an AR view is wanted as a place to tap, with no size taken from it. The owner's sentence mentions "ar mode"; nothing is built or planned for it.
- Which objects the owner will try first after the box.
- How the corner rounding is tapped, and whether one radius for all four corners is enough.
- The check gate value and whether a single check direction is enough: ASSUMED until the experiment.
- Tap accuracy on a real device and photo: UNVERIFIED. No real photo has been processed by any of the sketch code.
- Lens distortion and thickness parallax: sizes of the effects UNVERIFIED.
- Whether persistence needs a project format version bump: decided in F4.
- Whether the existing wizard sketch (scale from typed sizes) should move to confirmed readings as well: not changed by this ADR.
- ADR-0013 and ADR-0015 still carry the status Proposed although parts of ADR-0015 are built; reconciling their status lines is the owner's call.
