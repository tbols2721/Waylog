package app.waylog.tracker;

import java.util.ArrayList;

/** The route for the visible time window. The database always keeps every fix. */
final class Track {
    static final long INTERVAL_MS = 5_000;
    static final long MAX_GAP_MS = 30_000;
    static final int MAX_DRAW_POINTS = 60_000;

    static final class Fix {
        final long id;
        final long session;
        final long time;
        final double lat, lon;
        final float accuracy;
        final int interval;
        float speed;
        double altitude = Double.NaN;
        int steps = -1; // Unavailable, disabled, or outside a continuous walking sample window.
        double x, y; // Only projected when added to a visible track.
        boolean connected, breakBefore;

        Fix(long id, long session, long time, double lat, double lon, float accuracy) {
            this(id, session, time, lat, lon, accuracy, Float.NaN, 5);
        }

        Fix(long id, long session, long time, double lat, double lon, float accuracy, float speed, int interval) {
            this.speed = speed;
            this.interval = interval;
            this.id = id;
            this.session = session;
            this.time = time;
            this.lat = lat;
            this.lon = lon;
            this.accuracy = accuracy;
        }

        private void project() {
            x = (lon + 180) / 360;
            double radians = Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, lat)));
            y = 0.5 - Math.log(Math.tan(Math.PI / 4 + radians / 2)) / (2 * Math.PI);
        }
    }

    final ArrayList<Fix> fixes = new ArrayList<>();
    long count, duration, throughId, deletionVersion, steps, stepSamples;
    TimeRange loadedRange;
    double maxSpeed;
    double distance, minX, maxX, minY, maxY;
    private int stride = 1;
    private double unwrappedX;

    Fix last() { return fixes.isEmpty() ? null : fixes.get(fixes.size() - 1); }

    void add(Fix fix) {
        fix.project();
        if (fix.steps>=0) {steps+=fix.steps;stepSamples++;}
        Fix prev = last();
        if (prev == null) {
            minX = maxX = unwrappedX = fix.x;
            minY = maxY = fix.y;
        } else {
            double dx = fix.x - prev.x;
            unwrappedX += dx - Math.rint(dx); // take the short way across the date line
            minX = Math.min(minX, unwrappedX);
            maxX = Math.max(maxX, unwrappedX);
            minY = Math.min(minY, fix.y);
            maxY = Math.max(maxY, fix.y);
            long delta = fix.time - prev.time;
            fix.connected = joins(prev, fix);
            if (fix.connected) {
                double leg = meters(prev, fix);
                distance += leg;
                // Some providers return a constant zero speed despite clear displacement.
                double uncertainty = (Float.isFinite(fix.accuracy) ? fix.accuracy : 5) +
                        (Float.isFinite(prev.accuracy) ? prev.accuracy : 5);
                if (delta > 0 && (Float.isNaN(fix.speed) || (fix.speed == 0 && leg > Math.max(10, uncertainty))))
                    fix.speed = (float) (leg * 1000 / delta);
                duration += delta;
                // Preserve each segment's endpoints while thinning long routes for display.
                if (prev.connected && (count - 1) % stride != 0) {
                    fixes.remove(fixes.size() - 1);
                }
            }
        }
        if (Float.isFinite(fix.speed)) maxSpeed = Math.max(maxSpeed, fix.speed);
        fixes.add(fix);
        count++;
        if (fixes.size() > MAX_DRAW_POINTS) {
            if (stride < (1 << 28)) stride *= 2;
            int kept = 1;
            for (int i = 1; i < fixes.size() - 1; i++) {
                Fix point = fixes.get(i);
                if (i % 2 == 0 || !point.connected || !fixes.get(i + 1).connected) {
                    fixes.set(kept++, point);
                }
            }
            fixes.set(kept++, last());
            fixes.subList(kept, fixes.size()).clear();
            // A large collection of short, independent visits may consist
            // almost entirely of endpoints. Bound display memory even then.
            if (kept > MAX_DRAW_POINTS * 9 / 10) thinFragmented();
        }
    }

    private void thinFragmented() {
        int write = 1;
        boolean connected = true;
        for (int i = 1; i < fixes.size(); i++) {
            Fix f = fixes.get(i);
            connected &= f.connected;
            if (i % 2 == 0 || i == fixes.size() - 1) {
                // Never draw a shortcut across any session or privacy break.
                f.connected = connected;
                fixes.set(write++, f);
                connected = true;
            }
        }
        fixes.subList(write, fixes.size()).clear();
    }

    boolean appendLive(Fix point) {
        if (point.id <= throughId) return true;
        if (last() != null && point.time < last().time) return false;
        add(point);
        throughId = point.id;
        return true;
    }

    static boolean joins(Fix a, Fix b) {
        long gap = b.time - a.time;
        if (b.breakBefore || a.session!=b.session || !withinInterval(gap,a.interval,b.interval)) return false;
        // Leave room for aircraft and noisy fixes. Fast path avoids trigonometry on ordinary legs.
        double limit=plausibleDistance(gap);
        return (Math.abs(a.lat-b.lat)+Math.abs(a.lon-b.lon))*111200<=limit || meters(a,b)<=limit;
    }

    static double plausibleDistance(long gap) {return Math.max(150,gap*.4);}
    static boolean withinInterval(long gap, int first, int second) {
        return gap >= 0 && gap <= Math.max(MAX_GAP_MS, 2500L * Math.max(first, second));
    }

    static double meters(Fix a, Fix b) {
        return meters(a.lat, a.lon, b.lat, b.lon);
    }

    static double meters(double lat, double lon, double otherLat, double otherLon) {
        if (lat == otherLat && lon == otherLon) return 0;
        double dy = Math.sin(Math.toRadians(otherLat - lat) / 2);
        double dx = Math.sin(Math.toRadians(otherLon - lon) / 2);
        double h = dy * dy + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(otherLat)) * dx * dx;
        return 12_742_000.0 * Math.asin(Math.sqrt(Math.min(1.0, h)));
    }

    /** Squared pixel distance to a line segment, including the stationary case. */
    static double distanceSquared(double x, double y, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay;
        double length = vx * vx + vy * vy;
        double t = length == 0 ? 0 : ((x - ax) * vx + (y - ay) * vy) / length;
        t = Math.max(0, Math.min(1, t));
        double dx = x - (ax + vx * t), dy = y - (ay + vy * t);
        return dx * dx + dy * dy;
    }
}
