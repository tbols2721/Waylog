Waylog desktop viewer

Extract this folder before opening the viewer. Use a recent browser.
All processing happens on your computer. There is no public Waylog website.

For the interactive street map, use Python 3.9 or newer.
  Windows        Run Waylog.bat or type py -3 Waylog.py
  macOS          Run Waylog.command or type python3 Waylog.py
  Linux          Type python3 Waylog.py

The launcher opens a browser tab on 127.0.0.1. It serves only the viewer page.
Keep the terminal open while using it. Press Ctrl+C in that terminal to stop it.
For offline route review, simply open Waylog.html. No Python installation is needed.

Choose Open JSON and select one or more Waylog exports. The sample route is
replaced. Filter by time, select a point on the map or use Trips and Insights.
Export selection saves JSON, CSV or a trip report on your computer.

Map tiles on requests street imagery from OpenStreetMap. The provider sees
your IP address and the areas requested. Click the button to turn map tiles
off before opening files if you prefer. Offline HTML starts with tiles off.

Optional GitHub import reads existing Waylog daily files. Use a separate
fine-grained personal access token for only your private repository with
Contents set to Read-only. Choose dates using the file names in your archive.
The viewer uses GET requests to api.github.com and does not store the token.
Close the tab when done. Treat downloaded GPS files as sensitive.
