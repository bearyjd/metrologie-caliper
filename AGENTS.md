# AGENTS.md

Guidance for coding agents and contributors working in this repository.

## State of the project

Phase 0 (research and architecture). There is **no production code**. Do not start application implementation until the owner has reviewed `docs/DECISION_MEMORANDUM.md` and approved Phase 0b (`docs/EXPERIMENTS.md`). Small disposable feasibility prototypes are allowed if they follow an experiment in `docs/EXPERIMENTS.md` and live outside any production module.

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
- **Privacy.** No network in the `airgap` build; BLE with `neverForLocation`; no location permission; strip EXIF on share-export; no analytics.
- **Untrusted code.** Clone third-party repos shallow into a fresh directory outside the project, read only, never run their scripts. Do not paste downloaded content into the repo.
- **Docs.** Substantive content only; end research docs with "Recommendations" and "Open questions / unverified". Record sources in `docs/sources/` with access dates.
- **Owner decisions pending** (`docs/OPEN_QUESTIONS.md`): hardware owned, purchase budget, DCO vs CLA, licence confirmation, template priority, sandboxed Google Play on the test Pixel, companion wanted or not. Do not guess these.
- **Commits.** Small, reviewable; no secrets; no generated caches (`graft/` is ignored).
