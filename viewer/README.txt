Waylog local desktop web interface
This viewer is packaged from the same source commit as its GitHub release.

Extract the whole ZIP. Keep the HTML and JavaScript files together.
The viewer runs on your computer. There is no hosted Waylog service. For the source-repository user guide:
https://github.com/tbols2721/Waylog/blob/main/docs/user-guide.md

For street maps, use Python 3.9 or newer and a recent browser.
  Windows        Run Waylog.bat or type py -3 Waylog.py
  macOS          Run Waylog.command or type python3 Waylog.py
  Linux          Type python3 Waylog.py

The launcher opens a browser tab on 127.0.0.1. It serves only the bundled viewer
assets. Keep the terminal open while using it. Press Ctrl+C there to stop it.
For an offline route view, open Waylog.html directly without Python.

Getting started
  What's new opens versioned desktop changes in a separate local tab.
  Choose Open files. Select Waylog JSON, matching .wlg daily files, or a
  Google Timeline JSON export. A successful import replaces the sample and
  previous files. Save your edits before opening a different set of files.
  Open up to 512 files, 96 MiB and 250,000 points per selection. Split larger
  exports into smaller date ranges. These limits also apply to archive imports.

  Use Timeline for point times and playback. Trips lets you edit names,
  activities, categories, photos and notes, split or merge adjacent segments
  and compare up to four routes. GPS coordinates are kept unchanged.

  Save journal downloads a private, unencrypted JSON file with all loaded
  points and edits. Open that file again to resume. Unsaved edits disappear
  when the page closes. Export selection omits photos, notes and place names.
  Use Waylog JSON to transfer Google Timeline points to the Android app.

  Insights offers day totals, previous periods, time by place, routes,
  travel milestones and gaps. Find offers local questions and a calendar.
  Select a point and save a name like Work before asking about your commute.
  Questions use preset patterns and local calculations. No AI key is needed.

Privacy
  Turn off Map tiles before loading files to avoid requesting route areas
  from OpenStreetMap. Offline HTML starts with tiles off. Map providers see
  your network address and areas requested when online.

  GitHub is optional. Create a separate fine-grained token with read-only
  Contents access to the private archive. Enter the export passphrase set
  on the phone for .wlg files. Use one passphrase per batch. GitHub receives
  only GET requests with the token. Decryption takes place in the browser.
  Older daily JSON files are supported. Full .waylog backups restore in
  the Android app. Close the tab after use.

Map data
  Street maps © OpenStreetMap contributors https://www.openstreetmap.org/copyright
  The local atlas uses simplified, public-domain Natural Earth 1:10m admin 1
  states and provinces, admin 2 counties and populated places datasets from
  https://www.naturalearthdata.com/ . Locations near borders may be inaccurate.
  Cities are approximate nearby centers within 20 km. Counties cover the US.


Explore
  Choose Explore on the left, then use the menu above the controls. Try Fog of
  War, First visits and ’80s mode together. Use the map tile toggle to work
  offline. Keep the data folder next to Waylog.html for historical maps and
  selected events. See data/SOURCES.txt for attribution.

  Year in Review uses the full chosen year from open files and can export a
  monthly and annual CSV. Replay compresses recorded time into 30 seconds.
  The 3D heatmap weights each area by recorded time. Rotate it and select
  a column to see the first corresponding point.

  Photo timeline starts with file modification times. Correct each time to
  the camera clock if needed. Only measured nearby fixes are matched. Clear
  photos, open another set of GPS files or close the tab to forget the photos.
  This timeline never appends photos to your exports or journal.


Trip report & map poster
  Choose Report on a trip, or Explore → Trip report & map poster for the
  current date range. Preview the privacy-masked abstract route and its
  visible-only totals before downloading a PNG or one-page PDF. There is
  no street map, location label, coordinate, absolute timestamp or photo
  metadata in the resulting image. Map tiles turn off for report creation.
  By default the first and last fixes of each connected recording segment
  and all desktop named places are masked. Select a radius of 100–1000 m
  and add additional private circles. The phone-only Home/privacy definitions
  are not transferred in ordinary files; use an already-redacted export
  or add a matching circle. Nearby route shapes can still reveal places.
  Optionally add a short note and up to four local photos. These are included
  only when chosen, and visible photo contents may disclose locations.
  Review the preview first. Both downloads are unencrypted local files.
