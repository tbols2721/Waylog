package app.waylog.tracker;

import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import java.util.Locale;

final class PowerPanel {
    private final MainActivity a;
    private final SharedPreferences prefs;
    PowerPanel(MainActivity activity) { a=activity; prefs=Prefs.prefs(a); }

    private String rate(double r) {
        return String.format(Locale.getDefault(),"%.1f%%/h",r);
    }
    void show() {
        Ui.Sheet s=a.ui.new Sheet("GPS & battery");
        int interval=a.app.activeSeconds>0?a.app.activeSeconds:Prefs.seconds(a);
        PowerLog log=a.app.power;
        Intent info=PowerLog.reading(a);
        log.onReceive(a,info);
        boolean plugged=info!=null && info.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0;
        int level=info==null ? -1 : PowerLog.percent(info);
        boolean system=a.getSystemService(PowerManager.class).isPowerSaveMode();
        s.line((level<0?"Battery":level+"% battery")+(plugged?" · plugged in":" · unplugged")+
                (system?" · Android saver on":""),true);
        if (a.app.status!=WaylogApp.Status.OFF) {
            long elapsed=SystemClock.elapsedRealtime()-log.started;
            s.line("Tracking for "+Journey.duration(elapsed)+"  ·  "+log.fixes+" fixes"+
                    (log.lastFix>0 ? "\nLast fix "+(SystemClock.elapsedRealtime()-log.lastFix)/1000+" s ago" : " · waiting for GPS"),false);
        }
        if (!plugged && level>0 && Double.isFinite(log.rate(interval))) {
            s.line(String.format(Locale.getDefault(),"About %.1f h remaining at %s if conditions stay similar.",
                    level/log.rate(interval),rate(log.rate(interval))),false);
        }
        int fastest=log.fastest();
        s.line(fastest==0?"1 second usually consumes the most power. Short intervals keep GPS active more often." :
                "Highest observed drain · "+PowerLog.label(fastest)+" at "+rate(log.rate(fastest)),false);
        boolean auto=prefs.getBoolean("adaptive",false);
        boolean filter=prefs.getBoolean("filter",false);
        s.option("Adaptive GPS · "+(auto?"On":"Off"),
                "Stationary 60 s · walking 15 s · cycling 5 s · driving 3 s. Movement is estimated from GPS.",
                0,auto,()->{prefs.edit().putBoolean("adaptive",!auto).putBoolean("saver",false).apply();apply();});
        s.option("GPS quality filter · "+(filter?"On":"Off"),
                "Reject fixes worse than 75 m and jumps above 100 m/s beyond GPS uncertainty. Stabilize small movements at rest.",
                0,filter,()->{prefs.edit().putBoolean("filter",!filter).apply();show();});
        s.option("Battery experiment","Compare two fixed intervals on similar routes",0,false,this::experiment);
        boolean saver=prefs.getBoolean("saver",false);
        s.option("Battery saver · "+(saver?"On":"Off"),"Request a fix at most once a minute. Your usual setting is retained.",
                0,saver,()->{prefs.edit().putBoolean("adaptive",false).putBoolean("saver",!saver).apply(); apply();});
        s.line("Update interval",true);
        s.line("Tap a setting to use it now. Rates measure the whole phone while tracking. A comparison needs at least 30 minutes unplugged and a 2% drop per setting. Screen use and GPS signal affect results.",false);
        for (int seconds : PowerLog.CHOICES) {
            long time=log.time(seconds);
            double measured=log.rate(seconds);
            String cost=seconds<=1?"Highest":seconds<=5?"High":seconds<=15?"Moderate":seconds<=30?"Lower":"Lowest";
            String detail=3600/seconds+" requests/h  ·  "+cost+" expected use";
            if (time>0) detail+="\n"+log.drop(seconds)+"% in "+Journey.duration(time)+
                    (Double.isFinite(measured)?"  ·  "+rate(measured):"  ·  Learning");
            s.option(PowerLog.label(seconds),detail,0,interval==seconds,()->{
                prefs.edit().putBoolean("adaptive",false).putBoolean("saver",false).putInt("seconds",seconds).apply();
                apply();
            });
        }
        s.option("Reset battery measurements","Keep all tracks",0,false,()->{log.clear();show();});
        s.show();
    }

    private void experiment() {
        Ui.Sheet s=a.ui.new Sheet("Battery experiment");
        PowerLog log=a.app.power;
        s.line("Use a fixed interval on a familiar route for at least 30 minutes unplugged and two percentage points of drain. Repeat with another setting, similar signal and the same screen use.",false);
        int best=log.lowestDrain();
        if (best>0) s.option("Try "+PowerLog.label(best),"Lowest observed whole-phone drain · "+rate(log.rate(best)),0,false,()->setInterval(best));
        else s.line("Collect two qualifying runs for a recommendation.",true);
        s.line("Tap an interval to use it. Rates include all unplugged tracking at that interval since the last reset.",false);
        for (int seconds:PowerLog.CHOICES) {
            double r=log.rate(seconds);
            s.option(PowerLog.label(seconds),Journey.duration(log.time(seconds))+" · "+log.drop(seconds)+"% drop · "+
                    (Double.isFinite(r)?rate(r):"Learning"),0,false,()->setInterval(seconds));
        }
        s.show();
    }
    private void setInterval(int seconds) {
        prefs.edit().putBoolean("adaptive",false).putBoolean("saver",false).putInt("seconds",seconds).apply();
        apply();
    }
    private void apply() {
        if (a.app.status!=WaylogApp.Status.OFF) a.startService(new Intent(a,TrackingService.class));
        a.onStateChanged();
        a.app.message("GPS interval · "+PowerLog.label(Prefs.seconds(a)));
    }

    void reboot() {
        if (prefs.getBoolean("resume",false)) {
            prefs.edit().putBoolean("resume",false).apply();
            a.app.message("Resume after restart off");
            return;
        }
        boolean granted=Build.VERSION.SDK_INT<29 || a.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PackageManager.PERMISSION_GRANTED;
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Resume after restart")
                .setMessage("Only resume a recording that was running when the phone restarted. This can use battery and record your location while Waylog is closed. "+
                        (granted ? "The tracking notification will show as usual." :
                        "Select Permissions → Location → Allow all the time. Return here to enable this option."))
                .setNegativeButton("Cancel",null).setPositiveButton(granted?"Enable":"App settings",(dlg,w)->{
                    if (granted) {
                        prefs.edit().putBoolean("resume",true).apply();
                        a.app.message("Resume after restart enabled");
                    } else a.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:"+a.getPackageName())));
                }).create();
        if (a.guard.show(d)) d.show();
    }
}
