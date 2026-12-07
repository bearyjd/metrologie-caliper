# Constraint engine (WS-E)

Status: Phase 0 research. I inspected source for SolveSpace, FreeCAD planegcs, ezpz, laman (README), OCCT (selected files), CadQuery and build123d. Nothing was built or run (the shared /tmp volume filled and shell execution stopped working during the session; see `docs/sources/WS-E.md`). Evidence labels: VERIFIED (read in source), DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. `[S#]` refers to `docs/sources/WS-E.md`.

Read together with `MEASUREMENT_PLANNER.md`, which defines how the engine is used.

## 1. What the constraint engine has to do

Three different jobs get called "constraint solving" in the brief. They have different requirements and should not be forced into one dependency.

| Job | Input | Output | Needs |
|---|---|---|---|
| A. Estimation and identifiability on a template | Template parameters, noisy readings with σ, visual priors, assumptions | θ̂, covariance, DOF, determined/free parameters, redundancy, conflict flags | Weighted least squares, Jacobian rank, covariance. Readings are *soft*. |
| B. 2D sketch solving (free-form profile, dimensioned sketch) | Points, lines, arcs, circles with geometric and dimensional constraints | Coordinates, DOF, blame for redundant/conflicting constraints | A real sketch solver (hard constraints). Needed for arbitrary profiles and for constrained-sketch export. |
| C. Constraint-carrying export | Resolved model plus constraint intent | FreeCAD Sketcher sketch or SolveSpace file with real constraints | The target CAD's own solver does the work; we only emit constraints. |

Conclusion: job A is the planner's core and is small enough (tens of parameters) to implement directly. Jobs B and C benefit from existing solvers but are not MVP-critical.

## 2. Existing solvers inspected

| Candidate | Licence | Language | Last activity (verified) | DOF/redundancy diagnostics | Android path | Verdict |
|---|---|---|---|---|---|---|
| **libslvs** (SolveSpace) [S1] | GPLv3 (COPYING.txt) | C++ with bundled Eigen and mimalloc | commit 2026-11-23 | Total `dof`; on failure optional list of "failed" constraints (`calculateFaileds`, slow: header says about n times a solve); result codes OKAY / INCONSISTENT / DIDNT_CONVERGE / TOO_MANY_UNKNOWNS / REDUNDANT_OKAY. No per-parameter freedom in the C API. | No Android build in repo (CI targets are Emscripten JS and Python). PLAUSIBLE via NDK + JNI; none found online. | Reference and Linux test oracle; optional companion engine. Not a runtime dependency. |
| **planegcs** (FreeCAD) [S2] | LGPL-2.1-or-later (SPDX in source) | C++ (about 13k lines across the folder) | FreeCAD commit 2026-12-05 | `diagnose()` yields conflicting, redundant and partially redundant constraint tags, dependent-parameter groups, DoF; constraint tag 0 is "high priority" and excluded from conflict reports. Best diagnostics of the C++ options. | Extractable: depends on Eigen, boost graph and boost math headers, `Base/Console.h`, `FCConfig.h`. A standalone WASM port already exists (Salusoft89/planegcs, LGPL-2.0-or-later, v1.3.0, commit 2026-10-05 [S4]) and Python bindings exist [S9], which shows the FreeCAD coupling can be cut. | Best candidate if a real sketch solver is ever embedded; LGPL permits dynamic linking from an AGPL app. |
| **FreeCAD Sketcher** (planegcs plus SketchObject) [S2] | LGPL-2.1-or-later | C++/Python | 2026-12-05 | Python properties `DoF`, `ConflictingConstraints`, `RedundantConstraints`, `PartiallyRedundantConstraints`, `MalformedConstraints`; `solve()` returns 0, -1 (solver error), -2 (redundant), -3 (conflicting), -4 (over-constrained), -5 (malformed). Constraints can be created non-driving. | Not on Android. Linux companion only. | Target for constrained-sketch export (`CAD_INTEGRATION.md`); also a test oracle. |
| **ezpz** (KittyCAD/Zoo) [S3] | MIT | Rust (edition 2024), faer 0.24 linear algebra, indexmap, libm | commit 2026-11-20, v0.2.29 | `solve_analysis` returns the list of under-constrained variables via column-pivoted QR null space (VERIFIED `src/solver/find_dof.rs`). A search of non-test source found no redundancy or conflict report. Per-constraint weights since 0.2.26; text problem format and CLI; has a WASM crate. 2D only (points, lines, circles, arcs; distance, angle, tangent, midpoint, symmetric, equal length, ...). | Pure Rust plus faer, so an aarch64-linux-android build is PLAUSIBLE (not tried). | Good Linux test oracle (CLI and per-variable freedom). Credible runtime option only if the planner moves to a Rust core. |
| **laman** [S5] | MIT OR Apache-2.0 | Rust, Python bindings | commit 2026-11-18; crates.io shows created 2026-11-01, v0.4.0, 63 downloads | Stated goals: exact remaining DOF per entity, constraints to blame, independent re-checker, combinatorial rigidity count that returns `dof` and a `redundant` bar list (README example). | Pure Rust, PLAUSIBLE | Interesting design, five weeks old. Watch, do not depend. |
| arael-sketch-solver [S6] | MIT (0.6.2 metadata) | Rust | crates.io max 0.10.0, updated 2026-12-05 | Not inspected | Unknown | Not evaluated beyond metadata. |
| rust `slvs` crate [S8] | wraps SolveSpace (GPL) | Rust | last release 0.6.0, June 2023 (search snippet) | as libslvs | n/a | Stale; avoid. |
| ISOtope (CADmium) [S7] | **Elastic License 2.0** (LICENSE.md read) | Rust | commit 2025-03-10 | n/a | n/a | **Avoid**: not an open-source licence, incompatible with the project's principles. |
| `planegcs-rs` | n/a | n/a | n/a | n/a | n/a | I searched for a Rust port named `planegcs-rs` and found none (only the C++ port to WASM and Python bindings). "Not found". |
| OCCT [S10] | LGPL-2.1 plus Open CASCADE exception (VERIFIED) | C++ | commit 2026-11-11 | No DOF solver. Contains analytic 2D construction solvers (the `GccAna` package, VERIFIED file list) that return discrete solutions for tangent/through-point circle and line problems; not a constraint-graph analyser. | CMake has explicit ANDROID handling (VERIFIED `CMakeLists.txt`) and an official JNI sample exists [S11] | Geometry kernel, not a constraint engine. Relevant in `CAD_INTEGRATION.md`. |
| CadQuery solver [S12] | Apache-2.0 | Python on casadi | 2026-11-30 | Assembly constraints (Fixed, Point, Axis, PointInPlane, PointOnLine); not a sketch DOF analyser | none | Not applicable. |
| CGAL | GPL/LGPL by package (recalled) | C++ | not inspected | I found no parametric sketch constraint solver in it and did not inspect it | heavy | Not a fit; Boolean/mesh library only. |
| JS options: slvs.js (SolveSpace Emscripten build, `js/README.md`, VERIFIED present), planegcs WASM [S4] | GPLv3 / LGPL | C++ to WASM | as above | as libslvs / planegcs | WebView or JS engine on Android is possible but adds a runtime for no gain | Not recommended. |
| SymPy | BSD (recalled) | Python | not checked | symbolic Jacobians | Linux only | Dev-time derivation and test oracle only. |
| Eigen, Ceres, GTSAM | MPL-2.0 / BSD-class / BSD (recalled, **not verified this session**) | C++ | not checked | n/a | NDK builds exist for Eigen (bundled in SolveSpace); others not checked | Overkill for tens of parameters. GTSAM and Ceres matter for the fusion workstream (bundle adjustment), not here. |
| Kotlin/JVM numerics: EJML [S19], Hipparchus [S20], ojAlgo [S21], Commons Math | Apache-2.0 / Apache-2.0 / MIT / Apache-2.0 | Java | EJML 0.46.0 and ojAlgo 58.0.0 per READMEs (Maven Central's search index returned older numbers, 0.44.0 and 55.2.0 [S22], so do not trust it); Hipparchus 4.1 appears in README sample; Commons Math 3.6.1 is the last 3.x (legacy, superseded by Hipparchus in practice) | QR, SVD, LU, Cholesky, eigen; EJML and ojAlgo have rank-revealing options (not confirmed per class) | Pure Java, so Android-compatible in principle; none of the three READMEs mentions Android; ojAlgo's newest line needs Java 22 so the Java 11 line (57.7.0) would be the Android-safe choice | Optional helpers on the JVM; the planner itself should not depend on them if it targets Kotlin Multiplatform common code. |

Licence interaction with the AGPL app (not legal advice; for the licensing workstream): GPLv3 permits combining with AGPLv3 works (GPLv3 section 13, recalled from licence text, not re-read here), so libslvs is licence-compatible even if linked. LGPL libraries (planegcs, OCCT with its exception) can be dynamically linked. OpenSCAD, FreeCAD and Blender are only ever run as separate programs on the companion, so their licences do not propagate.

## 3. How the existing solvers report diagnostics (inspected)

SolveSpace [S1], `src/system.cpp`:

- `CalculateRank()` builds an Eigen `SparseQR` with COLAMD ordering and returns `solver.rank()`.
- `TestRank(dof, rank)` sets `*dof = mat.n - jacobianRank` and returns whether rank equals the number of equations (a comment says DOF is based on real rank so it stays valid with redundant constraints allowed).
- `FindWhichToRemoveToFixJacobian` identifies "bad" constraints by removing each constraint in turn (two passes, point-coincident last), re-evaluating the Jacobian and re-testing the rank; if the system becomes full-rank the removed constraint is reported. This costs one rank computation per constraint, bounded by a timeout, and is exactly why the library API warns that `calculateFaileds` is about n times slower.
- The solver scales the Jacobian because it mixes dimensionless quantities with lengths and areas.
- Global state: `lib.cpp` defines `static System SYS; Sketch SK = {};` so the library handles one system at a time; any JNI wrapper must serialise calls.
- The `.slvs` file writer is in `file.cpp` with a version string `"\261\262\263SolveSpaceREVa"` and a table-driven text format; libslvs itself does not write `.slvs`.

planegcs [S2]:

- `System::diagnose()` classifies constraints as conflicting, redundant or partially redundant and exposes dependent parameters and groups of dependent parameters. Constraints tagged 0 are treated as high priority and not reported. Partial redundancy means the constraint is redundant for some of its equations only.
- It includes `<future>` (threaded QR code paths exist; the WASM port lists multithreaded QR as not done) and uses a boost graph connected-components call to split the system into independent subsystems (DR-planning in the weakest sense).

ezpz [S3]:

- Freedom analysis is: dense Jacobian from the cached sparse structure, column-pivoted QR, relative tolerance on the diagonal of R to get rank, null-space basis by back-substitution, and a variable is "under-constrained" if the null-space basis has weight on it.
- The text and tests do not expose redundancy or conflicts; the Newton loop only has a comment about step size identifying convergence in the over-constrained case.

laman [S5] states exact per-entity DOF and blame as design goals and demonstrates a rigidity count that returns `dof = 0, redundant = [5]` for a square with both diagonals; the code was not audited.

## 4. Why a sketch solver is not enough for measurements

1. **Readings are noisy and over-determined on purpose.** Hard-constraint solvers treat dimensions as exact equations. Two caliper readings that are redundant but differ by 0.03 mm form an inconsistent system. SolveSpace and planegcs would call that redundant or conflicting; ezpz would converge to a least-squares compromise only if weights are used. A measurement engine must treat redundancy as desirable and conflict as a statistical statement.
2. **Redundancy meaning flips.** In CAD, a redundant dimension is a nuisance; in metrology, a redundant reading is a check that raises reliability. The planner wants a *count and location* of checks, not a warning.
3. **Covariance is required.** None of the inspected solvers returns parameter covariance. The planner needs it for information gain, sufficiency and uncertainty-aware export.
4. **Branch and sign choices.** Distance-only graphs have discrete ambiguities (mirror images) that Laman counting does not see. Templates with an object frame (axis-aligned, datum chosen) remove them; a free-form sketch solver needs initial guesses (all inspected solvers use them).
5. **Soft hard-constraints are possible.** ezpz has per-constraint weights; planegcs has tagged priorities; either could approximate weighted least squares but without covariance. This is not a path to the required output.

## 5. Proposed engine architecture

```mermaid
flowchart LR
    T[Template JSON] --> I[Instantiate: parameters, assumptions, techniques]
    R[Readings + sigma + provenance] --> E[Estimator: weighted NLS with Huber, LM]
    P[Visual priors] --> E
    I --> E
    E --> A[Analyzer: rank, null space, determinacy, redundancy, chi-square]
    A --> D[Diagnostics: status, blame, check groups]
    E --> X[theta_hat + covariance]
    X --> O[ModelIR for export]
    D --> PL[Planner ranking]
    S[SketchSolver port] -. optional .-> E
```

Components (Kotlin common code, no Android dependency):

1. **Expression kernel**: AST plus dual-number forward AD. Used for `h_k(θ)` and for geometry expressions.
2. **Dense linear-algebra kernel**: Householder QR with column pivoting, symmetric eigen or SVD (one-sided Jacobi is enough at this size), Cholesky, rank decisions with scaled columns. Roughly 500 lines. To be verified against NumPy and EJML.
3. **Estimator**: parameters θ, residuals `(y_k − h_k(θ))/σ_k`, prior residuals `(θ_i − μ_i)/σ_i`, assumptions applied by *re-parametrisation* (a shared parameter replaces equal ones), not as extra equations, so assumptions never create rank problems. Levenberg-Marquardt on the normal equations, Huber IRLS for robustness, covariance `(JᵀWJ + F0)⁻¹`. Calibration parameters (caliper zero offset, scale, inside-jaw bias) can be added as shared parameters with their own priors once calibration data exist (WS calibration); this is the principled place to carry systematic error.
4. **Analyzer**: rank, null space, per-parameter determinacy, redundancy numbers, χ², dependent-row explanation (§6).
5. **Sketch port** (optional): `interface SketchSolver { solve(sketch2d): SketchResult }` with adapters for libslvs, planegcs, ezpz or the FreeCAD Sketcher on the Linux companion. Used for free-form profiles, for constrained export and as an oracle.

## 6. DOF analysis, redundancy and conflict identification

**Numeric (primary).** Stack rows of readings and assumption rows into `J`. Scale columns by prior σ so units do not distort the tolerance. Column-pivoted QR (or SVD) gives rank `r`; DOF `= n − r`; null-space basis `N`; parameter `i` is determined iff `‖N[i,:]‖² < τ`. At least two tolerances are needed (rank and determinacy) and should be tested on non-generic points.

**Generic versus specific rank.** Evaluating `J` at the current estimate can lose rank accidentally (a zero offset, collinear holes). Evaluate also at a randomly perturbed point; if ranks differ, report "non-generic configuration" rather than a wrong DOF. Laman's count is a generic statement of the same kind.

**Structural (secondary, for explanation and regression tests).** The bipartite graph readings-by-parameters supports a Dulmage-Mendelsohn style decomposition (maximum matching, then under-determined, well-determined and over-determined blocks; classical result, recalled, not re-derived here) and connected components. It is cheap, explains "this group of readings is over-determined, that parameter group is free", and mirrors the use of connected components in planegcs. Numeric cancellations (a reading `sx − d` and another `sx + d`) can make structure over-report, so numeric rank remains authoritative.

```mermaid
flowchart LR
    subgraph readings
      rL[L] --- L
      rW[W] --- W
      rT[T] --- T
      rd[d] --- d
      rex[edge lig x] --- ex
      rex --- d
      rsx[pitch lig x] --- sx
      rsx --- d
      rey[edge lig y] --- ey
      rey --- d
      rsy[pitch lig y] --- sy
      rsy --- d
      rchk[opposite lig x - check] --- L
      rchk --- ex
      rchk --- sx
      rchk --- d
    end
```

Eight readings cover eight parameters; the check `rchk` has no parameter of its own, so it is the over-determined part.

**Redundant versus conflicting.** Dependent rows are found as the trailing pivots of a QR on `Jᵀ`. Each dependent row is expressed as a combination of independent rows by least squares; the non-zero coefficients identify the *check group* ("reading 9 is explained by readings 1, 5, 7, 8"). This avoids SolveSpace's one-rank-test-per-constraint cost (VERIFIED approach in §3) and is richer than a flag. Consistency is then a residual question: if the standardised residual of the check is within bounds the redundancy is a passed check; if not, the group is conflicting. "Partially redundant" (FreeCAD) corresponds to a dependent row involving only a subset of parameters; the same coefficient vector shows that.

**Reliability measures.** Redundancy numbers `r_i` and minimal detectable biases (see `MEASUREMENT_PLANNER.md` §6.2) tell which readings are uncheckable. A model where any reading has `r_i ≈ 0` is flagged "unchecked critical reading".

## 7. Uncertainty handling

- Covariance from the weighted normal matrix; first-order propagation to any derived dimension `g(θ)`: `Var(g) = ∇g Σ ∇gᵀ`. Valid when the model is close to linear over the uncertainty region; most caliper techniques are linear in the template parameters, diagonals and bolt-circle chords are not.
- For nonlinear outputs, a Monte Carlo propagation in the spirit of GUM Supplement 1 is PLAUSIBLE on a phone at these sizes (a few thousand draws of a small model); not tested.
- Distinguish: resolution (display step), accuracy (spec), repeatability (observed scatter), technique bias (jaw geometry, inside-jaw edge radius, alignment) and model error (real part not matching the template). Only the first three have simple numbers; technique bias and model error are why the redundant readings matter. Resolution uncertainty uses the uniform-distribution rule (`step/(2√3)`), recalled from the GUM [S43].
- Provenance is preserved by keeping the original readings immutable and storing the fit separately as a derived record with the settings used.

## 8. Libraries to avoid or defer

- Do not embed libslvs or planegcs for the MVP. Reasons: noisy-reading semantics (§4), no covariance, JNI and native packaging cost, 16 KB page-size alignment for any bundled `.so` (Android guidance says NDK r28+ aligns by default and apps with native code targeting Android 15+ must support it; the stated enforcement date differs between Google pages [S37]).
- Do not use ISOtope (licence).
- Revisit when free-form profiles are required (Phase 4 and later). At that point planegcs (via extraction, LGPL) or ezpz (via a Rust core, MIT) are the candidates; run a spike behind the `SketchSolver` port.

## 9. Experiment 11 (brief §20): reconstruct a rectangular mounting plate with holes from physical readings

- **Hypothesis:** the planner plus estimator can recover the eight-parameter plate of `MEASUREMENT_PLANNER.md` §9 from ordinary caliper readings, within the stated uncertainty, and export an editable model.
- **Hardware and software:** a plate with known dimensions (printed on the Snapmaker U1 and a machined aluminium plate, both independently measured with a micrometer or on a surface plate), a Bluetooth caliper (WS-B), the planner module, the estimator, `CAD_INTEGRATION.md` exporters. Phase 1: replay logged readings (no phone). Phase 2: live capture on the Pixel.
- **Implementation:** run the planner, follow its order, record readings, fit, compare with reference values, export `.scad` and CadQuery/build123d, build and compare volume and bounding box.
- **Success criteria:** every parameter within 2 posterior σ of the reference for at least 95% of repeated trials (30 trials, at least 3 operators); total readings at most n + 4; exported model volume within 0.1% and bounding box within 0.05 mm of the analytic plate; one deliberately wrong reading detected whenever its error exceeds the minimal detectable bias.
- **Limitations:** reference accuracy limits what can be claimed; printed parts have their own form errors; no scan data.
- **Complexity:** medium. Dependencies: Experiments 1-2 (instrument), 9, 10, 12.
- **Go/no-go:** go if criteria hold on the machined plate; if the printed plate shows systematic offsets, investigate technique bias before a no-go.

## Implementation notes (`:core:numerics`)

Deviations from section 5 as built (DEMONSTRATED by unit tests in `core/numerics`, not yet validated on real Jacobians):

- **No normal equations anywhere.** LM steps solve the augmented least-squares problem `[J; sqrt(lambda) D] dx = [-r; 0]` by SVD, and covariance is `V diag(1/s^2) V^T` from singular values of the (equilibrated) whitened Jacobian, not `(J^T J)^-1` or `(J^T W J + F0)^-1`. Prior information enters as ordinary whitened rows.
- **Rank tolerance.** Single relative tolerance `DEFAULT_RANK_TOLERANCE = 1e-10` (HYPOTHESIS; against the largest pivot or singular value, after column equilibration by Euclidean column norm). Hilbert-6 (cond 1.5e7) is full rank, Hilbert-12 is not. To be tuned in Experiments 9 and 10. The determinacy tolerance (null-space weight per parameter) is left to the Analyzer; the kernel only returns an orthonormal null-space basis.
- **Rank-deficient solves** return the minimum-norm solution (SVD); the QR "basic" solution is also available. Covariance is then a pseudo-inverse over the identifiable subspace and must be read together with `rank`.
- **Redundancy** uses hat-matrix leverage from the SVD plus a per-row leave-one-out rank (one pivoted QR per row), rather than the trailing-pivot QR of `J^T` in section 6; the dependent-row coefficient vector is not implemented yet.
- Huber IRLS and the generic-versus-specific rank re-check at a perturbed point are not in the kernel; they belong to the estimator layer.

## Recommendations

1. Build a purpose-built estimator and analyser (weighted least squares, Jacobian rank, covariance, redundancy numbers) in Kotlin common code; do not adopt a sketch solver as the planner core.
2. Keep an optional `SketchSolver` port and treat libslvs, planegcs, FreeCAD Sketcher and ezpz as Linux test oracles and future embedded candidates.
3. Prefer planegcs (extraction, LGPL) or ezpz (Rust, MIT) if a runtime solver becomes necessary; avoid the rust `slvs` crate and ISOtope.
4. Implement assumptions as re-parametrisation, not extra constraints.
5. Report dependent-row explanations (check groups) instead of only flags.
6. Carry caliper systematic errors as shared calibration parameters once calibration data exist.
7. Run a 2-day extraction spike for planegcs outside the MVP to measure effort (boost headers, `Base/Console`), and an NDK smoke build of libslvs, so the later decision rests on facts.

## Open questions / unverified

- Whether libslvs and planegcs build cleanly with the Android NDK and run correctly under GrapheneOS (not tried; no existing Android bindings found).
- Licences of Eigen, Ceres, GTSAM and SymPy were recalled, not read.
- Whether ezpz and laman diagnostics suffice as oracles without modification (laman code not audited).
- Dulmage-Mendelsohn and reliability theory statements are textbook recall; no source opened.
- Hipparchus optimizer inventory and EJML pivoted QR availability not confirmed.
- Behaviour of the dual-number AD and the rank tolerance under mixed units (to be tested in Experiments 9 and 10).
- Whether to model hole near/far wall contact bias explicitly (WS-B/WS-validation data needed).
