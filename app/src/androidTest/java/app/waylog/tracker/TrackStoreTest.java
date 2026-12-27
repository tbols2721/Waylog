package app.waylog.tracker;

import android.content.Context;
import android.location.Location;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.StringWriter;
import java.io.Writer;
import java.time.Instant;
import java.time.OffsetDateTime;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class TrackStoreTest {
    private static final String FILE = "waylog-test.db";
    private Context context;
    private TrackStore store;
    private static final long START = 1_800_000_000_000L;

    @Before public void open() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(FILE);
        store = new TrackStore(context, FILE);
    }

    @After public void close() {
        store.close();
        context.deleteDatabase(FILE);
    }

    private Location fix(long millis, double latitude) {
        Location l = new Location("gps");
        l.setTime(millis);
        l.setLatitude(latitude);
        l.setLongitude(-87.623);
        l.setAccuracy(3.5f);
        return l;
    }

    @Test public void localStepsFollowRangeButNeverLeaveWithAnExport() throws Exception {
        TimeRange period=TimeRange.custom(START,START+15000);
        store.save(1,fix(START,41.883),5,false,-1);
        store.save(1,fix(START+5000,41.88305),5,false,9);
        store.save(1,fix(START+10000,41.8831),5,false,8);
        store.save(1,fix(START+15000,41.8832),5,false,7);
        Track t=store.load(period,null);
        assertEquals(17,t.steps);
        assertEquals(2,t.stepSamples);
        assertEquals(8,t.last().steps);
        StringWriter json=new StringWriter();store.export(period,json);
        assertFalse(json.toString().toLowerCase(java.util.Locale.ROOT).contains("step"));
        store.clearSteps();
        assertNull(store.updates(t,period,null));
        Track cleared=store.load(period,null);
        assertEquals(0,cleared.stepSamples);
        assertEquals(3,cleared.count);
        assertEquals(t.distance,cleared.distance,0);
    }

    @Test public void resumeAddsOnlyNewFixesAndFallsBackOnChangedHistory() {
        TimeRange period = TimeRange.custom(START, START + 100000);
        assertFalse(store.hasFixes(period));
        store.save(10, fix(START, 40));
        assertTrue(store.hasFixes(period));
        Track track = store.load(period, null);
        assertTrue(store.updates(track, period, null).isEmpty());
        store.save(10, fix(START + 5000, 40), 5);
        store.save(10, fix(START + 10000, 40.0001), 5);
        java.util.List<Track.Fix> pending = store.updates(track, period, null);
        assertEquals(2, pending.size());
        for (Track.Fix point : pending) assertTrue(track.appendLive(point));
        assertEquals(3, track.count);
        assertEquals(10000, track.duration);
        assertEquals(store.load(period, null).distance, track.distance, .00001);
        assertNull(store.updates(track, TimeRange.custom(START, START + 200000), null));
        store.save(10, fix(START + 8000, 40.0002), 5);
        assertNull(store.updates(track, period, null));
        Track refreshed = store.load(period, null);
        store.delete(TimeRange.custom(START, START + 1000));
        assertNull(store.updates(refreshed, period, null));
        assertEquals(3, store.load(period, null).count);
    }

    @Test public void preparedRecordingKeepsEveryFixAndClearsMissingMetrics() throws Exception {
        Location first = fix(START, 41.123456789);
        first.setAltitude(111.75);
        first.setBearing(135.5f);
        first.setSpeed(2.125f);
        store.save(1, first, 5);
        Location next = new Location("gps");
        next.setTime(START + 5000);
        next.setLatitude(first.getLatitude());
        next.setLongitude(first.getLongitude());
        store.save(1, next, 5);
        store.close();
        next.setTime(START + 12000);
        store.save(2, next, 7, true);
        StringWriter text = new StringWriter();
        assertEquals(3, store.export(TimeRange.preset(TimeRange.Kind.ALL), text));
        JSONArray points = new JSONObject(text.toString()).getJSONArray("points");
        JSONObject recorded = points.getJSONObject(0), stationary = points.getJSONObject(1);
        assertEquals(41.123456789, recorded.getDouble("latitude"), 0);
        assertEquals(111.75, recorded.getDouble("altitudeMeters"), 0);
        assertEquals(135.5, recorded.getDouble("bearingDegrees"), 0);
        assertEquals(2.125, recorded.getDouble("speedMetersPerSecond"), 0);
        assertEquals(3.5, recorded.getDouble("accuracyMeters"), 0);
        assertEquals(5000, stationary.getLong("timestampMs") - recorded.getLong("timestampMs"));
        for (String name : new String[]{"altitudeMeters", "speedMetersPerSecond", "bearingDegrees", "accuracyMeters"})
            assertTrue(stationary.isNull(name));
        assertEquals(7, points.getJSONObject(2).getInt("intervalSeconds"));
        assertTrue(points.getJSONObject(2).getBoolean("breakBefore"));
    }

    @Test public void historyAndExportSurviveReopen() throws Exception {
        Location first = fix(START, 41.882);
        first.setAltitude(179);
        first.setSpeed(2.5f);
        first.setBearing(90);
        store.save(1, first);
        store.save(1, fix(START + 5000, 41.8821));
        store.save(2, fix(START + 10000, 41.883));
        store.close();
        store = new TrackStore(context, FILE);

        TimeRange window = TimeRange.custom(START, START + 10000);
        Track data = store.load(window, null);
        assertEquals(2, data.count);
        assertEquals(5000, data.duration);
        StringWriter text = new StringWriter();
        assertEquals(2, store.export(window, text));
        JSONObject json = new JSONObject(text.toString());
        assertEquals(5, json.getInt("requestedIntervalSeconds"));
        assertEquals(2, json.getInt("pointCount"));
        JSONArray points = json.getJSONArray("points");
        JSONObject p = points.getJSONObject(0);
        assertEquals(START, p.getLong("timestampMs"));
        assertEquals(Instant.ofEpochMilli(START), Instant.parse(p.getString("timestampUtc")));
        assertEquals(Instant.ofEpochMilli(START), OffsetDateTime.parse(p.getString("timestampLocal")).toInstant());
        assertEquals(41.882, p.getDouble("latitude"), 1e-8);
        assertEquals(-87.623, p.getDouble("longitude"), 1e-8);
        assertEquals(3.5, p.getDouble("accuracyMeters"), 1e-8);
        assertEquals(179, p.getInt("altitudeMeters"));
        assertEquals(2.5, p.getDouble("speedMetersPerSecond"), 1e-8);
        assertEquals(90, p.getInt("bearingDegrees"));
        assertTrue(points.getJSONObject(1).isNull("altitudeMeters"));
        assertTrue(points.getJSONObject(1).isNull("speedMetersPerSecond"));
        assertTrue(points.getJSONObject(1).isNull("bearingDegrees"));

        TimeRange all = TimeRange.preset(TimeRange.Kind.ALL);
        StringWriter everything = new StringWriter();
        assertEquals(3, store.export(all, everything));
        JSONArray allPoints = new JSONObject(everything.toString()).getJSONArray("points");
        assertEquals(2, allPoints.getJSONObject(2).getLong("sessionId"));
        assertEquals(3, store.load(all, null).count);
        assertEquals(5000, store.load(all, null).duration);
        store.delete(all);
        assertEquals(0, store.load(all, null).count);
    }

    @Test public void emptyRangeProducesValidJson() throws Exception {
        StringWriter text = new StringWriter();
        assertEquals(0, store.export(TimeRange.preset(TimeRange.Kind.ALL), text));
        JSONObject json = new JSONObject(text.toString());
        assertEquals(0, json.getJSONArray("points").length());
        assertEquals(0, json.getInt("pointCount"));
    }

    @Test public void mapAndExportUseSameBoundariesAndStableOrder() throws Exception {
        store.save(8, fix(START - 1, 41));
        Track.Fix latest = store.save(8, fix(START + 9999, 42));
        Track.Fix first = store.save(8, fix(START, 43));
        Track.Fix second = store.save(9, fix(START, 44));
        store.save(9, fix(START + 10000, 45));

        TimeRange range = TimeRange.custom(START, START + 10000);
        Track displayed = store.load(range, null);
        StringWriter text = new StringWriter();
        assertEquals(3, store.export(range, text));
        JSONObject json = new JSONObject(text.toString());
        JSONArray points = json.getJSONArray("points");
        long[] expected = {first.id, second.id, latest.id};
        assertEquals(expected.length, displayed.fixes.size());
        assertEquals(expected.length, points.length());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], displayed.fixes.get(i).id);
            assertEquals(expected[i], points.getJSONObject(i).getLong("id"));
        }
        JSONObject bounds = json.getJSONObject("range");
        assertEquals(Instant.ofEpochMilli(START).toString(), bounds.getString("fromInclusiveUtc"));
        assertEquals(Instant.ofEpochMilli(START + 10000).toString(), bounds.getString("toExclusiveUtc"));
    }

    @Test public void recordingDuringExportAppearsOnlyInTheNextFile() throws Exception {
        store.save(1, fix(START, 41.882));
        TimeRange all = TimeRange.preset(TimeRange.Kind.ALL);
        // Start another write just after JsonWriter begins the document.
        StringWriter initialFile = new StringWriter();
        Writer stream = new Writer() {
            private boolean inserted;
            @Override public void write(char[] data, int start, int length) {
                if (!inserted) {
                    inserted = true;
                    store.save(1, fix(START + 5000, 41.883));
                }
                initialFile.write(data, start, length);
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        assertEquals(1, store.export(all, stream));
        JSONObject initial = new JSONObject(initialFile.toString());
        assertEquals(1, initial.getJSONArray("points").length());
        StringWriter next = new StringWriter();
        assertEquals(2, store.export(all, next));
        assertEquals(2, new JSONObject(next.toString()).getJSONArray("points").length());
    }

    @Test public void deletingOnePeriodKeepsAdjacentHistoryAfterRestart() {
        store.save(1, fix(START - 1, 41));
        store.save(1, fix(START, 42));
        store.save(1, fix(START + 5000, 43));
        store.delete(TimeRange.custom(START, START + 5000));
        store.close();
        store = new TrackStore(context, FILE);
        Track remaining = store.load(TimeRange.preset(TimeRange.Kind.ALL), null);
        assertEquals(2, remaining.count);
        assertEquals(START - 1, remaining.fixes.get(0).time);
        assertEquals(START + 5000, remaining.last().time);
    }
}
