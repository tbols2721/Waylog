package app.waylog.tracker;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/** Main-thread diagnostic counters. GPS points always go straight to TrackStore. */
final class HealthCounters {
    private final SharedPreferences legacy, data;
    private final Map<String,Integer> updates = new HashMap<>();
    private long since;

    HealthCounters(SharedPreferences legacy, SharedPreferences data) {
        this.legacy = legacy;
        this.data = data;
    }

    int value(String key) {
        Integer current = updates.get(key);
        if (current != null) return current;
        return data.contains(key) ? data.getInt(key, 0) : legacy.getInt(key, 0);
    }

    void increment(String key, long now) {
        if (updates.isEmpty()) since = now;
        updates.put(key, value(key) + 1);
        if (now - since >= 300_000 || key.equals("outages")) flush();
    }

    void flush() {
        if (updates.isEmpty()) return;
        SharedPreferences.Editor out = data.edit();
        for (Map.Entry<String,Integer> e : updates.entrySet()) out.putInt(e.getKey(), e.getValue());
        out.apply();
        updates.clear();
    }
}
