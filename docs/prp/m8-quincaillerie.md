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

## Amendments after the plan review (2026-12-14; these override the text above)
- An accepted proposal exports as ASSUMED with nominal, reading and difference recorded; it is never reported as MEASURED.

## As built (2026-12-14)
- `StandardHardware` (`core:model`): 42 clearance-hole and 62 tapping-hole values for M1.6 to M12, and the bore and outside diameter of 31 ball bearings, from bd_warehouse ([sources](../sources/bd_warehouse-2026-12-14.md)). `Proposal` also carries the reading and the difference.
- Accepting records a `STANDARD_SIZE` assumption proposed by `USER_ASSUMPTION` (DECISIONS D14). Session commands `AcceptStandardSize` and `RemoveStandardSize`; a `:banc` job may name sizes. No app UI, so no one is shown a proposal yet.
- A size follows its capture through Undo while the value is the same. A size that stops applying is said in the view and in the exported files.
- Only diameter readings take a size. Hole spacings, nuts across flats, screws, washers and threads are not covered.
- Not verified: nothing was printed, sliced or calibrated; the window rests on PLACEHOLDER sigmas, so what is offered will change when they are measured.
