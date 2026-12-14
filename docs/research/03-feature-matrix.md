# Feature matrix

Status: 2026-12-14. Inputs: [00-current-state](00-current-state.md), [01-xr3d](01-xr3d-feature-inventory.md), [02-prior-art](02-prior-art.md). "xr3d" means what its public code shows: the repository holds a Python server and no Android app, so phone-side README claims are not counted. "Other apps" are described in 02. Priority: P0 core path, P1 makes the core path usable, P2 separable extra, P3 later or gated. `[B]` marks a branch-out.

| feature | xr3d | other apps | Métrologie today | gap | value for print workflow | feasible without hardware? | licence / risk | priority |
|---|---|---|---|---|---|---|---|---|
| Caliper capture (BLE HID) | no | rare, mostly keyboard wedge | works with one caliper (owner report; limited record) | no replayable capture | core | yes, with traces | low | P0 |
| BLE GATT drivers (Sylvac etc.) | no | vendor apps | decoder exists, never met hardware | no hardware | core for other calipers | decoder only | protocol uncertainty | P2 |
| Raw session recording | no | BLE sniffers | frames stored inside a project only | standalone, redacted, shareable trace | makes fixtures and bug reports | yes | privacy (addresses) | P0 |
| Guided measurement plan | no | none found (weak negative) | planner, 8 templates | 2x2 plate drops y values | core | yes | low | P0 (bug) |
| Headless replay to bundle | no | no | parts exist, no runner | no CLI, no replay factory | testable end to end | yes | low | P0 |
| Parametric source (build123d) | parametric CAD server-side | CadQuery, BOSL2 users | 3 templates, never run in the tool | unrun; other templates | core | yes (runs headless here) | low | P0 |
| STEP export | yes | FreeCAD, CAD suites | none | no BRep on phone | editable in CAD | yes (desktop) | build123d Apache-2.0 | P0 |
| 3MF export | no | slicers | hand-written, unvalidated; no case 3MF | validation, case 3MF | slicer input | yes (lib3mf); slicer no | 3MF correctness | P0 |
| Export for all templates | n/a | n/a | plate 2x2, block, cylinder | 5 families measure but do not export | most parts unusable today | yes | low | P0 |
| Manifold gate at export | no | slicers repair | test-only | run at export | no broken files | yes | low | P1 |
| Dimension provenance in files | no | none found | scripts and export.json | assumed case constants not in export.json | trust | yes | low | P1 |
| Fit presets and test coupon [B] | no | coupon models, slicer compensation | fixed ASSUMED case constants | no coupon, no offset record | first print is likely wrong without it | yes (geometry) | no invented tolerances | P1 |
| Deviation report, measure the print [B] | no | inspection tools | none | compare print readings to model | closes the loop | yes (simulated) | none | P1 |
| Standard hardware snapping | partial templates | bd_warehouse, BOSL2 | none | proposals table | faster, fewer errors | yes | table values need a source; Apache-2.0 / BSD-2 | P2 |
| Send to slicer or printer | yes (printer code) | OrcaSlicer, Moonraker | share sheet | desktop upload | convenience | partly (fake server) | no network in foss; U1 auth open on LAN per a config file | P2 |
| Orca / U1 profiles | n/a | Snapmaker Orca ships them | none | not needed to import 3MF | low | no | never invent profiles | P3 |
| Photo to profile | no | Tracefinity and similar | sketch for case cut-outs, not saved, not exported | general profile, persistence | fast route for flat parts | synthetic images only | model weight licences | P2 |
| AR overlay, pose per reading | no | AR measure apps | board detector, synthetic mostly | overlay, photos linked to readings | context only | no (camera) | ARCore scale already rejected | P3 |
| AI part recognition / plan proposals | text-to-CAD server side | text-to-CAD tools | opt-in size lookup (arcore) | proposal interface with confirmation | convenience | interface only | hallucinated dimensions | P3 |
| Scan-assisted primitive fit | no | photogrammetry, RANSAC fitting | none | all of it | low versus caliper | no | depth is coarse (ADR-0003) | P3 |
| Learning / family mode | no | Tinkercad-style | plain-language prompts | guided remix | audience question | UI only | owner interest unknown | P3 |
| Viewer, FreeCAD / agent bridge [B] | web UI | web 3D viewers, FreeCAD MCP | none | viewer; scripts already agent-friendly | review on a desktop | yes | low | P3 |
| Project bundle and share | project files | cloud sync | `.metrologie`, export folder | photos in bundle | handoff to desktop | yes | EXIF stripping | P2 |
