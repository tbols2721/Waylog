package app.waylog.tracker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One pass through unthinned fixes. Stop candidates are committed only after a dwell. */
final class Journey {
    static final long DWELL = 180_000;
    static final int RADIUS = 60;
    static final class Place {
        final String name;
        final double lat, lon;
        final int radius;
        final boolean hidden, block;
        final String address; // null for ordinary places; Home metadata is local-only.
        Place(String name, double lat, double lon, int radius, boolean hidden) {
            this(name,lat,lon,radius,hidden,false);
        }
        Place(String name, double lat, double lon, int radius, boolean hidden, boolean block) {
            this(name,lat,lon,radius,hidden,block,null);
        }
        Place(String name,double lat,double lon,int radius,boolean hidden,boolean block,String address) {
            this.address=address;
            this.block = block;
            this.name = name;
            this.lat = lat;
            this.lon = lon;
            this.radius = radius;
            this.hidden = hidden || block;
        }
        boolean home() { return address!=null; }
        boolean contains(Track.Fix f) {
            // A latitude degree spans over 111 km on Track's spherical Earth.
            return Math.abs(lat - f.lat) * 111000 <= radius && Track.meters(lat, lon, f.lat, f.lon) <= radius;
        }
    }

    static final class Leg {
        final Track.Fix start;
        Track.Fix end;
        final boolean stop;
        double meters;
        Leg(Track.Fix first, boolean stop) { this.start = end = first; this.stop = stop; }
        void add(Track.Fix point) {
            meters += Track.meters(end, point);
            end = point;
        }
        long duration() { return end.time - start.time; }
        String key() { return "trip." + start.session + "." + start.time; }
        String mode() {
            if (stop || duration() == 0) return "Stationary";
            double speed = 1000 * meters / duration();
            return speed < .5 ? "Stationary" : speed < 2.4 ? "Walking" :
                    speed < 7.5 ? "Cycling" : "Driving";
        }
    }

    final ArrayList<Leg> legs = new ArrayList<>();
    final ArrayList<Leg> visits = new ArrayList<>();
    private Leg moving, candidate, visit;
    private Track.Fix last;
    private final Place target;
    private final android.content.SharedPreferences edits;
    Journey(Place target) { this(target,null); }
    private final long[] splitTimes;
    Journey(Place target,android.content.SharedPreferences edits) {
        this.target = target;
        this.edits = edits;
        // Only look up a per-session key when there is a split at this time.
        splitTimes = edits == null ? new long[0] : edits.getAll().keySet().stream()
                .filter(key -> key.startsWith("split."))
                .mapToLong(key -> {
                    try { return Long.parseLong(key.substring(key.lastIndexOf('.') + 1)); }
                    catch (NumberFormatException ignored) { return -1L; }
                }).sorted().toArray();
    }

    void accept(Track.Fix f) {
        boolean join = last != null && Track.joins(last, f);
        if (!join) {
            finish();
            moving = new Leg(f, false);
            candidate = new Leg(f, true);
        } else if (Track.meters(candidate.start, f) <= RADIUS) {
            candidate.add(f);
        } else {
            if (candidate.duration() >= DWELL) {
                if (moving.duration() > 0) legs.add(moving);
                legs.add(candidate);
                moving = new Leg(last, false);
            } else {
                moving.meters += candidate.meters;
                moving.end = last;
            }
            moving.add(f);
            candidate = new Leg(f, true);
        }
        if (target != null && target.contains(f)) {
            if (visit == null) {
                visit = new Leg(f, true);
                visits.add(visit);
            } else visit.add(f);
        } else visit = null;
        last = f;
        if (join && splitTimes.length > 0 && java.util.Arrays.binarySearch(splitTimes, f.time) >= 0
                && edits.contains(Journal.mark(f))) {
            finish();
            last=f;
            moving=new Leg(f,false);
            candidate=new Leg(f,true);
        }
    }

    void finish() {
        if (candidate == null) return;
        if (candidate.duration() >= DWELL) {
            if (moving.duration() > 0) legs.add(moving);
            legs.add(candidate);
        } else {
            moving.meters += candidate.meters;
            moving.end = candidate.end;
            legs.add(moving);
        }
        candidate = moving = visit = null;
        last = null;
    }

    static String near(Track.Fix fix, List<Place> places) {
        for (Place p : places) if (p.contains(fix)) return p.name;
        return String.format(Locale.US, "%.4f, %.4f", fix.lat, fix.lon);
    }
    static String duration(long ms) {
        long s = ms / 1000;
        if (s >= 3600) return s / 3600 + "h " + s / 60 % 60 + "m";
        return s / 60 + "m " + s % 60 + "s";
    }
    static String distance(double m) {
        return m < 1000 ? Math.round(m) + " m" : String.format(Locale.getDefault(),"%.2f km",m / 1000);
    }
    static String speed(double mps) {
        return Double.isFinite(mps) ? String.format(Locale.getDefault(),"%.1f km/h",mps * 3.6) : "—";
    }
}
