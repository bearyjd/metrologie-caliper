# Hardware compatibility: Bluetooth measuring instruments

Workstream WS-B, Phase 0. Research date 2026-12-06. `[S#]` = `docs/sources/WS-B.md`. Protocol detail, Android specifics, driver architecture and data model are in `docs/BLUETOOTH_PROTOCOLS.md`.

Evidence labels: VERIFIED, DEMONSTRATED, PLAUSIBLE, HYPOTHESIS, FUTURE. **I did not own or test any instrument.** Bash failed mid-session (disk full), so some planned repo checks were not done; they are listed under "unverified". Prices are retail snippets from 2025-2026 listings and vary by region; treat them as order-of-magnitude.

## 1. Instrument families at a glance

Transport key: **GATT** = BLE custom/standard GATT; **HID** = BLE keyboard emulation; **SPP** = Bluetooth Classic serial; **PROP** = proprietary non-phone radio; **WIRED** = SPC/clock-data port needing an adapter.

| Family / model | Transport | Protocol documentation | Streaming / button | Reconnect | Approx. price | Overall status for Métrologie |
|---|---|---|---|---|---|---|
| **Sylvac** S_Cal EVO BT Smart (810.1506.10 etc.), other `SY`/`MTY` instruments | GATT (SIMPLE/PAIR profile); HID profile selectable | **Official, current**: SDS+SMS specs, MIT Android Kotlin example, Python/Rust/C libs [S1, S2] -- VERIFIED | both: SDS notify (live), SMS DataSend (button); SVR "send on change" | documented, ~7 s idle advertising; direct-connect-after-advert recommended [S1] | new EUR 223.50 ex-VAT (150 mm) [S28]; used about EUR 90 on eBay [S10] | **Best-documented; recommended reference instrument** |
| **SHAHE 5101L** (wireless "L" variants, e.g. 5110-150 family) | BLE (claimed by reviewer) [S25] | None public found; reviewer reports sniffing and writing a custom app | review says continuous BT measure mode exists but is forgotten at power-off | unknown | about GBP 35 on AliExpress [S25] | Cheapest candidate for a true GATT cheap caliper. UNVERIFIED (page unreadable; snippet only) |
| **iGaging** Origin Cal iP54 100-700-B06 (also B04/B08, 100-670-B06 etc.) | HID keyboard when used with PC/phone; app mode may exist | None public. NVDA add-on author documents HID: DATA types "F24, space, value" [S11] | button only (HID) | no auto-reconnect, hold DATA about 5 s (single user report) [S24] | USD 63-120 [S29] | Cheap and available; HID-only as far as evidence goes. Possible GATT in "app" mode UNVERIFIED |
| iGaging Origin dongle ("Bluetooth Smart adapter for Origin devices, 100-700 series") | adapter, protocol unknown | none found | unknown | unknown | unknown | not assessed |
| **Garant/Hoffmann HCT** calipers (412790, 412780, IP67 412781) | BLE with two selectable modes: HID ("HCT-DC_HID") and APP ("HCT-DC", Hoffmann Connected Tools app) [S23] | None public for APP mode; manual describes HID mode | button only (DATA key or app request) | n/a; auto sleeps after 10 min, wakes on movement | not reliably found (one listing snippet shows a nonsensical EUR 8.28) | Worth buying once for a GATT sniff; dual mode like Sylvac. UNVERIFIED |
| **Dasqua** Bluetooth absolute caliper (Zoro, about USD 124) | unknown | none found | unknown | unknown | USD 124 | not assessed |
| **HARDELL**, other Amazon/AliExpress "Bluetooth caliper" | unknown, most likely HID (Hackaday comment: they "function out of the box as a Bluetooth keyboard") [S26] | none found; no HARDELL-specific source found | button | unknown | typically USD 30-80 | UNVERIFIED; buy-and-inspect only. Search for HARDELL returned nothing |
| **Mitutoyo** U-WAVE-TMB (micrometers) / TCB (calipers) | BLE 4.2, proprietary; Mitutoyo app; Windows "virtual serial bus" driver [S22] | **No public GATT spec or SDK found** | button/DATA on instrument, app display | unknown | transmitter about USD 205; with caliper about USD 296 [S22] | Expensive, sniff required. Not for first caliper |
| Mitutoyo U-WAVE-T / -R (older) | PROP 2.4 GHz to USB receiver (keyboard or virtual COM) [S22] | receiver output documented by Mitutoyo (not read) | button | n/a | USD 200+ per link | Android would need USB host; FUTURE |
| **Mitutoyo Digimatic SPC port** (any Digimatic caliper/micrometer/indicator) | WIRED | VERIFIED layout via code [S8, S4]; official pamphlet not read | request-driven (REQ line) | n/a | caliper USD 100+; cable USD 15-40 | Excellent target for our ESP32 adapter |
| **Chinese 24-bit scale port** (SHAHE/Neiko/Vernier/many iGaging non-BT, DRO scales) | WIRED, continuous | Shumatech page [S9] + several code bases [S5-S7]; per-model variants | continuous (about 3 Hz, or 50 Hz fast) | n/a | caliper USD 15-40 | Cheapest hackable path; per-model decode required |
| **Mahr** MarCal 16 EWRi | PROP radio + i-Stick receiver (up to 8 instruments, about 12 m) [S40]; MarConnect | no public spec found | DATA button / MarConnect | n/a | about USD 233 (one listing) | Not phone-direct; low priority. Mahr may also offer Digimatic-compatible wired output: UNVERIFIED |
| **INSIZE** wireless calipers (1113-xxx, 1188-xxxAWL; 1108 series wired data output) | radio type unstated in listings [S41] | none found | unknown | unknown | USD 306-611 (wireless), about USD 130 (1108) | Not assessed; ask vendor |
| **Wixey** / other angle gauges, digital protractors | none found | none found | none found | none found | n/a | No BLE evidence found. Use the phone's IMU for coarse angles; revisit when an actual BLE angle gauge is identified |
| **Bosch GLM 50-27 CG / 120 C** laser | BLE GATT, vendor frames, no pairing observed | **DEMONSTRATED** (ketan repo, BSD-3, 2026-10) [S14, S17] | frames when laser measures; app can trigger | app-specific | USD 100-250 | Good coarse/long-range source |
| **Leica DISTO** (X3, D2, D110...) | BLE | none public; vendor SDK exists [S19]; UUIDs conflicting [S18] | about 2 Hz continuous possible [S20] | unknown | USD 150+ | HYPOTHESIS only |
| **Huepar S120R-BT** laser | BLE GATT `0xAE30` | third-party decode from APK (no licence) [S21] | yes | unknown | USD 50-100 | Reference only |
| **Mileseey** lasers | BLE (app) | none found | n/a | n/a | USD 40-100 | Not found |
| **DIY ESP32 + wired caliper** | our own GATT | ours | our choice | ours | about USD 15-20 parts + caliper | Fallback plan, section 6 |

## 2. Open-source repositories inspected

All cloned with `--depth 1` into `/tmp/metrologie-research/<name>/`, read only, never built or run. Licences are as found in the repo; no code was copied.

| Repo | Commit | Last commit | Licence | What it actually is | Reuse verdict |
|---|---|---|---|---|---|
| SylvacDev/BluetoothDevTools | `83af4ab` | 2026-11-26 | MIT for sample code (Android example, Python example, Rust, C header, README snippets); "Sylvac Free License" for PDFs/DLLs/compiled libs (share unmodified, no modification/resale) | Official specs + examples. Android example is 1,944 lines of Kotlin/Compose, no dependencies, minSdk 33, `neverForLocation` manifest | **Adapt** the MIT Android sample; link (do not vendor) the PDFs |
| stv0g/sylvac-measure (Codeberg) | `f8f7bad` | 2026-06-21 | Apache-2.0 | Python/bleak SDS+SMS client; second independent decode; tested only on one S_Cal EVO | **Reference** for command set and tests; Apache-2.0 compatible with AGPL |
| cesine/SylvacCalipers | `ba674b9` | 2016-02-22 | Apache-2.0 | Android BluetoothLeGatt sample + UUID name table; "we do not know what these characteristics mean"; no measurement decode | **Avoid**; superseded by official spec |
| Benjaminbburn/Bluetooth-Calipers | `e0668d3` | 2022-05-30 | **none** | ESP32 + 2N2222 REQ driver + BleKeyboard; reads 13 nibbles from an iGaging/Mitutoyo 5-pin port, types value on button press (short press = no Enter, long = Enter). Busy-wait loops with no timeout. Not a BLE instrument driver | **Reference only** (cannot copy: no licence). Hardware pin-out is useful |
| mirdej/calipers | `540631a` | 2024-08-30 | MIT header on `Calipers.h`; no top-level LICENSE file | ESP32-C3 BLE keyboard bridge + `Calipers` class for Shumatech two-word protocol using a clock ISR | **Adapt** idea; confirm licence before copying; note the BLE-minus-sign bug workaround |
| Mew463/esp32-caliper | `6499ba0` | 2024-11-15 | no LICENSE file found | KiCad board + sketch; triple-sample voting; reports 1.5 V levels need a transistor-inverter shifter (an IC level shifter "didn't work at all") | **Reference** |
| alexandremendoncaalvaro/digital-caliper-hack-ble | `1a6e9b5` | 2019-10-31 | MIT | Arduino single-word 24-bit decode + BLE serial module; scale factors differ from [S6] | **Reference** (shows variant spread) |
| Roger-random/mitutoyo | `28900ef` | 2020-12-18 | MIT | Digimatic 13-nibble reader, layout in comments | **Adapt** for the ESP32 firmware |
| MachineryEnchantress/SpeakingCaliperApp | `e50ac78` | 2020-07-23 | GPL-3.0 | Android `EditText` + TTS; the HID-wedge Android example | **Reference**; GPL-3.0 is AGPL-compatible but nothing here is worth copying |
| seb-naudet/igaging-caliper | `a963372` | 2026-11-09 | GPL-2.0 | NVDA add-on for iGaging 100-700-B06 as HID | **Reference** (GPL-2.0-only is not AGPL-3.0 compatible for copying); useful behaviour evidence |
| JPDoesDev/Blind-Calipers | `995d363` | 2026-12-02 | MIT | Rust evdev reader + MCP server for HID calipers | **Reference** for wedge parsing rules |
| ketan/Bosch-GLM50C-Rangefinder | `718b857` | 2026-10-23 | BSD-3-Clause | ESP32 (NimBLE) and Python readers for Bosch GLM 50-27 CG | **Adapt** for a Bosch driver |
| piannucci/pymtprotocol | `15040e2` | 2017-05-10 | none | macOS-only GLM 100 C MT-protocol re-implementation | **Reference only** |
| pklaus/bsch | `430a303` | 2021-04-18 | none seen | GTC 400 C thermal camera tools; GLM BLE is "planned", no code | **Avoid**; a search summary overstated it |
| Toshi2020/Bluetooth-Digital-Caliper | `aa1ecc3` | 2025-10-03 | GPL-3.0 | Not inspected beyond file listing (CaliperBLE folder + Fusion 360 file) | not assessed |

Not examined (Bash failure): Kable/Nordic library source code, `freecad-instrumentinput` (the Sylvac FreeCAD add-on by the same author as `sylvac-measure`), Android-BLE-Monitor.

## 3. Findings per family

### 3.1 Sylvac
- Everything needed to implement a driver is public and maintained: UUIDs, payload formats, advertisement layout, commands, reconnect advice (details in BLUETOOTH_PROTOCOLS section 3.1). The repo was updated 2026-11-26, i.e. the vendor is actively supporting third-party developers, and states Android example is "preview" and "native development on other platforms is not supported by Sylvac" [S1].
- Instrument must be in SIMPLE (default) or PAIR profile; HID blocks apps [S27]. The Parameters bitmap can express resolutions from 100 um down to 0.01 um; the actual resolution of a given model comes from the instrument (a "Micron" S_Cal EVO variant exists at a higher price [S28]).
- The FreeCAD-input author used a used S_Cal EVO and reports the BLE model works from Python on Linux, macOS and Windows [S10]. A discontinued model status appears in `sylvac-measure` README: S_Cal EVO "discontinued", so check which Sylvac model is currently sold (the K-Met and Tester listings still list "S_Cal EVO BT Smart" in stock [S28]).
- Risk: price (EUR 224 new). Mitigation: buy used.

### 3.2 Cheap generic "Bluetooth calipers"
- The dominant observed behaviour is HID keyboard emulation. Evidence: iGaging B06 add-on README, Hackaday comment, AppleVis threads, Garant HCT manual [S11, S24, S26, S23]. Several brands (Sylvac, Garant) let the user choose HID versus an app/GATT mode; this suggests the "app" mode of cheap calipers is the interesting target, but I found **no public reverse engineering of any cheap caliper's GATT** protocol. The SHAHE 5101L review suggests one exists and is not hard to sniff, but I could not read it [S25].
- HARDELL specifically: nothing found. Do not assume a HARDELL caliper has any app protocol.

### 3.3 iGaging
- 100-700-B06 behaves as "Bluetooth Keyboard" and types `F24`, a space and the reading; the author tested only that model [S11]. B04 and B06 share a manual (AppleVis, single report) [S24]. iGaging also sells wired Origin calipers with a 5-pin SPC-style port (pin-out GND/DATA/CK/NC/REQ per [S4]) that the Bluetooth-Calipers project reads.
- iGaging's phone app protocol: not found.

### 3.4 Mitutoyo
- Digimatic wired interface is the most widely supported standard in the metrology world, readable with an Arduino (VERIFIED code). U-WAVE Bluetooth transmitters would make a wireless version, but no GATT documentation is public, and the unit costs more than a Sylvac caliper. Recommend our own ESP32 adapter instead, which gives the same Digimatic data path at roughly a tenth of the cost.

### 3.5 Mahr, INSIZE, Wixey
- Mahr wireless uses the i-Stick receiver [S40]; INSIZE wireless radio unspecified [S41]; Wixey and other angle gauges: no Bluetooth protocol evidence found. All three: not assessed beyond a vendor search. I did not verify whether Mahr or INSIZE wired outputs are Digimatic-compatible. Both families are likely to require the wired adapter path.

### 3.6 Laser distance meters
- Bosch GLM: demonstrated; Leica: unverified; Huepar: third-party decode; Mileseey: nothing. Laser meters give +/- 1.5-2 mm over long ranges, so their role is overall dimensions and AR anchoring, not caliper-class features. They share a transport with calipers (BLE GATT) and can use the same driver architecture.

## 4. What changes vs. the brief

1. "Not every Bluetooth caliper exposes an accessible BLE characteristic": confirmed more strongly than the brief assumed. The common case is HID, and the "cheap generic BLE GATT caliper" is unproven.
2. "SylvacCalipers" and "Bluetooth-Calipers" are not equivalent leads: the first is obsolete and the second is a wired-port bridge (see section 2).
3. Mitutoyo U-WAVE is not cheap and not documented; the cheaper route to Digimatic data is the ESP32 adapter.
4. Sylvac's official documentation, sample app and libs make Sylvac a stronger reference platform than the brief's "generic commodity" framing suggests.

## 5. Android/GrapheneOS compatibility summary

| Item | Status |
|---|---|
| BLE GATT instruments | Works with standard framework API; no Play Services needed (Sylvac sample uses framework API only) [S1] |
| Permissions | `BLUETOOTH_SCAN` (neverForLocation) + `BLUETOOTH_CONNECT` [S30] |
| HID instruments | Foreground window only; needs key-sink test; F24 mapping uncertain [S34] |
| Simultaneous connections | no official limit; 1-3 instruments expected to be fine; must be tested [S37] |
| GrapheneOS | no BLE-specific blockers found; also no positive evidence; run experiment 3 [S39] |
| API 37 | `connectGatt` overload deprecated; wrap it [S31] |

## 6. Recommended first caliper and fallback

### 6.1 Decision

| Option | Cost | Software risk | Hackability | Verdict |
|---|---|---|---|---|
| **A. Used Sylvac S_Cal EVO BT Smart 150 mm** (810.1506.10 or Micron 810.9506.10) | about EUR 90-130 used, EUR 224 new | lowest (full spec + MIT sample) | high (documented commands, calibration dates, resolution) | **Primary reference: buy one** |
| B. SHAHE 5101L ("wireless L") | about GBP 35-45 | unknown (BLE, undocumented) | probably high (reviewer sniffed it) | **Buy one as the cheap-GATT probe** |
| C. iGaging 100-700-B06 | USD 63-70 | HID only as far as known | low | **Buy one as the HID probe** (same behaviour as most cheap BT calipers) |
| D. Garant/Hoffmann HCT 150 mm | unknown (likely EUR 60-120) | unknown (APP mode) | medium | Second-wave probe if SHAHE fails |
| E. ESP32-C3 + wired caliper (any Digimatic or 24-bit unit) | about USD 15-20 + caliper USD 15-40 (iGaging/Neiko-class) | medium (our firmware) | highest (fully open) | **Fallback and likely long-term cheap path** |

"Cheapest most hackable first caliper": for the Phase-0 experiments, **A** removes protocol uncertainty so experiments 1-3 test Android/GrapheneOS and not reverse engineering; **B + E** are the cheap, hackable paths. If only one purchase is possible before experiment 1, buy A used; if budget under EUR 60, buy **E** with a 5-pin-port iGaging wired caliper or a Digimatic caliper, since [S4] and [S8] document the wiring and decode.

### 6.2 ESP32 adapter plan (fallback)

- Board: ESP32-C3 or S3 (BLE), 3.3 V. Level shifting is mandatory for 1.5 V calipers: [S6] used a transistor inverter (V1/V3 worked; an IC shifter failed); [S4] drives REQ through a 2N2222 and reads DATA/CLK directly on a Digimatic-style port. Verify actual signal levels with a scope or logic analyser before connecting; the wrong level or an accidental pull to the positive rail can zero the caliper [S9].
- Decode: interrupt-driven clock capture (as [S5]), triple sampling for glitch rejection [S6, S9], frame timeouts, "alive" detection by clock activity (mirdej declares the caliper off when no clock for 500 ms [S5]). Digimatic: pulse REQ at 5-10 Hz or on button, read 13 nibbles [S8].
- Output: our own BLE GATT profile (suggested: one service; Measurement notify = int32 LE + exponent descriptor as in Sylvac SDS; Parameters notify; Button-event indicate; Raw-frame notify with the untouched 13 nibbles/24-48 bits; Device Information + Battery). This lets the Sylvac decoder code be reused almost unchanged. HID keyboard output is a bad idea for our own firmware (layout bugs, no metadata) [S5].
- Power: caliper cell cannot power an ESP32; use a small LiPo (150 mAh gave 20 days standby with deep sleep in [S6]) and a wake-on-clock or button.
- Per-model profile selection is required (variant A/B in BLUETOOTH_PROTOCOLS section 3.3), plus a "capture 100 frames and show bits" learn mode.
- Licences: write our own firmware; use [S8] (MIT) and [S5] (MIT header) as references; do not copy [S4]/[S6] (no licence).
- Safety: do not modify instruments used for calibrated work without tolerating loss of warranty; soldering to PCB pads can damage them.

## 7. Verification and purchase checklist (what could not be verified without hardware)

Equipment to have: Pixel 10 Pro Fold on GrapheneOS and a second reference phone (stock Android) to separate OS from device issues; nRF Connect for Android (or our inspector); a Linux laptop with `bluetoothctl`/bleak; optionally an nRF52840 USB dongle (about USD 10-15) with nRF Sniffer for BLE and Wireshark; Android developer-options "Bluetooth HCI snoop log"; `adb shell getevent -lt` for HID; a USB logic analyser; spare CR2032/SR44 batteries.

| # | Item to buy / check | Why | Pass criteria |
|---|---|---|---|
| 1 | Sylvac S_Cal EVO BT Smart (used OK) | Reference GATT device | Scan finds `SY...`; SDS notifies; DataSend indicates; value matches display; unit/res parse; works on both phones |
| 2 | Sylvac stability tests | reconnect, range, rate | Measure notification rate; power-cycle instrument, walk out of range 20 m and back, toggle phone Bluetooth, kill/restart app: reconnect time distribution; battery drain with streaming on vs off |
| 3 | Sylvac profile switching | PAIR/HID | `CFG BT PAIR` + bonding on Android; confirm HID blocks GATT; confirm re-pairing flow |
| 4 | SHAHE 5101L | cheap GATT probe | advert dump; GATT table; which characteristic changes with jaw motion; is it encrypted/bonded; does BT streaming survive power-off; HCI snoop of vendor app if needed (Android developer-options log + Wireshark) |
| 5 | iGaging 100-700-B06 | HID probe + hidden GATT? | scan in nRF Connect while in "app" and "HID" modes: does it advertise connectable GATT? what is typed (F24, space, value, Enter?) and does Android deliver F24 (`getevent`, `KeyEvent.getScanCode`) to a foreground activity with no text field? behaviour on reconnect |
| 6 | Garant/Hoffmann HCT or Dasqua BT caliper | second generic family | same as 4 for APP mode |
| 7 | ESP32-C3 dev board x2, transistors/resistors, level-shift parts, 5-pin and Digimatic connectors | adapter | read live frames from one 24-bit caliper and one Digimatic/iGaging 5-pin unit; confirm voltage levels; confirm decode against display at 20 positions across range and both units |
| 8 | Wired-output caliper(s): one Digimatic (e.g. a used Mitutoyo 500-series, 5 V/1.5 V check), one cheap 24-bit | adapter targets | decode fits variant A or B; unit bit location; scale factors; resolution family |
| 9 | Multi-device | concurrency | 3 instruments (Sylvac + two ESP32/other) connected for 30 minutes with ARCore camera running; dropouts, latency, CPU/battery |
| 10 | GrapheneOS-specific | brief experiment 3 | permission flow (Nearby devices), CDM association, background reconnect with screen off, any battery-restriction kill; compare against stock Android |
| 11 | Mitutoyo U-WAVE-TCB (only if budget allows later) | proprietary BLE | GATT table; whether open; price vs ESP32 adapter |
| 12 | Bosch GLM 50-27 CG or similar (optional) | laser driver | confirm UUID and `C0 55` frames on own unit |
| 13 | Accuracy check | not WS-B, but needed for the data model | compare each instrument to gauge blocks across range; record resolution vs MPE (feeds `Uncertainty`) |
| 14 | Radio regulation | shipping | note that Mitutoyo states its transmitters may only be used in countries with certification; ESP32 modules ship with FCC/CE modules |

## Recommendations

1. Buy a used Sylvac S_Cal EVO BT Smart as the reference instrument and implement the Sylvac driver first; adapt the MIT Android sample's connection logic.
2. Spend about USD 150 on the cheap probes (SHAHE 5101L, iGaging B06, two ESP32-C3 boards, level-shifter parts, one wired-port caliper) and run checklist items 4, 5, 7, 8 before committing to any "generic" support claim.
3. Declare ESP32 + wired caliper (Digimatic and 24-bit) the supported *cheap* path in the roadmap, with our own documented GATT profile and open firmware; declare HID as degraded.
4. Defer Mitutoyo U-WAVE, Mahr, INSIZE and angle gauges until a unit is in hand; do not promise them in the MVP.
5. Add Bosch GLM support as a second driver after the Sylvac path works; it shares the transport.

## Open questions / unverified

- Whether the SHAHE 5101L, Garant HCT APP mode, iGaging app mode and other cheap calipers are open GATT devices (no public evidence either way beyond one unreadable review).
- Prices for HARDELL, Dasqua, Garant HCT, Leica, Mileseey, and all vendor pricing for the user's region; availability of S_Cal EVO versus current Sylvac models.
- Whether the iGaging B06 has a non-HID mode and whether it ever reconnects automatically.
- Mitutoyo U-WAVE-TMB/TCB GATT layout; Mahr i-Stick radio; INSIZE wireless radio.
- Digimatic official timing/levels and the unit nibble's non-zero values; bit-order disagreements in forum sources.
- Which 24-bit variant a given cheap caliper uses (needs capture per model).
- Behaviour on Pixel 10 Pro Fold with GrapheneOS: all of it.
- Toshi2020/Bluetooth-Digital-Caliper contents; Kable and Nordic library internals; Android-BLE-Monitor; `freecad-instrumentinput`.
- Sylvac PDF spec text (SDS, SMS, profile specs) not directly read.

---

## Addendum (2026-12-06): owner's caliper — GemRed I-DCB 6" (ASIN B0DF7N6VFF)

Added after Phase 0 research, from the owner's Amazon product-details page and two web searches. **Reliability: low (C)**: search-result summaries and retailer listings only; no manual for the owner's unit was read, nothing was paired or scanned.

| Fact | Source | Label |
|---|---|---|
| Brand GemRed; manufacturer Guilin GemRed Sonser Technology Co., Ltd (the App Store publisher is spelled "Guilin GemRed Sensor Technology"); part number I-DCB (6 in = I-DCB150); includes caliper, manual, battery; Amazon US ASIN B0DF7N6VFF; purchased 2026-12-05 | Owner's Amazon page | VERIFIED (owner-supplied) |
| Retailer lists the I-DCB150 as Bluetooth 5.0, 0.01 mm resolution, ±0.02 mm accuracy, "Bluetooth HID direct connection mode: Excel accessible" | mqs.co.uk listings (see sources/owner-hardware.md) | Vendor claim via retailer; PLAUSIBLE |
| An I-DCB-150 manual (hmi-basen.dk PDF) says to hold the red data button about 5 s until the wireless symbol appears, and names an "IKONN Controller / myIKONN" app | Search summary of a PDF I did not open | Unverified |
| GemRed publishes an iPhone app "GemRed Instruments"; no Android version found | App Store listing via search | Unverified |

**Implications (HYPOTHESIS until Exp 1/2/18):**
- Like the Garant/Hoffmann HCT, the I-DCB may have **two modes**: HID keyboard (what Excel/PC use) and an **app mode** that might expose a GATT characteristic. If an app mode exists, the first caliper we own could be a streaming-capable cheap device, which would change the cheap-caliper conclusion in this document (§6).
- The ±0.02 mm figure is a vendor claim; Exp 20 against gauge blocks decides the working uncertainty.
- Android app availability (IKONN/myIKONN, GemRed Instruments) is unknown; sideload-only apps are a known pattern for cheap calipers (one SHAHE review).

**First checks on this unit** (no purchase needed): read the printed manual for mode names and the app; hold the data button ~5 s and watch the wireless symbol; look in Android Bluetooth settings (does it appear as a keyboard?); press the data button in a notes app; scan with nRF Connect for advertised services and GATT table, with and without the app; log what the app, if installable, sends.
