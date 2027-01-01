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
        doc={"version":"2.1.0","runs":[{"tool":{"driver":{"name":"CodeQL","rules":[{"id":"test/rule","properties":props}]}},"results":[{"ruleId":"test/rule"}] if results else []}]}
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
        doc={"version":"2.1.0","runs":[{"tool":{"driver":driver,"extensions":extensions},"results":[result]}]}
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

    def scan(self, doc):
        (self.root/"scan.sarif").write_text(json.dumps(doc))
        return m.check(self.root)

    def extension_result(self):
        driver={"name":"CodeQL","rules":[{"id":"sample/rule","properties":{"security-severity":"3.0"},
                                        "defaultConfiguration":{"level":"note"}}]}
        rule={"id":"sample/rule","properties":{"security-severity":"3.0"},"defaultConfiguration":{"level":"error"}}
        result={"ruleId":"sample/rule","ruleIndex":0,
                "rule":{"index":0,"toolComponent":{"index":0}}}
        doc={"version":"2.1.0","runs":[{"tool":{"driver":driver,"extensions":[{"rules":[rule]}]},"results":[result]}]}
        return doc, rule, result

    def test_effective_default_and_explicit_precedence(self):
        doc, rule, result=self.extension_result()
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        result["kind"]="fail"
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        result["level"]="warning"
        self.assertEqual(self.scan(doc),(1,[]))
        result["level"]="error"
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        # Explicit error cannot be hidden by an inconsistent result kind.
        for kind in ("pass","notApplicable","nonsense"):
            result["kind"]=kind
            with self.assertRaises(ValueError): self.scan(doc)
        result["kind"]="fail"
        result["level"]="invalid"
        with self.assertRaises(ValueError): self.scan(doc)

    def test_effective_error_without_security_score(self):
        doc, rule, result=self.extension_result()
        rule["properties"]={"tags":["quality"]}
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        rule["properties"]={"tags":["security"]}
        with self.assertRaises(ValueError): self.scan(doc)

    def test_effective_component_identity_and_invocation_override(self):
        doc, rule, result=self.extension_result()
        run=doc["runs"][0]
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        result["provenance"]={"invocationIndex":0}
        run["invocations"]=[{"ruleConfigurationOverrides":[
            {"descriptor":{"index":0},"configuration":{"level":"error"}},
            {"descriptor":{"index":0,"toolComponent":{"index":0}},"configuration":{"level":"note"}}
        ]}]
        self.assertEqual(self.scan(doc),(1,[]))
        run["invocations"][0]["ruleConfigurationOverrides"][1]["configuration"]["level"]="error"
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        result["level"]="warning"
        self.assertEqual(self.scan(doc),(1,[]))
        del result["level"]
        result["provenance"]["invocationIndex"]=5
        with self.assertRaises(ValueError): self.scan(doc)

    def test_missing_override_level_and_ambiguity(self):
        doc, rule, result=self.extension_result()
        run=doc["runs"][0]
        result["provenance"]={"invocationIndex":0}
        override={"descriptor":{"index":0,"toolComponent":{"index":0}},"configuration":{"enabled":True}}
        run["invocations"]=[{"ruleConfigurationOverrides":[override]}]
        self.assertEqual(self.scan(doc),(1,[("sample/rule","error")]))
        rule["defaultConfiguration"]={"level":"note"}
        self.assertEqual(self.scan(doc),(1,[]))
        run["invocations"][0]["ruleConfigurationOverrides"].append(override)
        with self.assertRaises(ValueError): self.scan(doc)

    def test_error_notification_and_incomplete_scan_fail(self):
        doc, rule, result=self.extension_result()
        run=doc["runs"][0]
        run["invocations"]=[{"toolConfigurationNotifications":[{"level":"error"}]}]
        with self.assertRaises(ValueError): self.scan(doc)
        run["invocations"]=[]
        del run["results"]
        with self.assertRaises(ValueError): self.scan(doc)

    def test_existing_high_score_remains_blocked_even_nonfail_kind(self):
        doc, rule, result=self.extension_result()
        rule["properties"]["security-severity"]="7.0"
        result["kind"]="pass"
        self.assertEqual(self.scan(doc),(1,[("sample/rule",7.0)]))
        # Invalid descriptor default and malformed metadata never become a clean result.
        result["kind"]="fail"
        rule["defaultConfiguration"]={"level":"no-such-level"}
        with self.assertRaises(ValueError): self.scan(doc)
