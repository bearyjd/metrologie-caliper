#!/usr/bin/env bash
# Builds the unsigned foss release APK of HEAD twice, from two fresh checkouts at different paths, each with its own empty Gradle
# user home and without the build cache, then compares the bytes (BACKLOG E7-1). Exit status: 0 identical, 1 different, other: no result.
# Usage: scripts/reproducible-release/build-twice.sh [empty-work-directory]
# Needs JAVA_HOME (17) and ANDROID_HOME. Downloads Gradle and every dependency twice. See README.md for what this does not show.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
repo="$(git -C "$here" rev-parse --show-toplevel)"
commit="$(git -C "$repo" rev-parse HEAD)"
work="${1:-$(mktemp -d)}"
mkdir -p "$work"
[ -z "$(ls -A "$work")" ] || { echo "work directory is not empty: $work" >&2; exit 2; }
work="$(cd "$work" && pwd)"
[ -z "$(git -C "$repo" status --porcelain)" ] || echo "warning: uncommitted changes are NOT built, only commit $commit" >&2

build() { # name, checkout directory
    local name="$1" dir="$2"
    git init -q "$dir"
    git -C "$dir" fetch -q "$repo" HEAD
    git -C "$dir" checkout -q --detach "$commit"
    echo "== $name build of $commit in $dir"
    (
        cd "$dir"
        # Unsigned on purpose: signing is not part of this comparison.
        unset METROLOGIE_RELEASE_KEYSTORE METROLOGIE_RELEASE_STORE_PASSWORD METROLOGIE_RELEASE_KEY_ALIAS METROLOGIE_RELEASE_KEY_PASSWORD
        GRADLE_USER_HOME="$work/$name-gradle-home" ./gradlew --no-daemon --no-build-cache --no-configuration-cache \
            -Pkotlin.compiler.execution.strategy=in-process --console=plain clean :app:assembleFossRelease
    )
    local apks=("$dir"/app/build/outputs/apk/foss/release/*.apk)
    [ "${#apks[@]}" -eq 1 ] && [ -f "${apks[0]}" ] || { echo "expected exactly one APK, found: ${apks[*]}" >&2; exit 2; }
    mkdir -p "$work/apk"
    cp "${apks[0]}" "$work/apk/$name.apk"
}

build first "$work/a/src"
build second "$work/second-checkout/at/another/depth"

python3 -I "$here/compare_apks.py" "$work/apk/first.apk" "$work/apk/second.apk"
