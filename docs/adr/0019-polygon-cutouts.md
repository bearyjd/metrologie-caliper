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
3. **What is refused, with the reason in words:** fewer than 3 or more than 64 points; neighbouring points closer than 0.5 mm; a shape that crosses or touches itself; one that covers less than 1 square mm; one that doubles back; one that nearly surrounds a piece of the case, which would come out loose; one that overlaps another camera opening or leaves a strip of case under 0.9 mm between the two (twice the rounding of item 4, three mesh steps; two dragged boxes are not looked at, item 7). The first check is when the user taps Finish shape; saving and exporting check again. A shape that reaches over the edge can, with button, port or speaker openings, leave a piece of the wall or floor hanging on nothing. That depends on the phone's size, so it is checked in the wizard against the typed size (the sketch cannot be used until it is changed) and not in the save. All limits are ASSUMED. Being on the phone is judged by the shape's bounding box, with the rules for a box.
4. **The opening** is the shape grown by the same ASSUMED 1 mm margin as a box, so outward corners get a 1 mm radius. Inward corners get a radius of 0.45 mm (ASSUMED, `OUTLINE_ROUND` as in ADR-0018 step F3), which also cuts away any strip of case narrower than about 0.9 mm between two parts of the shape. The mesh and the OpenSCAD script use the same construction.
5. **The mesh of a case with a tapped shape is closed by construction.** An opening that runs almost along a wall leaves a strip of case that tapers to nothing. There the surface nets put two sheets of the surface in one cell, and the mesh was not manifold (found in review of the first version). This happens only where grid points inside the case touch across a diagonal of a cell or of its face. For these cases such places are filled, one grid point at a time, until none is left; the surface moves by about a mesh step (0.3 mm) there, and its edge is not kept sharp in those cells. Loose crumbs of such a strip, thinner than 0.45 mm on average, are left out. The OpenSCAD script does neither, so the two can differ by about a step at such a strip.
   **As a last check,** the finished mesh must be one closed manifold surface in one piece; if it is not, for example because the measured phone size differs from the typed one, the case STL and 3MF are left out with a warning and the rest of the export is made.
6. **Storage.** The `sketch-cutout-N` record gets role `cutout-polygon:ROLE` and all its points as geometry. A separate role is needed because a shape of four points would otherwise read as a box. Format version 1.3; a project needs a 1.3 reader only once it holds such a cut-out, because an older app would silently make the case without the opening.
7. **Boxes do not change.** Their record, script, mesh, 3MF and export id are the same bytes as without this ADR.
8. **Not for a case around a tapped outline (ADR-0018).** Marks there are still boxes, and the generator refuses a shape instead of cutting its bounding box.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Raise the point count of the existing `cutout:` record | A four-point shape could not be told from a box, and an older app would drop the record without a word. |
| Repair a crossed shape (reorder the points, take the hull) | It would cut something the user did not draw. |
| Refuse the whole export when the mesh is not closed | The sketch cannot be edited after the project is created, so the user would be left with no export at all. |
| Refuse shapes whose edge lies near the edge of the phone | That is where a camera bump often ends, and the reason would be the app's mesher, not the case. |
| Use the closed-by-construction mesher for boxes too | It would change the bytes of existing cases. |
| Snap taps to edges | The snap works on boxes; an edge snap for free points is not built and nothing is known about how it would behave on real photos. |

## Consequences

- DEMONSTRATED (JVM tests on made-up shapes): convex and concave shapes give closed manifold meshes with the opening where it was drawn; so do slits near the closing width, and quads, Ls and rounded shapes from 1 mm inside the edge of the phone to 1.5 mm over it, in one piece; random grids of inside and outside points give a manifold; save and reopen returns the same points; the STL, 3MF and script of a box sketch match hashes taken on `main` at 331eecd.
- DEMONSTRATED (one-off JVM fuzz while fixing the review findings, not in the repository): 650 random sketches on a small phone with shapes at and over the edge, pairs of openings and side openings; all 475 that were accepted gave a valid mesh in one piece. In 21 of the STL files the rounding to 32 bits left a few triangles on straight edges without area; the surface stays closed, and box cases have them too.
- DEMONSTRATED (export check, OpenSCAD 2021.01, two made-up shapes on one phone, case `block_tapped`): the script runs and agrees with the app's mesh to 0.03 % in volume, 0.0003 mm in the bounding box and 0.002 mm in the centre of mass. That shows that the two agree, not that either fits a phone.
- PLAUSIBLE: that this holds for every accepted sketch. That the mesh is manifold follows from how the grid is filled; that the simplification keeps it so, and that the check for loose pieces misses none, is only tested.
- Box sketches keep the older mesher and its faults: a box near the edge of the phone can still give a mesh that is not manifold, and its files are written as before. Changing that would change the bytes of existing cases and is a separate decision.
- Not verified: the screen on a device, any real photo, any file in a slicer, any print. No accuracy or fit claim is made.
- The overlap test between a bump-out and a cut-out uses the shape's bounding box, so it can refuse a pair whose shapes do not really touch.
- Points not yet finished with Finish shape are not part of the sketch; the screen says so.

## Recommendations

Try it on the device with a real camera bump, then open the meshes in a slicer before printing.

## Open questions / unverified

- Whether 1 mm of margin suits a shape that follows the camera bump closely.
- Whether tapping without snapping is precise enough to be better than a box. Nothing has been measured.
- Whether marks on a tapped outline should take shapes too.
