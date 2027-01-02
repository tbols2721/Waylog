"""Release notes and packaged changelog contract; entirely synthetic negative fixtures."""
import copy
import importlib.util
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("waylog_changelog",ROOT/"scripts/changelog.py")
changelog=importlib.util.module_from_spec(spec)
spec.loader.exec_module(changelog)

class ChangelogTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root=Path(self.tmp.name)
        for name in (str(changelog.CATALOG),"scripts/release-metadata.py","app/build.gradle","ios/Waylog.xcodeproj/project.pbxproj"):
            path=self.root/name
            path.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(ROOT/name,path)
        self.payload=json.loads((self.root/changelog.CATALOG).read_bytes())

    def reject(self, mutate):
        doc=copy.deepcopy(self.payload)
        mutate(doc)
        (self.root/changelog.CATALOG).write_text(json.dumps(doc))
        with self.assertRaises((ValueError,TypeError)):
            changelog.load(self.root)

    def test_invalid_entries_fail_closed(self):
        self.reject(lambda d:d.update(schema=True))
        self.reject(lambda d:d["releases"].insert(1,copy.deepcopy(d["releases"][0])))
        self.reject(lambda d:d["releases"].reverse())
        self.reject(lambda d:d["releases"][0].update(version="999.0.0"))
        self.reject(lambda d:d["releases"][0].update(date="2027-02-30"))
        self.reject(lambda d:d["releases"][0]["changes"][0].update(platforms=["ios","ios"]))
        self.reject(lambda d:d["releases"][0]["changes"][0].update(platforms=["future-platform"]))
        self.reject(lambda d:d["releases"][0]["changes"][0].update(text="<script>bad</script>"))
        for invalid in ("https://example.invalid","HTTPS://example.invalid","HTTPS:example.invalid","http:example.invalid",
                        "javascript:example","JavaScript:example","data:text/plain,example","file:example",
                        "ftp:example","sftp:example","tel:5550100","sms:5550100","vbscript:example","www.example.invalid",
                        "**bold**","_italic_","[link](file)","@somebody","text\u202espoof",
                        "text\u007f","text\u0085","text\ud800","text\u2028new row",
                        "text\u200b","mailto:sample@example.invalid"):
            with self.subTest(invalid=repr(invalid)):
                self.reject(lambda d:d["releases"][0]["changes"][0].update(text=invalid))
        valid=copy.deepcopy(self.payload)
        valid["releases"][0]["changes"][0]["text"]="What's new in Data & privacy."
        (self.root/changelog.CATALOG).write_text(json.dumps(valid))
        self.assertEqual(changelog.load(self.root)[0]["changes"][0]["text"],"What's new in Data & privacy.")
        self.reject(lambda d:d["releases"][0].update(changes=[]))
        self.reject(lambda d:d["releases"][0]["changes"][0].update(text="x"*501))

    def test_duplicate_members_and_size_bound(self):
        raw=(ROOT/changelog.CATALOG).read_text()
        for text in (raw.replace('"schema": 1','"schema": 1, "schema": 1'),raw+" "*65537):
            (self.root/changelog.CATALOG).write_text(text)
            with self.assertRaises(ValueError): changelog.load(self.root)

    def test_exact_render_and_actual_release_cli(self):
        rows=changelog.load()
        self.assertEqual((ROOT/"CHANGELOG.md").read_bytes(),changelog.markdown(rows).encode())
        self.assertEqual((ROOT/"viewer/whats-new.html").read_bytes(),changelog.viewer(rows).encode())
        run=lambda *args:subprocess.run([sys.executable,"-B",str(ROOT/"scripts/changelog.py"),*args],capture_output=True,text=True)
        self.assertEqual(run("--check").returncode,0)
        result=run("--release-notes",rows[0]["version"])
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertTrue(result.stdout.startswith(changelog.markdown(rows[:1])))
        self.assertIn("not a signed installable app",result.stdout)
        self.assertIn("precise locations",result.stdout)
        self.assertIn("map-tile requests reveal the viewed area",result.stdout)
        self.assertNotIn("## 2.3.2",result.stdout)
        self.assertNotEqual(run("--release-notes","0.0.0").returncode,0)
        self.assertIn('path = "Help/changelog.json"',(ROOT/"ios/Waylog.xcodeproj/project.pbxproj").read_text())
        workflow=(ROOT/".github/workflows/release.yml").read_text()
        self.assertIn('--release-notes "$VERSION" > "$RUNNER_TEMP/waylog-release-notes.md"',workflow)
        self.assertIn('--notes-file "$RUNNER_TEMP/waylog-release-notes.md"',workflow)
        self.assertNotIn("--generate-notes",workflow)

    def test_real_local_viewer_server_and_no_cross_scope(self):
        server=subprocess.Popen([sys.executable,str(ROOT/"viewer/Waylog.py"),"--no-browser"],stdout=subprocess.PIPE,text=True)
        try:
            import urllib.request
            url=server.stdout.readline().split()[1]
            with urllib.request.urlopen(url+"whats-new.html",timeout=4) as response:
                self.assertEqual(response.headers.get_content_type(),"text/html")
                self.assertEqual(response.headers["Cache-Control"],"no-store")
                body=response.read()
                self.assertEqual(body,(ROOT/"viewer/whats-new.html").read_bytes())
                self.assertNotIn(b"Spatial &amp; safety",body)
                self.assertNotIn(b"<script",body)
            with self.assertRaises(urllib.error.HTTPError) as result:
                urllib.request.urlopen(url+"../ios/Waylog/Help/changelog.json",timeout=4)
            self.assertEqual(result.exception.code,404)
        finally:
            server.terminate()
            server.wait(timeout=5)
            server.stdout.close()

if __name__=="__main__": unittest.main()
