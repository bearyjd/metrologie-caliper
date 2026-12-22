# ADR-0015: Photo-sketched case features (corner radius and cut-outs)

Date: 2026-12-13. Related: ADR-0013, ADR-0014 (item 8), DATA_MODEL I-1, I-4, I-8, I-20, [PHOTO_SKETCH_PLAN.md](../PHOTO_SKETCH_PLAN.md), [results/2026-12-13-arcore-scale-spike.md](../results/2026-12-13-arcore-scale-spike.md).

## Status

Proposed. Requested by the owner on 2026-12-13 after the ARCore scale attempt failed: take one photo of the phone, detect edges, let the user sketch on top of it; scale comes from the caliper length and width. Supersedes ADR-0014 item 8 ("no cut-outs from online or AR data") only for cut-outs the user sketches on a photo.

## Context

- The caliper already gives L, W and T. A photo is needed only for shape: the corner radius and where the camera bump, buttons, port and speaker sit.
- ADR-0014 item 8 kept cut-outs out because online and ARCore data cannot see small features. A photo from above, scaled by the phone length and width (typed in the wizard, ASSUMED; not the caliper's readings) and edited by the user, is a different source.
- Nothing about this is measured. Positions are read from pixels and adjusted by hand.

## Decision

1. **Scale only from confirmed readings.** The photo is scaled by the project's confirmed L and W (typed or from the caliper's data button). Priors never scale it. Without both readings the feature says so and offers the missing step.
2. **Shape from pixels, offline, in pure Kotlin.** Silhouette, oriented box, corner radius (`PhoneOutline`), edge snapping. No network, all flavours.
3. **Sketched features are ESTIMATED.** Each cut-out and the radius is a `Feature` with origin `USER_DRAWN` or `DETECTOR`, value class `ESTIMATED`, `PLACEHOLDER` uncertainty and a basis naming the L and W readings used. Never `MEASURED` (I-4). Edits are new revisions; deletes are retractions (I-1).
4. **No template change.** The template, its hash and the `ModelIR` parameters are untouched (I-20), so "determined" status cannot change by sketching.
5. **Export labels them.** The case script marks the radius `ESTIMATED from a photo` and every cut-out with an `ASSUMED` margin. With no sketch the output is byte-identical to today's.
6. **The photo stays on the device** and is processed in memory; whether to keep it is OQ-44.
7. **No accuracy claim** until the experiment in the plan has run (radius and cut-out positions against the caliper).

## Alternatives considered

| Alternative | Why not |
|---|---|
| ARCore scale | Tried 2026-12-13: no stable plane, results unusable (results doc). |
| Cut-outs by typing millimetres only | Possible fallback; the owner prefers sketching on a photo. |
| A new project entity for the sketch | Larger schema change; existing `Feature` already carries origin, geometry and value class. |

## Consequences

Positive: cut-outs and a real corner radius without a board, ARCore or any network. Negative: accuracy unmeasured; glossy phones may defeat segmentation; side buttons and ports are barely visible from above, so those rely on the user's sketch.

## Recommendations

Build in the order of the plan: outline and radius (pure Kotlin), scale and edge snap, export cuts, session save, sketch screen, then the experiment.

## Open questions / unverified

- Does `ProjectValidator` or the planner accept features not listed in `TemplateInstance.features`? Not checked.
- Which capture path the sketch screen should reuse.
- Real-photo segmentation of phones: nothing processed yet.

## Note of 2026-12-22: a radius that was not found

When the outline cannot be read from the photo (nothing clear is found, or it runs into the edge of the picture) the sketch takes a default radius of 8 mm. That number does not come from the photo, so decision 3 does not fit it: it is `ASSUMED`, in the feature record, in the case files and on the screen, and only a radius read from the photo is `ESTIMATED`. Before this date the default was stored and exported as `ESTIMATED`; such a record cannot be told from a radius that was read.
