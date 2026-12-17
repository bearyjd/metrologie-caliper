# ADR-0016: Three tabs and a one-question-per-screen wizard

Status: **Proposed** (implemented in PRs #61-#64; owner has not yet accepted). Date 2026-12-14. Supersedes nothing; changes the navigation described in ARCHITECTURE and UX_WORKFLOWS (five tabs).

## Context

The five-tab app (Projects, Measure, Camera, Devices, Export) and the nine-dialog phone-case start made the one task that matters (phone case from caliper readings) hard to find and follow (owner: "this is so confusing"). See PROBLEM.md. Structure and flow ideas were taken from the xr3d app's public README (Apache-2.0; ideas only, no code copied; see `docs/sources/xr3d-readme-2026-12-14.md`).

## Decision

1. Three destinations: **Home** (one hero card "Make a phone case" plus recent projects), **Library** (projects), **Settings** (the former Measure, Devices, Camera and Export screens as plain rows under Tools).
2. The phone-case start is a full-screen **wizard**, one question per screen, step dots, one primary button, a Back button. Typed sizes remain USER_ASSUMPTION priors; caliper readings replace them.
3. Material 3, indigo accent, dynamic colour off. Green is reserved for confirmed readings. Min target 48 dp, primary button 56 dp.
4. No change to session rules, value classes or template hash.

## Consequences

Tools stay reachable but are no longer top-level. Later PRs (UI_PLAN 5b-12) add the live readout, pairing, cut-out step, preview and result screen. Screenshot-test tooling for AGP 9.2.0 is unverified; semantics tests and previews are the fallback.

## Update 2026-12-17

No decision changed. As built, the wizard has five steps (name, size, caliper, cut-outs, start) with a sixth dot on the measure screen, and the tab bar is hidden only on the measure screen; see the "As built" section of [UI_PLAN.md](../UI_PLAN.md). The ADR fixes no step count, so nothing here is superseded.

## Recommendations

Accept once the owner has completed the wizard on the device and found it easier.

## Open questions / unverified

Whether three tabs is right for later templates; whether users find the tools under Settings.
