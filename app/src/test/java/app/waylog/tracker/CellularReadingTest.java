package app.waylog.tracker;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class CellularReadingTest {
    private CellularReading.Cell cell(long id,long time,Integer role,boolean registered){
        return new CellularReading.Cell("LTE",registered,role,time,"310","026",id,2,12,100,Arrays.asList(2),
                -95,-70,-95,-11,4,null,null,null,3,null);
    }
    private CellularReading.Snapshot snapshot(CellularReading.Source source,long time,CellularReading.Cell... cells){
        return new CellularReading.Snapshot(source,time,Arrays.asList(cells),0,false);
    }
    @Test public void sentinelFieldsAndPlmnFormatting(){
        assertNull(CellularReading.number(Integer.MAX_VALUE));
        assertNull(CellularReading.unsigned(-1));assertNull(CellularReading.identity(Long.MAX_VALUE));
        assertEquals(Long.valueOf(2147483647L),CellularReading.identity(2147483647L)); // valid 36-bit NR ID
        assertEquals("026",CellularReading.plmn("026",2,3));
        assertNull(CellularReading.plmn("Network",2,3));assertNull(CellularReading.stamp(9999,500));
        assertNull(CellularReading.bounded(Integer.MAX_VALUE,0,1282));
        assertNull(CellularReading.bounded(3847,0,3846));
        assertNull(CellularReading.bands(new int[]{}));
    }
    @Test public void truthfulRoleAndFreshness(){
        assertEquals("registered; serving role unreported",cell(1,1000,null,true).classification());
        assertEquals("secondary serving reported",cell(1,1000,2,false).classification());
        assertEquals("registered; no serving connection reported",cell(1,1000,0,true).classification());
        assertEquals("observed non-serving / neighbor",cell(1,1000,0,false).classification());
        assertEquals("fresh",cell(1,1000,1,true).freshness(1100));assertEquals("stale",cell(1,1000,1,true).freshness(22000));
        assertEquals("unknown",cell(1,1000,1,true).freshness(999));
    }
    @Test public void freshExplicitPrimaryChangesNotDuplicateOrAmbiguous(){
        var t=new CellularReading.Tracker();
        var source=CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH;
        var first=snapshot(source,1100,cell(1,1000,1,true));
        assertTrue(t.observe(first).changed());assertFalse(t.observe(first).changed());
        assertFalse(t.observe(snapshot(source,1200,cell(2,1000,1,true))).primaryChanged()); // same modem timestamp
        assertTrue(t.observe(snapshot(source,1300,cell(2,1250,1,true))).primaryChanged());
        assertEquals(1,t.observe(snapshot(source,1350,cell(2,1250,1,true))).primaryChanges());
        assertFalse(t.observe(snapshot(source,1400,cell(1,1300,1,true),cell(2,1300,1,true))).primaryChanged());
        assertFalse(t.observe(snapshot(source,1500,cell(3,1400,1,true))).primaryChanged());
        assertFalse(t.observe(snapshot(source,25000,cell(4,1500,1,true))).primaryChanged());
    }
    @Test public void cacheAndDefaultAreNeverAttributedToSameHistory(){
        var t=new CellularReading.Tracker();
        var a=CellularReading.Source.CACHE_ALL_RADIOS_UNATTRIBUTED;var b=CellularReading.Source.DEFAULT_SUBSCRIPTION_REFRESH;
        t.observe(snapshot(a,1100,cell(1,1000,1,true)));
        assertFalse(t.observe(snapshot(b,1200,cell(2,1100,1,true))).primaryChanged());
        assertEquals(1,t.observe(snapshot(a,1300,cell(3,1200,1,true))).primaryChanges());
        assertEquals(0,t.observe(snapshot(b,1300,cell(2,1100,1,true))).primaryChanges());
    }
}
