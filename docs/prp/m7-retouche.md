# PRP M7: Deviation report and refine loop

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
Nothing compares the exported model with the readings, or a printed part with the model.

## Approach
Report per parameter: model value, readings that drive it, difference. Second mode: readings of the printed part compared with the model; suggests design offsets, user confirms. Pure Kotlin so banc and app can use it.

## Interfaces
`DeviationReport(rows)`, JSON and Markdown output.

## Test plan
Fixtures: exact model gives zeros; perturbed model flagged.

## Risks
Differences are not errors with placeholder uncertainty; say so.
