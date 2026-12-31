package app.waylog.tracker;

import android.content.Context;
import android.database.Cursor;
import android.util.Xml;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;
import java.io.StringReader;
import java.io.StringWriter;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Probes the real store created by scripts/test-recording-lifecycle.py on CI only. */
@RunWith(AndroidJUnit4.class)
public final class SmartHomeExportProbe {
    @Test public void realSmartTripDoesNotCrossTheSyntheticHomeInGpx() throws Exception {
        assumeTrue("emulator-fixture".equals(InstrumentationRegistry.getArguments().getString("smartHome")));
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("app.waylog.tracker.debug",c.getPackageName());
        Journey.Place home=Prefs.home(Prefs.prefs(c));
        assertNotNull(home);
        assertTrue(home.block);assertEquals(35,home.lat,0);assertEquals(-97.103,home.lon,0);
        assertEquals(45,home.radius);
        TrackStore store=new TrackStore(c,"waylog.db");
        try {
            boolean east=false,west=false;
            try (Cursor rows=store.getReadableDatabase().rawQuery("select latitude,longitude,break_before from fixes order by id",null)) {
                while (rows.moveToNext()) {
                    double lat=rows.getDouble(0),lon=rows.getDouble(1);
                    assertFalse("raw private fix stored",Sampling.blocked(lat,lon,java.util.Collections.singletonList(home)));
                    east|=Math.abs(lon+97.1011)<0.0002;
                    if (!west && Math.abs(lon+97.1056)<0.0002) {
                        assertTrue("first moving fix after Home must start a segment",rows.getInt(2)!=0);
                        west=true;
                    }
                }
            }
            assertTrue("expected moving points on both sides",east && west);
            StringWriter out=new StringWriter();
            Exchange.write(store,TimeRange.preset(TimeRange.Kind.ALL),out,Exchange.Format.GPX,Prefs.places(c),Prefs.prefs(c));
            XmlPullParser xml=Xml.newPullParser();xml.setInput(new StringReader(out.toString()));
            boolean left=false,right=false,seenEast=false,seenWest=false;
            for (int t=xml.getEventType();t!=XmlPullParser.END_DOCUMENT;t=xml.next()) {
                if (t==XmlPullParser.START_TAG && "trkseg".equals(xml.getName())) {left=false;right=false;}
                if (t==XmlPullParser.START_TAG && "trkpt".equals(xml.getName())) {
                    double lon=Double.parseDouble(xml.getAttributeValue(null,"lon"));
                    // Check every edge, not just the two fixture endpoint pairs.
                    left |= lon<home.lon;right |= lon>home.lon;
                    assertFalse("export segment bridges the Home zone",left && right);
                    seenEast |= Math.abs(lon+97.1011)<0.0002;seenWest |= Math.abs(lon+97.1056)<0.0002;
                }
            }
            assertTrue("export must retain both public legs",seenEast && seenWest);
        } finally {store.close();}
    }
}
