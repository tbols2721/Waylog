# Sensor Lab (Android, personal use beta)

A separate explicit sensor recording screen. It records the phone's own
motion, orientation and environment sensors. Select individual available
hardware or select all supported non-step sensors. Steps require separate
physical-activity permission and another explicit Start. The device catalog
uses one Android default sensor per allowed type. It excludes GPS, camera,
microphone, health, network traffic, aircraft/radar and other-device radio
identifiers. Ordinary GPS history, Home privacy, mileage and backups are
unchanged. The confirmation warns that indoor movement/environment data can
still be sensitive. Stop GPS tracking before Sensor Lab.

The requested cadence is 10, 25 or 50 Hz. Android's hardware and operating
system determine the actual rate; on-change and step sensors emit events
rather than fixed-rate samples. The JSONL header contains the requested rate,
monotonic elapsed-realtime nanosecond / UTC millisecond anchor, sensor ID
(unique within this session), type, name, vendor, version, resolution, range,
power, reporting mode, delays and a units/axis description. Each event retains
all Android-delivered values in order, accuracy, original event timestamp
and callback arrival timestamp in monotonic nanoseconds. Non-finite float
values are represented by the strings NaN, Infinity or -Infinity.
The summary gives delivered sample counts, first/last event times, actual
average Hz, rejected invalid/stale callbacks, and estimated continuous
cadence gaps greater than 3 times the greater of the requested interval and
advertised minimum delay. A cadence gap is not a measured hardware-loss
counter; no driver-level loss rate is claimed. No fabricated samples.
Device orientation axes are in the device hardware frame; they are not
transformed to a world or building coordinate system.

Start is explicit and retains a session. Leaving/locking the screen stops
capture; it never starts at boot or after reopening. Data are in the
app-private no-backup directory, encrypted in bounded 64 KiB authenticated
AES-GCM chunks with a dedicated Android Keystore AES key. Only one session
captures at a time. A session is capped at 64 MiB and total retained files at
512 MiB (up to 256 sessions). No silent eviction. The recorder stops at its budget and retains
its data; to free space deliberately export/delete older sessions. If the
process is killed, authenticated complete chunks remain in an interrupted
archive. The last unflushed chunk or incomplete tail may be missing. Export
only recovers authenticated complete chunks and adds an interruption warning.
A completed archive must contain a final authenticated chunk with the summary;
truncation at a chunk boundary or data after that marker is rejected.
Keystore loss may make archives unreadable. The key is not included in backups.

Export is deliberate via the Android document picker. JSONL export is
plaintext and sensitive; a provider can sync it. Choose local storage to
keep it on the phone. The encrypted original is not removed after export.
Delete requires confirmation; separate exports are not deleted. The screen
is protected against screenshots and closes on background when app lock is
enabled outside the explicit permission/export picker.

At 50 Hz times ten continuous sensors, 500 events/s at 180 bytes per event
would consume about 90 kB/s before encryption overhead. Actual volume varies. Real volume, battery drain,
sensor cadence and fidelity need physical-phone testing. This is an own-device
research data stream, not a calibrated instrument, map or validated fusion
system.

If **App lock** is on, tap **Unlock Waylog** after selecting an export destination or returning from a permission prompt. Cancelling authentication does not write the export.
