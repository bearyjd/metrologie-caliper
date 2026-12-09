# Licensing draft (unmerged; nothing here takes effect until merged)

The owner decided on 2026-12-08: OQ-19 = DCO, OQ-20 = AGPL-3.0-or-later for the application tier, copyright holder Ventoux Advisory (2026). This draft pull request stays unmerged until the owner says to merge it; the owner reports a lawyer found the section 7 permission language legally sufficient (the review is not stored here; ask the owner to file a copy or a dated note if the `arcore` binary release needs the evidence).

| File | Purpose | Before merging |
|---|---|---|
| `LICENSE` (root) | Verbatim GNU AGPL v3 text, fetched from gnu.org on 2026-12-08 (sha256 `0d96a4ff68ad6d4b6f1f30f713b18d5184912ba8dd389f86aa7710db079abcb0`; 661 lines) | Decided (OQ-20) |
| `NOTICE` (root) | Copyright line (blank on purpose) and the ARCore section 7 permission text from LICENSING_AND_PRIVACY §3.4 | Holder filled; permission wording reviewed by the owner's lawyer (reported) |
| `CONTRIBUTING.md` (root) | DCO sign-off instructions | Decided (OQ-19) |
| `scripts/dco-check.sh`, `.github/workflows/dco.yml` | DCO sign-off check for pull requests (bot authors exempt) | In force from the PR that added it; only each PR's own commits are checked, so the earlier unsigned history is unaffected |
| `docs/adr/0012-licence-confirmation-draft.md` | Records the decision once made | Accepted |

## What is not decided here

- Which licence tiers the libraries, specs, docs and fixtures get, and whether the `arcore` binary can ever be released (ADR-0008 gates that on legal review).
- Per-file SPDX headers and per-tier LICENSE files (MPL-2.0 libraries, Apache-2.0 schemas, CC/CERN docs and fixtures) are not added; they follow OQ-20.

## Recommendations

1. Confirm AGPL-3.0-or-later and DCO (the documented defaults) before any outside contribution, so the section 7 permission never needs contributor consent later.
2. Keep a dated copy or note of the lawyer's review outside the public repo; `foss` does not depend on it.
3. Apply the DCO check from a cut-off commit instead of rewriting history.

## Open questions / unverified

- Whether the lawyer's review also covered Google's ARCore terms of service for redistribution inside an AGPL APK, and the AGPL system-library exception; the report says only that the permission language is sufficient.
- Whether pseudonymous sign-offs are acceptable.
