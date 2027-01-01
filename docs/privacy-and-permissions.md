# Privacy, permissions and data handling

Waylog version 2.3.1 is local-first. It has no Waylog account, analytics or tracking server. It is not a guarantee of anonymity: phone backups, another service, an exported file, a compromised device, or a viewed online map can expose location. Android, iOS, and the desktop viewer differ. Make permissions and destinations an explicit choice.

## Permission decisions

Grant only the permissions for features you want. The manifest declares capabilities required for optional features; that does not mean all are used on launch. Precise location and user-started recording are the main route feature. Optional features should not force permission to collect unrelated readings.

| Permission / capability | Android purpose and limits | iPhone purpose and limits |
|---|---|---|
| Precise location | Route recording, position display, fresh fixes for authorized zone checks; radio/cellular OS APIs also require location permission. | When In Use with precise access for explicit recording. Background location indicator accompanies continued use. Loss of authorization interrupts tracking. |
| Background location and restart | Only enable background location for optional Resume after restart; subject to Android restrictions. Manual tracking uses visible foreground service. | Background location mode for an already started recording; no guarantee of delivery, reboot restart or forced-quit recovery. |
| Notifications | Visible recording/monitor stop actions, optional reminders and progress. Continuous privacy monitor requires notifications. | Optional arrival/departure reminders; avoid sensitive place names on lock-screen notifications. |
| Physical activity / step sensors | Optional phone step count and selected fitness features; sensor availability varies. | Optional Motion & Fitness pedometer. |
| Health data | Explicit selected Health Connect read permissions; no background read or health writes. Supported Android versions/hardware only. | Optional HealthKit build with explicit read permission; no writes. Standard source/simulator builds are not automatically HealthKit-enabled. |
| Camera | Only Android Camera scan beta, when explicitly started; optional supported ARCore Depth hardware. Stop on background. | No Waylog camera scan in current implementation. |
| Nearby devices, Bluetooth and Wi-Fi | Optional BLE fitness, authorized fixed-radio survey, aggregate privacy monitor; OS may require location and Nearby permissions. | No Waylog equivalent of Android radio or cellular lab in current implementation. |
| Biometrics/device credentials | Optional App lock; does not stop active tracking or scheduled archive tasks. | Android app lock is not an iPhone feature in current implementation. |
| Internet/network access | Selected map provider, explicit weather and terrain requests, optional GitHub export. No ordinary GPS upload. | Apple Maps imagery, explicit weather, optional GitHub export. |
| File picker | User-selected import or export destination. Android backup folder is explicitly selected. | Import or export selected GPS files. |

The [Android manifest](../app/src/main/AndroidManifest.xml) and [iPhone privacy declarations](../ios/Waylog/Info.plist) are the executable source of capability declarations. Android reference: [location foreground services](https://developer.android.com/develop/background-work/services/fgs/service-types#location), [background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), [Health Connect](https://developer.android.com/health-and-fitness/health-connect/get-started). Platform prompts differ by OS release and device.

## Home, private zones and sharing

1. Android: **More options → Saved places & visits**. iPhone: **Explore → Home** or **Checkpoints & places**.
2. Create a named radius from a selected fix or chosen location. The optional Home definition can be entered manually or set from a fix. It is not an automatic geocoder and stays on the device.
3. Choose **Hide on export** for private export filtering (Home default), or **Do not record** to discard new in-zone GPS fixes before history storage. Raw location checks still happen so recording can resume outside. Signal gaps or missed fixes can prevent a crossing from being detected.
4. Android: **Data & privacy → Sharing privacy** additionally masks recording-session endpoints. Report/poster preview uses a minimum mask; inspect it before saving.
5. Prior saved locations and exports do not vanish when a zone changes. Backup archives intentionally contain private history. Nearby routes and times can still suggest a location.

The phone-only Home definition is not included in routine shared exports or transferable backups. Android disables platform app backup; iPhone keeps Home in a device-only Keychain item. Other private history may be in explicitly selected recovery archives. Desktop does not automatically receive the phone's zones; apply masks before sharing a file or route poster.

## What stays and where

| Data | Treatment and controls |
|---|---|
| Ordinary GPS | Private app database, not a separately encrypted export archive by default. Android has explicit optional retention (off by default) and confirmed delete all/date/trip. iPhone supports confirmed erase or selected dates/trip and marks its local SQLite file excluded from device backup; this is not a guarantee that every OS backup path or external copy is absent. |
| Android trip journal and mileage | Local edits, reduced photos and optional categories; exported/shared formats differ. Full recovery archive includes journal material. GPS deletion may remove only orphaned metadata connected to removed fixes. |
| Local phone steps / health | Separate from route exports, recovery archive and GitHub daily exports. Use local fitness controls to erase Android step counts. Provider health records are not modified by Waylog. |
| Android full/incremental backup | User-selected encrypted .waylog archives, Tink streaming AES-GCM with passphrase-derived key. Restore/verify in Android only. Stored backup credentials protected by platform keystore. Keep passphrase separately. |
| GitHub daily backup | Explicit private repo and repo-scoped read/write Contents token; encrypted .wlg on phone with AES-256-GCM and PBKDF2-HMAC-SHA256, 600,000 iterations. Dates, sizes and repository activity visible. Disable and revoke token when finished; files already uploaded remain. |
| Android Sensor Lab | Separate bounded, app-private encrypted sessions. Explicit export is plaintext JSONL. Stop or leave screen; saved sessions can be individually deleted. |
| Android Cellular Lab | Separate bounded encrypted sessions, private no-backup storage; cell identifiers/times can disclose approximate location. Explicit plaintext export and delete; no assumed tower location. |
| Android Camera, motion, radio | Separate explicit experiments; see each guide for transient data and optional file-export limits. No automatic storage of camera originals or routine transfer to GPS history. |
| Android Privacy monitor | Ephemeral anonymous keyed observations, rotating/clearing windows. Explicit aggregate local report may be saved as app-private plaintext JSON (not separately encrypted); no device IDs/GPS, no routine backups. Stop or Clear erases ephemeral observations. |
| Reference route | Optional protected local file kept separate from recorded history; Remove saved reference to erase it. |
| Desktop | Imported files and edits in browser memory. Save journal/Export selection create unencrypted local downloads. Closing tab loses unsaved edits. Delete saved downloads separately. |
| Weather | After explicit request, rounded coordinates and UTC date go to Open-Meteo. Private-zone restrictions apply; Android Cached maps only disables weather requests. No routine background weather upload. |

Read detailed mode-specific guides in [the user guide](user-guide.md). Ordinary Android route history, platform private app storage and separate authenticated encrypted archives are distinct protections; do not describe every local database as individually encrypted by Waylog.

## Network choices

- Online map tiles reveal viewed tile coordinates and IP address to a provider. Android **Cached maps only** or offline Mapsforge regions avoid online tiles; desktop **Map tiles** off and direct offline HTML prevent online tile loads. iPhone uses native Apple Maps; no promise that normal MapKit imagery is fully offline. A tile-free reference sketch works independently.
- Weather requires explicit request. Do not request it from a private location; review the [Open-Meteo terms](https://open-meteo.com/en/terms).
- Android optional elevation terrain load requests the viewed area from AWS Mapzen. Offline elevation uses saved GPS elevation instead.
- Camera scan uses Google Play Services for AR on supported Android devices; Google independently discloses service usage data in its [ARCore data safety disclosure](https://developers.google.com/ar/develop/play-safety-label). Waylog does not upload camera originals.
- Optional daily encrypted GitHub export has no personal tracking server. A third-party service still holds encrypted files and visible metadata. Use a private destination, separate read-only viewer token, and local decryption. Never paste a token or passphrase into chat or source.

## Delete, restore, or change phones

Stop tracking before destructive operations. Preview date/trip counts; do not confirm if the scope is wrong. Deleting current history does not remove previously exported files, Git history or archives. Remove them at their chosen destination separately. Retention can delete older data before any backup succeeds; enable it only after deciding what you need to keep. Keep full archive plus incremental changes; loss of passphrase prevents recovery.

Install a newer signed Android APK over your existing copy; uninstalling removes local history. For iPhone, the source build or a separately signed installation is not a general migration promise. Export before changing devices, and verify the imported result. No cross-device continuous sharing is available in this release.

## Safety and security claims

Waylog provides estimates and bounded evidence, not safety certification. Nearby signal sightings or no observations do not prove tracking or absence of tracking. Prefer verified platform safety features such as [Android Unknown Tracker Alerts](https://support.google.com/android/answer/13658562); do not rely on the beta for an emergency. Review the [Spatial & safety limits](spatial-safety-design.md).

Source CI, dependency checks and CodeQL inspect software for selected classes of issues. They do not prove absence of vulnerabilities or validate real hardware, carrier behavior, positioning accuracy, battery life, store compliance or safety. The [pipeline runbook](../PIPELINE.md) records exact release gates and signing boundaries. Report suspected security issues without publishing real GPS, keys or personal sensor logs.
