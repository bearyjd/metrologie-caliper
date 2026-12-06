# WS-B summary: Bluetooth instruments and protocols

Deliverables: `docs/HARDWARE_COMPATIBILITY.md`, `docs/BLUETOOTH_PROTOCOLS.md`, `docs/sources/WS-B.md`. Date 2026-12-06. No hardware was available; Bash died mid-session (disk full), so a few planned checks (Kable/Nordic source, some repo listings) were skipped.

## Top findings
1. Sylvac is the only family with a current, vendor-published BLE protocol (SDS 0x5000 on SIG base + SMS on `C1B2xxxx-CAAF-6D0E-4C33-7DAE30052840`), a dependency-free MIT Kotlin Android sample (minSdk 33, neverForLocation) and a maintained Python library (Apache-2.0). VERIFIED by reading the vendor repo (updated 2026-11-26) and the library source.
2. Cheap "Bluetooth calipers" are overwhelmingly BLE HID keyboards (iGaging 100-700-B06 types F24 + space + value; Garant/Hoffmann HCT has HID and APP modes). I found no public reverse engineering of any cheap caliper's GATT protocol (SHAHE 5101L review claims one is easy; page unreadable). HARDELL: nothing found.
3. The brief's two named repos are mis-described: `cesine/SylvacCalipers` is a 2016 GATT browser that never decoded a value; `Bluetooth-Calipers` is an ESP32 wired-port to BLE-keyboard bridge with no licence.
4. Wired ports are well understood and cheap to adapt: Mitutoyo Digimatic (13 nibbles, request-driven; MIT code verified) and the Chinese 24-bit scale (continuous; at least two incompatible variants, per-model decode needed).
5. Bosch GLM 50-27 CG is demonstrated over BLE (service `02a6c0d0-0451-4000-b000-fb3210111989`, float32 metres at bytes 7-10 of `C0 55 10 06` frames; BSD-3 code). Leica, Mileseey, Mitutoyo U-WAVE-TMB/TCB (BLE 4.2, about USD 205), Mahr, INSIZE, angle gauges: no usable public protocol found.

## Key recommendations
- Reference instrument: used Sylvac S_Cal EVO BT Smart (about EUR 90 used, EUR 224 new). Cheap probes: SHAHE 5101L (about GBP 35), iGaging B06 (about USD 65). Fallback and long-term cheap path: ESP32-C3 + wired Digimatic/24-bit caliper with our own open GATT profile (mirror Sylvac SDS semantics).
- Architecture: Transport (bytes) / ProtocolDecoder (pure, replayable) / Capabilities / DriverRegistry; append-only raw frame log; built-in GATT+HID inspector with session replay. Pseudocode in BLUETOOTH_PROTOCOLS section 7; measurement data model in section 8.
- Android: min SDK 31, `BLUETOOTH_SCAN` with `neverForLocation` + `BLUETOOTH_CONNECT`; CDM optional; `connectedDevice` FGS only during a session; wrap `connectGatt` (deprecated in API 37). Libraries: Kable (Apache-2.0, active) behind our own interface; Nordic Android-BLE-Library (BSD-3, mature) and Kotlin-BLE-Library (beta) as alternatives; RxAndroidBle is slower-moving.
- HID wedge on Android: use a foreground-activity key sink (not a text field), filter by InputDevice, end on Enter or 400 ms silence; always user-confirm. F24 mapping may fail (old Generic.kl has it commented out): test.

## Contradictions with the brief
- Brief implies commodity BT calipers expose measurement characteristics; evidence says most are HID.
- "Mitutoyo U-WAVE" is not a cheap or documented route; the original U-WAVE is a proprietary 2.4 GHz link, the Bluetooth ones are BLE with undocumented GATT.
- A search summary claimed `pklaus/bsch` decodes Bosch GLM BLE; the code does not.

## Things other workstreams must know
- WS-C (Android/GrapheneOS): need to test BLE scan/connect, CDM, background reconnect, 3 simultaneous BLE links alongside ARCore on Pixel 10 Pro Fold; no official concurrent-connection limit exists (reports of 7 or 13).
- WS-D/E/F: measurements arrive tens of ms after the physical event; data model carries monotonic receive time and `poseTimeOffsetMs`. Sylvac reports min/max/delta modes and resolution in-band; MPE and technique uncertainty do not come over BLE and must come from instrument profiles and WS-F methods. Calipers report outside/inside/depth only by user context, not from the instrument.
- WS-G (licensing): Sylvac sample code MIT; Sylvac PDFs/libs under "Sylvac Free License" (link, do not modify or resell); several useful repos have no licence (do not copy): Bluetooth-Calipers, esp32-caliper, pymtprotocol. GPL-2.0-only add-on cannot be copied into AGPL-3.0.

## Unresolved risks
- Cheap-caliper GATT openness is unproven; if SHAHE/HCT turn out closed or encrypted, the cheap path is ESP32 only.
- GrapheneOS + Pixel 10 Pro Fold BLE behaviour entirely untested.
- 24-bit scale variants and Digimatic levels need scope verification per unit; I could not read the official Digimatic pamphlet or Sylvac PDF specs.
- Mitutoyo, Mahr, INSIZE, Leica, Mileseey, angle-gauge protocols unknown.
