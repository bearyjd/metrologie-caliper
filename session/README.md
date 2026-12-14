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
5. **Display resolution is not accuracy.** `sigmaMm` on a capture is the uncertainty used; `placeholderUncertainty`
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
changes it. MIN/MAX/DELTA readings need a declared mode. Instruments connect only while a project is open and are
disconnected when it closes. Raw frames are written (and flushed, at most 250 ms late or before the measurement that
cites them) before they are decoded.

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

- Exports are produced only for plates with holes (grids of 1 to 6 by 1 to 6), plate with a through slot, rectangular
  block, cylinder, hollow cylinder, cylinder with blind bore, stepped shaft of 2 to 8 steps and L-bracket (the
  `:export` module's template ids); other templates show a reason in `export.readiness`. An L-bracket, a stepped shaft,
  a slotted plate, a bored cylinder, and a plate other than a regular 2x2 grid of equal holes, gets a build123d script and meshes, with no
  OpenSCAD, CadQuery, FreeCAD or drawing files. A bore is ASSUMED coaxial; a blind one is also ASSUMED flat-floored and
  drawn open at the top face. A slot is ASSUMED to have semicircular ends and to run straight along x. The steps of a
  shaft are ASSUMED coaxial with flat square shoulders, and neighbours of one diameter refuse the export. The legs of
  an L-bracket are ASSUMED square to each other in sharp corners, both of the one measured width.
- No ReadingGroups: repeats are modelled as retake supersession, not as groups.
- Persisted plan snapshots and ModelIR blobs are immutable, so after a correction or unwaive older ones refer to
  superseded evidence; `project.verify()` reports I-3/I-7 findings on those historic blobs (tests tolerate exactly
  these two checks).
- Templates are code-defined and hash-checked on open.
- Evidence labels: the behaviour above is DEMONSTRATED by the simulator tests only; nothing was exercised with real
  instruments in this module.
