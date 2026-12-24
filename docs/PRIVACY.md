# Privacy statement and permission inventory

BACKLOG L-5. This page describes what the source code in this repository does today. It is not legal advice and not a policy of any service you choose to send data to. Design notes and plans are in [LICENSING_AND_PRIVACY.md](LICENSING_AND_PRIVACY.md) section 7; where they differ, this page describes what is built.

Evidence: the permission tables are **VERIFIED** against the built APKs by `./gradlew :app:apkAudit` (run in CI), which fails when a table and `aapt2 dump permissions` differ in either direction. Everything else was read from the source code. Network traffic, backup behaviour and behaviour on a device were **not measured**.

## The two builds

| Build | Application id | Network |
|---|---|---|
| `foss` | `com.ventouxlabs.metrologie` | Does not request `INTERNET`, so it cannot open network connections itself. |
| `arcore` | `com.ventouxlabs.metrologie.arcore` | Requests `INTERNET`, used by the opt-in phone lookup below. Despite its name it links no ARCore, Google Play services or ML Kit library today. |

A debug build has `.debug` at the end of its id and is a separate app with its own projects.

## In both builds

The project's code has no account, no advertising, no analytics and no crash reporting, and writes nothing to the Android system log. Libraries the app is built from were not audited for logging; the dependency list of each release variant is produced by the build.

**What is stored, in the app's private storage**

- Your projects: readings, their history, the instruments used (maker, model, serial number and firmware where the instrument reports them), the phone model that wrote the project, photo sketch outlines, and exported files. A Bluetooth caliper is identified by a salted hash of its address.
- **Raw instrument data.** What a connected instrument sends is written into the open project's raw log. For a Bluetooth device the app does not recognise, that is whatever it notifies.
- **Key presses.** The Devices screen lists each external keyboard under its name, and you connect the one that is your caliper. While it is connected, the key presses and releases that the app receives from that keyboard, in its dialogs too, are written into the raw log: the character, the key codes, the time and the keyboard's name. **Keys of any other keyboard are not recorded**, also not of one that appears later. If you connect a keyboard that is not a caliper, what you type into the app on it is stored until you disconnect it. The recorded keys stay until the project is deleted.
  - Where Android gives no sure way to tell two keyboards apart, the app does not record. Two of the same kind with one name or one descriptor (Android's identifier for a keyboard) cannot be connected until the other one is gone. A keyboard that went away, for example a caliper that switched itself off, is not picked up again until you connect it again (until then the app ignores its keys: they are neither recorded nor typed into a field), because Android documents that keyboards it cannot distinguish may share a descriptor.
  - When an external keyboard that is not connected as the caliper types a number or Enter, also one that was connected before, the app ignores that key and asks whether the keyboard is your caliper. If you say it is an ordinary one, it types as usual until the app is closed. The answer is kept in memory only.
  - What remains: the app relies on the device number Android puts on each key press. Which keyboards Android lists, and whether it ever gives two devices one number, was not tested on a device. Projects recorded with an app from before 2026-12-23 can still hold keys of other keyboards, and so can packages made from them.
- A random per-install salt, and small settings such as whether a permission was already asked.
- Temporary copies: packages and files staged for sharing (removed after 24 hours, the next time something of the same kind is shared), the last imported package (removed at the next import), and camera pictures (below).

The app sets `android:allowBackup="false"`. What a phone's device-to-device transfer does with that was not tested. The app does not encrypt its files itself. A project can be deleted in the app.

**Camera and photos.** The live camera view is analysed in memory and no frame is saved. "Take a photo" opens your camera app, which writes the picture to the app's cache; the app deletes its copy once it has read it, and clears the folder again at the next start. The camera app is a separate program: what it keeps, and whether it records your location, is up to it. "Pick a photo" reads the one picture you choose in the system picker. No screen in the app saves a photo into a project; a project package you import may contain photos.

**Bluetooth.** With the Nearby devices permission, the app scans for Bluetooth LE devices while it is visible and connects to the instrument you choose. The scan permission is declared `neverForLocation`; the app requests no location permission.

**Diagnostic log.** The Instruments screen can show a raw log. It holds the names and addresses of nearby Bluetooth LE devices, instrument data and recent key events, whether or not an instrument is connected. Which key was pressed (character, key code, scan code) is in it only for the connected keyboard-type caliper; for any other keyboard, the on-screen one included, it holds the time, the keyboard's name and ids, and the kind of key (a character, Enter, a modifier). This on-screen log is kept in memory only and leaves the app only if you copy it. It is separate from the raw data recorded into a project (above), which is stored and is part of project packages.

**What leaves the app, always because you did something**

- **Share a project package.** The file goes to the app you pick in the share sheet. "Full" keeps everything, including photo EXIF data, serial numbers and Bluetooth identifiers. "Share" (the default) removes photo EXIF data, the phone model, files you exported earlier, and the serial numbers and Bluetooth addresses it recognises. **Both kinds contain the raw instrument data, including the recorded key presses of a keyboard-type caliper and that keyboard's name**, which can hold a number of its own. "Share" also keeps the salted hash that identifies a Bluetooth caliper, which is the same in every package from this install.
- **Share a single exported file** (every Share button on the Export and result screens: scripts, drawings, meshes, `readings.json`, `readings.csv`, `export.json`). The app shares a copy in which the serial numbers and Bluetooth addresses it recognises are replaced as in a "Share" package. The stored file is not changed, so a "Full" package still holds the original. If an identifier is in a place the app cannot rewrite (inside a 3MF), nothing is shared. The copy still names the maker and model and, for a Bluetooth caliper, can hold the salted hash. The hashes listed in `export.json` are those of the stored files, so they do not match a copy that was changed.
- **What "recognises" means.** A serial the instrument reported is replaced wherever it stands in brackets after the instrument's name or after a word such as "serial" or "S/N", whatever its length. Elsewhere in your own text it is found only when it cannot be taken for something else; [PROJECT_FORMAT.md](PROJECT_FORMAT.md) 9.3 lists what is missed, such as a bare `60` or a bare word. A serial that no instrument reported, for example one you typed into a note, is not known to the app. Read a file before passing it on.
- **"Ask my Claude or ChatGPT app".** A downscaled, re-encoded copy of your photo (no EXIF) and a fixed question go to the app you pick. The question is also put on the clipboard. When you press paste, the app reads the clipboard. What the chosen app and its provider do with the picture is under their terms.
- **Copy buttons** (photo sketch, raw log) put text on the system clipboard.
- **Spoken cues**, off by default, hand the prompt and reading text to the phone's text-to-speech engine, which is a separate program.

## Only in `arcore`: the opt-in phone lookup

[ADR-0014](adr/0014-opt-in-online-assist-arcore.md). Nothing is sent until you have entered your own API key, seen the picture that will be sent and pressed Send.

- **Sent:** the picture (longest side 1024 px, re-encoded as JPEG, so without EXIF), a fixed question, a model name, and your key in a request header. As with any connection, the service also sees your network address.
- **To:** the one service your key belongs to: `generativelanguage.googleapis.com` (Gemini), `api.anthropic.com` (Claude) or `api.openai.com` (OpenAI), over HTTPS. The request to OpenAI asks it not to store the request (`store: false`). What any service keeps is governed by its terms, not by this app.
- **The key** is stored in the app's private preferences, not encrypted by the app. "Forget key" removes it.

No live lookup call has been made yet, so this is a reading of the code, not an observation.

## Permission inventory

Each row's first cell is a line of `aapt2 dump permissions` for the debug and release APKs, with the application id written `${applicationId}`. When a permission changes, change the table in the same pull request.

### `foss`

<!-- permissions:foss -->
| aapt2 line | Why |
|---|---|
| `uses-permission: name='android.permission.BLUETOOTH_SCAN' usesPermissionFlags='neverForLocation'` | Find a Bluetooth caliper. Asked at run time. |
| `uses-permission: name='android.permission.BLUETOOTH_CONNECT'` | Connect to the chosen caliper. Asked at run time. |
| `uses-permission: name='android.permission.CAMERA'` | Live view and taking a photo. Asked at run time; measuring works without it. |
| `permission: ${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Declared by an AndroidX library to keep the app's own broadcast receivers private. Grants no access to anything. |
| `uses-permission: name='${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'` | The app's use of that permission of its own. |
<!-- /permissions:foss -->

### `arcore`

<!-- permissions:arcore -->
| aapt2 line | Why |
|---|---|
| `uses-permission: name='android.permission.INTERNET'` | The opt-in phone lookup only. |
| `uses-permission: name='android.permission.BLUETOOTH_SCAN' usesPermissionFlags='neverForLocation'` | Find a Bluetooth caliper. Asked at run time. |
| `uses-permission: name='android.permission.BLUETOOTH_CONNECT'` | Connect to the chosen caliper. Asked at run time. |
| `uses-permission: name='android.permission.CAMERA'` | Live view and taking a photo. Asked at run time; measuring works without it. |
| `permission: ${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Declared by an AndroidX library to keep the app's own broadcast receivers private. Grants no access to anything. |
| `uses-permission: name='${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'` | The app's use of that permission of its own. |
<!-- /permissions:arcore -->

Removed on purpose: `ACCESS_NETWORK_STATE`, which a camera library would otherwise add to both builds. There is no location, storage, media, microphone or notification permission.

## Recommendations

- Consider leaving recorded key presses out of "Share" packages.
- Run the app on a device with a network monitor and record what each build sends.
- Check what a device-to-device transfer copies.

## Open questions / unverified

- Network traffic of either build: not observed.
- Behaviour of backup and device transfer, of the camera app and of the share targets: not observed.
- The three online services' handling of the request: not checked beyond the request fields the code sets.
