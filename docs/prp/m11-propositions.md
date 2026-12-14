# PRP M11: Proposal interface

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
No safe way to take AI suggestions.

## Approach
`ProposalSource` interface, off by default, on-device first; cloud only behind the existing ADR-0014 consent.

## Interfaces
`propose(context): List<Proposal>`.

## Test plan
A proposal cannot determine a parameter.

## Risks
Hallucinated dimensions.

## Amendments after the plan review (2026-12-14; these override the text above)
- Cloud proposals need a new ADR and per-upload consent; ADR-0014 does not cover them. No network code in `foss`.
