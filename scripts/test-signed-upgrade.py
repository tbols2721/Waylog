#!/usr/bin/env python3
"""Upgrade the two published, signed APKs only on a disposable API 35 CI emulator.
No app-private data access, uninstall, clear data, or user-device operation.
"""
import csv, os, pathlib, re, subprocess, sys, time, xml.etree.ElementTree as ET
P = 'app.waylog.tracker'
A = P + '/app.waylog.tracker.MainActivity'
ROOT = pathlib.Path(sys.argv[1])
def adb(*args, check=True, timeout=45):
    return subprocess.run(['adb', *args], check=check, timeout=timeout, capture_output=True).stdout
def sh(*args, check=True):
    return adb('shell', *args, check=check).decode(errors='replace').strip()
def xml():
    sh('uiautomator','dump','/data/local/tmp/waylog-upgrade.xml')
    return ET.fromstring(adb('exec-out','cat','/data/local/tmp/waylog-upgrade.xml'))
def nodes():
    return list(xml().iter('node'))
def labels():
    return [n.get('text') or n.get('content-desc') for n in nodes() if n.get('text') or n.get('content-desc')]
def find(label):
    return next((n for n in nodes() if label.casefold() in ((n.get('text') or '').casefold(),(n.get('content-desc') or '').casefold())), None)
def tap(n):
    x,y,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
    assert x2>x and y2>y
    sh('input','tap',str((x+x2)//2),str((y+y2)//2))
def wait(test, secs=60):
    end=time.monotonic()+secs
    while time.monotonic()<end:
        try:
            result=test()
            if result: return result
        except (ET.ParseError,subprocess.CalledProcessError): pass
        time.sleep(1)
    print('Current UI labels:', labels(), flush=True)
    print('Crash log:',sh('logcat','-b','crash','-d','-t','35',check=False),flush=True)
    raise AssertionError('Timed out on UI or recording assertion')
def choose(label, scroll=False):
    def attempt():
        n=find(label)
        if n is not None: tap(n); return True
        if scroll:
            m=re.search(r'(\d+)x(\d+)',sh('wm','size'))
            w,h=map(int,m.groups()); sh('input','swipe',str(w//2),str(h*4//5),str(w//2),str(h//3),'350')
        return False
    wait(attempt)
def launch():
    sh('am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',A)
def running():
    return 'TrackingService' in sh('dumpsys','activity','services',P)
def version():
    return re.search(r'versionName=([^\s]+)',sh('dumpsys','package',P)).group(1)
def geo(lon,lat):
    adb('emu','geo','fix',str(lon),str(lat))
def pref_on():
    choose('More options')
    # Need to see the row and its subtitle; scrolling does not modify it.
    def shown():
        ls=labels()
        if 'Resume after restart' in ls and 'On' in ls: return True
        if 'Resume after restart' in ls and 'Off' in ls: raise AssertionError('Resume preference reset')
        m=re.search(r'(\d+)x(\d+)',sh('wm','size'))
        w,h=map(int,m.groups())
        # The new menu may show only the row title at the viewport bottom.
        # Scroll further until the subtitle is visible, not just the title.
        end=h*2//3 if 'Resume after restart' in ls else h//3
        sh('input','swipe',str(w//2),str(h*4//5),str(w//2),str(end),'350')
        return False
    wait(shown)
    sh('input','keyevent','KEYCODE_BACK')
def export(name):
    launch(); choose('Export'); choose('All history'); choose('Spreadsheet CSV')
    # Standard Android DocumentsUI; choose Downloads via the visible root picker.
    wait(lambda: find('Save') is not None)
    if 'Downloads' not in labels():
        root=find('Show roots') or find('Show navigation drawer')
        if root is not None:
            tap(root); choose('Downloads')
    choose('Save')
    path='/sdcard/Download/waylog-all.csv'
    def file_ready():
        raw=adb('exec-out','cat',path,check=False)
        try:
            text=raw.decode(); rows=list(csv.DictReader(text.splitlines()))
            return raw if len(rows)>=2 and all(r.get('latitude') and r.get('longitude') and r.get('time_utc') for r in rows) else None
        except (UnicodeDecodeError,csv.Error): return None
    raw=wait(file_ready,90)
    (ROOT/name).write_bytes(raw)
    # This removes only the disposable export, not the app's stored route.
    sh('rm',path)
    return list(csv.DictReader(raw.decode().splitlines()))
assert os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('CI')=='true'
assert sh('getprop','ro.kernel.qemu')=='1' and sh('getprop','ro.build.version.sdk')=='35'
assert not sh('pm','path',P,check=False),'Expected a clean disposable emulator'
adb('install',str(ROOT/'old'/'Waylog.apk'))
assert version()=='2.1.0'
for permission in ('ACCESS_COARSE_LOCATION','ACCESS_FINE_LOCATION','POST_NOTIFICATIONS','ACCESS_BACKGROUND_LOCATION'):
    sh('pm','grant',P,'android.permission.'+permission)
# No real coordinates, provider traffic or user data.
sh('svc','wifi','disable'); sh('svc','data','disable')
launch(); geo(0.1234,0.2345)
choose('More options'); choose('Resume after restart',scroll=True); choose('Enable')
pref_on()
def start_capture():
    if running(): return True
    n=find('Start tracking')
    if n is not None: tap(n)
    return False
wait(start_capture)
for i in range(6):
    geo(0.1234+i*0.001,0.2345); time.sleep(7)
choose('Stop tracking'); wait(lambda:not running())
before=export('before.csv')
assert len({(r['latitude'],r['longitude']) for r in before})>=2, 'Need real distinct synthetic fixes'
print('PASS: official v2.1.0 created and exported synthetic points:',len(before),flush=True)
sh('am','force-stop',P)
adb('install','-r',str(ROOT/'new'/'Waylog.apk'))
assert version()=='2.2.0'
launch(); pref_on()
after=export('after.csv')
fields=('session_id','time_utc','latitude','longitude')
assert sorted(tuple(r[k] for k in fields) for r in before)==sorted(tuple(r[k] for k in fields) for r in after),'History changed'
print('PASS: signed install -r preserved all route rows and resume preference:',len(after),flush=True)
