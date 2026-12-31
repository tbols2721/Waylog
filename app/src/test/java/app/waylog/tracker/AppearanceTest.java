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
    }
}
