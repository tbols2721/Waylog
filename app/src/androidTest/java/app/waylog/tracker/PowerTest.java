package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.LocationRequest;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PowerTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final SharedPreferences settings = context.getSharedPreferences("power-settings-test", 0);
    private final SharedPreferences readings = context.getSharedPreferences("power-data-test", 0);

    @Before @After public void clear() {
        settings.edit().clear().commit();
        readings.edit().clear().commit();
    }

    @Test public void bootReceiverIgnoresMissingActionBeforeAccessingContext() {
        // A missing action must be rejected even before consulting any app state.
        BootReceiver receiver = new BootReceiver();
        receiver.onReceive(null, null);
        receiver.onReceive(null, new android.content.Intent());
    }

    @Test @SdkSuppress(minSdkVersion = 31)
    public void preciseGpsIsNeverBatchedOrDistanceFiltered() {
        for (int seconds : new int[]{1, 5, 7, 30, 90, 299, 300}) {
            LocationRequest request = TrackingService.preciseRequest(seconds);
            assertEquals(seconds * 1000L, request.getIntervalMillis());
            assertEquals(seconds * 1000L, request.getMinUpdateIntervalMillis());
            assertEquals(LocationRequest.QUALITY_HIGH_ACCURACY, request.getQuality());
            assertEquals(0, request.getMaxUpdateDelayMillis());
            assertEquals(0, request.getMinUpdateDistanceMeters(), 0);
        }
    }

    @Test public void settingAnIntervalDisablesBothVariableModesAndRetainsTheFilter() {
        assertEquals(5, Prefs.fixedSeconds(settings));
        settings.edit().putBoolean("adaptive", true).putBoolean("saver", true).putBoolean("filter", true).apply();
        Prefs.setInterval(settings, 7);
        assertFalse(settings.getBoolean("adaptive", true));
        assertFalse(settings.getBoolean("saver", true));
        assertTrue(settings.getBoolean("filter", false));
        assertEquals(7, Prefs.fixedSeconds(settings));
        assertThrows(IllegalArgumentException.class, () -> Prefs.setInterval(settings, 301));
        assertEquals(7, Prefs.fixedSeconds(settings));
        Prefs.setInterval(settings, 5);
        assertEquals(5, Prefs.fixedSeconds(settings));
    }

    @Test public void stableLevelAvoidsEditsUntilCheckpointAndDropClosesWindow() {
        PowerLog log = new PowerLog(context, readings);
        for (int n = 0; n < 60; n++) log.sample(5, 5000L * n, 90, false);
        assertTrue(readings.getAll().isEmpty());
        assertEquals(295000, log.time(5));
        log.sample(5, 300000, 90, false);
        assertEquals(300000, readings.getLong("time5", 0));
        log.sample(5, 320000, 89, false);
        assertEquals(320000, readings.getLong("time5", 0));
        assertEquals(1, log.drop(5));
        log.sample(5, 340000, 89, false);
        log.sample(5, 350000, 89, true);
        assertEquals(340000, log.time(5));
        log.sample(5, 380000, 88, true);
        log.sample(5, 400000, 88, false);
        assertEquals(340000, log.time(5));
        assertEquals(1, log.drop(5));
        log.sample(5, 410000, 88, false);
        log.clear();
        assertEquals(0, log.time(5));
        assertEquals(0, log.drop(5));
    }

    @Test public void compareCustomSettingsWithoutMixingIntervalsOrCountingPrivacyGaps() {
        PowerLog log = new PowerLog(context, readings);
        log.sample(5, 0, 90, false);
        log.sample(5, 3600000, 84, false);
        log.sample(7, 3605000, 83, false);
        log.sample(7, 7205000, 79, false);
        assertEquals(6, log.rate(5), 0);
        assertEquals(4, log.rate(7), 0);
        assertEquals(7, log.lowestDrain());
        assertEquals(5, log.fastest());
        log.fix(1_000_000_000L, 4.5f, false);
        log.fix(6_000_000_000L, 3.5f, false);
        assertEquals(5_000_000_000L, log.spacingNanos);
        assertEquals(3.5f, log.accuracy, 0);
        log.fix(30_000_000_000L, 4.5f, true);
        assertEquals(0L, log.spacingNanos);
    }

    @Test public void energyPerKmSkipsGapsAndKeepsAccuracyGroupsSeparate() {
        PowerLog log=new PowerLog(context,readings);
        log.sample(5,0,88,false);
        log.position(new Track.Fix(1,1,0,0,0,5));
        log.position(new Track.Fix(2,1,5000,0,.001,4));
        Track.Fix after=new Track.Fix(3,1,10000,0,.005,4);
        after.breakBefore=true;
        log.position(after);
        assertTrue(readings.getAll().isEmpty());
        log.sample(5,3600000,82,false);
        assertEquals(111.2,log.meters(5),.1);
        assertEquals(6,log.tripDrop(5));
        assertEquals(6,log.accuracyRate(5,true),.001);
        log.position(new Track.Fix(4,1,3600000,0,.006,23));
        log.sample(5,7200000,78,false);
        assertEquals(4,log.accuracyRate(5,false),.001);
        log.clear();
        assertEquals(0,log.meters(5),0);
    }

    @Test public void frequentDiagnosticsNeverRewriteJournalPreferences() {
        settings.edit().putInt("drift", 80).putString("journal.photo", "example").apply();
        HealthCounters counts = new HealthCounters(settings, readings);
        for (int n = 0; n < 60; n++) counts.increment("drift", 5000L * n);
        assertEquals(140, counts.value("drift"));
        assertTrue(readings.getAll().isEmpty());
        counts.increment("drift", 300000);
        assertEquals(141, readings.getInt("drift", 0));
        assertEquals(80, settings.getInt("drift", 0));
        counts.increment("jumps", 305000);
        counts.flush();
        assertEquals(1, new HealthCounters(settings, readings).value("jumps"));
    }

    @Test public void baselineSurvivesReopeningAndNeverPollutesIntervalTotals() {
        long hour = BatteryEstimate.HOUR;
        BatteryBaseline b = new BatteryBaseline(context, readings);
        assertFalse(b.begin(0, 2, 88, true));
        assertFalse(b.begin(0, -1, 88, false));
        assertTrue(b.begin(0, 2, 88, false));
        assertFalse(b.begin(100, 2, 88, false));
        assertFalse(b.save(hour/2-1, 2, 86, false));
        assertTrue(b.running());
        PowerLog log = new PowerLog(context, readings);
        assertTrue(log.baseline.save(hour, 2, 85, false));
        assertFalse(b.running());
        assertEquals(3, b.drop());
        assertEquals(hour, b.time());
        assertEquals(0, log.time(5));
        log.sample(5, hour, 85, false);
        log.sample(5, 2 * hour, 78, false);
        log.sample(15, 2 * hour + 1, 78, false);
        log.sample(15, 3 * hour + 1, 73, false);
        assertEquals(4, log.estimate(5).trackingRate, 0);
        assertEquals(10, log.estimate(5).hours(70), 0);
        assertEquals(14, log.estimate(15).hours(70), 0);
        assertTrue(Double.isNaN(log.estimate(7).hours(70)));
        assertTrue(b.begin(3 * hour + 2, 2, 73, false));
        b.cancel();
        assertEquals(3, b.drop());
        log.clear();
        assertEquals(0, b.time());
        assertEquals(0, b.drop());
        assertTrue(Double.isNaN(log.estimate(5).phoneRate));
    }

    @Test public void interruptedComparisonsNeverReplaceAValidBaseline() {
        BatteryBaseline b = new BatteryBaseline(context, readings);
        long hour = BatteryEstimate.HOUR;
        assertTrue(b.begin(0, 1, 95, false));
        assertFalse(b.save(hour/2, 1, 94, false));
        assertTrue(b.save(hour, 1, 91, false));
        assertTrue(b.begin(hour, 1, 90, false));
        assertFalse(b.save(2 * hour, 1, 88, true));
        assertTrue(b.begin(hour, 1, 90, false));
        assertFalse(b.save(2 * hour, 2, 86, false));
        assertTrue(b.begin(hour, 1, 90, false));
        assertFalse(b.save(hour - 1, 1, 86, false));
        assertTrue(b.begin(hour, 1, 90, false));
        assertFalse(b.save(hour + BatteryBaseline.LIMIT + 1, 1, 50, false));
        assertTrue(b.begin(hour, 1, 90, false));
        assertTrue(b.validate(hour+1000, 1, 86, false));
        assertFalse(b.save(2 * hour, 1, 87, false));
        assertFalse(b.running());
        assertEquals(4, b.drop());
        assertEquals(hour, b.time());
    }

    @Test public void sessionCostExcludesPluggedAndUnknownPeriodsAndResetsOnIntervalChange() {
        PowerLog log = new PowerLog(context, readings);
        log.sample(5, 0, 100, false);
        log.sample(5, 1000, 99, false);
        log.sample(5, 2000, 98, true);
        log.sample(5, 3000, 98, false);
        log.sample(5, 4000, -1, false);
        log.sample(5, 5000, 96, false);
        log.sample(5, 6000, 95, false);
        assertEquals(2000, log.intervalTime);
        assertEquals(2, log.drop(5));
        log.sample(30, 7000, 94, false);
        assertEquals(0, log.intervalTime);
        log.sample(30, 9000, 94, false);
        assertEquals(2000, log.intervalTime);
        log.clear();
        assertEquals(0, log.intervalTime);
    }
}
