# Métrologie — Portable project format v1 (Phase 0, wave 2)

Status: PROPOSED. 2026-12-06. This specifies a versioned, portable, self-describing project format for brief §17: original readings, raw metadata, photographs, camera poses and calibration, depth maps, point clouds, meshes, object coordinate systems, spatial annotations, recognised features, constraints, measurement plans, calibration parameters, reconstructed geometry, CAD representations, provenance and revision history.

It implements the storage decision in ARCHITECTURE §13 (filesystem is canonical; ADR-0010) and the entities in [DATA_MODEL.md](DATA_MODEL.md). It must interoperate with the companion's manifest-based sync (`LINUX_COMPANION.md` §8). Nothing here has been implemented; sizes are arithmetic on assumptions taken from `LINUX_COMPANION.md` §7 and are labelled PLAUSIBLE. All hashes in the examples are illustrative values of the correct length, not hashes of the shown content.

---

## 1. Goals and non-goals

Goals (ordered):

1. **Never lose or silently alter evidence.** Raw frames and readings are append-only; every edit is a new revision; integrity is checkable with `sha256sum` and a few lines of script.
2. **Readable without our app.** JSON and JSONL for structure, ordinary files for blobs (JPEG, PNG, PLY, STL, 3MF, DXF, SVG, Markdown). A Python script on the companion, or a person with `jq`, can read everything.
3. **Self-contained and reproducible.** The exact templates and calibration records behind any derived result are inside the project (DATA_MODEL I-20).
4. **Forward and backward compatible by rule,** not by hope: versioning, unknown-field preservation, migrations that never rewrite originals (§5).
5. **Companion-friendly.** The manifest is the sync unit; phone is authoritative; the server only adds derived layers.
6. **Privacy by profile.** Full archive for the owner; Share export strips metadata and records that it did (§9).

Non-goals for v1: merging concurrent edits from two devices (fast-forward or fork only), multi-user collaboration, encrypted-at-rest project storage inside the app (device file-based encryption applies; encrypted export bundles are specified as FUTURE), streaming very high-rate sensor logs.

---

## 2. Container and naming

- **On device:** a project is a directory in app-private storage, `filesDir/projects/<projectId>/`. Backups are disabled for these paths (LICENSING_AND_PRIVACY §7.5).
- **Portable form:** a ZIP archive with extension **`.metrologie`**, MIME type `application/vnd.metrologie.project+zip` (proposed, not registered). The archive root is the project root (no wrapper directory). JPEG and other already-compressed blobs use the ZIP *store* method; JSON and JSONL use deflate.
- **Name collision:** `LINUX_COMPANION.md` §1 proposes `project.mtl`. `.mtl` is the Wavefront OBJ material-library extension, and OBJ is in the brief's export list (§14); using it would make file managers and tools mis-associate our archives. Use `.metrologie` (DATA_MODEL X-14).
- **Manifest kind:** `manifest.json` has `"kind": "project"` or `"kind": "derived-layer"`. A derived-layer archive (companion result) contains only a `derived/<jobId>/` tree and a manifest that names the project and manifest hash it was computed from (§12).
- **Project id:** a UUID-like string generated at creation; immutable. A fork gets a new id and records `forkedFrom`.

---

## 3. Directory layout

```text
<projectId>/
  manifest.json                    # kind, versions, file table, ledger checkpoints, redaction (§4)
  manifest.sha256                  # SHA-256 of the exact bytes of manifest.json (§6)
  ledgers/                         # append-only JSONL, hash-chained, one entity type per file (§7)
    project-events.jsonl           #   open/close, app version, migrations, checkpoints, imports, exports
    instruments.jsonl              #   InstrumentRef revisions + driver/profile snapshots
    measurements.jsonl             #   Measurement revisions
    associations.jsonl             #   Association revisions
    features.jsonl                 #   Feature revisions (decisions, geometry in board/part frame)
    assumptions.jsonl
    templates-instances.jsonl      #   TemplateInstance revisions
    frames.jsonl                   #   BoardSpec, PartFrame revisions
    plan-decisions.jsonl           #   waive / pin decisions only
    calibrations.jsonl             #   CalibrationRecord revisions (metadata; observations are blobs)
    annotations.jsonl              #   user-authored annotations only
  raw/                             # raw instrument frames: append-only segments (§8)
    <instrumentId>/<session>-0001.jsonl
    <instrumentId>/<session>-0002.jsonl
  inspector/                       # GATT/HID inspector sessions: prunable, not evidence (§8.4)
  templates/<sha256>.json          # exact template definitions used (content-addressed)
                                   #   the text TemplateInstance.templateHash is taken over (not JSON despite the name) and,
                                   #   since ADR-0021, the whole template as JSON (schemas/template.schema.json)
  photos/<photoId>.jpg             # original, unmodified (EXIF kept inside the private project)
  photos/<photoId>.capture.json    # CaptureMetadata (intrinsics, focus, OIS, timestamp source)
  calibration/<id>.observations.json  # corner detections and raw observations so records can be recomputed
  depth/<id>.depth16.zst           # depth map; sibling .conf8.zst for confidence (ARCore flavour)
  scans/<id>.ply | .glb            # point clouds, meshes (on-device or derived)
  snapshots/
    plan/<planSnapshotId>.json     # PlanSnapshot (derived; provenance of what was recommended)
    model/<modelIrId>.json         # ModelIR
    analysis/<id>.json             # constraint graph, rank, redundancy at a ledger head
  derived/<jobId>/                 # companion layers (STEP, FCStd, MVS meshes, ...), never edited
    layer.json                     #   produced_by, inputsManifestHash, artefact table
  exports/<exportId>/              # reproducible exports with a provenance header
    export.json
    ...                            #   CSV, JSON, SVG, DXF, STL, 3MF, .scad/.py scripts
```

Rules: a path never contains `..`, never begins with `/`, never contains a symlink, uses `/` separators, and is case-sensitive and unique case-insensitively (so projects survive FAT, macOS and Windows file systems). Immutable blobs are written once, then listed in the manifest with their hash; they are never rewritten in place.

---

## 4. `manifest.json`

### 4.1 Fields

| Field | Type | Meaning |
|---|---|---|
| `format` | string | Always `metrologie-project` |
| `kind` | string | `project` or `derived-layer` |
| `formatVersion` | string | `MAJOR.MINOR`, the version this file was written with (§5) |
| `minReaderVersion` | string | Lowest `MAJOR.MINOR` able to read it safely; a reader below it must refuse to open (or open read-only if it chooses) |
| `projectId`, `title`, `createdAt` | string | Identity and display |
| `forkedFrom` | object or null | `{projectId, manifestSha256}` if forked or imported as a copy |
| `createdBy`, `lastWrittenBy` | object | `{app, appVersion, flavour, deviceModel}`; `deviceModel` may be redacted on Share |
| `units` | object | `{length: "mm", angle: "deg"}` (fixed in v1, stated for readers) |
| `synthetic` | boolean | True if any `SIMULATED` data is present (DATA_MODEL I-14) |
| `ledgers` | object | Per ledger: `{file, entries, headSeq, headHash}` as of the last **checkpoint** (§7.3) |
| `files` | array | One entry per non-ledger file: `{path, size, sha256, role, mediaType, sealed, createdAt, refs}` |
| `derivedLayers` | array | `{jobId, path, producedBy, inputsManifestSha256, stale}` |
| `redaction` | object or null | What a Share export removed, and for how many readings that holds (§9.3) |
| `encryption` | object or null | Reserved: FUTURE passphrase-encrypted bundle parameters |
| `extensions` | object | Namespaced `x-` extension data; preserved on rewrite |

`files[].role` enumeration (v1): `photo`, `photo-meta`, `depth`, `depth-confidence`, `pointcloud`, `mesh`, `template`, `snapshot-plan`, `snapshot-model`, `snapshot-analysis`, `raw-log`, `inspector-log`, `calibration-observations`, `export`, `derived`, `document`. (Wave-1 `LINUX_COMPANION.md` §8 named `photo`, `depth`, `pose`, `measurement`, `model`; `pose` and `measurement` are now ledger content, and `model` is `snapshot-model`.)

`files[].sealed` is true for blobs and for raw segments that are complete. Open raw segments and ledgers are **not** in `files`; ledgers are described under `ledgers` and verified by their own chain.

### 4.2 Determinism and rewriting

`manifest.json` is rewritten (temp file, `fsync`, atomic rename) at checkpoints: blob added, session closed, project closed, export, sync, migration. It is not rewritten per reading; ledgers carry per-entry integrity between checkpoints. Keys are written sorted with 2-space indent and `\n` line endings so that identical content produces identical bytes and a hash that can be reproduced by anyone.

---

## 5. Schema versioning and migrations

### 5.1 Versions

- **Format version** `MAJOR.MINOR` in the manifest. **Entity schema version** `v` (integer) on every ledger line, so entities can evolve independently.
- **MINOR** bump: only additive, optional fields and new enum values that old readers can ignore safely. Old readers open the project and preserve what they do not understand.
- **MAJOR** bump: removal, rename, or any change of meaning. Needs a migration. `minReaderVersion` is set to the new major.
- Enum rule: readers treat an unknown enum value as `UNKNOWN` and refuse to use that record as estimator evidence while still displaying and preserving it.

### 5.2 Compatibility rules (normative)

1. A reader MUST ignore unknown fields.
2. A writer that creates a new revision of a record MUST copy over the unknown fields of the previous revision unchanged (so an older app does not strip data written by a newer one). Extension fields use the `x-` prefix.
3. A reader MUST NOT open a project whose `minReaderVersion` is above its own; it may offer read-only export.
4. A writer MUST write the newest entity schema version; it MUST NOT rewrite existing ledger lines (their bytes are part of the hash chain).

### 5.2a Format history

| formatVersion | Change | Reader guard |
|---|---|---|
| 1.0 | First format. | `minReaderVersion` 1.0 |
| 1.1 | Case bump-outs (ADR-0017): optional `features` records `sketch-bumpout-N` (role `bumpout:KIND:protrusion-mm:VALUE`). MINOR: additive only; nothing renamed, no migration. | A project sets `minReaderVersion` 1.1 once it holds a bump-out (never lowered). Projects without one keep 1.0. A 1.0 app then refuses to open it (rule 3 above), so it cannot export a case without the pocket. |
| 1.2 | Outline tapped on a photo (ADR-0018): optional `features` records `tap-outline` (role `tap-outline:v1;picture=WxH;scale=E;check=E;taps=x,y ...`, picture pixels, no geometry), `tap-mark-N` (role `tap-mark:v1;kind=KIND;protrusion-mm=V;box=x0,y0 x1,y1`) and `tap-outline-derived` (written at export: the outline in mm as geometry with PLACEHOLDER uncertainty, role naming the shape, the corner radius and the reading ids; a REJECTED revision follows when that export was not made). Since step F5 (2026-12-19) that role may end with four more fields, `adjustment=PER_AXIS|UNIFORM_CHECKED|BOX_BOTH_READINGS;disagreement-percent=D;stretch-percent=S;notice=true|false` (`-` for a stretch that does not apply): how far the outline was moved to meet the two side readings. Added to the `v1` role without a version bump because a reader takes the role as text; a record without them means "no adjustment record", not "no adjustment". The geometry of that record is the adjusted outline, a derived value; the raw taps in `tap-outline` are never changed. Also since F5 (review of PR #134): `scale` and `check` in the `tap-outline` role are always written as edge numbers for an outline that is not a box (`-` for a box, and for `check` when no edge runs across the first). F4 wrote `-` for "the suggested edge"; because F5 changed which edge is suggested, a reader takes `check=-` on an outline that is not a box as the edge **F4's rule** names (`OutlineScale.suggestCheckEdgeF4`: largest length times the sine of the angle to the scale edge, at least 30 degrees off), so the reading taken on that edge stays on it. No new field: an F4 reader reads the numbers as it always did. All ESTIMATED, source USER_DRAWN. The photo is not stored. MINOR: additive only; nothing renamed, no migration. | A project sets `minReaderVersion` 1.2 once it holds a tapped outline (never lowered). Projects without one keep their value. A 1.0 or 1.1 app then refuses to open it (rule 3 above), so it cannot export the plain block that the three readings alone would give. |
| 1.3 | Photo-sketch cut-out tapped point by point (ADR-0019): a `sketch-cutout-N` record may have role `cutout-polygon:ROLE` and all its points (mm, in the order tapped) as `Outline2D` geometry. Box cut-outs keep role `cutout:ROLE` and their four corners, the same text as before. MINOR: additive only; no migration. | A project sets `minReaderVersion` 1.3 once it holds one (never lowered). Projects without one keep what they had. A 1.2 app would skip the record and make the case without that opening, so it must refuse to open the project (rule 3 above). |
| 1.4 | What a reading took for granted: optional `assumptions` (list of text, default empty) on a measurement, in the decoder's words, for example that a typed number without a unit is in mm. A photo sketch whose corner radius was not found stores the default radius in `sketch-corner` with value class ASSUMED instead of ESTIMATED. MINOR: additive only; no migration. A reading stored before has no `assumptions`, which means "not recorded". A default radius stored before says ESTIMATED and cannot be told from one read from the photo. | None: `minReaderVersion` is not raised. An older app shows the same numbers, without the assumptions and with the default radius called ESTIMATED. |

Step F6 (2026-12-19, ADR-0017 note of that day) added one optional mark to two roles without a version change, because a reader takes a role as text: `sketch-bumpout-N` may end with `:mm-checked` and `tap-mark-N` with `;mm-checked=true`. It is written only when the user confirmed that a typed protrusion above 20 mm is in millimetres; a record without it is the same text as before. It says nothing about the number being right, and the number stays a typed estimate. A reader from before F6 ignores the mark and refuses a protrusion above 20 mm at export (its own ceiling), so it cannot make a case that leaves the plug out; no `minReaderVersion` is raised for it.

### 5.3 Migrations

- **Lazy up-conversion for ledgers.** Old lines stay byte-identical. The reader applies registered pure functions `upconvert(entity, fromV, toV, json) -> json` in memory when folding. New entries are written at the latest `v`.
- **Major format changes** that cannot be expressed as per-line up-conversion create a **successor project**: a new directory with a new `projectId`, `forkedFrom` naming the original manifest hash, and a `project-events` entry `migration {fromFormat, toFormat, tool, toolVersion}`. The original is kept untouched until the user deletes it. No in-place destructive migration exists.
- Migrations are pure, versioned, unit-tested with golden projects for every historical version (the golden-project suite is a release gate), and live next to the schemas.
- **JSON Schemas** for each entity and the manifest live in the repository (`schemas/`, Apache-2.0 per ARCHITECTURE §5.3) and are the normative description; the Kotlin types follow them. The invariants in DATA_MODEL §11 are enforced by a validator that is not expressible in JSON Schema; it runs on import and in CI.

---

## 6. Content hashes and integrity

| Object | Hash | Where recorded |
|---|---|---|
| Blobs (photos, depth, scans, templates, snapshots, exports) | SHA-256 of the file bytes, lower-case hex | `manifest.files[].sha256` |
| Sealed raw segments | SHA-256 of the file bytes | `manifest.files[]` role `raw-log` |
| Ledger entry | `hash_n = SHA-256(bytes of line n, excluding its trailing LF)`; entry `n` carries `prev = hash_{n-1}` (genesis: `null`) | inside each line; head in `manifest.ledgers.*.headHash` at checkpoints |
| Manifest | SHA-256 of the exact bytes of `manifest.json` | `manifest.sha256` sidecar; this value is the `manifest_hash` used by companion jobs |

Verification (`metrologie verify` and the app's import path): (1) hash `manifest.json` and compare to the sidecar; (2) for each `files[]` entry check existence, size, hash; (3) for each ledger recompute the chain, confirm the manifest checkpoint appears in it (the ledger may extend past the checkpoint, never contradict it); (4) check raw segment sequence continuity; (5) run the invariant validator. A failure is reported with the exact entry, never auto-repaired silently.

**Stored snapshots are judged by the moment they were made**, not by today's readings: a model from before a retake rests on a reading that is replaced now, and a plan from before a waiver shows the item as open. The moment is the ledger line that the snapshot's `ledgerHeads` name; a ledger without a head there was still empty. So a model made at the present heads that rests on a replaced, rejected or unconfirmed reading is refused, and so is one that names a reading recorded after it.

- A redacted copy has new ledger lines, so its snapshots get the new hashes in `ledgerHeads` (since 2026-12-23; the source project is not changed). Packages made before that kept the old hashes, which name no line. There the time stamps of the ledger lines give the moment, as a range where they are equal or of different boots, and one moment in the range must fit all the readings of the model. When the stamps of a boot id go back in any ledger, two phones with the same boot count worked on the project, and for snapshots of that boot id any moment counts. The export and import lines in `project-events` show this even where one phone wrote all the readings.
- Heads that name no line in a project without a redaction record prove nothing: the snapshot is judged by today's readings and decisions.
- If the newest stored model uses a reading that was replaced after it was made, as a crash between the two leaves it, verification gives a warning. The app computes the model from the readings and never reads the stored one back.

One missing reference is a warning, not an error: before #159 the width reading of an L-bracket named the feature `stock` and no record of it was written. It applies only when the project's template is `l_bracket` with its stored hash, the association is its `width`, and the features ledger has no entry for `stock` at all. Import writes nothing for it; opening the project adds the record.

The Kotlin JVM tool is in `cli/` (BACKLOG E3-7): `./gradlew :cli:installDist`, then `cli/build/install/metrologie/bin/metrologie verify <project directory | file.metrologie>` (needs a Java 17 runtime). It does not open the project, so it performs no crash recovery: a torn tail that the app would record on its next open is reported as an error. Exit status 0 means no errors (warnings, such as an unlisted file, are allowed), 1 means verification failed, 2 means nothing was verified. Ledger entries are named `file#line`, counting from 0. An archive is unpacked with the import safety rules into a temporary directory that is removed afterwards. A change to the last entry of a ledger made after the last manifest checkpoint has nothing to be compared with and is not detected. The Python equivalent for the companion is not written (FUTURE).

This is tamper-evident for accidents and for casual edits. It is **not** protection against a deliberate attacker who can rewrite the whole chain and manifest; a signed manifest (FUTURE) would be needed for that. No claim of legal evidentiary value is made.

---

## 7. Ledgers and revision history

### 7.1 Entry shape

One JSON object per line (JSONL), UTF-8, LF terminated. The envelope is `LedgerEntry` from DATA_MODEL §10:

`{"seq":N,"prev":"<hex|null>","entity":"measurement","v":1,"entityId":"...","revision":1,"op":"PUT","at":{...ClockStamp},"actor":{...},"reason":null,"payload":{...}}`

`op` is `PUT` (a new revision of the entity) or `RETRACT` (tombstone; payload omitted). The current state of an entity is its highest non-retracted revision; history is every line.

### 7.2 Revision history, undo, checkpoints

- **Revision history** is the ledger itself. "Who changed what, when, why" is `actor`, `at`, `reason`.
- **Undo** appends a superseding `PUT` or a `RETRACT`. Nothing is rewound.
- **Named checkpoints** are `project-events` entries recording all ledger heads plus a label ("before relaxing equal-diameter assumption"). "Restore" appends new revisions that re-put the checkpoint's state; the abandoned revisions remain in history.
- **Plan and model snapshots** (`snapshots/`) capture derived state at a ledger head for audit ("what did the app recommend when the user took reading 7?"). They are never read back as truth.

### 7.3 Checkpoint versus durability

Each commit appends one line and `fsync`s that ledger before acknowledging the user action; the manifest checkpoint is updated at the moments listed in §4.2. After a crash the ledgers are authoritative: the reader recomputes heads and rewrites the manifest checkpoint. A torn final line (no LF, or invalid JSON) is ignored, kept in place as evidence, and recorded in `project-events` as `tornTail {file, bytes}`; the next append starts on a new line after a single LF.

A crash between the rename of a blob and the manifest checkpoint leaves a file the manifest does not list. It stays on disk, verification reports it as a warning, and it is never overwritten: writing the same bytes to that path lists it, other bytes are refused. New snapshots are numbered past it, and an export whose folder holds a different unlisted file goes to the next free folder.

### 7.4 Why ledgers rather than rewriting JSON documents

Rewriting a whole document on each edit is simple but loses history, is not append-only evidence, and makes companion sync a whole-file overwrite. Ledgers cost a fold on open (hundreds of entries: negligible) and give crash safety, history and prefix-based sync (`LINUX_COMPANION.md` §8).

---

## 8. Raw logs (append-only)

### 8.1 Files and rotation

`raw/<instrumentId>/<session>-NNNN.jsonl`, one `RawFrame` (DATA_MODEL §6.4) per line. A segment is closed ("sealed") when it reaches 1 MiB, when the session ends, or at app start for segments left open by a crash. Only sealed segments are hashed in the manifest. Within a session `seq` increases by exactly 1 across all segments; a gap is an integrity error.

### 8.2 Line shape

```json
{"session":"s-0007","seq":412,"channel":"00005020-0000-1000-8000-00805f9b34fb","kind":"NOTIFY","bytesHex":"c05b9503","stamp":{"bootId":"b-0042","bootNanos":9123456789012,"wall":"2026-12-06T14:03:11.482Z"},"meta":{}}
```

The frame is appended and flushed **before** decoding (DATA_MODEL I-2). Frame batching must flush at least at every measurement commit and at least every 250 ms, so the loss window after a crash is bounded.

### 8.3 Retention

Raw frames are kept for the life of the project (they are small; §10). A user may export a project without them only through a profile that records the omission (§9.3). Raw frames are the only way to re-decode history after a decoder fix, so the decoder id and version are stored with every decoded reading.

### 8.4 Inspector sessions

High-rate inspector captures (GATT exploration, key logging for HID) are written under `inspector/`, role `inspector-log`, with `prunable: true`. They are not measurement evidence and may be rotated or deleted by the user. A session can be promoted to `raw/` by explicit user action if it becomes the source of a decoder profile.

---

## 9. Privacy, EXIF and export profiles

### 9.1 Inside the private project

Originals are stored exactly as the camera produced them (including EXIF) because they are evidence and calibration inputs. The project lives in app-private storage with backup disabled. The app never requests location, so GPS EXIF should be absent by construction.

### 9.2 Export profiles

| Profile | Contents | EXIF / identifiers | Typical use |
|---|---|---|---|
| **FULL** (private archive) | Everything | Kept | Move between your own devices, backup you control |
| **SHARE** | Ledgers (with redactions), templates, snapshots, optionally photos; no `exports/` (generated files name the instrument in free text; the recipient can export again) | Photos re-encoded without EXIF/XMP/maker notes/thumbnails as new blobs; a sidecar keeps `focalLength`, sensor size, and `intrinsics` so recipients can still reconstruct; instrument serials and BLE MAC addresses replaced by salted hashes (`instrument-1`); device model optional | Send to a forum, a colleague, an issue tracker |
| **DATA_ONLY** | CSV and JSON of readings, parameters, features; no photos or raw frames | n/a | Spreadsheet or CAD import |
| **COMPANION_JOB** | Declarative model, readings, features, calibration; images only for jobs that need them (SfM) | As FULL for what is included | LINUX_COMPANION jobs (send features not images for CAD jobs) |

### 9.3 Honest redaction

A SHARE or DATA_ONLY archive writes a `redaction` object in its manifest: `{profile, at, removed: ["photo.exif","instrument.serial","ble.mac","raw.frames"], salted: true}`. Generated files are left out of every redacted archive (`exports` in `removed`). A known serial or address is also replaced in free text, and a raw frame whose bytes hold one, or that comes from the serial-number (0x2A25) or system-id (0x2A23) characteristic, is kept with an empty `bytesHex`. A torn raw line becomes `{}` (`raw.torn-lines`), and any other file that holds an identifier and is not JSON is left out (`files.unredactable`). An alias from an earlier redaction is kept and its number is not used again, so sharing a shared project keeps its instruments apart; an empty serial also becomes an alias. 

A serial the project knows from an instrument is found in free text as follows.

- Whatever its length: in brackets after its instrument's name (`Make Model (60)`), and directly after `serial`, `serial number`, `serial no`, `S/N` or `SN`. A serial without any digit needs `S/N`, `serial number` or a `:`, `=` or `#`, so that "serial port" stays.
- Standing alone: from four characters with a letter and a digit, or six digits.
- From six characters with a digit, also next to letters and with other separators: a space, dash, underscore or slash may be changed, left out, or put between a letter and a digit (`AB1234`, `ab 1234` for `AB-1234`). An all-digit one also with zeros before it, or without those it has (`0012345678` for `12345678`), and from eight digits split into groups of at least three (`1234 5678`).

These are not found: a serial shorter than four characters, one with no digit, or an all-digit one shorter than six, when nothing says it is a serial; one of four or five characters directly next to a letter or digit; one whose first or last digit continues a longer number other than by zeros before it; one inside a hash, a UUID, a time stamp or a text that is only a decimal number; one written like the app's own record ids (`cal-0001` for `CAL0001`); and one written in another way than those above.

**A single exported file** is shared as a copy with the same replacements and the same aliases (`ExportFileShare`, 2026-12-23). In JSON only text values change, in CSV only fields, in an STL only the 80 header bytes; numbers, order and layout stay. In scripts and drawings a serial of digits is not looked for in the digits beside a decimal point. A 3MF with an identifier in its metadata is refused (the app writes none there). A changed `export.json` lists `instrument.serial` and `ble.mac` under `redactions`; the file hashes in it are those of the stored files. The stored export is never rewritten.

**What a record speaks for** (since 2026-12-24). A project imported from a redacted package keeps the record, but what is measured in it afterwards was never redacted. So the import adds `coversReadings` to the record: the number of entries, from the first, of the `measurements` ledger that came with the package, and `coversReadingsOf`, the `at` of the record it was set for. Without the first, or if the second is not the record's own `at`, the record speaks for everything, as in a package just redacted. Verification checks the claims on the covered readings and the raw frames they cite, and accepts a missing raw frame only if a covered reading of a record with `raw.frames` cites it. Once there is a limit, raw frames that no covered reading cites are not checked against the claims, because nothing says when they were added. A FULL package of such a project carries the record with its limit, so it holds the new readings unredacted. Redacting it again writes a new record for everything and keeps the previous ones in `earlier`, newest first, because what they removed is still missing. For a project imported before this rule the limit is set when it is next shared: the entries before the first reading that contradicts the record, or all of them if none does; readings typed after the import can be among them. Apps from before this rule do not use the new fields but keep them, also in the record of their own redaction, which is why the limit names its record. They still refuse a package whose newer readings contradict the record, or whose raw frames were left out by an earlier redaction unless the package is itself DATA_ONLY.

Redaction never edits the source project; it produces a new archive with its own manifest and hashes. Where redaction changes bytes (photos), a new blob is created and the sidecar records the original hash so a holder of the original can prove the relationship.

### 9.4 Encryption (FUTURE)

At-rest encryption of the live project is left to the OS file-based encryption. For archives that leave the device, a passphrase-encrypted bundle (Argon2id key derivation, AEAD per file) is specified as a FUTURE `encryption` block; the Android `security-crypto` library is deprecated and must not be used (LICENSING_AND_PRIVACY §7.5). Keystore-bound keys are not portable between devices, so portable bundles use passphrases.

---

## 10. Size estimates (PLAUSIBLE arithmetic; measure on the device)

Assumptions, taken from `LINUX_COMPANION.md` §7 and this document: 12 MP JPEG about 4 MB (3 to 6 MB); ARCore depth 160x120 16-bit plus 8-bit confidence about 58 kB per frame (device-dependent, unverified), zstd about 2.5 to 3 times; a measurement ledger line 1.5 to 2.5 kB with spatial context and uncertainty terms; an association line about 0.6 kB; a raw frame line about 200 bytes; a Sylvac streaming rate of 10 Hz is an **assumption** (the real rate is unmeasured, BLUETOOTH_PROTOCOLS open questions).

| Component | Quantity | Size |
|---|---|---|
| Measurement ledger | 100 readings with revisions (about 150 lines) | 0.2 to 0.4 MB |
| Association, feature, assumption, plan-decision ledgers | typical plate session | below 0.2 MB |
| Raw frames, button-only capture | 100 readings | below 0.05 MB |
| Raw frames, streaming at 10 Hz for 30 min | 18,000 lines at 200 B | about 3.6 MB |
| Board photos | 10 x 4 MB | 40 MB |
| Camera calibration, observations only | 30 views x up to 77 ChArUco corners x about 20 B | about 0.05 MB |
| Camera calibration, if the 30 views were kept as images | 30 x 4 MB | 120 MB (do not store by default) |
| Depth, 300 key frames | 300 x 58 kB | about 17 MB raw, about 6 MB zstd |
| Photogrammetry capture, 80 images | 80 x 4 MB | about 320 MB |
| Photogrammetry capture, 150 images | 150 x 4 MB | about 600 MB |
| Derived mesh from the companion | 1M triangles | 15 to 30 MB |
| Derived coloured cloud | 5M points | about 75 MB |
| STEP for a simple part | | under 1 MB |

Project classes:

| Class | Composition | Approximate size | Time to move at 100 Mbit/s |
|---|---|---|---|
| Data-only | readings, ledgers, snapshots, exports | below 1 MB | instant |
| Guided plate (the MVP) | 10 board photos, 100 readings, 30 min streaming raw log | about 45 MB | about 3.6 s |
| Plate with kept calibration images | + 30 calibration views | about 165 MB | about 13 s |
| Scan project (80 images + depth) | | about 340 MB | about 27 s |
| Detailed scan (150 images + depth + derived mesh) | | about 650 MB | about 52 s |

The structured parts are negligible; photos dominate. Quality tiers for companion jobs (downscaled 2048 px working copies about 0.6 MB each) are a companion matter and do not change the project's originals.

---

## 11. Import and export

### 11.1 Import (the `.metrologie` archive or a directory)

1. Unzip into a fresh, empty temporary directory under app-private storage, with the safety checks of `LINUX_COMPANION.md` §9.2 point 7: reject absolute paths and `..`, no symlinks or devices, bound entry counts and sizes, bound the decompression ratio.
2. Read `manifest.json`; check `format`, `kind`, `minReaderVersion`, `formatVersion`.
3. Verify hashes and ledger chains (§6). Any failure aborts the import and reports the first error.
4. Run the invariant validator (DATA_MODEL §11).
5. Decide identity: if no project with this `projectId` exists, import as is. If one exists and its ledgers are a **prefix** of the incoming ones, offer "update" (fast-forward). If the ledgers diverge, import as a **fork** with a new `projectId` and `forkedFrom`. No merge in v1.
6. Move into place atomically; write a `project-events` `import` entry with the source manifest hash, app version and verification result.
7. Photos and other blobs are opened by decoders in bounded, sandboxed code paths (images from untrusted archives are untrusted input).

### 11.2 Export

Exports are produced from a ledger head and are themselves recorded as artefacts. Each `exports/<exportId>/export.json` is a provenance header: source `manifestSha256` and `ledgerHeads`, profile, redactions, app, estimator and planner versions, and per-file hashes. Stored export files are never rewritten: exporting the same thing again reuses the folder only if everything in it is what would be written now, otherwise the export goes to `exports/<exportId>-2/` (then `-3`, and so on). The model is always computed from the ledgers, never taken from `snapshots/model/`. An export that contains placeholder-uncertainty values states so in its header and in a visible line in human-readable files (DATA_MODEL I-6). For a hollow cylinder, a stepped shaft, a plate with a slot or an L-bracket `model.assumedShape` says in words what no reading shows (coaxial bore, flat floor, square shoulders, round slot ends, square legs); it is absent for the other parts. An export of a part on which a wrong reading is more likely to go unnoticed has `weakerCheck` true and `weakerCheckStatement`, and a line in the scripts, drawings and 3MF descriptions (ADR-0022); otherwise the keys are absent. An export of a project with simulated readings says SYNTHETIC in every file: `synthetic` true and `syntheticStatement` in `export.json` (and `synthetic` on each parameter that rests on such a reading), a line in the scripts, drawings, 3MF descriptions and readings files, and the first word of the STL headers; the text of such a parameter says SIMULATED and not MEASURED. The keys are absent from other exports. A case whose corner radius is a default has `caseCornerRadius` with value class ASSUMED.

| Export | Format | Notes |
|---|---|---|
| Readings | CSV, JSON | Columns include id, revision, timestamp, instrument, quantity, contact mode, value (mm, exact), resolution, standard uncertainty (k = 1), uncertainty basis, confirmation, capture method, raw text, feature, plan item. Since readings format 3 (2026-12-22) every stored revision is a row, the rejected and superseded ones too, and the columns `current`, `superseded_by`, `synthetic` and `assumptions` were added at the end (`current`, `supersededBy`, `synthetic`, `assumptions` in the JSON). To get the readings a model can rest on, keep the rows with `current` true and `confirmation` CONFIRMED_BY_USER or AUTO_ACCEPTED; format 2 files held only those. A simulated reading has `synthetic` true and `source` SIMULATED, also where the ledger says INSTRUMENT |
| Dimensioned drawing | SVG, DXF | Dimensions drawn as explicit geometry; layers coloured by value class; sigma in text or an attribute layer (CAD_INTEGRATION §5) |
| Parametric scripts | `.scad`, CadQuery `.py`, build123d `.py` | Parameter block with names matching the template and comments for class and sigma |
| Meshes | STL, 3MF (millimetre units) | Gated by Experiment 12 (ARCHITECTURE challenge W2-8). As built: `<stem>.stl` and `<stem>.3mf` for the template part; for the case `<stem>_phone_case.stl` and `<stem>_phone_case.3mf`, or `<stem>_outline_case.stl` and `<stem>_outline_case.3mf` for a tapped outline that is not a box (never both pairs). The two case files hold the same mesh. Media types `model/stl` and `model/3mf`, level `MESH`. The 3MF is a stored (uncompressed) zip of `[Content_Types].xml`, `_rels/.rels` and `3D/3dmodel.model` with `unit="millimeter"`; its `Description` metadata carries the STL header sentence, the export banner (PLACEHOLDER warning), what is ESTIMATED and ASSUMED, and the export's `caseNotes`. Import of these 3MF files into a slicer is UNVERIFIED (OQ-9) |
| Companion job | declarative model JSON + manifest | Features and readings, not images, for `cad_generate` |

---

## 12. Companion sync compatibility

The format is built to satisfy the manifest-diff protocol in `LINUX_COMPANION.md` §4 and §8 without changes to either side:

- **Manifest as sync unit.** `files[]` carries `path`, `size`, `sha256`, `role`, which is the set the server compares in `POST /v1/projects/{pid}/manifest:diff`. The one-level "Merkle-ish" manifest hash is `manifest.sha256`.
- **Ledgers and raw logs.** Each ledger is one file whose hash changes on append; re-uploading it is cheap (well under 1 MB). Sealed raw segments are immutable and uploaded once. Open segments are never synced.
- **Phone authoritative.** The server never edits `ledgers/`, `raw/`, `photos/` or `templates/`. It adds `derived/<jobId>/` only.
- **Derived layers.** `derived/<jobId>/layer.json` carries `producedBy {tool, version, containerDigest, paramsHash}`, `inputsManifestSha256` (the manifest hash the job ran on), `inputsLedgerHeads`, and an artefact table `{path, sha256, kind, valueClass}`. The phone marks a layer `stale` if the project's ledger heads moved past `inputsLedgerHeads` for the entities the job consumed (LINUX_COMPANION §8, "the job's `manifest_hash` shows it is stale").
- **C0 (no network).** The phone exports a `.metrologie` archive (profile COMPANION_JOB or FULL), the CLI runs `metrologie-companion run <archive> --job cad_generate`, and writes a `kind: derived-layer` archive that the phone imports (import verifies `inputsManifestSha256` against the project and marks staleness).
- **Tier and quality metadata** (Draft downscaled versus Final originals) is a job parameter, not a format concern.
- **No model licences in the format.** Weights are never stored in a project (LICENSING_AND_PRIVACY §4).

---

## 13. Concrete examples

All identifiers, hashes, serials, poses and sigmas below are illustrative. They show the shape and are internally consistent, but they are not measurements.

### 13.1 `manifest.json` (a guided plate project after one session)

```json
{
  "format": "metrologie-project",
  "formatVersion": "1.0",
  "kind": "project",
  "minReaderVersion": "1.0",
  "projectId": "p-01JEXAMPLE0PLATE0000000001",
  "title": "Bracket plate, 4 holes (example)",
  "createdAt": "2026-12-06T13:41:07Z",
  "createdBy": { "app": "metrologie-android", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold" },
  "lastWrittenBy": { "app": "metrologie-android", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold" },
  "forkedFrom": null,
  "units": { "angle": "deg", "length": "mm" },
  "synthetic": false,
  "ledgers": {
    "associations":     { "entries": 2,  "file": "ledgers/associations.jsonl",     "headHash": "b741e2c622605f391bd8a7611b9ee135d2438936c2802a80f9889b08c6315a07", "headSeq": 1 },
    "assumptions":      { "entries": 3,  "file": "ledgers/assumptions.jsonl",      "headHash": "4613623bbd44da59d49e69d3e4497fc94a300f9d1ed32d8236766524cda2ed18", "headSeq": 2 },
    "calibrations":     { "entries": 2,  "file": "ledgers/calibrations.jsonl",     "headHash": "8f57630fd40542ee9160be146605f865fab9069e0f5b1da5c599976153878ec7", "headSeq": 1 },
    "features":         { "entries": 6,  "file": "ledgers/features.jsonl",         "headHash": "35d7b5145de5a1ab8723ad81312b04a47a1251962cd9cca3a4acdcbb81a94d07", "headSeq": 5 },
    "measurements":     { "entries": 2,  "file": "ledgers/measurements.jsonl",     "headHash": "1d1ee9d76a27ca0a8058fc38ce374307e797437e800f22c5153768dcb4022ca7", "headSeq": 1 },
    "plan-decisions":   { "entries": 0,  "file": "ledgers/plan-decisions.jsonl",   "headHash": null, "headSeq": -1 },
    "project-events":   { "entries": 4,  "file": "ledgers/project-events.jsonl",   "headHash": "beea6e09637321c16ee91044b1b4d885fd8329529ec1345db5a5604ef0580fbf", "headSeq": 3 }
  },
  "files": [
    { "createdAt": "2026-12-06T13:52:40Z", "mediaType": "application/json", "path": "calibration/cal-camera-001.observations.json", "refs": ["calibrations:cal-camera-001"], "role": "calibration-observations", "sealed": true, "sha256": "2103149779e93f22b18db441b8540740f618868e0da3b775fc622ad3d69a8fb3", "size": 46211 },
    { "createdAt": "2026-12-06T13:58:02Z", "mediaType": "image/jpeg", "path": "photos/ph-0001.jpg", "refs": ["associations:*"], "role": "photo", "sealed": true, "sha256": "d64e26e1d25d2e43355e9fa2efde13b2744fba2d796f1eb0a7532094a5d709b7", "size": 4118733 },
    { "createdAt": "2026-12-06T13:58:02Z", "mediaType": "application/json", "path": "photos/ph-0001.capture.json", "refs": ["photos/ph-0001.jpg"], "role": "photo-meta", "sealed": true, "sha256": "493cf74402507821683653f67c30530259c22c45f01d929a03958412e540edf2", "size": 1534 },
    { "createdAt": "2026-12-06T14:03:11Z", "mediaType": "application/x-ndjson", "path": "raw/instr-sylvac-example/s-0007-0001.jsonl", "refs": ["measurements:*"], "role": "raw-log", "sealed": true, "sha256": "7379425977777b42849db598b17bce4ade45344becfb83d20471fbc816a85a95", "size": 1984 },
    { "createdAt": "2026-12-06T13:45:30Z", "mediaType": "application/json", "path": "templates/954e0fa9348385e8b1b9398921d55c9962b0b83a134dd8407ecaa4df75d39136.json", "refs": ["templates-instances:*"], "role": "template", "sealed": true, "sha256": "954e0fa9348385e8b1b9398921d55c9962b0b83a134dd8407ecaa4df75d39136", "size": 3877 }
  ],
  "derivedLayers": [],
  "redaction": null,
  "encryption": null,
  "extensions": {}
}
```

(The `ledgers` block is shown alphabetically because the writer sorts keys; `instruments`, `frames`, `annotations` and `templates-instances` ledgers are omitted for brevity.)

### 13.2 A raw frame and a measurement ledger line

The first raw frame comes from a Sylvac-style notification. The characteristic UUID is the verified Sylvac measurement characteristic (`00005020-0000-1000-8000-00805f9b34fb`, notify, int32 little-endian, per WS-A and BLUETOOTH_PROTOCOLS §3). The bytes `c0 5b 95 03` are 0x03955BC0 = 60,120,000; with the exponent -9 the reading is 60.12 mm (same decoding as the golden vector `A0 06 3A 01` = 20.58 mm).

`raw/instr-sylvac-example/s-0007-0001.jsonl`, one line:

```json
{"session":"s-0007","seq":412,"channel":"00005020-0000-1000-8000-00805f9b34fb","kind":"NOTIFY","bytesHex":"c05b9503","stamp":{"bootId":"b-0042","bootNanos":9123456789012,"wall":"2026-12-06T14:03:11.482Z"},"meta":{}}
```

`ledgers/measurements.jsonl`, one entry (pretty-printed here; on disk it is a single line, and the line's bytes are what `hash_n` covers):

```json
{
  "seq": 1,
  "prev": "f0b241ae6e7501932a554e3d734fbbc72e3066ddd60150dbec2ebb5b12a20f14",
  "entity": "measurement",
  "v": 1,
  "entityId": "m-01JEXAMPLE0READING00000002",
  "revision": 1,
  "op": "PUT",
  "at": { "bootId": "b-0042", "bootNanos": 9123470000000, "wall": "2026-12-06T14:03:11.496Z" },
  "actor": { "kind": "USER", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": "Pixel 10 Pro Fold", "jobId": null },
  "reason": null,
  "payload": {
    "id": "m-01JEXAMPLE0READING00000002",
    "revision": 1,
    "supersedes": null,
    "projectId": "p-01JEXAMPLE0PLATE0000000001",
    "sequence": 2,
    "source": "INSTRUMENT",
    "instrument": {
      "id": "instr-sylvac-example",
      "type": "CALIPER",
      "make": "Sylvac",
      "model": "S_Cal EVO BT (example)",
      "serial": "EXAMPLE-0001",
      "firmware": null,
      "driver": { "driverId": "sylvac", "protocolId": "sylvac.sds-sms/1", "decoderVersion": "0.0.0-example" },
      "transport": "BLE_GATT",
      "profileId": null
    },
    "quantity": "LENGTH",
    "contactMode": "OUTSIDE",
    "modeDeclaredBy": "PLAN",
    "instrumentMode": "NORMAL",
    "value": { "dimension": "LENGTH", "exact": "60.120" },
    "display": { "unit": "mm", "decimals": 2 },
    "resolution": { "dimension": "LENGTH", "exact": "0.01" },
    "uncertainty": {
      "standard": 0.0231,
      "effectiveDof": null,
      "terms": [
        { "name": "resolution", "type": "TYPE_B", "distribution": "RECTANGULAR", "parameter": 0.005, "standard": 0.00289, "source": "display step 0.01 mm" },
        { "name": "instrument MPE", "type": "TYPE_B", "distribution": "RECTANGULAR", "parameter": 0.03, "standard": 0.01732, "source": "PLACEHOLDER: unverified cheap-caliper class" },
        { "name": "technique: repeatability and jaw alignment", "type": "TYPE_B", "distribution": "NORMAL", "parameter": 0.015, "standard": 0.015, "source": "PLACEHOLDER" }
      ],
      "basis": "PLACEHOLDER",
      "modelVersion": "budget-0"
    },
    "calibrationRefs": [],
    "selfReport": null,
    "timing": {
      "received": { "bootId": "b-0042", "bootNanos": 9123456789012, "wall": "2026-12-06T14:03:11.482Z" },
      "instrumentTimestamp": null,
      "quality": "FINE",
      "latencyUsedMs": null,
      "alignment": "STATIC_WINDOW"
    },
    "captureMethod": "BUTTON_ON_INSTRUMENT",
    "confirmation": "CONFIRMED_BY_USER",
    "confirmedAt": { "bootId": "b-0042", "bootNanos": 9123470000000, "wall": "2026-12-06T14:03:11.496Z" },
    "confirmedBy": { "kind": "USER", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
    "raw": {
      "frameRefs": [ { "session": "s-0007", "seq": 412 } ],
      "decoderId": "sylvac.sds-sms/1",
      "decoderVersion": "0.0.0-example",
      "rawText": null
    },
    "spatial": {
      "objectFrame": { "type": "Board", "boardId": "board-a4-charuco-8x12" },
      "registration": { "state": "REGISTERED", "source": "FUSED", "residualPx": 0.41, "boardPoseSigma": { "transMm": 0.15, "rotDeg": 0.2 }, "boardId": "board-a4-charuco-8x12", "ageMs": 33, "intrinsicsRef": null },
      "cameraFromObject": {
        "transform": { "tMm": { "x": -12.4, "y": 8.1, "z": 312.7 }, "q": { "x": 0.0, "y": 0.0, "z": 0.0, "w": 1.0 } },
        "source": "MARKER_PNP", "covariance": null, "sigmaSummary": { "transMm": 0.15, "rotDeg": 0.2 },
        "ambiguityRatio": null,
        "stamp": { "bootId": "b-0042", "bootNanos": 9123440000000, "wall": "2026-12-06T14:03:11.466Z" },
        "intrinsicsRef": null, "tagIds": []
      },
      "window": { "windowMs": 500, "maxTranslationMm": 0.3, "maxRotationDeg": 0.1, "samples": 15 },
      "tagPose": null, "jawContactsMm": null, "worldEpoch": null
    },
    "conditions": { "temperatureC": null, "material": "6061 aluminium (stated by user)", "softPart": false, "note": null },
    "notes": null,
    "assumptions": []
  }
}
```

The combined `standard` is the root-sum-square of the three terms: sqrt(0.00289^2 + 0.01732^2 + 0.015^2) = 0.0231 mm. Every term is a placeholder, so the record is explicitly `PLACEHOLDER`-based and DATA_MODEL I-6 applies to anything derived from it. `registration.intrinsicsRef` is null because this example uses the factory prior (no camera calibration yet); a real session would warn.

### 13.3 The matching association entry

```json
{
  "seq": 1, "prev": "<hash of association seq 0>", "entity": "association", "v": 1,
  "entityId": "a-01JEXAMPLE0ASSOC0000000002", "revision": 1, "op": "PUT",
  "at": { "bootId": "b-0042", "bootNanos": 9123470100000, "wall": "2026-12-06T14:03:11.497Z" },
  "actor": { "kind": "APP", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
  "reason": null,
  "payload": {
    "id": "a-01JEXAMPLE0ASSOC0000000002", "revision": 1, "supersedes": null,
    "measurementId": "m-01JEXAMPLE0READING00000002",
    "planItemId": "pi-9c1f0b7a", "techniqueId": "len_L",
    "featureId": "f-stock", "targets": [ { "templateInstance": "ti-0001", "name": "L" } ],
    "method": "PLANNED_ACTIVE",
    "candidates": [ { "planItemId": "pi-9c1f0b7a", "featureId": "f-stock", "score": 1.0, "mahalanobis": 0.06 } ],
    "registration": null,
    "decidedBy": { "kind": "APP", "appVersion": "0.0.0-example", "flavour": "foss", "deviceModel": null, "jobId": null },
    "decidedAt": { "bootId": "b-0042", "bootNanos": 9123470100000, "wall": "2026-12-06T14:03:11.497Z" }
  }
}
```

The reading (60.12 mm) is compared to the plan item's expected value from the template prior (L about 60 mm with sigma 2 mm in the example template of MEASUREMENT_PLANNER §3.2); a Mahalanobis-style score of 0.06 shows it is well inside the plausibility gate, so the association was automatic (`PLANNED_ACTIVE`) while the reading itself was confirmed by the user.

---

## 14. Failure and recovery

| Failure | Behaviour |
|---|---|
| Crash during a ledger append | Torn last line ignored and preserved; recorded in `project-events` at next open |
| Crash during manifest rewrite | Atomic rename: the old manifest remains; ledgers are authoritative and the checkpoint is recomputed |
| Missing blob listed in the manifest | Open read-only with a prominent warning; ledgers stay usable; the missing file is named |
| Hash mismatch on a blob or segment | Quarantine the file, keep it, report; never overwrite or delete |
| Unknown future `MAJOR` | Refuse to open; offer export of the raw archive unchanged |
| Disk full | Fail the commit visibly before acknowledging the user action; never drop a reading silently |
| Archive from an untrusted source | Import in a temporary directory with the safety checks of §11.1; nothing is executed or opened as code |

---

## Recommendations

1. Adopt the directory and archive layout in §3, the `.metrologie` extension, and the ledger-plus-manifest scheme as the v1 format (ADR-0010); rename `project.mtl` in `LINUX_COMPANION.md`.
2. Write the JSON Schemas and the invariant validator before any UI persistence; make a golden-project suite (one project per format version, plus deliberately damaged variants) a CI gate and the basis for every migration test.
3. Keep readings durable at commit (ledger `fsync`) and the manifest as a checkpoint, not a per-reading write.
4. Store camera calibration as detections plus a record, not as 30 kept images, unless the user opts in (§10).
5. Implement `metrologie verify` as a small standalone tool (Kotlin JVM and a Python equivalent for the companion) so integrity checking is not tied to the app.
6. Ship SHARE and DATA_ONLY redaction with the first export feature; do not postpone privacy to a later phase.
7. Add ledger-prefix checking to the companion's `manifest:diff` so only changed ledgers and new sealed segments move.

## Open questions / unverified

- Whether per-line JSON with a SHA-256 chain is fast enough on a phone when a project has thousands of ledger lines: expected to be (hundreds of entries typical), unmeasured.
- Whether the Sylvac streaming rate really is about 10 Hz; if it is much higher, raw logs need a compact binary encoding in a MINOR revision, or sampling on unchanged values with the full-fidelity bytes kept for button events.
- Kotlin `kotlinx.serialization` support for preserving unknown fields on round trip: requires capturing a `JsonObject`; implementation detail not prototyped.
- Whether to sign manifests (FUTURE) so that a shared project can prove origin; needs a key-management story (no accounts).
- ZIP64 and file-size limits when sharing multi-gigabyte scan projects, and whether the Android share sheet imposes practical limits: not researched.
- The `RETRACT` semantics for derived entities (should retracting a measurement automatically mark dependent plan snapshots and derived layers stale? The rule here: yes, staleness is computed from ledger heads, not from retractions explicitly).
- Case-insensitive uniqueness rule and path length limits on every target platform: stated as a rule, not tested.
- Exact CSV column set and the DXF layer naming convention need a pass with real downstream tools (FreeCAD, LibreCAD, a slicer) in Experiment 12.
- Whether a salted hash for instrument serials in SHARE exports is enough to prevent cross-project linkage; a per-export random salt prevents it but makes two exports of the same instrument incomparable (a deliberate trade-off to confirm with users).
