# Phone and caliper session: checklist

Written 2026-12-23 from the code; **no step below has been run with a real caliper.** Parts of section 1 (steps 1, 2, 5, 6 and 8) were tried on 2026-12-23 with a keyboard emulated on a Pixel 8 Pro (STATUS); do them again with the caliper. It covers what changed since #142 and what only hardware can show, and it assumes the fix for importing projects with retaken readings is on `main` (STATUS, known defects). The first-contact steps (pairing, key codes, camera board) are in [THURSDAY_RUNBOOK.md](THURSDAY_RUNBOOK.md), how to use the app in [FIRST_DAY.md](FIRST_DAY.md). Bold words are labels on screen.

Write down for each step: worked, failed, or looked wrong, with a screenshot. Put the outcome in a new file `docs/results/<date>-<what>.md`. Leave out serial numbers and Bluetooth addresses.

## 0. Before you start

- Phone on USB with USB debugging allowed, the caliper in **mm mode** with a good battery, paired in Android's Bluetooth settings.
- Keep a copy of each existing project first: open it, go back to **Library**, then the menu on its card > **Share package** > **Full (private archive)** > **Write package**, and save the file somewhere private in the share sheet that opens.
- Install: `. scripts/env.sh && ./gradlew :app:assembleFossDebug`, then `adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk`. Since 2026-12-24 this is a separate app, **Métrologie debug**, without the projects of older builds; import the packages from the step above, and keep the old app if one is refused ([RELEASING.md](RELEASING.md)). If it refuses because of a different signing key, **do not uninstall**: that deletes the projects.
- Note the phone model, the Android build and `git rev-parse --short HEAD`.

## 1. Connecting (about 30 min)

1. With **no project open**, tap the caliper pill on Home, choose the entry with the GemRed's keyboard name, **Connect**, then **Done**. Only after the sheet is closed, press the data button once. Expected: a short message that the reading was not saved.
2. Start a phone case or another part. Expected: the caliper is still connected. This works only for the first project: opening or creating another one disconnects.
3. On **Measure**, take 10 readings, more than a second apart (the same value within a second is ignored). Compare each with the caliper's display and write both down before the next press, because an unconfirmed reading is replaced by the next one. This is the start of AC-04, which asks for 100.
4. If you have another external keyboard: open **Settings** > **Devices** > **Show raw input log** and type a few letters on it there, not Enter, Space or Tab (they could press a button), and not on **Measure**. Expected: lines with that keyboard's name saying it was not captured, without characters or key codes.
5. With a project open and **Measure** showing, switch the caliper to inch and press once. Expected: a notice that it looks like inch mode and was not recorded. Switch back to mm.
6. Switch the caliper off and on. Expected in **Settings** > **Devices**: **Connection lost**, and on Home: **No caliper connected. Tap to pair**.
7. In a test project, before connecting again, open **Measure** (it should say that the caliper is not ready), tap **Type a reading** so that the on-screen keyboard is open (if it stays hidden, look for a setting that shows it while a physical keyboard is connected, and note it if there is none), and press the data button once. Expected: nothing appears in the field, no reading is stored, and the app asks whether that keyboard is your caliper (close the question without answering, for step 8). If a reading is stored, write down what happens, then undo it. Then close the app fully, open it and press once more before connecting. Expected: nothing is typed or stored, and the app asks whether that keyboard is your caliper; **Connect caliper** connects it.
8. Tap the pill on Home, choose the caliper's new entry (the old one says **Lost**), **Connect**, then **Done**. Do not press the data button before the sheet is closed. Expected: the old entry disappears. Do this every time the caliper has been off.

## 2. A project with corrections (about 20 min)

1. In a test project, measure a real object until every size is determined. Use **Retake** and **Correct** on a **Confirm reading** card and **Undo** at least once. Also change a reading that is already confirmed: **Plan and status** > **Done**, then tap its row.
2. Write both packages (**Full (private archive)** and **Share**) and save them outside the app. Then use **Import package**. A second phone is best: both should import with the same sizes. On the same phone:
   - **Share** should report `FORKED` and add a second project with the same name. Open it and compare the sizes.
   - **Full** should report `ALREADY_CURRENT`, which tests nothing. To test it, check that the saved file is there, delete **this test project only** (the original, not the copy that Share added), and import the file. Expected: `IMPORTED`.
3. **Settings** > **Export** > **Export**, then **Share** on one script and one CSV. Search both for the caliper's serial number and its Bluetooth name, and write down what you find. A keyboard connection gives the app no serial, so finding none says little about other calipers.
4. Keep the Full package private. It holds the raw log, which is wanted as the first real one for the replay harness (V-1). Do not commit it.

## 3. New screens (about 30 min)

| Screen | How to get there | Look at |
|---|---|---|
| Tapped camera shape | **Make a phone case**, with length and width typed; at **Cut-outs** take a photo, tap the four corners, then **Camera** > **Tap a shape**, five or more points, **Finish shape** | Tapping, **Undo last point**, the drawn shape |
| Kept sketch | Same step, after **Finish shape**: **Back**, forward, then rotate or fold the phone | The finished markings are still there. The photo and an unfinished shape are not kept |
| Cut-out at the edge | Same step: a camera box that touches the phone's edge, not more than 3 mm past it | After measuring, the export makes an STL. Note the time |
| Saved sketch | Measured case project open, menu on its card in the Library > **View or change the sketch** | Change a number, **Save changes**, export again: the case has changed |
| Compare a print | A fully measured plate open, **Settings** > **Compare print to model** | Readings typed there do not change the part |
| Weaker check | Library menu > **Other part** > plate with holes, 4 by 3, **Create**, then **Plan and status** > **Assumptions**, all off | The warning is there at once on Measure. No need to measure it (51 readings) |

Repeat one screen with large font. Note anything cut off, overlapping or slow.

## 4. Exp 20: the caliper against gauge blocks

This needs steel gauge blocks (about 5, 25, 50, 75, 100 and 150 mm, grade 1 or 2). Without them, do only the scatter check in the runbook, section 4: it says nothing about accuracy.

**The app's own gauge-block screen does not accept keyboard-type calipers such as the GemRed.** Record the readings in a CSV instead; they do not replace the placeholder uncertainties in the app.

1. Let blocks and caliper lie together for 2 hours at 20 ± 2 °C. Note the temperature. Clean the jaws and blocks, and zero the caliper.
2. Take 10 readings per block and set the jaws anew each time. Write down every reading, odd ones too.
3. On one block that also has normal readings, take 5 readings at each of 3 jaw tilts. Give each tilt its own name, `tilt1`, `tilt2` and `tilt3`; under one shared name they are averaged and can cancel out.
4. CSV header: `nominal_mm,reading_mm,condition,mode`. `condition` is `normal` or a tilt name, `mode` is `outside`, `inside` or `depth`. Use a decimal point.
5. `UREF_MM` is the blocks' **standard** uncertainty in millimetres. Take it from the certificate, do not guess: a U stated for k = 2 is divided by 2, a ± tolerance by √3, and µm by 1000. Put the number in place of `0.0003`, which is only an example:

   ```sh
   . scripts/env.sh
   RES_MM=0.01 UREF_MM=0.0003 ./gradlew :calibration:analyseCaliperCheck -Pcsv=/full/path/readings.csv
   ```
6. Keep the CSV and the report. U (k = 2) of at most 0.05 mm after correction is a candidate result for outside readings only. Exp 20 is complete only with inside readings (ring or pin gauges) and depth mode as well ([EXPERIMENTS.md](EXPERIMENTS.md)). No accuracy statement before that.

## 5. First print

Open the case STL and 3MF in Snapmaker Orca and note any repair message (AC-15). Print one case and one 2 by 2 plate, both exported from the current `main`, not from old files. Measure the printed plate with its project open, and type the numbers in **Compare print to model**.

## Stop and report

Stop if the app crashes, a reading differs from the caliper's display, or a reading appears that you did not take (except in step 1.7). Save `adb logcat -d > ~/metrologie-logcat.txt` right away; read it before you share it, because it can hold device names and addresses.

## Open questions / unverified

- Every "Expected" line comes from code and JVM tests with made-up input, not from a device.
- Which gauge blocks the owner has is not known (OQ-17).
- How to bring an Exp 20 result for a keyboard-type caliper into the app is not decided.
