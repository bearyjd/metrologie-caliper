# ADR-0004: Own weighted-least-squares estimator in Kotlin Multiplatform

Date: 2026-12-06. Related: ADR-0001, ADR-0008, [ARCHITECTURE.md](../ARCHITECTURE.md) §4-5, [DATA_MODEL.md](../DATA_MODEL.md) §8.

## Status

Proposed.

## Context

The brief asks to evaluate existing constraint solvers before proposing a custom implementation (§9, §15) and to investigate sharing planning components between Android and Linux (§17).

Evidence:

- Sketch solvers treat dimensions as exact equations, flag noisy redundancy as conflict, and return no covariance. The planner needs a weighted estimator with covariance, determinacy per parameter, redundancy numbers and chi-square (CONSTRAINT_ENGINE §4; MEASUREMENT_PLANNER §1).
- SolveSpace's `dof` is `n - rank(Jacobian)` with Eigen SparseQR and redundancy blame by per-constraint rank test; ezpz uses column-pivoted QR per variable; planegcs has the richest diagnostics but is entangled with FreeCAD base and boost (VERIFIED by source reading, CONSTRAINT_ENGINE §2-3).
- Licences: libslvs is GPLv3 with global static state and no Android build (forces the planner library to AGPL); planegcs LGPL-2.1+; ezpz MIT (Rust, 2D only); laman is five weeks old; ISOtope is Elastic License 2.0 (avoid) (CONSTRAINT_ENGINE §2; LICENSING_AND_PRIVACY §5.2).
- The identifiability machinery needs only a small dense linear-algebra kernel (QR with column pivoting, SVD or symmetric eigen, Cholesky; about 500 lines) at n up to about 100; a replan was estimated at milliseconds, unmeasured (MEASUREMENT_PLANNER §12).
- Kotlin is preferred for application logic and native code must be justified (brief §17); a Rust core via UniFFI adds NDK, UniFFI churn and 16 KB alignment work (MEASUREMENT_PLANNER §12).
- The only Linux consumer of the planner named in the evidence is a JVM jar run as a subprocess; the companion is Python and consumes plan JSON (LINUX_COMPANION §11).

## Decision

1. Implement the template DSL, expression kernel with forward-mode AD, the estimator (weighted NLS with Levenberg-Marquardt and Huber), the analyzer (rank, null space, per-parameter determinacy, redundancy numbers, chi-square) and the staged planner in pure Kotlin Multiplatform `commonMain` modules (`:core:numerics`, `:engine:constraints`, `:engine:planner`) with no Android and no `java.*` dependency.
2. Ship only the `jvm` target at first (it serves Android and any Linux JVM tool); add other targets only for a concrete consumer. The `commonMain` discipline is kept regardless so a Rust port or a Native target stays possible.
3. libslvs, ezpz, planegcs and NumPy are Linux **test oracles** (`oracles/`), not runtime dependencies. An optional `SketchSolver` port can wrap a solver on the companion for free-form profiles and constrained-sketch export.
4. Assumptions are applied by re-parametrisation, not extra equations; rank uses columns scaled by prior sigma; a perturbed-point rank check flags non-generic configurations.
5. Licence: because no GPL solver is linked, the engine modules are candidates for MPL-2.0 (ADR-0008).

## Consequences

Positive: one language across app and tests; no JNI, no 16 KB alignment burden for the planner; the estimator exposes exactly the outputs the product needs (covariance, determinacy, redundancy); runs in JVM unit tests with no device; can be published as a reusable library.

Negative: we own numerical robustness (rank tolerance, mixed units) that mature libraries would give; a numerics bug here would silently mis-classify the model status, which is the product's central claim. Mitigation: oracle tests, property tests, and the Exp 10 rule that any false "determined" is a no-go.

Neutral: free-form sketch modelling (arbitrary 2D profiles) is not covered; it would use a solver behind the port.

## What would reverse this decision

- Experiment 9 criterion (b): rank and DOF disagree with NumPy/libslvs/ezpz on any generic case without a resolvable tolerance-tuning explanation, or criterion (d): replan latency at n up to 30 above 50 ms on the Pixel. Then move the core to Rust with UniFFI behind the same data-in/data-out interface (requires a new ADR, a 16 KB alignment check, and the NDK toolchain).
- Experiment 10: any false "VERIFIED" or "DETERMINED" on an under-constrained set that tolerance changes cannot fix.
- Free-form sketch mode becomes an MVP requirement: adopt planegcs (LGPL, dynamic) or ezpz (MIT) behind the `SketchSolver` port.
- A companion-only planner becomes necessary (server-side replanning), at which point a JVM subprocess or a Native target is justified.
