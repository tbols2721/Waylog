package app.waylog.tracker;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

public class UnitsTest {
    @Test public void canonicalSIValuesFormatWithExplicitUnits() {
        Locale old=Locale.getDefault();
        Locale.setDefault(Locale.US);
        try {
            assertEquals("1.00 mi",Units.STANDARD.distance(1609.344));
            assertEquals("1.61 km",Units.METRIC.distance(1609.344));
            assertEquals("328 ft",Units.STANDARD.height(100));
            assertEquals("-33 ft",Units.STANDARD.height(-10));
            assertEquals("100 m",Units.METRIC.height(100));
            assertEquals("60.0 mph",Units.STANDARD.speed(26.8224));
            assertEquals("96.6 km/h",Units.METRIC.speed(26.8224));
            assertEquals("—",Units.STANDARD.speed(Double.NaN));
            assertEquals(Units.METRIC,Units.parse("unknown"));
            assertEquals(Units.METRIC,Units.parse(null));
        } finally {Locale.setDefault(old);}
    }
    @Test public void radiusRoundTripsWithoutChangingPrivacyGeometry() {
        for (int radius=10;radius<=100000;radius++) {
            assertEquals(radius,Units.STANDARD.radiusMeters(Units.STANDARD.radiusInput(radius)));
            assertEquals(radius,Units.METRIC.radiusMeters(Units.METRIC.radiusInput(radius)));
        }
        try {Units.STANDARD.radiusMeters("NaN");fail();} catch(IllegalArgumentException expected){}
        try {Units.STANDARD.radiusMeters("10000000");fail();} catch(IllegalArgumentException expected){}
    }
}
