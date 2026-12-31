package app.waylog.tracker;

import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static app.waylog.tracker.Ui.*;
import static app.waylog.tracker.BatteryCard.rate;

final class PowerPanel {
    private final MainActivity a;
    private final Ui ui;
    private final SharedPreferences prefs;
    private final PowerLog log;
    private final BatteryBaseline baseline;
    private Runnable update;
    private TextView stats;
    private boolean listening;
    private int level, interval;
    private boolean plugged;
    private BatteryEstimate estimate;

    PowerPanel(MainActivity activity) {
        a = activity;
        ui = a.ui;
        prefs = Prefs.prefs(a);
        log = a.app.power;
        baseline = log.baseline;
    }

    private boolean auto() { return prefs.getBoolean("adaptive", false); }
    private boolean saver() { return prefs.getBoolean("saver", false); }
    private boolean active() { return a.app.status != WaylogApp.Status.OFF; }

    private String requests(int seconds) {
        return (3600 % seconds == 0 ? "" : "About ") + Math.round(3600.0 / seconds) + " requests per hour";
    }

    // Only a visible battery sheet needs fresh estimates. No polling or idle service.
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refresh(); }
    };

    void resume() {
        if (update == null || listening || !a.guard.visible()) return;
        IntentFilter events = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        events.addAction(Intent.ACTION_TIME_TICK);
        events.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(changed, events, Context.RECEIVER_NOT_EXPORTED);
        else a.registerReceiver(changed, events);
        listening = true;
        refresh();
    }

    void pause() {
        if (listening) a.unregisterReceiver(changed);
        listening = false;
    }

    private void watch(Ui.Sheet s, TextView gps, Runnable callback) {
        s.dialog.setOnShowListener(d -> {
            update = callback;
            stats = gps;
            resume();
        });
        s.dialog.setOnDismissListener(d -> {
            if (update != callback) return;
            pause();
            update = null;
            stats = null;
        });
        read();
        callback.run();
        s.show();
    }

    private void read() {
        Intent info = PowerLog.reading(a);
        log.onReceive(a, info);
        if (baseline.running()) baseline.onReceive(a, info);
        plugged = PowerLog.plugged(info);
        level = PowerLog.percent(info);
        interval = auto() && a.app.activeSeconds > 0 ? a.app.activeSeconds : Prefs.seconds(a);
        estimate = log.estimate(interval);
    }

    void refresh() {
        if (!listening || update == null) return;
        read();
        update.run();
        fixChanged();
    }

    void fixChanged() {
        if (!listening || stats == null) return;
        stats.setVisibility(active() ? View.VISIBLE : View.GONE);
        if (!active()) return;
        long now = SystemClock.elapsedRealtime();
        String text = Journey.duration(now - log.started) + " tracking  ·  " + log.fixes + " fixes";
        if (a.app.inPrivateZone) text += "\nPrivate zone · no points saved";
        else if (log.lastFix == 0) text += "  ·  Waiting for GPS";
        else {
            text += "\nLast fix " + a.screen.time(System.currentTimeMillis() - Math.max(0, now - log.lastFix), true);
            if (Float.isFinite(log.accuracy)) text += "  ·  ±" + Units.current().height(log.accuracy);
            if (log.spacingNanos > 0) text += String.format(Locale.getDefault(),
                    "  ·  %.1f s apart", log.spacingNanos / 1e9);
        }
        stats.setText(text);
    }

    void show() {
        Ui.Sheet s = ui.new Sheet("GPS & battery");
        BatteryCard card = new BatteryCard(a, s);
        card.onUsageClick(() -> {
            s.dialog.dismiss();
            if (baseline.time() == 0 || baseline.running()) baselineTest();
            else details();
        });
        s.option("Battery details", "Waylog’s share, baseline and Android usage",
                R.drawable.ic_energy, false, this::details);
        s.option("Compare intervals", "Time left and battery use at each interval",
                R.drawable.ic_insights, false, this::experiment);
        s.option("Trip planner", "Arrival charge, alerts and drain per "+Units.current().largeLabel,R.drawable.ic_route,false,()->new TripPower(a).show());
        s.option("Recording profiles","Walking, driving and travel",R.drawable.ic_route,false,()->RecordingProfiles.show(a));
        TextView title = s.line("Tracking interval", true);
        TextView mode = s.line("", false);
        TextView[] buttons = presets(s);
        s.option("Custom interval", "Choose 1 to 300 seconds", 0, false, this::customInterval);
        TextView gps = s.line("", false);
        s.line("Recording options", true);
        s.option("Progress & fitness sensors","Optional offline voice, vibration and Bluetooth sensors",0,false,()->new CoachPanel(a).show());
        LinearLayout modes = ui.group();
        s.content.addView(modes, ui.row(WRAP_CONTENT));
        CompoundButton adaptive = toggle(modes, "Adaptive GPS", "Adjusts from 3 to 60 seconds with motion.", () -> {
            prefs.edit().putBoolean("adaptive", !auto()).putBoolean("saver", false).apply();
            apply();
        });
        CompoundButton saving = toggle(modes, "Battery saver", "Waits at least 60 seconds between fixes.", () -> {
            prefs.edit().putBoolean("adaptive", false).putBoolean("saver", !saver()).apply();
            apply();
        });
        CompoundButton filter = toggle(modes, "GPS quality filter", "Filters jumps, drift and fixes worse than 75 m.", () -> {
            prefs.edit().putBoolean("filter", !prefs.getBoolean("filter", false)).apply();
            refresh();
        });
        s.line("Choosing a fixed interval turns off Adaptive GPS and Battery saver.", false);
        watch(s, gps, () -> {
            card.update(interval, level, plugged, estimate);
            title.setText(a.getString(R.string.tracking_interval, PowerLog.label(interval)));
            String state = auto() ? "Adaptive" : saver() ? "Battery saver" : "Fixed";
            mode.setText(a.getString(R.string.interval_mode, state, requests(interval),
                    a.getSystemService(PowerManager.class).isPowerSaveMode() ? a.getString(R.string.saver_active) : ""));
            for (int i = 0; i < buttons.length; i++) {
                boolean chosen = !auto() && !saver() && PowerLog.CHOICES[i] == interval;
                TextView button = buttons[i];
                if (button.isSelected() == chosen) continue;
                button.setSelected(chosen);
                button.setTextColor(chosen ? WHITE : BLUE);
                ui.clickable(button, chosen ? BLUE : WHITE, 12);
            }
            adaptive.setChecked(auto());
            saving.setChecked(saver());
            filter.setChecked(prefs.getBoolean("filter", false));
        });
    }

    // The app uses the platform Material theme and supports Android 8 and up.
    @android.annotation.SuppressLint("UseSwitchCompatOrMaterialCode")
    private CompoundButton toggle(LinearLayout parent, String label, String info, Runnable change) {
        if (parent.getChildCount() > 0) ui.rule(parent, 16);
        LinearLayout item = ui.stack(false);
        item.setPadding(ui.dp(16), ui.dp(12), ui.dp(14), ui.dp(12));
        LinearLayout text = ui.stack(true);
        text.addView(ui.text(label, 16, INK, false), ui.row(WRAP_CONTENT));
        TextView caption = ui.text(info, 14, MUTED, false);
        caption.setPadding(0, ui.dp(4), ui.dp(8), 0);
        text.addView(caption, ui.row(WRAP_CONTENT));
        item.addView(text, ui.flex(WRAP_CONTENT));
        Switch toggle = new Switch(a);
        toggle.setContentDescription(label);
        toggle.setOnClickListener(v -> change.run());
        item.addView(toggle);
        ui.clickable(item, WHITE, 0);
        item.setOnClickListener(v -> toggle.performClick());
        parent.addView(item, ui.row(WRAP_CONTENT));
        return toggle;
    }

    private TextView[] presets(Ui.Sheet s) {
        TextView[] results = new TextView[PowerLog.CHOICES.length];
        LinearLayout group = ui.group();
        LinearLayout.LayoutParams lp = ui.row(WRAP_CONTENT);
        lp.topMargin = ui.dp(8);
        group.setPadding(ui.dp(4), ui.dp(3), ui.dp(4), ui.dp(3));
        s.content.addView(group, lp);
        for (int start = 0; start < results.length; start += 3) {
            if (start != 0) ui.rule(group, 0);
            LinearLayout row = ui.stack(false);
            group.addView(row, ui.row(52));
            for (int i = start; i < Math.min(start + 3, results.length); i++) {
                int seconds = PowerLog.CHOICES[i];
                if (i > start) {
                    View rule = new View(a);
                    rule.setBackgroundColor(RULE);
                    row.addView(rule, ui.hairline(), ui.dp(24));
                }
                TextView option = results[i] = ui.button(PowerLog.label(seconds), 0, WHITE, BLUE);
                option.setOnClickListener(v -> setInterval(seconds));
                LinearLayout.LayoutParams size = ui.flex(48);
                size.setMargins(ui.dp(2), 0, ui.dp(2), 0);
                row.addView(option, size);
            }
        }
        return results;
    }

    private void customInterval() {
        Ui.Sheet s = a.ui.new Sheet("Custom interval", this::show);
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
            show();
        };
        s.action("Apply interval", save);
        field.setOnEditorActionListener((v, action, e) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            save.run();
            return true;
        });
        s.show();
    }

    private TextView metric(LinearLayout parent, String name) {
        if (parent.getChildCount() > 0) ui.rule(parent,16);
        LinearLayout item = ui.stack(false);
        item.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        item.setMinimumHeight(ui.dp(48));
        TextView key = ui.text(name, 15, INK, false);
        LinearLayout.LayoutParams nameSize = ui.flex(WRAP_CONTENT);
        nameSize.weight = 1.3f;
        item.addView(key, nameSize);
        TextView value = ui.text("", 15, MUTED, true);
        value.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        item.addView(value, ui.flex(WRAP_CONTENT));
        parent.addView(item, ui.row(WRAP_CONTENT));
        return value;
    }

    private void details() {
        Ui.Sheet s = ui.new Sheet("Battery details", this::show);
        BatteryCard card = new BatteryCard(a, s);
        TextView context = s.line("", false);
        s.line("Unplugged use", true);
        LinearLayout table = ui.group();
        s.content.addView(table, ui.row(WRAP_CONTENT));
        TextView full = metric(table, "From a full charge");
        TextView recorded = metric(table, "Tracking sample");
        TextView idle = metric(table, "Without tracking");
        TextView share = metric(table, "Waylog’s est. share");
        TextView cost = metric(table, "Est. since interval began");
        TextView method = s.line("", false);
        s.option("Measure baseline", "Test your phone with tracking off",
                R.drawable.ic_clock, false, this::baselineTest);
        s.option("Android battery usage", "Open Waylog’s app info, then choose Battery",
                R.drawable.ic_energy, false, this::androidUsage);
        s.line("Reset", true);
        s.option("Reset battery data", "Clear all rates and the baseline. Keep GPS history.",
                0, false, this::reset);
        watch(s, null, () -> {
            card.update(interval, level, plugged, estimate);
            boolean ready = Double.isFinite(estimate.phoneRate);
            boolean idleReady = Double.isFinite(estimate.idleRate);
            boolean attributed = Double.isFinite(estimate.trackingRate);
            context.setText(a.getString(auto() ? R.string.adaptive_forecast : R.string.steady_forecast,
                    PowerLog.label(interval)));
            full.setText(BatteryEstimate.duration(estimate.hours(100)));
            recorded.setText(sample(interval));
            idle.setText(baseline.running() ? "Test running" : idleReady ? rate(estimate.idleRate) : "No baseline");
            share.setText(attributed ? a.getString(R.string.share_of_drain, Math.round(estimate.share())) :
                    idleReady && ready ? "Inconclusive" : "—");
            ((View)cost.getParent()).setVisibility(active() ? View.VISIBLE : View.GONE);
            double used = estimate.trackingCost(log.intervalTime);
            cost.setText(!attributed || log.intervalTime == 0 ? "—" : used < .1 ? "<0.1%" :
                    String.format(Locale.getDefault(), "%.1f%%", used));
            String reason = baseline.running() ? "Baseline in progress. Open Measure baseline to finish. " :
                    !idleReady ? "Measure a baseline with tracking off to estimate Waylog’s extra use. " :
                    !ready ? "Track unplugged for at least 30 minutes and a 2% drop at this interval. " :
                    !attributed ? "No clear increase over baseline. Try longer runs in similar conditions. " : "";
            method.setText(a.getString(R.string.battery_attribution, reason));
        });
    }

    private String sample(int seconds) {
        long time = log.time(seconds);
        return time == 0 ? "No data" : Journey.duration(time) + " · " + log.drop(seconds) + "% drop";
    }

    private void baselineTest() {
        Ui.Sheet s = ui.new Sheet("Measure baseline", this::details);
        s.line("How much does your phone use without GPS tracking?", true);
        s.line("Stop tracking, unplug your phone and start the test. Match your usual screen use, apps and signal. You can lock the screen or leave Waylog.", false);
        s.line("Return here after at least 30 minutes and a 2% battery drop. Finish within 24 hours. Charging, a restart or starting tracking cancels this test.", false);
        TextView current = s.line("", true);
        TextView progress = s.line("", false);
        TextView action = s.action("Start test", () -> {
            if (baseline.running()) {
                AlertDialog confirm = new AlertDialog.Builder(a).setTitle("Unplugged for the entire test?")
                        .setMessage("Only save this baseline if the phone stayed unplugged with tracking off. It will replace any earlier baseline.")
                        .setNegativeButton("Go back", null)
                        .setPositiveButton("Yes, save", (d, which) -> {
                            if (!active() && baseline.finish()) {
                                s.dialog.dismiss();
                                details();
                            } else {
                                a.app.message("Test incomplete. Check the time and battery drop.");
                                refresh();
                            }
                        }).create();
                if (a.guard.show(confirm)) confirm.show();
            } else {
                if (active() || !baseline.start()) a.app.message("Stop tracking and unplug your phone to start.");
                refresh();
            }
        });
        TextView cancel = ui.button("Cancel test", 0, Color.TRANSPARENT, RED);
        cancel.setOnClickListener(v -> { baseline.cancel(); refresh(); });
        s.content.addView(cancel, ui.row(52));
        watch(s, null, () -> {
            boolean running = baseline.running();
            long elapsed = baseline.elapsed(SystemClock.elapsedRealtime());
            int drop = baseline.used(level);
            current.setText(running ? "Test in progress" : baseline.time() > 0 ?
                    "Saved baseline · " + rate(estimate.idleRate) : "Ready to measure");
            String info = running ? Journey.duration(elapsed) + " elapsed  ·  " + drop + "% drop" :
                    active() ? "Stop tracking first." : level < 2 ? "Charge your phone before testing." :
                    plugged ? "Unplug your phone to begin." : level + "% battery · Tracking off";
            if (baseline.time() > 0 && !running)
                info += "\nLast test · " + Journey.duration(baseline.time()) + " · " + baseline.drop() + "% drop";
            progress.setText(info);
            boolean valid = !active() && !plugged && (running ?
                    Double.isFinite(PowerLog.rate(drop, elapsed)) : level >= 2);
            action.setEnabled(valid);
            action.setAlpha(valid ? 1f : .48f);
            action.setText(running ? "Finish test" : "Start test");
            cancel.setVisibility(running ? View.VISIBLE : View.GONE);
        });
    }

    private void androidUsage() {
        try {
            a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName())));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            a.app.message("Open Android Settings → Battery → Battery usage → Waylog.");
        }
    }

    private void reset() {
        AlertDialog d = new AlertDialog.Builder(a).setTitle("Reset battery data?")
                .setMessage("This clears every interval’s measurements and the baseline, including any test in progress. Your tracks and settings stay on this phone.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset", (dialog, which) -> {
                    log.clear();
                    details();
                }).create();
        if (a.guard.show(d)) d.show();
    }

    private void experiment() {
        read();
        Ui.Sheet s = ui.new Sheet("Compare intervals", this::show);
        java.util.TreeSet<Integer> settings = log.settings();
        settings.add(Prefs.fixedSeconds(prefs));
        settings.add(interval);
        java.util.List<Integer> measured = new java.util.ArrayList<>();
        for (int seconds : settings)
            if (Double.isFinite(log.rate(seconds))) measured.add(seconds);
        if (!measured.isEmpty()) {
            int best = log.lowestDrain(), fastest = log.fastest();
            if (level > 0) s.line("Estimated time left at " + level + "% charge", true);
            else s.line("Measured phone drain", true);
            LinearLayout group = ui.group();
            s.content.addView(group, ui.row(WRAP_CONTENT));
            double slowest = log.rate(best > 0 ? best : measured.get(0));
            for (int seconds : measured) measuredRow(s, group, seconds, slowest);
            if (best > 0 && best != fastest)
                s.line("Lowest drain at " + PowerLog.label(best) + " · Highest at " + PowerLog.label(fastest), false);
            s.line("Tap an interval to use it. These averages include all phone use and time spent at each interval during adaptive tracking.", false);
        }
        settings.removeAll(measured);
        if (!settings.isEmpty()) {
            s.line("Still learning", true);
            s.line("Track unplugged for at least 30 minutes and a 2% drop per setting. Tap an interval to use it.", false);
        }
        for (int seconds : settings) {
            String cost = seconds == 1 ? "Highest" : seconds <= 5 ? "High" :
                    seconds <= 15 ? "Moderate" : seconds <= 30 ? "Lower" : "Lowest";
            String detail = requests(seconds) + " · " + cost + " expected use";
            if (log.time(seconds) > 0) detail += "\n" + sample(seconds);
            s.option(PowerLog.label(seconds), detail, 0, !auto() && !saver() && interval == seconds, () -> {
                setInterval(seconds);
                show();
            });
        }
        s.show();
    }

    private void measuredRow(Ui.Sheet sheet, LinearLayout group, int seconds, double lowestRate) {
        BatteryEstimate e = log.estimate(seconds);
        boolean selected = !auto() && !saver() && interval == seconds;
        if (group.getChildCount() > 0) ui.rule(group, 16);
        LinearLayout row = ui.stack(true);
        row.setPadding(ui.dp(16), ui.dp(13), ui.dp(16), ui.dp(13));
        ui.clickable(row, WHITE, 0);
        row.setSelected(selected);
        row.setOnClickListener(v -> {
            sheet.dialog.dismiss();
            setInterval(seconds);
            show();
        });
        group.addView(row, ui.row(WRAP_CONTENT));
        LinearLayout header = ui.stack(false);
        TextView label = ui.text(PowerLog.label(seconds), 17, selected ? BLUE : INK, true);
        if (selected) ui.adorn(label, 0, R.drawable.ic_check, BLUE);
        header.addView(label);
        if (level > 0) {
            TextView duration = ui.text(BatteryEstimate.duration(e.hours(level)), 17, INK, true);
            duration.setGravity(Gravity.END);
            header.addView(duration, ui.flex(WRAP_CONTENT));
        }
        row.addView(header, ui.row(WRAP_CONTENT));
        if (level > 0) {
            // Runtime is inversely proportional to the total drain rate at the same charge.
            LinearLayout bar = ui.stack(false);
            bar.setWeightSum(1);
            bar.setBackground(ui.box(CLOUD, 4));
            View fill = new View(a);
            fill.setBackground(ui.box(selected ? BLUE : 0xff88b6f4, 4));
            LinearLayout.LayoutParams length = ui.flex(6);
            length.weight = (float)(lowestRate / e.phoneRate);
            bar.addView(fill, length);
            LinearLayout.LayoutParams space = ui.row(6);
            space.setMargins(0, ui.dp(9), 0, ui.dp(7));
            row.addView(bar, space);
        }
        String rates = "Phone " + rate(e.phoneRate) + (Double.isFinite(e.trackingRate) ?
                "   ·   Waylog est. " + rate(e.trackingRate) : "");
        row.addView(ui.text(rates, 14, MUTED, false), ui.row(WRAP_CONTENT));
    }

    private void setInterval(int seconds) {
        Prefs.setInterval(prefs, seconds);
        apply();
    }

    private void apply() {
        if (active()) a.startService(new Intent(a,TrackingService.class));
        a.onStateChanged();
    }

    void reboot() {
        if (prefs.getBoolean("resume",false)) {
            prefs.edit().putBoolean("resume",false).apply();
            a.app.message("Resume after restart off");
            return;
        }
        boolean granted=Build.VERSION.SDK_INT<29 || a.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PackageManager.PERMISSION_GRANTED;
        AlertDialog d=new AlertDialog.Builder(a).setTitle("Resume after restart")
                .setMessage("Only resume a manual recording that was running during an orderly restart. Smart recording, force-stop and abrupt power loss require a new start. This can use battery and record your location while Waylog is closed. "+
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
