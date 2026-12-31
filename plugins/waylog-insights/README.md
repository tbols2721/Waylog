# Waylog Insights v0.1

A **skills-only ChatGPT/Codex plugin package** and a local offline tool. It has
no account connection, GPS permission, API key, model call, web server, telemetry,
network traffic, or background access. Do not share raw exports with ChatGPT.

## Install on a supported local client

The Waylog repo includes [a repo marketplace](../../.agents/plugins/marketplace.json).
Open a trusted local checkout in the ChatGPT desktop app/Codex, restart the app if
necessary, open **Plugins**, select the Waylog source, then install **Waylog
Insights**. Alternatively invoke the packaged skill from a local Codex
environment or use the CLI alone. Availability of a repo marketplace depends on
the client. No plugin installation or directory publication is performed by the
repo. A normal ChatGPT chat can also use the locally generated Markdown report. Try the
[synthetic aggregate](examples/simulated-aggregate.json) or its
[report](examples/simulated-report.md) before exporting personal data.

The portable [manifest](plugin.json) and skill follow
[OpenAI's packaging instructions](https://developers.openai.com/plugins/build/plugins)
and [skills instructions](https://developers.openai.com/plugins/build/skills).
The plugin requires no MCP server. A later connected ChatGPT integration would
require an explicitly authorized, authenticated remote HTTPS MCP connection;
this package does not provide or register one. This is not a live ChatGPT
connector and is not published in the universal plugin directory.

## Export and redact locally

1. Select a period in Waylog. Export **Waylog JSON** on Android or iPhone, or
   **Mileage report** CSV on Android. Keep the export on a trusted computer.
   Apply the app's privacy zones and export settings before exporting.
2. From the Waylog repo root, use Python 3.10 or later. No packages are required.

```sh
tool=plugins/waylog-insights/skills/waylog-insights/scripts/insights.py
python3 "$tool" redact --kind route /path/to/selected-export.json /path/to/insights.json
# Or:
python3 "$tool" redact --kind mileage /path/to/mileage.csv /path/to/insights.json
python3 "$tool" validate /path/to/insights.json
python3 "$tool" report /path/to/insights.json
```

Use a new output location; the tool never overwrites a file and creates the
aggregate with owner-only file permissions on Unix. Review the output. Share
**only** the aggregate or its generated report, never the input or a screenshot
of raw location data. Ask the installed skill: “Summarize this selected redacted
Waylog report.” If your client cannot execute the skill's validator, give it the
locally generated Markdown report instead.

### Optional comparison

Choose two independent, comparable mileage reports, each covering only trips
you know form the selected commute cohort. These must be user-selected; this
tool never identifies a commute from a location. Each cohort requires at least
three trip rows. The output has aggregate A/B counts, distance and duration, no
route labels, direction, places, timestamps or individual trips.

```sh
python3 "$tool" redact --kind mileage /path/to/weekly.csv /path/to/compare.json \
  --commute /path/to/cohort-a.csv /path/to/cohort-b.csv
```

Route/mileage exports do not contain battery measurements. Optional manual
entries from comparable, unplugged device measurements may be passed with
`--battery /path/to/battery-measurements.json`. Example synthetic input:

```json
[
  {"interval_seconds":5,"tracking_hours":4,"phone_drain_pct":16,"baseline_pct_per_hour":2},
  {"interval_seconds":60,"tracking_hours":4,"phone_drain_pct":12,"baseline_pct_per_hour":2}
]
```

Rates are whole-phone percentage points per hour, not direct app power
consumption. Use `null` for an unavailable baseline. A baseline comparison is
not causal evidence. Input measurements are not pulled from a phone.

## Privacy and calculation limits

- The strict output has only format/version, source type, observed UTC Monday
  week starts, rounded kilometers (0.1 km), rounded minutes, sample counts and
  optional cohort/interval statistics. Weeks with fewer than three samples
  and absent weeks are omitted. A route sample is a connected GPS leg, not a
  distinct trip. Three-leg suppression is not a formal anonymity threshold.
- Route JSON uses a WGS84 haversine distance and Waylog's continuity limits:
  same recording session, positive elapsed time, no segment/privacy break,
  gap at most max(30 seconds, 2.5 times the larger requested fix interval),
  plausible distance at most max(150 m, 400 m/s times elapsed seconds).
  Only legs with both endpoints inside the same UTC week count. Distance is
  recorded distance, not driving mileage; duration is recorded connected time,
  not the time spent traveling. The app's viewer may use local-time periods
  and other distance methods, so totals can differ. No interpolation over gaps.
- Mileage CSV uses the app's classified trip-row distance/duration, assigning
  the whole trip to the UTC start week. No inferred mode, purpose, or tax claim.
  Do not combine overlapping exports or compare partial periods as full weeks.
- The redactor accepts only documented manual exports; raw recovery/archive,
  encrypted backups, unknown raw versions, malformed rows and unsupported output
  fields are rejected. The `validate` and `report` entry points refuse raw
  exports. Errors never echo input values or private paths. Data is projected
  locally, not anonymized. Aggregates can still reveal patterns or be sensitive.
  Numeric checks do not prove that a hand-crafted aggregate came from the redactor.
- The user must choose any input and any sharing. No private data files should
  go into this public repository. Tests use synthetic data only.

Run tests from the repository root:

```sh
python3 -m unittest discover -s plugins/waylog-insights/tests -v
```
