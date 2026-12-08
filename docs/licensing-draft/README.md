# Licensing draft (unmerged; nothing here takes effect)

This branch prepares the files the owner's decisions would need. It is deliberately a draft pull request that stays unmerged until the owner answers OQ-19 (DCO or CLA) and OQ-20 (licence set), and a lawyer has read the section 7 permission (OQ-33).

| File | Purpose | Before merging |
|---|---|---|
| `LICENSE` (root) | Verbatim GNU AGPL v3 text, fetched from gnu.org on 2026-12-08 (sha256 `0d96a4ff68ad6d4b6f1f30f713b18d5184912ba8dd389f86aa7710db079abcb0`; 661 lines) | Owner confirms AGPL-3.0-or-later (OQ-20) |
| `NOTICE` (root) | Copyright line (blank on purpose) and the ARCore section 7 permission text from LICENSING_AND_PRIVACY §3.4 | Owner fills the copyright holder; legal review of the permission |
| `CONTRIBUTING.md` (root) | DCO sign-off instructions | Owner chooses DCO over CLA (OQ-19) |
| `dco-check.sh`, `dco.yml` (here) | DCO sign-off check for pull requests | Move `dco.yml` to `.github/workflows/`; existing history is unsigned, so decide whether it applies from a cut-off commit |
| `docs/adr/0012-licence-confirmation-draft.md` | Records the decision once made | Set status Accepted or replace |

## What is not decided here

- Whether it is DCO or a CLA, which licence tiers the libraries get, the copyright holder's name, and whether the `arcore` binary can ever be released (ADR-0008 gates that on legal review).
- Per-file SPDX headers and per-tier LICENSE files (MPL-2.0 libraries, Apache-2.0 schemas, CC/CERN docs and fixtures) are not added; they follow OQ-20.

## Recommendations

1. Confirm AGPL-3.0-or-later and DCO (the documented defaults) before any outside contribution, so the section 7 permission never needs contributor consent later.
2. Get the permission text read by a lawyer before any `arcore` binary release; `foss` does not depend on it.
3. Apply the DCO check from a cut-off commit instead of rewriting history.

## Open questions / unverified

- Whether the permission text is legally sufficient (HYPOTHESIS), and whether an app-bundled ARCore AAR could fall under the AGPL system-library exception.
- The correct copyright holder and year.
- Whether pseudonymous sign-offs are acceptable.
