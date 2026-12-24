# Distribution status: Android developer verification, F-Droid, adb (BACKLOG L-3)

**Checked 2026-12-22.** This is a snapshot. Repeat the check at each release (L-3), and soon: Google says its global rollout starts in January 2027. Numbers in brackets point to [sources/2026-12-22-developer-verification-fdroid.md](sources/2026-12-22-developer-verification-fdroid.md), which also lists what was not read. VERIFIED here means "the named page says this", not that anything was observed on a device. None of it is legal advice.

## Android developer verification (Google)

VERIFIED (pages say):

- Android "requires all apps to be registered by verified developers for users to install them on certified Android devices" [2].
- Since 2026-09-30 the protections apply in Brazil, Indonesia, Singapore and Thailand, to installs from seven participating stores: Google Play, HONOR App Market, OPPO App Market, Galaxy Store, Palm Store, V-Appstore and GetApps [2]. In this first phase, apps from other stores and directly sideloaded APKs are not yet subject to it [3].
- The global rollout "will begin in January 2027" with seven app distributors, and protections "will continue to gradually expand to all countries to cover all installation sources on certified Android devices over several months" [4]. The landing page and guide say only "2027" [1][2]. No page read gives a date for any country outside the first four, or for non-store installs.
- It applies to certified devices running Android 8 (API 26) or higher, and is delivered through Google Play services [3].
- Ways to be registered: a full distribution account (government ID and proof of address for an individual [5]; a $25 fee for the Android Developer Console account [3]), or a free limited distribution account without government ID, for up to 50 devices [4][6]. It still asks for a Google Account with 2-Step verification and a Google payments profile [6]. Package names are registered with the signing certificate's fingerprint [7].
- Unregistered apps can still be installed with adb or through the "advanced flow" [3][8]. The advanced flow is a one-time setup: enable developer mode, confirm nobody is coaching you, restart and reauthenticate, wait one day, then confirm with biometrics or PIN; it can be enabled for 7 days or indefinitely, and unverified apps still show a warning [3][9]. If it is turned off again, unregistered apps can no longer be installed or updated except with adb [3].
- adb installs need no verification and have no waiting period [3].
- The checks do not run on certified devices physically located in comprehensively sanctioned countries [3].

Several older posts are superseded on details: the limited account's device cap was 20 in March and June 2026 [8][9][10] and is 50 now [4].

## F-Droid

VERIFIED (pages say):

- F-Droid signed an open letter against developer verification and wrote "We unequivocally advise against signing up for this program, now or ever" (2026-02-24) [11]. Its pages still carried the banner "F-Droid is under threat" on 2026-12-22 [11][12].
- Google's guide for open-source repositories says registration is not required to keep distributing there, but without it users need the advanced flow. If the repository re-signs the app with its own key, the developer can add that key's fingerprint to the registration [13].
- Main-repository rules [12]: FLOSS licence; no Google Play Services, Firebase or similar proprietary tracking, advertising or analytics libraries (a build flavour without them is an accepted way); built from source with a FLOSS toolchain; a unique application ID; actively maintained and useful, not a demo; and actively developed in public for at least 6 months, unless it has proven users, the author maintains other F-Droid apps, or it was made for an event.
- The submission guide asks for a tag per release (`v1.0`) and recommends store metadata under `fastlane/metadata/android/` [14].
- F-Droid normally signs with its own key; with reproducible builds it can publish the developer's signed APK instead [15].

Not found: any F-Droid statement, on the pages read, of what F-Droid will do for its users once verification covers its installs, or whether F-Droid will register its signing keys.

## What this means for Métrologie

| Route | Today | After the global rollout reaches a user's certified phone (dates unknown) |
|---|---|---|
| Build from source, `adb install` | Works as documented below | No verification needed [3] |
| APK from GitHub Releases or Obtainium (none published) | Not covered by the first phase [3] | Needs a registered package and key, or the user's advanced flow [3][4] |
| F-Droid (not submitted) | Not covered by the first phase [3] | Needs the F-Droid-distributed key registered, or the user's advanced flow [13] |

- **GrapheneOS (PLAUSIBLE, not tested):** Google states the requirement for certified devices [2][3]. The two GrapheneOS pages read do not mention developer verification [16][17], and no page read says whether GrapheneOS counts as certified. The project's earlier reading that it does not, and so is not affected, stays PLAUSIBLE.
- **F-Droid readiness of this repository (checked 2026-12-22):** AGPL-3.0-or-later, public repository, `foss` flavour. `./gradlew :app:dependencies --configuration fossReleaseRuntimeClasspath` listed no `com.google.android.gms`, `com.google.ar`, `com.google.mlkit` or `firebase` artifact. Missing: release tags (none), `fastlane` metadata (none), an F-Droid build recipe. The first commit is dated 2026-12-06, so the 6-month rule is not met before June 2027 unless an exception applies. F-Droid's scanner and build server have not been run on it.
- **Channels:** decided on 2026-12-24, see [RELEASING.md](RELEASING.md). **Whether to register** this app with Google, and under which account type, is still the owner's decision (OQ-25). Nothing has been registered as part of this check.

## Installing with adb

This is the only install path today: there is no download. It needs a computer with the [Android SDK platform tools](https://developer.android.com/tools/adb) and the build setup in the [README](../README.md#build), and a phone with Android 12 or later.

1. On the phone, open **Settings > About phone > Build number** (the Pixel location [18]) and tap it seven times; **Developer options** appears [18].
2. In Developer options, turn on **USB debugging** [18].
3. Connect the phone by USB and accept the dialog that asks to allow debugging from this computer [19]. `adb devices` should list it as `device` [19].
4. Build and install:

```sh
. scripts/env.sh
./gradlew :app:assembleFossDebug
adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
```

Wireless debugging (Android 11 or later) works instead of the cable [19]. The unsigned release APK cannot be installed as it is; the debug APK is signed with the building machine's debug key.

These steps are taken from the pages and the build; they were not run on a phone for this note.

## Recommendations

1. Repeat this check before the first public APK, and in any case after January 2027.
2. Keep adb documented as the path that needs no registration.
3. Owner: decide on registration (OQ-25) before publishing an APK. A limited distribution account caps installs at 50 devices, so it does not suit a public download.
4. If F-Droid is wanted: add release tags and `fastlane` metadata, and plan the submission for no earlier than June 2027 unless an exception applies.

## Open questions / unverified

- When verification reaches the owner's country and non-store installs; no page read says.
- The behaviour of GrapheneOS, with or without sandboxed Google Play, under verification.
- Whether the advanced flow is available on a given phone today (Google's posts say it launched; not observed here).
- F-Droid's plan for its own users and keys after the rollout.
