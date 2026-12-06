# WS-A summary: existing products, apps and prior art

Date: 2026-12-06. Full docs: docs/RELATED_PROJECTS.md, docs/COMPETITIVE_LANDSCAPE.md, docs/PRIOR_ART.md, docs/sources/WS-A.md (63 sources). Caveat: Bash became unavailable mid-run (disk full), so about 15 repos were cloned and inspected, later metadata came via API fetches; Reddit, Google Scholar and GitLab were not searchable.

## Top findings
1. Central question: no product, repo or paper found that combines Bluetooth calipers + phone camera + AR guidance + constraint-based CAD. Moderate confidence (negative result; Reddit unsearched).
2. Closest fragments: Blind-Calipers (MCP "request_measurement" prompt loop, MIT, 8 days old, Linux, no geometry); InstrumentInput (caliper into FreeCAD sketch field, Apache-2.0); ARCAD (hackathon, Snap Spectacles + BT calipers); SPATA (Lancaster, TEI 2015) and a Hasselt thesis (AR to CAD feature extraction, unread); NoviVision and Backflip (phone/scan to CAD, closed cloud, no instruments).
3. The "measurement planner" (which dimension next, tracked constraint state, provenance of each number) appears unoccupied: the field has re-invented "caliper into active CAD field" repeatedly (2014 to 2026) but never the planning step.
4. Every open Android scanning/AR project found is young and single-developer (ReMeasure Sept 2026, ScanDot Nov 2026, 3d-recon Nov 2026). Nothing is a mature base to fork. ScanDot's 490 stars on a 3-week-old repo are unexplained; do not use stars as a signal.
5. Strongest AI scan-to-CAD code is non-commercial (CAD-Recode CC BY-NC 4.0, Text2CAD CC BY-NC-SA 4.0; Point2CAD README CC-BY-NC contradicts its Apache LICENSE file) and GPU-bound: cannot be bundled in an AGPL app.

## Key recommendations
- Write the app fresh in Kotlin/Compose; reuse libraries only (SceneView 4.79 + Filament, OpenCV ArUco/AprilTag), reference everything else.
- MVP value must not depend on scanning: template-driven guided measurement + caliper input + constraint model + CadQuery/FreeCAD export is an unoccupied slice.
- Caliper drivers: (a) HID-keyboard capture (what most cheap calipers are; Android works without BLE code, see SpeakingCaliperApp source), (b) native Kotlin GATT for Sylvac SDS using vendor spec and `sylvac-measure` (Apache-2.0) as decode reference, (c) documented ESP32 SPC/Digimatic adapter family.
- Keep ARCore behind an interface; plan a no-ARCore photo + fiducial path.

## Contradictions / cautions regarding the brief
- Brief lists ScanDot and ChRotsides/3d-recon as leads: both are real code but room-scale, undermaintained by one person, not part-scale metrology; ScanDot's own README says its output is not validated measurement. 3d-recon is AGPL-3.0 (compatible) but its HANDOFF documents unresolved frame alignment and S23-specific tuning.
- ARCore is only partly open: samples Apache-2.0, binaries under Google's ARCore Additional Terms. SceneView/ReMeasure inherit this. ARCore Depth is documented as best at 0.5-5 m; close-range part geometry is outside it (PLAUSIBLE implication).
- Brief assumes "Bluetooth-enabled calipers" are interchangeable. Reality: two families, HID keyboard (cheap, no units/metadata, focus-dependent) and vendor GATT (Sylvac documented; others proprietary).

## Things other workstreams must know
- Sylvac BluetoothDevTools licence: MIT only for sample code; libraries and PDF specs are "Sylvac Free License" (unmodified redistribution only). Do not vendor them. Sylvac SDS UUIDs verified in sylvac-python: measurement 00005020-0000-1000-8000-00805f9b34fb (notify, int32 LE); SMS service c1b25000-caaf-6d0e-4c33-7dae30052840.
- Depth Anything V2: only the Small model is Apache-2.0; Base/Large/Giant are CC-BY-NC-4.0.
- Licences verified: OpenCV Apache-2.0; Open3D MIT; COLMAP new BSD; AliceVision MPL-2.0; OpenMVS AGPL-3.0; ORB-SLAM3 GPL-3.0 (dormant since 2024-07); OpenVINS GPL-3.0; AprilTag BSD-2; RTAB-Map BSD-3; Filament/SceneView Apache-2.0; Metric3D BSD-2.
- US 9342743 (AR-supported manual measurement incl. calipers) is a patent to review; claims not read.
- F-Droid has no caliper or AR measurement apps; no vendor-neutral caliper logger found on Google Play (not exhaustive).
- GrapheneOS: ARCore needs Google Play Services for AR; no authoritative answer found (only unanswered forum threads). Needs a device test.

## Unresolved risks
- Hasselt thesis (Dutch), SPATA and ARCAD not read in full; they may contain the nearest prior art findings.
- No published ARCore-vs-caliper mm-level accuracy study found; experiment needed.
- Landscape moving fast (Blind-Calipers, 3d-recon appeared within weeks); re-check before the final memo.
- Licences of MiCADangelo, cadrille, CADmium, Text-to-CadQuery, OpenMVG not verified.
