# Waylog for iPhone

Open **ios/Waylog.xcodeproj** using Xcode 16.4 or newer on a Mac. Keep the extracted folder together. The project shares **viewer/data** with Android and uses **examples/simulated-route.json** as a test fixture. See the [platform feature map](https://github.com/tbols2721/Waylog/blob/main/docs/user-guide.md) and [privacy and permission guide](https://github.com/tbols2721/Waylog/blob/main/docs/privacy-and-permissions.md) in the source repository (these guides are not part of the iPhone-source ZIP).

The 2.3.2 source update adds **Settings → Help & guide** and **Explore → Help & guide**. See [in-app help](https://github.com/tbols2721/Waylog/blob/main/docs/in-app-help.md). It is not part of the published 2.3.1 baseline; use the 2.3.2 source or later release ZIP. The ZIP is Xcode source, not a signed installable iPhone application.

## Try it

1. Choose the **Waylog** scheme and an iPhone simulator running iOS 17 or newer. Press **⌘R**. Run the test suite with **⌘U**.
2. Choose **Data → Import Waylog JSON** to try the [simulated trip](../examples/simulated-route.json) or import a phone export. To get the sample into the simulator, drag the JSON file into Files in the simulator. Select **All time** to see older points. Import merges points with the same recording ID and timestamp. The app displays times in your current time zone. Exports preserve each recorded local timestamp alongside its UTC time.
3. On a physical iPhone, connect the phone to a Mac, select it as the destination and sign in to Xcode with your Apple account. Under **Signing & Capabilities**, select your team for Waylog and choose a unique bundle identifier. Use automatic signing. Enable Developer Mode on the iPhone if prompted, then press **⌘R**. See [Apple's device instructions](https://developer.apple.com/documentation/xcode/running-your-app-in-simulator-or-on-a-device).
4. Start tracking with **Precise Location** and **While Using the App**. A visible indicator accompanies background location use. Lock the screen, walk a short route, then reopen and stop. The app requests best accuracy and keeps fixes at the chosen cadence as they arrive. iOS controls delivery. Five seconds is a target. Closing the app or losing authorization interrupts tracking.
5. Tap a route to select a nearby sample and time. Use the arrows for adjacent points. **Explore → Trips** sets the period to one continuous segment. **3D** tilts the map. Press Play to follow the route. Apple Maps provides imagery and terrain where available and receives map requests.

GitHub distributes the Xcode project. A simulator build cannot be installed on a phone. TestFlight distribution requires the developer’s Apple signing and App Store Connect setup. There are no signing credentials in this project.

## Features and privacy

- **Explore** includes fog, neon styling, historical borders and events, first visits, trip patterns, repeated delays, possible parking, breadcrumbs, ghost comparisons and an elevation chart. Select a reference point, then choose the feature. Movement labels and parking are estimates. Directions show straight-line bearings.
- **Checkpoints & places** uses selected or latest GPS fixes for line endpoints and places. Set a radius, choose a privacy level and turn on arrival or departure alerts as needed. Notifications require permission. Private export zones still appear locally. Do not record zones pause collection on every fresh, valid delivered fix, including fixes between your target sampling times. The first outside fix starts a separate route segment. iOS can delay or miss location updates, so Waylog cannot detect a zone crossing it never receives. Losing precise location access stops recording; restore access and start again. Protect the names you put in reminders, which may appear in notifications.
- **Settings** sets a target of 1–300 seconds. Battery comparisons measure whole-phone use during unplugged recording. Apple Maps terrain replaces Android's downloadable mesh. The Android satellite sky plot, offline street completion and Mapsforge files are Android-specific. The desktop viewer provides full regional atlas reports for either device.
- **Explore → Home** (also under **Checkpoints & places**) sets the optional street address and coordinates using manual entry, a selected route point, or a current GPS fix. The Home definition stays in a device-only Keychain item and is not added to exports or migratable backups. GPS exports omit the Home radius by default; recording continues unless you choose **Do not record**. Nearby points and existing files can still reveal the area.
- **Weather** sends a rounded location and UTC date to [Open-Meteo](https://open-meteo.com/) only after you request it. The public endpoint is for personal, noncommercial use. Weather is disabled inside private zones.
- **Steps & Health** can count steps with the phone during GPS recording when Motion & Fitness is available. Local step counts stay out of JSON and GitHub files. Apple Health is an optional build feature. For a team with HealthKit access, add **HealthKit** under Signing & Capabilities, select **Waylog/Health.entitlements** as the Code Signing Entitlements file and add **WAYLOG_HEALTH** to Active Compilation Conditions. Then rebuild. Health data is read only on request. Denied or missing data appears as a dash. The app never writes to Apple Health or uploads those readings.
- **Data** exports the selected period or all history as Waylog JSON. Keep exports private. Use the [desktop viewer](../viewer/README.txt) locally. **Settings → Encrypted daily GitHub export** is optional. Use a private repository and a token limited to Contents read/write there. The token and passphrase are stored in the device Keychain. Completed days from activation are checked on app launch and while recording. The schedule depends on iOS giving the app execution time. Use **Check now** to retry. An upload already in flight may finish if you disable it. The private destination is checked before writing. File contents are encrypted with the same WAYLOG02 format as Android. Dates in file names remain visible. Store your passphrase separately.
- The iPhone implementation focuses on GPS recording, exploration and transfer. Android additionally supports full/incremental encrypted recovery archives, timed GPX/KML/KMZ/CSV history imports and undo, journal editing/mileage review, retention schedules, smart recording, offline Mapsforge regions, and the Android-only Spatial & safety betas. These are not iPhone features in the current release. iPhone history deletion keeps places, checkpoints and existing exports.

Historical map and event data sources and terms are in [SOURCES.txt](../viewer/data/SOURCES.txt). The test fixture contains only simulated GPS data.

## Appearance

Settings → Display → Appearance offers System (default), Light, Dark and Flight Deck. Flight Deck is a local visual-only charcoal/olive/green palette; it does not change recording or map accuracy. The choice stays local. The standard map uses the native color scheme; satellite imagery keeps its colors. ’80s neon mode is still available in Explore and uses its own dark style. Choosing any appearance turns it off. At accessibility text sizes the controls and map area scroll, with Tracking controls and Map and navigation jumps. See the [appearance guide](../docs/flight-deck.md).

## Selective history deletion

Settings → Delete selected dates and Explore → continuous trips → Delete trip GPS points require preview and confirmation. Existing exported files remain. [History import and deletion](../docs/history-import.md) documents Android-only route file imports and undo.

## Measurement units

Settings → Display → Measurement units switches between Metric (km, km/h, m) and Standard (mi, mph, ft). Metric is the default. GPS and zone data remain meters and meters per second; weather keeps its own units.

**Offline reference routes:** Open **Explore → Offline reference route** to preview one local UTF-8 GPX route or track segment, a recorded segment, or a previously saved reference. A tile-free sketch works without connectivity. Save/replace one protected reference if wanted; its directory is excluded from device backup. Off-route alerts are opt-in, wait for repeated readings beyond a 100 m corridor, and ignore missing or poor accuracy. A reference never starts recording. This is not obstacle-aware navigation. Reference coordinates are not added to recording history.

**Recording profiles:** In **Settings → Precise GPS → Recording profiles**, choose Walking (10 s), Driving (3 s), or Travel (15 s), or save the current interval into a profile. Apply a profile while recording is stopped; it never starts GPS. iPhone uses fixed target intervals, not Android's adaptive setting. The operating system controls actual delivery.

Local Waylog JSON imports are limited to 32 MiB and 100,000 points per file. Split larger exports into date ranges. Unreadable saved-place settings pause recording, export and weather requests. Reopen to retry; if necessary, explicitly reset under Places & lines and recreate non-Home private zones before continuing.
