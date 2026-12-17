# Think-aloud script: wizard to STL (3 participants)

Status: HYPOTHESIS. The method is standard practice and no source was read for it. Three participants find usability problems but give no rates, so report observations only. No print is involved, so report no fit or accuracy result.

## Setup (facilitator)
- Pixel 8 Pro with the debug build (the debug demo banner may show; tell participants to ignore it). Typed entry only for round 1. A caliper session waits for owner hardware and a real caliper path.
- Participants: three people who have never used the app and are not the owner. Ideally one who owns a caliper, one maker with a 3D printer, and one with neither. Participant choice and hardware are owner inputs.
- Provide one phone to measure and, if available, a caliper to read from. Otherwise use a card with the three numbers to type.
- One facilitator and one note taker. About 25 minutes each.

## Consent and privacy
- Read aloud: "We are testing the app, not you. You can stop at any time. We write down what you do and say. We record nothing that identifies you unless you agree."
- Default is notes only, with a participant code (P1 to P3). No names, emails, faces or voices are recorded without written consent. If screen or audio recording is agreed, store it locally, do not upload it, and delete it after analysis.
- Do not ask for personal data. Do not use the owner's name, email or project name in anything shared outside.

## Tasks (read one at a time, give no hints)
1. "You want a printable case for this phone. Start from the Home screen and get a case file you could send to a printer." Ends when the share sheet opens.
2. Mid-task, after the first reading: "You typed a wrong number. Fix it."
3. "Leave the app, come back, and carry on with your case." (Tests resume.)
4. "Without looking at the screen text, tell me: what does the app know about your phone's size, and how sure is it?"
5. Read-aloud wording test: show the phrases "datum edge", "outside jaws", "Assign to item", "Determined is not verified", "PLACEHOLDER". Ask: "What do you think this means?"

## Observe
- Which preamble steps the participant skips or is unsure about (name, size guess, caliper choice, cut-outs).
- Whether they notice that skipping the size guess disables photo cut-outs.
- Confusion at the confirm card (Confirm, Correct, Retake, Assign to item). Do they tap Confirm without reading it?
- Whether they know where to put the caliper jaws, and whether the diagram helps.
- Reaction to Bluetooth banners and permission prompts.
- Whether they find the Share button without scrolling.
- Whether they believe the case will fit. Note the words they use, such as "perfect" or "verified".
- Where they say "this is so confusing" or similar.

## Metrics (per participant)
- Time: total, and per screen. Compare with the baseline of about 17 typed taps and about 49 s export. Both are single counts from a debug build and are reference points only.
- Errors: wrong taps, wrong-value entries, wrong-edge measurements, Back and Cancel uses.
- Taps: count against the baseline.
- Hesitations: pauses over 5 seconds, with the screen and what they said. Count misread words and questions asked.
- Task success: reached the share sheet without help (yes or no), plus help given.

## After
- One question: "What was the most confusing moment?" Then thanks.
- Log each finding as an observation (not a result), tag it with the screen and a severity, and fix the top three before rerunning with the real caliper. Do not draw rate claims from three people.
