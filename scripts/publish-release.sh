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
previous=$(gh api "repos/$repo/releases/latest" --jq .tag_name)
info=$(python3 scripts/release-metadata.py "$previous")
grep -qx 'newer=true' <<< "$info" || fail 'Release version must increase.'
metadata=$(sed -n 's/^version=//p' <<< "$info")
code=$(sed -n 's/^code=//p' <<< "$info")
tag="v$metadata"
[[ -z "$(git ls-remote --tags origin "refs/tags/$tag")" ]] || fail "Tag $tag already exists."
prior=$(mktemp -d)
trap 'rm -rf "$prior"' EXIT
gh release download "$previous" --repo "$repo" -p Waylog.apk -D "$prior"
./gradlew :app:assembleRelease
output=app/build/outputs/apk/release
apk="$output/app-release.apk"
scripts/verify-release-apk.sh "$prior/Waylog.apk" "$apk" "$metadata" "$code" signed

mkdir -p build/distribution
cp "$apk" build/distribution/Waylog.apk
git archive --format=zip --prefix=Waylog-viewer/ --output=build/distribution/Waylog-viewer.zip "$commit:viewer"
git archive --format=zip --prefix=Waylog-iPhone/ --output=build/distribution/Waylog-iPhone.zip "$commit" ios viewer/data viewer/README.txt examples/simulated-route.json
(cd build/distribution && sha256sum Waylog-iPhone.zip > Waylog-iPhone.zip.sha256 && sha256sum Waylog.apk > Waylog.apk.sha256 && sha256sum Waylog-viewer.zip > Waylog-viewer.zip.sha256)

python3 -B scripts/changelog.py --release-notes "$metadata" > build/distribution/notes.md

[[ "$(gh api "repos/$repo/commits/main" --jq .sha)" == "$commit" ]] || fail 'Main changed during packaging.'
[[ "$(gh api "repos/$repo/releases/latest" --jq .tag_name)" == "$previous" ]] || fail 'Previous release changed.'
gh release create "$tag" --repo "$repo" --target "$commit" --draft \
  --title "Waylog $metadata for Android, iPhone and desktop" --notes-file build/distribution/notes.md \
  build/distribution/Waylog-iPhone.zip build/distribution/Waylog-iPhone.zip.sha256 \
  build/distribution/Waylog.apk build/distribution/Waylog.apk.sha256 \
  build/distribution/Waylog-viewer.zip build/distribution/Waylog-viewer.zip.sha256

[[ "$(gh release view "$tag" --repo "$repo" --json isDraft,assets --jq '.isDraft and (.assets | length == 6)')" == true ]] || fail 'Draft is incomplete.'
[[ "$(gh api "repos/$repo/commits/main" --jq .sha)" == "$commit" ]] || fail 'Main changed; draft remains unpublished.'
gh release edit "$tag" --repo "$repo" --draft=false --latest
