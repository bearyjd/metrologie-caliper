# Thursday runbook: first hardware session (GemRed I-DCB + Pixel 10 Pro Fold)

Status: 2026-12-07. Evidence labels per AGENTS.md: every behaviour described below is HYPOTHESIS until observed on the hardware; the point of the session is to find out.

**Update 2026-12-14.** Parts of steps 1 and 2 have been done once ([results/2026-12-11-gemred-hid.md](results/2026-12-11-gemred-hid.md)): the GemRed is a HID keyboard that types the value and Enter, with no unit and no F24. An inch press was refused by the app. The owner reports the caliper connects and works. Still to record: a millimetre press confirmed into a project (step 3), reconnect, and steps 4 to 5. Maps to Exp 1/2/3/18/20 in [EXPERIMENTS.md](EXPERIMENTS.md). Budget about 1–2 hours. Write results into `docs/results/` (one file per run) so the plan's placeholder numbers can be replaced.

## 0. Install
```sh
. scripts/env.sh && ./gradlew :app:assembleFossDebug
adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
```
The debug build shows the demo bar (simulated caliper). Grant **Nearby devices** when asked. No internet or location permission is requested.

## 1. Identify the caliper (10 min, no app needed)
1. Read the printed manual in the case: note model, mode names, app names (IKONN / myIKONN / GemRed Instruments?).
2. Insert the battery; switch on; hold the red data button about 5 s until the wireless symbol shows.
3. Android Settings → Bluetooth → pair. **Does it appear as a keyboard?** Note the device name exactly. Photograph the label and the manual page.

## 2. Raw input log (Exp 18 and Exp 1; 20 min)
App → Instruments → *Show raw input log*. Press the caliper's data button 5 times at different readings (0.00, 25.40, 100.00 mm, inch mode once).
- **HID lines appear?** Record: key codes, scan codes (is F24 = scan 194 seen?), device name/descriptor, whether digits arrive as characters, the terminator (Enter?), the delay between keys, decimal separator.
- **Ignored lines?** The log states why (e.g. "internal key source"). That means the keyboard-eligibility heuristic excluded it; copy the lines, it is the bug report.
- **Nothing at all?** Unpair, switch the caliper to its app/GATT mode (manual), then watch *BLE adverts* for its name and service UUIDs.
- Tap **Copy** and save the text. It contains BLE addresses; redact before sharing.

## Recording a trace

This makes a replayable test file from the real caliper. No project is needed. Everything here is UNVERIFIED-ON-HARDWARE.

1. Pair the caliper in Android Settings (step 1) and switch it on.
2. App: Settings tab → **Devices**. In the card **Record a caliper trace**, tap the caliper's name in the list (this chooses that one connection; a disconnect clears the choice). If it appears more than once or the name is unclear, record one press and read the preview.
3. Tap **Record**. A red "Recording" bar stays at the top; the screen stays on.
4. Press the data button once for each, pausing a few seconds between presses:
   - **0.00** mm (jaws closed, zeroed)
   - **25.00** mm
   - **100.00** mm
   - a **negative** value (zero with the jaws open, then close them)
   - **one inch-mode press** (switch to inch, press, switch back to mm)
5. Tap **Stop**. Read **What the file contains**: one line per press, ending in `[Enter]`. Note the value on the caliper's screen for each line.
6. Tap **Share** and send the `metrologie-trace-….jsonl` file to the computer. Put it in `testing/fixtures/traces/`, for example `testing/fixtures/traces/gemred-hid-mm.jsonl`, and commit it with the screen values and the app build in the commit message.

7. Power-off and reconnect, as a second file: with a recording running, **power the caliper off**. The recording should stop and the choice clear; say if it does not. Power it on, wait for it to reconnect, choose it again, **Record**, press at **25.00** mm, **Stop**, **Share**. (**Record** replaces the earlier trace, so share the first one before this.)

Leaving the screen or the app, or using another app in split screen, stops the recording; what was captured stays until you tap **Record** again or the app is closed. The file holds no address, serial or device name, but it does hold everything typed on the chosen keyboard while recording. Replay it with `decodeRecording` (in `drivers:api`), which also applies the silence flush after the last key. Known limit: keys that were still being typed when **Record** was tapped are not in the file, so wait for a press to finish first.

**Bluetooth LE traces are experimental** and have never met hardware. A recognised (Sylvac) instrument, connected in an open project, appears in the same list. Only measurement and DataSend notifications and the two settings the decoder needs (parameters and presentation format) are written; device information, command responses and everything from unrecognised devices are left out. For those, use the raw input log, privately.

## 3. Capture into a project (Exp 2; 20 min)
1. Create a project: *Plate with holes* (2×2). Open Instruments → connect **Keyboard-type caliper** (or the BLE entry).
2. Declare jaw mode (*Outside*), measure a 25 mm gauge block or any known stock; the capture should appear as *pending, needs confirmation* (HID is never auto-confirmed). Confirm it.
3. Check: value, unit, the "not a capture" live label, the placeholder banner (it must stay: uncertainties are placeholders).
4. Disconnect/power off the caliper, reconnect; repeat. Note whether the app recovers without restart.

## 4. Quick repeatability (Exp 20 preview; 15 min)
Measure the same steel object (a gauge block if you have it; otherwise a drill shank) 10 times, re-seating the jaws each time, same pressure. Write down every reading and the object's nominal size. Only a gauge block's nominal is a reference; a drill shank's stated size is not, so with it the tool's bias figure is meaningless and only the scatter (repeatability) is useful. This is a first look at repeatability, not a calibration (needs gauge blocks across the range for that).

Log it as a CSV so the analysis tool can read it: a header naming the columns (any order): `nominal_mm` and `reading_mm` required, `condition` optional (`normal` by default, or a name starting `tilt`), `mode` optional (`outside` by default, `inside`, `depth`); one row per reading. A decimal comma, unknown column or unknown condition is rejected with the line number. Then run `RES_MM=0.01 UREF_MM=0 ./gradlew :calibration:analyseCaliperCheck -Pcsv=readings.csv` (set `UREF_MM` to the gauge-block standard uncertainty from its certificate; do not guess it). The report gives bias, sd, a bias-vs-length fit and U (k = 2) as derived from the logged readings only. The tool withholds U unless some length has repeated readings, needs two different lengths for a correction, uses a Student-t coverage factor for few readings, and says when the tilt term is zero because it was not measured. A U at or below 0.05 mm is a candidate, not an accuracy claim; Exp 20 proper still needs the six block lengths and the inside/depth modes.

## 5. Pixel/GrapheneOS observations (Exp 3; 10 min)
Note: GrapheneOS release number; whether Nearby-devices permission prompts normally; whether scanning works with the screen on; whether keys still arrive when the screen is dimmed; battery drain after 10 min connected; any crash (the app should show a Notice, not die).

## 5b. Camera and printed board (optional, 15 min)

Evidence: everything here is HYPOTHESIS until observed. The detector has only run on synthetic images.

1. Produce the board: `./gradlew :perception:fiducial:writeBoardSvgs` writes `perception/fiducial/build/boards/metrologie-board-a4.pdf` and `.svg` (and `-letter`). Print the PDF at Actual size / 100% (no "fit to page"); the PDF page is exactly the paper size, which an SVG print is not guaranteed to be (the first SVG print on 2026-12-11 came out 10% small). Measure the printed 100 mm scale bar with the caliper and write the reading down; a printer that rescales invalidates the board.
2. Install the debug APK, open the Camera tab, allow the camera. Note whether the preview renders (the first on-device test showed a black preview, cause unknown: lens facing a dark surface, or a rendering problem).
3. Turn on "Detect board (experimental)". Hold the board 20 to 60 cm away, roughly square-on, under normal room light. Record: markers seen, the residual text, the registration state (UNREGISTERED / ACQUIRING / REGISTERED), and whether it flickers.
4. Try: tilt 30 degrees, rotate 90 degrees, cover half the board, dim the light, move the phone closer until the markers fill the frame. Note where detection drops out.
5. Send back: those notes, the measured scale bar, and `adb logcat -d` filtered for the app (confirms nothing logs frame data).

What it decides: whether the own 5x5 dictionary (ADR-0011) is workable on a real camera or the AprilTag/ArUco comparison (E8-4) moves up. Nothing here establishes accuracy; pose uses an assumed camera.

## 6. What to send back
- The copied raw log(s) (redacted), photos of the label and manual, the 10 readings, and a short note on anything surprising.
- With those results the next steps are: set the real HID/GATT decoder for the GemRed, replace placeholder σ with measured values, and decide the cheap-caliper path (HID key sink vs GATT vs ESP32 adapter).

## Decision table
| Observation | Consequence (all HYPOTHESIS until observed) |
|---|---|
| HID keyboard, digits + Enter arrive, F24 absent | Cheap path = key-sink capture; user-confirm every reading; no streaming features |
| HID but keys ignored | Fix the eligibility heuristic using the logged device name/ids |
| GATT/app mode exposes a notify characteristic | Write a decoder; this caliper becomes streaming-capable |
| Neither works | ESP32 adapter on a wired port, or use the Sylvac as reference |
