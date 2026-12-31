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
    @Test public void explicitMileageReviewPersistsOnlyChosenTripMetadata() {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences p=context.getSharedPreferences("synthetic-mileage-review",Context.MODE_PRIVATE);
        p.edit().clear().commit();
        try {
            Journey.Leg l=new Journey.Leg(new Track.Fix(1,4,1000,0,0,3),false);
            l.end=new Track.Fix(2,4,121000,0,.02,3); l.meters=2223;
            Journey.Leg other=new Journey.Leg(new Track.Fix(3,4,200000,0,0,3),false);
            MileageInbox.suggested(l,List.of(),List.of(),true,0,24,java.time.ZoneId.of("UTC"));
            assertFalse(p.contains(l.key()));
            MileageInbox.saveReview(p,l,"Business","Synthetic delivery","Vehicle A");
            assertEquals("Business",p.getString(l.key(),""));
            assertEquals("Synthetic delivery",p.getString(MileageInbox.detailKey(l),""));
            assertEquals("Vehicle A",p.getString(MileageInbox.vehicleKey(l),""));
            assertFalse(p.contains(other.key()));
            assertThrows(IllegalArgumentException.class,()->MileageInbox.saveReview(p,l,"Deductible","", ""));
            assertEquals("Business",p.getString(l.key(),""));
            HistoryArchive archive=new HistoryArchive(p,"fixture",0,3);
            assertEquals("Vehicle A",archive.metadata.get(MileageInbox.vehicleKey(l)));
        } finally {p.edit().clear().commit();}
    }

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
