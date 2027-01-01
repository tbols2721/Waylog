# Waylog user guide

**Release baseline:** [2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1), 2027-01-01. Waylog is a personal location journal. Start and stop recording yourself. Features described as Android beta are separate experiments, not iPhone capabilities or certified safety tools.

## Start here

1. Install the [signed Android APK](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog.apk), or open the [iPhone project](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-iPhone.zip) and open it in Xcode on a Mac. The iPhone ZIP is source, not an installable iPhone app. See [iPhone setup](../ios/README.md).
2. On your phone, choose **Start tracking**. Allow precise location while using the app and, on Android, notifications for the stop control. Walk or drive a short familiar route. Stop when finished.
3. Select a date range with the calendar. Tap the route to see a recorded point, time and reported accuracy. Zooming changes only the view. A gap is missing evidence, not movement between the endpoints.
4. Set **Appearance** and **Measurement units**. Set **Home** if useful; check its privacy choice. Decide whether you need to retain full location history.
5. Try a local export or the [desktop viewer](../viewer/README.txt) with the [simulated route](../examples/simulated-route.json) first. Never share your real location archive as a test.

Install an Android update over your existing signed installation. Do not uninstall first; uninstalling removes local GPS history. See [privacy and permissions](privacy-and-permissions.md) before exporting or enabling any optional network feature.

## In-app instructions

In 2.3.2 source builds and later releases containing the Help increment, open **More options → Help & guide** (Android) or **Settings → Help & guide** (iPhone). Search by feature name and open an article. Android also has topic shortcuts under Data & privacy and Spatial & safety; iPhone Explore has a Help & guide entry. The guide reads a bundled offline catalog, not your history or personal files. The published 2.3.1 baseline predates this change; check the installed version. See [in-app Help details](in-app-help.md).

## Where to find each feature

| Goal | Android | iPhone | Local desktop viewer |
|---|---|---|---|
| Record a trip, inspect exact saved fixes | Main map → Start/Stop tracking, calendar, point marker | Main map → Start/Stop, calendar, point marker | Open existing files only; no phone recording |
| Set units and appearance | More options → Measurement units / Appearance | Settings → Display → Measurement units / Appearance | Independent map/display controls, not phone appearance preferences |
| Change interval or measure battery | GPS & battery; Recording profiles; Battery details | Settings → Precise GPS / Trip battery estimate | Review recorded data, not a live battery meter |
| Browse previous days or visits | More options → Day explorer; Saved places & visits | Explore → Day explorer; Checkpoints & places | Timeline, Find/calendar, Insights |
| Trips, activity, travel trends | Timeline; Explore → Travel patterns → Commutes & routines / Traffic bottlenecks | Explore → Trips / Travel patterns | Trips, Insights, Find |
| Home or private zone | More options → Saved places & visits → Home | Explore → Home / Checkpoints & places | Named places and manually defined report masks; phone zones do not import |
| Reference route or guidance | Explore → Reference route / Breadcrumbs / Ghost mode / Find my car | Explore → Offline reference route / Retrace breadcrumbs / Race a ghost / likely parked | Route replay/comparison; no navigation or live GPS |
| Explore history and terrain | Explore → Fog of War, Exploration atlas, Historical maps, ’80s mode, Elevation & 3D replay | Explore → Fog, Exploration atlas, Historical maps & events, ’80s mode, 3D terrain replay, Elevation profile | Explore → fog, first visits, years, history and time heatmap |
| Steps or health | More options → Steps & health; optional Health Connect | Settings or Explore → Steps & Health; optional HealthKit build | No health platform connection |
| Weather | More options → Weather / Explore → Weather at GPS point | Explore → Weather at this point | Not a live weather service |
| Import location history | More options → Data & privacy | Data → Import Waylog JSON | Open files |
| Export history | Main Export → Selected period / All history | Data → Export selected period / Export all history | Export selection or Save journal |
| Delete GPS data | More options → Delete history…; Data & privacy → Delete selected dates…; timeline trip | Settings → Delete selected dates… / Erase recorded history; Explore → Trips → Delete trip GPS points… | Opening new files replaces in-memory data; delete downloaded files separately |
| GitHub encrypted daily archive | Data & privacy → Daily GitHub export | Settings → Encrypted daily GitHub export | GitHub read-only import |
| Local full recovery archive, verify/restore | Data & privacy → Encrypted backups / Verify a backup / Restore encrypted backup | Not supported; daily export and JSON transfer are different from full recovery | Reads .wlg daily files, not .waylog recovery archives |
| Printable privacy-masked PDF or PNG | Export → Selected period → Trip report & map poster | Export JSON and use desktop viewer instead | Trips → Report or Explore → Trip report & map poster |
| Smart motion-based recording | More options → Smart recording → Arm | Not supported | Not supported |
| GPS diagnostics | More options → GPS health & storage; Explore → Satellite dashboard | Settings for fixed GPS target; no Android satellite dashboard | Inspect recorded gaps |
| Offline map regions | Layers → Offline streets: device-supplied Mapsforge files | Reference route has tile-free preview; no Mapsforge import | Local atlas; turn Map tiles off |
| Indoor, camera and radio experiments | More options → Spatial & safety | Not supported | Analyze user-exported files in suitable local tools; no live sensor collection |

**Accessibility:** On small displays, use **More options → Explore** if the map's Explore button is not visible. At large text sizes on Android and iPhone, use **Tracking controls** and **Map and navigation** to jump within the scrollable layout. Flight Deck is optional appearance only. See [Flight Deck](flight-deck.md).

## Understand what the phone measures

- A saved fix includes time, position and available reported accuracy, altitude, speed and bearing. Horizontal accuracy is an uncertainty estimate, not ground truth. Five seconds is a requested interval. Lost permission, GPS reception, power management and device behavior can interrupt it.
- A route joins compatible consecutive points only. Recorded time excludes known gaps and separate recording segments. It is not total elapsed travel time. Distances, walking/driving/running and parking classifications are estimates. Review an activity before relying on it.
- An observed visit means a saved point inside a named radius. Dwell counts connected in-zone intervals; one point contributes zero dwell. Overlaps may count the same interval twice. No visit does not prove absence.
- Battery forecasts use measured whole-phone drain; compare similar unplugged use before interpreting differences. See [GPS and battery](../README.md#gps-and-battery) and [historical performance evidence](../PERFORMANCE.md).
- Guidance follows recorded or imported route geometry, not streets or hazards. No safe-route, collision, emergency-navigation or attendance claims.
- Source GPS stays canonical in meters, seconds and WGS84. Display units do not change stored data or files.

## Data exchange and privacy

Use a local file destination when you do not want another service involved. Manual exports can expose precise coordinates and times; hide private zones and endpoint areas first. A cloud-backed document picker may sync a file. Recovery archives contain private history and are different from redacted sharing exports.

| Format or activity | Use |
|---|---|
| Waylog JSON | Exchange chronological GPS points between Android, iPhone and viewer. |
| GPX, KML/KMZ, point CSV | Android timestamped route history imports; GPX can also be an offline reference without timestamps (do not confuse these uses). |
| GeoJSON and mileage CSV | Android sharing/reporting outputs; mileage-only CSV is not a GPS source. |
| Google Timeline JSON | Android imports and viewer; only real timestamped positions, not inferred route summaries. |
| .wlg | Optional daily encrypted GPS files in a private GitHub repository; Android and viewer can import these files; iPhone creates encrypted days but transfers history in Waylog JSON. |
| .waylog | Android encrypted full/incremental recovery; keep full file and subsequent changes together. |
| PDF/PNG report | Masked abstract route, unencrypted. The displayed shape or photos can still reveal places. |
| Sensor JSONL / camera PLY / radio survey JSON or station PLY | Separate approved Android survey exports. Do not use them as ordinary GPS history. |

Read [route imports and undo](history-import.md), [privacy and permissions](privacy-and-permissions.md), [desktop use](../viewer/README.txt), and [offline Insights plugin](../plugins/waylog-insights/README.md). The plugin analyzes a user-selected local redacted export; it is not built-in ChatGPT access, live location sharing or a network service.

## Android Spatial & safety beta

Open **More options → Spatial & safety**. Stop GPS and smart recording before independent camera, motion, radio, sensor or cellular surveys. Each feature has its own explicit start/stop and permissions. Use only your own phone and environments/devices you have permission to survey. Read the measurement limits before starting.

| Mode | Start with | Output and limit |
|---|---|---|
| [Sensor Lab](sensor-lab.md) | Motion, 25 Hz, 30-second experiment | Encrypted own-device readings; optional plaintext JSONL export. Requested rates are not guaranteed. |
| [Camera scan](spatial-beta.md) | Supported ARCore Depth device, deliberate foreground scan | Bounded local point cloud, explicit PLY export. No automatic floor plan, camera recording or live video archive. |
| [Indoor motion](spatial-motion-beta.md) | Calibrated steps and heading | Approximate relative path and height, not indoor GPS. |
| [Radio survey](radio-survey.md) | Authorized fixed radios and measured local stations | Local observation map; qualifying hardware range estimates may be unavailable. No people tracking. |
| [Cellular Lab](cellular-lab.md) | Own phone, explicit sensitive-reading consent | Observations Android exposes, not tower coordinates or carrier-grade coverage measurement. |
| [Privacy monitor](../README.md#nearby-device-awareness-android-beta) | Short visible session or explicitly started continuous foreground mode | Anonymous aggregate observations; unavailable or silent delivery is not evidence of safety. |

The modes do not automatically share an origin or coordinate system. There is no live cross-device sharing implemented in 2.3.1, no centralized Waylog account, and no public-service or safety certification. The [design and validation plan](spatial-safety-design.md) records parked research separately from shipped capabilities.

## More detailed guides

- [Android main README and screenshots](../README.md)
- [iPhone setup and platform-specific behavior](../ios/README.md)
- [Desktop viewer local setup](../viewer/README.txt)
- [Privacy, permissions and retention](privacy-and-permissions.md)
- [Performance test history](../PERFORMANCE.md)
- [Source and map attributions](../viewer/data/SOURCES.txt)
- [Source architecture and data boundaries](architecture.md)
- [Build, CI, release and signing runbook](../PIPELINE.md)
