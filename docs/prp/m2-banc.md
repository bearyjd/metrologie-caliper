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
