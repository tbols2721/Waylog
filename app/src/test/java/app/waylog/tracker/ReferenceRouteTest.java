package app.waylog.tracker;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReferenceRouteTest {
    private Track.Fix f(double lat,double lon,long t,float a){return new Track.Fix(0,1,t,lat,lon,a);}
    private ReferenceRoute segment(double a,double b){
        return new ReferenceRoute(Arrays.asList(f(0,a,0,0),f(0,b,0,0)));
    }
    @Test public void nearestFiniteArcWrapsDateLineAndDoesNotExtendPastEnds(){
        var r=segment(179,-179);
        assertEquals(0,r.meters(0,180),1);
        assertEquals(111195,r.meters(1,-180),3);
        assertEquals(111195,r.meters(0,178),3);
        assertTrue(r.meters(0,0)>19000000);
        assertEquals(111195,segment(5,5).meters(1,5),3);
    }
    @Test public void poorAccuracyAndSingleFixNeverNotifyAndReturnInsideRearms(){
        var r=segment(0,.1);
        assertFalse(r.sample(f(.003,.05,1000,10)));
        assertFalse(r.sample(f(.003,.05,8000,80))); assertTrue(Double.isNaN(r.distance));
        assertFalse(r.sample(f(.003,.05,9000,10)));assertTrue(r.sample(f(.003,.05,14000,10)));
        assertFalse(r.sample(f(.003,.05,21000,10)));
        assertFalse(r.sample(f(0,.05,22000,5)));
        assertFalse(r.sample(f(.003,.05,23000,10)));assertTrue(r.sample(f(.003,.05,28000,10)));
        r.reset();
        assertFalse(r.sample(f(.003,.05,29000,Float.NaN)));assertFalse(r.sample(f(.001,.05,30000,20)));
        assertFalse(r.sample(f(.001,.05,50000,20)));
    }
    @Test public void gapResetsEvidenceAndNotificationsRequireOptIn(){
        List<Track.Fix> path=new ArrayList<>(Arrays.asList(f(0,0,0,0),f(0,.1,0,0)));
        path.get(1).connected=true;
        Guide g=new Guide(Guide.Mode.REFERENCE,path,0);
        g.update(f(.002,.05,1000,5));g.update(f(.002,.05,9000,5));assertFalse(g.deviationPending);
        g.reset();g.notifyDeviation=true;
        g.update(f(.002,.05,10000,5));g.update(f(.002,.05,90000,5));assertFalse(g.deviationPending);
        g.update(f(.002,.05,97000,5));assertTrue(g.deviationPending);
    }
}
