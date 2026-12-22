# ADR-0019: Photo-sketch cut-outs tapped point by point

Date: 2026-12-22. Related: [ADR-0015](0015-photo-sketched-case-features.md) (photo-sketched case features), [ADR-0017](0017-case-bump-out-for-attached-plug.md), [ADR-0018](0018-tap-the-outline-photo-first-design.md), [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) section 5.2a.

Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

## Status

Proposed. It extends ADR-0015 and changes none of its items. It does not accept decision 9 of ADR-0018 (a general polygon as the object's outline), which is a separate question.

## Context

- Every cut-out of the photo sketch was a dragged box. A camera bump that is not a rectangle got an opening larger than needed. STATUS.md listed cut-outs with more than four tap points as not built.
- An opening through the back is seen from above, so its shape can be tapped. An opening in a side wall (button, port, speaker) is not: only its place and length along the wall are used, and a shape would add nothing.

## Decision

1. **Camera cut-outs only.** With Camera chosen, the sketch offers "Box" (as before) or "Tap a shape". Side openings stay boxes; a shape with another role is refused.
2. **The taps are kept as tapped,** in the order tapped, in millimetres about the phone's centre. They do not snap to edges and are not repaired. Origin `USER_DRAWN`, value class ESTIMATED, decision PROPOSED, no uncertainty recorded, as for every sketched feature (ADR-0015 item 3). The scale is that of the sketch, with the same limits.
3. **What is refused, with the reason in words:** fewer than 3 or more than 64 points; neighbouring points closer than 0.5 mm; a shape that crosses or touches itself; one that covers less than 1 square mm; one that doubles back; one that nearly surrounds a piece of the case, which would come out loose. The first check is when the user taps Finish shape; saving and exporting check again. All limits are ASSUMED. Being on the phone is judged by the shape's bounding box, with the rules for a box.
4. **The opening** is the shape grown by the same ASSUMED 1 mm margin as a box, so outward corners get a 1 mm radius. Inward corners get a radius of 0.45 mm (ASSUMED, `OUTLINE_ROUND` as in ADR-0018 step F3), which also cuts away any strip of case narrower than about 0.9 mm between two parts of the shape. The mesh and the OpenSCAD script use the same construction.
5. **A mesh that is not one closed surface is not written.** For a case with a tapped shape the mesh is checked; if it fails, the case STL and 3MF are left out with a warning and the rest of the export is made.
6. **Storage.** The `sketch-cutout-N` record gets role `cutout-polygon:ROLE` and all its points as geometry. A separate role is needed because a shape of four points would otherwise read as a box. Format version 1.3; a project needs a 1.3 reader only once it holds such a cut-out, because an older app would silently make the case without the opening.
7. **Boxes do not change.** Their record, script, mesh, 3MF and export id are the same bytes as before.
8. **Not for a case around a tapped outline (ADR-0018).** Marks there are still boxes, and the generator refuses a shape instead of cutting its bounding box.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Raise the point count of the existing `cutout:` record | A four-point shape could not be told from a box, and an older app would drop the record without a word. |
| Repair a crossed shape (reorder the points, take the hull) | It would cut something the user did not draw. |
| Refuse the whole export when the mesh is not closed | The sketch cannot be edited after the project is created, so the user would be left with no export at all. |
| Snap taps to edges | The snap works on boxes; an edge snap for free points is not built and nothing is known about how it would behave on real photos. |

## Consequences

- DEMONSTRATED (JVM tests on made-up shapes): convex and concave shapes give closed manifold meshes with the opening where it was drawn; random shapes and slits near the closing width give closed meshes; save and reopen returns the same points; the STL, 3MF and script of a box sketch match hashes taken on `main` at aa68c1b.
- Not verified: the screen on a device, any real photo, the script in OpenSCAD, any file in a slicer, any print. No accuracy or fit claim is made.
- The overlap test between a bump-out and a cut-out uses the shape's bounding box, so it can refuse a pair whose shapes do not really touch.
- Points not yet finished with Finish shape are not part of the sketch; the screen says so.

## Recommendations

Try it on the device with a real camera bump, then open the script in OpenSCAD and the meshes in a slicer before printing.

## Open questions / unverified

- Whether 1 mm of margin suits a shape that follows the camera bump closely.
- Whether tapping without snapping is precise enough to be better than a box. Nothing has been measured.
- Whether marks on a tapped outline should take shapes too.
