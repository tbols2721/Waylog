# Versioned change notes

The canonical file is [ios/Waylog/Help/changelog.json](../ios/Waylog/Help/changelog.json). Android and iPhone bundle the same file; each displays only entries applicable to that platform. The viewer's static [What's new](../viewer/whats-new.html) page is generated from the same records and opens locally in a separate tab, without accessing route files or starting any network request. The repository [CHANGELOG.md](../CHANGELOG.md) shows all platform scopes.

The records begin with the verified historical [2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1) and [2.3.2](https://github.com/tbols2721/Waylog/releases/tag/v2.3.2) releases. This is a curated history, not a complete reconstruction of every old change. Entry dates are change-record dates, not promised publication dates. GitHub records the actual public release time.

## Prepare a version

1. Add the new version and date at the top of the JSON, with clear, user-visible changes. Choose the exact affected platform(s): android, ios, viewer. Use Added, Improved, Fixed, Security, Changed or Removed. Include meaningful limitations; do not include private details, credentials, unverified features or speculative benefits.
2. Update synchronized Android versionName/versionCode and all iPhone MARKETING_VERSION/CURRENT_PROJECT_VERSION entries under the existing release rules.
3. Run `python3 -B scripts/changelog.py --render` and commit the generated CHANGELOG.md and viewer/whats-new.html alongside the canonical file. Do not hand-edit generated notes.
4. Run `python3 -B scripts/changelog.py --check` and the normal tests. The validator enforces schema, size, dates, unique descending versions, platform scope, plain bounded content, exact current version and byte-identical generated files. The hosted release uses the exact checked-out version's Markdown via `--release-notes VERSION`; the publisher's existing APK identity, exact CI, predecessor, signing, tag and asset gates remain unchanged.
5. Verify actual Android and iPhone entry paths, large text, Back and no tracking start, and the viewer local launch. Native simulator and emulator checks are not physical-device or store validation.

Android: **More options → What's new**. iPhone: **Settings → What's new**. Desktop viewer: **What's new**, next to the file controls. The native views load only a bounded, fixed bundle asset, require its current version to match the installed build, and do not import notes or contact GitHub. The local viewer server allows only the exact fixed new HTML path, with the existing local Host and security headers. A new version only becomes a released version when the usual protected publication workflow actually succeeds. Do not modify old tags or signed assets.
