#!/usr/bin/env python3
"""Integrated menu lifecycle test: only a fresh disposable CI API35 emulator."""
import os,re,subprocess,time,xml.etree.ElementTree as ET
PACKAGE="app.waylog.tracker.debug"
ACTIVITY=PACKAGE+"/app.waylog.tracker.MainActivity"
SERVICE="app.waylog.tracker.PrivacyMonitorService"
def adb(*args,timeout=35):
    return subprocess.run(["adb",*args],stdout=subprocess.PIPE,check=True,timeout=timeout).stdout.decode(errors="replace")
def shell(*args): return adb("shell",*args)
PERMISSIONS=("ACCESS_BACKGROUND_LOCATION","ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION","BLUETOOTH_SCAN","BLUETOOTH_CONNECT","POST_NOTIFICATIONS")
def permission_state(name):
    raw=shell("dumpsys","package",PACKAGE)
    match=re.search(r"^\s*android\.permission\."+re.escape(name)+r": granted=(true|false)",raw,re.M)
    return None if match is None else match[1]=="true"
def diagnostic():
    try:
        print("Monitor UI before failure:",ET.tostring(view(),encoding="unicode"),flush=True)
        print("Monitor services:",shell("dumpsys","activity","services",PACKAGE),flush=True)
        print("Disposable app runtime permissions:",{p:permission_state(p) for p in PERMISSIONS},flush=True)
    except Exception as e:print("Diagnostic unavailable:",type(e).__name__,flush=True)
def reset_permissions():
    # Prior synthetic lifecycle checks grant location/notification permissions.
    # A data reset alone is not acceptance evidence for a denied runtime permission.
    for name in PERMISSIONS:
        permission="android.permission."+name
        subprocess.run(["adb","shell","pm","revoke","--user","0",PACKAGE,permission],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
        subprocess.run(["adb","shell","pm","clear-permission-flags","--user","0",PACKAGE,permission,"user-set","user-fixed"],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
    states={p:permission_state(p) for p in PERMISSIONS}
    assert not any(v is True for v in states.values()),states
    print("Disposable runtime grants reset:",states,flush=True)
def wait(predicate,seconds=30):
    end=time.monotonic()+seconds
    while time.monotonic()<end:
        try:
            if predicate():return
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired,ValueError,ET.ParseError):pass
        time.sleep(.7)
    diagnostic();raise AssertionError("Expected state did not arrive")
def view():
    shell("uiautomator","dump","/data/local/tmp/waylog-monitor-ui.xml")
    raw=adb("exec-out","cat","/data/local/tmp/waylog-monitor-ui.xml")
    return ET.fromstring(raw[raw.index("<?xml"):raw.rfind("</hierarchy>")+len("</hierarchy>")])
def find(label):
    return next((n for n in view().iter("node") if label.casefold() in ((n.get("text")or"").casefold(),(n.get("content-desc")or"").casefold())),None)
def scroll_toward_top():
    sizes=re.findall(r"(\d+)x(\d+)",shell("wm","size"));w,h=map(int,sizes[-1])
    shell("input","swipe",str(w//2),str(int(h*.35)),str(w//2),str(int(h*.8)),"400")
def status_contains(label):
    tree=view()
    if any(label in (n.get("text")or"") for n in tree.iter("node")):return True
    if any(n.get("package")==PACKAGE for n in tree.iter("node")):scroll_toward_top()
    return False
def bounds(node):
    coords=list(map(int,re.findall(r"\d+",node.get("bounds")or"")))
    if len(coords)!=4 or node.get("enabled")=="false":return None
    x1,y1,x2,y2=coords
    if x2<=x1 or y2<=y1:return None
    return (str((x1+x2)//2),str((y1+y2)//2))
# The monitor ScrollView extends beneath system navigation on compact
# displays. UIAutomator can report a clipped, technically visible button there.
# Never tap such a control until scrolling places it safely in the viewport.
MONITOR_BUTTONS={"Start 2-minute visible session","Start continuous monitoring",
                 "Stop observation","Save aggregate report on this phone","Clear session observations"}
def display_size():
    sizes=re.findall(r"(\d+)x(\d+)",shell("wm","size"));return tuple(map(int,sizes[-1]))
def click(node):
    position=bounds(node)
    if position is None:return False
    if node.get("text") in MONITOR_BUTTONS:
        _,height=display_size();y=int(position[1])
        if not height*.12<=y<=height*.85:return False
    print("Tap:",node.get("text") or node.get("content-desc"),position,flush=True)
    shell("input","tap",*position);time.sleep(.7);return True
def tap(label,scroll=True):
    for _ in range(12):
        try:
            n=find(label)
            if n is not None:
                if click(n):return
                position=bounds(n)
                if scroll and label in MONITOR_BUTTONS and position is not None:
                    w,h=display_size();y=int(position[1])
                    # Slow short movement avoids overshooting the safe center.
                    if y<h*.12:
                        shell("input","swipe",str(w//2),str(int(h*.40)),str(w//2),str(int(h*.64)),"500")
                    else:
                        shell("input","swipe",str(w//2),str(int(h*.74)),str(w//2),str(int(h*.50)),"500")
                    time.sleep(.5);continue
        except (ValueError,ET.ParseError,subprocess.CalledProcessError):pass
        if scroll:
            sizes=re.findall(r"(\d+)x(\d+)",shell("wm","size"));w,h=map(int,sizes[-1]);shell("input","swipe",str(w//2),str(int(h*.82)),str(w//2),str(int(h*.42)),"400")
        time.sleep(.5)
    diagnostic();raise AssertionError("Missing enabled visible control "+label)
def resume_task(): shell("am","start","-W","-n",ACTIVITY)
def launch():
    # Starting the launcher component without CLEAR_TOP may bring the task's
    # existing detail Activity forward. Use an explicit MainActivity return
    # before traversing the menu, including after Home and screen lock.
    shell("am","start","-W","--activity-clear-top","--activity-single-top","-n",ACTIVITY)
    wait(lambda: find("More options") is not None,20)
def short_cleared_controls():
    tree=view()
    controls={n.get("text"): n.get("enabled") for n in tree.iter("node")}
    names=("Stop observation","Save aggregate report on this phone","Clear session observations")
    if all(name in controls for name in names):
        return all(controls[name]=="false" for name in names)
    sizes=re.findall(r"(\d+)x(\d+)",shell("wm","size"));w,h=map(int,sizes[-1])
    shell("input","swipe",str(w//2),str(int(h*.82)),str(w//2),str(int(h*.42)),"400")
    return False
def running(): return bool(re.search(r"ServiceRecord\{[^\n]+PrivacyMonitorService",shell("dumpsys","activity","services",PACKAGE)))
def open_monitor():
    tap("More options");tap("Spatial & safety");tap("Privacy monitor")
def continuous():
    tap("Start continuous monitoring")
    wait(lambda:find("Continuous nearby awareness") is not None,20)
    tap("Start monitoring",False)
    wait(running,25)
# NEVER execute against a physical device or an existing user app.
assert os.environ.get("CI")=="true"
assert shell("getprop","ro.kernel.qemu").strip()=="1"
assert int(shell("getprop","ro.build.version.sdk").strip())>=33
# Fresh test fixture only; no actual user data.
shell("pm","clear",PACKAGE)
reset_permissions()
# Keep the disposable map fixture offline.
shell("run-as",PACKAGE,"mkdir","-p","shared_prefs")
subprocess.run(["adb","shell","-T","run-as",PACKAGE,"sh","-c","'cat > shared_prefs/waylog.xml'"],
               input=b'<map><boolean name="offline" value="true"/></map>',check=True,timeout=30)
try:
    # Enter each feature through the actual launcher menu; merely opening a mode
    # must not start a sensor service or request runtime permission.
    for label, title in [
        ("Camera scan", "Waylog Spatial beta"),
        ("Indoor motion", "Spatial · Indoor motion beta"),
        ("Radio survey", "Radio Survey · beta"),
        ("Sensor Lab", "Sensor Lab"),
        ("Cellular Lab", "Cellular Lab · beta"),
    ]:
        launch();tap("More options");tap("Spatial & safety");tap(label)
        wait(lambda: find(title) is not None)
        assert not running(), "Opening an indoor survey started the monitor"
        assert "TrackingService" not in shell("dumpsys","activity","services",PACKAGE)
        shell("am","force-stop",PACKAGE)
    print("PASS: camera, motion, radio, Sensor Lab and Cellular Lab modes reachable from Spatial & safety")
    launch();open_monitor()
    assert not running()
    # The location and Bluetooth permission groups can appear in separate dialogs.
    # Both are explicitly refused when offered; never click Allow/While using/Approximate.
    assert not any(permission_state(p) is True for p in ("ACCESS_FINE_LOCATION","BLUETOOTH_SCAN","BLUETOOTH_CONNECT"))
    tap("Start 2-minute visible session")
    denied=0;deadline=time.monotonic()+35;responded=False
    while time.monotonic()<deadline:
        try:
            tree=view()
            candidate=next((n for n in tree.iter("node") if
                (n.get("resource-id")or"").endswith("permission_deny_button")
                or (n.get("text")or"").strip().casefold() in ("don't allow","don’t allow","deny")),None)
            if candidate is not None and click(candidate):
                denied+=1;continue
            responded=any("Permission denied or unavailable. No observation started." in (n.get("text")or"") for n in tree.iter("node"))
            if responded:break
            if any(n.get("package")==PACKAGE for n in tree.iter("node")):scroll_toward_top()
        except (ValueError,ET.ParseError,subprocess.CalledProcessError):pass
        time.sleep(.5)
    if not responded:diagnostic()
    assert responded, "Permission refusal must produce the no-observation status"
    states={p:permission_state(p) for p in ("ACCESS_FINE_LOCATION","BLUETOOTH_SCAN","BLUETOOTH_CONNECT")}
    assert not any(v is True for v in states.values()),states
    assert not running(),"Denied permission must not start a foreground monitor service"
    print("PASS: denied permissions leave observation off; deny dialogs clicked:",denied,"runtime grant states:",states,flush=True)
    shell("am","force-stop",PACKAGE)
    for permission in ["ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION","BLUETOOTH_SCAN","BLUETOOTH_CONNECT","POST_NOTIFICATIONS"]:
        shell("pm","grant",PACKAGE,"android.permission."+permission)
    shell("cmd","location","set-location-enabled","true")
    launch();open_monitor();tap("Start 2-minute visible session")
    wait(lambda:status_contains("Visible session · 2-minute limit"),25)
    shell("input","keyevent","3");time.sleep(2)
    assert not running(),"Visible mode must not leave a service behind"
    # Resume the same detail Activity, not a newly initialized monitor, to
    # prove that its previous in-memory session was actually discarded.
    resume_task()
    wait(lambda:status_contains("Visible session cleared when the screen left"),20)
    wait(short_cleared_controls,20)
    print("PASS: short session observations discarded on Home; Stop/Save/Clear disabled",flush=True)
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
        open_monitor();continuous()
        before_count=int(shell("settings","get","global","boot_count").strip())
        before_id=shell("cat","/proc/sys/kernel/random/boot_id").strip()
        subprocess.run(["adb","reboot"],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=45)
        wait(lambda:shell("getprop","sys.boot_completed").strip()=="1" and
             int(shell("settings","get","global","boot_count").strip())>before_count and
             shell("cat","/proc/sys/kernel/random/boot_id").strip()!=before_id,210)
        shell("input","keyevent","KEYCODE_WAKEUP");shell("wm","dismiss-keyguard")
        wait(lambda:"RUNNING_UNLOCKED" in shell("am","get-started-user-state","0"),70)
        assert not running();launch();assert not running()
        print("PASS: actual reboot does not rearm; boot_count",before_count,"→",shell("settings","get","global","boot_count").strip(),flush=True)
finally:
    subprocess.run(["adb","shell","am","force-stop",PACKAGE],stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=30)
