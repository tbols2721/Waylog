#!/usr/bin/env python3
"""Source-only integrity and packaging checks; no device or user data."""
import json
import pathlib
import unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
ASSET=ROOT/"ios/Waylog/Help/help-guide.json"
class HelpGuideTest(unittest.TestCase):
    def test_single_bounded_inventory(self):
        raw=ASSET.read_bytes()
        self.assertLess(len(raw),131072)
        guide=json.loads(raw)
        self.assertEqual(guide["schema"],1)
        articles=guide["articles"]
        self.assertTrue(1<=len(articles)<=80)
        self.assertEqual(len({a["id"] for a in articles}),len(articles))
        for row in articles:
            self.assertEqual(set(row),{"id","group","title","platforms","path","steps","limits","keywords"})
            self.assertTrue(row["platforms"])
            self.assertEqual(set(row["platforms"])-{"android","ios"},set())
            self.assertTrue(all(isinstance(row[k],str) and row[k].strip() for k in ("id","group","title","path","limits","keywords")))
            self.assertTrue(1<=len(row["steps"])<=8)
            self.assertTrue(all(isinstance(s,str) and 0<len(s)<=600 for s in row["steps"]))
            self.assertNotIn("https://",json.dumps(row))
        self.assertEqual({a["id"] for a in articles if "ios" in a["platforms"]}&{"sensor","monitor","smart","radio"},set())
    def test_verified_platform_limits(self):
        rows={a["id"]:a for a in json.loads(ASSET.read_bytes())["articles"]}
        self.assertIn("if notifications are denied",rows["start"]["steps"][2])
        self.assertIn("Enable GPS recording notifications",rows["smart"]["steps"][0])
        self.assertIn("not a paired vehicle",rows["insights"]["limits"])
        self.assertIn("no live cross-device tracking",rows["trouble"]["limits"])
        self.assertIn("not a signed installable app",rows["trouble"]["limits"])
        self.assertIn("including Flight Deck",rows["appearance"]["steps"][2])
        for limit in ("64 MiB","512 MiB","256 sessions"):
            self.assertIn(limit,rows["sensor"]["limits"])
        self.assertIn("30 saved aggregate reports",rows["monitor"]["limits"])
        self.assertEqual(rows["report"]["platforms"],["android"])
        self.assertIn("250 m",rows["report"]["steps"][1])
        self.assertIn("I reviewed this masked preview",rows["report"]["steps"][2])
        self.assertIn("unencrypted",rows["report"]["limits"])
        self.assertEqual(rows["viewer"]["platforms"],["android","ios"])
        self.assertIn("Phone-only privacy/Home definitions do not transfer",rows["viewer"]["limits"])
        self.assertIn("requests identify the area",rows["advanced"]["limits"])
        self.assertIn("5 m to 10 km",rows["checkpoints"]["steps"][1])
    def test_actual_bundle_paths(self):
        self.assertIn("sourceSets.main.assets.srcDir '../ios/Waylog/Help'",(ROOT/"app/build.gradle").read_text())
        project=(ROOT/"ios/Waylog.xcodeproj/project.pbxproj").read_text()
        self.assertIn('path = "Help/help-guide.json"',project)
        self.assertIn('BEE100000000000000000003 /* help-guide.json in Resources */,',project)
        self.assertIn('BEE100000000000000000001 /* HelpGuide.swift in Sources */,',project)
        self.assertEqual(set(ASSET.parent.iterdir()),{ASSET,ASSET.parent/'changelog.json'})
        self.assertEqual(sum("android" in a["platforms"] for a in json.loads(ASSET.read_bytes())["articles"]),29)
        self.assertEqual(sum("ios" in a["platforms"] for a in json.loads(ASSET.read_bytes())["articles"]),16)
if __name__=="__main__": unittest.main()
