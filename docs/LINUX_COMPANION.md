# Optional Linux companion service (WS-G)

Status: Phase 0 research, 2026-12-06. Evidence labels per `docs/workstreams/_RULES.md`. Source tags `[S#]` refer to `docs/sources/WS-G.md`. Licensing detail is in `docs/LICENSING_AND_PRIVACY.md`.

Scope: what the self-hosted workstation service should do, how the phone reaches it securely, what it costs in bandwidth and GPU, what can be reused, and a minimum viable design. Android remains fully useful without it (brief sections 14, 18, 22).

---

## 1. Why a companion at all, and what it is not

What genuinely needs a workstation (PLAUSIBLE; reconstruction feasibility is owned by WS-D/E, CAD by WS-I):

| Need | Why not on the phone | Priority |
|---|---|---|
| **STEP / parametric CAD generation** (CadQuery, build123d, FreeCAD) | Requires Open CASCADE. OCCT is LGPL-2.1 with an exception [S15] and is a heavy C++ dependency; running it on Android is possible in principle but is WS-I's call. A server that turns a declarative model into STEP/FCStd/3MF is the cheapest early companion value | **High, first job** (HYPOTHESIS) |
| Dense MVS / photogrammetry (COLMAP, OpenMVS, AliceVision) | Hours-class CPU work; CUDA strongly preferred [S59][S60] | Medium |
| Mesh cleanup, primitive fitting, ICP-based inspection (Open3D) | CPU-feasible on phone for small clouds, but libraries are Python/C++ and rich | Medium |
| AI inference with larger models (depth, SAM2) | Thermal/battery; licences (see licensing doc section 4) | Low-medium |
| Gaussian-splat / NeRF | Visual not metric; GPU only | Low (research track) |

What it is **not**: a cloud, an account system, a database of user data, a mandatory step, or a place where measurements are authoritative. **The phone remains the source of truth for readings and provenance**; the companion only produces *derived artefacts* that are attached to the project with their own provenance records. This removes the need for bidirectional merge/conflict resolution.

Three operating modes, in increasing complexity:

0. **Sneakernet / CLI (no network at all)**: export a `.metrologie` archive (zip, e.g. `project.metrologie`; format in PROJECT_FORMAT.md §2) from the phone via the share sheet or USB, run `metrologie-companion run project.metrologie --job cad_generate`, import the result bundle back. This needs no network permission in the Android app and is the ideal first implementation.
1. **LAN service**: pair once, then submit jobs over HTTPS on the local network.
2. **Remote over a private overlay** (Tailscale / Headscale / WireGuard): same API, different address.

---

## 2. Job catalogue

| Job type | Tools (licence) | Inputs | Outputs | GPU | Notes |
|---|---|---|---|---|---|
| `cad_generate` | CadQuery (Apache-2.0) or build123d (Apache-2.0) on OCCT (LGPL-2.1+exception) [S15][S16][S17] | Declarative model JSON (features + dimensions + provenance) | STEP, STL/3MF, `.py` source, optionally FCStd | none | Server-side **templates** only by default; see sandboxing (section 9) |
| `freecad_build` | FreeCAD headless `FreeCADCmd` (LGPL-2.1) [S14] | model JSON or sketch constraints | FCStd with constrained sketches | none | Needed if editable FreeCAD sketches with named constraints are a product goal; WS-I decides |
| `sfm_sparse` | COLMAP / pycolmap (BSD-3) [S3] | images (+ optional ARCore pose priors, intrinsics) | cameras, sparse points, database | GPU SIFT optional; CPU possible | COLMAP builds with or without CUDA; distro packages lack CUDA/HIP [S59] |
| `mvs_dense` | COLMAP `patch_match_stereo` (CUDA/HIP [S59]) or OpenMVS (AGPL-3.0) [S4] or AliceVision (MPL-2.0; CUDA for depth maps [S60]) | SfM result | dense cloud, mesh, texture | **CUDA effectively required** for COLMAP dense and AliceVision depth maps; OpenMVS GPU status not verified | Pick one MVS backend, not three |
| `depth_fusion` | Open3D TSDF (MIT) [S2] | RGB + ARCore depth + poses + intrinsics | fused mesh / cloud | CPU OK | Compact input (see sizes) |
| `scale_align` | numpy/Open3D | reconstruction + caliper readings or fiducial distances | scaled, aligned model + residual report | none | SfM is scale-ambiguous (PLAUSIBLE, standard); physical measurements fix scale, cross-reference WS-F fusion |
| `primitive_fit` | Open3D RANSAC plane/cylinder, custom least squares | cloud/mesh | planes, cylinders, holes with uncertainty | none | Output feeds the planner on the phone |
| `mesh_cleanup` | Open3D / trimesh | mesh | watertight mesh | none | |
| `inspect_compare` | Open3D ICP (MIT) | scan + CAD | deviation map | none | Brief section 16 "Inspect" |
| `ai_infer` | ONNX Runtime / PyTorch with permissively licensed weights only | image(s) | depth/mask | GPU optional | Weight licences: licensing doc 4 |
| `splat` | gsplat (Apache-2.0) [S63] | images + SfM | splat file | CUDA | Optional/research. Original Inria 3DGS is research-licensed [S67] |
| `script_run` (disabled by default) | CadQuery/build123d/OpenSCAD in a container | user-supplied script | outputs | none | Section 9 |

Expected runtimes are **not** given: no benchmarks were run in this phase. A required experiment: time COLMAP + OpenMVS on the datasets in section 7 for 40/80/150 images on the actual workstation (candidates for `EXPERIMENTS.md`).

GPU requirements by tool (verified where cited):
- COLMAP: CUDA recommended, "at least version 11.X" for Debian/Ubuntu packages built from source; HIP/ROCm backend can accelerate `patch_match_stereo` and GPU SIFT; prebuilt Docker image with CUDA exists [S59]. Exact VRAM needs: **not found**.
- AliceVision: `ALICEVISION_USE_CUDA` for "feature extraction and depth map computation", CUDA >= 11.0; images based on `nvidia/cuda`, need NVIDIA Docker; compute-capability floor not stated [S60].
- Meshroom: GUI front end to AliceVision; README says nothing about CUDA or headless mode [S61]; its CLI was not verified.
- NodeODM: CUDA only, `opendronemap/nodeodm:gpu` with `--gpus all` [S58].
- Open3D, CadQuery, build123d, FreeCAD: CPU.

---

## 3. Architecture

### 3.1 Android to Linux flow

```mermaid
flowchart LR
  subgraph Phone["Android phone (Metrologie)"]
    P1[Project store<br/>manifest.json + blobs]
    P2[Companion client<br/>HTTPS + mTLS]
    P3[Planner / constraint engine]
  end
  subgraph LAN["LAN / Tailnet"]
    N[mDNS _metrologie._tcp<br/>or QR address]
  end
  subgraph Linux["Workstation (companion)"]
    A[API server<br/>FastAPI over TLS]
    Q[(SQLite job queue<br/>WAL)]
    W[Worker supervisor]
    S[(Content-addressed<br/>artifact store)]
    subgraph C["Rootless Podman containers"]
      C1[colmap / openmvs]
      C2[open3d fit]
      C3[cadquery / build123d]
      C4[sandboxed script runner<br/>no network]
    end
  end
  P1 -->|1 manifest diff| P2
  P2 -->|2 upload missing blobs, resumable| A
  P2 -.discover.-> N
  N -.-> A
  A --> Q
  Q --> W
  W --> C1 & C2 & C3 & C4
  C1 & C2 & C3 & C4 --> S
  A -->|SSE progress| P2
  S -->|3 download artifacts by hash| P2
  P2 --> P1
  P1 --> P3
```

### 3.2 Components
- **API server**: single process, HTTPS + client-certificate auth, OpenAPI contract.
- **Job store**: one SQLite file in WAL mode (jobs, events, pairings, blobs index). No Redis, no K8s.
- **Worker supervisor**: asyncio loop that claims jobs, starts a container (or subprocess for trusted CPU tools) per job, streams logs, enforces timeouts and resource limits. One GPU slot (semaphore); N CPU slots.
- **Artifact store**: `blobs/sha256/ab/cd/<hash>`; project views are manifests pointing to hashes (like git objects); GC by reference counting on manifests.
- **Capabilities endpoint** reports installed tools, versions, GPU type/VRAM so the app greys out unavailable jobs; CPU-only machines still run `cad_generate`, `primitive_fit`, `depth_fusion`, `scale_align`.
- **Local web page** (read-only status, QR for pairing, device revocation) served from the same process; no JavaScript framework needed.

---

## 4. API style: HTTP/JSON + SSE (not gRPC)

Decision: **REST over HTTPS with JSON, Server-Sent Events for progress, OpenAPI as the contract.** Reasons:
- Debuggable with curl; the same API serves a browser status page; no codegen toolchain on Android (a plain OkHttp/Ktor client suffices).
- Progress is one-directional, so SSE (or short polling as fallback) is enough; WebSocket adds a bidirectional channel we do not need. Cancel is a normal request.
- gRPC brings protobuf codegen, HTTP/2 requirements, awkward browser support, and large-file streaming still needs chunking. Its advantages (strict schemas, streaming) are not worth the Android dependency weight for a handful of endpoints. HYPOTHESIS: acceptable; reconsider if the API grows beyond ~20 endpoints.

Endpoints (proposal, v1):

| Method + path | Purpose |
|---|---|
| `GET /v1/about` | version, source URL and commit (AGPL section 13 offer [S46]), API version |
| `GET /v1/capabilities` | tools + versions, GPU info, limits (max upload, disk free) |
| `POST /v1/pair` | pairing handshake (section 6) |
| `POST /v1/projects/{pid}/manifest:diff` | client posts manifest; server returns list of missing blob hashes |
| `POST /v1/blobs` , `HEAD/PATCH /v1/blobs/{id}` | resumable upload (tus-like semantics, section 8) |
| `PUT /v1/projects/{pid}/manifest` | commit a manifest once all blobs are present |
| `POST /v1/jobs` | `{project, manifest_hash, type, params}` returns `job_id` |
| `GET /v1/jobs/{id}` | state, stage, progress, error |
| `GET /v1/jobs/{id}/events` | SSE stream (`stage`, `progress`, `log`, `done`) with `Last-Event-ID` resume |
| `POST /v1/jobs/{id}:cancel` | cooperative cancel |
| `GET /v1/jobs/{id}/artifacts` , `GET /v1/blobs/{hash}` | list and download (Range supported) |
| `DELETE /v1/projects/{pid}` | delete server-side copy |

Error model: RFC 9457 `application/problem+json`. Versioned path; additive changes only within v1.

---

## 5. Job lifecycle

```mermaid
stateDiagram-v2
  [*] --> Created: POST /jobs
  Created --> AwaitingInputs: blobs missing
  AwaitingInputs --> Queued: manifest complete
  Created --> Queued: inputs already present
  Queued --> Running: worker claims (GPU/CPU slot)
  Running --> Succeeded: exit 0 and outputs validated
  Running --> Failed: non-zero / timeout / validation error
  Running --> Cancelling: cancel requested
  Queued --> Cancelled: cancel requested
  Cancelling --> Cancelled: SIGTERM then SIGKILL after grace
  Running --> Queued: server restart (stage is resumable)
  Succeeded --> Expired: retention TTL
  Failed --> Expired: retention TTL
  Cancelled --> Expired: retention TTL
  Expired --> [*]
```

Details:
- **Queue**: SQLite table `jobs(id, project, type, params_json, state, stage, progress, priority, created, started, finished, worker_pid, error)`; claim with `UPDATE ... WHERE state='Queued' ORDER BY priority, created LIMIT 1 RETURNING` inside a transaction. One writer process, so no distributed locking. PLAUSIBLE: adequate for a single workstation (hundreds of jobs/day at most).
- **Progress**: report **stage-based** progress ("feature_extraction 2/6") and tool-log-derived percentages where reliable. Do not fabricate a smooth percentage for MVS.
- **Cancel**: kill the container (`podman stop -t 10`), mark `Cancelled`, keep partial outputs only if the stage was checkpointed. Idempotent.
- **Resumability**: COLMAP's `database.db` and intermediate folders persist between stages, so a restart resumes at stage granularity; at boot, `Running` jobs become `Queued` (resumable types) or `Failed` (non-resumable, with a clear message).
- **Retention**: per-project TTL and disk quota; explicit delete from phone and CLI.
- Alternatives rejected: Celery/RQ/Dramatiq need Redis or RabbitMQ; Kubernetes/Nomad are out of scope; Postgres-based queues add a server.

---

## 6. Discovery, pairing and security

### 6.1 Discovery
- Android `NsdManager` can discover `_metrologie._tcp` mDNS services. Android 17 introduces mandatory **local network protections** for apps targeting SDK 37+: TCP/UDP on LAN addresses and `.local` resolution need `ACCESS_LOCAL_NETWORK` (NEARBY_DEVICES group), unless the app uses `NsdManager` with `DiscoveryRequest.FLAG_SHOW_PICKER`, where the user selects one service in a system dialog and connections to the returned IP "don't require the ACCESS_LOCAL_NETWORK permission" [S47]. VERIFIED (official docs, fetched 2026-12-06). Apps targeting SDK 36 or lower get implicit access with `INTERNET` [S47].
- **Recommendation**: do not depend on mDNS. The pairing QR carries the address(es); mDNS/picker is only a convenience for rediscovery after the DHCP address changes. mDNS does not cross a Tailscale tailnet; use MagicDNS names or fixed tailnet IPs stored at pairing time. Companion side: Python `zeroconf` (LGPL-2.1; not verified here) or `avahi-publish` run alongside.

### 6.2 Pairing (QR + pinned self-signed TLS, then mTLS)

Threat model: someone else on the LAN (or a malicious Wi-Fi) tries to impersonate the workstation or to submit jobs; the phone is trusted; the workstation is trusted but may run untrusted inputs.

```mermaid
sequenceDiagram
  autonumber
  actor U as User
  participant L as Linux companion
  participant A as Android app
  U->>L: metrologie-companion pair
  L->>L: generate one-time secret OTP (128-bit, 120 s expiry, single use)<br/>read server cert SPKI SHA-256 (pin)
  L-->>U: show QR: host(s), port, pin, OTP, expiry
  U->>A: scan QR (camera already permitted)
  A->>A: generate EC P-256 key pair in Android Keystore (StrongBox if present)
  A->>L: TLS handshake to host:port (accept ONLY certificate whose SPKI hash == pin)
  A->>L: POST /v1/pair {client_pubkey, name, proof = HMAC(OTP, TLS exporter value || client_pubkey)}
  L->>L: verify proof, expiry, single-use; rate-limit attempts
  L-->>A: signed client certificate (local CA) + server CA chain + scopes
  L->>L: store client pubkey fingerprint, name, scopes, created
  L-->>U: "Paired: Pixel (fingerprint abcd-1234)"
  Note over A,L: Later requests use mutual TLS; server accepts only enrolled client certs
  U->>L: metrologie-companion devices revoke <id>
```

Properties (PLAUSIBLE; none of this has been implemented or reviewed):
- High-entropy OTP in the QR means **no PAKE is needed**; binding the proof to the TLS channel (RFC 9266 `tls-exporter`) prevents an active relay from replaying the OTP to the real server. A PAKE (SPAKE2/OPAQUE) or a numeric-comparison SAS (6 digits derived from both public keys, like Bluetooth numeric comparison) is only needed as a fallback when the user must **type** a short PIN because no camera/QR is available. Library availability for PAKE on Android was not checked.
- Pinning: Android Network Security Config pinning is designed for domain names; for a self-signed LAN server use a **custom `X509TrustManager` that compares the SPKI hash with the stored pin** (never a trust-all manager). HYPOTHESIS: implementable in under ~100 lines; needs a security review.
- Client auth with a Keystore key via `KeyManager`/`SSLContext` is a supported Android pattern (PLAUSIBLE; not re-verified).
- Revocation and rotation: server CA rotates yearly; clients re-enrol; `devices revoke` is immediate.
- Scopes: `jobs:submit`, `blobs:write`, `admin:none` (admin only via local CLI/web on the server host).
- Prior art to study, not copy (GPL-2.0 listed; licence-incompatible without further check [S65]): **KDE Connect** also pins device certificates after a user-verified pairing. Also Syncthing-style device IDs (not fetched).
- **Server hardening**: bind to explicit interfaces (default: loopback + chosen LAN interface), request size caps, per-client rate limits, disk quotas, no directory listing, constant-time token compares, logs with no payloads.
- **Plain HTTP is never offered**, including on a tailnet: WireGuard-based overlays already encrypt and authenticate hosts, but they authenticate *machines*, not the Métrologie app on a shared machine, so keep app-level mTLS (defence in depth). Tailscale's and Headscale's licence is BSD-3-Clause [S64].

### 6.3 Tailscale / Headscale / WireGuard
- Works unchanged because the API is plain HTTPS over TCP; the QR carries the tailnet name/IP. Use Tailscale ACLs to restrict the phone to the companion's port.
- Android allows **one active VPN** at a time (standard Android behaviour, not re-verified here). A Tailscale user cannot simultaneously use another VPN profile; document this. An always-on VPN with "block connections without VPN" interacts with LAN access; untested.
- GrapheneOS: the app needs its **Network** permission toggle on to reach the companion (toggle makes networks appear down for the app, including localhost) [S50]. The offline core works with it off.
- Optional: `tailscale serve` can terminate TLS with a real certificate for `*.ts.net`; if used, pinning changes from self-signed SPKI to the tailnet certificate chain. Keep self-signed + pin as default to avoid dependence on any vendor control plane (project principle "no vendor lock-in").

---

## 7. Transfer sizes (computed; assumptions stated)

Assumptions (all PLAUSIBLE; **measure on the Pixel 10 Pro Fold** during WS-C/H experiments):
- 12 MP JPEG from phone main camera: **3-6 MB, use 4 MB** (varies with scene detail; HEIC would be smaller but COLMAP/OpenMVS tooling prefers JPEG).
- Downscaled working copy (long edge 2048 px, JPEG): **~0.6 MB**.
- ARCore depth map (typical raw depth image about 160 x 120, 16-bit) plus 8-bit confidence = 38.4 kB + 19.2 kB = **~58 kB per frame** raw; lossless compression assumed 2.5-3x. Resolution is device-dependent and was not verified for this phone.
- Per-frame pose + intrinsics JSON: ~300 B.
- Fused coloured point cloud: 15 B per point (3 x float32 + 3 x uint8).

| Capture | Images | Full-res JPEG total | Downscaled total | Depth (300 key frames) | Poses |
|---|---|---|---|---|---|
| Small part, turntable | 40 | 160 MB (120-240) | 24 MB | 17 MB raw (~6 MB zstd) | 12 kB |
| Typical object | 80 | 320 MB | 48 MB | same | 24 kB |
| Detailed / large | 150 | 600 MB | 90 MB | same | 45 kB |
| Very thorough | 300 | 1.2 GB | 180 MB | same | 90 kB |

Video alternative: 4K30 at an assumed 50 Mbit/s is ~375 MB per minute; frames are extracted server-side, but rolling-shutter and motion blur reduce SfM quality (PLAUSIBLE).

Typical full job upload (150 images + depth + poses) is about **0.6 GB**. Time on link (arithmetic: 600 MB = 4,800 Mbit):

| Effective throughput | Time |
|---|---|
| 300 Mbit/s (good Wi-Fi 5/6, LAN) | 16 s |
| 100 Mbit/s | 48 s |
| 30 Mbit/s (poor Wi-Fi or relayed overlay) | 2 min 40 s |
| 10 Mbit/s (cellular upload via tailnet) | 8 min |

Download of results (estimates, binary formats): dense mesh 1M triangles ~15-30 MB; coloured cloud 5M points ~75 MB; textured glTF 10-30 MB; STEP for a simple part < 1 MB. CAD-only jobs need only the **declarative model JSON (kB)** and optionally a few reference photos.

Implications:
1. The cheapest design sends **measurements + features, not images**, for `cad_generate`; upload bytes ~0.
2. For SfM/MVS offer quality tiers (Draft = downscaled 2048 px; Final = originals).
3. Wi-Fi-only / unmetered-only default; chunked resumable upload (section 8) is mandatory at these sizes; compress depth with zstd, never recompress JPEGs.
4. Server disk: budget ~3x input size per job for intermediates (COLMAP dense workspaces can be many times larger than input; **not measured**).

---

## 8. Upload and project sync

**Content-addressed, manifest-based, no merge:**
- A project is a directory with `manifest.json` listing every file's relative path, size, SHA-256, role (`photo`, `depth`, `pose`, `measurement`, `model`...) and provenance links; the manifest itself has a hash (Merkle-ish, one level).
- Client posts the manifest; server answers with the list of **missing** blob hashes; client uploads only those; unchanged files never retransmit (rsync-like at file granularity; no delta compression).
- Derived artefacts come back as a **new manifest layer** `derived/<job_id>/...` with `produced_by` (tool, version, container image digest, params). The phone only downloads what it requests.
- Conflicts impossible by construction: phone owns raw data; server only adds derived layers. If a user edits readings after a job, the job's `manifest_hash` shows it is stale.

**Resumable upload:** implement the small **tus 1.0 core subset** semantics ourselves: create upload with `Upload-Length` and a SHA-256 checksum, `HEAD` returns current offset, `PATCH` appends chunks (4-8 MiB) at the offset, server verifies the hash at completion. This is ~150 lines of server code in FastAPI. Reuse option: run `tusd` (Go, MIT [S62]) as a sidecar with hooks; rejected for MVP because it adds a second process and port. The only found Android tus client has no discoverable licence file [S68]; writing a 100-line client on OkHttp is simpler. (tus protocol text was not fetched in this pass; semantics described from knowledge, PLAUSIBLE.)

Background transfers on Android (WorkManager, foreground-service type limits, Doze) were **not researched**; list as open item for the Android architecture workstream.

---

## 9. Containerisation, GPU and sandboxing

### 9.1 Packaging
- **Podman rootless** as the primary documented runtime (no root daemon, user namespaces); Docker supported. GPU via the NVIDIA Container Toolkit (CDI device `nvidia.com/gpu=all` for Podman; `--gpus all` for Docker, as NodeODM documents [S58]; CDI details not verified here).
- Two images: `companion:cpu` (python-slim + pycolmap CPU + Open3D + CadQuery/build123d + FreeCAD optional) and `companion:cuda` (based on `nvidia/cuda`, COLMAP with CUDA, OpenMVS). COLMAP publishes a CUDA Docker image [S59]; AliceVision images are `nvidia/cuda`-based [S60].
- Image sizes are expected to be multi-GB for the CUDA image (PLAUSIBLE; not measured). Pin upstream tags and record image digests in artefact provenance.
- Licensing for images: the image contains AGPL (OpenMVS) and LGPL (OCCT) binaries; ship `LICENSES/` and the build recipe so corresponding source is obtainable. Model weights are **not** baked in; first-run download with explicit user consent, SHA-256 pinned, restricted to the allow-listed licences.
- CPU-only fallback: works for `cad_generate`, `primitive_fit`, `depth_fusion`, sparse SfM, small-scale OpenMVS; `capabilities` tells the app what is unavailable.

### 9.2 Sandboxing untrusted scripts (CadQuery, build123d, FreeCAD macros, OpenSCAD)
Risks: arbitrary code execution, resource exhaustion, path traversal in imports, FreeCAD documents/macros carrying Python (standard knowledge, PLAUSIBLE), crafted images/archives hitting parsers.

Layered policy:
1. **Default: no script upload.** The phone sends a typed declarative model; the server instantiates *trusted templates* (validated with pydantic, bounded numeric ranges) to generate geometry. This covers the MVP shapes (blocks, cylinders, plates, holes, slots).
2. **`script_run` is opt-in** (`--allow-scripts`) and runs in a **separate rootless container per job**: `--network=none`, `--read-only` root fs, writable tmpfs work dir, `--cap-drop=ALL`, `--security-opt no-new-privileges`, default seccomp profile, non-root user, `--pids-limit`, `--memory`, `--cpus`, wall-clock timeout, output size cap, **no GPU**, only the job's input directory mounted read-only. HYPOTHESIS: adequate against a hostile script that is not exploiting a kernel/runtime escape.
3. Stronger isolation if the machine is shared or exposed: gVisor (`runsc`) or `bubblewrap`/`nsjail` (licences and suitability not verified here).
4. **In-process restriction (RestrictedPython, AST filtering) is not a security boundary** for CadQuery/OCP scripts; do not rely on it.
5. Validate outputs: parse STEP/STL with a pinned library in a *second* sandbox step, reject over-size or malformed files.
6. Treat `.FCStd` and `.FCMacro` from the phone as code. Only server-generated FCStd files go back to the phone; the server never opens phone-supplied FCStd.
7. Archive and image handling: bound sizes and counts, reject absolute paths and `..`, no symlinks, decompression ratio limit.
8. Keep an audit log of job params and script hashes.

---

## 10. Reuse candidates for the companion

| Project | Licence / activity | What it gives | Fit | Recommendation |
|---|---|---|---|---|
| **COLMAP / pycolmap** | BSD-3, v4.2.1 (2026-09-29) [S3] | SfM and MVS (CUDA), Python API, Docker image | Core of `sfm_sparse` and one possible `mvs_dense` | **Reuse** as library/process |
| **OpenMVS** | AGPL-3.0, v2.4.0 [S4] | Dense, mesh, texture; consumes COLMAP output | Same licence family; GPU status not verified | **Reuse as process** if COLMAP dense is too slow |
| **AliceVision / Meshroom** | MPL-2.0, v3.3.0 / v2025.1.0 [S5][S6] | Node-graph photogrammetry; CUDA depth maps | Monolithic; heavier install | Reference; secondary backend |
| **NodeODM / WebODM / ODM** | AGPL-3.0; WebODM v4.1.1 (2026-12-02), NodeODM v3.6.2 [S57][S58] | A real, maintained, self-hosted REST job API with task new/info/cancel/download, Docker + `--gpus all`, token auth in WebODM | Tuned for aerial/orthophoto (GIS), not close-range metrology; scale usually from GPS | **Reference for API shape**; optionally support "send to my existing NodeODM" as a pluggable backend (HYPOTHESIS, not evaluated). Don't adopt as the base: it hides intermediates (poses, sparse cloud) needed for scale-fusion |
| **Open3D** | MIT, v0.20.0 [S2] | TSDF, ICP, RANSAC, I/O | Core of fitting/fusion | **Reuse** |
| **CadQuery / build123d** | Apache-2.0 [S16][S17] | Scriptable BRep CAD, STEP export | Core of `cad_generate` | **Reuse** (choice between them is WS-I's) |
| **FreeCAD (headless)** | LGPL-2.1 [S14] | Sketcher constraints, FCStd | Only if FreeCAD editable output is required | Reuse via process |
| **tusd** | MIT, v2.10.4 [S62] | Resumable upload server | Optional sidecar | Reference; reimplement subset |
| **gsplat / nerfstudio** | Apache-2.0 [S63] | Gaussian splats / NeRF | Visual only | Out of MVP |
| **Original 3DGS** | Research-only [S67] | | | **Avoid** |

Honest note: no existing self-hostable service was found (in this pass) that exposes photogrammetry **plus** scale-from-measurements **plus** parametric CAD generation. The companion is a thin orchestration layer over these tools; the novel part is the declarative model-to-CAD template engine and the scale/fit jobs. (Not an exhaustive search; "not found" in the sense of limited time.)

---

## 11. Language and framework decision

| Option | For | Against |
|---|---|---|
| **Python 3.12 + FastAPI + uvicorn + SQLite** | Every heavy dependency is Python-native or has Python bindings (pycolmap, Open3D, CadQuery, build123d, FreeCAD `FreeCADCmd`, ONNX/PyTorch). One language for API, worker and CAD templates. Pydantic gives validated typed params. OpenAPI generated for free. Fast iteration; contributors in the CAD/CV world know Python | GIL irrelevant (work is in subprocesses); packaging is heavier than a static binary; async SQLite needs care |
| Go (single static binary, embedded tusd) | Easy deploy, great concurrency, tusd embeddable (MIT) [S62] | All real work would still be Python/C++ subprocesses, so you maintain two languages; no native CAD libs |
| Rust (axum) | Safety, static binary | Same duplication problem; slower iteration for a research-stage project |
| Kotlin/JVM (Ktor) | Could share planner/constraint code with the Android app | CAD and CV libraries are not JVM-native; extra JVM runtime on the server |

**Recommendation: Python/FastAPI** with the API contract in OpenAPI so a Go/Rust rewrite stays possible. For shared planning code (brief section 17): write the planner as Kotlin Multiplatform; the Linux side consumes **plan JSON** produced on the phone and does not need to execute the planner. If server-side re-planning is later required, run the JVM jar as a subprocess job (HYPOTHESIS).

Packaging: `pipx`/`uv` install for the control process; container images for tool jobs; a `systemd --user` unit with sandboxing options (`NoNewPrivileges`, `ProtectSystem=strict`, `PrivateTmp`, `ReadWritePaths=` data dir).

---

## 12. Minimal viable companion (MVC)

Stage C0 (no network): `metrologie-companion run <project.metrologie> --job cad_generate|primitive_fit|scale_align` and import of the result bundle. Proves the declarative model and job types with zero security surface. **Build first.**

Stage C1 (LAN service): pairing, `capabilities`, manifest diff, resumable upload, job create/status/SSE/cancel, artefact download; jobs: `cad_generate`, `primitive_fit`, `scale_align`, `sfm_sparse`; SQLite queue; Podman CPU image; Tailscale-by-address works with no code change.

Stage C2: `mvs_dense` (COLMAP CUDA or OpenMVS), `depth_fusion`, CUDA image, quality tiers.

Stage C3: `ai_infer` with allow-listed weights; `inspect_compare`.

Stage C4: sandboxed `script_run`; NodeODM adapter; splats.

Go/no-go: the companion is justified if (a) STEP/FCStd output is judged necessary by WS-I and cannot run on-phone, or (b) dense reconstruction measurably improves feature fitting (WS-D). If neither holds, stop at C0.

---

## 13. Risks

| Risk | Impact | Mitigation |
|---|---|---|
| Android 17 local-network gating (targetSdk 37) | Companion unreachable until user grants permission | Use picker or QR address; document; test on Android 17 builds (WS-C) |
| Pairing implementation flaws | Unauthorised job submission / MITM | Small, reviewed pairing code; no custom crypto primitives; threat-model review; fuzzing of `/pair` |
| GPU tooling fragility (CUDA versions, containers) | Support burden | CPU image as default; pin versions; `capabilities` endpoint |
| Large uploads on weak links | Failed jobs | Resumable chunks, manifest diff, tiers, send features not images |
| Script-execution escape | Host compromise | Default-off; layered sandbox; no network; separate user |
| Licence drift of AI weights | Distribution problems | `models.lock`; allow-list; no baked weights |
| Scope creep into "general photogrammetry service" | Wasted effort | Only add jobs that feed metric fusion or CAD |
| Disk usage by dense workspaces | Full disks | Quotas, TTL, explicit cleanup |

## Recommendations

1. Build **C0 (CLI/file-based companion) first**, then the LAN service with a deliberately small API (HTTP/JSON + SSE, OpenAPI); do not use gRPC or Redis/Kubernetes.
2. Python 3.12 + FastAPI + SQLite (WAL) + rootless Podman; CPU image default, CUDA image optional.
3. Pairing: QR with SPKI pin + single-use OTP bound to TLS exporter, enrol a Keystore-generated client key, then mTLS; PAKE/SAS only as typed-PIN fallback; transport-agnostic (LAN, Tailscale, Headscale, WireGuard).
4. Do not depend on mDNS on Android 17+; carry addresses in the QR; use `NsdManager` picker for rediscovery.
5. Project sync by content-addressed manifest; phone is authoritative; server only adds derived layers.
6. `cad_generate` from a **declarative model + trusted templates** is the first valuable job; arbitrary script execution is opt-in and sandboxed (no network, read-only, resource-limited, separate container).
7. Reuse COLMAP/pycolmap, Open3D, CadQuery/build123d; treat OpenMVS as an optional AGPL process; take API inspiration from NodeODM; avoid original 3DGS.
8. Measure rather than guess: add experiments for transfer sizes on the real phone, COLMAP/OpenMVS runtimes and VRAM on the real workstation, and the ARCore depth-image size.

## Open questions / unverified

- No benchmarks were run: job durations, VRAM needs, disk workspaces for COLMAP/OpenMVS/AliceVision are **not found**. OpenMVS GPU requirements, Meshroom headless CLI, tus protocol text, NVIDIA CDI specifics, zeroconf/avahi licences, gVisor/nsjail/bubblewrap suitability and licences were not verified.
- Actual 12 MP JPEG size, ARCore depth resolution and compression ratio on the Pixel 10 Pro Fold (assumptions in section 7).
- Whether Android allows an always-on VPN with LAN access to the companion; whether only one VPN can be active (standard behaviour, not re-checked).
- Background upload constraints on Android (Doze, foreground-service types) not researched.
- Whether SSE vs polling behaves well through Tailscale relays and Android power management (untested).
- Whether OCCT on Android is feasible enough to skip the companion for STEP (WS-I).
- A NodeODM adapter is only a hypothesis; ODM's handling of close-range, non-geo-referenced captures was not evaluated.
- The pairing design has not been reviewed by a security specialist; treat as a proposal.
- Research-environment note: the sandbox disk filled mid-run, so no repositories were cloned and no commit hashes were captured; findings come from GitHub API/raw files and vendor pages.

Changed 2026-12-06: project.mtl renamed to .metrologie to avoid .mtl collision
