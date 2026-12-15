# Pipeline architecture: physical part to printable file

Status: 2026-12-14. Extends [ARCHITECTURE.md](ARCHITECTURE.md) (module rules) and [DATA_MODEL.md](DATA_MODEL.md) (types); does not replace either, nor any ADR. Labels per AGENTS.md. "Exists" means present in the code at `6e610a9` ([research/00-current-state.md](research/00-current-state.md)); everything else is planned.

## 1. Flow

```
caliper (BLE HID / BLE GATT)        typed entry        photo / pose (context only)
        |                                |                        |
  Transport -> RawFrame (append-only raw/ log, before decoding)   |
        |                                                         |
  ProtocolDecoder -> Reading -> ProjectSession (confirm, provenance)
                                   |
                        planner + estimator (template = part model)
                                   |
                               ModelIR  ---->  export.json (every parameter: value, class, sigma, evidence)
                                   |
                 +-----------------+--------------------------+
                 |                                            |
   on the phone (:export, :geometry)              on a computer (tools/atelier)
   build123d / CadQuery / OpenSCAD source         runs the build123d source
   own mesher -> STL, 3MF; DXF/SVG; CSV/JSON      -> STEP, 3MF, deviation report
                 |                                            |
                 +------------------> slicer (Snapmaker Orca) -> printer -> measure the print -> refine
```

**Source of truth.** The measurement ledger is the truth for dimensions; the parametric script generated from it is the truth for geometry. STEP, 3MF, STL and DXF are artefacts, regenerable and never hand-edited. The on-device mesher (ADR-0005) is a second implementation of the same parameters; `atelier` compares the two, so a disagreement is a test failure rather than a silent difference.

**Why STEP is made on a computer.** STEP needs a BRep kernel. There is no kernel on the phone (ADR-0005) and adding one (native, large, 16 KB alignment) is out of scope. The phone ships the script and `export.json`; `atelier` produces STEP.

## 2. Modules and boundaries

| Stage | Module | State |
|---|---|---|
| Transport, decoding | `:drivers:api`, `:drivers:decoders`, `:drivers:android` | Exists. HID wedge met one caliper; Sylvac and Digimatic never met hardware |
| Session, provenance, storage | `:session`, `:project`, `:core:model` | Exists |
| Part model, what to measure | `:engine:constraints`, `:engine:planner` | Exists, 8 template families |
| Geometry and writers | `:geometry`, `:export` | Exists for NxM hole plates (build123d and meshes only beyond the regular 2x2), block, cylinder, hollow and blind-bore cylinder, slotted plate, stepped shaft and L-bracket (build123d and meshes only), phone case |
| Headless replay | `tools/banc` (Gradle `:banc`, JVM) | Exists. Run on synthetic traces only; no captured trace yet |
| STEP/3MF and verification | `tools/atelier` (Python, build123d; not a Gradle module) | Planned (M3) |
| Print send | `tools/atelier envoi` (desktop only, [ADR-0017](adr/0017-desktop-gcode-upload.md)) | Exists (M9): uploads sliced G-code, never asks for a print. Tested against a fake server only; gate H4 open |
| Camera context | `:perception:*`, `:feature:viewfinder` | Exists; never supplies a dimension |

Rules: no module above `:drivers:android` imports Android; nothing in `foss` gets network code (printer upload lives only in the desktop tool); `tools/*` depend on the app modules, never the reverse.

## 3. Data contracts

### 3.1 Measurement record
`core:model` `Measurement` (exists, do not fork it): `value` (canonical mm or deg), `quantity`, `source` (INSTRUMENT, MANUAL_ENTRY, IMPORTED, SIMULATED), `instrument`, `contactMode`, `timing.received` (`ClockStamp`), `raw` (frame refs, decoder id and version, raw text), `uncertainty` (basis includes `PLACEHOLDER`), `confirmation`, `supersedes`. Readings are immutable; a correction is a new revision.

### 3.2 Part model
`TemplateDef` (parameters, constraints, measurement techniques) plus `TemplateInstance` (discrete choices) plus assumptions. The estimator yields `ModelIR`: per parameter a posterior, a `ValueClass` and the evidence ids that drive it. A dimension with no reading is exported only as ASSUMED with the assumption named. Phone case design constants (fit, wall, lip) are design choices, not measurements: listed in `export.json` as `assumed`. The on-device case 3MF is an export option, off by default (DECISIONS D10).

**Fit profile and coupon (M6).** A `FitProfile` (`core:model`: printer and material text, clearance per side with positive = more clearance, optional wall and lip) is an export option. It changes the case's design constants only, never a reading or a model parameter, and is recorded as `fitProfile` in `export.json`; its text is written into no script or mesh. The other option, a list of two to six clearances, writes a fit coupon: one end of the case per clearance (end wall and both side walls, so that the clearance across the width can be felt; the length is not tried and there are no cut-outs) as `*_fit_coupon_build123d.py` and `*_fit_coupon.stl`, piece k numbered by k holes, recorded as `fitCoupon`. The clearances are the caller's choice; none is built in or recommended. Both are reachable from `:export`, the session's `ExportRequest`, a `:banc` job and the export screen of a block project (empty fields are left out, nothing is filled in; UNVERIFIED-ON-HARDWARE); the app does not keep profiles. `fitCoupon.printFile` names the coupon STL when there is one. Nothing has been sliced or printed, so whether an end section predicts the fit of the whole case is a HYPOTHESIS.

Planned additions, each needing its own ADR before code: free-form profile features (photo outline corrected by readings), `ai-proposed` as a provenance source. An AI or vision proposal can never become a determining value without a user confirmation recorded in the ledger.

### 3.3 Capture context
`SpatialContext` (board or part frame, registration, camera pose) and attached photo blobs (exists in the model). Scale comes from the caliper or a printed board, never from AR anchors (ADR-0002). ARCore hit-testing was tried and dropped for scale ([results/2026-12-13-arcore-scale-spike.md](results/2026-12-13-arcore-scale-spike.md)): no stable plane, mixed hit kinds. ARCore anchors drift and are never persisted (DATA_MODEL I-11); no dimension may depend on one.

### 3.4 Export bundle (the phone-to-computer contract)
`exports/<exportId>/` holding `export.json` (format `metrologie-export` v1: model, parameters with value, sigma, class, evidence, file list with SHA-256), scripts, meshes, drawings, `readings.json`. `atelier` reads only this directory. A new field is additive; a breaking change bumps `formatVersion` and `atelier` refuses unknown major versions.

**Standard sizes (M8).** `core:model` `StandardHardware` holds sizes copied from bd_warehouse ([sources](sources/bd_warehouse-2026-12-14.md)) and `propose(reading, sigma, jaw)`, which returns those within 2 sigma of a diameter reading. Nothing is applied by a proposal. `AcceptStandardSize` records a `STANDARD_SIZE` assumption (size id, reading id, reading, difference, who accepted); the diameter, and the hole diameters tied to it, then take the table value as ASSUMED, with the sigma of the readings. The readings and the fit of everything else stay as they were. The record holds only while that reading, or a revision of the same capture with the same value (Undo writes one), still gives the diameter, the reading and the fit are within the window, and a solid can still be built with it; otherwise the fitted value stays, and the view (`sizesNotApplied`), `export.json` and the scripts' banner say why. `export.json` lists each in `model.standardSizes` (additive field) with nominal, reading, difference and source, and the scripts' banner says the same. A record from an imported package refuses the export unless the table, the model and the reading agree with it. Reachable from the session and a `:banc` job (`sizes`); the app has no UI for it. No accepted size says what the part is.

**Deviation report (M7).** `:export` `DeviationReport` (JSON `metrologie-deviation` v1 and Markdown) puts each exported parameter beside the readings that drive it (those that would move its value if they changed, found from the fit linearised at the exported values, so a reading that reaches a parameter through another one is listed too): the reading, what the exported model gives for that technique, and the residual (reading minus model). A residual is not an error and not independent verification, because the model was fitted to these readings. `differsOnDisplay` marks a residual above half the reading's display step; it is not a tolerance. The report is not part of the bundle: `atelier` neither reads it nor needs it.

Readings of an object printed from an export are `PrintReading` records (`subject` PRINT, the export id) in their own ledger, `ledgers/print-readings.jsonl`. They have no association, uncertainty or confirmation, and the estimator never sees them. One must be taken with the jaws its item needs and lie within the caliper's range; a mistaken one is retracted with a reason (`RetractPrintReading`), which keeps it in the ledger and takes it out of reports. A `DATA_ONLY` package drops its frame payloads. An item is a technique id of the template, or `case_inner_L`, `case_inner_W` (designed as the phone size plus twice the clearance) or `case_wall`. From case readings the report may propose `fitMm` or `wallMm` values within the `FitProfile` bounds; nothing applies them, a person puts them into a profile or does not. A value is withheld when the readings differ from the design in opposite directions. That a new print would differ in the same way is a HYPOTHESIS. Both are reachable from the session (`RecordPrintReading`, `RetractPrintReading`, `Report`) and a `:banc` job; the app has no UI for them. No object has been printed or measured.

**Trust boundary.** `atelier` executes the Python script in a bundle. Before running it, `atelier` allow-lists the script's AST (node types and call names) and rejects unsafe paths and oversized bundles. The script, and in a second worker all parsing of meshes and STEP, runs under `bwrap` with time and memory limits; without a working `bwrap` it refuses unless `--allow-unsandboxed` is given. Geometry is written only when every check passes. The SHA-256 in `export.json` detects corruption, not tampering. Run it only on your own exports.

**Units.** Parameter fields are `valueMm` and `sigmaMm`: millimetres. A consumer rejects anything else; angles are not exported.

## 4. Trace format for replay

`raw/*.jsonl` lines (`RawFrame`, exists). A trace is replayable through `ReplayTransport` into the same decoder that ran on the phone. Traces in the repository are labelled `synthetic` (invented values and timing; every frame carries `meta.synthetic = "true"`) or `captured` (from a real session, device address and serial removed).

`:banc` replays one trace with a job file (`name`, `template`, `discrete`, `units` = `mm`, `steps` of `item` = technique id and `jawMode`, one step per Enter-terminated burst, optionally `print` (the same shape, for readings of a printed object, whose bursts follow those of `steps`), optionally `relax`, the template assumption ids the part does not satisfy, which are turned off before the first reading, and optionally `sizes`, standard sizes by `item` and table id, accepted after the last reading and recorded as automated):

```
./gradlew :banc:run --args="--job <job.json> --trace <trace.jsonl> --out <dir> [--report <dir>]"
./gradlew :banc:fixtures        # tools/banc/fixtures/* -> tools/banc/build/bundles/<name>/
```

A trace file is not authenticated, so every `:banc` run yields `SIMULATED` readings in a synthetic project, whatever the trace says, including a `captured` one. Confirmation is automated (`AUTO_ACCEPTED`; the session refuses automation for any transport but `REPLAY`), and any warning, refused burst or capture needing attention ends the run. Each fixture has a hand-written `<name>.expected.json`: `parameters` (export names, mm), `solid` and `empty` probe points in part coordinates, and for the plates `holes`.

## Recommendations
- Keep `export.json` the only contract between phone and computer.
- Treat every new exportable template as done only when `atelier` reproduces its volume and bounding box from the script and they match the on-device mesh.

## Open questions / unverified
- Whether Snapmaker Orca accepts the hand-written 3MF (never opened in any slicer).
- Whether build123d output of the future case geometry matches the signed-distance mesh closely enough to compare (the mesh has a 0.3 mm sampling step).
