# Phase 0 Research Overview

Date: 2026-12-06. This is the entry point to the research. Start with [DECISION_MEMORANDUM.md](DECISION_MEMORANDUM.md) for conclusions; this file maps where evidence lives and how it was produced.

## Method

- **Wave 1:** seven independent research workstreams (A–G) run in parallel, each writing its own docs, a sources table and a summary. Rules in [workstreams/_RULES.md](workstreams/_RULES.md): evidence labels (VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE), no trust in READMEs, read-only shallow clones, no invented facts.
- **Synthesis:** [SYNTHESIS.md](SYNTHESIS.md) records convergent findings, contradictions between workstreams and the decision baseline.
- **Wave 2:** three passes (architecture/data/ADRs; UX; experiments/MVP/roadmap/risks/backlog) that challenged the baseline; accepted amendments are SYNTHESIS §7.
- **Limits:** no code was run and no hardware touched. The shell failed (disk full) late in most workstreams, so some source inspection became documentation fetches or search summaries. Reddit, Google Scholar, GitLab and Codeberg were not searchable. Wave 2 checked consistency, not truth.

## Where to find things

| Question | Document |
|---|---|
| Does this already exist? | [COMPETITIVE_LANDSCAPE.md](COMPETITIVE_LANDSCAPE.md), [RELATED_PROJECTS.md](RELATED_PROJECTS.md), [PRIOR_ART.md](PRIOR_ART.md) |
| Which calipers/protocols? | [HARDWARE_COMPATIBILITY.md](HARDWARE_COMPATIBILITY.md), [BLUETOOTH_PROTOCOLS.md](BLUETOOTH_PROTOCOLS.md) |
| ARCore, XR, Pixel, GrapheneOS | [ANDROID_XR.md](ANDROID_XR.md), [GRAPHENEOS_COMPATIBILITY.md](GRAPHENEOS_COMPATIBILITY.md), [SPATIAL_ANNOTATIONS.md](SPATIAL_ANNOTATIONS.md), [OBJECT_TRACKING.md](OBJECT_TRACKING.md) |
| Recognition, reconstruction, fusion | [FEATURE_RECOGNITION.md](FEATURE_RECOGNITION.md), [RECONSTRUCTION_OPTIONS.md](RECONSTRUCTION_OPTIONS.md), [MEASUREMENT_FUSION.md](MEASUREMENT_FUSION.md) |
| Planner, solvers, CAD | [MEASUREMENT_PLANNER.md](MEASUREMENT_PLANNER.md), [CONSTRAINT_ENGINE.md](CONSTRAINT_ENGINE.md), [CAD_INTEGRATION.md](CAD_INTEGRATION.md) |
| Tracking, fixtures, calibration, validation | [INSTRUMENT_TRACKING.md](INSTRUMENT_TRACKING.md), [PRINTABLE_FIXTURES.md](PRINTABLE_FIXTURES.md), [CALIBRATION.md](CALIBRATION.md), [VALIDATION.md](VALIDATION.md) |
| Licensing, privacy, companion | [LICENSING_AND_PRIVACY.md](LICENSING_AND_PRIVACY.md), [LINUX_COMPANION.md](LINUX_COMPANION.md) |
| Architecture and data | [ARCHITECTURE.md](ARCHITECTURE.md), [DATA_MODEL.md](DATA_MODEL.md), [PROJECT_FORMAT.md](PROJECT_FORMAT.md), [adr/](adr/) |
| UX | [VIEWFINDER_UX.md](VIEWFINDER_UX.md), [UX_WORKFLOWS.md](UX_WORKFLOWS.md), [GUIDED_METROLOGY.md](GUIDED_METROLOGY.md) |
| What to build and test | [EXPERIMENTS.md](EXPERIMENTS.md), [MVP.md](MVP.md), [ROADMAP_RESEARCH.md](ROADMAP_RESEARCH.md), [TECHNICAL_RISKS.md](TECHNICAL_RISKS.md), [OPEN_QUESTIONS.md](OPEN_QUESTIONS.md), [BACKLOG.md](BACKLOG.md) |
| Sources | [SOURCES.md](SOURCES.md), [sources/](sources/) |

## Headline findings

1. No product, repo or paper found combining Bluetooth calipers, phone camera, AR guidance and constraint-based CAD (moderate confidence; see limits).
2. The caliper supplies dimensions; phone sensing cannot approach its accuracy. No verified sub-millimetre phone-only evidence exists for small parts; ARCore depth cannot see holes/slots on parts under ~100 mm.
3. A printed fiducial board is the datum; ARCore is optional, proprietary and unproven on GrapheneOS Pixel 10.
4. Cheap "Bluetooth calipers" are mostly BLE HID keyboards. Sylvac is the only documented GATT family; an ESP32 adapter is the hackable fallback.
5. The measurement planner is an identifiability problem on parametric templates; sketch solvers are the wrong core but useful as oracles.
6. AGPL-3.0-or-later works except for the proprietary ARCore binary; flavour split and a §7 permission are needed; legal review recommended.
7. Learned scan-to-CAD is research-only and licence-blocked.

## Research dates

All research: 2026-12-06 (single day; sources accessed that date unless stated). Re-check fast-moving items (Blind-Calipers, 3d-recon, ScanDot, Jetpack XR, GrapheneOS ARCore status, Google developer verification) before relying on them.
