# Waylog

[**Download Waylog.apk**](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog.apk) · [**Download desktop viewer**](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-viewer.zip) · [Releases](https://github.com/tbols2721/Waylog/releases/latest) · [Android CI](https://github.com/tbols2721/Waylog/actions/workflows/android.yml)

Waylog records your personal GPS history on Android 8.0 or later and iPhone with iOS 17 or later. Review trips on your phone or in a local desktop browser. Recording and manual exports work without an account or map API key.

Start with the [user guide and feature map](docs/user-guide.md), [privacy and permissions](docs/privacy-and-permissions.md), or the [platform-specific iPhone guide](ios/README.md). The [source architecture map](docs/architecture.md) explains components; the [pipeline runbook](PIPELINE.md) explains builds and signed releases. The published release as of 2027-01-01 is [2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1); the Android APK is installable, the iPhone archive is Xcode source, and the desktop viewer is a local browser tool.

Waylog 2.3.2 added searchable offline instructions: **More options → Help & guide** (Android), **Settings → Help & guide** (iPhone). Android also adds **Help for privacy & data** and **Help for indoor labs** shortcuts; iPhone adds Help in Explore. See [in-app help](docs/in-app-help.md). The [signed 2.3.2 APK](https://github.com/tbols2721/Waylog/releases/tag/v2.3.2) includes this feature. Update over your existing installation; do not uninstall.

From 2.3.3 source builds, open **More options → What's new** (Android), **Settings → What's new** (iPhone) or **What's new** (desktop viewer). The bundled notes work offline. See the [changelog](CHANGELOG.md) and [maintenance guide](docs/changelog.md). Availability as a signed release depends on the release pipeline.

<p>
  <img src="examples/route.png" alt="Route overview with distance, duration and number of GPS points" width="260">
  <img src="examples/point-details.png" alt="Time, coordinates and accuracy for one selected point on the route" width="260">
</p>

The screenshots and [sample JSON file](examples/simulated-route.json) use simulated points.

## iPhone

[Download the Xcode project](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-iPhone.zip) · [Setup and platform differences](ios/README.md) · [iPhone CI](https://github.com/tbols2721/Waylog/actions/workflows/ios.yml)

Extract the entire folder on a Mac. Open **ios/Waylog.xcodeproj** and select the Waylog scheme. The project supports the iPhone simulator. A phone install needs Apple signing in Xcode. The instructions below describe the Android version.

### iPhone: browse and search recorded days

Open **Explore → Day explorer**. Select a local date, use the week ribbon, or search recorded days by **saved place name** or **estimated segment activity** (for example, Walking). Each search page checks up to 14 recorded days, skipping empty years with the local database index. Android journal notes are not on the iPhone and are not searched.

The daily view shows samples, distance, connected time, unknown time, estimated segments and observed visits. Private zones, missing intervals and separate sessions do not add dwell. A single sample at a place adds one visit but zero time. Two overlapping places may both count an interval; visits spanning midnight are split. Reading history neither starts recording nor sends it anywhere.

## Install on Android

1. In GitHub, open **[Releases](https://github.com/tbols2721/Waylog/releases/latest)** and select **Waylog.apk** under **Assets**. The download link at the top goes straight to the APK. If the GitHub app cannot open the download, open the same link in your browser.
2. Open **Waylog.apk** in Downloads. If Android prompts you, allow installation from that source. You can turn this permission off after installation.
3. To update Waylog later, install the newer release over your current copy. Uninstalling first deletes your saved tracks.

## Record a trip

1. Turn on the phone's location setting. Open Waylog and tap **Start tracking**. Choose **Precise** and **While using the app** if Android offers those options. Allow notifications for an easy way to stop.
2. Once you have a GPS signal, leave the app or lock the screen. By default, Waylog requests a point every five seconds, including when stationary. Recording continues through a [location foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#location). The visible tracking notification provides a stop control.
3. Tap **Stop tracking** in Waylog or expand its notification and tap **Stop tracking**. Opening the app, viewing history and exporting do not stop an active recording.

### GPS and battery

Tap **GPS · 5 s** on the map to change the tracking interval. Choose a preset or **Custom interval**, enter a whole number from 1 to 300 seconds, then tap **Apply interval**. The selection is saved and changes an active recording immediately, starting a new segment. Updates keep your existing settings.

**To keep five-second tracking**, tap **5 s**. This is the default for a new installation. Choosing any fixed interval disables both Adaptive GPS and Waylog’s Battery saver. The optional **Battery saver** requests fixes at least 60 seconds apart and retains your previous fixed interval.

Waylog requests precise GPS, including while stationary, with no minimum movement threshold or intentional delivery delay. Android and signal conditions determine when fixes actually arrive. The [Android location request settings](https://developer.android.com/reference/android/location/LocationRequest.Builder) control the requested cadence and accuracy.

Battery optimizations are automatic. Waylog saves each accepted GPS fix immediately and combines less urgent battery and health statistics in memory. Recent diagnostic counts and unplugged time can be lost if Android kills the process before the next checkpoint. GPS points use separate database commits. The marker shows each live fix. In follow mode, the camera pans when the marker leaves a small area around the center. Closing the map avoids screen updates while the recording service continues.

<p>
  <img src="examples/gps-interval.png" alt="GPS settings showing a simulated time estimate at five seconds" width="250">
  <img src="examples/battery-details.png" alt="Breakdown of simulated total drain and estimated tracking use" width="250">
  <img src="examples/compare-intervals.png" alt="Estimated time left across four simulated intervals" width="250">
</p>

#### How much charge will I have left?

Tap the **GPS** button. The ring shows your phone’s current charge. The time estimate uses the **whole phone’s** average unplugged drain at that interval. When plugged in, it projects from the current charge as if you unplugged now. **Battery details** also shows runtime from a full charge.

Track unplugged for at least **30 minutes and a two-percentage-point drop** at the selected interval. Several sessions can contribute. Until both thresholds are met, the forecast says **Learning**. **Compare intervals** charts estimated time left from the same charge and lists the highest and lowest measured drain. Tap an interval to use it. Adaptive GPS contributes time at the intervals it actually requests. Its forecast assumes the current interval continues.

#### How much does Waylog use?

1. Stop tracking and unplug the phone. Tap **GPS → Needs baseline** or **GPS → Battery details → Measure baseline**.
2. Tap **Start test**. Use your phone as you would while tracking, with similar screen use, apps and signal. You can lock the screen or leave Waylog.
3. After at least 30 minutes and a two-point drop, return to **Measure baseline → Finish test** within 24 hours. Save only if the phone stayed unplugged. Starting GPS, a reboot or detected charging cancels a pending test. A repeat test replaces the saved baseline only when you confirm.
4. **Waylog estimate** shows the extra drain per hour compared with that baseline. **Battery details** shows the estimated share of total drain and, during tracking, estimated charge spent since the current interval began. An inconclusive result means there was no clear increase beyond the resolution of whole-percent readings. Try longer, similar runs.

The screenshots use **simulated readings**. At 78% charge, a phone draining 6 percentage points per hour has about 13 hours left. With tracking off, that example phone used 3 points per hour. The estimated extra cost of tracking is 3 points per hour, or 50% of total drain.

Other apps, screen brightness and reception can change the result. This comparison estimates the extra cost of tracking. Android restricts [direct battery statistics](https://developer.android.com/reference/android/Manifest.permission#BATTERY_STATS). For Android’s own per-app report, tap **Battery details → Android battery usage** and choose **App battery usage** or **Battery** where available. Estimates stay on this phone. **Reset battery data** clears the comparison and per-interval measurements while keeping GPS history.

#### Recording options

**Adaptive GPS** starts at five seconds and estimates motion from GPS. It requests 60 seconds at rest, 15 seconds while walking, five while cycling and three while driving. Faster sampling begins when movement is detected. The app waits before slowing down. It can take up to the current interval to detect a change. Adaptive mode, battery saver and fixed intervals are alternatives.

The optional **GPS quality filter** drops readings with reported horizontal uncertainty over 75 m, rejects jumps over 100 m/s beyond GPS uncertainty, and stabilizes small stationary changes. Keep it off for high-speed travel or when raw fixes matter.

One second requests up to 3,600 fixes per hour and usually uses the most power. Five seconds requests 720, one minute requests 60 and five minutes requests 12. These counts describe requests. Actual fixes depend on GPS reception and [Android location and power management](https://developer.android.com/develop/sensors-and-location/location/battery).

**GPS & battery** updates while open. During recording it shows elapsed time, fix count, last fix time, reported horizontal accuracy when available and the observed gap between fixes.

**More options → Resume after restart** is optional. On Android 10 and later, grant background location access in Android Settings, return and enable the switch. Waylog attempts to resume an active recording after a restart if GPS is enabled. [Android startup restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) may delay or prevent this. Start again manually after a force stop or a permission change.

**More options → GPS health & storage** shows missed GPS updates, weak fixes, jumps, drift corrections, gaps in the selected period, and backup status. Database growth is an estimate based on the last seven days. Automatic deletion defaults to off. After confirmation, retention keeps 30, 90, 180 or 365 calendar days. Older fixes may be removed even if they have not yet been backed up.

## Explore your history

- Use the calendar button on the map. Choose **Today**, **Last hour**, **Yesterday**, **Last 7 days**, **All time** or **Custom range**. The last seven days include today. Choose dates and times down to the minute. The final minute is included.
- Tap a route line or marker. The highlighted point shows the nearest displayed GPS fix, with the time, date, coordinates and reported accuracy. Use the arrows to step through points when paths overlap. Tap the × or a clear part of the map to return to the summary.
- Drag or pinch the map, or use the + and − controls. On Android, three extra display-zoom levels enlarge the closest available tiles (up to 22 for streets and up to 17 for satellite). The **Enlarged map · no extra detail** label marks these levels. This makes close GPS points easier to inspect; it cannot improve position accuracy or create finer map or satellite imagery. Cached and installed offline maps remain offline. The framed route button fits the history in view. The target button centers on the last point and follows new points in the current period. Dragging stops automatic following.
- Times on screen use the phone's current time zone. The export also retains the local UTC offset at recording time. The line, distance and tracked duration skip changes of session, privacy breaks and gaps longer than 30 seconds or 2.5 sampling intervals, whichever is greater. Distance is a GPS estimate and can include drift.
- A map containing more than 60,000 points may be simplified. Choose a shorter period to inspect more detail. The totals use the full saved data. Exports use all eligible points.

- **Timeline** shows trips and stops in the selected period. Stop detection looks for at least three minutes within 60 m. Stationary, walking, cycling and driving labels are estimates based on average speed. Select a trip to see times, save the start, tag it Business or Personal, or see its route.
- **Replay** plays the selected period. Drag the slider, pause, or tap the speed control to cycle through 1×, 5×, 10×, 30×, 60× and 300×.
- **Insights** includes latest, average and peak speeds, mileage reports and calendar totals for today, this week starting Monday, this month and this year. Tap a total to see the route. Displayed speeds may be estimated from positions when a GPS reading is missing or zero despite significant movement.
- **Layers** (the stacked lines at the top right of the map) offers streets, monochrome, satellite imagery, speed coloring and a heatmap weighted by time spent in each area. **Cached maps only** stops requests for new imagery.
- Long-press the map or choose **More options → Saved places & visits**. Enter coordinates and a radius, search all visits, or save a named place for later.

- Select a timeline entry and choose **Edit trip & notes** to rename, categorize, attach a reduced photo, update activity or split and merge segments. Select a fix before opening Timeline for a split at that point. Otherwise Waylog uses the nearest interior fix to the midpoint. Only segments with a common boundary can merge. Automatic boundaries can be restored. Edits leave GPS fixes intact.
- **More options → Saved places & visits → Home** sets or edits one home location. Enter a street address (optional), then enter coordinates, use the selected map point, or use a current GPS fix. Address lookup is deliberately offline/manual. Home details remain on this device and are excluded from portable backups and shared exports. The radius hides recorded GPS points from manual/GitHub exports by default; recording stays on unless you select **Do not record**. Encrypted recovery archives can still include raw previously recorded GPS history, including near Home, but do not contain the Home definition. Existing named places remain unchanged.
- Under **Saved places & visits**, choose **Discover frequent places** to review suggestions for unnamed stops within 120 m on two or more visits.
- **Layers → Offline streets** opens the [Mapsforge download directory](https://download.mapsforge.org/maps/v5/). Download a regional .map file in the browser, then install it from that menu. You can store up to 32 regions and display one at a time. The app renders its streets locally using [Mapsforge](https://github.com/mapsforge/mapsforge) and OpenStreetMap data. It does not bulk-download tiles from the public street map service.

### Android: find a day, trip or visit

Open **More → Day explorer**. Tap a day in the seven-day ribbon or use **Jump to date** to select a year. You can open that day's map or original trip timeline. **Search history** matches your trip names, notes, categories, corrected activities and saved place names across years. Select a place to check visits in batches of 14 recorded days; the search skips empty years. No account, geocoder or new location permission is needed.

Day totals use your current units and local time zone (including daylight saving changes). An observed visit starts with one sample inside a saved radius. Dwell time counts only between connected samples inside that radius. A lone sample has zero measured dwell. Missing time, privacy breaks and separate recording sessions are not joined. Overnight visits are split by local date; overlapping places can each count the same time. Private zones are omitted from this browser. It does not guess where you live or work and does not change your GPS history.

## Explore on Android

Tap **Explore** on the map, or use **More options → Explore** on a short screen. Select a period and tap a point first to choose a reference segment.

<p>
  <img src="examples/fog-neon.png" alt="Fog of War revealing a simulated route in neon mode" width="230">
  <img src="examples/terrain.png" alt="Terrain replay of a simulated route" width="230">
  <img src="examples/weather.png" alt="Hourly weather for a point on the simulated route" width="230">
</p>

### Movement intelligence

- **Travel patterns** estimates walking, cycling, driving and stationary time, plus time at stops. Gaps and implausible jumps are excluded. Timestamps use your current time zone. Traffic lights, slow traffic and transit can affect these estimates.
- **Commutes & routines** groups trips of at least 100 m with starts and ends within 250 m. The best departure hour compares actual averages. Tap a route for the fastest recorded trip. Three trips enable routine and unusual departure or duration checks. **Traffic bottlenecks** finds repeated slowdowns lasting 15 seconds to three minutes between driving stretches. Tap one to center the map.
- **Find my car** checks history for driving followed by a walk or long stop. Keep recording after you leave the vehicle. Choose **Guide me back** to see the likely location and a straight-line bearing.
- **Ghost mode** compares you with a recorded segment. Enable it and start tracking within 45 m of its start. A pink marker shows the earlier pace. The time difference uses the nearest reference fix. **Breadcrumbs** guides you back through a segment in reverse. These tools use the tracking service and save new points. They never provide obstacle checks or street routing. End guidance from the map banner.
- **Steps & health** lets you enable the [phone step sensor](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion) while recording. If available, allow Physical activity. The map shows a total for the selected period and each selected point shows steps since the previous accepted fix. Sensor latency, longer intervals and GPS interruptions can miss steps. Fast travel and private recording gaps are excluded. You can erase local step counts separately.
- On Android 14 and newer with [Health Connect](https://developer.android.com/health-and-fitness/health-connect/get-started), **View health summary** requests only the activity, heart or sleep permissions you select. It can read steps, distance, floors, climb, active energy, exercise, heart rate range and average, resting pulse and sleep for the map period within the last 30 days. These values can include a watch or another tracker. They stay separate from Waylog's counts. Waylog never writes to Health Connect or reads it in the background. Health and step data are excluded from route exports, backups and GitHub uploads.
- **Weather** looks up conditions at the selected fix or last visible point. **Load hourly weather** sends the UTC date, latitude and longitude rounded to 0.1° and your IP address to [Open-Meteo](https://open-meteo.com/). Weather stays in memory until you leave the app. Private zones and **Cached maps only** disable requests. [Historical data](https://open-meteo.com/en/docs/historical-weather-api) and recent hourly models estimate conditions over the area. Temperature, wind and precipitation units are switchable. Weather data is licensed under CC BY 4.0 and the [free API terms](https://open-meteo.com/en/terms) cover noncommercial use.

### Advanced GPS and exploration

- **Elevation & 3D replay** uses recorded GPS height offline. Swipe to rotate, scrub, or play a 30-second flyover. The chart uses GPS elevation. Changes of at least 3 m count toward ascent or descent. Grade calculations require 20 m between samples. The optional **Load terrain from AWS** control requests up to four [Mapzen elevation tiles](https://registry.opendata.aws/terrain-tiles/) that identify the area to Amazon. The mesh exaggerates relief. GPS elevation and terrain can differ. Terrain credits are in the panel.
- **Satellite dashboard** displays the [GNSS readings Android supplies](https://developer.android.com/reference/android/location/GnssStatus) while recording. View the sky plot, constellations, signal strengths and satellites used. The listener stops when you leave.
- **Checkpoints & reminders** draws a line from a selected point or map center to a second center position. Pan, reopen the panel and choose **Finish line**. To set a place reminder, first long-press the map and save a named place. Choose Arrive, Leave or Both. Android notifications and active tracking are required for live alerts. Do not record zones cannot trigger reminders. **Review crossings** applies current rules to saved points in the selected period. A crossing time means the first reliable sample on the other side. Long intervals, weak signals and gaps can miss crossings. Rules are device-local. Delete them separately from GPS history.
- **Trip planner** compares battery costs by distance and reported accuracy. Enter minutes until arrival for a forecast and an optional one-time warning if measured whole-phone drain would leave less than 10%. It suggests a measured interval without changing your settings.
- **Fog of War** reveals the displayed track. **’80s mode** changes colors. **Exploration atlas** scans saved fixes on demand for new areas, challenges and nearby cities. Each area is about 110 m across. The first 200,000 areas are indexed. Cities use the nearest Natural Earth city within 15 km. Street completion estimates mapped street and path length within roughly 25 m of observed travel in the zoom 15 tile at map center. Install an offline regional map first. Parallel streets can overlap.
- **Historical maps** includes six approximate border overlays from 1800 to 2000 and 179 selected events. Choose an era or explore events by distance. These are global historical reconstructions with modern base maps. See the [map data licenses and event sources](viewer/data/SOURCES.txt), including [Historical Basemaps](https://github.com/aourednik/historical-basemaps) and [USGS ComCat](https://earthquake.usgs.gov/fdsnws/event/1/).

For a printable abstract route, choose **Export data → Selected period → Trip report & map poster**. Review the offline preview, then save a one-page PDF or PNG in a local folder. Home and configured private zones are masked, with at least 250 m removed near each recorded segment's endpoints (or your larger sharing-privacy setting). The report uses only visible connected fixes for distance and time. It does not include raw coordinates, location labels, file names, absolute timestamps or photos. Route shapes may still reveal a location. Files are unencrypted.

## Privacy and backups

**More options → Saved places & visits** lets you configure two levels of privacy. A private zone excludes points inside its circle from manual exports and GitHub files. **Do not record inside this zone** also discards new GPS fixes in memory before any database write. The GPS receiver still checks for departure. Recording resumes with a line break. Existing points stay on the device and in recovery archives.

**More options → Data & privacy → Sharing privacy** can also hide 100, 250, 500 or 1,000 m around both ends of each selected recording session. A short session may vanish entirely. This applies to shared formats and GitHub. Nearby points and times can still suggest a sensitive location. Privacy changes do not alter previous files, Git history or requests to map providers.

Other controls under **Data & privacy** include the following.

- **App lock** uses Android biometrics or device credentials when returning to the app. Active tracking and scheduled tasks continue.
- **Encrypted backups** creates a verified, portable personal archive in a folder you choose. The first backup is a full copy. **Create full archive now** creates another. Files include saved GPS points, private history, place definitions, journal edits, reduced photos and mileage tags. They exclude tokens, passphrases, device settings, battery readings, map files and schedules.
- With **Incremental backups** enabled, Waylog writes a new full archive weekly and smaller daily files containing new fixes and changed journal data. Unchanged days are skipped. Turn it off to create full archives each day. Keep the full file together with its subsequent changes. The app reads each file back and checks authentication, structure and point count before advancing the backup checkpoint. Android scheduling and low battery can delay backups.
- **Verify a backup** checks a .waylog file without importing it. **Restore encrypted backup** merges the full archive first, then the changes in order. Missing earlier changes block a later restore. Recovery merges history, preserves existing points and may update matching trip labels. Local deletions are not instructions to erase other backups. Manage old copies in your chosen folder.
- Keep a separate copy of the passphrase. Full and incremental archives use Tink streaming AES-GCM with a passphrase-derived key. The phone protects stored secrets with [Android Keystore](https://developer.android.com/privacy-and-security/keystore). A lost passphrase cannot be recovered from a file.

### Importing history

Stop recording before merging a file. Use **Import Waylog JSON**, **Import encrypted day** for a GitHub .wlg file or **Import Google Timeline**. Google imports support common Takeout location records, location-based Timeline objects, semantic segments, dated paths and on-device JSON arrays. Extract ZIP files first. Only recognizable timestamped positions are imported. Summaries without positions cannot reconstruct an exact route. Imports use a nominal 60-second interval for Google positions. Original files are unchanged. Repeated imports skip identical fixes. Android also supports timestamped GPX, KML/KMZ and point CSV with preview, scoped import undo and date/trip GPS deletion. See [route import and deletion](docs/history-import.md).

## Optional daily GitHub exports

**Upgrading from 1.3** pauses previous schedules until you enter an export passphrase under **Daily GitHub export**. Files previously committed as JSON remain readable in Git history. New files use a .wlg extension.

1. Create a separate **private** GitHub repository.
2. Create a [fine-grained personal access token](https://github.com/settings/personal-access-tokens/new) scoped to **only that repository**. Set **Contents → Read and write** for the [GitHub Contents API](https://docs.github.com/en/rest/repos/contents#create-or-update-file-contents). Keep tokens and passphrases out of source code and chat.
3. On your phone choose **More options → Data & privacy → Daily GitHub export**. Enter the owner/repository, token and a strong passphrase of at least 12 characters. Tap **Verify and enable**. The phone verifies the private repository name and ID before each upload.
4. The first file covers the day you enable the feature. The time zone is fixed at setup to avoid overlaps when traveling. After midnight the next eligible Android job writes `waylog/<unique-folder>/YYYY-MM-DD.wlg`. Empty days and private points are skipped. Each day's GPS JSON is encrypted on the phone with AES-256-GCM, a random salt and nonce, and PBKDF2-HMAC-SHA256 with 600,000 iterations. File dates, sizes and repository activity remain visible to GitHub.
5. The job checks roughly every six hours when connected and processes up to seven missed days per run. Use **Check missed days** to retry sooner. If a reply was lost, Waylog checks the remote file against the pending upload before proceeding. **Turn off** clears credentials from Waylog. Revoke tokens in GitHub when finished. Re-enabling starts a new folder from that day.

## Local web interface

[Download the desktop viewer](https://github.com/tbols2721/Waylog/releases/latest/download/Waylog-viewer.zip) and extract the **entire folder**. Keep all scripts and the atlas beside Waylog.html. Windows users can run **Waylog.bat**. On macOS or Linux run `python3 Waylog.py` from that folder with Python 3.9 or newer. The launcher serves only bundled viewer assets at a local address on 127.0.0.1. Press Ctrl+C in the terminal to stop it. For an offline view without Python, open **Waylog.html** directly in a recent browser.

Choose **Open files** to load multiple Waylog JSON, encrypted .wlg or Google Timeline JSON files. Use a single passphrase per batch of encrypted days. Imports replace the current data. Local files are processed in the browser. Switch **Map tiles** off before opening files to avoid sending route areas to OpenStreetMap. No hosted Waylog account or subscription is needed.

- **Timeline** displays coordinates, time and speed. Filter to a date range, drag the playback slider or click the map.
- **Trips** lets you compare up to four routes in different colors, name a place, correct an activity or edit a journal entry. Photos are saved as reduced copies. Split a segment at a chosen fix or merge segments with a common boundary. Edits preserve the source points.
- **Insights** includes daily totals, previous weeks, months and years, time allocation, frequently visited places, route comparisons and recording gaps. Commute groups use similar endpoints and midpoints. Fastest departure hours reflect the trips you recorded. Check the sample count.
- **Travel milestones** uses all loaded points, even when filtered. Simplified [Natural Earth](https://www.naturalearthdata.com/about/terms-of-use/) public-domain boundaries estimate countries, states or provinces, and US counties. Nearby city centers within 20 km are approximate. Border, coastal and rural results may be incomplete.
- **Find** includes a calendar and local question patterns for visits, distance, activities, periods and commutes. Try “When was I last in Chicago?” or “How long did I drive last month?” Save a destination as Work before asking about the fastest route to work. Commute questions use selected trips. Other searches look across loaded files.
- **Explore** adds fog, first visits, ’80s colors, historical overlays, an interactive 3D time heatmap, a 30-second year replay, monthly and annual CSV reports and a local photo timeline. Calendar reports use the viewer browser’s local time zone, not the original recording offset. Distance and recorded time count only connected legs with both fixes inside the period. Monthly totals for these measures may not add up to annual totals. For photo matching, check file times and correct them to the camera time. Photos loaded in this timeline stay outside exports.
- **Trip report & map poster** creates an offline, one-page PDF or PNG from a trip or the selected period. Preview a route shape with endpoints and every desktop named place masked by default; add private circles as needed. Only displayed connected fixes count toward distance/time. Add a note or up to four photos explicitly. The file contains no raw coordinates, location labels, absolute timestamps or original image metadata. It is unencrypted; route shapes and the visible photo contents may still identify a place. Phone-only private zones are not imported, so start with a redacted export or add matching circles.
- **Save journal** writes all loaded points and edits to a private, unencrypted JSON file. Reopen it with **Open files**. Changes made in the browser are separate from the Android journal and are lost when closed unless saved. **Export selection** only exports the selected period and omits journal names, notes and photos. Use Waylog JSON to transfer points to Android.

For a private archive, choose **GitHub** and enter a separate, fine-grained **read-only Contents** token scoped to your repository. Select dates by filename. Enter the export passphrase for .wlg files. The viewer reads the files directly from GitHub, decrypts locally and does not save the token. Legacy JSON is also supported. Import large archives a few days at a time. Full .waylog recovery files open on Android.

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

See the [performance review](PERFORMANCE.md) for large-history benchmarks, replay frame times and the commands for reproducing them.

Open this folder in Android Studio, or use a JDK 17 or 21 installation and Android SDK platform 36 with Build Tools 35.0.0. Set `ANDROID_HOME` to your SDK, or set `sdk.dir` in `local.properties`.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleRelease
```

The connected tests require an emulator or test device. They use an isolated test database. The debug build uses a separate application ID and database. Release builds appear in `app/build/outputs/apk/release/`.

The viewer atlas can be rebuilt with `python3 scripts/build-atlas.py /path/to/geojson`. Supply the 1:10m files from [Natural Earth Vector](https://github.com/nvkelso/natural-earth-vector/tree/master/geojson) named admin_1_states_provinces.json, admin_2_counties.json and populated_places_simple.json after removing the ne_10m_ prefix.

## Appearance

Open **More options → Appearance** on Android, or **Settings → Display → Appearance** on iPhone.
Choose **System** (default), **Light**, **Dark** or **Flight Deck**.
Flight Deck uses charcoal, olive and green accents with readable status text and route symbols.
The setting stays on this device across restarts. The existing ’80s neon mode retains its own dark
palette; choosing an appearance turns it off. Android’s street and offline map filters change only the
tile display; satellite imagery is dimmed without inverting it. Apple’s standard map follows its
native appearance; satellite imagery retains its colors. At large accessibility text sizes, use
**Tracking controls** to reach the recording and data actions, and **Map and navigation** to return.
Recording, precision, permissions, privacy zones and export data are unchanged.
See the [Flight Deck appearance guide](docs/flight-deck.md) for palette, accessibility and test details.

## Measurement units

Open **More options → Measurement units** on Android or **Settings → Display → Measurement units** on iPhone. Metric (default) shows km, km/h and m; Standard shows mi, mph and ft. Short distances use meters or feet. The choice persists locally. GPS fixes, privacy-zone geometry, analysis thresholds and JSON/CSV export schemas remain in their original units. Weather keeps its own preference.

## CI and releases

[Android CI](.github/workflows/android.yml) runs on pushes to `main`, pull requests and manual dispatch. It runs unit tests, Android lint, debug and unsigned release builds, and database, backup, privacy and GitHub export tests on an Android 15 emulator. A Chrome job checks the local web interface with simulated data. To run it locally with Chrome and Node.js 20 or newer, install playwright-core and run `node scripts/test-viewer.cjs`. Tests do not send GPS files to GitHub. The run saves reports and a debug APK for 14 days. Use the signed release linked above for phone testing and updates.

[iPhone CI](.github/workflows/ios.yml) compiles an unsigned device build with HealthKit and runs the standard build and tests on an iPhone simulator. The simulator screenshot uses the sample trip with its date shifted to the day of the run. GitHub retains the screenshot and test results for seven days.

The [release workflow](.github/workflows/release.yml) runs after Android CI, iPhone CI
or the security workflow finishes successfully on main. It requires all three successful **push** runs (Android, iPhone, security) for the same current main commit and verifies the required job inventories. The Android build stores an unsigned candidate separately from the
debug APK. The release workflow only publishes when the synchronized version is newer
than the latest stable release. Existing tags and assets are never overwritten.

The release job uses the restricted GitHub Actions environment `waylog-release`.
Only the existing Android production signing identity can be used. The owner maintains the existing signing identity in environment secrets named
`WAYLOG_RELEASE_KEYSTORE_B64` and `WAYLOG_RELEASE_PASSWORD`. No signing setup is needed to install the published APK. Production signing changes are a separate controlled operation.
Restrict this environment to the main branch. Never commit the key or password, and
never grant secrets to pull-request builds. Do not generate a replacement key.
Without these secrets, signing fails closed and the previous release stays available.

The release job signs the exact tested unsigned APK, verifies package ID, APK version,
alignment, increasing versionCode, and the previous release's signing certificate.
It packages the iPhone Xcode project and desktop viewer from the same commit, creates
checksums, and publishes only after all six assets are uploaded to a draft. The iPhone
download is source, not a signed IPA. If a draft remains after an interrupted upload,
inspect it before retrying; do not overwrite a published version.

For a new release, update the Android versionCode/versionName and all iPhone marketing
versions via a reviewed pull request. All required Android, iPhone and security checks must pass. The hosted release workflow is the approved publication path. It checks exact main and the latest predecessor before publishing; unchanged-version documentation commits correctly skip publication. Do not use the legacy local publication script: its current checks do not match the hosted exact-artifact/security gate. See the [pipeline runbook](PIPELINE.md) for recovery and signing boundaries.
Install a newer signed APK over the existing app; uninstalling deletes your history.

### Offline regions and recording profiles

On Android, open **Layers → Offline streets**. Import a Mapsforge `.map` file from your device, then select a saved region to show or remove it. Installing a region does not overwrite other regions. Waylog keeps one copy per file content, reads existing single-region installations, and does not download tiles in bulk. Up to 32 regions, 2 GiB per file; leave at least 64 MiB free. Removing the active map leaves the offline view without a base map; it does not turn online tiles on. The source document stays untouched. iPhone does not import Mapsforge files.

On Android, choose **GPS & battery → Recording profiles**. Walking and Driving start at 10 s and 3 s; Travel uses adaptive sampling. Save a different current sampling setting into any slot. Applying a profile requires tracking to be off, and never starts it.

[Mapsforge binary format](https://github.com/mapsforge/mapsforge/blob/master/docs/Specification-Binary-Map-File.md) · [Offline map downloads](https://download.mapsforge.org/maps/v5/) · [OpenStreetMap attribution](https://www.openstreetmap.org/copyright)

**Reference routes (Android):** Open **Explore → Reference route**. Open a GPX containing one route or one track segment (timestamps optional; 2–8,192 points, 16 MiB max), choose a continuous recorded segment, or reopen your saved GPX reference. Preview the point count before use. A private reusable GPX copy is optional and separate from recorded history and exports. Use **Remove saved GPX reference** to erase it. Starting guidance turns cached maps on, not recording. Recording still requires a separate start; no tile server is needed.

The optional off-route reminder uses distance to the closest point along the reference, not merely the nearest vertex. Two or more accurate fixes over at least five seconds must place you beyond a 100 m corridor even after accounting for error. Accuracy over 50 m or missing accuracy cannot trigger a reminder. A confirmed return inside 60 m rearms it. Signal gaps and no-record zones reset comparisons. End guidance from Explore. The line is not road routing, turn-by-turn guidance or a safety check for obstacles.

### Android smart recording
Open **More options → Smart recording → Arm**. Arming is explicit for each session.
While the ongoing notification is visible, Waylog requests a GPS check about every
30 seconds. It does not save stationary waiting points. Sustained displacement
beyond the accuracy margin starts a trip. After about two minutes at rest, Waylog
waits for movement again. A private zone clears the movement evidence.
Stop from the app or notification. Reopening after force-stop does not re-arm it.
Short trips or weak GPS may not trigger. This is lower-frequency GPS while idle,
not a promise about battery life or hardware motion detection.
Only manual recording can resume after an orderly reboot when explicitly enabled
and background location is granted. Power loss without a shutdown signal fails closed.

### Mileage review and activity suggestions (Android)

Open **Travel insights → Mileage inbox** to review the newest 100 unclassified completed trips. You can explicitly save Business, Personal, or Unclassified, a detailed purpose and a vehicle label. A matching route with at least two prior user-confirmed Business trips can suggest review; conflicting Personal examples suppress that suggestion. Optional weekday work-hour suggestions are off by default and use the phone's current time zone. These are review prompts, not tax determinations. No suggestion writes a tag automatically. If a trip edit changes its first recorded fix, its canonical journal key can change and the edited trip may need review again. Waylog does not migrate a purpose or vehicle by guessing. Existing mileage CSV columns remain unchanged, and the additional reviewed details are journal metadata included in an explicitly enabled private history archive, not the ordinary CSV.

Activity estimates use bounded duration-weighted evidence from continuous, unthinned fixes, reported accuracy, altitude and locally recorded step cadence. Running requires cadence support; probable flight needs sustained high speed and altitude. GPS alone cannot reliably distinguish transit from driving. Unknown and low-confidence results are deliberate. Explicit corrections on two comparable earlier routes can suggest a mode in the journal; conflicting examples suppress the suggestion and no new correction is saved without review. Step samples are never exported, so exported activity estimates may be more conservative. No new permissions or network access are needed.

### Progress announcements and Bluetooth fitness (Android)

Open **GPS & battery → Progress & fitness sensors** when recording is stopped. Voice and vibration are off by default. Set an optional time interval and distance interval (meters). Voice uses only a compatible installed offline system voice; it does not use a microphone, a network-required voice or location names. Progress advances over connected, accepted fixes, pauses during privacy zones, loss of GPS or smart idle, and starts fresh after a new explicit recording. Turning off extras while recording stops announcements and disconnects the sensor. Automatic reboot recovery does not enable extras.

Choose a nearby compatible Bluetooth LE sensor explicitly. The scan is limited to eight seconds, targets advertised standardized Heart Rate and Cycling Speed & Cadence services, and requires the Android Nearby devices permission (location permission on older Android). At most one selected device is connected while actively recording; heart rate and cadence appear only when the sensor provides valid fresh values. Wheel speed requires your measured wheel circumference. First samples without a previous counter and stale, unsupported, or disconnected sensor values show Unavailable. The sensor name/address/configuration stay on this device, live readings are held only in memory, and no sensor telemetry changes or is exported with GPS records. Physical peripheral compatibility and battery overhead require a real device test; the synthetic unit and emulator tests validate parsing, settings and lifecycle without claiming radio or voice hardware results.

### Spatial & safety (Android beta)

Open **More options → Spatial & safety**. The six modes operate independently, with their own explicit permission and start controls. Stop GPS or smart recording before starting a camera, motion, radio, sensor or cellular survey. Model geometry stays in a local coordinate frame; it is not a certified floor plan or measured GPS path.

- **Camera scan:** [local ARCore point cloud and PLY export](docs/spatial-beta.md).
- **Indoor motion:** [relative walking path and height estimates](docs/spatial-motion-beta.md).
- **Radio survey:** [view measured 2D/3D local radio observation stations for selected fixed Wi-Fi and Bluetooth devices](docs/radio-survey.md), export JSON or a station-only PLY cloud, and optionally estimate a fixed RTT anchor from noncoplanar stations. No wall geometry or GPS recording.
- **Sensor Lab:** start with a 30-second motion experiment. Stop GPS tracking, open **More options → Spatial & safety → Sensor Lab**, choose **Motion**, keep **25 Hz · balanced**, tap **Start recording**, confirm, then tap **Stop recording**. Your encrypted session appears under **3 · Saved sessions**. Tap **Review session** for its counts and duration. Use **Export JSONL** to analyze it locally. See the [Sensor Lab quick start, sensor reference and Python analysis guide](docs/sensor-lab.md).
- **Cellular Lab:** [retain cell observations reported by this phone](docs/cellular-lab.md) in encrypted local archives, with explicit JSONL export. No tower-position inference or GPS capture.
- **Privacy monitor:** short or continuous optional observation; see below.

Each survey must be on premises and devices you have permission to survey. Do not rely on this beta for emergency navigation or treat unknown signals as proof of surveillance. The [Spatial & Safety design and validation plan](docs/spatial-safety-design.md) describes personal usage, safety protections, current limits, and the parked public-service roadmap.

### Nearby device awareness (Android beta)

This optional personal-space tool listens to radio observations already delivered by Android. A visible session lasts up to two minutes and stops/clears on focus loss or backgrounding. Continuous mode requires an explicit visible start and enabled notifications, runs a nonsticky foreground service with a generic ongoing notification and Stop action, and does not resume after force-stop, task removal, or reboot. It never initiates a Wi-Fi scan: on Android 10+ it listens to OS scan-completion broadcasts and ignores pre-session, stale, duplicate and future timestamps. BLE uses only Android's documented opportunistic scan mode, with no active-mode fallback, connection, pairing, ranging, advertising, payload decoding, or device-name collection. Android may itself perform radio activity and may restrict or pause delivery, particularly with the screen off. A registered observer is not evidence of effective RF coverage.

This is not a detector verdict: observations do not establish surveillance, and silence does not establish safety. Identifiers may rotate and ordinary devices can repeat. A short session keeps at most 256 anonymous keyed sightings per source, expiring stale entries at 45 seconds; continuous mode rotates its random keys and clears all observations every 15 minutes. It cannot link separate epochs. Results show counts only, with source availability and age since fresh delivery. No GPS coordinates or identifying device data are recorded, displayed, or exported. Android's radio-result APIs require location and Nearby devices permissions; no coordinate API is requested by this feature. Continuous mode uses Android's foreground location type for the location-sensitive wireless APIs started from a visible screen.

**Save aggregate report on this phone** saves only an explicitly chosen current window summary and coarse relative time series (short session: 10-second snapshots; continuous: minute snapshots). Unobserved gaps are represented as unavailable/unobserved, not proof of zero devices. Reports are app-private plain aggregate JSON, not separately encrypted, not included in Waylog backup or exports; view/delete individual reports or all reports in the monitor. Clear and Stop erase the ephemeral observation keys. On a shared or compromised phone, the app, notification or saved report may still be visible. No covert mode or automatic incident sharing is provided.

Prefer Android's supported [Unknown Tracker Alerts and manual scan](https://support.google.com/android/answer/13658562) for moving tags. [NNEDV Safety Net technology safety planning](https://www.techsafety.org/resources-survivors/technology-safety-plan) offers practical survivor-focused planning. Do not use observations to infer someone's identity or movements, or rely on absence of findings to decide that a situation is safe.

Platform references: [Opportunistic BLE mode](https://developer.android.com/reference/android/bluetooth/le/ScanSettings#SCAN_MODE_OPPORTUNISTIC), [Wi-Fi scan completion delivery](https://developer.android.com/develop/connectivity/wifi/wifi-scan), [Foreground service location requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#location). Synthetic and emulator validation do not establish physical RF coverage, battery consumption, or detection effectiveness.
