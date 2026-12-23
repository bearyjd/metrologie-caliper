# :session

`ProjectSession` is the only type UI feature modules depend on. It owns the instruments, the append-only project
store, the constraint model and the planner, and exposes them as one immutable `StateFlow<SessionViewState>` plus
one suspend command entry point.

```kotlin
val session = ProjectSession.create(SessionConfig(fs, projectsRoot, tool, clock, scope, instrumentFactories, archiveCodec))
session.state.collect { render(it) }            // StateFlow<SessionViewState>
val r: CommandResult = session.send(UserEvent.ConfirmCapture(id))   // Done(message) | Rejected(reasons)
session.shutdown()
```

Kotlin Multiplatform, `commonMain` only (jvm target). No `java.*`/`android.*`. Platform pieces come in through
`SessionConfig`: Okio `FileSystem`, `StampClock` (the one clock), `CoroutineScope`, `InstrumentFactory` list
(Android supplies Kable BLE and HID factories; `SimulatedInstrumentFactory` is built in), optional `ArchiveCodec`
(needed only for share/import; `ZipArchiveCodec` is JVM).

## Contract for UI code

1. **Render, never compute.** Status, DOF, completeness, ranking, plausibility and export readiness all arrive
   precomputed. Do not derive "determined" or "verified" from counts. `GuidanceState.statusText` is the wording to
   show; "determined" is never "verified".
2. **`revision` is monotonic.** Drop any state with a lower `revision` than one already rendered.
3. **Commands are validated against current state.** `send` returns `Rejected(reasons)` (show them) for a stale
   target, missing project, empty waive reason, refused export, and so on. Commands are serialised: one at a time.
   The effects arrive on `state`; `CommandResult.Done.message` carries only a small payload (e.g. the new project id,
   an export directory).
4. **Banner.** `guidance.banner` is non-null whenever any uncertainty in play is PLACEHOLDER (ADR-0001). Show it
   persistently. With placeholder uncertainty the model stays DETERMINED_UNVERIFIED; no accuracy figure is claimed.
5. **Weaker check.** `guidance.weakerCheck` is non-null when a wrong reading is more likely to go unnoticed on this part
   (ADR-0022). Show it as it is; do not add a percentage.
6. **Display resolution is not accuracy.** `sigmaMm` on a capture is the uncertainty used; `placeholderUncertainty`
   says whether it is a placeholder.

### Guidance

`guidance.active` is the one item awaiting a reading; `queue` the rest in planner order; `completed` the captured,
conflicting and waived ones; `modeStrip` e.g. `Outside x3 > Inside x1`. `completeness` carries both counts
(`determined n/m` and `verified k/m`), never one percent. `conflicts`, `assumptions`, `parameters`, `outputs` and
`verifiedBlockers` explain the model. While `settling` is true the active item was just changed (800 ms) and an
arriving reading goes to the tray instead of the item (so a reading made for the previous item cannot slip onto the
next one).

The active item is sticky: it changes after a confirmation, `SelectItem`, `PinItem`, `Undo` or a replan. Pinning
persists a PIN_NEXT decision; selecting does not.

### Instruments

`instruments[]` lists offers with `link` (`LinkView`), `live` (newest value; **a live value is not a capture**),
battery, and `declaredJaw`. The instrument cannot report its jaw mode: send `DeclareJawMode` whenever the user
changes it. MIN/MAX/DELTA readings need a declared mode.

Connecting needs no project. With none open, no reading or raw frame is stored and no project is created;
`unusedReading` says that a reading was not saved. A connection made then carries over into the project next opened or
created, except that a simulated instrument is disconnected, not carried into a project that holds readings and is not
synthetic. Closing a project, or opening or creating another in its place, disconnects. With a project open, raw frames
are written (and flushed, at most 250 ms late or before the measurement that cites them) before they are decoded.

### Gauge-block check (E2-7)

`RecordInstrumentCheck(id, request)` takes a typed table of outside-jaw readings of gauge blocks and writes an `InstrumentCheck` record
(zero offset, scale error, repeatability, U) into the open project, with the typed table in `calibration/<id>.observations.json`. Too few or
inconsistent readings are `Rejected` and nothing is written; the limits are ASSUMED (`GaugeBlockLimits`).
Blocks whose mean errors differ by more than 0.1 mm contradict each other, and a U above 0.2 mm would make the consistency test of the part
readings nearly blind: both are `Rejected` as well. `instruments[].check` shows the newest one.

A capture first recorded after the check carries its `CalibrationRef` and its uncertainty (basis `GAUGE_BLOCK_CHECK`) if the checked instrument sent
it and the check covers it: outside jaws, not a ligament (web, wall, edge distance), within the block lengths, not MIN/MAX/HOLD/DELTA.
Everything else stays PLACEHOLDER: typed values, inside and depth readings, earlier readings (also when they are confirmed or reassigned
later). No value is corrected: `captures[].check.errorMm` is the error found at that length, for display, and the uncertainty is the one of an
uncorrected reading. A photo sketch or tapped outline keeps the project, `export.json` and the case files labelled PLACEHOLDER; files that hold
only the measured part (its script, drawings and mesh) state the budgets of the readings.

Keyboard-type (HID) calipers get no check: they all share one instrument id, so a check of one would be used for another. The record is refused and
their readings stay PLACEHOLDER.

### Captures

`captures[]` holds every live capture, oldest first. `CaptureId` is stable across revisions (every confirm, correction,
retake or reassignment writes a new measurement revision; ids in the ledger change, the `CaptureId` does not).

| `status` | meaning | what the UI offers |
|---|---|---|
| `AWAITING_CONFIRMATION` | bound to `planItemId`, PROPOSED | Confirm, Correct, Retake, Assign |
| `NEEDS_ASSIGNMENT` | in the tray: no item, wrong instrument, settling, contested, mode mismatch, other capture pending | Assign (use `choices`, best first) |
| `CONFIRMED` | accepted evidence | Correct, Retake (writes new revisions), Undo |

`attention` says why a capture needs a look (`CONTESTED`, `UNASSIGNED`, `MODE_MISMATCH`, `OTHER_CAPTURE_PENDING`,
`INSTRUMENT_MISMATCH`, `SUSPICIOUS`, `IMPLAUSIBLE`, `INSTRUMENT_MODE`). `expectedMm` is filled only for SUSPICIOUS and
IMPLAUSIBLE captures (anchoring policy: the plausible case never shows the prediction). `autoConfirmInMs` is non-null
only under the optional TIMED policy; the default is STRICT. HID keyboard-wedge, stable-auto and every suspicious or
implausible capture always need an explicit `ConfirmCapture`. Typed readings (`EnterManualReading`) are confirmed on
entry unless implausible. `CaptureLive` takes the newest live value as a user tap.

A new reading while the active item already has an unconfirmed capture replaces it as a retake (the first is kept in
the ledger). A reading identical to the previous one within 1 s is logged only. `Undo` steps back the last action by
writing new revisions (history is never edited); `state.undo` is its label. Undo is in memory: it is gone after the
session closes or the project reopens.

### Export and sharing

`export.readiness` says whether `Export` would run, with reasons and a label. `Export` writes a bundle to
`exports/<exportId>/` in the project; with `refusePlaceholder = true` an export containing PLACEHOLDER uncertainty is
refused (`export.refusal` holds the reasons, the command is `Rejected`); otherwise it is produced and labelled. The
bundle is available only for models the exporter supports (see Gaps). `SharePackage(profile, destination)` and
`ImportPackage(archive)` use the project packager (needs an `ArchiveCodec`); `export.lastShare`/`lastImport` hold the
result, including redactions and warnings.

Importing never replaces the open project: if an archive would update the project that is currently open (same id,
incoming extends local), `ImportPackage` is `Rejected` with "close the project, then import the archive again" and
nothing is moved, because the open store keeps writing to its directory. Close the project first and re-send the
import. Archives for other projects, new ids and forks are unaffected.

### Notices

`notices` is a short rolling list (dropped readings, recovery messages, diagnostics). Show as transient messages.

## Gaps the UI must know

- Every built-in template can be exported. Readings that make no part (holes that overlap, a slot outside the plate, a bracket leg shorter than
  the other is thick) are refused when `Export` runs, with the reason in `export.refusal`, not before in `export.readiness`.
- No ReadingGroups: repeats are modelled as retake supersession, not as groups.
- Persisted plan snapshots and ModelIR blobs are immutable, so after a correction or unwaive older ones refer to
  superseded evidence; `project.verify()` reports I-3/I-7 findings on those historic blobs (tests tolerate exactly
  these two checks).
- A gauge-block check belongs to one project; it is not carried over to another. Inside-jaw offset and depth mode have no entry.
- The whole uncertainty of a checked reading counts as shared by all readings of that check (DATA_MODEL I-16): it adds linearly and repeats never
  shrink it, not even the part that is independent scatter. The consistency test uses the same sigma, so it cannot see a bias that all
  readings share, and a caliper with a large bias is cross-checked less sharply
  (U is capped at 0.2 mm, ASSUMED).
- Templates are code-defined and hash-checked on open.
- Evidence labels: the behaviour above is DEMONSTRATED by the simulator tests only; nothing was exercised with real
  instruments in this module.
