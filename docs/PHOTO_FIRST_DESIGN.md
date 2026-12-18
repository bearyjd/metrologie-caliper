# Photo-first design: photograph the object, add a few caliper readings, get a printable design

Date: 2026-12-18. Status: proposal, not built. Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. Related: ADR-0013 (photo-assisted template proposals, status Proposed), ADR-0015 (photo-sketched case features), ADR-0017 (bump-out), [PHOTO_ASSISTED_TEMPLATES.md](PHOTO_ASSISTED_TEMPLATES.md), [PHOTO_SKETCH_PLAN.md](PHOTO_SKETCH_PLAN.md), [PHONE_CASE_PLAN.md](PHONE_CASE_PLAN.md). Nothing here has been printed or tested on a real photo. No accuracy claim is made.

## 1. The owner's goal (2026-12-18)

"Take a picture of what I want to measure and print; ultimately use the caliper to add some other measurements and then auto-generate the design."

Read as a flow:

1. **Photo.** One picture of the object.
2. **Proposal.** The app proposes an outline and the features it can see (corner radius, holes, openings, an attached part such as a plug).
3. **Questions, only the ones that matter.** The app lists what the photo cannot give and asks for those caliper readings, one at a time (thickness, depths, hole diameters, how far something stands out).
4. **Design.** The app builds the model from the confirmed numbers and exports STL and OpenSCAD with the usual labels.

## 2. What exists (read from the repo and docs on 2026-12-18)

| Piece | State |
|---|---|
| Photo sketch for phone cases: outline fit, corner radius, four-corner straighten, edge snap, cut-out boxes (ADR-0015) | Built. DEMONSTRATED on synthetic images only; never run on a real photo (docs/STATUS.md). |
| Sketch saved into the project as ESTIMATED features outside the template; the case export uses it | Built, same caveat. |
| Case generator from length, width, thickness and a sketch (CaseMesh, signed-distance field) | Built, runs on the device. Fit constants are ASSUMED; nothing printed. |
| Bump-out for an attached plug (ADR-0017) | Being built as E1 (edge kind). Not merged when this was written. |
| Photo-assisted template proposals: a ranked list of at most three templates from one photo of a part on a printed board (ADR-0013, PHOTO_ASSISTED_TEMPLATES.md) | Design only. ADR status Proposed. No `TemplateProposer` in the code (grep, 2026-12-18). |

So the phone-case path already has a photo step. What the owner describes generalises it: the photo proposes, the caliper completes, the design follows.

## 3. What a photo can and cannot give

| Quantity | From one top-down photo | Needs the caliper |
|---|---|---|
| Overall outline and corner radius | Yes, as ESTIMATED, once scale is known | Confirm with length and width |
| Position and size of openings and holes in the plane of the photo | Yes, as ESTIMATED | Diameters and slot widths that must fit something |
| Scale | Only from something of known size: two confirmed caliper readings (length, width) or a printed board of verified scale | Yes |
| Thickness, depth of pockets, height of a step | No (hidden in a top view) | Yes |
| How far an attached part stands out (a plug, a boss) | No from above; a side photo might estimate it (HYPOTHESIS) | Yes (depth rod or jaws) |
| Which wall or face a feature belongs to | Partly (nearest edge rule) | The user confirms |
| Tolerance and fit | No | Chosen by the user, then checked by a print |

Rule that follows: **the photo proposes; every dimension that decides fit comes from a caliper reading with provenance.** A photo-derived value is `ESTIMATED` with `PLACEHOLDER` uncertainty and is never shown as measured (DATA_MODEL I-4, ADR-0001, ADR-0015).

## 4. Proposed flow

```
Photo -> detect outline + features (offline, pure Kotlin)
      -> app lists "needs a reading": thickness, protrusion, hole sizes ...
      -> user measures each (typed or from the caliper), one question per screen
      -> model built from confirmed numbers
      -> preview, then STL and OpenSCAD, labelled ESTIMATED / MEASURED / ASSUMED
```

- Each question names what to measure, shows where on the photo, and says which jaw to use.
- A feature the photo found stays PROPOSED until the user accepts, edits or rejects it. Nothing is silently applied (ADR-0013 item 1).
- If the photo cannot be read (glossy, low contrast, tilted), the app falls back to typing numbers and drawing on the photo, as today.

## 5. Scope decision for the owner

The case generator is already generic: it takes a length, width, thickness, a corner radius, cut-outs and now bump-outs. That fits **phones, devices and other boxy objects that go inside a printed shell or sleeve**. It does not fit parts with arbitrary 3D shape.

| Option | What it covers | Cost | Risk |
|---|---|---|---|
| A. Boxy objects with a shell (phones, remotes, dongles, small electronics) | The photo-first flow on the existing generator plus generic "feature" kinds | Medium | Low; reuses what is built |
| B. Plates and brackets with holes (ADR-0013's plate templates) | Needs a plate/bracket generator and templates | Large | Medium; touches the template priority question (OQ-21) |
| C. Any object | Needs reconstruction beyond one photo plus a few numbers | Not scoped | High; learned CAD models are research-grade and mostly non-commercial licence (FEATURE_RECOGNITION) |

Recommended: **A first.** B follows only if the owner says plates and brackets are what they reverse-engineer (OQ-21). C is FUTURE.

## 6. Proposed build order (each its own reviewed PR; none started)

| # | Step | Test |
|---|---|---|
| 1 | Generalise "phone" wording and data to "object with a shell": name, three sizes, features. Phone case stays the default preset. | Existing phone tests unchanged; byte-identical output for the phone case |
| 2 | Feature kinds beyond camera, button, port, speaker: generic opening, bump-out (E1), recess. A feature has a kind, a footprint, optional depths. | JVM geometry tests; closed, manifold mesh; validation refusals |
| 3 | "Needs a reading" list: from the detected and accepted features, the app computes which readings are missing and asks for them in order. | Reducer tests; a model with a missing reading cannot be exported |
| 4 | Photo proposals: auto-place features and propose their kind from the photo (nearest-edge rule, simple shape rules). Proposals only. | Synthetic images, then a real-photo experiment (below) |
| 5 | Side photo for protrusion (HYPOTHESIS): scale from the confirmed thickness; the result is ESTIMATED and always asks for a caliper confirmation. | Synthetic first, then real |
| 6 | Real-photo experiment and results doc; set margins from data | Owner's objects, caliper truth |

## 7. Experiment (not run)

On the owner's objects, three photo conditions (bright, dim, glossy surface) by three repeats. For each feature compare the photo estimate with the caliper reading and report the error, how often the detector found nothing, and how often the user had to correct a proposal. Success is stated before running: the claimed error is HYPOTHESIS until the table exists. Until then the app calls these suggestions unmeasured.

## 8. Rules that stay

- Photo and detector output are ESTIMATED, `PLACEHOLDER` uncertainty, never MEASURED. Caliper readings keep raw values and provenance. "Determined" is not "verified".
- Offline, pure Kotlin, all flavours. No network, no GMS or ML Kit in `foss`; no analytics. The photo stays on the device and is processed in memory; whether to keep it in the project is OQ-44. Share-export strips EXIF.
- A model with a missing or unconfirmed reading is refused at export with a plain message.
- No accuracy or fit claim until a print and Exp 20 have run.

## Recommendations

1. Finish E1 (bump-out) first; it is the first non-phone-specific feature kind and the proof that the generator can take new features.
2. Choose scope A (boxy objects with a shell) and record it as an ADR before step 1.
3. Run the real-photo experiment on the phone case early, because the sketch has never seen a real photo; do it before building proposals on top of it.
4. Print the plain phone case and a bump-out test piece before widening the feature kinds, so the fit constants have data.
5. Keep the caliper as the source for every fit-critical dimension.

## Open questions / unverified

- Scope: boxy objects first (A), plates and brackets (B), or something else? Owner decision; ties to OQ-21 and OQ-44.
- Which objects, besides the phone, does the owner want to print for first? This sets the first feature kinds after the bump-out.
- Whether to keep the reference photo inside the project (OQ-44).
- Whether a side photo can estimate protrusion at all: HYPOTHESIS, untested.
- How well the outline and feature detector work on real photos of glossy or dark objects: UNVERIFIED; only synthetic images have been used.
- Whether the build order above fits the owner's priorities after the first print.
- ADR-0013 is still Proposed; accepting, narrowing or superseding it is the owner's call.
