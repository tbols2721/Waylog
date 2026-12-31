#!/usr/bin/env bash
# Exercise real Android build tools with two throwaway keys and tiny synthetic APKs.
set -euo pipefail
tools="${ANDROID_HOME:?}/build-tools/35.0.0"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for key in old other; do
  keytool -genkeypair -alias waylog -keyalg RSA -keysize 2048 -validity 5 \
    -dname "CN=Waylog synthetic CI test" -storetype PKCS12 \
    -keystore "$tmp/$key.p12" -storepass synthetic-test -keypass synthetic-test >/dev/null 2>&1
done
for entry in '9 2.1.0' '10 2.2.0'; do
  read -r code version <<< "$entry"
  cat > "$tmp/AndroidManifest.xml" <<EOF
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
 package="app.waylog.tracker" android:versionCode="$code" android:versionName="$version">
 <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36" />
 <application android:label="Synthetic release fixture" />
</manifest>
EOF
  "$tools/aapt" package -f -M "$tmp/AndroidManifest.xml" -I "$ANDROID_HOME/platforms/android-36/android.jar" -F "$tmp/$code.raw.apk"
  "$tools/zipalign" -f 4 "$tmp/$code.raw.apk" "$tmp/$code.apk"
done
sign() { "$tools/apksigner" sign --ks "$tmp/$1.p12" --ks-key-alias waylog --ks-pass pass:synthetic-test --key-pass pass:synthetic-test --out "$3" "$2"; }
sign old "$tmp/9.apk" "$tmp/previous.apk"
sign old "$tmp/10.apk" "$tmp/correct.apk"
sign other "$tmp/10.apk" "$tmp/wrong.apk"
scripts/verify-release-apk.sh "$tmp/previous.apk" "$tmp/10.apk" 2.2.0 10 unsigned
scripts/verify-release-apk.sh "$tmp/previous.apk" "$tmp/correct.apk" 2.2.0 10 signed
if scripts/verify-release-apk.sh "$tmp/previous.apk" "$tmp/wrong.apk" 2.2.0 10 signed; then echo 'Wrong key accepted' >&2; exit 1; fi
if scripts/verify-release-apk.sh "$tmp/previous.apk" "$tmp/previous.apk" 2.1.0 9 signed; then echo 'Nonincreasing versionCode accepted' >&2; exit 1; fi
echo 'Real APK signature and version gates passed.'
