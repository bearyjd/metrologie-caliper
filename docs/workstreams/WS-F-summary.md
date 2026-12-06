# WS-F summary: tracked instruments, fixtures, calibration, validation

Docs: INSTRUMENT_TRACKING.md, PRINTABLE_FIXTURES.md, CALIBRATION.md, VALIDATION.md, sources/WS-F.md. Date 2026-12-06. Nothing was run on a Pixel or printed; the only computation is a first-order pose-error model (script reproduced in INSTRUMENT_TRACKING Appendix A).

## Top findings
1. Tag tracking provides "where", not "how big". Dimensions come from the caliper (U ~ +/-0.04 mm for a careful metal measurement, my budget, HYPOTHESIS). Vision only has to decide which feature the jaws touch (mm class).
2. Model prediction (HYPOTHESIS): 25 mm AprilTag, 25-40 cm, Pixel main camera at 12 MP, corner noise 0.25 px gives 0.3-0.7 mm 1-sigma at the jaw tip (depth dominates); full budget with calibration/intrinsics ~0.6-1.2 mm 3D, ~0.2-0.5 mm in the image plane. No published study of this exact case exists.
3. Stream resolution matters 1:1: ARCore's CPU stream is documented as 640x480 -> ~2.5 mm; 1080p -> ~0.8 mm; 12 MP -> ~0.4 mm. Tag tracking needs its own >= 1080p Camera2/shared-camera stream.
4. Single coplanar tags have a near-face-on weak zone (planar ambiguity); a two-face "roof" mount (+/-25-35 deg) fixes it in the model (0.18 mm vs 1.56 mm at 0 deg tilt). Always request both IPPE solutions.
5. AprilTag (tag36h11 / tagStandard41h12, BSD-2, active: HEAD 2026-08-07, v3.4.5) is the best-supported family (best rotation and near-best position in two benchmarks); default OpenCV ArUco corners and ChromaTag/RuneTag are poor. OpenCV 5.1.0 (Apache-2.0) supplies PnP, ChArUco, calibration and AprilTag dictionaries.
6. No open-source marker-tracked caliper found. Nearest: D-POINT (ArUco stylus, MIT, sub-mm claim without numbers, last commit 2023) and Creaform HandyPROBE (vendor 0.030 mm with dedicated stereo cameras).
7. Caliper-only data supports roughly IT13 / +/-0.16 mm verification at TUR 4:1, i.e. T2-T3 tiers and clearance fits; press/bearing fits need micrometers/gauges. No professional-metrology claim is supportable.
8. Snapmaker U1 publishes no accuracy figure; printed fixtures must be self-calibrating (tag geometry, tag-to-jaw transform, plate seats). ChArUco boards: paper on rigid backing, scale verified with the caliper (6-square span).

## Key recommendations
- Run Exp 13 (static tag jitter, tag36h11 vs 41h12, 640/1080/12 MP, OIS on/off) as a 2-4 day spike early; it measures the sigma_c that the whole estimate depends on.
- Levels 1-2 = MVP. Levels 4-6 behind a feature flag; go/no-go thresholds are in INSTRUMENT_TRACKING §7.
- Calibrate camera (ChArUco, >= 30 views, RMS < 0.5 px), lock AF, OIS/EIS off for the tag stream; per-mount pivot calibration with the board in the same image.
- Characterise the caliper against steel gauge blocks first (VALIDATION P1); publish every value with U.
- Licences: AGPL-3.0 software; mechanical designs CERN-OHL-S-2.0 or CC-BY-SA-4.0 (unverified; WS-L to confirm).

## Contradictions with / challenges to the brief
- Phase 7 is right for jaw tracking, but board/mat fiducials (object frame, scale, calibration) should be evaluated in Phase 2/3.
- "Mechanical replacement parts" tier is not reachable with caliper-only data except for clearance fits.
- The brief lists AprilTag/ArUco/ChArUco as peers; only AprilTag-class tags are suitable on a 25 mm patch; ChArUco belongs on the board.
- ARCore Augmented Images is not a viable tag system (needs >= 25% frame fill, no accuracy data, Play Services).

## What other workstreams must know
- WS-B: need per-model caliper accuracy/repeatability and inside/step/depth mode behaviour; need BLE notification latency and button-trigger timing; the app must record which mode is active.
- WS-C: ARCore CPU image is 640x480; shared-camera extra streams on the Fold and OIS/intrinsics behaviour are unverified; need object-frame/drift numbers; GrapheneOS: OpenCV/AprilTag need no Play Services.
- WS-E/G (reconstruction): board/turntable fiducials give scale; VDI/VDE 2634-style sphere-plate tests proposed.
- WS-H (data model): store pose + covariance + ambiguity ratio, intrinsics version, tag geometry, mount calibration (T_tag<-C, residuals), timing calibration, measurement U and conditions.
- WS-I (CAD): parametric bracket/plate generators (OpenSCAD/CadQuery/build123d) needed.
- WS-J (UX): recalibration workflow must take < 2 min; stable-reading + static-tag capture rule is useful even without tracking.

## Unresolved risks
- Real corner noise, OIS-induced intrinsic shift, focus breathing, and AprilTag latency on the Pixel are unmeasured.
- Pixel main camera minimum focus distance vs 25 cm working distance.
- Commodity BLE caliper accuracy and mode geometry unknown; tag mount remount repeatability unknown.
- FDM multicolour fiducial accuracy untested; U1 colour registration unpublished.
- Krogius IROS 2019 (tagStandard layouts) was unreadable; unknown whether 41h12 is less accurate than 36h11.
- Several figures come from search-summary sources (Creaform, pivot calibration, ISO standards); flagged in the docs.
- Disk-full on the research machine in the late session prevented extra script runs; tables are from the single run reproduced in the appendix.
