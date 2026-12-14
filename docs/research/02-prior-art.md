# Prior art, part-to-printed-part path (second pass)

Date of research: 2026-12-14. All URLs accessed that day. This adds to [PRIOR_ART.md](../PRIOR_ART.md), [COMPETITIVE_LANDSCAPE.md](../COMPETITIVE_LANDSCAPE.md), [RELATED_PROJECTS.md](../RELATED_PROJECTS.md), [BLUETOOTH_PROTOCOLS.md](../BLUETOOTH_PROTOCOLS.md) and [CAD_INTEGRATION.md](../CAD_INTEGRATION.md) and does not repeat them. Sources are inline here rather than in `docs/sources/`.

Labels: **V** = VERIFIED (I fetched the source page, file or GitHub API record; fetched pages were read through a summarising fetch tool, so re-read before relying on fine detail). **P** = PLAUSIBLE (search snippet only). **R** = recalled, not checked in this pass. Nothing was built, run or printed. Reddit was not searched.

Licence shorthand against AGPL-3.0-or-later (engineering reading, not legal advice): **ok** = MIT, BSD, Apache-2.0, LGPL, GPL-3.0, AGPL-3.0 can be combined; **process** = run as a separate program only; **no** = cannot be incorporated; **ref** = ideas only.

## 1. Capture: scan, photo, outline

AR measure and scan apps (ReMeasure, Polycam, KIRI, RealityScan, RTAB-Map) are covered in COMPETITIVE_LANDSCAPE §3-4. New accuracy evidence: phone LiDAR about ±1 cm absolute on objects over 10 cm (P, [HCU 2024](https://isprs-archives.copernicus.org/articles/XLVIII-2-W8-2024/211/2024/)); I found no dimensional study of RealityScan, KIRI or Object Capture. This does not change ADR-0001 or ADR-0003.

| Tool | What it solves | Licence | Ev. | Fit |
|---|---|---|---|---|
| [Tracefinity](https://github.com/tracefinity/tracefinity) | Photo of objects on A4/Letter/A3; user adjusts paper corners for scale; local segmentation models (IS-Net default) trace outlines; SVG, STL, 3MF | MIT, ok (model weight licences not checked) | V | High. Closest working example of our photo sketch plus automatic outline. Server app, not Android |
| [RePart](https://github.com/Genkryptos/repart) | Two photos on A4; model writes OpenSCAD, renders it through the recovered camera, optimises dimensions against the silhouette | MIT, ok | V | Borrow "overlay the model outline on the photo" as a check. No calipers; reports 0.10 mm median on **synthetic** photos only; needs cloud models |
| [TracetoForge](https://tracetoforge.pages.dev/), [Tooltrace](https://www.tooltrace.ai/about), [ShapeScan](https://www.3printr.com/shapescan-photo-to-svg-outline-in-original-size-for-precise-3d-prints-5985781/) | Hosted photo-to-outline with SVG/STL export | hosted, terms not found | P | ref |
| [VTracer](https://github.com/visioncortex/vtracer) | Raster to vector tracing | not checked | P | Possible SVG step; no scale |
| [TRELLIS](https://github.com/microsoft/TRELLIS) / [Hunyuan3D](https://huggingface.co/tencent/Hunyuan3D-2/blob/main/LICENSE) | Image to mesh | TRELLIS reported MIT, with an open question about a non-commercial dependency ([issue](https://github.com/microsoft/TRELLIS/issues/298)); Hunyuan has territory and user-count limits, **no** | P | Not for fit-critical parts; no dimensional evidence found |

## 2. Reverse engineering: mesh or points to parametric

| Tool | What it solves | Licence | Ev. | Fit |
|---|---|---|---|---|
| [FreeCAD Reverse Engineering workbench](https://wiki.freecad.org/Reverse_Engineering_Workbench) | Mesh/shape to features; described as still in development | LGPL (FreeCAD) | P | process; manual desktop route |
| [MeshRemodel](https://github.com/mwganson/MeshRemodel) | Rebuild sketches/wires/solids from selected mesh points; mostly manual | LGPL-2.1, ok | V (first part of page) | ref: "pick 3 points, get a circle" interaction |
| [Detessellate](https://www.freecad.org/addons.php) | Mesh reverse-engineering addon | not checked | P | unknown |
| [CGAL Shape Detection](https://doc.cgal.org/6.0/Shape_detection/group__PkgShapeDetectionRef.html) | Efficient RANSAC: plane, sphere, cylinder, cone, torus from points with normals | GPL, ok for companion | P | Only if a scan path is ever built |
| Geomagic, Backflip, Fusion mesh convert | see COMPETITIVE_LANDSCAPE §4 | proprietary | - | ref |

No open tool found that does automatic primitive segmentation and then parametric reconstruction end to end.

## 3. Caliper-first tools, instrument protocols, measurement planning

Protocols and instrument-linked tools are already covered (BLUETOOTH_PROTOCOLS; RELATED_PROJECTS §1). New items:

| Item | Finding | Licence | Ev. | Fit |
|---|---|---|---|---|
| Chatbot-plus-caliper workflow ([article](https://www.mechanicaladvantageai.com/blog/chatbot-reverse-engineer-broken-part-calipers)) | Measure, photo with scale, LLM writes OpenSCAD/CadQuery with named variables, **print the mating feature first**, iterate. Holes, chamfers, snaps and tapers are the usual misses | - | V | Confirms the premise and the test-piece step |
| [HelioCad](https://www.heliocad.com/), [SpeakCAD](https://speakcad.com/), [Caliber](https://buildwithcaliber.netlify.app/) | Vendors now market photo/caliper-to-printable-model. HelioCad's ±0.1 mm is a vendor claim | not found | P | The space is moving; re-check before any novelty claim |

Measurement planning: I found no new tool that decides which dimension to measure next. This remains a HYPOTHESIS of novelty.

## 4. AI CAD generation: what works today

| Item | Finding | Licence | Ev. |
|---|---|---|---|
| [Parametric CAD Bench v3](https://arxiv.org/abs/2611.02659) | 100 FreeCAD tasks (text, edit, drawing); best agent system 61.03% mean reward (Claude Code with Opus 5.5). A reward score, not a success rate | - | V (abstract) |
| [RealCADBench](https://arxiv.org/abs/2609.03773) | Six frontier models: executability 0.565-0.812, solid IoU 0.28-0.54; fine structures and part identity get lost | - | V (abstract) |
| [build123d-mcp](https://github.com/pzfreo/build123d-mcp) | Render and measure in the loop. Self-reported CADGenBench 0.360 to 0.457 | Apache-2.0, ok | licence V; score P |
| [text-to-cad skills](https://github.com/earthtojake/text-to-cad) | Agent skills: build123d to STEP/STL/3MF/GLB, OrcaSlicer slicing, send to Bambu tools | MIT, ok | V |
| [neka-nat/freecad-mcp](https://github.com/neka-nat/freecad-mcp) | LLM drives FreeCAD, including Python execution; opt-in restricted mode | MIT, ok | V |
| [theosib](https://github.com/theosib/FreeCAD-MCP-Server), [spkane](https://github.com/spkane/freecad-addon-robust-mcp-server) FreeCAD MCPs | Same idea | LGPL-2.1+ / MIT | P |

Reading: agents can draft editable scripts, but cannot be trusted for fit without checks. PLAUSIBLE design: the app's template and readings stay authoritative; an LLM may only propose features, which are validated and confirmed (as ADR-0013/0015 already do). Exporting a build123d script plus a parameter/provenance block gives users these agent tools for free without putting any of them in the app. MCP code-execution servers need sandboxing (LINUX_COMPANION §9.2).

## 5. Parametric part libraries and standard hardware

| Library | Contents | Licence | Ev. | Fit |
|---|---|---|---|---|
| [bd_warehouse](https://github.com/gumyr/bd_warehouse) ([docs](https://bd-warehouse.readthedocs.io/)) | Fasteners and clearance holes, bearings, threads, flanges, pipes, sprockets, gears | Apache-2.0, ok | licence V; contents P | Best match for generated build123d scripts |
| [cq_warehouse](https://github.com/gumyr/cq_warehouse) | CadQuery counterpart | Apache-2.0, ok | V | Prefer bd_warehouse |
| [BOSL2](https://github.com/BelfrySCAD/BOSL2) | Gears, threads, hinges, snap/dovetail joints, rounding; labelled beta | BSD-2-Clause, ok | V | For richer OpenSCAD export |
| [NopSCADlib](https://github.com/nophead/NopSCADlib) | Off-the-shelf hardware models and project framework | GPL-3.0, ok | V | ref |
| [YAPP_Box](https://github.com/mrWheel/YAPP_Box) | Enclosures: PCB standoffs, cut-outs, screw/snap lids | MIT, ok | V | Parameter vocabulary for an enclosure template |
| [py_gearworks](https://github.com/GarryBGoode/py_gearworks) | Spur, helical, bevel, cycloid gears on build123d | Apache-2.0, ok | V | Later gear template |
| [cq_gears](https://github.com/meadiode/cq_gears) | CadQuery gears; "work in progress" | Apache-2.0, ok | V | low |
| [FreeCAD Fasteners](https://github.com/shaise/FreeCAD_FastenersWB) | Screws and nuts in FreeCAD | LGPL-2.1, ok | V (API) | companion |
| [gridfinity-rebuilt](https://github.com/kennetek/gridfinity-rebuilt-openscad) | Storage bins | README says MIT (P); GitHub API says NOASSERTION (V) | mixed | Outline-to-insert template |
| [Cuttlephone](https://github.com/SiloCityLabs/Cuttlephone) | OpenSCAD phone case generator with per-phone variants; users measure with calipers | **CC-BY-SA-4.0** | V | Nearest open prior art to our first use case. Do not copy code or presets without a licence review (CC-BY-SA 4.0 is one-way compatible with GPLv3, R) |

## 6. Print side

| Item | Finding | Licence | Ev. | Fit |
|---|---|---|---|---|
| [lib3mf](https://github.com/3MFConsortium/lib3mf) v2.5.0 | Reference 3MF library | BSD-2-Clause, ok | V (API) | Use in CI/companion to validate our own writer (`export/.../MeshFormats.kt`, unverified in any slicer) |
| [3MF core spec](https://3mf.io/spec/core) | Units, metadata, package thumbnail | spec | P | Add thumbnail and provenance metadata |
| [Snapmaker Orca](https://github.com/Snapmaker/OrcaSlicer) v2.4.2; [OrcaSlicer](https://github.com/OrcaSlicer/OrcaSlicer) v2.5.3 | Slicers; upstream ships U1 machine profiles (0.2/0.4/0.6/0.8, 0.4+0.6) and process profiles | AGPL-3.0, process or ok | V (API) | Two different version lines; test in both |
| [Orca CLI](https://www.orcaslicer.com/wiki/cli/cli_mode), [actions](https://www.orcaslicer.com/wiki/cli/cli_actions) | `--load-settings "process.json;printer.json"`, `--load-filaments`, `--slice 0`, `--export-3mf`, `--info` | - | V | Headless slice check in CI/companion (print time, "does it slice"). Display-free operation not confirmed |
| [U1 3MF converter](https://wiki.snapmaker.com/en/resource_hub/u1_3mf_converter_user_guide) | 3MF project files from other slicers may not slice directly | - | P (page body did not load) | Ship geometry-only 3MF; test import |
| [U1 specs](https://www.snapmaker.com/en/snapmaker-u1/specs) | 270 x 270 x 270 mm, four toolheads, 0.4 mm nozzle, 2.4 GHz Wi-Fi and USB | - | V | Bed-fit check; USB stick is a zero-network route (needs sliced G-code from a slicer) |
| [Orca tolerance test](https://www.orcaslicer.com/wiki/calibration/tolerance_calib), XY hole/contour compensation | Six holes 0.0-0.4 mm; adjust compensation and reprint | built in | V | Do not stack app-side and slicer-side compensation unknowingly |
| Fit coupon generators ([Blender add-on](https://superhivemarket.com/products/fit-tolerance-test-generator/docs), [OpenSCAD gist](https://gist.github.com/glsorre/aecdf84179a1fd6706fed2924907d7bc)) | Clearance coupons; results valid only per printer/nozzle/filament | GPL-3.0+ / not checked | P | Generate our own |

### 6.1 Snapmaker U1 local send-to-print

| Fact | Ev. |
|---|---|
| Klipper, Moonraker and Fluidd forks are public: [u1-klipper](https://github.com/Snapmaker/u1-klipper) GPL-3.0, [u1-moonraker](https://github.com/Snapmaker/u1-moonraker) GPL-3.0 | V |
| The fork's `lava/moonraker.conf` listens on all interfaces, port 7125, and trusts `10.0.0.0/8`, `172.16.0.0/12`, `192.0.0.0/8` and link-local, so LAN clients need no key. `192.0.0.0/8` is wider than private space. That shipping firmware uses this file unchanged is PLAUSIBLE | V (file, commit ed7b375) |
| Upload: `POST /server/files/upload` (multipart `file`, optional `path`, SHA256 `checksum`, `print` default false) ([Moonraker docs](https://moonraker.readthedocs.io/en/latest/external_api/file_manager/)); untrusted clients use `X-Api-Key` ([auth](https://moonraker.readthedocs.io/en/latest/external_api/authorization/)) | V (upstream docs, not tested on U1) |
| Snapmaker's `/server/files/start_local_print` is registered for every transport except HTTP (`snapmakercloud.py`), so use the WebSocket | V |
| Open [OrcaSlicer PR 17493](https://github.com/OrcaSlicer/OrcaSlicer/pull/17493): sends bed-level, flow-calibration, timelapse flags and a filament-to-toolhead `map_table` through that method; firmware before 1.3.0 keeps the plain start | V |
| [snapmaker-u1-toolkit](https://github.com/bbolinger/snapmaker-u1-toolkit) (MIT): phone (Telegram) to headless Orca to upload with `print=false`, then bed photo and human-approved start | V |
| [SnapSend](https://cloud.orcaslicer.com/p/51b695a195de), [Set & Send](https://cloud.orcaslicer.com/p/53bea11daddd): unofficial Orca plugins for U1 send and toolhead mapping; licences not found | P |
| [Extended Firmware](https://github.com/paxx12-snapmaker-u1/SnapmakerU1-Extended-Firmware) GPL-3.0; can force logins; Snapmaker says modification voids warranty | licence V; rest P |

Consequences: the phone cannot produce G-code without a slicer, so "print from the phone" needs a companion that slices. Any LAN upload needs `INTERNET`, which the `foss` flavour must not have (AGENTS.md). It therefore belongs in the companion (ADR-0009) or needs a new ADR.

## 7. Learning and family use

| Tool | Finding | Licence | Ev. |
|---|---|---|---|
| [Tinkercad](https://www.commonsense.org/education/website/tinkercad) | Classes, lessons, Codeblocks; STL/OBJ export | proprietary | P |
| [BlocksCAD](https://all3dp.com/2/cad-for-kids-best-software-tools-children/) | Block-based parametric modelling | not checked | P |

I found no app that teaches measuring with calipers and ends in a printed part (one search; weak negative). Ideas to borrow: block-like named parameters, replayable guided first project, live preview. Safety wording matters: caliper jaws are sharp, and the printer is hot.

## 8. Viewers and collaboration

| Tool | Solves | Licence | Ev. | Fit |
|---|---|---|---|---|
| [Online3DViewer](https://github.com/kovacsv/Online3DViewer) | Web viewer for 3MF, STEP, STL and more, embeddable | MIT, ok (its STEP reader [occt-import-js](https://github.com/kovacsv/occt-import-js) is LGPL-2.1) | licence V; formats P | Desktop/companion preview |
| [three.js](https://github.com/mrdoob/three.js), [model-viewer](https://github.com/google/model-viewer) | Web rendering; model-viewer for glTF | MIT, Apache-2.0 | V (API) | Companion web preview |
| [OCP CAD Viewer](https://github.com/bernhard-42/vscode-ocp-cad-viewer) | Live preview of build123d/CadQuery, standalone server | Apache-2.0, ok | V | Documented route for users who edit the script |
| [Manyfold](https://github.com/manyfold3d/manyfold) | Self-hosted model library | AGPL-3.0, ok | V (API) | Export target; do not build a library server |
| [replicad](https://github.com/sgenoud/replicad) | OpenCASCADE CAD in the browser | MIT (kernel is LGPL, R) | V (API) | Possible STEP without native Android OCCT; untested |
| [Manifold](https://github.com/elalish/manifold) | Robust mesh booleans; Java binding `manifold3d` on Maven, externally maintained | Apache-2.0, ok | V | Candidate for sharp on-device cut-outs; Android ABI and 16 KB alignment unknown |

## 9. Branch-out: capabilities outside the list above

All are proposals (HYPOTHESIS until tried).

1. **Fit coupon before the full part.** Export a thin frame, one corner or one hole of the mating feature. Ask "too tight / good / too loose" and store a fit offset per printer, nozzle, material and feature type (hole, outer contour, slot). Keep it as a design offset, never edit the readings.
2. **Close the loop with the same caliper.** Measure the print, show nominal versus printed per parameter, propose the next offset. This is the cheapest inspect mode, needs no camera and produces the data for OQ-40.
3. **Standard-size suggestions.** "7.98 x 21.99 x 7.01 looks like a 608 bearing", "5.3 hole: M5 clearance?" Shown as INFERRED, applied only on confirmation.
4. **Re-openable prints.** Put project id, parameters and provenance into 3MF metadata, or emboss a short id on an inside face. Whether slicers preserve custom metadata is unverified.
5. **On-device printability check.** Bed fit, wall below two line widths, unsupported spans, cut-outs breaking an edge.
6. **Measurement technique coach.** Flag large spread between repeats, ask for two orientations on diameters, warn that inside jaws tend to under-read small holes (R; verify in Exp 20).
7. **Multi-material templates** for the four toolheads: soft buttons or lips in a rigid shell, two-colour labels. Needs tested TPU support on the U1.
8. **Shareable measured-part records** (dimensions, instrument, jaws, date, no photo), so a second owner of the same object starts from a labelled prior rather than a spec sheet. Licence of the data is an owner decision.

## Recommendations

1. The project export screen already offers STL/3MF meshes; the phone case path is STL and OpenSCAD only (STATUS.md). Add 3MF to the case result, test both formats in Snapmaker Orca and OrcaSlicer, and print one case. Nothing on the print side is proven until then.
2. Add the fit coupon and fit-offset record (items 1-2) to the backlog ahead of new templates.
3. Keep send-to-print out of `foss`. Short term, share the file to a desktop slicer. If the owner wants a companion: slice with Orca CLI, upload with `print=false`, a person starts at the printer. Write an ADR before any network or start-print code.
4. Tell the owner that the U1's apparent default trusts LAN clients without a key; check the device's config.
5. Keep LLM CAD outside the authoritative path; export build123d with provenance so external agents can build on it.
6. Evaluate Tracefinity's paper-corner and outline approach for ADR-0015 (check model weight licences first).
7. Use bd_warehouse (build123d) and BOSL2 (OpenSCAD) for hardware features instead of writing thread and bearing tables.

## Open questions / unverified

- Does Snapmaker Orca import our STL and 3MF without repair or converter prompts? Does either slicer keep custom 3MF metadata or thumbnails?
- Shipping U1 firmware: authorisation defaults, plain upload behaviour, whether `print=true` works and which toolhead it would use.
- Can Snapmaker's mobile app accept a file from the Android share sheet? Not researched.
- OrcaSlicer CLI without a display; whether it accepts U1 system profiles without flattening inheritance.
- Licences not checked: Tracefinity model weights, VTracer, Detessellate, BlocksCAD, SnapSend, Set & Send, `manifold3d` Java binding, TRELLIS primary licence text.
- Family mode: whether the owner wants it at all. No user evidence either way.
- Reddit and maker forums were not systematically searched; absence claims here are weak.
