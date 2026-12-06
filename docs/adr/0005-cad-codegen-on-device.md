# ADR-0005: CAD output by code generation on device; STEP and FreeCAD files from the companion

Date: 2026-12-06. Related: ADR-0004, ADR-0009, [ARCHITECTURE.md](../ARCHITECTURE.md) §3.2, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) §11.

## Status

Proposed.

## Context

The brief lists FreeCAD, OpenSCAD, Blender, CadQuery, build123d, Open CASCADE, SolveSpace and many export formats, and places CAD interoperability in Phase 6 (§14, §21). It also warns that an STL converted into a STEP container is not an editable parametric model.

Evidence:

- Because the planner works on named-parameter templates, the cheap and exact export is generated source: OpenSCAD, CadQuery and build123d scripts with a parameter block and provenance comments, plus DXF/SVG dimensioned drawings, STL and 3MF written on device with no native code (CAD_INTEGRATION §6-7).
- A single `ModelIR` (template id + resolved parameters + sigma + class + assumptions + geometry program) can drive every backend; cross-validating volume and bounding box across backends catches generator bugs (CAD_INTEGRATION §6, Exp 12).
- No Android wheel for OCP (OCCT Python bindings) exists; OCCT has Android CMake support but no packaged STEP-export example was found; FreeCAD is not Android; OpenSCAD runs as WASM possibly but untested (CAD_INTEGRATION §8).
- Snapmaker Orca imports STL, 3MF and STEP (converted to mesh on import), so STL/3MF already cover printing; STEP is not required for printing (CAD_INTEGRATION §7). Orca's import of an on-device 3MF is unverified (U9).
- DXF `DIMENSION` entities depend on dimension styles and anonymous blocks; drawing dimensions as explicit geometry renders the same everywhere (PLAUSIBLE; CAD_INTEGRATION §5).
- The on-device tessellator needs a polygon-with-holes triangulator (ear clipping with hole bridging or an earcut port), which is PLAUSIBLE and not prototyped (CAD_INTEGRATION §6).
- FreeCAD macros generated from the model with a `DoF == 0` assertion give a free cross-check of the planner (CONSTRAINT_ENGINE; WS-E summary).

## Decision

1. On device (Phase 1-2): CSV/JSON; SVG and DXF dimensioned drawings (dimensions as explicit geometry, layers by value class, sigma in text or attribute layer); OpenSCAD, CadQuery and build123d scripts with named parameters and provenance comments; STL and 3MF (millimetre units) from an own tessellator. All pure Kotlin in `:export` and `:geometry`; no native code, no companion needed.
2. On the companion (Phase 3+ per ADR-0009): STEP, FCStd (generated FreeCAD macro with Sketcher constraints, spreadsheet parameters and a `DoF == 0` assertion), ezdxf drawings with native DIMENSION entities, `Mesher` 3MF, and a CI that compares volumes across backends. The phone never hand-writes FCStd or STEP.
3. The UI states the **level** of each output: parametric script, dimensioned sketch, mesh, B-rep.
4. Move script, DXF/SVG and the on-device mesh export from the brief's Phase 6 to Phase 2. Commit to scripts, SVG and DXF; treat STL/3MF on device as a Phase 2 goal gated by Experiment 12 success criteria (1)-(3), with companion STL as fallback.
5. OCCT-on-Android and truck (Rust B-rep) are deferred until after the MVP and require a size and 16 KB alignment measurement first.

## Consequences

Positive: the MVP delivers an editable file (a script) and a printable file without a workstation, on GrapheneOS and F-Droid builds; the exports are diff-able and human-readable; CAD value arrives two phases earlier than the brief planned.

Negative: scripts are only as general as the templates (plates, blocks, cylinders, stepped shafts, L-brackets, slots); free-form parts are out of scope until a scan-to-parametric route exists; the tessellator is new code with failure modes at holes and slots; STEP/FCStd needs the companion.

Neutral: `build123d detect_primitives` (mesh to primitive code) is a lead for later scan-to-parametric work on the companion, not part of this decision.

## What would reverse this decision

- Experiment 12 fails criterion (1), (2) or (3): backends disagree on volume or bounding box beyond tolerance, the FreeCAD macro does not give `DoF == 0` with no conflicting constraints, or Orca/slicers cannot load the on-device STL/3MF without repair. Fallback: restrict MVP shapes, or generate meshes on the companion only (reduces independence).
- User research shows that STEP without a companion is a hard requirement: evaluate OCCT on Android (measure APK size and 16 KB alignment) or a Rust B-rep kernel.
- A mature, permissively licensed Kotlin/Android B-rep kernel appears.
