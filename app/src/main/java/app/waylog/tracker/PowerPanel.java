package app.waylog.tracker;

import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;

final class PowerPanel {
    private final MainActivity a;
    private final SharedPreferences prefs;
    PowerPanel(MainActivity activity) { a=activity; prefs=Prefs.prefs(a); }

    private String rate(double r) {
        return String.format(Locale.getDefault(),"%.1f%%/h",r);
    }
    private String requests(int seconds) {
        return (3600 % seconds == 0 ? "" : "About ") + Math.round(3600.0 / seconds) + " requests per hour";
    }

    void show() {
        Ui.Sheet s = a.ui.new Sheet("GPS & battery");
        int interval = a.app.activeSeconds > 0 ? a.app.activeSeconds : Prefs.seconds(a);
        boolean auto = prefs.getBoolean("adaptive", false);
        boolean saver = prefs.getBoolean("saver", false);
        boolean filter = prefs.getBoolean("filter", false);
        boolean fixed = !auto && !saver;
        PowerLog log = a.app.power;
        Intent info = PowerLog.reading(a);
        log.onReceive(a, info);
        boolean plugged = info != null && info.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        int level = info == null ? -1 : PowerLog.percent(info);
        boolean system = a.getSystemService(PowerManager.class).isPowerSaveMode();
        s.line((level < 0 ? "Battery" : level + "% battery") + (plugged ? " · plugged in" : " · unplugged") +
                (system ? " · Android saver on" : ""), true);
        if (a.app.status != WaylogApp.Status.OFF) {
            long now = SystemClock.elapsedRealtime();
            String stats = "Tracking for " + Journey.duration(now - log.started) + "  ·  " + log.fixes + " fixes";
            if (a.app.inPrivateZone) stats += "\nPrivate zone · no points saved";
            else if (log.lastFix == 0) stats += " · waiting for GPS";
            else {
                stats += "\nLast fix " + Math.max(0, now - log.lastFix) / 1000 + " s ago";
                if (Float.isFinite(log.accuracy)) stats += " · ±" + Math.round(log.accuracy) + " m";
                if (log.spacingNanos > 0) stats += String.format(Locale.getDefault(),
                        "\nLast two fixes %.1f s apart", log.spacingNanos / 1e9);
            }
            s.line(stats, false);
        }
        s.line("Tracking interval · " + PowerLog.label(interval), true);
        String mode = auto ? "Adaptive" : saver ? "Battery saver" : "Fixed";
        s.line(mode + " · High accuracy · " + requests(interval), false);
        presets(s, fixed ? interval : 0);
        boolean custom = fixed;
        for (int value : PowerLog.CHOICES) if (value == interval) custom = false;
        s.option("Custom interval", custom ? interval + " seconds · Tap to change" : "Choose 1 to 300 seconds",
                0, custom, this::customInterval);
        s.line("Tap an interval to use it now. Fixed intervals keep precise GPS active, even when still.", false);

        s.line("Battery use", true);
        if (!plugged && level > 0 && Double.isFinite(log.rate(interval))) {
            s.line(String.format(Locale.getDefault(), "About %.1f h remaining at %s if conditions stay similar.",
                    level / log.rate(interval), rate(log.rate(interval))), false);
        }
        int fastest = log.fastest();
        s.line(fastest == 0 ? "Shorter intervals usually use more power. Compare unplugged runs to measure your phone." :
                "Highest observed drain · " + PowerLog.label(fastest) + " at " + rate(log.rate(fastest)), false);
        s.option("Battery experiment", "Compare measured drain and estimated use by interval", 0, false, this::experiment);
        s.line("Optional recording modes", true);
        s.option("Adaptive GPS · " + (auto ? "On" : "Off"),
                "Changes the interval with movement. Stationary 60 s · walking 15 s · cycling 5 s · driving 3 s.",
                0, auto, () -> { prefs.edit().putBoolean("adaptive", !auto).putBoolean("saver", false).apply(); apply(); });
        s.option("Battery saver · " + (saver ? "On" : "Off"),
                "Slows requests to at least 60 seconds apart. Leave off for five-second tracking.",
                0, saver, () -> { prefs.edit().putBoolean("adaptive", false).putBoolean("saver", !saver).apply(); apply(); });
        s.option("GPS quality filter · " + (filter ? "On" : "Off"),
                "Reject fixes worse than 75 m and jumps above 100 m/s beyond GPS uncertainty. Stabilize small movements at rest.",
                0, filter, () -> { prefs.edit().putBoolean("filter", !filter).apply(); show(); });
        s.option("Reset battery measurements", "Keep all tracks", 0, false, () -> { log.clear(); show(); });
        s.show();
    }

    private void presets(Ui.Sheet sheet, int selected) {
        for (int start = 0; start < PowerLog.CHOICES.length; start += 3) {
            LinearLayout row = a.ui.stack(false);
            sheet.content.addView(row, a.ui.row(54));
            for (int i = start; i < Math.min(start + 3, PowerLog.CHOICES.length); i++) {
                int value = PowerLog.CHOICES[i];
                boolean chosen = selected == value;
                TextView option = a.ui.button(PowerLog.label(value), 0,
                        chosen ? Ui.PINE : Ui.CLOUD, chosen ? Ui.WHITE : Ui.INK);
                option.setSelected(chosen);
                option.setOnClickListener(v -> { sheet.dialog.dismiss(); setInterval(value); });
                LinearLayout.LayoutParams size = a.ui.flex(48);
                size.setMargins(a.ui.dp(3), 0, a.ui.dp(3), 0);
                row.addView(option, size);
            }
        }
    }

    private void customInterval() {
        Ui.Sheet s = a.ui.new Sheet("Custom interval");
        s.line("Seconds between GPS requests", true);
        EditText field = s.input("Seconds", Integer.toString(Prefs.fixedSeconds(prefs)), false);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSelectAllOnFocus(true);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        s.line("Enter 1 to 300 whole seconds. Applying a fixed interval turns off Adaptive GPS and Battery saver.", false);
        Runnable save = () -> {
            int seconds = Prefs.parseInterval(field.getText().toString());
            if (seconds == 0) { field.setError("Enter a whole number from 1 to 300"); return; }
            s.dialog.dismiss();
            setInterval(seconds);
        };
        s.action("Apply interval", save);
        field.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            save.run();
            return true;
        });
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
        java.util.TreeSet<Integer> settings = log.settings();
        settings.add(Prefs.fixedSeconds(prefs));
        for (int seconds : settings) {
            double r = log.rate(seconds);
            String cost = seconds == 1 ? "Highest" : seconds <= 5 ? "High" :
                    seconds <= 15 ? "Moderate" : seconds <= 30 ? "Lower" : "Lowest";
            String detail = requests(seconds) + " · " + cost + " expected use";
            if (log.time(seconds) > 0) detail += "\n" + Journey.duration(log.time(seconds)) + " · " + log.drop(seconds) +
                    "% drop · " + (Double.isFinite(r) ? rate(r) : "Learning");
            s.option(PowerLog.label(seconds), detail, 0, false, () -> setInterval(seconds));
        }
        s.show();
    }
    private void setInterval(int seconds) {
        Prefs.setInterval(prefs, seconds);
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
