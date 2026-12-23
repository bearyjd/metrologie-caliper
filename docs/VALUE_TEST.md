# Value test: protocol and data sheets (BACKLOG E7-3)

Status: 2026-12-22. **The test has not been run.** There are no participants or results. The design is [MVP.md](MVP.md) section 8; the threshold is AC-23. Everything this page adds to MVP section 8 (part sizes, the fit check, time limits, training) is **ASSUMED** and may be changed before the first session, not after it. Consent and observation reuse [THINK_ALOUD_SCRIPT.md](THINK_ALOUD_SCRIPT.md).

## 1. Question

Does the app (arm A) get a person to a correct CAD model sooner, or with fewer mistakes, than their own method (arm B) with the same caliper? Also: would they use STEP, FCStd or a dense 3D reconstruction? That answer goes to the gate of BACKLOG E9-1 ([ADR-0009](adr/0009-companion-staging.md)).

## 2. People and roles

- **5 participants**, coded P1 to P5, **at least 2 of whom are not the developer**. Each must be able to read a digital caliper and make a simple solid in a CAD tool of their choice. Who takes part is the owner's decision (OQ-28).
- **Facilitator**: prepares, reads the script, runs the fit check. **Note taker**: runs the stopwatch and fills the sheets. One person can do both but will miss caliper readings.
- A participant who developed the app, or has used it, is recorded as such. They will probably be faster in arm A; the report says so.

## 3. Before the first session

1. **Freeze the build.** Use one `foss` APK for all sessions and write its commit in `participants.csv`. Install it as in [FIRST_DAY.md](FIRST_DAY.md) section 1. In a debug build, nobody touches the demo bar.
2. **Get one caliper** and one phone. Both arms use that caliper. Choose how readings enter the app (typed, or a connected caliper that has already been shown to work on that phone) and keep it for all five participants.
3. **Make four parts**: plate and stepped shaft, each in variants X and Y, so that nobody measures the same object twice. Design sizes are in `value-test/reference_dimensions.csv`. Label the parts X or Y, not with sizes. The parts have square, flat faces; holes are through, equal and in a 2 x 2 grid; the columns and rows are centred (so `sx = L - 2 ex` and `sy = W - 2 ey`).
4. **Measure the reference values**: three readings of every dimension with the test caliper, kept out of participants' sight. The median is the reference. This is not an independent or characterised reference.
5. **Dry run both parts in the app**, all the way to the computer. The exported plate must pass the fit check of section 6, including both hole positions: the plate variants have `ex` different from `ey` to show an exporter that draws the rows from the column offset. If the dry run fails, fix the build first; do not run the test.
6. **Set up two places**: station A (part, caliper, phone or paper) and station B (computer with the participant's CAD tool), a few steps apart, so that going back to measure is visible.
7. **Gate rule for E9-1** (owner, in writing, before session 1): what answers in `after_session.csv` count as "STEP, FCStd or dense reconstruction matters". This page does not set it.
8. Copy the blank sheets in `value-test/` to a private folder. Do not commit filled sheets unless the owner decides to publish them.

**Stepped shaft.** Since 2026-12-22 the app exports the stepped shaft like the plate; earlier builds refused the whole export, readings file included. The export check in CI builds the shaft's scripts from made-up sizes; no shaft has been exported on a phone or printed, so the dry run of step 5 covers it too. Report the two parts separately as well as together, and say which build was used. With an earlier build the participant reads the values from the Measure screen and draws the shaft in CAD by hand.

## 4. Counterbalancing

Each participant does four trials: both parts with the app and both parts with their own method. One arm is done completely (two parts), then the other; the part order is the same in both arms. "App variant" is the variant used in arm A for both parts; arm B uses the other.

| Schedule row | Arm order | Part order | App variant | Trials in order (arm, part, variant) |
|---|---|---|---|---|
| 1 | A then B | plate, shaft | X | A plate X; A shaft X; B plate Y; B shaft Y |
| 2 | B then A | plate, shaft | Y | B plate X; B shaft X; A plate Y; A shaft Y |
| 3 | A then B | shaft, plate | Y | A shaft Y; A plate Y; B shaft X; B plate X |
| 4 | B then A | shaft, plate | X | B shaft Y; B plate Y; A shaft X; A plate X |
| 5 | A then B | plate, shaft | Y | A plate Y; A shaft Y; B plate X; B shaft X |

Draw the row for each participant at random, without replacement, before meeting them.

**The balance is not complete, and cannot be with 5.** Rows 1 to 4 balance the three factors against each other. Row 5 adds an extra case: arm order is 3 to 2 (A first three times), part order 3 to 2 (plate first three times), app variant 2 to 3. Any combination of two factors occurs once or twice. Carry-over from the first arm to the second is therefore not cancelled: report each participant's arm order next to their times.

If a participant drops out, give their row to a replacement, keep the incomplete sheets and report the dropout.

## 5. Session

About 1 hour plus up to four trials of at most 30 minutes each.

### 5.1 Consent (read aloud)

"We are testing the app and the way of working, not you. You can stop at any time. We write down what you do and say, under a code. We record nothing that identifies you unless you agree."

Notes only by default, no names, emails, faces or voices. Recordings only with written consent, stored locally, not uploaded, deleted after analysis.

### 5.2 Training

- Before arm A: up to 15 minutes. The facilitator shows **Other part** in the Library menu, the template list, the Measure screen, the **Confirm reading** card, **Settings** > **Export**, and how to get a file to the computer. The participant practises on a spare block, not a test part.
- Before arm B: up to 15 minutes to set up their paper, spreadsheet and CAD tool as they normally would. They may prepare a blank template of their own.
- Record anything that differs in `participants.csv` (`deviations`).

### 5.3 Trial script (read aloud)

"Here is a part. Make a CAD model of it that has every dimension needed to make another one. Use [the app / your own method] and this caliper. Say **finished measuring** before you go to the computer. Say **done** when the model is open on the computer and you would use it."

- Arm A, plate: template **Rectangular plate with holes**, 2 by 2 holes. The model is a file the app exported (a script or the STL), opened on the computer. Leave **Refuse to export while uncertainty is placeholder** off.
- Arm A, shaft: template **Stepped shaft**, 3 steps. The model is a file the app exported, as for the plate.
- Arm B: any way of noting values; the model is drawn in the participant's CAD tool.

No hints about what to measure or how. If asked, say "do what you would normally do". If the app or computer fails in a way the participant cannot get past, help, and record it in `help_given`. No think-aloud during a trial, because talking changes the time.

### 5.4 After the four trials

Ask in this order, and write the words used:

1. "Which way would you choose for a real part, and why?"
2. "You have the model. What would you do with it next, and which file would you need?" Note any format they name before you name one.
3. "Would a STEP file or a FreeCAD file (FCStd) change what you could do? Do you open such files today? Give an example from your own work."
4. "Would a detailed 3D scan of the part, made on a computer, be useful to you? For what?"

Do not describe these as planned features.

## 6. Measures

| Measure | Rule |
|---|---|
| **Task time** | From handing over the part to "done" of the first attempt that passes the fit check, minus the pauses while the facilitator checks. |
| **Fit check** | The model has all features and every dimension in `reference_dimensions.csv` for that part is within **0.20 mm (ASSUMED)** of the reference median. On a failure say only "it does not pass yet", resume the clock and let them continue. This is a check of the model, not a print or an accuracy result. |
| **Time limit** | 30 minutes of task time per trial (ASSUMED), so check pauses do not count towards it. `outcome` is `passed`, `capped` (stopped at the limit; `task_s` is 1800) or `abandoned` (given up before the limit; `task_s` is the task time up to then). Capped and abandoned trials are **unfinished**. |
| **Re-measure trip for a missed dimension** | After "finished measuring", the participant goes back to the part to get a size they **had not taken**. Count each trip once. |
| Retake | Measuring again a size already taken (doubt, app conflict, failed check). Record in `events.csv`; it is not a missed dimension. |
| **Transcription error** | A value written or typed that differs from the caliper display, or a value in a hand-drawn model that differs from the value noted. The note taker writes each display value in `readings.csv`. A small difference between an exported fitted value and a single reading is not an error. |
| Arithmetic error | A wrong sum or subtraction on the way to the model. Record in `events.csv`. |
| **Preference** | Answer 1 of section 5.4. |

## 7. Data sheets

CSV files in [value-test/](value-test/). All are blank except the design sizes. One row per item; times are `hh:mm:ss`; lengths are in millimetres.

| File | One row per | Values |
|---|---|---|
| `participants.csv` | participant | `participant` P1 to P5, `schedule_row` 1 to 5 |
| `trials.csv` | trial (4 per participant) | `trial` 1 to 4 in the order done, `arm` A or B, `outcome` passed, capped or abandoned |
| `readings.csv` | caliper reading | `match` yes or no |
| `events.csv` | event | `event_type`: missed_dimension, retake, transcription_error, arithmetic_error, help, app_fault |
| `reference_dimensions.csv` | dimension of each part | filled before session 1 |
| `fit_check.csv` | dimension checked, per attempt | `within_limit` yes or no |
| `after_session.csv` | participant | section 5.4 |

## 8. Analysis

1. For each participant and arm, add the task times of the two trials.
2. Take the median of the five arm totals for A and for B.
3. **AC-23 passes** only if both hold: median A is at most 0.70 times median B (**at least 30% lower**), and there are **zero missed-dimension re-measure trips in all arm A trials**.
4. **Unfinished trials.** An arm total that contains a capped or abandoned trial is only a lower bound: add `task_s` as written in `trials.csv`, and report it as "at least". The two arms treat it differently, so that an unfinished trial can never help the app:
   - **Arm A:** such a total ranks above every completed one. If median A is then one of these totals, the speed part is **not met**.
   - **Arm B:** such a total ranks by its lower-bound value, among the completed ones. Median B is then at most the true median, so a pass still holds. A fail may only mean that the test could not show the difference; report it as not met and say that B had unfinished trials.

   Example: arm B totals are at least 35, at least 36, 40, 50 and 55 minutes, so median B is 40. Arm A totals are 30, 32, 38, 39 and 40, so median A is 38. 38 / 40 = 0.95: **not met**. (Ranking the two unfinished B totals last would give 55 and a pass the data do not support.)
5. Also report, per participant: both totals, A divided by B (where a total is "at least", say which way the ratio is bounded, or that it is unknown if both are), arm order; the same for plate and for shaft alone; trips, transcription errors, capped and abandoned trials per arm; preferences; dropouts, help given and every deviation. Report failures. Make no significance claim from five people; the 30% threshold is a HYPOTHESIS.

**Interpretation** (MVP section 8):

| Result | Reading |
|---|---|
| Both conditions of AC-23 hold | The speed claim survived this small test |
| Not faster, but arm A removes missed dimensions (arm B had some, arm A none) and its values carry their source | "Quality, not speed": position the product that way |
| Neither | The planner idea needs rethinking before Phase 4 and later |

If arm B also had no missed dimensions, the test cannot show that the app removes them. Say that; do not count it for the app.

**E9-1 gate.** List for each participant what they named unprompted, their answers about STEP, FCStd and reconstruction, and the concrete use if any. Apply the rule written in section 3 step 7. The owner decides; with no rule or no clear answer the gate stays closed.

## Recommendations

1. Run one pilot with a person who is not one of the five; change this page if a step cannot be followed, then freeze it.
2. Run it on the first build that passes the dry run of section 3.

## Open questions / unverified

- Nobody has followed this protocol. Its session length, time limit and 0.20 mm fit limit are untried.
- The app steps were taken from the code and [FIRST_DAY.md](FIRST_DAY.md), not from a device run.
- Who the participants are (OQ-28), and the E9-1 gate rule, are the owner's decisions.
- The export of the stepped shaft has not been tried on a phone; with a build that lacks it, half of arm A does not test MVP's "guided readings to model" path end to end.
