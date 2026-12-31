package app.waylog.tracker;

import android.content.ContentValues;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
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
            try (TrackStore.Rows rows = store.exportRows(range, null)) {
                Endpoints endpoints=new Endpoints(rows,trim);
                boolean gap=false;
                while (rows.next()) {
                    Track.Fix f=TrackStore.fix(rows.current());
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
        try (TrackStore.Rows rows = store.exportRows(range, archive)) {
            Endpoints endpoints=new Endpoints(rows,trim);
            if (geo) json.beginObject().name("type").value("FeatureCollection").name("features").beginArray();
            else if (json != null) {
                json.beginObject().name("schemaVersion").value(1).name("exportedAtUtc").value(Instant.now().toString());
                if (archive!=null) archive.write(json);
                Cursor c = rows.current();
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
            while (rows.next()) {
                Cursor c = rows.current();
                Track.Fix f = TrackStore.fix(c);
                if (TrackStore.privatePoint(f,zones) || endpoints.contains(f)) { gap = true; continue; }
                boolean split = gap || previous == null || !Track.joins(previous,f);
                Instant instant = Instant.ofEpochMilli(f.time);
                String local = gpx ? null : instant.atOffset(ZoneOffset.ofTotalSeconds(c.getInt(9))).toString();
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
        Endpoints(TrackStore.Rows rows,int radius) {
            this.radius=radius;
            if (radius==0) return;
            while (rows.next()) {
                Track.Fix f=TrackStore.fix(rows.current());
                edges.computeIfAbsent(f.session,k->new Track.Fix[]{f,f})[1]=f;
            }
            rows.rewind();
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
        try (Inserter inserter = new Inserter(db)) {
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
                            if (inserter.insert(v)) inserted++;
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

    /** One prepared statement per import. Bind coordinates as doubles for exact duplicate checks. */
    static final class Inserter implements AutoCloseable {
        private final SQLiteStatement insert,shared;
        private static final String[] OPTIONAL = {"accuracy_m", "altitude_m", "speed_mps", "bearing_deg"};

        Inserter(SQLiteDatabase db) {
            insert = db.compileStatement("INSERT INTO fixes (session,time_ms,latitude,longitude," +
                    "offset_seconds,interval_s,break_before,accuracy_m,altitude_m,speed_mps,bearing_deg) " +
                    "SELECT ?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11 WHERE NOT EXISTS " +
                    "(SELECT 1 FROM fixes WHERE time_ms=?2 AND session=?1 AND latitude=?3 AND longitude=?4)");
            // A subsequent confirmed legacy import can share an already imported
            // fix; its first batch must no longer own that row exclusively.
            shared=db.compileStatement("UPDATE fixes SET import_batch=NULL WHERE import_batch IS NOT NULL " +
                    "AND session=? AND time_ms=? AND latitude=? AND longitude=?");
        }

        boolean insert(ContentValues v) {
            insert.bindLong(1, v.getAsLong("session"));
            insert.bindLong(2, v.getAsLong("time_ms"));
            insert.bindDouble(3, v.getAsDouble("latitude"));
            insert.bindDouble(4, v.getAsDouble("longitude"));
            insert.bindLong(5, v.getAsLong("offset_seconds"));
            insert.bindLong(6, v.containsKey("interval_s") ? v.getAsLong("interval_s") : 5);
            insert.bindLong(7, v.containsKey("break_before") ? v.getAsLong("break_before") : 0);
            for (int i = 0; i < OPTIONAL.length; i++) {
                Double value = v.getAsDouble(OPTIONAL[i]);
                if (value == null) insert.bindNull(8 + i);
                else insert.bindDouble(8 + i, value);
            }
            if (insert.executeInsert()!=-1) return true;
            shared.bindLong(1,v.getAsLong("session"));
            shared.bindLong(2,v.getAsLong("time_ms"));
            shared.bindDouble(3,v.getAsDouble("latitude"));
            shared.bindDouble(4,v.getAsDouble("longitude"));
            shared.executeUpdateDelete();
            return false;
        }

        @Override public void close() { insert.close();shared.close(); }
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
