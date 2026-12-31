#!/usr/bin/env python3
"""Integrated menu lifecycle test: only a fresh disposable CI API35 emulator."""
import os,re,subprocess,time,xml.etree.ElementTree as ET
PACKAGE="app.waylog.tracker.debug"
ACTIVITY=PACKAGE+"/app.waylog.tracker.MainActivity"
SERVICE="app.waylog.tracker.PrivacyMonitorService"
def adb(*args,timeout=35):
    return subprocess.run(["adb",*args],stdout=subprocess.PIPE,check=True,timeout=timeout).stdout.decode(errors="replace")
def shell(*args): return adb("shell",*args)
def wait(predicate,seconds=30):
    end=time.monotonic()+seconds
    while time.monotonic()<end:
        try:
            if predicate():return
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired,ValueError,ET.ParseError):pass
        time.sleep(.7)
    raise AssertionError("Expected state did not arrive")
def view():
    raw=adb("exec-out","uiautomator","dump","/dev/tty")
    return ET.fromstring(raw[raw.index("<?xml"):raw.rfind("</hierarchy>")+len("</hierarchy>")])
def find(label):
    return next((n for n in view().iter("node") if label.casefold() in ((n.get("text")or"").casefold(),(n.get("content-desc")or"").casefold())),None)
def tap(label,scroll=True):
    for _ in range(12):
        try:
            n=find(label)
            if n is not None:
                x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds")))
                shell("input","tap",str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5);return
        except (ValueError,ET.ParseError,subprocess.CalledProcessError):pass
        if scroll:
            sizes=re.findall(r"(\d+)x(\d+)",shell("wm","size"));w,h=map(int,sizes[-1]);shell("input","swipe",str(w//2),str(int(h*.82)),str(w//2),str(int(h*.42)),"400")
        time.sleep(.5)
    raise AssertionError("Missing control "+label)
def launch(): shell("am","start","-W","-n",ACTIVITY)
def running(): return SERVICE in shell("dumpsys","activity","services",PACKAGE)
def open_monitor():
    tap("More options");tap("Spatial & safety");tap("Privacy monitor")
def continuous():
    tap("Start continuous monitoring");tap("Start monitoring",False);wait(running,25)
# NEVER execute against a physical device or an existing user app.
assert os.environ.get("CI")=="true"
assert shell("getprop","ro.kernel.qemu").strip()=="1"
assert int(shell("getprop","ro.build.version.sdk").strip())>=33
# Fresh test fixture only; no actual user data.
shell("pm","clear",PACKAGE)
try:
    # Enter each feature through the actual launcher menu; merely opening a mode
    # must not start a sensor service or request runtime permission.
    for label, title in [
        ("Camera scan", "Waylog Spatial beta"),
        ("Indoor motion", "Spatial · Indoor motion beta"),
        ("Radio survey", "Radio Survey · beta"),
    ]:
        launch();tap("More options");tap("Spatial & safety");tap(label)
        wait(lambda: find(title) is not None)
        assert not running(), "Opening an indoor survey started the monitor"
        assert "TrackingService" not in shell("dumpsys","activity","services",PACKAGE)
        shell("am","force-stop",PACKAGE)
    print("PASS: camera, motion and radio modes reachable from Spatial & safety")
    launch();open_monitor()
    assert not running()
    tap("Start 2-minute visible session")
    # Refuse any offered permission groups, without granting anything automatically.
    denied=False
    for _ in range(4):
        try:
            if find("Don't allow") is not None:
                tap("Don't allow",False);denied=True
            else:time.sleep(.5)
        except (ValueError,ET.ParseError,subprocess.CalledProcessError):pass
    assert denied and not running(),"Permission refusal must leave monitor off"
    print("PASS: denied permissions leave monitor off")
    shell("am","force-stop",PACKAGE)
    for permission in ["ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION","BLUETOOTH_SCAN","BLUETOOTH_CONNECT","POST_NOTIFICATIONS"]:
        shell("pm","grant",PACKAGE,"android.permission."+permission)
    shell("cmd","location","set-location-enabled","true")
    launch();open_monitor();tap("Start 2-minute visible session")
    shell("input","keyevent","3");time.sleep(2)
    assert not running(),"Visible mode must not leave a service behind"
    launch();open_monitor()
    continuous()
    shell("input","keyevent","3");assert running()
    shell("input","keyevent","223");time.sleep(3);assert running()
    shell("input","keyevent","224");shell("wm","dismiss-keyguard")
    launch();open_monitor();tap("Stop observation");wait(lambda:not running())
    print("PASS: explicit continuous start, home/screen lock, manual Stop")
    continuous();shell("am","force-stop",PACKAGE);wait(lambda:not running())
    launch();time.sleep(3);assert not running()
    print("PASS: force-stop and launcher never rearm")
    if os.environ.get("WAYLOG_TEST_MONITOR_REBOOT")=="1":
        open_monitor();continuous();adb("reboot")
        wait(lambda:shell("getprop","sys.boot_completed").strip()=="1",120)
        wait(lambda:shell("cmd","user","is-user-unlocked","0").strip()=="true",60)
        assert not running();launch();assert not running()
        print("PASS: actual reboot does not rearm")
finally:
    shell("am","force-stop",PACKAGE)
