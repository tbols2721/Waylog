package app.waylog.tracker;

import java.util.*;
import org.junit.Test;
import static app.waylog.tracker.Track.Fix;
import static org.junit.Assert.*;

public class FieldTest {
    private Fix point(int seconds,double east,float speed) {
        return new Fix(seconds,1,seconds*1000L,0,east/111195,4,speed,5);
    }
    @Test public void teleportIsNotADriveOrAnAlert() {
        Track route=new Track();
        route.add(point(0,-100000,0));
        route.add(point(5,100000,0));
        assertEquals(0,route.distance,0);
        assertEquals(2,route.fixes.size());
        assertFalse(route.last().connected);
        assertTrue(Track.joins(point(0,0,0),point(5,1500,0)));
        assertTrue(Track.joins(new Fix(0,1,1,0,179.9999,3),new Fix(1,1,1000,0,-179.9999,3)));
    }
    private MotionStudy study(){return new MotionStudy(Collections.emptyList(),null);}
    @Test public void commuteRanksObservedTripsAndIdentifiesShift() {
        MotionStudy study=study();
        for(int t:new int[]{0,86400,2*86400+4*3600}) {
            study.accept(point(t,0,0));study.accept(point(t+5,100,20));
            study.accept(point(t+(t==86400?10:15),200,10));
        }
        study.finish();
        assertEquals(1,study.commutes.size());
        MotionStudy.Commute c=study.commutes.get(0);
        assertEquals(3,c.count);
        assertEquals(10000,c.fastest.duration());
        assertTrue(c.change().contains("Unusual"));
        assertEquals(40000,study.total);
        assertEquals(40000,(long)study.times.get("Driving"));
        assertEquals(600,study.distance,1);
    }
    @Test public void trafficRequiresDistinctDelaysAndDrivingOnBothSides() {
        MotionStudy study=study();
        for(int t:new int[]{0,400,800}){
            study.accept(point(t,0,0));study.accept(point(t+10,150,15));
            for(int i=15;i<=35;i+=5) study.accept(point(t+i,154,0));
            Fix resume=point(t+40,210,11);resume.breakBefore=t==800;
            study.accept(resume);
        }
        study.finish();
        assertEquals(1,study.delays.size());
        assertEquals(2,study.delays.get(0).count);
        assertEquals(40000,study.delays.get(0).time);
        assertNull(study.parking);
    }
    @Test public void walkAfterDrivingAndNewDriveClearParking() {
        MotionStudy study=study();
        study.accept(point(0,0,0));study.accept(point(10,160,16));
        for(int i=0;i<=4;i++) study.accept(point(15+i*5,170+10*i,0));
        assertEquals(15000,study.parking.time);
        assertEquals(25000,(long)study.times.get("Walking"));
        study.accept(point(40,260,10));
        assertNull(study.parking);
    }
    @Test public void privateGapCannotProveParking() {
        MotionStudy study=study();
        study.accept(point(0,0,0));study.accept(point(10,160,16));
        Fix privateEnd=point(15,175,2);privateEnd.breakBefore=true;
        study.accept(privateEnd);
        for(int i=1;i<=5;i++) study.accept(point(15+i*5,175+10*i,2));
        assertNull(study.parking);
    }
    @Test public void gatesHaveFiniteLengthCooldownAndDateLineSupport() {
        Crossings.Gate gate=new Crossings.Gate("Lap",-.001,0,.001,0);
        Crossings rules=new Crossings(Collections.singletonList(gate));
        List<String> events=new ArrayList<>();
        for(int i=0;i<=7;i++) rules.accept(point(i*5,i%2==0?-12:12,5),events::add);
        assertEquals(Arrays.asList("Crossed Lap","Crossed Lap"),events);
        assertFalse(gate.crosses(new Fix(0,1,0,.1,-.001,0),new Fix(0,1,0,.1,.001,0)));
        Fix west=new Fix(0,1,0,0,-179.999,0),east=new Fix(0,1,5000,0,179.999,0);
        assertFalse(gate.crosses(west,east));
        assertTrue(new Crossings.Gate("Dateline",-.001,180,.001,180).crosses(west,east));
    }
    @Test public void noReminderOverPrivateOrUncertainFixes() {
        Crossings rules=new Crossings(Collections.emptyList());
        rules.fences.add(new Crossings.Fence(new Journey.Place("Home",0,0,100,false),true,true,"Keys"));
        List<String> events=new ArrayList<>();
        rules.accept(point(0,150,0),events::add);
        rules.accept(point(5,99,0),events::add);
        rules.accept(point(10,12,0),events::add);
        rules.accept(point(15,140,0),events::add);
        Fix after=point(20,0,0);after.breakBefore=true;
        rules.accept(after,events::add);
        rules.accept(new Fix(0,1,25000,0,.01,85),events::add);
        rules.accept(point(30,120,0),events::add);
        assertEquals(Arrays.asList("Arrived at Home · Keys","Left Home · Keys"),events);
    }
    @Test public void breadcrumbAndGhostStayInTheirSegment() {
        Track history=new Track();
        history.add(point(0,-100,0));history.add(point(40,0,0));
        history.add(point(45,50,10));history.add(point(50,100,10));
        Guide back=new Guide(Guide.Mode.BACK,history.fixes,2);
        assertEquals(3,back.path.size());
        assertSame(history.last(),back.target);
        back.update(point(60,100,0));assertEquals(45000,back.target.time);
        assertEquals("W 270°",Guide.direction(back.live,back.target));
        back.update(point(65,0,0));assertTrue(back.message.contains("Near destination"));
        Guide ghost=new Guide(Guide.Mode.GHOST,history.fixes,3);
        ghost.update(point(60,300,0));assertNull(ghost.ghost);
        ghost.update(point(65,0,0));ghost.update(point(68,50,0));
        assertEquals(45000,ghost.ghost.time);
        assertTrue(ghost.message.contains("ahead"));
        ghost.update(point(105,100,0));assertNull(ghost.ghost);
    }
    @Test public void profileIgnoresNoiseAndMissingHeights() {
        Track track=new Track();
        double[] h={14,16,20,Double.NaN,2,-2};
        for(int i=0;i<h.length;i++){
            Fix f=point(i*5,i*30,6);f.altitude=h[i];track.add(f);
        }
        Elevation profile=new Elevation(track.fixes);
        assertEquals(6,profile.gain,0);assertEquals(4,profile.loss,0);
        assertEquals(10,profile.up,.1);assertEquals(-13.333,profile.down,.1);
        assertEquals(5,profile.index(1));assertEquals(0,profile.index(0));
        assertEquals(75.5,Elevation.decode(0xff804b80),0);
    }
    @Test public void streetsDoNotInterpolateAcrossGaps() {
        Fix center=new Fix(0,1,0,41.8834,-87.6245,4);
        Discovery.Streets roads=new Discovery.Streets(center);
        double y=(roads.south+roads.north)/2,x=(roads.west+roads.east)/2;
        Fix a=new Fix(1,1,0,y,x-.001,4),b=new Fix(2,1,5000,y,x+.001,4);
        roads.visit(a,null);roads.visit(b,null);
        roads.segment(y,x-.0005,y,x+.0005);
        assertEquals(0,roads.covered,0);
        roads.visit(b,a);
        roads.segment(y,x-.0005,y,x+.0005);
        assertEquals(roads.length/2,roads.covered,.01);
    }
    @Test public void reserveRequiresActualMeasurement() {
        assertFalse(TripPower.fits(40,Double.NaN,3600000));
        assertFalse(TripPower.fits(19,5,7200000));
        assertTrue(TripPower.fits(20,5,7200000));
        assertEquals(2.5,TripPower.required(5,1800000),0);
    }
    @Test public void stepsExcludeDelayedPrivateEventsAndFastTravel() {
        Walking walk=new Walking();
        walk.sensor(1,1,false);
        assertEquals(-1,walk.close(point(0,0,0),2));
        for(int i=3;i<=10;i++) walk.sensor(i,1,false);
        walk.sensor(10,1,false);
        assertEquals(8,walk.close(point(5,7,1.5f),11));
        walk.sensor(12,1,false);
        assertEquals(0,walk.close(point(10,75,13),13));
        walk.reset();walk.sensor(14,1,false);
        assertEquals(-1,walk.close(point(15,80,1),15));
        walk.sensor(14,1,false);
        assertEquals(0,walk.close(point(20,83,1),17));
        walk.sensor(18,1,false);
        assertEquals(-1,walk.close(point(59,90,1),19));
    }
    @Test public void cumulativeStepsUseDeltasAndHandleResets() {
        Walking walk=new Walking();
        walk.close(point(0,0,0),1);
        walk.sensor(2,150000,true);walk.sensor(3,150008,true);
        assertEquals(8,walk.close(point(5,7,1),4));
        walk.sensor(5,150010,true);walk.sensor(6,3,true);walk.sensor(7,8,true);
        assertEquals(7,walk.close(point(10,13,1),8));
        Fix f=point(15,17,1);f.breakBefore=true;
        walk.sensor(9,20,true);assertEquals(-1,walk.close(f,10));
        walk.sensor(11,300,true);assertEquals(0,walk.close(point(20,23,1),12));
    }
    @Test public void weatherUsesCoarseCoordinatesAndUtcDaysOnly() {
        long now=java.time.Instant.parse("2026-03-08T23:59:00Z").toEpochMilli();
        Fix f=new Fix(123,654,now,41.88348065,-87.623455,4);
        Weather recent=new Weather(f,now,now);
        assertTrue(recent.url().startsWith("https://api.open-meteo.com/v1/forecast?latitude=41.9&longitude=-87.6&"));
        assertFalse(recent.url().contains("88348"));
        assertFalse(recent.url().contains(String.valueOf(now)));
        assertEquals("2026-03-08",recent.day);
        Weather past=new Weather(f,now-9L*86400000,now);
        assertTrue(past.archive);
        assertTrue(past.url().startsWith("https://archive-api.open-meteo.com/v1/archive?"));
        assertEquals("2026-02-27",past.day);
        Weather.Hour h=new Weather.Hour();h.code=95;
        assertEquals("Thunderstorm",h.conditions());
        assertEquals("—",h.degrees(Double.NaN,false));
    }
}
