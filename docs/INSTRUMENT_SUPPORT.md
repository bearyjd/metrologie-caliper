# Instrument support

What the app on `main` can take readings from, and what has run on real hardware (2026-12-22). "Code" means it is in the app or its libraries; only the hardware column says anything about a device. **No instrument has an accuracy figure**: every uncertainty is `PLACEHOLDER` until Exp 20 ([EXPERIMENTS.md](EXPERIMENTS.md)). Research on other instruments is in [HARDWARE_COMPATIBILITY.md](HARDWARE_COMPATIBILITY.md); that is a survey, not a support list.

| Instrument | In the app | Run on hardware | Never run on hardware |
|---|---|---|---|
| Any caliper, number typed by hand | Yes. Stored as typed (`MANUAL_ENTRY`), taken as millimetres | DEMONSTRATED: the owner's typed readings went through to an exported case on a Pixel 8 Pro | Inch values: typing takes the number as millimetres |
| GemRed 6 in Bluetooth caliper, keyboard (HID) mode | Yes, as **Keyboard-type caliper** followed by its keyboard name. Pair in Android settings, switch it on, then connect with a project open. Only that keyboard is recorded, and it has to be connected again after it was off. No live value; a reading waits for your confirmation | DEMONSTRATED once (2026-12-11, one caliper, Pixel 10 Pro Fold, debug build): the keys it sends for five values were logged ([results](results/2026-12-11-gemred-hid.md)) | A capture through the app's keyboard driver into a project; the current refusal of inch-mode input; reconnect and power-off; a vendor app or GATT mode |
| Other calipers that type as a keyboard | Same driver. It assumes millimetres and refuses some inputs, for example one without a decimal point or with more than 2 decimals and no unit | Nothing | Everything |
| Sylvac Bluetooth LE calipers (SDS service) | Driver and decoder written from the vendor's public material, tested on the JVM | Nothing | Scan, connect, live value, button capture, battery, reconnect |
| Unknown Bluetooth LE device | Offered as "Unknown BLE device — open inspector". Lists services and notifications; produces no readings | Not recorded | Connecting and listing |
| Mitutoyo Digimatic through an adapter | A frame decoder only. The app has no transport for it, so **it cannot be used** | Nothing | Everything |
| Declarative instrument profiles | A generic decoder exists. The app loads no profile | Nothing | Everything |
| Simulated caliper | Debug builds only. Projects using it are marked synthetic | Not an instrument | - |
| Micrometers, depth gauges, angle gauges, laser meters, Mitutoyo U-WAVE, Mahr, INSIZE | **Not supported** | - | - |

Connecting needs an open project. **Connect** pressed with none open (the phone-case steps or the Home pill on a fresh install) does not connect.

## Open questions / unverified

- The Devices screen still says it is unverified whether the GemRed acts as a keyboard. The run of 2026-12-11 showed that it does; the text in the app is older than the result.
- Whether inch mode always sends 4 decimals (one sample), and what the caliper does after power-off.
