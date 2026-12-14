# Métrologie

<img src="assets/icon/png/metrologie-icon-192.png" alt="Métrologie icon: a caliper gripping a part" width="96" align="right">

*Precision measurement meets spatial computing.*

An open-source, Android-native assistant for reverse-engineering physical parts with a Bluetooth digital caliper: it works out which measurements a part needs, guides you through taking them, records every reading with its provenance and uncertainty, and exports an editable parametric model or a printable file.

> **Status: pre-release.** The phone-case path (Home, wizard, Measure, STL/OpenSCAD export, photo sketch) is built and installed on the owner's Pixel 10 Pro Fold; see [docs/STATUS.md](docs/STATUS.md). **No printed case, no real-photo test and no live online-lookup call yet.** One real caliper has been used: see **Hardware** below. Phase 0 research is complete (`docs/`). The app builds and is unit-tested on the JVM: planner/estimator, instrument drivers, project store, exporters, Compose UI, a CameraX viewfinder and an experimental fiducial-board detector. **Hardware:** a GemRed Bluetooth caliper in keyboard (HID) mode has typed readings into a Pixel 10 Pro Fold ([results](docs/results/2026-12-11-gemred-hid.md)); through the app, only the refusal of an inch-mode press is recorded, and the owner reports (2026-12-13) that the caliper connects and works. A millimetre reading confirmed into a project is not yet recorded. No other caliper or driver has met hardware. The board detector has had one short device session ([results](docs/results/2026-12-11-board-print-and-inch-check.md)). All uncertainties are placeholders and no accuracy is claimed until the Phase 0b experiments (`docs/EXPERIMENTS.md`); the first caliper session is scripted in `docs/THURSDAY_RUNBOOK.md`.

## The problem

Someone with a digital caliper and a phone wants a 3D-printable case that fits a real object, without learning CAD and without trusting numbers nobody checked. Métrologie takes the caliper readings (typed, or sent by the caliper's data button), and produces a printable STL and an OpenSCAD script, keeping every reading's provenance. (A photo sketch for cut-outs exists in the app and in the export library, but the app does not yet pass the sketch to the export.) Full statement: [docs/PROBLEM.md](docs/PROBLEM.md). Where we are: [docs/STATUS.md](docs/STATUS.md).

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

Not yet open. See [docs/OPEN_QUESTIONS.md](docs/OPEN_QUESTIONS.md) and [AGENTS.md](AGENTS.md).
