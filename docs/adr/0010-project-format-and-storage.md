# ADR-0010: Filesystem project directory with append-only ledgers; no Room in the first versions

Date: 2026-12-06. Related: ADR-0001, ADR-0009, [ARCHITECTURE.md](../ARCHITECTURE.md) §13, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md), [DATA_MODEL.md](../DATA_MODEL.md) §10-11.

## Status

Proposed.

## Context

The brief asks for a versioned portable project format preserving readings, raw metadata, photographs, poses, calibration, depth, clouds, meshes, frames, annotations, features, constraints, plans, calibration parameters, geometry, CAD, provenance and revision history, and asks us to evaluate Room, SQLite and ordinary filesystem storage while avoiding unnecessary distributed-system complexity (§17).

Evidence:

- Raw frames must be retained and appended before decode; the decoder id and version are stored so history can be re-decoded; wave-1 left the raw-log container open ("SQLite table or length-prefixed binary"; BLUETOOTH_PROTOCOLS §7).
- The companion sync design is a content-addressed manifest (`path`, `size`, `sha256`, `role`), phone authoritative, derived layers added by the server (LINUX_COMPANION §8); the companion is Python.
- Structured data is small (tens to hundreds of measurements; raw lines at 200 B, a 30 min stream at an assumed 10 Hz is about 3.6 MB); photos dominate size (about 4 MB each; PROJECT_FORMAT §10). Estimates are PLAUSIBLE arithmetic.
- Room is Android-centric; its multiplatform status was not verified here. A Python reader of a Room database must know the schema and tolerate Room's migrations.
- Privacy: backups disabled; security-crypto is deprecated; passphrase-encrypted export bundles for sharing; EXIF kept inside the private project and stripped for Share (LICENSING_AND_PRIVACY §7.5-7.6).
- `LINUX_COMPANION` proposes a `project.mtl` archive; `.mtl` is the Wavefront OBJ material extension (a collision; DATA_MODEL X-14).
- The domain modules are pure KMP and must not depend on Android storage (ARCHITECTURE §5).

## Decision

1. **The canonical project is a directory of ordinary files:** `manifest.json` (+ `manifest.sha256`), append-only hash-chained JSONL ledgers per entity type, append-only JSONL raw-frame segments (sealed and hashed), immutable content-hashed blobs (photos, depth, scans, templates, snapshots, exports), and derived layers. Portable form: ZIP with extension `.metrologie`.
2. **Mutable state is a fold of the ledgers** held in memory by a single-writer `ProjectSession`. History, undo, checkpoints and provenance are the ledgers. Every commit appends one line and `fsync`s; the manifest is rewritten atomically at checkpoints.
3. **No Room or SQLite as a store of record.** A project-list/search index may be added later as a rebuildable cache (Room or plain SQLite) when a measured need appears (for example more than about 100 projects or a cross-project query feature). It is never authoritative.
4. **Versioning:** `MAJOR.MINOR` manifest version, per-entity schema versions on every line, `minReaderVersion`, additive minor changes, lazy in-memory up-conversion for old ledger lines (never rewriting them), successor-project migration for major changes, unknown-field preservation, golden-project test suite as a release gate.
5. **Integrity:** SHA-256 of blobs and sealed segments in the manifest, per-line chain in ledgers, sidecar hash of the manifest as the `manifest_hash` used by the companion. Tamper-evident against accidents, not against a determined attacker (signed manifests FUTURE).
6. **Privacy by profile:** FULL, SHARE (EXIF and identifiers stripped into new blobs, salted serial and MAC hashes, a recorded `redaction` object), DATA_ONLY, COMPANION_JOB. Passphrase-encrypted bundles FUTURE.
7. Rename the companion archive to `.metrologie`; align the manifest `role` enumeration (PROJECT_FORMAT §4.1).

## Consequences

Positive: readable by any tool (jq, Python), diffable, easy for the companion to sync by prefix and hash; evidence is append-only by construction; crash recovery is simple; no storage library dependency in the KMP domain; the format is the documentation of the data model.

Negative: no ad-hoc queries or transactions across entities (replaced by the single-writer actor and ledger folds); open-time cost grows with ledger length (small); file-system discipline (atomic rename, `fsync`, torn-line handling) must be implemented and tested carefully; two writers (for example two app instances) are unsupported; very high-rate raw logs would need a compact encoding in a later minor version.

## What would reverse this decision

- Phase 2 measurements show the ledger-fold model is too slow on the phone or that multi-entity updates are error-prone: keep the ledgers as the exported canonical form but move the working store to SQLite inside the same directory (Room only if it adds clear value), with the format unchanged.
- Cross-project search or large project counts become a headline feature: add the rebuildable index cache (this extends rather than reverses the decision).
- A real need for concurrent editing from two devices: introduce a merge model (not in v1; fast-forward or fork only).
- Streaming rates much higher than assumed make JSONL raw logs too large: compact binary segments in a minor revision, keeping the same hash chain.
- Security review requires encryption at rest inside the app: add an encrypted-container layer, not a different store.
