# Bluetooth measurement protocols, Android integration, and driver architecture

Workstream WS-B, Phase 0. Research date 2026-12-06. Source numbers `[S#]` refer to `docs/sources/WS-B.md`. Instrument-by-instrument tables, repo inspection results, prices and the buy list are in `docs/HARDWARE_COMPATIBILITY.md`.

Evidence labels: VERIFIED (primary source or code I read), DEMONSTRATED (someone else's working implementation, not independently run by me), PLAUSIBLE, HYPOTHESIS, FUTURE. **No instrument was available to me, and Bash became unusable (disk full) midway, so nothing below was executed on hardware; every "works" statement is about other people's evidence.**

## 1. Headline conclusions

1. Commodity "Bluetooth calipers" fall into four very different groups, and only two give us data without a human in the loop: (a) documented BLE GATT (Sylvac), (b) undocumented but probably sniffable BLE GATT (SHAHE 5101L, Garant/Hoffmann HCT "APP" mode, iGaging Origin app mode), (c) BLE HID keyboard only (iGaging 100-700-B06 as used by [S11], Garant HCT in "HID" mode [S23]), (d) wired SPC/24-bit port plus an ESP32 we build ourselves.
2. The only instrument family with a vendor-published, current, licence-clear BLE protocol is **Sylvac** [S1]. Sylvac even ships a dependency-free Kotlin Android example (MIT) that handles scanning, bonding, notification setup, 20-byte command chunking and reconnect. That is the lowest-risk way to finish experiments 1 and 2.
3. The brief's two named GitHub leads are mis-described by their names. `cesine/SylvacCalipers` [S3] is a 2016 GATT-browser fork that never decoded a measurement. `Benjaminbburn/Bluetooth-Calipers` [S4] is not a BLE instrument driver at all; it is an ESP32 that reads a wired Digimatic-style port and re-emits it as a BLE keyboard, and it has no licence.
4. HID keyboard calipers are button-triggered only, depend on the host keyboard layout, and on Android can only be read through a focused window. They are workable as a cheap fallback but cannot stream, cannot report units/resolution reliably, and reconnect poorly.
5. A small ESP32 adapter on a wired caliper gives us the cheapest fully-open path, with a protocol we define. Two wired protocols are well understood: Mitutoyo Digimatic SPC (13 nibbles, request-driven) and the Chinese 24-bit clock/data scale (continuous, several undocumented variants).

## 2. Transport taxonomy

```mermaid
flowchart LR
  subgraph Instrument
    A1[Sylvac BT Smart<br/>GATT SDS+SMS]
    A2[SHAHE / HCT APP mode / iGaging app mode<br/>proprietary GATT]
    A3[iGaging B06 / HCT HID mode<br/>BLE HID keyboard]
    A4[Mitutoyo U-WAVE-TMB/TCB<br/>BLE 4.2, proprietary]
    A5[Bosch GLM / Leica DISTO / Huepar<br/>BLE GATT, vendor frames]
    A6[Wired SPC port<br/>Digimatic or 24-bit scale]
  end
  A6 --> E[ESP32 adapter<br/>our firmware]
  E -->|"our GATT profile (preferred)"| T1
  E -.->|"BLE keyboard (not recommended)"| T3
  A1 --> T1[BLE GATT transport]
  A2 --> T1
  A4 --> T1
  A5 --> T1
  A3 --> T3[HID key-event transport]
  T1 --> D[Protocol decoder]
  T3 --> D
  D --> C[Instrument capabilities]
```

Bluetooth Classic SPP: I found no commodity caliper that uses it. It appears only in DIY adapters (HC-05 style serial modules, 2013-era projects [S43]). Android can talk RFCOMM, but BLE is preferable (lower power, no pairing UI, works on iOS and Android XR). Treat SPP as a transport implementation for completeness, not as a target.

## 3. Documented protocols

### 3.1 Sylvac Bluetooth (SDS + SMS) [S1, S2] -- VERIFIED from vendor docs and two code bases

Sylvac instruments advertise a name starting `SY` (OEM-compatible units use `MTY`). Three instrument-side Bluetooth profiles exist, selectable by an SMS command or the instrument menu, available from firmware 4.xx: **SIMPLE** (default, no pairing), **PAIR** (bonded), **HID** (keyboard, pairing). Changing profile loses pairing. An instrument in HID profile cannot be used by an application [S27].

**Simple Data Service (SDS)** uses 16-bit UUIDs on the Bluetooth SIG base `0000xxxx-0000-1000-8000-00805F9B34FB` (not an adopted SIG service; Sylvac chose short UUIDs to keep the advertisement small):

| Item | UUID | Properties | Content |
|---|---|---|---|
| SDS service | `0x5000` | | |
| SDS Measurement | `0x5020` | Notify | signed 32-bit little-endian integer |
| SDS Parameters | `0x5021` | Notify (readable on newer firmware per sample code) | 16-bit bitmap |
| Presentation Format descriptor on Measurement | `0x2904` | Read | gives unit and power-of-ten exponent |

Parsing, in my words:
1. After service discovery, read the `0x2904` descriptor on Measurement. In the Sylvac Android example, byte 1 is the signed exponent and bytes 2-3 (little-endian) are the Bluetooth unit code: `0x2701` metre, `0x2720` radian, `0x2763` degree.
2. A Measurement notification is four bytes; `value_SI = int32_le * 10^exponent`. The spec example: bytes `A0 06 3A 01` with exponent -9 give 20,580,000 nm = 20.58 mm.
3. The value `0x7FFFFFFF` (also treat `INT_MIN` as invalid, as Sylvac's sample does) means "no valid reading"; a plain read of the characteristic returns it, so you must subscribe.
4. Parameters bitmap: bits 15-12 display unit (1 mm, 2 inch, 4 rad, 5 degree, 6 deg-min), bits 11-8 resolution (1: 100 um / 5 mil, 2: 10 um / 0.5 mil / 0.01 deg / 0.0001 rad, 3: 1 um, 4: 0.1 um, 5: 0.01 um), bits 1-0 measuring mode (01 min, 10 max, 11 delta/TIR; 00 undefined). Example `0x1302` = mm, 1 um, max mode.
5. The measurement is always SI-scaled; the display unit/resolution tell you how the user sees it. The Python library [S2] and the Kotlin sample [S1] agree on this decode.

**Sylvac Metrology Service (SMS)**, 128-bit base `C1B2xxxx-CAAF-6D0E-4C33-7DAE30052840`, service `0x5000`:

| Characteristic | Short | Properties | Use |
|---|---|---|---|
| SMS Data (DataSend) | `0x5010` | Indicate (optional read) | ASCII value sent when the **instrument data button** is pressed, e.g. `+001.234\r`, in display units |
| (DataSet) | `0x5011` | Read | obsolete |
| SMS Request | `0x5012` | Write without response | ASCII command + `\r` |
| SMS Response | `0x5013` | Notify | ASCII answer |
| SMS Free 1-3 | `0x5014-16` | Read/write | 3 user-data slots in non-volatile memory, cleared on profile change |

All strings are CR-terminated and move in chunks of at most 20 bytes, so a decoder must reassemble until `\r`. Commands seen in code/specs: `ID?`, `VER?`, `UNI?`/`MM`/`INCH`, `RES?`, `BAT?`, `OUT0/1` (continuous output), `SVR1/0` (saver: send only on change; reset at every disconnect), `LCAL?`/`NCAL?` (last/next calibration date, useful for calibration metadata), `STO` (freeze display), `SBY n`, `OFF`, `CFG BT SIMPLE|PAIR|HID`, `BTRST`.

**Advertising data** (important for discovery with several instruments): Flags `0x06` = SIMPLE, `0x05` = PAIR not yet bonded, `0x04` = PAIR already bonded (not discoverable). Service data on `0x5000` carries the live measurement as int32 LE in display units x 10^-4, and service data on `0x180A` carries the model number string. Sylvac recommends **passive scanning** and ignoring scan responses. In HID profile there is no service data.

**Other services:** standard Device Information (`0x180A`: manufacturer, model, serial, firmware, hardware revision) and Battery (`0x180F`/`0x2A19`, notify on some firmware).

**Streaming vs button:** both. SDS Measurement notifies live values; DataSend indicates on button press. Notification rate is not stated in anything I read (UNVERIFIED; measure it). Sylvac notes that enabling notifications raises current draw, so subscribe only to what you use.

**Reconnect behaviour** (from the sample's comments and code [S1]): an idle instrument advertises roughly every 7 seconds, which makes Android's `autoConnect=true` slow; Sylvac's own library, and the sample, start a direct `connectGatt` immediately after seeing an advertisement. The sample also drops the link itself when Bluetooth is toggled because "some phones report no disconnection", and uses exponential back-off with `autoConnect=true` as the fallback. For PAIR profile it calls `createBond()` (Just Works) after connecting.

**Multiple instruments:** Sylvac's dongles support 8 (BLED112) or 16 (BL654) instruments; the Android example lets you connect "one or many" using the phone's radio. Real limits on a Pixel are discussed in section 5.4.

**Licence:** sample code (Android example, Python example, Rust, C header, README snippets) is MIT. The PDFs, DLLs and compiled libraries fall under the "Sylvac Free License": you may use them to build software that talks to Sylvac or compatible instruments, may share the documents unmodified, may not modify or sell them [S1]. Implementing the protocol in our own code from the published specification is explicitly the intended use; we should still link to the PDFs rather than vendoring modified copies. `sylvac-measure` [S2] is Apache-2.0 (compatible with AGPL-3.0). `cesine/SylvacCalipers` [S3] is Apache-2.0 but obsolete.

**Not verified:** the three Sylvac PDF specifications (SDS, SMS, profile specs) could not be text-extracted here (no PDF tool); all field descriptions above come from the repo READMEs and the two code bases that implement them. The README tables are Sylvac-authored, so I consider them primary.

### 3.2 Mitutoyo Digimatic SPC (wired) [S8, S4, S42] -- VERIFIED from code, DEMONSTRATED

A four-line interface (data, clock, request, ground; some connectors add a ready line). The host drives **REQ**; the instrument then clocks out **13 four-bit values**, least-significant bit first within each nibble, and the host samples DATA on the falling clock edge (data valid ~120 us before and after the clock edge according to the pamphlet Roger-random cites). The reference implementation drops REQ after the first nibble.

| Nibble | Meaning |
|---|---|
| 0-3 | header, always `0xF` |
| 4 | sign (0 = positive, 8 = negative) |
| 5-10 | six BCD digits, most significant first |
| 11 | number of digits after the decimal point |
| 12 | unit (0 = mm; non-zero = inch) |

Value = digits / 10^decimals, signed. Both open-source readers I inspected agree on this layout; [S4] reads the same frame from iGaging 5-pin ports and labels pins right-to-left GND, DATA, CK, NC, REQ. Caveats: (a) bit order is described differently in various forum posts [S42]; the code that works for these authors uses LSB-first nibbles; (b) both readers busy-wait on the clock with no timeout, which would hang a firmware loop; a production adapter needs timeouts and an ISR; (c) logic levels depend on the instrument's cell (about 1.5 V on single-cell calipers, up to 3 V on others), so a level shifter is needed for a 3.3 V ESP32 [S6, S9]; (d) I could not read the official Mitutoyo pamphlet or the proscale PDF (image-only), so no official timing numbers are verified.

Mitutoyo's own wireless products send Digimatic data: the dev portal describes U-WAVE as using the Digimatic protocol [S22]. That statement is a search snippet, not a spec.

### 3.3 Chinese 24-bit clock+data scales (wired, continuous) [S9, S5, S6, S7] -- VERIFIED from code/page, variants disagree

These calipers (the "SHAHE/Neiko/Vernier" family, and many iGaging non-Bluetooth units) output without any request. Documented facts:
- Levels about 1.5 V (cell voltage). Two separate lines, no handshake. Data line is glitchy; both Shumatech and the esp32-caliper author recommend three samples per clock edge with majority vote [S9, S6].
- **Variant A (Shumatech)** [S9]: each frame is **two 24-bit words** every ~300 ms (or ~20 ms in "fast mode" at the cost of more glitches), clock nominally 90 kHz (one tested unit ran at 77 kHz), word 1 absolute position, word 2 position relative to the last zero press, both binary (not BCD), LSB first, two's complement, 20,480 counts per inch (so 806.3 counts/mm). Clock idle gaps about 55 us before, 110 us between words, 55 us after. Implemented in MIT code in [S5] (`get_inch = signed24(word2) / 20480`).
- **Variant B (single 24-bit word)**, as decoded by hobbyists [S6, S7]: first bit is a start marker (always 1 in [S6]), then about 15-20 bits of magnitude LSB-first, a sign bit, and sometimes a unit bit. Scale factors reported: mm = counts/100, inch = counts x 0.0005 [S6]; but [S7] divides by 50 for mm and 1000 for inch, and treats a low bit 22 as mm. This is consistent with different **resolution families** (0.01 mm / 0.0005 in versus 0.02 mm / 0.001 in) and with level-shifter inversion, but that is my inference (PLAUSIBLE). [S6] also reports that a newer unit of the same model dropped the unit bit. Conclusion: field positions are **per-model**, not a standard. Any adapter must ship with a per-model decode profile and a "learn" capture mode.
- The clock and data pads double as zero/mode buttons on some units (pulling to the positive rail triggers them) [S9]. A reader that drives these lines can inadvertently zero the instrument.

### 3.4 Bosch GLM laser rangefinders (BLE, vendor frames) [S14, S15, S17]

- GLM 50-27 CG / GLM 120 C (similar protocol suspected for others): service `02a6c0d0-0451-4000-b000-fb3210111989`, characteristic `02a6c0d1-0451-4000-b000-fb3210111989` (write + indicate). Both working clients enable indications and then write `C0 55 02 01 00 1A`; after that the meter sends measurement frames [S14] (I infer this write is a "start sync" command; its meaning is not documented anywhere I found). Measurement frames begin `C0 55 10 06`; a little-endian IEEE-754 float32 at bytes 7-10 is the distance in metres (`2C 43 9C 3E` = 0.3052 m matched the display in [S17]); byte 3 is `06` for a valid reading and `02` for "laser just on". The sniffing thread also shows `C0 56 01 00 1E` written to toggle the laser/take a measurement on a GLM120C, and a trailing proprietary checksum that clients can ignore [S17].
- No pairing or encryption was observed in the sniff [S17], and the working ESP32/Python clients do not bond [S14]. DEMONSTRATED on a GLM 50-27 CG by [S14] (BSD-3-Clause, last commit 2026-10-23). The same author reports that an earlier Python client for the GLM 100 C did not work on his unit, so protocol generations differ.
- Older GLM 100 C: different UUID base (`00005301-0000-0041-5253-534F46540000` and siblings), 33-byte "sync container" with floats for distance, result, angle, plus compass heading and temperature [S15]. No licence on that repo, so reference only.
- A search result implied `pklaus/bsch` reverse-engineered the GLM 50-27 CG BLE link. **The code does not support that**: the repo only handles the GTC 400 C thermal camera; GLM support is listed as "planned" [S16].
- Practical value: GLM-class meters are good for large dimensions and for anchoring AR measurements (+/- 1.5 to 2 mm), not for part-feature measurement. Button-triggered capture plus remote trigger.

### 3.5 Leica DISTO, Huepar, Mileseey

- **Leica DISTO** (X3/D2/D110 reports): service UUID `3ab10100-f831-4395-b29d-570977d5bf94` reported by one forum poster, with *either* `3ab1010d-...` or `3ab10101-...` as the measurement characteristic, payload a little-endian float in metres, and a report that notifications never arrived [S18]. A second source says Leica supplies an iOS/Android SDK that those authors chose not to use [S19], and a phyphox forum post says a DISTO can act as a continuous ~2 Hz sensor [S20]. Status: **unverified, conflicting; HYPOTHESIS**. There is no public GATT specification that I could find.
- **Huepar S120R-BT**: a third-party site documents a fully decoded protocol derived from a decompiled app (service `0xAE30`, command frames prefixed `F1` with a modulo-256 sum checksum) [S21]. No licence on that documentation; reverse engineering of an app may carry legal constraints, so reference only.
- **Mileseey**: no published reverse engineering found (mentioned in a B4X thread only as a device people want to read).

### 3.6 Mitutoyo U-WAVE [S22]

- Original **U-WAVE-T / U-WAVE-R**: proprietary 2.4 GHz link (up to 100 transmitters to one receiver), receiver attaches to a PC over USB as keyboard or virtual COM port. Not Bluetooth. Reading it from Android would need USB-OTG and a driver; PLAUSIBLE only.
- **U-WAVE-TMB / TCB** (Bluetooth versions): Bluetooth 4.2 Low Energy, about 10 m range, "no receiver needed", up to seven units per PC, Mitutoyo smartphone app listed for Android 7.0+ (a second listing says Android 12+ and BT 5 LE for another variant), list price about USD 205 per transmitter (USD 296 bundled with a caliper at one dealer) [S22]. The transmitter plugs into the Digimatic data port of a compatible caliper or micrometer. **No public GATT specification, SDK, or reverse engineering found**; the PC side is a Mitutoyo driver ("U-WAVE Virtual Serial Bus"). Mitutoyo warns it cannot guarantee operation with all Bluetooth devices. Treat as an *expensive, sniff-required* option and a candidate for the verification list, not for the first caliper.

### 3.7 Bluetooth SIG Industrial Measurement Device Service [S38]

IMDS 1.0 (and the Industrial Measurement Device Profile) is an adopted Bluetooth SIG standard whose stated purpose is smart tool holders and clamping chucks reporting to machine-tool controllers. I found no statement that calipers use it and did not read the specification text. FUTURE/HYPOTHESIS: our own ESP32 adapter could expose IMDS-shaped data later if the spec fits; do not depend on it.

## 4. HID keyboard "wedge" instruments

**Behaviour.** The caliper pairs as a Bluetooth keyboard (name often `Bluetooth Keyboard`) and "types" the reading when the DATA button is pressed. For the iGaging 100-700-B06 the add-on author documents the sequence "F24, space, then the measurement" [S11]; Sylvac in HID profile types into the active application [S27, S10]; Garant HCT HID mode requires a cursor in the target application and is button-triggered only [S23]. Reported problems:
- Characters follow a US keyboard map; with AZERTY the digits come out as `&`, `é`, `"` [S11, S24]. A mirdej ESP32 bridge notes that negative numbers print `'` instead of `-` over BLE, so the author sends `/` as a workaround [S5].
- No streaming, no unit/resolution/battery metadata in-band, one value per press.
- Reconnect: a user reports the iGaging unit never reconnects by itself and needs a 5-second data-button hold [S24] (single secondary report).
- On Linux, `Blind-Calipers` [S12] grabs the evdev device so nothing reaches the focused window, and ends a reading on Enter/Tab or after 400 ms of silence. This is the pattern to copy on Android.

**Android reality.**
- `SpeakingCaliperApp` [S13] is the existing Android example: a large `EditText`; the typed value arrives through the normal text-input path and Enter triggers text-to-speech. So the wedge works only with a focused text field.
- We want to avoid showing a text field and avoid the soft keyboard. Options, ranked:
  1. **Key-event sink in the foreground activity** (PLAUSIBLE, needs a test): override `dispatchKeyEvent`/`onKeyDown` (or `onPreviewKeyEvent` in Compose with a focused root node) and rebuild the string from `KeyEvent.getUnicodeChar()` or `KeyCharacterMap`. Hardware key events are delivered to the focused window without any text field; no IME is involved. Use `KeyEvent.getDevice()` to filter by `InputDevice` name/vendor/product so the user's own keyboard is ignored. Terminate on Enter/Tab or an inter-key timeout (400 ms in [S12]).
  2. **Invisible `EditText`** with `showSoftInputOnFocus=false`/`TYPE_NULL` as a fallback if (1) does not deliver unmapped keys. Works while the app is foreground.
  3. **AccessibilityService with key-event filtering** [S35]: receives keys before apps and can run in the background, but is a heavyweight, policy-sensitive permission meant for assistive tools. Not recommended as default; optional for an F-Droid build.
  4. A custom IME does not help; hardware keyboard events normally bypass the IME.
- **F24 problem (HYPOTHESIS):** older revisions of AOSP `Generic.kl` have F13-F24 commented out [S34], so the iGaging F24 prefix may arrive as `KEYCODE_UNKNOWN` (0) with scan code 194, or not at all. Test with `adb shell getevent -lt` and log `getScanCode()`. Fallback: ignore the prefix and detect a reading by regex plus inter-key gap.
- Android may show a "select keyboard layout" prompt for a new physical keyboard (PLAUSIBLE, not verified); the US-English requirement makes this a user-visible setup step.
- HID devices use the system pairing UI; no GATT access is possible from apps for devices in HID mode (Android hides HID GATT services from apps, PLAUSIBLE; Sylvac says an instrument in HID profile "cannot be connected by a program" [S27]). Choose the profile before buying: Sylvac and Garant let you switch; iGaging B06 evidence points to HID only.
- Evaluate HID as `CaptureMethod.HID_WEDGE`, confirmation default = "needs user confirm" because there is no unit and no frame integrity.

## 5. Android platform facts

### 5.1 Permissions [S30]
VERIFIED from the Android docs:
- Target API 31+: `BLUETOOTH_SCAN` (runtime) to scan; `BLUETOOTH_CONNECT` (runtime) to talk to bonded/connected devices; `BLUETOOTH_ADVERTISE` only if advertising. Legacy `BLUETOOTH`/`BLUETOOTH_ADMIN` with `maxSdkVersion=30`.
- `android:usesPermissionFlags="neverForLocation"` on `BLUETOOTH_SCAN` removes the need for location permission **and filters some BLE beacons from scan results**. That is acceptable for caliper scanning (named connectable devices) but means we should scan with explicit filters and not rely on beacon-style adverts. Sylvac's sample uses exactly this manifest [S1].
- All three Bluetooth permissions are in the "Nearby devices" group; the user sees one prompt.
- Android 11 and below need location permission to scan; our min SDK should be 31 (Sylvac's own sample sets minSdk 33 so that no location permission and no deprecated GATT callbacks are needed). Pixel 10 Pro Fold is far above this.
- The platform `connectGatt(Context, boolean, BluetoothGattCallback)` is documented as **deprecated in API 37** in favour of a `BluetoothGattConnectionSettings` overload [S31]. Isolate it in one class.

### 5.2 Companion Device Manager [S32]
`CompanionDeviceManager` (API 26+) can scan and associate on the app's behalf without location permission (Location Services must still be on), shows a system chooser, and an association grants rights to start the app and a foreground service from the background (`REQUEST_COMPANION_*`) and, from API 36, `startObservingDevicePresence(ObservingDevicePresenceRequest)` binds a `CompanionDeviceService` while the device is in BLE range. Docs say CDM does not itself create connections. Decision: use CDM as the **optional** "keep-alive and no-scan-permission" path; the primary path is `BLUETOOTH_SCAN` with name/service-UUID filters. Open question: how GrapheneOS handles CDM (see section 5.5).

### 5.3 Foreground and background
- A foreground service of type `connectedDevice` needs `FOREGROUND_SERVICE_CONNECTED_DEVICE` plus a runtime Bluetooth permission (`BLUETOOTH_CONNECT`, `_SCAN`, or `_ADVERTISE`) [S33]. Android's own docs steer continuous device interaction toward CDM presence observation [S33].
- For Métrologie the measuring session is foreground (AR camera visible), so an activity-bound connection plus a foreground service while a session is open is sufficient. Background capture of button presses with the screen off is a nice-to-have; HID wedge cannot do it (see 4); GATT can with a foreground service.
- Doze, battery-optimisation and OEM task-killing behaviour: not tested.

### 5.4 Concurrent connections
No official number. Evidence: historic Bluedroid limit of 7 concurrent GATT links, some reports of 13 on Android 9+, vendor-specific higher limits, and one report that the stack hangs on the 8th connection with `autoConnect=true` [S37]. All L reliability. Our needs are 1-3 instruments (caliper + laser meter + angle gauge), which is within every reported limit. FUTURE test: 3 simultaneous connections on the Pixel 10 Pro Fold while the camera and ARCore are running (radio coexistence and CPU load are plausible failure causes).

### 5.5 GrapheneOS
Pixel 10 Pro Fold + GrapheneOS is AOSP-based without Google Play services. Standard Bluetooth LE through the framework API should work; I found only anecdotal forum reports about Bluetooth (Android 14 QPR2 regressions with some peripherals, contact-sharing bug for hands-free devices) and nothing about BLE instrument apps [S39]. Treat as UNVERIFIED; experiment 3 in the brief (verify on the actual device) is the only real answer. Specific checks: Nearby-devices prompt flow, CDM association, background connect after screen off, scanning with `neverForLocation`.

### 5.6 Kotlin BLE libraries [S36]

| Library | Licence | Language/style | Latest release (date) | Last push | Notes |
|---|---|---|---|---|---|
| Nordic **Android-BLE-Library** | BSD-3-Clause | Java, callbacks, operation queue, optional bonding | 2.11.0 (2025-09-11) | 2026-12-03 | Mature, still maintained; README says a Kotlin successor "eventually will replace this one" |
| Nordic **Kotlin-BLE-Library** | BSD-3-Clause | Kotlin, coroutines/Flow, now with GATT *server* role | 2.0.0-beta12 (2026-12-02) | 2026-12-03 | Active but beta; API not stable |
| **Kable** (JuulLabs) | Apache-2.0 | Kotlin Multiplatform, coroutines/Flow | 0.46.0 (2026-11-17) | 2026-12-04 | Active; this release changed default MTU to 517 and added GATT-cache refresh on Android. KMP helps a future Android XR/desktop inspector |
| **RxAndroidBle** | Apache-2.0 | Java + RxJava3 | 1.19.1 (2025-06-06) | 2025-06-06 | Slower pace, Rx dependency; not recommended for a new Kotlin codebase |
| Raw framework `BluetoothGatt` | Android SDK | Kotlin | n/a | n/a | Sylvac's MIT sample uses only this (559-line instrument class) and shows the whole lifecycle [S1] |

All four are licence-compatible with an AGPL-3.0 app. Recommendation: define our own `GattLink` interface (section 7) and start with **Kable** for the coroutine ergonomics and multiplatform reach, keeping the raw-framework implementation (adapting Sylvac's MIT sample) as the reference/fallback when a device needs low-level control (bonding, descriptor reads, explicit connection parameters). I have not read Kable's source in this session; whether it exposes everything the inspector needs (raw descriptor reads, service-changed handling, per-operation timeouts) is HYPOTHESIS to be checked in a spike.

## 6. Reconnect, button capture, and streaming: what a driver must support

| Behaviour | Sylvac | Bosch GLM | HID calipers | ESP32 adapter (ours) |
|---|---|---|---|---|
| Streaming | yes (SDS notify) | on laser-on (frames per measurement) | no | design choice |
| Button capture | yes (DataSend indicate) | device key triggers measurement, app triggers laser | the only mode | yes, plus optional stable-value auto-capture |
| Remote trigger | `STO`/value request via SMS | `C0 56 ...` write [S17] | no | Digimatic REQ line |
| Advertising while idle | ~7 s interval [S1] | non-connectable beacon (~8 s) when powered off [S18] | on pairing only | ours |
| Reconnect | direct connect on advert + autoConnect fallback | app-specific | manual | ours |

## 7. Proposed modular driver architecture

Principles: (1) transport knows nothing about instruments; (2) decoders are pure, deterministic and replayable from recorded frames (unit-testable on a Linux CI box with no Bluetooth); (3) capabilities, not instrument classes, are what the measurement UI consumes; (4) raw bytes are always retained.

```mermaid
flowchart TB
  subgraph Android
    DM[DiscoveryManager<br/>scan + CDM + HID inventory]
    CS[ConnectionSupervisor<br/>slots, backoff, FGS]
    T[Transport<br/>BleGatt, HidKeys, Rfcomm, UsbSerial, Replay, Simulated]
    RL[(RawFrameLog)]
    DEC[ProtocolDecoder<br/>pure Kotlin/JVM]
    INS[Instrument<br/>capabilities]
    REG[DriverRegistry<br/>matchers + profiles]
  end
  DM --> REG --> CS --> T
  T --> RL
  T --> DEC --> INS
  INS --> APP[Measurement pipeline]
  RL --> DEC
  INSP[GATT/HID Inspector] --> T
  INSP --> RL
```

```kotlin
// ---------- transport: bytes in, bytes out, nothing else ----------
enum class TransportKind { BLE_GATT, BLE_HID_KEYS, BT_CLASSIC_RFCOMM, USB_SERIAL, REPLAY, SIMULATED }

data class RawFrame(
    val deviceId: DeviceId,
    val channel: String,          // GATT characteristic UUID, "hid:key", "rfcomm", "usb"
    val kind: FrameKind,          // NOTIFY, INDICATE, READ_RESPONSE, DESCRIPTOR_READ, KEY_DOWN, KEY_UP, WRITE_ECHO
    val bytes: ByteArray,
    val monotonicNanos: Long,     // SystemClock.elapsedRealtimeNanos, for pose alignment
    val wallClock: Instant,
    val meta: Map<String, String> = emptyMap()  // e.g. hid device name/vendor/product, scancode
)

interface Transport {
    val kind: TransportKind
    val link: StateFlow<LinkState>        // Connecting, Bonding, SettingUp, Ready, Reconnecting, Lost, Closed
    val inbound: Flow<RawFrame>
    suspend fun open(plan: SetupPlan)     // decoder-supplied subscribe/read list
    suspend fun write(channel: String, bytes: ByteArray, withResponse: Boolean = false)
    suspend fun read(channel: String): ByteArray
    suspend fun snapshot(): GattSnapshot? // services/chars/descriptors/properties, MTU, bond state
    suspend fun close()
}

// ---------- decoder: pure functions, no Android types ----------
interface ProtocolDecoder<S> {
    val protocolId: String        // "sylvac.sds-sms/1", "digimatic.spc/1", "bosch.glm-mt/1", "hid.wedge/1"
    fun setupPlan(gatt: GattSnapshot?): SetupPlan          // which chars to subscribe, which descriptors to read
    fun initialState(): S
    fun decode(state: S, frame: RawFrame): Decoded<S>      // new state + events
}
data class Decoded<S>(val state: S, val events: List<DecodedEvent>)

sealed interface DecodedEvent {
    data class Reading(val kind: ReadingKind /* LIVE, BUTTON, TRIGGERED */, val si: BigDecimal,
        val dimension: Dimension /* LENGTH, ANGLE */, val displayUnit: String?, val resolutionSi: BigDecimal?,
        val mode: MeasureMode?, val valid: Boolean, val rawText: String?) : DecodedEvent
    data class Status(val battery: Int?, val unitChanged: String?, val profile: String?, val calibrationDue: LocalDate?) : DecodedEvent
    data class Identity(val manufacturer: String?, val model: String?, val serial: String?, val firmware: String?) : DecodedEvent
    data class Diagnostic(val level: Level, val message: String, val frame: RawFrame?) : DecodedEvent  // unparseable data is kept, never dropped
}

// ---------- capabilities: what the measuring workflow cares about ----------
sealed interface Capability
interface LengthSource : Capability { val readings: Flow<ReadingEvent> }
interface AngleSource : Capability { val readings: Flow<ReadingEvent> }
interface LiveStream : Capability { val live: Flow<LiveValue> }          // continuous values with stability flag
interface ButtonCapture : Capability { val presses: Flow<ReadingEvent> } // instrument-side confirm
interface RemoteTrigger : Capability { suspend fun requestReading(timeout: Duration): ReadingEvent }
interface Zeroable : Capability { suspend fun zero() }
interface UnitControl : Capability { suspend fun setUnit(u: LengthUnit) }
interface BatteryReporting : Capability { val battery: StateFlow<Int?> }
interface CalibrationInfoSource : Capability { suspend fun calibration(): CalibrationSnapshot? }

interface Instrument {
    val id: InstrumentId                    // stable across reconnects (see identity rules below)
    val identity: StateFlow<InstrumentIdentity>
    val type: InstrumentType                // CALIPER, MICROMETER, DEPTH_GAUGE, DIAL_INDICATOR, LASER_DISTANCE, ANGLE_GAUGE, SCALE, OTHER
    val status: StateFlow<InstrumentStatus> // link state + battery + warnings
    fun <C : Capability> capability(kind: KClass<C>): C?
}

// ---------- discovery and registry ----------
data class Advert(val name: String?, val flags: Int?, val serviceUuids: Set<UUID>,
    val serviceData: Map<UUID, ByteArray>, val manufacturerData: Map<Int, ByteArray>, val rssi: Int, val address: String)

interface DriverFactory {
    val driverId: String
    val matchers: List<Matcher>                          // advert-level: name prefix, service UUID, service-data UUID
    fun confirm(snapshot: GattSnapshot): Match?          // GATT fingerprint after connect (false-positive guard)
    fun create(device: DiscoveredDevice, transport: Transport, profile: InstrumentProfile?): Instrument
}

// Declarative profile for simple devices, shipped as data, user-importable from the Inspector:
//   { "match": {"namePrefix": "SY"}, "notify": [{"char": "00005020-...", "decode": "int32le", "scale": "1e-9 m"}], ... }
data class InstrumentProfile(val id: String, val schemaVersion: Int, val match: ..., val channels: ..., val specMaxError: Quantity?)
```

**Identity rules.** A physical instrument's `InstrumentId` is derived, in order of preference, from: serial number from the Device Information Service, Sylvac `NUM`/SMS Free slot, a user-assigned label stored on first pairing, and finally the (possibly rotating) BLE address plus advert fingerprint. Android may expose a resolvable private address for bonded devices; do not use the MAC as identity without checking (HYPOTHESIS: cheap peripherals mostly use static addresses).

**Discovery and pairing flow.**

```mermaid
sequenceDiagram
  participant U as User
  participant DM as DiscoveryManager
  participant R as DriverRegistry
  participant S as ConnectionSupervisor
  participant T as Transport
  U->>DM: Add instrument
  DM->>DM: BLE scan (filters from registry) + HID inventory
  DM->>R: Advert -> candidate drivers
  R-->>U: Candidate list (name, driver, signal, adv value if present)
  U->>S: Select
  S->>T: connect (direct), bond if profile needs it
  T-->>R: GattSnapshot -> confirm(fingerprint)
  alt no driver matches
    R-->>U: Open in GATT Inspector (unknown device)
  else matched
    S->>T: open(setupPlan)
    T-->>S: Ready; identity + battery events
  end
```

**Connection supervision.** One coroutine per instrument; states `Connecting -> Bonding? -> SettingUp -> Ready -> Reconnecting`. Reconnect policy copied from the Sylvac sample (MIT): direct connect when an advert is seen, exponential back-off with `autoConnect=true` as a background fallback, explicit link drop on Bluetooth toggle, ignore callbacks from stale `BluetoothGatt` objects, serialise GATT operations through one queue with a per-op timeout. Policy knobs per driver (advert interval, whether to subscribe lazily to save instrument battery).

**Raw-data retention.** Every `RawFrame` goes to an append-only log (SQLite table or length-prefixed binary) *before* decoding, keyed by session and device; decoded events reference frames by id. Keep the decoder id and version with every decoded measurement so a bug fix can re-decode history. Retain raw frames for the life of the project (they are small); rotate only the inspector's high-rate sessions. Export as JSON Lines and as btsnoop-compatible when possible.

**Generic GATT inspector tool** (needed for every unknown caliper; also the vehicle for the purchase checklist in HARDWARE_COMPATIBILITY.md). Features: (1) scan list with raw advert dump (name, flags, UUIDs, service data, manufacturer data) and RSSI; (2) connect and enumerate services/characteristics/descriptors with properties, decoded 0x2904 formats, and DIS/Battery auto-read; (3) read/subscribe individually or "subscribe to everything notify/indicate"; (4) live view of each value as hex, ASCII, int8/16/32 LE/BE, float32, with per-byte change highlighting while the user moves the jaws or presses buttons (finds the measurement bytes); (5) write tool with confirm dialog for unknown characteristics; (6) session recorder to JSON Lines with advert snapshots and timings; (7) "Replay" transport that feeds a recorded session into a decoder so decoders can be developed without the device; (8) "create profile draft" from selected characteristic and scale; (9) a HID mode that logs `KeyEvent`s with device name/vendor/product, key code, scan code, characters and timing, to settle the F24/layout questions; (10) share-with-redaction (strip MAC addresses/serials) for community sniff sharing. Reference: Nordic nRF Connect is the usual tool; building ours into the app means it works on the target phone with the same OS stack.

**Testing strategy.** Golden-file tests per decoder: bytes in, events out, taken from the vendor spec examples (Sylvac: `A0 06 3A 01` with exponent -9 = 20.58 mm; advert `E8 23 03 00` = 20.58; `0x1302` parameters; Bosch float `2C 43 9C 3E` = 0.3052 m). A simulated transport that emits those frames lets UX be developed with no hardware (Sylvac's sample ships such a simulator [S1]).

## 8. Measurement data model (brief section 6)

```kotlin
enum class Provenance { INSTRUMENT_READING, MANUAL_ENTRY, VISUAL_ESTIMATE, INFERRED, USER_ASSUMPTION }   // brief section 3: never blur these
enum class CaptureMethod { BUTTON_ON_INSTRUMENT, APP_TRIGGER, STREAM_STABLE_AUTO, STREAM_USER_TAP, HID_WEDGE, LASER_TRIGGER, IMPORTED, SIMULATED }
enum class Confirmation { PROPOSED, CONFIRMED_BY_USER, REJECTED, SUPERSEDED, AUTO_ACCEPTED }

data class Quantity(val siValue: BigDecimal, val dimension: Dimension,    // metres or radians
                    val displayUnit: String?, val displayDecimals: Int?)  // what the instrument showed

data class Uncertainty(
    val instrumentResolutionSi: BigDecimal?,       // reported by instrument (Sylvac Parameters) or profile
    val instrumentMpeSi: BigDecimal?,              // maximum permissible error from the model's datasheet/profile; NOT reported over BLE
    val technique: TechniqueUncertainty?,          // jaw alignment, contact force, temperature, operator; filled by WS-F methods
    val combinedStandardSi: BigDecimal?,           // computed, with the formula version recorded
    val basis: String)                             // "datasheet", "gauge-block check 2026-01-02", "assumed"

data class CalibrationSnapshot(
    val lastCalibrated: LocalDate?, val nextDue: LocalDate?,   // Sylvac LCAL?/NCAL? when available
    val zeroOffsetSi: BigDecimal?, val verification: List<VerificationRef>, val source: String)

data class RawRef(val frameIds: List<Long>, val decoderId: String, val decoderVersion: String, val rawText: String?)

data class SpatialContext(
    val frameId: String?,                     // object-relative coordinate system (WS-F)
    val devicePoseAtCapture: Pose?, val trackingState: String?, val poseTimeOffsetMs: Long?,
    val anchorIds: List<String>, val contactPointsInFrame: List<Point3>?,   // jaw contact points if instrument tracking exists
    val notes: String?)

data class Measurement(
    val id: Uuid, val revision: Int, val supersedes: Uuid?,           // append-only edits
    val projectId: Uuid, val sequence: Long,
    val provenance: Provenance,
    val instrument: InstrumentRef?,                                   // id, type, make/model/serial, firmware, driver+version, transport
    val measurementType: MeasurementType,                             // OUTSIDE_LENGTH, INSIDE_LENGTH, DEPTH, STEP, DIAMETER_OUTSIDE/INSIDE, DISTANCE_LASER, ANGLE, ...
    val value: Quantity, val resolution: Quantity?, val uncertainty: Uncertainty?,
    val calibration: CalibrationSnapshot?,
    val capturedMonotonicNanos: Long, val capturedAt: Instant, val instrumentTimestamp: Instant?,
    val captureMethod: CaptureMethod, val confirmation: Confirmation, val confirmedAt: Instant?,
    val raw: RawRef?,                                                 // null only when provenance != INSTRUMENT_READING
    val featureRef: FeatureRef?, val constraintRef: ConstraintRef?,   // links into model graph (WS-E)
    val spatial: SpatialContext?, val notes: String?)
```

Design notes: SI values stored as exact decimals (the instrument's integer count x power of ten, not a float); the displayed unit and decimals are kept for fidelity. Edits create a new revision; the raw record is never mutated. Mode (min/max/delta) from Sylvac Parameters must map to a distinct `measurementType` or a flag, otherwise a "max" reading will be silently treated as a normal length. Time alignment: BLE notifications arrive tens of milliseconds after the event; store monotonic receive time and let the AR layer interpolate pose (the model carries `poseTimeOffsetMs` to record the correction used).

## Recommendations

1. **Make Sylvac the reference driver** for experiments 1-3: implement SDS/SMS from the specification, reusing the MIT Android sample's connection state machine. This de-risks Android, GrapheneOS and Pixel BLE separately from the unknown cheap-caliper protocols.
2. Treat **ESP32 + wired caliper** as the main "cheap" path, with our own documented GATT profile that mirrors Sylvac's design (integer + exponent + unit/resolution parameters + button-event characteristic), so the same decoder logic covers both.
3. Build the **GATT/HID inspector first**; it is the tool that will settle every unverified claim below and the one reusable asset for anyone with an odd caliper.
4. Treat HID wedge as a supported-but-degraded transport (`HID_WEDGE`, always user-confirmed), implemented with a foreground-activity key sink, not a text field.
5. Minimum SDK 31 (target latest), `BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`; CDM as optional enhancement; `connectedDevice` foreground service only while a session is open.
6. Start with Kable behind our own `Transport` interface; keep a raw `BluetoothGatt` implementation for the Sylvac reference path and for inspector low-level needs.
7. Keep raw frames forever; never store a measurement without a raw reference unless its provenance says it is not an instrument reading.

## Open questions / unverified

- Whether cheap BLE-GATT calipers (SHAHE 5101L, Garant HCT APP mode, iGaging app mode, Dasqua BT) expose a readable, unencrypted measurement characteristic. No public reverse engineering found for any of them. The SHAHE review (S25) could not be read.
- Whether the iGaging 100-700-B06 has any GATT mode besides HID; whether it needs bonding.
- Android delivery of unmapped HID keys (F24/scan code 194) to `onKeyDown`; keyboard-layout prompts; whether a foreground activity without a focused text field receives all characters.
- Sylvac notification rate, latency, and battery effect of streaming; maximum simultaneous connections on the Pixel 10 Pro Fold; behaviour under GrapheneOS.
- Mitutoyo U-WAVE-TMB/TCB GATT layout; Mahr i-Stick radio (looks proprietary); INSIZE wireless radio type; Leica DISTO UUIDs and notification type; Mileseey and angle gauges (Wixey and others: nothing found).
- Official Digimatic timing and signal-level specification (pamphlet and proscale PDF not readable here) and the exact meaning of the unit nibble beyond 0 = mm.
- Sylvac PDFs (SDS/SMS/profile specs) were not text-extracted; README summaries only.
- Kable/Nordic library internals vs. our inspector requirements.
- Whether Bluetooth SIG IMDS is usable or relevant for calipers.
