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

    private RadioSurvey.Range3 range3(double x,double y,double z,double ax,double ay,double az,double sigma){
        return new RadioSurvey.Range3(x,y,z,RadioSurvey.distance3(x-ax,y-ay,z-az),sigma);
    }
    @Test public void threeDimensionalRttFitRequiresActualNoncoplanarRepeatedStations(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.WIFI_RTT,1000);
        long t=1010;
        for(double[] pos:new double[][]{{0,0,0},{8,0,0},{0,8,0},{0,0,5},{8,8,4}}){
            int floor=pos[2]>2?1:0;
            for(int i=0;i<3;i++){
                double distance=RadioSurvey.distance3(pos[0]-2,pos[1]-3,pos[2]-1.5);
                assertTrue(rs.record(pos[0],pos[1],pos[2],floor,distance,RadioSurvey.rttDeviationMeters(40),t,t,t));t++;
            }
        }
        RadioSurvey.Estimate3 e=rs.estimate3(t);
        assertEquals(2,e.x(),.01);assertEquals(3,e.y(),.01);assertEquals(1.5,e.z(),.01);
        assertEquals(0,e.rms(),.01);assertTrue(e.uncertainty()>=.35&&e.uncertainty()<2);
        assertFalse(rs.singlePlane());assertFalse(rs.legacyXY());
        assertThrows(IllegalArgumentException.class,()->rs.estimate(1050));
        assertThrows(IllegalArgumentException.class,()->rs.estimate3(1000+RadioSurvey.MAX_SESSION_MS+1));
    }
    @Test public void rejectsFlatThinDuplicateInsufficientAndInconsistent3dGeometry(){
        List<RadioSurvey.Range3> flat=Arrays.asList(range3(0,0,0,2,3,1,.35),range3(8,0,0,2,3,1,.35),
                range3(0,8,0,2,3,1,.35),range3(8,8,0,2,3,1,.35));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve3(flat));
        List<RadioSurvey.Range3> thin=Arrays.asList(range3(0,0,0,2,3,1,.35),range3(8,0,0,2,3,1,.35),
                range3(0,8,0,2,3,1,.35),range3(8,8,.02,2,3,1,.35));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve3(thin));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve3(flat.subList(0,3)));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve3(Arrays.asList(
                new RadioSurvey.Range3(0,0,0,.5,.2),new RadioSurvey.Range3(10,0,0,.5,.2),
                new RadioSurvey.Range3(0,10,0,.5,.2),new RadioSurvey.Range3(0,0,10,.5,.2))));
        assertThrows(IllegalArgumentException.class,()->RadioSurvey.solve3(Arrays.asList(
                range3(0,0,0,2,3,1,.35),range3(0,0,0,2,3,1,.35),
                range3(0,8,0,2,3,1,.35),range3(0,0,8,2,3,1,.35))));
    }
    @Test public void radioObservationStationsAreSpatialAndFloorLabelCannotRewrite(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.WIFI_RSSI,1000);
        assertTrue(rs.record(1,2,0,0,-60,0,1001,1000,1001));
        assertFalse(rs.record(1,2,0,1,-61,0,1002,1000,1002));
        assertFalse(rs.record(1,2,.2,0,-61,0,1002,1000,1002));
        assertTrue(rs.record(1,2,3,1,-75,0,1002,1000,1002));
        assertFalse(rs.record(1,2,Double.NaN,1,-75,0,1003,1000,1003));
        assertFalse(rs.record(1,2,8,101,-75,0,1003,1000,1003));
        assertFalse(rs.record(1,2,3,1,-75,0,1002,1000,1003));
        assertEquals(2,rs.stations.size());assertFalse(rs.singlePlane());assertFalse(rs.legacyXY());
        rs.calibration=new RadioSurvey.Calibration(-40,2);
        assertThrows(IllegalArgumentException.class,()->rs.estimate3(1003));
        assertThrows(IllegalArgumentException.class,()->rs.estimate(1003));
        String ply=rs.ply(1003);
        assertTrue(ply.startsWith("ply\nformat ascii 1.0\n"));assertTrue(ply.contains("element vertex 2"));
        assertTrue(ply.contains("property double z"));assertTrue(ply.contains("property double median_rssi_dbm"));
        assertTrue(ply.contains("1.000000 2.000000 3.000000 1 1 -75.000000"));
        assertFalse(ply.contains("element face"));assertFalse(ply.contains("1002"));assertFalse(ply.contains(rs.sessionId));
        var low=RadioSurvey.project(1,2,0,true);var high=RadioSurvey.project(1,2,3,true);
        assertEquals(low.u(),high.u(),0);assertTrue(high.v()<low.v());
        assertEquals(RadioSurvey.project(1,2,0,false),RadioSurvey.project(1,2,3,false));
        assertTrue(RadioSurvey.color(RadioSurvey.Method.WIFI_RSSI,-45)[1]>RadioSurvey.color(RadioSurvey.Method.WIFI_RSSI,-95)[1]);
        assertTrue(RadioSurvey.color(RadioSurvey.Method.WIFI_RTT,1)[1]>RadioSurvey.color(RadioSurvey.Method.WIFI_RTT,20)[1]);
    }

    @Test public void rawRttDeviationRemainsUnclampedButWeightHasConservativeFloor(){
        RadioSurvey rs=new RadioSurvey(RadioSurvey.Method.WIFI_RTT,1000);
        assertEquals(.04,RadioSurvey.rttDeviationMeters(40),0);
        assertTrue(rs.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(40),1001,1000,1001));
        assertTrue(rs.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(0),1002,1000,1002));
        assertTrue(rs.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(20),1003,1000,1003));
        assertFalse(rs.record(1,2,3,1,4,RadioSurvey.rttDeviationMeters(-1),1004,1000,1004));
        assertFalse(rs.record(1,2,3,1,4,Double.NaN,1004,1000,1004));
        var station=rs.stations.get(0);
        assertEquals(.04,station.samples.get(0).sigma(),0);
        assertEquals(0,station.samples.get(1).sigma(),0);
        assertEquals(.02,station.samples.get(2).sigma(),0);
        RadioSurvey.Range weighted=station.range(rs.method,null);
        assertNotNull(weighted);
        assertEquals(.35,weighted.sigma(),0);
        // A real but unusably noisy raw reading may be retained; it must
        // not become a usable solver range.
        RadioSurvey noisy=new RadioSurvey(RadioSurvey.Method.WIFI_RTT,1000);
        for(int i=1;i<=3;i++)assertTrue(noisy.record(0,0,4,120,1000+i,1000,1000+i));
        assertEquals(120,noisy.stations.get(0).samples.get(0).sigma(),0);
        assertNull(noisy.stations.get(0).range(noisy.method,null));
    }
}
