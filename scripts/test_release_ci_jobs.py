import importlib.util
from pathlib import Path
import unittest
p=Path(__file__).with_name("verify-ci-jobs.py")
spec=importlib.util.spec_from_file_location("gate",p)
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class RequiredJobGate(unittest.TestCase):
    def jobs(self, workflow):
        return [{"name":name,"status":"completed","conclusion":"success"} for name in m.REQUIRED[workflow]]
    def test_every_expected_workflow(self):
        for w in m.REQUIRED: self.assertTrue(m.verify(w,{"jobs":self.jobs(w)}))
    def test_missing_duplicate_and_skipped(self):
        jobs=self.jobs("security")
        for bad in [jobs[:-1],jobs+[jobs[0]],jobs[:-1]+[dict(jobs[-1],conclusion="skipped")],jobs[:-1]+[dict(jobs[-1],status="in_progress")]]:
            with self.assertRaises(ValueError): m.verify("security",{"jobs":bad})
