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


final class TrackStore extends SQLiteOpenHelper {
    private static final String WINDOW = "time_ms >= ? AND time_ms < ?";
    private static final String ORDER = "time_ms, id";
    // All projections start with the same columns for sorted, bounded reads.
    private static final String[] ROUTE_COLUMNS = {"id", "session", "time_ms", "latitude", "longitude",
            "accuracy_m", "speed_mps", "interval_s", "break_before"};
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
        result.throughId = lastId();
        try (Rows rows = new Rows(range, signal, 0, result.throughId, ROUTE_COLUMNS)) {
            while (rows.next()) result.add(routeFix(rows.page));
        }
        return result;
    }

    long lastId() {
        return DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT coalesce(max(id),0) FROM fixes",null);
    }

    Rows exportRows(TimeRange range, HistoryArchive archive) {
        return new Rows(range, null, archive == null ? 0 : archive.after,
                archive == null ? lastId() : archive.through, EXPORT_COLUMNS);
    }

    // Android refills a large CursorWindow by re-running the query from the beginning.
    // Seek by (time_ms, id) instead. The ID ceiling excludes concurrent GPS writes,
    // including during the second pass used to mask session endpoints.
    final class Rows implements AutoCloseable {
        private static final int BATCH = 4096;
        private final TimeRange range;
        private final CancellationSignal signal;
        private final long after, through;
        private final String[] columns;
        private Cursor page;

        Rows(TimeRange range, CancellationSignal signal, long after, long through, String[] columns) {
            this.range = range;
            this.signal = signal;
            this.after = after;
            this.through = through;
            this.columns = columns;
            rewind();
        }

        void rewind() { seek(range.start, 0); }

        private void seek(long time, long id) {
            close();
            if (signal != null) signal.throwIfCanceled();
            String t = Long.toString(time);
            page = getReadableDatabase().query(false, "fixes", columns,
                    WINDOW + " AND id > ? AND id <= ? AND (time_ms > ? OR id > ?)",
                    new String[]{t, Long.toString(range.end), Long.toString(after), Long.toString(through),
                            t, Long.toString(id)}, null, null, ORDER, Integer.toString(BATCH), signal);
        }

        boolean next() {
            if (page.getPosition() == BATCH - 1) seek(page.getLong(2), page.getLong(0));
            if (signal != null && (page.getPosition() & 511) == 0) signal.throwIfCanceled();
            return page.moveToNext();
        }

        Cursor current() { return page; }

        @Override public void close() {
            if (page != null) page.close();
        }
    }

    private static Track.Fix routeFix(Cursor c) {
        Track.Fix f = new Track.Fix(c.getLong(0), c.getLong(1), c.getLong(2),
                c.getDouble(3), c.getDouble(4), c.isNull(5) ? Float.NaN : c.getFloat(5),
                c.isNull(6) ? Float.NaN : c.getFloat(6), c.getInt(7));
        f.breakBefore = c.getInt(8) != 0;
        return f;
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
        try (Rows rows = new Rows(range, signal, 0, lastId(), ROUTE_COLUMNS)) {
            boolean gap = false;
            while (rows.next()) {
                Track.Fix f = routeFix(rows.page);
                if (!hide.isEmpty() && privatePoint(f,hide)) { gap = true; continue; }
                f.breakBefore |= gap;
                read.accept(f);
                gap = false;
            }
        }
    }

    static final class Summary {
        final double[] meters;
        final long[] duration;
        long gaps, longest, gapStart, breaks;

        Summary(int windows) {
            meters = new double[windows];
            duration = new long[windows];
        }
    }

    // Each pair contributes to every window containing both endpoints. Health
    // needs only gap information, so it never reads or projects coordinates.
    Summary summarize(TimeRange range, CancellationSignal signal, long... starts) {
        boolean distance = starts.length != 0;
        String[] columns = distance
                ? new String[]{"id", "session", "time_ms", "interval_s", "break_before", "latitude", "longitude"}
                : new String[]{"id", "session", "time_ms", "interval_s", "break_before"};
        Summary totals = new Summary(starts.length);
        long lastTime = -1, lastSession = 0;
        int lastInterval = 0;
        double lastLat = 0, lastLon = 0;
        try (Rows rows = new Rows(range, signal, 0, lastId(), columns)) {
            while (rows.next()) {
                Cursor c = rows.page;
                long session = c.getLong(1), time = c.getLong(2);
                int interval = c.getInt(3);
                double lat = distance ? c.getDouble(5) : 0, lon = distance ? c.getDouble(6) : 0;
                if (lastTime >= 0 && c.getInt(4) == 0) {
                    long delta = time - lastTime;
                    if (session != lastSession) totals.breaks++;
                    else if (!Track.withinInterval(delta, lastInterval, interval)) {
                        totals.gaps++;
                        if (delta > totals.longest) {
                            totals.longest = delta;
                            totals.gapStart = lastTime;
                        }
                    } else if (distance) {
                        double leg = Track.meters(lastLat, lastLon, lat, lon);
                        for (int i = 0; i < starts.length; i++) {
                            if (lastTime < starts[i]) continue;
                            totals.meters[i] += leg;
                            totals.duration[i] += delta;
                        }
                    }
                }
                lastSession = session;
                lastInterval = interval;
                lastTime = time;
                lastLat = lat;
                lastLon = lon;
            }
        }
        return totals;
    }

    void delete(TimeRange range) { getWritableDatabase().delete("fixes", WINDOW, args(range)); }

    long export(TimeRange range, Writer writer) throws IOException {
        return Exchange.write(this,range,writer,Exchange.Format.JSON,Collections.emptyList(),null);
    }
}
