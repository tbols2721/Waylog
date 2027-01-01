import importlib.util, json, tempfile, unittest
from pathlib import Path
spec=importlib.util.spec_from_file_location("scanner",Path(__file__).with_name("check-sarif.py"))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class SarifTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory();self.addCleanup(self.temp.cleanup);self.root=Path(self.temp.name)
    def write(self, score, results=True):
        props={"tags":["security"]}
        if score is not None: props["security-severity"]=score
        doc={"runs":[{"tool":{"driver":{"rules":[{"id":"test/rule","properties":props}]}},"results":[{"ruleId":"test/rule"}] if results else []}]}
        (self.root/"scan.sarif").write_text(json.dumps(doc))
    def test_no_results(self):
        self.write("9.0",False);self.assertEqual(m.check(self.root),(0,[]))
    def test_high_medium_boundary(self):
        self.write("7.0");self.assertEqual(m.check(self.root),(1,[("test/rule",7.0)]))
        self.write("6.9");self.assertEqual(m.check(self.root),(1,[]))
    def test_missing_unscored_and_bad_scores(self):
        with self.assertRaises(ValueError):m.check(self.root)
        for score in [None,"NaN","11"]:
            self.write(score)
            with self.assertRaises(ValueError):m.check(self.root)
