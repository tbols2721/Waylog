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
        int interval=Prefs.seconds(a);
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
        boolean saver=prefs.getBoolean("saver",false);
        s.option("Battery saver · "+(saver?"On":"Off"),"Request a fix at most once a minute. Your usual setting is retained.",
                0,saver,()->{prefs.edit().putBoolean("saver",!saver).apply(); apply();});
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
                prefs.edit().putBoolean("saver",false).putInt("seconds",seconds).apply();
                apply();
            });
        }
        s.option("Reset battery measurements","Keep all tracks",0,false,()->{log.clear();show();});
        s.show();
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
