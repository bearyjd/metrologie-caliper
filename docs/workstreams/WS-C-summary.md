# WS-C summary: Android spatial computing, Pixel 10 Pro Fold, GrapheneOS, annotations

Date: 2026-12-06. Docs: `ANDROID_XR.md`, `GRAPHENEOS_COMPATIBILITY.md`, `SPATIAL_ANNOTATIONS.md`, `OBJECT_TRACKING.md`, `sources/WS-C.md`.
**Caveat:** pages read via a summarising fetch tool. No repos cloned and nothing run on a device (shell failed with disk full midway). Everything on-device is a listed test, not a finding.

## Top findings
1. **ARCore SDK 1.57.0 is the only production AR path on a phone.** The Pixel 10 Pro Fold is certified and "Supports Depth API" (VERIFIED, ARCore devices list).
2. **No LiDAR or ToF on the Pixel 10 Pro Fold.** It has a multi-zone laser-detect autofocus module (search-snippet of Google's spec page). Whether ARCore uses it is unknown. ARCore depth is depth-from-motion plus ML, best at 0.5 to 5 m, poor on textureless surfaces (VERIFIED). I found no mm-level depth error data for Pixels. Treat depth as visualisation and coarse prior, never as a measurement source.
3. **ARCore for Jetpack XR went stable (1.0.0) on 2026-10-21, but it targets Android XR devices.**
   - Phone support is documented inconsistently: the SDK page says XR-only, and the release notes and guide mention supported ARCore devices.
   - The depth guide lists only headsets and wired glasses. No phone camera-frame or intrinsics API was found.
   - 1.1.0-alpha adds an experimental `SpatialAnnotation` quad tracker.
   - OpenXR on Android XR lists AprilTag/ArUco marker, image, and object tracking (FUTURE for us).
4. **GrapheneOS:** the Pixel 10 Pro Fold is officially supported (to Oct 2032 at least; latest release 2026120400).
   - ARCore needs sandboxed Google Play plus "Google Play Services for AR" from the Play Store. Installation broke in early 2025, was fixed in 2025030700, and was reported broken again on Pixel 8 builds in 2026-01 and 2026-07 (unresolved in the issue).
   - **I found no report of ARCore tracking working on a Pixel 10 under GrapheneOS.** It is plausible but unproven.
5. **Annotations should live in a fiducial-board object frame, not ARCore world anchors.**
   - Local anchors last only for the app instance; there is no persistent local map.
   - Published ARCore drift is cm to metres on walks. Virtual-object errors above 10 cm are reported on the best phones.
   - Marker rotation error of 1 deg is about 5 mm of overlay error at 0.3 m (computed).
   - The ARCore pose only bridges marker dropouts.
6. **ARCore-free fallback:** a marker-only mode (CameraX + printed AprilTag/ChArUco board + short gyro bridging) is the realistic fallback.
   - On-phone OSS VIO is not viable for the MVP. The only Android port found is `open_vins_mobile` (GPL-3.0, 57 stars, no performance claims).
   - ORB-SLAM3 and VINS are GPL with no real Android ports. Basalt is BSD-3 but desktop-only.

## Key recommendations
- Define a Kotlin `SpatialPerception` interface (drafted in `ANDROID_XR.md` section 8) with providers: `ArCoreSdkPerception` (now), `MarkerOnlyPerception` (fallback), `JetpackXrPerception` (later). Poses carry source and sigma. A `worldEpoch` flag makes world-frame resets explicit.
- Layer an `ObjectFrameTracker` (board PnP fused with ARCore pose) on top of it, and store annotations in the object frame.
- Occlusion: model-based and plane-based first, soft depth occlusion last, hidden lines dashed.
- First on-device week: D-1/D-2 (ARCore CPU image sizes and Shared Camera), G-1 to G-5 (ARCore on GrapheneOS), E7-B (board pose accuracy), E4 (persistent overlay).

## Contradictions with, or sharpening of, the brief
- The brief lists "Raw Depth, depth confidence" as a reconstruction input (section 11A). On this phone it is coarse and sparse at bench scale, so the fusion workstream should not give it a metrology role.
- The brief implies ARCore is the base layer. ARCore is proprietary, needs Google Play Services for AR, and may fetch device-profile data online. It must be **optional** to honour "no mandatory proprietary or cloud services".
- Cloud Anchors and Geospatial need network and Google services, so they are excluded. There is no offline persistent anchor on phones.
- Jetpack XR is not yet a phone path. "Design for XR later" is mostly interface hygiene today.

## Things other workstreams must know
- **Instrument tracking / fixtures:** the board is the datum for everything spatial. It needs a printable design, a caliper-measured pitch, and a 3-2-1 locating jig. Marker detection needs a high-resolution image. ARCore's default CPU image is 640x480 (Shared Camera or CameraX needed).
- **Reconstruction / fusion:** ARCore camera poses are only locally reliable. Fuse in the board frame, and keep poses with source and sigma.
- **Architecture / data model:** annotations are object-frame records. Never persist ARCore anchors or world poses. Record registration quality per association.
- **Licensing:** ARCore terms require disclosure. GPL-3.0 VIO libraries and AGPL-3.0 combination needs confirmation. AprilTag is BSD-2-Clause. OpenCV licence not verified here. SceneView is Apache-2.0 with a single named maintainer.
- **UX:** foldable camera and posture behaviour (active physical camera changes, tabletop as phone-stand mode) needs a pass. Colour must not be the only status channel.

## Unresolved risks
- ARCore on GrapheneOS Pixel 10 (install fragility, Sensors/Network toggles, profile placement).
- CPU image resolution available alongside ARCore, and Shared Camera stability.
- Overlay accuracy at 0.3 to 0.6 m with a printed board on this phone.
- Sustained thermals with camera, ARCore, CV, and BLE (no Pro Fold review found).
- Fold/unfold effect on the ARCore session.
- Jetpack XR phone feature coverage (probe D-10).
