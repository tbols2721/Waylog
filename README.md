# Waylog

[**Download Waylog.apk**](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog.apk) · [**Download desktop viewer**](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-viewer.zip) · [Releases](https://github.com/tbols2721/Waylog/releases/latest) · [Android CI](https://github.com/tbols2721/Waylog/actions/workflows/android.yml)

Waylog records your personal GPS history on Android 8.0 or later. Review trips on your phone or in a local desktop browser. Recording and manual exports work without an account or map API key.

<p>
  <img src="examples/route.png" alt="Route overview with distance, duration and number of GPS points" width="260">
  <img src="examples/point-details.png" alt="Time, coordinates and accuracy for one selected point on the route" width="260">
</p>

The screenshots and [sample JSON file](examples/simulated-route.json) use simulated points.

## Install on your phone

1. In GitHub, open **[Releases](https://github.com/tbols2721/Waylog/releases/latest)** and select **Waylog.apk** under **Assets**. The download link at the top goes straight to the APK. If the GitHub app cannot open the download, open the same link in your browser.
2. Open **Waylog.apk** in Downloads. If Android prompts you, allow installation from that source. You can turn this permission off after installation.
3. To update Waylog later, install the newer release over your current copy. Uninstalling first deletes your saved tracks.

## Record a trip

1. Turn on the phone's location setting. Open Waylog and tap **Start tracking**. Choose **Precise** and **While using the app** if Android offers those options. Allow notifications for an easy way to stop.
2. Once you have a GPS signal, leave the app or lock the screen. Waylog requests a point every five seconds, including when stationary. Recording continues through a [location foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#location). The visible tracking notification provides a stop control.
3. Tap **Stop tracking** in Waylog or expand its notification and tap **Stop tracking**. Opening the app, viewing history and exporting do not stop an active recording.

### GPS and battery

Tap **GPS · 5 s** to select 1, 5, 10, 15, 30, 60, 120 or 300 seconds. The default is five seconds. Changing the interval while tracking starts a new segment immediately. Battery saver keeps your usual interval and requests at most one fix a minute until you switch it off. Selecting a specific interval also turns off the app's saver.

One second requests up to 3,600 fixes per hour and usually uses the most power. Five seconds requests 720, one minute requests 60 and five minutes requests 12. These counts describe requests. Actual fixes depend on GPS reception and [Android location and power management](https://developer.android.com/develop/sensors-and-location/location/battery).

- **GPS & battery** shows charge, charging and system saver status, session length, fixes and last fix age. Reopen the panel to refresh.
- Each interval has an expected cost and its own observed history for the whole phone while tracking unplugged. Waylog displays percentage points per hour after at least 30 minutes and a two-point drop for that interval. After two settings qualify, it highlights the highest observed rate. A remaining-hours estimate assumes unchanged conditions.
- Compare similar routes and screen use. Other apps, poor signal and screen brightness affect these measurements. They cannot isolate the GPS chip's consumption. Reset measurements without deleting tracks.

**More options → Resume after restart** is optional. On Android 10 and later, grant background location access in Android Settings, return and enable the switch. Waylog attempts to resume an active recording after a restart if GPS is enabled. [Android startup restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) may delay or prevent this. Start again manually after a force stop or a permission change.

## Explore your history

- Use the calendar button on the map. Choose **Today**, **Last hour**, **Yesterday**, **Last 7 days**, **All time** or **Custom range**. The last seven days include today. Choose dates and times down to the minute. The final minute is included.
- Tap a route line or marker. The highlighted point shows the nearest displayed GPS fix, with the time, date, coordinates and reported accuracy. Use the arrows to step through points when paths overlap. Tap the × or a clear part of the map to return to the summary.
- Drag or pinch the map. The framed route button fits the history in view. The target button centers on the last point and follows new points in the current period. Dragging stops automatic following.
- Times on screen use the phone's current time zone. The export also retains the local UTC offset at recording time. The line, distance and tracked duration skip changes of session, privacy breaks and gaps longer than 30 seconds or 2.5 sampling intervals, whichever is greater. Distance is a GPS estimate and can include drift.
- A map containing more than 60,000 points may be simplified. Choose a shorter period to inspect more detail. The totals use the full saved data. Exports use all eligible points.

- **Timeline** shows trips and stops in the selected period. Stop detection looks for at least three minutes within 60 m. Stationary, walking, cycling and driving labels are estimates based on average speed. Select a trip to see times, save the start, tag it Business or Personal, or see its route.
- **Replay** plays the selected period. Drag the slider, pause, or tap the speed control to cycle through 1×, 5×, 10×, 30×, 60× and 300×.
- **Insights** includes latest, average and peak speeds, mileage reports and calendar totals for today, this week starting Monday, this month and this year. Tap a total to see the route. Displayed speeds may be estimated from positions when a GPS reading is missing or zero despite significant movement.
- **Layers** offers streets, monochrome, satellite imagery, speed coloring and a heatmap weighted by time spent in each area. **Cached maps only** stops requests for new imagery.
- Long-press the map or choose **More options → Saved places & visits**. Enter coordinates and a radius, search all visits, or save a named place for later.

## Privacy and backups

**Private zones** are circles around saved places. For example, save Home with a radius of 200 m and select **Private zone**. The phone retains points inside that circle. Manual exports and GitHub uploads omit them and mark a break in the route. People may still infer a location from nearby points, times or patterns. Adding a zone does not change old files or Git history. Private zones do not hide areas from map tile providers.

Under **More options → Data & privacy** you can enable these options independently.

- **App lock** uses Android biometrics or your device credential when returning to the app. This protects the interface. Active tracking and scheduled tasks continue.
- **Encrypted backups** saves a full copy of every GPS point, including private zones, to a folder you choose. It runs immediately and then daily when Android permits. Use a strong passphrase of at least 12 characters and keep a separate copy of it. Files are encrypted with Tink streaming AES-GCM and a passphrase-derived key. The device protects the stored passphrase and GitHub token with [Android Keystore](https://developer.android.com/privacy-and-security/keystore). Backups accumulate in the destination folder. Manage storage there.
- **Restore encrypted backup** opens a .waylog file. **Import Waylog JSON** merges an Android or desktop JSON export, skipping duplicate points. Stop recording before importing. These operations restore GPS history. Place definitions, mileage tags and settings stay on the original device.

## Optional daily GitHub exports

1. Create a separate **private** repository in GitHub. Restrict access to people you trust with location history.
2. Create a [fine-grained personal access token](https://github.com/settings/personal-access-tokens/new) scoped to **only that private repository**, with **Contents → Read and write** for the [GitHub Contents API](https://docs.github.com/en/rest/repos/contents#create-or-update-file-contents). Keep the token off public repositories and out of chat.
3. On your phone, choose **More options → Data & privacy → Daily GitHub export**. Enter the owner/repository and token, then tap **Verify and enable**. The app checks repository privacy, name and ID before each upload.
4. The first file covers the calendar day you enable the feature. The time zone is fixed at setup to avoid overlaps when traveling. After midnight the next eligible Android job writes `waylog/<unique-folder>/YYYY-MM-DD.json`. Empty days and private points are skipped. Files contain ordinary readable JSON. Keep the repository private.
5. The job checks roughly every six hours when connected and processes up to seven missed days per run. Android can delay jobs. Check the status or use **Check missed days**. The app will retry a failed upload and check the saved file if a reply was lost. **Turn off** clears credentials from Waylog. Revoke the token on GitHub when finished. Turning it back on starts a new folder from that day.

## Local web interface

[Download the desktop viewer](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-viewer.zip) and extract it. The launcher needs Python 3.9 or newer. On Windows use **Waylog.bat**. On macOS or Linux run `python3 Waylog.py` in the extracted folder. Your browser will open a local address on 127.0.0.1. The launcher serves only the viewer. Press Ctrl+C in the terminal to stop it. For an offline route view without Python, open **Waylog.html** directly.

Choose **Open JSON** to open one or more exports at once. The browser replaces the sample, sorts points and skips duplicates. Use local date and time filters, select a point, replay the route, review **Trips** and **Insights**, or **Export selection** as JSON, CSV or a trip summary.

To load daily archives, click **GitHub** and use a separate, fine-grained **read-only Contents** token scoped to your private repository. Select dates by archive filename. The viewer reads the files directly from GitHub and discards the token after that import. Large archives can be loaded a few days at a time. Local processing requires no public website. Turn off **Map tiles** before loading a route to avoid sending its map areas to OpenStreetMap.

## Manual exports

Tap **Export** and choose **Selected period** or **All history**, choose Waylog JSON, GPX, CSV, GeoJSON or a mileage report, then select a destination in Android's file picker. The mileage report uses the trip's starting point to look up a tag. Filtering away the start can leave a trip unclassified. Keep Waylog open until it confirms a large export. A file captures points saved up through the start of the export. Recording can continue. Export again to include later points.

[Sample JSON with a simulated route](examples/simulated-route.json) shows a complete export with added whitespace for readability. The UTF-8 document includes a range, the requested interval, a chronological `points` array and a `pointCount`. Range bounds are UTC, inclusive at the start and exclusive at the end. A null bound is open.

| Point fields | Meaning |
| --- | --- |
| `id`, `sessionId` | Local row ID and recording session start in epoch milliseconds |
| `timestampMs`, `timestampUtc`, `timestampLocal` | Fix time in Unix milliseconds and ISO 8601 UTC and local time |
| `latitude`, `longitude` | WGS84 decimal degrees |
| `accuracyMeters`, `altitudeMeters` | Reported horizontal accuracy and GPS altitude |
| `speedMetersPerSecond`, `bearingDegrees` | Reported speed and direction of travel |
| `intervalSeconds`, `segmentStart`, `breakBefore` | Requested sampling interval and line breaks for this point, added in 1.3 |

The top-level requested interval describes the first recorded interval in the window. Use the per-point value for changes. Optional measurements are null when unavailable. Files contain unencrypted, precise location data. Store or share them with care.

The SQLite history stays in private app storage. Waylog has no tracking server or analytics. Recording, drawing the track and saving to a local file work offline. New street map imagery needs internet. When you view the map, [OpenStreetMap](https://www.openstreetmap.org/copyright) receives the requested tile coordinates and your network address. Satellite tiles come from [EOxCloudless by EOX IT Services GmbH](https://cloudless.eox.at/), containing modified Copernicus Sentinel data 2016 under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The selected provider receives tile requests. Waylog caches tiles on the phone. The app uses [osmdroid](https://github.com/osmdroid/osmdroid) and follows the [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

Use **More options → Delete history** to erase all recorded points after stopping. Deleting history leaves exported files alone. Uninstalling removes the local database. Export any history you want to keep before uninstalling or changing phones.

## Build and test

Open this folder in Android Studio, or use a JDK 17 or 21 installation and Android SDK platform 36 with Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK, or set `sdk.dir` in `local.properties`.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleRelease
```

The connected tests require an emulator or test device. They use an isolated test database. The debug build uses a separate application ID and database. Release builds appear in `app/build/outputs/apk/release/`.

## CI and releases

[Android CI](.github/workflows/android.yml) runs on pushes to `main`, pull requests and manual dispatch. It runs unit tests, Android lint, debug and unsigned release builds, and database, backup, privacy and GitHub export tests on an Android 15 emulator. A Chrome job checks the local web interface with simulated data. To run it locally with Chrome and Node.js 20 or newer, install playwright-core and run `node scripts/test-viewer.cjs`. Tests do not send GPS files to GitHub. The run saves reports and a debug APK for 14 days. Use the signed release linked above for phone testing and updates.

The release maintainer signs locally. The Git-ignored `.waylog-signing/` directory contains the PKCS12 keystore `waylog.p12` with alias `waylog` and a `password` file. Back these up privately. They are never required by GitHub Actions. Builds without this directory produce an unsigned release.

For a new release, increase `versionCode` and `versionName` in `app/build.gradle`, push to `main`, then wait for CI. From a clean checkout of that commit, run `./scripts/publish-release.sh` with the Android SDK, GitHub CLI, jq and sha256sum installed. The script checks CI, builds the signed package, verifies its signature and alignment, and publishes the APK, desktop ZIP and SHA-256 checksums to GitHub Releases.
