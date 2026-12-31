package app.waylog.tracker;

import org.junit.Test;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static org.junit.Assert.*;

public class DayHistoryTest {
    private Track.Fix fix(long session,long t,double lat,boolean marker) {
        Track.Fix f=new Track.Fix(t,session,t,lat,0,1);f.breakBefore=marker;return f;
    }
    @Test public void noTimeAcrossGapsSessionOrPrivacyBreaks() {
        var p=new Journey.Place("Garden",0,0,15,false);
        var s=new DayHistory.Summary(Arrays.asList(p,new Journey.Place("Hidden",0,0,15,true)));
        s.accept(fix(1,1000,0,false));
        s.accept(fix(1,6000,0,false));
        s.accept(fix(1,11000,.0004,false)); // outside, no partial interval credited
        s.accept(fix(1,16000,0,false));      // enter again
        s.accept(fix(1,86000,0,false));      // no interpolation through missing fixes
        s.accept(fix(2,90000,0,false));
        s.accept(fix(2,95000,0,true));
        s.accept(fix(2,100000,0,false));
        assertEquals(8,s.samples);assertEquals(20000,s.observed);assertEquals(3,s.breaks);
        assertEquals(1,s.places.size());assertEquals(5,s.places.get(0).episodes);
        assertEquals(10000,s.places.get(0).dwell);
    }
    @Test public void datesRespectSpringAndFallTransitions() {
        ZoneId zone=ZoneId.of("America/Chicago");
        TimeRange spring=DayHistory.window(LocalDate.of(2024,3,10),zone);
        TimeRange fall=DayHistory.window(LocalDate.of(2024,11,3),zone);
        assertEquals(23*3600000L,spring.end-spring.start);assertEquals(25*3600000L,fall.end-fall.start);
        assertEquals(LocalDate.of(2024,11,3),DayHistory.date(fall.end-1,zone));
        assertEquals(LocalDate.of(2024,11,4),DayHistory.date(fall.end,zone));
    }
    @Test public void matchesAreLiteralAndPhotosDoNotLeakOrDuplicateTrips() {
        Map<String,Object> e=new HashMap<>();
        e.put("journal.trip.1.100.name","Park 100%");e.put("journal.trip.1.100.note","Another park");
        e.put("journal.trip.2.200.category","PARK");e.put("journal.trip.1.300.photo","park");
        e.put("journal.trip.x.500.name","park");e.put("other.trip.2.700.name","park");
        List<DayHistory.Hit> hits=DayHistory.matches(e," pArK ");
        assertEquals(2,hits.size());assertEquals(200,hits.get(0).stamp);
        assertEquals("Park 100%",hits.get(1).title);assertEquals(1,DayHistory.matches(e,"%").size());
        assertTrue(DayHistory.matches(e,"  ").isEmpty());
    }
}
