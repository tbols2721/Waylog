package app.waylog.tracker;

/** Unplugged drain in percentage points per hour. No battery capacity assumption. */
final class BatteryEstimate {
    static final long HOUR = 3_600_000;
    final double phoneRate, idleRate, trackingRate;

    BatteryEstimate(int drop, long time, int idleDrop, long idleTime) {
        phoneRate = PowerLog.rate(drop, time);
        idleRate = PowerLog.rate(idleDrop, idleTime);
        double extra = phoneRate - idleRate;
        // Each pair of whole-percent endpoints can be off by a point. Avoid
        // attributing noise (or an apparent battery gain) to GPS.
        double resolution = time > 0 && idleTime > 0 ? HOUR / (double) time + HOUR / (double) idleTime
                : Double.POSITIVE_INFINITY;
        trackingRate = extra > resolution ? extra : Double.NaN;
    }

    double share() { return 100 * trackingRate / phoneRate; }

    double trackingCost(long unpluggedMs) { return trackingRate * unpluggedMs / HOUR; }

    /** Project using all device loads. The phone still has to power other apps. */
    double hours(int level) {
        return level < 0 || level > 100 ? Double.NaN : level / phoneRate;
    }

    static String duration(double hours) {
        if (!Double.isFinite(hours) || hours < 0) return "Learning";
        if (hours == 0) return "0 min";
        if (hours < 5.0 / 60) return "<5 min";
        long minutes = Math.round(hours * 12) * 5;
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + "h" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + "m");
    }
}
