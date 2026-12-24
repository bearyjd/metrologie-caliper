#!/usr/bin/env bash
# Signs the unsigned release APK and checks that the certificate is the expected one. Nothing is written to <signed.apk> unless it is.
# Usage: scripts/release/sign-apk.sh <unsigned.apk> <signed.apk>
# Environment: METROLOGIE_RELEASE_KEYSTORE (file), METROLOGIE_RELEASE_STORE_PASSWORD, METROLOGIE_RELEASE_KEY_ALIAS,
# METROLOGIE_RELEASE_KEY_PASSWORD, METROLOGIE_CERT_SHA256 (the certificate's SHA-256, with or without colons), ANDROID_HOME.
set -euo pipefail
[ $# -eq 2 ] || { echo "usage: $0 <unsigned.apk> <signed.apk>" >&2; exit 2; }
for v in METROLOGIE_RELEASE_KEYSTORE METROLOGIE_RELEASE_STORE_PASSWORD METROLOGIE_RELEASE_KEY_ALIAS METROLOGIE_RELEASE_KEY_PASSWORD METROLOGIE_CERT_SHA256; do
    [ -n "${!v:-}" ] || { echo "::error::$v is not set; nothing is signed" >&2; exit 2; }
done
export METROLOGIE_RELEASE_STORE_PASSWORD METROLOGIE_RELEASE_KEY_PASSWORD
tools="$(dirname "$(ls -d "${ANDROID_HOME:?}"/build-tools/*/apksigner | sort -V | tail -1)")"
"$tools/zipalign" -c -P 16 4 "$1" || { echo "::error::$1 is not aligned" >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
# The passwords are read from the environment by apksigner, so they are on no command line.
"$tools/apksigner" sign --ks "$METROLOGIE_RELEASE_KEYSTORE" --ks-key-alias "$METROLOGIE_RELEASE_KEY_ALIAS" \
    --ks-pass env:METROLOGIE_RELEASE_STORE_PASSWORD --key-pass env:METROLOGIE_RELEASE_KEY_PASSWORD --out "$work/signed.apk" "$1"
certs="$("$tools/apksigner" verify --print-certs "$work/signed.apk")"
got="$(sed -nE 's/.*certificate SHA-256 digest: ([0-9a-f]{64}).*/\1/p' <<<"$certs" | sort -u)"
want="$(tr -d ': ' <<<"$METROLOGIE_CERT_SHA256" | tr 'A-F' 'a-f')"
echo "certificate SHA-256: $got"
[ "$got" = "$want" ] || { echo "::error::signed with another certificate than expected ($want)" >&2; exit 1; }
mv "$work/signed.apk" "$2"
sha256sum "$2"
