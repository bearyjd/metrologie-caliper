# AGENTS.md

Guidance for coding agents and contributors working in this repository.

## State of the project

Phase 0 research is complete (`docs/DECISION_MEMORANDUM.md`). **On 2026-12-07 the owner approved building the application ahead of the Phase 0b hardware experiments** (the caliper arrives Thursday 2026-12-10). Implementation follows `docs/BACKLOG.md` and `docs/ARCHITECTURE.md`; throwaway spikes still live in `/spikes/`, not in app modules. Everything built before the experiments uses *placeholder* uncertainties and must say so (`PLACEHOLDER` uncertainty class, ADR-0001); no accuracy claim until Exp 20 has run.

### Build

```sh
. scripts/env.sh                       # local JDK 17 + Android SDK paths (machine-specific)
./gradlew check :app:assembleFossDebug # all unit tests, architecture checks, debug APK
```

Gradle 9.8.1, AGP 9.4.1, Kotlin 2.5.0, compileSdk 37.1, minSdk 31. Domain modules are Kotlin Multiplatform with only the `jvm()` target and convention plugin `metrologie.kmp` (fails `check` if `commonMain` imports `android.`, `java.` or `javax.`). Android modules use `metrologie.android.library|compose`. Kotlin package root: `io.github.bearyjd.metrologie` (the application id is `com.ventouxlabs.metrologie`, OQ-24).

Current status and the problem statement: `docs/STATUS.md` and `docs/PROBLEM.md`.

## Read before working

1. `docs/DECISION_MEMORANDUM.md` — conclusions.
2. `docs/SYNTHESIS.md` §6–7 — the decision baseline and accepted amendments (supersede the brief where they differ).
3. `docs/adr/` — proposed architecture decisions. Do not contradict one silently; write a new ADR that supersedes it.
4. The task's own docs (`docs/BACKLOG.md` item, then the detail doc it cites).

## Rules

- **Evidence discipline.** Label claims VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE. Never present a hypothesis (e.g. an accuracy figure) as a result. Replace placeholder uncertainties with measured ones, citing the experiment.
- **Never invent** URLs, versions, specs, licences or benchmark numbers. "Not found" is valid.
- **Measurement honesty.** Preserve raw readings and provenance. Keep the four value classes ESTIMATED / MEASURED / INFERRED / ASSUMED separate from source, confirmation and model status (`docs/DATA_MODEL.md`). "Determined" is not "verified". Display resolution is not accuracy.
- **Licences.** Do not copy code from unlicensed or incompatible projects (see `docs/LICENSING_AND_PRIVACY.md`: e.g. `Bluetooth-Calipers` has no licence; CAD-Recode, Text2CAD, Point2CAD, Depth Anything V2 Base/Large/Giant are non-commercial). Do not vendor Sylvac libraries or PDFs (only their MIT sample code). Run OpenSCAD only as a separate process. Keep GMS/ARCore/ML Kit out of the `foss` flavour.
- **Architecture.** Kotlin for app logic; planner/estimator is a pure Kotlin/JVM module with no Android dependencies, written to Kotlin Multiplatform discipline (no `java.*` in common code, no `BigDecimal`). Native code only where justified; any `.so` must be 16 KB page-aligned. Acceptance tests target the `foss` flavour and `MarkerOnlyPerception`.
- **Privacy.** No network code and no `INTERNET` permission in the `foss` flavour (the opt-in online phone lookup lives only in the `arcore` flavour, ADR-0014; there is no separate `airgap` build); BLE with `neverForLocation`; no location permission; strip EXIF on share-export; no analytics.
- **Untrusted code.** Clone third-party repos shallow into a fresh directory outside the project, read only, never run their scripts. Do not paste downloaded content into the repo.
- **Docs.** Substantive content only; end research docs with "Recommendations" and "Open questions / unverified". Record sources in `docs/sources/` with access dates.
- **Owner decisions pending** (`docs/OPEN_QUESTIONS.md`): hardware owned, purchase budget, the licence tiers beyond the application (DCO and AGPL-3.0-or-later for the application are decided, OQ-19/OQ-20), template priority, sandboxed Google Play on the test Pixel, companion wanted or not. Do not guess these.
- **Commits.** Small, reviewable; no secrets; no generated caches (`graft/` is ignored).
