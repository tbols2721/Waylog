# Waylog contributor guide

## Scope and safety

Waylog is a local-first personal activity and location journal. Preserve the user's existing history and settings. The Android, iPhone, and desktop viewer implementations share export formats and privacy expectations; check all affected platforms when changing a schema or privacy rule.

- Work on a branch from the current main commit. Keep diffs focused. Use a separate checkout for experiments; do not overwrite a user's uncommitted work.
- Use only synthetic sample data, test databases, mock services, and isolated emulators or simulators. Do not collect or upload personal GPS history, actual home addresses, real device identifiers, account tokens, microphone recordings, or private files for a test.
- Test normal and failure paths, report the exact commit and commands, and distinguish emulator results from physical-device results. Do not describe a skipped or unavailable check as passed.
- Do not use live services, production signing keys, physical devices, or external accounts unless explicitly authorized for that task.

## Privacy and sensor behavior

- Treat location, timestamps, health data, home and private-zone data, and raw sensor traces as sensitive. Local-first by default. Keep the current opt-in, encrypted retention, deletion and export boundaries. Do not introduce background collection, uploads, identifiers, or network requests without an explicit feature decision and separate consent.
- Keep **Do not record** zone checks before any persistent GPS write. Stop or break a route when location authorization or private-zone conditions require it. Do not connect hidden portions of a route. Verify privacy filtering across preview, report, archive, manual export and optional daily backup as appropriate.
- Keep App Lock fail-closed: protected views stay covered during external permission and document-picker returns; defer plaintext writes until fresh authorized unlock; discard pending work after cancellation, authentication error or destruction. Test both locked and ordinary use.
- Treat imported data and document providers as untrusted. Enforce existing byte, character, token, nesting, per-segment and row/work limits before materializing records. Keep transactional rollback and existing history intact on failure. Validate parsed values, lengths, paths and resource budgets; document any deliberately supported format change.
- Sensor Lab records the phone's own selected motion/environment data in explicit sessions. Preserve session and storage limits, encryption, capture stop conditions and clear plaintext-export warning. Do not treat requested sample rates as hardware guarantees. Keep GPS, camera, radio, cellular and sensor activities separate with clear scope and permissions.
- For spatial or radio experiments, use consenting, authorized equipment and environments. Explain measured versus estimated values, uncertainty, and hardware limits. Do not claim detection of people or hidden devices from an unverified signal. Do not add covert monitoring or identification. Keep camera and location permission handling visible.
- Never weaken an existing privacy boundary simply to make a demo, test or pipeline pass. Document any tradeoff and the failed check.

## Build and test

Android (JDK 17 or 21, Android SDK platform 36 and Build Tools 35.0.0):

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest lintDebug assembleDebug assembleRelease
python3 -B -m unittest discover -s scripts -p 'test_release*.py' -v
python3 -B -m unittest discover -s .github/ci -p 'test_*.py'
```

Use an isolated Android 15 emulator for connected tests:

```sh
./gradlew --no-daemon --stacktrace connectedDebugAndroidTest
```

The CI emulators also run the appearance, coach, privacy-monitor and recording-lifecycle scripts in `scripts/`. Run the lifecycle and reboot/force-stop scripts only on disposable CI emulators, never a user's phone. See `.github/workflows/android.yml` for their exact invocation and prerequisites.

For the desktop viewer, use Node.js 20 or newer and a local Chrome installation or compatible Chromium. Install the pinned browser test dependency separately, then run:

```sh
node scripts/test-viewer.cjs
```

See the viewer job in `.github/workflows/android.yml` for the pinned dependency version and `NODE_PATH`. Keep fixtures synthetic. Verify actual browser behavior rather than only static HTML.

For iPhone, use macOS and Xcode. The `.github/workflows/ios.yml` device-SDK compile and iPhone simulator test commands are authoritative. Do not claim real iPhone, carrier, camera, or sleep/background behavior from an unsigned simulator build.

## Release and security checks

- Android, iPhone and full-snapshot security workflows must pass on the exact release commit. The security workflow validates the Gradle wrapper, scans the tracked snapshot for secrets (redacted), checks resolved Maven advisories, and runs CodeQL with a high-severity gate. Do not add blanket exclusions, suppress actual findings, downgrade severity, or replace complete analysis with a diff scan.
- Assess failed gates from their source and test evidence. If a tool misreads metadata, correct the parser with tests; do not bypass unresolved results. Distinguish dependency advisories, actual vulnerabilities, and evidenced false positives.
- Keep versionCode, versionName, iPhone project versions, README and release metadata consistent. Follow the version and history verification in `scripts/release-metadata.py` and `.github/workflows/release.yml`. Do not mutate an existing version tag or published release asset.
- CI transfers the tested unsigned APK into the separate release signing job. The production signing material comes only from authorized encrypted repository secrets in that job, and the signed APK is checked against the previously published signing identity. Never generate a replacement key as a shortcut, expose or inspect secret values, add signing material to source/artifacts, or sign a developer build with the production key. If production signing or prior-version verification fails, stop publication.
- Preserve the release gate's exact-commit checks, immutable tags, checksum verification, and complete Android, iPhone and viewer artifact set. Confirm a successful release before telling the user it is available.

Update README, the feature map in `docs/user-guide.md`, permissions and retention guide in `docs/privacy-and-permissions.md`, relevant platform guide and any in-app Help content when behavior changes. Keep user-facing menu labels and permission boundaries consistent with the actual source. Preserve historical benchmark evidence as historical. If a release or workflow check changes, update PIPELINE. Never use the legacy local publisher as an alternative to the protected hosted release gate. Keep user instructions concrete, including permission prompts, capabilities and limits. Prefer evidence over claims of accuracy, coverage, safety or hardware compatibility.
