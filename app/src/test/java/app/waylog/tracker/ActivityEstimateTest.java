package app.waylog.tracker;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ActivityEstimateTest {
    private Track.Fix point(long millis,double meters,double speed,int steps,double altitude,float accuracy) {
        Track.Fix f=new Track.Fix(millis,1,millis,0,meters/111195.0,accuracy,(float)speed,5);
        f.steps=steps;f.altitude=altitude;return f;
    }
    private ActivityEstimate.Result classify(double speed,int steps,double altitude,float accuracy,int count) {
        ActivityEstimate.Evidence e=new ActivityEstimate.Evidence();
        for(int i=1;i<=count;i++) e.add(point((i-1)*5000,(i-1)*speed*5,speed,steps,altitude,accuracy),point(i*5000,i*speed*5,speed,steps,altitude,accuracy));
        return e.classify(false,speed*count*5);
    }
    @Test public void speedAndCadenceAreDistinctEvidence() {
        assertEquals("Walking",classify(1.5,8,100,3,24).mode);
        assertEquals("Running",classify(3.3,14,100,3,24).mode);
        assertEquals("Unknown",classify(3.3,-1,100,3,24).mode);
        assertEquals("Cycling",classify(6.5,-1,100,3,24).mode);
        assertEquals("Unknown",classify(20,-1,100,3,24).mode);
    }
    @Test public void altitudeAndSustainedSpeedRequiredForFlight() {
        assertEquals("Flight",classify(180,-1,7000,3,36).mode);
        assertEquals("Unknown",classify(180,-1,Double.NaN,3,36).mode);
        assertEquals("Unknown",classify(180,-1,7000,3,4).mode);
        assertEquals("Unknown",classify(180,-1,7000,85,36).mode);
    }
    @Test public void doNotCrossRecordingBreaksOrPoorFixes() {
        ActivityEstimate.Evidence e=new ActivityEstimate.Evidence();
        Track.Fix a=point(0,0,2,10,0,3),b=point(5000,10,2,10,0,3);
        b.breakBefore=true;
        e.add(a,b);assertEquals(0,e.total);
        e.add(a,point(5000,10,2,10,0,100));
        assertEquals(5000,e.total);assertEquals(0,e.usable);
    }
    @Test public void workHoursAndVehicleLabelsAreBounded() {
        ZoneId utc=ZoneId.of("UTC");
        long monday=Instant.parse("2027-01-04T09:00:00Z").toEpochMilli();
        assertTrue(MileageInbox.duringWork(monday,utc,8,17));
        assertFalse(MileageInbox.duringWork(monday,utc,10,17));
        assertFalse(MileageInbox.duringWork(monday+5*86_400_000L,utc,8,17));
        assertFalse(MileageInbox.duringWork(monday,utc,17,8));
        assertEquals(List.of("Car A","Car B"),MileageInbox.vehicles("Car A\nCar A\nCar B\n"));
    }
    private Journey.Leg route(long start, double origin, double end) {
        Journey.Leg leg=new Journey.Leg(point(start,origin,15,-1,0,3),false);
        leg.end=point(start+120000,end,15,-1,0,3);
        leg.meters=end-origin;
        return leg;
    }
    @Test public void recurringRouteOnlySuggestsFromEarlierBusinessApprovals() {
        Journey.Leg first=route(0,0,2000),second=route(200000,20,2020),third=route(400000,30,2030);
        ZoneId utc=ZoneId.of("UTC");
        assertTrue(MileageInbox.suggested(third,List.of(first,second),List.of(),false,8,17,utc).startsWith("Business suggested"));
        assertTrue(MileageInbox.suggested(first,List.of(second,third),List.of(),false,8,17,utc).startsWith("Review purpose"));
        assertTrue(MileageInbox.suggested(third,List.of(first,second),List.of(first),false,8,17,utc).startsWith("Mixed"));
        assertTrue(MileageInbox.suggested(route(400000,4000,6000),List.of(first,second),List.of(),false,8,17,utc).startsWith("Review purpose"));
    }
}
