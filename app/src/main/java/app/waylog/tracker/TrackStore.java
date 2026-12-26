package app.waylog.tracker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;
import android.os.CancellationSignal;
import android.util.JsonWriter;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

final class TrackStore extends SQLiteOpenHelper {
    private static final String WINDOW = "time_ms >= ? AND time_ms < ?";
    private static final String ORDER = "time_ms, id";
    private static final String[] MAP_COLUMNS =
            {"id", "session", "time_ms", "latitude", "longitude", "accuracy_m"};
    private static final String[] EXPORT_COLUMNS =
            {"id", "session", "time_ms", "latitude", "longitude", "accuracy_m",
                    "altitude_m", "speed_mps", "bearing_deg", "offset_seconds"};

    TrackStore(Context context, String file) {
        super(context, file, null, 1);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE fixes (id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "session INTEGER NOT NULL, time_ms INTEGER NOT NULL, latitude REAL NOT NULL," +
                "longitude REAL NOT NULL, accuracy_m REAL, altitude_m REAL, speed_mps REAL," +
                "bearing_deg REAL, offset_seconds INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX fixes_time ON fixes(time_ms)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unknown Waylog database version");
    }

    Track.Fix save(long session, Location location) {
        ContentValues row = new ContentValues();
        long time = location.getTime();
        row.put("time_ms", time);
        row.put("session", session);
        row.put("latitude", location.getLatitude());
        row.put("longitude", location.getLongitude());
        row.put("offset_seconds", ZoneId.systemDefault().getRules()
                .getOffset(Instant.ofEpochMilli(time)).getTotalSeconds());
        if (location.hasAccuracy()) row.put("accuracy_m", location.getAccuracy());
        if (location.hasAltitude()) row.put("altitude_m", location.getAltitude());
        if (location.hasSpeed()) row.put("speed_mps", location.getSpeed());
        if (location.hasBearing()) row.put("bearing_deg", location.getBearing());
        long id = getWritableDatabase().insertOrThrow("fixes", null, row);
        return new Track.Fix(id, session, time, location.getLatitude(), location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Float.NaN);
    }

    private String[] args(TimeRange range) {
        return new String[]{Long.toString(range.start), Long.toString(range.end)};
    }

    Track load(TimeRange range, CancellationSignal signal) {
        Track result = new Track();
        try (Cursor c = getReadableDatabase().query(false, "fixes", MAP_COLUMNS, WINDOW,
                args(range), null, null, ORDER, null, signal)) {
            while (c.moveToNext()) {
                if (signal != null && (c.getPosition() & 1023) == 0) signal.throwIfCanceled();
                result.add(new Track.Fix(c.getLong(0), c.getLong(1), c.getLong(2),
                        c.getDouble(3), c.getDouble(4), c.isNull(5) ? Float.NaN : c.getFloat(5)));
            }
        }
        return result;
    }

    void delete(TimeRange range) {
        getWritableDatabase().delete("fixes", WINDOW, args(range));
    }

    /** Fix the upper ID so that a long-running export cannot absorb later inserts. */
    long export(TimeRange range, Writer writer) throws IOException {
        SQLiteDatabase db = getReadableDatabase();
        long maxId = DatabaseUtils.longForQuery(db, "SELECT coalesce(max(id),0) FROM fixes", null);
        long count = 0;
        try (Cursor c = db.query("fixes", EXPORT_COLUMNS, WINDOW + " AND id <= ?",
                new String[]{Long.toString(range.start), Long.toString(range.end), Long.toString(maxId)},
                null, null, ORDER);
             JsonWriter out = new JsonWriter(writer)) {
            out.beginObject();
            out.name("schemaVersion").value(1);
            out.name("exportedAtUtc").value(Instant.now().toString());
            out.name("requestedIntervalSeconds").value(Track.INTERVAL_MS / 1000);
            out.name("coordinateSystem").value("WGS84");
            out.name("range").beginObject();
            out.name("label").value(range.kind.title);
            out.name("fromInclusiveUtc").value(range.kind == TimeRange.Kind.ALL ? null :
                    Instant.ofEpochMilli(range.start).toString());
            out.name("toExclusiveUtc").value(range.end == TimeRange.OPEN_END ? null :
                    Instant.ofEpochMilli(range.end).toString());
            out.endObject();
            out.name("points").beginArray();
            while (c.moveToNext()) {
                long time = c.getLong(2);
                Instant instant = Instant.ofEpochMilli(time);
                out.beginObject();
                out.name("id").value(c.getLong(0));
                out.name("sessionId").value(c.getLong(1));
                out.name("timestampMs").value(time);
                out.name("timestampUtc").value(instant.toString());
                out.name("timestampLocal").value(instant.atOffset(ZoneOffset.ofTotalSeconds(c.getInt(9))).toString());
                out.name("latitude").value(c.getDouble(3));
                out.name("longitude").value(c.getDouble(4));
                optional(out, "accuracyMeters", c, 5);
                optional(out, "altitudeMeters", c, 6);
                optional(out, "speedMetersPerSecond", c, 7);
                optional(out, "bearingDegrees", c, 8);
                out.endObject();
                count++;
            }
            out.endArray();
            out.name("pointCount").value(count);
            out.endObject();
        }
        return count;
    }

    private static void optional(JsonWriter out, String name, Cursor cursor, int index) throws IOException {
        out.name(name);
        if (cursor.isNull(index) || !Double.isFinite(cursor.getDouble(index))) out.nullValue();
        else out.value(cursor.getDouble(index));
    }
}
