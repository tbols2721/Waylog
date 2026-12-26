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
        final double x, y; // Normalized Web Mercator for pan, zoom and hit testing.
        boolean connected;

        Fix(long id, long session, long time, double lat, double lon, float accuracy) {
            this.id = id;
            this.session = session;
            this.time = time;
            this.lat = lat;
            this.lon = lon;
            this.accuracy = accuracy;
            x = (lon + 180) / 360;
            double radians = Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, lat)));
            y = 0.5 - Math.log(Math.tan(Math.PI / 4 + radians / 2)) / (2 * Math.PI);
        }
    }

    final ArrayList<Fix> fixes = new ArrayList<>();
    long count, duration;
    double distance, minX, maxX, minY, maxY;
    private int stride = 1;
    private double unwrappedX;

    Fix last() { return fixes.isEmpty() ? null : fixes.get(fixes.size() - 1); }

    void add(Fix fix) {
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
            fix.connected = fix.session == prev.session && delta >= 0 && delta <= MAX_GAP_MS;
            if (fix.connected) {
                distance += meters(prev, fix);
                duration += delta;
                // Preserve each segment's endpoints while thinning long routes for display.
                if (prev.connected && (count - 1) % stride != 0) {
                    fixes.remove(fixes.size() - 1);
                }
            }
        }
        fixes.add(fix);
        count++;
        if (fixes.size() > MAX_DRAW_POINTS && stride < (1 << 28)) {
            stride *= 2;
            int kept = 1;
            for (int i = 1; i < fixes.size() - 1; i++) {
                Fix point = fixes.get(i);
                if (i % 2 == 0 || !point.connected || !fixes.get(i + 1).connected) {
                    fixes.set(kept++, point);
                }
            }
            fixes.set(kept++, last());
            fixes.subList(kept, fixes.size()).clear();
        }
    }

    static double meters(Fix a, Fix b) {
        double dy = Math.sin(Math.toRadians(b.lat - a.lat) / 2);
        double dx = Math.sin(Math.toRadians(b.lon - a.lon) / 2);
        double h = dy * dy + Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * dx * dx;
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
