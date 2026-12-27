package app.waylog.tracker;

import org.junit.Test;

import static app.waylog.tracker.BatteryEstimate.HOUR;
import static org.junit.Assert.*;

public class BatteryEstimateTest {
    @Test public void phoneDrainDeterminesRuntimeAndBaselineDeterminesExtraCost() {
        BatteryEstimate e = new BatteryEstimate(12, 2 * HOUR, 6, 2 * HOUR);
        assertEquals(6, e.phoneRate, 0);
        assertEquals(3, e.idleRate, 0);
        assertEquals(3, e.trackingRate, 0);
        assertEquals(50, e.share(), 0);
        assertEquals(1.5, e.trackingCost(HOUR / 2), 0);
        assertEquals(13, e.hours(78), 0);
        assertEquals("16h 40m", BatteryEstimate.duration(e.hours(100)));
    }

    @Test public void noBaselineStillProvidesPhoneForecast() {
        BatteryEstimate e = new BatteryEstimate(4, HOUR, 0, 0);
        assertEquals(10, e.hours(40), 0);
        assertTrue(Double.isNaN(e.trackingRate));
        assertTrue(Double.isNaN(e.share()));
        assertTrue(Double.isNaN(e.trackingCost(HOUR)));
    }

    @Test public void shortSamplesAndInvalidLevelsAreNeverProjected() {
        for (BatteryEstimate e : new BatteryEstimate[]{
                new BatteryEstimate(8, HOUR/2-1, 3, HOUR),
                new BatteryEstimate(1, HOUR, 3, HOUR),
                new BatteryEstimate(0, 0, 0, 0)}) {
            assertTrue(Double.isNaN(e.hours(70)));
            assertTrue(Double.isNaN(e.trackingRate));
        }
        BatteryEstimate e = new BatteryEstimate(6, HOUR, 1, HOUR);
        assertTrue(Double.isNaN(e.hours(-1)));
        assertTrue(Double.isNaN(e.hours(101)));
        assertTrue(Double.isNaN(e.trackingRate));
        assertEquals("0 min", BatteryEstimate.duration(e.hours(0)));
        assertEquals("<5 min", BatteryEstimate.duration(.016));
        assertEquals("55 min", BatteryEstimate.duration(.9));
        assertEquals("1h", BatteryEstimate.duration(.99));
        assertEquals("1h 5m", BatteryEstimate.duration(1.09));
    }

    @Test public void reversedAndNearlyEqualRatesAreInconclusive() {
        for (int drop : new int[]{2,3,4,5}) {
            BatteryEstimate e = new BatteryEstimate(drop, HOUR, 3, HOUR);
            assertTrue(Double.isNaN(e.trackingRate));
            assertTrue(Double.isNaN(e.share()));
            assertTrue(Double.isFinite(e.hours(60)));
        }
        BatteryEstimate longer = new BatteryEstimate(15, 3 * HOUR, 12, 3 * HOUR);
        assertEquals(1, longer.trackingRate, 0);
        assertEquals(20, longer.share(), 0);
    }
}
