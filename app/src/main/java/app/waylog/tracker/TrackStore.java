package app.waylog.tracker;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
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
    private final java.util.concurrent.atomic.AtomicLong deletions = new java.util.concurrent.atomic.AtomicLong();
    private SQLiteStatement recordingInsert;
    private final Object recordingLock = new Object();
    private static final String WINDOW = "time_ms >= ? AND time_ms < ?";
    private static final String ORDER = "time_ms, id";
    // All projections start with the same columns for sorted, bounded reads.
    private static final String[] ROUTE_COLUMNS = {"id", "session", "time_ms", "latitude", "longitude",
            "accuracy_m", "speed_mps", "interval_s", "break_before", "altitude_m", "walk_steps"};
    private static final String[] EXPORT_COLUMNS =
            {"id", "session", "time_ms", "latitude", "longitude", "accuracy_m",
                    "altitude_m", "speed_mps", "bearing_deg", "offset_seconds","interval_s","break_before"};

    TrackStore(Context context, String file) {
        super(context, file, null, 4);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE fixes (id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "session INTEGER NOT NULL, time_ms INTEGER NOT NULL, latitude REAL NOT NULL," +
                "longitude REAL NOT NULL, accuracy_m REAL, altitude_m REAL, speed_mps REAL," +
                "bearing_deg REAL, offset_seconds INTEGER NOT NULL, interval_s INTEGER NOT NULL DEFAULT 5, break_before INTEGER NOT NULL DEFAULT 0, walk_steps INTEGER)");
        db.execSQL("CREATE INDEX fixes_time ON fixes(time_ms)");
        createImports(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1) {
            db.execSQL("ALTER TABLE fixes ADD COLUMN interval_s INTEGER NOT NULL DEFAULT 5");
            db.execSQL("ALTER TABLE fixes ADD COLUMN break_before INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion<3) db.execSQL("ALTER TABLE fixes ADD COLUMN walk_steps INTEGER");
        if (oldVersion<4) createImports(db);
    }

    private static void createImports(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE fixes ADD COLUMN import_batch INTEGER");
        db.execSQL("CREATE INDEX fixes_import_batch ON fixes(import_batch)");
        db.execSQL("CREATE INDEX fixes_session_time ON fixes(session,time_ms)");
        db.execSQL("CREATE TABLE import_batches (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "format TEXT NOT NULL, added INTEGER NOT NULL, created INTEGER NOT NULL,fingerprint TEXT NOT NULL)");
        db.execSQL("CREATE TABLE pending_history_metadata (key TEXT PRIMARY KEY)");
    }
    long deletionVersion() {return deletions.get();}
    void historyChanged() {deletions.incrementAndGet();}

    Track.Fix save(long session, Location location) {
        return save(session,location,5);
    }

    Track.Fix save(long session, Location location, int seconds) {
        return save(session,location,seconds,false);
    }

    Track.Fix save(long session, Location location, int seconds, boolean gap) {
        return save(session,location,seconds,gap,-1);
    }

    Track.Fix save(long session, Location location, int seconds, boolean gap,int steps) {
        long time = location.getTime();
        long id;
        // Keep one prepared statement across callbacks. Every fix still has its
        // own SQLite commit, including when the screen is off or the app exits.
        synchronized (recordingLock) {
            if (recordingInsert == null) {
                recordingInsert = getWritableDatabase().compileStatement(
                        "INSERT INTO fixes (session,time_ms,latitude,longitude,offset_seconds," +
                        "interval_s,break_before,accuracy_m,altitude_m,speed_mps,bearing_deg,walk_steps) " +
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)");
            }
            SQLiteStatement insert = recordingInsert;
            insert.bindLong(1, session);
            insert.bindLong(2, time);
            insert.bindDouble(3, location.getLatitude());
            insert.bindDouble(4, location.getLongitude());
            insert.bindLong(5, ZoneId.systemDefault().getRules()
                    .getOffset(Instant.ofEpochMilli(time)).getTotalSeconds());
            insert.bindLong(6, seconds);
            insert.bindLong(7, gap ? 1 : 0);
            if (location.hasAccuracy()) insert.bindDouble(8, location.getAccuracy()); else insert.bindNull(8);
            if (location.hasAltitude()) insert.bindDouble(9, location.getAltitude()); else insert.bindNull(9);
            if (location.hasSpeed()) insert.bindDouble(10, location.getSpeed()); else insert.bindNull(10);
            if (location.hasBearing()) insert.bindDouble(11, location.getBearing()); else insert.bindNull(11);
            if (steps>=0) insert.bindLong(12,steps); else insert.bindNull(12);
            id = insert.executeInsert();
        }
        Track.Fix fix = new Track.Fix(id, session, time, location.getLatitude(), location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : Float.NaN, location.hasSpeed() ? location.getSpeed() : Float.NaN,seconds);
        fix.breakBefore = gap;
        fix.steps=steps;
        if (location.hasAltitude()) fix.altitude = location.getAltitude();
        return fix;
    }

    @Override public void close() {
        synchronized (recordingLock) {
            if (recordingInsert != null) recordingInsert.close();
            recordingInsert = null;
            super.close();
        }
    }

    private String[] args(TimeRange range) {
        return new String[]{Long.toString(range.start), Long.toString(range.end)};
    }

    Track load(TimeRange range, CancellationSignal signal) {
        Track result = new Track();
        result.loadedRange = range;
        result.deletionVersion = deletions.get();
        result.throughId = lastId();
        try (Rows rows = new Rows(range, signal, 0, result.throughId, ROUTE_COLUMNS)) {
            while (rows.next()) result.add(routeFix(rows.page));
        }
        return result;
    }

    // A quick return to the same map usually needs only a few new rows.
    // A changed range, deletion, long absence or late import needs a full read.
    List<Track.Fix> updates(Track displayed, TimeRange range, CancellationSignal signal) {
        TimeRange prior = displayed.loadedRange;
        if (prior == null || prior.start != range.start || prior.end != range.end ||
                displayed.deletionVersion != deletions.get()) return null;
        long after = displayed.throughId;
        long through = lastId();
        if (through < after || through - after > 256) return null;
        if (through == after) return Collections.emptyList();
        long previousTime = displayed.last() == null ? -1 : displayed.last().time;
        List<Track.Fix> added = new java.util.ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(false, "fixes", ROUTE_COLUMNS,
                "id > ? AND id <= ?", new String[]{Long.toString(after), Long.toString(through)},
                null, null, "id", null, signal)) {
            while (cursor.moveToNext()) {
                Track.Fix fix = routeFix(cursor);
                if (!range.contains(fix.time)) continue;
                if (fix.time < previousTime) return null;
                previousTime = fix.time;
                added.add(fix);
            }
        }
        return displayed.deletionVersion == deletions.get() ? added : null;
    }

    boolean hasFixes(TimeRange range) {
        return DatabaseUtils.longForQuery(getReadableDatabase(),
                "SELECT EXISTS(SELECT 1 FROM fixes WHERE " + WINDOW + ")", args(range)) != 0;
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
        if (!c.isNull(9)) f.altitude = c.getDouble(9);
        if (!c.isNull(10)) f.steps=c.getInt(10);
        return f;
    }

    static Track.Fix fix(Cursor c) {
        Track.Fix point = new Track.Fix(c.getLong(0), c.getLong(1), c.getLong(2),
                c.getDouble(3), c.getDouble(4), c.isNull(5) ? Float.NaN : c.getFloat(5),
                c.isNull(7) ? Float.NaN : c.getFloat(7), c.getInt(10));
        point.breakBefore = c.getInt(11) != 0;
        if (!c.isNull(6)) point.altitude = c.getDouble(6);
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
                        for (int i = 0; leg<=Track.plausibleDistance(delta) && i < starts.length; i++) {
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

    void clearSteps() {
        getWritableDatabase().execSQL("UPDATE fixes SET walk_steps=NULL WHERE walk_steps IS NOT NULL");
        deletions.incrementAndGet();
    }

    void delete(TimeRange range) {
        if (getWritableDatabase().delete("fixes", WINDOW, args(range)) > 0) deletions.incrementAndGet();
    }

    long export(TimeRange range, Writer writer) throws IOException {
        return Exchange.write(this,range,writer,Exchange.Format.JSON,Collections.emptyList(),null);
    }
}
