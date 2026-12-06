# ADR-0008: Licence tiers and the foss / arcore flavours

Date: 2026-12-06. Related: ADR-0002, ADR-0004, [ARCHITECTURE.md](../ARCHITECTURE.md) §5.

## Status

Proposed. No `LICENSE` file is created by this ADR; it requires maintainer confirmation and, for the ARCore permission, legal review.

## Context

The brief prefers AGPL-3.0 "subject to dependency compatibility" and forbids mandatory proprietary services (§3).

Evidence:

- All software candidates examined are permissive, MPL-2.0, LGPL-2.1+, or GPL-3/AGPL-3 (combinable with AGPL-3.0-or-later). The one hard blocker is the proprietary ARCore AAR (`com.google.ar:core`, "ARCore Additional Terms"); the samples are Apache-2.0, the binary is not (LICENSING_AND_PRIVACY §1, §2).
- F-Droid inclusion policy forbids Google Play Services and non-free dependencies without a FLOSS flavour; precedent: an AR app had ARCore removed from F-Droid builds (secondary evidence). Distribution of `foss` through F-Droid and both flavours through GitHub Releases and Obtainium is workable (LICENSING_AND_PRIVACY §3.6, §6).
- Only copyright holders can add a linking exception (GNU FAQ). A DCO and a section 7 permission must exist before the first outside contribution (LICENSING_AND_PRIVACY §3.4).
- Licence traps: OpenMVS AGPL-3.0; ORB-SLAM3, OpenVINS and libslvs GPL-3; OpenSCAD GPLv2 text (treat as GPL-2.0-only, process-only); several repos useful for reference have no licence (do not copy) (LICENSING_AND_PRIVACY §3, WS-B summary).
- Model weights are licensed separately: Depth Anything V2 Base, Large and Giant are CC-BY-NC; DA3 Large and Giant NC; Depth Pro weights research-only; Metric3D weights unlicensed (LICENSING_AND_PRIVACY §4).
- The estimator is ours (ADR-0004), so no GPL solver is linked and an MPL-2.0 library tier is available (LICENSING_AND_PRIVACY §5.2).
- The ARCore section 7 exception's sufficiency, and whether an app-bundled AAR falls under the AGPL "System Libraries" exception, is a legal judgement flagged HYPOTHESIS (LICENSING_AND_PRIVACY Open questions). The flavour split removes the issue for `foss` but the `arcore` APK still combines AGPL code with the proprietary AAR.

## Decision

1. **Application, viewfinder, Android adapters and companion service: AGPL-3.0-or-later**, with **DCO sign-off** (inbound equals outbound) from the first commit, and an **ARCore additional permission under section 7** drafted in the licence header before any external contribution is accepted (draft text in LICENSING_AND_PRIVACY §3.4; legal review required).
2. **Reusable library tier: MPL-2.0 (candidate)** for `core:*`, `engine:*`, `drivers:api`, `drivers:decoders`, and later `tracking`, `geometry`, `export`, `project` if their dependencies are confirmed permissive. These modules may never depend on AGPL-tier modules (ARCHITECTURE §5.1 rule 10). If the solver decision ever selects libslvs, the engine tier becomes AGPL-3.0-or-later instead.
3. **Specifications and schemas** (project format JSON Schemas, driver-profile schema): **Apache-2.0**. Docs CC-BY-SA-4.0; validation data CC-BY-4.0; calibration tables CC0; printable fixtures CERN-OHL-S-2.0 for sources and optional CC-BY-SA-4.0 for exported meshes.
4. **Flavours.** One dimension `spatial` in `:app` only: `foss` (no GMS, no ARCore, no ML Kit, no analytics) and `arcore` (adds `ArCoreSdkPerception`, ARCore declared optional so it falls back to marker-only). Different `applicationId` suffix so both coexist, same signing key. `MarkerOnlyPerception` is the reference path (ADR-0002).
5. **CI gates.** The resolved dependency graph of the `foss` runtime classpath must contain none of `com.google.ar`, `com.google.android.gms`, `com.google.firebase`, `com.google.mlkit`, `com.google.android.play`; an SBOM per flavour is diffed against the SPDX allow-list (MIT, BSD-2/3, Apache-2.0, MPL-2.0, LGPL-2.1+ dynamic only, GPL-3.0+, AGPL-3.0+, CC-BY-4.0, CC0); a `models.lock` lists any bundled weight with licence and hash. No weights are baked in except permissive ones verified from their own LICENSE file (DA-V2 Small, SAM, SAM2, MobileSAM; DA3 variants after verification).
6. **Distribution.** F-Droid for `foss` only; GitHub Releases and Obtainium for both; Google Play optional for `arcore`. **Legal review before the first `arcore` binary release**; until then promise only `foss`.
7. **Privacy.** No accounts, analytics or crash upload; no `INTERNET` permission until the companion client exists; BLE with `neverForLocation` (or CDM); no location permission; EXIF stripped on Share export.
8. GPLv2-only tools (OpenSCAD) are invoked only as separate processes on the companion. `Bluetooth-Calipers` and other unlicensed repos are read-only references (protocol facts only).

## Consequences

Positive: protects the network-service case (AGPL section 13 for the companion); allows a reusable planner and driver library under MPL-2.0 to be adopted by other projects; the `foss` build is verifiably Google-free; the ARCore question is isolated in one module.

Negative: three licences plus specs add cognitive load (LICENSING_AND_PRIVACY calls the fine split a HYPOTHESIS; the simple alternative is MPL-2.0 for both libraries and specs); DCO and a section 7 permission need a maintainer decision now; the `arcore` binary release is gated on legal review; Play distribution places the burden on the maintainer.

## What would reverse this decision

- Legal review concludes the ARCore AAR cannot be conveyed in an AGPL APK even with a section 7 permission: drop the `arcore` binary release (keep the source flavour for self-builders) or relicense the app tier to a licence that allows it; `foss` is unaffected.
- A corporate or community contributor objects to AGPL: fall back to GPL-3.0-or-later (functionally equivalent for a local app; companion loses section 13 protection).
- The solver decision selects libslvs: the engine tier becomes AGPL-3.0-or-later.
- F-Droid's scanner rejects dependencies in `foss` that we consider acceptable (for example AndroidX CameraX): adjust the dependency set, not the licence.
- Google's developer-verification programme makes sideloaded and GrapheneOS installation impractical (status unverified; SYNTHESIS U10): re-plan distribution channels.
