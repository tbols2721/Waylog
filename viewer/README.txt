Waylog 1.6.1 local web interface

Extract the whole ZIP. Keep the HTML and JavaScript files together.
The viewer runs on your computer. There is no public Waylog website.

For street maps, use Python 3.9 or newer and a recent browser.
  Windows        Run Waylog.bat or type py -3 Waylog.py
  macOS          Run Waylog.command or type python3 Waylog.py
  Linux          Type python3 Waylog.py

The launcher opens a browser tab on 127.0.0.1. It serves only the four viewer
assets. Keep the terminal open while using it. Press Ctrl+C there to stop it.
For an offline route view, open Waylog.html directly without Python.

Getting started
  Choose Open files. Select Waylog JSON, matching .wlg daily files, or a
  Google Timeline JSON export. A successful import replaces the sample and
  previous files. Save your edits before opening a different set of files.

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
