# ADR-0012: Licence confirmation and contribution terms

Date: 2026-12-08. Related: ADR-0008, OQ-19, OQ-20, OQ-33.

## Status

Accepted by the owner on 2026-12-08 for OQ-19 (DCO) and OQ-20 (AGPL-3.0-or-later for the application tier), with copyright holder "Ventoux Advisory" (legal name given by the owner). Takes effect when the draft branch is merged. It confirms ADR-0008 and does not supersede it. The owner reports that a lawyer reviewed the section 7 permission language and found it legally sufficient (2026-12-08; the review itself is not in the repo, and its scope beyond the wording is not recorded). Not yet decided: library-tier, spec, docs and fixture licences (ADR-0008 candidates).

## Context

ADR-0008 proposed AGPL-3.0-or-later with DCO and an ARCore section 7 permission, and said no `LICENSE` file exists until the owner confirms. The files for that decision are prepared in `docs/licensing-draft/` and the repository root (LICENSE, NOTICE, CONTRIBUTING.md) on an unmerged branch.

## Decision

1. The application, viewfinder, Android adapters and companion are AGPL-3.0-or-later (`LICENSE`), with the section 7 ARCore permission in `NOTICE`.
2. Contributions use DCO sign-off (inbound = outbound), checked in CI from a cut-off commit.
3. Library tiers, specs, docs and fixtures follow ADR-0008 and get their own LICENSE files after OQ-20.

## Consequences

Positive: the section 7 permission can be granted by the maintainer alone because every contribution is under the same licence from the start. Negative: DCO adds a sign-off step for every commit, existing commits are unsigned, and the permission text still needs legal review.

## What would reverse this

The owner chooses a CLA (then replace CONTRIBUTING.md and drop the DCO check), a different licence (then replace LICENSE and NOTICE), or legal review rejects the permission text (then the `arcore` flavour stays source-only).
