package app.waylog.tracker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;
import android.os.CancellationSignal;
import java.util.List;
import java.util.Collections;
import java.util.function.Consumer;

import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

final class TrackStore extends SQLiteOpenHelper {
    private static final String WINDOW = "time_ms >= ? AND time_ms < ?";
    private static final String ORDER = "time_ms, id";
    private static final String[] EXPORT_COLUMNS =
            {"id", "session", "time_ms", "latitude", "longitude", "accuracy_m",
                    "altitude_m", "speed_mps", "bearing_deg", "offset_seconds","interval_s","break_before"};

    TrackStore(Context context, String file) {
        super(context, file, null, 2);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE fixes (id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "session INTEGER NOT NULL, time_ms INTEGER NOT NULL, latitude REAL NOT NULL," +
                "longitude REAL NOT NULL, accuracy_m REAL, altitude_m REAL, speed_mps REAL," +
                "bearing_deg REAL, offset_seconds INTEGER NOT NULL, interval_s INTEGER NOT NULL DEFAULT 5, break_before INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX fixes_time ON fixes(time_ms)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1) {
            db.execSQL("ALTER TABLE fixes ADD COLUMN interval_s INTEGER NOT NULL DEFAULT 5");
            db.execSQL("ALTER TABLE fixes ADD COLUMN break_before INTEGER NOT NULL DEFAULT 0");
        }
    }

    Track.Fix save(long session, Location location) {
        return save(session,location,5);
    }

    Track.Fix save(long session, Location location, int seconds) {
        return save(session,location,seconds,false);
    }

    Track.Fix save(long session, Location location, int seconds, boolean gap) {
        ContentValues row = new ContentValues();
        row.put("break_before",gap ? 1 : 0);
        row.put("interval_s",seconds);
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
        Track.Fix fix = new Track.Fix(id, session, time, location.getLatitude(), location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Float.NaN, location.hasSpeed() ? location.getSpeed() : Float.NaN,seconds);
        fix.breakBefore = gap;
        return fix;
    }

    private String[] args(TimeRange range) {
        return new String[]{Long.toString(range.start), Long.toString(range.end)};
    }

    Track load(TimeRange range, CancellationSignal signal) {
        Track result = new Track();
        scan(range,signal,Collections.emptyList(),result::add);
        return result;
    }

    Cursor cursor(TimeRange range, CancellationSignal signal) {
        return cursor(range,signal,0,lastId());
    }
    long lastId() {
        return DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT coalesce(max(id),0) FROM fixes",null);
    }
    Cursor cursor(TimeRange range,CancellationSignal signal,long after,long maxId) {
        SQLiteDatabase db = getReadableDatabase();
        return db.query(false,"fixes", EXPORT_COLUMNS, WINDOW + " AND id <= ? AND id > ?",
                new String[]{Long.toString(range.start),Long.toString(range.end),Long.toString(maxId),Long.toString(after)},
                null,null,ORDER,null,signal);
    }

    static Track.Fix fix(Cursor c) {
        Track.Fix point = new Track.Fix(c.getLong(0), c.getLong(1), c.getLong(2),
                c.getDouble(3), c.getDouble(4), c.isNull(5) ? Float.NaN : c.getFloat(5),
                c.isNull(7) ? Float.NaN : c.getFloat(7), c.getInt(10));
        point.breakBefore = c.getInt(11) != 0;
        return point;
    }

    static boolean privatePoint(Track.Fix f, List<Journey.Place> places) {
        for (Journey.Place place : places) if (place.hidden && place.contains(f)) return true;
        return false;
    }

    void scan(TimeRange range, CancellationSignal signal, List<Journey.Place> hide, Consumer<Track.Fix> read) {
        try (Cursor c = cursor(range,signal)) {
            boolean gap = false;
            while (c.moveToNext()) {
                if (signal != null && (c.getPosition() & 1023) == 0) signal.throwIfCanceled();
                Track.Fix f = fix(c);
                if (privatePoint(f,hide)) { gap = true; continue; }
                f.breakBefore |= gap;
                read.accept(f);
                gap = false;
            }
        }
    }

    void delete(TimeRange range) { getWritableDatabase().delete("fixes", WINDOW, args(range)); }

    long export(TimeRange range, Writer writer) throws IOException {
        return Exchange.write(this,range,writer,Exchange.Format.JSON,Collections.emptyList(),null);
    }
}
