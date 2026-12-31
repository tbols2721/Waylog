#!/usr/bin/env python3
"""Disposable emulator only: visible progress settings, Bluetooth refusal, persistence."""
import os,re,struct,subprocess,time,xml.etree.ElementTree as ET
PACKAGE="app.waylog.tracker.debug"
ACTIVITY=PACKAGE+"/app.waylog.tracker.MainActivity"
def adb(*args):
    return subprocess.run(["adb",*args],check=True,stdout=subprocess.PIPE,timeout=35).stdout
def launch():
    adb("shell","am","start","-W","-n",ACTIVITY)
def restart():
    adb("shell","am","force-stop",PACKAGE);launch()
def hierarchy():
    raw=adb("exec-out","uiautomator","dump","/dev/tty")
    return ET.fromstring(raw[raw.index(b"<?xml"):raw.rfind(b"</hierarchy>")+len(b"</hierarchy>")])
def find(label):
    return next((node for node in hierarchy().iter("node")
                 if label.casefold() in ((node.get("text") or "").casefold(),(node.get("content-desc") or "").casefold())),None)
def select(label,scroll=False):
    for _ in range(9):
        try:
            node=find(label)
            if node is not None:
                x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds")))
                adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5);return
        except (ValueError,ET.ParseError,subprocess.CalledProcessError):pass
        if scroll:
            width,height,_=struct.unpack_from("<III",adb("exec-out","screencap"))
            adb("shell","input","swipe",str(width//2),str(int(height*.82)),str(width//2),str(int(height*.42)),"400")
        time.sleep(.5)
    raise AssertionError("Missing "+label)
def panel():
    select("More options");select("GPS & battery",True);select("Progress & fitness sensors",True)
def pref():
    return ET.fromstring(adb("shell","-T","run-as",PACKAGE,"cat","shared_prefs/waylog.xml"))
def flag(name):
    node=pref().find("./boolean[@name='"+name+"']")
    return node is not None and node.get("value")=="true"
assert os.environ.get("CI")=="true"
assert adb("shell","getprop","ro.kernel.qemu").strip()==b"1"
try:
    restart();panel()
    assert find("Offline voice progress").get("checked")=="false"
    assert find("Haptic progress").get("checked")=="false"
    assert pref().find("./string[@name='fitness.ble.address']") is None
    select("Offline voice progress");select("Haptic progress")
    select("Save progress settings",True);time.sleep(1)
    assert flag("progress.voice") and flag("progress.haptic")
    restart();panel()
    assert find("Offline voice progress").get("checked")=="true"
    assert find("Haptic progress").get("checked")=="true"
    select("Offline voice progress");select("Haptic progress");select("Save progress settings",True);time.sleep(1)
    assert not flag("progress.voice") and not flag("progress.haptic")
    restart();panel()
    select("Choose nearby BLE sensor",True)
    denied=False
    # AOSP emulator either exposes BLE and presents Nearby devices permission, or reports unavailable.
    for _ in range(7):
        try:
            if find("Don't allow") is not None:
                select("Don't allow");denied=True;break
            if find("Offline voice progress") is not None:break
        except (ValueError,ET.ParseError,subprocess.CalledProcessError): pass
        time.sleep(.5)
    assert pref().find("./string[@name='fitness.ble.address']") is None
    assert not flag("progress.voice") and not flag("progress.haptic")
    restart()
    assert not flag("active")
    print("Progress UI: defaults off; settings persist across relaunch; disabled again; no selected sensor; permission "+("denied" if denied else "not available/requested")+"; no recording started.")
finally:
    adb("shell","am","force-stop",PACKAGE)
