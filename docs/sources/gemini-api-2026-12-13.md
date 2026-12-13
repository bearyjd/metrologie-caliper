# Gemini API request format (access 2026-12-13)

Read by a subagent via page fetch; both ai.google.dev pages 301-redirected to aistudio.google.com. Evidence: PLAUSIBLE (fetch-tool excerpts, not read by the maintainer).

- Endpoint listed in the API reference method table: `POST /v1beta/models/{model}:generateContent` (host `generativelanguage.googleapis.com`). Source: https://aistudio.google.com/api-reference/generate-content
- Part schema: `contents[].parts[]`, image as `inlineData{mimeType, data}`; `generationConfig.responseMimeType` accepts `application/json`. Same source.
- Auth header `x-goog-api-key`: stated in a search result quoting Google's reference; not seen on the fetched page. UNVERIFIED on the page.
- Model ids on https://aistudio.google.com/docs/models that were listed: `gemini-2.5-flash-lite` (described as not deprecated, multimodal), `gemini-3.5-flash-lite` (Stable; vision support NOT ON PAGE). They change often; the app makes the id a setting.
- A separate "interactions" API appears in the image-understanding pages; the pages do not say generateContent is deprecated.
- Inline request limit reported: 20 MB.

- Added after a second, wider read (summarising fetch tool, same date): how-to pages now use `POST /v1beta/interactions`, which stores requests by default (`store=true`; 55 days paid, 1 day free); generateContent is called "legacy" but "remains fully supported". The client stays on generateContent.
- Unpaid tier: submitted content may be used to improve products and reviewed by humans; apps offered to EEA/UK/Swiss users must use paid services. The consent text must say this.

## Recommendations
Re-read the live reference before release and run one real call with the owner's key.

## Open questions / unverified
Auth header on the official page; response example JSON; quotas and pricing; whether the chosen model accepts `responseMimeType` with image input.
