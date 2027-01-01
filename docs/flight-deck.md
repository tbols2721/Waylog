# Flight Deck appearance
Optional in More options → Appearance (Android) or Settings → Display → Appearance
(iPhone). System, Light and Dark retain their existing values and behavior;
Flight Deck is a new visual-only preference. Existing ’80s neon mode remains
available and overrides Flight Deck while active; selecting an appearance
turns off neon the same way as before. No recording, map source, permissions,
location privacy, saved data, exports, interval or sensor behavior changes.

Original palette: deep charcoal #151B16, near-black #0C110E, olive #29382A,
phosphor green accent #A9F47C, bright text #ECF6E8 and muted text #B5C9AD.
Status green #7BE0BF, blue speed segment #96C8FF, amber #FFBE76 and red
#FF9C9B remain differentiated with existing text, units, labels and icons.
No color-only safety information or simulated avionics. Buttons use dark
ink on bright accent; text and control-boundary contrast tested using WCAG
relative luminance. The route keeps a contrasting dark outline and markers;
Android street/offline basemap inverse luminance filter leaves labels legible,
while satellite retains the existing dark imagery treatment. iPhone MapKit
uses native dark map cartography and labels rather than applying a tint to
satellite imagery. The appearance is not a vehicle instrument or safety feature.

Accessibility: native font scaling, no added animation, existing text/symbol
status indicators; iPhone accessibility-sized title/status get a stacked
header with Settings retained. Large accessibility text sizes on both apps
keep the map and tracking actions in a scrollable layout, with **Tracking
controls** and **Map and navigation** jumps. Android settings rows wrap
in native text size. Host palette assertions do not certify actual map tiles,
physical display, TalkBack or VoiceOver.

## Verification
`scripts/test-flight-deck-palette.sh` runs standalone Java contrast and
street-transform tests, with no SDK or location data. Android JUnit
`AppearanceTest` checks mode behavior and palette. Existing disposable
Android screenshot script now selects Flight Deck, checks persisted value and
header pixel color, relaunches and captures at 2× system font scale, then
restores Light/System. iPhone native XCTest checks new Preference and dark
scheme, plus relaunch and an accessibility text-size launch, capturing test
attachments. Hosted [Android](https://github.com/tbols2721/Waylog/actions/runs/53165383395) and [iPhone](https://github.com/tbols2721/Waylog/actions/runs/53165383228) checks succeeded on exact source e0b823c10977e350067a1e8e81cbc86e342924d5 for [2.3.1](https://github.com/tbols2721/Waylog/releases/tag/v2.3.1); local Spark was not the native test environment. This records simulator/emulator evidence, not physical display, real route accuracy, TalkBack or VoiceOver certification.
