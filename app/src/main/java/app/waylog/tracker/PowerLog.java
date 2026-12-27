package app.waylog.tracker;

import android.content.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import java.util.TreeSet;

/** Only adjacent, unplugged readings with the same request count toward drain. */
final class PowerLog extends BroadcastReceiver {
    static final int[] CHOICES = {1, 3, 5, 10, 15, 30, 60, 120, 300};
    static final long MIN_TIME = 1_800_000;
    private static final long CHECKPOINT_MS = 300_000;
    private final Context context;
    private final SharedPreferences data;
    private int seconds;
    private long lastTime = -1, pendingTime;
    private int lastLevel;
    private boolean unplugged;
    int fixes;
    long started, lastFix;
    private long previousNanos;
    long spacingNanos;
    float accuracy = Float.NaN;

    PowerLog(Context c) {
        this(c,c.getSharedPreferences("battery",Context.MODE_PRIVATE));
    }
    PowerLog(Context c, SharedPreferences readings) {
        context = c;
        data = readings;
    }
    static String label(int s) { return s >= 60 && s % 60 == 0 ? (s / 60) + " min" : s + " s"; }
    static double rate(int drop, long time) {
        return time >= MIN_TIME && drop >= 2 ? drop * 3600000.0 / time : Double.NaN;
    }
    static int percent(Intent intent) {
        return Math.round(100f * intent.getIntExtra(BatteryManager.EXTRA_LEVEL,0) /
                Math.max(1,intent.getIntExtra(BatteryManager.EXTRA_SCALE,100)));
    }
    static Intent reading(Context c) {
        return c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    void start(int interval) {
        seconds = interval;
        started = SystemClock.elapsedRealtime();
        lastTime = -1;
        fixes = 0;
        lastFix = previousNanos = spacingNanos = 0;
        accuracy = Float.NaN;
        context.registerReceiver(this,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    void fix(long nanos, float meters, boolean gap) {
        fixes++;
        lastFix = nanos / 1_000_000L;
        spacingNanos = previousNanos == 0 || gap ? 0 : nanos - previousNanos;
        previousNanos = nanos;
        accuracy = meters;
    }
    void changeInterval(int interval) {
        // Close out the old interval without re-registering the receiver.
        onReceive(context, reading(context));
        flush(0);
        seconds = interval;
        previousNanos = spacingNanos = 0;
    }
    void stop() {
        if (seconds == 0) return;
        changeInterval(0);
        context.unregisterReceiver(this);
    }
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || seconds == 0 || !i.hasExtra(BatteryManager.EXTRA_LEVEL)) return;
        sample(seconds, SystemClock.elapsedRealtime(), percent(i), i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0);
    }

    // Voltage and temperature broadcasts can arrive even when the level hasn't
    // changed. Accumulate time without a timer or an XML rewrite per broadcast.
    void sample(int interval, long now, int level, boolean plugged) {
        if (seconds != interval) {
            flush(0);
            seconds = interval;
            lastTime = -1;
        }
        int drop = 0;
        if (lastTime >= 0 && now >= lastTime && unplugged && !plugged && level <= lastLevel) {
            pendingTime += now - lastTime;
            drop = lastLevel - level;
        }
        if (drop > 0 || plugged || pendingTime >= CHECKPOINT_MS) flush(drop);
        unplugged = !plugged;
        lastLevel = level;
        lastTime = now;
    }

    private void flush(int drop) {
        if (pendingTime == 0 && drop == 0) return;
        data.edit().putLong("time"+seconds, time(seconds))
                .putInt("drop"+seconds, drop(seconds)+drop).apply();
        pendingTime = 0;
    }

    long time(int setting) { return data.getLong("time"+setting,0) + (setting == seconds ? pendingTime : 0); }
    int drop(int setting) { return data.getInt("drop"+setting,0); }
    double rate(int setting) { return rate(drop(setting),time(setting)); }
    void clear() {
        data.edit().clear().apply();
        pendingTime = 0;
        lastTime = -1;
    }
    TreeSet<Integer> settings() {
        TreeSet<Integer> all = new TreeSet<>();
        for (int s : CHOICES) all.add(s);
        if (seconds > 0) all.add(seconds);
        for (String key : data.getAll().keySet()) {
            if (!key.startsWith("time")) continue;
            int value = Prefs.parseInterval(key.substring(4));
            if (value > 0) all.add(value);
        }
        return all;
    }
    int lowestDrain() { return extreme(false); }
    int fastest() { return extreme(true); }

    private int extreme(boolean highest) {
        int best = 0, count = 0;
        double selected = 0;
        for (int s : settings()) {
            double r = rate(s);
            if (!Double.isFinite(r)) continue;
            count++;
            if (best == 0 || (highest ? r > selected : r < selected)) {
                selected = r;
                best = s;
            }
        }
        return count >= 2 ? best : 0;
    }
}
