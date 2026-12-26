# Waylog

[**Download Waylog.apk**](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog.apk) · [Releases](https://github.com/tbols2721/Waylog/releases/latest) · [Android CI](https://github.com/tbols2721/Waylog/actions/workflows/android.yml)

Waylog records a personal GPS history, displays it on an interactive map and exports it to JSON. It runs on GPS-equipped phones with Android 8.0 or later. No account or map key is needed.

<p>
  <img src="examples/route.png" alt="Route overview with distance, duration and number of GPS points" width="260">
  <img src="examples/point-details.png" alt="Time, coordinates and accuracy for one selected point on the route" width="260">
</p>

The screenshots and [example JSON file](examples/simulated-route.json) use a simulated trip.

## Install on your phone

1. In GitHub, open **[Releases](https://github.com/tbols2721/Waylog/releases/latest)** and select **Waylog.apk** under **Assets**. The download link at the top goes straight to the APK. If the GitHub app cannot open the download, open the same link in your browser.
2. Open **Waylog.apk** in Downloads. If Android prompts you, allow installation from that source. You can turn this permission off after installation.
3. To update Waylog later, install the newer release over your current copy. Uninstalling first deletes your saved tracks.

## Record a trip

1. Turn on the phone's location setting. Open Waylog and tap **Start tracking**. Choose **Precise** and **While using the app** if Android offers those options. Allow notifications for an easy way to stop.
2. Once you have a GPS signal, leave the app or lock the screen. Waylog requests a point every five seconds, including when stationary. Recording continues through a [location foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#location). The service starts only after you tap Start.
3. Tap **Stop tracking** in Waylog or expand its notification and tap **Stop tracking**. Opening the app, viewing history and exporting do not stop an active recording.

The five-second interval is a request. Signal loss, indoor use and power restrictions can reduce the number of fixes. Continuous GPS uses battery. After rebooting the phone, force-stopping the app or revoking location access, reopen Waylog and start tracking again. If notifications are disabled, use the app to stop.

## Explore your history

- Use the calendar button on the map. Choose **Today**, **Last hour**, **Yesterday**, **Last 7 days**, **All time** or **Custom range**. The last seven days include today. Choose dates and times down to the minute. The final minute is included.
- Tap a route line or marker. The highlighted point shows the nearest displayed GPS fix, with the time, date, coordinates and reported accuracy. Use the arrows to step through points when paths overlap. Tap the × or a clear part of the map to return to the summary.
- Drag or pinch the map. The framed route button fits the history in view. The target button centers on the last point and follows new points in the current period. Dragging stops automatic following.
- Times on screen use the phone's current time zone. The export also retains the local UTC offset at recording time. Each start creates a new session. The line, distance and tracked duration skip breaks between sessions and gaps over 30 seconds. Distance is a GPS estimate and can include drift.
- A map containing more than 60,000 points may be simplified. Choose a shorter period to inspect more detail. The totals and JSON use the full saved data.

## Export and privacy

Tap **Export** and choose **Selected period** or **All history**, then choose the destination in Android's file picker. Keep Waylog open until it confirms a large export. A file captures points saved up through the start of the export. Recording can continue. Export again to include later points.

[Sample JSON with a simulated route](examples/simulated-route.json) shows a complete export with added whitespace for readability. The UTF-8 document includes a range, the requested interval, a chronological `points` array and a `pointCount`. Range bounds are UTC, inclusive at the start and exclusive at the end. A null bound is open.

| Point fields | Meaning |
| --- | --- |
| `id`, `sessionId` | Local row ID and recording session start in epoch milliseconds |
| `timestampMs`, `timestampUtc`, `timestampLocal` | Fix time in Unix milliseconds and ISO 8601 UTC and local time |
| `latitude`, `longitude` | WGS84 decimal degrees |
| `accuracyMeters`, `altitudeMeters` | Reported horizontal accuracy and GPS altitude |
| `speedMetersPerSecond`, `bearingDegrees` | Reported speed and direction of travel |

Optional measurements are null when unavailable. Files contain unencrypted, precise location data. Store or share them with care.

The SQLite history stays in private app storage. Waylog has no tracking server or analytics. Recording, drawing the track and saving to a local file work offline. New street map imagery needs internet. When you view the map, [OpenStreetMap](https://www.openstreetmap.org/copyright) receives the requested tile coordinates and your network address. Waylog caches tiles on the phone. The app uses [osmdroid](https://github.com/osmdroid/osmdroid) and follows the [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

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

[Android CI](.github/workflows/android.yml) runs on pushes to `main`, pull requests and manual dispatch. It runs unit tests, Android lint, debug and unsigned release builds, and database and JSON instrumentation tests on an Android 15 emulator. The run saves reports and a debug APK for 14 days. Use the signed release linked above for phone testing and updates.

The release maintainer signs locally. The Git-ignored `.waylog-signing/` directory contains the PKCS12 keystore `waylog.p12` with alias `waylog` and a `password` file. Back these up privately. They are never required by GitHub Actions. Builds without this directory produce an unsigned release.

For a new release, increase `versionCode` and `versionName` in `app/build.gradle`, push to `main`, then wait for CI. From a clean checkout of that commit, run `./scripts/publish-release.sh` with the Android SDK, GitHub CLI, jq and sha256sum installed. The script checks CI, builds the signed package, verifies its signature and alignment, and publishes the APK and SHA-256 checksum to GitHub Releases.
