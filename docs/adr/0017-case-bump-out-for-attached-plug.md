# ADR-0017: Bump-out for an attached plug under a hard case

Date: 2026-12-18. Related: ADR-0015 (photo-sketched case features), ADR-0001 (PLACEHOLDER uncertainty), DATA_MODEL I-4 and I-20, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5, [PHONE_CASE_PLAN.md](../PHONE_CASE_PLAN.md).

## Status

**Accepted for the EDGE kind, 2026-12-18** (built on branch `feat/e1-bumpout-edge`; the BACK kind is **deferred and not built**). The owner chose a bump-out at the bottom edge on 2026-12-18: the plug is attached to the phone, stands out of the short end wall where the charging port is, and goes under a hard case. Originally proposed the same day.

What is decided and built (DEMONSTRATED in JVM tests only; nothing is run on a device, nothing is printed):

- Decisions 1, 2, 3, 5, 6, 7 for `EDGE`. The data model holds a `kind` (`EDGE`, `BACK`) so `BACK` can be added later without a format change; `BACK` is refused by `problems()` with the message "not built yet".
- **Clearance: `CaseDesign.BUMP_CLEARANCE` = 0.6 mm, ASSUMED, not verified by a print.** Reason for the value: twice the 0.3 mm `FIT` (the plug is rigid on a phone that already has `FIT` of play in the pocket) and FDM tolerances of a few tenths of a millimetre. A test print decides the real value.
- Protrusion limits (ASSUMED): 0.5 to 20 mm. Below 0.5 mm the bulge is inside the fit gap and the 0.3 mm mesh step; above 20 mm it is far more than a plug and most likely a unit slip (centimetres typed for millimetres). At most one bump-out per sketch.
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
- Clearance margin and the protrusion limits: values chosen above (ASSUMED); the first test print confirms or changes them.
- Print orientation and whether a chamfer removes the need for supports: HYPOTHESIS until printed. Open on purpose; nothing is built for it.
- Effect on generation time and on the simplify budget on the device: UNVERIFIED (JVM figures above only).
- The 3D preview shows the bulge (JVM test of the capped preview parse: bounds within 3 mm of the full mesh, bulge present); not looked at on a device (UNVERIFIED).
- `minReaderVersion`: resolved, 1.1 (section "Project format").
- Whether 0.6 mm clearance and the pocket height (whole phone thickness) suit the real plug: UNVERIFIED until a test piece is printed.
- The `BACK` kind: deferred; build it only if a plug ever stands out of the back.
