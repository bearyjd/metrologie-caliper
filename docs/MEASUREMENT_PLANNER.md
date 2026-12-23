# Measurement planner (WS-E)

Status: Phase 0 research and design proposal. Nothing here was implemented or executed; worked-example numbers are hand-computed with placeholder instrument uncertainties (marked as such). Evidence labels: VERIFIED (I read the source), DEMONSTRATED (others' working implementation), PLAUSIBLE (reasoned, untested), HYPOTHESIS, FUTURE. Source numbers `[S#]` refer to `docs/sources/WS-E.md`.

Companion docs: `CONSTRAINT_ENGINE.md` (solver survey, diagnostics, estimator) and `CAD_INTEGRATION.md` (export).

## 1. Summary of the approach

The brief frames the planner as "constraint graph + degrees of freedom". After inspecting the existing solvers [S1-S5] my conclusion is that the planner is better framed as an **identifiability and experiment-design problem on a parametric template**:

- A template has parameters θ (L, W, T, hole diameter, pitch, offsets, ...).
- Every candidate caliper reading is a scalar function `h_k(θ)` (for example "outside-jaw ligament between hole edge and plate edge" = `ex - d/2`).
- The Jacobian `J = ∂h/∂θ` of the readings taken so far tells us rank (what is determined), null space (what is still free), redundancy (what is already checked) and, with weights, covariance (how well).
- The next-best reading is chosen by predicted information gain per unit effort, with an interpretability and ergonomics adjustment.

This is exactly the machinery that SolveSpace uses for its `dof` figure (VERIFIED: `dof = mat.n - jacobianRank`, rank by Eigen SparseQR, `src/system.cpp` [S1]) and that ezpz uses for per-variable freedom (VERIFIED: column-pivoted QR null space, `src/solver/find_dof.rs` [S3]). The difference is that sketch solvers treat dimensions as exact equations. Noisy caliper readings are not exact, so the planner needs a weighted least-squares estimator with covariance, not a hard-constraint solver (see `CONSTRAINT_ENGINE.md` §4).

A generic constraint solver is therefore not a dependency of the planner. It is useful in three secondary roles: free-form 2D profile mode, export of constrained sketches, and a test oracle.

## 2. Literature positioning

| Topic | What it gives us | Status |
|---|---|---|
| Laman's theorem (1970) and the pebble game (Jacobs and Hendrickson 1997 [S25]) | Combinatorial test for generic rigidity of 2D point-distance graphs: `m = 2n - 3` with `m' <= 2n' - 3` on every subgraph. Useful when the "measurement graph" is distances between points (for example triangulating hole centres). | Bibliographic only; theorem recalled, paper not opened. Counts only continuous DOF, not discrete flips (mirror ambiguity). It does not extend to 3D with the same count. |
| Hoffmann, Lomonosov and Sitharam, decomposition-recombination (DR) planning [S23, S24]; Fudos and Hoffmann graph-constructive solving [S26] | Decompose a large constraint system into small solvable clusters, report well/over/under-constrained. Matters for large sketches and for explaining *where* a model is under-constrained. | Not opened. At our scale (n below about 60) a global numeric rank is cheaper and exact; DR concepts are used only for explanation and for the free-form mode. |
| Light 1980 [S27], Todd patent 1990 [S28] | Early dimension-sufficiency analysis: graph reduction tells whether a dimensioned sketch is under/over-dimensioned and which dimensions are redundant. | Not opened (snippets). Confirms the "is this drawing fully dimensioned" question is old and has a graph form. |
| Optimal experimental design (D-, A-, c-optimality; Fisher information) | Chooses the next experiment that maximises information about the parameters. Under a linear-Gaussian model, the information gain of one more reading is closed form (§6.2). | Standard theory, recalled; not cited to a specific paper. |
| Geodetic reliability theory (Baarda; redundancy numbers; minimal detectable bias) | Quantifies which readings are checked by others and the smallest gross error detectable. | Recalled, not opened. |
| Next-best-view and view planning (Zeng et al. 2020 [S29]) | Greedy information-gain selection of sensor poses. Same structure as our next-best-measurement, with measurements instead of views. | Abstract only. |
| CMM inspection planning (Spitz, Spyridi, Requicha [S30]) | Accessibility analysis: can the probe reach the feature from some direction. Analogue here: can the caliper jaws reach the contact surfaces (§8). | Abstract only. |
| Constrained fitting in reverse engineering (Benko et al. [S31]) | Fitting with geometric constraints and resolving conflicts between them. Relevant to fusion (WS-7) rather than planning. | Abstract only. |
| ASME Y14.5, chain/baseline/ordinate dimensioning, datum reference frames | Vocabulary and the widely taught principle that chain dimensioning accumulates error while baseline (datum-referenced) dimensioning does not. | The standard is paywalled and I did not read it. I use it at the level of principle only; the planner makes no GD&T conformance claim. |

I did not find a published system that plans caliper readings for parametric reverse engineering of simple parts (this was not an exhaustive prior-art search; WS-A owns that). The ingredients are all standard; the novelty is the combination.

## 3. Template DSL

### 3.1 Design

A template is data (JSON, serialised with kotlinx.serialization), not code, so that users and the community can add templates and so the Linux companion can load identical files. It declares:

1. **Parameters** with unit, kind, visual prior (mean/σ), bounds, and a group name.
2. **Assumptions**: named, toggleable equalities or symmetries that reduce the free parameter count (equal diameters, regular pattern, centred pattern, right angle). Each assumption is a hypothesis; it carries an *assumption test* (a redundant reading that would falsify it). Relaxing an assumption adds parameters and the planner simply replans.
3. **Datums**: object-frame origin and axes, chosen by rule (largest planar face, then longest edge perpendicular to it, then a third) and confirmed by the user. Datum choice also breaks symmetry (which hole is "hole 1").
4. **Features** with parameter expressions.
5. **Candidate techniques**: reading recipes, each with an expression `h(θ)` over parameters, jaw mode, contact-surface requirements, applicability conditions (minimum hole size for inside jaws, range limit) and a default uncertainty model.
6. **Geometry program**: a small build sequence (extrude profile, hole, pocket, slot, revolve profile, chamfer, fillet) that the export backends interpret (`CAD_INTEGRATION.md` §6).

Expressions: constants, parameters, `+ - * /`, `sqrt`, `sin`, `cos`, `atan2`, loops over pattern indices expanded at instantiation. Jacobians are obtained by forward-mode automatic differentiation with dual numbers (about 100 lines, no dependency). PLAUSIBLE.

### 3.2 Example (design proposal, not a validated schema)

The form that is built is JSON, described by `schemas/template.schema.json` ([ADR-0021](adr/0021-template-json.md)). The example below is the earlier sketch.

```yaml
template: plate_rect_holes_2x2
version: 1
params:
  L:  {unit: mm, prior: [60, 2.0],  group: stock}
  W:  {unit: mm, prior: [40, 2.0],  group: stock}
  T:  {unit: mm, prior: [4, 0.5],   group: stock}
  d:  {unit: mm, prior: [5, 0.5],   group: holes}
  sx: {unit: mm, prior: [40, 2.0],  group: pattern}   # hole pitch along L
  sy: {unit: mm, prior: [20, 2.0],  group: pattern}   # hole pitch along W
  ex: {unit: mm, prior: [10, 2.0],  group: pattern}   # datum edge B to first hole column centre
  ey: {unit: mm, prior: [10, 2.0],  group: pattern}   # datum edge C to first hole row centre
assumptions:
  equal_diameter:  {on: true, test: [d_of_hole_2]}
  regular_grid:    {on: true, test: [sx_row2, sy_col2]}
  axis_aligned:    {on: true, test: [angle_gauge_edge_to_pattern]}
datums: {A: largest_face, B: longest_edge_perp_A, C: perp_AB}
holes: {pattern: grid, nx: 2, ny: 2, centre0: [ex, ey], pitch: [sx, sy], dia: d, through: true}
techniques:
  - {id: len_L,   h: "L",                      jaws: outside}
  - {id: dia,     h: "d",                      jaws: inside, min_feature: "jaw_tip_width"}
  - {id: lig_exN, h: "ex - d/2",               jaws: outside, contact: [edge_B, hole1_near_wall]}
  - {id: lig_exR, h: "L - ex - sx - d/2",      jaws: outside, contact: [edge_B_opposite, hole2_near_wall]}
  - {id: lig_sx,  h: "sx - d",                 jaws: outside, contact: [hole1_wall, hole2_wall]}
  - {id: span_sx, h: "sx + d",                 jaws: inside,  contact: [hole1_far_wall, hole2_far_wall]}
  # ... same pattern for W, sy, ey and the other edge
```

Templates planned for the MVP set (§4 of the brief, §22): block, rectangular plate with holes, cylinder and stepped shaft (with optional bore), flanged part (hub, flange, bolt circle), L-bracket, slot. Typical continuous parameter counts: block 3; cylinder 2; hollow cylinder 3; stepped shaft with k steps 2k; plate with 2x2 holes under the regular-grid assumption 8 (3 stock + d + sx, sy, ex, ey); same plate with no assumptions 3 + 3 per hole (15 for four holes); flanged part about 8 plus bolt count N (discrete); L-bracket about 7 plus holes; slot about 5. These counts are my own enumeration, not measured.

### 3.3 Discrete choices

Hole count, pattern type and through/blind are discrete. They select the template instance and the parameter vector; they are not estimated by least squares. They come from the user or, later, the recogniser (WS-D), and every discrete choice that was inferred rather than confirmed is shown as an *assumption* in the UI.

## 4. Planner state and classification of values

Each parameter and each derived dimension carries one of four provenance classes, matching §3 of the brief:

| Class | Meaning | How the planner decides |
|---|---|---|
| ESTIMATED (visual) | Only the visual prior supports it | Null-space projector of the measurement-only Jacobian is non-zero for this parameter |
| MEASURED | A reading directly equals this parameter | A technique whose Jacobian row is a unit vector on this parameter has been captured and confirmed |
| INFERRED | Determined by several readings, none of which is the parameter itself | Projector is zero (determined), posterior σ from readings only is finite, no direct reading |
| ASSUMED | Fixed or tied by a user-accepted assumption | Parameter eliminated or equated by an active assumption |

Important design rule: **rank and "determined" are computed from readings plus assumptions only, never from the visual prior.** The prior is used only to condition the estimator and the information-gain numbers. If the prior counted, a good-looking visual estimate would let the planner declare the model constrained, which contradicts the principle that visual estimates are not measurements. PLAUSIBLE (design rule).

Model status shown to the user:

| Status | Condition |
|---|---|
| UNDER-CONSTRAINED | DOF > 0 (some parameter rests on the visual prior) |
| DETERMINED, UNVERIFIED | DOF = 0, redundancy 0: exactly enough readings, no checks |
| VERIFIED | DOF = 0, every active assumption group has at least one passed test, every captured reading has redundancy number above a threshold (or the user waived it), a wrong reading is likely enough to be flagged (ADR-0022), all target outputs meet the accuracy class (§7) |
| INCONSISTENT | Residual test fails (§6.4) |

## 5. Planned measurement record

The brief (§9) lists the required fields. Proposed Kotlin shape (design proposal; field names are not final and should be reconciled with `DATA_MODEL.md`):

```kotlin
data class PlannedMeasurement(
  val id: PlanItemId,                 // stable across replans: hash(template, feature, technique, target refs)
  val featureId: FeatureId,           // e.g. "hole[0,0]", "stock"
  val role: Role,                     // REQUIRED, REFINEMENT, CHECK, ASSUMPTION_TEST
  val type: MeasurementType,          // OUTSIDE_LENGTH, INSIDE_DIAMETER, LIGAMENT, SPAN, DEPTH, ANGLE ...
  val technique: TechniqueRef,        // template technique id (jaw mode, contact surfaces)
  val geometry: ContactGeometry,      // endpoints / reference surfaces in the object frame, with uncertainty
  val model: Functional,              // h(theta) expression and current Jacobian row
  val instrument: InstrumentRec,      // kind, jaw mode, range needed, minimum feature size, why
  val estimated: Quantity?,           // h(theta_hat) with predicted sigma (what the model expects to read)
  val actual: MeasurementId?,         // link to the stored Measurement (raw data, provenance)
  val expectedSigma: Uncertainty,     // reading model: resolution, accuracy, technique bias
  val dependencies: List<Dependency>, // HARD (needed to interpret) or SOFT (improves)
  val priority: Double,               // final ranking score
  val score: ScoreBreakdown,          // rankGain, infoGain, goalGain, interpretability, cost, redundancyNumber
  val status: Status,                 // PENDING, ACTIVE, CAPTURED, CONFIRMED, WAIVED, SUPERSEDED, CONFLICT
  val instructions: Instructions,     // text, voice script, overlay hints
  val capture: CaptureHint,           // BUTTON, AUTO_STABLE, VOICE, MANUAL
  val alternatives: List<AlternativeStrategy>
)
data class AlternativeStrategy(val id: String, val label: String, val items: List<TechniqueRef>,
                               val resultingSigma: Map<TargetRef, Double>, val cost: Double, val preferWhen: String)
```

Relation to measurement provenance: `PlannedMeasurement` is a plan item; the captured reading is a `Measurement` in the project data model with raw data and instrument identity. The plan item only references it. A reading captured outside the plan (free capture) can be assigned to any technique after the fact; the estimator treats it identically.

Status transitions:

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> ACTIVE: ranked first / user selects
    ACTIVE --> CAPTURED: instrument reading arrives
    CAPTURED --> CONFIRMED: user confirms or auto-stable accepted
    CAPTURED --> ACTIVE: user rejects (retake)
    CONFIRMED --> CONFLICT: residual test flags it
    CONFLICT --> ACTIVE: retake requested
    CONFLICT --> WAIVED: user overrides with reason
    PENDING --> WAIVED: user skips
    PENDING --> SUPERSEDED: no longer informative after replan
    CONFIRMED --> [*]
```

## 6. Algorithm

### 6.1 Replanning loop

```mermaid
flowchart TD
    A[New reading or user edit] --> B[Associate reading with technique and feature]
    B --> C[Weighted nonlinear least squares: theta_hat, covariance]
    C --> D[Rank / null space / per-parameter determinacy]
    C --> E[Residuals: chi-square, normalised residuals, redundancy numbers]
    D --> F[Classify parameters: estimated / measured / inferred / assumed]
    E --> G{Consistent?}
    G -- no --> H[Flag suspects, propose disambiguating retake]
    G -- yes --> I[Generate candidates for open features]
    F --> I
    I --> J[Score: rank gain, info gain, goal gain, interpretability, cost]
    J --> K[Order with hysteresis, build dependency DAG, alternatives]
    K --> L[Update viewfinder: next measurement, status, DOF]
    H --> L
    L --> A
```

### 6.2 Quantities

Let `θ̂` be the current estimate, `J_S` the Jacobian of captured readings `S`, `W = diag(1/σ_i²)`, prior information `F0 = Σ0⁻¹` (diagonal from the visual priors).

- **Identifiability (strict):** `rank(J_S ⊕ assumption rows)` using column-pivoted QR or SVD with columns scaled by prior σ (so metres, millimetres and radians do not distort the tolerance; SolveSpace has a comment about this unit mixing in its solver, `src/system.cpp` near line 304 [S1]). DOF = n − rank. A parameter `i` is determined iff the diagonal of the null-space projector is below tolerance (`N[i,:]` ≈ 0). This is the same idea as ezpz's per-variable `underconstrained()` list (VERIFIED [S3]).
- **Posterior covariance (with prior):** `Σ = (J_Sᵀ W J_S + F0)⁻¹`. Measurement-only covariance (pseudo-inverse) is reported separately for determined parameters.
- **Rank gain of candidate c:** norm of the row `J_c` after projecting out the row space of `J_S`; above ε means the reading adds an independent equation, below ε means it would be a check.
- **Information gain (D-optimal, closed form):** for one extra reading with row `a` and variance `σ_c²`, `ΔlogDet(F) = ln(1 + a Σ aᵀ / σ_c²)` by the matrix determinant lemma. In entropy terms the gain is `½ ln(1 + aΣaᵀ/σ_c²)` nats. For a linear-Gaussian model this equals the mutual information between the parameters and the reading, which is submodular for conditionally independent readings, so a greedy order is near-optimal (result recalled from the sensor-placement literature; not re-verified here).
- **Goal-directed gain (c-optimal):** for a target output `g(θ)` (for example hole spacing, which must meet an accuracy class) with gradient `∇g`, one more reading reduces its variance by `(∇g Σ aᵀ)² / (σ_c² + aΣaᵀ)` (Sherman-Morrison). Sum over targets with weights.
- **Redundancy number:** `r_i = 1 − h_ii`, with `h_ii` the diagonal of the weighted hat matrix. `r_i = 0`: reading `i` is critical (nothing checks it). Total redundancy ν = m − rank. The minimal detectable gross error of reading `i` is about `λ σ_i / √r_i` with λ near 4 for typical power and significance settings (geodetic reliability theory, recalled, not verified in this session).
- **Consistency:** `χ² = rᵀ W r` on ν degrees of freedom, plus normalised residuals for per-reading flags. Robust loss (Huber) in the fit; hard rejection only by user decision.

For nonlinear techniques (diagonals, chords on a bolt circle) the rows depend on `θ̂`; the planner recomputes `J` at the current estimate and, as a guard against non-generic rank loss, also at a randomly perturbed point. If the two ranks disagree it flags a non-generic configuration (for example an offset that is exactly zero).

### 6.3 Ranking: why information gain alone is not enough

Computed by hand for the plate in §9 with priors L, W, sx, sy, ex, ey σ0 = 2 mm, T, d σ0 = 0.5 mm and placeholder reading σ: outside 0.03, ligament 0.04, inside 0.05 mm, the first-reading gains are:

| Candidate (initial state) | Gain (nats) |
|---|---|
| right-hand ligament `L − ex − sx − d/2` | 4.46 |
| L | 4.20 |
| W | 4.20 |
| pitch ligament `sx − d` | 3.94 |
| edge ligament `ex − d/2` | 3.92 |
| T | 2.82 |
| d (inside jaws) | 2.31 |

A pure D-optimal greedy would therefore start with the right-hand ligament because it involves four uncertain parameters, which is the worst first reading for the user: it cannot be interpreted until others are known and it gives no early sanity check. Hence the proposed score:

```
score = (rankGainFlag * w_r + infoGain + goalGain)
        * interpretability(c)          # penalises rows with many still-undetermined parameters
        / (cost_time + cost_switch + cost_handling + cost_risk)
```

Stages emerge naturally: (1) rank-increasing single-parameter readings (stock dimensions) which also establish the datum frame; (2) coupled readings whose other parameters are now determined; (3) redundant checks and assumption tests; (4) optional refinement; (5) up to three extra checks where a wrong reading would otherwise be too likely to go unnoticed ([ADR-0022](adr/0022-extra-checks-and-weaker-check-warning.md); stage 6 in the code, which splits (3) in two). The same final set is obtained in any order (the final information matrix depends only on the set), so ordering changes early feedback, error detection and effort, not the end accuracy. This is a design claim; Experiment 9 should test that the staged order is easier to follow than raw D-optimal order.

Effort terms (all PLAUSIBLE placeholders to calibrate in user testing): `cost_time` per reading; `cost_switch` for changing jaw mode or instrument; `cost_handling` for re-orienting the object or re-aiming the phone; `cost_risk` for techniques with high operator-dependence (inside jaws on small holes). Hysteresis: the current "next" item is kept unless a competitor beats it by a set margin or the user asks for a different one, so the viewfinder highlight does not jump after each reading.

### 6.4 Conflicts and what to ask for

When the χ² or a normalised residual fails, the planner (a) lists readings whose removal restores consistency (leave-one-out, cheap at this size), (b) ranks them by normalised residual and low redundancy number, and (c) proposes a **disambiguating reading**: the candidate that is sensitive to the suspect parameter but not to the others. It never silently drops a reading. Template misfit (the real part violates an assumption, for example holes are not on a regular grid) looks the same as a bad reading; the assumption tests are what distinguish the two: if a test for assumption A fails while the independent stock readings are consistent, the proposal is to relax A, not to retake.

### 6.5 Strategies and alternatives

Alternatives are other technique subsets whose row space covers the same target. For a target `g` the planner enumerates small subsets (size up to 3) of candidates with `e_g` (or `∇g`) in their span, computes resulting σ and cost, and lists the best two or three. Hand-derived examples:

| Target | Strategy A | Strategy B | Notes |
|---|---|---|---|
| Hole pitch `sx` | ligament (`sx − d`) plus separately measured `d`: `σ_sx² = σ_lig² + σ_d²` | ligament plus far-wall span (`sx + d`): `sx = (lig + span)/2`, `σ_sx² = (σ_lig² + σ_span²)/4`, `d = (span − lig)/2` | With σ_lig 0.04, σ_d 0.05, σ_span 0.05 (placeholders): A gives 0.064 mm, B gives 0.032 mm and also yields `d` at 0.032 mm without a diameter reading. Hand-computed. |
| Hole position from the datum edge | near-wall ligament plus `d/2` (outside jaws) | edge to a gauge pin of known diameter pressed in the hole: `ex = reading − d_pin/2`; the pin's far surface is reachable by the movable jaw | Replaces a noisy inside-jaw `d` by a known pin diameter. PLAUSIBLE machinist technique, not verified in a source here. |
| Hole position from far datum | wall-to-edge on the other side | same | Gives centring check |
| Chain vs baseline on a stepped shaft | chain: each step length read; positions accumulate variance | baseline: cumulative positions from one end face; step lengths are differences | If the functional dimensions are step lengths chain is better; if positions from a shoulder matter baseline is better. The planner computes it from the Jacobian instead of applying a rule. |

Caliper contact geometry matters: outside jaws can only touch surfaces whose outward normals point away from each other along the jaw axis. A hole's near wall (relative to a plate edge) is reachable by outside jaws; the hole's far wall is not (the far wall needs inside jaws or a pin). The template encodes this as contact-surface compatibility, which is how infeasible candidates are filtered. VERIFIED by reasoning about the jaw geometry; not an empirical test.

## 7. Sufficiency and accuracy classes

"Sufficiently constrained" needs a target. Proposed: the user (or a preset) picks an accuracy class mapping to a required σ on the output dimensions of interest; classes should be aligned with `VALIDATION.md` (rough, hobby CAD, functional print, mechanical replacement). The planner reports, per output dimension, current σ versus the class target and which readings would close the gap. I make no accuracy claims for the classes here; WS-G/WS-validation owns numbers. Instrument placeholders (to be replaced by `HARDWARE_COMPATIBILITY.md`): resolution 0.01 mm gives a uniform-distribution standard uncertainty of `0.01/(2√3) ≈ 0.003 mm` by the GUM resolution rule (recalled from JCGM 100 [S43]), which is negligible next to technique effects; the stated accuracy of cheap calipers is typically a few hundredths of a millimetre (not verified here; WS-B).

## 8. Instrument recommendation and feasibility

Rules (PLAUSIBLE design):

- Candidate techniques declare a required capability: jaw mode (outside, inside, depth rod, step), range, minimum feature size (inside jaw tip width), contact-surface access.
- The user declares an inventory (caliper range, micrometer, depth gauge, angle gauge, pin gauges). The planner picks the lowest-σ feasible technique per target.
- If the target accuracy is tighter than about three times the caliper technique σ, recommend a micrometer or pin gauge (or flag "caliper cannot reach this class").
- If a feature exceeds the instrument range, offer a split strategy (sum of partial lengths with accumulated σ) or mark it not measurable with the available tools.
- Angles: digital angle gauge as a check on right-angle assumptions (L-bracket, pattern alignment).
- Accessibility analogue of CMM inspection planning: contact surfaces must be visible and not occluded; initially this is a manual flag, later it can use the recogniser's geometry.

## 9. Worked example A: rectangular mounting plate with four holes

All uncertainties below are placeholders chosen for illustration (readings: outside 0.03, ligament 0.04, inside 0.05 mm; visual priors as in §6.3). Everything is hand-computed; none was run in code. Experiment 9 should replicate these numbers programmatically.

**Template instance:** `plate_rect_holes_2x2` with assumptions `equal_diameter`, `regular_grid`, `axis_aligned` on.

**Parameters (n = 8):** `θ = (L, W, T, d, sx, sy, ex, ey)`. Initial DOF = 8, all ESTIMATED.

**Candidate readings and Jacobian rows** over `(L, W, T, d, sx, sy, ex, ey)`:

| Technique | `h(θ)` | Row |
|---|---|---|
| L (outside) | L | [1,0,0,0,0,0,0,0] |
| W | W | [0,1,0,0,0,0,0,0] |
| T | T | [0,0,1,0,0,0,0,0] |
| d (inside) | d | [0,0,0,1,0,0,0,0] |
| edge ligament x | ex − d/2 | [0,0,0,−½,0,0,1,0] |
| opposite edge ligament x | L − ex − sx − d/2 | [1,0,0,−½,−1,0,−1,0] |
| pitch ligament x | sx − d | [0,0,0,−1,1,0,0,0] |
| pitch span x (inside) | sx + d | [0,0,0,1,1,0,0,0] |
| edge ligament y | ey − d/2 | [0,0,0,−½,0,0,0,1] |
| opposite edge ligament y | W − ey − sy − d/2 | [0,1,0,−½,0,−1,0,−1] |
| pitch ligament y | sy − d | [0,0,0,−1,0,1,0,0] |
| pitch span y (inside) | sy + d | [0,0,0,1,0,1,0,0] |

**Minimal independent set (8 readings):** L, W, T, d, pitch-ligament-x, pitch-ligament-y, edge-ligament-x, edge-ligament-y. Rank 8, DOF 0. The pitches and offsets are INFERRED (computed from ligament plus d), not read directly.

**Progress, one reading at a time (rank-based, exact):**

| Step | Reading captured | Rank | DOF | Newly determined |
|---|---|---|---|---|
| 0 | none | 0 | 8 | none |
| 1 | L | 1 | 7 | L |
| 2 | W | 2 | 6 | W |
| 3 | T | 3 | 5 | T |
| 4 | d | 4 | 4 | d |
| 5 | pitch ligament x | 5 | 3 | sx (via d) |
| 6 | pitch ligament y | 6 | 2 | sy |
| 7 | edge ligament x | 7 | 1 | ex |
| 8 | edge ligament y | 8 | 0 | ey |

(Any order of independent readings reduces DOF by one per reading; what changes is which parameters become individually determined. Reading the edge ligament before `d` leaves `ex` undetermined until `d` is known.)

**Redundant checks (each raises redundancy ν by one, DOF stays 0):**

1. Opposite edge ligament x: predicted `L − exN − sxL − 2d` (substituting `ex = exN + d/2`, `sx = sxL + d`). Prediction variance is `σ_L² + σ_exN² + σ_sxL² + 4σ_d² = 0.0009 + 0.0016 + 0.0016 + 4(0.0025) = 0.0141 mm²`, so σ_pred = 0.119 mm. The check reading (σ 0.04) differs from the prediction with σ = 0.125 mm, so only errors above about 0.4 mm are detectable. Insight: a noisy inside-jaw `d` enters this check twice and dominates it.
2. Same in y.
3. Pitch span x and y (inside jaws): see below; improves `sx`, `sy` and `d`.
4. Assumption tests: diameter of a second hole (equal_diameter), the pitch ligament on the other row/column (regular_grid), an angle-gauge or square check of pattern versus edge (axis_aligned). A failed test triggers a proposal to relax the assumption (adds per-hole parameters).

**Effect of the span reading (hand-computed 2x2 information block for `(d, sx)`):**

| Readings used | σ_d (mm) | σ_sx (mm) |
|---|---|---|
| d (0.05) and pitch ligament (0.04) | 0.050 | 0.064 |
| plus pitch span (0.05) | 0.027 | 0.032 |

Information gain of the third reading: `ln(1 + aΣaᵀ/σ²) = ln(1 + 0.0116/0.0025) = ln 5.64 = 1.73` nats of log-determinant, matching the determinant ratio 1,410,000 / 250,000. One redundant reading halves the pitch uncertainty.

**Ordering by information and ergonomics:** stage 1 outside-jaw single-parameter readings L, W, T (same jaw mode, no handling change); stage 2 outside-jaw ligaments (pitch x, pitch y, edge x, edge y), but these are only fully interpreted once `d` is known, so the planner schedules the single inside-jaw `d` reading as soon as the stock is done and before reporting inferred pitches; stage 3 jaw-mode switch to inside jaws for `d` plus spans (grouped to avoid flipping modes repeatedly); stage 4 opposite-side ligaments and assumption tests. If the user prefers fewer mode switches, the planner may place all inside-jaw readings last and show the pitches as "pending d" until then.

**Outputs for the viewfinder:** green for captured, amber for the active reading with the contact endpoints in the object frame (for the edge ligament: the left plate edge and the near wall of hole 1), dashed for pending, a distinct style for inferred (pitches, offsets), DOF counter (8 → 0), redundancy count, status line (UNDER → DETERMINED, UNVERIFIED → VERIFIED).

## 10. Worked example B: cylinder, hollow cylinder, stepped shaft

**Solid cylinder.** `θ = (D, H)`, n = 2. Initial prior σ0 = 5 mm each (visual). Candidates: diameter by outside jaws at several azimuths and at two heights; length by outside jaws between end faces (or depth rod).

| Step | Reading | Rank | DOF | Notes |
|---|---|---|---|---|
| 1 | D (outside, 0.03) | 1 | 1 | Gain `½ ln(1 + 25/0.0009) = 5.12` nats |
| 2 | H (outside, 0.03) | 2 | 0 | Determined, unverified |
| 3 | D at 90 degrees to reading 1 | 2 | 0 | Check: ovality, jaw alignment |
| 4 | D at the other end | 2 | 0 | Check: taper |

Repeated diameters reduce random error by `1/√k` only for the random part; jaw misalignment and form error are systematic, which is why the planner asks for different azimuths and heights (form checks) rather than the same spot repeatedly. If the checks disagree beyond the combined σ, the model status is INCONSISTENT and the proposal is to relax "perfect cylinder" (add taper or ovality parameters) or to report the mean with a form-error annotation.

**Hollow cylinder (tube or bore).** `θ = (Do, Di, H)`, optional blind-bore depth `Hb`. Readings: `Do` (outside), `Di` (inside jaws), `H`, `Hb` (depth rod). Wall thickness `w = (Do − Di)/2` read across the rim is a redundant check on `Di`, whose inside-jaw reading is usually the weakest. PLAUSIBLE.

**Stepped shaft with k steps.** `θ = (D_1, ℓ_1, ..., D_k, ℓ_k)`, n = 2k. Diameters are independent outside readings. Lengths can be read as segment lengths (chain) or as cumulative positions from the datum end face (baseline); the planner compares them through the Jacobian. Example for two adjacent steps with outside σ 0.03: baseline gives each position independently and each segment length as a difference, `σ_ℓ = √2 · 0.03 = 0.042`; chain gives each segment at 0.03 but a position after j segments at `0.03 √j`. Which is better depends on the target dimension. Hand-computed.

## 11. Dependencies, repeats and the user experience

- **Hard dependency:** a reading cannot be interpreted until other parameters are determined (for example `ex` needs `d`). The UI shows "pending d" and keeps the reading, which is not lost. **Soft dependency:** a reading would be more useful after another.
- **Feature correspondence:** the plate's four holes are symmetric, so "hole 1" is ambiguous until the user fixes the datum (corner/edge). The planner exposes datum confirmation as the first interaction. FUTURE: automatic choice from the recogniser with user confirmation.
- **Manual and photo-only operation:** the planner has no dependency on AR. For MVP it presents an ordered checklist over a photo or schematic with the same status and DOF logic (consistent with §22 of the brief: useful without a scanning engine).
- **Reading capture ambiguity:** free captures not matching the active item are offered a list of plausible techniques ranked by predicted value (`h(θ̂)` closest to the reading); the user confirms. A wrong association shows up as a conflict, which is another reason to keep redundancy.

## 12. Library packaging and language

| Option | For | Against |
|---|---|---|
| Kotlin Multiplatform, pure `commonMain` (JVM target for Android and Linux JVM, Kotlin/Native for Linux CLI) | One language across app and companion (§17 of the brief prefers Kotlin); no JNI; pure-Kotlin numerics are enough at n ≤ ~100; easy to unit test on JVM | Must own a small dense linear-algebra kernel (QR with column pivoting, SVD or symmetric eigen, Cholesky, about 500 lines) or take EJML on JVM only; Kotlin/Native numerics less mature; no existing library to lean on |
| Rust core with UniFFI to Kotlin | ezpz [S3] and laman [S5] show a Rust sketch solver ecosystem; faer gives pure-Rust numerics; WASM and Linux CLI come free | Adds NDK toolchain, UniFFI churn (v0.32 per snippet; no official Gradle plugin [S38]), 16 KB page-size alignment for the `.so` [S37]; Rust-Kotlin skills split |
| C++ with JNI (libslvs, planegcs, Eigen) | Most complete solvers; DOF/redundancy diagnostics exist | libslvs holds global state (`static System SYS`, `Sketch SK`, VERIFIED `src/slvs/lib.cpp` [S1]) so one solve at a time; planegcs depends on FreeCAD `Base/Console.h`, `FCConfig.h`, boost graph and boost math (VERIFIED [S2]) so must be extracted; JNI and 16 KB alignment; GPL/LGPL linkage analysis |

Recommendation: **pure Kotlin in a Multiplatform module with no Android dependency** (working name `metrology-planner`), serialisable inputs and outputs, a small internal dense linear-algebra kernel validated against NumPy/EJML in tests, and an optional `SketchSolver` port for external solvers on the companion. Rust (ezpz, laman) and libslvs become *test oracles* on Linux, not runtime dependencies. This is reversible: the interface is data in/data out, so the core could later be swapped for Rust without UI changes. Packaging as an independent open-source library is feasible if the module depends only on permissive libraries; the licence choice (AGPL-3.0 with the app versus Apache-2.0 for wider reuse) belongs to the licensing workstream.

Performance: for n = 30, 200 candidates, one replan is dominated by one SVD (about n³) and 200 rank-one updates (about n² each), which should be milliseconds on a phone CPU. HYPOTHESIS; measure in Experiment 9.

## 13. Experiments (brief §20 items 9 and 10)

### Experiment 9: generate measurement plans for rectangular objects and cylinders

- **Hypothesis:** a template plus Jacobian analysis yields a minimal, correct, explainable reading plan for block, plate with holes, cylinder, hollow cylinder, stepped shaft, L-bracket, slot.
- **Setup:** JVM unit tests with no hardware; then a paper walkthrough on 3 printed parts and 2 machined parts.
- **Implementation:** kernel (QR/SVD/Cholesky), expression AD, templates (JSON), estimator, analyser, ranker, PlannedMeasurement builder, CSV/JSON trace output.
- **Success criteria:** (a) for every template and 1000 random θ, minimal set size equals n and DOF falls by exactly one per independent reading in any order; (b) rank and DOF agree with an external oracle (NumPy SVD; libslvs/ezpz on the sketchable plate and L-bracket profiles) on 100% of generic cases; (c) with one injected gross error of 0.5 mm in a reading with redundancy above a set minimum, the planner flags it in at least 95% of trials at a false-alarm rate of at most 1%; (d) replan latency below 50 ms for n ≤ 30 on the target phone (to be measured); (e) in a small trial, at least 4 of 5 users complete the plate without asking which reading is next.
- **Limitations:** no vision input; instrument σ are placeholders; user trial is tiny.
- **Complexity:** medium (about 2-3 engineer-weeks), no external dependencies.
- **Result for (a) and (c), JVM only (2026-12-22, DEMONSTRATED on synthetic readings, `EngineAcceptanceTest` and `PlannerAcceptanceTest`):** (a) holds for all eight templates, 1000 parameter sets each. (c) holds for the eight templates with their default assumptions, but **not** for randomly chosen readings on plates whose holes do not share one diameter (`equal_diameter` off); see the next two items. The false-alarm limit is applied to the whole set of readings, because fixed per-reading thresholds (|z| > 3.29 plus chi-square at 1%) gave about 2% on the plate. All sigmas are PLACEHOLDER, so none of this says how a real caliper behaves.
- **Where (c) is not met (same tests and labels, 1000 trials per number of extra readings, one to six):** a second or third check reading does not close the gap; on a regular grid two extra readings are worse than one, because more readings are then suspect and each is tested more strictly.

  | Plate, `equal_diameter` off | 1 extra | 2 | 3 | 4 | 5 | 6 |
  |---|---|---|---|---|---|---|
  | 2x2, `regular_grid` | 94.3% | 90.6% | 92.8% | 94.3% | 97.4% | 98.3% |
  | 2x2, `regular_grid` and `centred_pattern` | 87.9% | 83.9% | 90.1% | 93.6% | 95.2% | 97.7% |
  | 3x2, `regular_grid` | 88.6% | 84.6% | 86.0% | 90.8% | 94.4% | 96.5% |
  | 3x2, `regular_grid` and `centred_pattern` | 86.5% | 80.8% | 87.3% | 91.9% | 94.7% | 95.5% |
  | 3x2, neither | 99.0% | 96.1% | 95.3% | 94.7% | 93.0% | 94.1% |
  | 3x2, `centred_pattern` | 99.0% | 95.8% | 93.8% | 94.9% | 93.8% | 94.8% |

  Standard error is up to 1.2 points per cell. Every other sampled variant reaches at least 95% for each number of extra readings (lowest 95.2%, the 2x2 plate with only `centred_pattern`). Drawing the number of extra readings at random hides this: it gives 97.7% and 97.0% for the first two rows. Part of the cause is noise: with one or two extra readings on a regular grid, even a test told which reading to check would stay near or below 95% at 1% false alarms. With four or more it would exceed 95%, so there the shortfall comes from not knowing which reading is wrong and from the engine's stricter limit (0.5% for the whole set). Larger grids look worse: a one-off run on 3x3 with `regular_grid` (not in `check`) stayed below 95% up to six extra readings, lowest 81.0% at two. Grids above 3x3 were not sampled.
- **Readings the planner chooses, and what extra ones add (2026-12-23, DEMONSTRATED on synthetic readings, `GrossErrorSimulationTest`; [ADR-0022](adr/0022-extra-checks-and-weaker-check-warning.md)).** The table above takes extra readings at random. Here every proposed reading is taken in turn, as in the app, and then extra ones are chosen.
  - Set-up: every template and combination of assumptions, plates up to 4x3 holes, stepped shafts of 2 to 8 steps; 20 000 trials per cell; fixed seeds; PLACEHOLDER sigmas; the app's default instruments (no step mode). Rates are percent ± standard error. The limits are unchanged: 95% flagged, 1% false alarms. False alarms stayed at or below 0.62% with the readings now asked for, and at or below 1% in every cell.
  - Reproduce with `./gradlew :engine:planner:jvmTest --tests '*GrossErrorSimulationTest*' -i`.
  - **Chosen:** the unread technique that most raises the calculated chance of flagging a wrong reading. A dash means the calculation needs no more. **Repeat:** the least-checked reading again. **Needed:** how many chosen readings bring the calculated chance to 95%. That calculation is a lower bound, so it can ask for one reading that the simulation would not need.
  - **Result:** 19 of the 74 variants are below 95% in the calculation with the readings asked for until now. One chosen reading is enough for 11 of them and three for 5. Three variants of the 4x3 plate need four or five; more than three is treated as impractical (ASSUMED), so the app asks for none there and shows the "weaker check" warning. Repeats help less at the first extra reading, and make long stepped shafts worse.

  | Part: active assumptions | Planner today: readings | rate | +1 chosen | +2 | +3 | +1 repeat | +2 | +3 | Needed | Asked for now | rate now | Warning |
  |---|---|---|---|---|---|---|---|---|---|---|---|---|
  | plate 3x2: `regular_grid` | 18 | 90.9 ± 0.20 | 96.0 ± 0.14 | - | - | 91.8 ± 0.19 | 92.4 ± 0.19 | 95.4 ± 0.15 | 1 | 1 | 95.8 ± 0.14 | no |
  | plate 3x2: none | 29 | 94.8 ± 0.16 | 96.6 ± 0.13 | - | - | 95.9 ± 0.14 | 96.6 ± 0.13 | 97.2 ± 0.12 | 1 | 1 | 96.9 ± 0.12 | no |
  | plate 3x2: `regular_grid`, `centred_pattern` | 17 | 87.9 ± 0.23 | 95.8 ± 0.14 | - | - | 91.8 ± 0.19 | 94.9 ± 0.15 | 97.2 ± 0.12 | 1 | 1 | 95.5 ± 0.15 | no |
  | plate 3x2: `centred_pattern` | 29 | 95.4 ± 0.15 | 96.8 ± 0.12 | - | - | 96.2 ± 0.14 | 96.9 ± 0.12 | 97.4 ± 0.11 | 1 | 1 | 96.8 ± 0.12 | no |
  | plate 2x3: none | 29 | 94.8 ± 0.16 | 96.9 ± 0.12 | - | - | 95.8 ± 0.14 | 96.6 ± 0.13 | 97.3 ± 0.12 | 1 | 1 | 96.7 ± 0.13 | no |
  | plate 2x3: `regular_grid`, `centred_pattern` | 18 | 93.5 ± 0.17 | 97.8 ± 0.10 | - | - | 96.2 ± 0.13 | 98.5 ± 0.09 | 99.1 ± 0.07 | 1 | 1 | 98.0 ± 0.10 | no |
  | plate 2x3: `centred_pattern` | 29 | 95.3 ± 0.15 | 96.6 ± 0.13 | - | - | 96.0 ± 0.14 | 96.8 ± 0.12 | 97.2 ± 0.12 | 1 | 1 | 96.4 ± 0.13 | no |
  | plate 3x3: `regular_grid` | 24 | 94.3 ± 0.16 | 97.2 ± 0.12 | - | - | 94.5 ± 0.16 | 95.1 ± 0.15 | 96.8 ± 0.13 | 1 | 1 | 97.3 ± 0.12 | no |
  | plate 3x3: none | 39 | 92.3 ± 0.19 | 93.2 ± 0.18 | 94.5 ± 0.16 | 95.6 ± 0.14 | 92.7 ± 0.18 | 93.1 ± 0.18 | 93.7 ± 0.17 | 3 | 3 | 95.9 ± 0.14 | no |
  | plate 3x3: `regular_grid`, `centred_pattern` | 23 | 93.8 ± 0.17 | 96.1 ± 0.14 | - | - | 94.4 ± 0.16 | 96.1 ± 0.14 | 97.6 ± 0.11 | 1 | 1 | 96.1 ± 0.14 | no |
  | plate 3x3: `centred_pattern` | 39 | 92.2 ± 0.19 | 93.1 ± 0.18 | 94.4 ± 0.16 | 95.9 ± 0.14 | 92.7 ± 0.18 | 93.0 ± 0.18 | 93.7 ± 0.17 | 3 | 3 | 95.7 ± 0.14 | no |
  | plate 4x3: `regular_grid` | 28 | 86.4 ± 0.24 | 91.1 ± 0.20 | 93.5 ± 0.17 | 95.0 ± 0.15 | 87.4 ± 0.24 | 89.5 ± 0.22 | 91.9 ± 0.19 | 3 | 3 | 95.3 ± 0.15 | no |
  | plate 4x3: `equal_diameter` | 37 | 94.0 ± 0.17 | 94.2 ± 0.17 | 95.4 ± 0.15 | 96.4 ± 0.13 | 93.9 ± 0.17 | 94.4 ± 0.16 | 95.1 ± 0.15 | 3 | 3 | 96.3 ± 0.13 | no |
  | plate 4x3: none | 51 | 91.4 ± 0.20 | 92.5 ± 0.19 | 93.4 ± 0.18 | 94.2 ± 0.17 | 91.9 ± 0.19 | 92.5 ± 0.19 | 92.7 ± 0.18 | 5 | 0 | 91.4 ± 0.20 | yes |
  | plate 4x3: `regular_grid`, `centred_pattern` | 25 | 80.9 ± 0.28 | 86.9 ± 0.24 | 91.3 ± 0.20 | 93.8 ± 0.17 | 83.0 ± 0.27 | 85.8 ± 0.25 | 87.9 ± 0.23 | 4 | 0 | 80.9 ± 0.28 | yes |
  | plate 4x3: `equal_diameter`, `centred_pattern` | 37 | 93.6 ± 0.17 | 94.2 ± 0.17 | 95.3 ± 0.15 | 96.2 ± 0.14 | 93.9 ± 0.17 | 94.5 ± 0.16 | 95.3 ± 0.15 | 3 | 3 | 96.3 ± 0.13 | no |
  | plate 4x3: `centred_pattern` | 51 | 91.3 ± 0.20 | 92.5 ± 0.19 | 93.3 ± 0.18 | 94.3 ± 0.16 | 92.1 ± 0.19 | 92.1 ± 0.19 | 92.8 ± 0.18 | 5 | 0 | 91.3 ± 0.20 | yes |
  | stepped_shaft_7 | 15 | 92.8 ± 0.18 | 98.2 ± 0.10 | - | - | 88.7 ± 0.22 | 88.9 ± 0.22 | 89.9 ± 0.21 | 1 | 1 | 98.2 ± 0.09 | no |
  | stepped_shaft_8 | 17 | 89.4 ± 0.22 | 96.9 ± 0.12 | - | - | 83.9 ± 0.26 | 84.3 ± 0.26 | 85.2 ± 0.25 | 1 | 1 | 96.6 ± 0.13 | no |

  | Other parts: active assumptions | Readings | Rate |
  |---|---|---|
  | plate 2x2: `equal_diameter`, `regular_grid` | 13 | 99.7 ± 0.04 |
  | plate 2x2: `regular_grid` | 16 | 98.0 ± 0.10 |
  | plate 2x2: `equal_diameter` | 18 | 99.7 ± 0.04 |
  | plate 2x2: none | 22 | 99.0 ± 0.07 |
  | plate 2x2: `equal_diameter`, `regular_grid`, `centred_pattern` | 12 | 99.6 ± 0.04 |
  | plate 2x2: `regular_grid`, `centred_pattern` | 15 | 95.4 ± 0.15 |
  | plate 2x2: `equal_diameter`, `centred_pattern` | 18 | 99.7 ± 0.04 |
  | plate 2x2: `centred_pattern` | 22 | 99.2 ± 0.06 |
  | block | 6 | 100.0 ± 0.00 |
  | cylinder | 4 | 100.0 ± 0.00 |
  | cylinder_hollow | 6 | 99.3 ± 0.06 |
  | cylinder_hollow_blind | 7 | 99.5 ± 0.05 |
  | stepped_shaft_3 | 7 | 99.9 ± 0.02 |
  | l_bracket | 7 | 100.0 ± 0.00 |
  | slot_plate: `centred_slot` | 10 | 99.4 ± 0.05 |
  | slot_plate: none | 10 | 99.8 ± 0.03 |
  | plate 1x1: `regular_grid` | 9 | 100.0 ± 0.01 |
  | plate 1x1: none | 9 | 100.0 ± 0.01 |
  | plate 1x1: `regular_grid`, `centred_pattern` | 9 | 100.0 ± 0.01 |
  | plate 1x1: `centred_pattern` | 9 | 100.0 ± 0.01 |
  | plate 2x1: `equal_diameter`, `regular_grid` | 11 | 99.9 ± 0.03 |
  | plate 2x1: `regular_grid` | 12 | 99.8 ± 0.03 |
  | plate 2x1: `equal_diameter` | 13 | 99.8 ± 0.03 |
  | plate 2x1: none | 14 | 99.9 ± 0.03 |
  | plate 2x1: `equal_diameter`, `regular_grid`, `centred_pattern` | 11 | 99.6 ± 0.04 |
  | plate 2x1: `regular_grid`, `centred_pattern` | 11 | 99.1 ± 0.07 |
  | plate 2x1: `equal_diameter`, `centred_pattern` | 13 | 99.8 ± 0.03 |
  | plate 2x1: `centred_pattern` | 14 | 99.9 ± 0.03 |
  | plate 3x1: `equal_diameter`, `regular_grid` | 13 | 99.5 ± 0.05 |
  | plate 3x1: `regular_grid` | 14 | 98.8 ± 0.08 |
  | plate 3x1: `equal_diameter` | 16 | 98.7 ± 0.08 |
  | plate 3x1: none | 19 | 99.2 ± 0.06 |
  | plate 3x1: `equal_diameter`, `regular_grid`, `centred_pattern` | 10 | 99.7 ± 0.04 |
  | plate 3x1: `regular_grid`, `centred_pattern` | 13 | 99.5 ± 0.05 |
  | plate 3x1: `equal_diameter`, `centred_pattern` | 16 | 98.7 ± 0.08 |
  | plate 3x1: `centred_pattern` | 19 | 99.2 ± 0.06 |
  | plate 3x2: `equal_diameter`, `regular_grid` | 14 | 99.2 ± 0.06 |
  | plate 3x2: `equal_diameter` | 23 | 98.1 ± 0.10 |
  | plate 3x2: `equal_diameter`, `regular_grid`, `centred_pattern` | 13 | 100.0 ± 0.01 |
  | plate 3x2: `equal_diameter`, `centred_pattern` | 23 | 98.2 ± 0.09 |
  | plate 2x3: `equal_diameter`, `regular_grid` | 14 | 99.1 ± 0.07 |
  | plate 2x3: `regular_grid` | 19 | 95.5 ± 0.15 |
  | plate 2x3: `equal_diameter` | 23 | 98.2 ± 0.09 |
  | plate 2x3: `equal_diameter`, `regular_grid`, `centred_pattern` | 12 | 99.3 ± 0.06 |
  | plate 2x3: `equal_diameter`, `centred_pattern` | 23 | 98.0 ± 0.10 |
  | plate 3x3: `equal_diameter`, `regular_grid` | 14 | 98.2 ± 0.09 |
  | plate 3x3: `equal_diameter` | 30 | 96.8 ± 0.13 |
  | plate 3x3: `equal_diameter`, `regular_grid`, `centred_pattern` | 12 | 99.4 ± 0.06 |
  | plate 3x3: `equal_diameter`, `centred_pattern` | 30 | 96.9 ± 0.12 |
  | plate 4x3: `equal_diameter`, `regular_grid` | 15 | 95.8 ± 0.14 |
  | plate 4x3: `equal_diameter`, `regular_grid`, `centred_pattern` | 13 | 100.0 ± 0.01 |
  | stepped_shaft_2 | 5 | 100.0 ± 0.00 |
  | stepped_shaft_4 | 9 | 99.3 ± 0.06 |
  | stepped_shaft_5 | 11 | 98.1 ± 0.10 |
  | stepped_shaft_6 | 13 | 95.7 ± 0.14 |

  Every plate of the random table above now reaches 95% with the planner's readings: the two 2x2 plates without extra ones, the four 3x2 plates with one. Larger grids than 4x3 were not simulated; the app applies the same calculation to them. The rate is an average over the readings: on a plate that reaches 95%, single readings can still be flagged much less often.
- **Go/no-go:** go if (a)-(c) hold. No-go on pure-Kotlin numerics if (b) shows unexplained rank disagreements; then fall back to Rust core via UniFFI.

### Experiment 10: determine whether a model is sufficiently constrained

- **Hypothesis:** the DOF, redundancy and covariance criteria of §4 and §7 classify the model status correctly, including non-generic configurations.
- **Implementation:** the predicate in §4 plus the accuracy-class check, run on synthetic and logged readings with deliberately removed, duplicated and conflicting readings.
- **Success criteria:** zero false "VERIFIED" or "DETERMINED" on under-constrained sets; at most 2% false "UNDER" on sufficient sets; non-generic cases (zero offset, collinear pattern) detected by the perturbed-point rank check; inconsistent sets always reported as INCONSISTENT when the injected error exceeds the minimal detectable bias.
- **Result, JVM only (2026-12-22, DEMONSTRATED on synthetic readings, `EngineAcceptanceTest`):** no false DETERMINED or VERIFIED in 10 000 under-constrained sets and no false UNDER in 10 000 sufficient sets, against an exact integer rank. The shipped templates are linear in their parameters, so non-generic configurations were not exercised; logged readings were not used.
- **Dependencies:** Experiment 9.
- **Go/no-go:** any false "sufficient" is a no-go for shipping the status line until fixed.

(Experiments 11 and 12 are defined in `CONSTRAINT_ENGINE.md` §9 and `CAD_INTEGRATION.md` §9.)

## Recommendations

1. Frame the planner as identifiability plus experiment design on parametric templates, not as a general sketch-solver client.
2. Compute DOF and "determined" from readings plus assumptions only; use visual priors only inside the estimator and the gain numbers.
3. Implement the planner as a pure-Kotlin Multiplatform module with a data-in/data-out interface; use libslvs, ezpz and NumPy as Linux test oracles.
4. Use staged ranking (rank gain, then interpretability-adjusted information gain per effort) rather than raw D-optimal order; keep hysteresis in the UI.
5. Treat assumptions as first-class, toggleable and testable; every assumption gets an assumption-test reading.
6. Always show redundancy: a model with DOF 0 and no checks is "determined, unverified", not "done".
7. Encode caliper contact feasibility (outside versus inside jaws, reachable surfaces) in the templates.
8. Keep the planner independent of AR so the checklist-over-photo MVP works without any spatial layer.

## Open questions / unverified

- Real instrument and technique σ (WS-B and WS-validation). All σ here are placeholders.
- Whether staged ranking is actually preferred by users over raw information-gain order (Experiment 9 trial).
- Whether the submodularity and minimal-detectable-bias statements hold as stated for our weighted, partly nonlinear setting (recalled theory, not checked).
- Pure-Kotlin numerical robustness (rank decisions with scaled columns) versus an established library.
- Replan latency on the Pixel (not measured).
- Prior art for caliper-guided parametric reconstruction (not searched in depth here).
- How to represent discrete template choices coming from the recogniser while keeping them marked as assumptions.
- Gauge-pin technique accuracy and availability to typical users.
