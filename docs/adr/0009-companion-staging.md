# ADR-0009: Optional Linux companion, staged C0 to C4

Date: 2026-12-06. Related: ADR-0005, ADR-0010, [ARCHITECTURE.md](../ARCHITECTURE.md) §15, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) §12.

## Status

Proposed.

## Context

The brief wants an optional, lightweight, self-hostable Linux service for photogrammetry, mesh processing, CAD generation and STEP export, with no mandatory cloud dependency (§14, §18). The phone must remain useful alone and remain the source of truth.

Evidence:

- What genuinely needs a workstation: STEP/FCStd generation (OCCT-based CadQuery, build123d, FreeCAD), dense MVS (COLMAP or OpenMVS, CUDA strongly preferred), and optional Open3D fitting and AI inference; the first cheap valuable job is `cad_generate` from a declarative model plus trusted templates (LINUX_COMPANION §1-2).
- CPU-only machines still run `cad_generate`, `primitive_fit`, `depth_fusion`, `scale_align`; GPU tooling is fragile, so a CPU image is the default (LINUX_COMPANION §9).
- Stack and protocol: Python 3.12 + FastAPI + SQLite (WAL), rootless Podman, HTTP/JSON + SSE with an OpenAPI contract, no gRPC, Redis or Kubernetes; NodeODM is a reference for API shape, not a base (LINUX_COMPANION §4, §10-11).
- Pairing: QR with SPKI pin and single-use OTP bound to the TLS exporter, Keystore client key, then mTLS; transport-agnostic (LAN, Tailscale, Headscale, WireGuard); pairing design is unreviewed by a security specialist (LINUX_COMPANION §6; WS-G summary).
- Android 17 (target SDK 37) blocks LAN access unless `ACCESS_LOCAL_NETWORK` or the `NsdManager` picker is used; mDNS does not cross a tailnet, so the QR carries the address (LINUX_COMPANION §6.1).
- Typical 150-image 12 MP capture is about 0.6 GB (assumption-based); features not images suffice for CAD jobs (LINUX_COMPANION §7).
- STEP is not needed for printing; Orca imports STL/3MF/STEP (CAD_INTEGRATION §7); the companion's own go/no-go is "STEP/FCStd judged necessary, or dense reconstruction measurably improves feature fitting" (LINUX_COMPANION §12).
- Script execution on the server is dangerous: default to no script upload and use server-side templates; if enabled, run in a no-network, read-only, resource-limited container per job (LINUX_COMPANION §9.2).

## Decision

1. The companion is optional and never required. The phone is authoritative for readings and provenance; the companion only adds **derived layers** with `produced_by` (tool, version, container digest, params) and `inputsManifestSha256`. Nothing it returns may alter a measurement (DATA_MODEL I-15).
2. **Staging:**
   - **C0** (no network permission in the app): export a `.metrologie` archive, run `metrologie-companion run <archive> --job cad_generate|primitive_fit|scale_align`, import the derived-layer archive. Built first.
   - **C1**: LAN service with pairing, capabilities, manifest diff, resumable chunked upload, job create/status/SSE/cancel, artefact download; jobs `cad_generate`, `primitive_fit`, `scale_align`, `sfm_sparse`; CPU image.
   - **C2**: `mvs_dense` (COLMAP CUDA or OpenMVS as a process), `depth_fusion`, CUDA image, quality tiers.
   - **C3**: `ai_infer` with allow-listed permissive weights, `inspect_compare`.
   - **C4**: sandboxed `script_run` (opt-in), NodeODM adapter, splats.
3. **Gate:** C0 is built only after a user-value test shows STEP/FCStd (or dense reconstruction) matters; if not, stop at on-device scripts (ADR-0005). Never add jobs that do not feed metric fusion or CAD (scope-creep rule).
4. Stack as above; `cad_generate` takes a declarative model JSON and instantiates trusted templates; arbitrary scripts are never run by default; `/v1/about` exposes source URL, version and commit (AGPL section 13).
5. Security posture: no plain HTTP, explicit interface binding, request and disk quotas, constant-time compares, no payload logging, revocation by CLI; threat-model review and fuzzing of `/v1/pair` before C1 ships.
6. The `companion:client` module (Android) and the `INTERNET` permission appear only at C1 and are the only Android code that touches the network.

## Consequences

Positive: the product is fully useful offline; the companion's first deliverable (STEP/FCStd from a model) is cheap, safe and testable in CI against analytic volumes; sync is trivial because the phone is the single writer.

Negative: STEP and FCStd outputs and dense reconstruction are unavailable without a workstation; the companion is a second codebase (Python) outside Gradle; GPU packaging and pairing security add maintenance; the C1 client must handle Android 17 local-network gating, background transfer limits (not researched) and a VPN interplay (one active VPN) with Tailscale.

## What would reverse this decision

- User-value test is negative for STEP/FCStd and for dense reconstruction: do not build the companion (stop at C0 or earlier).
- On-device OCCT (or a Rust B-rep kernel) proves practical in size and 16 KB alignment and STEP is the only need: replace the companion for CAD by an on-device module (ADR-0005 reversal).
- API growth beyond about 20 endpoints or a real need for strict streaming schemas: reconsider gRPC (LINUX_COMPANION §4 notes the same threshold).
- A security review finds the QR + pinned TLS + mTLS design unsound: replace with a reviewed protocol before any network client ships; C0 stays valid.
- The Android Linux Terminal VM turns out usable on GrapheneOS: the "local companion" could run on the phone itself, changing packaging (unverified).
