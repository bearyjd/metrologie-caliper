# Métrologie

*Precision measurement meets spatial computing.*

An open-source, Android-native assistant for reverse-engineering physical parts with a Bluetooth digital caliper: it works out which measurements a part needs, guides you through taking them, records every reading with its provenance and uncertainty, and exports an editable parametric model or a printable file.

> **Status: Phase 0 (research and architecture) — no application code yet.** Everything here is documentation. Nothing has been built, run on a phone, or tested on hardware; all accuracy figures are estimates to be replaced by experiments.

## The idea

Point a phone at a part, follow the on-screen guidance, take the caliper readings it asks for, and end up with a dimensionally honest CAD model. Phase 0 research changed the plan's emphasis:

- **The caliper provides the dimensions.** Phone sensing cannot match it, so vision's job is identifying the part, laying out guidance and associating readings with features.
- **A printed fiducial board is the datum** for any camera layer. ARCore is optional.
- **A planner decides what to measure** from parametric templates (plate with holes, block, cylinder, bracket, slot), tracks what is *determined* versus *verified*, and flags redundant or conflicting readings.

The first release is a guided measurement notebook with a planner and exporter (OpenSCAD / CadQuery / build123d scripts, DXF/SVG, STL, 3MF, JSON/CSV). Scanning, automatic recognition and caliper tracking are later, gated layers.

## Where to start

| If you want… | Read |
|---|---|
| The conclusions and the 23 answers | [docs/DECISION_MEMORANDUM.md](docs/DECISION_MEMORANDUM.md) |
| How the research was done and where things are | [docs/RESEARCH.md](docs/RESEARCH.md) |
| What the MVP is | [docs/MVP.md](docs/MVP.md) |
| What to test first | [docs/EXPERIMENTS.md](docs/EXPERIMENTS.md) |
| The architecture and decisions | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/adr/](docs/adr/) |
| The work backlog | [docs/BACKLOG.md](docs/BACKLOG.md) |
| The original brief | [docs/PHASE0_BRIEF.md](docs/PHASE0_BRIEF.md) |

## Principles

Open source, Android-native (Kotlin/Compose), local-first and offline-capable, no mandatory cloud or account, modular instrument drivers, GrapheneOS-friendly, preserved measurement provenance, and honesty about accuracy: a caliper displaying 0.01 mm does not make the model accurate to 0.01 mm.

## Licence

**Not yet chosen.** Phase 0 recommends AGPL-3.0-or-later for the app and companion, but a `LICENSE` file is deliberately not added until the contribution policy (DCO or CLA) and the ARCore additional-permission question are settled; see [docs/LICENSING_AND_PRIVACY.md](docs/LICENSING_AND_PRIVACY.md). Until a licence file exists, all rights are reserved by default.

## Contributing

Not yet open. See [docs/OPEN_QUESTIONS.md](docs/OPEN_QUESTIONS.md) and [AGENTS.md](AGENTS.md).
