# WS-G summary: licensing, dependency compatibility, privacy, Linux companion

Date 2026-12-06. Docs: `docs/LICENSING_AND_PRIVACY.md`, `docs/LINUX_COMPANION.md`, `docs/sources/WS-G.md`. No LICENSE file created (recommendation only).

## Top findings
1. AGPL-3.0-or-later is viable for the app and companion: all software candidates are permissive, MPL-2.0, LGPL-2.1+, or GPL-3/AGPL-3 (combinable). The only hard blocker is the proprietary ARCore AAR (`com.google.ar:core`, "ARCore Additional ToS"), whose source samples are Apache-2.0 but whose binary is not. VERIFIED (LICENSE + Maven POM).
2. F-Droid cannot ship ARCore or Google Play Services (inclusion policy demands a FLOSS flavour; NonFreeDep). Split flavours `foss` / `arcore` are required, not optional.
3. Only copyright holders can add a linking exception (GNU FAQ). Decide DCO and write the AGPL section-7 ARCore permission **before** the first outside contribution.
4. Licence traps: OpenMVS = AGPL-3.0; ORB-SLAM3, OpenVINS, libslvs (SolveSpace) = GPL-3; OpenSCAD = GPLv2 text (per-file "or later" unverified, treat as GPL-2.0-only, process-only); OpenMVG, AliceVision, Meshroom = MPL-2.0 (OpenMVG MPL-2.0 confirmed); planegcs = LGPL-2.1-or-later; OCCT = LGPL-2.1 + exception; COLMAP BSD-3; Open3D MIT; OpenCV Apache-2.0.
5. Model weights: Depth Anything V2 Small = Apache; Base/Large/Giant = CC-BY-NC. Depth Anything 3: Small, Base, DA3METRIC-LARGE, DA3MONO-LARGE, DA3-LARGE-1.1 Apache; Large/Giant = CC-BY-NC. Depth Pro weights = research-only (HF) despite a looser GitHub LICENSE. Metric3D weights have no licence. SAM/SAM2/MobileSAM permissive. DA-V2 metric fine-tunes are tagged Apache on HF but contradict upstream README and were trained on NC-SA data.
6. `Bluetooth-Calipers` repo has NO licence (all rights reserved); `SylvacCalipers` is Apache-2.0 (2016, stale).
7. Companion: Python/FastAPI + SQLite + rootless Podman; HTTP/JSON + SSE (no gRPC/Redis/K8s); QR pairing with SPKI-pinned self-signed TLS then mTLS; content-addressed manifest sync; phone stays source of truth. Typical 150-image 12 MP capture is about 0.6 GB (assumption-based arithmetic); send features not images for CAD jobs.

## Key recommendations
- Licences: app+companion AGPL-3.0-or-later; planner library MPL-2.0 *only if* the solver is not libslvs (else AGPL); data-format specs Apache-2.0; fixtures CERN-OHL-S-2.0 (+ CC-BY-SA-4.0 meshes); validation data CC-BY-4.0.
- Distribution: F-Droid `foss`; GitHub Releases + Obtainium both flavours; Play optional for `arcore`. CI deny-list for gms/mlkit/firebase/play/ar in `foss`.
- Privacy: no INTERNET in an `airgap` build (add network only with companion client), BLE `neverForLocation` or CompanionDeviceManager, no location permission, EXIF stripping on Share export, no analytics, do not use deprecated `security-crypto`.
- Build the companion in stages: C0 file/CLI mode (no network) first; `cad_generate` from declarative model + trusted templates is the likely first real value; script execution opt-in and sandboxed.

## Contradictions / notes against the brief
- Brief says "SolveSpace libslvs (GPLv3)" and "Depth Anything V2 (small=Apache, larger=CC-BY-NC)": both confirmed. "Metric3D" is not uniformly permissive: code BSD-2, weights unlicensed. "OpenMVG MPL2 now?": yes MPL-2.0. "OpenSCAD GPL-2.0+": the "+" is not verified.
- Brief assumes AGPL "subject to compatibility": compatible except ARCore binary (needs section-7 permission or flavour isolation) and any GPLv2-only components.
- Brief item "Depth Pro (Apple research licence?)": GitHub and HF licences disagree; HF text is research-only.

## Other workstreams must know
- WS-C: Android 17 (targetSdk 37) blocks LAN access unless `ACCESS_LOCAL_NETWORK` or NsdManager picker; GrapheneOS Sensors toggle zeroes IMU data silently (ARCore/VIO need a detection path); sample ARCore manifest needs only CAMERA (+POST_NOTIFICATIONS), not INTERNET. Please verify ARCore works with Network toggle off for Play Services for AR (my proposed experiment).
- WS-F: solver choice fixes the planner library licence (libslvs forces AGPL; planegcs/custom allows MPL-2.0).
- WS-D/E: do not plan on bundled DA-V2 Base/Large, DA3 Large/Giant, Depth Pro, Metric3D weights; DA3METRIC-LARGE (Apache tag) is the permissive metric option to evaluate.
- WS-B: `Bluetooth-Calipers` code cannot be copied; protocol facts only.
- WS-I: STEP generation is the likely main reason for a companion; decide whether OCCT on Android is realistic.
- All: SfM scale is arbitrary; companion `scale_align` job depends on caliper readings/fiducials (WS-F/H).

## Unresolved risks
- Legal status of bundling ARCore AAR in an AGPL APK (needs lawyer review).
- Google developer-verification programme (Sept 2026 plan) may hamper sideloading/GrapheneOS distribution; current status unverified.
- Pairing design unreviewed by a security specialist.
- No benchmarks run: companion runtimes/VRAM/disk, ARCore depth size, JPEG sizes are assumptions.
- Research caveat: disk filled; nothing cloned, so no commit hashes; some items (OpenSCAD per-file headers, ONNX Runtime, OCP, tus clients) unverified.
