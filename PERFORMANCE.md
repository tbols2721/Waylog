# Waylog performance and battery checks

Historical test record for versions 1.6.1–1.7.0. These measured results have not been re-benchmarked on 2.3.1; do not interpret them as current physical-device measurements. See [current release checks](PIPELINE.md), the [user guide](docs/user-guide.md) and the GPS & battery in-app panel for present behavior.

## Battery estimates in 1.7.0

The charge ring shows the most recent Android battery percentage. Runtime uses remaining charge divided by total drain at the selected interval. We round to five minutes. The estimate for tracking alone subtracts an unplugged, tracking-off baseline measured on the same device. Its share is the difference divided by total drain. The current interval’s estimated cost multiplies that difference by unplugged hours since the last interval change or tracking start.

Each rate needs at least 30 unplugged minutes and two percentage points of loss. The comparison treats a difference of up to one percentage point per observation window divided by its duration, summed across the two rates, as inconclusive. This is a rounding guard. It cannot account for different workloads, signal quality, repeated short runs or other battery reporting errors.

We tested the Android 16 API 36 x86_64 emulator with simulated charge, location and elapsed-time samples. These checks verify behavior. A physical phone is needed to assess forecast accuracy or battery savings.

| Check | Observation |
| --- | --- |
| Debug fixture with 78% left, 12 points used over two hours at five seconds, six points over two hours with tracking off | 13 hours left, 16h 40m from full, 3.0%/h estimated extra use and 50% of drain |
| Switch to 15 seconds with 15 points used over three hours | 15h 35m left and 2.0%/h estimated extra use |
| Switch to 30 seconds with seven points used over two hours | 22h 15m left and inconclusive tracking attribution |
| Test with tracking off | Reopening preserved progress. Connecting power or starting GPS canceled the test. Short tests could not be saved. |
| Five-second debug recording | Android reported a five-second high-accuracy request and the panel showed a 5.0 s fix gap |
| Signed upgrade from 1.6.2 | The simulated 16-point route and selected five-second interval were retained |

The comparison has no extra GPS request, alarm or periodic job. It records a start reading and checks the end reading after confirmation. Battery broadcasts during the test allow cancellation on observed charging. Confirmation matters because the process may be stopped between readings.

For a rendering check, we reset Android’s frame statistics on the signed release build, opened **GPS & battery**, switched from five seconds to 15 seconds and back, opened **Battery details**, returned and closed the sheet. In one emulator run, `dumpsys gfxinfo` reported a 5 ms median, a 17 ms 90th percentile and 22 late frames out of 448 (4.91%). This includes sheet transitions and emulated graphics. It does not establish a phone’s frame rate or energy use. To investigate late frames further, repeat the same flow on a physical phone with a frame timeline trace.

## Recording checks in 1.6.2

Waylog keeps precise GPS, a fixed five-second default, zero minimum movement and no requested batching delay. The changes reduce work around recording. GPS positions still go to SQLite immediately. Battery time and health counters can wait for a checkpoint. If Android terminates the process, the most recent unflushed diagnostics can be lost.

We compared debug builds on an Android 16 API 36 x86_64 emulator, using only simulated locations. Android reported a high-accuracy GPS request with a five-second interval while the display was asleep.

| Check | Observation |
| --- | --- |
| Stationary run that included 32 seconds with the screen asleep | 10 points, all nine gaps between 5.000 and 5.001 seconds |
| Moving background run | Eight points, with gaps between 5.000 and 5.153 seconds |
| Custom interval, then a live change back to five seconds | A 7.001-second gap at seven seconds, then a new five-second high-accuracy request |
| Battery statistics file writes | 12 on 1.6.1 and zero on 1.6.2 during the controlled observation window |

For the write comparison, we monitored file closes after writes in the debug app's shared preferences directory with Android's inotifyd. One 34-second pass per build included 12 temperature updates with a steady simulated battery percentage. We counted only writes to battery.xml before stopping. A change in charge, an interval change, stopping the service or a reading after five minutes can still save statistics.

The test measures callback behavior, saved GPS timestamps and diagnostic writes. It cannot predict battery hours or real-world positioning error. For a phone comparison, use the same fixed interval, similar signal and the same screen state. Compare unplugged runs of at least 30 minutes and two percentage points of battery use. The GPS & battery panel measures whole-phone drain.

## Performance review for Waylog 1.6.1

These are measurements with simulated tracks. Actual timings depend on the phone, map provider, history and other work on the device. GPS sampling and saved coordinates are unchanged.

### Findings and fixes

- **Replay stalled on long tracks.** The overlay compared the number of saved points with the shorter list drawn on screen. That invalidated a simplified route on every marker move. The cache now follows changes to the track, camera, viewport and active layer. Replay updates the marker and point details. The viewer has a separate canvas for the marker.
- **Loading could keep restarting while recording.** The reader takes an upper bound on row IDs and seeks by time and ID in batches. The screen applies newly arriving fixes once. An out-of-order fix still triggers a sorted reload.
- **Insights repeated the same work.** Four overlapping tracks were built to compute calendar totals. One scan now computes distances once and adds a leg only to periods containing both endpoints. Health reads only gap information. Reports run separately from map queries.
- **Large imports and fragmented routes could stall the UI.** Imports reuse a prepared statement within the existing transaction. Android bounds the number of displayed points even for isolated visits, propagating every line break. The desktop trip list shows up to 100 trips per page. Full history is available for filtering, totals and eligible exports.
- **The desktop viewer did unnecessary startup and filter work.** It now loads the local atlas on the first geographic lookup, indexes cities by latitude and uses cumulative totals for time windows.

### Android measurements

The baseline is v1.6 at 92d5013. Both debug builds ran on the same Android 16 API 36 x86_64 emulator with KVM, SwiftShader and an 828 × 1792 display.

| Operation | 1.6 | 1.6.1 |
| --- | ---: | ---: |
| Load 120,000 points for the map | 428 ms | 227 ms |
| Calendar totals for four windows | 741 ms | 134 ms |
| Build the Timeline | 523 ms | 237 ms |
| Export 5,000 fixes to a JSON string | 160 ms | 68 ms |
| Merge that file into the same database | 367 ms | 271 ms |

Each entry is the median of five timed runs after one warm-up. These measure the database and computation steps. They exclude physical file transfer, encryption, UI rendering and network requests. The calendar benchmark calls the implementation for each version and compares its distance with the full track.

For the frame test, open Today with cached maps only, a synthetic 62,000-point route at one-second intervals and the route fitted on screen. Reset Android frame statistics. Tap Replay at the default 10× and collect eight seconds of `adb shell dumpsys gfxinfo app.waylog.tracker.debug`. Repeat three times after restarting the app.

| Replay metric | 1.6 | 1.6.1 |
| --- | ---: | ---: |
| Frames Android marked late, by run | 40/79, 39/82, 39/81 | 8/82, 11/80, 16/80 |
| Median share of late frames | 48.15% | 13.75% |
| Median of the three 90th-percentile frame times | 32 ms | 16 ms |

Emulated graphics timing varies, especially when playback opens. These small samples do not predict a specific phone's frame rate or battery life. A separate signed upgrade check retained the recorded route.

Run the optional database benchmark on an Android test device with the debug app and test APK installed. It creates and removes its own database. Ignore run 0 when comparing medians.

```sh
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell am instrument -w -e benchmark 1 -e class app.waylog.tracker.HistoryBenchmark app.waylog.tracker.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s WaylogBench:I
```

### Local viewer measurements

Chrome 159, headless at 1440 × 900, opened the HTML file directly with map tiles off. Five rounds followed one warm-up. The test uses 62,000 in-memory points. Each round times the load, ten selections with the camera still and three small pans. It reads a canvas pixel after each operation to finish pending canvas work.

| Median per operation | 1.6 | 1.6.1 |
| --- | ---: | ---: |
| Load prepared points and paint | 57.3 ms | 33.2 ms |
| Update a selected point | 29.2 ms | 0.13 ms |
| Pan and repaint | 27.8 ms | 15.8 ms |

The selection measurement covers script and canvas work. Display refresh, input latency, opening files and parsing JSON take additional time. With Chrome and playwright-core installed, run `node scripts/benchmark-viewer.cjs` from the repository root. Pass a viewer folder as an optional argument to compare another checkout.
