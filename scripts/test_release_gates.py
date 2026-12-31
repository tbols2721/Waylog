import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("release_metadata", ROOT / "scripts/release-metadata.py")
metadata = importlib.util.module_from_spec(spec)
spec.loader.exec_module(metadata)


class ReleaseMetadata(unittest.TestCase):
    def test_version_and_downgrade(self):
        name, code = metadata.metadata(ROOT)
        self.assertGreater(code, 0)
        self.assertEqual(metadata.candidate(ROOT, "v" + name), (name, code, False))
        with self.assertRaises(ValueError):
            metadata.candidate(ROOT, "v999999.0.0")
        with self.assertRaises(ValueError):
            metadata.candidate(ROOT, "v01.0.0")
        self.assertTrue(metadata.candidate(ROOT, "v0.0.0")[2])

    def test_mismatched_targets(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ["app/build.gradle", "ios/Waylog.xcodeproj/project.pbxproj"]:
                dest = root / name
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_text((ROOT / name).read_text())
            proj = root / "ios/Waylog.xcodeproj/project.pbxproj"
            name, _ = metadata.metadata(ROOT)
            proj.write_text(proj.read_text().replace("MARKETING_VERSION = " + name, "MARKETING_VERSION = 999.0.0", 1))
            with self.assertRaises(ValueError):
                metadata.metadata(root)


class ApkGate(unittest.TestCase):
    # Stub Android tools to exercise fail-closed shell paths without real signing material.
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name)
        self.tools = self.path / "build-tools/35.0.0"
        self.tools.mkdir(parents=True)
        for name, code in {
            "aapt": 'cat "$3.meta"',
            "zipalign": '[[ ! -e "$3.badalign" ]]',
            "apksigner": '''apk="${@: -1}"
[[ -f "$apk.cert" ]] || exit 1
if [[ "$*" == *--print-certs* ]]; then cat "$apk.cert"; fi''',
        }.items():
            f = self.tools / name
            f.write_text("#!/bin/bash\n" + code + "\n")
            f.chmod(0o755)
        self.old = self.path / "old.apk"
        self.new = self.path / "new.apk"
        self.old.touch()
        self.new.touch()
        self.info(self.old, 9, "2.1.0")
        self.info(self.new, 10, "2.2.0")
        self.cert(self.old, "a")
        self.cert(self.new, "a")

    def info(self, path, code, version, package="app.waylog.tracker"):
        Path(str(path) + ".meta").write_text(f"package: name='{package}' versionCode='{code}' versionName='{version}'\n")

    def cert(self, path, letter):
        Path(str(path) + ".cert").write_text("Signer #1 certificate SHA-256 digest: " + letter * 64 + "\n")

    def run_gate(self, mode="signed"):
        return subprocess.run(["bash", str(ROOT / "scripts/verify-release-apk.sh"), str(self.old), str(self.new), "2.2.0", "10", mode], env={**os.environ, "ANDROID_HOME": str(self.path)}, capture_output=True, text=True)

    def test_same_identity(self):
        r = self.run_gate()
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_wrong_key(self):
        self.cert(self.new, "b")
        self.assertNotEqual(self.run_gate().returncode, 0)

    def test_downgrade(self):
        self.info(self.old, 10, "2.1.0")
        self.assertNotEqual(self.run_gate().returncode, 0)

    def test_wrong_package(self):
        self.info(self.new, 10, "2.2.0", "app.waylog.tracker.debug")
        self.assertNotEqual(self.run_gate().returncode, 0)

    def test_unsigned_candidate(self):
        self.assertNotEqual(self.run_gate("unsigned").returncode, 0)
        Path(str(self.new) + ".cert").unlink()
        self.assertEqual(self.run_gate("unsigned").returncode, 0)
        self.assertNotEqual(self.run_gate("signed").returncode, 0)

    def test_alignment(self):
        Path(str(self.new) + ".badalign").touch()
        self.assertNotEqual(self.run_gate().returncode, 0)

    def test_multiple_signers(self):
        p = Path(str(self.new) + ".cert")
        p.write_text(p.read_text() + "Signer #2 certificate SHA-256 digest: " + "b" * 64 + "\n")
        self.assertNotEqual(self.run_gate().returncode, 0)


if __name__ == "__main__":
    unittest.main()
