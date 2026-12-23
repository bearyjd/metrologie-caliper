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
7. **Boxes do not change.** Their record, script, mesh, 3MF and export id are the same bytes as without this ADR. Changed on 2026-12-23 for box cases whose mesh was not a closed manifold; see the note below.
8. **Not for a case around a tapped outline (ADR-0018).** Marks there are still boxes, and the generator refuses a shape instead of cutting its bounding box.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Raise the point count of the existing `cutout:` record | A four-point shape could not be told from a box, and an older app would drop the record without a word. |
| Repair a crossed shape (reorder the points, take the hull) | It would cut something the user did not draw. |
| Refuse the whole export when the mesh is not closed | The sketch cannot be edited after the project is created, so the user would be left with no export at all. |
| Refuse shapes whose edge lies near the edge of the phone | That is where a camera bump often ends, and the reason would be the app's mesher, not the case. |
| Use the closed-by-construction mesher for all boxes | It would change the bytes of existing cases that have no fault. Since 2026-12-23 it is used for those that have it. |
| Snap taps to edges | The snap works on boxes; an edge snap for free points is not built and nothing is known about how it would behave on real photos. |

## Consequences

- DEMONSTRATED (JVM tests on made-up shapes): convex and concave shapes give closed manifold meshes with the opening where it was drawn; so do slits near the closing width, and quads, Ls and rounded shapes from 1 mm inside the edge of the phone to 1.5 mm over it, in one piece; random grids of inside and outside points give a manifold; save and reopen returns the same points; the STL, 3MF and script of a box sketch match hashes taken on `main` at 331eecd.
- DEMONSTRATED (one-off JVM fuzz while fixing the review findings, not in the repository): 650 random sketches on a small phone with shapes at and over the edge, pairs of openings and side openings; all 475 that were accepted gave a valid mesh in one piece, also when read back from the STL.
- DEMONSTRATED (export check, OpenSCAD 2021.01, two made-up shapes on one phone, case `block_tapped`): the script runs and agrees with the app's mesh to 0.03 % in volume, 0.0003 mm in the bounding box and 0.002 mm in the centre of mass. That shows that the two agree, not that either fits a phone.
- PLAUSIBLE: that this holds for every accepted sketch. That the mesh is manifold follows from how the grid is filled; that the simplification keeps it so, and that the check for loose pieces misses none, is only tested.
- Box sketches kept the older mesher and its faults: a box near the edge of the phone could give a mesh that is not manifold, and its files were written as they were. Fixed on 2026-12-23; see the note below.
- Not verified: the screen on a device, any real photo, any file in a slicer, any print. No accuracy or fit claim is made.
- The overlap test between a bump-out and a cut-out uses the shape's bounding box, so it can refuse a pair whose shapes do not really touch.
- Points not yet finished with Finish shape are not part of the sketch; the screen says so.

## Note of 2026-12-23: boxes near the edge

The owner accepted that the bytes of existing exports may change for this fix.

- **Fault** (DEMONSTRATED on `main` at 9206c25). A box that leaves a strip of case about as thin as the mesh step gave a mesh in which an edge was used by four triangles, or one that was closed as indexed but had two vertices so close that they became one when the STL rounded them to 32 bits. Side openings near a rounded corner did it too.
- **Rule.** A case without a tapped shape is still meshed the old way first. If that mesh is a closed manifold, also after the rounding of an STL, it is used as it is. If not, the case is meshed again with the mesher of item 5, and loose crumbs of a strip are left out as there. In this second run a grid point on a face counts as part of the case, so that a strip exactly one step wide is kept.
- **What changes.** Only the case STL and 3MF (and their hashes in `export.json`) of box cases that had the fault; the script and the export id stay. In a one-off run of 1,308 box sketches and plain cases the bytes changed for the 48 that had the fault and for no other. Cases with a tapped shape do not change. A stored export is not rewritten: exporting such a project again goes to a new folder.
- **Case around a tapped outline (ADR-0018).** The same fault refused the whole export. It now gives a case by the same rule. An outline case exported before changes only if its STL had the fault after rounding; none was seen in a one-off run of 390 boxes on three outlines (94 of them refused for other reasons).
- **Last check.** If the mesh is still not closed, the case STL and 3MF are left out with the warning of item 5. Boxes that together cut the case into separate closed pieces are not looked at, as before.
- **Agreement with the script** (DEMONSTRATED, OpenSCAD 2021.01, one-off): for the 48 repaired cases the volumes agree within 0.07 % (limit 0.1 %). The surface can differ by about a step where a place was filled. The export check has one such case, `block_edge_cutouts`.
- **Cost.** A repaired case is meshed twice, so it takes up to about twice as long. Not timed on a phone.

## Recommendations

Try it on the device with a real camera bump, then open the meshes in a slicer before printing.

## Open questions / unverified

- Whether 1 mm of margin suits a shape that follows the camera bump closely.
- Whether tapping without snapping is precise enough to be better than a box. Nothing has been measured.
- Whether marks on a tapped outline should take shapes too.
