# ADR-0003: Depth is a coarse prior, not a measurement source

Date: 2026-12-06. Related: ADR-0001, ADR-0002, [ARCHITECTURE.md](../ARCHITECTURE.md) §11.

## Status

Proposed.

## Context

The brief treats ARCore Raw Depth, confidence maps and TSDF fusion as a main route to approximate geometry (§7, §11A). The wave-1 workstreams disagree with that weighting (SYNTHESIS C1).

Evidence:

- ARCore Depth is documented as best at 0.5-5 m; the Pixel 10 Pro Fold has no LiDAR or ToF (a multi-zone laser-detect autofocus module exists; whether ARCore uses it is unknown), and the depth is depth-from-motion plus ML (ANDROID_XR §2-3). Treat that as VERIFIED for the documented range and HYPOTHESIS for close range.
- No published millimetre-level depth-error data for Pixel phones was found; one third-party paper reports 23-30 cm error on a OnePlus 6 against LiDAR in a room scene (weak evidence; ANDROID_XR §2).
- Depth cannot see holes, slots or chamfers on parts under about 100 mm: a few millimetres of footprint per pixel and centimetre-level noise (FEATURE_RECOGNITION §2.2, §4; WS-D summary).
- Phone LiDAR studies give about +-1 cm for objects over 10 cm with a detection limit near 5 cm (RECONSTRUCTION_OPTIONS §1). Even the best published phone-based surfaces (2DGS) are about 0.8 mm Chamfer on a lab dataset with GPU (WS-D).
- Depth is useful for the object frame, extents, planes, coverage feedback and occlusion cues (FEATURE_RECOGNITION rec. 3; SPATIAL_ANNOTATIONS §4).

## Decision

1. Depth (ARCore raw or smooth, hardware ToF if ever present) is used for: point-cloud visualisation, scan coverage hints, coarse occlusion cues, plane and extent priors, and plausibility gating of the object's rough size. It is available only in the `arcore` flavour.
2. Depth-derived values enter the estimator only as `ESTIMATED` priors with a sigma that reflects cm-level error. They never count toward rank, never become `MEASURED`, and no feature smaller than about 15-20 mm is proposed from depth alone.
3. `DepthCapture` records are stored as immutable blobs with their poses and `worldEpoch` and marked `ESTIMATED` (DATA_MODEL §9). Depth is optional input for the on-device reconstruction module and the companion `depth_fusion` job; neither may overwrite a reading.
4. Experiment D-4 (raw depth RMS error against a caliper-measured step block at 0.2-0.6 m, confidence-gated) is run once to generate the first published number for this phone; the sigma used in priors is updated from it.

## Consequences

Positive: the architecture does not depend on depth hardware, and the `foss` flavour is not handicapped for metrology; scanning stays an optional context layer (SYNTHESIS §1).

Negative: the brief's "ARCore depth reconstruction" and TSDF route (§11A) becomes a visualisation and context feature, not a metrology route. The scan module (Phase 5) delivers less than the brief assumed unless the companion route (photogrammetry with board scale) proves more useful.

Neutral: depth could still help with the face-height-above-board parallax correction of the 2D route if its height error is small enough (FEATURE_RECOGNITION §3.2 error terms); that is a use as a prior, not a measurement.

## What would reverse this decision

- D-4 shows, with confidence gating and on representative materials, a bias and standard deviation of at most about 1 mm at 0.2-0.6 m on a plate, repeatable across lighting and sessions. Then depth could contribute as a weighted observation (still labelled ESTIMATED) for height and extents, and feature detection thresholds could drop.
- The Pixel's LDAF or another sensor is shown to give metrically accurate sparse depth at bench scale through a public API.
- A permissively licensed monocular metric depth model (for example DA3METRIC-LARGE, to be licence-verified; LICENSING_AND_PRIVACY §4) demonstrates better than 1 percent scale error at 0.3 m on tabletop parts, which would justify a companion-side depth prior.
