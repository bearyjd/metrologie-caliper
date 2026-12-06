# GrapheneOS compatibility: ARCore, camera, Bluetooth, and an ARCore-free fallback

Workstream WS-C. Research date: 2026-12-06. `[S#]` refers to `docs/sources/WS-C.md`.

**Labels:** VERIFIED (primary page, release notes, or issue read), REPORTED (user report on a forum or issue, not independently reproduced), PLAUSIBLE, HYPOTHESIS, FUTURE.

**Method limits.**
- Pages were read through a summarising fetch tool. GrapheneOS forum threads were read as raw posts through the forum's JSON API (via `curl`) before the shell tool became unusable (disk full).
- No code was cloned or built, and nothing was run on the user's phone.
- **I found no report, positive or negative, of ARCore tracking running on a Pixel 10-series phone under GrapheneOS.** Everything about actual ARCore operation on GrapheneOS is therefore either an install-level report or inference.

---

## 1. Device and OS support (VERIFIED)
- **Pixel 10 Pro Fold (codename rango) is officially supported and "strongly recommended".** Minimum OEM-support horizon is October 2032 [S35].
- Supported production devices include Pixel 6a through 10a, the Fold, Pixel Tablet, and 9 Pro Fold [S35].
- The newest GrapheneOS release on the releases page is **2026120400**, preceded by 2026113000, 2026112700 and 2026111800 [S36].
- The Pixel 10 family moved to a 6.18 kernel port during 2026, with a stream of fixes for modem, USB, GKI thermal hooks, and TPU/DSP debug tracing [S36]. This is useful context only. It shows the Pixel 10 line is actively maintained and has seen regressions, so pin and test OS builds.
- **Forward risk (LOW reliability, search results only).**
  - Headlines say GrapheneOS cannot support the Pixel 11 series because Google removed a security feature, with a conflicting later report of MTE support.
  - This does not affect the Pixel 10 Pro Fold, but it matters if the project later targets newer Pixels.
  - Check official GrapheneOS channels before buying future hardware [S62][S63].

## 2. How ARCore works on GrapheneOS
- **ARCore needs the closed "Google Play Services for AR" package, installed from the Play Store.**
  - The ARCore docs make the install flow explicit: the Play Store handles initial install for AR Required apps, and `ArCoreApk.requestInstall()` triggers it for AR Optional apps [S20].
  - `requestInstall()` also downloads device profile data. The docs say `checkAvailability()` "may need network queries" [S20].
  - Google's supported-devices page says a device must have "originally shipped with the Google Play Store" [S19]. It does not address custom ROMs.
- **GrapheneOS offers Play only as the sandboxed compatibility layer.** Sandboxed Google Play "receives absolutely no special access or privileges", is installed per user profile or work profile, and only apps in the same profile can use it [S34] (VERIFIED).
  - Design implication: the Métrologie app must run in the same profile as sandboxed Play, otherwise AR will not be found. Test (G-2).
- **Install history (release notes plus issues):**
  | Date | Event | Source | Label |
  |---|---|---|---|
  | 2022-10 | Play Store keeps trying to install "Google Play Services for AR" and shows a "Pending..." icon. A forum reply says installing then disabling stops it, "AR features that use Google Play Services for AR won't work unless you re-enable the app" | forum thread 1512, issue #1625 [S37] | REPORTED |
  | 2023-01 | Same pestering report | forum thread 2643 [S37] | REPORTED |
  | 2023-11 | Maps Live View needs Play Services for AR. One commenter: on Android 13 Maps always crashed with it, on Android 14 it sticks at a blank screen | forum thread 8671 [S37] | REPORTED |
  | (undated in my extraction) | Release note: "Sandboxed Google Play compatibility layer: disable Play Store attempting to auto-install components like Play Services for AR since the request for approval is an annoyance" | release notes [S36] | VERIFIED |
  | 2025-03-04 | "Pokemon Go needs Google Play Services for AR ... it just fails instantly" to install | forum thread 20509 [S37] | REPORTED |
  | 2025-03-06 to 03-08 | Issue #4956: on a Pixel 9 Pro (2025030300 beta) the Play Store page shows only ENABLE, and pressing it does nothing. Closed 2025-03-07 as completed. Reporter confirmed it fixed in **2025030700** after waiting for app optimisation and rebooting | issue #4956 [S38] | VERIFIED + REPORTED |
  | 2025-03-07 | Release note 2025030700: "fix Google Play Services for AR not being installable from the Play Store anymore" | release notes [S36] | VERIFIED |
  | 2026-01-21 | Same symptom reported on a Pixel 8 (build 2026011000) | issue #4956 comments [S38] | REPORTED |
  | 2026-07-18 | Same symptom, with "cannot be found on play store", on a later build. Issue remains closed with no fix documented | issue #4956 comments [S38] | REPORTED, unresolved |
- **Another AR-dependent app confirms the dependency.** StreetComplete's StreetMeasure maintainer states the app "doesn't run without Google Play Services for AR (a.k.a. ARCore)" [S41] (VERIFIED). The reporter used GrapheneOS on a Pixel 8a.
- **A third-party app claims to run on a GrapheneOS Pixel.** The ScanMap PR text says it runs on a Pixel with GrapheneOS and advises running online once so ARCore can set itself up, then disabling the Network permission for "Google Play Services for AR". It adds that whether tracking keeps working with that toggle off "has not been verified on a device" [S42] (REPORTED, README-level, no device test).
- **Google Pixel Camera is a separate problem.** Issues #4332 (AddMe crash, open) and #7679 (Pixel 10a Portrait/AddMe crash due to an SELinux denial reading an EdgeTPU vendor library, fixed via adevtool PR #335 on 2026-06-05) involve Google's camera app, not ARCore tracking [S39][S40]. They show that Google ML components on Tensor can hit GrapheneOS sepolicy edges, so check whether any Tensor/TPU path the project later uses (for example a LiteRT EdgeTPU delegate) has the same problem (VERIFIED for the issue; relevance PLAUSIBLE).

**Conclusion (PLAUSIBLE, not demonstrated).** ARCore *should* be installable and usable under sandboxed Play on a Pixel 10 Pro Fold, since GrapheneOS actively fixes AR-services install problems. The history shows install fragility, and recurrences after the March 2025 fix were reported in 2026. Plan on **manual install testing at every GrapheneOS update** and a working fallback.

## 3. Permissions on GrapheneOS that matter
| Permission | GrapheneOS behaviour | Métrologie impact | Label |
|---|---|---|---|
| Camera | Standard runtime permission. GrapheneOS Camera needs only the camera permission and no storage permission [S34] | Standard prompt. ARCore also needs `CAMERA` [S20] | VERIFIED |
| Sensors | GrapheneOS adds a per-app **Sensors** toggle (off blocks sensor access). Apps may not handle loss gracefully [S34] | ARCore's VIO needs the IMU. If the Sensors toggle is off for the app or for the AR services package, tracking probably fails. Which process reads the IMU is not established. Also a user-facing instruction: "enable Sensors for Métrologie" | VERIFIED (toggle); effect on ARCore HYPOTHESIS |
| Network | GrapheneOS adds a per-app **Network** toggle. When off, direct sockets are blocked and most APIs report network down [S35] | Good fit for the offline-first principle. Open question: does ARCore need network after first setup? Docs say `requestInstall()` downloads device profile data [S20] | VERIFIED (toggle); ARCore need HYPOTHESIS |
| Nearby devices (Bluetooth) | Standard Android 12+ `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT`. The GrapheneOS usage guide mentions Nearby devices only in the context of Play services network-location setup [S34] | The caliper BLE link uses the standard grant. No GrapheneOS-specific restriction was found | PLAUSIBLE |
| Storage Scopes | Apps with no storage permission see only their own files and can get specific files via a picker [S34] | Fits project files and exports. Use SAF/MediaStore. Reinstalling loses access to previously created files [S34] | VERIFIED |
| Dynamic code loading from storage | A release note says GrapheneOS allows it by default for apps depending on Play services because of the legacy "dynamite" module [S36] | ARCore may load native code delivered by the AR services package. Not verified whether the exploit-protection setting matters | HYPOTHESIS (G-6) |
| USB-C | Default blocks new connections when locked. Charging-only when locked [S35] | Matters only for USB-OTG instruments or `adb` debugging | VERIFIED |

## 4. What the AR-dependent stack needs from Google
1. Sandboxed Google Play (Play services + Play Store) in the same profile as the app.
2. Google Play Services for AR (installed from the Play Store).
3. Network at least during `requestInstall` / device-profile download (docs) [S20].
4. A Google account for the Play Store login (standard for sandboxed Play. Not documented as required for AR in what I read).
5. App disclosure of ARCore data handling per ARCore terms [S61].

This conflicts with the project's "no mandatory proprietary services" principle. ARCore therefore has to be an **optional** provider, and the ARCore-free mode must support the core job: guided capture with calipers on a printed board.

## 5. Concurrency of camera and Bluetooth
- No GrapheneOS-specific restriction was found on holding the camera while using BLE.
- GrapheneOS Camera behaves per stock [S34]. Third-party camera apps use Camera2/CameraX as normal.
- Android requires foreground-service semantics for ongoing camera and BLE connection use in the background (standard Android, not re-verified).

## 6. ARCore-free fallback: options and honest effort
### 6.1 Open-source visual-inertial options (assessed from GitHub pages only)
| Project | Licence | State seen | Android viability | Verdict |
|---|---|---|---|---|
| OpenVINS (rpng/open_vins) | GPL-3.0 [S49] | 3.2k stars; newest release v2.7 (2023-05); ROS-centred | Core library only; no Android in the README | Reference. Heavy |
| open_vins_mobile (goldbattle) | GPL-3.0 [S54] | 57 stars, 43 commits on `restructure` branch; README recommends Android Studio "Otter 2025.2.1", so touched recently; no performance claims; no archive notice | Camera2 (Java/Kotlin) to JNI `native-lib.cpp` to a C++ thread feeding `VioManager`; NDK + CMake | **Only concrete Android VIO port found.** No evidence of quality on a Pixel. Needs camera-IMU calibration and time sync |
| ORB-SLAM3 | GPLv3; closed commercial version available on request [S50] | V1.0 dated 2021-12-22; no releases | None official. A search-found repo (lturing/ORB_SLAM3_modified) uses an Android app only to **record** data; SLAM runs on Ubuntu [S59] | Companion/offline use only. Not an on-phone tracker |
| VINS-Mono | GPL-3.0 [S52] | 85 commits | Points to VINS-Mobile (iOS). A 2019 academic port to Android (Samsung Galaxy S7) described in a search result [S59] | Avoid |
| Basalt | BSD-3-Clause [S51] | 1.0k stars, no releases listed | No mobile/Android mention; Ubuntu 22.04+ and macOS builds | Permissive and clean, but desktop. Porting is open-ended |
| HybVIO | GPLv3; commercial via Spectacular AI [S53] | Research code, "not intended for production use" | Android appears only as a recording tool | Avoid for production |
| XRSLAM (openxrlab) | Apache-2.0 [S55] | 64 commits | iOS app listed; Android not mentioned | Watch |
| Kimera-VIO | BSD-2 (as reported in an OpenVIO paper table, via search snippet) | not inspected | none found | Watch. Not Android |
| OpenVIO | MIT (search snippet; arXiv id as given by the search) | not inspected | no Android evidence | Unverified |
| "AAUSAT" | n/a | Not identified as a VIO project (the name belongs to a satellite programme). Not researched further | n/a | Skipped |

**Licence note (PLAUSIBLE, for the licensing workstream).** GPL-3.0 and AGPL-3.0 code can be combined under GPLv3 section 13, so a GPL VIO could be linked into an AGPL-3.0 app. Confirm with the licensing workstream before relying on it.

**Effort to ship a trustworthy on-phone VIO (PLAUSIBLE):**
- Per-device camera-IMU extrinsics and time-offset calibration (Kalibr-style).
- Camera2 timestamp source must be `REALTIME`, or the camera/IMU clock offset needs estimating.
- OIS/EIS must be controlled, since optical stabilisation invalidates a fixed intrinsic model.
- Rolling-shutter handling.
- IMU rates above 200 Hz need a high-sampling-rate permission on Android 12+.
- Thermal and CPU budget on Tensor G5.
- Months of engineering, with a high chance of worse robustness than ARCore, which ships per-device tuning. **Not recommended for the MVP.**

### 6.2 Recommended ARCore-free mode: "marker-only" pose
**Concept (PLAUSIBLE):** CameraX `ImageAnalysis` at 1080p or 4K, an AprilTag/ArUco/ChArUco board of known physical size placed around or beside the object, per-frame PnP giving the camera pose in the **object frame**, and IMU gyro integration only to bridge short marker dropouts.
- Provides metric scale from the printed board, no drift while the board is visible, and no ARCore or Google dependency.
- Cost: no world frame, no depth, no plane detection, no automatic scan. The user must keep part of the board in view.
- Pose accuracy evidence for tags: a benchmark reports AprilTag-16h5 average position error about 2.9 mm and rotation about 0.03 deg versus 8 to 10 mm for ArUco variants [S57] (benchmark/simulated data, search snippet). A drone-mounted camera study reports about 12 mm median error at 1280x720 and 16 mm at 640x480 [S57]. AprilTag error analysis finds yaw about the camera's vertical axis is the main precision loss and best accuracy occurs when facing the tag [S58]. None of these is a phone at 0.3 to 0.6 m with a printed board, so measure on the Pixel (OBJECT_TRACKING experiment E7-B).
- AprilTag licence: BSD-2-Clause (LICENSE.md fetched) [S56]. OpenCV ArUco is part of OpenCV, licence to be confirmed by the licensing workstream.
- Fits the AGPL project and GrapheneOS with only the camera permission. It is the **baseline** to build first.

### 6.3 Hybrid (recommended)
`ArCoreSdkPerception` and `MarkerOnlyPerception` both implement `SpatialPerception` (see `ANDROID_XR.md` section 8), and the object-frame tracker fuses markers with ARCore's pose when present. If AR services are unavailable or fail on GrapheneOS, the app degrades to marker-only without losing the guided-measurement UX.

## 7. On-device GrapheneOS verification checklist
| ID | Test | Pass criterion |
|---|---|---|
| G-1 | Install sandboxed Google Play, then install "Google Play Services for AR" from the Play Store on the current release | ENABLE/install succeeds. Repeat after the next OS update |
| G-2 | App installed in the same profile as sandboxed Play vs a different profile | `ArCoreApk.checkAvailability()` returns SUPPORTED_INSTALLED in the same profile. Record the other |
| G-3 | `Session` create with only CAMERA granted | Tracking state reaches TRACKING within 10 s. Log the failure reason otherwise |
| G-4 | Sensors toggle off for app, then for AR services package | Document whether tracking fails |
| G-5 | After first run online, disable Network for the app and for AR services, reboot, rerun | Tracking still works, or document what breaks |
| G-6 | Toggle dynamic-code-loading exploit protection for the app | Document |
| G-7 | Raw depth enabled: acquire depth image with confidence | Image arrives. Record size and rate |
| G-8 | 15-min soak with camera, ARCore, BLE connected | No crashes, no throttling below the FPS target |
| G-9 | Update GrapheneOS (next release) and repeat G-1 to G-3 | Regression check |
| G-10 | Compare tracking quality against ARCore on stock Android on any available second device (control) | Not blocking. Gives a baseline for Sandboxed-Play effects |

---

## Recommendations
1. Treat ARCore on GrapheneOS as **plausible but unproven**. Run G-1 to G-5 in the first week, before architecture hardens.
2. Design the product so that the core guided-measurement flow works without ARCore (marker-only provider). ARCore adds convenience: world tracking, depth visualisation, easier registration.
3. Document in user docs: install sandboxed Play in the same profile, install Play Services for AR, grant Camera and Sensors, keep Network off for the app, and try Network on only for first AR setup.
4. Do not invest in a custom on-phone VIO for the MVP. If ARCore proves unusable on GrapheneOS, evaluate open_vins_mobile as a spike. It is GPL-3.0 and would need a licence review.
5. Re-test after each GrapheneOS release. Subscribe to `os-issue-tracker` #4956 for AR install regressions.
6. Keep the app's own permission footprint minimal: Camera, Nearby devices, no Network, no storage permission (use scoped file access).

## Open questions / unverified
- Everything in G-1 to G-10. No ARCore-on-GrapheneOS-on-Pixel-10 success report found.
- Whether the recurrences in #4956 (2026-01 and 2026-07) have been resolved in releases after 2026112700.
- Whether ARCore needs network after the first run, and what the device-profile download contains.
- Which process (app vs AR services) reads sensors, and how GrapheneOS's Sensors toggle interacts.
- Quality of `open_vins_mobile` on a Pixel. No performance claims found.
- Whether the Pixel 11 GrapheneOS reports are accurate. Low-reliability sources only.
- Repository licence text and activity were taken from GitHub pages, not from cloned sources (shell unavailable).
