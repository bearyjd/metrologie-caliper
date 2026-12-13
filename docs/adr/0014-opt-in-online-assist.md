# ADR-0014: Opt-in online assist for phone cases (arcore flavour only)

Date: 2026-12-13. Related: ADR-0002, ADR-0003, ADR-0013, [ANDROID_XR.md](../ANDROID_XR.md), [LICENSING_AND_PRIVACY.md](../LICENSING_AND_PRIVACY.md), DATA_MODEL I-4.

## Status

Proposed. Approved to build by the owner on 2026-12-13 ("yes and yes"): the owner wants a photo-first start for a 3D-printable phone case, using Google AR and an AI assistant for a first approximation, then caliper readings for the sides. Not accepted as final until OQ-45 is answered.

## Context

- The owner's goal is a 3D-printable phone case. Starting from a board, a camera and several readings was judged far too complicated.
- Step 1 (merged, PR #45) already exports a case from caliper readings.
- A phone's published outer size is public data, but the app does not carry a table of phone models and must not invent numbers. An online assistant (Gemini) can identify a model from a photo and report published dimensions. These are class-level facts that can be wrong (variants, camera bump, recall errors); they are never millimetre measurements of the phone in hand (ANDROID_XR.md).
- ARCore on the owner's test phone supports the Depth API (no ToF/LiDAR). It can give a rough metric scale and cannot see small features (about 15-20 mm and below), so no button, port or camera cut-out can come from it.
- ADR-0002/0003 and AGENTS.md keep Google Play services, ARCore and ML Kit out of the `foss` flavour, and the `airgap` build has no network.

## Decision

1. **Arcore flavour only.** Any code that talks to Google (Gemini, ARCore) lives only in the `arcore` source set. `foss` and `airgap` do not contain it, do not request the INTERNET permission for it, and keep working as today.
2. **Opt-in, per use.** Nothing is sent without the user tapping a button that says what will be sent and to whom. No background upload, no default-on setting, no analytics.
3. **Minimal payload.** Only a downscaled photo of the phone, with EXIF removed, and a fixed prompt. No project name, device identifiers, location, or account details. The photo is not kept by the app beyond the request.
4. **The user supplies the credential.** The app ships no API key. The user enters their own API key (Gemini, Anthropic or OpenAI; the service is recognised from the key's prefix), stored on the device only. Chat subscriptions (Claude, ChatGPT/Codex) are not API keys and the app never uses their logins or tokens. Amended 2026-12-13.
4a. **Subscriptions through the chat apps, in every flavour.** "Ask my Claude or ChatGPT app" hands a picture and the question to the system share sheet; the user pastes the reply back. The app has no connection to any assistant and sends nothing itself, so this path needs no key and contains no network code.
5. **Answers are claims, not facts.** The assistant is asked for the model name and the published length, width and thickness. The reply is parsed strictly, checked for plausibility (`PhoneSpec.problem()`), and shown for the user to confirm or edit. Only then does it enter the project, as `ESTIMATED` priors with source `USER_ASSUMPTION` (a published size the user confirmed), never `MEASURED` (I-4). It never counts as a determined parameter.
6. **Caliper readings replace priors.** The guided flow measures length, width and thickness as today; the prior only helps the plausibility check and the first guess.
7. **ARCore scale is a later, separate step** and stays a prior (source `DEPTH`-class estimate), with no accuracy claim until measured against the caliper. It is not built by this ADR's first change.
8. **No cut-outs from online or AR data.** Camera, button and port cut-outs need measurement or a template the user places; they are out of scope here.
9. **Offline fallback is permanent.** The caliper-only path (step 1) works with no network and no Google code.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Bundle a table of phone sizes | Would need data the project cannot source or verify; stale quickly. |
| Run a vision-language model on the device | Gemini Nano needs AICore (excluded from foss/airgap); open models are heavy and unverified for this. |
| Put the Google code in every flavour behind a switch | Breaks the airgap and licence guarantees (ADR-0002/0003). |
| Treat the assistant's answer as a measurement | Violates DATA_MODEL I-4 and evidence discipline. |

## Consequences

Positive: a photo-first start for the common case (a known phone) with a shorter walkthrough; an honest, labelled prior; foss/airgap unchanged.

Negative: a network call to Google in the arcore flavour (a privacy trade-off the owner must accept); a user-supplied key is awkward; accuracy of the identification is unmeasured.

## Recommendations

Build in this order: the prior plumbing (done with this ADR), the plausibility gate, the arcore-flavour client and confirm screen, then ARCore scale. Measure identification accuracy on the owner's own phones before saying anything about it.

## Open questions / unverified

- OQ-45: accept this ADR? Is a user-supplied API key acceptable, or should the client call a different route?
- Exact request format and quotas of the Gemini API: NOT verified. A summarised read on 2026-12-13 of Google's image-understanding and structured-output pages (both redirected to aistudio.google.com) reported a different request shape from the older generateContent one (an `interactions` endpoint with typed `input` parts and a `response_format` field), an `x-goog-api-key` header, and a 20 MB inline request limit. That was a model-extracted summary and its model names are unconfirmed, so the client must make endpoint and model name configurable and be written only after the live documentation is read directly. Source record to be added under docs/sources/ with an access date.
- Whether prior sigma (max 1.5 mm or 2 %) is sensible: HYPOTHESIS.
- ARCore scale error on a phone-sized object: unmeasured.
