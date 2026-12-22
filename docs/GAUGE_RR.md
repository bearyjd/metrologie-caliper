# Gauge R&R (BACKLOG E7-4, computation part)

How `:calibration` computes gauge repeatability and reproducibility for one operator across sessions. No study has been run: there are no readings and no result yet. Nothing here is an accuracy statement.

## Design and data

Parts crossed with sessions, one operator, one caliper, `r` readings of every part in every session. VALIDATION §4.1 (PLAUSIBLE) suggests sessions on different days with a re-grip for each reading; "session" then stands where the usual study has "operator". The backlog figure is 10 parts x 3 repeats; the tool accepts any balanced design with at least 2 parts and 2 repeats.

CSV: header `part,session,reading_mm` (any order), one row per reading, decimal point, no quoted fields.

```sh
./gradlew :calibration:analyseGaugeRr -Pcsv=readings.csv
TOL_MM=0.2 ./gradlew :calibration:analyseGaugeRr -Pcsv=readings.csv   # also %GRR of a tolerance width
```

Randomise the part order in each session and do not look at earlier readings (general study practice; not checked by the tool).

## Formulas

Balanced two-way random-effects model `y = mean + part + session + interaction + repeat error`, with `p` parts, `s` sessions, `r` repeats.

Mean squares (sums of squared deviations of the part, session and cell means, divided by their degrees of freedom):

| Term | Mean square | df |
|---|---|---|
| part | `s r Σ (part mean - grand)^2 / (p-1)` | p-1 |
| session | `p r Σ (session mean - grand)^2 / (s-1)` | s-1 |
| interaction | `r Σ (cell - part mean - session mean + grand)^2 / ((p-1)(s-1))` | (p-1)(s-1) |
| repeatability (MSE) | `Σ (reading - cell mean)^2 / (p s (r-1))` | p s (r-1) |

Derivation of the components: for this model the expected mean squares are `E[MSE] = σ²e`, `E[MSint] = σ²e + r σ²ps`, `E[MSsession] = σ²e + r σ²ps + p r σ²s`, `E[MSpart] = σ²e + r σ²ps + s r σ²p`. Solving for the components:

- repeatability `σ²e = MSE`
- interaction `σ²ps = (MSint - MSE) / r`
- session `σ²s = (MSsession - MSint) / (p r)`
- part `σ²p = (MSpart - MSint) / (s r)`
- reproducibility `σ²s + σ²ps`; gauge R&R = repeatability + reproducibility; total = gauge R&R + part

Negative estimates are set to zero (as Minitab documents, source 1). The interaction is always kept: there is no F test and no pooling, so results can differ from a package that drops an insignificant interaction.

With one session there is no session or interaction term; `σ²p = (MSpart - MSE) / r` and reproducibility is reported as not measured.

- `%GRR = 100 σ_GRR / σ_total` (source 1, "%Study Var")
- `%GRR of tolerance = 100 · 6 σ_GRR / tolerance width` (study variation 6 sd, source 1; the ratio to tolerance is this project's reading of VALIDATION §4.1)
- `ndc = sqrt(2) σ_p / σ_GRR`, truncated, and 1 when below 1 (formula as printed by source 3, truncation rule from source 2)

## Refused input

One part; fewer than 2 readings in a cell; a missing part/session cell or unequal repeat counts; every part reading the same value every time (zero gauge variance, the likely outcome for very repeatable parts on a 0.01 mm display); non-numeric or non-finite values.

## Checks

`GaugeRrTest` has a hand-worked 2 x 2 x 2 example, a hand-worked 4 x 3 x 2 example whose interaction mean square differs from the repeatability mean square, and the published figures of source 4 (from its printed mean squares; its raw readings were not copied, so the mean-square step is checked by the hand example only).

## Sources

Numbered as cited above; URLs and access date in [sources/gauge-rr-2026-12-22.md](sources/gauge-rr-2026-12-22.md). The AIAG MSA manual was not fetched.

## Recommendations

- Choose parts whose spread is like the tolerance that matters, or quote the tolerance ratio. Gauge blocks from 3 to 100 mm make study-variation %GRR and ndc look good regardless of the caliper.
- Run at least two sessions (three or more is better: with two, the session component rests on 1 degree of freedom).

## Open questions / unverified

- The 10 % / 30 % and ndc >= 5 thresholds are ASSUMED (VALIDATION §4.1; not checked against AIAG).
- No confidence intervals on the components.
- Parts are assumed to share one repeatability variance; a soft printed part and a gauge block may not.
- Not built: capturing the study inside the app and the study itself (needs the caliper, parts and an operator).
