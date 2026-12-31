#!/usr/bin/env python3
"""Use only an isolated API35 CI emulator. All coordinates and histories are synthetic."""
import os, pathlib, re, subprocess, tempfile, time, sqlite3, xml.etree.ElementTree as ET
P="app.waylog.tracker.debug"
A=P+"/app.waylog.tracker.MainActivity"
def adb(*args, timeout=45, check=True, data=None):
    return subprocess.run(["adb",*args],timeout=timeout,check=check,input=data,stdout=subprocess.PIPE).stdout
def shell(*a): return adb("shell",*a).decode().strip()
def wait(f,sec=35):
    until=time.monotonic()+sec
    while time.monotonic()<until:
        if f():return
        time.sleep(1)
    print("UI before failure:",ui(),flush=True)
    print("Services:",shell("dumpsys","activity","services",P),flush=True)
    raw=adb("shell","run-as",P,"cat","shared_prefs/waylog.xml",check=False)
    try:
        safe={n.get("name"):n.get("value") for n in ET.fromstring(raw) if n.get("name") in {"active","resumeFromBoot","resume"}}
        print("Boot:",shell("settings","get","global","boot_count"),"safe state:",safe,flush=True)
    except ET.ParseError:pass
    print("Waylog crash log:",shell("logcat","-b","crash","-d","-t","60"),flush=True)
    raise AssertionError("timed out waiting for "+str(f))
def ui():
    shell("uiautomator","dump","/data/local/tmp/waylog-ci-ui.xml")
    return adb("exec-out","cat","/data/local/tmp/waylog-ci-ui.xml").decode()
def shows(text):
    return ('text="'+text+'"') in ui()
def choose(what):
    def tap():
        r=ui()
        try: tree=ET.fromstring(r[r.index("<?xml"):r.rindex("</hierarchy>")+12])
        except (ValueError,ET.ParseError):return False
        for n in tree.iter("node"):
            if what.casefold() not in tuple((n.get(k) or "").casefold() for k in ("text","content-desc")): continue
            x,y,x2,y2=map(int,re.findall(r"\d+",n.get("bounds")))
            shell("input","tap",str((x+x2)//2),str((y+y2)//2));return True
        if what=="Resume after restart":
            # It may be below the fold on a small emulator.
            dim=re.search(r"(\d+)x(\d+)",shell("wm","size"))
            if dim:
                w,h=map(int,dim.groups());shell("input","swipe",str(w//2),str(h*4//5),str(w//2),str(h//3),"350")
        return False
    wait(tap)
def fixes():
    # db is WAL-based; a gap between copying the WAL/DB can race a checkpoint. Retry.
    for _ in range(5):
        with tempfile.TemporaryDirectory() as tmp:
            try:
                for suf in ("","-wal"):
                    r=subprocess.run(["adb","exec-out","run-as",P,"cat","databases/waylog.db"+suf],capture_output=True,timeout=15)
                    if r.returncode==0 and not r.stdout.startswith(b"cat:"): pathlib.Path(tmp,"db"+suf).write_bytes(r.stdout)
                with sqlite3.connect(f"file:{tmp}/db?mode=ro",uri=True) as db:
                    return db.execute("select count(*) from fixes").fetchone()[0]
            except sqlite3.Error:time.sleep(0.4)
    return 0
def running():return bool(re.search(r'ServiceRecord\{[^\n]+TrackingService',shell("dumpsys","activity","services",P)))
def launch():
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",A)
def geo(lon,lat="35.00000"):adb("emu","geo","fix",str(lon),str(lat))
def reboot():
    old=shell("cat","/proc/sys/kernel/random/boot_id")
    adb("shell","svc","power","reboot",check=False)
    def ready():
        r=adb("shell","getprop","sys.boot_completed",timeout=8,check=False).strip()
        return r==b"1" and shell("cat","/proc/sys/kernel/random/boot_id")!=old
    wait(ready,210)
    shell("input","keyevent","KEYCODE_WAKEUP");shell("wm","dismiss-keyguard")
    wait(lambda:b"RUNNING_UNLOCKED" in adb("shell","am","get-started-user-state","0",check=False),70)
def noWrites(label):
    before=fixes();assert before>0,label+" needs pre-existing history"
    for lon in (-97.11,-97.112,-97.114):
        geo(lon);time.sleep(6);assert not running(),label+" started a service"
    assert fixes()==before,label+" wrote points"
    print("PASS:",label,"history",before,flush=True)
assert os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("CI")=="true" and shell("getprop","ro.kernel.qemu")=="1"
assert shell("getprop","ro.build.version.sdk")=="35"
# Dedicated CI emulator only; set synthetic fixture state before any app process exists.
adb("install","-r","app/build/outputs/apk/debug/app-debug.apk")
shell("pm","clear",P)
for perm in ("ACCESS_COARSE_LOCATION","ACCESS_FINE_LOCATION","POST_NOTIFICATIONS","ACCESS_BACKGROUND_LOCATION"):
    shell("pm","grant",P,"android.permission."+perm)
shell("run-as",P,"mkdir","-p","shared_prefs")
adb("shell","-T","run-as",P,"sh","-c","'cat > shared_prefs/waylog.xml'",data=b'<map><boolean name="offline" value="true"/><boolean name="resume" value="true"/><string name="local.home">{"lat":35,"lon":-97.103,"radius":45,"private":true,"block":true,"address":"Synthetic CI only"}</string></map>')
launch();geo(-97.01);choose("Start tracking");wait(running);geo(-97.0109);wait(lambda:fixes()>0)
shell("input","keyevent","KEYCODE_HOME");shell("input","keyevent","KEYCODE_SLEEP")
wait(lambda:"mWakefulness=Asleep" in shell("dumpsys","power"))
before=fixes();geo(-97.0118);wait(lambda:fixes()>before)
print("PASS: manual recording writes while home and screen asleep",flush=True)
reboot();wait(running,60)
before=fixes();geo(-97.014);wait(lambda:fixes()>before)
print("PASS: true orderly reboot, opt-in manual session resumed",flush=True)
shell("am","force-stop",P);launch();noWrites("force-stop then launcher, opt-in remains on")
choose("More options");choose("Resume after restart");choose("Start tracking");wait(running)
reboot();launch();noWrites("true reboot with resume disabled")
# New smart arm must not save while idle; displacing the mock GPS starts a trip.
geo(-97.1);choose("More options");choose("Smart recording");choose("ARM");wait(running)
before=fixes();time.sleep(34);assert fixes()==before,"armed stationary history grew"
geo(-97.1011);wait(lambda:fixes()>before,75)
print("PASS: explicit smart arm, idle no writes then movement saves",flush=True)
geo(-97.103);wait(lambda:shows("Private"),55)
hiddenCount=fixes();time.sleep(6);assert fixes()==hiddenCount,"Home waiting history grew"
geo(-97.1046);wait(lambda:shows("Armed"),70)
before=fixes();geo(-97.1056);wait(lambda:fixes()>before,75)
launch();choose("Stop tracking");wait(lambda:not running());noWrites("manual smart stop")
testApk=next(pathlib.Path("app/build/outputs/apk/androidTest/debug").glob("*.apk"))
adb("install","-r",str(testApk))
out=shell("am","instrument","-w","-e","smartHome","emulator-fixture","-e","class",
          "app.waylog.tracker.SmartHomeExportProbe",P+".test/androidx.test.runner.AndroidJUnitRunner")
assert "OK (1 test)" in out,out
print("PASS: Home excluded from raw store and no GPX segment bridges it",flush=True)
