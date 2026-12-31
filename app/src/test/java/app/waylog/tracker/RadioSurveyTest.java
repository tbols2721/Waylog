package app.waylog.tracker;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class RadioSurveyTest {
    private RadioSurvey.Range range(double x,double y,double ax,double ay,double sigma){
        return new RadioSurvey.Range(x,y,Math.hypot(x-ax,y-ay),sigma);
    }
    @Test public void multilaterationRecoversSyntheticFixedAnchor(){
        List<RadioSurvey.Range> rows=Arrays.asList(range(0,0,3,4,.35),range(10,0,3,4,.35),range(0,10,3,4,.35),range(10,10,3,4,.35));
        RadioSurvey.Estimate result=RadioSurvey.solve(rows);
        assertEquals(3,result.x(),.01);assertEquals(4,result.y(),.01);assertEquals(0,result.rms(),.01);
        assertTrue(result.uncertainty()>=.35);assertTrue(result.uncertainty()<2);
    }
    @Test public void rejectsCollinearAndInconsistentRanges(){
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve(Arrays.asList(range(0,0,3,4,.3),range(5,0,3,4,.3),range(10,0,3,4,.3))));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve(Arrays.asList(
                new RadioSurvey.Range(0,0,.5,.2),new RadioSurvey.Range(10,0,.5,.2),new RadioSurvey.Range(0,10,.5,.2))));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve(Arrays.asList(range(0,0,3,4,.3),range(5,0,3,4,.3))));
    }
    @Test public void requiresFreshRepeatedStationsAndCalibration(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.WIFI_RSSI,1000);
        assertFalse(rs.record(0,0,-50,0,900,1000,1050));
        assertFalse(rs.record(0,0,-50,0,1000,1000,20001));
        assertTrue(rs.record(0,0,-50,0,1001,1000,1050));
        assertFalse(rs.record(0,0,-50,0,1001,1000,1050));
        assertFalse(rs.record(.2,0,-50,0,1002,1000,1050));
        assertTrue(rs.record(0,0,-51,0,1002,1000,1050));
        assertTrue(rs.record(0,0,-49,0,1003,1000,1050));
        assertEquals(-50,rs.stations.get(0).median(),0);
        assertNull(rs.stations.get(0).range(rs.method,null));
        assertThrows(IllegalArgumentException.class,()->rs.estimate(1050));
        rs.calibration=new RadioSurvey.Calibration(-40,2);
        assertEquals(Math.sqrt(10),rs.stations.get(0).range(rs.method,rs.calibration).distance(),.01);
        assertTrue(rs.stations.get(0).range(rs.method,rs.calibration).sigma()>=1.5);
        assertThrows(IllegalArgumentException.class,()->rs.estimate(1000+RadioSurvey.MAX_SESSION_MS+1));
        assertFalse(rs.record(0,0,-50,0,1000+RadioSurvey.MAX_SESSION_MS+1,1000,1000+RadioSurvey.MAX_SESSION_MS+1));
        assertThrows(IllegalArgumentException.class,()->new RadioSurvey.Calibration(Double.NaN,2));
    }
    @Test public void rejectsAnUnstableStationEvenWithEnoughSamples(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.BLE_RSSI,1000);
        rs.calibration=new RadioSurvey.Calibration(-40,2);
        assertTrue(rs.record(0,0,-40,0,1001,1000,1001));
        assertTrue(rs.record(0,0,-45,0,1002,1000,1002));
        assertTrue(rs.record(0,0,-85,0,1003,1000,1003));
        assertNull(rs.stations.get(0).range(rs.method,rs.calibration));
    }
    @Test public void rttSessionRequiresThreeDistinctSamplesAtEachStation(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.WIFI_RTT,1000);long t=1010;
        for(double[] pos:new double[][]{{0,0},{10,0},{0,10},{10,10}}){
            for(int i=0;i<3;i++){assertTrue(rs.record(pos[0],pos[1],Math.hypot(pos[0]-3,pos[1]-4),.3,t,t,t));t++;}
        }
        RadioSurvey.Estimate fit=rs.estimate(t);
        assertEquals(3,fit.x(),.01);assertEquals(4,fit.y(),.01);
    }
}
