# Adversarial review of milestone M1 (caliper trace recorder)

Review of commits 71ba011..f0fe663; line numbers refer to that state. Each finding is followed by what was done about it.

1. **High · A second keyboard can write keystrokes into the public trace.** `HidKeySink.kt:78` collapses devices with the same descriptor into one picker entry, and `HidKeySink.kt:173` captures and consumes keys from every device with that descriptor. Android explicitly allows two keyboards to share a descriptor. Bind capture to the selected runtime device ID, stop on removal or reconfiguration, and require explicit reselection after reconnect. [Android InputDevice documentation](https://developer.android.com/reference/android/view/InputDevice#getDescriptor())

   Disposition: Fixed. Capture is bound to the runtime device id; removal or reconfiguration stops it and clears the choice. UNVERIFIED-ON-HARDWARE.

2. **High · BLE export can include the identifiers the UI promises to remove.** `InstrumentFactories.kt:277` supplies only the address, advertised name, and serial already known to the decoder. Inspector mode subscribes to arbitrary characteristics and does not decode identity, so a serial delivered in a notification can pass through unchanged. `Trace.kt:79` also misses identifiers split across notifications and indications, and `Trace.kt:94` skips known identifiers shorter than four characters. Allowlist and validate public-export payloads per protocol, exclude identity channels, and keep unclassified raw captures available for private diagnostics.

   Disposition: Fixed. Allow-list with per-channel payload checks; identity, command-response and unknown channels are never exported; the scan joins across channels and kinds. Residual: named identifiers under 4 characters are not scanned for (they would match ordinary readings); for BLE the allow-list covers this.

3. **Medium · BLE capture continues after the user switches to another app in split screen.** `MainActivity.kt:29–30` stops capture at `onStop`. The activity can lose foreground interaction without reaching `onStop`, and established BLE subscriptions keep delivering frames. Stop capture when the activity loses the top-resumed position, require that state and the Devices screen to start, and require an explicit restart. [Android Activity documentation](https://developer.android.com/reference/android/app/Activity#onTopResumedActivityChanged(boolean))

   Disposition: Fixed. Losing the top-resumed position stops the recording; Record needs it again.

4. **Medium · Selecting a keyboard disables its normal input before Record and after Stop.** `SessionViewModel.kt:84–86` arms interception on selection, and `HidKeySink.kt:173–178` consumes the selected keyboard’s events even when the recorder is idle or full. This swallows typing and keyboard navigation on the Devices screen. Arm interception when recording starts, disarm it on every terminal path, and keep each key’s down, repeats, and up routed consistently across those transitions.

   Disposition: Fixed. Keys are consumed only while recording; repeats and release follow the press. Exception: Enter from the chosen keyboard is always consumed on this screen.

5. **Medium · BLE fixtures omit inputs that determine the live reading.** `Trace.kt:115` drops descriptor and characteristic reads. The live Sylvac decoder uses those reads to set exponent, unit, resolution, and mode, so replay can produce a different value or fall back to assumptions. Include allowlisted decoder setup inputs or a sanitized state checkpoint, and compare replay output with live output from a non-default configuration. `SylvacSds.kt:149–151`, `SylvacSds.kt:177–201`.

   Disposition: Fixed for the Sylvac decoder. The latest parameters and presentation-format frames open the trace; replay equals live for a non-default configuration. BLE traces are marked experimental.

6. **Medium · HID capture and replay use a different input stream from the live decoder.** `HidKeySink.kt:173–180` records the selected keyboard before dispatching to the live bus, which can also accept other eligible keyboards when the HID instrument is open. The trace can therefore replay `25.00` while a second keyboard’s digit or Enter changes the live burst. `Replay.kt:58–69` also emits only frames, while the live decoder can flush an unterminated burst on a timer. Use the same source-bound stream for live decoding and capture, and preserve decoder timing and state at trace boundaries so replay can reproduce silence flushes.

   Disposition: Fixed. While a keyboard is recorded only it feeds the live decoder; `decodeRecording` reproduces the trailing silence flush. Residual: decoder state from keys before Record is not carried (runbook).

7. **Medium · Queued BLE frames can enter the wrong recording.** `InstrumentFactories.kt:274–277` records from an asynchronous event collector, and `Trace.kt:39–51` checks only whether the source is currently armed. A frame received before Record can be accepted when the collector catches up, including after a Stop/Record cycle on the same source. Bind capture to a recording generation at ingress, or serialize frame capture and recording boundaries in the same pipeline.

   Disposition: Fixed. Frames stamped before the recording started are dropped; configuration frames are the deliberate exception.

8. **Low · The preview hides payload bytes that the file includes.** `TracePreview.kt:29` skips all key releases, but the trace preserves their Unicode payloads. A release can carry a different character if modifier state changed between press and release. Clear release payloads, which the HID decoder ignores, or show them in the preview.

   Disposition: Fixed. Release payloads are cleared.

9. **Low · The attachment filename exposes the share time.** `InstrumentsDestination.kt:64` passes the current epoch milliseconds into `ShareFiles.kt:59–60`, which puts them in the recipient-visible filename. Use a random suffix and use filesystem timestamps for retention.

   Disposition: Fixed. Random suffix; retention uses the file modification time.
