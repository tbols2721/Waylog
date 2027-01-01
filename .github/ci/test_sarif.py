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

    def test_codeql_extension_reference(self):
        # Query-pack descriptors live under tool.extensions (SARIF 2.1.0).
        # A similarly named low-score driver descriptor must never shadow it.
        driver={"name":"CodeQL","rules":[{"id":"java/test","properties":{"security-severity":"2.0"}}]}
        high={"id":"java/test","properties":{"tags":["security"],"security-severity":"8.1"}}
        extensions=[{"name":"codeql/java-queries","rules":[high]}]
        result={"ruleId":"java/test","ruleIndex":0,"rule":{"id":"java/test","index":0,
            "toolComponent":{"name":"codeql/java-queries","index":0}}}
        doc={"runs":[{"tool":{"driver":driver,"extensions":extensions},"results":[result]}]}
        path=self.root/"scan.sarif"
        path.write_text(json.dumps(doc))
        self.assertEqual(m.check(self.root),(1,[("java/test",8.1)]))
        # An invalid component/index/identifier is incomplete, never a clean result.
        for key,bad in [("index",1),("name","other")]:
            original=result["rule"]["toolComponent"][key]
            result["rule"]["toolComponent"][key]=bad
            path.write_text(json.dumps(doc))
            with self.assertRaises(ValueError): m.check(self.root)
            result["rule"]["toolComponent"][key]=original
        result["rule"]["index"]=1
        path.write_text(json.dumps(doc))
        with self.assertRaises(ValueError): m.check(self.root)

    def test_guid_and_id_resolution(self):
        high={"id":"java/test","guid":"synthetic-rule-guid","properties":{"security-severity":"8.0"}}
        tool={"driver":{"rules":[]},"extensions":[{"guid":"synthetic-pack-guid","rules":[high]}]}
        result={"rule":{"guid":"synthetic-rule-guid","toolComponent":{"guid":"synthetic-pack-guid"}}}
        self.assertIs(m.rule_for(tool,result),high)
        tool["extensions"].append(tool["extensions"][0])
        with self.assertRaises(ValueError):m.rule_for(tool,result)
