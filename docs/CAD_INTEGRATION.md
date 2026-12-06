# CAD integration (WS-E)

Status: Phase 0 research and recommendation. Source inspected: CadQuery, build123d, OpenSCAD, OCCT, FreeCAD (Sketcher bindings), SolveSpace (selected files). Nothing was built or run (the shared /tmp volume filled; see `docs/sources/WS-E.md`). Evidence labels: VERIFIED (read in source), DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. `[S#]` refers to `docs/sources/WS-E.md`.

## 1. Five things people call "CAD output"

The brief (§14) asks to keep these apart. They differ in what information they carry, and a conversion from a lower to a higher level does not recover the missing information.

| Level | What it is | Typical formats | Editable how | What Métrologie can produce reliably |
|---|---|---|---|---|
| 1. Point cloud | Unordered samples of surface points | PLY, XYZ, LAS, CSV | Not editable as geometry | Phase 5 (scan); metric quality depends on fusion (other workstreams) |
| 2. Polygon mesh | Triangles; no design intent | STL, OBJ, PLY, 3MF, glTF/GLB | Mesh tools only (Blender, slicer) | From templates: trivially. From scans: other workstreams |
| 3. Dimensioned sketch / drawing | 2D geometry with dimension annotations; optionally with solver constraints | DXF, SVG, PDF; constrained: FreeCAD sketch, `.slvs` | Dimensions are text unless constraints are carried | From templates and readings: yes (with named, measured/inferred dimensions) |
| 4. B-rep solid | Exact faces, edges, topology, no history | STEP (AP203/214/242), BREP, IGES, FCStd (as a container) | Direct modelling; parameters lost | Needs a B-rep kernel (OCCT/truck) on companion or device |
| 5. Parametric CAD with history | Sketches, constraints, features, parameters (feature tree) | FCStd (FreeCAD), Fusion/SolidWorks native; or CAD-as-code scripts | Change a dimension and regenerate | Closest achievable: generated FreeCAD macro or CadQuery/build123d/OpenSCAD script with named parameters |

Consequences:

- Converting an STL to STEP only wraps triangles as faceted B-rep faces (level 2 stored in a level 4 container). It is not parametric. The brief says the same and I agree.
- Level 5 is what the template approach naturally yields. Because the planner works on a feature template with named parameters, the parametric model is known *before* any CAD file is written; export is code generation, not geometry recognition.
- A CAD-as-code script (CadQuery, build123d, OpenSCAD) is parametric and fully editable and regenerable, but it has no GUI feature tree and no sketch constraints. A FreeCAD macro can create a real Sketcher sketch with named constraints plus Pad/Pocket features, which is the closest to the brief's "editable construction history". Accurate wording matters in the UI: "parametric script" versus "FreeCAD parametric model".

## 2. Tools surveyed

| Tool | Licence | Language and deps | Last commit (checked) | Headless | On Android? | Role |
|---|---|---|---|---|---|---|
| **FreeCAD** [S2, S16, S17] | LGPL-2.1-or-later (SPDX in files I read) | C++ with Python, OCCT | 2026-12-05; release 1.1 dated 2026-03-24 per wiki | `freecadcmd` console mode; the wiki says console mode uses only Document.xml of an FCStd | No | Companion: generate editable `.FCStd` with constrained Sketcher sketches via a Python macro |
| **CadQuery** [S12] | Apache-2.0 (LICENSE text read) | Python >= 3.11, `cadquery-ocp==8.0.1.1`, casadi; exporters: STL, STEP, AMF, SVG, TJS, DXF, VRML, VTP, 3MF, BREP, BIN (VERIFIED `exporters/__init__.py`) | 2026-11-30 | Yes (pure Python on OCP) | No Android wheel found for OCP [S18] | Companion: run generated script to produce STEP/STL/3MF/DXF |
| **build123d** [S13] | Apache-2.0 | Python, `cadquery-ocp-novtk >= 8.0, < 8.1`, `ocpsvg`, `ocp_gordon`; `drafting.py` (arrow heads, dimension-style drafting objects), `mesher.py` (3MF and STL via lib3mf), `import_dxf`, `brep_from_stl.py` (dated 2026-04-08, reconstructs analytic planes/spheres/cylinders from a triangulated mesh and emits build123d code strings) | 2026-12-04 | Yes | No | Companion: preferred scripting target (richer drafting and mesh export); `detect_primitives` is a lead for the scan-to-parametric workstream |
| **OpenSCAD** [S14] | GPL-2.0-or-later with CGAL link exception (headers read) | C++ | 2026-12-05 | Yes (CLI) | Official WebAssembly builds exist (openscad-wasm, openscad-playground [S15]; their exact licences were not verified); no native Android app found | Script *target*: the `.scad` text is trivial to generate on device; rendering needs OpenSCAD (companion, PC, or WASM) |
| **SolveSpace** [S1] | GPLv3 | C++ | 2026-11-23 | CLI exists (not inspected); has `exportstep.cpp`, `importdxf.cpp` | libslvs only, see `CONSTRAINT_ENGINE.md` | Optional: constrained sketch export as `.slvs`; format is text, version-tagged (`"\261\262\263SolveSpaceREVa"`), table-driven, not documented as a stable interchange format |
| **Open CASCADE (OCCT)** [S10, S11] | LGPL-2.1 plus Open CASCADE exception (exception allows distributing object code that incorporates header material under terms of choice, with an acknowledgement; text read) | C++ | 2026-11-11 | Library | CMake has ANDROID branches (VERIFIED); official Android JNI viewer sample (import of IGES/STEP/BREP) and a Kotlin conversion exist. I did not find a published Android STEP *export* example. | Kernel behind FreeCAD, CadQuery, build123d. On-device use is FUTURE. |
| **truck** (Rust B-rep kernel) [S39] | Apache-2.0 (per catalog) | Rust | not checked | n/a | PLAUSIBLE (pure Rust); ruststep's README says experimental | FUTURE candidate for on-device B-rep; not evaluated |
| **Blender** [S40] | GPL (source files carry GPL-2.0-or-later SPDX; manual says GPL v3 as a whole); `bpy` is available as a Python module | C++/Python | not checked | Yes | No | Mesh visualisation and rendering only. No parametric or dimension benefits; not on the CAD path. |
| **ezdxf** [S34] | MIT | Python | 1.4.5 seen | Yes | No | Companion DXF writer with real DIMENSION entities and styles |
| Java/Kotlin DXF libraries [S35] | Kabeja (Apache-2.0, reader-oriented, unmaintained since about 2010 per snippet); others unverified | Java | n/a | n/a | n/a | No confirmed maintained permissive DXF writer. Hand-write a minimal writer (below). |

## 3. Interchange formats

Effort estimates are for a Kotlin writer on Android with no native code. Format facts marked "recalled" are from prior knowledge, not re-verified in this session.

| Format | Carries | On-device writer | Notes |
|---|---|---|---|
| CSV / JSON | Readings, parameters, provenance | Trivial | Native project export (Phase 1) |
| STL | Triangles, no units | Trivial: binary STL is an 80-byte header, a uint32 triangle count, then 50 bytes per triangle (recalled) | Document millimetres; no colour |
| OBJ, PLY | Mesh or point cloud, optional colour/normals | Trivial | Scan interchange (other workstreams) |
| 3MF | Mesh, units, metadata, optional materials and colours | Small: a zip (`java.util.zip` is available on Android) of OPC parts, a content-types file, a rels file and `3D/3dmodel.model` XML with an explicit unit (recalled; specs at [S36]) | Preferred over STL for printing because it states units. Snapmaker's wiki warns that 3MF files produced by *other slicers* may not slice directly in Snapmaker Orca [S32]; plain geometry 3MF should import as a model (to be tested). |
| glTF / GLB | Scene, mesh, materials | Small (JSON plus binary chunk) | Viewer/preview and XR (Filament, SceneView read it); not a CAD format |
| DXF | 2D (and 3D) entities, dimensions | Moderate; see §5 | Dimensioned drawing, laser/CNC import; constraints are lost |
| SVG / PDF | 2D drawing | Small | Human-readable drawing sheet |
| STEP (AP203/214/242) | B-rep solids, assemblies, product data | Hard on device (no kernel); a text file for prismatic parts could be written by hand (ISO 10303-21 clear-text) but is error-prone | Requires validation against OCCT on the companion before trust. FUTURE for device. |
| FCStd | FreeCAD document: zip with `Document.xml`, `GuiDocument.xml`, per-object BREP files, thumbnail [S17] | Not recommended: hand-writing is fragile and tied to FreeCAD internals | Generate with `freecadcmd` on the companion |
| `.scad`, CadQuery `.py`, build123d `.py`, FreeCAD macro `.FCMacro` | Parametric source | Trivial text generation | MVP |
| `.slvs` | SolveSpace sketch with constraints | Possible but unstable format | Optional, later |

### Snapmaker U1 and Orca

Snapmaker's Orca-based slicer accepts `.3mf .stl .stp .step .amf .obj` per Snapmaker's wiki; upstream OrcaSlicer documents STL, OBJ, AMF, 3MF, STEP and SVG imports and converts STEP, 3MF and OBJ to mesh on import [S32, S33]. Hence STEP offers no printing advantage over a well-tessellated 3MF or STL; its value is editability in CAD. Snapmaker also provides a U1 3MF converter for 3MF files from other slicers [S32]. For a replacement part from a template, a unit-bearing 3MF or an STL is sufficient; multicolour is irrelevant for MVP.

## 4. Per-tool notes

### FreeCAD (companion)

- Console mode: `freecadcmd` runs without GUI and the wiki states that only `Document.xml` is used in that mode [S17]. The Sketcher App module (`src/Mod/Sketcher/App`) is not GUI code.
- Sketcher scripting surface (VERIFIED from `SketchObject.pyi` and `Constraint.pyi` [S2]): `addGeometry`, `addConstraint`, `Sketcher.Constraint(type, ...)` with optional `activated` and `driving` flags (non-driving constraints are reference dimensions), `solve()`, properties `DoF`, `ConflictingConstraints`, `RedundantConstraints`, `PartiallyRedundantConstraints`, `MalformedConstraints`.
- Proposed macro structure (illustrative, untested; attachment property names have varied between FreeCAD versions and must be checked against the pinned version): a Spreadsheet holding named parameters (with alias names), a Sketcher sketch built from template geometry with Horizontal/Vertical/Coincident/Distance/Diameter constraints, an assertion `sketch.DoF == 0` and no conflicts, then Pad and Pocket features, then save to `.FCStd`. The DoF assertion is a free cross-check of the planner's own DOF analysis (Experiment 12).
- Measured versus inferred dimension style can be reflected by constraint naming and by marking inferred ones non-driving.

### CadQuery and build123d (companion)

- Dependency chain (VERIFIED from setup.py and pyproject): CadQuery 2.x requires `cadquery-ocp==8.0.1.1` and Python >= 3.11; build123d requires `cadquery-ocp-novtk >= 8.0, < 8.1`. These are tight pins; the companion image should pin exact versions.
- Wheels: manylinux x86_64 and aarch64 for CPython 3.11-3.13 per the OCP package page [S18]. I found no Android (Chaquopy or Termux) wheel; running OCP on Android would mean building OCCT plus the pybind layer for Android, which I consider impractical for the MVP. HYPOTHESIS: the Android "Linux Terminal" Debian VM on Pixels could host the companion locally, but GrapheneOS support was reported absent at one point and is unverified [S41].
- build123d `drafting.py` offers arrow heads and dimension-line objects for drawings; CadQuery exports DXF/SVG projections. For true annotated drawings the companion can use ezdxf.

### OpenSCAD

- Text generation is trivial on device. Rendering to STL needs OpenSCAD (GPL-2.0-or-later). WASM builds exist [S15]; shipping a WebView/WASM renderer in the app is a possible FUTURE option but carries size and licence work and was not tested.
- OpenSCAD is CSG-only (no B-rep, no STEP), so it is a weak long-term target but an excellent "open and tweak" format for hobbyists and for 3D printing.

### SolveSpace

- Useful in two ways: libslvs as a solver/oracle (`CONSTRAINT_ENGINE.md`), and the desktop app as a constrained-sketch editor that exports STEP/DXF/SVG itself (`exportstep.cpp` present). Authoring `.slvs` directly is feasible but tied to a version-tagged internal text format; defer.

### OCCT on Android and STEP on device

- Build support exists (VERIFIED `CMakeLists.txt` handles `ANDROID`, official sample uses JNI) [S10, S11], but I found no packaged Android build with STEP export, and the size of the needed toolkits per ABI is unmeasured. Licence: LGPL-2.1 plus exception; dynamic linking from an AGPL app is workable; 16 KB page alignment applies to any bundled `.so` [S37]. FUTURE; only revisit if the companion-optional principle proves too restrictive.

### Blender

- Not recommended for any step of the CAD path. Keep for optional visualisation on the companion.

## 5. DXF on device

A minimal ASCII DXF (R12 style: `SECTION/ENTITIES` with `LINE`, `CIRCLE`, `ARC`, `TEXT`) can be written by hand in a few hundred lines of Kotlin; I found no maintained permissive Kotlin/Java DXF writer [S35]. Plan:

- Draw dimensions as explicit geometry (extension lines, dimension lines, arrow heads as lines or `SOLID`, text) so every viewer renders them the same way; DXF `DIMENSION` entities depend on dimension styles and, in many viewers, on anonymous blocks. PLAUSIBLE; verify in Experiment 12 with FreeCAD, LibreCAD and a CAM import.
- Colour-code layers by provenance: MEASURED, INFERRED, ASSUMED, ESTIMATED (this is the dimensioned-sketch counterpart of the viewfinder styles) and put the σ in the dimension text or an attribute layer.
- On the companion, ezdxf (MIT) can write native DIMENSION entities; use it for the "pretty" drawing.

## 6. Single source of truth: ModelIR and a geometry program

To avoid maintaining separate generators per target, each template carries a *geometry program* (build sequence of extrude/hole/pocket/slot/revolve/chamfer/fillet with parameter expressions). `ModelIR` = template id + resolved parameters (θ̂) + σ + provenance class per parameter + assumptions + geometry program. Backends:

```mermaid
flowchart LR
    M[ModelIR] --> S1[.scad]
    M --> S2[CadQuery .py]
    M --> S3[build123d .py]
    M --> S4[FreeCAD macro]
    M --> D[DXF / SVG dimensioned drawing]
    M --> T[Own tessellator: STL / 3MF]
    S2 --> C[Companion: STEP, STL, 3MF, DXF, BREP]
    S3 --> C
    S4 --> F[Companion: FCStd with constrained sketch]
```

- Scripts contain a parameter block with names matching the template, comments with σ and provenance (for example `d = 5.02; // MEASURED, inside jaws, sigma 0.05`), and the geometry body. They are therefore editable by humans and diff-able.
- The on-device tessellator covers the MVP shapes (box, plate with circular holes and slots, cylinder with bore, stepped shaft, L-bracket): prismatic extrusions of a polygon-with-holes profile plus revolves. Triangulating a polygon with holes (ear clipping with hole bridging, or a Kotlin earcut port) is the only non-trivial piece; PLAUSIBLE, not prototyped.
- Cross-validation: the same ModelIR through OpenSCAD, CadQuery, build123d, FreeCAD and the on-device mesh must agree on volume and bounding box within tolerance. This catches generator bugs and is part of Experiment 12.

## 7. Recommended path

### MVP (Phases 1-3; moves earlier than the brief's "Phase 6")

1. Phase 1: CSV/JSON of readings with provenance and σ.
2. Phase 2: dimensioned sketch (SVG and DXF) over the template; CadQuery, build123d and OpenSCAD scripts with named parameters; on-device STL and 3MF. All pure text or small writers, no native code, no companion needed, works on GrapheneOS.
3. Optional companion (Phase 3+): run the same scripts headless to get STEP, FCStd (via FreeCAD macro), higher-quality DXF (ezdxf) and 3MF through build123d's `Mesher`.

Justification: (a) the template approach makes script generation cheap and exact; (b) it delivers the user value (a printable file and an editable model) without a B-rep kernel on the phone; (c) it satisfies the project principle that the app is useful without a workstation; (d) these formats are open and diff-able; (e) Snapmaker Orca imports STL/3MF/STEP and converts to mesh on import [S32, S33], so STL/3MF already cover printing.

Challenge to the brief: the roadmap places CAD interoperability in Phase 6, but a useful subset (scripts, DXF, STL, 3MF) is cheap and de-risks Experiment 12 early. Recommend moving it to Phase 2, keeping STEP/FCStd for the companion in Phase 6.

### Long term

- Companion-generated FCStd with constrained sketch and spreadsheet parameters (real feature history).
- Scan-to-parametric for non-template parts through the reconstruction workstreams; `build123d detect_primitives` (mesh to primitives and code strings) is a lead [S13]. Non-template output stays level 2 or 4 unless features are recovered.
- On-device B-rep (OCCT via NDK, or truck) only if a strong need appears; measure binary size and 16 KB alignment first.
- Inspect mode (compare physical object to CAD) needs STEP import: OCCT on the companion.
- Constrained-sketch export to `.slvs` as an optional convenience.

## 8. Android viability summary

| Capability | On device | Basis |
|---|---|---|
| Write scripts (.scad, CadQuery, build123d, FreeCAD macro) | Yes | Plain text |
| Write STL, 3MF, OBJ, PLY, GLB, SVG, DXF | Yes (small Kotlin writers, DXF hand-written) | Format simplicity; `java.util.zip` for 3MF |
| Run OpenSCAD | WASM possible, untested; native no | [S15] |
| Run CadQuery/build123d/FreeCAD | No (companion) | No Android OCP wheel found [S18]; FreeCAD not Android |
| Build STEP | Not in MVP; OCCT NDK build is supported by its CMake, no packaged example found | [S10, S11] |
| Constrained sketch solving | Not in MVP | `CONSTRAINT_ENGINE.md` |

## 9. Experiment 12 (brief §20): export an editable parametric CAD representation

- **Hypothesis:** one ModelIR can drive on-device exporters (script text, DXF, STL, 3MF) and companion exporters (STEP, FCStd, ezdxf drawing), all agreeing geometrically, and the results open and regenerate in standard tools.
- **Hardware and software:** the planner and estimator (Experiments 9-11), on-device exporters in a Kotlin module, a pinned Linux container with FreeCAD, CadQuery, build123d, OpenSCAD, ezdxf; Snapmaker Orca and a slicer.
- **Implementation:** exporters for the plate and the stepped cylinder first; CI job on the companion that builds every backend and compares results with analytic values.
- **Success criteria:** (1) all backends build without manual edits; volume within 0.1% and bounding box within 0.05 mm of analytic values; (2) the FreeCAD macro yields a sketch with `DoF == 0`, no conflicting or redundant constraints and Pad/Pocket features, and changing one named parameter regenerates correctly; (3) the on-device STL and 3MF load without repair in Snapmaker Orca and slice; (4) the DXF opens in FreeCAD and LibreCAD with correct dimension text and no missing arrowheads; (5) changing a parameter in a generated script regenerates a correct part in CadQuery, build123d and OpenSCAD.
- **Limitations:** template shapes only; no free-form geometry; STEP validity checked only through OCCT-based tools.
- **Complexity:** medium (2-4 engineer-weeks including CI). Dependencies: Experiments 9-11, WS-B for real readings (not needed for the first CI pass).
- **Go/no-go:** go if (1)-(3) hold. If the on-device tessellator proves unreliable for holes, the fallback is to produce STL on the companion only (reduces independence) or to restrict MVP shapes.

## Recommendations

1. MVP export set: CSV/JSON, SVG and DXF dimensioned drawing, OpenSCAD, CadQuery and build123d scripts with named parameters and provenance comments, on-device STL and 3MF. No native code.
2. Companion produces STEP, FCStd (constrained Sketcher sketch plus spreadsheet parameters, with a `DoF == 0` assertion), ezdxf drawings and cross-checks via a CI that compares volumes.
3. Keep the on-device scope to template shapes; make "level" explicit in the UI (parametric script, dimensioned sketch, mesh, B-rep).
4. Prefer 3MF with explicit millimetre units over STL; test import in Snapmaker Orca.
5. Do not hand-write FCStd or STEP on device; do not use Blender; avoid Chaquopy/Termux for CadQuery.
6. Defer OCCT-on-Android and truck until after the MVP; if pursued, measure size and 16 KB alignment first.
7. Move script, DXF, STL and 3MF export to Phase 2 in the roadmap.
8. Pin CadQuery, OCP, build123d and FreeCAD versions in the companion container (tight OCP pins).

## Open questions / unverified

- Exact licences of the WASM OpenSCAD builds and of the playground (conflicting results).
- Whether Snapmaker Orca imports plain on-device 3MF without the converter.
- DXF dimension rendering across viewers when drawn as geometry versus DIMENSION entities.
- Binary size and feasibility of an OCCT STEP-writing build for Android; truck's current STEP capability.
- Whether FreeCAD attachment/sketch API names differ in the pinned version (check before generating macros).
- Whether the Android Linux Terminal VM runs on GrapheneOS and could host the companion.
- Kotlin earcut or equivalent triangulator quality on holes and slots (not prototyped).
- Whether `.slvs` can be generated reliably across SolveSpace versions.
