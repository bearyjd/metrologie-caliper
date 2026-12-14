# PRP M8: Standard hardware proposals

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
Users re-measure standard features and mistype.

## Approach
Sourced table (cite each row; prefer bd_warehouse data, Apache-2.0, with attribution). Offer 'this looks like ...' proposals; accepting records a USER_ASSUMPTION beside the reading.

## Interfaces
`Proposal(kind, nominal, source)`.

## Test plan
No proposal without source; no value changes without acceptance.

## Risks
Wrong snap on a non-standard part.
