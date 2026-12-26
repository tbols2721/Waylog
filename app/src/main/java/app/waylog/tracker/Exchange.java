package app.waylog.tracker;

import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;
import java.io.*;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

final class Exchange {
    enum Format {
        JSON("Waylog JSON","json","application/json"), GPX("GPX","gpx","application/gpx+xml"),
        CSV("Spreadsheet CSV","csv","text/csv"), GEOJSON("GeoJSON","geojson","application/geo+json"),
        MILEAGE("Mileage report","csv","text/csv");
        final String label, extension, mime;
        Format(String label,String extension,String mime) {
            this.label=label; this.extension=extension; this.mime=mime;
        }
    }
    private static final String[] METRICS = {"accuracyMeters","altitudeMeters","speedMetersPerSecond","bearingDegrees"};

    static long write(TrackStore store, TimeRange range, Writer writer, Format format,
                      List<Journey.Place> zones, SharedPreferences prefs) throws IOException {
        return write(store,range,writer,format,zones,prefs,null);
    }
    static long write(TrackStore store,TimeRange range,Writer writer,Format format,
                      List<Journey.Place> zones,SharedPreferences prefs,HistoryArchive archive) throws IOException {
        int trim=prefs==null?0:prefs.getInt("trim",0);
        if (format == Format.MILEAGE) {
            Journey route = new Journey(null,prefs);
            try (Cursor c=store.cursor(range,null)) {
                Endpoints endpoints=new Endpoints(c,trim);
                boolean gap=false;
                while (c.moveToNext()) {
                    Track.Fix f=TrackStore.fix(c);
                    if (TrackStore.privatePoint(f,zones) || endpoints.contains(f)) {gap=true; continue;}
                    f.breakBefore|=gap;
                    gap=false;
                    route.accept(f);
                }
            }
            route.finish();
            Journal.join(route.legs,prefs);
            writer.write("start_utc,end_utc,activity,purpose,miles,kilometers,duration_seconds\r\n");
            long count = 0;
            for (Journey.Leg leg : route.legs) {
                if (leg.stop || leg.meters <= 0) continue;
                String purpose = prefs.getString(leg.key(),"Unclassified");
                writer.write(String.format(Locale.US,"%s,%s,%s,%s,%.4f,%.4f,%d\r\n",
                        Instant.ofEpochMilli(leg.start.time),Instant.ofEpochMilli(leg.end.time),
                        Journal.mode(prefs,leg),purpose,leg.meters/1609.344,leg.meters/1000,leg.duration()/1000));
                count++;
            }
            writer.flush();
            return count;
        }
        long count = 0;
        boolean gpx = format == Format.GPX, geo = format == Format.GEOJSON;
        JsonWriter json = format == Format.JSON || geo ? new JsonWriter(writer) : null;
        try (Cursor c = archive==null?store.cursor(range,null):store.cursor(range,null,archive.after,archive.through)) {
            Endpoints endpoints=new Endpoints(c,trim);
            if (geo) json.beginObject().name("type").value("FeatureCollection").name("features").beginArray();
            else if (json != null) {
                json.beginObject().name("schemaVersion").value(1).name("exportedAtUtc").value(Instant.now().toString());
                if (archive!=null) archive.write(json);
                int seconds = c.moveToFirst() ? c.getInt(10) : 5;
                c.moveToPosition(-1);
                json.name("requestedIntervalSeconds").value(seconds);
                json.name("coordinateSystem").value("WGS84");
                json.name("range").beginObject().name("label").value(range.kind.title);
                json.name("fromInclusiveUtc").value(range.kind == TimeRange.Kind.ALL ? null : Instant.ofEpochMilli(range.start).toString());
                json.name("toExclusiveUtc").value(range.end == TimeRange.OPEN_END ? null : Instant.ofEpochMilli(range.end).toString());
                json.endObject().name("points").beginArray();
            } else if (gpx) {
                writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"Waylog\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk>");
            } else writer.write("id,session_id,time_utc,time_local,latitude,longitude,accuracy_m,altitude_m,speed_mps,bearing_deg,interval_s,segment_start\r\n");
            boolean gap = false;
            Track.Fix previous = null;
            while (c.moveToNext()) {
                Track.Fix f = TrackStore.fix(c);
                if (TrackStore.privatePoint(f,zones) || endpoints.contains(f)) { gap = true; continue; }
                boolean split = gap || previous == null || !Track.joins(previous,f);
                Instant instant = Instant.ofEpochMilli(f.time);
                String local = instant.atOffset(ZoneOffset.ofTotalSeconds(c.getInt(9))).toString();
                if (json != null) {
                    json.beginObject();
                    if (geo) {
                        json.name("type").value("Feature").name("geometry").beginObject().name("type").value("Point")
                                .name("coordinates").beginArray().value(f.lon).value(f.lat).endArray().endObject()
                                .name("properties").beginObject();
                    } else json.name("latitude").value(f.lat).name("longitude").value(f.lon);
                    json.name("id").value(f.id).name("sessionId").value(f.session);
                    json.name("timestampMs").value(f.time).name("timestampUtc").value(instant.toString());
                    json.name("timestampLocal").value(local).name("intervalSeconds").value(f.interval);
                    json.name("segmentStart").value(split);
                    json.name("breakBefore").value(gap || f.breakBefore);
                    for (int i=0;i<4;i++) {
                        json.name(METRICS[i]);
                        if (c.isNull(5+i) || !Double.isFinite(c.getDouble(5+i))) json.nullValue();
                        else json.value(c.getDouble(5+i));
                    }
                    if (geo) json.endObject();
                    json.endObject();
                } else if (gpx) {
                    if (split) writer.write(previous == null ? "<trkseg>" : "</trkseg><trkseg>");
                    writer.write("<trkpt lat=\""+f.lat+"\" lon=\""+f.lon+"\">");
                    if (!c.isNull(6)) writer.write("<ele>"+c.getDouble(6)+"</ele>");
                    writer.write("<time>"+instant+"</time></trkpt>");
                } else {
                    writer.write(f.id+","+f.session+","+instant+","+local+","+f.lat+","+f.lon);
                    for (int i=5;i<=8;i++) writer.write(","+(c.isNull(i) ? "" : c.getDouble(i)));
                    writer.write(","+f.interval+","+split+"\r\n");
                }
                previous=f;
                gap=false;
                count++;
            }
            if (json != null) {
                json.endArray();
                if (!geo) json.name("pointCount").value(count);
                json.endObject();
                json.flush();
            } else if (gpx) writer.write((previous == null ? "" : "</trkseg>")+"</trk></gpx>");
            writer.flush();
        }
        return count;
    }

    static final class Endpoints {
        final int radius;
        final java.util.Map<Long,Track.Fix[]> edges=new java.util.HashMap<>();
        Endpoints(Cursor c,int radius) {
            this.radius=radius;
            if (radius==0) return;
            while (c.moveToNext()) {
                Track.Fix f=TrackStore.fix(c);
                edges.computeIfAbsent(f.session,k->new Track.Fix[]{f,f})[1]=f;
            }
            c.moveToPosition(-1);
        }
        boolean contains(Track.Fix f) {
            if (radius==0) return false;
            Track.Fix[] ends=edges.get(f.session);
            return ends==null || Track.meters(ends[0],f)<=radius || Track.meters(ends[1],f)<=radius;
        }
    }

    /** Stream, validate and merge only after the entire file authenticates and parses. */
    static long merge(TrackStore store, Reader input) throws IOException {
        return merge(store,input,null);
    }
    static long merge(TrackStore store, Reader input,HistoryArchive.Recovery recovery) throws IOException {
        SQLiteDatabase db=store.getWritableDatabase();
        long inserted=0, total=0, expected=-1;
        boolean seen=false;
        int schema=-1;
        db.beginTransactionNonExclusive();
        try {
            JsonReader r=new JsonReader(input);
            r.beginObject();
            while (r.hasNext()) {
                switch (r.nextName()) {
                    case "archive" -> {
                        if (recovery==null) throw new IOException("Use encrypted restore");
                        recovery.read(r);
                        recovery.check();
                    }
                    case "schemaVersion" -> schema=r.nextInt();
                    case "pointCount" -> expected=r.nextLong();
                    case "points" -> {
                        if (seen) throw new IOException("Duplicate points list");
                        seen=true;
                        r.beginArray();
                        while (r.hasNext()) {
                            ContentValues v=readPoint(r);
                            total++;
                            if (insertNew(db,v)) inserted++;
                        }
                        r.endArray();
                    }
                    default -> r.skipValue();
                }
            }
            r.endObject();
            if (r.peek()!=JsonToken.END_DOCUMENT || !seen || schema!=1 || expected!=total)
                throw new IOException("Invalid Waylog history");
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        if (recovery!=null) recovery.finish();
        return inserted;
    }

    static boolean insertNew(SQLiteDatabase db,ContentValues v) {
        try (Cursor found=db.rawQuery("SELECT 1 FROM fixes WHERE time_ms=? AND session=? AND latitude=? AND longitude=? LIMIT 1",
                new String[]{v.getAsString("time_ms"),v.getAsString("session"),v.getAsString("latitude"),v.getAsString("longitude")})) {
            if (found.moveToFirst()) return false;
        }
        db.insertOrThrow("fixes",null,v);
        return true;
    }
    static ContentValues readPoint(JsonReader r) throws IOException {
        ContentValues v=new ContentValues();
        v.put("offset_seconds",0);
        r.beginObject();
        while (r.hasNext()) {
            String key=r.nextName();
            if (r.peek()==JsonToken.NULL) { r.nextNull(); continue; }
            switch(key) {
                case "sessionId" -> v.put("session",r.nextLong());
                case "timestampMs" -> v.put("time_ms",r.nextLong());
                case "timestampLocal" -> v.put("offset_seconds",OffsetDateTime.parse(r.nextString()).getOffset().getTotalSeconds());
                case "latitude","longitude" -> v.put(key,r.nextDouble());
                case "accuracyMeters" -> v.put("accuracy_m",r.nextDouble());
                case "altitudeMeters" -> v.put("altitude_m",r.nextDouble());
                case "speedMetersPerSecond" -> v.put("speed_mps",r.nextDouble());
                case "bearingDegrees" -> v.put("bearing_deg",r.nextDouble());
                case "breakBefore" -> v.put("break_before",r.nextBoolean()?1:0);
                case "intervalSeconds" -> {
                    int interval=r.nextInt();
                    if (interval<1 || interval>300) throw new IOException("Invalid interval");
                    v.put("interval_s",interval);
                }
                default -> r.skipValue();
            }
        }
        r.endObject();
        if (!v.containsKey("latitude") || !v.containsKey("longitude") || !v.containsKey("session") ||
                !v.containsKey("time_ms") || v.getAsLong("time_ms")<0 || v.getAsLong("time_ms")>253402300799999L ||
                !(Math.abs(v.getAsDouble("latitude"))<=90) || !(Math.abs(v.getAsDouble("longitude"))<=180))
            throw new IOException("Invalid GPS point");
        return v;
    }
}
