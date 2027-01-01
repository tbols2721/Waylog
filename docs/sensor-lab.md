# Sensor Lab: record, inspect and export your phone's sensor readings

Sensor Lab is an Android beta for personal experiments. Use it to measure your phone's movement, orientation and nearby environmental conditions. You can record a short experiment, keep an encrypted session on the phone, and export raw readings to analyze on your computer.

This is **not** a GPS recorder, a room scanner, a calibrated measurement instrument, or a detector for people or other phones. Sensor Lab does not use the camera, microphone, radio identifiers, GPS, network traffic, or health data. Use the other Spatial & safety modes for their separate tasks.

## First experiment: 30 seconds

1. Open Waylog. Stop GPS or smart recording if it is running.
2. Open **More options → Spatial & safety → Sensor Lab**.
3. Under **1 · Choose a quick start**, choose **Motion** (the default, with accelerometer and gyroscope where available). Under **2 · Choose a sample rate**, keep **25 Hz · balanced**.
4. Tap **Start recording** in **Recording**, read the privacy warning and tap **Start**.
5. Keep the screen open. Leave the phone flat and still for 10 seconds. Lift it, gently rotate it once, and put it down. Wait for the remainder of 30 seconds.
6. Tap **Stop recording**. Wait for Waylog to finish saving the encrypted session.
7. Tap **Go to saved sessions**. Find your new entry under **3 · Saved sessions**. Tap **Review session** to check the sample count, rate, duration and sensor list. Tap **Close** when finished.
8. To analyze the individual readings, choose **Export JSONL**, confirm, and use the Android file picker to save the file to a folder you control.

What to expect:

- When the phone is flat and still, the acceleration magnitude is usually near 9.8 m/s², because the accelerometer includes gravity. The gyroscope should report small rotation rates, not necessarily exactly zero.
- Lifting and rotating the phone changes the individual acceleration axes and the gyroscope readings. The phone may move or vibrate slightly even when you try to keep it still.
- Two continuous sensors at about 25 Hz for 30 seconds would produce about 1,500 readings in total. This is an estimate, not a test target. The actual count depends on hardware, Android scheduling, and the exact recording interval.
- The session remains saved after you exit Sensor Lab. Export makes a separate plaintext copy; it does not delete the encrypted original.

## Choose what you want to measure

| Experiment | Start with | Try |
| --- | --- | --- |
| Movement and rotation | Motion | Compare a still phone with a gently moving phone. |
| Orientation | Orientation (rotation vector, magnetic field and gravity where available) | Turn the phone from face-up to vertical. Compare the recorded vectors. |
| Environment | Environment (pressure, light, proximity, temperature and humidity where available) | Move from a shaded place to a bright place, or compare pressure between floors in a building where you have permission to be. |
| Specific sensor | Customize sensors | Select only the sensor types needed for your experiment. |

Expand **Customize sensors** to see sensor descriptions and individual selections. **Select all supported (except steps)** selects every available non-step sensor. **Clear sensor selections** removes all choices. Start with a small set; unavailable sensor types are indicated and cannot produce readings.

The selection summary at the top and in setup shows which sensors are selected. Tap **Back to recording** when you have finished setup. Use **10 Hz · smaller files** for a slower experiment, **25 Hz · balanced** for general motion, or **50 Hz · more detail** when you want finer time detail. These are requested rates. They do not force an Android sensor to sample at that rate. Environmental, proximity and step sensors may report only when a value changes or an event occurs. Leave such a sensor time to respond; a stable value can produce few new readings.

### Sensor reference

Waylog uses one Android default sensor for each supported type. Software-derived sensors are possible, including gravity and rotation vectors. The list on your device is authoritative: some phones may not expose all of these sensors. USB receivers and external Bluetooth devices are not supported by Sensor Lab.

| Sensor | Units / values | What the readings mean |
| --- | --- | --- |
| Accelerometer | X, Y, Z in m/s² | Acceleration including gravity. Values change when you tilt, move or shake the phone. |
| Uncalibrated accelerometer | X, Y, Z in m/s²; then estimated bias X, Y, Z | The measured acceleration and estimated bias. Useful for researching calibration differences. |
| Gyroscope | X, Y, Z in rad/s | Rate of rotation about the device axes. A stationary phone should be near zero; one rad/s is about 57.3°/s. |
| Uncalibrated gyroscope | X, Y, Z in rad/s; then estimated drift X, Y, Z | Rotation rate before drift correction, with the estimated drift reported separately. |
| Gravity | X, Y, Z in m/s² | An estimate of the gravity vector relative to the phone. |
| Linear acceleration | X, Y, Z in m/s² | An estimate of acceleration with gravity removed. Near zero when still; not a position measurement. |
| Magnetic field | X, Y, Z in µT | The local magnetic field, affected by metal, electronics and magnets. Not a device detector. |
| Uncalibrated magnetic field | X, Y, Z in µT; then estimated hard-iron bias X, Y, Z | A magnetic-field measurement with separate bias estimate. |
| Rotation vector | Unitless rotation vector components; optional scalar and heading accuracy (radians) | An Android estimate of orientation; this is not three roll/pitch/yaw angles. |
| Game rotation vector | Unitless components; optional scalar | Relative orientation without magnetic north reference. The heading can drift. |
| Geomagnetic rotation vector | Unitless components; optional scalar and heading accuracy (radians) | An orientation estimate without using the gyroscope. Magnetic disturbances can affect it. |
| Pressure | hPa (hectopascals) | Local atmospheric pressure. Relative pressure can change between floors, but weather and air flow also matter. |
| Light | lx (lux) | Light level at the phone's sensor. Covering it reduces the reading. This is not an image. |
| Proximity | cm, sometimes near/far only | An object near the front of the phone. Some devices report only two states, not accurate distance. |
| Ambient temperature | °C | Air temperature near the sensor, if supported. It is not necessarily body temperature, battery temperature or the room's true average. |
| Relative humidity | % | Relative humidity near the sensor, if supported. |
| Step counter | Cumulative steps | Android's count since the last reboot while the sensor was activated. To estimate steps during a session, subtract a valid first reading from a later reading. |
| Step detector | Event, normally 1.0 | A reporting event for a detected step. No event does not prove no movement. |

The device axes are fixed to the phone's natural orientation. For a typical portrait phone, X points right across the screen, Y toward its top, and Z out of the screen. Android does not rotate these coordinates when you rotate the display. Turning the phone does not transform the readings into a geographic or room coordinate system.

See Android's [sensor overview and coordinate system](https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview), [motion sensors](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion), [position sensors](https://developer.android.com/develop/sensors-and-location/sensors/sensors_position), and [environment sensors](https://developer.android.com/develop/sensors-and-location/sensors/sensors_environment).

### Permissions, recording status and saved data

Motion and environmental readings do not need location access for Sensor Lab. Step sensors require the Android Physical activity permission on Android 10 or later. If you select steps, grant the permission when prompted and start recording again. If you decline, deselect the step sensors or change the permission in Android settings.

Recording starts only after you select sensors, tap Start and confirm. Check the top **Recording** status during capture. It shows elapsed time, samples, the number of sensors that have reported at least one accepted reading, the age of the most recent reading, unavailable sensors, rejected callbacks and estimated gaps. It also estimates the archive size in KiB, including data still being finalized. A count is not a reading of every sensor: it is the total number of accepted samples. An unavailable sensor cannot supply samples; a sensor that reports on changes or on events can be registered successfully yet remain quiet. Wait for the final saved status after Stop. If the list remains empty, check whether any selected sensors registered, whether GPS is still active, and whether the relevant permission was granted.

Leaving or locking the screen, or losing focus, stops the foreground recording; it never starts again automatically after reopening or reboot. Start another session explicitly. Saved sessions stay separate from GPS history, Home privacy zones, mileage and backups. They contain raw readings, not a computed walk, room map or location estimate.

### Review a saved recording

Under **3 · Saved sessions**, each entry shows its save date, saved or interrupted status and approximate encrypted file size. Tap **Review session**. Waylog opens **Session details** after it authenticates the encrypted data. For a completed session, the dialog shows the number of authenticated sample rows, requested rate, duration, end reason, selected sensors and the recorded count for each sensor. It also labels any sensor that did not register. Tap **Close** to return to the session list.

An interrupted archive can show the authenticated total sample count, requested rate and selected sensors. If the final authenticated summary is unavailable, the duration and final per-sensor statistics are unavailable too. Review does not create a plaintext copy or show the individual readings. It reads bounded authenticated chunks in the background. Use **Export JSONL** for detailed analysis.

### Storage and privacy

- A session is limited to 64 MiB. Total encrypted sensor storage is limited to 512 MiB and 256 sessions. The app stops capture when it reaches a storage limit; it does not silently delete sessions.
- Waylog encrypts recordings in app-private, no-backup storage with a dedicated Android Keystore AES key and independently authenticated AES-GCM chunks (up to 64 KiB). The sensor key is not included in GPS backups. Loss of the key can make saved sessions unreadable; export important data deliberately before uninstalling or clearing app data.
- Home and GPS Do Not Record rules remain unchanged, but Sensor Lab is a separate survey. It can reveal your movements and conditions at home even without GPS. The screen is protected against screenshots. App lock closes the screen on backgrounding outside the explicit permission or export picker.
- Export JSONL is plaintext. Choose a local folder to keep the copy on the device. A selected document provider may sync the copy; Waylog does not automatically upload it.
- Export does not delete the encrypted original. Tap **Delete session** only when you are sure you no longer need it. Deleting the original does not delete copies you exported elsewhere.
- If a session says **Interrupted / partial**, the process may have stopped before it wrote the last chunk. Export recovers only authenticated complete chunks and appends a recovery warning. A completed archive with a missing final authenticated marker, tampered chunk or trailing data is rejected. A partial export may lack final counts. Review the exported data before deleting any original.

## Understand a JSONL export

JSON Lines (JSONL) stores one JSON object per line. Do not treat it as one giant JSON array. The format is `waylog-sensor-lab-jsonl-v1`.

| Record | Important fields | Meaning |
| --- | --- | --- |
| `kind: "session"` | `schema`, `sessionId`, `anchorElapsedRealtimeNs`, `anchorUtcMs`, `requestedHz`, `sensorCatalog` | The session identifier and clock reference. Each catalog entry identifies the session-local sensor ID, Android type, vendor, reporting mode, units description, resolution, maximum range, power and delays. |
| `kind: "sample"` | `sensorId`, `eventElapsedRealtimeNs`, `arrivalElapsedRealtimeNs`, `accuracy`, `values` | One accepted Android event. Raw values remain in Android's original order. Match the ID to the catalog. A value of `"NaN"`, `"Infinity"` or `"-Infinity"` is a string, not a valid finite reading. Do not convert it to zero. |
| `kind: "summary"` | `reason`, `stopElapsedRealtimeNs`, `sampleCount`, `notRegistered`, `stats` | The normal end record. The per-sensor stats contain registered status, count, first/last event timestamps, average actual Hz, rejected callbacks and estimated cadence gaps, where applicable. |
| `kind: "recovery"` | `warning` | Interrupted archive recovered; the final summary may be absent. |

Use the original event timestamp to compare readings; use the callback arrival timestamp to understand delay. Both use monotonic nanoseconds since the Android elapsed-realtime clock's origin. Convert event time to approximate UTC only with the anchor from the same session:

```text
elapsed_seconds = (eventElapsedRealtimeNs - anchorElapsedRealtimeNs) / 1,000,000,000
approximate_UTC_ms = anchorUtcMs + (eventElapsedRealtimeNs - anchorElapsedRealtimeNs) / 1,000,000
callback_delay_ms = (arrivalElapsedRealtimeNs - eventElapsedRealtimeNs) / 1,000,000
```

Use this mapping with caution if the wall clock changes during the session. It is not a GPS timestamp. The event accuracy code comes from Android; for ordinary sensor accuracy codes, 0 means unreliable, 1 low, 2 medium and 3 high. Some sensors do not provide useful accuracy information. Do not interpret the code as a percentage or a precise measurement error.

The measured average rate is `(sampleCount - 1) / (lastEventSeconds - firstEventSeconds)` when at least two distinct samples exist. It can be null for a sensor without enough events. Continuous sensor cadence gaps are estimated when the event interval exceeds three times the greater of the requested period and the advertised minimum sensor delay. This is not a hardware dropped-packet count. On-change and event sensors do not get the same gap calculation. Rejected callbacks count invalid/stale event conditions rather than driver loss.

See Android's [SensorEvent API](https://developer.android.com/reference/android/hardware/SensorEvent), [SensorManager API](https://developer.android.com/reference/android/hardware/SensorManager), [sensor reporting modes](https://source.android.com/docs/core/interaction/sensors/report-modes) and [Android Keystore](https://developer.android.com/privacy-and-security/keystore).

### Analyze a local copy with Python

The example uses only Python's standard library. It reads the file one line at a time, calculates relative time and average rate separately for each sensor, and reports the accelerometer magnitude for the first finite three-axis sample. It does not use any network access or modify the export.

Save this as `inspect_sensor_lab.py`:

```python
import json
import math
import sys

header = None
summary = None
recovered = False
sensors = {}
with open(sys.argv[1], encoding="utf-8") as source:
    for line in source:
        row = json.loads(line)
        kind = row["kind"]
        if kind == "session":
            header = row
            if header["schema"] != "waylog-sensor-lab-jsonl-v1":
                raise ValueError("Unsupported schema")
            sensors = {
                s["sensorId"]: {"name": s["stringType"], "n": 0,
                                "first": None, "last": None, "mag": None}
                for s in header["sensorCatalog"]
            }
        elif kind == "sample":
            s = sensors[row["sensorId"]]
            t = row["eventElapsedRealtimeNs"]
            s["first"] = t if s["first"] is None else s["first"]
            s["last"] = t
            s["n"] += 1
            v = row["values"][:3]
            if (s["name"] == "android.sensor.accelerometer"
                    and s["mag"] is None and len(v) == 3
                    and all(isinstance(x, (int, float)) and math.isfinite(x)
                            for x in v)):
                s["mag"] = math.sqrt(sum(x * x for x in v))
        elif kind == "summary":
            summary = row
        elif kind == "recovery":
            recovered = True
if header is None:
    raise ValueError("Missing session header")
print("Requested:", header["requestedHz"], "Hz")
for s in sensors.values():
    print(s["name"], "samples:", s["n"])
    if s["n"]:
        print("  first event: %.3f s" %
              ((s["first"] - header["anchorElapsedRealtimeNs"]) / 1e9))
    if s["n"] > 1 and s["last"] > s["first"]:
        print("  actual average: %.2f Hz" %
              ((s["n"] - 1) * 1e9 / (s["last"] - s["first"])))
    if s["mag"] is not None:
        print("  first acceleration magnitude: %.2f m/s^2" % s["mag"])
if recovered or summary is None:
    print("Warning: interrupted or missing summary")
else:
    print("Reported final sample count:", summary["sampleCount"])
```

Copy your exported JSONL to your computer and run:

```bash
python3 inspect_sensor_lab.py waylog-sensor-example.jsonl
```

For a small **synthetic** accelerometer-only example with five readings, 40 ms apart, a requested rate of 25 Hz, and a first acceleration vector of `[0.0, 0.0, 9.8]`, the output is:

```text
Requested: 25 Hz
android.sensor.accelerometer samples: 5
  first event: 0.020 s
  actual average: 25.00 Hz
  first acceleration magnitude: 9.80 m/s^2
Reported final sample count: 5
```

This is a calculated example, not a reading from a real Pixel. Keep the original integer timestamps when you expand your analysis. Do not fill missing readings with made-up samples.

## Measure performance on your Pixel

Start with one 30-second experiment per preset. Export and verify each session. Then, if useful, record the same movement at 10, 25 and 50 Hz. Compare the per-sensor measured rates and count, gaps, file size and approximate battery change. Keep the phone orientation, screen state and test length constant. Note whether you were charging the phone. Compare the results rather than assuming the fastest setting is the best.

A theoretical 50 Hz recording with ten continuous sensors and 180 bytes per event is about 90 kB/s before encryption overhead; real volume varies. Longer, faster recordings may consume more storage and battery. Keep tests short initially, especially on unfamiliar devices. Real accuracy, hardware support, battery drain and recording rate depend on your specific phone. Sensor Lab does not produce calibrated motion estimates or a validated 3D model; it retains Android readings for research.
