package app.waylog.tracker;

import android.content.*;
import android.os.BatteryManager;
import android.os.SystemClock;

/** Only adjacent, unplugged battery readings taken while the same request is active count. */
final class PowerLog extends BroadcastReceiver {
    static final int[] CHOICES = {1, 3, 5, 10, 15, 30, 60, 120, 300};
    static final long MIN_TIME = 1_800_000;
    private final Context context;
    private final SharedPreferences data;
    private int seconds;
    private long lastTime;
    private int lastLevel;
    private boolean unplugged;
    int level, fixes;
    long started, lastFix;
    boolean plugged;

    PowerLog(Context c) {
        this(c,c.getSharedPreferences("battery",Context.MODE_PRIVATE));
    }
    PowerLog(Context c, SharedPreferences readings) {
        context = c;
        data = readings;
    }
    static String label(int s) { return s >= 60 ? (s / 60) + " min" : s + " s"; }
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
        lastTime = 0;
        fixes = 0;
        lastFix = 0;
        context.registerReceiver(this,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    void stop() {
        if (seconds == 0) return;
        onReceive(context,reading(context));
        context.unregisterReceiver(this);
        seconds = 0;
    }
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || seconds == 0 || !i.hasExtra(BatteryManager.EXTRA_LEVEL)) return;
        long now = SystemClock.elapsedRealtime();
        level = percent(i);
        plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED,0) != 0;
        if (lastTime != 0 && unplugged && !plugged && level <= lastLevel) {
            data.edit().putLong("time"+seconds, time(seconds)+now-lastTime)
                    .putInt("drop"+seconds,drop(seconds)+lastLevel-level).apply();
        }
        unplugged = !plugged;
        lastLevel = level;
        lastTime = now;
    }
    long time(int setting) { return data.getLong("time"+setting,0); }
    int drop(int setting) { return data.getInt("drop"+setting,0); }
    double rate(int setting) { return rate(drop(setting),time(setting)); }
    void clear() {
        data.edit().clear().apply();
        lastTime = 0;
    }
    int lowestDrain() {
        int best = 0;
        for (int s:CHOICES) if (Double.isFinite(rate(s)) && (best==0 || rate(s)<rate(best))) best=s;
        return fastest()==0?0:best;
    }
    int fastest() {
        int fastest = 0, count = 0;
        double peak = 0;
        for (int s : CHOICES) {
            double r = rate(s);
            if (Double.isFinite(r)) count++;
            if (r > peak) { peak = r; fastest = s; }
        }
        return count >= 2 ? fastest : 0;
    }
}
