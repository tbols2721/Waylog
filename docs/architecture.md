# Source map and data architecture

Baseline [Waylog 2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1), exact source e0b823c10977e350067a1e8e81cbc86e342924d5. This is the current engineering map, not a new feature specification. See [user guide](user-guide.md), [privacy and permissions](privacy-and-permissions.md), and [pipeline runbook](../PIPELINE.md) for product and release behavior.

## Android

Application ID `app.waylog.tracker`, min SDK26, target SDK36, source target version 2.3.2 (code13; previous verified release 2.3.1/code12); debug builds use a distinct application ID. The [Gradle app module](../app/build.gradle) declares dependencies, build settings and version. The [manifest](../app/src/main/AndroidManifest.xml) declares app components and optional permissions.

| Surface | Source in app/src/main/java/app/waylog/tracker/ |
|---|---|
| UI navigation, map, appearance and display units | MainActivity.java, TrackerView.java, Ui.java, Appearance.java, FlightDeckPalette.java, Units.java |
| Recording service, resume, adaptive/smart modes | TrackingService.java, BootReceiver.java, Sampling.java, SmartGate.java, RecordingProfiles.java |
| Route database, grouping and history | TrackStore.java, Track.java, Journey.java, DayHistory.java, DayExplorer.java, HistoryEdit.java, Journal.java |
| Shared files and guarded data operations | Exchange.java, DataPanel.java, ExternalImport.java, HistoryPanel.java, TimelineImport.java, TimelineJsonBudget.java, Guard.java |
| Backup and daily export | ArchiveJob.java, HistoryArchive.java, GithubExport.java, DailyCipher.java, DailyExport.java, Prefs.java |
| Map and guidance | Explore.java, FieldPanel.java, ReferencePanel.java, ReferenceRoute.java, SafeReferenceGpx.java, OfflineMap.java, RegionLibrary.java, RegionTileProvider.java, CloseupTiles.java, RouteOverlay.java, Replay.java, SatellitePanel.java, TerrainPanel.java |
| Movement estimates, mileage, power and fitness | ActivityEstimate.java, MileageInbox.java, PowerPanel.java, PowerLog.java, BatteryEstimate.java, BatteryBaseline.java, Health.java, Fitness.java, HealthRead.java, BleFitness.java |
| Explicit lab sessions | SensorLabActivity.java, SensorLabCapture.java, SensorLabStore.java, SensorArchive.java, CellularLabActivity.java, CellularCapture.java, CellularStore.java, RadioSurveyActivity.java, RadioSurvey.java, MotionSurveyActivity.java, MotionSurvey.java, SpatialActivity.java, SpatialScanner.java |
| Optional nearby observations | PrivacyMonitorActivity.java, PrivacyMonitorService.java, PassiveNearbyMonitor.java, NearbyObservations.java, PrivacyMonitorReports.java |

Ordinary route recording requests fresh fixes and persists accepted points to the local database. Private-zone checks precede storage. Explicit import merges and destructive operations use bounded parsers, transactional confirmation and scoped deletion. Segmented recording, privacy breaks and implausible/missing intervals remain discontinuities in analysis and exports. The UI may simplify drawn tracks; data totals must not silently use that simplified view.

Sensor capture is not another route-recording service. Each Android lab has its own consent, availability, foreground lifecycle, storage limits and explicit export path. The optional monitor has its own visible foreground service and aggregate-only saved report boundary. Keep these surfaces separate from the main GPS database, private recovery archives and route-sharing files.

## iPhone

[Sources](../ios/Waylog/) use SwiftUI, Core Location and native MapKit; iOS 17 minimum. Source target marketing version 2.3.2, build5 (previous verified 2.3.1/build4) in the [Xcode project](../ios/Waylog.xcodeproj/project.pbxproj). Location route rows are stored in local SQLite. Device-only Keychain entries protect selected sensitive settings and credentials. Optional HealthKit requires a dedicated capability/build flag described in [iPhone setup](../ios/README.md).

| Surface | Source |
|---|---|
| Main map, range, recording controls, data dialog and appearance | WaylogApp.swift |
| Location lifecycle and private zone decisions | Recorder.swift |
| Local route storage, settings, Home and model helpers | Models.swift |
| Explore, visits, places, history and local deletion | Explore.swift, DayExplorer.swift, Analysis.swift, Settings.swift |
| Optional encrypted daily GitHub archive | PrivateArchive.swift |
| Offline local reference route | ReferenceRoutes.swift |
| Permission declarations | Info.plist, Health.entitlements |

Android and iPhone share the route exchange format and privacy expectations, not identical UI features or persistence implementations. Desktop source data and the synthetic example are shared. No iOS equivalent of the Android Spatial & safety modes, Android full recovery archive or Mapsforge region import exists in the baseline.

## Local desktop viewer and offline plugin

[viewer](../viewer/) contains a local HTML/JavaScript app and bundled atlas data. `Waylog.py` serves only allowed bundled viewer assets over the loopback interface; direct HTML can work offline. The viewer processes selected files in browser memory, optionally requests street map tiles, and optionally reads a user-selected private GitHub archive using a read-only credential. It does not act as a Waylog hosted server. Read [viewer setup](../viewer/README.txt) and [data licenses](../viewer/data/SOURCES.txt).

[Waylog Insights](../plugins/waylog-insights/README.md) is a separate offline Python redaction/report workflow for explicitly selected exports. It does not collect from the app, install itself into a user account or run as a live MCP service. Only reviewed redacted aggregate data is intended for sharing.

## Data boundary and tests

| Boundary | Verification surface |
|---|---|
| GPS storage, imported points, privacy breaks, restore | Android unit, instrumentation and lifecycle checks; iPhone unit and native UI tests |
| Exact route format, privacy redaction, report/poster | Synthetic route fixture, Android exchange checks, browser viewer checks, iPhone exchange tests |
| Sensor lifecycle, raw record/archive bounds | Android tests and isolated emulator flows; physical sensor precision remains unverified |
| Appearance and large text | Native emulator and iPhone simulator tests; host contrast checks |
| Dependency/advisory and full source scanning | Dedicated security workflow |
| Signed Android update and distribution | Exact main CI artifacts, previous signing identity checks and immutable version workflow |

Use the exact commands and workflows in [PIPELINE](../PIPELINE.md) and [AGENTS](../AGENTS.md). Do not run lifecycle/reboot scripts on a personal phone, put user data in test fixtures, infer release readiness from a debug build, or bypass release checks. Published 2.3.1 has native hosted evidence; physical phone, carrier, sensor and store acceptance remain separate tasks.
