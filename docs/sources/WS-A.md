# WS-A sources

All accessed 2026-12-06 unless stated. "Reliability": A = primary source or code I inspected; B = vendor/official page or peer-reviewed/arXiv paper (claims are the author's); C = press/search-snippet only (not opened in full or opened and truncated); D = weak/secondary.

Method note: web search was done through a search tool that returns summaries; where a page was fetched through a summarising fetcher this is marked "fetched". Local clones (shallow, depth 1, read-only, in /tmp/metrologie-research/) are marked "cloned"; shallow clones hide history, so contributor/commit counts come from the GitHub API where available. Mid-run the sandbox disk filled (Bash unavailable), so later repo metadata was taken through the GitHub API via the fetcher (rate-limited; some calls returned 403).

Blocked or not achieved: Reddit (search tool refuses reddit.com), Google Scholar (not queryable), GitLab search API (401), Codeberg search (429), Play Store listing detail text (pages truncated; only title/existence confirmed).

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| 1 | https://hackaday.com/2026/04/05/turning-a-bluetooth-caliper-into-a-freecad-input-device | Hackaday write-up of InstrumentInput (FreeCAD) | caliper-to-CAD prior art | B (fetched) |
| 2 | https://0l.de/blog/2026/04/sylvac-freecad-input/ | Author's blog on InstrumentInput | same | C (search result only) |
| 3 | https://codeberg.org/stv0g/InstrumentInput (commit 77c7024, 2026-06-13) | FreeCAD addon, Apache-2.0 | source inspection | A (cloned) |
| 4 | https://codeberg.org/stv0g/sylvac-python (commit f8f7bad, 2026-06-21) | `sylvac-measure` Python/bleak library, Apache-2.0 | Sylvac GATT UUIDs, protocol | A (cloned) |
| 5 | https://github.com/SylvacDev/BluetoothDevTools (commit 83af4ab, 2026-11-26) | Sylvac official developer tools, mixed licence | licence analysis, GATT specs | A (cloned) |
| 6 | https://github.com/MachineryEnchantress/SpeakingCaliperApp (commit e50ac78, 2020-07-23) | Android "speaking caliper" app, GPL-3.0 | verify it is HID-keyboard based | A (cloned) |
| 7 | https://hackaday.com/2020/08/02/digital-caliper-talks-for-accessibility-with-this-app | Coverage of #6 | context | B |
| 8 | https://github.com/cesine/SylvacCalipers (commit ba674b9, 2016-02-22) | Android BLE sample hacked for Sylvac S_Cal EVO, Apache-2.0 | abandoned prior art | A (cloned) |
| 9 | https://github.com/Benjaminbburn/Bluetooth-Calipers (commit e0668d3, 2022-05-30) | ESP32 5-pin data-port to BLE-keyboard adapter, no licence | adapter prior art | A (cloned) |
| 10 | https://github.com/JPDoesDev/Blind-Calipers (commit 995d363, 2026-12-02) | Rust Linux app + MCP server that prompts for caliper readings, MIT | closest "guided measurement" artefact | A (cloned, README read) |
| 11 | https://github.com/captainchorche/CardCaliper (commit 875f570) | M5Stack Cardputer SPC-to-BLE/WiFi reader | adapter prior art | A (cloned, README only) |
| 12 | https://github.com/Mew463/esp32-caliper ; https://hackaday.com/2023/03/11/a-fancy-connected-caliper-for-not-a-lot | ESP32-C3 caliper add-on; coverage | adapter prior art | B/A (README read via cloned tree; no licence) |
| 13 | https://github.com/mirdej/calipers | ESP32 caliper-to-BLE keyboard | adapter prior art | B (API metadata only) |
| 14 | https://devpost.com/software/arcad (direct fetch 403; content via search summary) | ARCAD, Snap Spectacles + Bluetooth calipers hackathon project | central-question prior art | C |
| 15 | https://eprints.lancs.ac.uk/id/eprint/72694 | SPATA (Weichel et al., TEI 2015) | academic prior art | B (search summary) |
| 16 | https://documentserver.uhasselt.be/bitstream/1942/47187/1/f45f23a6-896e-43fe-8ec5-e87fc9f7b50e.pdf | Meurs master's thesis (Hasselt), AR to CAD feature extraction; fetch returned 503 | prior art (unread) | C |
| 17 | https://forum.onshape.com/discussion/28129/entering-dimensions-in-onshape-directly-from-your-digital-tape-measure | REEKON tape / USB caliper keyboard-wedge into Onshape | commercial/community prior art | B (fetched) |
| 18 | https://www.shapertools.com/en-gb/store/product/connected-caliper | Shaper Origin connected caliper | commercial prior art | B (fetched) |
| 19 | https://mitutoyocz.github.io/apps/android-connecting.html ; https://mitutoyo.de/downloads/software-and-updates ; https://willrich.com/wp-content/uploads/2021/04/U_WAVE_pkgs_NPI.pdf | Mitutoyo Android connection guide, U-WAVEPAK apps, U-WAVE docs | commercial caliper apps | B (search summary) |
| 20 | https://hoffmann-group.com/e/747277 | Hoffmann HCT mobile app | commercial caliper apps | B (search summary) |
| 21 | https://apps.apple.com/ne/app/dialread/id930280313 | DialRead (iOS) for Motionics devices | commercial caliper apps | B (search summary) |
| 22 | https://mmsonline.com/products/engviews-mcaliper-app-safely-transfers-manual-measurement-results | EngView mCaliper | commercial caliper apps | C |
| 23 | https://9to5google.com/2021/06/08/google-measure-ar-app-sunset/ | Google Measure sunset | AR measure apps | B |
| 24 | https://poly.cam/pricing ; https://poly.cam/blog/best-floor-plan-software-compared-accuracy-speed-and-cost-for-every-budget | Polycam pricing/accuracy claims (vendor marketing) | scan apps | B/D |
| 25 | https://dev.epicgames.com/documentation/realityscan-mobile/RealityScan-System-Requirements-and-Installation | RealityScan Mobile requirements (Android supported, ARCore, Android 7+) | scan apps | B |
| 26 | https://www.cgchannel.com/2025/09/kiri-engine-4-0-is-out-for-android-and-ios/ ; https://play.google.com/store/apps/details?id=com.kiriengine.app | KIRI Engine 4.0; Play listing exists | scan apps | B/C |
| 27 | https://www.autodesk.com/products/fusion-360/blog/backflip-add-in-autodesk-fusion/ ; https://www.engineering.com/backflips-back-is-the-mesh-to-cad-ai-real-this-time/ | Backflip AI scan-to-CAD; credit pricing | scan-to-CAD | B/C |
| 28 | https://3dprint.com/325601/novineer-am-craft-ai-backed-reverse-engineering-for-cad-models/ ; https://www.tctmagazine.com/from-image-to-editable-cad-in-minutes-novineer-introduces-novivision-software-tool/ | NoviVision photo-to-CAD | scan-to-CAD | C (vendor claims) |
| 29 | https://hexagon.com/products/geomagic-design-x/geomagic-design-x-plans | Geomagic Design X plans/pricing | scan-to-CAD | B |
| 30 | https://www2.food4rhino.com/en/node/1873 | Mesh2Surface (Rhino plug-in) | scan-to-CAD | B (search summary; platform ambiguity noted) |
| 31 | https://www.autodesk.com/products/fusion-360/blog/convert-mesh-to-solid-surface-body-fusion-360/ | Fusion Convert Mesh | scan-to-CAD | B |
| 32 | https://docs.zoo.dev/modeling-app ; https://raw.githubusercontent.com/KittyCAD/modeling-app/main/LICENSE | Zoo Design Studio / text-to-CAD; MIT licence verified | AI CAD | A/B |
| 33 | https://arxiv.org/abs/2412.14042 ; https://github.com/filaPro/cad-recode (commit 03e3262, 2025-11-16; LICENSE.md = CC BY-NC 4.0) | CAD-Recode | AI scan-to-CAD | A (cloned) |
| 34 | https://github.com/prs-eth/point2cad (commit 81e15bf, 2024-09-25); https://arxiv.org/abs/2312.04962 | Point2CAD; LICENSE file Apache-2.0 but README says CC-BY-NC 4.0 | scan-to-CAD | A (cloned) |
| 35 | https://arxiv.org/abs/2409.17106 ; https://raw.githubusercontent.com/SadilKhan/Text2CAD/main/LICENSE | Text2CAD; repo licence CC BY-NC-SA 4.0 (fetched) | AI CAD | B/A |
| 36 | https://raw.githubusercontent.com/ChrisWu1997/DeepCAD/master/LICENSE | DeepCAD, MIT (fetched) | AI CAD dataset | A |
| 37 | https://arxiv.org/abs/2510.23429 | MiCADangelo (NeurIPS 2025), constrained-sketch reconstruction | AI scan-to-CAD | B (search summary) |
| 38 | https://arxiv.org/pdf/2608.00799 | CADENA stepwise CAD reverse engineering | AI scan-to-CAD | C (snippet only) |
| 39 | https://arxiv.org/html/2505.22914v3 | cadrille multimodal CAD reconstruction (RL) | AI CAD | B (snippet) |
| 40 | https://github.com/faizwashere/ScanDot (cloned commit dbd6f4e, 2026-11-13; GitHub path is faizwashere/ScanDot, README badges say faizfahmi77) | ScanDot | source inspection | A (cloned) |
| 41 | https://github.com/ChRotsides/3d-recon (commit 1cc1211, 2026-11-07) | 3d-recon, AGPL-3.0 | source inspection | A (cloned) |
| 42 | https://github.com/Qu4X/ReMeasure (commit 5a80ffe, 2026-09-16) | ReMeasure AR ruler, Apache-2.0 | source inspection | A (cloned) |
| 43 | https://github.com/sceneview/sceneview (commit cd4f081, 2026-12-06) | SceneView 4.79.0 | maturity | A (cloned, README read) |
| 44 | https://github.com/google-ar/arcore-android-sdk ; https://raw.githubusercontent.com/google-ar/arcore-android-sdk/master/LICENSE | ARCore SDK repo, licence sections (fetched) | licence analysis | A |
| 45 | https://developers.google.com/ar/develop/depth | ARCore Depth API (depth-from-motion, 0.5-5 m sweet spot) | depth limits | B (fetched) |
| 46 | https://developer.android.com/develop/xr/jetpack-xr-sdk/arcore | ARCore for Jetpack XR | XR path | B (fetched) |
| 47 | https://github.com/googlesamples/arcore-depth-lab | ARCore Depth Lab (Unity/C#, Apache-2.0) | depth samples | B (API metadata) |
| 48 | https://github.com/introlab/rtabmap ; https://raw.githubusercontent.com/introlab/rtabmap/master/LICENSE ; https://apps.apple.com/app/id1564774365 | RTAB-Map, BSD-3 (fetched), release 0.24.2 | SLAM | A/B |
| 49 | GitHub API / raw LICENSE for opencv/opencv (Apache-2.0), isl-org/Open3D (MIT), colmap/colmap ("new BSD"), alicevision/AliceVision (MPL-2.0), cdcseacave/openMVS (AGPL-3.0), UZ-SLAMLab/ORB_SLAM3 (GPL-3.0), rpng/open_vins (GPL-3.0), AprilRobotics/apriltag (BSD-2), google/filament (Apache-2.0), DepthAnything/Depth-Anything-V2 (Apache code; Small model Apache, Base/Large CC-BY-NC), YvanYin/Metric3D (BSD-2) | high-level CV licence/maturity | A (fetched) |
| 50 | https://dev.to/open-madscience/imagetosketch-5oh | imagetosketch FreeCAD tracer (WIP, no repo URL/licence stated) | photo-to-sketch prior art | B (fetched) |
| 51 | https://learn.adafruit.com/measuring-parts-from-product-photos-in-freecad | Adafruit tutorial | manual workflow baseline | B |
| 52 | https://search.f-droid.org/?q=caliper ; ?q=measure ; ?q=bluetooth+measurement | F-Droid search results | F-Droid gap | A (fetched) |
| 53 | https://discuss.grapheneos.org/d/8671-sandboxed-play-services-for-ar ; https://discuss.grapheneos.org/d/2220-google-play-services-for-ar | GrapheneOS forum threads on ARCore | ARCore-on-GrapheneOS risk | D (user threads, unanswered) |
| 54 | https://arxiv.org/pdf/2109.14757 ; https://www.itu.int/en/publications/Documents/tsb/2022-Kaleidoscope-Academic-Conference-Proceedings/files/basic-html/page122.html | ARCore drift / accuracy studies (cm scale) | AR accuracy | B (snippet) |
| 55 | https://arxiv.org/pdf/2012.06044 ; https://isprs-archives.copernicus.org/articles/XLVIII-2-W8-2024/211/2024/ ; https://www.mdpi.com/1424-8220/24/22/7311/html | Smartphone close-range photogrammetry accuracy | scan accuracy | B (snippet) |
| 56 | https://github.com/usnistgov/AR-PMI ; https://play.google.com/store/apps/details?id=com.cdm.supar | NIST AR-PMI (Unity/Vuforia, WIP); SuPAR (commercial CAD-overlay inspection) | AR inspection | B/C |
| 57 | https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/9342743 | US 9342743, AR support for operator measuring with caliper etc. | patent prior art | C (snippet; claims not read) |
| 58 | https://vtechworks.lib.vt.edu/items/5009aaad-4ecc-411d-a0ee-f92cb7535630 ; https://doaj.org/article/38a1e6a1981c4253bc289d4700f1ac02 ; https://researchportal.bath.ac.uk/en/publications/innovative-framework-for-immersive-metrology/ | AR dimensional inspection literature | academic | C |
| 59 | https://arxiv.org/abs/2403.09607 | pARam (HoloLens 2 parametric XR) | academic | B (fetched) |
| 60 | https://arxiv.org/html/2505.06507v1 ; https://arxiv.org/html/2507.09792v2 | Text-to-CadQuery, CADmium | AI CAD | B (snippet) |
| 61 | https://mdpi.com/2076-3417/15/12/6681 ; https://publikationen.bibliothek.kit.edu/1000194899/184854876 | Surveys on learning-based CAD reconstruction | academic | C (snippet) |
| 62 | https://www.hackster.io/news/input-freecad-dimensions-directly-from-bluetooth-calipers-ddf8203c0bf3 | Coverage of InstrumentInput (403 on fetch; search summary) | context | C |
| 63 | https://hackaday.com/2013/06/20/giving-digital-calipers-bluetooth ; https://hackaday.com/2019/07/04/hacked-calipers-make-automated-measurements-a-breeze | Older caliper-interface hacks | context | C |
