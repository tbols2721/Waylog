package app.waylog.tracker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

/** An explicit tracking-off comparison. No GPS, timers, jobs or foreground service. */
final class BatteryBaseline extends BroadcastReceiver {
    static final long LIMIT = 24 * BatteryEstimate.HOUR;
    private final Context context;
    private final SharedPreferences data;
    private boolean listening;
    private int lowest = 100;

    BatteryBaseline(Context c, SharedPreferences readings) {
        context = c;
        data = readings;
    }

    boolean running() { return data.contains("baseStart"); }
    int drop() { return data.getInt("baseDrop", 0); }
    long time() { return data.getLong("baseTime", 0); }
    long elapsed(long now) { return now - data.getLong("baseStart", now); }
    int used(int level) { return data.getInt("baseLevel", level) - level; }

    private int boot() {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    boolean start() {
        Intent reading = PowerLog.reading(context);
        if (!begin(SystemClock.elapsedRealtime(), boot(), PowerLog.percent(reading), PowerLog.plugged(reading)))
            return false;
        listen();
        return true;
    }

    boolean begin(long now, int boot, int level, boolean plugged) {
        if (running() || plugged || level < 2 || level > 100 || boot < 0) return false;
        lowest = level;
        data.edit().putLong("baseStart", now).putInt("baseBoot", boot).putInt("baseLevel", level).apply();
        return true;
    }

    void resume() {
        if (!running()) return;
        onReceive(context, PowerLog.reading(context));
        if (running()) listen();
    }

    private void listen() {
        if (listening) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        context.registerReceiver(this, filter);
        listening = true;
    }

    @Override public void onReceive(Context c, Intent i) {
        if (i != null && Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) cancel();
        else validate(SystemClock.elapsedRealtime(), boot(), PowerLog.percent(i), PowerLog.plugged(i));
    }

    boolean validate(long now, int boot, int level, boolean plugged) {
        if (!running()) return false;
        if (plugged || level < 0 || level > lowest || used(level) < 0 || elapsed(now) < 0 ||
                elapsed(now) > LIMIT || boot != data.getInt("baseBoot", -1)) {
            cancel();
            return false;
        }
        lowest = level;
        return true;
    }

    boolean finish() {
        Intent i = PowerLog.reading(context);
        return save(SystemClock.elapsedRealtime(), boot(), PowerLog.percent(i), PowerLog.plugged(i));
    }

    // The user also confirms continuous unplugged use, since Android may kill
    // the process or defer broadcasts during the comparison.
    boolean save(long now, int boot, int level, boolean plugged) {
        if (!validate(now, boot, level, plugged)) return false;
        int drop = used(level);
        long time = elapsed(now);
        if (!Double.isFinite(PowerLog.rate(drop, time))) return false;
        clearPending(data.edit().putInt("baseDrop", drop).putLong("baseTime", time));
        return true;
    }

    void cancel() {
        if (running() || listening) clearPending(data.edit());
    }

    private void clearPending(SharedPreferences.Editor edit) {
        edit.remove("baseStart").remove("baseLevel").remove("baseBoot").apply();
        if (listening) context.unregisterReceiver(this);
        listening = false;
    }
}
