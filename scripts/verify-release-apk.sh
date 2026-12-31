#!/usr/bin/env bash
# Compare package/version/signing identity with the existing installed-app release.
set -euo pipefail
export LC_ALL=C
[[ $# == 5 ]] || { echo "usage: $0 previous.apk candidate.apk expected-version expected-code signed|unsigned" >&2; exit 2; }
old=$1 new=$2 version=$3 code=$4 mode=$5
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
badging() { "$tools/aapt" dump badging "$1" | sed -n '1p'; }
identity() {
  local report
  report=$("$tools/apksigner" verify --verbose --print-certs "$1")
  # Reject ambiguous multi-signer APKs rather than guessing the right identity.
  mapfile -t fingerprints < <(printf '%s\n' "$report" | sed -n 's/^Signer #[0-9][0-9]* certificate SHA-256 digest: //p')
  [[ ${#fingerprints[@]} == 1 && ${fingerprints[0]} =~ ^[a-fA-F0-9]{64}$ ]] || return 1
  printf '%s\n' "${fingerprints[0],,}"
}
old_meta=$(badging "$old")
new_meta=$(badging "$new")
[[ "$old_meta" == "package: name='app.waylog.tracker' "* && "$new_meta" == "package: name='app.waylog.tracker' "* ]] || { echo "Application ID mismatch" >&2; exit 1; }
old_code=$(sed -n "s/.*versionCode='\([0-9][0-9]*\)'.*/\1/p" <<< "$old_meta")
new_code=$(sed -n "s/.*versionCode='\([0-9][0-9]*\)'.*/\1/p" <<< "$new_meta")
new_version=$(sed -n "s/.*versionName='\([^']*\)'.*/\1/p" <<< "$new_meta")
[[ "$old_code" =~ ^[0-9]+$ && "$new_code" == "$code" && "$new_version" == "$version" && "$code" =~ ^[0-9]+$ ]] || { echo "APK metadata mismatch" >&2; exit 1; }
(( 10#$new_code > 10#$old_code )) || { echo "Android versionCode must increase" >&2; exit 1; }
old_id=$(identity "$old")
"$tools/zipalign" -c 4 "$new"
case "$mode" in
  unsigned)
    if "$tools/apksigner" verify "$new" >/dev/null 2>&1; then echo "Expected unsigned CI APK" >&2; exit 1; fi
    ;;
  signed)
    new_id=$(identity "$new")
    [[ "$old_id" == "$new_id" ]] || { echo "Signing certificate changed; refusing incompatible release" >&2; exit 1; }
    ;;
  *) exit 2 ;;
esac
echo "APK package, version, alignment and $mode checks passed."
