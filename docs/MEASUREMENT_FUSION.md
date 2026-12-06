# Physical measurement fusion (WS-D, brief §12)

Date: 2026-12-06. Source ids `S#`/`R#` are in `docs/sources/WS-D.md`. Evidence labels as in `_RULES.md`. "DERIVED" below means: standard least-squares/uncertainty theory plus arithmetic I did by hand in this document; mathematically correct but not yet exercised in this project's code.

## 1. Bottom line

1. **The caliper dominates the final accuracy of the dimensions it measures; vision dominates everything it does not.** A caliper reading enters as a high-weight constraint on a *parameter of a parametric model*, not as a deformation of a mesh. Unmeasured geometry is not moved.
2. A 0.01 mm display increment is not 0.01 mm accuracy. The NPL worked example for a 0.02 mm-spec caliper gives a combined standard uncertainty 0.018 mm and an expanded uncertainty U = 0.035 mm (k = 2) *under good practice* (S13, VERIFIED on the PDF). A 0.03 mm-spec instrument scales to about U = 0.044 mm (DERIVED). Realistic hand technique, inside-jaw offsets, soft plastics and thermal effects add on top (section 2).
3. The estimator is a weighted nonlinear least-squares MAP fit over CAD parameters, with a vision prior, caliper observations, and design-intent constraints. It returns a covariance for every parameter, a global chi-square test, per-observation normalised residuals, and rank/redundancy information for the measurement planner (section 3).
4. Scale can come from (a) a fiducial board whose pitch is verified with the caliper (best, cheap), (b) one or more caliper readings tied to features (works, but only if a heterogeneity test says one global scale explains all of them), or (c) ARCore (weakest, unmeasured) (section 5). Worked numbers below.
5. Outlier and inconsistency detection need *redundancy*. A single reading per parameter is checkable only against the (weak) vision prior; the planner should therefore request cheap closure measurements (sum of segments vs overall) for critical dimensions (section 8).
6. Everything in the data model is a triple `(value, sigma, source)` with provenance class; never round to the display resolution of an instrument or beyond the propagated uncertainty (section 9).

## 2. Resolution, accuracy, repeatability, uncertainty, model accuracy

| Term | Meaning | Numbers for a caliper |
|---|---|---|
| Resolution | smallest display increment | 0.01 mm typical for digital calipers; 0.02 mm dial; 0.05 mm vernier (NPL, S13) |
| Accuracy (maximum permissible error, MPE) | manufacturer's limit on indication error, a bound, not a standard deviation | commonly +-0.02 mm over 150 mm for good instruments (Mitutoyo 500-196-30 listed as +-0.02 mm, 0.01 mm resolution by a distributor, S14; manufacturer datasheet not opened); +-0.03 mm is the commonly quoted figure for cheap digital calipers (NOT verified this session; WS-B should confirm the actual instruments). As a rectangular distribution the standard uncertainty is MPE/sqrt(3): 0.0115 mm for 0.02, 0.0173 mm for 0.03 |
| Repeatability | spread of repeated readings, same conditions | NPL example: 5 readings 20.08, 20.08, 20.06, 20.10, 20.12 mm, s = 0.0228 mm, includes operator and part variation (S13) |
| Measurement uncertainty | all contributions combined (GUM, S32) | NPL worked example (0.02 mm MPE caliper): Type A 0.0102, resolution 0.006, face flatness 0.003, parallelism 0.005, calibration/MPE 0.012 -> u_c = 0.018 mm, U = 0.035 mm (k = 2). I reproduced the root-sum-square (0.0178 mm) |
| Model accuracy | deviation of the final CAD/printed part from the real object | combines instrument uncertainty, operator/alignment error, feature-definition ambiguity, fit residuals, and how the dimension is *derived* |

Repeat floor (DERIVED from the NPL terms): averaging n readings shrinks only the Type A term. The remaining systematic terms give sqrt(0.006^2 + 0.003^2 + 0.005^2 + 0.012^2) = 0.0146 mm (1 sigma) which cannot be averaged away. So "measure it five times" lowers 0.018 mm to roughly 0.016 mm, not to 0.005 mm. Measuring twice is for *blunder detection*, not for precision.

### 2.1 Error sources beyond the specification sheet

| Source | Magnitude | Basis |
|---|---|---|
| Abbe offset / jaw tilt | caliper is not Abbe-compliant; NPL and Mitutoyo both state it (S13, S15). Illustrative: slider tilt of 3.3e-4 rad (0.01 mm play over 30 mm) at a 25 mm offset from the beam gives 0.008 mm | PLAUSIBLE arithmetic; real play unmeasured |
| Cosine/alignment error | idealised first-order L*theta^2/2: 20 mm part, 3 degrees gives 0.027 mm; 100 mm, 2 degrees gives 0.061 mm | DERIVED, idealised |
| Inside-jaw offset on small holes | NPL Table 4: error vs offset B between inside jaw contact faces; e.g. 8 mm hole, B = 0.5 mm: 0.016 mm; 6 mm: 0.021; 3 mm: 0.042; 1.5 mm: 0.090. The table matches B^2/(2d) in the cells I checked (3 mm/0.5 -> 0.042, 8 mm/0.5 -> 0.016, 6 mm/0.7 -> 0.041) | VERIFIED (S13) for the table; the formula is my observation |
| Parallax of vernier scales | irrelevant for digital readout | S13 |
| Measuring force on soft material | NPL names it a key issue "particularly when measuring soft materials" (S13) but no number for calipers; FDM prints may compress or flex tens of microns | HYPOTHESIS for magnitude; inflate sigma for plastics |
| Temperature | NPL budget uses 11e-6 /K and 0.5 K over 25 mm (S13). Steel, 100 mm, 1 K: 1.1 micrometres (negligible). PLA/ABS-like plastic (~70e-6 /K, typical datasheet value, not verified here), 100 mm, 5 K (hand warmth): 35 micrometres | PLAUSIBLE |
| Burrs, chamfered edges, surface finish | 0.02-0.2 mm, up to the user | feature-definition problem, not instrument |
| Zero error | must be re-zeroed at jaw closure per session; record as an observation | S13 general |

**Practical priors (1 sigma, DERIVED/PLAUSIBLE; replace with the calibration experiment in WS-F):**

| Reading type | sigma (mm) |
|---|---|
| good caliper, outside, rigid part, two-point, good practice | 0.02 |
| cheap caliper, same conditions | 0.03 |
| inside diameter, small hole, after applying the B^2/(2d) correction | sqrt(0.03^2 + (0.3 * correction)^2), about 0.03-0.04 |
| soft/printed plastic, light touch | 0.04-0.05 |
| depth rod on steps/blind holes | 0.05 (HYPOTHESIS; rod not square to floor) |
| user not guided on alignment (no viewfinder check) | add an outlier component (section 8), not just a bigger sigma |

## 3. Estimation framework

### 3.1 State and observations
Parameter vector theta = CAD parameters (plane offsets/normals, cylinder axes/radii, hole centres/diameters, slot lengths, etc.) plus nuisance terms (global scale s, per-session camera intrinsics if estimated jointly). Observations:

- Vision estimates v_k with covariance Sigma_k (from edge/ellipse fits, triangulation, depth plane fits).
- Caliper readings m_i with variance sigma_i^2, bound to a *measurement function* g_i(theta) (e.g. distance between two parallel planes, 2r of a cylinder, hole-edge-to-datum distance).
- Design-intent constraints h_j(theta) = 0 (parallel, perpendicular, concentric, equal radii, symmetry) that are either *user-confirmed* (hard) or *proposed* (soft with a fixed small sigma, e.g. 0.1 degrees).

Two-stage form (recommended for the MVP; DERIVED):

    theta_hat = argmin  1/2 (theta - theta_v)^T Sigma_v^-1 (theta - theta_v)
                      + 1/2 sum_i ( (g_i(theta) - m_i) / sigma_i )^2
                subject to  h_j(theta) = 0 for confirmed constraints

Gauss-Newton/Levenberg-Marquardt with Jacobian J = dr/dtheta of the stacked whitened residuals; posterior covariance Sigma_theta = (J^T J)^-1 at the optimum (the whitened J already contains the weights). Linear-Gaussian special case = Kalman update: K = Sigma_v G^T (G Sigma_v G^T + R)^-1; theta+ = theta_v + K (m - G theta_v); Sigma+ = (I - K G) Sigma_v.

Where vision information is available only as raw measurements (image points, depth), the joint form puts them in the same cost (reprojection residuals, section 5.3). The two-stage form is just a marginalisation of it and is easier to ship and debug.

### 3.2 Worked example: hole diameter 8.3 mm (vision) vs 8.02 mm (caliper)
Vision prior: 8.30 mm with sigma_v = 0.20 mm (a plausible honest figure for a good 2D photo, see `FEATURE_RECOGNITION.md`; HYPOTHESIS). Caliper: 8.02 mm, sigma_c = 0.02 mm. Inverse-variance weights: w_v = 1/0.04 = 25, w_c = 1/0.0004 = 2500.

- Posterior mean = (8.30*25 + 8.02*2500) / 2525 = 8.0228 mm.
- Posterior sigma = 1/sqrt(2525) = 0.0199 mm. The vision prior contributes 0.99% of the weight; the result is "8.02 +- 0.02", essentially the caliper, which is correct.
- Consistency: difference 0.28 mm; its sigma = sqrt(0.20^2 + 0.02^2) = 0.201 mm; z = 1.39; chi-square(1 dof) = 1.94 < 3.84 (95%). Consistent; no flag.
- Same numbers if the vision estimator were over-confident: sigma_v = 0.05 mm gives z = 0.28/sqrt(0.05^2 + 0.02^2) = 5.2 -> inconsistent. Either the vision estimate had an unmodelled bias (parallax, edge definition) or the reading is for the wrong feature. The app should show "conflict: vision 8.30 +- 0.05 vs reading 8.02 +- 0.02" and let the user re-measure or reassign, not silently average.
- With a cheap caliper (sigma_c = 0.03): posterior 8.026 +- 0.030 mm.
- What the estimate is *not*: it is not "8.0228 +- 0.0199 mm accurate". It is the best estimate of the *measured* diameter under the budget in section 2; the model accuracy also includes the inside-jaw offset correction (0.016 mm for 8 mm, B = 0.5 mm: apply it and add its uncertainty), roundness, and the unknown user alignment. Export value: 8.02 (+0.016 if the correction is applied to an inside-jaw reading) with U about 0.05 mm (k = 2).

## 4. How a reading becomes a constraint

| Mode | Cost term | When | Notes |
|---|---|---|---|
| **Soft** (default during estimation) | ((g_i(theta) - m_i)/sigma_i)^2 | always during the session | Detects conflicts; solver never infeasible; sigma carries the uncertainty |
| **Hard** | g_i(theta) = m_i enforced exactly (Lagrange/elimination) | at *export*, once the soft solve is consistent and the user accepts | Gives CAD dimensions that equal the accepted values exactly; keep the original reading and sigma in provenance |
| **Soft-large weight** (alternative) | same as soft with small sigma | when sigma_i << all other information (ratio > 10) | Numerically equivalent to hard; keeps the chi-square test alive |
| **User-assumption constraint** | h(theta) = 0 or g(theta) = nominal | "this is 8.0 mm H7", "these holes are equal" | provenance class `user_assumption`; confirm with the test |reading - nominal| < 2 sigma; never overrides a reading silently |

Rule: **soft to estimate, hard to export.** Inconsistent hard constraints are infeasible and hide the diagnosis; soft constraints expose it.

Recorded per reading (provenance; matches brief §3, §12): value, unit, instrument id, resolution, sigma and its budget components, k, timestamp, user-confirmed target feature id and the measurement function, jaw configuration (outside/inside/depth), temperature if known, raw string from the device, whether corrected, and the residual/normalised residual at each solve.

```mermaid
flowchart TD
    R[Reading arrives] --> A{Target feature confirmed?}
    A -- no --> B[Propose association, rank candidates by prior z-score]
    B --> A
    A -- yes --> C[Add soft constraint with budgeted sigma]
    C --> D[Solve; compute global chi-square and normalised residuals]
    D --> E{Consistent?}
    E -- yes --> F[Update covariance, planner recomputes remaining measurements]
    E -- no --> G[Flag; ask re-measure / reassign / mark outlier]
    G --> C
    F --> H[Export: harden accepted constraints]
```

## 5. Scale calibration and bundle adjustment

### 5.1 Scale from a fiducial board (preferred)
Print a ChArUco board (precise corners, S16). Verify the true pitch of two or three squares with the caliper over a long span, e.g. 150 mm span at sigma 0.03 mm gives a scale uncertainty of 0.02% (DERIVED). Compare with the typical printer/paper scale error 0.1-0.5% (HYPOTHESIS), which this step removes. In bundle adjustment the board corners are *control points* with known coordinates (sigma_b of tens of micrometres, plus the span-measurement scale term); the gauge (position, orientation, scale) is then fully fixed and no extra scale prior is needed. The residual issue is the *height* of the object's faces above the board plane (see `FEATURE_RECOGNITION.md` section 3.2): model it explicitly or place fiducials at part height.

### 5.2 Scale from caliper readings (no board, or as a check)
For feature i with vision length l_i (sigma_li) and caliper length m_i (sigma_mi): s_i = m_i / l_i, with sigma_si = s_i * sqrt((sigma_mi/m_i)^2 + (sigma_li/l_i)^2). Combine by inverse-variance weighting and test the heterogeneity with Cochran's Q = sum w_i (s_i - s_bar)^2, compared with chi-square(n-1) (DERIVED).

Worked example (three features):

| Feature | Vision l_i +- sigma | Caliper m_i +- sigma | s_i | sigma_si | weight |
|---|---|---|---|---|---|
| hole diameter | 8.30 +- 0.20 | 8.02 +- 0.02 | 0.9663 | 0.0234 | 1826 |
| plate width | 40.90 +- 0.35 | 40.02 +- 0.03 | 0.9785 | 0.0084 | 14162 |
| plate length | 62.40 +- 0.50 | 61.10 +- 0.03 | 0.9792 | 0.0079 | 16186 |

Weighted mean s_bar = 0.9782, sigma = 1/sqrt(32174) = 0.0056 (0.57%). Q = 1826*(0.9663-0.9782)^2 + 14162*(0.9785-0.9782)^2 + 16186*(0.9792-0.9782)^2 = 0.257 + 0.002 + 0.018 = 0.28 with 2 dof (chi-square 95% critical value 5.99): homogeneous. Conclusion: the vision model is globally 2.2% too large, apply s = 0.978 (+- 0.0056) to all vision-derived lengths, *then* refine each measured feature locally with its reading. Residuals after scaling: hole 8.30*0.9782 = 8.119 vs 8.02 (0.10 mm, 0.5 sigma of vision), width 40.01 vs 40.02, length 61.04 vs 61.10.
If Q had exceeded the critical value, the correct behaviour is to **not** apply a global scale; keep local updates only and flag "vision error is not a uniform scale" (e.g. perspective/height error or a wrong association). Caveat: with only one measured feature the scale is exactly determined by that feature, and no test is possible; do not extrapolate a single reading to the whole model without telling the user (the extrapolation inherits sigma_li/l_i of that single feature, e.g. 2.4% for the hole alone).

### 5.3 Bundle adjustment with scale/length priors
Joint cost over camera poses T_j, 3D points X_k, intrinsics K (shared per session), optional board control points:

    sum_{j,k} rho( || pi(K, T_j, X_k) - u_jk ||^2 / sigma_u^2 )              reprojection
  + sum_c || X_c - X_c^board ||^2_{Sigma_b^-1}                              board control points
  + sum_s ( ( ||X_a - X_b|| - d_s ) / sigma_s )^2                           length priors (caliper reads)
  + sum_j || log( T_j^-1 T_j^ARCore ) ||^2_{Sigma_pose^-1}                  weak ARCore pose prior (optional)

Notes: (1) length priors with caliper measurements between two *tapped* points are weaker than they look: the sigma_s must include the uncertainty that the tapped points are the physical contact points of the jaws (0.05-0.2 mm, HYPOTHESIS); (2) free-network adjustment with inner constraints plus scale bars is the classical photogrammetric alternative when no board is available; (3) the ARCore pose prior should be loose (several mm and tenths of a degree, VIO drift unmeasured here) so it helps initialisation without dictating geometry; (4) use a robust loss (Huber/Cauchy in Ceres, BSD licence) on reprojection only; do not robustify caliper constraints without a flag, since a down-weighted reading silently disappears; (5) Schur-complement structure keeps the solve cheap on phone (hundreds of points).

## 6. Local vs global: keeping unrelated geometry undistorted

1. **Parametric-space updates (default).** The CAD model is a set of named parameters. A reading changes the parameters it constrains; other parameters change only through (a) confirmed design-intent constraints (equal-diameter holes etc., shown to the user as "this also changes: ..."), (b) non-zero covariance between parameters (e.g. shared global scale, shared datum pose), which is the Kalman-gain effect and is *informative*, not distortion.
2. **Make global effects explicit.** Keep the global scale s as its own parameter with a prior; update it only through the heterogeneity-tested route (section 5.2) or a board. Without it, a single 8.02 reading would leak into all lengths through shared scale.
3. **Prevent spurious coupling.** Parameterise each feature in a local datum frame (relative bundle adjustment style) so a pose error in one view does not leak into distant features; use marginal covariance on each feature rather than the full joint when presenting uncertainty.
4. **Point clouds/meshes are references, not edit targets.** Do not apply as-rigid-as-possible or Laplacian deformation to make a mesh fit readings; instead show the deviation (heat-map) between the mesh and the parametric model. The brief's "constrain the CAD feature without necessarily distorting unrelated geometry" (§12) is satisfied by construction.
5. **Report the influence set** after each reading: parameters whose estimate moved by more than 1 sigma. If it is not just the measured parameter, the user should see why.

### 6.1 Datum selection and dimensioning scheme (DERIVED)
Choose the datum from the largest flat, most reliably measurable faces (A: plate face, B: a long straight edge, C: a perpendicular edge), measure from the datum rather than chaining. Five holes at roughly equal pitch: chain dimensioning accumulates sigma = sqrt(5)*0.02 = 0.045 mm at the last hole; baseline dimensioning from the datum gives 0.02 mm to each, and neighbour-to-neighbour pitch then has sqrt(2)*0.02 = 0.028 mm. With sigma = 0.03 mm per reading: a hole centre from two edge readings measured from the datum, x_c = (A_near + A_far)/2, has sigma 0.021 mm (sigma/sqrt(2)); the alternative x_c = A_near + D/2 has sqrt(0.03^2 + (0.03/2)^2) = 0.034 mm. Prefer edge-pair averaging. The planner (WS-E) should optimise this choice using the covariance output.

## 7. Variance propagation

- First order (GUM law of propagation, S32): Sigma_y = J_y Sigma_theta J_y^T for any derived quantity y(theta) (hole pitch, wall thickness, clearance). Report y with its sigma and k = 2 expanded value.
- Non-linear or non-Gaussian cases (angles near singularities, intersections of nearly parallel planes): Monte Carlo propagation (JCGM 101, not opened here; standard supplement to the GUM).
- Reference variance check: sigma0^2 = r^T W r / (n - u). If sigma0^2 is far above 1, the stochastic model (the sigmas) is too optimistic; scale or fix them. If far below 1, they are too pessimistic or the data are over-fit. Do not rescale covariance silently; show it.
- Propagation must also carry *systematic* terms (calibration/MPE, thermal) as correlated across readings from the same instrument: the 0.012 mm calibration term in the NPL budget is common to all readings from one caliper in one session. Treat as a shared nuisance parameter (a caliper "scale/offset" with prior), otherwise sums of segments are over-optimistic (assuming independence understates the sum's uncertainty).

## 8. Outlier and inconsistency detection

Tools (DERIVED, standard in geodesy/photogrammetry):

1. **Global chi-square test.** T = r^T W r ~ chi-square(n - u) when the model and weights are right. Needs redundancy n - u > 0.
2. **Normalised residual / w-test (data snooping).** w_i = r_i / (sigma_i * sqrt(1 - h_ii)), h_ii the leverage; |w_i| > 3 flags a candidate outlier (about 0.3% false alarm rate under normality). Remove/inspect one at a time (the largest first) and re-solve.
3. **Vision-vs-reading test** (no redundancy needed): z = (v - m)/sqrt(sigma_v^2 + sigma_m^2) as in section 3.2. Also used to rank candidate associations: with candidates {holes H1..H4}, choose the one with the smallest z, and require a margin (e.g. second-best z at least 2 larger) or ask the user.
4. **Robust loss** (Huber) in the *vision* residuals only (section 5.3).
5. **Leave-one-out**: refit without a reading and report the prediction residual; used when the planner wants to show "this reading disagrees with the rest".
6. **Heavy-tailed prior for operator error:** model each reading as (1 - p) N(m, sigma^2) + p N(m, (10 sigma)^2) with p about 0.05 (HYPOTHESIS: needs a user study); gives soft outlier downweighting without silent rejection.

Worked closure example (DERIVED). A plate measured as three segments and overall: a = 20.00, b = 60.01, c = 20.02, overall T = 100.20, all sigma = 0.02. Misclosure w = T - (a + b + c) = 0.17 mm; sigma_w = sqrt(4)*0.02 = 0.04; z = 4.25 (a 0.1 mm-class error). If sigma grows with span (0.03 for the 100 mm reading): sigma_w = sqrt(3*0.02^2 + 0.03^2) = 0.046, z = 3.7. Both flagged. Which reading is wrong? The closure alone cannot say; under an equal-blame model the misclosure is shared in proportion to sigma_i^2, so the largest-sigma reading (the 100 mm span: 43% of the blame in the second variant) is the first candidate to re-measure; the long reading is also the most prone to jaw tilt and Abbe error. Then re-measure once; if the closure clears, record the first reading as an outlier with the reason (kept in provenance, excluded in the solve).

Why this matters for the planner: a model with exactly as many readings as DoF has *zero* redundancy: no inconsistency can ever be detected except through the weak vision prior. The cheapest redundancy is a closure (sum of segments), a second reading with a different jaw position, or a diagonal.

### 8.1 Under/over-constrained detection
Rank of J^T J (or the number of near-zero singular values) identifies unobservable directions; the planner can list which parameters are determined only by vision (sigma above a threshold) and which constraints conflict (large normalised residuals). Expose `Sigma_theta`, singular directions, redundancy numbers (1 - h_ii) to WS-E; their algorithm is out of WS-D scope.

## 9. Tolerance management and export

- Store all values as (value, sigma, k, source, class). Export the *rounded-by-uncertainty* value: e.g. 8.02 mm with U = 0.05 mm (k = 2), not 8.0228.
- Offer nominal candidates (standard drill/pin sizes, metric fits) with consistency z < 2; export as `user_assumption`.
- Functional-printing compensation (clearance, shrinkage) is separate from measurement and must not be baked into the measured values; hand over to §14 workstream.
- Show the user which dimensions are measured (U about 0.04-0.05 mm), inferred (propagated), vision-only (0.1-0.5 mm at best, HYPOTHESIS), or assumed.

## Recommendations

1. Implement the estimator as a small, deterministic C++/Kotlin module on Ceres (BSD) + Eigen: parameter blocks per feature, whitened residuals, analytic or auto-diff Jacobians, covariance extraction, global chi-square, w-tests. Unit-test it with the worked numbers in this document (they are chosen to be reproducible).
2. Default sigmas: 0.02 mm (good caliper), 0.03 mm (cheap), inflate for inside jaws and plastics (section 2.1), and run the WS-F calibration protocol to replace them with measured values per instrument and per user.
3. Use a caliper-verified board for scale; use the heterogeneity-tested route only as a check or fallback.
4. "Soft to estimate, hard to export", with a visible conflict state; never silently average conflicting information.
5. Have the planner request cheap closure redundancy for the most critical dimensions.
6. Never deform meshes to readings; compare them to the parametric model.
7. Treat the instrument as a nuisance parameter (shared systematic) so sums over readings are not over-confident.
8. Record sigma budgets and the stochastic model assumptions in the exported project file; a future auditor must be able to recompute the uncertainties.

## Verdict by accuracy tier

| Tier | Credible via this fusion approach? | Evidence |
|---|---|---|
| Rough spatial measurement | Yes, trivially | - |
| General 3D scanning (1-2 mm) | Fusion adds nothing here; depends on the scanner | - |
| Hobbyist CAD (~0.5 mm) | Yes for caliper-measured dims; vision-only dims plausible for flat parts (H) | NPL budget; derived 2D budget |
| Functional 3D printing (0.1-0.2 mm) | Yes for directly measured dimensions with U about 0.04-0.05 mm (DERIVED from the NPL budget scaled to cheap calipers); unmeasured dims only if 2D vision reaches ~0.1 mm (H) | S13 |
| Mechanical replacement part (0.02-0.05 mm on mating dims) | **Borderline, and only for directly measured dims under good practice with a good caliper (U = 0.035 mm k = 2 in the NPL example)**; a +-0.03 mm caliper (U about 0.044) or inside-jaw/soft-material readings exceed the lower end of this tier. For H7/g6-type fits, a micrometer or pin gauges are the right instruments, which the app can accept (WS-B) | S13, DERIVED |
| Professional metrology | **No.** No traceable calibration chain, no environmental control, no documented uncertainty process; claims of such accuracy would be unsupported | - |

Phone-only evidence: none of the *numbers* above depend on the phone, which is the point; the phone-dependent parts (2D vision, depth, photogrammetry) are labelled HYPOTHESIS in the companion docs. **Supported:** instrument uncertainty budget (S13, VERIFIED); least-squares/chi-square machinery (standard theory). **Speculation:** the vision sigmas (0.05-0.3 mm), the outlier rate p, the hand-technique error terms, and any end-to-end claim about final model accuracy without a validation campaign.

## Open questions / unverified

- Real BLE caliper models and their *specified* accuracy (WS-B); the +-0.03 mm figure for cheap calipers is a common claim, not verified here. Mitutoyo's datasheet MPE was not opened (only distributor listings).
- Whether operator alignment errors (cosine, Abbe, jaw force) are well described by sigma + small outlier probability; needs the WS-F user study.
- Magnitudes of soft-material jaw-force error and depth-rod error: HYPOTHESIS.
- JCGM 101 (Monte Carlo) and Baarda data snooping were not opened this session; stated from standard practice.
- Solver numerics (rank decisions, conditioning with mixed units) not prototyped; the shell became unavailable late in the session, so none of the worked numbers were checked by running code. They were checked by hand twice; unit tests should confirm them (Recommendation 1).
- Whether to model correlation between ARCore pose errors and depth errors: not studied.
