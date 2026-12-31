package app.waylog.tracker;

import android.database.Cursor;
import android.os.CancellationSignal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Read-only, on-demand views of original fixes. No visit or coordinate index is persisted. */
final class DayHistory {
    static TimeRange window(LocalDate day, ZoneId zone) {
        return TimeRange.custom(day.atStartOfDay(zone).toInstant().toEpochMilli(),
                day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
    }
    static LocalDate date(long stamp, ZoneId zone) {
        return Instant.ofEpochMilli(stamp).atZone(zone).toLocalDate();
    }
    static final class Visit {
        final Journey.Place place;
        long episodes, dwell;
        boolean inside;
        Visit(Journey.Place place) { this.place=place; }
    }
    static final class Summary {
        long samples, observed, breaks;
        double meters;
        Track.Fix last;
        final List<Visit> places=new ArrayList<>();
        Summary(List<Journey.Place> saved) {
            for (Journey.Place p:saved) if (!p.hidden) places.add(new Visit(p));
        }
        void accept(Track.Fix fix) {
            boolean connected=last!=null && Track.joins(last,fix);
            if (connected) { observed+=fix.time-last.time; meters+=Track.meters(last,fix); }
            else if(last!=null) breaks++;
            for(Visit v:places) {
                boolean inside=v.place.contains(fix);
                if(inside) {
                    if(connected && v.inside) v.dwell+=fix.time-last.time;
                    else v.episodes++;
                }
                v.inside=inside;
            }
            last=fix; samples++;
        }
    }
    static Summary day(TrackStore store, TimeRange range, List<Journey.Place> all,
                       List<Journey.Place> targets, CancellationSignal cancel) {
        Summary s=new Summary(targets); store.scan(range,cancel,all,s::accept); return s;
    }
    // Timestamp index skips completely empty periods without reading intervening years.
    static Long previousStamp(TrackStore store,long before,CancellationSignal cancel) {
        try(Cursor c=store.getReadableDatabase().rawQuery("SELECT time_ms FROM fixes WHERE time_ms<? "+
                "ORDER BY time_ms DESC LIMIT 1",new String[]{Long.toString(before)},cancel)) {
            return c.moveToFirst()?c.getLong(0):null;
        }
    }
    static final class Hit {
        final long session,stamp;
        final String title;
        Hit(long s,long t,String name) { session=s;stamp=t;title=name; }
    }
    // The existing sparse journal is the search index; never decode or search photo payloads.
    static List<Hit> matches(Map<String,?> edits,String input) {
        String q=input.trim().toLowerCase(Locale.ROOT);
        if(q.isEmpty())return Collections.emptyList();
        HashMap<String,Hit> hits=new HashMap<>();
        for(Map.Entry<String,?> entry:edits.entrySet()) {
            String k=entry.getKey();
            if(!k.startsWith("journal.trip."))continue;
            String[] p=k.split("\\.",5);
            if(p.length!=5 || !(p[4].equals("name") || p[4].equals("note") || p[4].equals("category") || p[4].equals("mode")))continue;
            if(!(entry.getValue() instanceof String value) || !value.toLowerCase(Locale.ROOT).contains(q))continue;
            try {
                String base="journal.trip."+p[2]+"."+p[3];
                Object n=edits.get(base+".name");
                hits.put(base,new Hit(Long.parseLong(p[2]),Long.parseLong(p[3]),n instanceof String name&&!name.trim().isEmpty()?name:"Journal entry"));
            } catch(NumberFormatException ignored) { /* Malformed imported metadata is not a trip. */ }
        }
        ArrayList<Hit> sorted=new ArrayList<>(hits.values());
        sorted.sort(Comparator.comparingLong((Hit h)->h.stamp).reversed().thenComparingLong(h->h.session));
        return sorted;
    }
    // Deleted fixes and anchors in privacy zones cannot reappear through old journal keys.
    static boolean visible(TrackStore store,Hit h,List<Journey.Place> all,CancellationSignal cancel) {
        if(h.stamp==Long.MAX_VALUE)return false;
        boolean[] ok={false};
        store.scan(TimeRange.custom(h.stamp,h.stamp+1),cancel,all,f->{if(f.session==h.session)ok[0]=true;});
        return ok[0];
    }
}
