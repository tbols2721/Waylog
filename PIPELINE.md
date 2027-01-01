# Pipeline runbook

**Repository:** Waylog  
**Scope:** Default branch `main`. Source verified at `e0b823c10977e350067a1e8e81cbc86e342924d5` on 2027-01-01. The workflow files linked below are executable authority; this document does not change triggers or authorize releases, signing, installation, or use of real device data.

## Architecture and independent surfaces

Waylog is a local-first mobile route and sensor application. See the [source architecture map](docs/architecture.md) for exact entry points and platform boundaries. Android source and Gradle build live in the app module; iPhone source is in `ios`; the desktop viewer lives in `viewer`; the offline Insights plugin has its own tests. [README.md](README.md) and [AGENTS.md](AGENTS.md) describe current features, distribution and privacy boundaries. App route/history, home, sensor and backup records are sensitive. Use only checked-in synthetic routes and fresh disposable emulators. Actual users' trips, radio identifiers, personal addresses, credentials and backup contents do not belong in CI. Simulator behavior is not proof of real-device battery, background, location precision or sensor performance.

## Workflow graph and required contexts

| Workflow | Trigger | Jobs and runner |
|---|---|---|
| [Android CI](.github/workflows/android.yml) | main push, PR, dispatch | Four Ubuntu 24.04 jobs: unit/lint/build (20 min), storage/appearance (25 min), recording/lifecycle (35 min), browser viewer (5 min) |
| [iPhone CI](.github/workflows/ios.yml) | main push, PR, dispatch | iphone, macOS 15 (25 min); Xcode 16.4 if installed |
| [Waylog security](.github/workflows/security.yml) | main PR/push, dispatch | source (10 min), dependencies (20 min), CodeQL matrix (35 min), Ubuntu 24.04 |
| [Waylog Insights](.github/workflows/insights.yml) | PR/main push matching plugin, marketplace or workflow paths; dispatch | offline Python unit tests, Ubuntu 24.04, 5 min |
| [Waylog release](.github/workflows/release.yml) | qualifying Android, iPhone, security run completion or main manual dispatch | gate then publish; serialized, no cancel-in-progress |

Effective main rules require PR, resolved reviews and nine strict contexts: `Unit tests, lint and APKs`, `Android 15 storage, backups, exports and appearance`, `Android 15 recording, Home and Spatial lifecycle`, `Local viewer in Chrome`, `iphone`, `Secret and wrapper checks`, `Resolved dependency advisories`, `CodeQL (java-kotlin)`, `CodeQL (javascript-typescript)`. Insights is path-filtered and not one of the nine listed required checks; a docs-only change need not trigger that workflow.

## Build and test

Android CI uses Temurin Java 21 and the tracked Gradle wrapper. Unit/lint/build:
```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest lintDebug assembleDebug assembleRelease
python3 -m unittest discover -s scripts -p 'test_release*.py' -v
scripts/test-release-apk-real.sh
```
The unsigned APK and debug APK are separate 14-day artifacts (`waylog-unsigned-release`, `waylog-debug`); unit/lint reports also retained 14 days. Release-policy tests exercise actual APK handling with synthetic signing fixtures, not the production signing key. Never install the unsigned or debug build over a production app.

Two Android 15/default x86_64 AOSP emulator jobs validate different paths: instrumentation, storage, backups, exports, appearance and coach tests; and debug app/test APK probes for start/sleep/reboot/force-stop, smart trips, Home export and spatial/monitor lifecycle. `scripts/test-appearance-android.py`, `scripts/test-coach-android.py`, `scripts/test-recording-lifecycle.py` and `scripts/test-privacy-monitor-android.py` are part of these workflows. The monitor reboot case intentionally runs inside CI's disposable emulator only. Inspect the exact workflow for ordering, emulator options and report checks.

The viewer test uses temporary Playwright Core 1.56.1 (installation without lifecycle scripts) and `scripts/test-viewer.cjs` in local Chrome with synthetic route data. It checks imports, filters, replay, private archive access and synthetic report/poster evidence (14 days). The iPhone job compiles the unsigned optional HealthKit device SDK configuration, runs simulator tests, launches with a synthetic route and records light/dark appearance results and test bundle for seven days. It is not a signed IPA or a physical iPhone test. Use the simulator and SDK commands from the linked iOS workflow; never run its container mutation against a user's device.

Insights offline unit test:
```sh
python3 -m unittest discover -s plugins/waylog-insights/tests -v
```

## Security and supply chain

All external Actions in the listed workflows are SHA-pinned. Checkout uses `persist-credentials: false`; normal jobs use read-only contents. The source scanner downloads Gitleaks 8.30.1 securely, verifies its fixed archive SHA-256, examines the exact tracked Git snapshot with full redaction and no inline allow suppression; wrapper validation verifies trusted Gradle wrapper JARs. Dependencies resolve production and test Maven coordinates with `.github/ci/maven-inventory.gradle`; decision tests run under Python before `.github/ci/check-advisories.py` evaluates GitHub advisories using the scoped built-in `github.token`. This does not independently audit every system component.

Both CodeQL languages run against whole-snapshot source with diff-informed filtering off; Java/Kotlin uses unsigned debug build, JavaScript/TypeScript no-build mode. Local SARIF is evaluated by `.github/ci/check-sarif.py` and not uploaded along with databases. The gate fails high-severity security results. Keep source scope, severity behavior and malformed-result handling intact.

## Exact release gate and artifacts

Workflow-run completion qualifies only for a successful push run of the same repository's main, not a PR, fork or arbitrary branch. Manual dispatch is restricted by the gate to main. Gate checkout selects the triggering SHA; it confirms current main, exact completed successful Android, iPhone and security push workflows and verifies job inventories with `scripts/verify-ci-jobs.py`. It uses the latest published predecessor and `scripts/release-metadata.py` to require newer version metadata. Existing/unverifiable tags refuse publication; unchanged version or superseded commit skips. A docs-only main change with unchanged version cannot publish a new release. For each version, update the canonical bundled changelog and regenerate the repository and desktop notes. Android CI checks exact version parity and generated bytes; publication renders the exact current record to a notes file rather than relying on PR titles. See [changelog maintenance](docs/changelog.md).

Only publish uses contents write and actions read, environment `waylog-release`. It downloads the unsigned candidate from the exact Android test run and prior `Waylog.apk`. `scripts/verify-release-apk.sh` checks predecessor compatibility, version/code and unsigned/signed state. The same production signing key signs the candidate, then the script revalidates compatibility. No rebuild substitutes for the tested APK. The desktop archive comes from the tested commit's viewer tree; iPhone source ZIP includes selected source/viewer data/examples. The iPhone ZIP is source, not an installable signed iOS app.

| Public artifact | Companion digest |
|---|---|
| Waylog.apk | Waylog.apk.sha256 |
| Waylog-viewer.zip | Waylog-viewer.zip.sha256 |
| Waylog-iPhone.zip | Waylog-iPhone.zip.sha256 |

Before release creation, check exact current main and unchanged predecessor again. Generate the exact checked-out version's notes file, then create a new tag/draft release with six assets, verify draft asset count and current main, then mark that version public/latest. A failure leaves no finalized partial release; do not overwrite existing tags/assets. This workflow does not deploy to Google Play, Apple App Store or a hosted desktop installation. Consumers should verify the published checksums and signer lineage before upgrade. Preserve data and existing app; no uninstallation to test a release.

## Published baseline and legacy script

[Waylog 2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1) is the exact baseline release: tag points to the source commit above; the release lists all six expected assets, published 2027-01-01 at 16:42 UTC. Recorded successful main push runs: [Android](https://github.com/tbols2721/Waylog/actions/runs/53165383395), [iPhone](https://github.com/tbols2721/Waylog/actions/runs/53165383228) and [security](https://github.com/tbols2721/Waylog/actions/runs/53165383234). This is published-release evidence, not a new release of subsequent documentation or proof of physical-device behavior.

The existing `scripts/publish-release.sh` is legacy. Do not execute it for normal releases: it rebuilds locally and currently checks Android and iPhone runs without the hosted security, exact run/job and tested-artifact gate. Use the protected hosted workflow. A legacy fallback requires a separately reviewed equivalent security/release design, not a bypass.

## Secrets management

Actual names referenced by the publish step (names only):
- `WAYLOG_RELEASE_KEYSTORE_B64`: encoded production PKCS#12 signing keystore.
- `WAYLOG_RELEASE_PASSWORD`: signing store/key password.

Signing runs in `waylog-release` with restricted temporary key permissions, a cleanup trap and environment-based passwords; secrets are unset after use. No key bytes or passwords may appear in files, issue text, logs, command output or artifacts. Keep environment approval and access restricted; do not make secrets available to PR CI or ordinary dependency checks. `github.token` is GitHub's built-in scoped workflow token, not a personal access token. Gitleaks cannot prove absence of every sensitive record. Physical device behavior, continuous capture reliability, battery, real backups, real sensor privacy and store distribution remain separate acceptance tasks.

## Operational verification and recovery

- Create an isolated branch and inspect the exact diff. Review current workflows, pins, version source, package identity and permissions; test with synthetic fixtures only. Update this runbook when a workflow or required context changes.
- Confirm all required PR checks completed successfully on the exact candidate SHA. Resolve findings instead of disabling gates or suppressing results. Merge normally through branch protection; verify exact new main SHA, post-main checks and whether release jobs correctly skipped or completed. Never dispatch a release to validate a docs-only change.
- Treat a failed or superseded publication as a stopped pipeline, not a partial success. Inspect a draft without exposing keys or data; do not delete existing signed apps, move tags, overwrite previously published assets or reuse a failed number without reviewing release policy. If a regression requires a new release, preserve predecessor signer and data compatibility, use a new monotonic version where required, and verify upgrade/rollback implications. A Git revert does not revert an installed app or its data.
- On a credible secret exposure, restrict access and coordinate revocation/rotation with the owner. Android signing-lineage recovery is particularly sensitive: do not replace a signing key merely to get a build passing. Do not print values, commit signing files or use personal traces in diagnostics.

Primary GitHub references: [Actions workflow syntax](https://docs.github.com/en/actions/writing-workflows/workflow-syntax-for-github-actions), [security hardening](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions), [rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/about-rulesets). Android signing: [Android app signing](https://developer.android.com/studio/publish/app-signing). Repository-specific claims are sourced from the workflow and operational documentation linked above.
