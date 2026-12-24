# Métrologie

<img src="assets/icon/png/metrologie-icon-192.png" alt="Métrologie icon: a caliper gripping a part" width="96" align="right">

*Precision measurement meets spatial computing.*

An open-source, Android-native assistant for reverse-engineering physical parts with a Bluetooth digital caliper: it works out which measurements a part needs, guides you through taking them, records every reading with its provenance and uncertainty, and exports an editable parametric model or a printable file.

> **Status: early version.** Signed APKs are published under [Releases](https://github.com/ventouxlabs/metrologie-caliper/releases), which Obtainium can follow; while that page is empty, build from source. The phone-case path (Home, wizard, Measure, STL/3MF/OpenSCAD export), a photo sketch for cut-outs and "Photograph something" (tap an outline, finish with the caliper) are built and unit-tested, and parts of them have run on the owner's Pixel phones with typed readings. A Bluetooth caliper in keyboard mode was tried once; no other caliper has run. **No case has been printed, every uncertainty is a placeholder, no accuracy or fit is claimed, and no live online-lookup call has been made.** Details, with what was seen on a device and what was not: [docs/STATUS.md](docs/STATUS.md). New here: [docs/FIRST_DAY.md](docs/FIRST_DAY.md).

## The problem

Someone with a digital caliper and a phone wants a 3D-printable case that fits a real object, without learning CAD and without trusting numbers nobody checked. Métrologie takes the caliper readings (typed, or sent by the caliper's data button), optionally a photo for cut-outs, and produces a printable STL and an OpenSCAD script, keeping every reading's provenance. Full statement: [docs/PROBLEM.md](docs/PROBLEM.md). Where we are: [docs/STATUS.md](docs/STATUS.md).

## Build

```sh
. scripts/env.sh                        # JDK 17 + Android SDK paths (edit for your machine)
./gradlew check :app:assembleFossDebug  # APK: app/build/outputs/apk/foss/debug/
adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
```

## The idea

Point a phone at a part, follow the on-screen guidance, take the caliper readings it asks for, and end up with a dimensionally honest CAD model. Phase 0 research changed the plan's emphasis:

- **The caliper provides the dimensions.** Phone sensing cannot match it, so vision's job is identifying the part, laying out guidance and associating readings with features.
- **A printed fiducial board is the datum** for any camera layer. ARCore is optional.
- **A planner decides what to measure** from parametric templates (plate with holes, block, cylinder, bracket, slot), tracks what is *determined* versus *verified*, and flags redundant or conflicting readings.

The first release is a guided measurement notebook with a planner and exporter (OpenSCAD / CadQuery / build123d scripts, DXF/SVG, STL, 3MF, JSON/CSV). Scanning, automatic recognition and caliper tracking are later, gated layers.

## Where to start

| If you want… | Read |
|---|---|
| To use the app for the first time | [docs/FIRST_DAY.md](docs/FIRST_DAY.md) |
| Which calipers work | [docs/INSTRUMENT_SUPPORT.md](docs/INSTRUMENT_SUPPORT.md) |
| What the app claims and does not | [docs/CLAIMS.md](docs/CLAIMS.md) |
| What the app stores, sends and may access | [docs/PRIVACY.md](docs/PRIVACY.md) |
| How a release is made | [docs/RELEASING.md](docs/RELEASING.md) |
| How to install it, and the F-Droid and developer-verification status | [docs/DISTRIBUTION.md](docs/DISTRIBUTION.md) |
| The conclusions and the 23 answers | [docs/DECISION_MEMORANDUM.md](docs/DECISION_MEMORANDUM.md) |
| How the research was done and where things are | [docs/RESEARCH.md](docs/RESEARCH.md) |
| What the MVP is | [docs/MVP.md](docs/MVP.md) |
| What to test first | [docs/EXPERIMENTS.md](docs/EXPERIMENTS.md) |
| The architecture and decisions | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [docs/adr/](docs/adr/) |
| The problem and current status | [docs/PROBLEM.md](docs/PROBLEM.md), [docs/STATUS.md](docs/STATUS.md) |
| The UI plan | [docs/UI_PLAN.md](docs/UI_PLAN.md) |
| The work backlog | [docs/BACKLOG.md](docs/BACKLOG.md) |
| The original brief | [docs/PHASE0_BRIEF.md](docs/PHASE0_BRIEF.md) |

## Principles

Open source, Android-native (Kotlin/Compose), local-first and offline-capable, no mandatory cloud or account, modular instrument drivers, GrapheneOS-friendly, preserved measurement provenance, and honesty about accuracy: a caliper displaying 0.01 mm does not make the model accurate to 0.01 mm.

## Licence

The application is licensed under the **GNU AGPL v3 or later** (see `LICENSE`), Copyright (C) 2026 Ventoux Advisory, with an additional permission for the ARCore client library in `NOTICE` (used only by the `arcore` flavour; `foss` contains no ARCore code). Contributions use DCO sign-off; see `CONTRIBUTING.md` and [ADR-0012](docs/adr/0012-licence-confirmation-draft.md). Library, specification, documentation and fixture tiers are not yet separately licensed (open under OQ-20); see [docs/LICENSING_AND_PRIVACY.md](docs/LICENSING_AND_PRIVACY.md) and ADR-0008.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md): contributions need a DCO sign-off on every commit (`git commit -s`, checked in CI), and a pull request needs green CI and an adversarial review before merge. Rules for working in this repository are in [AGENTS.md](AGENTS.md); decisions that are still the owner's are in [docs/OPEN_QUESTIONS.md](docs/OPEN_QUESTIONS.md).
