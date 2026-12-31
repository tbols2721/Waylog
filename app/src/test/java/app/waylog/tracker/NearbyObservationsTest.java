package app.waylog.tracker;

import org.junit.Test;
import static org.junit.Assert.*;

public class NearbyObservationsTest {
    private static final String A="02:00:00:00:00:01",B="02:00:00:00:00:02";
    @Test public void repeatedSightingsNeedFreshSeparatedWindows(){
        NearbyObservations n=new NearbyObservations(1000);
        var ble=NearbyObservations.Source.BLE;
        assertTrue(n.observe(ble,A,1000,1000));
        assertFalse(n.observe(ble,A,1000,1500)); // cached duplicate
        assertTrue(n.observe(ble,A,19000,19000)); // same window
        assertEquals(0,n.counts(ble,19000).repeated());
        assertTrue(n.observe(ble,A,21000,21000)); // second window
        assertEquals(1,n.counts(ble,21000).repeated());
        assertEquals(1,n.counts(ble,21000).recent());
        assertTrue(n.observe(ble,B,22000,22000));
        assertEquals(2,n.counts(ble,22000).recent());
        assertEquals(1,n.counts(ble,22000).repeated());
        assertEquals(0,n.counts(NearbyObservations.Source.WIFI,22000).recent());
        assertEquals(0,n.counts(ble,68000).recent());
        assertEquals(2,n.counts(ble,68000).peak());
        n.clear();
        assertFalse(n.observe(ble,A,69000,69000));
        assertEquals(0,n.counts(ble,69000).recent());
        assertEquals(0,n.counts(ble,69000).peak());
    }
    @Test public void rejectsStaleFuturePreSessionAndMalformed(){
        NearbyObservations n=new NearbyObservations(10000);
        var wifi=NearbyObservations.Source.WIFI;
        assertFalse(n.observe(wifi,A,9000,10000));
        assertFalse(n.observe(wifi,A,10000,60000));
        assertFalse(n.observe(wifi,A,11000,10000));
        assertFalse(n.observe(wifi,"not an address",10000,10000));
        assertTrue(n.observe(wifi,A,10000,10000));
        assertFalse(n.observe(wifi,A,10000,20000));
    }
    @Test public void capsIdentityCountAndExpiresWithoutCrossWindowAssociation(){
        NearbyObservations n=new NearbyObservations(0,NearbyObservations.CONTINUOUS_MS);
        var wifi=NearbyObservations.Source.WIFI;
        for(int i=0;i<300;i++){
            String id=String.format(java.util.Locale.ROOT,"02:00:00:00:%02x:%02x",i>>>8,i&255);
            n.observe(wifi,id,100,100);
        }
        assertEquals(256,n.counts(wifi,100).recent());assertTrue(n.counts(wifi,100).capped());
        assertEquals(0,n.counts(wifi,46000).recent());
        assertTrue(n.observe(wifi,A,46000,46000));assertEquals(0,n.counts(wifi,46000).repeated());
        assertTrue(n.active(899999));assertFalse(n.active(900000));n.clear();
        NearbyObservations next=new NearbyObservations(900000,NearbyObservations.CONTINUOUS_MS);
        assertTrue(next.observe(wifi,A,900000,900000));assertEquals(0,next.counts(wifi,900000).repeated());
        assertFalse(next.counts(wifi,900000).capped());
    }
}
