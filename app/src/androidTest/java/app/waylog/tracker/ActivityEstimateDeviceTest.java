package app.waylog.tracker;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ActivityEstimateDeviceTest {
    @Test public void correctionsSuggestTransitWithoutWritingNewLabels() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences p=context.getSharedPreferences("synthetic-mode-test",Context.MODE_PRIVATE);
        p.edit().clear().commit();
        try {
            List<Journey.Leg> legs=new ArrayList<>();
            for(int i=0;i<3;i++) {
                long t=i*200_000L;
                Journey.Leg l=new Journey.Leg(new Track.Fix(i,1,t,0,0,3),false);
                l.end=new Track.Fix(i+10,1,t+120000,0,.02,3);
                l.meters=2223;legs.add(l);
            }
            p.edit().putString(Journal.key(legs.get(0),"mode"),"Transit").putString(Journal.key(legs.get(1),"mode"),"Transit").commit();
            Journal.learnModes(legs,p);
            assertEquals("Transit",legs.get(2).estimate().mode);
            assertEquals("low",legs.get(2).estimate().confidence);
            assertFalse(p.contains(Journal.key(legs.get(2),"mode")));
            assertEquals("Unknown",Journal.mode(p,legs.get(2)));
        } finally { p.edit().clear().commit(); }
    }
}
