# Phone case from a photo, refined by caliper: plan (2026-12-13)

> Status 2026-12-14: superseded in part by shipped work; see [STATUS.md](STATUS.md). Built: typed start, share-sheet and opt-in lookup, photo sketch, case STL. ARCore scale was tried and dropped.

Labels per AGENTS.md. Here VERIFIED means "stated on Google's live page as read today through a summarising fetch tool", not raw HTML and not a real API call. Nothing was run on a device. No files in the repo were edited.

## 1. Gemini and alternatives

**What the live docs say (VERIFIED, aistudio.google.com; ai.google.dev 301-redirects there)**

- `POST /v1beta/models/{model}:generateContent` with `inlineData{mimeType,data}` and `generationConfig.responseMimeType` is still in the API reference. The Interactions page calls generateContent "legacy" but says it "remains fully supported".
- Every how-to example now uses `POST /v1beta/interactions` (`input[]` parts `{type:"image", data, mime_type}`, `response_format`). It **stores requests by default** (`store=true`; 55 days paid, 1 day free). Recommendation: stay on generateContent, as the branch does; if ever moved, send `store=false`.
- `gemini-2.5-flash-lite` (the branch default): the deprecations page says not deprecated, no shutdown date; the models page contradicts itself. Its image input is not stated on the page: UNVERIFIED. Keep the model id a setting.
- Structured output: "always validate values in your application". The `PhoneSpec.problem()` gate is required, not optional.
- Unpaid tier: Google uses submitted content to improve products and human reviewers may read it. Apps offered to EEA/UK/Swiss users must use paid services. The consent text must say this.
- Google Search grounding exists (`tools:[{type:"google_search"}]` on Interactions; billed per query on Gemini 3+). Whether it combines with JSON output is not stated: UNVERIFIED.
- Inline limit 20 MB; an image of 384 px or less costs 258 tokens, larger ones are tiled at 768 px.

**What to ask.** Identification is the model's strength; dimensions are recall and can be wrong by a variant (HYPOTHESIS). Keep the single call already written (name plus published L/W/T, "do not guess"). Show the name first: the user can check a name, and cannot check a number.

**Validation chain.** Strict parse, then `PhoneSpec.problem()`, then the user confirms or edits, then `ESTIMATED` / `USER_ASSUMPTION` priors, then each caliper reading is checked against the prior and replaces it. A disagreement beyond the prior sigma shows "published size and your reading differ; the reading wins".

**Alternatives**

| Option | Verdict |
|---|---|
| Type the published size by hand (all flavours, offline) | Build first. Same confirm screen, no network. PLAUSIBLE |
| Phone is the one running the app: read `Build.MODEL` locally | Removes the photo for that case. PLAUSIBLE |
| Gemini Nano / AICore | Google-only; image input UNVERIFIED; not in foss |
| Open on-device VLM | Licences and spec recall unresearched; not realistic now. HYPOTHESIS |
| Bundled open size table (e.g. Wikidata) | Coverage and licence UNVERIFIED. FUTURE |

**Failures and UI.** One plain sentence each, always with "Type the size" and "Just measure" buttons: no key or refused key; rate limit; no network; "could not tell which phone"; implausible numbers (show them, do not apply them); wrong model (the user taps "Wrong phone").

## 2. ARCore scale step

**Documented (VERIFIED).** Depth is depth-from-motion; best at 0.5 to 5 m; textureless surfaces are imprecise; the user must move the phone; no error figures are published. Raw depth is `acquireRawDepthImage16Bits()` plus a confidence image. Augmented Images accept an optional physical size, need 25% or more of the frame, and have no stated pose accuracy.

**Realistic options for a phone on a table (all HYPOTHESIS)**

| Route | Expectation |
|---|---|
| A. Table plane plus ray hits at four user-placed corners | L and W to a few percent (VIO scale error, corner placement on rounded corners). The top face is T above the plane, so sizes read large by about T/h; correct it with T. |
| B. Raw depth on the phone itself | Poor: a glossy black slab is the textureless case, and it sits below the 0.5 m sweet spot. Thickness (about 8 mm) not recoverable. |
| C. Known-size reference in the same plane (card, or the printed scale bar), plain homography, no Google | Probably the best scale, and it works in foss (source `VISION`). |

A phone does not fit the existing 126 x 126 mm stage (derived: roughly 160 x 75 mm needs about 166 mm even on the diagonal), so C needs the grid board beside the phone, a larger stage, or a card. Card dimensions must be read from a source, not recalled (OQ-42).

**Measure before any claim (Exp "phone scale").** Every phone the owner can caliper; routes A and C (B logged alongside); 3 distances x 2 lighting conditions x 3 repeats. Truth is caliper L, W, T. Report per route the signed error in mm and percent, the spread, and the failure rate (no plane, no depth). Also log `getDepthSensorUsage()`, depth image size, and the confidence on the phone surface (D-3, D-4). Decision rule: a route ships only if its error is clearly smaller than the existing 2% prior sigma; otherwise drop it, because the published size is already a better prior. No cut-outs from any route (ADR-0014 item 8).

## 3. Work breakdown (small PRs)

| # | PR | Test |
|---|---|---|
| 1 | Land the Gemini client as is (generateContent); update `docs/sources/gemini-api-2026-12-13.md` with today's findings | `GeminiWireTest`; a check that foss/airgap merged manifests have no INTERNET and no `assist` classes |
| 2 | "Phone case" start with typed size and the confirm screen, all flavours | State tests: implausible size blocked; priors are `USER_ASSUMPTION`; never "determined" |
| 3 | arcore: key entry, per-upload consent, capture, downscale, EXIF strip, prefill the confirm screen | Re-encoded JPEG has no EXIF and a bounded long side; fake `PhoneAssist` failures map to messages; no call without consent |
| 4 | Identification experiment on the owner's phones (front, back, angled), written to `docs/results/` | Name right or wrong; size error against the caliper |
| 5 | Spike in `/spikes/`: routes A and C; run the scale experiment | Results doc |
| 6 | Productise the winner (`DEPTH` or `VISION` prior) | Synthetic ray-plane test with thickness correction; existing estimated-only validation |
| 7 | Optional: grounded lookup showing the source link | Parse test; one live call |

PR 6 fixed `DefaultProjectSession`: the prior label now depends on the source (`priorBasis`), so a `DEPTH` prior is no longer called a published size the user confirmed.

## 4. Simplest flow

1. New project, then **Phone case**.
2. "Rough size?" with three buttons: **Take a photo (asks Google)** (arcore only), **Type the size**, **Just measure**.
3. Photo, then one sheet: "Send this one photo to Google Gemini with your key?" with Send and Cancel. The key is pasted once.
4. "Looks like *name*, L x W x T mm (published, not measured)" with **Yes**, **Edit**, **Wrong phone**.
5. Three guided caliper readings: length, width, thickness.
6. **Export case.**

About six taps plus three readings. The scale step, if it survives the experiment, replaces step 2 for unknown phones and adds no screen to the common path.

## 5. Risks and unverified

- No real Gemini call has been made. The response JSON, quotas, and image support for the default model are UNVERIFIED; one call with the owner's key is needed.
- The `Api-Revision` header appears in some Interactions examples and not others; `responseSchema` is unclear in the reference. Neither is used.
- Identification accuracy and published-size error are unmeasured (HYPOTHESIS), as is the prior sigma.
- ARCore on the test Pixel depends on the pending sandboxed-Play decision; it may not run at all.
- ARCore metric-scale error at 0.3 m: no published figure found.
- Unpaid-tier data use is a privacy cost; the owner's region decides whether a paid key is mandatory (OQ-45).
- Can the owner's caliper span the phone's length? If its range is 150 mm, many phones exceed it and length would stay a prior. Not checked.
- The camera bump is excluded from the published thickness, so the case's camera area stays out of scope.

Sources read 2026-12-13: aistudio.google.com/docs/{models, image-understanding, structured-output, google-search, rate-limits, interactions, deprecations, terms}; aistudio.google.com/api-reference/generate-content; developers.google.com/ar/develop/{depth, java/depth/raw-depth, augmented-images}.
