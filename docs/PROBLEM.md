# The problem we are solving

Written 2026-12-14. Labels per AGENTS.md.

## In one sentence

A person with a digital caliper and a phone wants a **3D-printable case that fits a real object** (first target: their own phone), without learning CAD, without guessing which measurements matter, and without trusting a number that nobody checked.

## Why this is hard today

1. **The right measurements are not obvious.** A case needs length, width, thickness, corner radius and the position of the camera, buttons and ports. Most people measure the wrong things, or the right things inconsistently.
2. **Caliper numbers get lost.** Readings are typed from a screen into a note, with no record of which feature they belong to, which jaws were used, or how sure the reader was.
3. **CAD is a barrier.** Turning a handful of numbers into a printable file normally means opening parametric CAD.
4. **Published sizes and photos are not measurements.** A spec sheet or an AI answer can be wrong by a variant; a photo has no scale. These helpers are useful as a starting guess, and dangerous if they are presented as results.
5. **Software for this is confusing.** Every earlier version of this app asked the user to understand its internal model (plans, captures, assumptions, instruments) before they could get a file. The owner's verdict on an early build was "this is so confusing".

## What "solved" looks like

The simplest path, for the first user (the owner, one phone, one caliper):

1. Open the app, tap **Make a phone case**.
2. Optionally name the phone and type a rough published size (a *guess*, never a measurement).
3. Take the caliper readings the app asks for, one at a time: typed, or sent by pressing the caliper's data button.
4. Optionally add a photo, straighten it by tapping the four corners, and sketch the camera, button and port cut-outs on top of it.
5. Get a **printable file** (STL, and an OpenSCAD script) and share it.

At every step there is one obvious thing to do. Caliper readings are the only source of the case's main dimensions; photo-derived and AI-derived values are labelled as estimates and never replace a reading.

## Constraints that shape every decision

- **Measurement honesty.** Value classes ESTIMATED / MEASURED / INFERRED / ASSUMED stay separate (`docs/DATA_MODEL.md`). Display resolution is not accuracy. All uncertainties are placeholders until the caliper experiments run (ADR-0001).
- **Privacy and offline first.** The `foss` flavour has no network code and no `INTERNET` permission. The optional online phone lookup exists only in the `arcore` flavour, per-upload consent, user-supplied key (ADR-0014). Photos are processed on the device.
- **Open source** (AGPL-3.0-or-later, DCO). No code copied from unlicensed or non-commercial projects.
- **Android-native**, Kotlin/Compose, minSdk 31.

## What this is not (yet)

Not a general reverse-engineering suite, not a scanner, not a slicer. The wider research programme (`docs/DECISION_MEMORANDUM.md`, `docs/ROADMAP_RESEARCH.md`) covers templates beyond phone cases, camera boards and instrument tracking; the phone case is the first end-to-end use that the owner can verify against a real object.

## Recommendations

- Keep the phone case as the acceptance path for the UI work (`docs/UI_PLAN.md`) and for the first accuracy experiment.
- Measure the real phone with the real caliper (readings 115.49 x 75.70 mm taken 2026-12-13 are the reference) and compare against the photo sketch before claiming anything about photo accuracy.

## Open questions / unverified

- Whether the printed case actually fits: no file has been printed (HYPOTHESIS).
- Whether the photo sketch is accurate enough to place cut-outs without a caliper (Exp not yet run).
- Whether a person other than the owner can complete the flow unaided (no user test yet).
