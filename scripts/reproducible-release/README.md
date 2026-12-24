# Reproducible release check

BACKLOG E7-1, the part that needs no owner decision. `build-twice.sh` builds the unsigned `foss` release APK of `HEAD` twice and
`compare_apks.py` compares the two files byte for byte, printing both SHA-256 values and, on a difference, the entries that differ.
The CI workflow `reproducible-release.yml` runs it on every pull request and on `main`; the job fails unless the files are identical.

```sh
. scripts/env.sh
scripts/reproducible-release/build-twice.sh           # two cold builds, each downloads Gradle and all dependencies
python3 -m unittest discover -s scripts/reproducible-release
```

Varied between the two builds: the checkout directory (name and depth) and the Gradle user home (so no build cache, transform
cache or downloaded artifact is shared). The Kotlin compiler runs inside the Gradle process.

The release build settings that serve this are in `app/build.gradle.kts`: no version control info in the APK (it differs between a
clone and a git worktree) and no dependency metadata block in a signed APK.

## Not shown

- Only one machine image per run: the same operating system, JDK build, Android SDK, user, locale and time zone for both builds.
  It does not show that another machine, such as an F-Droid build server, produces the same bytes.
- Only the unsigned APK. Nothing about a signed APK; signing is a step of its own in the release workflow (`docs/RELEASING.md`).
- Only `foss`, not `arcore`.
- Dependencies are pinned by version, not by checksum, so it does not show that a later build downloads the same artifacts.
