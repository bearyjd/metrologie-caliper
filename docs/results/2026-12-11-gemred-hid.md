# Run: GemRed caliper over Bluetooth HID, Pixel 10 Pro Fold (Exp 18 / Exp 1, partial)

Date: 2026-12-11. Evidence label: **DEMONSTRATED** for the strings below (one caliper, one phone, one session, one press per row). Nothing here is a statement about accuracy: no reference artefact was used, the positions were approximate.

## Setup

Caliper paired in Android Bluetooth settings; advertises a name starting `GR-CP` (address and serial omitted on purpose). Android lists three input devices for it: keyboard (`ALPHAKEY`, external), consumer control and mouse (a pointer arrow appears on screen). Vendor and product id are both 0. App debug build in the foreground; keys read from a temporary, uncommitted log line.

## Observed

| Caliper screen | Keys received (all ended by Enter, scan 28) |
|---|---|
| 0.00 mm | `0.00` |
| 25.00 mm | `25.00` |
| 100.00 mm | `100.00` |
| 3.937 in | `3.9370` |
| -14.54 mm | `-14.54` |

- Decimal separator is a period. The minus sign is the numpad minus key (`KEYCODE_NUMPAD_SUBTRACT`).
- No unit, no F24 prefix, no other prefix or suffix was seen.
- The first press took about 0.6 s from first digit to Enter.

## Consequences

- The app's rule "unit assumed mm" would have recorded the inch reading as 3.9370 mm. The keyboard decoder now refuses a unit-less burst with more than 2 decimals, with no decimal point, without a terminating Enter/Tab, or starting within 2 s of such a cut-off burst (a pause of 400 ms inside the typing would otherwise turn one reading into two smaller ones). Typed (manual) entry is not covered: it takes the value as millimetres as the user typed it.
- The keyboard-eligibility rule accepts the device only because Android reports it as alphabetic (vendor and product id are 0).

## Recommendations

1. Keep the caliper in mm mode for capture.
2. Confirm the 4-decimal inch pattern with more readings, including 0 in inch mode and values near 0.
3. Run the Exp 20 repeatability set with a gauge block before using any number as more than a reading.

## Open questions / unverified

- Whether inch mode always sends 4 decimals (one sample), and whether any mm mode sends 3 or more (for example a hold or relative mode).
- Behaviour after power-off and reconnect, and whether the mouse and consumer-control interfaces send anything that disturbs the app.
- Whether the same unit also has an app/GATT mode that sends units.
- Keys sent while no keyboard instrument is connected are not consumed, so Enter can activate whatever control has focus (not yet tested).
