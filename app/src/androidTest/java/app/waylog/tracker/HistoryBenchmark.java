package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Collections;
import static org.junit.Assert.*;

/** Opt in with -e benchmark 1. Only ever uses a disposable, synthetic database. */
@RunWith(AndroidJUnit4.class)
public class HistoryBenchmark {
    private static final int SIZE = 120_000;
    private static final long START = 1_800_000_000_000L;

    @Test public void largeHistory() throws Exception {
        Assume.assumeTrue("1".equals(InstrumentationRegistry.getArguments().getString("benchmark")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "waylog-benchmark.db";
        SharedPreferences prefs = context.getSharedPreferences("waylog-benchmark", 0);
        context.deleteDatabase(file);
        try (TrackStore store = new TrackStore(context, file)) {
            seed(store.getWritableDatabase());
            TimeRange all = TimeRange.custom(START, START + SIZE * 5000L);
            long[] starts = {START + 100_000 * 5000L, START + 20_000 * 5000L, START, START};
            TimeRange part = TimeRange.custom(START, START + 5000 * 5000L);
            StringWriter json = new StringWriter();
            assertEquals(5000, store.export(part, json));
            String batch = json.toString();
            for (int run = 0; run <= 5; run++) {
                long t = SystemClock.elapsedRealtimeNanos();
                Track route = store.load(all, null);
                long loaded = SystemClock.elapsedRealtimeNanos();
                assertEquals(SIZE, route.count);
                TrackStore.Summary totals = store.summarize(all, null, starts);
                long insights = SystemClock.elapsedRealtimeNanos();
                assertEquals(route.distance, totals.meters[3], 0.00001);
                Journey journey = new Journey(null, prefs);
                store.scan(all, null, Collections.emptyList(), journey::accept);
                journey.finish();
                Journal.join(journey.legs, prefs);
                long timeline = SystemClock.elapsedRealtimeNanos();
                assertFalse(journey.legs.isEmpty());
                StringWriter output = new StringWriter();
                assertEquals(5000, store.export(part, output));
                long exported = SystemClock.elapsedRealtimeNanos();
                assertEquals(0, Exchange.merge(store, new StringReader(batch)));
                long imported = SystemClock.elapsedRealtimeNanos();
                Log.i("WaylogBench", "run=" + run + " load=" + (loaded-t)/1e6 +
                        " insights=" + (insights-loaded)/1e6 + " timeline=" + (timeline-insights)/1e6 +
                        " export=" + (exported-timeline)/1e6 + " merge=" + (imported-exported)/1e6);
            }
        } finally {
            context.deleteDatabase(file);
        }
    }

    private static void seed(SQLiteDatabase db) {
        db.beginTransaction();
        try (SQLiteStatement s = db.compileStatement("INSERT INTO fixes " +
                "(session,time_ms,latitude,longitude,accuracy_m,speed_mps,offset_seconds) VALUES(1,?,?,?,3,4,-21600)")) {
            for (int i = 0; i < SIZE; i++) {
                s.bindLong(1, START + 5000L * i);
                s.bindDouble(2, 41.9 + .025 * Math.sin(i * .00082));
                s.bindDouble(3, -87.7 + .06 * Math.cos(i * .00093));
                s.executeInsert();
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
