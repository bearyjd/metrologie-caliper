# US 9342743 and EP 2953094: claim elements next to what the app does

For counsel. Read 2026-12-22. **Not legal advice and not an infringement or validity opinion.** The right-hand columns state facts about the code; whether a fact meets a claim element is for counsel. Sources [P1] to [P8] are in [sources/2026-12-22-prior-art-patent.md](sources/2026-12-22-prior-art-patent.md).

| | US 9,342,743 B2 [P1] | EP 2 953 094 B1 [P2] |
|---|---|---|
| Title page | Applicant and assignee TESA SA; filed 2014-06-02; granted 2016-05-17; term adjusted by 239 days | TESA SA; filed 2015-05-20; priority of the US filing; grant mentioned 2018-12-12 |
| Claims (all read in the granted text) | 19: **one independent (claim 1)**; the rest refer to claim 1 or 16 | 14: **one independent (claim 1)**; the rest refer to earlier claims |
| Status according to Google Patents, not a register [P4, P5] | Active, expiry 2035-01-27; 8th-year fee paid 2023-11-09 | Active, expiry 2035-05-20; no opposition; 2026 fees listed for GB, DE and CH; lapses listed for many other states, FR, IT and NL among them |

## Independent claims, element by element

App facts are from `main` at `9126d4d` (VERIFIED by reading code, not run). "EP adds" is wording of EP claim 1 that US claim 1 does not have.

| # | US claim 1 | EP claim 1 adds | What the app does today |
|---|---|---|---|
| 1 | Equipping the operator with an electronic device comprising "a see through head mounted display, at least a camera, and a digital processor" | - | Runs on an Android phone: handheld screen, camera, processor. No code for glasses or a headset. Android XR is a later idea (ROADMAP Phase 8) |
| 2 | "and with a dimension measuring apparatus" | A closed list that includes "a slide calliper" | The user has a caliper |
| 3 | Capturing an image of the object with the camera | - | Optional: a photo to suggest a template, to sketch cut-outs, to tap an outline or to have a phone model identified (row 4); also a live camera view. A project can be measured with no image |
| 4 | "Recognizing and/or identifying with the processor said part of the object in the image" | "said part of the object to be measured" | Optional: suggests a template from the outline and holes in a photo, and the user picks (ADR-0013). For phone cases, two optional ways to have an outside AI service name the phone model and its published size from a photo (ADR-0014). **Every build, `foss` included**: "Ask my Claude or ChatGPT app" passes the photo and a fixed identification question to a chat app the user picks in the share sheet; the user pastes the reply back, and the app reads it and fills in the model name and size for the user to check. On this path the app itself sends nothing over the network. **`arcore` build only**: the app sends the photo to an online service itself, with the user's own key. The camera view detects a printed marker board, not the part |
| 5 | "Obtaining a model of said part" | "and displaying a representation of the model on the see-though head mounted display" | Uses a built-in parametric template, chosen by the user, or a tapped outline. For a phone case, starting sizes can come from the answer in row 4. A schematic is drawn on the phone screen |
| 6 | "Displaying on the display an indication of the dimension that is intended to be measured" | "a mark is displayed in order to indicate a surface of the object or extremities of the part" to be measured | Names the next dimension and marks it on the schematic, on the phone screen. The mark is not placed on the camera image |
| 7 | "Acquiring in the processor a value of the dimension measured by the dimension measuring apparatus" | By digital data over a data link, or by an image of an analogue display converted to a digital value | Bluetooth LE or keyboard-type caliper, or the user types the number. No reading of a caliper display by camera |
| 8 | "Processing said value based on the model" | Based on "tolerances values" of the part or object "provided by the model", and displaying the outcome on the head mounted display | Checks plausibility against a predicted size, solves the template's sizes, shows the result on the phone screen, exports CAD. Templates hold no part tolerances and there is no in-tolerance verdict |

## Dependent claims, by subject

US claim numbers, then EP. Suggested measuring procedure (2; 2). Instrument types (3, 4; in EP claim 1). Portable device, or separate linked elements (5, 6; 3, 4). Model overlaid on the object or image (7; 5). Outcome displayed (8; in EP claim 1). Tolerance range and in-range indicator (9, 10; 6, 7). Reading an analogue display by camera, or a data link (11, 12; in EP claim 1). Object or instrument temperature (13, 14; 8, 9). Recognition by shape or by an affixed code (15; 10). Recognising the instrument, by image or code, or wirelessly (16 to 18; 11 to 13). Proposing an instrument (19; 14).

## Points counsel may want to see

- **The descriptions are wider than the claims.** Both summaries say only "a display" (US column 1; EP [0010]), and both say the display could be that of a "portable device or tablet" (US column 6, lines 21-22; EP [0073]). Claim 1 says "see through head mounted display" in both patents and in the published EP application [P3].
- Both descriptions mention using images plus measured values to create a CAD image (US column 11; EP [0124]). No claim recites it.
- Planned features that would change the right-hand column: marks placed on the live camera image, instrument tags (ROADMAP Phases 4 and 6), a comparison with nominal sizes, and any glasses mode (Phase 8).

## Recommendations

1. Keep the existing gate: no guidance on AR glasses before counsel has reviewed this (R-24, OQ-32).
2. Ask counsel about claim scope, equivalents, the prosecution history and the countries that matter for distribution.

## Open questions / unverified

- Prosecution histories, any US continuation and the national registers were not read. The European Patent Register refused automated access (403), so EP status and lapses rest on Google Patents, read through a summarising tool.
- The Chinese member CN 105278673 B (listed as active) was seen only as a machine summary of one claim [P6].
- The other AR-inspection patents in [PRIOR_ART.md](PRIOR_ART.md) section 2 were not read. This is not a freedom-to-operate search.
