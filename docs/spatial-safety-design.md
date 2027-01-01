# Waylog Spatial & Safety — architecture and implementation plan

Status: Android personal-use beta, reviewed against 2.3.1 on 2027-01-01. The implemented six entries are summarized below; the public-service sections are a parked architecture and validation plan, not advertised features. This is an indoor mapping and awareness platform, not an operationally certified emergency navigation, surveillance detection or life-safety system.

## Product direction

Start with a **personal Android app** for recording, mapping and reviewing the owner's own sensor environment. Keep geometry, motion estimates, authorized radio surveys and nearby-device awareness explicit and independent. Future public-service pre-incident planning is parked; do not build an enterprise or emergency response platform at this stage. Never use this consumer beta as the sole source of navigation or emergency decisions.

For personal safety, the phone user is the person being protected. Unknown radio observations are evidence of radio activity, never proof that a person or object is following them. Do not create a remote monitoring capability, identify bystanders, bypass OS privacy protections, or require a cloud account. Do not collect radio traffic or connect to unapproved devices. Avoid automatic sharing or a false "all clear" status.

## First integrated beta

The Waylog **Spatial & safety** beta has six explicit entry points. Sensor Lab retains raw, timestamped readings from the owner's exposed motion and environmental sensors; no background or automatic collection in its first version.

| Entry | What it does | What it does not do |
| --- | --- | --- |
| Camera scan | ARCore motion tracking and raw depth; bounded point cloud, private preview, explicit local model export | Guaranteed room geometry, automatic multi-floor alignment, cloud anchors, background camera |
| Indoor motion | User-calibrated steps and heading, relative walking path, optional pressure-derived height, manually marked landmarks | Actual GPS fixes, absolute floors, reliable positions without periodic calibration |
| Radio survey | Select owned/authorized fixed Wi-Fi access points and BLE beacons, take readings at known local XYZ stations, export the measured station cloud, estimate a fixed anchor with qualifying RTT measurements | Track people or mobile third-party devices, estimate distance from uncalibrated RSSI, reconstruct walls with Bluetooth |
| Sensor Lab | Select own-device motion/environment sensors, retain encrypted timestamped raw samples with original values and metadata | GPS, radio identifiers, camera, microphone, health data or background capture |
| Cellular Lab | Retain raw public Android cell observations exposed to this phone, encrypted archives, explicit export | Tower coordinates, GPS capture, traffic interception or subscriber/device identifiers |
| Privacy monitor | Bounded anonymous ambient observations, short or opt-in continuous mode, explicit save/clear, actual delivery/coverage status | Detect all trackers or hidden devices, claim an observation is a threat, packet capture or unauthorized ranging |

The camera, motion and survey modules have separate local coordinate frames in metres. Each starts from an explicitly established origin, axes and calibration. Never assume separate sessions share an origin or rotation. Model alignment, editable floor plans, asset labels, verified route geometry and team exports are subsequent work.

The monitor is separate from survey evidence and ordinary GPS trip history. Listen to available platform scans without initiating Wi-Fi scans or an active BLE fallback. An ongoing foreground notification with Stop is required for continuous mode. Report the source, last observation time and availability separately: Android may pause or limit screen-off scanning, and absence of results is not evidence of safety. Save only the user's chosen local aggregate report; temporary identifiers cannot link sessions.

## Parked public-service possibilities (not in current scope)

1. **Pre-incident building survey.** Scan a room or corridor while the device is visibly in use. Preview and correct geometry, attach manually entered labels, flag uncertain surfaces. Record provenance, model revision, units and coordinate frame. Create and review a floor-plan package for an authorized facility. Do not publish locations by default.
2. **Model alignment and inventory.** Establish reference landmarks and floor heights, align local models using at least three suitable points with validation, and allow manual corrections. Add authorized fixed infrastructure labels with measurement method, calibration and uncertainty. A building model is not a permission to survey another facility.
3. **Positioning research.** Fuse inertial evidence with validated radio range and camera-derived pose. Retain source and uncertainty for each estimate; degrade or suspend estimates when sensors become unavailable. Evaluate against independent measured reference points in simulated or controlled environments, never live emergency response first.
4. **Agency deployment (separate from personal mode).** Explicit organization enrollment, per-site authorization, access control, encryption, signed release builds and auditable exports. Assess applicable agency and contractual requirements; do not imply CMMC, NIST or emergency-standard compliance. No data transfers to an employer without a deliberate authorized workflow.

## Data model and security boundaries

Model evidence is local and minimal. Geometry is in metres and includes source, coordinate frame, calibration and quality information. Inferred values are explicitly marked; raw GPS and estimated position are not mixed. When a survey uses radio identifiers, select only an authorized stationary device, keep identifiers confined to the current working session, and export pseudonymous labels rather than raw addresses. No access tokens, location history, camera originals or contact information in routine diagnostic reports. Sensor capability or hardware presence is not a measured accuracy guarantee.

For personal safety, offer a clear report retention and deletion choice and warn that a shared or compromised phone may expose even private app data. Keep all sensitive fields out of lock-screen notifications. No emergency alert, message, automatic location sharing, or escalation based on a radio anomaly. Link to Android's supported unknown-tracker features and Pixel Personal Safety rather than promising equivalent emergency services. Future consent-based safety features must handle mistaken detections, network absence and contact revocation.

## Acceptance gates

- **Build:** full Android CI, lint, emulator instrumentation, privacy, GPS recording lifecycle and existing desktop/iPhone checks. Keep release signing and immutable version policy unchanged.
- **Camera:** synthetic depth projection/coordinate tests, PLY validation, unsupported-runtime and camera denial, lifecycle stop; measure actual accuracy and performance on a physical supported phone before a claim.
- **Motion:** known synthetic step/heading/pressure sequence; denied/missing sensors; drift/uncertainty; stop and export without GPS contamination.
- **Radio:** test calibrated range estimates with noncollinear stations, insufficient or stale data, noisy/inconsistent ranges, permissions, allowlisted radios and no unintended network connection. Evaluate with owned APs/beacons and measured distances in a non-sensitive facility.
- **Sensor Lab:** actual native callbacks, authenticated encrypted chunks, complete-frame integrity, local export round-trip, no automatic start or GPS history writes; verify actual sample cadence, battery and fidelity on the Pixel.
- **Cellular Lab:** synthetic parser and archive checks, native storage/export/delete tests and launcher lifecycle; no physical carrier or tower-location claim.
- **Monitor:** freshness, missing permission, rotation/expiry, memory caps, explicit save/delete, stop notification, screen-off lifecycle, force-stop and no boot rearm. Actual radio delivery, battery and false alert rates need real devices; emulator service behavior is not RF evidence.
- **Public service:** measure coverage, horizontal/vertical position error, uncertainty calibration, latency, power, failure and recovery under varied lighting, obstructions and radio environments, alongside independent reference measurements. Follow the concepts in NIST's indoor localization measurement work. Require appropriate domain professionals to evaluate before operational use.

## Business validation gate

COTS phones reduce custom hardware requirements but provide no exclusive access to sensors. Existing offerings already serve these workflows: [First Due pre-incident planning](https://www.firstdue.com/products/preincidentplanning), [Mappedin for fire departments](https://www.mappedin.com/industries/fire-departments/), and [Polycam](https://learn.poly.cam/hc/en-us/articles/38681928360340-How-to-Download-the-Polycam-App-on-Android). NIST reports [poor recognition of small safety-critical features](https://www.nist.gov/publications/cross-dataset-semantic-segmentation-performance-analysis-unifying-nist-point-cloud-city) even from point cloud datasets. Phone-based mapping does not solve this automatically.

Treat this as a technical prototype, not evidence of a viable company. Finish a narrow offline survey and review workflow, then seek feedback from five to ten potential users with permission. Compare time, completeness, accuracy, revision handling and integration against the incumbent workflow; establish acceptance thresholds with the practitioners. A pilot must be independently authorized and non-operational. Look for at least one credible customer willing to pursue a paid pilot before substantial expansion. If we cannot demonstrate materially better cost, time or data quality, do not invest in an enterprise platform. No outreach or procurement commitments have been made.

## References

- [NIST PSCR: Location-Based Services](https://www.nist.gov/ctl/pscr/research-portfolios/location-based-services)
- [NIST: Building intelligence for first responders](https://www.nist.gov/news-events/news/2026/11/building-intelligence-first-responders-foundation-models-interoperable)
- [NIST: Z-axis test facility](https://www.nist.gov/news-events/news/2026/05/z-axis-test-facility-improving-indoor-localization-public-safety)
- [NIST SP 800-153 WLAN security](https://csrc.nist.gov/pubs/sp/800/153/final)
- [ARCore Raw Depth](https://developers.google.com/ar/develop/java/depth/raw-depth)
- [Android Wi-Fi RTT](https://developer.android.com/develop/connectivity/wifi/wifi-rtt)
- [Android ranging](https://developer.android.com/develop/connectivity/ranging)
- [Android Wi-Fi scan limits](https://developer.android.com/develop/connectivity/wifi/wifi-scan)
- [Android BluetoothLeScanner](https://developer.android.com/reference/android/bluetooth/le/BluetoothLeScanner)
- [Safety Net Project: Technology Safety Plan](https://www.techsafety.org/resources-survivors/technology-safety-plan)
- [Google: Unknown tracker alerts](https://support.google.com/android/answer/13658562)
- [Pixel Personal Safety](https://support.google.com/pixelphone/answer/7055029)
