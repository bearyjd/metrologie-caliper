# Making a release

Decided by the owner on 2026-12-24 (OQ-25): signed `foss` APKs on GitHub Releases, which [Obtainium](https://github.com/ImranR98/Obtainium) can follow; Google Play probably later. **Nothing has been released yet, and the release workflow has not run with a real key.**

`.github/workflows/release.yml` runs on a tag `vX.Y.Z`. One job runs the checks and builds the unsigned APK; a second one signs it and puts it in a **draft** release. The key is only in the second job, which runs no build tool. The draft is published by hand.

## Setup, once

Do this yourself, on your own computer: whoever has the key can publish updates that phones accept as yours.

1. Make the key. `keytool` asks for a password and a name; the name is visible to everybody in each APK, so an organisation is enough.

   ```sh
   keytool -genkeypair -keystore metrologie-release.keystore -storetype PKCS12 -alias metrologie -keyalg RSA -keysize 4096 -validity 10950
   ```

2. **Keep two copies of the file and the password**, in places that do not fail together. Without them no installed app can be updated from GitHub again: every user would have to uninstall, which deletes the projects.
3. Make the environment that holds the key, open only to version tags (needs admin rights on the repository):

   ```sh
   R=ventouxlabs/metrologie-caliper
   gh api -X PUT repos/$R/environments/release -F 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true'
   gh api -X POST repos/$R/environments/release/deployment-branch-policies -f name='v*.*.*' -f type=tag
   ```

4. Store the key and its passwords there. Each command without `<` asks for the value, so nothing lands in the shell history. A PKCS12 file has one password; give it twice.

   ```sh
   base64 -w0 metrologie-release.keystore | gh secret set METROLOGIE_KEYSTORE_BASE64 -R $R --env release
   gh secret set METROLOGIE_KEYSTORE_PASSWORD -R $R --env release
   gh secret set METROLOGIE_KEY_PASSWORD -R $R --env release
   gh secret set METROLOGIE_KEY_ALIAS -R $R --env release --body metrologie
   ```

5. Store the certificate's fingerprint, which is public. The workflow refuses to release anything signed with another one.

   ```sh
   keytool -list -v -keystore metrologie-release.keystore -alias metrologie | grep SHA256:
   gh variable set METROLOGIE_CERT_SHA256 -R $R --env release --body '<the value after SHA256:>'
   ```

## Each release

1. Repeat the check in [DISTRIBUTION.md](DISTRIBUTION.md) (developer verification).
2. In one pull request: raise `versionCode` by one and set `versionName` in `app/build.gradle.kts`; write `docs/releases/vX.Y.Z.md`, which becomes the text of the release. It says what was tested and what was not, and claims no accuracy or fit that was not measured (AGENTS.md).
3. After the merge, tag that commit of `main`: `git tag v0.1.0 <commit> && git push origin v0.1.0`.
4. Install the APK of the draft on a phone, open it and update from the previous release. Then publish the draft.
   - Obtainium leaves out releases marked **pre-release** unless the user turns on **Include prereleases** (VERIFIED in its source, `lib/app_sources/github.dart`, read 2026-12-24).

The workflow stops when the tag is not on `main`, the notes are missing, the tag and the version differ, the version code is not above every earlier tag's, the APK is debuggable or asks for internet, network state or location, or the certificate is not the expected one. To check a build without a release, run the workflow by hand; it uses no key.

A published tag is never moved. A bad release is followed by a higher version, because phones do not install a lower version code over a higher one.

## Which app is which

| Build | Application id | Name on the phone |
|---|---|---|
| Release | `com.ventouxlabs.metrologie` | Métrologie |
| Debug | `com.ventouxlabs.metrologie.debug` | Métrologie debug |
| Debug builds from before 2026-12-24 | `io.github.bearyjd.metrologie` | Métrologie |

Android treats them as separate apps with separate projects. To take projects along, open each one in the old app, Library menu > **Share package** > **Full (private archive)** > **Write package**, and import the file in the new app. Check them there **before** removing the old app: uninstalling deletes its projects.

## Google Play, not set up

Google Play needs a bundle, a store listing, a privacy policy address and a testing track. Two things to decide first:

- **The key.** With Play App Signing, Google signs what users get. If that key is not the one used here, a phone cannot switch between the GitHub and the Google Play version without uninstalling.
- **The flavour.** `foss` is planned for both. Binaries of `arcore` stay behind the legal review (ADR-0008).

## Open questions / unverified

- The whole path with the real key; the signing script was run with throwaway keys only.
- Whether Obtainium installs and updates the app.
- Whether the owner's Google developer account already meets the verification for this application id and key.
