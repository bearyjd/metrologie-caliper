# PRP M1: Trace recorder

Status: 2026-12-14. Roadmap: [../ROADMAP.md](../ROADMAP.md).

## Problem
No raw capture exists in the repository. The inspector log is 40 entries of text including BLE addresses; frames are saved only inside an open project.

## Approach
Pure recorder in `:drivers:api` that collects `RawFrame`s (HID key or GATT notification), replaces device identifiers with a neutral id, and writes JSONL. Instruments screen gets Record / Stop / Share.

## Interfaces
`TraceRecorder.record(frame)`, `toJsonl()`; output readable by `RawFrameJsonl.decodeAll`.

## Test plan
Round trip: recorded keys replay through `HidWedgeDecoder` to the same readings; an address or device name in input never appears in output; size cap enforced.

## Risks
The HID sink consumes any external keyboard, so a trace may hold typed text: show the content before sharing. Recording without a project needs the sink connected. UNVERIFIED-ON-HARDWARE.

## Amendments after the plan review (2026-12-14; these override the text above)
- Record only from the selected device id, only while the recording screen is visible, with a visible indicator; show the decoded preview before Share. Store relative timestamps. Tests: other-device input dropped; identifiers absent from decoded payload bytes as well as fields.
