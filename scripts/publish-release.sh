#!/usr/bin/env bash
# Publish from a local, signed build of a tested main commit. No signing secrets go to CI.
set -euo pipefail
cd "$(dirname "$0")/.."

fail() { echo "$*" >&2; exit 1; }

repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
commit=$(git rev-parse HEAD)
[[ -z "$(git status --porcelain)" ]] || fail 'Commit or move local changes before publishing.'
[[ "$(gh api "repos/$repo/commits/main" --jq .sha)" == "$commit" ]] || fail 'Check out the current main commit.'
result=$(gh run list --repo "$repo" --workflow android.yml --branch main --commit "$commit" \
  --limit 1 --json conclusion --jq '.[0].conclusion')
[[ "$result" == success ]] || fail 'Wait for Android CI to pass on this commit.'

iphone=$(gh run list --repo "$repo" --workflow ios.yml --branch main --commit "$commit" \
  --limit 1 --json conclusion --jq '.[0].conclusion')
[[ "$iphone" == success ]] || fail 'Wait for iPhone CI to pass on this commit.'

tools="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/build-tools/35.0.0"
[[ -f .waylog-signing/waylog.p12 && -f .waylog-signing/password ]] || fail 'Missing local release signing files.'
./gradlew :app:assembleRelease
output=app/build/outputs/apk/release
apk="$output/app-release.apk"
"$tools/apksigner" verify --verbose --print-certs "$apk"
"$tools/zipalign" -c 4 "$apk"
metadata=$(jq -er 'select(.applicationId=="app.waylog.tracker") | .elements[0].versionName' "$output/output-metadata.json")
[[ "$metadata" =~ ^[0-9]+(\.[0-9]+)+$ ]] || fail 'Expected a numeric release version.'
tag="v$metadata"
[[ -z "$(git ls-remote --tags origin "refs/tags/$tag")" ]] || fail "Tag $tag already exists."

mkdir -p build/distribution
cp "$apk" build/distribution/Waylog.apk
git archive --format=zip --prefix=Waylog-viewer/ --output=build/distribution/Waylog-viewer.zip "$commit:viewer"
git archive --format=zip --prefix=Waylog-iPhone/ --output=build/distribution/Waylog-iPhone.zip "$commit" ios viewer/data viewer/README.txt examples/simulated-route.json
(cd build/distribution && sha256sum Waylog-iPhone.zip > Waylog-iPhone.zip.sha256 && sha256sum Waylog.apk > Waylog.apk.sha256 && sha256sum Waylog-viewer.zip > Waylog-viewer.zip.sha256)

cat > build/distribution/notes.md <<NOTES
[**Download Waylog.apk**](https://github.com/$repo/releases/download/$tag/Waylog.apk) for Android 8.0 or later.

1. Open **Waylog.apk** in Downloads and install it. If prompted, allow installation from the app that opened the file.
2. Tap **Start tracking**, choose **Precise** location while using the app, and allow notifications.
3. Lock the screen and walk a short route. Reopen Waylog or use the notification to stop.
4. Use the calendar to select a period, tap the route for timestamps, and try **Export** for that period or all history.

**New in this release**

- Open **Explore** for travel patterns, routines, bottlenecks, parking, ghost races and breadcrumb guidance. Use the period button or Timeline to pick a trip.
- Try 3D replay, elevation, the live satellite dashboard, checkpoint lines and place reminders. Choose **Trip planner** for an optional low-reserve alert. The default remains five seconds.
- Enable **Steps & health** for walking steps or optional Health Connect summaries. These stay on your phone. **Weather** requests rounded coordinates and a date from Open-Meteo only on demand.
- Turn on **Fog of War** and **’80s mode** or choose historical borders and events. The local viewer adds year replay, monthly and annual reports, an interactive time heatmap and photo matching.

[**Download the iPhone Xcode project**](https://github.com/$repo/releases/download/$tag/Waylog-iPhone.zip) for iOS 17 or newer. Extract the full folder and open ios/Waylog.xcodeproj on a Mac. Installing on an iPhone requires Apple signing. See the [iPhone guide](https://github.com/$repo/blob/$tag/ios/README.md) for features and setup.

**Upgrading from 1.3** · Daily GitHub exports pause until you set an export passphrase under More options → Data & privacy → Daily GitHub export. New files are encrypted on your phone. Existing JSON files are unchanged. Keep your passphrase for recovery.

[**Download the local desktop viewer**](https://github.com/$repo/releases/download/$tag/Waylog-viewer.zip). Extract the whole ZIP and keep the files together. Run Waylog.py with Python 3 for street maps or open Waylog.html directly for an offline route view. Local files stay in your browser. Map requests reveal the viewed area to the tile provider.

Install over the previous signed release to keep your history. Protect exported files because they contain precise locations.

[User guide and screenshots](https://github.com/$repo/blob/$tag/README.md) · [Sample export with simulated points](https://github.com/$repo/blob/$tag/examples/simulated-route.json)
NOTES

gh release create "$tag" --repo "$repo" --target "$commit" --latest \
  --title "Waylog $metadata for Android, iPhone and desktop" --notes-file build/distribution/notes.md \
  build/distribution/Waylog-iPhone.zip build/distribution/Waylog-iPhone.zip.sha256 \
  build/distribution/Waylog.apk build/distribution/Waylog.apk.sha256 \
  build/distribution/Waylog-viewer.zip build/distribution/Waylog-viewer.zip.sha256
