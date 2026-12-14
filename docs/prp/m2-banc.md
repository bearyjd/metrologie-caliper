# PRP M2: Headless replay runner

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
Nothing drives keystrokes through ProjectSession to an export bundle.

## Approach
JVM Gradle module `:banc` (tools/banc). A replay `InstrumentFactory` feeds a trace to `HidWedgeDecoder`; a script file names template, discrete choices and jaw mode per reading; the runner confirms each capture and exports. Keeps the injected clock in step with frame stamps.

## Interfaces
`banc --job job.json --trace t.jsonl --out dir`. Job: template, discrete, steps [{item or parameter, jawMode}].

## Test plan
Fixtures for block, cylinder, plate built from synthetic traces (labelled synthetic). Exported parameter values equal the typed values. A refused (inch-like) burst makes the run fail loudly.

## Risks
Planner order may differ from trace order: the job assigns captures to named items. Synthetic timing is invented and says so.

## Amendments after the plan review (2026-12-14; these override the text above)
- A synthetic trace must yield a synthetic project: readings are `SIMULATED`, never `INSTRUMENT`; a test asserts no synthetic run emits an instrument reading. Captured traces record that confirmation was automated.
- Use the same export entry point as the app (`UserEvent.Export`), so both write the same bundle.
- Each fixture carries hand-written expected features (hole centres, diameters, step positions), derived from the typed values and not from the exporter.
- Units: the job declares the caliper unit mode (mm only). The HID refusal rule stays the decoder's; where an inch string is a well-formed millimetre string, user confirmation is the only protection.
