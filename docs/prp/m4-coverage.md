# PRP M4: Export coverage

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
Five template families can be measured but not exported; plates other than 2x2 are refused.

## Approach
Geometry and script writers per family: NxM plate, hollow and blind cylinder, stepped shaft (revolve), L-bracket (extruded profile), slot plate. Bridge mappings for engine names.

## Interfaces
New `PartGeometry` subclasses; `supportedTemplates` grows.

## Test plan
Per template: distinct values for every parameter appear in geometry; mesh validates; analytic volume matches mesh within chord tolerance; atelier builds it.

## Risks
Triangulating faces with holes or slots; templates' parameter semantics must be read from `Templates.kt`, not guessed.

## Amendments after the plan review (2026-12-14; these override the text above)
- One family per PR, each with its own `banc` fixture (depends on M2 and M3). Mesh and build123d only; CadQuery and OpenSCAD for new families wait for a CI job that runs them. Order: NxM plate, hollow cylinder, slot plate, stepped shaft, L-bracket.
