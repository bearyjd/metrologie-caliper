# ADR-0017: Bump-out for an attached plug under a hard case

Date: 2026-12-18. Related: ADR-0015 (photo-sketched case features), ADR-0001 (PLACEHOLDER uncertainty), DATA_MODEL I-4 and I-20, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5, [PHONE_CASE_PLAN.md](../PHONE_CASE_PLAN.md).

## Status

Proposed. Requested by the owner on 2026-12-18: the phone has a small plug that is attached to it and sticks out, and the hard case goes over it, so the case has to bulge around the plug. Nothing here is built. Nothing is printed. No accuracy or fit claim is made.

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
3. **Value classes.** The footprint is `ESTIMATED` (read from pixels and edited by hand, as in ADR-0015). The protrusion is a number the user types from a caliper depth reading. In phase 1 it is stored on the sketch as `ESTIMATED` with the basis "typed by the user from a caliper reading; not captured as a reading" and a `PLACEHOLDER` uncertainty. It is not a `Measurement` and is never shown as `MEASURED`.
4. **Phase 2, later, needs its own ADR:** capturing the plug dimensions (base length, width, protrusion, offset from the edge) as optional plan items on the phone template so they are real captures with provenance. That changes the template and its hash and so supersedes ADR-0015 item 4 for those items. Not proposed now.
5. **Validation (`problems()`):** the footprint must lie on or near the phone (the same edge slack as a cut-out), the protrusion must be finite and between limits stated in code and in the user-visible message (limits fixed at implementation, with the reason), the number of bump-outs is capped, and a bump-out may not overlap a cut-out. The export refuses with a plain message, as it does today.
6. **Export labelling.** The OpenSCAD script and the STL header say the bump-out is `ESTIMATED` and its margin `ASSUMED`; the readings export names the protrusion as typed, not measured. A case with no bump-out is byte-identical to today's.
7. **Project format.** Bump-outs are a new optional field. Per PROJECT_FORMAT 5.1 an old reader ignores unknown fields, but an old app that exports a project without showing the bump-out would silently make a case that does not fit the plug. So the format change must set `minReaderVersion` high enough that older apps refuse to export such a project (read-only view stays allowed), and the project format document gets an entry. The exact version is chosen when it is built; none is invented here.
8. **Print orientation is a recorded risk, not a decided design.** HYPOTHESIS: with the floor on the bed, a `BACK` bulge stands below the rest of the floor and needs supports or a raft shaped to it; an `EDGE` bulge overhangs the side. Options to try on a test piece: supports, or a 45 degree underside chamfer on the bulge so it prints without support. This is decided by a print, not here.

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
- Clearance margin and the protrusion limits: no values chosen yet; they come from the first test print.
- Print orientation and whether a chamfer removes the need for supports: HYPOTHESIS until printed.
- Effect on generation time and on the simplify budget: UNVERIFIED until built.
- Which `minReaderVersion` the format change needs: decided when implemented.
