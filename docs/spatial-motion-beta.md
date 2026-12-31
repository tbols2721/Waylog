# Android indoor motion beta

Open More options > Spatial · Indoor motion. Stop GPS/smart recording first.
The app requests motion permission only if you use this separate mode.
Prepare the survey, hold the phone flat (top in the direction you walk), enter
your step length in metres and a heading for the top of the plan, and tap
Start survey. The origin is (0,0). Positive X is right and positive Y is up.
Step length is distance per detected step, not two steps. A hardware step
detector and game rotation vector are required. No accelerometer fallback
fabricates steps. The relative heading can drift; keep your phone aligned.
Use a known point and facing angle to re-anchor; the route breaks instead of
drawing an invented connection. Mark landmarks by name.

The optional barometer gives a relative height estimate from its first
valid pressure sample, not an absolute altitude or floor index. The
reported drift allowance is a heuristic, not calibrated statistical accuracy.
A path is not a wall scan, floor plan, or measurement suitable for surveying.
Missing/invalid orientation gives a route break, not a guessed direction.
Limits: 20,000 path points and 500 landmarks.

This mode does not start a service, request GPS, request camera/mic access,
scan radios, or issue network requests. GPS privacy zones and mileage/history
are unchanged. An explicit indoor survey may reveal rooms, including at home;
it does not record GPS coordinates, addresses, identifiers or timestamps.
The view is protected against screenshots. Stop and export before leaving;
the unsaved draft is discarded when the screen closes. No automatic backup,
cloud transfer, or recording on restart. JSON uses local metres and a
coordinate-frame description, optional relative height, heuristic drift
allowance, manual landmarks and explicit segment breaks. The document picker
is a separate conscious export: the selected provider may sync the file.

BLE, Wi-Fi RTT and UWB capability labels mean hardware features only. They do
not perform ranging, and no session is aligned to another survey. For radio
mapping, user-chosen known stationary anchors and corresponding manual local
coordinates can provide proximity/RSSI fingerprints. Calibrate at known
points; discard incidental identifiers, avoid passive collection, require
explicit scans and stop on leaving. RSSI alone is not reliable distance, wall
geometry or trilateration. Android's neverForLocation assertion must not be
used for BLE scans intended to infer physical position; the radio survey needs
an explicit location-use declaration and appropriate permission flow. Wi-Fi RTT
requires compatible access points and permissions; UWB needs supported paired
hardware. Neither is implied by the capability label.
