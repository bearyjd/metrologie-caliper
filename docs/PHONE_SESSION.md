# Phone and caliper session: checklist

Written 2026-12-23 from the code on `main`; **no step below has been run on a phone.** It covers what changed since #142 and what only hardware can show. The first-contact steps (pairing, key codes, camera board) are in [THURSDAY_RUNBOOK.md](THURSDAY_RUNBOOK.md), how to use the app in [FIRST_DAY.md](FIRST_DAY.md). Bold words are labels on screen.

Write down for each step: worked, failed, or looked wrong, with a screenshot. Put the outcome in a new file `docs/results/<date>-<what>.md`. Leave out serial numbers and Bluetooth addresses.

## 0. Before you start

- Phone on USB with USB debugging allowed, the caliper in **mm mode** with a good battery.
- Keep a copy of existing projects first: **Share package**, **Full (private archive)**, saved somewhere private. If `adb install` refuses because of a different signing key, do not uninstall: that deletes the projects.
- Install: `. scripts/env.sh && ./gradlew :app:assembleFossDebug`, then `adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk`.
- Note the phone model, Android build and `git rev-parse --short HEAD`.

## 1. Connecting (about 20 min)

1. With **no project open**, tap the caliper pill on Home and connect the GemRed under its keyboard name. Expected: it connects. Press its data button once. Expected: a short message that the reading was not saved.
2. Start a phone case or another part. Expected: the caliper is still connected.
3. Take 10 readings. Compare each with the caliper's display and write both down (first part of AC-04, which asks for 100).
4. Type on another Bluetooth or USB keyboard, if you have one. Expected: nothing from it appears under **Show raw input log** or as a reading.
5. Switch the caliper off and on. Expected: it is marked lost and records nothing until **Disconnect** and **Connect**. Note whether this is bearable in use.
6. Switch the caliper to inch and press once. Expected: the reading is refused, not stored as millimetres. Switch back to mm.

## 2. A project with corrections (about 20 min)

1. Measure a real object. Confirm a reading, then use each of **Undo**, **Retake** and **Correct** at least once.
2. **Share package**, both **Full (private archive)** and **Share**, then **Import package** for each. Expected: both import and show the same sizes.
3. Export, then share one script and one CSV on their own. Search both for the caliper's serial number. Expected: not found.
4. Keep the Full package private. It holds the raw log, which is wanted as the first real one for the replay harness (V-1). Do not commit it.

## 3. New screens (about 20 min)

| Screen | How to get there | Look at |
|---|---|---|
| Tapped camera shape | Phone case, step 4, a camera with more than four points | Tapping, undo, the drawn shape |
| Kept sketch | Same step: **Back**, forward, rotate or fold the phone | The markings are still there; the photo is not kept |
| Saved sketch | Library menu of the open project: **View or change the sketch** | Change a number, export again, check that the case changed |
| Compare a print | **Settings** > **Compare print to model** | Readings typed there do not change the part |
| Weaker check | Another part: a plate with 4 x 3 holes, with every assumption switched off | The warning is there from the start, on Measure and Export |
| Cut-out at the edge | A camera box that touches the phone's edge | Export makes an STL; note the time it takes |

Repeat one screen with large font. Note anything cut off, overlapping or slow.

## 4. Exp 20: the caliper against gauge blocks

This needs steel gauge blocks (about 5, 25, 50, 75, 100 and 150 mm, grade 1 or 2). Without them, do only the scatter check in the runbook, section 4: it says nothing about accuracy.

**The app's own gauge-block screen does not accept keyboard-type calipers such as the GemRed.** Record the readings in a CSV instead, so they do not replace the placeholder uncertainties in the app.

1. Let blocks and caliper lie together for 2 hours at 20 ± 2 °C. Note the temperature. Clean the jaws and blocks, and zero the caliper.
2. Take 10 readings per block and set the jaws anew each time. Write down every reading, odd ones too.
3. Take 5 readings at each of 3 jaw tilts, with the `condition` column starting with `tilt`.
4. CSV header: `nominal_mm,reading_mm,condition,mode`. Then run, with `UREF_MM` from the blocks' certificate (do not guess it):

   ```sh
   RES_MM=0.01 UREF_MM=<value> ./gradlew :calibration:analyseCaliperCheck -Pcsv=/full/path/readings.csv
   ```
5. Keep the CSV and the report. Exp 20 passes for GATE-B if U (k = 2) is at most 0.05 mm after correction ([EXPERIMENTS.md](EXPERIMENTS.md)). No accuracy statement before that.

## 5. First print

Open the case STL and 3MF in Snapmaker Orca and note any repair message (AC-15). Print one case and one plate exported from the current `main`, not from old files. Measure the plate, and enter the numbers in **Compare print to model**.

## Stop and report

Stop if the app crashes, a reading differs from the caliper's display, or a reading appears that you did not take. Save `adb logcat -d > ~/metrologie-logcat.txt` right away; read it before you share it, because it can hold device names and addresses.

## Open questions / unverified

- Every "Expected" line comes from code and JVM tests with made-up input, not from a device.
- Which gauge blocks the owner has is not known (OQ-17). Exp 20 cannot be completed without them.
- How to bring an Exp 20 result for a keyboard-type caliper into the app is not decided.
