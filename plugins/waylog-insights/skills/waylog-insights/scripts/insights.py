#!/usr/bin/env python3
"""Local Waylog projection and strict aggregate validator; standard library only."""
import argparse
import csv
import datetime as dt
import io
import json
import math
import os
import re
import stat
from collections import defaultdict
from pathlib import Path

FORMAT = "waylog-insights-aggregate"
MAX_BYTES = 128 * 1024 * 1024
MAX_ROWS = 1_000_000
MAX_WEEKS = 520
UTC = dt.timezone.utc


class Invalid(ValueError):
    pass


def require(condition):
    if not condition:
        raise Invalid("Unsupported or invalid input. Use a documented Waylog export or aggregate.")


def keys(obj, expected):
    require(type(obj) is dict and set(obj) == set(expected))


def integer(value, low, high):
    require(type(value) is int and low <= value <= high)
    return value


def number(value, low, high):
    require(type(value) in (int, float) and math.isfinite(value) and low <= value <= high)
    return float(value)


def duplicate_free(pairs):
    obj = {}
    for key, value in pairs:
        require(key not in obj)
        obj[key] = value
    return obj


def read_text(path, limit=MAX_BYTES):
    with os.fdopen(os.open(path, os.O_RDONLY | os.O_NONBLOCK), "rb") as f:
        require(stat.S_ISREG(os.fstat(f.fileno()).st_mode))
        data = f.read(limit + 1)
    require(len(data) <= limit)
    return data.decode("utf-8-sig")


def load_json(path, limit=MAX_BYTES):
    return json.loads(read_text(path, limit), object_pairs_hook=duplicate_free,
                      parse_constant=lambda _: require(False))


def timestamp(value):
    require(type(value) is str and len(value) <= 40)
    parsed = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    require(parsed.tzinfo is not None and parsed.utcoffset() == dt.timedelta(0))
    return parsed.astimezone(UTC)


def week_of(t):
    return (t.date() - dt.timedelta(days=t.weekday())).isoformat()


def point_time(ms):
    return dt.datetime.fromtimestamp(ms / 1000, UTC)


def haversine(a, b):
    phi, psi = math.radians(a[2]), math.radians(b[2])
    dphi, dlon = psi - phi, math.radians(b[3] - a[3])
    h = math.sin(dphi / 2) ** 2 + math.cos(phi) * math.cos(psi) * math.sin(dlon / 2) ** 2
    return 6371000 * 2 * math.asin(math.sqrt(min(1.0, max(0.0, h))))


def route_rows(path):
    obj = load_json(path)
    require(type(obj) is dict and set(obj) <= {
        "schemaVersion", "exportedAtUtc", "requestedIntervalSeconds",
        "coordinateSystem", "range", "points", "pointCount"
    })
    require(type(obj.get("schemaVersion")) is int and obj["schemaVersion"] == 1)
    require(obj.get("coordinateSystem", "WGS84") == "WGS84")
    points = obj.get("points")
    require(type(points) is list and len(points) <= MAX_ROWS)
    require(integer(obj.get("pointCount", len(points)), 0, MAX_ROWS) == len(points))
    default = integer(5 if obj.get("requestedIntervalSeconds") is None else obj["requestedIntervalSeconds"], 1, 3600)
    weeks = defaultdict(lambda: [0.0, 0.0, 0])
    prev = None
    allowed = {"id", "sessionId", "timestampMs", "timestampUtc", "timestampLocal",
               "latitude", "longitude", "accuracyMeters", "altitudeMeters",
               "speedMetersPerSecond", "bearingDegrees", "intervalSeconds",
               "segmentStart", "breakBefore", "localSteps"}
    for p in points:
        require(type(p) is dict and set(p) <= allowed)
        t = integer(p.get("timestampMs"), 0, 253402300799000)
        session = integer(p.get("sessionId"), 0, 2**63 - 1)
        lat, lon = number(p.get("latitude"), -90, 90), number(p.get("longitude"), -180, 180)
        interval = integer(default if p.get("intervalSeconds") is None else p["intervalSeconds"], 1, 3600)
        for flag in ("breakBefore", "segmentStart"):
            require(p.get(flag) is None or type(p[flag]) is bool)
        current = (t, session, lat, lon, interval)
        week = week_of(point_time(t))
        weeks[week]  # observed even if no connected leg
        require(len(weeks) <= MAX_WEEKS)
        if prev is not None:
            gap = t - prev[0]
            require(gap >= 0)
            # Match Waylog's continuity rules; exclude zero-time legs and week
            # crossings instead of reallocating a gap or a partial leg.
            if (session == prev[1] and 0 < gap <= max(30000, 2500 * max(interval, prev[4]))
                    and not p.get("breakBefore") and not p.get("segmentStart")
                    and week == week_of(point_time(prev[0]))):
                meters = haversine(prev, current)
                if meters <= max(150, gap * .4):
                    w = weeks[week]
                    w[0] += meters / 1000
                    w[1] += gap / 60000
                    w[2] += 1
        prev = current
    return weeks


CSV_FIELDS = ["start_utc", "end_utc", "activity", "purpose", "miles", "kilometers", "duration_seconds"]
def mileage_rows(path):
    reader = csv.DictReader(io.StringIO(read_text(path), newline=""), strict=True)
    require(reader.fieldnames == CSV_FIELDS)
    weeks = defaultdict(lambda: [0.0, 0.0, 0])
    previous_end = None
    for n, row in enumerate(reader, 1):
        require(n <= MAX_ROWS and set(row) == set(CSV_FIELDS) and all(v is not None for v in row.values()))
        start, end = timestamp(row["start_utc"]), timestamp(row["end_utc"])
        require(end >= start and (previous_end is None or start >= previous_end))
        previous_end = end
        require(re.fullmatch(r"[0-9]{1,10}(?:\.[0-9]{1,4})?", row["kilometers"]) is not None)
        require(re.fullmatch(r"[0-9]{1,10}(?:\.[0-9]{1,4})?", row["miles"]) is not None)
        km = number(float(row["kilometers"]), 0, 100000)
        miles = number(float(row["miles"]), 0, 100000)
        require(abs(km - miles * 1.609344) <= 0.0002)
        require(re.fullmatch(r"[0-9]{1,10}", row["duration_seconds"]) is not None)
        seconds = integer(int(row["duration_seconds"]), 0, 7 * 86400)
        require(abs((end - start).total_seconds() - seconds) < 1.001)
        week = week_of(start)
        # Waylog trip rows are indivisible; assign whole trip to its UTC start week.
        w = weeks[week]
        w[0] += km
        w[1] += seconds / 60
        w[2] += 1
        require(len(weeks) <= MAX_WEEKS)
    return weeks


def summary(raw):
    return {"distance_km": round(raw[0], 1), "duration_minutes": round(raw[1]), "samples": raw[2]}


def cohort(path):
    weeks = mileage_rows(path)
    total = [sum(row[i] for row in weeks.values()) for i in range(3)]
    require(total[2] >= 3)  # no single individual trip comparisons
    return summary(total)


def battery(path):
    inputs = load_json(path, 65536)
    require(type(inputs) is list and 1 <= len(inputs) <= 12)
    rows = []
    for item in inputs:
        keys(item, {"interval_seconds", "tracking_hours", "phone_drain_pct", "baseline_pct_per_hour"})
        secs = integer(item["interval_seconds"], 1, 3600)
        hours = number(item["tracking_hours"], 1, 168)
        drain = number(item["phone_drain_pct"], 0, 100)
        baseline = item["baseline_pct_per_hour"]
        rows.append({"interval_seconds": secs, "tracking_hours": round(hours, 1),
                     "phone_drain_pct_per_hour": round(drain / hours, 1),
                     "baseline_pct_per_hour": None if baseline is None else round(number(baseline, 0, 100), 1)})
    require(len({r["interval_seconds"] for r in rows}) == len(rows))
    return sorted(rows, key=lambda r: r["interval_seconds"])


def redact(source, kind, commute=None, battery_path=None):
    grouped = route_rows(source) if kind == "route" else mileage_rows(source)
    if commute is not None:
        require(not os.path.samefile(commute[0], commute[1]))
    result = {"format": FORMAT, "schema_version": 1, "source": kind,
              "weeks": [{"week_start_utc": date, **summary(vals)} for date, vals in sorted(grouped.items()) if vals[2] >= 3],
              "commute_comparison": None if commute is None else [cohort(x) for x in commute],
              "battery_intervals": None if battery_path is None else battery(battery_path)}
    return validate(result)


def check_stats(row):
    km = number(row["distance_km"], 0, 1000000)
    minutes = integer(row["duration_minutes"], 0, 10**8)
    samples = integer(row["samples"], 0, MAX_ROWS)
    require(round(km, 1) == km)
    require(samples >= 3)


def validate(obj):
    keys(obj, {"format", "schema_version", "source", "weeks", "commute_comparison", "battery_intervals"})
    require(obj["format"] == FORMAT and type(obj["schema_version"]) is int and obj["schema_version"] == 1)
    require(obj["source"] in ("route", "mileage"))
    require(type(obj["weeks"]) is list and len(obj["weeks"]) <= MAX_WEEKS)
    last = None
    for row in obj["weeks"]:
        keys(row, {"week_start_utc", "distance_km", "duration_minutes", "samples"})
        date = row["week_start_utc"]
        require(type(date) is str and re.fullmatch(r"\d{4}-\d{2}-\d{2}", date) is not None)
        require(dt.date.fromisoformat(date).weekday() == 0 and (last is None or date > last))
        check_stats(row)
        last = date
    require(sum(r["samples"] for r in obj["weeks"]) <= MAX_ROWS)
    groups = obj["commute_comparison"]
    if groups is not None:
        require(type(groups) is list and len(groups) == 2)
        for row in groups:
            keys(row, {"distance_km", "duration_minutes", "samples"})
            check_stats(row)
            require(row["samples"] >= 3)
    rates = obj["battery_intervals"]
    if rates is not None:
        require(type(rates) is list and 1 <= len(rates) <= 12)
        previous = 0
        for row in rates:
            keys(row, {"interval_seconds", "tracking_hours", "phone_drain_pct_per_hour", "baseline_pct_per_hour"})
            secs = integer(row["interval_seconds"], 1, 3600)
            require(secs > previous)
            previous = secs
            for k, lo, hi in (("tracking_hours", 1, 168), ("phone_drain_pct_per_hour", 0, 100)):
                v = number(row[k], lo, hi)
                require(round(v, 1) == v)
            if row["baseline_pct_per_hour"] is not None:
                v = number(row["baseline_pct_per_hour"], 0, 100)
                require(round(v, 1) == v)
    return obj


def report(obj):
    validate(obj)
    source = obj["source"]
    kind = "Connected GPS legs (recorded time, not driving time)" if source == "route" else "Waylog-classified mileage trip rows (not necessarily driving)"
    lines = ["# Waylog Insights — redacted aggregate", "", kind + ".", "",
             "| UTC week starting | km | mi | minutes | samples |", "|---|---:|---:|---:|---:|"]
    for row in obj["weeks"]:
        km = row["distance_km"]
        lines.append(f'| {row["week_start_utc"]} | {km:.1f} | {km / 1.609344:.1f} | {row["duration_minutes"]} | {row["samples"]} |')
    if not obj["weeks"]:
        lines.append("No weeks with at least three samples in this export.")
    if len(obj["weeks"]) >= 2:
        prior, current = obj["weeks"][-2:]
        if (dt.date.fromisoformat(current["week_start_utc"]) - dt.date.fromisoformat(prior["week_start_utc"])).days == 7:
            lines.append(f'Latest versus previous adjacent observed week: {current["distance_km"] - prior["distance_km"]:+.1f} km, {current["duration_minutes"] - prior["duration_minutes"]:+d} minutes. Both weeks may be incomplete.')
        else:
            lines.append("Latest two observed weeks are not adjacent; no week-over-week change calculated.")
    lines.extend(["", "Weeks may be partial; weeks with fewer than three samples are omitted. Absent weeks are not zeros. Distance and duration are rounded.",
                  "", "## Selected commute cohorts"])
    if obj["commute_comparison"] is None:
        lines.append("Not provided. No commute location or route inferred.")
    else:
        for name, row in zip(("A", "B"), obj["commute_comparison"]):
            n = row["samples"]
            lines.append(f'{name}: {n} trip rows; mean {row["distance_km"] / n:.1f} km, {row["duration_minutes"] / n:.1f} min.')
        a, b = obj["commute_comparison"]
        difference = b["duration_minutes"] / b["samples"] - a["duration_minutes"] / a["samples"]
        lines.append(f"B minus A mean duration: {difference:+.1f} min. Selected cohorts only; not an inferred commute.")
    lines.extend(["", "## Battery measurements"])
    if obj["battery_intervals"] is None:
        lines.append("Not available in route/mileage exports.")
    else:
        for row in obj["battery_intervals"]:
            baseline = row["baseline_pct_per_hour"]
            extra = "" if baseline is None else f'; change vs entered baseline {row["phone_drain_pct_per_hour"] - baseline:+.1f} percentage points/hour'
            lines.append(f'{row["interval_seconds"]} s: {row["tracking_hours"]:.1f} h; whole-phone drain {row["phone_drain_pct_per_hour"]:.1f} percentage points/hour{extra}.')
        lines.append("User-entered observations, not direct app power measurements. Screen, reception and other apps may confound comparisons.")
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)
    red = sub.add_parser("redact", help="Run locally only. Write a new aggregate; never overwrite.")
    red.add_argument("source", type=Path)
    red.add_argument("output", type=Path)
    red.add_argument("--kind", choices=("route", "mileage"), required=True)
    red.add_argument("--commute", type=Path, nargs=2, metavar=("A", "B"))
    red.add_argument("--battery", type=Path)
    for cmd in ("validate", "report"):
        sub.add_parser(cmd).add_argument("aggregate", type=Path)
    args = parser.parse_args()
    try:
        if args.cmd == "redact":
            data = redact(args.source, args.kind, args.commute, args.battery)
            text = json.dumps(data, indent=2, allow_nan=False) + "\n"
            # Exclusive creation and owner-only permission; don't echo raw paths or data.
            fd = os.open(args.output, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                f.write(text)
            print("Created aggregate. Review it before sharing.")
        else:
            data = validate(load_json(args.aggregate, 512 * 1024))
            print("Valid aggregate." if args.cmd == "validate" else report(data), end="\n" if args.cmd == "validate" else "")
    except (OSError, ValueError, TypeError, KeyError, OverflowError, RecursionError, csv.Error):
        parser.exit(2, "Rejected: input is invalid, unsupported, or output already exists. No raw values printed.\n")


if __name__ == "__main__":
    main()
