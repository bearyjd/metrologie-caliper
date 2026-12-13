# Anthropic and OpenAI image-input requests (access 2026-12-13)

Read by subagents through a page-fetch tool (docs.anthropic.com redirected to platform.claude.com; platform.openai.com to developers.openai.com). Evidence: PLAUSIBLE; parts were model-summarised, not read by the maintainer. Nothing was run against either live service.

## Anthropic (Claude)
- `POST https://api.anthropic.com/v1/messages`; headers `x-api-key`, `anthropic-version: 2026-10-21` (value as shown in the vision page examples), `content-type: application/json`.
- Body: `model`, `max_tokens`, `messages[{role:"user", content:[{type:"image", source:{type:"base64", media_type:"image/jpeg", data}}, {type:"text", text}]}]`.
- Reply: text in `content[]` blocks of `type:"text"` (summary, unverified).
- Image limits quoted: 10 MB base64 on the first-party API, 8000x8000 px.
- Model listed with vision support: `claude-haiku-5-5`. Whether it is an alias: NOT ON PAGE.
- Training use: summary of the FAQ says uploaded images are not used to train models; retention period NOT ON PAGE.
- Whether a Claude.ai Pro/Max subscription can call the API or be used by a third-party app: NOT ON PAGE. The app does not use subscription logins.

## OpenAI
- `POST https://api.openai.com/v1/responses`; header `Authorization: Bearer <key>`.
- Body fields: `model`, `input[{role:"user", content:[{type:"input_text", text}, {type:"input_image", image_url:"data:image/jpeg;base64,..."}]}]`; `store:false` is a documented request parameter.
- Reply: `output_text` parts under `output[].content[]` (type `ResponseOutputText`); the top-level response example was NOT reached.
- Models in the docs' tables include `gpt-5.4-mini`; which is cheapest: NOT ON PAGE. The app's default is a guess.
- Retention/training for API inputs: NOT ON PAGE (store=true keeps responses at least 30 days per a truncated summary).
- Whether a ChatGPT or Codex subscription can be used with the API or third-party apps: NOT ON PAGE.

## Recommendations
Run one real call per provider with the owner's own key and correct this file; check each vendor's data-use page for the owner's plan.

## Open questions / unverified
Every request and response shape above; the default model ids; the Anthropic version header; free-tier data use for each vendor.
