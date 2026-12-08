# ADR-0012: Licence confirmation and contribution terms (DRAFT)

Date: 2026-12-08. Related: ADR-0008, OQ-19, OQ-20, OQ-33.

## Status

Draft, **not accepted**. It records what ADR-0008 would become once the owner decides; it does not supersede ADR-0008 and changes nothing until accepted.

## Context

ADR-0008 proposed AGPL-3.0-or-later with DCO and an ARCore section 7 permission, and said no `LICENSE` file exists until the owner confirms. The files for that decision are prepared in `docs/licensing-draft/` and the repository root (LICENSE, NOTICE, CONTRIBUTING.md) on an unmerged branch.

## Decision (proposed, pending owner)

1. The application, viewfinder, Android adapters and companion are AGPL-3.0-or-later (`LICENSE`), with the section 7 ARCore permission in `NOTICE`.
2. Contributions use DCO sign-off (inbound = outbound), checked in CI from a cut-off commit.
3. Library tiers, specs, docs and fixtures follow ADR-0008 and get their own LICENSE files after OQ-20.

## Consequences

Positive: the section 7 permission can be granted by the maintainer alone because every contribution is under the same licence from the start. Negative: DCO adds a sign-off step for every commit, existing commits are unsigned, and the permission text still needs legal review.

## What would reverse this

The owner chooses a CLA (then replace CONTRIBUTING.md and drop the DCO check), a different licence (then replace LICENSE and NOTICE), or legal review rejects the permission text (then the `arcore` flavour stays source-only).
