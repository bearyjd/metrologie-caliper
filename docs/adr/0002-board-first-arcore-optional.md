# ADR-0002: Board-first spatial layer, ARCore optional

Date: 2026-12-06. Related: ADR-0003, ADR-0006, ADR-0008, [ARCHITECTURE.md](../ARCHITECTURE.md) §4-7.

## Status

Proposed.

## Context

The brief assumes ARCore as the base spatial layer (§7, §11, §20) and world-relative anchors for annotations, while also asking for object-relative coordinates (§8) and no mandatory proprietary services (§3).

Evidence:

- ARCore SDK 1.57.0 is the only production AR path on a phone; the Pixel 10 Pro Fold is certified and supports Depth (VERIFIED, ANDROID_XR §1). It is proprietary, requires Google Play Services for AR, and is unproven on GrapheneOS Pixel 10 (no report found of tracking working; install broke in early 2025 and again on Pixel 8 builds in 2026; GRAPHENEOS_COMPATIBILITY, WS-C summary).
- Local ARCore anchors last only for the app instance, there is no persistent local map, and published drift is cm to metres on walks (SPATIAL_ANNOTATIONS §2, §5). A 1 degree marker rotation error is about 5 mm overlay error at 0.3 m (computed).
- A printed ChArUco board gives a metric, drift-free, re-acquirable object frame that persists across sessions and works without ARCore (OBJECT_TRACKING §2-4; SPATIAL_ANNOTATIONS §2 strategy B/C).
- ARCore's default CPU image is 640x480; tag-class detection needs at least 1080p (about 2.5 mm tag error at 640x480 versus about 0.4 mm at 12 MP; INSTRUMENT_TRACKING §4.2, §8). Whether ARCore Shared Camera can add a high-resolution stream alongside tracking is unverified (D-1, D-2).
- Jetpack XR 1.0.0 is stable but targets Android XR devices; phone support is documented inconsistently (ANDROID_XR §4).
- ARCore's AAR cannot ship in F-Droid; a `foss`/`arcore` flavour split is required (LICENSING_AND_PRIVACY §3.6, §6).

## Decision

1. The object frame is a printed fiducial board (ChArUco with caliper-verified scale, optionally a 3-2-1 locating jig). All persisted geometry, features and annotations are in the board frame or a part frame defined from it. World poses and ARCore anchors are never persisted (DATA_MODEL I-11).
2. A `SpatialPerception` interface with three providers: `MarkerOnlyPerception` (CameraX, IMU bridging; the **reference implementation**, in the `foss` and `arcore` flavours), `ArCoreSdkPerception` (`arcore` flavour only, optional, no cloud features), `JetpackXrPerception` (FUTURE; not built until probe D-10 passes or an Android XR device is in hand).
3. `ObjectFrameTracker` is a separate layer that fuses board PnP with whichever provider pose is available; ARCore only bridges marker dropouts. Registration state is explicit (UNREGISTERED to OBJECT_MOVED) and a stale pose is never world-locked.
4. A `FrameSource` is the single owner of the camera per session so that the tag/board pipeline can have its own high-resolution stream. All acceptance tests target `MarkerOnlyPerception`; ARCore must show a measured benefit (board-dropout bridging, coverage hints) to stay.
5. The app is fully usable without a board (photo or schematic checklist, manual three-point registration) and without a camera.

## Consequences

Positive: the MVP works on the `foss` flavour and on GrapheneOS without Google components; annotations survive session restarts, fold events and ARCore resets; the same code path serves the future caliper tag (same board in the same image makes intrinsic and scale errors common-mode).

Negative: the user must print and place a board (UX cost; needs a fixture and a printable file); camera intrinsics matter more, which adds a calibration workflow to the MVP unless factory intrinsics are good enough (ARCHITECTURE W2-2, CALIBRATION C2). Without ARCore there is no depth, no planes and no world frame beyond the board. Two code paths (marker-only and ARCore) must stay in sync.

## What would reverse this decision

- Experiment E7-B (board pose accuracy at 0.3-0.6 m on the Pixel) shows overlay errors above a few millimetres even with intrinsic calibration, or user testing shows the board is an unacceptable burden and feature-based registration (stored keyframes plus local features, FUTURE in OBJECT_TRACKING §5) proves comparable.
- ARCore (or Jetpack XR on phones) offers persistent local anchors with measured drift below 2 mm over a 60 s orbit on this phone, available without Google network services, and a high-resolution concurrent stream (D-1, D-2): then ARCore could become the primary provider and the board a secondary option.
- G-1..G-5 conclusively show ARCore cannot run on GrapheneOS Pixel 10, which would turn the `arcore` flavour into a non-GrapheneOS product (this reinforces rather than reverses the decision).
