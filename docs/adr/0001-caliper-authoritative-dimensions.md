# ADR-0001: Caliper-authoritative dimensions

Date: 2026-12-06. Deciders: Phase 0 synthesis (wave 2). Related: ADR-0003, ADR-0004, [DATA_MODEL.md](../DATA_MODEL.md) §3.

## Status

Proposed.

## Context

The brief's governing sentence says the viewfinder should "determine what needs to be measured" and the app should "progressively reconstruct an accurate, editable engineering model" (brief §26), and it asks that estimates, readings, inferred values and assumptions be kept distinct (§3, §12). Seven independent wave-1 investigations converged on one reading of this: the caliper supplies the dimensions, and vision supplies identity, association and layout (SYNTHESIS §1).

Evidence:

- No phone-only sensing path has published sub-millimetre accuracy on small mechanical parts: LiDAR-class depth about +-1 cm for objects over 10 cm, photogrammetry 1-5 mm from low-quality sources, monocular metric depth 4-14 percent relative on room scenes (RECONSTRUCTION_OPTIONS §1; WS-D summary).
- A careful caliper measurement has a budgeted expanded uncertainty near +-0.04 mm for metal (HYPOTHESIS, inputs assumed; VALIDATION §2.3, MEASUREMENT_FUSION §2). The NPL worked budget for a 0.02 mm-spec caliper gives U = 0.035 mm (k = 2) (WS-D summary).
- A calibrated near-orthographic 2D photo on a ChArUco board might reach 0.05-0.15 mm in-plane for thin, flat parts (HYPOTHESIS; FEATURE_RECOGNITION §3.2), with extra error terms from face height above the board and hole-edge parallax. This is the only vision route that could approach caliper-class numbers and it is unmeasured.
- Fusion by soft-constraint least squares lets a 0.02 mm reading dominate a 0.2 mm vision prior (8.3 mm vision versus 8.02 mm reading gives 8.023 +- 0.020; MEASUREMENT_FUSION §3.2): the caliper wins numerically anyway.
- The planner's rank and "determined" must not depend on priors, otherwise a good-looking estimate would declare the model constrained (MEASUREMENT_PLANNER §4).

## Decision

1. Every dimension that reaches an export, a "determined" status or an accuracy claim derives from confirmed instrument readings (source `INSTRUMENT` or `MANUAL_ENTRY`) plus explicit, testable user assumptions. Nothing else counts toward rank.
2. Vision, depth and companion results enter the estimator only as `ESTIMATED` priors with a stated sigma and basis. They may propose features, associate readings to features, and give first-guess values. They are never labelled `MEASURED` (DATA_MODEL I-3, I-4, I-8).
3. The four provenance classes ESTIMATED / MEASURED / INFERRED / ASSUMED are first-class, derived from evidence, and visible in the UI, in exports and in the data model, alongside separate `source`, `confirmation` and `ModelStatus` axes.
4. Every instrument uncertainty carries a basis; until a gauge-block `InstrumentCheck` exists the basis is `PLACEHOLDER`, outputs are labelled uncalibrated, and no accuracy class above the roughest is claimed (DATA_MODEL I-6; VALIDATION §1, §7).
5. Product claims stay within VALIDATION tiers T2-T3 for caliper-only data and clearance fits for "replacement parts"; no professional metrology claim.

## Consequences

Positive: the product is useful with no recognition at all (manual and checklist modes, brief §4); honest by construction; the planner is testable on the JVM without a camera; the MVP value does not depend on scanning (SYNTHESIS §1, brief §22).

Negative: the viewfinder cannot "just tell" dimensions; users must take readings. The 8.3 mm visual estimate in the brief's example is plausible only from a calibrated 2D view, so it needs a board and a camera calibration (ARCHITECTURE W2-2). Vision-derived values stay at ESTIMATED even if they turn out accurate, until evidence changes the rule.

Neutral: depth stays useful for coverage hints and plausibility gating (ADR-0003).

## What would reverse this decision

- Experiment (a) of FEATURE_RECOGNITION §3 (gauge plate with drilled holes, calibrated board, phone at 300 and 600 mm) shows vision hole diameter and centre-to-centre at 1 sigma at most 0.1 mm **and** an independent reference with test uncertainty ratio of at least 4:1 confirms it across lighting and materials. Then introduce a distinct `VISION_CALIBRATED` source that may contribute to rank for the supported part classes. It would still not be `MEASURED` without a metrology review.
- A cheap instrument class with documented accuracy better than the caliper's budget becomes drop-in via the driver interface (that extends this ADR rather than reversing it).
- User research showing that guided caliper readings are too slow compared with accepting vision values with a stated uncertainty. In that case the UI policy changes (what is confirmed automatically), not the provenance model.
