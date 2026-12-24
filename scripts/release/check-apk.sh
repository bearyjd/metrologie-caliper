#!/usr/bin/env bash
# Checks the foss release APK against the tag it is to be published under. Exit status 0: fits; 1: does not; 2: no result.
# Usage: scripts/release/check-apk.sh <apk> <tag> [version code of the previous release]
# Needs ANDROID_HOME with build-tools.
set -euo pipefail
[ $# -ge 2 ] || { echo "usage: $0 <apk> <tag> [previous version code]" >&2; exit 2; }
apk="$1" tag="$2" previous="${3:-0}"
want_id="com.ventouxlabs.metrologie"

aapt2="$(ls -d "${ANDROID_HOME:?}"/build-tools/*/aapt2 | sort -V | tail -1)"
badging="$("$aapt2" dump badging "$apk")" || { echo "aapt2 could not read $apk" >&2; exit 2; }
package="$(grep '^package:' <<<"$badging")"
field() { sed -nE "s/.* $1='([^']*)'.*/\1/p" <<<"$package"; }
id="$(field name)" code="$(field versionCode)" name="$(field versionName)"
echo "id $id, version $name, code $code; tag $tag, previous code $previous"

bad=0
no() { echo "::error::$1" >&2; bad=1; }
[ "$id" = "$want_id" ] || no "the application id is '$id', not $want_id"
[ "v$name" = "$tag" ] || no "tag $tag does not match version '$name' in app/build.gradle.kts"
[[ "$code" =~ ^[0-9]+$ && "$previous" =~ ^[0-9]+$ ]] || { echo "::error::no version code to compare" >&2; exit 2; }
[ "$code" -gt "$previous" ] || no "version code $code is not above $previous, so phones would not take it as an update"
! grep -q '^application-debuggable' <<<"$badging" || no "the APK is debuggable"
permissions="$(sed -nE "s/^uses-permission[^:]*: name='([^']*)'.*/\1/p" <<<"$badging")"
grep -qx android.permission.CAMERA <<<"$permissions" || { echo "::error::no permission list" >&2; exit 2; }
! grep -E '\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_(FINE|COARSE)_LOCATION)$' <<<"$permissions" || no "a permission the foss build must not have"
exit $bad
