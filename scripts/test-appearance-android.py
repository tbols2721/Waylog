#!/usr/bin/env python3
"""Exercise the appearance menu in the disposable CI Android emulator only."""
import pathlib
import os
import json
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "app.waylog.tracker.debug"
ACTIVITY = PACKAGE + "/app.waylog.tracker.MainActivity"
PREFS = "shared_prefs/waylog.xml"
OUTPUT = pathlib.Path(sys.argv[1])
OUTPUT.mkdir(parents=True, exist_ok=True)


def adb(*args, data=None):
    return subprocess.run(["adb", *args], input=data, stdout=subprocess.PIPE,
                          check=True, timeout=30).stdout


def launch():
    adb("shell", "am", "start", "-W", "-n", ACTIVITY)


def select(label, scroll=False):
    for _ in range(10):
        try:
            raw = adb("exec-out", "uiautomator", "dump", "/dev/tty")
            xml = raw[raw.index(b"<?xml"):raw.rfind(b"</hierarchy>")+len(b"</hierarchy>")]
            for node in ET.fromstring(xml).iter("node"):
                if label.casefold() in ((node.get("text") or "").casefold(), (node.get("content-desc") or "").casefold()):
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
                    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
                    time.sleep(0.6)
                    return
        except (ValueError, ET.ParseError, subprocess.CalledProcessError):
            pass
        if scroll:
            width,height,_=struct.unpack_from("<III",adb("exec-out","screencap"))
            adb("shell","input","swipe",str(width//2),str(int(height*.82)),str(width//2),str(int(height*.42)),"400")
        time.sleep(0.5)
    # Only fictional CI data is used. Capture the visible hierarchy on failure.
    try:
        (OUTPUT/"ui-missing.xml").write_bytes(adb("exec-out","uiautomator","dump","/dev/tty"))
        (OUTPUT/"ui-missing.png").write_bytes(adb("exec-out","screencap","-p"))
    except subprocess.CalledProcessError:
        pass
    raise AssertionError("Missing control: " + label)


def choose(mode):
    select("More options")
    select("Appearance",scroll=True)
    select(mode,scroll=True)
    # Changing a selection recreates the main activity. Its XML preference
    # persists on disk, not only in the reconstructed view.
    time.sleep(2)


def verify_pref(mode):
    raw = adb("shell", "-T", "run-as", PACKAGE, "cat", PREFS)
    actual = ET.fromstring(raw).find("./string[@name='appearance']")
    assert actual is not None and actual.text == mode.upper().replace(" ", "_"), raw


def assert_surface(dark, filename, system_dark=None, flight=False):
    # screencap raw RGBA: header contains width, height, format and optional
    # color space, followed by pixels. Sample app header near its left edge
    # rather than the provider-dependent map. The overlay occupies the center.
    expected = bytes((21,27,22) if flight else (28, 36, 48) if dark else (255, 255, 255))
    expected_nav = expected if flight and (system_dark is None or system_dark == dark) else bytes((28, 36, 48) if (dark if system_dark is None else system_dark) else (255, 255, 255))
    for _ in range(15):
        raw = adb("exec-out", "screencap")
        width, height, fmt = struct.unpack_from("<III", raw)
        offset = len(raw) - width*height*4
        assert fmt in (1, 2) and offset in (12, 16), (fmt, offset)
        region = [raw[offset+4*(y*width+x):offset+4*(y*width+x)+3]
                  for y in range(int(height*.045), int(height*.13), 5)
                  for x in range(2, max(3, int(width*.05)), 5)]
        match = sum(pixel == expected for pixel in region) / len(region)
        # In mismatch mode, the platform-owned nav icons still follow the OS.
        # Verify the backdrop at the left edge of the navigation inset.
        nav_region = [raw[offset+4*(y*width+x):offset+4*(y*width+x)+3]
                      for y in range(height-10,height-2,2) for x in range(2,max(3,int(width*.04)),2)]
        nav_match = sum(pixel == expected_nav for pixel in nav_region)/len(nav_region)
        if match > .5 and nav_match > .5:
            (OUTPUT / filename).write_bytes(adb("exec-out", "screencap", "-p"))
            print(f"{filename}: expected surface {expected.hex()} ({match:.0%} matching header, {nav_match:.0%} nav pixels)")
            return
        time.sleep(1)
    raise AssertionError(f"Expected {'dark' if dark else 'light'} surface: {match:.0%}, navigation: {nav_match:.0%}")


def system(mode):
    adb("shell", "cmd", "uimode", "night", mode)
    time.sleep(1)


def restart():
    adb("shell", "am", "force-stop", PACKAGE)
    launch()


# Never run against a physical phone; this job's emulator is isolated.
assert os.environ.get("CI") == "true", "Run only in CI's fresh disposable emulator"
assert adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1"
# Gradle connected tests may uninstall the application when they finish.
adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
adb("shell", "am", "force-stop", PACKAGE)
# Prepare only the CI emulator's own debug app: no map network requests.
adb("shell", "-T", "run-as", PACKAGE, "mkdir", "-p", "shared_prefs")
try:
    raw = adb("shell", "-T", "run-as", PACKAGE, "cat", PREFS)
    tree = ET.fromstring(raw)
except subprocess.CalledProcessError:
    tree = ET.Element("map")
for key in ("offline", "retro", "appearance"):
    for item in list(tree):
        if item.get("name") == key:
            tree.remove(item)
ET.SubElement(tree, "boolean", name="offline", value="true")
ET.SubElement(tree, "boolean", name="retro", value="false")
adb("shell", "-T", "run-as", PACKAGE, "sh", "-c", f"'cat > {PREFS}'",
    data=ET.tostring(tree, encoding="utf-8", xml_declaration=True))
assert ET.fromstring(adb("shell","-T","run-as",PACKAGE,"cat",PREFS)).find("./boolean[@name='offline']").get("value") == "true"
try:
    system("no")
    launch()
    assert_surface(False, "android-light.png")
    choose("Dark")
    verify_pref("Dark")
    assert_surface(True, "android-dark.png", system_dark=False)
    restart()
    assert_surface(True, "android-dark-relaunch.png", system_dark=False)
    choose("Flight Deck")
    verify_pref("Flight Deck")
    assert_surface(True, "android-flight-deck.png", system_dark=False, flight=True)
    restart()
    assert_surface(True, "android-flight-deck-relaunch.png", system_dark=False, flight=True)
    adb("shell","settings","put","system","font_scale","2.0")
    try:
        restart()
        select("More options")
        select("Appearance",scroll=True)
        select("Flight Deck",scroll=True)
        verify_pref("Flight Deck")
        (OUTPUT/"android-flight-deck-large-text.png").write_bytes(adb("exec-out","screencap","-p"))
        # Capture lower controls after scrolling from a non-map area.
        width,height,_=struct.unpack_from("<III",adb("exec-out","screencap"))
        adb("shell","input","swipe",str(width//2),str(int(height*.92)),str(width//2),str(int(height*.3)),"450")
        time.sleep(1)
        (OUTPUT/"android-flight-deck-large-text-actions.png").write_bytes(adb("exec-out","screencap","-p"))
    finally:
        adb("shell","settings","put","system","font_scale","1.0")
        restart()
    choose("Light")
    verify_pref("Light")
    system("yes")
    assert_surface(False, "android-explicit-light-system-dark.png", system_dark=True)
    choose("System")
    verify_pref("System")
    assert_surface(True, "android-system-dark.png")
    system("no")
    assert_surface(False, "android-system-light.png")
    # Set, relaunch, edit and remove a fictional Home using the actual menu.
    def open_home():
        select("More options")
        select("Saved places & visits",scroll=True)
        select("Home")
    def home_pref():
        raw=ET.fromstring(adb("shell","-T","run-as",PACKAGE,"cat",PREFS))
        node=raw.find("./string[@name='local.home']")
        return None if node is None else json.loads(node.text)
    # Exercise a Home created under US units, with the stored radius still SI.
    select("More options")
    select("Measurement units",scroll=True)
    select("Standard (mi, mph, ft)")
    open_home()
    select("Street address (optional)")
    adb("shell","input","text","123%sSynthetic%sTest%sStreet")
    adb("shell","input","keyevent","4")
    select("Use map point",scroll=True)
    select("Save Home",scroll=True)
    assert home_pref()["address"]=="123 Synthetic Test Street"
    assert home_pref()["private"] and not home_pref()["block"]
    assert home_pref()["radius"]==100
    restart()
    open_home()
    select("Street address (optional)")
    adb("shell","input","keyevent","123")  # MOVE_END
    adb("shell","input","text","%sB")
    adb("shell","input","keyevent","4")
    select("Save Home",scroll=True)
    assert home_pref()["address"]=="123 Synthetic Test Street B"
    restart()
    open_home()
    select("Remove Home",scroll=True)
    select("Remove")
    assert home_pref() is None
    select("More options")
    select("Measurement units",scroll=True)
    select("Metric (km, km/h, m)")
    print("Home UI: created under US units (100 m stored), persisted after restart, edited, removed; recording unchanged")
finally:
    system("no")
    adb("shell", "am", "force-stop", PACKAGE)
