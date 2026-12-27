package app.waylog.tracker;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.util.Locale;

/** Waylog's optional, local step count is independent of Health Connect. */
final class Fitness {
    static final int MOTION=84, HEALTH=85;
    private final MainActivity a;
    private final SharedPreferences prefs;
    Fitness(MainActivity owner) {a=owner;prefs=Prefs.prefs(a);}

    void show() {
        Ui.Sheet s=a.ui.new Sheet("Steps & health",a.field::show);
        Track t=a.track;
        s.line(a.screen.rangeTitle(a.range)+" · Waylog",true);
        s.line(t.stepSamples==0?"No step readings in this period":
                String.format(Locale.getDefault(),"%,d walking steps",t.steps),true);
        if (t.stepSamples>0) s.line("From "+t.stepSamples+" recorded intervals. Tap a point to see steps for that interval.",false);
        boolean enabled=Pedometer.enabled(a);
        if (Pedometer.available(a)) {
            s.option("Count walking steps",enabled?(a.app.status==WaylogApp.Status.OFF?
                    "On · Starts with your next recording":a.app.counting?"On · Counting during GPS tracking":"Tap to turn off and retry"):
                    "Off · Use this phone’s step sensor during GPS tracking",R.drawable.ic_walk,enabled,()->{
                if (enabled) change(false);
                else if (Pedometer.permitted(a)) change(true);
                else a.requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION},MOTION);
            });
            s.line("Uses physical activity permission. Counts between saved fixes, skips fast travel and private recording gaps. The sensor can miss or delay steps. Steps stay on this phone with their GPS points.",false);
        } else s.line("No built-in step sensor detected. This phone can still review any saved counts.",false);
        if (Build.VERSION.SDK_INT>=34 && HealthRead.available(a)) {
            s.line("Health Connect",true);
            s.option("View health summary","Read approved totals for the map period",R.drawable.ic_pulse,false,
                    ()->new HealthRead(a).show());
            s.line("Includes other apps and watches, even outside GPS tracking. Keep this total separate from Waylog steps.",false);
        } else s.line("Health Connect summaries require Android 14 or newer with Health Connect available.",false);
        s.option("Health data privacy","What Waylog reads, stores and shares",R.drawable.ic_shield,false,()->
                a.startActivity(new Intent(a,HealthPrivacyActivity.class)));
        s.option("Android permissions","Manage physical activity access",0,false,()->
                a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName()))));
        s.option("Erase Waylog step counts","Keep GPS history and Health Connect data",0,false,this::erase);
        s.show();
    }

    void result(int code) {
        if (code==MOTION && Pedometer.permitted(a)) change(true);
        else if (code==MOTION) {a.app.message("Physical activity permission is off.");show();}
        else if (code==HEALTH && Build.VERSION.SDK_INT>=34) new HealthRead(a).show();
    }
    private void change(boolean enabled) {
        prefs.edit().putBoolean(Pedometer.ENABLED,enabled).apply();
        if (a.app.status!=WaylogApp.Status.OFF) {
            try {a.startService(new Intent(a,TrackingService.class));}
            catch (IllegalStateException | SecurityException e) {a.app.message("Restart recording to apply the change.");return;}
        }
        a.app.message(enabled?"Step counting enabled":"Step counting off");
    }
    private void erase() {
        if (a.app.status!=WaylogApp.Status.OFF) {a.app.message("Stop tracking before erasing step counts.");return;}
        AlertDialog confirm=new AlertDialog.Builder(a).setTitle("Erase all Waylog steps?")
                .setMessage("Permanently remove step counts from all saved trips on this phone?")
                .setPositiveButton("Erase steps",(d,w)->a.app.writes.execute(()->{
                    try {
                        a.app.store.clearSteps();
                        a.app.main.post(()->{
                            if (a.guard.visible()) a.changeRange(a.range);
                            a.app.message("Waylog step counts erased.");
                        });
                    } catch (RuntimeException e) {a.app.main.post(()->a.app.message("Couldn’t erase counts."));}
                })).setNegativeButton("Cancel",null).create();
        if (a.guard.show(confirm)) confirm.show();
    }
}
