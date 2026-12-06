# Sources (merged index)

Merged on 2026-12-06 from the per-workstream files in `docs/sources/`, which remain the authoritative, fuller records (URL, what it is, date accessed, used for, reliability). Reliability ratings and "read via summary" flags are the original authors'; no source was independently re-verified after merging. Search-engine summaries and summarising-fetch results are low reliability and flagged in the per-workstream files.

| File | Workstream | Topic |
|---|---|---|
| [sources/WS-A.md](sources/WS-A.md) | A | Prior art, products, related projects |
| [sources/WS-B.md](sources/WS-B.md) | B | Bluetooth instruments and protocols |
| [sources/WS-C.md](sources/WS-C.md) | C | Android AR/XR, Pixel 10 Pro Fold, GrapheneOS |
| [sources/WS-D.md](sources/WS-D.md) | D | Feature recognition, reconstruction, fusion |
| [sources/WS-E.md](sources/WS-E.md) | E | Planner, constraint solvers, CAD |
| [sources/WS-F.md](sources/WS-F.md) | F | Instrument tracking, calibration, validation |
| [sources/WS-G.md](sources/WS-G.md) | G | Licensing, privacy, Linux companion |

Wave-2 documents (architecture, UX, planning) did essentially no new research; the one external fact they added is the Google Patents record for US 9342743 (single fetch, partly read) and a low-reliability search summary on Google developer verification.


---

## Workstream A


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

---

## Workstream B


All accessed 2026-12-06. "Inspected" means I cloned (`git clone --depth 1`) and read the source; "search snippet" means I only saw a web-search summary of the page and could not read the page itself; "fetched" means a page was read through the fetch tool (summarised by a small model, so quotes are paraphrases). Reliability: H = primary or code I read; M = secondary but specific; L = snippet, forum, or single-user report.

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://github.com/SylvacDev/BluetoothDevTools (commit 83af4ab, 2026-11-26) | Sylvac's official developer repo: GATT profile docs (README), PDF specs, Android Kotlin example `built-in/android/example`, Python/Rust/C libs. Inspected README, LICENSE, `gatt-profiles/README.md`, the Android example `.kt` files. PDFs not text-extracted (no PDF tool). | Sylvac SDS/SMS UUIDs, payloads, profiles, advertising, reconnect logic, licences | H |
| S2 | https://codeberg.org/stv0g/sylvac-measure (commit f8f7bad, 2026-06-21) | Python/bleak library for Sylvac BLE (Apache-2.0). Inspected `_constants.py`, `_protocol.py`, `device.py`. | Independent second implementation of SDS/SMS decode; commands | H |
| S3 | https://github.com/cesine/SylvacCalipers (commit ba674b9, 2016-02-22) | Fork of the Android BluetoothLeGatt sample with S_Cal EVO UUID table (Apache-2.0). Inspected. | Prior art; shows UUIDs were found by GATT browsing and left unlabelled | H |
| S4 | https://github.com/Benjaminbburn/Bluetooth-Calipers (commit e0668d3, 2022-05-30) | ESP32 reads iGaging/Mitutoyo-style 5-pin SPC port and types the value as a BLE keyboard. No licence file. Inspected `src/main.cpp`, README. | Digimatic-style decode; HID-wedge bridge pattern | H |
| S5 | https://github.com/mirdej/calipers (commit 540631a, 2024-08-30) | ESP32-C3 BLE-keyboard bridge plus an Arduino `Calipers` class for the Shumatech 2x24-bit protocol (MIT header in `Calipers.h`; no top-level LICENSE file). Inspected. | 24-bit scale decode with ISR; HID quirk (minus sign) | H |
| S6 | https://github.com/Mew463/esp32-caliper (commit 6499ba0, 2024-11-15) | KiCad ESP32-C3 caliper add-on, Arduino sketch. No LICENSE file found. Inspected README and `caliper_reading.ino`. | Single-word 24-bit variant, level-shifter lessons, triple sampling | H |
| S7 | https://github.com/alexandremendoncaalvaro/digital-caliper-hack-ble (commit 1a6e9b5, 2019-10-31) | Arduino reader of a cheap caliper plus BLE serial module (MIT). Inspected `Caliper.cpp`. | Another 24-bit decode variant (different scale factors) | H |
| S8 | https://github.com/Roger-random/mitutoyo (commit 28900ef, 2020-12-18) | Arduino Mitutoyo Digimatic SPC reader, 13-nibble layout in comments (MIT). Inspected. | Digimatic frame layout | H |
| S9 | https://www.shumatech.com/support/chinese_scales.htm | Protocol write-up for Chinese scales (fetched) | 48-bit/two-word protocol, 20480 counts/inch, levels, timing | M |
| S10 | https://0l.de/blog/2026/04/sylvac-freecad-input/ | Blog on using a used Sylvac S_Cal EVO with Python (fetched). | Real-world confirmation; used price EUR 90; HID vs GATT trade-off | M |
| S11 | https://github.com/seb-naudet/igaging-caliper (commit a963372, 2026-11-09) | NVDA add-on (GPL-2.0) for iGaging 100-700-B06 which pairs as "Bluetooth Keyboard". Inspected README. | Evidence that iGaging B06 is HID-only in practice (types F24, space, value) | H (README), M (claims) |
| S12 | https://github.com/JPDoesDev/Blind-Calipers (commit 995d3632, 2026-12-02) | Rust evdev reader of HID calipers (MIT). Inspected README. | HID wedge parsing (Enter/Tab or 400 ms silence); grabbing device | H |
| S13 | https://github.com/MachineryEnchantress/SpeakingCaliperApp (commit e50ac78, 2020-07-23) | Android app (GPL-3.0): EditText + TextToSpeech. Inspected `MainActivity.java`. | Shows HID-wedge on Android works only via a text field | H |
| S14 | https://github.com/ketan/Bosch-GLM50C-Rangefinder (commit 718b857, 2026-10-23) | BSD-3-Clause. ESP32 (NimBLE) and Python (bleak) reader for Bosch GLM 50-27 CG. Inspected `main.py`, `esp32/src/main.cpp`. | Bosch GATT UUIDs, enable command, float decode | H |
| S15 | https://github.com/piannucci/pymtprotocol (commit 15040e2, 2017-05-10) | macOS-only Python re-implementation of Bosch GLM 100 C "MT protocol" (no licence). Inspected `protocol.py`. | Older Bosch UUIDs, sync-container layout | H |
| S16 | https://github.com/pklaus/bsch (commit 430a303, 2021-04-18) | Package for Bosch GTC 400 C thermal camera files. Inspected: no GLM BLE code present, only "planned support". | Corrects a search-result claim | H |
| S17 | https://devzone.nordicsemi.com/f/nordic-q-a/80589/sniffing-a-bosch-laser-tape-2 | Forum thread with sniffed GLM120C traffic (fetched) | Bosch frame layout (`C0 55 10 06`, float at bytes 7-10), indications, no security observed | L-M |
| S18 | https://b4x.com/android/forum/posts/984849 | Forum post with Leica Disto X3/D2 UUIDs (fetched) | Leica UUIDs (unverified, conflicting) | L |
| S19 | https://blog.consol.de/?p=639 | Blog using a Leica laser meter via react-native-ble-plx (fetched) | Leica ships an SDK; UUIDs not public | L |
| S20 | https://phyphox.org/forums/printthread.php?tid=1240 | phyphox forum (fetched) | Leica DISTO ~2 Hz continuous distance via BLE | L |
| S21 | https://s120.supported.systems/developer/ | Third-party decoded docs for Huepar S120R-BT (service 0xAE30, F1 framing, sum checksum); derived from decompiled APK (fetched) | Example of a cheap laser meter that has been decoded; legal caution | L-M |
| S22 | https://www.mitutoyo.com/webfoo/wp-content/uploads/U-WAVE-Bluetooth-NPI.pdf and other Mitutoyo/dealer pages found by search (mitutoyo.eu download 9, dev.pim.mitutoyo.com/?p=27186, sumipol.com datasheets, MSI Viking, Zoro, Hoffmann) | U-WAVE Bluetooth bulletin and listings. The PDF is not text-extractable here; facts below come from search-engine summaries of these pages. | U-WAVE-TMB/TCB: BLE 4.2, 7 units per PC, Android app, USD ~205 | L-M |
| S23 | https://www.manualslib.com/manual/3083058/Garant-412780.html?page=11 and Hoffmann listings (e.g. hoffmann-group.com p/412790) | Garant/Hoffmann HCT Bluetooth 5.0 caliper manual (fetched): HID and APP modes, button-triggered only | Evidence of dual-profile commodity caliper | M |
| S24 | https://www.applevis.com/comment/198723 (and 198705, 198724) | User reports on iGaging B04/B06 HID behaviour (search snippets) | F24 key, English-layout need, no auto reconnect | L |
| S25 | https://community.element14.com/technologies/test-and-measurement/b/blog/posts/shahe-wireless-bluetooth-digital-calipers-a-quick-review | SHAHE 5101L review. Page fetch timed out twice; content known only from search snippets (BLE, author built custom app, price about GBP 35 on AliExpress, mode not remembered between power cycles). | Cheap generic BLE caliper lead | L |
| S26 | https://hackaday.com/2020/08/02/digital-caliper-talks-for-accessibility-with-this-app/ | Hackaday on the Speaking Caliper app (fetched); comment says BT calipers act as keyboards | Cheap BT calipers = HID | L-M |
| S27 | https://www.sylvac.ch/en/faq | Sylvac FAQ (fetched) | HID profile cannot be used by apps; Android 4.4+; range | M |
| S28 | https://shop.k-met.com/en/digital-caliper-sylvac-s-cal-evo-bt-smart-150mm-rect-810-1506-10-p9211181c24c249/ and https://www.tester.co.uk/sylvac-s-cal-evo-bluetooth-caliper | Retail listings (search snippets) | Sylvac price EUR 223.50 ex-VAT; GBP 243.50 ex-VAT | L-M |
| S29 | https://www.penntoolco.com/igaging-origin-cal-ip54-smart-wireless-absolute-caliper-6-100-700-b06 , grizzly.com T32261 | iGaging B06 listings (search snippets) | USD 62.95 to 119.99 | L-M |
| S30 | https://developer.android.com/develop/connectivity/bluetooth/bt-permissions | Android BT permissions (fetched, full text) | Permissions, neverForLocation | H |
| S31 | https://developer.android.com/develop/connectivity/bluetooth/ble/connect-gatt-server | Android GATT connect doc (fetched) | connectGatt deprecated in API 37 | H |
| S32 | https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing | CDM (fetched) | Association without location; presence observing in API 36 | H |
| S33 | https://developer.android.com/develop/background-work/services/fgs/service-types | FGS types (fetched) | connectedDevice prerequisites | H |
| S34 | https://source.android.com/devices/input/keyboard-devices.html ; https://android.googlesource.com/platform/frameworks/base/+/b361b30/data/keyboards/Generic.kl | Android key layout docs / Generic.kl (search snippets) | F13-F24 appear commented out in older Generic.kl revisions | L-M |
| S35 | https://developer.android.com/reference/android/accessibilityservice/AccessibilityService | AccessibilityService reference (search snippet) | Key-event filtering exists; policy caveat | M |
| S36 | https://github.com/NordicSemiconductor/Android-BLE-Library , .../Kotlin-BLE-Library , https://github.com/JuulLabs/kable , https://github.com/dariuszseweryn/RxAndroidBle (via api.github.com and release endpoints, fetched) | BLE library metadata: licence, pushed_at, latest release | Library table | H (metadata) |
| S37 | Stack Overflow / Nordic DevZone / Samsung forum / Espruino pages from one search (e.g. devzone.nordicsemi.com/f/nordic-q-a/63409) | Android concurrent-connection limit discussions (snippets) | Connection-limit claims, all unverified | L |
| S38 | https://www.bluetooth.com/specifications/specs/industrial-measurement-device-service-2/ | Bluetooth SIG IMDS 1.0, Adopted (fetched) | Standard GATT service for industrial measurement devices; no caliper mention found | M |
| S39 | https://discuss.grapheneos.org/ (several threads from one search) | GrapheneOS forum threads on Bluetooth (snippets) | Anecdotal Bluetooth issues only; nothing BLE-instrument specific | L |
| S40 | https://metrology.mahr.com/en-us/products/datasheet/4103402-digitaler-messschieber-marcal-16-ewri.pdf and related Mahr datasheets (search snippets) | MarCal 16 EWRi wireless with i-Stick receiver (4102220, up to 8 instruments, ~12 m) | Mahr uses a proprietary receiver, not phone-direct BLE (as far as found) | L-M |
| S41 | https://www.penntoolco.com/insize-wireless-digital-caliper-0-12-0-300mm-range-1113-300/ and other INSIZE listings (search snippets) | INSIZE wireless models exist (USD 306-611); radio type not stated | INSIZE: transport unverified | L |
| S42 | https://instructables.com/Hacked-Digital-Vernier-Caliper-Using-Arduino ; https://www.proscale.com/pub/media/wysiwyg/Digimatic_SPC_data_transfer.pdf ; https://www.caliper2pc.de/download/mitutoyo.php ; https://forum.arduino.cc/t/mitutoyo-digimatic-spc/78312 ; https://www.eevblog.com/forum/mechanical-engineering/mitutoyo-982-537-1-dro-display-with-series-572-linear-scales/msg5232903/ | Digimatic / 24-bit write-ups found by search. Only snippets read (proscale PDF is image-based; pcbheaven page returned HTTP 403). | Cross-checks on frame sizes, bit-order disagreements | L-M |
| S43 | https://hackaday.com/2013/06/20/giving-digital-calipers-bluetooth and https://hackaday.com/2023/03/11/a-fancy-connected-caliper-for-not-a-lot | Prior DIY adapters (snippets) | Prior art only | L |

---

## Workstream C


All accessed 2026-12-06. Reliability scale: HIGH = primary vendor/project page or release notes; MED = reputable secondary or search snippet of a primary page; LOW = forum report, README claim, or search-engine summary only.

**Collection caveats.**
- Pages were read through a summarising fetch tool, so facts are as summarised from the page, not raw HTML.
- GrapheneOS forum threads S37 were read as raw JSON posts from the forum's API.
- The agent shell became unusable (disk full) midway. No repositories were cloned, so no commit hashes or source files were inspected. Repo licence, activity, and star facts come from GitHub web pages only.
- Items marked "search snippet" were seen only in web-search result summaries, not on the page itself.

| ID | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://developers.google.com/ar/devices | ARCore supported devices list | Pixel 10 Pro Fold supported + Depth API; no ToF notes for Pixel 10 | HIGH |
| S2 | https://github.com/google-ar/arcore-android-sdk/releases | ARCore SDK release notes | Latest 1.57.0 (16 Oct, year not printed), 1.56.0 float-metre depth APIs, targetSdk 37 | HIGH (no years shown) |
| S3 | https://developer.android.com/develop/xr/jetpack-xr-sdk | Jetpack XR SDK overview | Library list, Developer Preview banner, ARCore-for-Jetpack-XR "only supports Android XR" warning | HIGH |
| S4 | https://developer.android.com/jetpack/androidx/releases/xr-arcore | ARCore for Jetpack XR release notes | 1.0.0 stable 2026-10-21, 1.1.0-alpha02 2026-11-18, alpha08 GPS-for-AR support, SpatialAnnotation, AugmentedImage, QrCode | HIGH |
| S5 | https://developer.android.com/jetpack/androidx/releases/xr-scenecore | SceneCore release notes | 1.0.0 stable, 1.1.0-alpha02 (2026-11-18) | HIGH |
| S6 | https://developers.google.com/ar/develop/depth | ARCore Depth concept | Depth-from-motion + ML, optional ToF fusion, 0 to 65 m, best 0.5 to 5 m | HIGH |
| S7 | https://developers.google.com/ar/develop/java/depth/raw-depth | Raw Depth guide | uint16 depth, Y8 confidence 0 to 255, no sensor needed | HIGH |
| S8 | https://developer.android.com/develop/xr/jetpack-xr-sdk/work-with-arcore | ARCore for Jetpack XR guide | Session create on XR device or supported ARCore device | HIGH |
| S9 | https://developer.android.com/develop/xr/jetpack-xr-sdk/arcore/depth.md.txt | Jetpack XR depth guide | DepthEstimationMode, permission, device types listed (headsets/wired glasses) | HIGH |
| S10 | https://developers.google.com/ar/reference/java/com/google/ar/core/Config | ARCore Config reference | Config options list | HIGH |
| S11 | https://developers.google.com/ar/develop/java/camera-configs | Camera configs | 30/60 fps filter, depth sensor usage, fixed focus default, no high-res CPU sizes stated | HIGH |
| S12 | https://developers.google.com/ar/develop/java/camera-sharing | Shared Camera API | CPU 640x480 + GPU ~1920x1080 default, extra streams, undocumented limits | HIGH |
| S13 | https://developers.google.com/ar/develop/java/augmented-images | Augmented Images | 20 images, quality score, moving images | HIGH |
| S14 | https://developers.google.com/ar/develop/java/cloud-anchors/overview-android | Cloud Anchors | Needs internet, uploads feature map | HIGH |
| S15 | https://developers.google.com/ar/develop/geospatial | Geospatial API | VPS from Street View, outdoor focus | HIGH |
| S16 | https://developers.google.com/ar/reference/java/com/google/ar/core/Camera | Camera reference | getPose, intrinsics, tracking state/failure reason; no extrinsics or physical camera ID | HIGH |
| S17 | https://developers.google.com/ar/reference/java/com/google/ar/core/CameraIntrinsics | CameraIntrinsics reference | fx, fy, cx, cy in pixels; distortion not mentioned | HIGH |
| S18 | https://developers.google.com/ar/reference/java/com/google/ar/core/CameraConfig | CameraConfig reference | Image/texture size, FPS range, camera ID, depth/stereo usage | HIGH |
| S19 | https://developers.google.com/ar/discover/supported-devices | What "supported" means | Certification, shipped with Google Play, 85% Depth API support Nov 2026 | HIGH |
| S20 | https://developers.google.com/ar/develop/java/enable-arcore | Enable ARCore | Play Store install flow, requestInstall downloads device profile, network may be needed | HIGH |
| S21 | https://developers.google.com/ar/develop/anchors | Anchors guidance | Local anchors app-instance only, drift, 8 m guidance | HIGH |
| S22 | https://developers.google.com/ar/develop/java/instant-placement/developer-guide | Instant Placement | Approximate distance, no accuracy figures | HIGH |
| S23 | https://developers.google.com/ar/develop/java/depth/overview | Depth overview | Occlusion use, accuracy statements | HIGH |
| S24 | https://developer.android.com/reference/kotlin/androidx/xr/arcore/SpatialAnnotation | SpatialAnnotation reference | Experimental quad tracking API, 1.1.0-alpha02 | HIGH |
| S25 | https://developer.android.com/reference/kotlin/androidx/xr/runtime/SessionCreateResult | SessionCreateResult | ApkRequired / UnsupportedDevice cases | HIGH |
| S26 | https://developer.android.com/develop/xr/devices | Android XR device types | Headsets, wired glasses, audio/display glasses | HIGH |
| S27 | https://developer.android.com/develop/xr/openxr | OpenXR on Android XR | OpenXR 1.1; marker/image/object tracking, depth, anchors, scene mesh | HIGH |
| S28 | https://developer.android.com/media/camera/camera2/multi-camera | Camera2 multi-camera | Logical vs physical cameras, LENS_DISTORTION, physical IDs | HIGH |
| S29 | https://developer.android.com/media/camera/camera2/foldable-devices | Foldable devices and cameras | Active physical ID changes on fold, do not cache characteristics | HIGH |
| S30 | https://developer.android.com/develop/ui/compose/layouts/adaptive/foldables/make-your-app-fold-aware | Fold-aware Compose | FoldingFeature, tabletop/book posture, no hinge angle | HIGH |
| S31 | https://en.wikipedia.org/wiki/Pixel_10 | Pixel 10 family article | Tensor G5 TSMC 3 nm, base Pixel 10 specs (Pro Fold section not on page) | MED |
| S32 | https://store.google.com/us/product/pixel_10_pro_fold_specs?hl=en-US (and regional variants) | Google Store Pixel 10 Pro Fold specs | Camera specs, LDAF, sensors, Bluetooth 6, UWB, 16 GB RAM. Direct fetch was truncated; facts from search-result snippets | MED |
| S33 | https://www.notebookcheck.net/Tensor-G5-exhibits-middling-performance-alongside-Pixel-10-Pro-Fold-on-Geekbench.1055149.0.html ; https://9to5google.com/2025/08/27/google-pixel-10-tensor-g5-chip-benchmarks-heat/ ; Beebom and HotHardware Pixel 10 reviews | Tensor G5 benchmark and thermal reviews | GPU name for Pro Fold (leak), sustained-load numbers for Pixel 10 Pro/XL (search snippets) | LOW-MED |
| S34 | https://grapheneos.org/usage | GrapheneOS usage guide | Sandboxed Play model, Sensors/Network toggles, camera permission, Storage Scopes | HIGH |
| S35 | https://grapheneos.org/faq | GrapheneOS FAQ | Pixel 10 Pro Fold supported to Oct 2032, Network permission, USB-C | HIGH |
| S36 | https://grapheneos.org/releases | GrapheneOS release notes | Latest 2026120400; 2025030700 AR install fix; auto-install disable; kernel notes | HIGH |
| S37 | https://discuss.grapheneos.org/d/8671 ; /d/2643 ; /d/20509 ; /d/1512 (read via https://discuss.grapheneos.org/api/discussions/<id>) | GrapheneOS forum threads on Play Services for AR | Install history and user reports | LOW (user reports) |
| S38 | https://github.com/GrapheneOS/os-issue-tracker/issues/4956 | "Cannot enable Google AR services" | ENABLE button bug, fix in 2025030700, 2026 recurrences | MED |
| S39 | https://github.com/GrapheneOS/os-issue-tracker/issues/7679 | Pixel 10a Google Camera crash | EdgeTPU SELinux denial; fixed via adevtool PR 335 (2026-06-05) | MED |
| S40 | https://github.com/GrapheneOS/os-issue-tracker/issues/4332 | Google Camera Add Me crash | Open issue; AR services installed | MED |
| S41 | https://github.com/streetcomplete/StreetMeasure/issues/19 | StreetMeasure issue | Maintainer confirms the app needs Google Play Services for AR | MED |
| S42 | https://github.com/beldatronai/scan-and-map/pull/3 | ScanMap PR | Claims GrapheneOS Pixel use, Network toggle on AR services, unverified across versions | LOW |
| S43 | https://github.com/SceneView/sceneview and /releases | SceneView repo | Apache-2.0, v4.79.0 (2026-12-02), Android stable, single named maintainer | MED |
| S44 | https://github.com/google/filament/releases | Filament releases | v1.81.1 (04 Dec), v1.81.0 (17 Nov) | HIGH (licence not shown) |
| S45 | https://pmc.ncbi.nlm.nih.gov/articles/PMC9785098/ | Kim et al., Sensors 2022, four proprietary VIO systems | ARCore drift numbers (LG V60, ARCore 1.29) | HIGH |
| S46 | https://arxiv.org/pdf/1807.09828 | ADVIO dataset | ARCore loop-closure jumps (search snippet) | MED |
| S47 | https://par.nsf.gov/biblio/10358173 | Scargill et al., Here To Stay, 2022 | Position errors above 10 cm on best phones. The 3.4 cm / 25.1 cm figures came from a search summary and are not confirmed | HIGH (abstract) / LOW (extra numbers) |
| S48 | https://arxiv.org/pdf/2204.01693 | Monocular social-distance depth study | ARCore depth error versus LiDAR on OnePlus 6 (search snippet) | LOW |
| S49 | https://github.com/rpng/open_vins | OpenVINS | GPL-3.0, v2.7 (2023-05), ROS | MED |
| S50 | https://github.com/UZ-SLAMLab/ORB_SLAM3 | ORB-SLAM3 | GPLv3, V1.0 2021-12-22, commercial licence available | MED |
| S51 | https://github.com/VladyslavUsenko/basalt | Basalt | BSD-3-Clause, desktop only | MED |
| S52 | https://github.com/HKUST-Aerial-Robotics/VINS-Mono | VINS-Mono | GPL-3.0, iOS port referenced | MED |
| S53 | https://github.com/AaltoML/HybVIO | HybVIO | GPLv3, research-only | MED |
| S54 | https://github.com/goldbattle/open_vins_mobile | OpenVINS mobile (Android) | GPL-3.0, Camera2 to JNI, 57 stars, no performance claims | MED |
| S55 | https://github.com/openxrlab/xrslam | XRSLAM | Apache-2.0, iOS app listed | MED |
| S56 | https://github.com/AprilRobotics/apriltag and raw LICENSE.md | AprilTag | BSD-2-Clause, estimate_tag_pose, IPPE_SQUARE note | HIGH |
| S57 | https://arxiv.org/pdf/1908.01450 (TopoTag) ; https://arxiv.org/pdf/2103.09141 ; AprilTag drone study (search results) | Marker pose accuracy results | Tag position and rotation error figures (search snippets) | LOW-MED |
| S58 | https://www.ncbi.nlm.nih.gov/pmc/articles/PMC6960891/ | Analysis and Improvements in AprilTag Based State Estimation | Yaw error dominance (search snippet) | MED |
| S59 | https://github.com/lturing/ORB_SLAM3_modified ; https://www.graphics.tu-bs.de/publications/moller2020porting ; https://github.com/openxrlab/xrslam ; OpenVIO arXiv result | Android-adjacent VIO items found by search | ORB-SLAM3 data-capture Android app; VINS-Mobile Android port; OpenVIO; Kimera-VIO licence (search snippets only) | LOW |
| S60 | https://blog.google/products-and-platforms/platforms/android/samsung-galaxy-xr/ | Galaxy XR launch post | First Android XR headset, 2025-10-22 | HIGH |
| S61 | https://github.com/google-ar/arcore-android-sdk | ARCore SDK repo page | Additional Terms of Service, disclosure requirement, repo layout | MED |
| S62 | https://www.androidauthority.com/no-grapheneos-google-pixel-11-3704622/ | Android Authority on Pixel 11 | Reported lack of GrapheneOS support for Pixel 11 (search result) | LOW |
| S63 | https://xdaforums.com/t/pixel-11-series-will-not-get-graphaneos-support.4799981/ | XDA thread | Same, with conflicting follow-up report (search result) | LOW |

---

## Workstream D


All accessed 2026-12-06. "Reliability": H = primary source opened this session; M = primary abstract/page only, or peer-reviewed but seen via a search-engine summary; L = vendor/blog/aggregator or search-summary only (do not rely on without re-checking).

Note on tooling: web search returns model-written summaries, so any number that I did not confirm on the primary page is marked "summary only". Late in the session the shell became unusable (disk full on the temp volume), so a few planned repo checks (e.g. Open3D header inspection) were replaced by documentation fetches; these are flagged in the docs.

### A. Papers, standards, documentation

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://developers.google.com/ar/develop/depth | ARCore Depth overview | "0-65 m", "most accurate 0.5-5 m", no error figures stated | H |
| S2 | https://developers.google.com/ar/develop/java/depth/raw-depth | ARCore Raw Depth guide | confidence image semantics (0-255), no HW sensor required, resolution/units not stated | H |
| S3 | https://pmc.ncbi.nlm.nih.gov/articles/PMC8593014 | Luetzenburg et al. 2021, iPhone 12 Pro / iPad Pro LiDAR accuracy (Sci Rep) | LiDAR phone comparator: +-1 cm for objects >10 cm, detection limit ~5 cm, 14 boxes 14x6x2..50x30x52 cm | H |
| S4 | https://arxiv.org/pdf/2204.01693 | Social-distancing depth paper; compares ARCore SLAM points vs LiDAR | MAE 23-30 cm, OnePlus 6, single scene (sparse SLAM points, NOT Depth API) | L (search summary only) |
| S5 | https://isprs-archives.copernicus.org/articles/XLIII-B2-2022/201/2022/ | ISPRS 2022: ARCore depth maps to point clouds in real time | abstract only fetched; a search summary quoted RMS 13-15 cm / dense cloud ~7 cm, which I could NOT confirm | L for numbers |
| S6 | https://arxiv.org/abs/2012.06044 | Mesoscopic photogrammetry with unstabilised phone camera | abstract: "tens-of-micron accuracy" for mm-scale HEIGHT variation at several-cm range; a different problem from part dimensions; do not extrapolate | M |
| S7 | https://arxiv.org/html/2507.02546v1 | MoGe-2 paper | metric point-map Rel error tables (MoGe-2, UniDepth V2, Depth Pro, Metric3D V2); stated limitations | H |
| S8 | https://arxiv.org/abs/2410.02073 | Depth Pro paper (abstract) | zero-shot metric depth, 0.3 s / 2.25 MP on a standard GPU; no accuracy numbers on abstract page | M |
| S9 | https://arxiv.org/html/2403.17888 | 2DGS paper | DTU Chamfer: 2DGS 0.80, SuGaR 1.33, 3DGS 1.96, NeuS 0.84; 800x600 images; unit not stated in text | H |
| S10 | https://arxiv.org/abs/2404.10772 | Gaussian Opacity Fields (abstract) | abstract only; no numbers fetched (a search summary said GOF ~0.74 on DTU, unconfirmed) | M |
| S11 | https://isprs-archives.copernicus.org/articles/XLIX-B2-2026/451/2026/ ; https://www.ncbi.nlm.nih.gov/pmc/articles/PMC12300396/ | 2026 ISPRS and 2025 Sensors comparisons 3DGS/2DGS vs photogrammetry | qualitative: photogrammetry still better geometry than 3DGS on opaque objects; seen via search summary | L |
| S12 | https://3dprinting.com/scanners/3d-scanning-with-your-phone/ ; https://www.yidimu.com/en/resources/photogrammetry-vs-structured-light-scanning-for-small-parts.html | Blog/vendor guides | "1-5 mm" shoebox-size smartphone photogrammetry; ">0.5 mm" small parts. Vendor claims, treat as anecdote | L |
| S13 | https://eprintspublications.npl.co.uk/2043/1/mgpg40.pdf | NPL Measurement Good Practice Guide No. 40, "Callipers and micrometers", D. Flack, 2014 | worked caliper uncertainty budget (u_c 0.018 mm, U 0.035 mm k=2), Abbe, parallax, temperature, small-hole inside-jaw error table | H (I downloaded and text-extracted the PDF) |
| S14 | https://uk.rs-online.com/web/p/calipers/2455676 | Distributor listing, Mitutoyo 500-196-30 | +-0.02 mm accuracy, 0.01 mm resolution, 150 mm. Mitutoyo datasheet NOT opened | M |
| S15 | https://mitutoyo.com/metrology-insights/mitutoyo-calipers-digital-dial-and-vernier-calipers-precision-measurement-tools-for-manufacturing/ | Mitutoyo explainer | caliper not Abbe-compliant | M |
| S16 | https://docs.opencv.org/4.x/df/d4a/tutorial_charuco_detection.html | OpenCV ChArUco tutorial | ArUco corners imprecise; ChArUco preferred for precision; disable marker corner refinement | H |
| S17 | https://arxiv.org/abs/2403.04583 | Song et al., CVPR 2024, unbiased estimator for distorted conics | ellipse-centre bias from lens distortion; checkerboard corners unbiased | M (search summary) |
| S18 | https://arxiv.org/abs/1902.04541 ; https://isprs-archives.copernicus.org/articles/XLVIII-2-W7-2024/65/2024/ | Ellipse centre != projected circle centre; eccentricity error | perspective bias of circle centre | M (search summary) |
| S19 | https://api.crossref.org/works/10.3390%2FS23020728 | Sensors 2023: 14 smartphones calibrated on a checkerboard field | intrinsic parameters less stable than DSLR (abstract truncated in my view) | L |
| S20 | https://arxiv.org/abs/2409.09788 | Q-Spatial Bench (EMNLP 2024) | VLMs weak at quantitative distances; reference-object prompting helps | M |
| S21 | https://developers.google.com/ml-kit/genai/prompt/android/get-started | ML Kit GenAI Prompt API | up to 10 images/request, ~4000-token window, quota per app, API 26+, not on unlocked bootloader, 1.0.0-beta5 | H |
| S22 | https://android-developers.googleblog.com/2025/10/ml-kit-genai-prompt-api-alpha-release.html | Prompt API alpha announcement | "performs best on Pixel 10 (Gemini Nano v3)" | M (search summary) |
| S23 | https://developers.google.com/edge/litert/next/tensor-sdk | Google Tensor SDK for LiteRT | Tensor G5/G6, beta, sign-up for experimental access, Ubuntu 22.04 + Bazel workstation | H |
| S24 | https://developers.googleblog.com/en/litert-the-universal-framework-for-on-device-ai/ | LiteRT overview | CompiledModel GPU path, legacy delegates deprecated, NNAPI removal from 2027 (per search summary) | M |
| S25 | https://arxiv.org/abs/2501.07256 | EdgeTAM | 16 FPS on iPhone 15 Pro Max (CoreML), 22x faster than SAM 2; no Android numbers | M |
| S26 | https://huggingface.co/google/gemma-3n-E4B-it-litert-preview ; https://developers.google.com/edge/litert-lm/overview | Gemma 3n LiteRT / LiteRT-LM | gated under Gemma terms; benchmarks on Galaxy S25 Ultra, not Pixel | M |
| S27 | https://onnxruntime.ai/docs/execution-providers/ | ONNX Runtime execution providers | NNAPI, XNNPACK, QNN listed; no Tensor/Pixel-specific EP | H |
| S28 | https://www.open3d.org/docs/latest/tutorial/geometry/pointcloud.html | Open3D point-cloud tutorial | `segment_plane` RANSAC, `detect_planar_patches`, DBSCAN; no cylinder/sphere RANSAC on that page | H |
| S29 | https://www.open3d.org/docs/latest/tutorial/pipelines/rgbd_integration.html | Open3D RGBD integration tutorial | ScalableTSDFVolume, voxel 7.8 mm, "lower voxel = more sensitive to depth noise" | H |
| S30 | https://doc.cgal.org/latest/Shape_detection/index.html ; https://raw.githubusercontent.com/CGAL/cgal/master/Shape_detection/package_info/Shape_detection/license.txt | CGAL Shape Detection (6.2.1 docs) + licence file | Efficient RANSAC (plane, sphere, cylinder, cone, torus), region growing; licence file reads "GPL (v3 or later)" | H |
| S31 | https://cg.cs.uni-bonn.de/backend/v1/files/publications/schnabel-2007-efficient.pdf | Schnabel, Wahl, Klein 2007, Efficient RANSAC | original method, randomised, may miss small shapes | M |
| S32 | https://www.bipm.org/documents/20126/2071204/JCGM_100_2008_E.pdf | JCGM 100:2008 (GUM) | URL resolves to a PDF (binary not parsed); cited for law of propagation of uncertainty and u/U/k conventions from general knowledge | M |
| S33 | https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10648760/ ; https://link.springer.com/article/10.1007/s00414-026-03921-y | Smartphone photogrammetry on heads/faces | S22 head measurement bias about -1.15 +- 0.53 mm; faces vs structured light: caution. Human-body, not machined parts. Search summary only | L |

### B. Repositories inspected (shallow clone, read only, nothing executed, no code copied)

| # | Repo | Commit inspected | Last commit date | Licence found (file / README / model card) |
|---|---|---|---|---|
| R1 | https://github.com/prs-eth/point2cad | 81e15bfa952aee62cf06cdf4b0897c552fe4fb3a | 2024-09-25 | LICENSE file is Apache-2.0 text, README says "CC-BY-NC 4.0 ... research only". CONFLICT; treat as non-commercial. Needs PyMesh/Docker + GPU |
| R2 | https://github.com/Hippogriff/parsenet-codebase | 223ed936b456b3a6cc3259222303b93143c3fee2 | 2020-09-25 | NO licence file found (default: all rights reserved). Pretrained weights linked from Point2CAD README |
| R3 | https://github.com/lingxiaoli94/SPFN | 8c0ce59d762781b5e13d18826bac3a3d4e94ce8c | 2020-12-03 | MIT (LICENSE + README) |
| R4 | https://github.com/filaPro/cad-recode | 03e3262119b38939feaa44b8368ad8db99243d47 | 2025-11-16 | LICENSE.md = CC BY-NC 4.0; HF models filapro/cad-recode and -v1.5 = cc-by-nc-4.0 (HF API); base model Qwen2-1.5B |
| R5 | https://github.com/col14m/cadrille | d72acc687273d31d62afe62eb9ded8b66b835321 | 2026-09-01 | code Apache-2.0; HF weights maksimko123/cadrille(-rl) = cc-by-nc-4.0 (HF API); Qwen2-VL based |
| R6 | https://github.com/mikacuy/point2cyl | 6a6b67e940cbad83dc0d3ab4ad8a10c7e3669fca | 2023-10-09 | MIT |
| R7 | https://github.com/colmap/colmap | 950bddb | 2026-12-04 | BSD (new BSD) |
| R8 | https://github.com/cdcseacave/openMVS | 8dad1e7 | 2026-11-26 | AGPL-3.0 |
| R9 | https://github.com/alicevision/AliceVision | 659b330 | 2026-12-04 | MPL-2.0 (some libmv MIT) |
| R10 | https://github.com/openMVG/openMVG | e0162ae | 2026-11-06 | MPL-2.0 |
| R11 | https://github.com/ChaoningZhang/MobileSAM | f706ad9 | 2026-05-05 | Apache-2.0 |
| R12 | https://github.com/facebookresearch/EdgeTAM | 7711e01 | 2026-01-26 | Apache-2.0 |
| R13 | https://github.com/facebookresearch/sam2 | 2b90b9f | 2024-12-15 | Apache-2.0 |
| R14 | https://github.com/isl-org/Open3D | 2ce4f7e | 2026-11-13 | MIT |
| R15 | https://github.com/microsoft/MoGe | 74fbce0 | 2026-08-19 | code MIT (DINOv2 parts Apache-2.0); weights licence not checked; README now lists MoGe-3 (arXiv 2607.17967, not evaluated) |
| R16 | https://github.com/apple/ml-depth-pro | 9e65e4d | 2026-09-11 | Apple custom software licence (applies to code and weights per README); not OSI; read before use |
| R17 | https://github.com/DepthAnything/Depth-Anything-V2 | a561b84 | 2026-03-24 | Small = Apache-2.0; Base/Large/Giant = CC-BY-NC-4.0 |
| R18 | https://github.com/lpiccinelli-eth/UniDepth | 8d8cfe4 | 2025-05-18 | CC BY-NC 4.0 |
| R19 | https://github.com/YvanYin/Metric3D | eb5b6fa | 2025-03-13 | BSD 2-clause code; commercial enquiries redirected to authors |

Raw licence files fetched via URL (not cloned): PCL (BSD-3, https://raw.githubusercontent.com/PointCloudLibrary/pcl/master/LICENSE.txt), ncnn (BSD-3, Tencent/ncnn LICENSE.txt), Ceres Solver (BSD-style, ceres-solver/ceres-solver LICENSE), AprilTag (BSD-2, AprilRobotics/apriltag LICENSE.md), OpenCV 4.x (Apache-2.0), LiteRT (Apache-2.0).

Not fetched / not found: any peer-reviewed ARCore Depth API accuracy-vs-distance study; any Android latency benchmark for MobileSAM/EdgeTAM; any ONNX Runtime Tensor-G5 acceleration statement; Mitutoyo manufacturer datasheet; any phone-photogrammetry study on small machined parts with CMM reference.

---

## Workstream E


All access dates are 2026-12-06. "Inspected" means I read the file(s) in a shallow clone under /tmp/metrologie-research/ (read only, nothing built or run). "Search result only" means I saw it in a WebSearch snippet and did not open the primary page, so reliability is lower.

Environment note: the shared /tmp volume filled up partway through the session (Bash stopped starting). All source inspection that was done before that is recorded below. After that, only Read, WebSearch and WebFetch were usable, so nothing in these docs was executed or benchmarked. Numbers in worked examples are hand-computed and labelled as such.

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://github.com/solvespace/solvespace (commit 5553e843a9c33f79aca175f329c9c0d38d85bd11, 2026-11-23; COPYING.txt = GPLv3) | SolveSpace source. Inspected include/slvs.h, src/slvs/lib.cpp, src/slvs/CMakeLists.txt, src/system.cpp, src/file.cpp, js/README.md | libslvs API, dof/failed/result semantics, rank code, global-state design, Emscripten/Python targets, .slvs header | High (primary source) |
| S2 | https://github.com/FreeCAD/FreeCAD (commit cbe00e709f1a0bd0e75b0dc466fff57084ab0092, 2026-12-05; planegcs files SPDX LGPL-2.1-or-later) | FreeCAD source. Inspected src/Mod/Sketcher/App/planegcs/*, SketchObject.pyi, Constraint.pyi | planegcs dependencies, diagnose/conflicting/redundant API, Sketcher Python API | High |
| S3 | https://github.com/KittyCAD/ezpz (commit 1b34059c75b4962517638a3eef8fe6dd88b9e1dc, 2026-11-20; MIT; crate v0.2.29) | Rust 2D constraint solver (Zoo/KittyCAD). Inspected Cargo.toml, README, CHANGELOG, src/lib.rs, src/analysis.rs, src/solver/find_dof.rs, src/constraints.rs | DOF analysis method, constraint list, deps (faer), feature gaps | High |
| S4 | https://github.com/Salusoft89/planegcs (commit 9d26baef0b240fe0eef4186d4e5e5e66ec3620b7, 2026-10-05; package.json license LGPL-2.0-or-later; version 1.3.0) | WebAssembly port of FreeCAD planegcs, npm @salusoft89/planegcs | Proof planegcs can be compiled standalone; license (a registry listing said MulanPSL-2.0, the repo itself says LGPL) | High for repo contents |
| S5 | https://github.com/arris-labs/laman (commit 4dde420e41249851fb53d6d1412d900872434e31, 2026-11-18; MIT OR Apache-2.0); https://crates.io/crates/laman | New Rust 2D sketch solver with generic rigidity count; crates.io metadata says created 2026-11-01, 63 downloads, v0.4.0 | Rigidity/redundancy API, maturity | Medium (README inspected; code not audited; project is 5 weeks old) |
| S6 | https://crates.io/crates/arael-sketch-solver (repo https://github.com/harakas/arael); crate tarball 0.6.2 Cargo.toml inspected, MIT | Rust 2D sketch solver | Existence, licence, version (crates.io API reports max 0.10.0 updated 2026-12-05) | Low-Medium (metadata only; source not read) |
| S7 | https://github.com/CADmium-Co/ISOtope (commit 3300275adb23811d6844cd9deefb5706b9780f0e, 2025-03-10; LICENSE.md = Elastic License 2.0) | Rust gradient-descent sketch solver | Ruled out: Elastic License 2.0 is not open source | High (licence file read) |
| S8 | https://docs.rs/crate/slvs/latest and https://lib.rs/crates/slvs | `slvs` Rust wrapper for SolveSpace (rust_slvs, last release 0.6.0 June 2023 per search snippet) | Existing wrapper; staleness | Low (search result only) |
| S9 | https://pypi.org/project/planegcs/ ; https://planegcs.readthedocs.io/en/stable/ | Python bindings for planegcs (LGPL-2.1+ per search snippet) | Linux companion option | Low (search result only) |
| S10 | https://github.com/Open-Cascade-SAS/OCCT (commit 4dbfdcc448c0b3e565488afcd626c84483172db9, 2026-11-11); LICENSE_LGPL_21.txt, OCCT_LGPL_EXCEPTION.txt | OCCT source. Inspected README licence section, root CMakeLists.txt (ANDROID branches), OCCT_LGPL_EXCEPTION.txt, GccAna package file list | Licence + exception text, Android build support in CMake, absence of a DOF solver | High |
| S11 | https://dev.opencascade.org/doc/occt-7.7.0/overview/html/samples_java_android_occt.html ; https://www.github.com/Open-Cascade-SAS/OCCT-samples-kotlin | Official OCCT Android JNI viewer sample and a Kotlin conversion | Evidence OCCT has an Android/JNI path (import only in sample) | Medium (search snippets) |
| S12 | https://github.com/CadQuery/cadquery (commit c3486d1a5a7b29ecc5eae074b8fbf4ac019abdd1, 2026-11-30; Apache-2.0) | CadQuery. Inspected LICENSE, setup.py deps (cadquery-ocp==8.0.1.1, python>=3.11), exporters/__init__.py (STL STEP AMF SVG TJS DXF VRML VTP 3MF BREP BIN), occ_impl/solver.py (casadi) | Export capabilities, dependency chain | High |
| S13 | https://github.com/gumyr/build123d (commit 1b820007eaee1987a752bbec9afe87cee37e9ee6, 2026-12-04; Apache-2.0) | build123d. Inspected pyproject.toml deps (cadquery-ocp-novtk >=8.0,<8.1, ocpsvg, ocp_gordon), __init__.py, drafting.py, mesher.py (lib3mf), brep_from_stl.py (dated 2026-04-08) | Export/drafting/3MF/mesh-to-primitive features | High |
| S14 | https://github.com/openscad/openscad (commit 72384698442534aa34c79e36158b4d26d3beb837, 2026-12-05). COPYING (GPLv2 + CGAL exception), src/core/Context.cc header (GPL v2 or later) | OpenSCAD | Licence, role as script target | High |
| S15 | https://github.com/openscad/openscad-playground ; https://github.com/ochafik/openscad-wasm | OpenSCAD WebAssembly builds | Possible on-device rendering route (not tested) | Low (search results only; licence of the playground unclear in results) |
| S16 | https://wiki.freecad.org/Release_notes_1.1 | FreeCAD 1.1 release notes (release date 2026-03-24 per wiki snippet) | FreeCAD version context | Medium |
| S17 | https://wiki.freecad.org/File_Format_FCStd | .FCStd layout: zip with Document.xml, GuiDocument.xml, per-object BREP files, thumbnails | FCStd structure | Medium (wiki, search snippet) |
| S18 | https://pypi.org/project/cadquery-ocp/ ; https://github.com/CadQuery/ocp-build-system/wiki/Building-and-Publishing-Wheels | OCP wheels: manylinux x86_64 and aarch64, CPython 3.11-3.13 per snippet; no Android wheel found | Android viability of CadQuery/build123d | Medium (absence of evidence) |
| S19 | https://github.com/lessthanoptimal/ejml | EJML: Apache-2.0, Java, QR/SVD/LU/Cholesky, sparse modules | Kotlin/JVM linear algebra | Medium (README summary via fetch) |
| S20 | https://github.com/Hipparchus-Math/hipparchus | Hipparchus: Apache-2.0, has hipparchus-optim module | JVM optimisation library | Medium (fetch did not confirm which optimizers) |
| S21 | https://github.com/optimatika/ojAlgo | ojAlgo: MIT, latest 58.0.0 (Java 22) / 57.7.0 (Java 11), dated 2026-11-11 per README | JVM linear algebra | Medium |
| S22 | Maven Central search API (search.maven.org solrsearch), queried 2026-12-06 | Returned EJML 0.44.0 (2025-03-22) and ojAlgo 55.2.0 (2025-04-25), which contradict the GitHub READMEs (EJML 0.46.0, ojAlgo 58.0.0) | Showed the index lags; do not use it for version claims | Low |
| S23 | https://www.cs.purdue.edu/cgvlab/papers/cmh/decompJSC01a.pdf | Hoffmann, Lomonosov, Sitharam, "Decomposition plans for geometric constraint systems, Part I: Performance measures for CAD", J. Symbolic Computation 31 (2001) 367-408 | DR-planning concept | Not opened, bibliographic details from search results |
| S24 | https://www.cs.purdue.edu/cgvlab/papers/cmh/decompJSC01b.pdf | Part II: New algorithms, JSC 31 (2001) 409-427 | DR-planning algorithms | Not opened |
| S25 | https://portal.mardi4nfdi.de/wiki/Publication:1375495 | Jacobs and Hendrickson, "An algorithm for two-dimensional rigidity percolation: the pebble game", J. Comput. Phys. 137(2) 346-365 (1997) | Pebble game for Laman counts | Bibliographic record only |
| S26 | https://www.cs.purdue.edu/cgvlab/www/resources/papers/Fudos-ACMTOG-1997-A_Graph_Constructive_Approach_to_Solving_Systems_of_Geomeric_Cons.pdf | Fudos and Hoffmann, "A graph-constructive approach to solving systems of geometric constraints", ACM TOG 16(2) 1997 | Graph-constructive analysis (well/over/under-constrained) | Not opened |
| S27 | https://core.ac.uk/download/4396378.pdf | R. Light, "Symbolic Dimensioning in Computer-Aided Design", MIT 1980 | Early dimension sufficiency/redundancy analysis | Not opened; described in search snippet |
| S28 | https://patents.google.com/patent/US4951227 | Todd (Tektronix), "Dimension analysis of drawings", US 4,951,227 | Graph reduction for dimension sufficiency | Not opened; snippet |
| S29 | https://link.springer.com/article/10.1007/s41095-020-0179-3 | Zeng et al., "View planning in robot active vision: a survey", Computational Visual Media 6(3) 2020 | Next-best-view literature | Not opened; abstract only |
| S30 | https://rd.springer.com/chapter/10.1007/978-0-387-35495-8_14 ; IEEE T-RA 15(4) 714-727 (1999) Spitz, Spyridi, Requicha | CMM accessibility analysis / inspection planning | CMM planning literature | Not opened; abstract only |
| S31 | https://orca.cardiff.ac.uk/1812/1/ConstrainedFitting.pdf | Benko, Kos, Varady, Andor, Martin, "Constrained fitting in reverse engineering", CAGD 19(3) 173-205 (2002) | Constrained reverse-engineering fitting | Not opened; abstract only |
| S32 | https://wiki.snapmaker.com/en/snapmaker_orca/qsg (and zh version) ; https://wiki.snapmaker.com/en/resource_hub/u1_3mf_converter_user_guide | Snapmaker Orca quick start; U1 3MF converter guide | Snapmaker Orca import formats (.3mf .stl .stp .step .amf .obj); 3MF from other slicers may not slice directly | Medium (search snippets) |
| S33 | https://www.orcaslicer.com/wiki/general_settings/import_export | OrcaSlicer import/export doc | STEP/3MF/OBJ converted to mesh on import | Medium (snippet) |
| S34 | https://pypi.org/project/ezdxf/ | ezdxf, MIT, newest seen 1.4.5 | DXF generation on Linux | Medium (snippet) |
| S35 | https://github.com/Ticketfly/kabeja ; https://products.fileformat.com/cad/java/dxfoperator | Java DXF libraries seen in search | Showed there is no confirmed maintained permissive Java/Kotlin DXF writer | Low |
| S36 | https://3mf.io/spec/ ; https://3mf.io/wp-content/uploads/sites/106/2025/02/3MF_Core_Specification_v1.3.0.pdf | 3MF specs (Core 1.3.0 and 1.4.0 listed) | Format facts | Medium (not opened; container structure recalled from prior knowledge) |
| S37 | https://developer.android.com/guide/practices/page-sizes | 16 KB page-size requirement; NDK r28+ aligns by default; page says Feb 1 2027 for update blocking, earlier blog said Nov 1 2025 | Constraint on any NDK native library | Medium-High (official, but dates conflict) |
| S38 | https://github.com/mozilla/uniffi-rs ; https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html | UniFFI (Rust to Kotlin bindings); changelog shows v0.32.0 (June 2026) per snippet; Gradle plugin not provided | Rust-core option cost | Medium (licence not confirmed in results) |
| S39 | https://github.com/ricosjp/truck ; https://github.com/ricosjp/ruststep | truck Rust CAD kernel (Apache-2.0 per catalog) and ruststep ("experimental, do not use for product") | Long-term on-device B-rep option | Low-Medium (not inspected) |
| S40 | https://docs.blender.org/api/4.0/info_advanced_blender_as_bpy.html ; blender-manual issue 104850 | Blender as a Python module; GPL licensing discussion | Blender role | Medium |
| S41 | https://discuss.grapheneos.org/d/16764-android-16-with-terminal-useful ; https://www.androidauthority.com/android-linux-terminal-app-available-3532999 | Android Linux Terminal (Debian VM via AVF); GrapheneOS thread said not working at the time | Possible on-device companion (unverified) | Low-Medium |
| S42 | https://developer.android.com/ndk/guides/jni-tips | Android JNI guidance | Integration cost | High |
| S43 | JCGM 100:2008 (GUM), https://www.bipm.org/en/committees/jc/jcgm/publications | Guide to the expression of uncertainty in measurement | Uncertainty vocabulary (Type A/B, resolution term) | Not opened; formulas recalled from prior knowledge |

---

## Workstream F


All accessed 2026-12-06. "Reliability" = my judgement of how far the source can be trusted for the claim I used it for. **Method note:** WebSearch results are model-generated summaries of search results; where I could not open the page myself the row says "summary only" and the claim is labelled accordingly in the docs. Cloned repos were read-only shallow clones in `/tmp/metrologie-research/<name>/repo`; no code was run or copied. Disk space on the machine ran out late in the session, so a few planned fetches/verifications were not completed (noted in the docs' open questions).

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| 1 | https://pmc.ncbi.nlm.nih.gov/articles/PMC6960891 | "Analysis and Improvements in AprilTag Based State Estimation" (Sensors 2019). Opened. | Qualitative effect of distance and viewing angle on AprilTag error; large-tag (305 cm) robotics setup | Medium (peer reviewed; wrong scale for our case) |
| 2 | https://arxiv.org/html/2601.07723v1 | FMAC: Fair Fiducial Marker Accuracy Comparison (arXiv, Jan 2026). Opened. | AprilTag/ArUco/STag/TopoTag synthetic comparison: 50 mm marker, 500–1500 mm, detection rates, 0.62 mm AprilTag bias | Medium (preprint, synthetic images) |
| 3 | https://ar5iv.labs.arxiv.org/html/1908.01450 | TopoTag (arXiv 1908.01450), Table 3 pose errors. Opened via ar5iv. | Position/rotation errors per tag family (AprilTag 36h11 1.402 mm / 0.010 deg; ChromaTag 29.586 mm) | Medium (authors benchmark own method; distances unstated) |
| 4 | https://github.com/AprilRobotics/apriltag (shallow clone, HEAD `b7c0ebe`, 2026-08-07) | AprilTag 3 C library; README, LICENSE.md, `apriltag_pose.h` read | Licence (BSD-2-Clause), tag-size convention, family recommendation, pose API returning two solutions; v3.4.5 (2025-08-29) from GitHub API | High (primary source/code) |
| 5 | https://raw.githubusercontent.com/opencv/opencv/4.x/modules/calib3d/include/opencv2/calib3d.hpp ; .../objdetect/include/opencv2/objdetect/aruco_detector.hpp ; .../aruco_dictionary.hpp | OpenCV 4.x branch headers fetched via curl | `SOLVEPNP_IPPE`, `IPPE_SQUARE` definitions; corner refinement options; AprilTag dictionaries | High |
| 6 | https://api.github.com/repos/opencv/opencv (and /releases/latest, opencv_contrib, raw LICENSE) | GitHub API metadata | Apache-2.0; release 5.1.0 (2026-11-06); HEAD `3b1611ef32` 2026-12-06 | High |
| 7 | https://github.com/alicevision/CCTag (GitHub API) | CCTag repo metadata | MPL-2.0; v1.0.4 (2024-06-23); HEAD `76f79a21d4` | Medium (API only; code not inspected) |
| 8 | https://github.com/Jcparkyn/dpoint (shallow clone, HEAD `a108c19`, 2023-11-27) | D-POINT digital stylus: README, setup-guide, LICENSE, `markers/` listing read | ArUco multi-tag stylus, marker/camera calibration scripts, calib.io ChArUco PDF, MIT licence, accuracy claim without numbers | High for facts about the repo; accuracy claim unverified |
| 9 | https://github.com/ManfredStoiber/stag-python (shallow clone, HEAD `9521cf2`, 2025-06-04) | STag Python wrapper | MIT licence of the wrapper; upstream STag licence not verified | Medium |
| 10 | https://github.com/vernierlib/fmac (shallow clone, HEAD `0023d0f`, 2026-11-18) | FMAC code | GPL-3.0 licence (LICENSE.txt); possible evaluation harness (reference only) | High for licence |
| 11 | https://developer.android.com/reference/android/hardware/camera2/CaptureResult.md.txt ; .../CameraCharacteristics.md.txt (fetched with curl) | Camera2 reference | `LENS_INTRINSIC_CALIBRATION`, `LENS_DISTORTION`, `STATISTICS_LENS_INTRINSICS_SAMPLES`, `LENS_POSE_REFERENCE`, OIS data keys, optional-ness | High (official) |
| 12 | https://developers.google.com/ar/develop/augmented-images ; https://developers.google.com/ar/develop/java/camera-sharing ; https://developers.google.com/ar/develop/java/camera-configs | ARCore Augmented Images, shared camera, camera configs | 25% frame fill for detection, no accuracy numbers; CPU stream 640x480, GPU ~1080p, extra streams/high-res stills | High (official); fetched through a summarising tool |
| 13 | https://www.creaform3d.com/en/products/coordinate-measuring-machines-handyprobe/technical-specifications (and brochure links in search results) | Creaform HandyPROBE specs | Point accuracy 0.030/0.025 mm, volumetric 0.086 mm over 9.1 m3, ISO 10360-based test | Medium (vendor; summary only; two pages disagree on one volumetric figure) |
| 14 | https://neurophotonics.spiedigitallibrary.org/conference-proceedings-of-spie/9415/941527/Which-pivot-calibration/10.1117/12.2081348.full | Yaniv, "Which pivot calibration?" SPIE 2015 | Pivot calibration algebraic vs sphere fitting; precision 0.25 mm with NDI Vicra | Medium (summary only) |
| 15 | https://www.eecs.yorku.ca/~burton/publications/A%20Framework%20for%20Measuring%20TRE%20at%20the%20Tip%20of%20an%20Optically%20Tracked%20Pointing%20Stylus.pdf ; https://www.frontiersin.org/journals/surgery/articles/10.3389/fsurg.2023.1222859/pdf ; https://campar.in.tum.de/pub/bauerma2006accuracy/bauerma2006accuracy.pdf | Tracked-stylus TRE papers | Tip error = lever arm × orientation error; stylus-tip RMS ~1.1–1.6 mm; OptiTrack 0.2 mm tip variation | Medium (summary only) |
| 16 | https://github.com/cs-util-com/ARTapeMeasure.js ; https://developers.meta.com/horizon/documentation/web/web-sample-realmeasure ; https://github.com/technokrat/vuexr ; https://www.cs.ucr.edu/~jiasi/pub/RealityCheck_ism21.pdf | AR measuring/ArUco projects found in prior-art search | "No marker-tracked physical caliper found" | Low–medium (search summary, repos not inspected) |
| 17 | https://devicesupport.three.co.uk/guides/device/Google/Pixel10ProFold ; https://www.o2.co.uk/help/phones-sims-and-devices/google/pixel-10-pro-fold-android-16/specifications ; https://blog.google/products/pixel/google-pixel-10-pro-fold/ | Pixel 10 Pro Fold camera specs (48 MP main, f/1.7, 25 mm-equiv, ~82 deg, OIS) | Focal length in pixels assumption | Medium (carrier pages; Google's own store spec page did not load for me) |
| 18 | https://arxiv.org/pdf/2611.11602 | Benchmark paper mentioning a ChArUco residual (1.086 px mean, 1.312 px RMS over 6480 corners) | Illustration only | Low (search summary only) |
| 19 | https://creativecommons.org/2015/10/08/cc-by-sa-4-0-now-one-way-compatible-with-gplv3/ ; https://wiki.creativecommons.org/wiki/ShareAlike_compatibility:_GPLv3 | CC BY-SA 4.0 one-way compatibility with GPLv3 | Licence recommendation | High (CC official; AGPL and CERN-OHL not covered) |
| 20 | https://uk.rs-online.com/web/p/calipers/2455676 ; https://www.travers.com/6-absolute-digimatic-caliper/p/57-016-342/ ; https://www.mitutoyo.com/webfoo/wp-content/uploads/D_section.pdf | Mitutoyo 500-196-30 listings and series datasheet | ±0.02 mm vs ±0.0010 in; repeatability 0.01 mm (different series); "excluding quantizing error" | Medium (retailer pages disagree) |
| 21 | https://mprib.github.io/caliscope/calibration_targets ; https://github.com/adujardin/kalibr/wiki/calibration-targets ; https://makerworld.com/models/3545804 | Calibration target practice (rigid backing, print scale, quiet zone, warping) | Board design guidance | Low–medium (community docs, summary only) |
| 22 | https://docs.opencv.org/4.x/da/d13/tutorial_aruco_calibration.html | OpenCV ArUco/ChArUco calibration tutorial | ChArUco recommended over marker corners; partial views | High (official; via search snippet) |
| 23 | https://pmc.ncbi.nlm.nih.gov/articles/PMC7764475 | Tensile creep of FDM PLA (Polymers 2020) | Layer height, infill % and pattern drive creep | Medium (abstract-level) |
| 24 | https://april.eecs.umich.edu/media/pdfs/krogius2019iros.pdf | Flexible Layouts for Fiducial Tags (IROS 2019) | **Not read**: PDF text layer unreadable with my tools; only a secondary summary used | n/a |
| 25 | https://www.github.com/tobycollins/IPPE | IPPE reference implementation | Planar pose ambiguity, OpenCV iterative returns one solution | Medium (README summary, not reproduced) |
| 26 | https://par.nsf.gov/servlets/purl/10386373 ; https://developers.google.com/ar/develop/java/electronic-image-stabilization | OIS alters intrinsics (research paper); ARCore EIS | OIS/EIS effects on intrinsics | Low–medium (summary only; no Pixel measurement) |
| 27 | https://www.snapmaker.com/snapmaker-u1/specs ; https://top3dshop.com/product/snapmaker-u1 ; https://www.tomshardware.com/uk/3d-printing/snapmaker-u1-review | Snapmaker U1 specs and reviews | Build volume, nozzle, materials, calibration features; no official accuracy | High for official spec; low for review accuracy claims |
| 28 | https://m.vdi.de/fileadmin/pages/vdi_de/redakteure/richtlinien/inhaltsverzeichnisse/1456386.pdf ; https://www.nist.gov/node/1729616 | VDI/VDE 2634 contents; NIST study on its length tests | Probing error, sphere spacing, length measurement error concepts, low-cost artefacts | Medium (TOC/summaries, not the standard) |
| 29 | https://www.iso.org/standard/54522.html ; https://www.zeiss.com/metrology/en/explore/topics/din-en-iso-10360.html | ISO 10360-8 (optical distance sensors) and ISO 10360-2 concepts | E_L concept, applicability limits | Medium (summaries) |
| 30 | https://www.iso.org/standard/69418.html | ISO 5725-1:2023 | Trueness/precision definitions | High (catalogue page); text not read |
| 31 | https://www.iso.org/standard/1241.html | ISO 3650 gauge blocks | Grades K, 0, 1, 2 | High (catalogue page); tolerance values not retrieved |
| 32 | https://www.din.de/en/getting-involved/standards-committees/natg/publications/wdc-beuth:din21:145514621 ; https://www.beuth.de/en/standard/din-862/145514621 | DIN 862 (withdrawn) replaced by DIN EN ISO 13385-1:2020 | Caliper standard status | High (catalogue page); MPE table not retrieved |
| 33 | https://hoffmann-group.com/p/481030-25 ; https://www.hoffmann-group.com/US/en/hus/p/480200-47 | Steel gauge block listings | Grade 0/1 availability; price inconsistency noted | Low (retail, inconsistent prices) |
| 34 | https://forum.opencv.org/t/apriltags-on-android-opencv/10198 ; https://arxiv.org/pdf/1907.10219 | OpenCV forum thread; circle-based pose tracking paper (AprilTag2 fails beyond Gaussian blur sigma ~3 px in simulation) | Android route hint; blur sensitivity | Low (forum; simulated blur) |

### Searches that returned nothing useful (for the record)
- Open-source "AprilTag stylus" smartphone-camera projects: only D-POINT (ArUco, webcam).
- Marker-tracked digital caliper / virtual caliper projects: none found.
- Zeiss T-POINT/T-SCAN accuracy: search returned only Creaform.
- Maintained Android AprilTag port: none authoritative found; OpenCV's AprilTag dictionaries are the practical route.
- Published accuracy of a ~25 mm tag at 25–40 cm with a modern phone: not found.

---

## Workstream G


All accessed 2026-12-06. GitHub data via authenticated `gh api` (read-only) or raw.githubusercontent.com; Hugging Face via the public model API. "Reliability": H = primary source/file read; M = primary but summarised by a fetch tool; L = secondary/search-result only. No repository was cloned (disk full); no commit hashes recorded. Blob-SHA prefixes of the licence files read are given where useful.

| # | URL | What it is | Used for | Reliability |
|---|---|---|---|---|
| S1 | https://github.com/opencv/opencv (API: repos/opencv/opencv/license, LICENSE blob d6456956) | OpenCV licence file; release 5.1.0 (2026-11-06) | Apache-2.0 | H |
| S2 | https://github.com/isl-org/Open3D (LICENSE blob c3c3641b, read) | Open3D MIT licence text; v0.20.0 | MIT | H |
| S3 | https://github.com/colmap/colmap (LICENSE blob 9750cb7c, read) | COLMAP licence, "new BSD" + dependency caveat; v4.2.1 | BSD-3, caveat quote | H |
| S4 | https://github.com/cdcseacave/openMVS (API licence AGPL-3.0, blob e2aaab20) | OpenMVS; v2.4.0 (2026-01-20) | AGPL-3.0 | H |
| S5 | https://github.com/alicevision/AliceVision/blob/develop/COPYING.md | AliceVision licensing statement (MPL-2.0, kvld BSD-2, libmv MIT) | MPL-2.0 | H |
| S6 | https://github.com/alicevision/Meshroom/blob/develop/COPYING.md | Meshroom licence (MPL-2.0) | MPL-2.0 | H |
| S7 | https://github.com/openMVG/openMVG (API licence MPL-2.0, blob 14e2f777) | OpenMVG; v2.1 (2023-12-28), pushed 2026-11-07 | MPL-2.0 confirmation | H |
| S8 | https://github.com/introlab/rtabmap (LICENSE blob 6f319b03, read header) | RTAB-Map BSD-style licence; 0.24.2 | BSD | H (header only) |
| S9 | https://github.com/UZ-SLAMLab/ORB_SLAM3 (API licence GPL-3.0) | ORB-SLAM3; last push 2024-07-24 | GPL-3.0 | H |
| S10 | https://github.com/rpng/open_vins (API licence GPL-3.0) | OpenVINS v2.7 | GPL-3.0 | H |
| S11 | https://github.com/VladyslavUsenko/basalt (API licence BSD-3-Clause) | Basalt; pushed 2026-03-22 | BSD-3 | H |
| S12 | https://github.com/AprilRobotics/apriltag/blob/master/LICENSE.md | AprilTag BSD-2-Clause; v3.4.5 | BSD-2 | H |
| S13 | https://github.com/SolveSpace/solvespace (COPYING.txt GPL-3.0; README "GPL v3 or later"; include/slvs.h) | SolveSpace / libslvs | GPL-3.0-or-later | H |
| S14 | https://github.com/FreeCAD/FreeCAD/blob/main/src/Mod/Sketcher/App/planegcs/GCS.h (SPDX LGPL-2.1-or-later) | FreeCAD planegcs source headers; repo licence LGPL-2.1; tag 26.3 | planegcs and FreeCAD licence | H |
| S15 | https://github.com/Open-Cascade-SAS/OCCT (README licence section; OCCT_LGPL_EXCEPTION.txt) | OCCT LGPL-2.1 + exception 1.0; V8_0_2 | LGPL exception text | H |
| S16 | https://github.com/CadQuery/cadquery (LICENSE read) | CadQuery Apache 2.0; v2.8.0 | Apache-2.0 | H |
| S17 | https://github.com/gumyr/build123d (API licence Apache-2.0) | build123d v0.14.0 | Apache-2.0 | H |
| S18 | https://github.com/openscad/openscad/blob/master/COPYING | OpenSCAD: GPLv2 text + CGAL exception | GPLv2 caution | H (per-file notices not read) |
| S19 | https://github.com/blender/blender (README License section; COPYING) | Blender GPL v3 statement | Blender licence | H |
| S20 | https://github.com/SceneView/sceneview-android (API licence Apache-2.0) | SceneView v4.79.0 | Apache-2.0 | H |
| S21 | https://github.com/google/filament (API licence Apache-2.0) | Filament v1.81.1 | Apache-2.0 | H |
| S22 | https://github.com/NordicSemiconductor/Android-BLE-Library (API licence BSD-3-Clause) | Nordic BLE lib 2.11.0 | BSD-3 | H |
| S23 | https://github.com/JuulLabs/kable (API licence Apache-2.0) | Kable 0.46.0 | Apache-2.0 | H |
| S24 | https://github.com/google-ar/arcore-android-sdk/blob/main/LICENSE | ARCore SDK three-section licence (binary under ARCore Additional ToS, source Apache-2.0); release 1.57.0 | ARCore licensing | H |
| S25 | https://dl.google.com/dl/android/maven2/com/google/ar/core/1.57.0/core-1.57.0.pom | Maven POM for AAR: licence "ARCore Additional Terms of Service" | AAR licence | H |
| S26 | https://developers.google.com/ar/develop/terms | ARCore Additional Terms of Service | disclosure, child-directed limit, precedence | M |
| S27 | https://developers.google.com/ar/develop/privacy-requirements | ARCore user privacy requirements | required disclosure text | M |
| S28 | https://raw.githubusercontent.com/google-ar/arcore-android-sdk/main/samples/hello_ar_kotlin/app/src/main/AndroidManifest.xml | Sample manifest: CAMERA, POST_NOTIFICATIONS, `com.google.ar.core=required` | permission minimisation | M |
| S29 | https://github.com/DepthAnything/Depth-Anything-V2 (README "LICENSE" section) | DA-V2 upstream licence statement | Small Apache vs Base/Large/Giant NC | H |
| S30 | https://huggingface.co/api/models/depth-anything/Depth-Anything-V2-{Small,Base,Large,Metric-*} (and `?author=depth-anything`) | HF model tags per repo | per-model licence table | M (uploader-asserted tags) |
| S31 | https://huggingface.co/api/models?author=depth-anything ; https://github.com/ByteDance-Seed/Depth-Anything-3 | DA3 family tags and code licence | DA3 per-variant licences | M |
| S32 | https://github.com/YvanYin/Metric3D (README "License and Contact") | Metric3D code BSD-2 statement | Metric3D | H |
| S33 | https://huggingface.co/JUGGHM/Metric3D | HF repo, no model card ("Entry not found") | weights licence undefined | H (absence) |
| S34 | https://github.com/facebookresearch/segment-anything ; https://huggingface.co/facebook/sam-vit-base ; https://huggingface.co/facebook/sam2.1-hiera-small | SAM / SAM2 code and weight tags | Apache-2.0 | H/M |
| S35 | https://github.com/ChaoningZhang/MobileSAM ; https://huggingface.co/dhkim2810/MobileSAM | MobileSAM code Apache-2.0; HF tag MIT | MobileSAM | H/M |
| S36 | https://github.com/apple/ml-depth-pro/blob/main/LICENSE ; https://huggingface.co/apple/DepthPro/raw/main/LICENSE ; HF tag `apple-amlr` | Depth Pro: GitHub Apple software licence vs HF "Apple Machine Learning Research Model" licence (research purpose) | contradiction | H |
| S37 | https://github.com/cesine/SylvacCalipers | Sylvac BLE reverse engineering, Apache-2.0, last push 2016-02-23 | licence | H |
| S38 | https://github.com/Benjaminbburn/Bluetooth-Calipers | Caliper adapter repo; GitHub licence null; push 2022-05-31 | no-licence finding | H |
| S39 | https://f-droid.org/docs/Anti-Features/ | F-Droid anti-feature definitions | NonFreeDep/NonFreeNet etc. | M |
| S40 | https://f-droid.org/docs/Inclusion_Policy/ | F-Droid inclusion policy | GMS forbidden, flavour requirement | M |
| S41 | https://gitlab.com/fdroid/fdroiddata/-/merge_requests/11785 | Patch to remove non-free ARCore from StreetComplete (seen via search result, not opened) | F-Droid ARCore precedent | L |
| S42 | https://f-droid.org/2022/07/22/maven-central.html (via search) | "Maven Central is not as free as it looks" | Maven audit risk | L |
| S43 | https://f-droid.org/en/2026/02/24/open-letter-opposing-developer-verification.html (via search) | F-Droid open letter on Android developer verification (Sept 2026 plan) | distribution risk | L/M |
| S44 | https://www.gnu.org/licenses/license-list.html | FSF licence list (Apache/GPL, MPL-2.0, LGPL-2.1, BSD, CC BY-SA, CC BY-NC) | compatibility statements | M |
| S45 | https://www.gnu.org/licenses/gpl-faq.html | GPL FAQ (AGPL/GPL linking, arm's-length, exceptions, GPLv2-only) | compatibility reasoning | M |
| S46 | https://raw.githubusercontent.com/OpenDroneMap/NodeODM/master/LICENSE (AGPL-3.0 text copy; gnu.org returned HTTP 429) | AGPL sections 1 (System Libraries), 7, 13 | AGPL clauses | M |
| S47 | https://developer.android.com/privacy-and-security/local-network-permission | Android local network permission (Android 16 opt-in, Android 17 enforcement, NsdManager picker) | companion discovery, permissions | H |
| S48 | https://developer.android.com/develop/connectivity/bluetooth/bt-permissions | BLE permissions, `neverForLocation` | permission minimisation | H |
| S49 | https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing | CompanionDeviceManager pairing without location permission | BLE permission minimisation | H |
| S50 | https://grapheneos.org/features | GrapheneOS Network/Sensors toggles, Sandboxed Google Play | GrapheneOS practices | M |
| S51 | https://discuss.grapheneos.org/d/8671-sandboxed-play-services-for-ar (via search) and related threads | Forum evidence on Play Services for AR under Sandboxed Play | ARCore on GrapheneOS | L |
| S52 | https://developer.android.com/jetpack/androidx/releases/security (via search results) | security-crypto deprecation | encryption options | M/L |
| S53 | https://opensource.org/license/cern-ohl-w ; https://cern-ohl.web.cern.ch/ ; https://ohwr.org/project/cernohl/wikis/Documents/CERN-OHL-version-2 (via search) | CERN-OHL v2 S/W/P summaries; OSI approval | hardware licence | M/L |
| S54 | https://github.com/stjordanis/ml-hypersim (mirror of apple/ml-hypersim) | Hypersim CC BY-SA 3.0 statement | dataset licence | L |
| S55 | https://europe.naverlabs.com/research/computer-vision/proxy-virtual-worlds-vkitti-2/ | Virtual KITTI 2 CC BY-NC-SA 3.0 | dataset licence | M |
| S56 | https://github.com/apple/ARKitScenes | ARKitScenes README defers to LICENSE (not read) | unverified licence | M |
| S57 | https://github.com/OpenDroneMap/WebODM ; /NodeODM ; /ODM | AGPL-3.0; WebODM v4.1.1, NodeODM v3.6.2 | reuse candidate | H |
| S58 | https://raw.githubusercontent.com/OpenDroneMap/NodeODM/master/README.md | NodeODM Docker/GPU usage; API docs link | API reference | M |
| S59 | https://colmap.github.io/install.html | COLMAP install: CUDA recommended, HIP/ROCm, Docker image | GPU requirements | M |
| S60 | https://raw.githubusercontent.com/alicevision/AliceVision/develop/INSTALL.md | AliceVision CUDA >= 11.0 for features and depth maps; nvidia/cuda images | GPU requirements | M |
| S61 | https://raw.githubusercontent.com/alicevision/Meshroom/develop/README.md | Meshroom README (no CUDA/headless statement) | absence finding | M |
| S62 | https://github.com/tus/tusd | tusd resumable upload server, MIT, v2.10.4 | upload reuse | H |
| S63 | https://github.com/nerfstudio-project/nerfstudio ; /gsplat ; https://github.com/pierotofy/OpenSplat | Apache-2.0 / Apache-2.0 / AGPL-3.0 | splat licences | H |
| S64 | https://github.com/tailscale/tailscale ; https://github.com/juanfont/headscale | BSD-3-Clause both | overlay licences | H |
| S65 | https://github.com/kde/kdeconnect-android | KDE Connect Android, GPL-2.0 per GitHub | pairing prior art | H (licence per-file not read) |
| S66 | https://github.com/google-ai-edge/LiteRT ; /mediapipe ; https://github.com/Tencent/ncnn (LICENSE.txt) | Apache-2.0, Apache-2.0, BSD-3 + third-party | on-device inference libs | H |
| S67 | https://github.com/graphdeco-inria/gaussian-splatting/blob/main/LICENSE.md | Inria/MPII research licence | 3DGS avoid | H |
| S68 | https://github.com/tus/tus-android-client | Android tus client; no LICENSE file at top level (API 404) | unverified licence | H (absence) |

Not obtained / not verified (see docs): AGPL full text from gnu.org (HTTP 429, used S46 copy); official GrapheneOS statement on Google Play Services for AR; ONNX Runtime licence endpoint (404); tus protocol specification; Play Store policy on AGPL apps; OpenMVS GPU requirements; Obtainium and IzzyOnDroid policies.
