"""Fail closed unless each required job of the exact gated run succeeded."""
import json, sys
REQUIRED = {
    "android": {
        "Unit tests, lint and APKs",
        "Android 15 storage, backups, exports and appearance",
        "Android 15 recording, Home and Spatial lifecycle",
        "Local viewer in Chrome",
    },
    "ios": {"iphone"},
    "security": {
        "Secret and wrapper checks",
        "Resolved dependency advisories",
        "CodeQL (java-kotlin)",
        "CodeQL (javascript-typescript)",
    },
}
def verify(workflow, payload):
    expected = REQUIRED[workflow]
    jobs = payload["jobs"]
    if not isinstance(jobs, list):
        raise ValueError("Missing job list")
    for name in expected:
        matches = [j for j in jobs if j.get("name") == name]
        if len(matches) != 1 or matches[0].get("status") != "completed" or matches[0].get("conclusion") != "success":
            raise ValueError("Required job not successful: " + name)
    return True
if __name__ == "__main__":
    try:
        verify(sys.argv[1], json.load(sys.stdin))
    except (ValueError, KeyError, TypeError) as err:
        raise SystemExit("Release blocked: " + str(err))
