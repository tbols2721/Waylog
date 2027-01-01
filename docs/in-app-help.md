# Help inside Waylog

Open **More options → Help & guide** on Android or **Settings → Help & guide** on iPhone. Type one or more words in Search help, then select a topic. Each article gives its actual menu path, steps and important limits. Back returns to the guide and preserves the search; Close on Android dismisses the sheet. Android has topic shortcuts in **Data & privacy** and **Spatial & safety**. iPhone also has one in **Explore**.

The guide itself works offline. It does not read recorded routes, health measurements, radio observations, files, passwords or account information. Searching does not access the internet, save a search history or start recording. The guide does not replace the phone's permission controls. Other Waylog features such as live map imagery and explicit weather requests may use the network; instructions call out important limits. The search is plain word matching, not a remote assistant.

## Canonical inventory and packaging

`ios/Waylog/Help/help-guide.json` is the single source for Android and iPhone. Schema 1 contains 29 articles (25 Android, 14 iPhone, 10 shared). Each has a stable ID, group, title, applicable platforms, actual screen path, short numbered steps, limits and search keywords. There are no HTML, executable scripts, or external links. The Android Gradle asset path includes only the Help directory; Xcode copies the same JSON into the iPhone app's resource bundle. The iPhone source release includes the complete ios directory, including this resource. Both readers reject missing, oversized, malformed-schema or duplicate-ID catalog files, and otherwise filter by platform before display. No data format, permissions or existing preference keys change.

Start with the current source controls, not an old README screenshot. The Android menu and privacy controls live in `MainActivity.java`, `DataPanel.java`, and `FieldPanel.java`; iPhone equivalents are `Settings.swift`, `Explore.swift`, and `WaylogApp.swift`. Details are in the repository's feature documents and platform README. Verify every new menu path on the relevant platform. Keep unavailable features unlisted rather than presenting future plans as shipped. For any platform-specific difference, write separate entries or explicitly identify the differing paths.

## Author and test checklist

1. Change the canonical inventory, and update the corresponding repository feature document. Give each article a unique stable ID, exact menu labels, concrete steps, and limitations. Use one search keyword for each likely user term. Do not add links to or query external services.
2. Run `python3 scripts/test-help-guide.py -v`. This checks fixed source path, size, schema, IDs, packaging references, counts and platform exclusions on any Python 3 host. Update intentional count assertions when adding an article.
3. Run normal Android unit/lint/build and connected tests on a fresh disposable emulator. `HelpGuideDeviceTest` reads the packaged asset, enters through the actual More options menu, searches for Sensor Lab, opens the article, checks its location, navigates Back and verifies the original search and stopped recording state. It repeats the flow at 200% system text only on an emulator, restoring the previous setting. Cached maps are used during the flow.
4. Run the normal iPhone SDK build and simulator suite. `testBundledHelpSearchIsPlatformSpecific` and `testHelpSearchAndBackWithoutTracking` check the actual bundled catalog and Settings entry, searching, opening the privacy topic, preserving query on Back and returning to the stopped map under the accessibility-size font launch argument.
5. Review actual native screenshots, keyboard/focus and scrolling at small screens, both appearance modes, and device accessibility tools before claiming accessibility conformance. Tests on emulators or simulators are not a physical-device or real VoiceOver/TalkBack validation.

This source increment requires the usual protected exact-source CI, native and release validation. Do not infer a new signed release from a local source test.
