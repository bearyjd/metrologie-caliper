# ADR-0007: Instrument driver families behind Transport / ProtocolDecoder / Capability

Date: 2026-12-06. Related: ADR-0001, [ARCHITECTURE.md](../ARCHITECTURE.md) §12, [DATA_MODEL.md](../DATA_MODEL.md) §5-6.

## Status

Proposed.

## Context

The brief asks for a modular driver architecture covering calipers, micrometers, depth gauges, dial indicators, laser meters, angle gauges and scales (§6), and warns that not every "Bluetooth caliper" exposes a BLE measurement characteristic.

Evidence:

- Sylvac is the only family with a current, vendor-published BLE protocol (SDS 0x5000 on the SIG base UUID, SMS on `C1B2xxxx-CAAF-6D0E-4C33-7DAE30052840`), a dependency-free MIT Kotlin sample (minSdk 33, `neverForLocation`) and a maintained Apache-2.0 Python library; verified from vendor repo and library source (BLUETOOTH_PROTOCOLS §3; WS-B summary). Sylvac PDF specs and libraries are under a "Sylvac Free License": do not vendor.
- Cheap "Bluetooth calipers" are overwhelmingly BLE HID keyboards (iGaging 100-700-B06 types F24, space and the value); no public reverse engineering of any cheap caliper's GATT protocol was found; SHAHE 5101L and HARDELL are unknown (BLUETOOTH_PROTOCOLS §4; HARDWARE_COMPATIBILITY).
- Wired ports are well understood and cheap to bridge: Mitutoyo Digimatic (13 nibbles, request-driven; MIT code verified) and the Chinese 24-bit scale (continuous; at least two incompatible variants) (WS-B summary).
- Bosch GLM 50-27 CG is demonstrated over BLE (BSD-3 code); Leica, Mileseey, Mitutoyo U-WAVE, Mahr, INSIZE, angle gauges: no usable public protocol found.
- HID wedge on Android has two untested paths: a text field (works in SpeakingCaliperApp source; WS-A) and a foreground-activity key sink (recommended by WS-B; F24 may not reach an Activity). Both untested on the target phone (SYNTHESIS C5, U2).
- `Bluetooth-Calipers` has no licence; `SylvacCalipers` never decoded a value (SYNTHESIS C9). Use protocol facts only.
- Readings arrive tens of milliseconds late; BLE notifications need a monotonic receive stamp (BLUETOOTH_PROTOCOLS §8).

## Decision

1. Architecture per BLUETOOTH_PROTOCOLS §7: `Transport` moves bytes and knows nothing about instruments; `ProtocolDecoder<S>` is a pure, deterministic, replayable function from `RawFrame` to events; `Instrument` exposes capabilities (`LengthSource`, `AngleSource`, `LiveStream`, `ButtonCapture`, `RemoteTrigger`, `Zeroable`, `UnitControl`, `BatteryReporting`, `CalibrationInfoSource`); a `DriverRegistry` matches adverts then confirms by GATT fingerprint; declarative `InstrumentProfile` data covers simple devices. `RawFrame`s are appended to a log before decode; decoder id and version are stored with each reading.
2. Three planning families, defined by acquisition semantics:
   - **F1 HID wedge** (`hid.wedge/1`): supported but degraded, always user-confirmed, coarse timing, no auto spatial association. Primary capture is a foreground-activity key sink filtered by `InputDevice`, terminated by Enter or 400 ms of silence; a text-field capture mode is the fallback. Experiments 1/2 decide which works.
   - **F2 Vendor GATT**: Sylvac SDS/SMS is the reference (`sylvac.sds-sms/1`), Bosch GLM later; per-vendor decoders.
   - **F3 ESP32 open profile**: our own documented GATT profile mirroring Sylvac SDS semantics (integer count, exponent, unit and resolution parameters, button-event characteristic), fronting wired Digimatic and 24-bit-scale calipers. This is the cheap, hackable path and the fallback if cheap BLE calipers prove closed.
3. `Transport` kinds include `BLE_GATT`, `BLE_HID_KEYS`, `BT_CLASSIC_RFCOMM`, `USB_SERIAL`, `REPLAY` and `SIMULATED`; the latter two drive tests and UI development without hardware.
4. Android side in one module (`:drivers:android`): min SDK 31, `BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`, CDM optional, a foreground service of type `connectedDevice` only while a session is open, and `connectGatt` isolated in one class (deprecated in API 37). Start with Kable (Apache-2.0) behind the `Transport` interface and keep a raw `BluetoothGatt` implementation, adapted from Sylvac's MIT sample, as the reference.
5. Build the GATT/HID inspector first (scan list with raw adverts, service tree, byte-diff live view, recorder, replay, profile draft, share with redaction): it is the product's tool for every unknown caliper and the way to settle each unverified claim.
6. Sylvac S_Cal EVO BT Smart (used about EUR 90) is the reference instrument; SHAHE 5101L and iGaging B06 are probes (WS-B).

## Consequences

Positive: decoders are unit-testable on Linux CI from golden frames (`A0 06 3A 01` with exponent -9 is 20.58 mm); the UI is instrument-agnostic; community can add instruments through profiles and decoders; raw evidence is never lost.

Negative: three families plus per-vendor dialects are more surface than one; F1 readings are low-trust; the ESP32 adapter requires hardware work and a documented profile; Kable may add timestamp jitter versus raw callbacks (untested), which is why the raw implementation stays.

## What would reverse this decision

- Experiments 1/2 on the Pixel 10 Pro Fold with GrapheneOS show HID keystrokes are not delivered reliably to either capture mode: demote F1 to documented-unsupported and make F3 the cheap path.
- A cheap caliper (SHAHE, HCT APP mode, iGaging app mode, Dasqua) is shown to expose an unencrypted, readable GATT measurement characteristic: add a decoder family F2b; F3 remains for wired calipers.
- Kable cannot expose raw descriptor reads, service-changed handling or per-operation timeouts for the inspector, or adds measurable jitter: use the raw implementation as primary.
- Sylvac changes its licence terms or stops publishing the protocol: F2 reference moves to F3.
