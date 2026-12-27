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
    final BatteryBaseline baseline;
    long intervalTime;
    private int seconds;
    private long lastTime = -1, pendingTime;
    private int lastLevel;
    private boolean unplugged;
    int fixes;
    long started, lastFix;
    private long previousNanos;
    long spacingNanos;
    float accuracy = Float.NaN;
    java.util.function.BiConsumer<Integer,Integer> checkPlan;
    private Track.Fix previous;
    private double distance, uncertainty;
    private int readings;

    void position(Track.Fix p) {
        if (unplugged && lastTime>=0) {
            if (previous!=null && Track.joins(previous,p)) distance+=Track.meters(previous,p);
            if (Float.isFinite(p.accuracy)) { uncertainty+=p.accuracy; readings++; }
            previous=p;
        } else previous=null;
    }

    PowerLog(Context c) {
        this(c,c.getSharedPreferences("battery",Context.MODE_PRIVATE));
    }
    PowerLog(Context c, SharedPreferences readings) {
        context = c;
        data = readings;
        baseline = new BatteryBaseline(c, readings);
    }
    static String label(int s) { return s >= 60 && s % 60 == 0 ? (s / 60) + " min" : s + " s"; }
    static double rate(int drop, long time) {
        return time >= MIN_TIME && drop >= 2 ? drop * 3600000.0 / time : Double.NaN;
    }
    static int percent(Intent intent) {
        if (intent == null) return -1;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return level < 0 || scale <= 0 || level > scale ? -1 : Math.round(100f * level / scale);
    }
    static boolean plugged(Intent intent) {
        return intent == null || intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) != 0 ||
                intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING;
    }
    static Intent reading(Context c) {
        return c.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
    void start(int interval) {
        baseline.cancel();
        intervalTime = 0;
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
        previous=null;
        seconds = interval;
        intervalTime = 0;
        previousNanos = spacingNanos = 0;
    }
    void stop() {
        if (seconds == 0) return;
        changeInterval(0);
        context.unregisterReceiver(this);
    }
    @Override public void onReceive(Context c, Intent i) {
        if (seconds == 0) return;
        sample(seconds, SystemClock.elapsedRealtime(), percent(i), plugged(i));
        if (unplugged && checkPlan!=null) checkPlan.accept(percent(i),seconds);
    }

    // Voltage and temperature broadcasts can arrive even when the level hasn't
    // changed. Accumulate time without a timer or an XML rewrite per broadcast.
    void sample(int interval, long now, int level, boolean plugged) {
        if (seconds != interval) {
            flush(0);
            seconds = interval;
            intervalTime = 0;
            lastTime = -1;
        }
        if (level < 0 || level > 100) {
            previous=null;
            flush(0);
            lastTime = -1;
            return;
        }
        int drop = 0;
        if (lastTime >= 0 && now > lastTime && unplugged && !plugged && level <= lastLevel) {
            pendingTime += now - lastTime;
            intervalTime += now - lastTime;
            drop = lastLevel - level;
        }
        if (drop > 0 || plugged || pendingTime >= CHECKPOINT_MS) flush(drop);
        if (plugged || !unplugged) previous=null;
        unplugged = !plugged;
        lastLevel = level;
        lastTime = now;
    }

    private void flush(int drop) {
        if (pendingTime > 0 || drop > 0) {
            SharedPreferences.Editor out=data.edit().putLong("time"+seconds, time(seconds))
                    .putInt("drop"+seconds, drop(seconds)+drop);
            if (readings>0) {
                String key=(uncertainty/readings<=15?"strong":"weak")+seconds;
                out.putLong(key,data.getLong(key,0)+pendingTime)
                        .putInt(key+"loss",data.getInt(key+"loss",0)+drop);
                out.putFloat("meters"+seconds,meters(seconds)+(float)distance)
                        .putInt("tripDrop"+seconds,tripDrop(seconds)+drop);
            }
            out.apply();
        }
        distance=uncertainty=readings=0;
        pendingTime = 0;
    }
    float meters(int s) { return data.getFloat("meters"+s,0); }
    int tripDrop(int s) { return data.getInt("tripDrop"+s,0); }
    double accuracyRate(int s,boolean good) {
        String key=(good?"strong":"weak")+s;
        return rate(data.getInt(key+"loss",0),data.getLong(key,0));
    }

    long time(int setting) { return data.getLong("time"+setting,0) + (setting == seconds ? pendingTime : 0); }
    int drop(int setting) { return data.getInt("drop"+setting,0); }
    double rate(int setting) { return rate(drop(setting),time(setting)); }
    BatteryEstimate estimate(int setting) {
        return new BatteryEstimate(drop(setting), time(setting), baseline.drop(), baseline.time());
    }
    void clear() {
        baseline.cancel();
        data.edit().clear().apply();
        pendingTime = intervalTime = 0;
        previous=null;
        distance=uncertainty=readings=0;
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
