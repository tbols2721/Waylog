package app.waylog.tracker;

import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

/** On-demand pass over the original samples. No road names, live traffic or location uploads. */
final class MotionStudy {
    static final class Commute {
        final Track.Fix from, to;
        Journey.Leg fastest, latest;
        final Map<Integer,long[]> hours = new TreeMap<>();
        int count;
        long total;
        int weekdays;
        Commute(Journey.Leg leg) { from = leg.start; to = leg.end; }
        boolean matches(Journey.Leg leg) {
            return Track.meters(from,leg.start) <= 250 && Track.meters(to,leg.end) <= 250;
        }
        void add(Journey.Leg leg) {
            int hour = hour(leg);
            long[] bucket = hours.computeIfAbsent(hour, k -> new long[2]);
            bucket[0] += leg.duration();
            bucket[1]++;
            if (fastest == null || leg.duration() < fastest.duration()) fastest = leg;
            latest = leg;
            total += leg.duration();
            count++;
            if (Instant.ofEpochMilli(leg.start.time).atZone(ZoneId.systemDefault()).getDayOfWeek().getValue() <= 5)
                weekdays++;
        }
        private static int hour(Journey.Leg leg) {
            return Instant.ofEpochMilli(leg.start.time).atZone(ZoneId.systemDefault()).getHour();
        }
        int bestHour() {
            return Collections.min(hours.keySet(), Comparator.comparingDouble(h -> hours.get(h)[0] / (double) hours.get(h)[1]));
        }
        int usualHour() {
            return Collections.max(hours.keySet(), Comparator.comparingLong(h -> hours.get(h)[1]));
        }
        String change() {
            if (count < 3) return "";
            long avg = (total - latest.duration()) / (count - 1);
            long diff = latest.duration() - avg;
            if (Math.abs(diff) > Math.max(120000, avg * .35))
                return "Last trip " + Journey.duration(Math.abs(diff)) + (diff > 0 ? " slower" : " faster") + " than usual";
            int hour = usualHour(), delta = Math.abs(hour(latest) - hour);
            if (hours.get(hour)[1] >= 2 && Math.min(delta,24-delta) >= 2) return "Unusual departure on last trip";
            return "";
        }
    }

    static final class Delay {
        final Track.Fix point;
        long time, last;
        int count;
        Delay(Track.Fix f) { point = f; }
        void add(long ms,long at) {
            if (count == 0 || at-last > 300000) count++;
            time += ms;
            last = at;
        }
    }

    final Map<String,Long> times = new LinkedHashMap<>();
    final Map<String,Long> stops = new LinkedHashMap<>();
    final List<Commute> commutes = new ArrayList<>();
    final List<Delay> delays = new ArrayList<>();
    private final Map<Long,List<Commute>> near = new HashMap<>();
    private final Map<Long,List<Delay>> slow = new HashMap<>();
    private final Journey journey;
    private final List<Journey.Place> places;
    private final android.content.SharedPreferences edits;
    private Track.Fix last, stopped;
    Track.Fix parking;
    private double drive;
    long total;
    double distance;

    MotionStudy(List<Journey.Place> places, android.content.SharedPreferences edits) {
        this.places = places;
        this.edits = edits;
        journey = new Journey(null, edits);
    }

    private static long cell(int x,int y) { return ((long)x << 32) ^ (y & 0xffffffffL); }
    private static <T> T nearby(Map<Long,List<T>> index, Track.Fix p, int scale,
                                java.util.function.Predicate<T> matches, java.util.function.Supplier<T> create) {
        int y = (int)Math.floor((p.lat+90)*scale), x = (int)Math.floor((p.lon+180)*scale);
        int span = Math.min(20,(int)Math.ceil(1 / Math.max(.05,Math.cos(Math.toRadians(p.lat)))));
        for (int dx=-span; dx<=span; dx++) for (int dy=-1;dy<=1;dy++) {
            List<T> bucket = index.get(cell(Math.floorMod(x+dx,360*scale),y+dy));
            if (bucket != null) for (T v: bucket) if (matches.test(v)) return v;
        }
        T created = create.get();
        index.computeIfAbsent(cell(Math.floorMod(x,360*scale),y), k -> new ArrayList<>()).add(created);
        return created;
    }

    void accept(Track.Fix p) {
        journey.accept(p);
        if (last == null || !Track.joins(last,p)) {
            stopped = null;
            drive = 0;
        } else {
            long dt = p.time - last.time;
            double meters = Track.meters(last,p);
            total += dt;
            distance += meters;
            double speed = p.speed;
            double noise=Float.isFinite(p.accuracy)&&Float.isFinite(last.accuracy)?p.accuracy+last.accuracy:10;
            if (dt > 0 && (!Double.isFinite(speed) || speed == 0 && meters > Math.max(8,noise))) speed = 1000 * meters / dt;
            if (dt > 0) {
                String mode = speed < .5 ? "Stationary" : speed < 2.4 ? "Walking" : speed < 7.5 ? "Cycling" : "Driving";
                times.merge(mode,dt,Long::sum);
                if (dt <= 60000 && !(p.accuracy > 65) && !(last.accuracy > 65) && speed < 75) {
                    traffic(p, speed, meters);
                } else {
                    drive = 0; stopped = null;
                }
            }
        }
        last = p;
    }

    private void traffic(Track.Fix p, double speed, double meters) {
        if (speed >= 7.5) {
            if (stopped != null) {
                long ms = last.time - stopped.time;
                if (ms >= 15000 && ms < 180000 && Track.meters(stopped,last) < 100) {
                    Track.Fix anchor = stopped;
                    Delay d = nearby(slow,anchor,1200,v -> Track.meters(v.point,anchor) < 70, () -> new Delay(anchor));
                    d.add(ms,anchor.time);
                }
            }
            parking = null;
            stopped = null;
            drive += meters;
        } else if (drive >= 100 && speed < 2.4) {
            if (stopped == null) stopped = p;
            long wait = p.time - stopped.time;
            double shift = Track.meters(stopped,p);
            if ((wait >= 90000 && shift < 60) || (wait >= 20000 && shift >= 32 && speed >= .5)) {
                parking = stopped;
                if (shift >= 32 || wait >= 180000) { drive=0; stopped=null; }
            }
        } else if (speed >= 2.4 && stopped != null && Track.meters(p,stopped) > 100) {
            stopped = null;
        }
    }

    void finish() {
        journey.finish();
        if (edits != null) Journal.join(journey.legs,edits);
        for (Journey.Leg leg : journey.legs) {
            if (leg.stop) {
                stops.merge(Journey.near(leg.start,places),leg.duration(),Long::sum);
            } else if (leg.meters >= 100 && leg.duration() > 0) {
                Commute group = nearby(near,leg.start,400,c -> c.matches(leg),() -> {
                    Commute c = new Commute(leg);
                    commutes.add(c);
                    return c;
                });
                group.add(leg);
            }
        }
        commutes.sort(Comparator.comparingInt((Commute c) -> c.count).reversed());
        for (List<Delay> items:slow.values()) for (Delay d:items) if (d.count >= 2) delays.add(d);
        delays.sort(Comparator.comparingLong((Delay d) -> d.time).reversed());
    }
}
