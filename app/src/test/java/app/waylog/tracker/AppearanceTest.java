package app.waylog.tracker;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppearanceTest {
    @Test public void followsSystemOrExplicitOverrideAndPreservesNeon() {
        assertFalse(Appearance.resolve(Appearance.SYSTEM,false,false));
        assertTrue(Appearance.resolve(Appearance.SYSTEM,false,true));
        assertFalse(Appearance.resolve(Appearance.LIGHT,false,true));
        assertTrue(Appearance.resolve(Appearance.DARK,false,false));
        assertTrue(Appearance.resolve(Appearance.LIGHT,true,false));
        assertTrue(Appearance.resolve(Appearance.FLIGHT_DECK,false,false));
        assertTrue(Appearance.resolve(Appearance.FLIGHT_DECK,false,true));
        assertEquals(Appearance.FLIGHT_DECK,Appearance.valueOf("FLIGHT_DECK"));
        assertEquals("Flight Deck",Appearance.FLIGHT_DECK.title);
    }
    @Test public void flightDeckPaletteHasLegibleTextAndSignals() {
        for (int surface:new int[]{FlightDeckPalette.SURFACE,FlightDeckPalette.BACKGROUND,FlightDeckPalette.RAISED}) {
            for (int foreground:new int[]{FlightDeckPalette.INK,FlightDeckPalette.MUTED,FlightDeckPalette.ACCENT,
                    FlightDeckPalette.RED,FlightDeckPalette.STATUS_GREEN,FlightDeckPalette.SPEED_BLUE,FlightDeckPalette.AMBER})
                assertTrue(FlightDeckPalette.contrast(foreground,surface)>=4.5);
            assertTrue(FlightDeckPalette.contrast(FlightDeckPalette.RULE,surface)>=3);
        }
        assertTrue(FlightDeckPalette.contrast(FlightDeckPalette.SURFACE,FlightDeckPalette.ACCENT)>=4.5);
        assertTrue(FlightDeckPalette.contrast(FlightDeckPalette.SURFACE,FlightDeckPalette.RED)>=4.5);
        assertNotEquals(FlightDeckPalette.STATUS_GREEN,FlightDeckPalette.SPEED_BLUE);
        assertNotEquals(FlightDeckPalette.AMBER,FlightDeckPalette.ACCENT);
        float[] m=FlightDeckPalette.streets();
        assertEquals(20,m.length);
        assertTrue(m[0]<0 && m[6]<0 && m[12]<0 && m[18]==1);
    }
}
