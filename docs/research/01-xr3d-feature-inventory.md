# xr3d: feature inventory

Source: `https://github.com/xrfe/xr3d`, shallow clone, accessed 2026-12-14. Commit `cbb39ecf8087b9a367710b3a4d63693d1b571c4d` (dated 2026-12-07). Static reading only; nothing was run, installed or built. No code was copied.

## Headline finding

**The repository does not contain the Android app.** VERIFIED on this commit: 150 tracked files, all of them the Python backend (142) plus root scripts and metadata; no `.kt`, `.java` or `.gradle` file. `git ls-remote` shows one branch (`main`) and no tags. The README links to `app/`, `external/orcaphone/` and `docs/*.md`, none of which exist here. So every Android-side claim is **README only**: not checkable, and its code is not available to reuse. The README's test results (146 Android unit tests, emulator and device checks) cannot be checked either.

## Licence

- Root `LICENSE`: Apache License 2.0 text (VERIFIED by reading it). The copyright line is still the unfilled appendix template, and there is no `NOTICE` file.
- `backend/CAD-LICENSE`: MIT (for the `text-to-cad` dependency). `backend/STRECS3D-LICENSE`: BSD 3-Clause; the FEM worker says it is an adaptation of Strecs3D.
- `backend/PRINT-ENGINE-NOTICE.md`: the print engine incorporates Kiln (`kiln3d==1.5.1`), stated as AGPL-3.0-or-later.
- Apache-2.0, MIT and BSD-3 code can be included in an AGPL-3.0-or-later work if notices are kept (general licensing knowledge, not legal review). Licences of the other pinned dependencies (gmsh, PySLM, VTK, build123d, CalculiX, PrusaSlicer and others) were **not checked**.
- The "bundled OrcaPhone core" and its licence are referenced but absent.

## Tech stack (from source)

- Python 3.12, FastAPI + Uvicorn (one worker), Pydantic, SQLite job store (`services/redis_queue.py`, despite the name), subprocess workers.
- Geometry: trimesh, NumPy, gmsh, pyvista/VTK, pytetwild, build123d/OCP, PySLM, CalculiX (external), PrusaSlicer (external CLI), Kiln.
- Hosted AI: Meshy API, fal.ai queue (TRELLIS.2, optionally Hunyuan3D). Local AI: user-configured command.
- Docker, Windows `.bat` and Linux `.sh` installers, mDNS via zeroconf, MCP server.
- Android (README only): CameraX, ARCore, Android Keystore, ads in the Lite edition.

## Features

"Code" means present in this repository (read or outlined, not executed). Every row is at most an IDEA for Métrologie unless the last column says otherwise. **Nothing in xr3d is packaged as a library an Android app could depend on.**

### Android app: README claims with no code here

| Feature | Note | Reuse |
| --- | --- | --- |
| CameraX capture, gallery import, multi-view "scan angles" with completed/missing views | | IDEA (guided coverage checklist) |
| Text-to-CAD form and on-phone mesh for plate, spacer, L-bracket; optional AI drafting | Server STEP path has code (below); on-phone mesher does not | IDEA |
| Project library; OBJ/STL/PLY/GLB/glTF import; viewer with presets, shading, grid, bbox | | IDEA |
| Mesh health, repair, simplify, smooth, scale calibration, STL export, model versions | Server says repair is client-side (`routes/mesh.py`) | IDEA (keep original, compare before saving a repair) |
| AR placement, clearance envelope (0-250 mm), FEM heatmap in AR | | IDEA (fit envelope) |
| First Print guide, sample cube, Express Print, offline print simulator | | IDEA (guided path with a built-in sample) |
| On-device FDM slicing (OrcaPhone), layer view | Core not in repo | Neither |
| Printer Hub direct LAN connections, Flashforge monitor | Only server-side adapters have code | Out of scope |
| Offline "mock" reconstruction, FEM demo | | IDEA (labelled demo data) |
| "Ask AI about this model", AI explanations, Diagnostics screen (7-day error log) | | IDEA (local, redacted, user-reviewed error report) |
| Lite (ads) and Pro editions | | Neither |

### Backend: code present

| Feature | Note | Reuse |
| --- | --- | --- |
| Image-to-3D jobs: 1 image, or 2-4 for Meshy multi; status, cancel, retry/resume | Meshy and fal adapters; no model bundled | Neither (network; no measured dimensions) |
| Local TRELLIS.2 worker | Thin wrapper; README says unverified on GPU | Neither |
| Hunyuan3D | fal or custom command only; no bundled worker | Neither |
| Tripo, Pixal, S3 storage | Stub files; README agrees Tripo/Pixal are unavailable | None |
| Provider-output validation and conversion, triangle budget | | IDEA |
| **Parametric CAD**: plate (up to 8 holes), spacer, L-bracket; returns STEP, STL, `design.json` in a ZIP | build123d; strict validation, 0.5 mm minimum wall, one-solid and volume check | **IDEA, the most relevant item.** DEPENDENCY no (Python/OCCT server) |
| FDM slicing through PrusaSlicer CLI | Separate process, strict option whitelist | IDEA (same separate-process pattern we use for OpenSCAD) |
| Printer adapters: FlashForge, Bambu LAN, Duet, OctoPrint, Moonraker, PrusaLink; upload receipt before start | Via own code and Kiln | Out of scope (IDEA: one-use confirmation token) |
| Formlabs Form 4 queue via PreForm | | Out of scope |
| STL printability inspection, printer discovery | Kiln | Out of scope; Kiln is a Python DEPENDENCY only for a future companion |
| FEM: static solve (STL/STEP), adaptive meshing, surface preparation, orthotropy | gmsh + CalculiX | Out of scope |
| FDM warpage, live thermal preview, SLM residual stress | Experimental; README says calibration is needed | Out of scope (IDEA: state assumptions next to results) |
| SLM and resin layer previews | PySLM | Out of scope |
| LAN pairing: 12-character one-time code, 10 min, 12 attempts, mDNS; bearer token | Token is returned over plain HTTP on the LAN | IDEA only if a companion is built, and with TLS |
| MCP server: `discover_printers`, `inspect_stl`, `printer_status` | | IDEA |
| Backup and retention CLI, API explorer page | Explorer loads scripts from a CDN | None |

## Capture and measurement flow

- README flow: take or import photos, label view angles, reconstruct, open the mesh, then "calibrate a known dimension" before printing. CAD flow: type dimensions (optionally AI-drafted), build, check, slice.
- In the backend, images are EXIF-transposed, bounded and re-encoded as PNG, then sent to the provider. The README states that image generation does not recover reliable physical dimensions.
- **There is no measurement flow in the code**: no caliper, BLE, instrument, uncertainty, provenance or repeated-reading concept in the schemas read. The only dimensions are the typed CAD parameters, in millimetres, with no record of where they came from. Whether the absent app has any caliper support is unknown; the README mentions none.

## Export formats

| Format | Where |
| --- | --- |
| GLB, OBJ, STL, ASCII PLY | Server reconstruction (code) |
| STEP + STL + `design.json` (ZIP) | Server CAD (code) |
| STEP | Accepted as FEM input (code); "Save source STEP" in app (README) |
| Binary/ASCII STL | App export (README only) |
| G-code | PrusaSlicer route (code); on-phone slicing (README) |
| VTU, ZIP previews, PNG layers, binary warpage preview | FEM and layer workers (code) |

Not offered: 3MF export (only upload of externally sliced `.gcode.3mf` to Bambu), OpenSCAD/SCAD, USDZ, drawings.

## Architecture

Phone app (absent) talks over HTTP to a single-owner server (`backend/main.py`, routes under `/api/v1`). `routes/` validates and limits, `services/` holds contracts and adapters, `workers/` run heavy jobs as bounded subprocesses (one slot per workload). Coordinates are mm, Z-up; glTF input is converted from metres, Y-up. The README says the app can also work without the server (direct Meshy, direct LAN printing, on-phone slicing).

## Hygiene notes (if anyone reuses backend code later)

- 52 compiled `.pyc` files are committed despite being ignored.
- A test TLS certificate and private key are committed under `backend/tests/fixtures/`.
- Requirement files pin many versions whose existence and integrity were not checked.

## Recommendations

1. **Take no code and no dependency from xr3d.** The app code is not there, and the backend conflicts with the `foss` no-network design and the Kotlin architecture.
2. Ideas worth keeping: a few top-level destinations with one guided path and a built-in sample; typed discriminated part schemas with geometric validity checks and a saved `design.json` beside exports; keep the original and compare before accepting a repair; a visual clearance envelope; separate-process handling of external tools.
3. Do not copy its "calibrate one dimension on an AI mesh" model as a measurement method. Métrologie's per-dimension readings and provenance have no equivalent there.
4. Do not describe xr3d as an open-source Android app in project docs. Update `docs/sources/xr3d-readme-2026-12-14.md`, which says the licence file was not inspected: it now has been (Apache-2.0), and the app source is absent. ADR-0016 and `docs/UI_PLAN.md` already limit themselves to README ideas.
5. If code reuse is ever proposed, do a file-level licence and provenance review first (Strecs3D adaptation, Kiln AGPL).

## Open questions / unverified

- Is the Android source published elsewhere, or withheld? Not searched.
- Actual app screens and behaviour: not seen (no code; Play listing not opened).
- Whether the backend runs or passes its tests: not executed. FEM, thermal, warpage, SLM, printer and vendor code was outlined, not reviewed line by line.
- Who holds copyright on the Apache-licensed code is not stated in the licence file.
- Dependency licences and pinned versions: not checked.
