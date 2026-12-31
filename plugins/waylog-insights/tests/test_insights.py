import copy
import csv
import datetime as dt
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

PLUGIN = Path(__file__).resolve().parents[1]
SCRIPT = PLUGIN / "skills/waylog-insights/scripts/insights.py"
ROOT = PLUGIN.parents[1]
spec = importlib.util.spec_from_file_location("insights", SCRIPT)
ins = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ins)


class InsightsTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.dir = Path(self.tmp.name)

    def write(self, name, data):
        p = self.dir / name
        p.write_text(json.dumps(data), encoding="utf-8")
        return p

    def cmd(self, *args):
        return subprocess.run([sys.executable, str(SCRIPT), *map(str, args)],
                              capture_output=True, text=True, timeout=10)

    def point(self, offset, i, **kw):
        t = int(dt.datetime(2026, 12, 28, tzinfo=dt.timezone.utc).timestamp() * 1000) + offset * 1000
        return {"timestampMs": t, "sessionId": 987654321, "latitude": 0,
                "longitude": i * .0001, "intervalSeconds": 5, **kw}

    def route(self, points):
        return {"schemaVersion": 1, "coordinateSystem": "WGS84",
                "requestedIntervalSeconds": 5, "pointCount": len(points),
                "points": points}

    def good(self):
        return ins.redact(self.write("raw.json", self.route([self.point(i * 5, i) for i in range(4)])), "route")

    def csvfile(self, name, minutes=10, n=3, start_day=28):
        p = self.dir / name
        with p.open("w", newline="") as f:
            w = csv.writer(f)
            w.writerow(ins.CSV_FIELDS)
            for i in range(n):
                t = dt.datetime(2026, 12, start_day, i, tzinfo=dt.timezone.utc)
                w.writerow([t.isoformat(), (t + dt.timedelta(minutes=minutes)).isoformat(),
                            "secret activity", "secret address", "1.0000", "1.6093", minutes * 60])
        return p

    def test_existing_export_redacts(self):
        output = self.dir / "insights.json"
        result = self.cmd("redact", "--kind", "route", ROOT / "examples/simulated-route.json", output)
        self.assertEqual(result.returncode, 0, result.stderr)
        data = json.loads(output.read_text())
        self.assertEqual(data["weeks"][0]["samples"], 16)
        self.assertEqual(data["weeks"][0]["week_start_utc"], "2026-12-21")
        self.assertEqual(data["weeks"][0]["duration_minutes"], 1)
        self.assertIsNone(data["battery_intervals"])
        self.assertNotIn("latitude", output.read_text())
        self.assertNotIn("timestamp", output.read_text())
        self.assertNotIn("sessionId", output.read_text())
        self.assertEqual(output.stat().st_mode & 0o777, 0o600)
        self.assertEqual(self.cmd("validate", output).returncode, 0)
        report = self.cmd("report", output)
        self.assertEqual(report.returncode, 0, report.stderr)
        self.assertIn("not driving time", report.stdout)
        self.assertIn("Not available", report.stdout)
        original = output.read_bytes()
        self.assertNotEqual(self.cmd("redact", "--kind", "route", ROOT / "examples/simulated-route.json", output).returncode, 0)
        self.assertEqual(output.read_bytes(), original)

    def test_gaps_and_privacy_breaks(self):
        points = [self.point(0, 0), self.point(5, 1), self.point(10, 2), self.point(15, 3),
                  self.point(20, 30, breakBefore=True),
                  self.point(25, 31, segmentStart=True),
                  self.point(80, 32),
                  self.point(85, 1000),
                  self.point(90, 33, sessionId=2)]
        data = ins.redact(self.write("gaps.json", self.route(points)), "route")
        self.assertEqual(data["weeks"][0]["samples"], 3)
        self.assertLess(data["weeks"][0]["distance_km"], .1)
        self.assertEqual(data["weeks"][0]["duration_minutes"], 0)

    def test_cross_week_excluded_and_sparse_suppressed(self):
        pts = [self.point(i*5, i) for i in range(4)]
        pts += [self.point(604795, 6), self.point(604800, 7)]
        data = ins.redact(self.write("cross.json", self.route(pts)), "route")
        self.assertEqual(len(data["weeks"]), 1)
        self.assertEqual(data["weeks"][0]["samples"], 3)

    def test_sparse_route_and_mileage(self):
        raw = self.write("sparse.json", self.route([self.point(0, 0), self.point(5, 1)]))
        self.assertEqual(ins.redact(raw, "route")["weeks"], [])
        self.assertEqual(ins.redact(self.csvfile("sparse.csv", n=2), "mileage")["weeks"], [])

    def test_ios_missing_optional_fields(self):
        pts = [self.point(i*5, i) for i in range(4)]
        for p in pts:
            p.pop("intervalSeconds")
        raw = self.write("ios.json", {"schemaVersion": 1, "points": pts})
        self.assertEqual(ins.redact(raw, "route")["weeks"][0]["samples"], 3)

    def test_mileage_compare_and_battery(self):
        a, b = self.csvfile("a.csv"), self.csvfile("b.csv", minutes=20)
        battery = self.write("battery.json", [
            {"interval_seconds": 5, "tracking_hours": 4, "phone_drain_pct": 16,
             "baseline_pct_per_hour": 2},
            {"interval_seconds": 60, "tracking_hours": 4, "phone_drain_pct": 12,
             "baseline_pct_per_hour": None}])
        output = self.dir / "out.json"
        self.assertEqual(self.cmd("redact", "--kind", "mileage", a, output, "--commute", a, b, "--battery", battery).returncode, 0)
        data = json.loads(output.read_text())
        self.assertEqual(data["weeks"][0]["distance_km"], 4.8)
        self.assertEqual(data["weeks"][0]["duration_minutes"], 30)
        self.assertEqual(data["commute_comparison"][1]["duration_minutes"], 60)
        self.assertEqual(data["battery_intervals"][0]["phone_drain_pct_per_hour"], 4)
        self.assertNotIn("secret", output.read_text())
        report = self.cmd("report", output).stdout
        self.assertIn("+10.0 min", report)
        self.assertIn("+2.0 percentage points/hour", report)
        self.assertIn("not direct app power measurements", report)

    def test_refuse_small_cohort(self):
        a, b = self.csvfile("a.csv", n=2), self.csvfile("b.csv")
        with self.assertRaises(ins.Invalid):
            ins.redact(a, "mileage", [a, b])

    def test_raw_or_archive_report_rejected_without_echo(self):
        raw = self.write("private.json", self.route([self.point(0, 0)]))
        for command in ("report", "validate"):
            result = self.cmd(command, raw)
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(result.stdout, "")
            self.assertNotIn("987654321", result.stderr)
            self.assertNotIn(str(raw), result.stderr)
        archive = self.route([self.point(0, 0)])
        archive["archive"] = {"label": "secret stuff"}
        result = self.cmd("redact", "--kind", "route", self.write("archive.json", archive), self.dir / "out.json")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.dir / "out.json").exists())
        self.assertNotIn("secret", result.stderr)

    def test_bad_raw_variants(self):
        variants = [
            self.route([self.point(0, 0, latitude=91)]),
            self.route([self.point(5, 0), self.point(0, 1)]),
            self.route([self.point(0, 0, intervalSeconds=0)]),
            {**self.route([]), "pointCount": True},
            {**self.route([]), "schemaVersion": 2},
        ]
        for v in variants:
            with self.subTest(v=v):
                with self.assertRaises(ins.Invalid):
                    ins.redact(self.write("bad.json", v), "route")
        f = self.dir / "backup.wlg"
        f.write_bytes(b"encrypted backup bytes")
        result = self.cmd("redact", "--kind", "route", f, self.dir / "out.json")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("encrypted backup bytes", result.stderr)

    def test_bad_mileage_rejected(self):
        f = self.csvfile("bad.csv")
        value = f.read_text().replace("1.6093", "99")
        f.write_text(value)
        with self.assertRaises(ins.Invalid):
            ins.redact(f, "mileage")

    def test_strict_redacted_nested_schema(self):
        good = self.good()
        mutations = [
            lambda x: x.update(home="secret"),
            lambda x: x["weeks"][0].update(latitude=0),
            lambda x: x["weeks"][0].update(samples=True),
            lambda x: x["weeks"][0].update(samples=2),
            lambda x: x["weeks"][0].update(week_start_utc="2026-12-28T01:00:00Z"),
            lambda x: x["weeks"][0].update(week_start_utc="2026-12-29"),
            lambda x: x["weeks"][0].update(distance_km=.12345),
            lambda x: x.update(schema_version=True),
            lambda x: x.update(battery_intervals=[{"interval_seconds":5, "tracking_hours":1, "phone_drain_pct_per_hour":1, "baseline_pct_per_hour":None, "name":"anything"}]),
            lambda x: x.update(commute_comparison=[{"distance_km":1, "duration_minutes":1, "samples":3}])
        ]
        for mutate in mutations:
            obj = copy.deepcopy(good)
            mutate(obj)
            with self.assertRaises((ins.Invalid, ValueError)):
                ins.validate(obj)

    def test_duplicate_and_nonfinite_rejected(self):
        path = self.dir / "duplicate.json"
        path.write_text('{"format":"one","format":"two"}')
        self.assertNotEqual(self.cmd("validate", path).returncode, 0)
        path.write_text('{"some":NaN}')
        self.assertNotEqual(self.cmd("validate", path).returncode, 0)

    def test_checked_in_synthetic_example_matches_cli(self):
        data = ins.redact(ROOT / "examples/simulated-route.json", "route")
        self.assertEqual(data, json.loads((PLUGIN / "examples/simulated-aggregate.json").read_text()))
        self.assertEqual(ins.report(data), (PLUGIN / "examples/simulated-report.md").read_text())

    def test_same_file_commute_rejected(self):
        a = self.csvfile("a.csv")
        with self.assertRaises(ins.Invalid):
            ins.redact(a, "mileage", [a, a])

    def test_manifest_and_marketplace(self):
        plugin = json.loads((PLUGIN / "plugin.json").read_text())
        marketplace = json.loads((ROOT / ".agents/plugins/marketplace.json").read_text())
        self.assertEqual(plugin["$schema"], "https://agent-plugins.org/schemas/1.0.0/plugin.schema.json")
        self.assertEqual(plugin["name"], marketplace["plugins"][0]["name"])
        self.assertEqual(ROOT / marketplace["plugins"][0]["source"]["path"], PLUGIN)
        self.assertTrue((PLUGIN / "skills/waylog-insights/SKILL.md").is_file())
        self.assertFalse((PLUGIN / "mcp.json").exists())


if __name__ == "__main__":
    unittest.main()
