# Competitive landscape, WS-A

Date of research: 2026-12-06. Source numbers [n] refer to docs/sources/WS-A.md. Labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. Vendor marketing is flagged as such; no commercial product was installed or tested.

Search coverage (honest): GitHub (API search + manual), Codeberg (via links), F-Droid (searched), Google Play (existence checks only; listing text was truncated), arXiv/ISPRS/ACM via web search, Hackaday/Hackster/Onshape forum. NOT achieved: Reddit (search tool refuses reddit.com; r/FreeCAD, r/3Dprinting, r/Machinists, r/reverseengineering, r/AugmentedReality unsearched), Google Scholar proper, GitLab (API 401). Absence of a result in those channels is therefore not evidence of absence there.

## 1. The central question

Has anyone combined (a) Bluetooth calipers + (b) smartphone camera + (c) AR measurement guidance + (d) constraint-based CAD reconstruction?

Short answer: not in any product, repository or paper I could find. Pairs and triples exist; the four-way combination, and especially "planner decides which dimension to measure next from a constraint model", does not appear. Partial combinations, strongest first:

| Candidate | Caliper | Camera/AR | Guidance | CAD / constraints | Platform | Status |
|---|---|---|---|---|---|---|
| ARCAD (hackathon, Devpost) [14] | BT calipers, live | AR headset (Snap Spectacles, Lens Studio) | none beyond user modelling | AR mesh modelling; "AR CAD" aspiration, not constraints | Spectacles | prototype; source availability not shown (Devpost 403) |
| SPATA, Lancaster, TEI 2015 [15] | digital calipers/protractor tools, bidirectional | no camera AR (tangible tools + design env) | none | integrated with mechanical CAD, mesh modelling, 2D design | desktop | research prototype (2014/15) |
| Meurs thesis, Hasselt [16] | physical measuring tools linked to CAD (via SPATA lineage) | AR interface | "accurate feature extraction" | transfer to Fusion 360 | AR (device not confirmed) | thesis; full text not read (503) |
| Blind-Calipers (MCP) [10] | HID BT calipers | none | LLM asks "MEASURE: bore diameter, top face" and waits | none (JSON of averages) | Linux desktop | v0.1.0, one week old |
| InstrumentInput [3] | Sylvac BLE | none | none | writes into FreeCAD sketch dimension fields | desktop FreeCAD | active 2026 |
| ReMeasure [42] | none | ARCore AR ruler | none | none | Android | v1.0.0, one dev |
| NoviVision [28] | none | 1-4 smartphone photos | none | AI generates editable CAD (claims) | cloud/closed | vendor claims only |
| Backflip AI [27] | none | scan/mesh input | none | AI mesh to parametric CAD (Fusion add-in/web) | cloud | commercial |

DEMONSTRATED (fragments only): caliper readings flowing into CAD fields [1][17][18]; AR rulers [42]; AI scan-to-CAD [27][33]. HYPOTHESIS: nobody has built the planner loop.

Why the gap is plausible (HYPOTHESIS, not verified): hobby users with calipers sketch on paper (a Hackaday commenter says as much [1]); CAD vendors focus on scans; AR phone apps are cm-accurate [54]; AI scan-to-CAD research uses synthetic sketch-extrude data and dense inputs.

## 2. Bluetooth caliper software

| Product / project | Type | Platforms | Calipers | What it does | Notes |
|---|---|---|---|---|---|
| Mitutoyo U-WAVEPAK-BM / -NAVI | commercial, free apps | Android 7+, iOS 12+ (BM); Android only (NAVI) [19] | Mitutoyo via U-WAVE-T transmitters | data capture; mobile connection limit 3 per U-WAVE doc | vendor warns BT compatibility not guaranteed per device [19] |
| Mitutoyo Android guide | doc | Android | wired USB-ITN cable or RS232-BT converters | "Quick Edit" for viewing | no BLE direct [19] |
| Hoffmann HCT app [20] | commercial | Android/iOS | Hoffmann/GARANT HCT calipers (search summaries conflict on whether Sylvac/Mitutoyo tools are also supported) | live display, remote function, send values | free app, tied to vendor ecosystem |
| Sylvac SylvacBT-Smart, Sylcom/Vmux [5][search] | vendor | iOS, desktop | Sylvac | display/logging | developer tools public [5] |
| DialRead [21] / Motionics WiMER1 | commercial | iOS (DialRead); MultiGage reader cross-platform per vendor | Mitutoyo SPC via transmitter | logging, SQLite | iOS app on App Store; Android availability not confirmed |
| EngView mCaliper [22] | commercial | not confirmed | manual measurement results to inspection reports | quality reporting | detail not verified |
| Shaper Origin connected caliper [18] | hardware product | pairs with Shaper Origin; also BT to computers | proprietary caliper | button sends dimension into Origin; also usable as BT device | GBP 175; not compatible with other BT calipers on Origin; availability from 2027-01-04 per page |
| REEKON tape + USB calipers into Onshape [17] | community | desktop | keyboard-wedge | pushes values into Onshape text fields | pure keyboard wedge |
| InstrumentInput [3], sylvac-measure [4] | open | Linux/Win/macOS FreeCAD | Sylvac | see RELATED_PROJECTS.md | Apache-2.0 |
| SpeakingCaliperApp [6] | open | Android | HID keyboard calipers | TTS | abandoned 2020, GPL-3.0 |
| Blind-Calipers [10] | open | Linux | HID calipers | large text, averaging, MCP prompts | MIT, v0.1.0 |

Takeaways:
- On Google Play I found no general-purpose, vendor-neutral Bluetooth-caliper measurement logger (only vendor-specific apps and generic BLE tools such as nRF Connect); F-Droid has none [52]. PLAUSIBLE gap; the Play search was not exhaustive.
- Two interface families dominate: HID keyboard (cheap, no metadata, needs focus) and vendor GATT (Sylvac documented; Mitutoyo/Hoffmann via proprietary apps). The brief's "commodity BT calipers" are typically the HID family (VERIFIED for how SpeakingCaliperApp works [6], and stated in [1][17]).
- No found app associates readings with geometry.

## 3. AR and phone measurement apps

| App | Platform | Method | Accuracy evidence | Relevance |
|---|---|---|---|---|
| Google Measure | Android (ARCore) | AR ruler | Discontinued June 2021; removed for new users [23] | shows platform vendor abandoned it |
| ReMeasure [42] | Android, open source | ARCore hit-test two-point | none; ARCore drift cm-scale in literature [54] | UI reference |
| Apple Measure | iOS | ARKit, LiDAR where present | not researched here (HYPOTHESIS: iOS-only, not applicable to the Android target) | contrast only |
| Polycam | iOS, Android listing exists [24] | LiDAR (iOS) / photogrammetry; floor plan; DXF export on higher tiers per vendor | vendor claim about 0.5 in on interior captures, unverified; pricing figures conflicted between sources | scan-centric; Android LiDAR n/a |
| RealityScan Mobile (Epic) | iOS and Android (ARCore, Android 7+) [25]; free, Epic account | photogrammetry, cloud/UE pipeline | not researched | photogrammetry capture UX reference |
| KIRI Engine 4.0 | Android 7+ and iOS [26] | photogrammetry/LiDAR/3DGS; exports OBJ etc., not CAD | none found | scan app; Pro USD 17.99/month or 79.99/year (search result) |
| Scandy Pro, Luma, Qlone | iOS-centric (Android availability not confirmed) | LiDAR/NeRF | not researched | out of target |
| RTAB-Map app [48] | iOS (LiDAR), Android app exists | SLAM with loop closure | none | open scanning ref |
| SuPAR [56] | Android/iOS commercial | overlays CAD on a part for quality check | vendor | closest AR-inspection app; closed |

Observation: all consumer AR/scan apps target room-scale or object-scale visuals. None advertise caliper-class (sub-mm) dimensions; published ARCore/phone AR accuracy is cm-scale [54]; careful phone photogrammetry can approach sub-mm only with calibration and controlled capture [55] (lab results, not products). This supports the Métrologie premise: use the camera for context/structure and the caliper for the numbers (HYPOTHESIS to be tested by the experiments in brief §20).

## 4. Scan-to-CAD products

| Product | Type | Input | Output | Cost / access | Notes |
|---|---|---|---|---|---|
| Geomagic Design X (Hexagon) [29] | commercial desktop | scans | parametric history models, live transfer to SolidWorks/NX/Creo/Inventor | Go from USD 1,900 (subscription), Plus from USD 3,990, Pro by quote (official page); reseller shows higher | industry reference for reverse engineering |
| Mesh2Surface (Rhino plug-in; one listing also SolidWorks) [30] | commercial | meshes (STL/OBJ/PTX) | surfaces, extrusions, revolutions | price not found | platform ambiguity unresolved |
| Fusion "Convert Mesh" [31] | CAD built-in | meshes | solid/surface bodies (parametric option keeps timeline link) | included | produces faceted bodies, not recovered sketch+constraints; open meshes fail to solid |
| Backflip AI [27] | cloud AI + Fusion add-in | scans/STL | parametric feature tree | credit-based, roughly USD 1.52-10 per job per Engineering.com; tiers unverified | strongest commercial AI scan-to-CAD; moderate 3-axis/turned parts per vendor |
| NoviVision (Novineer) [28] | cloud AI | 1-4 phone photos | editable CAD | vendor says ~2 minutes; no independent benchmark; aerospace/defence focus | closest to "phone to CAD", but no instrument input; accuracy unverified |
| Zoo Design Studio [32] | text-to-CAD, MIT front end, hosted geometry engine | text | KCL code/STEP | free credits (sources disagree 20 vs 40) | cloud dependence |
| Onshape / SolidWorks ScanTo3D / Solid Edge | CAD vendors | meshes | various | not researched | not verified in this pass |

All commercial scan-to-CAD products start from dense scans and a mesh; they recover form but not design intent. None take caliper readings as constraints. Cloud AI tools conflict with local-first and no-account principles.

## 5. Open-source academic scan-to-CAD (summary; detail in PRIOR_ART.md)
CAD-Recode (CC BY-NC) [33], Point2CAD (licence contradictory) [34], Text2CAD (CC BY-NC-SA) [35], MiCADangelo (constraints, code not checked) [37]. Non-commercial licences prevent bundling.

## 6. Adjacent product ideas worth watching
- Shaper Origin: shows commercial willingness to ship a proprietary BT caliper that fills a dimension field [18].
- Blind-Calipers MCP flow: LLM-driven "measure this next" prompt loop [10].
- Photo + fiducial sheet to scaled sketch (imagetosketch [50]; Adafruit manual workflow [51]).

## 7. Direct answer

Does anything already do the mission? No. I found no product, open-source project or paper that takes Bluetooth caliper readings, ties them to features seen through a phone camera in AR, plans the next required measurement from a constraint model and outputs editable parametric CAD. Evidence is limited (Reddit not searchable, Play listings truncated, some papers snippet-only), so this is a negative result with moderate confidence.

Closest product: for the end goal (phone to editable CAD), NoviVision (vendor claims, closed, cloud, no instruments) and Backflip (scan to parametric, cloud). For the instrument side: Shaper's connected caliper and Sylvac/Mitutoyo/Hoffmann apps (readings only). For the guided-measurement concept: Blind-Calipers (LLM prompts, no geometry) and, academically, SPATA and the Hasselt AR-to-CAD thesis. For AR with calipers: ARCAD (hackathon, Spectacles). None is a base to extend.

Novel/underserved space (HYPOTHESIS, to be validated):
1. The planner: deciding the minimal set of dimensions needed to fully constrain a parametric primitive family, and tracking over/under-constrained state, with each reading provenance-tagged as instrument vs estimate vs inferred.
2. Phone-grade vision supplying topology and approximate geometry while the caliper supplies the numbers (hybrid fusion); published AR accuracy is cm-scale, so this division of labour is the logical fit.
3. A vendor-neutral Android caliper layer (HID plus GATT) with units and metadata; none found on F-Droid or in open source.
4. Local-first, no-cloud, open-licensed (AGPL) tool; every strong competitor is cloud-based, closed, or non-commercially licensed.
5. Manual-fallback workflow (template-driven guided measurement without any AR) is also unaddressed: it can deliver value without scanning (brief §22).

Risks to this conclusion: a closed or very recent project may exist (repo creation dates cluster in late 2026, the landscape is moving; Blind-Calipers is eight days old); the Hasselt thesis and ARCAD were not read in full.

## Recommendations
1. Position Métrologie as "guided measurement and constraint capture", not "another scanner" or "another AR ruler".
2. Make the MVP value independent of scanning: template-driven guidance (block, cylinder, plate, hole, slot) + caliper input + constraint model + CadQuery/FreeCAD export. This is a distinct, defensible slice (the gap analysis in section 7).
3. Read the Hasselt thesis (in Dutch) and SPATA full paper before architecture lock-in; both may contain evaluation findings on measurement-to-CAD UX. Assign a Dutch-capable pass or translation.
4. Do a second search pass on Reddit and Google Scholar via a different tool before the final decision memo; revisit the "no one has done this" claim at that time.
5. Benchmark against Backflip/NoviVision on the same object set only if licence/cost allow; otherwise rely on published claims and mark them as vendor claims.

## Open questions / unverified
- Whether ARCAD's source is public, and the exact caliper/AR/CAD scope of the Meurs thesis.
- Current prices and tiers for Polycam, Backflip, NoviVision; Apple Measure behaviour and iOS-only status (not researched).
- Whether Hoffmann HCT, EngView mCaliper, Motionics MultiGage have Android and open APIs.
- Play Store: presence of any vendor-neutral caliper logger not exhaustively checked.
- Onshape/SolidWorks ScanTo3D/Solid Edge reverse engineering capabilities not researched.
- Reddit communities listed in the brief were not searchable with the tools used.
