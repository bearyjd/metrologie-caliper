# ADR-0022: Extra check readings, and a warning where they are not enough

Date: 2026-12-23. Related: [ADR-0001](0001-caliper-authoritative-dimensions.md), [ADR-0004](0004-own-estimator-kmp.md), MVP AC-09, [MEASUREMENT_PLANNER.md](../MEASUREMENT_PLANNER.md) sections 6.3 and 13, DATA_MODEL I-8.

Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

## Status

Proposed. The owner decided the direction (keep the 95% target, ask for more check readings, warn where that is impractical). The details below are proposals.

## Context

- MVP AC-09 asks that one injected 0.5 mm error is flagged in at least 95% of trials at no more than 1% false alarms, when redundancy exists. With randomly chosen readings, plates whose holes do not share one diameter miss it (as low as 80.8%), and two to four more random readings do not reliably help.
- The planner does not choose at random. With the readings it asks for, some of those plates pass, but others still miss it, and so do stepped shafts of 7 and 8 steps, which pass with random readings. Extra readings chosen for the purpose do help: the first one raises the rate on every variant that misses (DEMONSTRATED on synthetic readings with PLACEHOLDER sigmas; table in MEASUREMENT_PLANNER.md section 13).

## Decision

1. **The 95% and 1% limits stay.** So does the engine's false-alarm budget.
2. **The engine works out how likely a wrong reading is to be flagged** from which readings there are and their sigmas (`GrossErrorCheck.flagProbability`). It is a lower bound: the power of the per-reading test alone, averaged over the readings that anything checks. `VERIFIED` is withheld below 95%, unless redundancy was waived.
3. **The planner adds a sixth stage.** When its usual readings leave the part below 95%, it looks for up to three more checks (`maxExtraChecks`, ASSUMED: more is impractical) that reach it, and asks for them last. It uses techniques not read yet, not repeats.
4. **Where three are not enough, it asks for none and warns.** The warning also stands while a determined part still has extra checks open, so leaving them out is possible but not silent. A reading that is not confirmed yet does not end the warning, because the model and the export do not use it. Nor does pinning a check in the plan: a pin changes the order and is not a reading. While the pinned extra check is open, the warning goes only if the other readings in the plan are enough without it.
5. **The warning is on the Measure, Export and Compare screens and in the export**: in the banner of the drawings, scripts and 3MF, in `export.json` (`weakerCheck`, `weakerCheckStatement`) and in the export result on the screen.
6. **No percentage is shown to the user.** The number depends on PLACEHOLDER sigmas and says nothing about a real caliper.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Repeat the least-checked readings | They helped less than new techniques at the first extra reading on every variant that misses, and lowered the rate on long stepped shafts. The session also keeps one accepted reading per plan item. |
| A fixed list of weak plates | It would miss other sizes, readings taken in another order, waived checks and other sigmas. |
| Simulate in the app | Slower, and the bound is within about one point of the simulated rate near the limit, always on the safe side. |
| Ask for as many checks as it takes | 4 x 3 plates need 4 or 5, on top of 25 or 51. |
| Require 95% for every single reading | AC-09 is an average over readings. On some plates that pass, single readings are flagged much less often. Not decided here. |

## Consequences

- Templates that met the target with the planner's own readings get the same plan and no warning.
- Stepped shafts of 7 and 8 steps get one more reading.
- A part with the lasting warning cannot become `VERIFIED`. Today no part can with an unchecked caliper, because of the PLACEHOLDER sigmas.
- If measured sigmas replace the placeholders, the same rule gives other plans and warnings without a code change.
- The limit of three counts from the current state of the plan. If the readings carry larger sigmas than the plan expected, more than three can be asked for in total.
- The binary STL has no room for the warning in its 80-byte header, and the readings files describe single readings, so neither carries it.

## Open questions / unverified

- Whether three is the right limit for users.
- Whether the average is the right target when one reading is much weaker than the others.
- The rates with measured sigmas (Experiment 20).
