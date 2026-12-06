# WS-E summary: measurement planning, constraint solving, CAD interoperability

Deliverables: `docs/MEASUREMENT_PLANNER.md`, `docs/CONSTRAINT_ENGINE.md`, `docs/CAD_INTEGRATION.md`, `docs/sources/WS-E.md`.
Limits: the shared /tmp volume filled mid-session, so shell execution stopped. Source inspection (SolveSpace, FreeCAD planegcs, ezpz, OCCT, CadQuery, build123d, OpenSCAD) was done before that; nothing was built or run, and all worked-example numbers are hand-computed with placeholder instrument sigmas.

## Top findings
1. The planner is an identifiability / experiment-design problem on parametric templates, not a client of a general sketch solver. Readings are noisy and over-determined on purpose; sketch solvers treat dimensions as exact and return no covariance.
2. SolveSpace's `dof` is `n - rank(Jacobian)` (Eigen SparseQR) and its redundancy blame removes each constraint and re-tests rank (VERIFIED in `src/system.cpp`). ezpz does the same per variable with column-pivoted QR but reports no redundancy. planegcs has the richest diagnostics (conflicting, redundant, partially redundant, dependent parameter groups).
3. Solver licences and viability: libslvs GPLv3 (global static state, no Android build, no existing Kotlin binding found); planegcs LGPL-2.1+ (needs FreeCAD Base, boost graph/math; a standalone WASM port proves it can be extracted); ezpz MIT (Rust, faer, 2D only, active); laman MIT/Apache (5 weeks old); ISOtope is Elastic License 2.0 (avoid); no `planegcs-rs` exists.
4. For the 4-hole plate the minimal set is 8 readings (8 parameters). Inferred dims (pitch, offsets) come from ligament plus diameter. A noisy inside-jaw diameter enters the opposite-edge check twice and limits it to detecting errors above about 0.4 mm (hand-computed). One extra span reading halves pitch uncertainty (0.064 to 0.032 mm, placeholders).
5. Raw D-optimal ordering picks the worst first reading (a coupled multi-parameter ligament, 4.46 nats vs 4.20 for L). Use staged ranking: rank-increasing single-parameter readings, then interpretability-adjusted gain per effort, then checks.
6. CAD: because the planner works on named-parameter templates, the cheap, exact export is code generation. MVP path is OpenSCAD/CadQuery/build123d scripts plus DXF/SVG, STL and 3MF written on device, no native code. STEP and FCStd come from an optional companion (CadQuery/build123d/FreeCAD headless). No Android wheel for OCP exists; OCCT has Android CMake support but no packaged STEP-export example found.
7. build123d (Apr 2026) has `detect_primitives`, which reconstructs planes/cylinders/spheres from an STL and emits build123d code: a lead for the scan-to-parametric workstream.

## Key recommendations
- Planner/estimator in pure Kotlin Multiplatform common code (no Android deps), data-in/data-out; own ~500-line dense linear algebra kernel; libslvs, ezpz, planegcs and NumPy as Linux test oracles; optional `SketchSolver` port for later.
- DOF and "determined" computed from readings plus assumptions only, never from visual priors; assumptions are first-class, togglable and testable.
- Always report redundancy: DOF 0 with no checks is "determined, unverified", not "done".
- Move script/DXF/STL/3MF export from roadmap Phase 6 to Phase 2; keep STEP/FCStd for the companion.
- Generate FreeCAD macros (not hand-written FCStd) with a `DoF == 0` assertion as a free cross-check.

## Contradictions with the brief
- Brief treats the planner as constraint-solver evaluation; evidence says use a purpose-built estimator and use solvers as oracles or export targets.
- Brief puts CAD interoperability in Phase 6; a useful subset is cheap enough for Phase 2.
- Brief lists STEP export; STEP is not needed for printing (Snapmaker Orca imports STL/3MF/STEP and converts to mesh) and is companion-only.

## Needs from other workstreams
- WS-B/validation: real technique sigmas (inside-jaw bias, ligament contact, zero/scale error) to replace placeholders; calibration parameters feed the estimator.
- Data model: PlannedMeasurement record (proposed in MEASUREMENT_PLANNER.md section 5), provenance classes ESTIMATED/MEASURED/INFERRED/ASSUMED, template instance and ModelIR in the project format.
- Feature recognition / UX: datum confirmation breaks symmetry (which hole is hole 1); discrete template choices must enter as marked assumptions.
- Licensing: GPLv3 libslvs vs AGPL (GPLv3 section 13 recalled, not re-read); LGPL dynamic linking for planegcs/OCCT; whether the planner module is AGPL or permissive.
- Architecture: any NDK `.so` must be 16 KB page-aligned (NDK r28+ default); Google pages disagree on the enforcement date.
- Companion: pin CadQuery/OCP/build123d/FreeCAD versions (tight OCP pins); Pixel Linux Terminal VM as a local companion is unverified on GrapheneOS.

## Unresolved risks
- Pure-Kotlin numerics robustness (rank tolerances, mixed units) untested; fallback is Rust core via UniFFI.
- On-device tessellator for plates with holes not prototyped; DXF dimension rendering across viewers unverified; Snapmaker Orca import of on-device 3MF unverified.
- Real-part model misfit (non-ideal parts) looks like bad readings; assumption tests are the proposed discriminator, untested.
- Experiments 9-12 are defined with go/no-go criteria in the three docs; none executed.
